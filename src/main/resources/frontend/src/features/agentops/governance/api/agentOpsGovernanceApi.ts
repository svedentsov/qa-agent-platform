import { api } from '../../../../api';
import {
  AgentEvaluationOverviewResponse,
  AgentEvaluationQuery,
  EvaluationModelRuleResponse,
  EvaluationModelHistoryResponse,
  EvaluationModelSummaryResponse,
  EvaluationModelValidationResponse,
  EvaluationModelVersionResponse,
  MetricCatalogQuery,
  MetricCatalogResponse,
  MetricDefinitionResponse,
  MetricDetailResponse,
  MetricGroupResponse,
  MetricLibraryTemplateResponse,
  MetricLibraryTemplateComparisonResponse,
  MetricRuleRequest,
  MetricsHubQuery,
  MetricsHubResponse,
  RecommendationQuery,
  RecommendationResponse,
  ScoringSimulationResponse,
  SourceHealthQuery,
  SourceHealthResponse,
} from '../types';

const stripEmpty = (params: object): Record<string, unknown> =>
  Object.fromEntries(
    Object.entries(params)
      .map(([key, value]) => [key, typeof value === 'string' ? value.trim() : value])
      .filter(([, value]) => value !== undefined && value !== null && value !== '')
  );

export const agentOpsGovernanceApi = {
  async getMetricsHub(query: MetricsHubQuery = {}): Promise<MetricsHubResponse> {
    const response = await api.get<MetricsHubResponse>('/agentops/metrics-hub', { params: stripEmpty(query) });
    return response.data;
  },

  async getMetricGroups(): Promise<MetricGroupResponse[]> {
    const response = await api.get<MetricGroupResponse[]>('/agentops/metric-catalog/groups');
    return response.data;
  },

  async getMetricDefinitions(groupId?: string): Promise<MetricDefinitionResponse[]> {
    const response = await api.get<MetricDefinitionResponse[]>('/agentops/metric-catalog/metrics', {
      params: stripEmpty({ groupId }),
    });
    return response.data;
  },

  async searchMetricCatalog(query: MetricCatalogQuery = {}): Promise<MetricCatalogResponse> {
    const response = await api.get<MetricCatalogResponse>('/agentops/metric-catalog/metrics/search', {
      params: stripEmpty(query),
    });
    return response.data;
  },

  async getMetricDetail(metricId: string): Promise<MetricDetailResponse> {
    const response = await api.get<MetricDetailResponse>(`/agentops/metric-catalog/metrics/${metricId}`);
    return response.data;
  },

  async createMetricDefinition(payload: {
    code: string;
    name: string;
    groupCode: string;
    description?: string;
    whatMeasures?: string;
    unit?: string;
    direction?: string;
    defaultAggregation?: string;
    sourceType?: string;
    signalSource?: string;
    formula?: string;
    normalization?: string;
    passThreshold?: number;
    warnThreshold?: number;
    failThreshold?: number;
    defaultHardGate?: boolean;
    domains?: string[];
    profiles?: string[];
    tags?: string[];
    changedBy?: string;
  }): Promise<MetricDefinitionResponse> {
    const response = await api.post<MetricDefinitionResponse>('/agentops/metric-catalog/metrics', payload);
    return response.data;
  },

  async updateMetricDefinition(
    metricId: string,
    payload: {
      code: string;
      name: string;
      groupCode: string;
      description?: string;
      whatMeasures?: string;
      unit?: string;
      direction?: string;
      defaultAggregation?: string;
      sourceType?: string;
      signalSource?: string;
      formula?: string;
      normalization?: string;
      passThreshold?: number;
      warnThreshold?: number;
      failThreshold?: number;
      defaultHardGate?: boolean;
      status?: string;
      domains?: string[];
      profiles?: string[];
      tags?: string[];
      changedBy?: string;
      active?: boolean;
    }
  ): Promise<MetricDefinitionResponse> {
    const response = await api.put<MetricDefinitionResponse>(`/agentops/metric-catalog/metrics/${metricId}`, payload);
    return response.data;
  },

  async updateMetricStatus(
    metricId: string,
    payload: { status: string; changedBy?: string }
  ): Promise<MetricDefinitionResponse> {
    const response = await api.patch<MetricDefinitionResponse>(
      `/agentops/metric-catalog/metrics/${metricId}/status`,
      payload
    );
    return response.data;
  },

  async createMetricGroup(payload: {
    code: string;
    name: string;
    displayNameRu?: string;
    displayNameEn?: string;
    description?: string;
    sortOrder?: number;
    color?: string;
    icon?: string;
    active?: boolean;
    riskWeight?: number;
    changedBy?: string;
  }): Promise<MetricGroupResponse> {
    const response = await api.post<MetricGroupResponse>('/agentops/metric-catalog/groups', payload);
    return response.data;
  },

  async updateMetricGroup(
    groupId: string,
    payload: {
      code: string;
      name: string;
      displayNameRu?: string;
      displayNameEn?: string;
      description?: string;
      sortOrder?: number;
      color?: string;
      icon?: string;
      active?: boolean;
      riskWeight?: number;
      changedBy?: string;
    }
  ): Promise<MetricGroupResponse> {
    const response = await api.put<MetricGroupResponse>(`/agentops/metric-catalog/groups/${groupId}`, payload);
    return response.data;
  },

  async updateMetricGroupStatus(
    groupId: string,
    payload: { active: boolean; changedBy?: string }
  ): Promise<MetricGroupResponse> {
    const response = await api.patch<MetricGroupResponse>(`/agentops/metric-catalog/groups/${groupId}/status`, payload);
    return response.data;
  },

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
    createdBy?: string;
  }): Promise<EvaluationModelSummaryResponse> {
    const response = await api.post<EvaluationModelSummaryResponse>('/agentops/evaluation-models', payload);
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

  async getEvaluationModelHistory(modelVersionId: string): Promise<EvaluationModelHistoryResponse> {
    const response = await api.get<EvaluationModelHistoryResponse>(
      `/agentops/evaluation-models/versions/${modelVersionId}/history`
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

  async updateEvaluationModelRules(
    modelVersionId: string,
    rules: MetricRuleRequest[]
  ): Promise<EvaluationModelValidationResponse> {
    const response = await api.put<EvaluationModelValidationResponse>(
      `/agentops/evaluation-models/versions/${modelVersionId}/rules`,
      { rules }
    );
    return response.data;
  },

  async validateEvaluationModelVersion(modelVersionId: string): Promise<EvaluationModelValidationResponse> {
    const response = await api.post<EvaluationModelValidationResponse>(
      `/agentops/evaluation-models/versions/${modelVersionId}/validate`
    );
    return response.data;
  },

  async publishEvaluationModelVersion(modelVersionId: string): Promise<EvaluationModelVersionResponse> {
    const response = await api.post<EvaluationModelVersionResponse>(
      `/agentops/evaluation-models/versions/${modelVersionId}/publish`
    );
    return response.data;
  },

  async simulateScore(
    modelVersionId: string,
    payload: {
      projectId?: string | null;
      agentName: string;
      agentLevel?: string;
      metricValues: Record<string, number>;
    }
  ): Promise<ScoringSimulationResponse> {
    const response = await api.post<ScoringSimulationResponse>(
      `/agentops/evaluation-models/versions/${modelVersionId}/simulate`,
      payload
    );
    return response.data;
  },

  async getMetricLibraryTemplates(): Promise<MetricLibraryTemplateResponse[]> {
    const response = await api.get<MetricLibraryTemplateResponse[]>('/agentops/metric-library/templates');
    return response.data;
  },

  async applyMetricLibraryTemplate(
    templateId: string,
    payload: { projectId?: string | null; modelName: string; createdBy?: string; publish: boolean }
  ): Promise<EvaluationModelSummaryResponse> {
    const response = await api.post<EvaluationModelSummaryResponse>(
      `/agentops/metric-library/templates/${templateId}/apply`,
      payload
    );
    return response.data;
  },

  async cloneMetricLibraryTemplate(
    templateId: string,
    payload: { code?: string; name?: string; description?: string; createdBy?: string }
  ): Promise<MetricLibraryTemplateResponse> {
    const response = await api.post<MetricLibraryTemplateResponse>(
      `/agentops/metric-library/templates/${templateId}/clone`,
      payload
    );
    return response.data;
  },

  async compareMetricLibraryTemplates(
    leftTemplateId: string,
    rightTemplateId: string
  ): Promise<MetricLibraryTemplateComparisonResponse> {
    const response = await api.get<MetricLibraryTemplateComparisonResponse>('/agentops/metric-library/templates/compare', {
      params: { leftTemplateId, rightTemplateId },
    });
    return response.data;
  },

  async getAgentEvaluationOverview(query: AgentEvaluationQuery = {}): Promise<AgentEvaluationOverviewResponse> {
    const response = await api.get<AgentEvaluationOverviewResponse>('/agentops/agents/evaluation-overview', {
      params: stripEmpty(query),
    });
    return response.data;
  },

  async getSourceHealth(query: SourceHealthQuery = {}): Promise<SourceHealthResponse> {
    const response = await api.get<SourceHealthResponse>('/agentops/source-health', {
      params: stripEmpty(query),
    });
    return response.data;
  },

  async getRecommendations(query: RecommendationQuery = {}): Promise<RecommendationResponse[]> {
    const response = await api.get<RecommendationResponse[]>('/agentops/recommendations', {
      params: stripEmpty(query),
    });
    return response.data;
  },

  async updateRecommendationStatus(
    recommendationId: string,
    payload: { status: 'open' | 'in_progress' | 'done' | 'dismissed'; assignedTo?: string; comment?: string; updatedBy?: string }
  ): Promise<RecommendationResponse> {
    const response = await api.patch<RecommendationResponse>(`/agentops/recommendations/${recommendationId}/status`, payload);
    return response.data;
  },

  async recalculateSourceHealth(): Promise<number> {
    const response = await api.post<number>('/agentops/source-health/recalculate');
    return response.data;
  },

};
