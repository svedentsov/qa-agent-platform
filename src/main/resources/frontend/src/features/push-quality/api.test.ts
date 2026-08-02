import { afterEach, describe, expect, it, vi } from 'vitest';
import { api } from '../../api';
import {
  abandonPushProfileDraft,
  cancelPushEvaluation,
  comparePushEvaluationRuns,
  createPushProfileDraft,
  createCorrectedPushExport,
  createCorrectedPushRun,
  createPushRowEvaluation,
  deletePushEvaluation,
  downloadPushAnnotatedExport,
  downloadPushExport,
  downloadPushSourceCsv,
  getPushAnnotatedExportUrl,
  getPushDashboard,
  getPushDashboardJsonUrl,
  getPushExportStatus,
  getPushEvaluationRows,
  getPushHumanSummaryUrl,
  getPushMetricTrends,
  getPushProfileBuilderCatalog,
  getPushProfileCalibrationJob,
  getPushProfileDraft,
  getPushProfileDraftPrompt,
  getPushProfileSyntheticPreviewCatalog,
  getPushRowDetail,
  getPushStructuredExportUrl,
  getTokenCosts,
  listPushProfileFamilies,
  listPushProfileVersions,
  listPushProfileCalibrationJobs,
  listPushEvaluationHistory,
  makeDefaultPushProfileVersion,
  publishPushProfileDraft,
  previewPushProfileDraft,
  rescorePushEvaluation,
  retirePushProfileVersion,
  reviewPushRow,
  retryPushEvaluation,
  retryPushRowEvaluation,
  startPushProfileCalibration,
  startPushProfileDevelopmentCheck,
  updatePushProfileDraft,
  updatePushProfileDraftPrompt,
  validatePushProfileDraft,
} from './api';
import type {
  PushProfileDraft,
  PushProfileForm,
} from './pushQualityApiContract.generated';

vi.mock('../../api', () => ({
  api: {
    get: vi.fn(),
    patch: vi.fn(),
    post: vi.fn(),
    put: vi.fn(),
    delete: vi.fn(),
  },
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
      .resolves.toBe(response);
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

  it('creates a full-batch rescore with an idempotency key', async () => {
    const response = {
      runId: 'child-run',
      parentRunId: 'parent/run',
      runType: 'FULL_RESCORE',
    };
    vi.mocked(api.post).mockResolvedValue({ data: response });

    await expect(rescorePushEvaluation('parent/run', 'rescore-key-1'))
      .resolves.toBe(response);
    expect(api.post).toHaveBeenCalledWith(
      '/push-evaluations/parent%2Frun/rescore',
      undefined,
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
      .resolves.toBe(response);
    expect(api.get).toHaveBeenCalledWith(
      '/projects/project%2F1/push-evaluations?page=2&size=20',
    );
  });

  it('loads the shared token cost configuration for token tooltips', async () => {
    const response = { inputCostPer1k: 0.001, outputCostPer1k: 0.003 };
    vi.mocked(api.get).mockResolvedValue({ data: response });

    await expect(getTokenCosts()).resolves.toBe(response);
    expect(api.get).toHaveBeenCalledWith('/tms/token-costs');
  });

  it('loads the project-scoped profile builder catalog', async () => {
    const response = { contractVersion: 'push-profile-builder-ui-v1' };
    vi.mocked(api.get).mockResolvedValue({ data: response });

    await expect(getPushProfileBuilderCatalog('project/1'))
      .resolves.toBe(response);
    expect(api.get).toHaveBeenCalledWith(
      '/projects/project%2F1/push-evaluation-profile-catalog',
    );
  });

  it('loads a bounded profile-family page with an explicit offset', async () => {
    vi.mocked(api.get).mockResolvedValue({ data: [] });

    await expect(listPushProfileFamilies('project/1', 200, 400))
      .resolves.toEqual([]);
    expect(api.get).toHaveBeenCalledWith(
      '/projects/project%2F1/push-evaluation-profile-families',
      { params: { limit: 200, offset: 400 } },
    );
  });

  it('creates a profile draft with idempotency and derives its strong etag', async () => {
    const form: PushProfileForm = {
      schemaVersion: 'push-profile-builder-form-v1',
      name: 'Profile',
      description: 'Description',
      presetCode: 'RECOMMENDED',
      scope: {
        campaignTypes: ['PROMO'],
        locales: ['ru-RU'],
        platforms: ['MOBILE'],
      },
      allowances: {
        emoji: true,
        exclamation: true,
        urgency: false,
      },
      checkStrictness: {
        claims: 'BALANCED',
        language: 'BALANCED',
        tone: 'BALANCED',
        verification: 'STRICT',
        remediation: 'CAREFUL',
      },
      decision: {
        weights: {
          claims: 30,
          language: 20,
          tone: 20,
          verification: 20,
          remediation: 10,
        },
        rowThreshold: 70,
        batchThreshold: 80,
        reaction: 'REVIEW',
        aiMode: 'ADVISORY',
      },
    };
    const draft: PushProfileDraft = {
      id: 'draft/1',
      projectId: 'project/1',
      profileFamilyId: 'family-1',
      baseProfileId: null,
      status: 'DRAFT',
      revision: 3,
      form,
      validationState: 'DIRTY',
      validationIssues: [],
      configFingerprint: null,
      createdBy: 'owner',
      createdAt: '2026-08-02T00:00:00Z',
      updatedBy: 'owner',
      updatedAt: '2026-08-02T00:00:00Z',
    };
    vi.mocked(api.post).mockResolvedValue({ data: draft });

    await expect(createPushProfileDraft(
      'project/1',
      'RECOMMENDED',
      'create-key-1',
    )).resolves.toEqual({
      draft,
      etag: '"push-profile-draft-3"',
    });
    expect(api.post).toHaveBeenCalledWith(
      '/projects/project%2F1/push-evaluation-profile-drafts',
      { presetCode: 'RECOMMENDED' },
      { headers: { 'Idempotency-Key': 'create-key-1' } },
    );

    await createPushProfileDraft(
      'project/1',
      'RECOMMENDED',
      'clone-key-1',
      'profile/1',
    );
    expect(api.post).toHaveBeenLastCalledWith(
      '/projects/project%2F1/push-evaluation-profile-drafts',
      { presetCode: 'RECOMMENDED', baseProfileId: 'profile/1' },
      { headers: { 'Idempotency-Key': 'clone-key-1' } },
    );

    vi.mocked(api.get).mockResolvedValue({ data: draft });
    await expect(getPushProfileDraft('project/1', 'draft/1'))
      .resolves.toEqual({ draft, etag: '"push-profile-draft-3"' });
    expect(api.get).toHaveBeenCalledWith(
      '/projects/project%2F1/push-evaluation-profile-drafts/draft%2F1',
    );
  });

  it('updates and validates a profile draft with concurrency headers', async () => {
    const draft = {
      revision: 4,
    } as PushProfileDraft;
    vi.mocked(api.patch).mockResolvedValue({ data: draft });
    vi.mocked(api.post).mockResolvedValue({ data: draft });
    const form = { schemaVersion: 'push-profile-builder-form-v1' } as PushProfileForm;

    await expect(updatePushProfileDraft(
      'project/1',
      'draft/1',
      '"push-profile-draft-3"',
      form,
    )).resolves.toEqual({ draft, etag: '"push-profile-draft-4"' });
    expect(api.patch).toHaveBeenCalledWith(
      '/projects/project%2F1/push-evaluation-profile-drafts/draft%2F1',
      { form },
      { headers: { 'If-Match': '"push-profile-draft-3"' } },
    );

    await expect(validatePushProfileDraft(
      'project/1',
      'draft/1',
      '"push-profile-draft-4"',
      'validate-key-1',
    )).resolves.toEqual({ draft, etag: '"push-profile-draft-4"' });
    expect(api.post).toHaveBeenCalledWith(
      '/projects/project%2F1/push-evaluation-profile-drafts/draft%2F1/validate',
      undefined,
      {
        headers: {
          'If-Match': '"push-profile-draft-4"',
          'Idempotency-Key': 'validate-key-1',
        },
      },
    );
  });

  it('abandons a draft without deleting its auditable resource', async () => {
    const draft = {
      id: 'draft/1',
      revision: 5,
      status: 'ABANDONED',
    } as PushProfileDraft;
    vi.mocked(api.post).mockResolvedValue({ data: draft });

    await expect(abandonPushProfileDraft(
      'project/1',
      'draft/1',
      '"push-profile-draft-4"',
      'abandon-key-1',
    )).resolves.toEqual({
      draft,
      etag: '"push-profile-draft-5"',
    });
    expect(api.post).toHaveBeenCalledWith(
      '/projects/project%2F1/push-evaluation-profile-drafts/draft%2F1/abandon',
      undefined,
      {
        headers: {
          'If-Match': '"push-profile-draft-4"',
          'Idempotency-Key': 'abandon-key-1',
        },
      },
    );
  });

  it('loads and updates one raw prompt through its separate typed endpoint', async () => {
    const prompt = {
      draftId: 'draft/1',
      taskType: 'CLAIM_EXTRACT',
      draftRevision: 5,
      promptText: 'Проверь {{title}}.',
    } as never;
    vi.mocked(api.get).mockResolvedValue({ data: prompt });
    vi.mocked(api.put).mockResolvedValue({ data: prompt });

    await expect(getPushProfileDraftPrompt(
      'project/1',
      'draft/1',
      'CLAIM_EXTRACT',
    )).resolves.toEqual({
      prompt,
      etag: '"push-profile-draft-5"',
    });
    expect(api.get).toHaveBeenCalledWith(
      '/projects/project%2F1/push-evaluation-profile-drafts/draft%2F1'
        + '/semantic-tasks/CLAIM_EXTRACT/prompt',
    );

    await expect(updatePushProfileDraftPrompt(
      'project/1',
      'draft/1',
      'CLAIM_EXTRACT',
      '"push-profile-draft-4"',
      'Проверь {{title}}.',
    )).resolves.toEqual({
      prompt,
      etag: '"push-profile-draft-5"',
    });
    expect(api.put).toHaveBeenCalledWith(
      '/projects/project%2F1/push-evaluation-profile-drafts/draft%2F1'
        + '/semantic-tasks/CLAIM_EXTRACT/prompt',
      { promptText: 'Проверь {{title}}.' },
      { headers: { 'If-Match': '"push-profile-draft-4"' } },
    );
  });

  it('starts and reloads durable prompt checks through typed endpoints', async () => {
    const job = {
      id: 'calibration/1',
      taskType: 'CLAIM_EXTRACT',
      status: 'QUEUED',
      completed: 0,
      total: 20,
    } as never;
    vi.mocked(api.post).mockResolvedValue({ data: job });
    vi.mocked(api.get).mockResolvedValue({ data: [job] });

    await expect(startPushProfileDevelopmentCheck(
      'project/1',
      'draft/1',
      'CLAIM_EXTRACT',
      'development-key-1',
    )).resolves.toBe(job);
    expect(api.post).toHaveBeenLastCalledWith(
      '/projects/project%2F1/push-evaluation-profile-drafts/draft%2F1'
        + '/development-checks',
      { taskType: 'CLAIM_EXTRACT' },
      { headers: { 'Idempotency-Key': 'development-key-1' } },
    );

    await expect(startPushProfileCalibration(
      'project/1',
      'draft/1',
      'CLAIM_EXTRACT',
      'acceptance-key-1',
    )).resolves.toBe(job);
    expect(api.post).toHaveBeenLastCalledWith(
      '/projects/project%2F1/push-evaluation-profile-drafts/draft%2F1'
        + '/calibrations',
      { taskType: 'CLAIM_EXTRACT' },
      { headers: { 'Idempotency-Key': 'acceptance-key-1' } },
    );

    await expect(listPushProfileCalibrationJobs(
      'project/1',
      'draft/1',
      'CLAIM_EXTRACT',
    )).resolves.toEqual([job]);
    expect(api.get).toHaveBeenLastCalledWith(
      '/projects/project%2F1/push-evaluation-profile-drafts/draft%2F1'
        + '/calibrations',
      { params: { taskType: 'CLAIM_EXTRACT' } },
    );

    vi.mocked(api.get).mockResolvedValue({ data: job });
    await expect(getPushProfileCalibrationJob(
      'project/1',
      'draft/1',
      'calibration/1',
    )).resolves.toBe(job);
    expect(api.get).toHaveBeenLastCalledWith(
      '/projects/project%2F1/push-evaluation-profile-drafts/draft%2F1'
        + '/calibrations/calibration%2F1',
    );
  });

  it('loads synthetic examples and submits a private preview with fences', async () => {
    const catalog = {
      catalogVersion: 'push-profile-preview-catalog-v1',
      examples: [],
    } as never;
    const preview = {
      id: 'preview/1',
      mode: 'PRIVATE',
      score: 72,
    } as never;
    vi.mocked(api.get).mockResolvedValue({ data: catalog });
    vi.mocked(api.post).mockResolvedValue({ data: preview });

    await expect(getPushProfileSyntheticPreviewCatalog(
      'project/1',
      'draft/1',
    )).resolves.toBe(catalog);
    expect(api.get).toHaveBeenCalledWith(
      '/projects/project%2F1/push-evaluation-profile-drafts/draft%2F1'
        + '/preview-examples',
    );

    await expect(previewPushProfileDraft(
      'project/1',
      'draft/1',
      '"push-profile-draft-5"',
      'preview-key-1',
      {
        mode: 'PRIVATE',
        title: 'Заголовок',
        description: 'Описание',
      },
    )).resolves.toBe(preview);
    expect(api.post).toHaveBeenCalledWith(
      '/projects/project%2F1/push-evaluation-profile-drafts/draft%2F1/preview',
      {
        mode: 'PRIVATE',
        title: 'Заголовок',
        description: 'Описание',
      },
      {
        headers: {
          'If-Match': '"push-profile-draft-5"',
          'Idempotency-Key': 'preview-key-1',
        },
      },
    );
  });

  it('uses immutable profile lifecycle endpoints with concurrency and idempotency', async () => {
    const version = {
      profileFamilyId: 'family/1',
      profileId: 'profile-1',
      version: 2,
      availabilityStatus: 'PUBLISHED',
    } as never;
    vi.mocked(api.get).mockResolvedValue({ data: [version] });
    vi.mocked(api.post).mockResolvedValue({ data: version });

    await expect(listPushProfileVersions('project/1', 'family/1', 25, 50))
      .resolves.toEqual([version]);
    expect(api.get).toHaveBeenCalledWith(
      '/projects/project%2F1/push-evaluation-profile-families/family%2F1/versions',
      { params: { limit: 25, offset: 50 } },
    );

    await expect(publishPushProfileDraft(
      'project/1',
      'draft/1',
      '"push-profile-draft-7"',
      'publish-key-1',
    )).resolves.toBe(version);
    expect(api.post).toHaveBeenCalledWith(
      '/projects/project%2F1/push-evaluation-profile-drafts/draft%2F1/publish',
      undefined,
      {
        headers: {
          'If-Match': '"push-profile-draft-7"',
          'Idempotency-Key': 'publish-key-1',
        },
      },
    );

    await expect(makeDefaultPushProfileVersion(
      'project/1',
      'family/1',
      2,
      'default-key-1',
    )).resolves.toBe(version);
    expect(api.post).toHaveBeenCalledWith(
      '/projects/project%2F1/push-evaluation-profile-families/family%2F1'
        + '/versions/2/make-default',
      undefined,
      { headers: { 'Idempotency-Key': 'default-key-1' } },
    );

    await expect(retirePushProfileVersion(
      'project/1',
      'family/1',
      2,
      'SUPERSEDED',
      'retire-key-1',
    )).resolves.toBe(version);
    expect(api.post).toHaveBeenCalledWith(
      '/projects/project%2F1/push-evaluation-profile-families/family%2F1'
        + '/versions/2/retire',
      { reasonCode: 'SUPERSEDED' },
      { headers: { 'Idempotency-Key': 'retire-key-1' } },
    );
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
      .resolves.toEqual(response);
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

  it('builds a filtered dashboard JSON download URL', () => {
    expect(getPushDashboardJsonUrl('run/1', {
      severity: ' HIGH ',
      reviewState: undefined,
    })).toBe(
      '/api/v1/push-evaluations/run%2F1/dashboard?severity=HIGH',
    );
  });

  it('builds filtered structured and human summary export URLs', () => {
    const filters = {
      severity: ' HIGH ',
      reviewState: undefined,
    };
    expect(getPushStructuredExportUrl('run/1', filters)).toBe(
      '/api/v1/push-evaluations/run%2F1'
        + '/export/structured-remediations?severity=HIGH',
    );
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
});
