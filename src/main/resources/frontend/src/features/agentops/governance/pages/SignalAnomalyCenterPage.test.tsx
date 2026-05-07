import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { useRouter } from '../../../../hooks/useRouter';
import { useSignalAnomalyDashboard } from '../hooks/useAgentOpsGovernanceQueries';
import { SignalAnomalyDashboardResponse } from '../types';
import { SignalAnomalyCenterPage } from './SignalAnomalyCenterPage';

vi.mock('../../../../hooks/useRouter', () => ({
  useRouter: vi.fn(),
}));

vi.mock('../hooks/useAgentOpsGovernanceQueries', () => ({
  useSignalAnomalyDashboard: vi.fn(),
}));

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

const dashboard: SignalAnomalyDashboardResponse = {
  headerMeta: {
    generatedAt: '2026-05-07T10:00:00Z',
    periodStart: '2026-05-06T00:00:00Z',
    periodEnd: '2026-05-07T00:00:00Z',
    selectedSignalCode: 'hallucination_rate',
    dataFreshness: 'runtime_signals_with_baseline',
  },
  summary: {
    activeAnomalies: 1,
    criticalSpikes: 1,
    driftingSignals: 0,
    brokenSources: 0,
    confidenceLossPercent: 22,
    status: 'critical',
    statusReasons: ['Есть активные аномалии сигналов.'],
  },
  kpis: [
    { code: 'active_anomalies', title: 'Активные аномалии', value: 1, formattedValue: '1', status: 'critical' },
    { code: 'confidence_loss', title: 'Потеря уверенности', value: 22, formattedValue: '22%', status: 'warning' },
  ],
  signals: [
    {
      signalCode: 'hallucination_rate',
      displayName: 'Частота галлюцинаций',
      unit: 'ratio',
      direction: 'lower_is_better',
      currentValue: 0.056,
      formattedCurrentValue: '5.6%',
      expectedMin: 0.008,
      expectedMax: 0.025,
      formattedExpectedRange: '0.8% - 2.5%',
      zScore: 3.2,
      severity: 'critical',
      status: 'active',
      sampleCount: 12,
      affectedMetricCodes: ['hallucination_risk'],
      series: [
        { timestamp: '2026-05-07T08:00:00Z', observedValue: 0.014, expectedMin: 0.008, expectedMax: 0.025, anomalous: false },
        { timestamp: '2026-05-07T09:00:00Z', observedValue: 0.056, expectedMin: 0.008, expectedMax: 0.025, anomalous: true, severity: 'critical', runId: 'run-1' },
      ],
      anomalyWindows: [
        { startedAt: '2026-05-07T09:00:00Z', endedAt: '2026-05-07T09:00:00Z', peakValue: 0.056, formattedPeakValue: '5.6%', zScore: 3.2, severity: 'critical', status: 'active', sampleCount: 1 },
      ],
    },
  ],
  anomalies: [
    {
      anomalyId: 'hallucination_rate_1',
      signalCode: 'hallucination_rate',
      signalName: 'Частота галлюцинаций',
      observedValue: 0.056,
      formattedObservedValue: '5.6%',
      expectedRange: '0.8% - 2.5%',
      zScore: 3.2,
      affectedMetrics: [
        { metricCode: 'hallucination_risk', metricName: 'Риск галлюцинаций', groupCode: 'safety', direction: 'lower_is_better', impactLevel: 'very_high' },
      ],
      affectedAgents: ['Исследовательский агент'],
      severity: 'critical',
      status: 'active',
      firstDetected: '2026-05-07T09:00:00Z',
      lastDetected: '2026-05-07T09:00:00Z',
      linkedRunCount: 1,
    },
  ],
  selectedSignal: {
    signalCode: 'hallucination_rate',
    displayName: 'Частота галлюцинаций',
    overview: 'Сигнал выше ожидаемого диапазона.',
    possibleCauses: [
      { code: 'prompt_or_policy_change', title: 'Изменение промпта или инструкций', description: 'Ослабление инструкций привязки к источникам.', confidence: 0.82 },
    ],
    relatedRuns: [
      {
        runId: 'run-1',
        agentName: 'Исследовательский агент',
        startedAt: '2026-05-07T09:00:00Z',
        formattedSignalValue: '5.6%',
        inspectorPath: '/agentops/run-inspector?runId=run-1&selectedSignalCode=hallucination_rate',
      },
    ],
    recommendedActions: [
      { code: 'open_run_inspector', title: 'Открыть связанные запуски', rationale: 'Проверить входные данные и события трассировки.', priority: 'high' },
    ],
    confidenceRecommendation: {
      currentConfidence: 96,
      recommendedConfidence: 74,
      confidenceDelta: -22,
      reason: 'Рекомендовано снизить уверенность.',
      appliedSignals: ['hallucination_rate'],
    },
    detectionMetadata: {
      detectionModel: 'rolling_zscore_ewma',
      minimumSampleCount: 5,
      baselineSampleCount: 24,
      dataStatus: 'ok',
    },
  },
  filters: {
    signalCodes: ['hallucination_rate'],
    severities: ['critical'],
    statuses: ['active'],
    agentNames: ['Исследовательский агент'],
    metricCodes: ['hallucination_risk'],
    environments: ['продакшен'],
  },
  dataQuality: {
    status: 'ok',
    totalSamples: 36,
    currentSamples: 12,
    baselineSamples: 24,
    insufficientDataSignalCount: 0,
    notes: [],
  },
  pageMeta: {
    limit: 50,
    returnedAnomalies: 1,
    totalAnomalies: 1,
    relatedRunLimit: 8,
  },
};

const renderPage = () => {
  const navigate = vi.fn();
  vi.mocked(useRouter).mockReturnValue({
    pathname: '/agentops/signal-anomalies',
    search: '',
    sessionId: null,
    navigate,
  });
  vi.mocked(useSignalAnomalyDashboard).mockReturnValue({
    data: dashboard,
    isLoading: false,
    isFetching: false,
    error: null,
    refetch: vi.fn(),
  } as unknown as ReturnType<typeof useSignalAnomalyDashboard>);
  return { navigate, view: render(<SignalAnomalyCenterPage />) };
};

describe('Страница центра аномалий сигналов', () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('отображает показатели, таблицу, правую панель и не показывает экспорт или импорт', () => {
    renderPage();

    expect(screen.getByText('Аномалии сигналов')).toBeTruthy();
    expect(screen.getByText('Активные аномалии')).toBeTruthy();
    expect(screen.getAllByText('Частота галлюцинаций').length).toBeGreaterThan(0);
    expect(screen.getByText('0.8% - 2.5%')).toBeTruthy();
    expect(screen.getByText('Изменение промпта или инструкций')).toBeTruthy();
    expect(screen.getByText('Открыть связанные запуски')).toBeTruthy();
    expect(screen.queryByText(/экспорт/i)).toBeNull();
    expect(screen.queryByText(/импорт/i)).toBeNull();
  });

  it('открывает инспектор запусков из связанных запусков и дашборд риска метрики из таблицы', () => {
    const { navigate } = renderPage();

    fireEvent.click(screen.getByTitle('Инспектор запуска'));
    expect(navigate).toHaveBeenCalledWith('/agentops/run-inspector?runId=run-1&selectedSignalCode=hallucination_rate');

    fireEvent.click(screen.getByRole('button', { name: 'hallucination_risk' }));
    expect(navigate).toHaveBeenCalledWith('/agentops/metrics/hallucination_risk/risk-dashboard');
  });

  it('передает фильтры в dashboard query и отключает период при некорректной датe', () => {
    const { view } = renderPage();

    fireEvent.change(screen.getByPlaceholderText('Исследовательский агент'), { target: { value: 'Поддержка' } });
    expect(vi.mocked(useSignalAnomalyDashboard)).toHaveBeenLastCalledWith(
      expect.objectContaining({ agentName: 'Поддержка' })
    );

    const dateInputs = view.container.querySelectorAll<HTMLInputElement>('input[type="date"]');
    fireEvent.change(dateInputs[0], { target: { value: '2026-05-08' } });
    fireEvent.change(dateInputs[1], { target: { value: '2026-05-01' } });
    expect(dateInputs[0].getAttribute('aria-invalid')).toBe('true');
    expect(vi.mocked(useSignalAnomalyDashboard)).toHaveBeenLastCalledWith(
      expect.objectContaining({ start: undefined, end: undefined })
    );
  });
});
