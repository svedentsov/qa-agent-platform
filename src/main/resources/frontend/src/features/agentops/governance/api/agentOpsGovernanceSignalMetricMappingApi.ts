import { api } from '../../../../api';
import {
  SignalMetricMappingExplainPayload,
  SignalMetricMappingQuery,
  SignalMetricMappingResponse,
  SignalMetricMappingSelectedChainDto,
} from '../types';
import { stripEmpty } from './agentOpsGovernanceApi.shared';

export const agentOpsGovernanceSignalMetricMappingApi = {
  async getSignalMetricMappings(query: SignalMetricMappingQuery = {}): Promise<SignalMetricMappingResponse> {
    const response = await api.get<SignalMetricMappingResponse>('/agentops/signal-metric-mappings', {
      params: stripEmpty(query),
    });
    return response.data;
  },

  async getSignalMetricMappingFilters(
    modelVersionId?: string
  ): Promise<SignalMetricMappingResponse['filters']> {
    const response = await api.get<SignalMetricMappingResponse['filters']>('/agentops/signal-metric-mappings/filters', {
      params: stripEmpty({ modelVersionId }),
    });
    return response.data;
  },

  async getSignalMetricMappingDetail(
    mappingId: string,
    query: Omit<SignalMetricMappingQuery, 'selectedMappingId' | 'query' | 'metricGroup' | 'domain' | 'status' | 'includeInactive' | 'offset' | 'limit' | 'sort'> = {}
  ): Promise<SignalMetricMappingSelectedChainDto> {
    const response = await api.get<SignalMetricMappingSelectedChainDto>(`/agentops/signal-metric-mappings/${mappingId}`, {
      params: stripEmpty(query),
    });
    return response.data;
  },

  async explainSignalMetricMapping(
    mappingId: string,
    payload: SignalMetricMappingExplainPayload
  ): Promise<SignalMetricMappingSelectedChainDto> {
    const response = await api.post<SignalMetricMappingSelectedChainDto>(
      `/agentops/signal-metric-mappings/${mappingId}/explain`,
      payload
    );
    return response.data;
  },
};
