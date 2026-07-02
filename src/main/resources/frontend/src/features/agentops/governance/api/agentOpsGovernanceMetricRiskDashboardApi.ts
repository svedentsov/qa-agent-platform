import { api } from '../../../../api';
import {
  MetricRiskDashboardQuery,
  MetricRiskDashboardResponse,
  MetricRiskDashboardRunsQuery,
} from '../types';
import {
  stripEmpty,
  withCanonicalDomainParams,
} from './agentOpsGovernanceApi.shared';

export const agentOpsGovernanceMetricRiskDashboardApi = {
  async getMetricRiskDashboard(metricCode: string, query: MetricRiskDashboardQuery = {}): Promise<MetricRiskDashboardResponse> {
    const response = await api.get<MetricRiskDashboardResponse>(`/agentops/metrics/${metricCode}/risk-dashboard`, {
      params: stripEmpty(withCanonicalDomainParams(query)),
    });
    return response.data;
  },

  async getMetricRiskDashboardRuns(
    metricCode: string,
    query: MetricRiskDashboardRunsQuery = {}
  ): Promise<MetricRiskDashboardResponse['latestRuns']> {
    const response = await api.get<MetricRiskDashboardResponse['latestRuns']>(
      `/agentops/metrics/${metricCode}/risk-dashboard/runs`,
      { params: stripEmpty(query) }
    );
    return response.data;
  },
};
