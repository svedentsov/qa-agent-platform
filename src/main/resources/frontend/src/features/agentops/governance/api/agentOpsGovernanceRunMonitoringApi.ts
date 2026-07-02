import { api } from '../../../../api';
import {
  RunMonitoringActionRequest,
  RunMonitoringActionResponse,
  RunMonitoringDecisionRequest,
  RunMonitoringDecisionResponse,
  RunMonitoringQuery,
  RunMonitoringRecentRunsQuery,
  RunMonitoringRecentRunsResponse,
  RunMonitoringResponse,
  RunToScenarioDraftRequest,
  RunToScenarioDraftResponse,
} from '../types';
import { stripEmpty } from './agentOpsGovernanceApi.shared';

export const agentOpsGovernanceRunMonitoringApi = {
  async getRunMonitoring(runId: string, query: RunMonitoringQuery = {}): Promise<RunMonitoringResponse> {
    const response = await api.get<RunMonitoringResponse>(`/agentops/runs/${runId}/monitoring`, {
      params: stripEmpty(query),
    });
    return response.data;
  },

  async getRecentRunMonitoringRuns(query: RunMonitoringRecentRunsQuery = {}): Promise<RunMonitoringRecentRunsResponse> {
    const response = await api.get<RunMonitoringRecentRunsResponse>('/agentops/runs/monitoring/recent', {
      params: stripEmpty(query),
    });
    return response.data;
  },

  async submitRunMonitoringDecision(
    runId: string,
    payload: RunMonitoringDecisionRequest
  ): Promise<RunMonitoringDecisionResponse> {
    const response = await api.post<RunMonitoringDecisionResponse>(`/agentops/runs/${runId}/monitoring/decision`, payload);
    return response.data;
  },

  async submitRunMonitoringAction(
    runId: string,
    payload: RunMonitoringActionRequest
  ): Promise<RunMonitoringActionResponse> {
    const response = await api.post<RunMonitoringActionResponse>(`/agentops/runs/${runId}/monitoring/actions`, payload);
    return response.data;
  },

  async createRunScenarioDraft(
    runId: string,
    payload: RunToScenarioDraftRequest
  ): Promise<RunToScenarioDraftResponse> {
    const response = await api.post<RunToScenarioDraftResponse>(`/agentops/runs/${runId}/scenario-drafts`, payload);
    return response.data;
  },
};
