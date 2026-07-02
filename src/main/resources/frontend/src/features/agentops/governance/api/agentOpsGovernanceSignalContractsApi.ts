import { api } from '../../../../api';
import {
  SignalContractCompareResponse,
  SignalContractDetailResponse,
  SignalContractQuery,
  SignalContractResponse,
  SignalContractValidationPayload,
  SignalContractValidationRunDto,
} from '../types';
import { stripEmpty } from './agentOpsGovernanceApi.shared';

export const agentOpsGovernanceSignalContractsApi = {
  async getSignalContracts(query: SignalContractQuery = {}): Promise<SignalContractResponse> {
    const response = await api.get<SignalContractResponse>('/agentops/signal-contracts', {
      params: stripEmpty(query),
    });
    return response.data;
  },

  async getSignalContractDetail(contractId: string): Promise<SignalContractDetailResponse> {
    const response = await api.get<SignalContractDetailResponse>(`/agentops/signal-contracts/${contractId}`);
    return response.data;
  },

  async compareSignalContractVersions(
    contractId: string,
    fromVersionId?: string | null,
    toVersionId?: string | null
  ): Promise<SignalContractCompareResponse> {
    const response = await api.get<SignalContractCompareResponse>(`/agentops/signal-contracts/${contractId}/versions/compare`, {
      params: stripEmpty({ fromVersionId, toVersionId }),
    });
    return response.data;
  },

  async validateSignalContractPayload(
    versionId: string,
    payload: SignalContractValidationPayload = {}
  ): Promise<SignalContractValidationRunDto> {
    const response = await api.post<SignalContractValidationRunDto>(`/agentops/signal-contracts/versions/${versionId}/validate`, payload);
    return response.data;
  },
};
