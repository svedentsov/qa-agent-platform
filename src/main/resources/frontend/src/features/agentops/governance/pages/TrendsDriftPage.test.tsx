import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { useRouter } from '../../../../hooks/useRouter';
import { useTrendsDriftDashboard } from '../hooks/useAgentOpsGovernanceQueries';
import { TrendsDriftDashboardResponse } from '../types';
import { TrendsDriftPage } from './TrendsDriftPage';

vi.mock('../../../../hooks/useRouter', () => ({
  useRouter: vi.fn(),
}));

vi.mock('../hooks/useAgentOpsGovernanceQueries', () => ({
  useTrendsDriftDashboard: vi.fn(),
}));

vi.mock('recharts', async () => {
  const React = await import('react');
  const Container = ({ children }: { children?: React.ReactNode }) => React.createElement('div', null, children);
  const Leaf = () => React.createElement('div');
  return {
    CartesianGrid: Leaf,
    Line: Leaf,
    LineChart: Container,
    ResponsiveContainer: Container,
    Tooltip: Leaf,
    XAxis: Leaf,
    YAxis: Leaf,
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

const dashboard: TrendsDriftDashboardResponse = {
  headerMeta: {
    generatedAt: '2026-05-07T10:00:00Z',
    periodStart: '2026-05-01T00:00:00Z',
    periodEnd: '2026-05-07T23:59:59Z',
    compareStart: '2026-04-24T00:00:00Z',
    compareEnd: '2026-04-30T23:59:59Z',
    currentBucketStart: '2026-05-07T00:00:00Z',
    currentBucketEnd: '2026-05-08T00:00:00Z',
    baselineWindowStart: '2026-04-24T00:00:00Z',
    baselineWindowEnd: '2026-04-30T23:59:59Z',
    baselineFound: true,
    dataFreshness: 'fresh',
    dataQualityStatus: 'full_data',
    selectedMetricCode: 'success_rate',
    selectedAgentName: 'Агент поддержки',
  },
  filters: {
    metricCodes: ['success_rate', 'reliability', 'hallucination_risk'],
    groupBy: 'agent',
    interval: 'day',
    selectedMetricCode: 'success_rate',
    selectedAgentName: 'Агент поддержки',
    availableMetricCodes: ['success_rate', 'reliability', 'hallucination_risk'],
    availableAgentNames: ['Агент поддержки', 'Исследовательский агент'],
    availableAgentLevels: ['L4', 'L3'],
    availableSeverities: ['high', 'medium', 'low'],
    availableStatuses: ['active', 'watching', 'normal'],
  },
  kpis: [
    {
      key: 'success_rate',
      title: 'Доля успешных запусков',
      value: 0.961,
      formattedValue: '96.1%',
      delta: -0.087,
      formattedDelta: '-8.7 п.п.',
      deltaDirection: 'degraded',
      severity: 'high',
      sourceMetricCode: 'success_rate',
      sourceType: 'runtime',
    },
    {
      key: 'reliability',
      title: 'Надежность',
      value: 0.942,
      formattedValue: '94.2%',
      delta: 0.004,
      formattedDelta: '+0.4 п.п.',
      deltaDirection: 'improved',
      severity: 'low',
      sourceMetricCode: 'reliability',
      sourceType: 'runtime',
    },
  ],
  metricTrends: [
    {
      metricCode: 'success_rate',
      metricName: 'Доля успешных запусков',
      unit: 'ratio',
      direction: 'higher_is_better',
      points: [
        { timestamp: '2026-05-06T00:00:00Z', value: 0.948, formattedValue: '94.8%', severity: 'low' },
        { timestamp: '2026-05-07T00:00:00Z', value: 0.861, formattedValue: '86.1%', severity: 'high' },
      ],
    },
    {
      metricCode: 'reliability',
      metricName: 'Надежность',
      unit: 'ratio',
      direction: 'higher_is_better',
      points: [
        { timestamp: '2026-05-06T00:00:00Z', value: 0.938, formattedValue: '93.8%', severity: 'low' },
        { timestamp: '2026-05-07T00:00:00Z', value: 0.942, formattedValue: '94.2%', severity: 'low' },
      ],
    },
  ],
  driftHeatmap: {
    metricCodes: ['success_rate', 'reliability'],
    metricNames: ['Доля успешных запусков', 'Надежность'],
    metricGroups: [
      {
        groupCode: 'answer_quality',
        groupName: 'Качество ответов',
        startIndex: 0,
        span: 2,
        metricCodes: ['success_rate', 'reliability'],
      },
    ],
    rows: [
      {
        agentName: 'Агент поддержки',
        agentLevel: 'L4',
        maxSeverity: 'high',
        cells: [
          {
            agentName: 'Агент поддержки',
            agentLevel: 'L4',
            metricCode: 'success_rate',
            metricName: 'Доля успешных запусков',
            currentValue: 0.861,
            formattedCurrentValue: '86.1%',
            baselineValue: 0.948,
            formattedBaselineValue: '94.8%',
            delta: -0.087,
            formattedDelta: '-8.7 п.п.',
            zScore: -2.3,
            driftScore: 0.78,
            severity: 'high',
            status: 'active',
            direction: 'higher_is_better',
            unit: 'ratio',
            groupCode: 'answer_quality',
            groupName: 'Качество ответов',
            sourceType: 'runtime',
            lastSeenAt: '2026-05-07T09:00:00Z',
          },
          {
            agentName: 'Агент поддержки',
            agentLevel: 'L4',
            metricCode: 'reliability',
            metricName: 'Надежность',
            currentValue: 0.942,
            formattedCurrentValue: '94.2%',
            baselineValue: 0.938,
            formattedBaselineValue: '93.8%',
            delta: 0.004,
            formattedDelta: '+0.4 п.п.',
            zScore: 0.4,
            driftScore: 0.12,
            severity: 'low',
            status: 'normal',
            direction: 'higher_is_better',
            unit: 'ratio',
            groupCode: 'answer_quality',
            groupName: 'Качество ответов',
            sourceType: 'runtime',
            lastSeenAt: '2026-05-07T09:00:00Z',
          },
        ],
      },
    ],
    minZScore: -2.3,
    maxZScore: 0.4,
  },
  regressions: [
    {
      anomalyId: 'regression-1',
      detectedAt: '2026-05-07T09:00:00Z',
      agentName: 'Агент поддержки',
      agentLevel: 'L4',
      metricCode: 'success_rate',
      metricName: 'Доля успешных запусков',
      severity: 'high',
      delta: -0.087,
      formattedDelta: '-8.7 п.п.',
      zScore: -2.3,
      duration: '3 ч 12 мин',
      status: 'active',
      currentValue: 0.861,
      formattedCurrentValue: '86.1%',
      baselineValue: 0.948,
      formattedBaselineValue: '94.8%',
      unit: 'ratio',
      direction: 'higher_is_better',
      linkedRunCount: 4,
      anomalyType: 'signal_anomaly',
      relatedRunIds: ['10000000-0000-0000-0000-000000000001'],
      drillDownParams: {
        metricCode: 'success_rate',
        agentName: 'Агент поддержки',
        start: '2026-05-07T00:00:00Z',
        end: '2026-05-08T00:00:00Z',
        metricRiskPath: '/agentops/metrics/success_rate/risk-dashboard',
        signalAnomaliesPath: '/agentops/signal-anomalies?signalCode=success_rate',
        runId: '10000000-0000-0000-0000-000000000001',
        runInspectorPath: '/agentops/run-inspector?runId=10000000-0000-0000-0000-000000000001&selectedMetricCode=success_rate',
      },
    },
  ],
  selectedDrift: {
    title: 'Дрейф: доля успешных запусков',
    metricCode: 'success_rate',
    metricName: 'Доля успешных запусков',
    agentName: 'Агент поддержки',
    severity: 'high',
    status: 'active',
    explanation: 'Доля успешных запусков снизилась относительно базовой линии.',
    currentValue: 0.861,
    formattedCurrentValue: '86.1%',
    baselineValue: 0.948,
    formattedBaselineValue: '94.8%',
    delta: -0.087,
      formattedDelta: '-8.7 п.п.',
    relativeDeltaPercent: -9.2,
    zScore: -2.3,
    periodStart: '2026-05-01T00:00:00Z',
    periodEnd: '2026-05-07T23:59:59Z',
    compareStart: '2026-04-24T00:00:00Z',
    compareEnd: '2026-04-30T23:59:59Z',
    affectedAgents: [
      { agentName: 'Агент поддержки', agentLevel: 'L4', formattedCurrentValue: '86.1%', formattedBaselineValue: '94.8%', formattedDelta: '-8.7 п.п.', severity: 'high' },
      { agentName: 'Исследовательский агент', agentLevel: 'L3', formattedCurrentValue: '90.2%', formattedBaselineValue: '92.3%', formattedDelta: '-2.1 п.п.', severity: 'medium' },
    ],
    verdictChanges: [
      { agentName: 'Агент поддержки', agentLevel: 'L4', fromVerdict: 'pass', toVerdict: 'warn', currentScore: 86, baselineScore: 95 },
    ],
    verdictDistribution: [
      { category: 'positive', label: 'Позитивный', currentCount: 1, baselineCount: 2, currentPercent: 50, baselinePercent: 100, deltaPercent: -50, formattedCurrentPercent: '50%', formattedBaselinePercent: '100%', formattedDeltaPercent: '-50 п.п.' },
      { category: 'borderline', label: 'Пограничный', currentCount: 1, baselineCount: 0, currentPercent: 50, baselinePercent: 0, deltaPercent: 50, formattedCurrentPercent: '50%', formattedBaselinePercent: '0%', formattedDeltaPercent: '+50 п.п.' },
      { category: 'negative', label: 'Негативный', currentCount: 0, baselineCount: 0, currentPercent: 0, baselinePercent: 0, deltaPercent: 0, formattedCurrentPercent: '0%', formattedBaselinePercent: '0%', formattedDeltaPercent: '0 п.п.' },
    ],
    alertStatus: {
      sourceAlertId: 'signal-anomaly-1',
      level: 'high',
      createdAt: '2026-05-07T08:45:00Z',
      openedAt: '2026-05-07T08:45:00Z',
      lastTriggeredAt: '2026-05-07T09:42:00Z',
      frequency: 'каждые 15 мин',
      channel: '#ai-observability',
      channels: ['email', 'slack'],
      status: 'active',
    },
    recommendedActions: [
      {
        code: 'inspect_recent_changes',
        title: 'Проверить регрессию оценки',
        description: 'Проверить последние изменения промптов и политик.',
        priority: 'high',
        status: 'open',
        actionType: 'analysis',
        metricCode: 'success_rate',
        agentName: 'Агент поддержки',
      },
    ],
    drillDownParams: {
      metricCode: 'success_rate',
      agentName: 'Агент поддержки',
      start: '2026-05-07T00:00:00Z',
      end: '2026-05-08T00:00:00Z',
      metricRiskPath: '/agentops/metrics/success_rate/risk-dashboard',
      signalAnomaliesPath: '/agentops/signal-anomalies?signalCode=success_rate',
      runId: '10000000-0000-0000-0000-000000000001',
      compareStart: '2026-04-24T00:00:00Z',
      compareEnd: '2026-04-30T23:59:59Z',
      runInspectorPath: '/agentops/run-inspector?runId=10000000-0000-0000-0000-000000000001&selectedMetricCode=success_rate',
    },
    relatedLinks: [
      {
        code: 'metric_risk',
        title: 'Открыть risk dashboard метрики',
        type: 'metric',
        path: '/agentops/metrics/success_rate/risk-dashboard?agentName=%D0%90%D0%B3%D0%B5%D0%BD%D1%82+%D0%BF%D0%BE%D0%B4%D0%B4%D0%B5%D1%80%D0%B6%D0%BA%D0%B8&start=2026-05-07T00%3A00%3A00Z&end=2026-05-08T00%3A00%3A00Z&compareStart=2026-04-24T00%3A00%3A00Z&compareEnd=2026-04-30T23%3A59%3A59Z',
      },
    ],
    recentChanges: [
      {
        entityType: 'metric_definition',
        entityName: 'success_rate',
        action: 'update',
        actor: 'qa-owner',
        changedAt: '2026-05-06T09:30:00Z',
        details: { code: 'success_rate' },
      },
      {
        entityType: 'evaluation_model_version',
        entityName: '0.2.0',
        action: 'update_rules',
        actor: 'ml-owner',
        changedAt: '2026-05-05T14:20:00Z',
        details: { rulesCount: 3 },
      },
    ],
  },
  dataQuality: {
    status: 'full_data',
    currentSampleCount: 42,
    baselineSampleCount: 39,
    baselineFound: true,
    warnings: [],
    notes: [],
  },
  pageMeta: {
    offset: 0,
    limit: 50,
    returned: 1,
    total: 1,
    hasMore: false,
  },
};

const emptyDashboard: TrendsDriftDashboardResponse = {
  headerMeta: {
    generatedAt: '2026-05-07T10:00:00Z',
    baselineFound: false,
    dataFreshness: 'stale',
    dataQualityStatus: 'partial_data',
  },
  filters: {
    availableMetricCodes: ['success_rate'],
    availableAgentLevels: ['L4'],
    metricCodes: ['success_rate'],
  },
  kpis: [],
  metricTrends: [],
  driftHeatmap: {
    metricCodes: ['success_rate'],
    metricNames: ['Доля успешных запусков'],
    metricGroups: [
      {
        groupCode: 'answer_quality',
        groupName: 'Качество ответов',
        startIndex: 0,
        span: 1,
        metricCodes: ['success_rate'],
      },
    ],
    rows: [],
  },
  regressions: [],
  selectedDrift: null,
  dataQuality: {
    status: 'partial_data',
    currentSampleCount: 1,
    baselineSampleCount: 0,
    baselineFound: false,
    warnings: ['Нет базовой линии для выбранного периода.'],
  },
  pageMeta: {
    offset: 0,
    limit: 50,
    returned: 0,
    total: 0,
    hasMore: false,
  },
};

const renderPage = (response: TrendsDriftDashboardResponse = dashboard) => {
  const navigate = vi.fn();
  vi.mocked(useRouter).mockReturnValue({
    pathname: '/agentops/trends-drift',
    search: '',
    sessionId: null,
    navigate,
  });
  vi.mocked(useTrendsDriftDashboard).mockReturnValue({
    data: response,
    isLoading: false,
    isFetching: false,
    error: null,
    refetch: vi.fn(),
  } as unknown as ReturnType<typeof useTrendsDriftDashboard>);
  return { navigate, view: render(<TrendsDriftPage />) };
};

describe('Страница трендов и дрейфа', () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('показывает KPI, тренды, тепловую карту, регрессии, выбранный дрейф и не содержит экспорт/импорт', () => {
    renderPage();

    expect(screen.getAllByText('Доля успешных запусков').length).toBeGreaterThan(0);
    expect(screen.getByText('96.1%')).toBeTruthy();
    expect(screen.getAllByText('Агент поддержки').length).toBeGreaterThan(0);
    expect(screen.getByText('Аномалия')).toBeTruthy();
    expect(screen.getByText('Обнаружен дрейф')).toBeTruthy();
    expect(screen.getByText('Качество ответов')).toBeTruthy();
    expect(screen.getByText('Изменение вердиктов')).toBeTruthy();
    expect(screen.getByText('Позитивный')).toBeTruthy();
    expect(screen.getByText('Электронная почта')).toBeTruthy();
    expect(screen.getByText('Slack')).toBeTruthy();
    expect(screen.getByText('Последние изменения')).toBeTruthy();
    expect(screen.getAllByText('success_rate').length).toBeGreaterThan(0);
    expect(screen.getByText('0.2.0')).toBeTruthy();
    expect(screen.getByRole('button', { name: /Открыть анализ дрейфа/i })).toBeTruthy();
    expect(screen.getByText('Проверить регрессию оценки')).toBeTruthy();
    expect(screen.queryByText(/export|экспорт/i)).toBeNull();
    expect(screen.queryByText(/import|импорт/i)).toBeNull();
    expect(screen.queryByText(/download|скачать/i)).toBeNull();
  });

  it('использует drill-down параметры выбранного дрейфа для навигации', () => {
    const { navigate } = renderPage();

    fireEvent.click(screen.getByRole('button', { name: /Открыть анализ дрейфа/i }));
    expect(navigate).toHaveBeenLastCalledWith('/agentops/metrics/success_rate/risk-dashboard?agentName=%D0%90%D0%B3%D0%B5%D0%BD%D1%82+%D0%BF%D0%BE%D0%B4%D0%B4%D0%B5%D1%80%D0%B6%D0%BA%D0%B8&start=2026-05-07T00%3A00%3A00Z&end=2026-05-08T00%3A00%3A00Z&compareStart=2026-04-24T00%3A00%3A00Z&compareEnd=2026-04-30T23%3A59%3A59Z');
  });

  it('выбирает ячейку тепловой карты и передает выбранного агента и метрику в hook панели', () => {
    renderPage();

    fireEvent.click(screen.getByTitle('Надежность: 94.2% / 93.8%'));

    expect(vi.mocked(useTrendsDriftDashboard)).toHaveBeenLastCalledWith(
      expect.objectContaining({
        selectedMetricCode: 'reliability',
        selectedAgentName: 'Агент поддержки',
      })
    );
  });

  it('не передает даты в запрос при некорректном диапазоне', () => {
    const { view } = renderPage();

    const dateInputs = view.container.querySelectorAll<HTMLInputElement>('input[type="date"]');
    fireEvent.change(dateInputs[0], { target: { value: '2026-05-08' } });
    fireEvent.change(dateInputs[1], { target: { value: '2026-05-01' } });

    expect(vi.mocked(useTrendsDriftDashboard)).toHaveBeenLastCalledWith(
      expect.objectContaining({
        start: undefined,
        end: undefined,
        compareStart: undefined,
        compareEnd: undefined,
      })
    );
  });

  it('показывает пустое состояние, частичные данные и отсутствие базовой линии', () => {
    renderPage(emptyDashboard);

    expect(screen.getAllByText('Доля успешных запусков').length).toBeGreaterThan(0);
    expect(screen.getByText('Нет базовой линии для выбранного периода.')).toBeTruthy();
    expect(screen.getAllByText(/тепловой карты/i).length).toBeGreaterThan(0);
    expect(screen.queryByText('Открыть анализ дрейфа')).toBeNull();
  });
});
