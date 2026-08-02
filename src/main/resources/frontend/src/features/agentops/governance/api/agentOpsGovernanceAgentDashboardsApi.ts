import { api } from '../../../../api';
import {
  AgentEvaluationOverviewResponse,
  AgentEvaluationQuery,
  AgentMetricsDashboardQuery,
  AgentMetricsDashboardResponse,
  AgentMetricsEvaluationRunRequest,
  AgentMetricsEvaluationRunResponse,
  MetricsHubQuery,
  MetricsHubResponse,
  TrendsDriftDashboardQuery,
  TrendsDriftDashboardResponse,
} from '../types';
import {
  stripEmpty,
  withCanonicalDomainParams,
} from './agentOpsGovernanceApi.shared';

export const agentOpsGovernanceAgentDashboardsApi = {
  async getMetricsHub(query: MetricsHubQuery = {}): Promise<MetricsHubResponse> {
    const response = await api.get<MetricsHubResponse>('/agentops/metrics-hub', {
      params: stripEmpty(withCanonicalDomainParams(query)),
    });
    return response.data;
  },

  async getPushQualityMetricsHub(projectId: string, runId: string): Promise<MetricsHubResponse> {
    const response = await api.get<MetricsHubResponse>(
      `/projects/${encodeURIComponent(projectId)}/push-evaluations/${encodeURIComponent(runId)}/agentops-scorecard`
    );
    return response.data;
  },

  async getAgentEvaluationOverview(query: AgentEvaluationQuery = {}): Promise<AgentEvaluationOverviewResponse> {
    const response = await api.get<AgentEvaluationOverviewResponse>('/agentops/agents/evaluation-overview', {
      params: stripEmpty(query),
    });
    return response.data;
  },

  async getAgentMetricsDashboard(query: AgentMetricsDashboardQuery = {}): Promise<AgentMetricsDashboardResponse> {
    const response = await api.get<AgentMetricsDashboardResponse>('/agentops/agents/metrics-dashboard', {
      params: stripEmpty(query),
    });
    return response.data;
  },

  async getTrendsDriftDashboard(query: TrendsDriftDashboardQuery = {}): Promise<TrendsDriftDashboardResponse> {
    const response = await api.get<TrendsDriftDashboardResponse>('/agentops/agents/trends-drift-dashboard', {
      params: stripEmpty(query),
    });
    return response.data;
  },

  async startAgentMetricsEvaluationRuns(payload: AgentMetricsEvaluationRunRequest): Promise<AgentMetricsEvaluationRunResponse> {
    const response = await api.post<AgentMetricsEvaluationRunResponse>(
      '/agentops/agents/metrics-dashboard/evaluation-runs',
      stripEmpty(payload)
    );
    return response.data;
  },
};
