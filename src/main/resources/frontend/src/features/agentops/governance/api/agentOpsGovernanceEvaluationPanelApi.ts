import { api } from '../../../../api';
import {
  AgentEvaluationPanelQuery,
  AgentEvaluationPanelResponse,
} from '../types';
import { stripEmpty } from './agentOpsGovernanceApi.shared';

export const agentOpsGovernanceEvaluationPanelApi = {
  async getAgentEvaluationPanel(runId: string, query: AgentEvaluationPanelQuery = {}): Promise<AgentEvaluationPanelResponse> {
    const response = await api.get<AgentEvaluationPanelResponse>(`/agentops/runs/${runId}/evaluation-panel`, {
      params: stripEmpty(query),
    });
    return response.data;
  },
};
