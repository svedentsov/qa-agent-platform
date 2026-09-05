import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import {
  act, cleanup, fireEvent, render, screen, waitFor, within,
} from '@testing-library/react';
import { afterEach, beforeEach, expect, vi } from 'vitest';
import { RouterProvider, useRouter } from '../../hooks/useRouter';
import { createQueryClient } from '../../queryClient';
import { useTestCasesStore } from '../tms/useTestCasesStore';
import * as testCaseApi from '../tms/api/testCaseApi';
import * as pushApi from './api';
import * as pushEvaluatorApi from './pushEvaluatorApi';
import * as pushGlobalEvaluatorApi from './pushGlobalEvaluatorApi';
import { PUSH_HISTORY_LLM_TELEMETRY_FIXTURE } from './pushQualityHistoryTelemetry.testFixture';
import {
  MAPPING_REQUIRED_ERRORS,
  MAPPING_REQUIRED_V2_PREFLIGHT,
  READY_V2_PREFLIGHT,
} from './pushQualityV2.testFixtures';
import { PushQualityPage } from './PushQualityPage';
import { matchPushQualityRunRoute } from './pushQualityRunRoute';
import type {
  PushEvaluationHistoryItem,
  PushEvaluationResponse,
  PushEvaluationRow,
  PushRowDetail,
} from './types';

const confirmActionMock = vi.hoisted(() => vi.fn());
vi.mock('@/components/confirmation/confirmAction', () => ({
  confirmAction: confirmActionMock,
}));
vi.mock('../tms/api/testCaseApi', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../tms/api/testCaseApi')>()),
  getProjects: vi.fn(),
}));

vi.mock('./api', () => ({
  cancelPushEvaluation: vi.fn(),
  comparePushEvaluationRuns: vi.fn(),
  deletePushEvaluation: vi.fn(),
  downloadPushAnnotatedExport: vi.fn(),
  downloadPushDocumentExport: vi.fn(),
  downloadPushSourceCsv: vi.fn(),
  getPushAnnotatedExportUrl: (
    runId: string,
    filters: Record<string, string> = {},
  ) => {
    const query = new URLSearchParams({
      format: 'annotated_csv',
      ...filters,
    });
    return `/api/v1/push-evaluations/${runId}/export?${query}`;
  },
  getPushDashboardJsonUrl: (
    runId: string,
    filters: Record<string, string> = {},
  ) => {
    const query = new URLSearchParams(filters);
    return `/api/v1/push-evaluations/${runId}/dashboard?${query}`;
  },
  getPushHumanSummaryUrl: (
    runId: string,
    filters: Record<string, string> = {},
  ) => {
    const query = new URLSearchParams(filters);
    return `/api/v1/push-evaluations/${runId}/export/summary?${query}`;
  },
  getPushDashboard: vi.fn(),
  getPushEvaluationDraftPreview: vi.fn(),
  getPushEvaluationRows: vi.fn(),
  getPushEvaluatorResultsSummary: vi.fn(),
  getPushScoreExplanation: vi.fn(),
  getPushSemanticExchange: vi.fn(),
  getPushEvaluationStatus: vi.fn(),
  getPushMetricTrends: vi.fn(),
  getPushRowDetail: vi.fn(),
  getTokenCosts: vi.fn(),
  listPushEvaluationHistory: vi.fn(),
  listPushEvaluationHistoryAcrossProjects: vi.fn(),
  listPushEvaluationProjects: vi.fn(),
  listPushEvaluationProfiles: vi.fn(),
  listPushEvaluationRescoreProfiles: vi.fn(),
  pausePushEvaluation: vi.fn(),
  rescorePushEvaluation: vi.fn(),
  resumePushEvaluation: vi.fn(),
  retryPushEvaluation: vi.fn(),
  startPushEvaluation: vi.fn(),
  replacePushEvaluationSource: vi.fn(),
  updatePushEvaluationMetadata: vi.fn(),
  uploadPushEvaluationCsv: vi.fn(),
}));
vi.mock('./pushEvaluatorApi', async (importOriginal) => ({
  ...(await importOriginal<typeof import('./pushEvaluatorApi')>()),
  listPushEvaluators: vi.fn(),
}));
vi.mock('./pushGlobalEvaluatorApi', async (importOriginal) => ({
  ...(await importOriginal<typeof import('./pushGlobalEvaluatorApi')>()),
  listGlobalPushEvaluators: vi.fn(),
}));

const project = {
  id: '10000000-0000-0000-0000-000000000001',
  name: 'Mobile campaigns',
  status: 'ACTIVE',
  createdBy: 'owner',
  createdAt: '2026-07-28T00:00:00Z',
  updatedAt: '2026-07-28T00:00:00Z',
  totalTestCases: 0,
  activeTestCases: 0,
  draftTestCases: 0,
} as const;

const secondProject = {
  ...project,
  id: '10000000-0000-0000-0000-000000000002',
  name: 'Desktop campaigns',
} as const;

const draft: PushEvaluationResponse = {
  runId: '20000000-0000-0000-0000-000000000001',
  projectId: project.id,
  status: 'UPLOADED',
  evaluationStarted: false,
  startedAt: null,
  sourceSha256: 'a'.repeat(64),
  auditName: 'pushes.csv',
  auditDescription: null,
  sourceState: 'AVAILABLE',
  retentionDeadline: '2026-08-04T00:00:00Z',
  preflight: READY_V2_PREFLIGHT,
  preflightErrors: [],
  schemaReady: true,
  startAllowed: true,
  allowedActions: ['START'],
  progress: 0,
  totalRows: 1,
  processedRows: 0,
  partialFailure: false,
  partialFailureCount: 0,
  totalScore: null,
  verdict: null,
  decisionVersion: 0,
  runType: 'INITIAL',
  parentRunId: null,
  rootRunId: null,
  failureCode: null,
  job: null,
  timeline: [],
  createdAt: '2026-07-28T00:00:00Z',
  uploadedAt: '2026-07-28T00:00:00Z',
  updatedAt: '2026-07-28T00:00:00Z',
  completedAt: null,
  etag: '"push-draft-1"',
  statusUrl: '/api/v1/push-evaluations/20000000-0000-0000-0000-000000000001',
  startUrl: '/api/v1/push-evaluations/20000000-0000-0000-0000-000000000001/start',
  rowsUrl: '/api/v1/push-evaluations/20000000-0000-0000-0000-000000000001/rows',
  cancelUrl: '/api/v1/push-evaluations/20000000-0000-0000-0000-000000000001/cancel',
  retryUrl: '/api/v1/push-evaluations/20000000-0000-0000-0000-000000000001/retry',
  rescoreUrl: '/api/v1/push-evaluations/20000000-0000-0000-0000-000000000001/rescore',
};

const started: PushEvaluationResponse = {
  ...draft,
  status: 'VALIDATING',
  evaluationStarted: true,
  startedAt: '2026-07-28T00:01:00Z',
  allowedActions: ['CANCEL'],
  evaluatorPlan: {
    profileId: '30000000-0000-0000-0000-000000000001',
    profileFamilyId: '30000000-0000-0000-0000-000000000011',
    profileVersion: 1,
    publicationVersion: 'publication-1',
    executionPlanDigest: 'd'.repeat(64),
    bindings: [{
      evaluatorCode: 'TOV_TITLE_LENGTH',
      evaluatorVersionId: '30000000-0000-0000-0000-000000000021',
      evaluatorVersion: 1,
      familyCode: 'TONE_OF_VOICE',
      taskType: 'DETERMINISTIC',
    }],
  },
};

const mappingRequiredDraft: PushEvaluationResponse = {
  ...draft,
  preflight: MAPPING_REQUIRED_V2_PREFLIGHT,
  preflightErrors: MAPPING_REQUIRED_ERRORS,
  schemaReady: false,
  startAllowed: false,
  allowedActions: ['CANCEL'],
};

const retryable: PushEvaluationResponse = {
  ...started,
  status: 'EVALUATING',
  progress: 1 / 3,
  totalRows: 3,
  processedRows: 1,
  partialFailure: true,
  partialFailureCount: 1,
  failureCode: 'DETERMINISTIC_TIMEOUT',
  allowedActions: ['RETRY', 'CANCEL'],
  job: {
    status: 'RETRY_WAIT',
    checkpointRowNumber: 1,
    attemptCount: 2,
    nextAttemptAt: '2026-07-28T00:03:00Z',
    failureCode: 'DETERMINISTIC_TIMEOUT',
  },
  timeline: [{
    sequenceNumber: 1,
    previousStatus: 'VALIDATING',
    newStatus: 'EVALUATING',
    reasonCode: 'VALIDATION_COMPLETED',
    occurredAt: '2026-07-28T00:02:00Z',
  }],
};

const cancelled: PushEvaluationResponse = {
  ...retryable,
  status: 'CANCELLED',
  allowedActions: ['RESCORE'],
  job: {
    ...retryable.job!,
    status: 'CANCELLED',
    nextAttemptAt: null,
  },
};

const completed: PushEvaluationResponse = {
  ...started,
  status: 'COMPLETED',
  progress: 1,
  totalRows: 1,
  processedRows: 1,
  allowedActions: [],
  totalScore: 72,
  verdict: 'REVIEW',
  completedAt: '2026-07-28T00:05:00Z',
};

const sourceRow: PushEvaluationRow = {
  rowId: '40000000-0000-0000-0000-000000000001',
  rowNumber: 7,
  systemVerdict: 'REVIEW',
  effectiveVerdict: 'BLOCK',
  qualityScore: 42,
  maxSeverity: 'CRITICAL',
  requiresHumanReview: true,
  clusterId: null,
  clusterSize: 0,
  semanticNearDuplicate: false,
  semanticState: 'COMPLETED',
  reviewState: 'PENDING',
  sourceState: 'AVAILABLE',
  contentVisibility: 'FULL',
  id: 'user-19af',
  content: {
    title: 'Скидка на выбранный товар',
    description: 'Проверьте условия предложения в приложении',
    insightTitle: 'Интерес к выбранному товару',
    insightDescription: 'Пользователь регулярно открывает карточку товара',
  },
  rowVersion: 2,
  reviewVersion: 1,
  initialRowEvaluationId: '50000000-0000-0000-0000-000000000001',
  latestRowEvaluationId: '50000000-0000-0000-0000-000000000002',
  latestRevisionNumber: 2,
  latestRevisionStatus: 'COMPLETED',
  inputTokens: 1_200,
  outputTokens: 300,
  processingDurationMillis: 65_000,
  completedChecks: 51,
  totalChecks: 51,
  updatedAt: '2026-07-28T00:05:00Z',
  detailUrl: `${draft.rowsUrl}/40000000-0000-0000-0000-000000000001`,
};

const sourceRowsPage = {
  runId: completed.runId,
  page: 0,
  size: 20,
  totalItems: 1,
  totalPages: 1,
  runDecisionVersion: 3,
  reviewCutoff: '2026-07-28T00:05:00Z',
  dataWatermark: '2026-07-28T00:05:00Z',
  filtersFingerprint: 'filters-source',
  appliedFilters: {},
  snapshotTokenHashReference: null,
  isCurrent: true,
  items: [sourceRow],
};

const sourceRowDetail: PushRowDetail = {
  runId: draft.runId,
  rowId: sourceRow.rowId,
  rowEvaluationId: sourceRow.latestRowEvaluationId!,
  revisionNumber: 2,
  trigger: 'EDITED_CONTENT',
  evaluationStatus: 'COMPLETED',
  contributesToBatchVerdict: true,
  rowVersion: 2,
  etag: '"push-row-2"',
  reviewVersion: 1,
  semanticCachePolicy: 'ALLOW_REUSE',
  cacheStatus: 'MISS',
  semanticExecutionRef: null,
  rowNumber: 7,
  id: 'user-19af',
  contentHash: 'c'.repeat(64),
  sourceState: 'AVAILABLE',
  contentVisibility: 'FULL',
  systemVerdict: 'REVIEW',
  effectiveVerdict: 'BLOCK',
  qualityScore: 42,
  maxSeverity: 'CRITICAL',
  requiresManualReview: true,
  semanticState: 'COMPLETED',
  semanticStages: [],
  reviewState: 'OPEN',
  content: {
    title: 'Скидка на выбранный товар',
    description: 'Проверьте условия предложения в приложении',
    insightTitle: 'Интерес к выбранному товару',
    insightDescription: 'Пользователь регулярно открывает карточку товара',
  },
  displayMetrics: {},
  dimensions: {},
  findings: [],
  corpus: {
    status: 'AVAILABLE',
    basisRunId: null,
    duplicateType: null,
    clusterId: null,
    clusterSize: 0,
    semanticNearDuplicate: false,
    canonicalForBatchVerdict: true,
  },
  lineage: {
    initialRowEvaluationId: sourceRow.initialRowEvaluationId,
    latestRowEvaluationId: sourceRow.latestRowEvaluationId,
    profileVersion: '1',
    ruleVersion: 'rules-v1',
    promptVersion: null,
    rubricVersion: null,
    modelCapabilityProfileVersion: null,
    modelFingerprint: null,
    sourceSha256: 'a'.repeat(64),
    configFingerprint: 'b'.repeat(64),
    evaluatedAt: '2026-07-28T00:05:00Z',
  },
  revisionHistory: [],
  allowedActions: [],
};

const historyItem: PushEvaluationHistoryItem = {
  runId: '20000000-0000-0000-0000-000000000099',
  sourceSha256: 'f'.repeat(64),
  sourceFilename: 'push-quality-3fc25d05-26ab-441e-becb-5269cec696da-annotated.csv',
  auditName: 'Проверка push-контента',
  auditDescription: null,
  sourceState: 'AVAILABLE',
  status: 'COMPLETED',
  progress: 1,
  totalRows: 12,
  processedRows: 12,
  completedChecks: 612,
  totalChecks: 612,
  ...PUSH_HISTORY_LLM_TELEMETRY_FIXTURE,
  durationMillis: 80_000,
  totalScore: 91.5,
  verdict: 'PASS',
  runType: 'INITIAL',
  createdAt: '2026-07-27T12:00:00Z',
  startedAt: '2026-07-27T12:00:01Z',
  updatedAt: '2026-07-27T12:01:00Z',
  completedAt: '2026-07-27T12:01:00Z',
  statusUrl: '/api/v1/push-evaluations/'
    + '20000000-0000-0000-0000-000000000099',
  resultUrl: '/ai-agent-testing/push-quality/'
    + '20000000-0000-0000-0000-000000000099',
};

const renderPage = (
  initialRunId?: string,
  queryStaleTime?: number,
  keepPreviousData?: boolean,
  existingClient?: QueryClient,
) => {
  const client = existingClient ?? createQueryClient({
    defaultOptions: {
      queries: {
        retry: false,
        ...(queryStaleTime === undefined
          ? {}
          : { staleTime: queryStaleTime }),
        ...(keepPreviousData === undefined
          ? {}
          : {
            placeholderData: keepPreviousData
              ? (previousData: unknown) => previousData
              : undefined,
          }),
      },
      mutations: { retry: false },
    },
  });
  const page = (runId?: string) => (
    <RouterProvider>
      <QueryClientProvider client={client}>
        <RouteAwarePushQualityPage requestedRunId={runId} />
      </QueryClientProvider>
    </RouterProvider>
  );
  const view = render(page(initialRunId));
  return Object.assign(view, {
    rerenderRun: (runId?: string) => view.rerender(page(runId)),
    queryClient: client,
  });
};

const RouteAwarePushQualityPage = ({
  requestedRunId,
}: { requestedRunId?: string }) => {
  const { pathname } = useRouter();
  const routeRunId = matchPushQualityRunRoute(pathname)?.runId;
  return <PushQualityPage initialRunId={requestedRunId ?? routeRunId} />;
};

const openRunTab = async (
  name:
    | 'Обзор'
    | 'Расчёт оценки'
    | 'Строки файла'
    | 'Сравнение',
) => {
  fireEvent.click(await screen.findByRole('link', { name }));
};

const waitForUploadReady = async () => {
  const newAuditButton = screen.queryByRole('button', {
    name: 'Новый аудит',
  }) as HTMLButtonElement | null;
  if (newAuditButton) {
    await waitFor(() => expect(newAuditButton.disabled).toBe(false));
    fireEvent.click(newAuditButton);
  }
  const uploadButton = await screen.findByRole('button', {
    name: 'Выбрать CSV или XLSX',
  });
  await waitFor(() => expect(
    (uploadButton as HTMLButtonElement).disabled,
  ).toBe(false));
};

beforeEach(() => {
  window.sessionStorage.clear();
  confirmActionMock.mockReset();
  localStorage.removeItem('table-settings-push-quality-history');
  localStorage.removeItem('table-settings-push-quality-source-rows');
  localStorage.removeItem('table-settings-push-quality-source-rows-v2');
  localStorage.removeItem('push-quality-run-summary-rail-width-v1');
  window.history.replaceState({}, '', '/ai-agent-testing/push-quality/audits');
  useTestCasesStore.getState().setSelectedProjectId(null);
  vi.mocked(pushApi.listPushEvaluationProjects).mockResolvedValue([project]);
  vi.mocked(pushEvaluatorApi.listPushEvaluators).mockResolvedValue({
    items: [{
      evaluatorCode: 'TOV_TITLE_LENGTH',
      label: 'TOV_TITLE_LENGTH',
    }],
  } as Awaited<ReturnType<typeof pushEvaluatorApi.listPushEvaluators>>);
  vi.mocked(pushGlobalEvaluatorApi.listGlobalPushEvaluators).mockResolvedValue({
    evaluators: [{
      evaluatorCode: 'TOV_TITLE_LENGTH',
      label: 'Длина заголовка',
    }],
  } as Awaited<ReturnType<
    typeof pushGlobalEvaluatorApi.listGlobalPushEvaluators
  >>);
  vi.mocked(testCaseApi.getProjects).mockImplementation(async () => (
    await pushApi.listPushEvaluationProjects()
  ) as Awaited<ReturnType<typeof testCaseApi.getProjects>>);
  vi.mocked(pushApi.getTokenCosts).mockResolvedValue({
    inputCostPer1k: 0.001,
    outputCostPer1k: 0.003,
  });
  vi.mocked(pushApi.getPushEvaluatorResultsSummary).mockResolvedValue({
    runId: completed.runId,
    totalRows: completed.totalRows,
    totalEvaluators: 0,
    blockedRowsCompleteness: 'UNAVAILABLE',
    items: [],
  });
  vi.mocked(pushApi.listPushEvaluationHistory).mockResolvedValue({
    projectId: project.id,
    page: 0,
    size: 50,
    totalItems: 1,
    totalPages: 1,
    items: [historyItem],
  });
  vi.mocked(pushApi.listPushEvaluationHistoryAcrossProjects).mockResolvedValue({
    projectId: 'all',
    page: 0,
    size: 50,
    totalItems: 1,
    totalPages: 1,
    failedProjectIds: [],
    items: [{
      ...historyItem,
      projectId: project.id,
      projectName: project.name,
    }],
  });
  vi.mocked(pushApi.getPushScoreExplanation).mockResolvedValue({
    contractVersion: 'push-score-explanation-v1',
    runId: completed.runId,
    projectId: project.id,
    runStatus: 'COMPLETED',
    totalScore: 72,
    recomputedTotalScore: 72,
    totalsMatch: true,
    verdict: 'REVIEW',
    formulaCode: 'AVERAGE_INCLUDED_ROW_SOFT_SCORE',
    roundingScale: 3,
    roundingMode: 'HALF_UP',
    scoreSum: 72,
    includedRowCount: 1,
    excludedRowCount: 0,
    totalRowCount: 1,
    partialFailureCount: 0,
    minimumRowScore: 72,
    maximumRowScore: 72,
    verdicts: [
      { verdict: 'PASS', rowCount: 0 },
      { verdict: 'WARN', rowCount: 0 },
      { verdict: 'REVIEW', rowCount: 1 },
      { verdict: 'BLOCK', rowCount: 0 },
    ],
    dimensions: [{
      code: 'clarity',
      weightPercent: 25,
      averageScore: 80,
      averageContribution: 20,
    }],
    scoreDefinitionVersion: 'push-soft-score-v2',
    thresholdVersion: 'push-verdict-thresholds-v1',
    hardGatePolicyVersion: 'push-hard-gate-policy-v1',
    versionsConsistent: true,
    semanticUsage: {
      attemptCount: 1,
      completedAttemptCount: 1,
      inputTokens: 42,
      outputTokens: 12,
      latencyMillis: 125,
    },
    llmTraceAccess: true,
    numericScore: null,
  });
  vi.mocked(pushApi.listPushEvaluationProfiles).mockResolvedValue([{
    id: '30000000-0000-0000-0000-000000000001',
    profileFamilyId: '30000000-0000-0000-0000-000000000011',
    name: 'Default mobile quality',
    version: 1,
    defaultProfile: true,
    aiMode: 'ADVISORY',
    apiVersion: 'v1',
  }]);
  vi.mocked(pushApi.listPushEvaluationRescoreProfiles).mockResolvedValue([
    {
      id: '30000000-0000-0000-0000-000000000001',
      profileFamilyId: '30000000-0000-0000-0000-000000000011',
      name: 'Default mobile quality',
      version: 1,
      defaultProfile: true,
      aiMode: 'ADVISORY',
      apiVersion: 'v1',
    },
    {
      id: '30000000-0000-0000-0000-000000000002',
      profileFamilyId: '30000000-0000-0000-0000-000000000012',
      name: 'Strict mobile quality',
      version: 4,
      defaultProfile: false,
      aiMode: 'DECISION',
      apiVersion: 'v1',
    },
  ]);
  vi.mocked(pushApi.uploadPushEvaluationCsv).mockImplementation(
    async (_projectId, file) => ({
      ...draft,
      sourceFilename: file.name,
      auditName: file.name,
    }),
  );
  vi.mocked(pushApi.replacePushEvaluationSource).mockImplementation(
    async (runId, file) => ({
      ...draft,
      runId,
      sourceFilename: file.name,
      etag: '"push-draft-replaced"',
    }),
  );
  vi.mocked(pushApi.updatePushEvaluationMetadata).mockImplementation(
    async (runId, metadata) => ({
      ...draft,
      runId,
      auditName: metadata.auditName,
      auditDescription: metadata.auditDescription ?? null,
      etag: '"push-draft-metadata"',
    }),
  );
  vi.mocked(pushApi.downloadPushSourceCsv).mockResolvedValue({
    blob: new Blob(['user_id,title,description\nu-1,Hello,World\n'], {
      type: 'text/csv',
    }),
    filename: `push-quality-source-${historyItem.runId}.csv`,
  });
  vi.mocked(pushApi.deletePushEvaluation).mockResolvedValue(undefined);
  vi.mocked(pushApi.startPushEvaluation).mockResolvedValue(started);
  vi.mocked(pushApi.cancelPushEvaluation).mockResolvedValue(cancelled);
  vi.mocked(pushApi.pausePushEvaluation).mockResolvedValue({
    ...retryable,
    allowedActions: ['RESUME', 'CANCEL'],
    job: {
      ...retryable.job!,
      status: 'CLAIMED',
      pauseRequestedAt: '2026-07-28T00:03:30Z',
    },
  });
  vi.mocked(pushApi.resumePushEvaluation).mockResolvedValue({
    ...retryable,
    allowedActions: ['PAUSE', 'CANCEL'],
    job: {
      ...retryable.job!,
      status: 'QUEUED',
      pauseRequestedAt: null,
    },
  });
  vi.mocked(pushApi.rescorePushEvaluation).mockResolvedValue({
    ...started,
    runId: '20000000-0000-0000-0000-000000000002',
    runType: 'FULL_RESCORE',
    parentRunId: draft.runId,
    rootRunId: draft.runId,
    statusUrl: '/api/v1/push-evaluations/'
      + '20000000-0000-0000-0000-000000000002',
    startUrl: '/api/v1/push-evaluations/'
      + '20000000-0000-0000-0000-000000000002/start',
    rowsUrl: '/api/v1/push-evaluations/'
      + '20000000-0000-0000-0000-000000000002/rows',
    cancelUrl: '/api/v1/push-evaluations/'
      + '20000000-0000-0000-0000-000000000002/cancel',
    retryUrl: '/api/v1/push-evaluations/'
      + '20000000-0000-0000-0000-000000000002/retry',
    rescoreUrl: '/api/v1/push-evaluations/'
      + '20000000-0000-0000-0000-000000000002/rescore',
  });
  vi.mocked(pushApi.retryPushEvaluation).mockResolvedValue({
    runId: draft.runId,
    command: 'RETRY_TECHNICAL_FAILURE',
    runStatus: 'EVALUATING',
    jobStatus: 'QUEUED',
    checkpointRowNumber: 1,
    reasonCode: 'TECHNICAL_RETRY_QUEUED',
    occurredAt: '2026-07-28T00:04:00Z',
    statusUrl: draft.statusUrl,
  });
  vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue(started);
  vi.mocked(pushApi.getPushEvaluationDraftPreview).mockResolvedValue(
    draft.preflight,
  );
  vi.mocked(pushApi.getPushRowDetail).mockResolvedValue(sourceRowDetail);
  vi.mocked(pushApi.getPushEvaluationRows).mockResolvedValue({
    runId: draft.runId,
    page: 0,
    size: 50,
    totalItems: 0,
    totalPages: 0,
    runDecisionVersion: 1,
    reviewCutoff: '2026-07-28T00:05:00Z',
    dataWatermark: '2026-07-28T00:05:00Z',
    filtersFingerprint: 'filters-1',
    appliedFilters: {},
    snapshotTokenHashReference: null,
    isCurrent: true,
    effectiveVerdictCounts: {},
    severityCounts: {},
    items: [],
  });
  vi.mocked(pushApi.getPushDashboard).mockResolvedValue({
    snapshotToken: 'opaque-token',
    runId: draft.runId,
    runDecisionVersion: 3,
    reviewCutoff: '2026-07-28T00:05:00Z',
    dataWatermark: '2026-07-28T00:05:00Z',
    configFingerprint: 'a'.repeat(64),
    filterSchemaVersion: 'push-filter-v1',
    filtersFingerprint: 'b'.repeat(64),
    appliedFilters: {},
    metricCatalogVersion: 'push-metrics-v1',
    registeredMetricCount: 1,
    systemBatchVerdict: 'REVIEW',
    effectiveBatchVerdict: 'REVIEW',
    totalPopulation: 1,
    filteredPopulation: 1,
    generatedAt: '2026-07-28T00:05:00Z',
    expiresAt: '2026-07-28T00:20:00Z',
    isCurrent: true,
    metrics: [{
      schemaVersion: 'push-metric-v1',
      metricKey: 'semantic.factual_compliance',
      definitionVersion: 'metric-v1',
      valueType: 'SCALAR',
      grain: 'ROW',
      unit: 'SCORE',
      status: 'N/A',
      totalPopulation: 1,
      eligiblePopulation: 1,
      evaluatedPopulation: 0,
      denominatorCode: 'ELIGIBLE_ROWS',
      roundingMode: 'HALF_UP',
      precision: 2,
      reasonCounts: { REFERENCE_SOURCE_UNAVAILABLE: 1 },
      reasonCode: 'REFERENCE_SOURCE_UNAVAILABLE',
      configFingerprint: 'a'.repeat(64),
      populationFingerprint: 'c'.repeat(64),
    }],
  });
  vi.mocked(pushApi.getPushMetricTrends).mockResolvedValue({
    projectId: project.id,
    metricKey: 'batch_quality_score',
    from: '2026-06-28T00:00:00Z',
    to: '2026-07-28T00:00:00Z',
    points: [],
  });
  vi.mocked(pushApi.comparePushEvaluationRuns).mockResolvedValue({
    projectId: project.id,
    baselineRunId: '20000000-0000-0000-0000-000000000000',
    candidateRunId: draft.runId,
    populationCompatibilityStatus: 'COMPATIBLE',
    populationReasons: [],
    metrics: [{
      metricKey: 'semantic.factual_compliance',
      comparabilityStatus: 'COMPARABLE',
      reasons: [],
      baseline: {
        schemaVersion: 'push-metric-v1',
        metricKey: 'semantic.factual_compliance',
        definitionVersion: 'metric-v1',
        valueType: 'SCALAR',
        grain: 'ROW',
        unit: 'SCORE',
        status: 'AVAILABLE',
        totalPopulation: 1,
        eligiblePopulation: 1,
        evaluatedPopulation: 1,
        denominatorCode: 'ELIGIBLE_ROWS',
        roundingMode: 'HALF_UP',
        precision: 2,
        reasonCounts: {},
        reasonCode: null,
        configFingerprint: 'a'.repeat(64),
        populationFingerprint: 'c'.repeat(64),
        value: 60,
      },
      candidate: {
        schemaVersion: 'push-metric-v1',
        metricKey: 'semantic.factual_compliance',
        definitionVersion: 'metric-v1',
        valueType: 'SCALAR',
        grain: 'ROW',
        unit: 'SCORE',
        status: 'AVAILABLE',
        totalPopulation: 1,
        eligiblePopulation: 1,
        evaluatedPopulation: 1,
        denominatorCode: 'ELIGIBLE_ROWS',
        roundingMode: 'HALF_UP',
        precision: 2,
        reasonCounts: {},
        reasonCode: null,
        configFingerprint: 'a'.repeat(64),
        populationFingerprint: 'c'.repeat(64),
        value: 72,
      },
      delta: 12,
    }],
  });
});

afterEach(() => {
  cleanup();
  document.getElementById('tooltip-root')?.remove();
  window.sessionStorage.clear();
  vi.clearAllMocks();
});

const getPushApi = () => pushApi;
export {
  cancelled,
  completed,
  confirmActionMock,
  draft,
  getPushApi,
  historyItem,
  mappingRequiredDraft,
  openRunTab,
  project,
  renderPage,
  retryable,
  secondProject,
  sourceRow,
  sourceRowsPage,
  started,
  waitForUploadReady,
};
