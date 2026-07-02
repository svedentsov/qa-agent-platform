import { api } from '../../../../api';
import {
  EvidenceLinkBulkReviewPayload,
  EvidenceLinkReviewPayload,
  EvidenceTraceQuery,
  EvidenceTraceRelatedObject,
  EvidenceTraceResponse,
} from '../types';
import { stripEmpty } from './agentOpsGovernanceApi.shared';

export const agentOpsGovernanceEvidenceTraceApi = {
  async getEvidenceTrace(runId: string, query: EvidenceTraceQuery = {}): Promise<EvidenceTraceResponse> {
    const response = await api.get<EvidenceTraceResponse>(`/agentops/runs/${runId}/evidence-trace`, {
      params: stripEmpty(query),
    });
    return response.data;
  },

  async updateEvidenceLinkReview(
    runId: string,
    linkId: string,
    payload: EvidenceLinkReviewPayload
  ): Promise<EvidenceTraceRelatedObject> {
    const response = await api.patch<EvidenceTraceRelatedObject>(`/agentops/runs/${runId}/evidence-links/${linkId}`, payload);
    return response.data;
  },

  async bulkUpdateEvidenceLinkReview(
    runId: string,
    payload: EvidenceLinkBulkReviewPayload
  ): Promise<EvidenceTraceRelatedObject[]> {
    const response = await api.patch<EvidenceTraceRelatedObject[]>(`/agentops/runs/${runId}/evidence-links`, payload);
    return response.data;
  },
};
