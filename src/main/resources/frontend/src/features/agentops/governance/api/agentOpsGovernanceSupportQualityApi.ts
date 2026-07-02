import { api } from '../../../../api';
import {
  RagEvaluationDashboardQuery,
  RagEvaluationDashboardResponse,
  SupportQualityPageResponse,
  SupportQualityQuery,
  SupportQualityRunRequest,
  SupportQualityRunStartResponse,
} from '../types';
import {
  stripEmpty,
  withCanonicalDomainParams,
} from './agentOpsGovernanceApi.shared';

export const agentOpsGovernanceSupportQualityApi = {
  async getSupportQuality(query: SupportQualityQuery = {}): Promise<SupportQualityPageResponse> {
    const response = await api.get<SupportQualityPageResponse>('/agentops/support-quality', {
      params: stripEmpty(withCanonicalDomainParams(query)),
    });
    return response.data;
  },

  async getRagEvaluationDashboard(query: RagEvaluationDashboardQuery = {}): Promise<RagEvaluationDashboardResponse> {
    const response = await api.get<RagEvaluationDashboardResponse>('/agentops/rag-evaluation', {
      params: stripEmpty(query),
    });
    return response.data;
  },

  async startSupportQualityRun(payload: SupportQualityRunRequest): Promise<SupportQualityRunStartResponse> {
    const response = await api.post<SupportQualityRunStartResponse>('/agentops/evaluation-runs', payload);
    return response.data;
  },
};
