import { api } from '../../../../api';
import {
  CitationAuditQuery,
  CitationAuditResponse,
  EvidenceLinkReviewPayload,
  EvidenceTraceRelatedObject,
} from '../types';
import { stripEmpty } from './agentOpsGovernanceApi.shared';

export const agentOpsGovernanceCitationAuditApi = {
  async getCitationAudit(query: CitationAuditQuery = {}): Promise<CitationAuditResponse> {
    const response = await api.get<CitationAuditResponse>('/agentops/citation-audit', {
      params: stripEmpty(query),
    });
    return response.data;
  },

  async reviewCitationClaim(
    linkId: string,
    payload: EvidenceLinkReviewPayload
  ): Promise<EvidenceTraceRelatedObject> {
    const response = await api.patch<EvidenceTraceRelatedObject>(`/agentops/citation-audit/claims/${linkId}/review`, payload);
    return response.data;
  },
};
