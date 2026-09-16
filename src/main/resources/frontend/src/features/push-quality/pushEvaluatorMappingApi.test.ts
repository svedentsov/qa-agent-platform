import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { listMappingDatasets, listMappingRevisions, listMappingSourceItems, previewEvaluatorMapping, mappingFailureText } from './pushEvaluatorMappingApi';
import type { PushEvaluatorMappingPreviewV1 } from './pushQualityAuditApiContract.generated';

const id = (n: number) => `11111111-1111-4111-8111-${String(n).padStart(12, '0')}`;
const project = id(1), dataset = id(2), revision = id(3), profile = id(4), version = id(5), item = id(6);
const body = { profileId: profile, profileVersion: 7, datasetId: dataset, datasetRevisionId: revision, itemIds: [item] };
const fetchMock = vi.fn();
const signal = () => new AbortController().signal;
const result = (): PushEvaluatorMappingPreviewV1 => ({
  schemaVersion: 'push-evaluator-input-mapping-preview-v1', projectId: project, evaluatorCode: 'CHECK_A', evaluatorVersionId: version,
  evaluatorVersion: 2, context: { profileId: profile, profileFamilyId: id(8), profileVersion: 7, profileFingerprint: 'a'.repeat(64),
    publicationId: id(9), executionPlanDigest: 'b'.repeat(64), evaluatorDefinitionDigest: 'c'.repeat(64) },
  dataset: { datasetId: dataset, revisionId: revision, revisionNumber: 3, purpose: 'CALIBRATION' },
  inputResolutionVersion: 'resolver-v1', sourceMaterializationVersion: 'source-v1', maxValueCodePoints: 2048,
  rows: [{ itemId: item, ordinal: 17, itemRevision: 1, sourceState: 'UNAVAILABLE', sourceReasonCode: 'UNAVAILABLE',
    inputInvocationState: 'NOT_EVALUATED', applicability: null, inputs: [], conditions: [] }],
  observedAt: '2026-09-06T12:00:00Z', providerCallMade: false, readinessEvidenceCreated: false,
});
const respond = (value: unknown, status = 200) => fetchMock.mockResolvedValue(new Response(JSON.stringify(value), { status }));
beforeEach(() => { fetchMock.mockReset(); vi.stubGlobal('fetch', fetchMock); });
afterEach(() => vi.unstubAllGlobals());

describe('input-only mapping API adapter', () => {
  it('reads dataset headers once without mutable-item or label fallback', async () => {
    respond([{ id: dataset, projectId: project, name: 'Регрессия', purpose: 'REGRESSION', status: 'ACTIVE' },
      { id: id(99), projectId: project, name: 'Контроль', purpose: 'HELD_OUT', status: 'ACTIVE' }]);
    expect(await listMappingDatasets(project, signal())).toHaveLength(1);
    expect(fetchMock).toHaveBeenCalledTimes(1);
    expect(fetchMock.mock.calls[0][0]).toBe(`/api/v1/projects/${project}/push-quality/datasets`);
  });

  it('rejects foreign dataset and revision headers', async () => {
    respond([{ projectId: id(99) }]);
    await expect(listMappingDatasets(project, signal())).rejects.toThrow();
    respond([{ projectId: project, datasetId: id(99) }]);
    await expect(listMappingRevisions(project, dataset, signal())).rejects.toThrow();
  });

  it('loads immutable mapping revisions from the frozen test-revisions contract', async () => {
    respond([{
      id: revision,
      projectId: project,
      datasetId: dataset,
      revisionNumber: 2,
      datasetRevision: 3,
      purpose: 'CALIBRATION',
      itemCount: 20,
      contentSha256: 'a'.repeat(64),
      sourceReadyManifestId: id(7),
      sourceReadyManifestSha256: 'b'.repeat(64),
      contaminationStatus: 'UNKNOWN',
      contaminationReasonCode: null,
      createdBy: 'owner',
      createdAt: '2026-09-24T10:00:00Z',
    }]);

    const revisions = await listMappingRevisions(project, dataset, signal());

    expect(revisions).toHaveLength(1);
    expect(revisions[0]?.id).toBe(revision);
    expect(fetchMock.mock.calls[0][0]).toBe(
      `/api/v1/projects/${project}/push-quality/datasets/${dataset}/test-revisions`,
    );
  });

  it('preserves exclusive metadata cursor, identities and abort signal', async () => {
    respond({ projectId: project, dataset: result().dataset, afterOrdinal: 10, limit: 25, nextAfterOrdinal: 17,
      items: [{ itemId: item, ordinal: 17, itemRevision: 1 }] });
    const abort = signal();
    expect((await listMappingSourceItems(project, dataset, revision, 10, abort)).nextAfterOrdinal).toBe(17);
    expect(fetchMock.mock.calls[0][0]).toContain(`/revisions/${revision}/input-items?afterOrdinal=10&limit=25`);
    expect(fetchMock.mock.calls[0][1]).toMatchObject({ signal: abort, cache: 'no-store', method: 'GET' });
  });

  it.each(['foreign', 'cursor', 'order', 'duplicate', 'next'])('rejects malformed metadata: %s', async invalid => {
    const page = { projectId: project, dataset: result().dataset, afterOrdinal: 0, limit: 25, nextAfterOrdinal: null as number | null,
      items: [{ itemId: item, ordinal: 17, itemRevision: 1 }] };
    if (invalid === 'foreign') page.dataset.revisionId = id(99);
    if (invalid === 'cursor') page.afterOrdinal = 5;
    if (invalid === 'order') page.items.push({ itemId: id(88), ordinal: 16, itemRevision: 1 });
    if (invalid === 'duplicate') page.items.push({ itemId: item, ordinal: 18, itemRevision: 1 });
    if (invalid === 'next') page.nextAfterOrdinal = 16;
    respond(page);
    await expect(listMappingSourceItems(project, dataset, revision, 0, signal())).rejects.toThrow();
  });

  it('posts identities only with no-store and forwards cancellation', async () => {
    respond(result()); const abort = signal();
    expect(await previewEvaluatorMapping(project, 'CHECK_A', version, body, abort)).toEqual(result());
    const [url, init] = fetchMock.mock.calls[0];
    expect(url).toBe(`/api/v1/projects/${project}/push-evaluators/CHECK_A/versions/${version}/input-mapping-preview`);
    expect(init).toMatchObject({ method: 'POST', signal: abort, cache: 'no-store' });
    expect(JSON.parse(init.body)).toEqual(body);
    expect(init.body).not.toMatch(/oracle|input_snapshot|valuePreview/);
  });

  it.each(['project', 'version', 'profile', 'revision', 'rows', 'provider', 'readiness'])('rejects mismatched preview: %s', async invalid => {
    const data = result();
    if (invalid === 'project') data.projectId = id(99);
    if (invalid === 'version') data.evaluatorVersionId = id(99);
    if (invalid === 'profile') data.context.profileVersion++;
    if (invalid === 'revision') data.dataset.revisionId = id(99);
    if (invalid === 'rows') data.rows[0].itemId = id(99);
    if (invalid === 'provider') Object.assign(data, { providerCallMade: true });
    if (invalid === 'readiness') Object.assign(data, { readinessEvidenceCreated: true });
    respond(data);
    await expect(previewEvaluatorMapping(project, 'CHECK_A', version, body, signal())).rejects.toThrow();
  });

  it('rejects empty, duplicate, oversized and malformed selection before fetch', async () => {
    for (const itemIds of [[], [item, item], Array.from({ length: 11 }, (_, i) => id(i + 20)), ['not-uuid']]) {
      await expect(previewEvaluatorMapping(project, 'CHECK_A', version, { ...body, itemIds }, signal())).rejects.toThrow();
    }
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it.each([403, 404, 422, 500])('never surfaces private server error bodies for HTTP %s', async status => {
    respond({ detail: 'PRIVATE_ERROR_SENTINEL' }, status);
    const error = await previewEvaluatorMapping(project, 'CHECK_A', version, body, signal()).catch(value => value);
    expect(String(error)).not.toContain('PRIVATE_ERROR_SENTINEL');
    expect(JSON.stringify(error)).not.toContain('PRIVATE_ERROR_SENTINEL');
    expect(mappingFailureText(error)).not.toContain('PRIVATE_ERROR_SENTINEL');
  });
});
