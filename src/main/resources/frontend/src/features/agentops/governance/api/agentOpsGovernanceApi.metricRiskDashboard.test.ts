import { afterEach, describe, expect, it, vi } from 'vitest';
import { api } from '../../../../api';
import { agentOpsGovernanceApi } from './agentOpsGovernanceApi';

vi.mock('../../../../api', () => ({
  api: {
    get: vi.fn(),
    patch: vi.fn(),
    post: vi.fn(),
    put: vi.fn(),
  },
}));

describe('API панели риска метрики AgentOps', () => {
  afterEach(() => {
    vi.clearAllMocks();
  });

  it('загружает dashboard и runs через общий фасад без пустых параметров', async () => {
    vi.mocked(api.get).mockResolvedValue({ data: [] });

    await agentOpsGovernanceApi.getMetricRiskDashboard('hallucination_risk', {
      projectId: 'project-1',
      modelVersionId: '',
      agentName: 'SupportAgent',
      granularity: '1h',
      limit: 20,
    });
    await agentOpsGovernanceApi.getMetricRiskDashboardRuns('hallucination_risk', {
      agentName: '',
      minValue: '0.15',
      includeMin: 'false',
      criticalOnly: 'true',
      limit: 10,
    });

    expect(api.get).toHaveBeenNthCalledWith(1, '/agentops/metrics/hallucination_risk/risk-dashboard', {
      params: {
        projectId: 'project-1',
        agentName: 'SupportAgent',
        granularity: '1h',
        limit: 20,
      },
    });
    expect(api.get).toHaveBeenNthCalledWith(2, '/agentops/metrics/hallucination_risk/risk-dashboard/runs', {
      params: {
        minValue: '0.15',
        includeMin: 'false',
        criticalOnly: 'true',
        limit: 10,
      },
    });
    expect(JSON.stringify(vi.mocked(api.get).mock.calls)).not.toMatch(/export|import|download|upload/i);
  });
});
