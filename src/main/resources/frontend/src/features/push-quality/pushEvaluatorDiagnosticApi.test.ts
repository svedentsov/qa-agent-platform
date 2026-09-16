import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import {
  cancelDiagnostic, DiagnosticApiError, DiagnosticResponseError, diagnosticFailureText, diagnosticSelection,
  latestDiagnosticRun, launchDiagnostic, parseDiagnosticBudget, parseDiagnosticRun, readDiagnostic,
  readDiagnosticBudget, readDiagnosticReferences, readDiagnosticVersion, retryDiagnostic, updateDiagnosticBudget,
  parseDiagnosticResults, readDiagnosticResults,
} from './pushEvaluatorDiagnosticApi';
import { diagnosticBudget, diagnosticContext as context, diagnosticId as id, diagnosticRun, diagnosticResults, diagnosticResultEnvelope, diagnosticSource as source } from './pushEvaluatorDiagnosticFixtures.testSupport';

const fetchMock = vi.fn();
const signal = () => new AbortController().signal;
const respond = (value: unknown, status = 200) => fetchMock.mockResolvedValue(new Response(JSON.stringify(value), { status }));
beforeEach(() => { fetchMock.mockReset(); vi.stubGlobal('fetch', fetchMock); });
afterEach(() => vi.unstubAllGlobals());

describe('saved diagnostic result projection', () => {
  it('reads only the exact no-store result endpoint and strips accidental private fields', async () => {
    const raw = diagnosticResults();
    Object.assign(raw, { oracle: 'PRIVATE_SENTINEL' });
    Object.assign(raw.items[0].result!, { inputValues: 'PRIVATE_SENTINEL', llmRequestText: 'PRIVATE_SENTINEL' });
    Object.assign(raw.items[0].result!.evidence![0], { oracle: 'PRIVATE_SENTINEL' });
    respond(raw); const abort = signal();
    const parsed = await readDiagnosticResults(context, raw.run.id, abort);
    expect(JSON.stringify(parsed)).not.toContain('PRIVATE_SENTINEL');
    expect(parsed.items[0].result?.score).toBe(0);
    expect(parsed.items[0].result).toMatchObject({ resultSchemaVersion: 'push-evaluator-result-envelope-v2', outcomeCode: null,
      rawScore: 0, applicability: 'APPLICABLE', executionStatus: 'COMPLETED' });
    expect(fetchMock).toHaveBeenCalledWith(expect.stringContaining('/versions/' + context.evaluatorVersionId + '/test-runs/' + raw.run.id + '/results'),
      expect.objectContaining({ method: 'GET', cache: 'no-store', signal: abort }));
  });
  it('preserves saved non-applicability and absent numeric score without synthesizing an outcome', () => {
    const raw = diagnosticResults(); raw.items[0].result = diagnosticResultEnvelope(raw.run, false);
    expect(parseDiagnosticResults(raw, context, raw.run.id).items[0].result).toMatchObject({
      status: 'SKIPPED', applicability: 'NOT_APPLICABLE', executionStatus: 'NOT_CALLED', score: null, rawScore: null, outcomeCode: null });
  });
  it.each(['PREPARING', 'RUNNING'] as const)('rejects a saved result for an unfinished %s manifest item', status => {
    const raw = diagnosticResults(diagnosticRun(status)); raw.items[0].availability = 'SAVED';
    raw.items[0].result = diagnosticResultEnvelope(raw.run);
    expect(() => parseDiagnosticResults(raw, context, raw.run.id)).toThrow(DiagnosticResponseError);
  });
  it.each(['run', 'project', 'version', 'item', 'execution-item', 'extra-item', 'missing-result', 'false-missing', 'result-version', 'result-code', 'source-state', 'reason-object', 'nan-score', 'evidence-overflow', 'quote-object'])(
    'rejects incompatible saved result %s', invalid => {
      const raw = diagnosticResults(); const item = raw.items[0];
      if (invalid === 'run') raw.run.id = id(99);
      if (invalid === 'project') raw.run.projectId = id(99);
      if (invalid === 'version') raw.run.evaluatorVersionId = id(99);
      if (invalid === 'item') item.itemId = id(99);
      if (invalid === 'execution-item') item.executionItemId = id(99);
      if (invalid === 'extra-item') raw.items.push(item);
      if (invalid === 'missing-result') item.result = null;
      if (invalid === 'false-missing') { item.availability = 'NOT_PRODUCED'; item.result = null; }
      if (invalid === 'result-version') item.result!.evaluatorVersionId = id(99);
      if (invalid === 'result-code') item.result!.evaluatorCode = 'FOREIGN';
      if (invalid === 'source-state') Object.assign(item, { sourceState: 'GUESSED' });
      if (invalid === 'reason-object') Object.assign(item.result!, { reason: {} });
      if (invalid === 'nan-score') item.result!.score = NaN;
      if (invalid === 'evidence-overflow') item.result!.evidence = Array.from({ length: 5 }, () => ({ field: 'title' }));
      if (invalid === 'quote-object') Object.assign(item.result!.evidence![0], { quote: {} });
      expect(() => parseDiagnosticResults(raw, context, diagnosticRun().id)).toThrow(DiagnosticResponseError);
    });
  it('distinguishes not produced and lost completed outcomes without a synthetic envelope', () => {
    const failed = diagnosticResults(diagnosticRun('FAILED'));
    expect(parseDiagnosticResults(failed, context, failed.run.id).items[0].result).toBeNull();
    const lost = diagnosticResults(); lost.items[0].availability = 'UNAVAILABLE'; lost.items[0].result = null;
    expect(parseDiagnosticResults(lost, context, lost.run.id).items[0].availability).toBe('UNAVAILABLE');
  });
});

describe('closed diagnostic snapshots', () => {
  it('projects metadata only, without accidental root or item payload/oracle', () => {
    const raw = diagnosticRun();
    Object.assign(raw, { providerPayload: 'PRIVATE_SENTINEL', oracle: 'PRIVATE_SENTINEL' });
    Object.assign(raw.items[0], { sourceText: 'PRIVATE_SENTINEL', reason: 'PRIVATE_SENTINEL' });
    expect(JSON.stringify(parseDiagnosticRun(raw, context))).not.toContain('PRIVATE_SENTINEL');
  });
  it.each(['project', 'version', 'code', 'scope', 'evidence', 'duplicate', 'ordinal', 'progress', 'terminal', 'failure', 'revision', 'parent'])(
    'rejects inconsistent %s', invalid => {
      const raw = diagnosticRun();
      if (invalid === 'project') raw.projectId = id(99);
      if (invalid === 'version') raw.evaluatorVersionId = id(99);
      if (invalid === 'code') raw.evaluatorCode = 'OTHER';
      if (invalid === 'scope') Object.assign(raw, { executionScope: 'PROFILE' });
      if (invalid === 'evidence') Object.assign(raw, { evidenceRole: 'CONTROL' });
      if (invalid === 'duplicate') raw.items.push(raw.items[0]);
      if (invalid === 'ordinal') raw.items[0].executionOrdinal = 2;
      if (invalid === 'progress') raw.progress.running = 1;
      if (invalid === 'terminal') { raw.status = 'COMPLETED'; raw.completedAt = raw.createdAt; }
      if (invalid === 'failure') raw.items[0].failureCode = 'SECRET_ERROR';
      if (invalid === 'revision') raw.revision = Number.MAX_SAFE_INTEGER + 1;
      if (invalid === 'parent') raw.parentRunId = id(99);
      expect(() => parseDiagnosticRun(raw, context)).toThrow(DiagnosticResponseError);
    },
  );
  it('keeps terminal state and newer per-item revisions when old polls arrive', () => {
    const current = diagnosticRun('COMPLETED'), old = diagnosticRun('RUNNING');
    expect(latestDiagnosticRun(current, old)).toBe(current);
    expect(latestDiagnosticRun(old, current)).toBe(current);
    old.revision = current.revision + 1;
    expect(latestDiagnosticRun(current, old)).toBe(current);
    const foreign = { ...current, dependencyFingerprint: 'c'.repeat(64) };
    expect(() => latestDiagnosticRun(current, foreign)).toThrow(DiagnosticResponseError);
  });
});

describe('diagnostic transport and selection', () => {
  it('GET uses exact URL, no-store, identity credentials and read cancellation', async () => {
    const raw = diagnosticRun(), abort = signal(); respond(raw);
    const result = await readDiagnostic(context, raw.id, abort);
    expect(result.id).toBe(raw.id);
    expect(fetchMock.mock.calls[0][0]).toBe('/api/v1/projects/' + context.projectId + '/push-evaluators/CHECK_A/versions/' + context.evaluatorVersionId + '/test-runs/' + raw.id);
    expect(fetchMock.mock.calls[0][1]).toMatchObject({ method: 'GET', cache: 'no-store', credentials: 'same-origin', signal: abort });
  });
  it('POST pins a closed selection and has no UI abort signal', async () => {
    respond(diagnosticRun());
    await launchDiagnostic(context, Object.assign({ ...source, referenceVersions: { COUNTRY_POLICY: id(9) }, referenceEntries: { COUNTRY_POLICY: [id(10)] } },
      { actor: 'PRIVATE_SENTINEL', oracle: 'PRIVATE_SENTINEL', material: 'PRIVATE_SENTINEL' }), 'one-user-intent');
    const init = fetchMock.mock.calls[0][1];
    expect(init).toMatchObject({ method: 'POST', signal: undefined, cache: 'no-store' });
    expect(new Headers(init.headers).get('idempotency-key')).toBe('one-user-intent');
    expect(JSON.parse(init.body)).toEqual({ ...source, referenceVersions: { COUNTRY_POLICY: id(9) }, referenceEntries: { COUNTRY_POLICY: [id(10)] } });
  });
  it.each([[], [id(101), id(101)], ['invalid'], Array.from({ length: 21 }, (_, i) => id(200 + i))])('rejects invalid selection before dispatch: %j', async itemIds => {
    await expect(launchDiagnostic(context, { ...source, itemIds }, 'key')).rejects.toThrow();
    expect(fetchMock).not.toHaveBeenCalled();
  });
  it('clones selection and enforces sixteen reference entry IDs and version membership', () => {
    const selection = { ...source, itemIds: [...source.itemIds], referenceVersions: { COUNTRY_POLICY: id(9) }, referenceEntries: { COUNTRY_POLICY: [id(10)] } };
    const clone = diagnosticSelection(selection); selection.itemIds[0] = id(999); selection.referenceEntries.COUNTRY_POLICY[0] = id(999);
    expect(clone.itemIds).toEqual(source.itemIds); expect(clone.referenceEntries).toEqual({ COUNTRY_POLICY: [id(10)] });
    expect(() => diagnosticSelection({ ...source, referenceEntries: { COUNTRY_POLICY: [id(10)] } })).toThrow();
    expect(() => diagnosticSelection({ ...source, referenceVersions: { COUNTRY_POLICY: id(9) },
      referenceEntries: { COUNTRY_POLICY: Array.from({ length: 17 }, (_, i) => id(i + 200)) } })).toThrow();
  });
  it('rejects an acknowledgement for another selected item', async () => {
    const raw = diagnosticRun(); raw.items[0].itemId = id(999); respond(raw);
    await expect(launchDiagnostic(context, source, 'key')).rejects.toThrow(DiagnosticResponseError);
  });
  it('cancellation posts an empty command and retains completed manifest', async () => {
    const raw = diagnosticRun('CANCELLED'); respond(raw);
    expect((await cancelDiagnostic(context, raw.id)).status).toBe('CANCELLED');
    expect(fetchMock.mock.calls[0][0]).toContain('/' + raw.id + '/cancel');
    expect(fetchMock.mock.calls[0][1]).toMatchObject({ method: 'POST', signal: undefined, body: '{}' });
  });
  it('failed-only retry retains parent, source and dependency pins', async () => {
    const parent = diagnosticRun('FAILED'), child = diagnosticRun();
    Object.assign(child, { id: id(20), selectionMode: 'FAILED_ONLY', parentRunId: parent.id, attempt: 2 });
    respond(child);
    expect((await retryDiagnostic(context, parent, 'retry-key')).parentRunId).toBe(parent.id);
    child.dependencyFingerprint = 'c'.repeat(64); respond(child);
    await expect(retryDiagnostic(context, parent, 'retry-key')).rejects.toThrow(DiagnosticResponseError);
    fetchMock.mockClear();
    await expect(retryDiagnostic(context, diagnosticRun('COMPLETED'), 'key')).rejects.toThrow();
    expect(fetchMock).not.toHaveBeenCalled();
  });
  it.each([400, 401, 403, 404, 409, 422, 500, 503])('never retains or displays raw HTTP %i errors', async status => {
    respond({ code: 'PRIVATE_SENTINEL', message: 'PRIVATE_SENTINEL', detail: 'PRIVATE_SENTINEL' }, status);
    const error = await launchDiagnostic(context, source, 'key').catch(value => value);
    expect(error).toBeInstanceOf(DiagnosticApiError);
    expect(JSON.stringify(error) + String(error) + diagnosticFailureText(error)).not.toContain('PRIVATE_SENTINEL');
  });
  it('recognizes rollout-disabled error but keeps the message application-owned', async () => {
    respond({ code: 'TEST_LAUNCH_DISABLED', message: 'PRIVATE_SENTINEL' }, 503);
    const error = await launchDiagnostic(context, source, 'key').catch(value => value);
    expect(diagnosticFailureText(error)).toContain('отключены администратором');
  });
});

describe('budget and saved dependency reads', () => {
  it('preserves unknown currency/cost independently from priced zero', async () => {
    const raw = diagnosticBudget(); respond(raw);
    expect(await readDiagnosticBudget(context.projectId, signal())).toEqual(raw);
    expect(fetchMock.mock.calls[0][0]).toContain('/push-quality/semantic-budget');
    expect(raw.spend[1].confirmedCost).toBeNull();
  });
  it('writes the four limits through the existing PUT budget endpoint', async () => {
    const raw = diagnosticBudget(); respond(raw);
    const update = {
      expectedRevision: 1,
      monthlyCallLimit: 120,
      monthlyTokenLimit: 12000,
      diagnosticCallLimit: 24,
      diagnosticTokenLimit: 2400,
    };
    expect(await updateDiagnosticBudget(context.projectId, update)).toEqual(raw);
    expect(fetchMock).toHaveBeenCalledWith(
      `/api/v1/projects/${context.projectId}/push-quality/semantic-budget`,
      expect.objectContaining({ method: 'PUT', body: JSON.stringify(update) }),
    );
  });
  it.each(['unsafe', 'foreign', 'limit', 'counter', 'unknown', 'period', 'duplicate'])('rejects incompatible budget %s', invalid => {
    const raw = diagnosticBudget();
    if (invalid === 'unsafe') raw.total.reservedCalls = Number.MAX_SAFE_INTEGER + 1;
    if (invalid === 'foreign') raw.projectId = id(99);
    if (invalid === 'limit') raw.policy!.limits.diagnosticCallLimit = 101;
    if (invalid === 'counter') raw.diagnostic.reservedCalls = 4;
    if (invalid === 'unknown') raw.spend[1].confirmedCost = 0;
    if (invalid === 'period') raw.observedAt = raw.periodEnd;
    if (invalid === 'duplicate') raw.spend.push(raw.spend[0]);
    expect(() => parseDiagnosticBudget(raw, context.projectId)).toThrow(DiagnosticResponseError);
  });
  it('loads only version metadata and published project reference metadata into state', async () => {
    respond({ evaluatorCode: context.evaluatorCode, versionId: context.evaluatorVersionId, version: 2, current: true,
      content: { requiredReferenceTypes: ['COUNTRY_POLICY'], prompt: 'PRIVATE_SENTINEL' },
      runtimeConfiguration: { mechanism: 'LLM' }, lintIssues: [] });
    const version = await readDiagnosticVersion(context, signal());
    expect(version.requiredReferences).toEqual(['COUNTRY_POLICY']);
    expect(JSON.stringify(version)).not.toContain('PRIVATE_SENTINEL');
    const ref = { id: id(30), projectId: context.projectId, type: 'COUNTRY_POLICY', version: 3,
      displayName: 'Правила страны', status: 'PUBLISHED', entries: [{ secret: 'PRIVATE_SENTINEL' }] };
    respond([ref, { ...ref, id: id(31), status: 'RETIRED' }]);
    expect(await readDiagnosticReferences(context.projectId, 'COUNTRY_POLICY', signal())).toEqual([
      { id: id(30), type: 'COUNTRY_POLICY', version: 3, displayName: 'Правила страны', entryCount: 1 },
    ]);
    respond([{ ...ref, projectId: id(99) }]);
    await expect(readDiagnosticReferences(context.projectId, 'COUNTRY_POLICY', signal())).rejects.toThrow();
  });
});
