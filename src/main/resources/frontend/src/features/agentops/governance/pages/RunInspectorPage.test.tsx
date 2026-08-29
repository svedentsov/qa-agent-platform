import { cleanup, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { useRouter } from '../../../../hooks/useRouter';
import { useRunInspector } from '../hooks/useAgentOpsGovernanceQueries';
import { RunInspectorResponse } from '../types';
import { RunInspectorPage } from './RunInspectorPage';

vi.mock('../../../../hooks/useRouter', () => ({
  useRouter: vi.fn(),
}));

vi.mock('../hooks/useAgentOpsGovernanceQueries', () => ({
  useRunInspector: vi.fn(),
}));

const inspectorResponse: RunInspectorResponse = {
  runHeader: {
    runId: 'run-1',
    scorecardId: 'scorecard-1',
    status: 'completed',
    operationalStatus: 'success_with_violations',
    startedAt: '2026-04-28T10:00:00Z',
    durationMs: 138000,
    agentName: 'SupportAgent v2.3.1',
    agentLevel: 'prod',
    scenario: 'Возврат товара',
    modelName: 'gpt-4o',
    environment: 'production',
    costUsd: 0.0187,
    totalTokens: 1829,
    adjustedScore: 0.53,
    confidence: 0.63,
    verdict: 'WARN',
  },
  tabs: [],
  rawSignals: [
    {
      id: 'signal-1',
      code: 'response_time',
      displayName: 'Время ответа',
      signalType: 'raw',
      value: 1450,
      numericValue: 1450,
      unit: 'ms',
      source: 'agent.observer',
      observedAt: '2026-04-28T10:00:01Z',
      qualityStatus: 'high',
      usedMetricCodes: ['responsiveness'],
    },
  ],
  derivedSignals: [],
  traceEvents: [
    {
      id: 'trace-1',
      eventType: 'tool_call',
      name: 'get_order_info',
      status: 'success',
      startedAt: '2026-04-28T10:00:04Z',
      offsetMs: 924,
      durationMs: 412,
    },
  ],
  toolCalls: [],
  evidence: [],
  metricsImpact: [
    {
      metricResultId: 'metric-1',
      metricCode: 'responsiveness',
      metricName: 'Оперативность',
      groupCode: 'quality',
      groupName: 'Качество',
      rawValue: 1450,
      normalizedScore: 0.71,
      weightPercent: 0.2,
      contribution: 0.142,
      status: 'warn',
      signalCodes: ['response_time'],
    },
  ],
  extractedSignals: [
    {
      id: 'signal-1',
      signalCode: 'response_time',
      displayName: 'Время ответа',
      rawValue: 1450,
      rawValuePreview: '1450',
      unit: 'ms',
      sourceEvent: 'tool_call',
      extractionRule: 'calc.latency',
      quality: 0.98,
      qualityStatus: 'high',
      usedMetricCodes: ['responsiveness'],
      usedMetricLabel: 'Оперативность',
      contribution: 0.142,
      contributionLabel: '+14.2%',
      payload: { value: 1450 },
    },
    {
      id: 'signal-2',
      signalCode: 'input_tokens',
      displayName: 'Входные токены',
      rawValue: 1243,
      rawValuePreview: '1243',
      unit: 'tokens',
      sourceEvent: 'llm_usage',
      extractionRule: 'capture.input_tokens',
      quality: 0.98,
      qualityStatus: 'high',
      usedMetricCodes: ['cost_score'],
      usedMetricLabel: 'Оценка стоимости',
      contribution: 0,
      contributionLabel: '0%',
      payload: { value: 1243 },
    },
  ],
  scoreSummary: {
    totalScore: 0.78,
    adjustedScore: 0.53,
    confidence: 0.63,
    verdict: 'WARN',
    operationalStatus: 'success_with_violations',
    groups: [
      {
        code: 'quality',
        label: 'Качество',
        value: 0.142,
        maxValue: 0.2,
        normalizedScore: 0.71,
        contribution: 0.142,
      },
    ],
  },
  anomalies: [],
  suspiciousValues: [
    {
      signalCode: 'response_time',
      displayName: 'Время ответа',
      value: 1450,
      unit: 'ms',
      severity: 'high',
      label: 'Высокое',
      threshold: 1000,
      reason: 'Задержка выше порога.',
    },
  ],
  missingSignals: [
    {
      signalCode: 'user_satisfaction',
      displayName: 'Удовлетворённость пользователя',
      source: 'post_interaction_survey',
      expectedFrequency: 'после запуска',
      scoreImpact: -0.05,
      confidenceImpact: -0.05,
      delayed: true,
      reason: 'Ответ на опрос задерживается.',
      recommendation: 'Соберите опрос после диалога.',
    },
  ],
  triggeredChecks: [
    {
      code: 'structured_output_required',
      name: 'Структурированный вывод обязателен',
      source: 'signal_quality',
      severity: 'critical',
      status: 'failed',
      badgeLabel: 'Нарушение',
      description: 'Требуется структурированный вывод.',
      signalCode: 'structured_output',
      actualValue: false,
      expectedValue: true,
    },
  ],
  scoreImpact: {
    baseScore: 0.78,
    anomalyPenalty: -0.12,
    missingSignalPenalty: -0.05,
    adjustedScore: 0.53,
    formula: 'adjusted = base + penalties',
    items: [],
  },
  confidenceImpact: {
    baseConfidence: 0.78,
    anomalyPenalty: -0.1,
    missingSignalPenalty: -0.05,
    finalConfidence: 0.63,
    formula: 'confidence = base + penalties',
  },
  recommendations: [
    {
      code: 'optimize_response_time',
      title: 'Оптимизировать время ответа',
      description: 'Проверьте задержку внешнего API.',
      priority: 'high',
      signalCode: 'response_time',
      metricCode: 'responsiveness',
      expectedImpact: 0.12,
    },
  ],
  selectedContext: {
    selectedSignalCode: 'response_time',
    selectedMetricCode: 'responsiveness',
    signal: null,
    metric: null,
    traceEvents: [],
    evidence: [],
    notes: [],
  },
};

const mockPage = (navigate = vi.fn(), response = inspectorResponse) => {
  vi.mocked(useRouter).mockReturnValue({
    pathname: '/agentops/run-inspector',
    search: '?runId=run-1&selectedSignalCode=response_time',
    sessionId: null,
    navigate,
  });
  vi.mocked(useRunInspector).mockReturnValue({
    data: response,
    isLoading: false,
    isFetching: false,
    error: null,
    refetch: vi.fn(),
  } as unknown as ReturnType<typeof useRunInspector>);
  return navigate;
};

describe('RunInspectorPage', () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('renders run diagnostics without export, import, or download controls', () => {
    mockPage();

    render(<RunInspectorPage />);

    expect(screen.getByText('SupportAgent v2.3.1')).toBeTruthy();
    expect(screen.getByText('Возврат товара')).toBeTruthy();
    expect(screen.getAllByText('response_time').length).toBeGreaterThan(0);
    expect(screen.getByText('Итоговая оценка')).toBeTruthy();
    expect(screen.getByText('Структурированный вывод обязателен')).toBeTruthy();
    expect(screen.getByText('Оптимизировать время ответа')).toBeTruthy();
    expect(screen.getByRole('searchbox', {
      name: 'Поиск запуска по ID',
    })).toBeTruthy();
    expect(screen.getByRole('button', { name: 'Граф связей' })).toBeTruthy();
    expect(screen.getByRole('button', { name: 'Аудит' })).toBeTruthy();
    expect(screen.queryByRole('button', { name: 'Сценарий' })).toBeNull();
    expect(screen.getAllByText('98%')[0].className).toContain('statusSuccess');
    expect(screen.queryByText(/Export|Import|Download|Скачать|Экспорт|Импорт/i)).toBeNull();
  });

  it('opens the run list from the breadcrumb', async () => {
    const user = userEvent.setup();
    const navigate = mockPage();

    render(<RunInspectorPage />);

    await user.click(screen.getByRole('button', { name: 'Запуски' }));

    expect(navigate).toHaveBeenCalledWith('/ai-agent-testing/trajectories');
  });

  it('copies the selected signal payload and confirms the action', async () => {
    const user = userEvent.setup();
    const writeText = vi.fn().mockResolvedValue(undefined);
    Object.defineProperty(navigator, 'clipboard', {
      configurable: true,
      value: { writeText },
    });
    mockPage();

    render(<RunInspectorPage />);

    await user.click(screen.getByRole('button', { name: 'Копировать' }));

    expect(writeText).toHaveBeenCalledWith(expect.stringContaining('"value": 1450'));
    expect(screen.getByRole('button', { name: 'Скопировано' })).toBeTruthy();
  });

  it('shows an honest empty state for a requested signal that was not extracted', () => {
    mockPage(vi.fn(), {
      ...inspectorResponse,
      selectedContext: {
        ...inspectorResponse.selectedContext,
        selectedSignalCode: 'structured_output',
      },
    });

    render(<RunInspectorPage />);

    expect(screen.getByText('Содержимое сигнала: structured_output')).toBeTruthy();
    expect(screen.getByText('Сигнал не извлечён в этом запуске')).toBeTruthy();
    expect(screen.queryByRole('button', { name: 'Копировать' })).toBeNull();
  });

  it('does not present a missing score as zero', () => {
    mockPage(vi.fn(), {
      ...inspectorResponse,
      runHeader: {
        ...inspectorResponse.runHeader,
        totalScore: null,
        adjustedScore: null,
        confidence: null,
        verdict: null,
      },
      scoreSummary: null,
    });

    render(<RunInspectorPage />);

    expect(screen.getByText('Оценка не рассчитана')).toBeTruthy();
    expect(screen.getByText('нет оценки')).toBeTruthy();
    expect(screen.queryByText('/100')).toBeNull();
  });

  it('shows the base score separately when hard rules adjust it', () => {
    mockPage();

    render(<RunInspectorPage />);

    expect(screen.getByText('Базовая оценка')).toBeTruthy();
    expect(screen.getByText('78 / 100')).toBeTruthy();
    expect(screen.getByText(/с учётом жёстких правил/)).toBeTruthy();
  });

  it('renders the catalog unit for a derived metric', () => {
    mockPage(vi.fn(), {
      ...inspectorResponse,
      extractedSignals: [
        ...inspectorResponse.extractedSignals,
        {
          id: 'metric-signal-1',
          signalCode: 'p95_latency_sec',
          displayName: 'Задержка p95',
          rawValue: 0.079,
          rawValuePreview: '0.079',
          unit: 'sec',
          sourceEvent: 'agent_execution_history',
          extractionRule: 'percentile(latency_sec, 95)',
          quality: 0.98,
          qualityStatus: 'high',
          usedMetricCodes: ['p95_latency_sec'],
          usedMetricLabel: 'Задержка p95',
          contribution: 0.05,
          contributionLabel: '+5%',
          payload: { value: 0.079 },
        },
      ],
    });

    render(<RunInspectorPage />);

    expect(screen.getByRole('row', { name: /p95_latency_sec.*0\.079.*с/ })).toBeTruthy();
  });

  it('does not claim signal completeness when no metrics were calculated', () => {
    mockPage(vi.fn(), {
      ...inspectorResponse,
      runHeader: {
        ...inspectorResponse.runHeader,
        scorecardId: null,
      },
      metricsImpact: [],
      missingSignals: [],
    });

    render(<RunInspectorPage />);

    expect(screen.getByText('Полнота сигналов: не оценена')).toBeTruthy();
    expect(screen.getByText('Нет рассчитанных метрик: обязательность сигналов для этого запуска не определена.')).toBeTruthy();
    expect(screen.queryByText('Обязательные сигналы присутствуют.')).toBeNull();
  });

  it('shows and expands hidden rail items in the compact layout', async () => {
    const user = userEvent.setup();
    mockPage(vi.fn(), {
      ...inspectorResponse,
      missingSignals: Array.from({ length: 6 }, (_, index) => ({
        ...inspectorResponse.missingSignals[0],
        signalCode: `missing_signal_${index}`,
        displayName: `Недостающий сигнал ${index}`,
      })),
      suspiciousValues: Array.from({ length: 6 }, (_, index) => ({
        ...inspectorResponse.suspiciousValues[0],
        signalCode: `suspicious_signal_${index}`,
        displayName: `Подозрительное значение ${index}`,
      })),
      triggeredChecks: Array.from({ length: 5 }, (_, index) => ({
        ...inspectorResponse.triggeredChecks[0],
        code: `triggered_check_${index}`,
        name: `Сработавшая проверка ${index}`,
      })),
    });

    render(<RunInspectorPage />);

    expect(screen.getByText('Ещё сигналов: 1')).toBeTruthy();
    expect(screen.getByText('Ещё значений: 1')).toBeTruthy();
    expect(screen.getByText('Ещё проверок: 1')).toBeTruthy();
    expect(screen.queryByText('Недостающий сигнал 5')).toBeNull();

    await user.click(screen.getByRole('button', { name: 'Ещё сигналов: 1' }));

    expect(screen.getByText('Недостающий сигнал 5')).toBeTruthy();
    expect(screen.getByRole('button', { name: 'Свернуть' })).toBeTruthy();
  });

  it('filters extracted signals', async () => {
    const user = userEvent.setup();
    mockPage();

    render(<RunInspectorPage />);

    await user.type(screen.getByPlaceholderText('Поиск сигнала...'), 'входные');

    expect(screen.getByText('input_tokens')).toBeTruthy();
    expect(screen.queryByText('response_time')).toBeNull();
  });

  it('updates selected signal and metric when a recommendation is clicked', async () => {
    const user = userEvent.setup();
    const navigate = mockPage();

    render(<RunInspectorPage />);

    await user.click(screen.getByRole('button', { name: /Оптимизировать время ответа/i }));

    expect(navigate).toHaveBeenCalledWith(expect.stringContaining('/agentops/run-inspector?'));
    expect(navigate).toHaveBeenCalledWith(expect.stringContaining('runId=run-1'));
    expect(navigate).toHaveBeenCalledWith(expect.stringContaining('selectedSignalCode=response_time'));
    expect(navigate).toHaveBeenCalledWith(expect.stringContaining('selectedMetricCode=responsiveness'));
  });
});
