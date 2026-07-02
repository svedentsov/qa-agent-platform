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

describe('API каталога метрик AgentOps', () => {
  afterEach(() => {
    vi.clearAllMocks();
  });

  it('загружает группы, список, поиск и карточку метрики через фасад', async () => {
    vi.mocked(api.get).mockResolvedValue({ data: [] });

    await agentOpsGovernanceApi.getMetricGroups();
    await agentOpsGovernanceApi.getMetricDefinitions('');
    await agentOpsGovernanceApi.searchMetricCatalog({
      query: 'accuracy',
      domain: 'quality',
      status: '',
      offset: 0,
      limit: 20,
    });
    await agentOpsGovernanceApi.getMetricDetail('metric-1');

    expect(api.get).toHaveBeenNthCalledWith(1, '/agentops/metric-catalog/groups');
    expect(api.get).toHaveBeenNthCalledWith(2, '/agentops/metric-catalog/metrics', {
      params: {},
    });
    expect(api.get).toHaveBeenNthCalledWith(3, '/agentops/metric-catalog/metrics/search', {
      params: {
        query: 'accuracy',
        domain: 'quality',
        offset: 0,
        limit: 20,
      },
    });
    expect(api.get).toHaveBeenNthCalledWith(4, '/agentops/metric-catalog/metrics/metric-1');
  });

  it('сохраняет detail, метрики и группы без export/import endpoint-ов', async () => {
    vi.mocked(api.put).mockResolvedValue({ data: { id: 'metric-1' } });
    vi.mocked(api.post).mockResolvedValue({ data: { id: 'metric-1' } });
    vi.mocked(api.patch).mockResolvedValue({ data: { id: 'metric-1' } });

    await agentOpsGovernanceApi.updateMetricDetail('metric-1', {
      metric: {
        code: 'accuracy',
        domain: 'quality',
      },
      domains: [{ code: 'quality' }],
      changedBy: 'qa-owner',
    });
    await agentOpsGovernanceApi.createMetricDefinition({
      code: 'accuracy',
      name: 'Accuracy',
      groupCode: 'quality',
      domains: ['quality'],
    });
    await agentOpsGovernanceApi.updateMetricDefinition('metric-1', {
      code: 'accuracy',
      name: 'Accuracy',
      groupCode: 'quality',
      domains: ['quality'],
    });
    await agentOpsGovernanceApi.updateMetricStatus('metric-1', {
      status: 'ARCHIVED',
      changedBy: 'qa-owner',
    });
    await agentOpsGovernanceApi.createMetricGroup({
      code: 'quality',
      name: 'Quality',
    });
    await agentOpsGovernanceApi.updateMetricGroup('group-1', {
      code: 'quality',
      name: 'Quality',
    });
    await agentOpsGovernanceApi.updateMetricGroupStatus('group-1', {
      active: false,
      changedBy: 'qa-owner',
    });

    expect(api.put).toHaveBeenNthCalledWith(1, '/agentops/metric-catalog/metrics/metric-1/detail', {
      metric: {
        code: 'accuracy',
        domain: 'quality',
      },
      domains: [{ code: 'quality' }],
      changedBy: 'qa-owner',
    });
    expect(api.post).toHaveBeenNthCalledWith(1, '/agentops/metric-catalog/metrics', {
      code: 'accuracy',
      name: 'Accuracy',
      groupCode: 'quality',
      domains: ['quality'],
    });
    expect(api.put).toHaveBeenNthCalledWith(2, '/agentops/metric-catalog/metrics/metric-1', {
      code: 'accuracy',
      name: 'Accuracy',
      groupCode: 'quality',
      domains: ['quality'],
    });
    expect(api.patch).toHaveBeenNthCalledWith(1, '/agentops/metric-catalog/metrics/metric-1/status', {
      status: 'ARCHIVED',
      changedBy: 'qa-owner',
    });
    expect(api.post).toHaveBeenNthCalledWith(2, '/agentops/metric-catalog/groups', {
      code: 'quality',
      name: 'Quality',
    });
    expect(api.put).toHaveBeenNthCalledWith(3, '/agentops/metric-catalog/groups/group-1', {
      code: 'quality',
      name: 'Quality',
    });
    expect(api.patch).toHaveBeenNthCalledWith(2, '/agentops/metric-catalog/groups/group-1/status', {
      active: false,
      changedBy: 'qa-owner',
    });
    expect(JSON.stringify([...vi.mocked(api.get).mock.calls, ...vi.mocked(api.post).mock.calls, ...vi.mocked(api.put).mock.calls, ...vi.mocked(api.patch).mock.calls])).not.toMatch(/export|import|download|upload/i);
  });
});
