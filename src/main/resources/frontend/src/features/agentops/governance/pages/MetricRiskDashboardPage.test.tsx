import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import type React from 'react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { useRouter } from '../../../../hooks/useRouter';
import {
  useCreateMetricNote,
  useMetricNotes,
  useMetricRiskDashboard,
  useMetricRiskDashboardRuns,
  useUpdateAgentOpsRecommendationStatus,
  useUpdateMetricNoteStatus,
} from '../hooks/useAgentOpsGovernanceQueries';
import { MetricRiskDashboardResponse } from '../types';
import { MetricRiskDashboardPage } from './MetricRiskDashboardPage';

vi.mock('../../../../hooks/useRouter', () => ({
  useRouter: vi.fn(),
}));

vi.mock('../hooks/useAgentOpsGovernanceQueries', () => ({
  useCreateMetricNote: vi.fn(),
  useMetricNotes: vi.fn(),
  useMetricRiskDashboard: vi.fn(),
  useMetricRiskDashboardRuns: vi.fn(),
  useUpdateAgentOpsRecommendationStatus: vi.fn(),
  useUpdateMetricNoteStatus: vi.fn(),
}));

vi.mock('recharts', async () => {
  const actual = await vi.importActual<typeof import('recharts')>('recharts');
  return {
    ...actual,
    ResponsiveContainer: ({ children }: { children: React.ReactNode }) => children,
  };
});

class ResizeObserverMock {
  observe = vi.fn();
  unobserve = vi.fn();
  disconnect = vi.fn();
}

Object.defineProperty(window, 'ResizeObserver', {
  writable: true,
  configurable: true,
  value: ResizeObserverMock,
});

const dashboard: MetricRiskDashboardResponse = {
  headerMeta: {
    generatedAt: '2026-05-07T10:00:00Z',
    metricCode: 'hallucination_risk',
    periodStart: '2026-05-01T00:00:00Z',
    periodEnd: '2026-05-07T23:59:59Z',
    baselineFound: true,
    dataFreshness: 'metric_results_signals',
  },
  summary: {
    metricCode: 'hallucination_risk',
    metricName: 'Риск галлюцинаций',
    groupName: 'Качество ответа',
    currentValue: 0.12,
    formattedValue: '12%',
    baselineValue: 0.04,
    delta: 0.08,
    formattedDelta: '+8%',
    deltaDirection: 'degraded',
    status: 'warning',
    statusReasons: ['Значение пересекло порог предупреждения, но пока ниже критического порога.'],
  },
  thresholds: {
    target: 0.05,
    warning: 0.1,
    critical: 0.15,
    formattedTarget: '5%',
    formattedWarning: '10%',
    formattedCritical: '15%',
    unit: 'ratio',
    direction: 'lower_is_better',
  },
  owner: { raw: 'ml-quality@example.com' },
  status: 'warning',
  hardGate: {
    enabled: true,
    passed: true,
    failThreshold: 0.15,
    formattedFailThreshold: '15%',
    reason: 'Контрольный порог пройден: значение ниже критического порога.',
  },
  trend: [
    { timestamp: '2026-05-06T00:00:00Z', value: 0.08, formattedValue: '8%', movingAverageValue: 0.08, formattedMovingAverageValue: '8%', status: 'warning' },
    { timestamp: '2026-05-07T00:00:00Z', value: 0.12, formattedValue: '12%', movingAverageValue: 0.1, formattedMovingAverageValue: '10%', status: 'warning' },
  ],
  distribution: {
    target: 0.05,
    warning: 0.1,
    critical: 0.15,
    buckets: [
      { code: 'target_or_better', label: '0 - цель', count: 2, percent: 40, status: 'pass', criticalRunCount: 0, criticalRunPercent: 0, drillDownParams: { metricCode: 'hallucination_risk', bucketCode: 'target_or_better' } },
      { code: 'above_critical', label: 'Выше критического', minInclusive: 0.15, count: 1, percent: 20, status: 'critical', criticalRunCount: 1, criticalRunPercent: 20, drillDownParams: { metricCode: 'hallucination_risk', bucketCode: 'above_critical', minValue: '0.15', includeMin: 'false', criticalOnly: 'true' } },
    ],
  },
  agentBreakdown: [
    { entityType: 'agent', code: 'SupportAgent', name: 'SupportAgent', currentValue: 0.12, formattedCurrentValue: '12%', baselineValue: 0.04, formattedBaselineValue: '4%', delta: 0.08, formattedDelta: '+8%', deltaPercent: 200, formattedDeltaPercent: '+200%', deltaDirection: 'degraded', status: 'warning', runCount: 4, formattedRunSharePercent: '80%', drillDownParams: { agentName: 'SupportAgent' } },
  ],
  modelBreakdown: [
    { entityType: 'model', code: 'gpt-4o', name: 'gpt-4o', currentValue: 0.13, formattedCurrentValue: '13%', baselineValue: 0.05, formattedBaselineValue: '5%', delta: 0.08, formattedDelta: '+8%', deltaPercent: 160, formattedDeltaPercent: '+160%', deltaDirection: 'degraded', status: 'warning', runCount: 3, formattedRunSharePercent: '60%', totalTokens: 12000, formattedTokenSharePercent: '75%', drillDownParams: { modelName: 'gpt-4o' } },
  ],
  scenarioPackageBreakdown: [
    { entityType: 'scenario_package', code: 'enterprise_faq', name: 'Корпоративная база FAQ', currentValue: 0.18, formattedCurrentValue: '18%', baselineValue: 0.03, formattedBaselineValue: '3%', delta: 0.15, formattedDelta: '+15%', deltaPercent: 500, formattedDeltaPercent: '+500%', deltaDirection: 'degraded', status: 'critical', runCount: 2, formattedRunSharePercent: '40%', drillDownParams: { scenarioPackageCode: 'enterprise_faq' } },
  ],
  baselineComparison: [
    { metricCode: 'hallucination_risk', metricName: 'Риск галлюцинаций', formattedCurrentValue: '12%', formattedBaselineValue: '4%', formattedDelta: '+8%', status: 'warning' },
    { metricCode: 'citation_coverage', metricName: 'Покрытие цитатами', formattedCurrentValue: '72%', formattedBaselineValue: '80%', formattedDelta: '-8%', status: 'warning' },
  ],
  latestRuns: [
    {
      runId: 'run-1',
      modelVersionId: 'model-1',
      projectId: 'project-1',
      startedAt: '2026-05-07T09:00:00Z',
      agentName: 'SupportAgent',
      modelName: 'gpt-4o',
      totalTokens: 12000,
      inputTokens: 9000,
      outputTokens: 3000,
      scenarioName: 'Возврат средств',
      scenarioPackageCode: 'enterprise_faq',
      scenarioPackageName: 'Корпоративная база FAQ',
      metricValue: 0.18,
      formattedMetricValue: '18%',
      status: 'critical',
      comment: 'неподтвержденные утверждения: 2',
      inspectorPath: '/agentops/run-inspector?runId=run-1&selectedMetricCode=hallucination_risk',
    },
  ],
  metricDetails: {
    formula: 'unsupported_claim_count / answer_claim_count',
    signalSource: 'LLM-судья',
    sourceType: 'evaluation',
    normalization: 'min_max_inverse',
    defaultAggregation: 'max',
  },
  sourceSignals: [
    { code: 'source_attribution_score', displayName: 'Точность атрибуции источников', role: 'supporting', sourceName: 'Ответ модели', qualityStatus: 'unknown', drillDownParams: { selectedSignalCode: 'source_attribution_score' } },
  ],
  affectedProfiles: ['prod-quality'],
  scoreContribution: { formattedWeightPercent: '25%', formattedContribution: '-4.0' },
  relatedMetrics: [
    { metricCode: 'citation_coverage', metricName: 'Покрытие цитатами', formattedCurrentValue: '72%', formattedDelta: '-8%', status: 'warning' },
  ],
  anomalies: [
    { code: 'critical_tail_runs', title: 'Запуски выше критического порога', severity: 'high', segmentType: 'bucket', segmentName: 'above_critical', formattedActualValue: '18%', explanation: 'Найдено 1 запусков выше критического порога.' },
  ],
  tokenCorrelation: {
    coefficientType: 'spearman',
    coefficient: 0.68,
    formattedCoefficient: '0.68',
    sampleSize: 3,
    sufficientData: true,
    explanation: 'Есть заметная связь между объемом токенов и задержкой.',
    points: [
      { runId: 'run-1', timestamp: '2026-05-07T09:00:00Z', agentName: 'SupportAgent', modelName: 'gpt-4o', latencyValue: 0.18, formattedLatencyValue: '18%', totalTokens: 12000, status: 'critical' },
      { runId: 'run-2', timestamp: '2026-05-07T08:00:00Z', agentName: 'SupportAgent', modelName: 'gpt-4o', latencyValue: 0.12, formattedLatencyValue: '12%', totalTokens: 9000, status: 'warning' },
      { runId: 'run-3', timestamp: '2026-05-07T07:00:00Z', agentName: 'DataAgent', modelName: 'claude-3-5-sonnet', latencyValue: 0.04, formattedLatencyValue: '4%', totalTokens: 2000, status: 'pass' },
    ],
  },
  analysisPanel: {
    detectedAnomalies: [
      { code: 'critical_tail_runs', title: 'Запуски выше критического порога', description: 'Найдено 1 запусков выше критического порога.', severity: 'high' },
    ],
    affectedAgents: [
      { entityType: 'agent', code: 'SupportAgent', name: 'SupportAgent', formattedImpactValue: '12%', formattedSharePercent: '80%', runCount: 4, status: 'warning', drillDownParams: { agentName: 'SupportAgent' } },
    ],
    affectedModels: [
      { entityType: 'model', code: 'gpt-4o', name: 'gpt-4o', formattedImpactValue: '13%', formattedSharePercent: '60%', runCount: 3, status: 'warning', drillDownParams: { modelName: 'gpt-4o' } },
    ],
    possibleCauses: [
      { code: 'token_latency_correlation', title: 'Задержка растет вместе с количеством токенов', description: 'Оптимизируйте контекст извлечения.', severity: 'medium' },
    ],
    recommendedActions: [
      { code: 'improve_grounding', title: 'Усилить привязку к базе знаний', description: 'Проверьте извлеченный контекст.', priority: 'high', metricCode: 'hallucination_risk', segmentType: 'bucket', segmentName: 'above_critical', sourceAnomalyCode: 'critical_tail_runs', expectedImpact: { risk_reduction_pp: '2-5' } },
    ],
    relatedLinks: [
      { code: 'metric_citation_coverage', title: 'Покрытие цитатами', type: 'metric', path: '/agentops/metrics/citation_coverage/risk-dashboard' },
    ],
  },
  recommendedActions: [
    { code: 'improve_grounding', title: 'Усилить привязку к базе знаний', description: 'Проверьте извлеченный контекст.', priority: 'high', metricCode: 'hallucination_risk', segmentType: 'bucket', segmentName: 'above_critical', sourceAnomalyCode: 'critical_tail_runs', expectedImpact: { risk_reduction_pp: '2-5' } },
  ],
  pageMeta: { limit: 20, returnedLatestRuns: 1, totalMetricResults: 5, totalBaselineResults: 5 },
};

const noDataDashboard: MetricRiskDashboardResponse = {
  ...dashboard,
  headerMeta: {
    ...dashboard.headerMeta,
    baselineFound: false,
    dataFreshness: 'нет данных',
  },
  summary: {
    ...dashboard.summary,
    currentValue: null,
    formattedValue: null,
    baselineValue: null,
    delta: null,
    formattedDelta: null,
    formattedDeltaPercent: null,
    status: 'no_data',
    statusReasons: ['Нет фактических результатов метрики за выбранный период.'],
  },
  status: 'no_data',
  hardGate: {
    enabled: true,
    evaluated: false,
    passed: false,
    failThreshold: 0.15,
    formattedFailThreshold: '15%',
    reason: 'Нет числового значения за период; контрольный порог не оценён.',
  },
  trend: [],
  distribution: { ...dashboard.distribution!, buckets: [] },
  agentBreakdown: [],
  modelBreakdown: [],
  scenarioPackageBreakdown: [],
  baselineComparison: [],
  latestRuns: [
    {
      runId: 'run-no-data-1',
      calculatedAt: '2026-05-07T09:00:00Z',
      agentName: 'SeedAgent',
      status: 'no_data',
      comment: 'Metric formula operands are missing or the expression is unsupported',
      inspectorPath: '/agentops/run-inspector?runId=run-no-data-1&selectedMetricCode=seed_stability',
    },
    {
      runId: 'run-no-data-2',
      calculatedAt: '2026-05-06T09:00:00Z',
      agentName: 'ReplayAgent',
      status: 'no_data',
      comment: 'Metric formula operands are missing or the expression is unsupported',
    },
  ],
  sourceSignals: [],
  dataQuality: {
    status: 'no_data',
    currentSamples: 0,
    baselineSamples: 0,
    currentAttempts: 2,
    baselineAttempts: 1,
    missingCurrentValues: 2,
    missingBaselineValues: 1,
    sourceSignalCount: 0,
    latestAttemptAt: '2026-05-07T09:00:00Z',
    collectionIssues: [
      {
        reason: 'Metric formula operands are missing or the expression is unsupported',
        count: 2,
      },
    ],
    warnings: ['За выбранный период было 2 попытки расчёта, но ни одна не дала числового значения.'],
  },
  anomalies: [],
  relatedMetrics: [],
  recommendedActions: [],
  analysisPanel: {
    detectedAnomalies: [],
    affectedAgents: [],
    affectedModels: [],
    possibleCauses: [],
    recommendedActions: [],
    relatedLinks: [],
  },
  pageMeta: {
    limit: 20,
    returnedLatestRuns: 2,
    totalMetricResults: 0,
    totalBaselineResults: 0,
    totalMetricAttempts: 2,
    totalBaselineAttempts: 1,
  },
};

const renderDashboard = (
  pathname = '/agentops/metrics/hallucination_risk/risk-dashboard',
  response: MetricRiskDashboardResponse = dashboard
) => {
  const navigate = vi.fn();
  vi.mocked(useRouter).mockReturnValue({
    pathname,
    search: '',
    sessionId: null,
    navigate,
  });
  vi.mocked(useMetricRiskDashboard).mockReturnValue({
    data: response,
    isLoading: false,
    isFetching: false,
    error: null,
    refetch: vi.fn(),
  } as unknown as ReturnType<typeof useMetricRiskDashboard>);
  vi.mocked(useMetricRiskDashboardRuns).mockReturnValue({
    data: response.latestRuns,
    isLoading: false,
    isFetching: false,
    error: null,
    refetch: vi.fn(),
  } as unknown as ReturnType<typeof useMetricRiskDashboardRuns>);
  vi.mocked(useMetricNotes).mockReturnValue({
    data: [
      {
        id: 'note-1',
        metricCode: 'hallucination_risk',
        body: 'Проверить последние изменения промпта',
        status: 'open',
        createdBy: 'qa-lead',
        updatedAt: '2026-05-07T10:00:00Z',
      },
    ],
    isLoading: false,
    isFetching: false,
    error: null,
    refetch: vi.fn(),
  } as unknown as ReturnType<typeof useMetricNotes>);
  vi.mocked(useCreateMetricNote).mockReturnValue({
    mutate: vi.fn(),
    isPending: false,
  } as unknown as ReturnType<typeof useCreateMetricNote>);
  vi.mocked(useUpdateMetricNoteStatus).mockReturnValue({
    mutate: vi.fn(),
    isPending: false,
  } as unknown as ReturnType<typeof useUpdateMetricNoteStatus>);
  vi.mocked(useUpdateAgentOpsRecommendationStatus).mockReturnValue({
    mutate: vi.fn(),
    isPending: false,
  } as unknown as ReturnType<typeof useUpdateAgentOpsRecommendationStatus>);

  return { navigate, view: render(<MetricRiskDashboardPage />) };
};

describe('Страница панели риска метрики', () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('отображает секции панели и открывает инспектор из последнего запуска', () => {
    const { navigate } = renderDashboard();

    expect(screen.getAllByText('12%').length).toBeGreaterThan(0);
    expect(screen.getByText('Метрики')).toBeTruthy();
    expect(screen.getAllByText('Детали метрики').length).toBeGreaterThan(0);
    expect(screen.getByText('Текущее значение')).toBeTruthy();
    expect(screen.getByText('Базовый период')).toBeTruthy();
    expect(screen.getAllByText('Статус').length).toBeGreaterThan(0);
    expect(screen.getByText('Распределение')).toBeTruthy();
    expect(screen.getByText('Исходные сигналы')).toBeTruthy();
    expect(screen.getByText('Корреляция с токенами')).toBeTruthy();
    expect(screen.getByText('Модели с наибольшей задержкой')).toBeTruthy();
    expect(screen.getByText('Анализ метрики')).toBeTruthy();
    expect(screen.getAllByText('gpt-4o').length).toBeGreaterThan(0);
    expect(screen.getAllByText('Покрытие цитатами').length).toBeGreaterThan(0);
    expect(screen.getByText('Запуски выше критического порога')).toBeTruthy();
    expect(screen.queryByText('Экспорт')).toBeNull();
    expect(screen.queryByText('Импорт')).toBeNull();

    fireEvent.click(screen.getAllByTitle('Инспектор запуска')[0]);
    expect(navigate).toHaveBeenCalledWith('/agentops/run-inspector?runId=run-1&selectedMetricCode=hallucination_risk');
  });

  it('отделяет неуспешные попытки расчёта от фактических измерений', () => {
    const { navigate } = renderDashboard(
      '/agentops/metrics/seed_stability/risk-dashboard',
      noDataDashboard
    );

    expect(screen.getByTestId('metric-risk-no-data')).toBeTruthy();
    expect(screen.getByText('Метрика не рассчитана')).toBeTruthy();
    expect(screen.getByText(/найдено 2 попытки расчёта/)).toBeTruthy();
    expect(screen.getAllByText('Не хватает операндов формулы или выражение пока не поддерживается.')).toHaveLength(3);
    expect(screen.getByText('Metric formula operands are missing or the expression is unsupported')).toBeTruthy();
    expect(screen.getByText('SeedAgent')).toBeTruthy();
    expect(screen.getByText('ReplayAgent')).toBeTruthy();
    expect(screen.queryByText('Распределение')).toBeNull();
    expect(screen.queryByText('0% к базовой линии')).toBeNull();

    fireEvent.click(screen.getByRole('button', { name: 'Открыть источник расчёта SeedAgent' }));
    expect(navigate).toHaveBeenCalledWith('/agentops/run-inspector?runId=run-no-data-1&selectedMetricCode=seed_stability');
  });

  it('перенаправляет резервный маршрут без metricCode в каталог метрик', () => {
    const { navigate } = renderDashboard('/agentops/metrics/');

    expect(navigate).toHaveBeenCalledWith('/agentops/metric-catalog');
  });

  it('перенаправляет маршрут метрик без завершающего слэша', () => {
    const { navigate } = renderDashboard('/agentops/metrics');

    expect(navigate).toHaveBeenCalledWith('/agentops/metric-catalog');
  });

  it('передает выбранный шаг тренда в запрос панели метрики', () => {
    renderDashboard();

    fireEvent.change(screen.getByLabelText('Шаг'), { target: { value: '15m' } });

    expect(vi.mocked(useMetricRiskDashboard)).toHaveBeenLastCalledWith(
      'hallucination_risk',
      expect.objectContaining({ granularity: '15m' })
    );
    expect(screen.getByLabelText('Пороги')).toBeTruthy();
  });

  it('выбирает диапазон распределения и передает параметры детализации в запрос запусков', () => {
    renderDashboard();

    fireEvent.click(screen.getByRole('button', { name: /Выше критического/ }));

    expect(vi.mocked(useMetricRiskDashboardRuns)).toHaveBeenLastCalledWith(
      'hallucination_risk',
      expect.objectContaining({
        minValue: '0.15',
        includeMin: 'false',
        criticalOnly: 'true',
      }),
      true
    );
    expect(screen.getByText(/диапазона: Выше критического/)).toBeTruthy();

    fireEvent.click(screen.getByText('Сбросить'));
    expect(screen.queryByText(/диапазона: Выше критического/)).toBeNull();
  });

  it('применяет фильтры разрезов и не отправляет период при некорректном диапазоне дат', () => {
    const { view } = renderDashboard();

    fireEvent.click(screen.getAllByTitle('Детализация')[0]);
    expect(vi.mocked(useMetricRiskDashboard)).toHaveBeenLastCalledWith(
      'hallucination_risk',
      expect.objectContaining({ agentName: 'SupportAgent' })
    );

    fireEvent.click(screen.getByRole('button', { name: /gpt-4o/ }));
    expect(vi.mocked(useMetricRiskDashboard)).toHaveBeenLastCalledWith(
      'hallucination_risk',
      expect.objectContaining({ modelName: 'gpt-4o' })
    );

    const dateInputs = view.container.querySelectorAll<HTMLInputElement>('input[type="date"]');
    fireEvent.change(dateInputs[0], { target: { value: '2026-05-07' } });
    fireEvent.change(dateInputs[1], { target: { value: '2026-04-30' } });

    expect(dateInputs[0].getAttribute('aria-invalid')).toBe('true');
    expect(dateInputs[1].getAttribute('aria-invalid')).toBe('true');
    expect(vi.mocked(useMetricRiskDashboard)).toHaveBeenLastCalledWith(
      'hallucination_risk',
      expect.objectContaining({
        start: undefined,
        end: undefined,
      })
    );
  });
});
