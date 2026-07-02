import { afterEach, describe, expect, it, vi } from 'vitest';
import { api } from '../../../../api';
import { agentOpsGovernanceApi } from './agentOpsGovernanceApi';

vi.mock('../../../../api', () => ({
  api: {
    get: vi.fn(),
    post: vi.fn(),
    put: vi.fn(),
    patch: vi.fn(),
  },
}));

describe('API моделей оценки AgentOps', () => {
  afterEach(() => {
    vi.clearAllMocks();
  });

  it('загружает модели, версии, правила, конфигурацию, историю и preview политики', async () => {
    vi.mocked(api.get).mockResolvedValue({ data: [] });

    await agentOpsGovernanceApi.getEvaluationModels('project-1');
    await agentOpsGovernanceApi.getEvaluationModelVersions('model-1');
    await agentOpsGovernanceApi.getEvaluationModelRules('version-1');
    await agentOpsGovernanceApi.getEvaluationModelConfiguration('version-1');
    await agentOpsGovernanceApi.getEvaluationModelHistory('version-1');
    await agentOpsGovernanceApi.getPolicyPreview('version-1', { sampleLimit: 10, agentName: 'support-agent' });
    await agentOpsGovernanceApi.compareEvaluationModelVersions('left', 'right');

    expect(api.get).toHaveBeenNthCalledWith(1, '/agentops/evaluation-models', {
      params: { projectId: 'project-1' },
    });
    expect(api.get).toHaveBeenNthCalledWith(2, '/agentops/evaluation-models/model-1/versions');
    expect(api.get).toHaveBeenNthCalledWith(3, '/agentops/evaluation-models/versions/version-1/rules');
    expect(api.get).toHaveBeenNthCalledWith(4, '/agentops/evaluation-models/versions/version-1/configuration');
    expect(api.get).toHaveBeenNthCalledWith(5, '/agentops/evaluation-models/versions/version-1/history');
    expect(api.get).toHaveBeenNthCalledWith(6, '/agentops/evaluation-models/versions/version-1/policy-preview', {
      params: {
        sampleLimit: 10,
        agentName: 'support-agent',
      },
    });
    expect(api.get).toHaveBeenNthCalledWith(7, '/agentops/evaluation-models/versions/compare', {
      params: {
        leftVersionId: 'left',
        rightVersionId: 'right',
      },
    });
  });

  it('вызывает command endpoints версий, правил, валидации и публикации без смены URL', async () => {
    vi.mocked(api.post).mockResolvedValue({ data: {} });
    vi.mocked(api.put).mockResolvedValue({ data: {} });
    vi.mocked(api.patch).mockResolvedValue({ data: {} });

    await agentOpsGovernanceApi.createEvaluationModel({
      name: 'Базовая модель',
      createdBy: 'qa-owner',
    });
    await agentOpsGovernanceApi.updateEvaluationModelStarred('model-1', {
      starred: true,
      updatedBy: ' qa-owner ',
    });
    await agentOpsGovernanceApi.rebalanceEvaluationModelWeights('version-1', {
      scope: 'metric_rules',
      updatedBy: ' qa-owner ',
    });
    await agentOpsGovernanceApi.revertEvaluationModelDraft('version-1', 'qa-owner');
    await agentOpsGovernanceApi.createEvaluationModelVersion('model-1', {
      version: '1.1.0',
      createdBy: 'qa-owner',
    });
    await agentOpsGovernanceApi.updateEvaluationModelVersion('version-1', {
      formula: 'weighted_sum',
      verdictPassThreshold: '90',
      verdictWarnThreshold: '75',
      verdictFailThreshold: '60',
      verdictTargetThreshold: '95',
      verdictExcellentThreshold: '',
      normalizationEnabled: true,
      weightingEnabled: true,
      missingDataPolicy: 'ignore',
      roundingScale: '2',
      partialImpactFactor: '0.5',
      updatedBy: ' qa-owner ',
    });
    await agentOpsGovernanceApi.bulkUpdateEvaluationModelRules('version-1', {
      metricIds: ['metric-1'],
      included: true,
      updatedBy: ' qa-owner ',
    });
    await agentOpsGovernanceApi.updateEvaluationModelRules('version-1', [], ' qa-owner ');
    await agentOpsGovernanceApi.updateEvaluationModelGroupRules('version-1', [], ' qa-owner ');
    await agentOpsGovernanceApi.bulkUpdateEvaluationModelGroupRules('version-1', {
      groupIds: ['group-1'],
      included: true,
      updatedBy: ' qa-owner ',
    });
    await agentOpsGovernanceApi.validateEvaluationModelVersion('version-1', 'qa-owner');
    await agentOpsGovernanceApi.publishEvaluationModelVersion('version-1', 'qa-owner');

    expect(api.post).toHaveBeenNthCalledWith(1, '/agentops/evaluation-models', {
      name: 'Базовая модель',
      createdBy: 'qa-owner',
    });
    expect(api.patch).toHaveBeenNthCalledWith(1, '/agentops/evaluation-models/model-1/starred', {
      starred: true,
      updatedBy: 'qa-owner',
    });
    expect(api.post).toHaveBeenNthCalledWith(2, '/agentops/evaluation-models/versions/version-1/rebalance', {
      scope: 'metric_rules',
      updatedBy: 'qa-owner',
    });
    expect(api.post).toHaveBeenNthCalledWith(3, '/agentops/evaluation-models/versions/version-1/revert-to-source?requestedBy=qa-owner');
    expect(api.post).toHaveBeenNthCalledWith(4, '/agentops/evaluation-models/model-1/versions', {
      version: '1.1.0',
      createdBy: 'qa-owner',
    });
    expect(api.put).toHaveBeenNthCalledWith(1, '/agentops/evaluation-models/versions/version-1', {
      formula: 'weighted_sum',
      verdictPassThreshold: 90,
      verdictWarnThreshold: 75,
      verdictFailThreshold: 60,
      verdictTargetThreshold: 95,
      verdictExcellentThreshold: undefined,
      normalizationConfig: {
        normalizationEnabled: true,
        weightingEnabled: true,
        missingDataPolicy: 'ignore',
        roundingScale: 2,
        partialImpactFactor: 0.5,
      },
      updatedBy: 'qa-owner',
    });
    expect(api.patch).toHaveBeenNthCalledWith(2, '/agentops/evaluation-models/versions/version-1/rules/bulk', {
      metricIds: ['metric-1'],
      included: true,
      updatedBy: 'qa-owner',
    });
    expect(api.put).toHaveBeenNthCalledWith(2, '/agentops/evaluation-models/versions/version-1/rules', {
      rules: [],
      updatedBy: 'qa-owner',
    });
    expect(api.put).toHaveBeenNthCalledWith(3, '/agentops/evaluation-models/versions/version-1/group-rules', {
      groupRules: [],
      updatedBy: 'qa-owner',
    });
    expect(api.patch).toHaveBeenNthCalledWith(3, '/agentops/evaluation-models/versions/version-1/group-rules/bulk', {
      groupIds: ['group-1'],
      included: true,
      updatedBy: 'qa-owner',
    });
    expect(api.post).toHaveBeenNthCalledWith(5, '/agentops/evaluation-models/versions/version-1/validate?requestedBy=qa-owner');
    expect(api.post).toHaveBeenNthCalledWith(6, '/agentops/evaluation-models/versions/version-1/publish?requestedBy=qa-owner');
  });

  it('выполняет scoring и what-if endpoints через прежний фасад', async () => {
    vi.mocked(api.get).mockResolvedValue({ data: [] });
    vi.mocked(api.post).mockResolvedValue({ data: {} });

    await agentOpsGovernanceApi.simulateScore('version-1', { includeDecisionSummary: true });
    await agentOpsGovernanceApi.runWhatIfSimulation('version-1', { signalValues: { latency: 120 } });
    await agentOpsGovernanceApi.saveWhatIfScenario('version-1', {
      name: 'Рост задержки',
      simulation: { signalValues: { latency: 120 } },
    });
    await agentOpsGovernanceApi.listWhatIfScenarios('version-1', {
      projectId: 'project-1',
      agentName: '',
      createdBy: 'qa-owner',
    });
    await agentOpsGovernanceApi.getWhatIfScenario('scenario-1');

    expect(api.post).toHaveBeenNthCalledWith(1, '/agentops/evaluation-models/versions/version-1/simulate', {
      includeDecisionSummary: true,
    });
    expect(api.post).toHaveBeenNthCalledWith(2, '/agentops/evaluation-models/versions/version-1/what-if', {
      signalValues: { latency: 120 },
    });
    expect(api.post).toHaveBeenNthCalledWith(3, '/agentops/evaluation-models/versions/version-1/what-if/scenarios', {
      name: 'Рост задержки',
      simulation: { signalValues: { latency: 120 } },
    });
    expect(api.get).toHaveBeenNthCalledWith(1, '/agentops/evaluation-models/versions/version-1/what-if/scenarios', {
      params: {
        projectId: 'project-1',
        createdBy: 'qa-owner',
      },
    });
    expect(api.get).toHaveBeenNthCalledWith(2, '/agentops/evaluation-models/what-if/scenarios/scenario-1');
  });
});
