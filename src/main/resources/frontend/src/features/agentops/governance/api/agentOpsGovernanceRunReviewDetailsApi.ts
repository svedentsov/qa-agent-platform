import { api } from '../../../../api';
import {
  RunReviewDetailsQuery,
  RunReviewDetailsResponse,
} from '../types';
import { stripEmpty } from './agentOpsGovernanceApi.shared';

export const agentOpsGovernanceRunReviewDetailsApi = {
  async getRunReviewDetails(runId: string, query: RunReviewDetailsQuery = {}): Promise<RunReviewDetailsResponse> {
    const response = await api.get<RunReviewDetailsResponse>(`/agentops/runs/${runId}/review-details`, {
      params: stripEmpty(query),
    });
    return response.data;
  },
};
