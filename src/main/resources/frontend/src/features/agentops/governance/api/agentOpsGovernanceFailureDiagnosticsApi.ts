import { api } from '../../../../api';
import {
  FailureDiagnosticsQuery,
  FailureDiagnosticsResponse,
  FailureDiagnosticsRetryRequest,
  FailureDiagnosticsRetryResponse,
} from '../types';
import { stripEmpty } from './agentOpsGovernanceApi.shared';

export const agentOpsGovernanceFailureDiagnosticsApi = {
  async getFailureDiagnostics(runId: string, query: FailureDiagnosticsQuery = {}): Promise<FailureDiagnosticsResponse> {
    const response = await api.get<FailureDiagnosticsResponse>(`/agentops/runs/${runId}/failure-diagnostics`, {
      params: stripEmpty(query),
    });
    return response.data;
  },

  async retryFailureDiagnosticsRun(
    runId: string,
    payload: FailureDiagnosticsRetryRequest
  ): Promise<FailureDiagnosticsRetryResponse> {
    const response = await api.post<FailureDiagnosticsRetryResponse>(`/agentops/runs/${runId}/retry`, payload);
    return response.data;
  },
};
