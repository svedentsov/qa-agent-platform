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

describe('API аномалий сигналов AgentOps', () => {
  afterEach(() => {
    vi.clearAllMocks();
  });

  it('загружает dashboard, details и runs через общий фасад без пустых параметров', async () => {
    vi.mocked(api.get).mockResolvedValue({ data: [] });

    await agentOpsGovernanceApi.getSignalAnomalyDashboard({
      projectId: 'project-1',
      modelVersionId: '',
      severity: 'critical',
      status: '',
      signalCode: 'latency_ms',
      limit: 50,
    });
    await agentOpsGovernanceApi.getSignalAnomalyDetails('latency_ms', {
      projectId: 'project-1',
      agentName: 'SupportAgent',
      environment: '',
      relatedRunLimit: 10,
    });
    await agentOpsGovernanceApi.getSignalAnomalyRuns('latency_ms', {
      projectId: 'project-1',
      agentName: '',
      relatedRunLimit: 10,
    });

    expect(api.get).toHaveBeenNthCalledWith(1, '/agentops/signal-anomalies/dashboard', {
      params: {
        projectId: 'project-1',
        severity: 'critical',
        signalCode: 'latency_ms',
        limit: 50,
      },
    });
    expect(api.get).toHaveBeenNthCalledWith(2, '/agentops/signal-anomalies/latency_ms', {
      params: {
        projectId: 'project-1',
        agentName: 'SupportAgent',
        relatedRunLimit: 10,
      },
    });
    expect(api.get).toHaveBeenNthCalledWith(3, '/agentops/signal-anomalies/latency_ms/runs', {
      params: {
        projectId: 'project-1',
        relatedRunLimit: 10,
      },
    });
    expect(JSON.stringify(vi.mocked(api.get).mock.calls)).not.toMatch(/export|import|download|upload/i);
  });
});
