import { api } from '../../../../api';
import {
  SignalAnomalyDashboardQuery,
  SignalAnomalyDashboardResponse,
  SignalAnomalyRelatedRunDto,
  SignalAnomalySelectedSignalDto,
} from '../types';
import {
  stripEmpty,
  withCanonicalDomainParams,
} from './agentOpsGovernanceApi.shared';

type SignalAnomalyDetailsQuery = Omit<SignalAnomalyDashboardQuery, 'signalCode' | 'severity' | 'status' | 'limit'>;

export const agentOpsGovernanceSignalAnomaliesApi = {
  async getSignalAnomalyDashboard(query: SignalAnomalyDashboardQuery = {}): Promise<SignalAnomalyDashboardResponse> {
    const response = await api.get<SignalAnomalyDashboardResponse>('/agentops/signal-anomalies/dashboard', {
      params: stripEmpty(withCanonicalDomainParams(query)),
    });
    return response.data;
  },

  async getSignalAnomalyDetails(
    signalCode: string,
    query: SignalAnomalyDetailsQuery = {}
  ): Promise<SignalAnomalySelectedSignalDto> {
    const response = await api.get<SignalAnomalySelectedSignalDto>(`/agentops/signal-anomalies/${signalCode}`, {
      params: stripEmpty(withCanonicalDomainParams(query)),
    });
    return response.data;
  },

  async getSignalAnomalyRuns(
    signalCode: string,
    query: SignalAnomalyDetailsQuery = {}
  ): Promise<SignalAnomalyRelatedRunDto[]> {
    const response = await api.get<SignalAnomalyRelatedRunDto[]>(`/agentops/signal-anomalies/${signalCode}/runs`, {
      params: stripEmpty(query),
    });
    return response.data;
  },
};
