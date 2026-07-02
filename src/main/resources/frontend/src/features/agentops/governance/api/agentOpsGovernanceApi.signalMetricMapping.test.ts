import { afterEach, describe, expect, it, vi } from 'vitest';
import { api } from '../../../../api';
import { agentOpsGovernanceApi } from './agentOpsGovernanceApi';

vi.mock('../../../../api', () => ({
  api: {
    get: vi.fn(),
    post: vi.fn(),
  },
}));

describe('API маппинга сигналов на метрики AgentOps', () => {
  afterEach(() => {
    vi.clearAllMocks();
  });

  it('загружает маппинги, фильтры и detail через фасад с очисткой пустых параметров', async () => {
    vi.mocked(api.get).mockResolvedValue({
      data: {
        items: [],
        filters: { metricGroups: [], domains: [], statuses: [] },
        pageMeta: { offset: 0, limit: 20, returned: 0, total: 0, hasMore: false },
        summary: { totalMappings: 0, activeMappings: 0, hardGateMappings: 0 },
      },
    });

    await agentOpsGovernanceApi.getSignalMetricMappings({
      query: 'risk',
      metricGroup: '',
      domain: 'quality',
      status: 'active',
      includeInactive: false,
      offset: 0,
      limit: 20,
    });
    await agentOpsGovernanceApi.getSignalMetricMappingFilters('');
    await agentOpsGovernanceApi.getSignalMetricMappingDetail('mapping-1', {
      modelVersionId: 'version-1',
      projectId: '',
      runId: 'run-1',
    });

    expect(api.get).toHaveBeenNthCalledWith(1, '/agentops/signal-metric-mappings', {
      params: {
        query: 'risk',
        domain: 'quality',
        status: 'active',
        includeInactive: false,
        offset: 0,
        limit: 20,
      },
    });
    expect(api.get).toHaveBeenNthCalledWith(2, '/agentops/signal-metric-mappings/filters', {
      params: {},
    });
    expect(api.get).toHaveBeenNthCalledWith(3, '/agentops/signal-metric-mappings/mapping-1', {
      params: {
        modelVersionId: 'version-1',
        runId: 'run-1',
      },
    });
  });

  it('строит объяснение маппинга без export/import endpoint-ов', async () => {
    vi.mocked(api.post).mockResolvedValue({
      data: {
        mappingId: 'mapping-1',
        chain: [],
        thresholdBands: [],
        recommendations: [],
      },
    });

    await agentOpsGovernanceApi.explainSignalMetricMapping('mapping-1', {
      modelVersionId: 'version-1',
      projectId: 'project-1',
      signalValues: { unsupported_claim_count: 3 },
      metricValues: { hallucination_risk: 0.2 },
    });

    expect(api.post).toHaveBeenCalledWith('/agentops/signal-metric-mappings/mapping-1/explain', {
      modelVersionId: 'version-1',
      projectId: 'project-1',
      signalValues: { unsupported_claim_count: 3 },
      metricValues: { hallucination_risk: 0.2 },
    });
    expect(JSON.stringify([...vi.mocked(api.get).mock.calls, ...vi.mocked(api.post).mock.calls])).not.toMatch(/export|import|download|upload/i);
  });
});
