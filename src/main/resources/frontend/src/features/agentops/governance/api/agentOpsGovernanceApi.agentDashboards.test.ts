import { afterEach, describe, expect, it, vi } from 'vitest';
import { api } from '../../../../api';
import { agentOpsGovernanceApi } from './agentOpsGovernanceApi';

vi.mock('../../../../api', () => ({
  api: {
    get: vi.fn(),
    post: vi.fn(),
  },
}));

describe('API агентских дашбордов AgentOps', () => {
  afterEach(() => {
    vi.clearAllMocks();
  });

  it('загружает хаб метрик и дашборды через прежний фасад без пустых параметров', async () => {
    vi.mocked(api.get).mockResolvedValue({ data: {} });

    await agentOpsGovernanceApi.getMetricsHub({
      projectId: 'project-1',
      modelVersionId: '',
      agentName: ' SupportAgent ',
      useCache: false,
    });
    await agentOpsGovernanceApi.getAgentEvaluationOverview({
      projectId: 'project-1',
      verdict: '',
      limit: 20,
    });
    await agentOpsGovernanceApi.getAgentMetricsDashboard({
      projectId: 'project-1',
      modelVersionId: '',
      agentLevel: 'L4',
      sortDirection: 'desc',
    });
    await agentOpsGovernanceApi.getTrendsDriftDashboard({
      projectId: 'project-1',
      selectedMetricCode: 'latency_p95',
      metricCodes: ['latency_p95', 'cost_usd'],
      status: '',
    });

    expect(api.get).toHaveBeenNthCalledWith(1, '/agentops/metrics-hub', {
      params: {
        projectId: 'project-1',
        agentName: 'SupportAgent',
        useCache: false,
      },
    });
    expect(api.get).toHaveBeenNthCalledWith(2, '/agentops/agents/evaluation-overview', {
      params: {
        projectId: 'project-1',
        limit: 20,
      },
    });
    expect(api.get).toHaveBeenNthCalledWith(3, '/agentops/agents/metrics-dashboard', {
      params: {
        projectId: 'project-1',
        agentLevel: 'L4',
        sortDirection: 'desc',
      },
    });
    expect(api.get).toHaveBeenNthCalledWith(4, '/agentops/agents/trends-drift-dashboard', {
      params: {
        projectId: 'project-1',
        selectedMetricCode: 'latency_p95',
        metricCodes: ['latency_p95', 'cost_usd'],
      },
    });
  });

  it('запускает пересчет агентских метрик через прежний endpoint', async () => {
    vi.mocked(api.post).mockResolvedValue({ data: { createdRuns: 1 } });

    await agentOpsGovernanceApi.startAgentMetricsEvaluationRuns({
      packageCode: 'support-quality',
      projectId: 'project-1',
      modelVersionId: '',
      agentName: ' SupportAgent ',
      limit: 10,
      temperature: 0,
    });

    expect(api.post).toHaveBeenCalledWith('/agentops/agents/metrics-dashboard/evaluation-runs', {
      packageCode: 'support-quality',
      projectId: 'project-1',
      agentName: 'SupportAgent',
      limit: 10,
      temperature: 0,
    });
  });

  it('loads the exact project-scoped push-quality scorecard', async () => {
    vi.mocked(api.get).mockResolvedValue({ data: { headerMeta: { runId: 'run/42' } } });

    await agentOpsGovernanceApi.getPushQualityMetricsHub('project one', 'run/42');

    expect(api.get).toHaveBeenCalledWith(
      '/projects/project%20one/push-evaluations/run%2F42/agentops-scorecard'
    );
  });
});
