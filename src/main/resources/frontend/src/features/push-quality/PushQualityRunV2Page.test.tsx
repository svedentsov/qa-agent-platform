import { QueryClientProvider } from '@tanstack/react-query';
import {
  cleanup,
  fireEvent,
  render,
  screen,
  waitFor,
} from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { createQueryClient } from '../../queryClient';
import * as pushApi from './api';
import { PushQualityRunV2Page } from './PushQualityRunV2Page';
import type { PushScoreExplanationV1 } from './pushQualityAuditApiContract.generated';
import type {
  PushDashboardResponse,
  PushEvaluationResponse,
  PushEvaluationRow,
  PushEvaluationRowsResponse,
} from './types';

const mocks = vi.hoisted(() => ({
  navigate: vi.fn(),
  replace: vi.fn(),
  getProjects: vi.fn(),
}));

vi.mock('../../hooks/useRouter', () => ({
  useRouter: () => ({
    navigate: mocks.navigate,
    replace: mocks.replace,
    pathname: window.location.pathname,
    search: window.location.search,
  }),
}));

vi.mock('./api', async (importOriginal) => ({
  ...(await importOriginal<typeof import('./api')>()),
  getPushEvaluationStatus: vi.fn(),
  getPushDashboard: vi.fn(),
  getPushEvaluationRows: vi.fn(),
  getPushScoreExplanation: vi.fn(),
  listPushEvaluationProjects: vi.fn(),
}));

vi.mock('../tms/api/testCaseApi', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../tms/api/testCaseApi')>()),
  getProjects: mocks.getProjects,
}));

const RUN_ID = '2a13bf03-7434-495c-adc6-ffee253007d0';
const PROJECT_ID = '92a32e7d-7dee-4da3-8607-db7f4279a28a';
const ROW_ID = 'e6c23bcb-c28f-8566-8a42-9bc9772bd1af';
const EVALUATION_ID = '50000000-0000-4000-8000-000000000001';
const v2Path = `/ai-agent-testing/push-quality/${RUN_ID}/v2`;
const classicPath = `/ai-agent-testing/push-quality/${RUN_ID}`;
const rowV2Path = `/ai-agent-testing/push-quality/${RUN_ID}`
  + `/rows/${ROW_ID}/v2/evaluations/${EVALUATION_ID}`;

const project = {
  id: PROJECT_ID,
  name: 'Mobile campaigns',
  status: 'ACTIVE',
  createdBy: 'owner',
  createdAt: '2026-08-12T00:00:00Z',
  updatedAt: '2026-08-12T00:00:00Z',
  totalTestCases: 0,
  activeTestCases: 0,
  draftTestCases: 0,
};

const run: PushEvaluationResponse = {
  apiVersion: 'v1',
  runId: RUN_ID,
  projectId: PROJECT_ID,
  status: 'COMPLETED',
  evaluationStarted: true,
  startedAt: '2026-08-12T06:29:16.606Z',
  sourceSha256: 'a'.repeat(64),
  sourceFilename: 'pushes.csv',
  sourceState: 'AVAILABLE',
  retentionDeadline: '2026-09-12T00:00:00Z',
  preflight: {
    status: 'READY',
    encoding: 'UTF-8',
    delimiter: ',',
    headers: ['user_id', 'title', 'description'],
    totalRows: 2,
    previewRowLimit: 20,
    previewRows: [],
    proposedColumnMapping: {
      userId: 'user_id',
      title: 'title',
      description: 'description',
    },
    errors: [],
  },
  preflightErrors: [],
  mappingReady: true,
  startAllowed: false,
  allowedActions: [],
  progress: 1,
  totalRows: 2,
  processedRows: 2,
  partialFailure: true,
  partialFailureCount: 1,
  totalScore: 91.839,
  verdict: 'BLOCK',
  decisionVersion: 7,
  runType: 'FULL_RESCORE',
  parentRunId: null,
  rootRunId: null,
  failureCode: null,
  job: null,
  evaluatorPlan: {
    profileId: '10000000-0000-4000-8000-000000000001',
    profileFamilyId: '10000000-0000-4000-8000-000000000002',
    profileVersion: 4,
    publicationVersion: 'pub-4',
    executionPlanDigest: 'b'.repeat(64),
    bindings: [{
      evaluatorCode: 'TOV_USER_BENEFIT',
      evaluatorVersionId: '10000000-0000-4000-8000-000000000003',
      evaluatorVersion: 6,
      familyCode: 'STYLE',
      taskType: 'CONFIGURABLE_EVALUATOR_EXECUTE',
    }],
  },
  timeline: [],
  createdAt: '2026-08-12T06:29:16.606Z',
  uploadedAt: '2026-08-12T06:29:16.606Z',
  updatedAt: '2026-08-12T13:00:11.648Z',
  completedAt: '2026-08-12T13:00:11.648Z',
  etag: '"push-run-7"',
  statusUrl: '/status',
  startUrl: '/start',
  rowsUrl: '/rows',
  cancelUrl: '/cancel',
  retryUrl: '/retry',
  rescoreUrl: '/rescore',
};

const attentionRow: PushEvaluationRow = {
  rowId: ROW_ID,
  rowNumber: 2,
  systemVerdict: 'BLOCK',
  effectiveVerdict: 'BLOCK',
  qualityScore: 80.952,
  maxSeverity: 'CRITICAL',
  requiresHumanReview: true,
  clusterId: null,
  clusterSize: 1,
  semanticNearDuplicate: false,
  semanticState: 'PARTIAL',
  reviewState: 'PENDING',
  sourceState: 'AVAILABLE',
  contentVisibility: 'FULL',
  maskedUserId: 'recipient-2',
  content: {
    title: 'Сообщение требует исправления',
    description: 'Проверить критическое замечание перед выпуском.',
  },
  rowVersion: 1,
  reviewVersion: 0,
  initialRowEvaluationId: EVALUATION_ID,
  latestRowEvaluationId: EVALUATION_ID,
  latestRevisionNumber: 1,
  latestRevisionStatus: 'COMPLETED',
  inputTokens: 100,
  outputTokens: 50,
  processingDurationMillis: 1_000,
  completedChecks: 50,
  totalChecks: 51,
  updatedAt: '2026-08-12T13:00:11.648Z',
  detailUrl: `/rows/${ROW_ID}`,
};

const passRow: PushEvaluationRow = {
  ...attentionRow,
  rowId: '10000000-0000-4000-8000-000000000099',
  rowNumber: 1,
  systemVerdict: 'PASS',
  effectiveVerdict: 'PASS',
  qualityScore: 100,
  maxSeverity: 'NONE',
  requiresHumanReview: false,
  semanticState: 'COMPLETED',
  reviewState: 'APPROVED',
  completedChecks: 51,
  content: {
    title: 'Корректное сообщение',
    description: 'Замечаний нет.',
  },
};

const rows: PushEvaluationRowsResponse = {
  runId: RUN_ID,
  page: 0,
  size: 200,
  totalItems: 2,
  totalPages: 1,
  runDecisionVersion: 7,
  reviewCutoff: '2026-08-12T13:00:11.648Z',
  dataWatermark: '2026-08-12T13:00:11.648Z',
  filtersFingerprint: 'filters-empty',
  appliedFilters: {},
  snapshotTokenHashReference: 'snapshot',
  isCurrent: true,
  items: [passRow, attentionRow],
};

const dashboard: PushDashboardResponse = {
  snapshotToken: 'snapshot',
  runId: RUN_ID,
  runDecisionVersion: 7,
  reviewCutoff: '2026-08-12T13:00:11.648Z',
  dataWatermark: '2026-08-12T13:00:11.648Z',
  configFingerprint: 'config',
  filterSchemaVersion: 'filters-v1',
  filtersFingerprint: 'filters-empty',
  appliedFilters: {},
  metricCatalogVersion: 'metrics-v1',
  registeredMetricCount: 30,
  systemBatchVerdict: 'BLOCK',
  effectiveBatchVerdict: 'BLOCK',
  totalPopulation: 2,
  filteredPopulation: 2,
  generatedAt: '2026-08-12T13:01:00Z',
  expiresAt: '2026-08-12T13:16:00Z',
  isCurrent: true,
  metrics: [{
    schemaVersion: '1',
    metricKey: 'soft_score_histogram',
    definitionVersion: '1',
    valueType: 'HISTOGRAM',
    grain: 'ROW',
    unit: 'SCORE',
    status: 'AVAILABLE',
    totalPopulation: 2,
    eligiblePopulation: 2,
    evaluatedPopulation: 2,
    denominatorCode: 'FILTERED_ROWS',
    roundingMode: 'HALF_UP',
    precision: 3,
    reasonCounts: {},
    reasonCode: null,
    configFingerprint: 'config',
    populationFingerprint: 'population',
    buckets: [{
      count: 1,
      lower: '80',
      upper: '90',
      lowerInclusive: true,
      upperInclusive: false,
    }, {
      count: 1,
      lower: '90',
      upper: '100',
      lowerInclusive: true,
      upperInclusive: true,
    }],
  }],
};

const score: PushScoreExplanationV1 = {
  contractVersion: 'push-score-explanation-v1',
  runId: RUN_ID,
  projectId: PROJECT_ID,
  runStatus: 'COMPLETED',
  totalScore: 91.839,
  recomputedTotalScore: 91.839,
  totalsMatch: true,
  verdict: 'BLOCK',
  formulaCode: 'AVERAGE_INCLUDED_ROW_SOFT_SCORE',
  roundingScale: 3,
  roundingMode: 'HALF_UP',
  scoreSum: 183.678,
  includedRowCount: 2,
  excludedRowCount: 0,
  totalRowCount: 2,
  partialFailureCount: 1,
  minimumRowScore: 80.952,
  maximumRowScore: 100,
  verdicts: [
    { verdict: 'BLOCK', rowCount: 1 },
    { verdict: 'PASS', rowCount: 1 },
  ],
  dimensions: [{
    code: 'TOV_USER_BENEFIT',
    weightPercent: 100,
    averageScore: 61.842,
    averageContribution: 61.842,
  }],
  scoreDefinitionVersion: 'score-v1',
  thresholdVersion: 'threshold-v1',
  hardGatePolicyVersion: 'hard-gate-v1',
  versionsConsistent: true,
  semanticUsage: {
    attemptCount: 102,
    completedAttemptCount: 101,
    inputTokens: 1_000,
    outputTokens: 500,
    latencyMillis: 10_000,
  },
  llmTraceAccess: true,
  numericScore: null,
};

const renderPage = () => {
  const queryClient = createQueryClient({
    defaultOptions: {
      queries: { retry: false },
      mutations: { retry: false },
    },
  });
  return render(
    <QueryClientProvider client={queryClient}>
      <PushQualityRunV2Page runId={RUN_ID} />
    </QueryClientProvider>,
  );
};

beforeEach(() => {
  window.history.replaceState(
    {},
    '',
    `${v2Path}?projectId=${PROJECT_ID}`,
  );
  window.sessionStorage.clear();
  window.localStorage.removeItem(
    'qa-agent-platform:sidebar-visibility:push-quality-row-project-list',
  );
  mocks.navigate.mockReset();
  mocks.replace.mockReset();
  mocks.getProjects.mockReset().mockResolvedValue([project]);
  vi.mocked(pushApi.listPushEvaluationProjects)
    .mockReset()
    .mockResolvedValue([project] as never);
  vi.mocked(pushApi.getPushEvaluationStatus)
    .mockReset()
    .mockResolvedValue(run);
  vi.mocked(pushApi.getPushDashboard)
    .mockReset()
    .mockResolvedValue(dashboard);
  vi.mocked(pushApi.getPushEvaluationRows)
    .mockReset()
    .mockResolvedValue(rows);
  vi.mocked(pushApi.getPushScoreExplanation)
    .mockReset()
    .mockResolvedValue(score);
});

afterEach(() => {
  cleanup();
  window.sessionStorage.clear();
  vi.clearAllMocks();
});

describe('PushQualityRunV2Page', () => {
  it('opens from a cold cache and replaces the loading state with the saved verdict', async () => {
    let resolveRun!: (value: PushEvaluationResponse) => void;
    vi.mocked(pushApi.getPushEvaluationStatus).mockReturnValue(
      new Promise((resolve) => { resolveRun = resolve; }),
    );

    renderPage();

    expect(screen.queryByText(/Выпуск файла заблокирован/i)).toBeNull();
    expect(pushApi.getPushEvaluationStatus).toHaveBeenCalledWith(RUN_ID);

    resolveRun(run);

    expect(await screen.findByRole('heading', {
      name: 'Выпуск файла заблокирован',
    })).toBeTruthy();
    expect(screen.getAllByText(/91[,.]839/).length).toBeGreaterThan(0);
  });

  it('shows the saved attention evidence and keeps both versions directly comparable', async () => {
    const view = renderPage();

    expect(await screen.findByRole('heading', {
      name: 'Выпуск файла заблокирован',
    })).toBeTruthy();
    expect(screen.getByRole('link', { name: 'Версия 2' }).getAttribute('aria-current'))
      .toBe('page');
    expect(screen.getByRole('link', { name: 'Классический' }).getAttribute('href'))
      .toBe(`${classicPath}?projectId=${PROJECT_ID}#push-quality-section-overview`);
    expect(screen.getByRole('link', {
      name: /Строка #2 · Сообщение требует исправления/,
    })).toBeTruthy();

    const exactRowLink = [...view.container.querySelectorAll('a')].find(
      link => link.getAttribute('href')
        === `${rowV2Path}?projectId=${PROJECT_ID}`,
    );
    expect(exactRowLink).toBeTruthy();
  });

  it('rejects stale snapshots instead of presenting them as current file facts', async () => {
    vi.mocked(pushApi.getPushDashboard).mockResolvedValue({
      ...dashboard,
      isCurrent: false,
    });
    vi.mocked(pushApi.getPushEvaluationRows).mockResolvedValue({
      ...rows,
      runDecisionVersion: run.decisionVersion - 1,
    });

    renderPage();

    expect(await screen.findByText(/Dashboard.+не используется для итогов файла/i))
      .toBeTruthy();
    expect(screen.getByText(/Список строк.+исключён из сводки/i)).toBeTruthy();
    expect(screen.queryByText('Сообщение требует исправления')).toBeNull();
  });

  it('recovers a cold-load failure through an explicit retry', async () => {
    vi.mocked(pushApi.getPushEvaluationStatus)
      .mockRejectedValueOnce(new Error('status unavailable'))
      .mockResolvedValueOnce(run);

    renderPage();

    const retry = await screen.findByRole('button', {
      name: /Повторить(?: загрузку)?/i,
    });
    expect(screen.getByText(/status unavailable/i)).toBeTruthy();

    fireEvent.click(retry);

    expect(await screen.findByRole('heading', {
      name: 'Выпуск файла заблокирован',
    })).toBeTruthy();
    await waitFor(() => {
      expect(pushApi.getPushEvaluationStatus).toHaveBeenCalledTimes(2);
    });
  });
});
