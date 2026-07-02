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

describe('API связей метрик AgentOps', () => {
  afterEach(() => {
    vi.clearAllMocks();
  });

  it('загружает связи метрик через общий фасад и канонизирует домен', async () => {
    vi.mocked(api.get).mockResolvedValue({
      data: {
        headerMeta: { generatedAt: '2026-04-24T10:00:00Z' },
        filters: { criticalOnly: true },
        nodes: [],
        edges: [],
        matrix: [],
        rules: [],
        recommendations: [],
      },
    });

    await agentOpsGovernanceApi.getMetricRelations({
      modelVersionId: 'model-version-id',
      projectId: 'project-1',
      agentName: '',
      agentLevel: 'L4',
      domain: 'Quality',
      relationType: 'negative',
      influenceType: 'direct',
      criticalOnly: true,
      selectedSourceMetricCode: 'citation_coverage',
      selectedTargetMetricCode: '',
    });

    expect(api.get).toHaveBeenCalledWith('/agentops/metric-relations', {
      params: {
        modelVersionId: 'model-version-id',
        projectId: 'project-1',
        agentLevel: 'L4',
        domain: 'quality',
        relationType: 'negative',
        influenceType: 'direct',
        criticalOnly: true,
        selectedSourceMetricCode: 'citation_coverage',
      },
    });
    expect(JSON.stringify(vi.mocked(api.get).mock.calls)).not.toMatch(/export|import|download|upload/i);
  });
});
