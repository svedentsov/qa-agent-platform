import { api } from '../../../../api';
import {
  EvaluationProfileComparisonQuery,
  EvaluationProfileComparisonResponse,
} from '../types';

export const agentOpsGovernanceProfileComparisonApi = {
  async compareEvaluationProfiles(
    query: EvaluationProfileComparisonQuery
  ): Promise<EvaluationProfileComparisonResponse> {
    const params = new URLSearchParams();
    query.modelVersionIds.forEach((modelVersionId) => {
      if (modelVersionId) {
        params.append('modelVersionIds', modelVersionId);
      }
    });
    if (query.projectId) {
      params.set('projectId', query.projectId);
    }
    if (query.baselineModelVersionId) {
      params.set('baselineModelVersionId', query.baselineModelVersionId);
    }
    if (query.runId) {
      params.set('runId', query.runId);
    }
    if (query.environment) {
      params.set('environment', query.environment);
    }
    if (query.differencesOnly !== undefined) {
      params.set('differencesOnly', String(query.differencesOnly));
    }
    if (query.includeInactive !== undefined) {
      params.set('includeInactive', String(query.includeInactive));
    }
    const response = await api.get<EvaluationProfileComparisonResponse>(
      `/agentops/evaluation-profiles/compare?${params.toString()}`
    );
    return response.data;
  },
};
