import { api } from '../../../../api';
import {
  SecurityComplianceDashboardQuery,
  SecurityComplianceDashboardResponse,
} from '../types';
import {
  stripEmpty,
  withCanonicalDomainParams,
} from './agentOpsGovernanceApi.shared';

export const agentOpsGovernanceSecurityComplianceApi = {
  async getSecurityComplianceDashboard(
    query: SecurityComplianceDashboardQuery = {}
  ): Promise<SecurityComplianceDashboardResponse> {
    const response = await api.get<SecurityComplianceDashboardResponse>('/agentops/compliance/dashboard', {
      params: stripEmpty(withCanonicalDomainParams(query)),
    });
    return response.data;
  },
};
