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

describe('API экрана нормализации', () => {
  afterEach(() => {
    vi.clearAllMocks();
  });

  it('загружает данные экрана и очищает пустые query-параметры', async () => {
    vi.mocked(api.get).mockResolvedValue({
      data: {
        modelVersionId: 'version-1',
        rows: [],
        distributions: [],
      },
    });

    await agentOpsGovernanceApi.getNormalizationWorkbench({
      modelVersionId: 'version-1',
      projectId: undefined,
      distributionDays: 30,
    });

    expect(api.get).toHaveBeenCalledWith('/agentops/normalization/workbench', {
      params: {
        modelVersionId: 'version-1',
        distributionDays: 30,
      },
    });
  });

  it('отправляет симуляцию без побочных действий экспорта или импорта', async () => {
    vi.mocked(api.post).mockResolvedValue({
      data: {
        modelVersionId: 'version-1',
        totalScore: 82,
        metrics: {},
        hardGateResults: [],
      },
    });

    await agentOpsGovernanceApi.simulateNormalizationWorkbench({
      modelVersionId: 'version-1',
      metricValues: {
        accuracy: 0.91,
        p95_latency_ms: 1500,
      },
      createdBy: 'normalization-workbench',
    });

    expect(api.post).toHaveBeenCalledWith('/agentops/normalization/workbench/simulate', {
      modelVersionId: 'version-1',
      metricValues: {
        accuracy: 0.91,
        p95_latency_ms: 1500,
      },
      createdBy: 'normalization-workbench',
    });
  });

  it('сохраняет настройки нормализации через рабочий backend endpoint', async () => {
    vi.mocked(api.put).mockResolvedValue({
      data: {
        modelVersionId: 'draft-version-1',
        rows: [],
        distributions: [],
      },
    });

    await agentOpsGovernanceApi.saveNormalizationWorkbench({
      modelVersionId: 'version-1',
      updatedBy: ' qa-owner ',
      rules: [
        {
          ruleId: 'rule-1',
          minValue: 0,
          targetValue: 1,
          failThreshold: 0.5,
          weightPercent: 100,
          normalizationEnabled: true,
          normalizationOverride: 'min_max',
        },
      ],
    });

    expect(api.put).toHaveBeenCalledWith('/agentops/normalization/workbench', {
      modelVersionId: 'version-1',
      updatedBy: 'qa-owner',
      rules: [
        {
          ruleId: 'rule-1',
          minValue: 0,
          targetValue: 1,
          failThreshold: 0.5,
          weightPercent: 100,
          normalizationEnabled: true,
          normalizationOverride: 'min_max',
        },
      ],
    });
  });
});
