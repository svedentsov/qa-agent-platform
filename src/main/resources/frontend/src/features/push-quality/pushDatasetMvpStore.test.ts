import { afterEach, describe, expect, it, vi } from 'vitest';
import {
  createPushDatasetTestRevision,
  attestPushDatasetRevisionClean,
  adjudicatePushDatasetItemMvp,
  createPushDatasetItemMvp,
  createPushDatasetMvp,
  createPushDatasetIndependentControlIsolationReceipt,
  deletePushDatasetItemMvp,
  deletePushDatasetMvp,
  getPushGoldenWorkingRevisionGate,
  getPushDatasetMvp,
  launchPushDatasetExactSingleEvaluatorRun,
  launchPushDatasetIndependentControlExactSingleEvaluatorRun,
  launchPushGoldenWorkingEvaluation,
  launchPushDatasetTestRun,
  isTemporalV3DatasetTestRevision,
  labelPushDatasetItemMvp,
  listPushDatasetsMvp,
  listPushDatasetRevisions,
  listPushDatasetTestRevisions,
  pushDatasetErrorCode,
  pushDatasetRunPollInterval,
  reviewPushDatasetItemMvp,
  updatePushDatasetMvp,
  updatePushDatasetItemMvp,
  type PushDatasetTestRun,
} from './pushDatasetMvpStore';
import { pushMessageEvaluatorSubjectSchema } from './pushDatasetSubjectAdapterRegistry';

const json = (value: unknown, status = 200): Response => new Response(
  JSON.stringify(value),
  { status, headers: { 'Content-Type': 'application/json' } },
);

const detailSubject = () => {
  const subject = pushMessageEvaluatorSubjectSchema();
  const reference = ({ schemaId, version, fingerprint }: {
    schemaId: string; version: number; fingerprint: string;
  }) => ({ id: schemaId, version, fingerprint });
  return {
    subjectType: subject.subjectType,
    adapterVersion: subject.adapterVersion,
    inputSchema: reference(subject.inputSchema),
    expectedOutputSchema: reference(subject.expectedOutputSchema),
    oracleSchema: reference(subject.oracleSchema),
    metricSet: reference(subject.metricSet),
  };
};

const canonicalDetail = (
  purpose: 'HELD_OUT' | 'REGRESSION',
  revision: number,
) => ({
  projectId: 'project-1',
  datasetId: 'dataset-1',
  revision,
  datasetKey: 'dataset-key',
  name: purpose === 'HELD_OUT' ? 'Held-out' : 'Regression',
  description: '',
  purpose,
  status: 'ACTIVE',
  lifecycle: 'ACTIVE',
  historical: false,
  targetEvaluatorCode: null,
  anchorEvaluatorVersionId: null,
  subject: detailSubject(),
});

const canonicalCatalog = (
  purpose: 'HELD_OUT' | 'REGRESSION',
  revision: number,
) => ({
  projectId: 'project-1',
  goldenProgramProgress: null,
  datasets: [{
    id: 'dataset-1',
    projectId: 'project-1',
    name: purpose === 'HELD_OUT' ? 'Held-out' : 'Regression',
    description: '',
    purpose,
    status: 'ACTIVE',
    revision,
    itemCount: 1,
    labeledItemCount: 1,
    createdAt: null,
    updatedAt: '2026-08-16T09:00:00Z',
    targetEvaluatorCode: null,
    anchorEvaluatorVersionId: null,
    subject: pushMessageEvaluatorSubjectSchema(),
    golden: null,
  }],
});

afterEach(() => {
  vi.unstubAllGlobals();
});

describe('push dataset API', () => {
  it('recognizes temporal v3 snapshots only when both lineage markers are valid', () => {
    const revision = {
      id: 'revision-1',
      projectId: 'project-1',
      datasetId: 'dataset-1',
      revisionNumber: 1,
      datasetRevision: 3,
      purpose: 'HELD_OUT',
      itemCount: 120,
      contentSha256: 'a'.repeat(64),
      sourceReadyManifestId: '40000000-0000-4000-8000-000000000001',
      sourceReadyManifestSha256: 'b'.repeat(64),
      contaminationStatus: 'UNKNOWN',
      createdBy: 'owner',
      createdAt: '2026-09-24T10:00:00Z',
    } as const;

    expect(isTemporalV3DatasetTestRevision(revision)).toBe(true);
    expect(isTemporalV3DatasetTestRevision({
      ...revision,
      sourceReadyManifestId: null,
      sourceReadyManifestSha256: null,
    })).toBe(false);
    expect(isTemporalV3DatasetTestRevision({
      ...revision,
      sourceReadyManifestId: 'legacy-marker',
    })).toBe(false);
    expect(isTemporalV3DatasetTestRevision({
      ...revision,
      sourceReadyManifestSha256: 'not-a-sha256',
    })).toBe(false);
  });

  it('polls only while at least one test run is active', () => {
    const run = (status: PushDatasetTestRun['status']): PushDatasetTestRun => ({
      status,
    } as PushDatasetTestRun);

    expect(pushDatasetRunPollInterval(undefined)).toBe(false);
    expect(pushDatasetRunPollInterval([run('COMPLETED'), run('FAILED')]))
      .toBe(false);
    expect(pushDatasetRunPollInterval([run('COMPLETED'), run('PREPARING')]))
      .toBe(2_000);
    expect(pushDatasetRunPollInterval([run('RUNNING')])).toBe(2_000);
  });

  it('loads project dataset summaries with one request', async () => {
    const fetchMock = vi.fn().mockResolvedValueOnce(json({
      projectId: 'project-1',
      goldenProgramProgress: null,
      datasets: [{
        id: 'dataset-1',
        projectId: 'project-1',
        name: 'Held-out',
        description: '',
        purpose: 'HELD_OUT',
        status: 'ACTIVE',
        revision: 2,
        itemCount: 1,
        labeledItemCount: 1,
        updatedAt: '2026-08-16T09:00:00Z',
        subject: pushMessageEvaluatorSubjectSchema(),
        golden: {
          programId: 'program-1',
          evaluatorCode: 'TOV_LETTER_YO',
          anchorEvaluatorVersionId: 'version-1',
          anchorEvaluatorVersionNumber: 4,
          lifecycleStage: 'LABELING',
          sourceCutoffAt: '2026-08-16T08:00:00Z',
          sourceItemCount: 1,
          labeledItemCount: 1,
          readinessReady: false,
          materialized: false,
          published: false,
        },
      }, {
        id: 'dataset-2',
        projectId: 'project-1',
        name: 'Regression',
        description: '',
        purpose: 'REGRESSION',
        status: 'ACTIVE',
        revision: 1,
        itemCount: 30,
        labeledItemCount: 28,
        updatedAt: '2026-08-15T09:00:00Z',
        subject: pushMessageEvaluatorSubjectSchema(),
      }],
    }));
    vi.stubGlobal('fetch', fetchMock);

    const datasets = await listPushDatasetsMvp('project-1');

    expect(datasets.datasets).toHaveLength(2);
    expect(datasets.datasets[1]).toEqual(expect.objectContaining({
      itemCount: 30,
      labeledItemCount: 28,
      readyRevision: null,
    }));
    expect(datasets.datasets[0]?.golden).toEqual(expect.objectContaining({
      evaluatorCode: 'TOV_LETTER_YO',
      anchorEvaluatorVersionNumber: 4,
      lifecycleStage: 'LABELING',
      readinessReady: false,
      materialized: false,
      published: false,
    }));
    expect(fetchMock).toHaveBeenCalledOnce();
    expect(fetchMock).toHaveBeenCalledWith(
      '/api/v1/projects/project-1/push-quality/datasets',
      expect.objectContaining({ credentials: 'same-origin' }),
    );
  });

  it('keeps temporal revision history separate from frozen test revisions', async () => {
    const history = {
      datasetId: 'dataset-1',
      currentRevision: 3,
      revisions: [{
        descriptorVersionId: 'descriptor-1',
        revision: 3,
        validFromRevision: 3,
        validToRevision: null,
        status: 'ACTIVE',
        changeType: 'CREATED',
        createdAt: '2026-09-24T10:00:00Z',
      }],
    };
    const fetchMock = vi.fn().mockResolvedValueOnce(json(history));
    vi.stubGlobal('fetch', fetchMock);

    await expect(listPushDatasetRevisions('project-1', 'dataset-1'))
      .resolves.toEqual(history);
    expect(fetchMock).toHaveBeenCalledWith(
      '/api/v1/projects/project-1/push-quality/datasets/dataset-1/revisions',
      expect.objectContaining({ credentials: 'same-origin' }),
    );
  });

  it('requests a server-derived isolation receipt for one frozen revision and publication', async () => {
    const responseBody = {
      id: 'receipt-1',
      projectId: 'project-1',
      datasetId: 'dataset-1',
      revisionId: 'revision-1',
      contentSha256: 'a'.repeat(64),
      sourceReadyManifestId: '40000000-0000-4000-8000-000000000001',
      sourceReadyManifestSha256: 'b'.repeat(64),
      profilePublicationId: 'publication-1',
      evaluatorCode: 'CHECK_A',
      evaluatorVersionId: '50000000-0000-4000-8000-000000000001',
      evaluatorVersionNumber: 3,
      bindingSha256: 'c'.repeat(64),
      sourceCutoffAt: '2026-09-24T10:00:00Z',
      referenceScopeSha256: 'd'.repeat(64),
      referenceCount: 4,
      comparableReferenceCount: 3,
      reviewedItemCount: 120,
      actorSeparationSha256: 'e'.repeat(64),
      evidenceSha256: 'f'.repeat(64),
      status: 'CLEAN',
      issuedAt: '2026-09-24T10:00:01Z',
      idempotentReplay: false,
    };
    const fetchMock = vi.fn().mockResolvedValueOnce(json(responseBody, 201));
    vi.stubGlobal('fetch', fetchMock);

    await expect(createPushDatasetIndependentControlIsolationReceipt(
      'project-1', 'dataset-1', 'revision-1', 'publication-1',
    )).resolves.toEqual(responseBody);

    const [url, init] = fetchMock.mock.calls[0] as [string, RequestInit];
    expect(url).toBe(
      '/api/v1/projects/project-1/push-quality/datasets/dataset-1/revisions/revision-1/independent-control-isolation',
    );
    expect(init.method).toBe('POST');
    expect(init.headers).toEqual(expect.objectContaining({
      'Idempotency-Key': expect.stringContaining('push-dataset-control-isolation-'),
    }));
    expect(JSON.parse(String(init.body))).toEqual({ profilePublicationId: 'publication-1' });
  });

  it('submits a bounded human CLEAN attestation for one frozen revision', async () => {
    const cleanRevision = {
      id: 'revision-1',
      projectId: 'project-1',
      datasetId: 'dataset-1',
      revisionNumber: 1,
      datasetRevision: 7,
      purpose: 'HELD_OUT',
      itemCount: 120,
      contentSha256: 'a'.repeat(64),
      sourceReadyManifestId: '40000000-0000-4000-8000-000000000001',
      sourceReadyManifestSha256: 'b'.repeat(64),
      contaminationStatus: 'CLEAN',
      createdBy: 'owner',
      createdAt: '2026-09-24T10:00:00Z',
    };
    const fetchMock = vi.fn().mockResolvedValueOnce(json(cleanRevision));
    vi.stubGlobal('fetch', fetchMock);

    await expect(attestPushDatasetRevisionClean(
      'project-1', 'dataset-1', 'revision-1', '  Human review completed.  ',
    )).resolves.toEqual(cleanRevision);

    const [url, init] = fetchMock.mock.calls[0] as [string, RequestInit];
    expect(url).toBe(
      '/api/v1/projects/project-1/push-quality/datasets/dataset-1/revisions/revision-1/contamination-attestations',
    );
    expect(init.method).toBe('POST');
    expect(init.headers).toEqual(expect.objectContaining({
      'Idempotency-Key': expect.stringContaining('push-dataset-contamination-attestation-'),
    }));
    expect(JSON.parse(String(init.body))).toEqual({
      targetStatus: 'CLEAN',
      reasonCode: null,
      rationale: 'Human review completed.',
    });

    await expect(attestPushDatasetRevisionClean(
      'project-1', 'dataset-1', 'revision-1', ' '.repeat(4),
    )).rejects.toThrow('PUSH_DATASET_CONTAMINATION_RATIONALE_INVALID');
    await expect(attestPushDatasetRevisionClean(
      'project-1', 'dataset-1', 'revision-1', 'r'.repeat(2001),
    )).rejects.toThrow('PUSH_DATASET_CONTAMINATION_RATIONALE_INVALID');
    expect(fetchMock).toHaveBeenCalledTimes(1);
  });

  it('uses canonical catalog labeled counts without a legacy items fallback', async () => {
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(json({
        projectId: 'project-1',
        goldenProgramProgress: null,
        datasets: [{
          id: 'dataset-legacy',
          projectId: 'project-1',
          name: 'Legacy response',
          description: '',
          purpose: 'REGRESSION',
          status: 'ACTIVE',
          revision: 1,
          itemCount: 2,
          labeledItemCount: 1,
          updatedAt: '2026-08-16T09:00:00Z',
          subject: pushMessageEvaluatorSubjectSchema(),
        }],
      }));
    vi.stubGlobal('fetch', fetchMock);

    const datasets = await listPushDatasetsMvp('project-1');

    expect(datasets.datasets[0].labeledItemCount).toBe(1);
    expect(fetchMock).toHaveBeenCalledTimes(1);
  });

  it('fails closed when the server omits the required versioned subject schema', async () => {
    const fetchMock = vi.fn().mockResolvedValueOnce(json({
      projectId: 'project-1',
      goldenProgramProgress: null,
      datasets: [{
        id: 'dataset-without-subject',
        projectId: 'project-1',
        name: 'Invalid descriptor',
        description: '',
        purpose: 'REGRESSION',
        status: 'ACTIVE',
        revision: 1,
        itemCount: 0,
        labeledItemCount: 0,
        updatedAt: '2026-09-22T12:00:00Z',
      }],
    }));
    vi.stubGlobal('fetch', fetchMock);

    await expect(listPushDatasetsMvp('project-1'))
      .rejects.toThrow('PUSH_DATASET_SUBJECT_SCHEMA_INVALID');
  });

  it('maps canonical held-out detail and keeps a missing oracle unknown', async () => {
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(json(canonicalDetail('HELD_OUT', 2)))
      .mockResolvedValueOnce(json(canonicalCatalog('HELD_OUT', 2)))
      .mockResolvedValueOnce(json({
        revision: 2,
        totalCount: 1,
        hasMore: false,
        items: [{
          itemId: 'item-1',
          revision: 2,
          input: { title: 'Title', body: 'Body' },
          expectedResult: null,
          expectedResultVisible: false,
          slices: [],
        labelStatus: 'REVIEWED',
          updatedAt: '2026-08-16T09:00:00Z',
        }],
      }));
    vi.stubGlobal('fetch', fetchMock);

    const dataset = await getPushDatasetMvp('project-1', 'dataset-1');

    expect(dataset?.items[0].oracleVisible).toBe(false);
    expect(dataset?.items[0].expectedVerdict).toBeNull();
    expect(dataset?.items[0].evaluatorExpectations).toEqual([]);
    expect(fetchMock).toHaveBeenNthCalledWith(
      1,
      '/api/v1/projects/project-1/push-quality/datasets/dataset-1',
      expect.objectContaining({ credentials: 'same-origin' }),
    );
    expect(fetchMock).toHaveBeenNthCalledWith(
      2,
      '/api/v1/projects/project-1/push-quality/datasets',
      expect.objectContaining({ credentials: 'same-origin' }),
    );
    expect(fetchMock).toHaveBeenNthCalledWith(
      3,
      '/api/v1/projects/project-1/push-quality/datasets/dataset-1/items?revision=2&page=0&pageSize=100',
      expect.objectContaining({
        credentials: 'same-origin',
      }),
    );
    const [itemUrl] = fetchMock.mock.calls[2] as [string, RequestInit];
    expect(new URL(itemUrl, 'http://localhost').searchParams.toString())
      .toBe('revision=2&page=0&pageSize=100');
  });

  it('rejects a catalog/detail disagreement about the persisted HELD_OUT target', async () => {
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(json({
        ...canonicalDetail('HELD_OUT', 2),
        targetEvaluatorCode: 'CHECK_A',
        anchorEvaluatorVersionId: 'version-a',
      }))
      .mockResolvedValueOnce(json({
        ...canonicalCatalog('HELD_OUT', 2),
        datasets: [{
          ...canonicalCatalog('HELD_OUT', 2).datasets[0],
          targetEvaluatorCode: 'CHECK_B',
          anchorEvaluatorVersionId: 'version-b',
        }],
      }));
    vi.stubGlobal('fetch', fetchMock);

    await expect(getPushDatasetMvp('project-1', 'dataset-1'))
      .rejects.toThrow('PUSH_DATASET_DETAIL_CATALOG_MISMATCH');
    expect(fetchMock).toHaveBeenCalledTimes(2);
  });

  it('maps all canonical evaluator expectations without inventing verdicts', async () => {
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(json(canonicalDetail('REGRESSION', 1)))
      .mockResolvedValueOnce(json(canonicalCatalog('REGRESSION', 1)))
      .mockResolvedValueOnce(json({
        revision: 1,
        totalCount: 1,
        hasMore: false,
        items: [{
          itemId: 'item-1',
          revision: 1,
          input: { title: 'Title', body: 'Body' },
          expectedResult: {
            overallVerdict: 'PASS',
            evaluatorExpectations: [
              {
                evaluatorCode: 'CHECK_B', expectedDecision: 'BLOCK',
                expectedFindingCodes: [],
              },
              {
                evaluatorCode: 'CHECK_A', expectedDecision: 'PASS',
                expectedFindingCodes: [],
              },
            ],
          },
          expectedResultVisible: true,
          slices: [],
          labelStatus: 'LABELED',
          updatedAt: '2026-09-15T09:00:00Z',
        }],
      }));
    vi.stubGlobal('fetch', fetchMock);

    const dataset = await getPushDatasetMvp('project-1', 'dataset-1');

    expect(dataset?.items[0]?.evaluatorExpectations).toEqual([{
      code: 'CHECK_A',
      decision: 'PASS',
      minimumScore: null,
      maximumScore: null,
      findingCodes: [],
    }, {
      code: 'CHECK_B',
      decision: 'BLOCK',
      minimumScore: null,
      maximumScore: null,
      findingCodes: [],
    }]);
  });

  it('creates HELD_OUT with a selected target and returns the canonical read model', async () => {
    const datasetId = 'dataset-created';
    const detail = {
      ...canonicalDetail('HELD_OUT', 1),
      datasetId,
      name: 'Held-out UI dataset',
      targetEvaluatorCode: 'CHECK_A',
      anchorEvaluatorVersionId: 'version-a',
    };
    const catalog = {
      projectId: 'project-1',
      goldenProgramProgress: null,
      datasets: [{
        id: datasetId,
        projectId: 'project-1',
        name: detail.name,
        description: 'Created through UI',
        purpose: 'HELD_OUT',
        status: 'ACTIVE',
        revision: 1,
        itemCount: 0,
        labeledItemCount: 0,
        createdAt: null,
        updatedAt: '2026-09-11T13:00:00Z',
        targetEvaluatorCode: 'CHECK_A',
        anchorEvaluatorVersionId: 'version-a',
        subject: pushMessageEvaluatorSubjectSchema(),
        golden: null,
      }],
    };
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(json({ datasetId, revision: 1, lifecycle: 'ACTIVE' }, 201))
      .mockResolvedValueOnce(json(detail))
      .mockResolvedValueOnce(json(catalog))
      .mockResolvedValueOnce(json({
        revision: 1, totalCount: 0, hasMore: false, items: [],
      }));
    vi.stubGlobal('fetch', fetchMock);

    const created = await createPushDatasetMvp('project-1', {
      name: 'Held-out UI dataset',
      description: 'Created through UI',
      purpose: 'HELD_OUT',
      targetEvaluatorCode: 'CHECK_A',
      anchorEvaluatorVersionId: 'version-a',
    });

    const [url, init] = fetchMock.mock.calls[0] as [string, RequestInit];
    expect(url).toBe('/api/v1/projects/project-1/push-quality/datasets');
    expect(init).toEqual(expect.objectContaining({
      method: 'POST',
      body: JSON.stringify({
        name: 'Held-out UI dataset',
        description: 'Created through UI',
        purpose: 'HELD_OUT',
        targetEvaluatorCode: 'CHECK_A',
        anchorEvaluatorVersionId: 'version-a',
      }),
    }));
    expect(init.headers).not.toHaveProperty('Idempotency-Key');
    expect(fetchMock.mock.calls.slice(1).map(call => call[0])).toEqual([
      '/api/v1/projects/project-1/push-quality/datasets/dataset-created',
      '/api/v1/projects/project-1/push-quality/datasets',
      '/api/v1/projects/project-1/push-quality/datasets/dataset-created/items?revision=1&page=0&pageSize=100',
    ]);
    expect(created).toEqual(expect.objectContaining({
      id: datasetId,
      purpose: 'HELD_OUT',
      targetEvaluatorCode: 'CHECK_A',
      anchorEvaluatorVersionId: 'version-a',
      items: [],
    }));
  });

  it('creates an item through the canonical temporal API and reads it back', async () => {
    const item = {
      itemId: 'item-created',
      itemVersionId: 'item-version-created',
      revision: 5,
      itemKey: 'item-key',
      input: { title: 'Sample title', body: 'Sample body' },
      expectedResult: {
        overallVerdict: 'WARN',
        evaluatorExpectations: [{
          evaluatorCode: 'CHECK_A',
          expectedDecision: 'BLOCK',
          expectedScore: { min: 0.7, max: 1 },
          expectedFindingCodes: ['FINDING_A'],
        }],
      },
      expectedResultVisible: true,
      slices: [],
      labelStatus: 'LABELED',
      reviewState: 'PENDING',
      adjudicationState: 'NOT_REQUIRED',
      lifecycle: 'ACTIVE',
      sourceType: 'MANUAL',
      updatedAt: '2026-09-11T14:00:00Z',
    };
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(json({
        datasetId: 'dataset-1', itemId: 'item-created', revision: 5, lifecycle: 'ACTIVE',
      }, 201))
      .mockResolvedValueOnce(json(item, 200))
      .mockResolvedValueOnce(json({
        ...canonicalDetail('HELD_OUT', 5),
        targetEvaluatorCode: 'CHECK_A',
        anchorEvaluatorVersionId: 'version-a',
      }))
      .mockResolvedValueOnce(json({
        ...canonicalCatalog('HELD_OUT', 5),
        datasets: [{
          ...canonicalCatalog('HELD_OUT', 5).datasets[0],
          itemCount: 1,
          labeledItemCount: 1,
          targetEvaluatorCode: 'CHECK_A',
          anchorEvaluatorVersionId: 'version-a',
        }],
      }))
      .mockResolvedValueOnce(json({
        revision: 5,
        totalCount: 1,
        hasMore: false,
        items: [item],
      }));
    vi.stubGlobal('fetch', fetchMock);

    const created = await createPushDatasetItemMvp('project-1', {
      id: 'dataset-1',
      revision: 4,
      purpose: 'HELD_OUT',
      targetEvaluatorCode: 'CHECK_A',
      anchorEvaluatorVersionId: 'version-a',
    }, {
      title: 'Sample title',
      description: 'Sample body',
      insightTitle: null,
      insightDescription: null,
      expectedVerdict: 'WARN',
      evaluatorExpectations: [{
        code: 'CHECK_A',
        decision: 'BLOCK',
        minimumScore: 0.7,
        maximumScore: 1,
        findingCodes: ['FINDING_A'],
      }],
      labelStatus: 'LABELED',
    });

    const [url, init] = fetchMock.mock.calls[0] as [string, RequestInit];
    expect(url).toBe('/api/v1/projects/project-1/push-quality/datasets/dataset-1/items');
    expect(init.method).toBe('POST');
    expect(init.headers).toEqual(expect.objectContaining({
      'If-Match': '"push-dataset-4"',
    }));
    expect(JSON.parse(String(init.body))).toEqual({
      input: { title: 'Sample title', body: 'Sample body' },
      expectedResult: {
        overallVerdict: 'WARN',
        evaluatorExpectations: [{
          evaluatorCode: 'CHECK_A',
          expectedDecision: 'BLOCK',
          expectedScore: { min: 0.7, max: 1 },
          expectedFindingCodes: ['FINDING_A'],
        }],
      },
      initialLabelStatus: 'LABELED',
    });
    expect(fetchMock.mock.calls.map(call => call[0])).toEqual([
      '/api/v1/projects/project-1/push-quality/datasets/dataset-1/items',
      '/api/v1/projects/project-1/push-quality/datasets/dataset-1/items/item-created',
      '/api/v1/projects/project-1/push-quality/datasets/dataset-1',
      '/api/v1/projects/project-1/push-quality/datasets',
      '/api/v1/projects/project-1/push-quality/datasets/dataset-1/items?revision=5&page=0&pageSize=100',
    ]);
    expect(created).toEqual(expect.objectContaining({
      id: 'item-created',
      datasetId: 'dataset-1',
      expectedVerdict: 'WARN',
      evaluatorExpectations: [{
        code: 'CHECK_A', decision: 'BLOCK', minimumScore: 0.7,
        maximumScore: 1, findingCodes: ['FINDING_A'],
      }],
    }));
  });

  it('refuses to create an item when a legacy HELD_OUT target is unknown', async () => {
    const fetchMock = vi.fn();
    vi.stubGlobal('fetch', fetchMock);

    await expect(createPushDatasetItemMvp('project-1', {
      id: 'dataset-legacy',
      revision: 4,
      purpose: 'HELD_OUT',
      targetEvaluatorCode: null,
      anchorEvaluatorVersionId: null,
    }, {
      title: 'Sample title',
      description: 'Sample body',
      insightTitle: null,
      insightDescription: null,
      expectedVerdict: 'WARN',
      evaluatorExpectations: [],
      labelStatus: 'LABELED',
    })).rejects.toThrow('PUSH_DATASET_HELD_OUT_TARGET_UNKNOWN');
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it('patches item content canonically, keeps label status out, and verifies the server readback', async () => {
    const responseItem = {
      itemId: 'item-1',
      itemVersionId: 'item-version-4',
      revision: 4,
      itemKey: 'item-key-1',
      input: { title: 'New title', body: 'New body' },
      expectedResult: {
        overallVerdict: 'WARN',
        evaluatorExpectations: [{
          evaluatorCode: 'TOV_LETTER_YO',
          expectedDecision: 'WARN',
          expectedScore: { max: 0.95 },
          expectedFindingCodes: ['LETTER_E'],
        }],
      },
      expectedResultVisible: true,
      slices: [],
      labelStatus: 'REVIEWED',
      reviewState: 'APPROVED',
      adjudicationState: 'NOT_REQUIRED',
      lifecycle: 'ACTIVE',
      sourceType: 'MANUAL',
      updatedAt: '2026-09-11T13:30:00Z',
    };
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(json({
        datasetId: 'dataset-1', itemId: 'item-1', revision: 4, lifecycle: 'ACTIVE',
      }, 200))
      .mockResolvedValueOnce(json(canonicalDetail('REGRESSION', 4)))
      .mockResolvedValueOnce(json(canonicalCatalog('REGRESSION', 4)))
      .mockResolvedValueOnce(json({
        revision: 4, totalCount: 1, hasMore: false, items: [responseItem],
      }))
      .mockResolvedValueOnce(new Response(null, { status: 204 }));
    vi.stubGlobal('fetch', fetchMock);
    const current = {
      id: 'item-1', datasetId: 'dataset-1', title: 'Old title',
      description: 'Old body', insightTitle: null, insightDescription: null,
      expectedVerdict: 'PASS' as const,
      oracleVisible: true,
      evaluatorExpectations: [{
        code: 'READABILITY', decision: 'PASS' as const,
        minimumScore: 0.8, maximumScore: 1, findingCodes: [],
      }],
      labelStatus: 'REVIEWED' as const, reviewState: 'APPROVED' as const,
      adjudicationState: 'NOT_REQUIRED' as const, tags: [], revision: 3,
      updatedAt: '2026-09-11T13:00:00Z',
    };

    const updated = await updatePushDatasetItemMvp(
      'project-1',
      { id: 'dataset-1', revision: 3, purpose: 'REGRESSION' },
      current,
      {
        title: 'New title', description: 'New body',
        insightTitle: null, insightDescription: null, expectedVerdict: 'WARN',
        evaluatorExpectations: [{
          code: 'TOV_LETTER_YO', decision: 'WARN',
          minimumScore: null, maximumScore: 0.95,
          findingCodes: ['LETTER_E'],
        }],
      },
    );
    await deletePushDatasetItemMvp(
      'project-1', 'dataset-1', updated.id, updated.revision,
    );

    const [updateUrl, updateInit] = fetchMock.mock.calls[0] as [string, RequestInit];
    expect(updateUrl).toBe(
      '/api/v1/projects/project-1/push-quality/datasets/dataset-1/items/item-1',
    );
    expect(updateInit).toEqual(expect.objectContaining({
      method: 'PATCH',
      headers: expect.objectContaining({ 'If-Match': '"push-dataset-3"' }),
    }));
    expect(JSON.parse(String(updateInit.body))).toEqual({
      input: { title: 'New title', body: 'New body' },
      expectedResult: {
        overallVerdict: 'WARN',
        evaluatorExpectations: [{
          evaluatorCode: 'TOV_LETTER_YO',
          expectedDecision: 'WARN',
          expectedScore: { max: 0.95 },
          expectedFindingCodes: ['LETTER_E'],
        }],
      },
    });
    expect(fetchMock.mock.calls.slice(1, 4).map(call => call[0])).toEqual([
      '/api/v1/projects/project-1/push-quality/datasets/dataset-1',
      '/api/v1/projects/project-1/push-quality/datasets',
      '/api/v1/projects/project-1/push-quality/datasets/dataset-1/items?revision=4&page=0&pageSize=100',
    ]);
    expect(updated).toEqual(expect.objectContaining({
      id: 'item-1', title: 'New title', revision: 4, labelStatus: 'REVIEWED',
      reviewState: 'APPROVED', adjudicationState: 'NOT_REQUIRED',
    }));
    const [deleteUrl, deleteInit] = fetchMock.mock.calls[4] as [string, RequestInit];
    expect(deleteUrl).toBe(updateUrl);
    expect(deleteInit.headers).toEqual(expect.objectContaining({
      'If-Match': '"push-dataset-4"',
    }));
  });

  it('uses separate canonical label, review, and adjudication commands with refreshed state', async () => {
    let revision = 3;
    let labelStatus = 'UNLABELED';
    let reviewState = 'PENDING';
    let adjudicationState = 'NOT_REQUIRED';
    let updatedAt = '2026-09-11T13:00:00Z';
    const itemResponse = () => ({
      itemId: 'item-1', itemVersionId: `item-version-${revision}`, revision,
      itemKey: 'item-key-1',
      input: { title: 'Sample title', body: 'Sample body' },
      expectedResult: { overallVerdict: 'PASS', evaluatorExpectations: [] },
      expectedResultVisible: true, slices: [], labelStatus, reviewState,
      adjudicationState, lifecycle: 'ACTIVE', sourceType: 'MANUAL', updatedAt,
    });
    const fetchMock = vi.fn(async (requestInput: RequestInfo | URL, init?: RequestInit) => {
      const url = String(requestInput);
      const action = url.match(/\/items\/item-1\/(label|review|adjudicate)$/)?.[1];
      if (action) {
        const submitted = init?.body ? JSON.parse(String(init.body)) as {
          decision?: string; reasonCode?: string;
        } : null;
        if (action === 'label') {
          labelStatus = 'LABELED';
          reviewState = 'PENDING';
          adjudicationState = 'NOT_REQUIRED';
        } else if (action === 'review' && submitted?.decision === 'CONFLICT') {
          labelStatus = 'LABELED';
          reviewState = 'CONFLICT';
          adjudicationState = 'PENDING';
        } else if (action === 'adjudicate') {
          labelStatus = 'ADJUDICATED';
          reviewState = 'CONFLICT';
          adjudicationState = 'RESOLVED';
        }
        revision += 1;
        updatedAt = `2026-09-11T13:0${revision}:00Z`;
        return json({
          datasetId: 'dataset-1', itemId: 'item-1', revision,
          labelStatus, reviewState, adjudicationState,
        });
      }
      if (url.endsWith('/datasets/dataset-1')) {
        return json(canonicalDetail('REGRESSION', revision));
      }
      if (url.endsWith('/datasets')) {
        return json(canonicalCatalog('REGRESSION', revision));
      }
      if (url.includes('/items?')) {
        return json({ revision, totalCount: 1, hasMore: false, items: [itemResponse()] });
      }
      throw new Error('Unexpected URL in review test');
    });
    vi.stubGlobal('fetch', fetchMock);

    const datasetContext = (currentRevision: number) => ({
      id: 'dataset-1', revision: currentRevision,
    });
    const labeled = await labelPushDatasetItemMvp(
      'project-1', datasetContext(3), 'item-1',
    );
    const reviewed = await reviewPushDatasetItemMvp(
      'project-1', datasetContext(4), 'item-1', 'CONFLICT', 'REVIEW_DISAGREEMENT',
    );
    const adjudicated = await adjudicatePushDatasetItemMvp(
      'project-1', datasetContext(5), 'item-1', 'THIRD_PARTY_DECISION',
    );

    const [labelUrl, labelInit] = fetchMock.mock.calls[0] as [string, RequestInit];
    expect(labelUrl.endsWith('/items/item-1/label')).toBe(true);
    expect(labelInit.method).toBe('POST');
    expect(labelInit.body).toBeUndefined();
    expect(labelInit.headers).toEqual(expect.objectContaining({ 'If-Match': '"push-dataset-3"' }));
    const [reviewUrl, reviewInit] = fetchMock.mock.calls[4] as [string, RequestInit];
    expect(reviewUrl.endsWith('/items/item-1/review')).toBe(true);
    expect(reviewInit.headers).toEqual(expect.objectContaining({ 'If-Match': '"push-dataset-4"' }));
    expect(JSON.parse(String(reviewInit.body))).toEqual({
      decision: 'CONFLICT', reasonCode: 'REVIEW_DISAGREEMENT',
    });
    const [adjudicateUrl, adjudicateInit] = fetchMock.mock.calls[8] as [string, RequestInit];
    expect(adjudicateUrl.endsWith('/items/item-1/adjudicate')).toBe(true);
    expect(adjudicateInit.headers).toEqual(expect.objectContaining({ 'If-Match': '"push-dataset-5"' }));
    expect(JSON.parse(String(adjudicateInit.body))).toEqual({
      reasonCode: 'THIRD_PARTY_DECISION',
    });
    expect(labeled).toEqual(expect.objectContaining({
      revision: 4,
      items: [expect.objectContaining({ labelStatus: 'LABELED', reviewState: 'PENDING' })],
    }));
    expect(reviewed).toEqual(expect.objectContaining({
      revision: 5,
      items: [expect.objectContaining({ labelStatus: 'LABELED', reviewState: 'CONFLICT', adjudicationState: 'PENDING' })],
    }));
    expect(adjudicated).toEqual(expect.objectContaining({
      revision: 6,
      items: [expect.objectContaining({ labelStatus: 'ADJUDICATED', adjudicationState: 'RESOLVED' })],
    }));
  });

  it('updates and deletes a dataset with optimistic revision headers', async () => {
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(json({
        id: 'dataset-1',
        projectId: 'project-1',
        name: 'Updated regression',
        description: 'Updated description',
        purpose: 'REGRESSION',
        status: 'ACTIVE',
        revision: 3,
        itemCount: 4,
        labeledItemCount: 3,
        updatedAt: '2026-08-16T10:00:00Z',
        subject: pushMessageEvaluatorSubjectSchema(),
      }))
      .mockResolvedValueOnce(new Response(null, { status: 204 }));
    vi.stubGlobal('fetch', fetchMock);

    const updated = await updatePushDatasetMvp(
      'project-1',
      'dataset-1',
      2,
      { name: 'Updated regression', description: 'Updated description' },
    );
    await deletePushDatasetMvp('project-1', 'dataset-1', updated.revision);

    expect(updated).toEqual(expect.objectContaining({
      name: 'Updated regression',
      revision: 3,
      labeledItemCount: 3,
    }));
    const [updateUrl, updateInit] = fetchMock.mock.calls[0] as [string, RequestInit];
    expect(updateUrl).toBe('/api/v1/projects/project-1/push-quality/datasets/dataset-1');
    expect(updateInit).toEqual(expect.objectContaining({
      method: 'PATCH',
      headers: expect.objectContaining({ 'If-Match': '"push-dataset-2"' }),
    }));
    expect(JSON.parse(String(updateInit.body))).toEqual({
      name: 'Updated regression',
      description: 'Updated description',
    });
    const [deleteUrl, deleteInit] = fetchMock.mock.calls[1] as [string, RequestInit];
    expect(deleteUrl).toBe(updateUrl);
    expect(deleteInit).toEqual(expect.objectContaining({
      method: 'DELETE',
      headers: expect.objectContaining({ 'If-Match': '"push-dataset-3"' }),
    }));
  });

  it('freezes the revision and uses separate profile and single-check launch contracts', async () => {
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(json([], 200))
      .mockResolvedValueOnce(json({ id: 'revision-1' }, 201))
      .mockResolvedValueOnce(json({ id: 'run-1', status: 'PREPARING' }, 202))
      .mockResolvedValueOnce(json({ id: 'run-2', status: 'PREPARING' }, 202))
      .mockResolvedValueOnce(json({ id: 'run-3', status: 'PREPARING' }, 202));
    vi.stubGlobal('fetch', fetchMock);

    await listPushDatasetTestRevisions('project-1', 'dataset-1');
    await createPushDatasetTestRevision('project-1', 'dataset-1', 7);
    await launchPushDatasetTestRun('project-1', 'dataset-1', {
      datasetRevisionId: 'revision-1',
      profilePublicationId: 'publication-1',
      evaluatorVersionOverrides: [{
        evaluatorCode: 'READABILITY',
        evaluatorVersionId: 'version-4',
      }],
    });
    await launchPushDatasetExactSingleEvaluatorRun('project-1', 'dataset-1', {
      datasetRevisionId: 'revision-1',
      profilePublicationId: 'publication-1',
      evaluatorVersion: {
        evaluatorCode: 'READABILITY',
        evaluatorVersionId: 'version-4',
      },
    });
    await launchPushDatasetIndependentControlExactSingleEvaluatorRun(
      'project-1', 'dataset-1', {
        datasetRevisionId: 'revision-1',
        profilePublicationId: 'publication-1',
        evaluatorVersion: {
          evaluatorCode: 'READABILITY',
          evaluatorVersionId: 'version-4',
        },
      },
    );

    const [listUrl] = fetchMock.mock.calls[0] as [string, RequestInit];
    const [revisionUrl, revisionInit] = fetchMock.mock.calls[1] as [string, RequestInit];
    const [, runInit] = fetchMock.mock.calls[2] as [string, RequestInit];
    const [singleRunUrl, singleRunInit] = fetchMock.mock.calls[3] as [string, RequestInit];
    const [independentRunUrl, independentRunInit] = fetchMock.mock.calls[4] as [string, RequestInit];
    expect(listUrl).toBe(
      '/api/v1/projects/project-1/push-quality/datasets/dataset-1/test-revisions',
    );
    expect(revisionUrl).toBe(
      '/api/v1/projects/project-1/push-quality/datasets/dataset-1/test-revisions',
    );
    expect(revisionInit.headers).toEqual(expect.objectContaining({
      'If-Match': '"push-dataset-7"',
      'Idempotency-Key': expect.stringContaining('push-dataset-test-revision-'),
    }));
    expect(runInit.headers).toEqual(expect.objectContaining({
      'Idempotency-Key': expect.stringContaining('push-dataset-run-'),
    }));
    expect(JSON.parse(String(runInit.body))).toEqual({
      datasetRevisionId: 'revision-1',
      profilePublicationId: 'publication-1',
      evaluatorVersionOverrides: [{
        evaluatorCode: 'READABILITY', evaluatorVersionId: 'version-4',
      }],
    });
    expect(singleRunUrl).toBe(
      '/api/v1/projects/project-1/push-quality/datasets/dataset-1/test-runs:exact-single-evaluator',
    );
    expect(singleRunInit.headers).toEqual(expect.objectContaining({
      'Idempotency-Key': expect.stringContaining('push-dataset-exact-single-run-'),
    }));
    expect(JSON.parse(String(singleRunInit.body))).toEqual({
      datasetRevisionId: 'revision-1',
      profilePublicationId: 'publication-1',
      evaluatorVersion: {
        evaluatorCode: 'READABILITY',
        evaluatorVersionId: 'version-4',
      },
    });
    expect(independentRunUrl).toBe(
      '/api/v1/projects/project-1/push-quality/datasets/dataset-1/test-runs:exact-single-evaluator:resumable',
    );
    expect(independentRunInit.headers).toEqual(expect.objectContaining({
      'Idempotency-Key': expect.stringContaining('push-dataset-independent-control-run-'),
    }));
    expect(JSON.parse(String(independentRunInit.body))).toEqual({
      datasetRevisionId: 'revision-1',
      profilePublicationId: 'publication-1',
      evaluatorVersion: {
        evaluatorCode: 'READABILITY',
        evaluatorVersionId: 'version-4',
      },
    });
  });

  it('starts Golden working evaluation through one server-owned command', async () => {
    const fetchMock = vi.fn().mockResolvedValueOnce(json({
      programId: 'program-1',
      evaluatorCode: 'TOV_LETTER_YO',
      evaluatorVersionId: 'version-7',
      profilePublicationId: 'publication-1',
      datasetRevision: { id: 'revision-1' },
      testRun: { id: 'run-1', status: 'PREPARING' },
    }, 202));
    vi.stubGlobal('fetch', fetchMock);

    await launchPushGoldenWorkingEvaluation('project-1', 'dataset-1', 7);

    const [url, init] = fetchMock.mock.calls[0] as [string, RequestInit];
    expect(url).toBe(
      '/api/v1/projects/project-1/push-quality/datasets/dataset-1/golden-working-evaluations',
    );
    expect(init).toEqual(expect.objectContaining({ method: 'POST' }));
    expect(init.headers).toEqual(expect.objectContaining({
      'If-Match': '"push-dataset-7"',
      'Idempotency-Key': expect.stringContaining(
        'push-dataset-golden-working-evaluation-',
      ),
    }));
    expect(init.body).toBeUndefined();
  });

  it('reads a durable Golden working readiness gate and treats absence as pending', async () => {
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(json({
        id: 'gate-1', datasetRevisionId: 'revision-1',
        state: 'READINESS_PASSED', readiness: { evaluatedItems: 600 },
      }))
      .mockResolvedValueOnce(json({
        status: 404, detail: 'GOLDEN_WORKING_REVISION_GATE_NOT_FOUND',
      }, 404));
    vi.stubGlobal('fetch', fetchMock);

    const gate = await getPushGoldenWorkingRevisionGate(
      'project-1', 'dataset-1', 'revision-1',
    );
    const pending = await getPushGoldenWorkingRevisionGate(
      'project-1', 'dataset-1', 'revision-2',
    );

    expect(gate?.state).toBe('READINESS_PASSED');
    expect(pending).toBeNull();
    expect(fetchMock.mock.calls[0]?.[0]).toBe(
      '/api/v1/projects/project-1/push-quality/datasets/dataset-1/revisions/revision-1/golden-working-gate',
    );
  });

  it('keeps the safe diagnostic code from a ProblemDetail response', async () => {
    const fetchMock = vi.fn().mockResolvedValueOnce(json({
      title: 'PUSH_GOLDEN_WORKING_DATASET_NOT_FOUND',
      status: 404,
      detail: 'PUSH_GOLDEN_WORKING_DATASET_NOT_FOUND',
      properties: {
        code: 'PUSH_GOLDEN_WORKING_DATASET_NOT_FOUND',
        diagnosticReference: 'http-error-safe-reference',
      },
    }, 404));
    vi.stubGlobal('fetch', fetchMock);

    let caught: unknown;
    try {
      await launchPushGoldenWorkingEvaluation('project-1', 'dataset-1', 7);
    } catch (error) {
      caught = error;
    }

    expect(pushDatasetErrorCode(caught))
      .toBe('PUSH_GOLDEN_WORKING_DATASET_NOT_FOUND');
    expect((caught as Error).message)
      .toBe('PUSH_GOLDEN_WORKING_DATASET_NOT_FOUND');
  });
});
