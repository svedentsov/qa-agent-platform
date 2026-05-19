import { api } from '../../../../api';
import {
  AbExperimentCreateRequest,
  AbExperimentDetailsResponse,
  AbExperimentListResponse,
  AbExperimentPromoteRequest,
  AbExperimentRunRequest,
  AbRunProgressResponse,
} from '../types';

const stripEmpty = (params: object): Record<string, unknown> =>
  Object.fromEntries(
    Object.entries(params)
      .map(([key, value]) => [key, typeof value === 'string' ? value.trim() : value])
      .filter(([, value]) => value !== undefined && value !== null && value !== '')
  );

export const abExperimentsApi = {
  async list(query: { projectId?: string; status?: string; limit?: number } = {}): Promise<AbExperimentListResponse> {
    const response = await api.get<AbExperimentListResponse>('/agentops/ab-experiments', {
      params: stripEmpty(query),
    });
    return response.data;
  },

  async details(experimentId: string): Promise<AbExperimentDetailsResponse> {
    const response = await api.get<AbExperimentDetailsResponse>(`/agentops/ab-experiments/${experimentId}`);
    return response.data;
  },

  async create(payload: AbExperimentCreateRequest): Promise<AbExperimentDetailsResponse> {
    const response = await api.post<AbExperimentDetailsResponse>('/agentops/ab-experiments', stripEmpty(payload));
    return response.data;
  },

  async launchRun(experimentId: string, payload: AbExperimentRunRequest = {}): Promise<AbRunProgressResponse> {
    const response = await api.post<AbRunProgressResponse>(`/agentops/ab-experiments/${experimentId}/runs`, payload);
    return response.data;
  },

  async recalculate(experimentId: string, payload: AbExperimentRunRequest = {}): Promise<AbRunProgressResponse> {
    const response = await api.post<AbRunProgressResponse>(`/agentops/ab-experiments/${experimentId}/recalculate`, payload);
    return response.data;
  },

  async progress(experimentId: string): Promise<AbRunProgressResponse> {
    const response = await api.get<AbRunProgressResponse>(`/agentops/ab-experiments/${experimentId}/progress`);
    return response.data;
  },

  async promoteVariant(experimentId: string, payload: AbExperimentPromoteRequest = {}): Promise<AbExperimentDetailsResponse> {
    const response = await api.post<AbExperimentDetailsResponse>(
      `/agentops/ab-experiments/${experimentId}/promote-variant`,
      payload
    );
    return response.data;
  },

  async cancelRun(experimentId: string): Promise<AbRunProgressResponse> {
    const response = await api.post<AbRunProgressResponse>(`/agentops/ab-experiments/${experimentId}/cancel`);
    return response.data;
  },
};
