import { afterEach, describe, expect, it, vi } from 'vitest';
import { api } from '../../../../api';
import { agentOpsGovernanceApi } from './agentOpsGovernanceApi';

vi.mock('../../../../api', () => ({
  api: {
    post: vi.fn(),
    get: vi.fn(),
  },
}));

describe('вызовы API лаборатории формул', () => {
  afterEach(() => {
    vi.clearAllMocks();
  });

  it('отправляет payload симуляции скоринга с флагами лаборатории формул', async () => {
    vi.mocked(api.post).mockResolvedValue({ data: { modelVersionId: 'version-1', totalScore: 82 } });

    await agentOpsGovernanceApi.simulateScore('version-1', {
      agentName: 'Q2 Production Baseline',
      metricValues: { accuracy: 0.86 },
      includeDecisionSummary: true,
      includeMetricSensitivity: true,
      metricSensitivityPercent: 10,
      includeFormulaExplanation: true,
    });

    expect(api.post).toHaveBeenCalledWith(
      '/agentops/evaluation-models/versions/version-1/simulate',
      expect.objectContaining({
        metricValues: { accuracy: 0.86 },
        includeDecisionSummary: true,
        includeMetricSensitivity: true,
        metricSensitivityPercent: 10,
        includeFormulaExplanation: true,
      })
    );
  });

  it('сохраняет сценарии лаборатории через существующий endpoint what-if сценариев', async () => {
    vi.mocked(api.post).mockResolvedValue({ data: { id: 'scenario-1' } });

    await agentOpsGovernanceApi.saveWhatIfScenario('version-1', {
      name: 'Сохраненный сценарий лаборатории формул',
      simulation: {
        agentName: 'Q2 Production Baseline',
        metricValues: { accuracy: 0.91 },
        includeSensitivity: false,
        scenarioName: 'Сохраненный сценарий лаборатории формул',
      },
      createdBy: 'formula-lab',
    });

    expect(api.post).toHaveBeenCalledWith(
      '/agentops/evaluation-models/versions/version-1/what-if/scenarios',
      expect.objectContaining({
        name: 'Сохраненный сценарий лаборатории формул',
        simulation: expect.objectContaining({
          metricValues: { accuracy: 0.91 },
          includeSensitivity: false,
        }),
      })
    );
  });
});
