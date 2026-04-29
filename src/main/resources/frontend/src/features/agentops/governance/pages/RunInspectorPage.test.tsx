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
  tabs: [
    { code: 'raw_signals', label: 'Raw Signals', count: 2, status: 'ready' },
    { code: 'derived_signals', label: 'Derived Signals', count: 1, status: 'ready' },
    { code: 'trace_events', label: 'Trace Events', count: 1, status: 'ready' },
    { code: 'tool_calls', label: 'Tool Calls', count: 1, status: 'ready' },
    { code: 'evidence', label: 'Evidence', count: 1, status: 'ready' },
    { code: 'metrics_impact', label: 'Metrics Impact', count: 1, status: 'ready' },
  ],
  rawSignals: [
    {
      id: 'signal-1',
      code: 'response_time',
      displayName: 'Response Time',
      signalType: 'raw',
      value: 1450,
      numericValue: 1450,
      unit: 'ms',
      source: 'agent.observer',
      observedAt: '2026-04-28T10:00:01Z',
      qualityStatus: 'high',
      usedMetricCodes: ['responsiveness'],
    },
    {
      id: 'signal-2',
      code: 'input_tokens',
      displayName: 'Input Tokens',
      signalType: 'raw',
      value: 1243,
      numericValue: 1243,
      unit: 'tokens',
      source: 'llm.usage',
      observedAt: '2026-04-28T10:00:02Z',
      qualityStatus: 'high',
      usedMetricCodes: ['cost_score'],
    },
  ],
  derivedSignals: [
    {
      id: 'signal-3',
      code: 'responsiveness_score',
      displayName: 'Responsiveness Score',
      signalType: 'derived',
      value: 0.71,
      numericValue: 0.71,
      unit: 'score',
      source: 'scoring',
      observedAt: '2026-04-28T10:00:03Z',
      qualityStatus: 'high',
      usedMetricCodes: ['responsiveness'],
      formula: '1 - min(response_time / 5000, 1)',
    },
  ],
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
  toolCalls: [
    {
      id: 'tool-1',
      name: 'get_order_info',
      status: 'success',
      offsetMs: 924,
      durationMs: 412,
      inputSummary: 'order id',
      outputSummary: 'order found',
    },
  ],
  evidence: [
    {
      id: 'evidence-1',
      runId: 'run-1',
      artifactType: 'trace',
      name: 'Trace evidence',
      uri: 'agentops://trace/run-1',
      createdAt: '2026-04-28T10:00:05Z',
    },
  ],
  metricsImpact: [
    {
      metricResultId: 'metric-1',
      metricCode: 'responsiveness',
      metricName: 'Responsiveness',
      groupCode: 'quality',
      groupName: 'Quality',
      rawValue: 1450,
      normalizedScore: 0.71,
      weightPercent: 0.2,
      contribution: 0.142,
      status: 'warn',
      signalCodes: ['response_time', 'responsiveness_score'],
    },
  ],
  anomalies: [
    {
      code: 'high_response_time',
      title: 'High response time',
      signalCode: 'response_time',
      metricCode: 'responsiveness',
      severity: 'high',
      actualValue: 1450,
      thresholdValue: 1200,
      scoreImpact: -0.12,
      confidenceImpact: -0.04,
      explanation: 'Response time is above threshold.',
    },
  ],
  missingSignals: [
    {
      signalCode: 'user_satisfaction',
      displayName: 'User Satisfaction',
      source: 'post_interaction_survey',
      expectedFrequency: 'after run',
      scoreImpact: -0.05,
      confidenceImpact: -0.05,
      delayed: true,
      reason: 'Survey response is delayed.',
      recommendation: 'Collect post-chat survey.',
    },
  ],
  scoreImpact: {
    baseScore: 0.78,
    anomalyPenalty: -0.12,
    missingSignalPenalty: -0.05,
    adjustedScore: 0.53,
    formula: 'adjusted = base + penalties',
    items: [{ code: 'high_response_time', label: 'High response time', value: -0.12, tone: 'negative' }],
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
      title: 'Optimize response time',
      description: 'Check external API latency.',
      priority: 'high',
      signalCode: 'response_time',
      metricCode: 'responsiveness',
      expectedImpact: 0.12,
    },
  ],
  selectedContext: {
    selectedSignalCode: 'response_time',
    selectedMetricCode: 'responsiveness',
    signal: {
      id: 'signal-1',
      code: 'response_time',
      displayName: 'Response Time',
      signalType: 'raw',
      value: 1450,
      numericValue: 1450,
      unit: 'ms',
      source: 'agent.observer',
      qualityStatus: 'high',
      usedMetricCodes: ['responsiveness'],
    },
    metric: {
      metricResultId: 'metric-1',
      metricCode: 'responsiveness',
      metricName: 'Responsiveness',
      groupCode: 'quality',
      groupName: 'Quality',
      normalizedScore: 0.71,
      contribution: 0.142,
      status: 'warn',
      signalCodes: ['response_time'],
    },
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
    expect(screen.getAllByText('Высокое время ответа').length).toBeGreaterThan(0);
    expect(screen.getByText('Оптимизировать время ответа')).toBeTruthy();
    expect(screen.queryByText(/Export|Import|Download|Скачать|Экспорт|Импорт/i)).toBeNull();
  });

  it('switches inspector tabs', async () => {
    const user = userEvent.setup();
    mockPage();

    render(<RunInspectorPage />);

    await user.click(screen.getByRole('tab', { name: /Вызовы инструментов/i }));

    expect(screen.getByText('get_order_info')).toBeTruthy();
    expect(screen.getByText('order found')).toBeTruthy();
  });

  it('updates selected signal and metric when an anomaly is clicked', async () => {
    const user = userEvent.setup();
    const navigate = mockPage();

    render(<RunInspectorPage />);

    await user.click(screen.getByRole('button', { name: /Высокое время ответа/i }));

    expect(navigate).toHaveBeenCalledWith(expect.stringContaining('/agentops/run-inspector?'));
    expect(navigate).toHaveBeenCalledWith(expect.stringContaining('runId=run-1'));
    expect(navigate).toHaveBeenCalledWith(expect.stringContaining('selectedSignalCode=response_time'));
    expect(navigate).toHaveBeenCalledWith(expect.stringContaining('selectedMetricCode=responsiveness'));
  });
});
