import { api } from '../../../../api';
import {
  DomainManagementDomainRequest,
  DomainManagementFormulaSettingsRequest,
  DomainManagementGroupRulesUpdateRequest,
  DomainManagementMatrixQuery,
  DomainManagementMatrixResponse,
  DomainManagementMetricRulesUpdateRequest,
  DomainProfileAgentTypesUpdateRequest,
  DomainProfileCreateRequest,
  DomainProfileEnvironmentOverrideRequest,
  DomainProfilesWorkspaceQuery,
  DomainProfilesWorkspaceResponse,
  EvaluationModelVersionResponse,
  MetricDomainOverviewQuery,
  MetricDomainOverviewResponse,
  ScoringSimulationRequest,
  ScoringSimulationResponse,
} from '../types';
import {
  canonicalDomainCode,
  stripEmpty,
  withCanonicalDomainParams,
  withCanonicalDomainPayload,
} from './agentOpsGovernanceApi.shared';

export const agentOpsGovernanceDomainManagementApi = {
  async getDomainProfilesWorkspace(
    query: DomainProfilesWorkspaceQuery = {}
  ): Promise<DomainProfilesWorkspaceResponse> {
    const response = await api.get<DomainProfilesWorkspaceResponse>('/agentops/domain-profiles/workspace', {
      params: stripEmpty(withCanonicalDomainParams(query)),
    });
    return response.data;
  },

  async getMetricDomainsOverview(
    query: MetricDomainOverviewQuery = {}
  ): Promise<MetricDomainOverviewResponse> {
    const response = await api.get<MetricDomainOverviewResponse>('/agentops/metric-domains', {
      params: stripEmpty(withCanonicalDomainParams(query)),
    });
    return response.data;
  },

  async getDomainManagementMatrix(
    query: DomainManagementMatrixQuery = {}
  ): Promise<DomainManagementMatrixResponse> {
    const response = await api.get<DomainManagementMatrixResponse>('/agentops/domain-management/matrix', {
      params: stripEmpty(withCanonicalDomainParams(query)),
    });
    return response.data;
  },

  async createDomainManagementDomain(
    payload: DomainManagementDomainRequest
  ): Promise<DomainManagementMatrixResponse> {
    const response = await api.post<DomainManagementMatrixResponse>('/agentops/domain-management/domains', {
      ...withCanonicalDomainPayload(payload),
      updatedBy: payload.updatedBy?.trim() || undefined,
    });
    return response.data;
  },

  async updateDomainManagementDomain(
    domainCode: string,
    payload: DomainManagementDomainRequest
  ): Promise<DomainManagementMatrixResponse> {
    const response = await api.put<DomainManagementMatrixResponse>(
      `/agentops/domain-management/domains/${canonicalDomainCode(domainCode)}`,
      { ...withCanonicalDomainPayload(payload), updatedBy: payload.updatedBy?.trim() || undefined }
    );
    return response.data;
  },

  async updateDomainManagementGroupRules(
    profileId: string,
    payload: DomainManagementGroupRulesUpdateRequest
  ): Promise<DomainManagementMatrixResponse> {
    const response = await api.put<DomainManagementMatrixResponse>(
      `/agentops/domain-management/profiles/${profileId}/groups`,
      { ...payload, updatedBy: payload.updatedBy?.trim() || undefined }
    );
    return response.data;
  },

  async updateDomainManagementMetricRules(
    profileId: string,
    payload: DomainManagementMetricRulesUpdateRequest
  ): Promise<DomainManagementMatrixResponse> {
    const response = await api.put<DomainManagementMatrixResponse>(
      `/agentops/domain-management/profiles/${profileId}/metrics`,
      { ...payload, updatedBy: payload.updatedBy?.trim() || undefined }
    );
    return response.data;
  },

  async updateDomainManagementAgentTypes(
    profileId: string,
    payload: DomainProfileAgentTypesUpdateRequest
  ): Promise<DomainManagementMatrixResponse> {
    const response = await api.put<DomainManagementMatrixResponse>(
      `/agentops/domain-management/profiles/${profileId}/agent-types`,
      { ...payload, updatedBy: payload.updatedBy?.trim() || undefined }
    );
    return response.data;
  },

  async upsertDomainManagementEnvironmentOverride(
    modelVersionId: string,
    payload: DomainProfileEnvironmentOverrideRequest
  ): Promise<DomainManagementMatrixResponse> {
    const response = await api.put<DomainManagementMatrixResponse>(
      `/agentops/domain-management/versions/${modelVersionId}/environment-overrides`,
      { ...payload, updatedBy: payload.updatedBy?.trim() || undefined }
    );
    return response.data;
  },

  async updateDomainManagementFormulaSettings(
    modelVersionId: string,
    payload: DomainManagementFormulaSettingsRequest
  ): Promise<EvaluationModelVersionResponse> {
    const response = await api.put<EvaluationModelVersionResponse>(
      `/agentops/domain-management/versions/${modelVersionId}/formula-settings`,
      { ...payload, updatedBy: payload.updatedBy?.trim() || undefined }
    );
    return response.data;
  },

  async createDomainProfile(payload: DomainProfileCreateRequest): Promise<DomainProfilesWorkspaceResponse> {
    const response = await api.post<DomainProfilesWorkspaceResponse>('/agentops/domain-profiles', {
      ...withCanonicalDomainPayload(payload),
      createdBy: payload.createdBy?.trim() || undefined,
    });
    return response.data;
  },

  async updateDomainProfileAgentTypes(
    modelId: string,
    payload: DomainProfileAgentTypesUpdateRequest
  ): Promise<DomainProfilesWorkspaceResponse> {
    const response = await api.put<DomainProfilesWorkspaceResponse>(
      `/agentops/domain-profiles/${modelId}/agent-types`,
      { ...payload, updatedBy: payload.updatedBy?.trim() || undefined }
    );
    return response.data;
  },

  async upsertDomainProfileEnvironmentOverride(
    modelVersionId: string,
    payload: DomainProfileEnvironmentOverrideRequest
  ): Promise<DomainProfilesWorkspaceResponse> {
    const response = await api.put<DomainProfilesWorkspaceResponse>(
      `/agentops/domain-profiles/versions/${modelVersionId}/environment-overrides`,
      { ...payload, updatedBy: payload.updatedBy?.trim() || undefined }
    );
    return response.data;
  },

  async simulateMetricDomain(
    domainCode: string,
    payload: ScoringSimulationRequest
  ): Promise<ScoringSimulationResponse> {
    const response = await api.post<ScoringSimulationResponse>(
      `/agentops/metric-domains/${domainCode}/simulate`,
      payload
    );
    return response.data;
  },
};
