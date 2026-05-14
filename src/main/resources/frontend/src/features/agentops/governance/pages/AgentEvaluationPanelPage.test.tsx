import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { useRouter } from '../../../../hooks/useRouter';
import { useAgentEvaluationPanel, useAgentMetricsDashboard, useCreateAgentOpsRecommendation } from '../hooks/useAgentOpsGovernanceQueries';
import { AgentEvaluationPanelResponse } from '../types';
import { AgentEvaluationPanelPage } from './AgentEvaluationPanelPage';

vi.mock('../../../../hooks/useRouter', () => ({
  useRouter: vi.fn(),
}));

vi.mock('../hooks/useAgentOpsGovernanceQueries', () => ({
  useAgentEvaluationPanel: vi.fn(),
  useAgentMetricsDashboard: vi.fn(),
  useCreateAgentOpsRecommendation: vi.fn(),
}));

const panelData: AgentEvaluationPanelResponse = {
  header: {
    runId: 'run-1',
    scorecardId: 'scorecard-1',
    modelVersionId: 'model-version-1',
    projectId: 'project-1',
    agentName: 'workflow-orchestrator',
    agentLevel: 'L4',
    status: 'completed',
    verdict: 'WARN',
    totalScore: 78.6,
    calculatedAt: '2026-04-28T10:00:00Z',
  },
  context: {
    periodStart: '2026-04-20T00:00:00Z',
    periodEnd: '2026-04-28T00:00:00Z',
    compareStart: '2026-04-12T00:00:00Z',
    compareEnd: '2026-04-20T00:00:00Z',
    selectedSignalCode: null,
    selectedMetricCode: null,
    includeTracePayload: true,
    baselineFound: true,
    dataQualityStatus: 'complete',
    dataQualityWarnings: [],
  },
  agentCatalog: [
    {
      level: 'L4',
      title: 'Оркестраторы и командиры',
      total: 1,
      agents: [
        {
          name: 'workflow-orchestrator',
          description: 'Оркестратор workflow',
          level: 'L4',
          categoryCode: 'EXECUTIVE',
          categoryLabel: 'Управление',
          tags: ['agentops'],
          selected: true,
        },
      ],
    },
  ],
  kpis: [
    {
      key: 'overall_score',
      title: 'Общий балл',
      value: 78.6,
      formattedValue: '78.6 /100',
      severity: 'warn',
      source: 'scorecard',
    },
  ],
  secondaryMetrics: [],
  baselineComparison: [],
  metricProfile: { axes: [], baselineAxes: [] },
  trends: { series: [] },
  qualityChecks: [
    {
      code: 'quality_timeout',
      name: 'Response time under SLA',
      source: 'signal_quality',
      severity: 'high',
      status: 'failed',
      signalCode: 'response_time',
      metricCode: 'reliability',
      blocking: true,
    },
  ],
  trace: {
    summary: { eventCount: 1, toolCallCount: 1, durationMs: 830, status: 'passed' },
    timeline: [
      {
        id: 'trace-1',
        type: 'tool_call',
        name: 'get_workflow_status',
        status: 'success',
        durationMs: 830,
        payload: { signalCode: 'response_time' },
      },
    ],
    toolCalls: [],
  },
  dataTabs: {
    input: { scenario_id: 'SC-03' },
    output: { answer_status: 'missing' },
    rawSignals: [],
    derivedSignals: [],
    metricsImpact: [
      {
        metricCode: 'reliability',
        metricName: 'Надежность',
        groupCode: 'reliability',
        rawValue: 60,
        normalizedScore: 60,
        weightPercent: 20,
        contribution: 12,
        status: 'fail',
        signalCodes: ['response_time'],
      },
    ],
    extractedSignals: [
      {
        signalCode: 'response_time',
        displayName: 'Время ответа',
        rawValuePreview: '4.87s',
        qualityStatus: 'warning',
        usedMetricCodes: ['reliability'],
      },
    ],
  },
  artifacts: [],
  runHistory: [],
  failedAssertions: [
    {
      code: 'hard_gate_reliability',
      title: 'Жесткий порог надежности',
      source: 'hard_gate',
      severity: 'critical',
      status: 'failed',
      actualValue: 60,
      expectedValue: '>= 70',
      metricCode: 'reliability',
    },
  ],
  scenarioCoverage: {
    total: 1,
    passed: 0,
    warning: 0,
    failed: 1,
    metricColumns: ['reliability'],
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
    verdict: 'WARN',
    status: 'requires_attention',
    score: 78.6,
    maxScore: 100,
    title: 'Требует внимания',
    message: 'Проверьте регрессионные отклонения перед утверждением этого прогона как базового.',
    canApproveBaseline: false,
    regressionRisk: {
      value: 42,
      status: 'warn',
      label: 'Умеренный',
      formula: 'score_drop*0.35 + hard_gates*0.30 + quality_checks*0.20 + dashboard_risk*0.15',
      blockers: ['Нарушений жестких порогов: 1'],
    },
    blockers: ['Нарушений жестких порогов: 1'],
    weightedScores: [],
  },
  pageMeta: {
    generatedAt: '2026-04-28T10:00:00Z',
    kpiCount: 1,
    checkCount: 1,
    failedAssertionCount: 1,
    artifactCount: 0,
    runHistoryCount: 0,
  },
};

const mockReadyHooks = (navigate = vi.fn(), mutate = vi.fn(), data: AgentEvaluationPanelResponse = panelData) => {
  vi.mocked(useRouter).mockReturnValue({
    search: '?runId=run-1&projectId=project-1&modelVersionId=model-version-1',
    pathname: '/agentops/evaluation-panel',
    sessionId: null,
    navigate,
  });
  vi.mocked(useAgentEvaluationPanel).mockReturnValue({
    data,
    isLoading: false,
    isError: false,
    refetch: vi.fn(),
  } as unknown as ReturnType<typeof useAgentEvaluationPanel>);
  vi.mocked(useAgentMetricsDashboard).mockReturnValue({
    data: {
      agents: [],
      headerMeta: {},
      kpis: [],
      levelSummaries: [],
      topRisks: [],
      degradingMetrics: [],
      recommendedActions: [],
      hardGateSummary: { totalViolations: 0, items: [] },
      pageMeta: { offset: 0, limit: 1, returned: 0, total: 0, hasMore: false },
    },
    isLoading: false,
    isError: false,
  } as unknown as ReturnType<typeof useAgentMetricsDashboard>);
  vi.mocked(useCreateAgentOpsRecommendation).mockReturnValue({
    mutate,
    isPending: false,
  } as unknown as ReturnType<typeof useCreateAgentOpsRecommendation>);
};

describe('AgentEvaluationPanelPage', () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('passes selected signal and metric back into panel query params', () => {
    const navigate = vi.fn();
    mockReadyHooks(navigate);

    render(<AgentEvaluationPanelPage />);

    expect(screen.getByText('L4 Оркестраторы и командиры (1)')).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: 'Сигналы' }));
    fireEvent.click(screen.getByRole('button', { name: /Время ответа/i }));
    expect(navigate).toHaveBeenCalledWith(expect.stringContaining('selectedSignalCode=response_time'));

    fireEvent.click(screen.getByRole('button', { name: 'Метрики' }));
    fireEvent.click(screen.getAllByRole('button', { name: /Надежность/i })[0]);
    expect(navigate).toHaveBeenCalledWith(expect.stringContaining('selectedMetricCode=reliability'));
  });

  it('creates a recommendation from selected failed assertion', () => {
    const mutate = vi.fn();
    mockReadyHooks(vi.fn(), mutate);

    render(<AgentEvaluationPanelPage />);

    fireEvent.click(screen.getByRole('button', { name: /Жесткий порог надежности/i }));
    fireEvent.click(screen.getByRole('button', { name: /Создать рекомендацию/i }));

    expect(mutate).toHaveBeenCalledWith(expect.objectContaining({
      projectId: 'project-1',
      agentName: 'workflow-orchestrator',
      scorecardId: 'scorecard-1',
      title: 'Исправить: Жесткий порог надежности',
      expectedImpact: expect.objectContaining({
        assertionCode: 'hard_gate_reliability',
        metricCode: 'reliability',
        runId: 'run-1',
      }),
    }));
  });

  it('shows explicit empty labels instead of synthetic agent level and status fallbacks', () => {
    mockReadyHooks(vi.fn(), vi.fn(), {
      ...panelData,
      header: {
        ...panelData.header,
        agentName: null,
        agentLevel: null,
        status: null,
        verdict: null,
      },
      agentCatalog: [],
      verdictRail: {
        ...panelData.verdictRail,
        verdict: null,
        status: null,
      },
    });

    render(<AgentEvaluationPanelPage />);

    expect(screen.getAllByText('Агент не указан').length).toBeGreaterThan(0);
    expect(screen.getAllByText(/уровень не указан/i).length).toBeGreaterThan(0);
    expect(screen.getByText(/уровень не указан · Нет данных/i)).toBeTruthy();
    expect(screen.queryByText(/L4 · unknown/i)).toBeNull();
  });

  it('uses final panel status and value-aware KPI fallbacks for incomplete run headers', () => {
    mockReadyHooks(vi.fn(), vi.fn(), {
      ...panelData,
      header: {
        ...panelData.header,
        projectId: null,
        agentLevel: null,
        verdict: 'pass',
      },
      agentCatalog: [
        {
          level: 'L2',
          title: 'Tools',
          total: 1,
          agents: [
            {
              name: 'workflow-orchestrator',
              level: 'L2',
              tags: [],
              selected: true,
            },
          ],
        },
      ],
      dataTabs: {
        ...panelData.dataTabs,
        input: { projectId: 'project-from-input' },
      },
      kpis: [
        {
          key: 'hard_gate_violations',
          title: 'Hard gates',
          value: 0,
          formattedValue: '0',
          severity: 'fail',
          statusLabel: 'High risk',
          source: 'dashboard',
        },
        {
          key: 'drift_risk',
          title: 'Drift',
          value: null,
          formattedValue: null,
          severity: 'pass',
          source: 'dashboard',
        },
      ],
      verdictRail: {
        ...panelData.verdictRail,
        verdict: null,
        status: 'requires_attention',
        score: null,
      },
    });

    render(<AgentEvaluationPanelPage />);

    expect(screen.getAllByText('L2').length).toBeGreaterThan(0);
    expect(screen.getByText('project-from-input')).toBeTruthy();
    expect(screen.getAllByText('Требует внимания').length).toBeGreaterThan(0);
    expect(screen.getByText('Hard gates')).toBeTruthy();
    expect(screen.getByText('Хорошо')).toBeTruthy();
    expect(screen.getByText('Drift')).toBeTruthy();
    expect(screen.getByText('Нет данных')).toBeTruthy();
  });

  it('opens the latest real run when runId is not present in the URL', () => {
    const navigate = vi.fn();
    vi.mocked(useRouter).mockReturnValue({
      search: '',
      pathname: '/agentops/evaluation-panel',
      sessionId: null,
      navigate,
    });
    vi.mocked(useAgentEvaluationPanel).mockReturnValue({
      data: undefined,
      isLoading: false,
      isError: false,
      refetch: vi.fn(),
    } as unknown as ReturnType<typeof useAgentEvaluationPanel>);
    vi.mocked(useAgentMetricsDashboard).mockReturnValue({
      data: {
        agents: [{ lastRunId: 'run-latest', projectId: 'project-1', agentName: 'support-agent' }],
        headerMeta: {},
        kpis: [],
        levelSummaries: [],
        topRisks: [],
        degradingMetrics: [],
        recommendedActions: [],
        hardGateSummary: { totalViolations: 0, items: [] },
        pageMeta: { offset: 0, limit: 1, returned: 1, total: 1, hasMore: false },
      },
      isLoading: false,
      isError: false,
    } as unknown as ReturnType<typeof useAgentMetricsDashboard>);
    vi.mocked(useCreateAgentOpsRecommendation).mockReturnValue({
      mutate: vi.fn(),
      isPending: false,
    } as unknown as ReturnType<typeof useCreateAgentOpsRecommendation>);

    render(<AgentEvaluationPanelPage />);

    expect(navigate).toHaveBeenCalledWith('/agentops/evaluation-panel?runId=run-latest&projectId=project-1');
  });

  it('opens another agent from the catalog when it has a real run', () => {
    const navigate = vi.fn();
    mockReadyHooks(navigate, vi.fn(), {
      ...panelData,
      agentCatalog: [
        {
          level: 'L4',
          title: 'L4',
          total: 2,
          agents: [
            {
              name: 'workflow-orchestrator',
              level: 'L4',
              tags: [],
              lastRunId: 'run-1',
              selected: true,
            },
            {
              name: 'research-agent',
              level: 'L4',
              tags: [],
              lastRunId: 'run-2',
              selected: false,
            },
          ],
        },
      ],
    });

    render(<AgentEvaluationPanelPage />);

    fireEvent.click(screen.getByRole('button', { name: /research-agent/i }));

    expect(navigate).toHaveBeenCalledWith('/agentops/evaluation-panel?runId=run-2&projectId=project-1&modelVersionId=model-version-1');
  });

  it('opens an agent-scoped empty panel when catalog agent has no run yet', () => {
    const navigate = vi.fn();
    mockReadyHooks(navigate, vi.fn(), {
      ...panelData,
      agentCatalog: [
        {
          level: 'L4',
          title: 'L4',
          total: 2,
          agents: [
            {
              name: 'workflow-orchestrator',
              level: 'L4',
              tags: [],
              lastRunId: 'run-1',
              selected: true,
            },
            {
              name: 'analogy-engine',
              level: 'L4',
              tags: [],
              selected: false,
            },
          ],
        },
      ],
    });

    render(<AgentEvaluationPanelPage />);

    fireEvent.click(screen.getByRole('button', { name: /analogy-engine/i }));

    expect(navigate).toHaveBeenCalledWith('/agentops/evaluation-panel?projectId=project-1&modelVersionId=model-version-1&agentName=analogy-engine');
  });

  it('does not reuse a stale latest run for another selected agent', () => {
    const navigate = vi.fn();
    vi.mocked(useRouter).mockReturnValue({
      search: '?agentName=analogy-engine',
      pathname: '/agentops/evaluation-panel',
      sessionId: null,
      navigate,
    });
    vi.mocked(useAgentEvaluationPanel).mockReturnValue({
      data: undefined,
      isLoading: false,
      isError: false,
      refetch: vi.fn(),
    } as unknown as ReturnType<typeof useAgentEvaluationPanel>);
    vi.mocked(useAgentMetricsDashboard).mockReturnValue({
      data: {
        agents: [{ lastRunId: 'run-current', projectId: 'project-1', agentName: 'curation-action' }],
        headerMeta: {},
        kpis: [],
        levelSummaries: [],
        topRisks: [],
        degradingMetrics: [],
        recommendedActions: [],
        hardGateSummary: { totalViolations: 0, items: [] },
        pageMeta: { offset: 0, limit: 1, returned: 1, total: 1, hasMore: false },
      },
      isLoading: false,
      isError: false,
    } as unknown as ReturnType<typeof useAgentMetricsDashboard>);
    vi.mocked(useCreateAgentOpsRecommendation).mockReturnValue({
      mutate: vi.fn(),
      isPending: false,
    } as unknown as ReturnType<typeof useCreateAgentOpsRecommendation>);

    render(<AgentEvaluationPanelPage />);

    expect(navigate).not.toHaveBeenCalled();
    expect(screen.getByText(/Для агента analogy-engine/i)).toBeTruthy();
  });
});
