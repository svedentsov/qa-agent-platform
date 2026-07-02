import { api } from '../../../../api';
import {
  SignalCoverageMatrixQuery,
  SignalCoverageMatrixResponse,
  SignalDomainUsageMatrixQuery,
  SignalDomainUsageMatrixResponse,
  SignalDomainUsageUpdateRequest,
  SourceHealthQuery,
  SourceHealthResponse,
} from '../types';
import {
  stripEmpty,
  withCanonicalDomainParams,
  withCanonicalDomainPayload,
} from './agentOpsGovernanceApi.shared';

export const agentOpsGovernanceSourceSignalsApi = {
  async getSourceHealth(query: SourceHealthQuery = {}): Promise<SourceHealthResponse> {
    const response = await api.get<SourceHealthResponse>('/agentops/source-health', {
      params: stripEmpty(withCanonicalDomainParams(query)),
    });
    return response.data;
  },

  async getSignalCoverageMatrix(query: SignalCoverageMatrixQuery = {}): Promise<SignalCoverageMatrixResponse> {
    const response = await api.get<SignalCoverageMatrixResponse>('/agentops/signal-coverage-matrix', {
      params: stripEmpty(withCanonicalDomainParams(query)),
    });
    return response.data;
  },

  async getSignalDomainUsageMatrix(query: SignalDomainUsageMatrixQuery = {}): Promise<SignalDomainUsageMatrixResponse> {
    const response = await api.get<SignalDomainUsageMatrixResponse>('/agentops/signal-domain-usage-matrix', {
      params: stripEmpty(withCanonicalDomainParams(query)),
    });
    return response.data;
  },

  async updateSignalDomainUsageCell(payload: SignalDomainUsageUpdateRequest): Promise<SignalDomainUsageMatrixResponse['rows'][number]['cells'][number]> {
    const response = await api.put<SignalDomainUsageMatrixResponse['rows'][number]['cells'][number]>(
      '/agentops/signal-domain-usage-matrix/cells',
      withCanonicalDomainPayload(payload)
    );
    return response.data;
  },

  async recalculateSourceHealth(): Promise<number> {
    const response = await api.post<number>('/agentops/source-health/recalculate');
    return response.data;
  },
};
