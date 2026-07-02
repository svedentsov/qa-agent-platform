import { api } from '../../../../api';
import {
  MetricCatalogQuery,
  MetricCatalogResponse,
  MetricDefinitionResponse,
  MetricDetailResponse,
  MetricDetailUpdatePayload,
  MetricGroupResponse,
} from '../types';
import {
  stripEmpty,
  withCanonicalDomainParams,
  withCanonicalDomainPayload,
} from './agentOpsGovernanceApi.shared';

export const agentOpsGovernanceMetricCatalogApi = {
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
      params: stripEmpty(withCanonicalDomainParams(query)),
    });
    return response.data;
  },

  async getMetricDetail(metricId: string): Promise<MetricDetailResponse> {
    const response = await api.get<MetricDetailResponse>(`/agentops/metric-catalog/metrics/${metricId}`);
    return response.data;
  },

  async updateMetricDetail(metricId: string, payload: MetricDetailUpdatePayload): Promise<MetricDetailResponse> {
    const response = await api.put<MetricDetailResponse>(`/agentops/metric-catalog/metrics/${metricId}/detail`, {
      ...payload,
      metric: payload.metric ? withCanonicalDomainPayload(payload.metric) : payload.metric,
      domains: payload.domains?.map((domain) => withCanonicalDomainPayload(domain)),
    });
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
    const response = await api.post<MetricDefinitionResponse>('/agentops/metric-catalog/metrics', withCanonicalDomainPayload(payload));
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
    const response = await api.put<MetricDefinitionResponse>(`/agentops/metric-catalog/metrics/${metricId}`, withCanonicalDomainPayload(payload));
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
};
