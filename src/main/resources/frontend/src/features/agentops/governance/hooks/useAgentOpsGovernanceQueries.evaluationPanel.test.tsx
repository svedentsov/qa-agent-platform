import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { cleanup, render, screen, waitFor } from '@testing-library/react';
import React from 'react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { agentOpsGovernanceApi } from '../api/agentOpsGovernanceApi';
import { AgentEvaluationPanelQuery, AgentEvaluationPanelResponse } from '../types';
import { useAgentEvaluationPanel } from './useAgentOpsGovernanceQueries';

vi.mock('../api/agentOpsGovernanceApi', () => ({
  agentOpsGovernanceApi: {
    getAgentEvaluationPanel: vi.fn(),
  },
}));

const response: AgentEvaluationPanelResponse = {
  header: {
    runId: 'run-1',
    agentName: 'workflow-orchestrator',
    agentLevel: 'L4',
    status: 'completed',
  },
  context: {
    selectedSignalCode: 'response_time',
    selectedMetricCode: 'reliability',
    includeTracePayload: true,
    baselineFound: true,
    dataQualityWarnings: [],
  },
  agentCatalog: [],
  kpis: [],
  secondaryMetrics: [],
  baselineComparison: [],
  metricProfile: { axes: [], baselineAxes: [] },
  trends: { series: [] },
  qualityChecks: [],
  trace: {
    summary: { eventCount: 0, toolCallCount: 0 },
    timeline: [],
    toolCalls: [],
  },
  dataTabs: {
    input: {},
    output: {},
    rawSignals: [],
    derivedSignals: [],
    metricsImpact: [],
    extractedSignals: [],
  },
  artifacts: [],
  runHistory: [],
  failedAssertions: [],
  scenarioCoverage: {
    total: 0,
    passed: 0,
    warning: 0,
    failed: 0,
    metricColumns: [],
    rows: [],
  },
  recommendations: [],
  relatedEntities: {
    requirements: [],
    testCases: [],
    documents: [],
    tools: [],
    childAgents: [],
  },
  verdictRail: {
    title: 'Требует внимания',
    canApproveBaseline: false,
    regressionRisk: { blockers: [] },
    blockers: [],
    weightedScores: [],
  },
  pageMeta: {
    kpiCount: 0,
    checkCount: 0,
    failedAssertionCount: 0,
    artifactCount: 0,
    runHistoryCount: 0,
  },
};

const createQueryClient = () => new QueryClient({
  defaultOptions: {
    queries: { retry: false },
  },
});

const renderConsumer = (runId?: string, query: AgentEvaluationPanelQuery = {}) => {
  const queryClient = createQueryClient();

  const Consumer: React.FC = () => {
    const panel = useAgentEvaluationPanel(runId, query);
    return <div>{panel.data?.header.agentName ?? 'нет данных'}</div>;
  };

  const result = render(
    <QueryClientProvider client={queryClient}>
      <Consumer />
    </QueryClientProvider>
  );

  return { ...result, queryClient };
};

describe('useAgentEvaluationPanel', () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('не вызывает API, пока runId не задан', () => {
    renderConsumer(undefined, { includeTracePayload: true });

    expect(screen.getByText('нет данных')).toBeTruthy();
    expect(agentOpsGovernanceApi.getAgentEvaluationPanel).not.toHaveBeenCalled();
  });

  it('вызывает API с runId и query, а query key сохраняет фильтры панели', async () => {
    vi.mocked(agentOpsGovernanceApi.getAgentEvaluationPanel).mockResolvedValue(response);

    const query: AgentEvaluationPanelQuery = {
      projectId: 'project-1',
      selectedSignalCode: 'response_time',
      selectedMetricCode: 'reliability',
      includeTracePayload: true,
    };
    const { queryClient } = renderConsumer('run-1', query);

    await waitFor(() => expect(screen.getByText('workflow-orchestrator')).toBeTruthy());
    expect(agentOpsGovernanceApi.getAgentEvaluationPanel).toHaveBeenCalledWith('run-1', query);
    expect(queryClient.getQueryCache().find({
      queryKey: ['agentops', 'governance', 'agent-evaluation-panel', 'run-1', query],
    })).toBeTruthy();
  });
});
