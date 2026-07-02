import { api } from '../../../../api';
import {
  MetricRelationsQuery,
  MetricRelationsResponse,
} from '../types';
import {
  stripEmpty,
  withCanonicalDomainParams,
} from './agentOpsGovernanceApi.shared';

export const agentOpsGovernanceMetricRelationsApi = {
  async getMetricRelations(query: MetricRelationsQuery = {}): Promise<MetricRelationsResponse> {
    const response = await api.get<MetricRelationsResponse>('/agentops/metric-relations', {
      params: stripEmpty(withCanonicalDomainParams(query)),
    });
    return response.data;
  },
};
