import { api } from '../../../../api';
import {
  NormalizationWorkbenchQuery,
  NormalizationWorkbenchResponse,
  NormalizationWorkbenchSaveRequest,
  NormalizationWorkbenchSimulationRequest,
  NormalizationWorkbenchSimulationResponse,
} from '../types';
import { stripEmpty } from './agentOpsGovernanceApi.shared';

export const agentOpsGovernanceNormalizationApi = {
  async getNormalizationWorkbench(query: NormalizationWorkbenchQuery = {}): Promise<NormalizationWorkbenchResponse> {
    const response = await api.get<NormalizationWorkbenchResponse>('/agentops/normalization/workbench', {
      params: stripEmpty(query),
    });
    return response.data;
  },

  async simulateNormalizationWorkbench(
    payload: NormalizationWorkbenchSimulationRequest
  ): Promise<NormalizationWorkbenchSimulationResponse> {
    const response = await api.post<NormalizationWorkbenchSimulationResponse>(
      '/agentops/normalization/workbench/simulate',
      payload
    );
    return response.data;
  },

  async saveNormalizationWorkbench(
    payload: NormalizationWorkbenchSaveRequest
  ): Promise<NormalizationWorkbenchResponse> {
    const response = await api.put<NormalizationWorkbenchResponse>(
      '/agentops/normalization/workbench',
      { ...payload, updatedBy: payload.updatedBy?.trim() || undefined }
    );
    return response.data;
  },
};
