import { afterEach, describe, expect, it, vi } from 'vitest';
import { api } from '../../../../api';
import { agentOpsGovernanceApi } from './agentOpsGovernanceApi';

vi.mock('../../../../api', () => ({
  api: {
    get: vi.fn(),
    post: vi.fn(),
    put: vi.fn(),
  },
}));

describe('API здоровья источников и матриц сигналов AgentOps', () => {
  afterEach(() => {
    vi.clearAllMocks();
  });

  it('загружает source health и матрицы сигналов через прежний фасад без пустых параметров', async () => {
    vi.mocked(api.get).mockResolvedValue({ data: {} });

    await agentOpsGovernanceApi.getSourceHealth({
      sourceId: '',
      domain: ' Support-Quality ',
      openOnly: false,
      limit: 25,
    });
    await agentOpsGovernanceApi.getSignalCoverageMatrix({
      projectId: 'project-1',
      profile: '',
      agentName: ' SupportAgent ',
      problemOnly: false,
      limit: 50,
    });
    await agentOpsGovernanceApi.getSignalDomainUsageMatrix({
      query: ' latency ',
      domain: ' Support-Quality ',
      status: '',
      differencesOnly: false,
    });

    expect(api.get).toHaveBeenNthCalledWith(1, '/agentops/source-health', {
      params: {
        domain: 'support-quality',
        openOnly: false,
        limit: 25,
      },
    });
    expect(api.get).toHaveBeenNthCalledWith(2, '/agentops/signal-coverage-matrix', {
      params: {
        projectId: 'project-1',
        agentName: 'SupportAgent',
        problemOnly: false,
        limit: 50,
      },
    });
    expect(api.get).toHaveBeenNthCalledWith(3, '/agentops/signal-domain-usage-matrix', {
      params: {
        query: 'latency',
        domain: 'support-quality',
        differencesOnly: false,
      },
    });
  });

  it('обновляет ячейку домена сигнала и запускает пересчет здоровья источников', async () => {
    vi.mocked(api.put).mockResolvedValue({ data: { signalCode: 'latency_p95' } });
    vi.mocked(api.post).mockResolvedValue({ data: 3 });

    await agentOpsGovernanceApi.updateSignalDomainUsageCell({
      signalCode: 'latency_p95',
      domainCode: ' Support-Quality ',
      usageStatus: 'HARD_GATE_SOURCE',
      priority: 0,
      changedBy: ' qa-owner ',
    });
    await agentOpsGovernanceApi.recalculateSourceHealth();

    expect(api.put).toHaveBeenCalledWith('/agentops/signal-domain-usage-matrix/cells', {
      signalCode: 'latency_p95',
      domainCode: 'support-quality',
      usageStatus: 'HARD_GATE_SOURCE',
      priority: 0,
      changedBy: ' qa-owner ',
    });
    expect(api.post).toHaveBeenCalledWith('/agentops/source-health/recalculate');
  });
});
