import { afterEach, describe, expect, it, vi } from 'vitest';
import {
  cancelPushRowEvaluation,
  cancelPushEvaluation,
  comparePushEvaluationRuns,
  createCorrectedPushExport,
  createCorrectedPushRun,
  createPushEvaluatorRerun,
  createPushRowEvaluation,
  deletePushEvaluation,
  downloadPushAnnotatedExport,
  downloadPushDocumentExport,
  downloadPushEvaluatorResultsExport,
  downloadPushExport,
  downloadPushSourceCsv,
  getPushAnnotatedExportUrl,
  getPushAllEvaluatorRows,
  getPushDashboard,
  getPushDashboardJsonUrl,
  getPushEvaluatorResultsExportUrl,
  getPushExportStatus,
  getPushEvaluationRows,
  getPushEvaluatorRerun,
  getPushHumanSummaryUrl,
  getPushMetricTrends,
  getPushRowDetail,
  getPushScoreExplanation,
  getTokenCosts,
  listPushEvaluationHistory,
  listPushEvaluationHistoryAcrossProjects,
  replacePushEvaluationSource,
  rescorePushEvaluation,
  reviewPushRow,
  retryPushEvaluation,
  retryPushRowEvaluation,
  updatePushEvaluationMetadata,
} from './api';

const { apiMock } = vi.hoisted(() => ({
  apiMock: {
    get: vi.fn(),
    patch: vi.fn(),
    post: vi.fn(),
    put: vi.fn(),
    delete: vi.fn(),
  },
}));
const api = apiMock;

vi.mock('./platform/pushQualityPlatformTransport', () => ({
  pushQualityPlatformTransport: { json: vi.fn(), raw: vi.fn() },
  createPushQualityApiClient: () => apiMock,
  createPushQualityRawRequest: () => (
    (path: RequestInfo | URL, init?: RequestInit) => globalThis.fetch(path, init)
  ),
}));

describe('push quality command API', () => {
  afterEach(() => {
    vi.clearAllMocks();
    vi.unstubAllGlobals();
  });

  it('cancels the requested run through its command endpoint', async () => {
    const response = { runId: 'run/with spaces', status: 'CANCELLED' };
    vi.mocked(api.post).mockResolvedValue({ data: response });

    await expect(cancelPushEvaluation(response.runId))
      .resolves.toEqual({ ...response, apiVersion: 'v1' });
    expect(api.post).toHaveBeenCalledWith(
      '/push-evaluations/run%2Fwith%20spaces/cancel',
    );
  });

  it('deletes the requested run through its encoded resource endpoint', async () => {
    vi.mocked(api.delete).mockResolvedValue({ data: undefined });

    await expect(deletePushEvaluation('run/with spaces'))
      .resolves.toBeUndefined();
    expect(api.delete).toHaveBeenCalledWith(
      '/push-evaluations/run%2Fwith%20spaces',
    );
  });

  it('retries with the caller-provided idempotency key', async () => {
    const response = {
      runId: 'run-1',
      command: 'RETRY_TECHNICAL_FAILURE',
    };
    vi.mocked(api.post).mockResolvedValue({ data: response });

    await expect(retryPushEvaluation('run-1', 'retry-key-1'))
      .resolves.toBe(response);
    expect(api.post).toHaveBeenCalledWith(
      '/push-evaluations/run-1/retry',
      undefined,
      { headers: { 'Idempotency-Key': 'retry-key-1' } },
    );
  });

  it('replaces a draft source with the current ETag and encoded filename', async () => {
    const file = new File(['in-memory'], 'replacement file.csv', {
      type: 'text/csv',
    });
    const responseBody = {
      runId: 'draft-1',
      projectId: 'project-1',
      etag: '"draft-v2"',
      auditName: 'Replacement audit',
      auditDescription: null,
    };
    const fetchMock = vi.fn().mockResolvedValue(new Response(
      JSON.stringify(responseBody),
      { status: 200, headers: { 'Content-Type': 'application/json' } },
    ));
    vi.stubGlobal('fetch', fetchMock);

    await expect(replacePushEvaluationSource(
      'draft-1',
      file,
      '"draft-v1"',
    )).resolves.toEqual({ ...responseBody, apiVersion: 'v1' });

    const [path, init] = fetchMock.mock.calls[0] as [string, RequestInit];
    expect(path).toBe('/api/v1/push-evaluations/draft-1/source');
    expect(init.method).toBe('PUT');
    expect(new Headers(init.headers).get('If-Match')).toBe('"draft-v1"');
    expect(new Headers(init.headers).get('X-Push-Filename'))
      .toBe(encodeURIComponent(file.name));
    expect(init.body).toBe(file);
  });

  it('saves audit metadata using PATCH and the current ETag', async () => {
    const responseBody = {
      runId: 'draft-1',
      projectId: 'project-1',
      etag: '"draft-v3"',
      auditName: 'Campaign review',
      auditDescription: 'Release candidate',
    };
    const fetchMock = vi.fn().mockResolvedValue(new Response(
      JSON.stringify(responseBody),
      { status: 200, headers: { 'Content-Type': 'application/json' } },
    ));
    vi.stubGlobal('fetch', fetchMock);

    await expect(updatePushEvaluationMetadata(
      'draft-1',
      { auditName: 'Campaign review', auditDescription: 'Release candidate' },
      '"draft-v2"',
    )).resolves.toEqual({ ...responseBody, apiVersion: 'v1' });

    const [path, init] = fetchMock.mock.calls[0] as [string, RequestInit];
    expect(path).toBe('/api/v1/push-evaluations/draft-1/metadata');
    expect(init.method).toBe('PATCH');
    expect(new Headers(init.headers).get('If-Match')).toBe('"draft-v2"');
    expect(new Headers(init.headers).get('Content-Type'))
      .toBe('application/json');
    expect(JSON.parse(String(init.body))).toEqual({
      auditName: 'Campaign review',
      auditDescription: 'Release candidate',
    });
  });

  it('creates a full-batch rescore with an idempotency key', async () => {
    const response = {
      runId: 'child-run',
      parentRunId: 'parent/run',
      runType: 'FULL_RESCORE',
    };
    vi.mocked(api.post).mockResolvedValue({ data: response });

    await expect(rescorePushEvaluation(
      'parent/run',
      {
        evaluationProfileId: '30000000-0000-0000-0000-000000000001',
        evaluationProfileVersion: 2,
      },
      'rescore-key-1',
    ))
      .resolves.toEqual({ ...response, apiVersion: 'v1' });
    expect(api.post).toHaveBeenCalledWith(
      '/push-evaluations/parent%2Frun/rescore',
      {
        evaluationProfileId: '30000000-0000-0000-0000-000000000001',
        evaluationProfileVersion: 2,
      },
      { headers: { 'Idempotency-Key': 'rescore-key-1' } },
    );
  });

  it('encodes rows pagination and only non-empty filters', async () => {
    const response = { runId: 'run-1', items: [] };
    vi.mocked(api.get).mockResolvedValue({ data: response });

    await expect(getPushEvaluationRows(
      'run/1',
      {
        effectiveVerdict: 'BLOCK',
        severity: ' HIGH ',
        reviewState: undefined,
      },
      2,
      25,
    )).resolves.toBe(response);
    expect(api.get).toHaveBeenCalledWith(
      '/push-evaluations/run%2F1/rows?'
        + 'page=2&size=25&effectiveVerdict=BLOCK&severity=HIGH',
    );
  });

  it('encodes repeated multi-value evaluator result filters', async () => {
    const response = { runId: 'run/1', items: [] };
    vi.mocked(api.get).mockResolvedValue({ data: response });

    await expect(getPushAllEvaluatorRows(
      'run/1',
      {
        evaluatorCodes: [' CHECK_ONE ', 'CHECK_TWO'],
        excludedEvaluatorCodes: [' CHECK_THREE '],
        statuses: ['COMPLETED', 'FAILED'],
        minimumScore: '0',
        maximumScore: '90',
      },
      0,
      10,
      [{ field: 'ROW_NUMBER', descending: false }],
    )).resolves.toBe(response);
    expect(api.get).toHaveBeenCalledWith(
      '/push-evaluations/run%2F1/evaluator-results/rows?'
        + 'page=0&size=10&sortOrder=ROW_NUMBER%3AASC'
        + '&evaluatorCodes=CHECK_ONE&evaluatorCodes=CHECK_TWO'
        + '&excludedEvaluatorCodes=CHECK_THREE'
        + '&statuses=COMPLETED&statuses=FAILED'
        + '&minimumScore=0&maximumScore=90',
    );
  });

  it('loads project-scoped evaluation history with bounded pagination', async () => {
    const response = {
      projectId: 'project/1',
      page: 2,
      size: 20,
      totalItems: 44,
      totalPages: 3,
      items: [],
    };
    vi.mocked(api.get).mockResolvedValue({ data: response });
    await expect(listPushEvaluationHistory('project/1', 2, 20))
      .resolves.toEqual(response);
    expect(api.get).toHaveBeenCalledWith(
      '/projects/project%2F1/push-evaluations?page=0&size=60',
    );
  });

  it('collects all history rows in bounded server chunks', async () => {
    const items = Array.from({ length: 450 }, (_, index) => ({
      runId: `run-${String(index + 1).padStart(3, '0')}`,
      createdAt: '2026-08-23T00:00:00Z',
    }));
    vi.mocked(api.get).mockImplementation(async endpoint => {
      const query = new URL(endpoint, 'http://local').searchParams;
      const page = Number(query.get('page'));
      const size = Number(query.get('size'));
      return { data: {
        projectId: 'project-1',
        page,
        size,
        totalItems: items.length,
        totalPages: Math.ceil(items.length / size),
        items: items.slice(page * size, (page + 1) * size),
      } };
    });

    const response = await listPushEvaluationHistory('project-1', 0, 450);

    expect(response.items).toHaveLength(450);
    expect(response.totalPages).toBe(1);
    expect(vi.mocked(api.get).mock.calls.map(([endpoint]) => endpoint))
      .toEqual([
        '/projects/project-1/push-evaluations?page=0&size=200',
        '/projects/project-1/push-evaluations?page=1&size=200',
        '/projects/project-1/push-evaluations?page=2&size=200',
      ]);
  });

  it('paginates canonical v1 history without gaps or duplicates', async () => {
    const item = (runId: string, createdAt: string) => ({
      runId,
      sourceSha256: 'a'.repeat(64),
      sourceState: 'AVAILABLE',
      status: 'COMPLETED',
      progress: 1,
      totalRows: 1,
      processedRows: 1,
      inputTokens: 0,
      outputTokens: 0,
      durationMillis: 1,
      totalScore: 80,
      verdict: 'PASS',
      runType: 'INITIAL',
      createdAt,
      startedAt: createdAt,
      updatedAt: createdAt,
      completedAt: createdAt,
      statusUrl: `/status/${runId}`,
    });
    const v1Items = [
      item('v1-new', '2026-08-04T10:00:00Z'),
      item('v1-old', '2026-08-04T08:00:00Z'),
    ];
    vi.mocked(api.get).mockImplementation(async endpoint => {
      const query = new URL(endpoint, 'http://local').searchParams;
      return { data: {
        projectId: 'project-1',
        page: Number(query.get('page')),
        size: Number(query.get('size')),
        totalItems: v1Items.length,
        totalPages: 1,
        items: v1Items,
      } };
    });
    const pages = await Promise.all([0, 1, 2].map(page =>
      listPushEvaluationHistory('project-1', page, 2)));

    expect(pages.map(page => page.items.map(entry => entry.runId)))
      .toEqual([
        ['v1-new', 'v1-old'],
        [],
        [],
      ]);
    expect(pages.every(page => page.totalItems === 2)).toBe(true);
    expect(new Set(pages.flatMap(page =>
      page.items.map(entry => entry.runId))).size).toBe(2);
  });

  it('merges system history by creation time and keeps project identity', async () => {
    const item = (runId: string, createdAt: string) => ({
      runId,
      createdAt,
    });
    vi.mocked(api.get).mockImplementation(async endpoint => {
      const projectA = endpoint.includes('/projects/project-a/');
      return { data: {
        projectId: projectA ? 'project-a' : 'project-b',
        page: 0,
        size: 2,
        totalItems: projectA ? 2 : 1,
        totalPages: 1,
        items: projectA
          ? [
            item('run-a-latest', '2026-08-04T12:00:00Z'),
            item('run-a-oldest', '2026-08-04T08:00:00Z'),
          ]
          : [item('run-b-middle', '2026-08-04T10:00:00Z')],
      } };
    });

    const response = await listPushEvaluationHistoryAcrossProjects([
      { id: 'project-a', name: 'Alpha' },
      { id: 'project-b', name: 'Beta' },
    ], 0, 2);

    expect(response.totalItems).toBe(3);
    expect(response.totalPages).toBe(2);
    expect(response.failedProjectIds).toEqual([]);
    expect(response.items.map(entry => ({
      runId: entry.runId,
      projectId: entry.projectId,
      projectName: entry.projectName,
    }))).toEqual([
      { runId: 'run-a-latest', projectId: 'project-a', projectName: 'Alpha' },
      { runId: 'run-b-middle', projectId: 'project-b', projectName: 'Beta' },
    ]);
  });

  it('loads the shared token cost configuration for token tooltips', async () => {
    const response = { inputCostPer1k: 0.001, outputCostPer1k: 0.003 };
    vi.mocked(api.get).mockResolvedValue({ data: response });

    await expect(getTokenCosts()).resolves.toBe(response);
    expect(api.get).toHaveBeenCalledWith('/tms/token-costs');
  });
  it('binds rows to the opaque dashboard snapshot through a header', async () => {
    const response = { runId: 'run-1', items: [] };
    vi.mocked(api.get).mockResolvedValue({ data: response });

    await expect(getPushEvaluationRows(
      'run-1',
      { outlier: 'true' },
      0,
      25,
      'opaque-token',
    )).resolves.toBe(response);
    expect(api.get).toHaveBeenCalledWith(
      '/push-evaluations/run-1/rows?page=0&size=25&outlier=true',
      { headers: { 'X-Push-Snapshot-Token': 'opaque-token' } },
    );
  });

  it('requests a bounded live page without creating a dashboard snapshot', async () => {
    const response = { runId: 'run-1', items: [] };
    vi.mocked(api.get).mockResolvedValue({ data: response });

    await expect(getPushEvaluationRows(
      'run-1',
      {},
      0,
      25,
      undefined,
      true,
    )).resolves.toBe(response);
    expect(api.get).toHaveBeenCalledWith(
      '/push-evaluations/run-1/rows?page=0&size=25&live=true',
    );
  });

  it('loads a selected immutable row revision', async () => {
    const response = {
      rowEvaluationId: 'evaluation-1',
      rowVersion: 7,
    };
    vi.mocked(api.get).mockResolvedValue({ data: response });

    await expect(getPushRowDetail('run/1', 'row 1', 'evaluation/1'))
      .resolves.toEqual({
        ...response,
        etag: '"push-row-7"',
        apiVersion: 'v1',
      });
    expect(api.get).toHaveBeenCalledWith(
      '/push-evaluations/run%2F1/rows/row%201'
        + '/evaluations/evaluation%2F1',
    );
  });

  it('preserves a row-detail etag supplied by the response body', async () => {
    const response = {
      rowEvaluationId: 'evaluation-1',
      rowVersion: 7,
      etag: '"push-row-9"',
    };
    vi.mocked(api.get).mockResolvedValue({ data: response });

    await expect(getPushRowDetail('run-1', 'row-1'))
      .resolves.toEqual({
        ...response,
        apiVersion: 'v1',
      });
  });

  it('creates an immutable row evaluation with concurrency headers', async () => {
    const detail = {
      runId: 'run/1',
      rowId: 'row 1',
      etag: '"push-row-7"',
    };
    const request = {
      mode: 'SAME_CONTENT' as const,
      semanticCachePolicy: 'BYPASS' as const,
      reason: 'Проверить после обновления правил',
    };
    const created = {
      rowEvaluationId: 'evaluation-2',
      status: 'QUEUED',
    };
    vi.mocked(api.post).mockResolvedValue({ data: created });

    await expect(createPushRowEvaluation(
      detail as never,
      request,
      'row-command-key-1',
    )).resolves.toBe(created);
    expect(api.post).toHaveBeenCalledWith(
      '/push-evaluations/run%2F1/rows/row%201/evaluations',
      request,
      {
        headers: {
          'If-Match': '"push-row-7"',
          'Idempotency-Key': 'row-command-key-1',
        },
      },
    );
  });

  it('retries a failed row evaluation with the stable caller key', async () => {
    const detail = {
      runId: 'run/1',
      rowId: 'row 1',
      rowEvaluationId: 'evaluation/2',
    };
    const created = {
      rowEvaluationId: 'evaluation/2',
      status: 'QUEUED',
    };
    vi.mocked(api.post).mockResolvedValue({ data: created });

    await expect(retryPushRowEvaluation(
      detail as never,
      'row-retry-key-1',
    )).resolves.toBe(created);
    expect(api.post).toHaveBeenCalledWith(
      '/push-evaluations/run%2F1/rows/row%201'
        + '/evaluations/evaluation%2F2/retry',
      undefined,
      { headers: { 'Idempotency-Key': 'row-retry-key-1' } },
    );
  });

  it('cancels an active row evaluation with the stable caller key', async () => {
    const detail = {
      runId: 'run/1',
      rowId: 'row 1',
      rowEvaluationId: 'evaluation/2',
    };
    const cancelled = {
      rowEvaluationId: 'evaluation/2',
      status: 'CANCELLED',
    };
    vi.mocked(api.post).mockResolvedValue({ data: cancelled });

    await expect(cancelPushRowEvaluation(
      detail as never,
      'row-cancel-key-1',
    )).resolves.toBe(cancelled);
    expect(api.post).toHaveBeenCalledWith(
      '/push-evaluations/run%2F1/rows/row%201'
        + '/evaluations/evaluation%2F2/cancel',
      undefined,
      { headers: { 'Idempotency-Key': 'row-cancel-key-1' } },
    );
  });

  it('creates an audit-wide selected evaluator rerun with idempotency key', async () => {
    const request = {
      evaluatorCode: 'SAFE_LENGTH',
      target: { kind: 'AUDIT' as const },
    };
    const response = {
      operationId: 'operation-1',
      sourceRunId: 'run/1',
      evaluatorCode: request.evaluatorCode,
      target: request.target,
      status: 'QUEUED',
      targetCount: 12,
      completedCount: 0,
      failedCount: 0,
      completedAt: null,
      pinnedEvaluatorVersionId: 'version-1',
      statusUrl: '/api/v1/push-evaluations/run/1/evaluator-reruns/operation-1',
    };
    vi.mocked(api.post).mockResolvedValue({ data: response });

    await expect(createPushEvaluatorRerun(
      'run/1',
      request,
      'evaluator-rerun-key-1',
    )).resolves.toBe(response);
    expect(api.post).toHaveBeenCalledWith(
      '/push-evaluations/run%2F1/evaluator-reruns',
      request,
      { headers: { 'Idempotency-Key': 'evaluator-rerun-key-1' } },
    );
  });

  it('reads evaluator rerun operation status by its operation identifier', async () => {
    const response = {
      operationId: 'operation/1',
      sourceRunId: 'run/1',
      evaluatorCode: 'SAFE_LENGTH',
      target: { kind: 'AUDIT' },
      status: 'RUNNING',
      targetCount: 12,
      completedCount: 4,
      failedCount: 0,
      completedAt: null,
      pinnedEvaluatorVersionId: 'version-1',
      statusUrl: '/api/v1/push-evaluations/run/1/evaluator-reruns/operation/1',
    };
    vi.mocked(api.get).mockResolvedValue({ data: response });

    await expect(getPushEvaluatorRerun('run/1', 'operation/1'))
      .resolves.toBe(response);
    expect(api.get).toHaveBeenCalledWith(
      '/push-evaluations/run%2F1/evaluator-reruns/operation%2F1',
    );
  });

  it('builds an encoded annotated export URL with typed filters', () => {
    expect(getPushAnnotatedExportUrl('run/1', {
      effectiveVerdict: ' BLOCK ',
      ruleCode: 'REQUIRES_FACT_CHECK',
    })).toBe(
      '/api/v1/push-evaluations/run%2F1/export?'
        + 'format=annotated_csv&effectiveVerdict=BLOCK'
        + '&ruleCode=REQUIRES_FACT_CHECK',
    );
  });

  it('builds an encoded evaluator-results export URL with typed filters', () => {
    expect(getPushEvaluatorResultsExportUrl('run/1', {
      severity: ' HIGH ',
    })).toBe(
      '/api/v1/push-evaluations/run%2F1/export?'
        + 'format=evaluator_results_csv&severity=HIGH',
    );
  });

  it('builds a filtered dashboard JSON download URL', () => {
    expect(getPushDashboardJsonUrl('run/1', {
      severity: ' HIGH ',
      reviewState: undefined,
    })).toBe(
      '/api/v1/push-evaluations/run%2F1/dashboard?severity=HIGH',
    );
  });

  it('builds a filtered human summary export URL', () => {
    const filters = {
      severity: ' HIGH ',
      reviewState: undefined,
    };
    expect(getPushHumanSummaryUrl('run/1', filters)).toBe(
      '/api/v1/push-evaluations/run%2F1'
        + '/export/summary?severity=HIGH',
    );
  });

  it('loads the canonical dashboard metric union', async () => {
    const response = { runId: 'run-1', metrics: [] };
    vi.mocked(api.get).mockResolvedValue({ data: response });
    await expect(getPushDashboard('run/1', {
      effectiveVerdict: ' BLOCK ',
      reviewState: undefined,
    })).resolves.toBe(response);
    expect(api.get).toHaveBeenCalledWith(
      '/push-evaluations/run%2F1/dashboard?effectiveVerdict=BLOCK',
    );
  });

  it('anchors a filtered dashboard to an existing snapshot token', async () => {
    const response = { runId: 'run-1', metrics: [] };
    vi.mocked(api.get).mockResolvedValue({ data: response });

    await expect(getPushDashboard(
      'run-1',
      { language: 'ru' },
      'opaque-snapshot-token',
    )).resolves.toBe(response);

    expect(api.get).toHaveBeenCalledWith(
      '/push-evaluations/run-1/dashboard?language=ru',
      {
        headers: {
          'X-Push-Snapshot-Token': 'opaque-snapshot-token',
        },
      },
    );
  });

  it('loads compatible-run trends from the project endpoint', async () => {
    const response = { projectId: 'project-1', points: [] };
    vi.mocked(api.get).mockResolvedValue({ data: response });
    await expect(getPushMetricTrends(
      'project/1',
      'batch_quality_score',
      '2026-07-01T00:00:00.000Z',
      '2026-07-29T00:00:00.000Z',
    )).resolves.toBe(response);
    expect(api.get).toHaveBeenCalledWith(
      '/projects/project%2F1/push-evaluations/trends?'
        + 'metricKey=batch_quality_score'
        + '&from=2026-07-01T00%3A00%3A00.000Z'
        + '&to=2026-07-29T00%3A00%3A00.000Z',
    );
  });

  it('downloads annotated CSV against the opaque snapshot header', async () => {
    const fetchMock = vi.fn().mockResolvedValue(new Response('a,b\n1,2', {
      status: 200,
      headers: {
        'Content-Type': 'text/csv',
        'Content-Disposition': 'attachment; filename="annotated.csv"',
      },
    }));
    vi.stubGlobal('fetch', fetchMock);

    const download = await downloadPushAnnotatedExport(
      'run/1',
      { severity: 'HIGH' },
      'opaque-token',
    );
    expect(download.filename).toBe('annotated.csv');
    expect(download.blob.size).toBeGreaterThan(0);
    expect(fetchMock).toHaveBeenCalledWith(
      '/api/v1/push-evaluations/run%2F1/export?'
        + 'format=annotated_csv&severity=HIGH',
      {
        headers: {
          Accept: 'text/csv',
          'X-Push-Snapshot-Token': 'opaque-token',
        },
      },
    );
  });

  it('downloads detailed evaluator CSV against the opaque snapshot header', async () => {
    const fetchMock = vi.fn().mockResolvedValue(new Response('a,b\n1,2', {
      status: 200,
      headers: {
        'Content-Type': 'text/csv',
        'Content-Disposition': 'attachment; filename="evaluator-results.csv"',
      },
    }));
    vi.stubGlobal('fetch', fetchMock);

    const download = await downloadPushEvaluatorResultsExport(
      'run/1',
      { severity: 'HIGH' },
      'opaque-token',
    );
    expect(download.filename).toBe('evaluator-results.csv');
    expect(download.blob.size).toBeGreaterThan(0);
    expect(fetchMock).toHaveBeenCalledWith(
      '/api/v1/push-evaluations/run%2F1/export?'
        + 'format=evaluator_results_csv&severity=HIGH',
      {
        headers: {
          Accept: 'text/csv',
          'X-Push-Snapshot-Token': 'opaque-token',
        },
      },
    );
  });

  it('downloads the original source CSV for a prior run', async () => {
    const fetchMock = vi.fn().mockResolvedValue(new Response(
      'user_id,title,description\nu-1,Hello,World\n',
      {
        status: 200,
        headers: {
          'Content-Type': 'text/csv',
          'Content-Disposition':
            "attachment; filename*=UTF-8''push-quality-source-run-1.csv",
        },
      },
    ));
    vi.stubGlobal('fetch', fetchMock);

    const download = await downloadPushSourceCsv('run/1');

    expect(download.filename).toBe('push-quality-source-run-1.csv');
    expect(download.blob.size).toBeGreaterThan(0);
    expect(fetchMock).toHaveBeenCalledWith(
      '/api/v1/push-evaluations/run%2F1/source',
      {
        headers: {
          Accept: 'text/csv',
        },
      },
    );
  });

  it('compares two project-scoped runs without client-side scoring', async () => {
    const response = { populationCompatibilityStatus: 'COMPATIBLE' };
    vi.mocked(api.get).mockResolvedValue({ data: response });
    await expect(comparePushEvaluationRuns(
      'project/1',
      'baseline/1',
      'candidate/1',
    )).resolves.toBe(response);
    expect(api.get).toHaveBeenCalledWith(
      '/projects/project%2F1/push-evaluations/compare?'
        + 'baselineRunId=baseline%2F1&candidateRunId=candidate%2F1',
    );
  });

  it('reviews against the authoritative review version', async () => {
    const detail = {
      runId: 'run-1',
      rowId: 'row-1',
      rowEvaluationId: 'evaluation-1',
      reviewVersion: 4,
    };
    const response = { reviewVersion: 5 };
    vi.mocked(api.post).mockResolvedValue({ data: response });

    await expect(reviewPushRow(
      detail as never,
      'ACCEPT_FINDING',
      'Подтверждено владельцем кампании',
      'finding-1',
    )).resolves.toBe(response);
    expect(api.post).toHaveBeenCalledWith(
      '/push-evaluations/run-1/rows/row-1'
        + '/evaluations/evaluation-1/review',
      {
        action: 'ACCEPT_FINDING',
        findingId: 'finding-1',
        reason: 'Подтверждено владельцем кампании',
        manualDraftHash: null,
      },
      { headers: { 'If-Match': '"push-review-4"' } },
    );
  });

  it('creates a corrected child from the exact revision and parent decision', async () => {
    const detail = {
      runId: 'run/1',
      rowId: 'row 1',
      rowEvaluationId: 'evaluation/1',
    };
    const response = {
      runId: 'child-1',
      runType: 'ROW_CORRECTION',
      status: 'VALIDATING',
    };
    vi.mocked(api.post).mockResolvedValue({ data: response });

    await expect(createCorrectedPushRun(
      detail as never,
      7,
      'Исправление готово к полной проверке',
      'corrected-run-key-1',
    )).resolves.toBe(response);
    expect(api.post).toHaveBeenCalledWith(
      '/push-evaluations/run%2F1/rows/row%201/corrected-runs',
      {
        rowEvaluationId: 'evaluation/1',
        reason: 'Исправление готово к полной проверке',
      },
      {
        headers: {
          'If-Match': '"7"',
          'Idempotency-Key': 'corrected-run-key-1',
        },
      },
    );
  });

  it('creates one corrected export selection with a stable key', async () => {
    const detail = {
      runId: 'run/1',
      rowId: 'row 1',
      rowEvaluationId: 'evaluation/1',
    };
    const response = { exportId: 'export-1', status: 'QUEUED' };
    vi.mocked(api.post).mockResolvedValue({ data: response });

    await expect(createCorrectedPushExport(
      detail as never,
      'corrected-export-key-1',
    )).resolves.toBe(response);
    expect(api.post).toHaveBeenCalledWith(
      '/push-evaluations/run%2F1/exports',
      {
        format: 'CORRECTED_CSV',
        selections: [{
          rowId: 'row 1',
          rowEvaluationId: 'evaluation/1',
        }],
      },
      { headers: { 'Idempotency-Key': 'corrected-export-key-1' } },
    );
  });

  it('loads export status and downloads it with the private token', async () => {
    const status = { exportId: 'export/1', status: 'COMPLETED' };
    vi.mocked(api.get).mockResolvedValue({ data: status });
    await expect(getPushExportStatus('run/1', 'export/1'))
      .resolves.toBe(status);
    expect(api.get).toHaveBeenCalledWith(
      '/push-evaluations/run%2F1/exports/export%2F1',
    );

    const fetchMock = vi.fn().mockResolvedValue(new Response('a,b\n1,2', {
      status: 200,
      headers: {
        'Content-Type': 'text/csv',
        'Content-Disposition': 'attachment; filename="corrected.csv"',
      },
    }));
    vi.stubGlobal('fetch', fetchMock);
    const result = await downloadPushExport(
      'run/1',
      'export/1',
      'download-token',
    );
    expect(result.filename).toBe('corrected.csv');
    expect(result.blob.size).toBeGreaterThan(0);
    expect(result.blob.type).toBe('text/csv');
    expect(fetchMock).toHaveBeenCalledWith(
      '/api/v1/push-evaluations/run%2F1/exports/export%2F1/download',
      {
        headers: {
          Accept: 'text/csv',
          'X-Export-Token': 'download-token',
        },
      },
    );
  });

  it('reads a historical score deep link through canonical v1', async () => {
    const score = {
      contractVersion: 'push-score-explanation-v1',
      runId: 'v1-score-run',
      totalScore: 61.5,
    };
    vi.mocked(api.get).mockResolvedValue({ data: score });

    await expect(getPushScoreExplanation('v1-score-run'))
      .resolves.toEqual(score);
    expect(api.get).toHaveBeenCalledWith(
      '/push-evaluations/v1-score-run/score-explanation',
    );
  });

  it('reads a corrected export status and download through canonical v1', async () => {
    const status = { exportId: 'export-3', status: 'COMPLETED' };
    vi.mocked(api.get).mockResolvedValue({ data: status });
    const fetchMock = vi.fn().mockResolvedValue(new Response('a,b\n3,4', {
        status: 200,
        headers: {
          'Content-Type': 'text/csv',
          'Content-Disposition': 'attachment; filename="corrected-v1.csv"',
        },
      }));
    vi.stubGlobal('fetch', fetchMock);

    await expect(getPushExportStatus('v1-export-run', 'export-3'))
      .resolves.toEqual(status);
    await expect(downloadPushExport(
      'v1-export-run',
      'export-3',
      'private-token',
    )).resolves.toEqual(expect.objectContaining({
      filename: 'corrected-v1.csv',
    }));
    expect(fetchMock.mock.calls.map(call => call[0])).toEqual([
      '/api/v1/push-evaluations/v1-export-run/exports/export-3/download',
    ]);
  });

  it('does not retry a document export through a retired transport route', async () => {
    const fetchMock = vi.fn().mockResolvedValue(new Response('summary', {
        status: 200,
        headers: {
          'Content-Type': 'text/plain',
          'Content-Disposition': 'attachment; filename="summary.txt"',
        },
      }));
    vi.stubGlobal('fetch', fetchMock);

    await expect(downloadPushDocumentExport(
      '/api/v1/push-evaluations/v1-document-run/export/summary?severity=HIGH',
      'snapshot-token',
      'text/plain',
    )).resolves.toEqual(expect.objectContaining({ filename: 'summary.txt' }));
    expect(fetchMock.mock.calls.map(call => call[0])).toEqual([
      '/api/v1/push-evaluations/v1-document-run/export/summary?severity=HIGH',
    ]);
  });

  it('routes an unknown historical comparison to canonical v1', async () => {
    const comparison = { populationCompatibilityStatus: 'COMPATIBLE' };
    vi.mocked(api.get).mockResolvedValue({ data: comparison });

    await expect(comparePushEvaluationRuns(
      'project-3',
      'baseline-3',
      'candidate-3',
    )).resolves.toEqual(comparison);
    expect(api.get).toHaveBeenCalledWith(
      '/projects/project-3/push-evaluations/compare?'
        + 'baselineRunId=baseline-3&candidateRunId=candidate-3',
    );
  });
});
