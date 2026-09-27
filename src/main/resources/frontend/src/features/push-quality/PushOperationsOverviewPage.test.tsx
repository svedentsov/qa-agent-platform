import {
  cleanup,
  fireEvent,
  screen,
  waitFor,
  within,
} from '@testing-library/react';
import type React from 'react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { agentOpsGovernanceMetricRiskDashboardApi } from '../agentops/governance/api/agentOpsGovernanceMetricRiskDashboardApi';
import type { MetricRiskDashboardResponse } from '../agentops/governance/types';
import { observabilityApi } from '../agentops/observability/api/observabilityApi';
import type { CostPerformanceDashboardResponse } from '../agentops/observability/types';
import * as modelsApi from '../models/api/modelsApi';
import { useTestCasesStore } from '../tms/useTestCasesStore';
import * as pushApi from './api';
import { PushOperationsOverviewPage } from './PushOperationsOverviewPage';
import { renderPushQualityTest } from './pushQualityTestHarness';
import type {
  PushOperationalDashboardResponse,
  PushOperationalGroup,
  PushOperationalObservation,
} from './types';

vi.mock('./api', () => ({
  getPushOperationalDashboard: vi.fn(),
  listPushEvaluationProjects: vi.fn(),
}));

vi.mock('../agentops/governance/api/agentOpsGovernanceMetricRiskDashboardApi', () => ({
  agentOpsGovernanceMetricRiskDashboardApi: {
    getMetricRiskDashboard: vi.fn(),
  },
}));

vi.mock('../agentops/observability/api/observabilityApi', () => ({
  observabilityApi: {
    getCostPerformanceDashboard: vi.fn(),
  },
}));

vi.mock('../models/api/modelsApi', () => ({
  getSystemSettings: vi.fn(),
}));

vi.mock('recharts', async () => {
  const actual = await vi.importActual<typeof import('recharts')>('recharts');
  return {
    ...actual,
    ResponsiveContainer: ({ children }: { children: React.ReactNode }) => children,
  };
});

const projectId = '92a32e7d-7dee-4da3-8607-db7f4279a28a';

const observation = (
  overrides: Partial<PushOperationalObservation>,
): PushOperationalObservation => ({
  groupKey: 'QUEUE',
  metricKey: 'queue_depth',
  label: 'Queue depth',
  kind: 'KPI',
  status: 'AVAILABLE',
  unit: 'jobs',
  value: 0,
  numerator: null,
  denominator: null,
  bucketStart: null,
  category: null,
  reasonCode: null,
  ...overrides,
});

const groups = (): PushOperationalGroup[] => [
  {
    groupKey: 'QUEUE',
    label: 'Queue',
    status: 'PARTIAL',
    observations: [
      observation({}),
      observation({
        metricKey: 'queue_depth_history',
        label: 'Queue depth history',
        kind: 'TIME_SERIES',
        status: 'NOT_AVAILABLE',
        value: null,
        reasonCode: 'NO_SAMPLES',
      }),
    ],
  },
  {
    groupKey: 'LLM',
    label: 'LLM calls и cost',
    status: 'PARTIAL',
    observations: [
      observation({
        groupKey: 'LLM',
        metricKey: 'llm_calls_per_day',
        label: 'LLM calls per day',
        kind: 'TIME_SERIES',
        unit: 'calls',
        value: 8,
        bucketStart: '2026-08-09T00:00:00Z',
      }),
      observation({
        groupKey: 'LLM',
        metricKey: 'llm_tokens_per_day',
        label: 'LLM tokens per day',
        kind: 'TIME_SERIES',
        unit: 'tokens',
        value: 10000,
        bucketStart: '2026-08-09T00:00:00Z',
      }),
      observation({
        groupKey: 'LLM',
        metricKey: 'llm_calls_per_day',
        label: 'LLM calls per day',
        kind: 'TIME_SERIES',
        unit: 'calls',
        value: 8,
        bucketStart: '2026-08-10T00:00:00Z',
      }),
      observation({
        groupKey: 'LLM',
        metricKey: 'llm_tokens_per_day',
        label: 'LLM tokens per day',
        kind: 'TIME_SERIES',
        unit: 'tokens',
        value: 13612,
        bucketStart: '2026-08-10T00:00:00Z',
      }),
      observation({
        groupKey: 'LLM',
        metricKey: 'llm_calls_total',
        label: 'LLM calls',
        unit: 'calls',
        value: 16,
      }),
      observation({
        groupKey: 'LLM',
        metricKey: 'llm_input_tokens_total',
        label: 'LLM input tokens',
        unit: 'tokens',
        value: 21092,
      }),
      observation({
        groupKey: 'LLM',
        metricKey: 'llm_output_tokens_total',
        label: 'LLM output tokens',
        unit: 'tokens',
        value: 2520,
      }),
      observation({
        groupKey: 'LLM',
        metricKey: 'llm_failure_rate',
        label: 'LLM failure rate',
        unit: 'ratio',
        value: 0.25,
      }),
      observation({
        groupKey: 'LLM',
        metricKey: 'llm_cost_minor_units',
        label: 'LLM cost',
        status: 'NOT_AVAILABLE',
        unit: 'minor_currency_units',
        value: null,
        reasonCode: 'LOCAL_MODEL_COST_NOT_CONFIGURED',
      }),
    ],
  },
  {
    groupKey: 'THROUGHPUT',
    label: 'Throughput',
    status: 'AVAILABLE',
    observations: [
      observation({
        groupKey: 'THROUGHPUT',
        metricKey: 'runs_total',
        label: 'Runs total',
        unit: 'runs',
        value: 6,
      }),
      observation({
        groupKey: 'THROUGHPUT',
        metricKey: 'completed_runs_total',
        label: 'Completed runs',
        unit: 'runs',
        value: 5,
      }),
      observation({
        groupKey: 'THROUGHPUT',
        metricKey: 'rows_processed_total',
        label: 'Rows processed',
        unit: 'rows',
        value: 10,
      }),
    ],
  },
  {
    groupKey: 'UPLOAD_PREFLIGHT',
    label: 'Upload and preflight',
    status: 'AVAILABLE',
    observations: [
      observation({
        groupKey: 'UPLOAD_PREFLIGHT',
        metricKey: 'abandoned_drafts_total',
        label: 'Abandoned drafts',
        unit: 'drafts',
        value: 1,
      }),
    ],
  },
  {
    groupKey: 'FAILURES',
    label: 'Failures',
    status: 'AVAILABLE',
    observations: [
      observation({
        groupKey: 'FAILURES',
        metricKey: 'failed_runs_total',
        label: 'Failed runs',
        unit: 'runs',
        value: 0,
      }),
      observation({
        groupKey: 'FAILURES',
        metricKey: 'cancelled_runs_total',
        label: 'Cancelled runs',
        unit: 'runs',
        value: 1,
      }),
      observation({
        groupKey: 'FAILURES',
        metricKey: 'terminal_run_failure_rate',
        label: 'Terminal failure rate',
        unit: 'ratio',
        value: 0,
      }),
    ],
  },
  {
    groupKey: 'ROW_REEVALUATION',
    label: 'Row reevaluation',
    status: 'AVAILABLE',
    observations: [
      observation({
        groupKey: 'ROW_REEVALUATION',
        metricKey: 'row_evaluation_failure_rate',
        label: 'Row evaluation failure rate',
        unit: 'ratio',
        value: 0,
      }),
    ],
  },
  {
    groupKey: 'LATENCY',
    label: 'Latency',
    status: 'AVAILABLE',
    observations: [
      observation({
        groupKey: 'LATENCY',
        metricKey: 'run_duration',
        label: 'Run duration',
        kind: 'PERCENTILE',
        unit: 'seconds',
        value: 24.082,
        category: 'P50',
      }),
      observation({
        groupKey: 'LATENCY',
        metricKey: 'run_duration',
        label: 'Run duration',
        kind: 'PERCENTILE',
        unit: 'seconds',
        value: 64.357,
        category: 'P95',
      }),
      observation({
        groupKey: 'LATENCY',
        metricKey: 'row_evaluation_duration',
        label: 'Row evaluation duration',
        kind: 'PERCENTILE',
        unit: 'seconds',
        value: 13.719,
        category: 'P50',
      }),
      observation({
        groupKey: 'LATENCY',
        metricKey: 'row_evaluation_duration',
        label: 'Row evaluation duration',
        kind: 'PERCENTILE',
        unit: 'seconds',
        value: 66.714,
        category: 'P95',
      }),
    ],
  },
  {
    groupKey: 'DASHBOARD_HEALTH',
    label: 'Dashboard health',
    status: 'AVAILABLE',
    observations: [
      observation({
        groupKey: 'DASHBOARD_HEALTH',
        metricKey: 'dashboard_query_success_rate',
        label: 'Dashboard query success rate',
        unit: 'ratio',
        value: 1,
      }),
      observation({
        groupKey: 'DASHBOARD_HEALTH',
        metricKey: 'dashboard_cache_hit_rate',
        label: 'Dashboard cache hit rate',
        unit: 'ratio',
        value: 0.7066,
      }),
    ],
  },
  {
    groupKey: 'CACHE',
    label: 'Cache',
    status: 'AVAILABLE',
    observations: [
      observation({
        groupKey: 'CACHE',
        metricKey: 'semantic_cache_hit_rate',
        label: 'Semantic cache hit rate',
        unit: 'ratio',
        value: 0,
      }),
    ],
  },
];

const dashboardResponse = (): PushOperationalDashboardResponse => ({
  schemaVersion: 'push-project-operational-dashboard-v2',
  operationalCatalogVersion: 'push-ops-metrics-v1',
  rollupVersion: 'push-project-operational-rollup-v2',
  readModelVersion: 'push-project-operational-snapshot-v2',
  projectId,
  from: '2026-08-04T01:00:00.000Z',
  to: '2026-08-11T01:00:00.000Z',
  asOf: '2026-08-11T01:01:12.000Z',
  generatedAt: '2026-08-11T01:01:12.000Z',
  registeredGroupCount: 9,
  presentedGroupCount: 9,
  groups: groups(),
});

const riskResponse = (granularity = '1d'): MetricRiskDashboardResponse => ({
  headerMeta: {
    generatedAt: '2026-08-11T01:01:12.000Z',
    metricCode: 'push_content_canonical_score',
    projectId,
    periodStart: '2026-08-04T01:00:00.000Z',
    periodEnd: '2026-08-11T01:00:00.000Z',
    compareStart: '2026-07-28T01:00:00.000Z',
    compareEnd: '2026-08-04T01:00:00.000Z',
    granularity,
  },
  summary: {
    metricCode: 'push_content_canonical_score',
    metricName: 'Канонический балл push-контента',
    currentValue: 55,
    formattedValue: '55',
    baselineValue: 52,
    delta: 3,
    formattedDelta: '+3',
    status: 'warning',
  },
  thresholds: {
    target: 80,
    warning: 60,
    critical: 40,
    unit: 'score',
    direction: 'higher_is_better',
  },
  trend: [
    {
      timestamp: '2026-08-09T00:00:00Z',
      value: 52,
      movingAverageValue: 52,
      sampleCount: 4,
    },
    {
      timestamp: '2026-08-10T00:00:00Z',
      value: 55,
      movingAverageValue: 53.5,
      sampleCount: 6,
    },
  ],
  agentBreakdown: [],
  scenarioPackageBreakdown: [],
  baselineComparison: [],
  latestRuns: [],
  sourceSignals: [],
  affectedProfiles: [],
  relatedMetrics: [],
  anomalies: [],
  recommendedActions: [],
  status: 'warning',
});

const economicsResponse = (): CostPerformanceDashboardResponse => ({
  headerMeta: {
    generatedAt: '2026-08-11T01:01:12.000Z',
    autoRefreshSeconds: 60,
    dataFreshness: 'near-real-time',
  },
  kpis: [
    {
      key: 'total_cost',
      title: 'Общая стоимость',
      value: 0.12,
      formattedValue: '$0.12',
      unit: 'USD',
      secondaryValue: '6 запусков',
      deltaPercent: -14.3,
      deltaDirection: 'down',
    },
    {
      key: 'avg_cost',
      title: 'Стоимость за запуск',
      value: 0.02,
      formattedValue: '$0.02',
      unit: 'USD',
      secondaryValue: '23,6K токенов',
      deltaPercent: -9.1,
      deltaDirection: 'down',
    },
    {
      key: 'total_tokens',
      title: 'Всего токенов',
      value: 23612,
      formattedValue: '23,6K',
      unit: 'tokens',
      secondaryValue: '21,1K вход / 2,5K выход',
      deltaPercent: 8.2,
      deltaDirection: 'up',
    },
    {
      key: 'input_tokens',
      title: 'Входные токены',
      value: 21092,
      formattedValue: '21,1K',
      unit: 'tokens',
      secondaryValue: '$0.01 за 1K',
      deltaPercent: 8.5,
      deltaDirection: 'up',
    },
    {
      key: 'output_tokens',
      title: 'Выходные токены',
      value: 2520,
      formattedValue: '2,5K',
      unit: 'tokens',
      secondaryValue: '$0.03 за 1K',
      deltaPercent: 5.4,
      deltaDirection: 'up',
    },
    {
      key: 'avg_latency',
      title: 'Средняя задержка',
      value: 24.1,
      formattedValue: '24,1 с',
      unit: 'seconds',
      secondaryValue: '6 запусков',
      deltaPercent: -6.7,
      deltaDirection: 'down',
    },
    {
      key: 'success_rate',
      title: 'Успех',
      value: 70.7,
      formattedValue: '70,7%',
      unit: 'percent',
      secondaryValue: '4 успешных из 6',
      deltaPercent: 2.3,
      deltaDirection: 'up',
    },
    {
      key: 'failed_exec',
      title: 'Нарушения SLA',
      value: 2,
      formattedValue: '2',
      unit: 'count',
      secondaryValue: '2 ошибки',
      deltaPercent: -50,
      deltaDirection: 'down',
    },
  ],
  costTrend: [
    {
      timestamp: '2026-08-09T00:00:00Z',
      value: 0.12,
      compareValue: 0.14,
    },
    {
      timestamp: '2026-08-10T00:00:00Z',
      value: 0.09,
      compareValue: 0.11,
    },
  ],
  latencyTrend: [],
  agentGroupCost: [],
  agentGroupCostTrend: [],
  modelComparison: [],
  runs: [],
  budget: {
    monthlyBudgetUsd: 0,
    usedBudgetUsd: 0,
    usagePercent: 0,
    monthlyTokenBudget: 0,
    usedTokens: 0,
    tokenUsagePercent: 0,
    warningThresholdPercent: 80,
    criticalThresholdPercent: 95,
    budgetSource: 'not_configured',
  },
  tokenCompliance: {
    inLimitPercent: 100,
    inLimitTokens: 0,
    overLimitTokens: 0,
  },
  costAnomalies: [],
  efficiencyRecommendations: [],
  efficiencyIndex: {
    totalScore: 0,
    costScore: 0,
    performanceScore: 0,
    reliabilityScore: 0,
    verdict: 'Нет данных',
  },
});

const renderPage = () => renderPushQualityTest(<PushOperationsOverviewPage />);

beforeEach(() => {
  vi.useFakeTimers({ toFake: ['Date'] });
  vi.setSystemTime(new Date('2026-08-11T01:00:00.000Z'));
  window.history.replaceState(
    {},
    '',
    `/ai-agent-testing/push-quality/overview?projectId=${projectId}&windowDays=7`,
  );
  useTestCasesStore.getState().setSelectedProjectId(projectId);
  vi.mocked(pushApi.listPushEvaluationProjects).mockResolvedValue([{
    id: projectId,
    name: 'Push project',
    status: 'ACTIVE',
    createdBy: 'test',
    createdAt: '2026-01-01T00:00:00Z',
    updatedAt: '2026-01-01T00:00:00Z',
    totalTestCases: 0,
    activeTestCases: 0,
    draftTestCases: 0,
  }]);
  vi.mocked(pushApi.getPushOperationalDashboard).mockResolvedValue(dashboardResponse());
  vi.mocked(
    agentOpsGovernanceMetricRiskDashboardApi.getMetricRiskDashboard,
  ).mockResolvedValue(riskResponse());
  vi.mocked(observabilityApi.getCostPerformanceDashboard).mockResolvedValue(economicsResponse());
  vi.mocked(modelsApi.getSystemSettings).mockResolvedValue({
    'app.llm.models.FASTEST': 'gpt-oss:20b',
  });
});

afterEach(() => {
  cleanup();
  document.getElementById('tooltip-root')?.remove();
  vi.useRealTimers();
  vi.clearAllMocks();
});

describe('PushOperationsOverviewPage', () => {
  it('loads a real system-wide overview without falling back to one project', async () => {
    window.history.replaceState(
      {},
      '',
      '/ai-agent-testing/push-quality/overview?scope=all&windowDays=7',
    );
    const systemRisk = riskResponse();
    systemRisk.headerMeta.projectId = null;
    vi.mocked(
      agentOpsGovernanceMetricRiskDashboardApi.getMetricRiskDashboard,
    ).mockResolvedValue(systemRisk);

    renderPage();

    expect(await screen.findByRole('heading', {
      name: 'Качество по системе требует внимания',
    })).toBeTruthy();
    expect(screen.getByRole('heading', {
      name: 'Качество по системе требует внимания',
    }).closest('section')?.getAttribute('data-tone')).toBe('limited');
    expect(screen.getByRole('heading', { name: 'Срез по всей системе' }))
      .toBeTruthy();
    expect(screen.getByRole('region', {
      name: 'Системная стоимость и время выполнения',
    })).toBeTruthy();
    const systemCharts = screen.getByRole('region', {
      name: 'Системная стоимость и время выполнения',
    });
    expect(within(systemCharts).getByText('Системный AgentOps-срез · USD'))
      .toBeTruthy();
    expect(within(systemCharts).getByText(
      'Среднее значение и P95 · системный AgentOps-срез',
    )).toBeTruthy();
    expect(new URLSearchParams(window.location.search).get('scope')).toBe('all');
    expect(new URLSearchParams(window.location.search).has('projectId')).toBe(false);
    expect(pushApi.getPushOperationalDashboard).not.toHaveBeenCalled();

    await waitFor(() => expect(
      agentOpsGovernanceMetricRiskDashboardApi.getMetricRiskDashboard,
    ).toHaveBeenCalledWith(
      'push_content_canonical_score',
      expect.not.objectContaining({ projectId: expect.anything() }),
    ));
    await waitFor(() => expect(
      observabilityApi.getCostPerformanceDashboard,
    ).toHaveBeenCalledWith(expect.objectContaining({
      scope: 'push-quality',
    })));
    expect(vi.mocked(observabilityApi.getCostPerformanceDashboard).mock.calls.some(([query]) => (
      query.scope === 'push-quality' && !('projectId' in query)
    ))).toBe(true);
  });

  it('uses the latest plotted canonical value in the system summary and chart header', async () => {
    window.history.replaceState(
      {},
      '',
      '/ai-agent-testing/push-quality/overview?scope=all&windowDays=7&granularity=5m',
    );
    const systemRisk = riskResponse('5m');
    systemRisk.headerMeta.projectId = null;
    if (systemRisk.summary) systemRisk.summary.currentValue = 83.8;
    systemRisk.trend = [
      {
        timestamp: '2026-08-11T00:00:00Z',
        value: 83.8,
        movingAverageValue: 83.8,
        sampleCount: 4,
      },
      {
        timestamp: '2026-08-11T00:05:00Z',
        value: 98.4,
        movingAverageValue: 91.1,
        sampleCount: 2,
      },
    ];
    vi.mocked(
      agentOpsGovernanceMetricRiskDashboardApi.getMetricRiskDashboard,
    ).mockResolvedValue(systemRisk);

    renderPage();

    const canonicalHeading = await screen.findByRole('heading', { name: 'Канонический балл' });
    const canonicalHeader = canonicalHeading.closest('header');
    expect(canonicalHeader).not.toBeNull();
    expect(within(canonicalHeader as HTMLElement).getByText('98,4')).toBeTruthy();
    expect(within(canonicalHeader as HTMLElement).queryByText('83,8')).toBeNull();
    const systemVerdict = screen.getByRole('heading', {
      name: /Качество по системе требует внимания/,
    }).closest('section');
    expect(systemVerdict).not.toBeNull();
    expect(within(systemVerdict as HTMLElement).getByText('98,4')).toBeTruthy();
  });

  it('keeps the warning-band treatment when a system-wide score is unavailable', async () => {
    window.history.replaceState(
      {},
      '',
      '/ai-agent-testing/push-quality/overview?scope=all&windowDays=7',
    );
    const systemRisk = riskResponse();
    systemRisk.headerMeta.projectId = null;
    if (systemRisk.summary) systemRisk.summary.status = null;
    systemRisk.status = null;
    vi.mocked(
      agentOpsGovernanceMetricRiskDashboardApi.getMetricRiskDashboard,
    ).mockResolvedValue(systemRisk);

    renderPage();

    const heading = await screen.findByRole('heading', {
      name: 'Недостаточно системных данных для оценки',
    });
    expect(heading.closest('section')?.getAttribute('data-tone')).toBe('limited');
  });

  it('renders the approved cockpit from real project-scoped metrics', async () => {
    renderPage();

    const verdictHeading = await screen.findByRole('heading', {
      name: 'Качество требует внимания',
    });
    expect(verdictHeading).toBeTruthy();
    const breadcrumbs = screen.getByRole('navigation', {
      name: 'Хлебные крошки',
    });
    const breadcrumbLinks = within(breadcrumbs).getAllByRole('link');
    expect(breadcrumbLinks).toHaveLength(1);
    expect(breadcrumbLinks[0].textContent).toBe('Аудит push-контента');
    expect(breadcrumbLinks[0].getAttribute('aria-current')).toBe('page');
    expect(screen.getByRole('tab', { name: 'Обзор' }).getAttribute('aria-selected')).toBe('true');
    const overviewToolbar = screen.getByRole('region', { name: 'Управление обзором' });
    expect(within(overviewToolbar).getByRole('combobox', { name: 'Шаг' })).toBeTruthy();
    const refreshButton = within(overviewToolbar).getByRole('button', { name: 'Обновить данные' });
    expect(refreshButton.textContent?.trim()).toBe('');
    expect(refreshButton.getAttribute('title')).toBe('Обновить данные');
    expect(within(overviewToolbar).queryByText(/Актуально на/)).toBeNull();
    const kpiBand = screen.getByRole('region', {
      name: 'Ключевые показатели',
    });
    expect(within(kpiBand).queryByRole('heading', {
      name: 'Ключевые показатели',
    })).toBeNull();
    expect(kpiBand.querySelectorAll('[data-kpi-key]')).toHaveLength(8);
    [
      'Общая стоимость',
      'Стоимость за запуск',
      'Всего токенов',
      'Входные токены',
      'Выходные токены',
      'Средняя задержка',
      'Успех',
      'Нарушения SLA',
    ].forEach(label => expect(within(kpiBand).getByText(label)).toBeTruthy());
    expect(within(kpiBand).getByText('$0.120')).toBeTruthy();
    expect(within(kpiBand).getByText('23.61K')).toBeTruthy();
    expect(within(kpiBand).getByTitle(/Значение: 23\.61K/)).toBeTruthy();
    expect(within(kpiBand).getByText('24,1 с')).toBeTruthy();
    expect(within(kpiBand).getByText('70,7%')).toBeTruthy();
    expect(within(kpiBand).getByText('-14,3% к предыдущему периоду')
      .getAttribute('data-tone')).toBe('positive');
    expect(within(kpiBand).getByText('+2,3% к предыдущему периоду')
      .getAttribute('data-tone')).toBe('positive');
    const canonicalHeading = screen.getByRole('heading', { name: 'Канонический балл' });
    expect(canonicalHeading).toBeTruthy();
    expect((verdictHeading.closest('section') as HTMLElement)
      .compareDocumentPosition(kpiBand) & Node.DOCUMENT_POSITION_FOLLOWING)
      .not.toBe(0);
    expect(kpiBand.compareDocumentPosition(canonicalHeading)
      & Node.DOCUMENT_POSITION_FOLLOWING).not.toBe(0);
    const canonicalHeader = canonicalHeading.closest('header');
    expect(canonicalHeader).not.toBeNull();
    expect(within(canonicalHeader as HTMLElement).getByText('push-content-quality-gate')).toBeTruthy();
    const canonicalSummary = within(canonicalHeader as HTMLElement).getByLabelText(
      'Сводка канонического балла',
    );
    expect(within(canonicalSummary).getByText('Балл')).toBeTruthy();
    expect(within(canonicalSummary).getByText('55')).toBeTruthy();
    expect(within(canonicalSummary).getByText('Цель')).toBeTruthy();
    expect(within(canonicalSummary).getByText('80')).toBeTruthy();
    expect(within(canonicalSummary).getByText('Измерения')).toBeTruthy();
    expect(within(canonicalSummary).getByText('10')).toBeTruthy();
    const canonicalPanel = canonicalHeading.closest('section');
    expect(canonicalPanel).not.toBeNull();
    const canonicalChart = within(canonicalPanel as HTMLElement).getByRole('img', {
      name: /Канонический балл 55/,
    });
    const canonicalLegend = canonicalPanel?.querySelector(
      '[aria-label="Легенда канонического балла"]',
    );
    expect(canonicalLegend).not.toBeNull();
    expect(canonicalChart.compareDocumentPosition(canonicalLegend as HTMLElement)
      & Node.DOCUMENT_POSITION_FOLLOWING).not.toBe(0);
    expect(within(canonicalPanel as HTMLElement).queryByText('Требует внимания')).toBeNull();
    expect(screen.getByRole('heading', { name: 'Операционная готовность' })).toBeTruthy();
    expect(screen.queryByText(/\d+ из \d+ групп представлены/)).toBeNull();
    expect(screen.getByText('2 из 9 групп доступны не полностью.')).toBeTruthy();
    expect(screen.getAllByText('55').length).toBeGreaterThan(0);
    expect(screen.getAllByText('80').length).toBeGreaterThan(0);
    expect(screen.getByText('Порог внимания 60')).toBeTruthy();
    expect(screen.getByText('Критический порог 40')).toBeTruthy();
    expect(screen.getByRole('meter', { name: /Покрытие группы Очередь: 50%/ })).toBeTruthy();

    const semanticHeading = screen.getByRole('heading', {
      name: 'Нагрузка семантической проверки',
    });
    const semanticPanel = semanticHeading.closest('section');
    expect(semanticPanel).not.toBeNull();
    expect(within(semanticPanel as HTMLElement).getByText(SEMANTIC_AGENT)).toBeTruthy();
    const semanticHeader = semanticHeading.closest('header');
    expect(semanticHeader).not.toBeNull();
    const semanticSummary = within(semanticHeader as HTMLElement).getByLabelText(
      'Сводка семантической проверки',
    );
    expect(within(semanticSummary).getByText('Обращения')).toBeTruthy();
    expect(within(semanticSummary).getByText('Токены')).toBeTruthy();
    expect(within(semanticSummary).getByText('23.61K')).toBeTruthy();
    expect(within(semanticSummary).getByTitle(/Токены: 23\.61K/))
      .toBeTruthy();
    expect(within(semanticSummary).getByText('Ошибки')).toBeTruthy();
    expect(within(semanticSummary).getByText('25%')).toBeTruthy();
    const semanticChart = within(semanticPanel as HTMLElement).getByRole('img', {
      name: /16 обращений, 23\.61K токенов, ошибки 25%/,
    });
    const semanticLegend = semanticPanel?.querySelector(
      '[aria-label="Легенда нагрузки семантической проверки"]',
    );
    expect(semanticLegend).not.toBeNull();
    expect(semanticChart.compareDocumentPosition(semanticLegend as HTMLElement)
      & Node.DOCUMENT_POSITION_FOLLOWING).not.toBe(0);
    expect(within(semanticPanel as HTMLElement).getByRole('table', {
      name: 'Данные графика нагрузки семантической проверки',
    })).toBeTruthy();

    expect(screen.queryByRole('heading', { name: 'Агенты в текущем срезе' })).toBeNull();
    expect(screen.getByRole('table', { name: 'Данные графика канонического балла в обзоре' })).toBeTruthy();

    const metricCharts = screen.getByRole('region', { name: 'Стоимость и время выполнения' });
    const costHeading = within(metricCharts).getByRole('heading', { name: 'Стоимость' });
    const durationHeading = within(metricCharts).getByRole('heading', { name: 'Время выполнения' });
    expect(costHeading).toBeTruthy();
    expect(durationHeading).toBeTruthy();
    const costPanel = costHeading.closest('article');
    const durationPanel = durationHeading.closest('article');
    expect(costPanel).not.toBeNull();
    expect(durationPanel).not.toBeNull();
    const costSummary = within(costPanel as HTMLElement).getByText(
      'Стоимость снизилась: с $0.120 до $0.090. Минимум $0.090, максимум $0.120.',
    );
    const costChart = within(costPanel as HTMLElement).getByRole('img', {
      name: /Стоимость снизилась/,
    });
    const costLegend = within(costPanel as HTMLElement).getByText('Текущий период');
    expect(costSummary.compareDocumentPosition(costChart) & Node.DOCUMENT_POSITION_FOLLOWING)
      .not.toBe(0);
    expect(costChart.compareDocumentPosition(costLegend) & Node.DOCUMENT_POSITION_FOLLOWING)
      .not.toBe(0);
    expect(within(metricCharts).getByText(
      'Запуск: P50 24,1 с, P95 64,4 с. Проверка строки: P50 13,7 с, P95 66,7 с. Максимум P95 — 66,7 с.',
    )).toBeTruthy();
    expect(within(metricCharts).getByRole('img', { name: /Максимум P95/ })).toBeTruthy();
    expect(within(metricCharts).getByRole('table', { name: 'Данные графика стоимости' })).toBeTruthy();
    expect(within(metricCharts).getByRole('table', { name: 'Данные графика времени выполнения' })).toBeTruthy();
    expect(within(costPanel as HTMLElement).getByRole('img', {
      name: /Линейный график стоимости/,
    })).toBeTruthy();
    expect(within(durationPanel as HTMLElement).getByRole('img', {
      name: /Линейный график времени выполнения/,
    })).toBeTruthy();

    const operationalSlice = screen.getByRole('region', { name: 'Операционный срез' });
    expect(within(operationalSlice).getByRole('heading', { name: 'Поток' })).toBeTruthy();
    expect(within(operationalSlice).getByText('Запуски за период')).toBeTruthy();
    expect(within(operationalSlice).getByText('6')).toBeTruthy();
    expect(within(operationalSlice).getByText('24,1 с')).toBeTruthy();
    expect(within(operationalSlice).getByText('70,7%')).toBeTruthy();
    expect(within(operationalSlice).getByText('21.09K / 2.520K')).toBeTruthy();
    expect(within(operationalSlice).getByTitle(/Значение: 21\.09K \/ 2\.520K/))
      .toBeTruthy();
    expect(screen.queryByRole('heading', { name: 'Требуют внимания' })).toBeNull();

    await waitFor(() => expect(
      agentOpsGovernanceMetricRiskDashboardApi.getMetricRiskDashboard,
    ).toHaveBeenCalledWith(
      'push_content_canonical_score',
      expect.objectContaining({
        projectId,
        agentName: 'push-content-quality-gate',
        start: '2026-08-04T01:00:00.000Z',
        end: '2026-08-11T01:00:00.000Z',
        compareStart: '2026-07-28T01:00:00.000Z',
        compareEnd: '2026-08-04T01:00:00.000Z',
        granularity: '1d',
      }),
    ));
    await waitFor(() => expect(
      observabilityApi.getCostPerformanceDashboard,
    ).toHaveBeenCalledWith({
      start: '2026-08-04T01:00:00.000Z',
      end: '2026-08-11T01:00:00.000Z',
      compareStart: '2026-07-28T01:00:00.000Z',
      compareEnd: '2026-08-04T01:00:00.000Z',
      granularity: 'day',
      projectId,
    }));
  });

  it('does not turn an unavailable project cost into a zero trend', async () => {
    const response = economicsResponse();
    response.costTrend = [];
    vi.mocked(observabilityApi.getCostPerformanceDashboard).mockResolvedValue(response);

    renderPage();

    const metricCharts = await screen.findByRole('region', {
      name: 'Стоимость и время выполнения',
    });
    expect(within(metricCharts).getByText('Стоимость локальной модели не настроена')).toBeTruthy();
    expect(within(metricCharts).getByText('Нулевые значения не подставляются.')).toBeTruthy();
    expect(within(metricCharts).queryByRole('table', { name: 'Данные графика стоимости' }))
      .toBeNull();
  });

  it('uses the project AgentOps latency trend for the execution-time curves when available', async () => {
    const response = economicsResponse();
    response.latencyTrend = [
      {
        timestamp: '2026-08-09T00:00:00Z',
        value: 4.98,
        secondaryValue: 8.38,
      },
      {
        timestamp: '2026-08-10T00:00:00Z',
        value: 3.68,
        secondaryValue: 6.03,
      },
    ];
    vi.mocked(observabilityApi.getCostPerformanceDashboard).mockResolvedValue(response);

    renderPage();

    const metricCharts = await screen.findByRole('region', {
      name: 'Стоимость и время выполнения',
    });
    const durationHeading = within(metricCharts).getByRole('heading', {
      name: 'Время выполнения',
    });
    const durationPanel = durationHeading.closest('article');
    expect(durationPanel).not.toBeNull();
    expect(within(durationPanel as HTMLElement).getByText(
      'Среднее значение и P95 · проектный AgentOps-срез',
    )).toBeTruthy();
    expect(within(durationPanel as HTMLElement).getByText(
      'Среднее время выполнения снизилось: с 4,98 с до 3,68 с. Максимум с учётом P95 — 8,38 с.',
    )).toBeTruthy();
    expect(within(durationPanel as HTMLElement).getAllByText('Среднее время').length).toBeGreaterThan(0);
    expect(within(durationPanel as HTMLElement).getByRole('img', {
      name: /Линейный график времени выполнения/,
    })).toBeTruthy();

    const table = within(durationPanel as HTMLElement).getByRole('table', {
      name: 'Данные графика времени выполнения',
    });
    expect(within(table).getByText('Период')).toBeTruthy();
    expect(within(table).getAllByRole('row')).toHaveLength(3);
  });

  it('uses the selected-step usage buckets for the semantic workload chart', async () => {
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/overview?projectId=${projectId}`
        + '&windowDays=7&granularity=5m',
    );
    const response = economicsResponse();
    response.semanticUsageTrend = [
      {
        timestamp: '2026-08-09T10:00:00Z',
        calls: 3,
        tokens: 4000,
      },
      {
        timestamp: '2026-08-09T10:05:00Z',
        calls: 5,
        tokens: 6000,
      },
    ];
    vi.mocked(observabilityApi.getCostPerformanceDashboard).mockResolvedValue(response);

    renderPage();

    const table = await screen.findByRole('table', {
      name: 'Данные графика нагрузки семантической проверки',
    });
    const rows = within(table).getAllByRole('row');
    expect(rows).toHaveLength(3);
    expect(within(rows[1]).getByText('3')).toBeTruthy();
    expect(within(rows[2]).getByText('5')).toBeTruthy();
  });

  it('keeps every metric drill-down inside Overview 2.0', async () => {
    const { container } = renderPage();

    await screen.findByRole('heading', { name: 'Операционная готовность' });
    const overviewBase = `/ai-agent-testing/push-quality/overview?projectId=${projectId}&windowDays=7&compare=prevPeriod&granularity=day`;
    expect(screen.getByRole('link', { name: 'Запуски за период' }).getAttribute('href'))
      .toBe(`${overviewBase}#push-ops-THROUGHPUT`);
    expect(screen.queryByRole('link', { name: 'Детальные метрики' })).toBeNull();
    expect(document.getElementById('push-ops-THROUGHPUT')?.closest(
      '[aria-labelledby="push-overview-readiness-title"]',
    )).not.toBeNull();
    expect(screen.queryByRole('heading', { name: 'Детальные метрики' })).toBeNull();
    expect(screen.queryByRole('tab', { name: 'Метрики' })).toBeNull();
    expect([...container.querySelectorAll<HTMLAnchorElement>('a')].some(
      link => link.href.includes('/ai-agent-testing/push-quality/operations'),
    )).toBe(false);
  });

  it('moves the readiness period and versions into the heading tooltip', async () => {
    const tooltipRoot = document.createElement('div');
    tooltipRoot.id = 'tooltip-root';
    document.body.append(tooltipRoot);
    renderPage();

    const heading = await screen.findByRole('heading', { name: 'Операционная готовность' });
    const readinessPanel = heading.closest('section');
    expect(readinessPanel).not.toBeNull();
    expect(Array.from(readinessPanel?.children ?? []).some(child => child.tagName === 'DETAILS'))
      .toBe(false);
    expect(heading.getAttribute('aria-describedby'))
      .toBe('push-overview-readiness-technical-tooltip');

    fireEvent.focus(heading);
    const tooltip = await screen.findByRole('tooltip');
    expect(tooltip.id).toBe('push-overview-readiness-technical-tooltip');
    expect(within(tooltip).getByText('Период и версии сводки')).toBeTruthy();
    expect(within(tooltip).getByText('push-ops-metrics-v1')).toBeTruthy();
    expect(within(tooltip).getByText('push-project-operational-rollup-v2')).toBeTruthy();
    expect(within(tooltip).getByText('push-project-operational-snapshot-v2')).toBeTruthy();
    expect(within(tooltip).getByText('push-project-operational-dashboard-v2')).toBeTruthy();
    expect(within(tooltip).getByText('Период:')).toBeTruthy();
    expect(within(tooltip).getByText('Сформировано:')).toBeTruthy();
    expect(within(tooltip).getAllByRole('time')).toHaveLength(3);

    fireEvent.keyDown(heading, { key: 'Escape' });
    await waitFor(() => expect(screen.queryByRole('tooltip')).toBeNull());
  });

  it('expands readiness details in place without changing the URL', async () => {
    renderPage();

    await screen.findByRole('heading', { name: 'Операционная готовность' });
    const groupSummary = document.getElementById('push-ops-THROUGHPUT');
    const groupDetails = groupSummary?.parentElement;
    expect(groupSummary).not.toBeNull();
    expect(groupDetails?.tagName).toBe('DETAILS');
    expect(groupSummary?.querySelector('svg')).toBeNull();
    const currentUrl = window.location.href;

    fireEvent.click(groupSummary as HTMLElement);

    await waitFor(() => expect(groupDetails?.hasAttribute('open')).toBe(true));
    expect(window.location.href).toBe(currentUrl);
    expect(within(groupDetails as HTMLElement).getByText('runs_total')).toBeTruthy();

    fireEvent.click(groupSummary as HTMLElement);
    await waitFor(() => expect(groupDetails?.hasAttribute('open')).toBe(false));
    expect(window.location.href).toBe(currentUrl);
  });

  it('expands and collapses every readiness group from the header control', async () => {
    renderPage();

    await screen.findByRole('heading', { name: 'Операционная готовность' });
    const groupDetails = [...document.querySelectorAll<HTMLElement>('[id^="push-ops-"]')]
      .map(element => element.parentElement)
      .filter((element): element is HTMLDetailsElement => element?.tagName === 'DETAILS');
    const currentUrl = window.location.href;

    expect(groupDetails).toHaveLength(9);
    expect(groupDetails.every(details => !details.open)).toBe(true);

    fireEvent.click(screen.getByRole('button', {
      name: 'Показать все группы операционной готовности',
    }));

    await waitFor(() => expect(groupDetails.every(details => details.open)).toBe(true));
    expect(screen.getByRole('button', {
      name: 'Скрыть все группы операционной готовности',
    }).getAttribute('aria-expanded')).toBe('true');
    expect(window.location.href).toBe(currentUrl);

    fireEvent.click(screen.getByRole('button', {
      name: 'Скрыть все группы операционной готовности',
    }));

    await waitFor(() => expect(groupDetails.every(details => !details.open)).toBe(true));
    expect(window.location.href).toBe(currentUrl);
  });

  it('shows every nested group metric in the coverage tooltip', async () => {
    const tooltipRoot = document.createElement('div');
    tooltipRoot.id = 'tooltip-root';
    document.body.append(tooltipRoot);
    renderPage();

    await screen.findByRole('heading', { name: 'Операционная готовность' });
    const tooltipId = 'push-overview-readiness-QUEUE-tooltip';
    const coverageValue = document.querySelector<HTMLElement>(
      `[aria-describedby="${tooltipId}"]`,
    );
    expect(coverageValue).not.toBeNull();
    expect(coverageValue?.textContent).toBe('50%');

    fireEvent.mouseEnter(coverageValue as HTMLElement);

    const tooltip = await screen.findByRole('tooltip');
    expect(tooltip.id).toBe(tooltipId);
    expect(within(tooltip).getByText('Очередь · 50%')).toBeTruthy();
    expect(within(tooltip).getByText('queue_depth')).toBeTruthy();
    expect(within(tooltip).getByText('queue_depth_history')).toBeTruthy();
    expect(within(tooltip).getByText('Нет данных')).toBeTruthy();
    expect(within(tooltip).getByText(/Недоступно/)).toBeTruthy();

    fireEvent.keyDown(coverageValue as HTMLElement, { key: 'Escape' });
    await waitFor(() => expect(screen.queryByRole('tooltip')).toBeNull());
  });

  it('labels unavailable transferred metrics instead of replacing them with zero', async () => {
    const response = dashboardResponse();
    const cacheHit = response.groups
      .find(group => group.groupKey === 'DASHBOARD_HEALTH')
      ?.observations.find(item => item.metricKey === 'dashboard_cache_hit_rate');
    if (!cacheHit) throw new Error('Dashboard cache fixture is missing');
    cacheHit.status = 'NOT_AVAILABLE';
    cacheHit.value = null;
    cacheHit.reasonCode = 'NO_PROJECT_CACHE_SAMPLES';
    vi.mocked(pushApi.getPushOperationalDashboard).mockResolvedValue(response);

    renderPage();

    const operationalSlice = await screen.findByRole('region', { name: 'Операционный срез' });
    const cacheRow = within(operationalSlice).getByRole('link', { name: 'Кеш сводки' }).closest('div');
    expect(cacheRow).not.toBeNull();
    expect(within(cacheRow as HTMLElement).getByText('Нет данных')).toBeTruthy();
  });

  it('reveals and focuses a detailed group addressed by an in-page hash', async () => {
    renderPage();

    await screen.findByRole('heading', { name: 'Операционная готовность' });
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/overview?projectId=${projectId}`
        + '&windowDays=7#push-ops-THROUGHPUT',
    );
    window.dispatchEvent(new HashChangeEvent('hashchange'));

    const groupSummary = document.getElementById('push-ops-THROUGHPUT');
    expect(groupSummary).not.toBeNull();
    await waitFor(() => expect(groupSummary?.parentElement?.hasAttribute('open')).toBe(true));
    await waitFor(() => expect(document.activeElement).toBe(groupSummary));
    expect(window.location.pathname).toBe('/ai-agent-testing/push-quality/overview');
    expect(window.location.search).toBe(`?projectId=${projectId}&windowDays=7`);
  });

  it('isolates a canonical-risk failure while readiness stays usable', async () => {
    vi.mocked(
      agentOpsGovernanceMetricRiskDashboardApi.getMetricRiskDashboard,
    ).mockRejectedValue(new Error('risk unavailable'));

    renderPage();

    expect(await screen.findByText(/Не удалось загрузить канонический балл/)).toBeTruthy();
    expect(screen.getByRole('heading', { name: 'Операционная готовность' })).toBeTruthy();
    expect(document.getElementById('push-ops-THROUGHPUT')).not.toBeNull();
  });

  it('updates the URL and data window from the compact period control', async () => {
    renderPage();
    await screen.findByRole('heading', { name: 'Канонический балл' });

    fireEvent.change(screen.getByRole('combobox', { name: 'Период' }), {
      target: { value: '30' },
    });

    await waitFor(() => expect(window.location.search).toContain('windowDays=30'));
    await waitFor(() => expect(pushApi.getPushOperationalDashboard).toHaveBeenCalledWith(
      projectId,
      '2026-07-12T01:00:00.000Z',
      '2026-08-11T01:00:00.000Z',
    ));
  });

  it('defaults to three months when the URL has no period', async () => {
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/overview?projectId=${projectId}`,
    );

    renderPage();

    const period = await screen.findByRole('combobox', { name: 'Период' });
    expect((period as HTMLSelectElement).value).toBe('90');
    expect(within(period).getByRole('option', {
      name: 'Последние 3 месяца',
    })).toBeTruthy();
  });

  it('changes the canonical score step from five minutes through one week and keeps it in the URL', async () => {
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/overview?projectId=${projectId}`
        + '&windowDays=7#push-overview-details',
    );
    vi.mocked(
      agentOpsGovernanceMetricRiskDashboardApi.getMetricRiskDashboard,
    ).mockImplementation((_metricCode, query) => Promise.resolve(
      riskResponse(query.granularity ?? '1d'),
    ));

    renderPage();
    const granularity = await screen.findByRole('combobox', {
      name: 'Шаг',
    });
    const toolbar = screen.getByRole('region', { name: 'Управление обзором' });
    const period = within(toolbar).getByRole('combobox', { name: 'Период' });

    expect((granularity as HTMLSelectElement).value).toBe('day');
    expect(toolbar.contains(granularity)).toBe(true);
    expect(
      period.compareDocumentPosition(granularity) & Node.DOCUMENT_POSITION_FOLLOWING,
    ).not.toBe(0);
    expect(within(granularity).getByRole('option', { name: '5 минут' })).toBeTruthy();
    expect(within(granularity).getByRole('option', { name: '15 минут' })).toBeTruthy();
    expect(within(granularity).getByRole('option', { name: '1 час' })).toBeTruthy();
    expect(within(granularity).getByRole('option', { name: '1 день' })).toBeTruthy();
    expect(within(granularity).getByRole('option', { name: '1 неделя' })).toBeTruthy();

    fireEvent.change(granularity, { target: { value: '5m' } });

    await waitFor(() => expect(window.location.search).toBe(
      `?projectId=${projectId}&windowDays=7&compare=prevPeriod&granularity=5m`,
    ));
    await waitFor(() => expect(
      agentOpsGovernanceMetricRiskDashboardApi.getMetricRiskDashboard,
    ).toHaveBeenCalledWith(
      'push_content_canonical_score',
      expect.objectContaining({
        projectId,
        granularity: '5m',
      }),
    ));
    await waitFor(() => expect(
      observabilityApi.getCostPerformanceDashboard,
    ).toHaveBeenCalledWith(expect.objectContaining({
      projectId,
      granularity: '5m',
    })));

    fireEvent.change(granularity, { target: { value: '15m' } });

    await waitFor(() => expect(window.location.search).toBe(
      `?projectId=${projectId}&windowDays=7&compare=prevPeriod&granularity=15m`,
    ));
    await waitFor(() => expect(
      agentOpsGovernanceMetricRiskDashboardApi.getMetricRiskDashboard,
    ).toHaveBeenCalledWith(
      'push_content_canonical_score',
      expect.objectContaining({
        projectId,
        granularity: '15m',
      }),
    ));
    await waitFor(() => expect(
      observabilityApi.getCostPerformanceDashboard,
    ).toHaveBeenCalledWith(expect.objectContaining({
      projectId,
      granularity: '15m',
    })));

    fireEvent.change(granularity, { target: { value: 'week' } });

    await waitFor(() => expect(window.location.search).toBe(
      `?projectId=${projectId}&windowDays=7&compare=prevPeriod&granularity=week`,
    ));
    expect(window.location.hash).toBe('#push-overview-details');
    await waitFor(() => expect(
      agentOpsGovernanceMetricRiskDashboardApi.getMetricRiskDashboard,
    ).toHaveBeenCalledWith(
      'push_content_canonical_score',
      expect.objectContaining({
        projectId,
        granularity: '1w',
      }),
    ));
    expect((granularity as HTMLSelectElement).value).toBe('week');

    fireEvent.change(granularity, { target: { value: 'hour' } });

    await waitFor(() => expect(window.location.search).toBe(
      `?projectId=${projectId}&windowDays=7&compare=prevPeriod&granularity=hour`,
    ));
    await waitFor(() => expect(
      agentOpsGovernanceMetricRiskDashboardApi.getMetricRiskDashboard,
    ).toHaveBeenCalledWith(
      'push_content_canonical_score',
      expect.objectContaining({
        projectId,
        granularity: '1h',
      }),
    ));
    expect((granularity as HTMLSelectElement).value).toBe('hour');
  });

  it('replaces every time-series table with buckets from the selected step', async () => {
    vi.mocked(
      agentOpsGovernanceMetricRiskDashboardApi.getMetricRiskDashboard,
    ).mockImplementation((_metricCode, query) => {
      const response = riskResponse(query.granularity ?? '1d');
      if (query.granularity === '5m') {
        response.trend = [
          {
            timestamp: '2026-08-09T10:00:00Z',
            value: 48,
            movingAverageValue: 48,
            sampleCount: 2,
          },
          {
            timestamp: '2026-08-09T10:05:00Z',
            value: 55,
            movingAverageValue: 51.5,
            sampleCount: 3,
          },
        ];
      }
      return Promise.resolve(response);
    });
    vi.mocked(observabilityApi.getCostPerformanceDashboard).mockImplementation((query) => {
      const response = economicsResponse();
      if (query.granularity === '5m') {
        response.costTrend = [
          { timestamp: '2026-08-09T10:00:00Z', value: 0.04 },
          { timestamp: '2026-08-09T10:05:00Z', value: 0.06 },
        ];
        response.latencyTrend = [
          { timestamp: '2026-08-09T10:00:00Z', value: 2.1, secondaryValue: 3.8 },
          { timestamp: '2026-08-09T10:05:00Z', value: 1.9, secondaryValue: 3.2 },
        ];
        response.semanticUsageTrend = [
          { timestamp: '2026-08-09T10:00:00Z', calls: 2, tokens: 2400 },
          { timestamp: '2026-08-09T10:05:00Z', calls: 3, tokens: 3600 },
        ];
      }
      return Promise.resolve(response);
    });

    renderPage();

    const step = await screen.findByRole('combobox', { name: 'Шаг' });
    fireEvent.change(step, { target: { value: '5m' } });

    await waitFor(() => {
      [
        'Данные графика канонического балла в обзоре',
        'Данные графика нагрузки семантической проверки',
        'Данные графика стоимости',
        'Данные графика времени выполнения',
      ].forEach((name) => {
        const table = screen.getByRole('table', { name });
        expect(within(table).getByText(/:05/)).toBeTruthy();
      });
    });
    expect(step.getAttribute('title')).toBe('Шаг временных рядов: 5 минут');
  });

  it('applies comparison and model selectors to the URL and supported metric queries', async () => {
    const response = economicsResponse();
    response.modelComparison = [{
      modelName: 'gpt-4o-mini',
      executions: 12,
      totalCostUsd: 0.19,
      totalTokens: 24500,
    }];
    vi.mocked(observabilityApi.getCostPerformanceDashboard).mockResolvedValue(response);

    renderPage();
    const toolbar = await screen.findByRole('region', { name: 'Управление обзором' });
    const period = within(toolbar).getByRole('combobox', { name: 'Период' });
    const comparison = within(toolbar).getByRole('combobox', { name: 'Сравнение' });
    const granularity = within(toolbar).getByRole('combobox', {
      name: 'Шаг',
    });
    const model = within(toolbar).getByRole('combobox', { name: 'Модель' });

    expect((comparison as HTMLSelectElement).value).toBe('prevPeriod');
    expect((model as HTMLSelectElement).value).toBe('');
    expect(period.compareDocumentPosition(comparison) & Node.DOCUMENT_POSITION_FOLLOWING)
      .not.toBe(0);
    expect(comparison.compareDocumentPosition(granularity) & Node.DOCUMENT_POSITION_FOLLOWING)
      .not.toBe(0);
    expect(granularity.compareDocumentPosition(model) & Node.DOCUMENT_POSITION_FOLLOWING)
      .not.toBe(0);
    expect(within(model).getByRole('option', { name: 'Все модели' })).toBeTruthy();
    expect(await within(model).findByRole('option', { name: 'gpt-oss:20b' })).toBeTruthy();
    expect(await within(model).findByRole('option', { name: 'gpt-4o-mini' })).toBeTruthy();

    fireEvent.change(comparison, { target: { value: 'none' } });

    await waitFor(() => expect(new URLSearchParams(window.location.search).get('compare')).toBe('none'));
    const kpiBand = screen.getByRole('region', { name: 'Ключевые показатели' });
    await waitFor(() => expect(kpiBand.querySelectorAll('[data-kpi-comparison]')).toHaveLength(0));
    expect(within(kpiBand).queryByText('Без сравнения')).toBeNull();
    await waitFor(() => expect(
      vi.mocked(observabilityApi.getCostPerformanceDashboard).mock.calls.some(([query]) => (
        query.projectId === projectId
        && !('compareStart' in query)
        && !('compareEnd' in query)
      )),
    ).toBe(true));
    await waitFor(() => expect(
      vi.mocked(agentOpsGovernanceMetricRiskDashboardApi.getMetricRiskDashboard)
        .mock.calls.some(([, query]) => (
          query.projectId === projectId
          && !('compareStart' in query)
          && !('compareEnd' in query)
        )),
    ).toBe(true));

    fireEvent.change(model, { target: { value: 'gpt-4o-mini' } });

    await waitFor(() => expect(new URLSearchParams(window.location.search).get('model'))
      .toBe('gpt-4o-mini'));
    await waitFor(() => expect(
      vi.mocked(observabilityApi.getCostPerformanceDashboard).mock.calls.some(([query]) => (
        query.projectId === projectId
        && query.model === 'gpt-4o-mini'
        && !('compareStart' in query)
      )),
    ).toBe(true));
    await waitFor(() => expect(
      vi.mocked(agentOpsGovernanceMetricRiskDashboardApi.getMetricRiskDashboard)
        .mock.calls.some(([, query]) => (
          query.projectId === projectId
          && query.modelName === 'gpt-4o-mini'
          && !('compareStart' in query)
        )),
    ).toBe(true));
  });

  it('explains an empty comparison period once instead of repeating it in every KPI', async () => {
    const response = economicsResponse();
    response.kpis.forEach((kpi) => {
      kpi.deltaPercent = undefined;
    });
    vi.mocked(observabilityApi.getCostPerformanceDashboard).mockResolvedValue(response);

    renderPage();

    const kpiBand = await screen.findByRole('region', { name: 'Ключевые показатели' });
    expect(within(kpiBand).getByText(
      'Для предыдущего периода нет данных, поэтому динамика пока не рассчитана.',
    )).toBeTruthy();
    expect(within(kpiBand).queryByText('Сравнение недоступно')).toBeNull();
    expect(kpiBand.querySelectorAll('[data-kpi-comparison]')).toHaveLength(0);
  });
});

const SEMANTIC_AGENT = 'push-message-semantic-evaluator';
