import { api } from '../../../../api';
import {
  EvaluationModelConfigurationResponse,
  EvaluationModelHistoryResponse,
  EvaluationModelRuleResponse,
  EvaluationModelSummaryResponse,
  EvaluationModelValidationResponse,
  EvaluationModelVersionCompareResponse,
  EvaluationModelVersionParametersDraft,
  EvaluationModelVersionResponse,
  MetricGroupRuleRequest,
  MetricRuleRequest,
  PolicyPreviewQuery,
  PolicyPreviewResponse,
  ScoringSimulationRequest,
  ScoringSimulationResponse,
  WeightRebalanceRequest,
  WhatIfScenarioRequest,
  WhatIfScenarioResponse,
  WhatIfSimulationRequest,
  WhatIfSimulationResponse,
} from '../types';
import { stripEmpty, withQueryString } from './agentOpsGovernanceApi.shared';

export const agentOpsGovernanceEvaluationModelsApi = {
  async getEvaluationModels(projectId?: string): Promise<EvaluationModelSummaryResponse[]> {
    const response = await api.get<EvaluationModelSummaryResponse[]>('/agentops/evaluation-models', {
      params: stripEmpty({ projectId }),
    });
    return response.data;
  },

  async createEvaluationModel(payload: {
    projectId?: string | null;
    name: string;
    description?: string;
    applicabilityScope?: string;
    responseLanguage?: string;
    profileKind?: string;
    starred?: boolean;
    createdBy?: string;
  }): Promise<EvaluationModelSummaryResponse> {
    const response = await api.post<EvaluationModelSummaryResponse>('/agentops/evaluation-models', payload);
    return response.data;
  },

  async updateEvaluationModelStarred(
    modelId: string,
    payload: { starred: boolean; updatedBy?: string }
  ): Promise<EvaluationModelSummaryResponse> {
    const response = await api.patch<EvaluationModelSummaryResponse>(
      `/agentops/evaluation-models/${modelId}/starred`,
      { ...payload, updatedBy: payload.updatedBy?.trim() || undefined }
    );
    return response.data;
  },

  async getEvaluationModelVersions(modelId: string): Promise<EvaluationModelVersionResponse[]> {
    const response = await api.get<EvaluationModelVersionResponse[]>(`/agentops/evaluation-models/${modelId}/versions`);
    return response.data;
  },

  async getEvaluationModelRules(modelVersionId: string): Promise<EvaluationModelRuleResponse[]> {
    const response = await api.get<EvaluationModelRuleResponse[]>(
      `/agentops/evaluation-models/versions/${modelVersionId}/rules`
    );
    return response.data;
  },

  async getEvaluationModelConfiguration(modelVersionId: string): Promise<EvaluationModelConfigurationResponse> {
    const response = await api.get<EvaluationModelConfigurationResponse>(
      `/agentops/evaluation-models/versions/${modelVersionId}/configuration`
    );
    return response.data;
  },

  async getEvaluationModelHistory(modelVersionId: string): Promise<EvaluationModelHistoryResponse> {
    const response = await api.get<EvaluationModelHistoryResponse>(
      `/agentops/evaluation-models/versions/${modelVersionId}/history`
    );
    return response.data;
  },

  async getPolicyPreview(modelVersionId: string, query: PolicyPreviewQuery = {}): Promise<PolicyPreviewResponse> {
    const response = await api.get<PolicyPreviewResponse>(
      `/agentops/evaluation-models/versions/${modelVersionId}/policy-preview`,
      { params: stripEmpty(query) }
    );
    return response.data;
  },

  async compareEvaluationModelVersions(
    leftVersionId: string,
    rightVersionId: string
  ): Promise<EvaluationModelVersionCompareResponse> {
    const response = await api.get<EvaluationModelVersionCompareResponse>('/agentops/evaluation-models/versions/compare', {
      params: { leftVersionId, rightVersionId },
    });
    return response.data;
  },

  async rebalanceEvaluationModelWeights(
    modelVersionId: string,
    payload: WeightRebalanceRequest = {}
  ): Promise<EvaluationModelValidationResponse> {
    const response = await api.post<EvaluationModelValidationResponse>(
      `/agentops/evaluation-models/versions/${modelVersionId}/rebalance`,
      { ...payload, updatedBy: payload.updatedBy?.trim() || undefined }
    );
    return response.data;
  },

  async revertEvaluationModelDraft(modelVersionId: string, requestedBy?: string): Promise<EvaluationModelVersionResponse> {
    const response = await api.post<EvaluationModelVersionResponse>(
      withQueryString(`/agentops/evaluation-models/versions/${modelVersionId}/revert-to-source`, { requestedBy })
    );
    return response.data;
  },

  async createEvaluationModelVersion(
    modelId: string,
    payload: { version: string; sourceVersionId?: string | null; createdBy?: string }
  ): Promise<EvaluationModelVersionResponse> {
    const response = await api.post<EvaluationModelVersionResponse>(
      `/agentops/evaluation-models/${modelId}/versions`,
      payload
    );
    return response.data;
  },

  async updateEvaluationModelVersion(
    modelVersionId: string,
    payload: EvaluationModelVersionParametersDraft
  ): Promise<EvaluationModelVersionResponse> {
    const response = await api.put<EvaluationModelVersionResponse>(
      `/agentops/evaluation-models/versions/${modelVersionId}`,
      {
        formula: payload.formula,
        verdictPassThreshold: Number(payload.verdictPassThreshold),
        verdictWarnThreshold: Number(payload.verdictWarnThreshold),
        verdictFailThreshold: Number(payload.verdictFailThreshold),
        verdictTargetThreshold: payload.verdictTargetThreshold?.trim()
          ? Number(payload.verdictTargetThreshold)
          : undefined,
        verdictExcellentThreshold: payload.verdictExcellentThreshold?.trim()
          ? Number(payload.verdictExcellentThreshold)
          : undefined,
        normalizationConfig: {
          normalizationEnabled: payload.normalizationEnabled,
          weightingEnabled: payload.weightingEnabled,
          missingDataPolicy: payload.missingDataPolicy,
          roundingScale: Number(payload.roundingScale),
          partialImpactFactor: Number(payload.partialImpactFactor),
        },
        updatedBy: payload.updatedBy?.trim() || undefined,
      }
    );
    return response.data;
  },

  async bulkUpdateEvaluationModelRules(
    modelVersionId: string,
    payload: {
      metricIds?: string[];
      included?: boolean;
      hardGate?: boolean;
      aggregation?: string;
      scenarioTypes?: string[];
      impactMode?: string;
      impactWeightFactor?: number;
      normalizationEnabled?: boolean;
      normalizationOverride?: string | null;
      weightPercent?: number;
      hardGateAction?: string;
      severity?: string;
      updatedBy?: string;
    }
  ): Promise<EvaluationModelValidationResponse> {
    const response = await api.patch<EvaluationModelValidationResponse>(
      `/agentops/evaluation-models/versions/${modelVersionId}/rules/bulk`,
      { ...payload, updatedBy: payload.updatedBy?.trim() || undefined }
    );
    return response.data;
  },

  async updateEvaluationModelRules(
    modelVersionId: string,
    rules: MetricRuleRequest[],
    updatedBy?: string
  ): Promise<EvaluationModelValidationResponse> {
    const response = await api.put<EvaluationModelValidationResponse>(
      `/agentops/evaluation-models/versions/${modelVersionId}/rules`,
      { rules, updatedBy: updatedBy?.trim() || undefined }
    );
    return response.data;
  },

  async updateEvaluationModelGroupRules(
    modelVersionId: string,
    groupRules: MetricGroupRuleRequest[],
    updatedBy?: string
  ): Promise<EvaluationModelValidationResponse> {
    const response = await api.put<EvaluationModelValidationResponse>(
      `/agentops/evaluation-models/versions/${modelVersionId}/group-rules`,
      { groupRules, updatedBy: updatedBy?.trim() || undefined }
    );
    return response.data;
  },

  async bulkUpdateEvaluationModelGroupRules(
    modelVersionId: string,
    payload: {
      groupIds?: string[];
      included?: boolean;
      hardGate?: boolean;
      aggregation?: string;
      scenarioTypes?: string[];
      impactMode?: string;
      impactWeightFactor?: number;
      normalizationEnabled?: boolean;
      normalizationOverride?: string | null;
      weightPercent?: number;
      hardGateAction?: string;
      severity?: string;
      updatedBy?: string;
    }
  ): Promise<EvaluationModelValidationResponse> {
    const response = await api.patch<EvaluationModelValidationResponse>(
      `/agentops/evaluation-models/versions/${modelVersionId}/group-rules/bulk`,
      { ...payload, updatedBy: payload.updatedBy?.trim() || undefined }
    );
    return response.data;
  },

  async validateEvaluationModelVersion(modelVersionId: string, requestedBy?: string): Promise<EvaluationModelValidationResponse> {
    const response = await api.post<EvaluationModelValidationResponse>(
      withQueryString(`/agentops/evaluation-models/versions/${modelVersionId}/validate`, { requestedBy })
    );
    return response.data;
  },

  async publishEvaluationModelVersion(modelVersionId: string, requestedBy?: string): Promise<EvaluationModelVersionResponse> {
    const response = await api.post<EvaluationModelVersionResponse>(
      withQueryString(`/agentops/evaluation-models/versions/${modelVersionId}/publish`, { requestedBy })
    );
    return response.data;
  },

  async simulateScore(
    modelVersionId: string,
    payload: ScoringSimulationRequest
  ): Promise<ScoringSimulationResponse> {
    const response = await api.post<ScoringSimulationResponse>(
      `/agentops/evaluation-models/versions/${modelVersionId}/simulate`,
      payload
    );
    return response.data;
  },

  async runWhatIfSimulation(
    modelVersionId: string,
    payload: WhatIfSimulationRequest
  ): Promise<WhatIfSimulationResponse> {
    const response = await api.post<WhatIfSimulationResponse>(
      `/agentops/evaluation-models/versions/${modelVersionId}/what-if`,
      payload
    );
    return response.data;
  },

  async saveWhatIfScenario(
    modelVersionId: string,
    payload: WhatIfScenarioRequest
  ): Promise<WhatIfScenarioResponse> {
    const response = await api.post<WhatIfScenarioResponse>(
      `/agentops/evaluation-models/versions/${modelVersionId}/what-if/scenarios`,
      payload
    );
    return response.data;
  },

  async listWhatIfScenarios(
    modelVersionId: string,
    query: { projectId?: string; agentName?: string; createdBy?: string } = {}
  ): Promise<WhatIfScenarioResponse[]> {
    const response = await api.get<WhatIfScenarioResponse[]>(
      `/agentops/evaluation-models/versions/${modelVersionId}/what-if/scenarios`,
      { params: stripEmpty(query) }
    );
    return response.data;
  },

  async getWhatIfScenario(scenarioId: string): Promise<WhatIfScenarioResponse> {
    const response = await api.get<WhatIfScenarioResponse>(
      `/agentops/evaluation-models/what-if/scenarios/${scenarioId}`
    );
    return response.data;
  },
};
