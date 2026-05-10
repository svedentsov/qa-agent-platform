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

const mockPage = (navigate = vi.fn()) => {
  vi.mocked(useRouter).mockReturnValue({
    pathname: '/agentops/run-inspector',
    search: '?runId=run-1&selectedSignalCode=response_time',
    sessionId: null,
    navigate,
  });
  vi.mocked(useRunInspector).mockReturnValue({
    data: inspectorResponse,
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
    expect(screen.queryByText(/Export|Import|Download|Скачать|Экспорт|Импорт/i)).toBeNull();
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
