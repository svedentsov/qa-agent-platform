import { api } from '../../../../api';
import {
  RunInspectorQuery,
  RunInspectorResponse,
  RunLineageQuery,
  RunLineageResponse,
} from '../types';
import { stripEmpty } from './agentOpsGovernanceApi.shared';

export const agentOpsGovernanceRunLineageInspectorApi = {
  async getRunLineage(runId: string, query: RunLineageQuery = {}): Promise<RunLineageResponse> {
    const response = await api.get<RunLineageResponse>(`/agentops/runs/${runId}/lineage`, {
      params: stripEmpty(query),
    });
    return response.data;
  },

  async getRunInspector(runId: string, query: RunInspectorQuery = {}): Promise<RunInspectorResponse> {
    const response = await api.get<RunInspectorResponse>(`/agentops/runs/${runId}/inspector`, {
      params: stripEmpty(query),
    });
    return response.data;
  },
};
