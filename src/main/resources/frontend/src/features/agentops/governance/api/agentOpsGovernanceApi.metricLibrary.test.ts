import { afterEach, describe, expect, it, vi } from 'vitest';
import { api } from '../../../../api';
import { agentOpsGovernanceApi } from './agentOpsGovernanceApi';

vi.mock('../../../../api', () => ({
  api: {
    get: vi.fn(),
    post: vi.fn(),
  },
}));

describe('API библиотеки метрик AgentOps', () => {
  afterEach(() => {
    vi.clearAllMocks();
  });

  it('загружает шаблоны библиотеки метрик через фасадный endpoint', async () => {
    vi.mocked(api.get).mockResolvedValue({
      data: [
        {
          id: 'template-1',
          code: 'qa-default',
          name: 'QA default',
          status: 'active',
          version: '1.0',
          recommended: true,
          supportedAgentTypes: [],
          templateConfig: {},
          createdAt: '2026-01-01T00:00:00Z',
          updatedAt: '2026-01-01T00:00:00Z',
        },
      ],
    });

    const response = await agentOpsGovernanceApi.getMetricLibraryTemplates();

    expect(api.get).toHaveBeenCalledWith('/agentops/metric-library/templates');
    expect(response).toHaveLength(1);
  });

  it('применяет, клонирует и сравнивает шаблоны без export/import побочных endpoint-ов', async () => {
    vi.mocked(api.post).mockResolvedValue({
      data: { id: 'model-1' },
    });
    vi.mocked(api.get).mockResolvedValue({
      data: {
        leftTemplate: { id: 'template-1' },
        rightTemplate: { id: 'template-2' },
        groupWeightDiffs: [],
        supportedAgentTypeDiffs: [],
        configDiffKeys: [],
      },
    });

    await agentOpsGovernanceApi.applyMetricLibraryTemplate('template-1', {
      projectId: 'project-1',
      modelName: 'QA model',
      createdBy: 'qa-owner',
      publish: true,
    });
    await agentOpsGovernanceApi.cloneMetricLibraryTemplate('template-1', {
      code: 'qa-copy',
      name: 'QA copy',
      createdBy: 'qa-owner',
    });
    await agentOpsGovernanceApi.compareMetricLibraryTemplates('template-1', 'template-2');

    expect(api.post).toHaveBeenNthCalledWith(1, '/agentops/metric-library/templates/template-1/apply', {
      projectId: 'project-1',
      modelName: 'QA model',
      createdBy: 'qa-owner',
      publish: true,
    });
    expect(api.post).toHaveBeenNthCalledWith(2, '/agentops/metric-library/templates/template-1/clone', {
      code: 'qa-copy',
      name: 'QA copy',
      createdBy: 'qa-owner',
    });
    expect(api.get).toHaveBeenCalledWith('/agentops/metric-library/templates/compare', {
      params: {
        leftTemplateId: 'template-1',
        rightTemplateId: 'template-2',
      },
    });
    expect(vi.mocked(api.get).mock.calls[0][0]).not.toMatch(/export|import/i);
  });
});
