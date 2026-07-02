import { api } from '../../../../api';
import {
  RawSignalDetailResponse,
  RawSignalFiltersResponse,
  RawSignalHistoryEventDto,
  RawSignalRelatedRunDto,
  RawSignalRegistryQuery,
  RawSignalRegistryResponse,
  SignalMetricLinksUpdatePayload,
  SignalUpsertPayload,
} from '../types';
import {
  stripEmpty,
  withCanonicalDomainParams,
  withCanonicalDomainPayload,
} from './agentOpsGovernanceApi.shared';

export const agentOpsGovernanceRawSignalRegistryApi = {
  async getRawSignals(query: RawSignalRegistryQuery = {}): Promise<RawSignalRegistryResponse> {
    const response = await api.get<RawSignalRegistryResponse>('/agentops/signals', {
      params: stripEmpty(withCanonicalDomainParams(query)),
    });
    return response.data;
  },

  async getRawSignalDetail(signalId: string): Promise<RawSignalDetailResponse> {
    const response = await api.get<RawSignalDetailResponse>(`/agentops/signals/${signalId}`);
    return response.data;
  },

  async getRawSignalFilters(): Promise<RawSignalFiltersResponse> {
    const response = await api.get<RawSignalFiltersResponse>('/agentops/signals/filters');
    return response.data;
  },

  async createSignal(payload: SignalUpsertPayload): Promise<RawSignalDetailResponse> {
    const response = await api.post<RawSignalDetailResponse>('/agentops/signals', withCanonicalDomainPayload(payload));
    return response.data;
  },

  async updateSignal(signalId: string, payload: SignalUpsertPayload): Promise<RawSignalDetailResponse> {
    const response = await api.put<RawSignalDetailResponse>(`/agentops/signals/${signalId}`, withCanonicalDomainPayload(payload));
    return response.data;
  },

  async updateSignalStatus(signalId: string, payload: { status: string; changedBy?: string }): Promise<RawSignalDetailResponse> {
    const response = await api.patch<RawSignalDetailResponse>(`/agentops/signals/${signalId}/status`, payload);
    return response.data;
  },

  async updateSignalMetricLinks(signalId: string, payload: SignalMetricLinksUpdatePayload): Promise<RawSignalDetailResponse> {
    const response = await api.put<RawSignalDetailResponse>(`/agentops/signals/${signalId}/metric-links`, payload);
    return response.data;
  },

  async getSignalRuns(signalId: string, limit = 50): Promise<RawSignalRelatedRunDto[]> {
    const response = await api.get<RawSignalRelatedRunDto[]>(`/agentops/signals/${signalId}/runs`, {
      params: { limit },
    });
    return response.data;
  },

  async getSignalHistory(signalId: string, limit = 50): Promise<RawSignalHistoryEventDto[]> {
    const response = await api.get<RawSignalHistoryEventDto[]>(`/agentops/signals/${signalId}/history`, {
      params: { limit },
    });
    return response.data;
  },
};
