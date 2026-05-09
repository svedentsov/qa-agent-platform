import { api } from '../../../api';
import {
  DraftGenerationCompareRequest,
  DraftGenerationCompareResponse,
  DraftGenerationRunRequest,
  DraftGenerationRunResponse,
} from './types';

const BASE_URL = '/tms/draft-generation-runs';

export async function createDraftGenerationRun(data: DraftGenerationRunRequest): Promise<DraftGenerationRunResponse> {
  const response = await api.post<DraftGenerationRunResponse>(BASE_URL, data);
  return response.data;
}

export async function getDraftGenerationRun(runId: string): Promise<DraftGenerationRunResponse> {
  const response = await api.get<DraftGenerationRunResponse>(`${BASE_URL}/${runId}`);
  return response.data;
}

export async function getDraftGenerationRuns(params: {
  projectId?: string | null;
  agentName?: string;
  limit?: number;
}): Promise<DraftGenerationRunResponse[]> {
  const response = await api.get<DraftGenerationRunResponse[]>(BASE_URL, {
    params: {
      projectId: params.projectId || undefined,
      agentName: params.agentName,
      limit: params.limit,
    },
  });
  return response.data;
}

export async function retryDraftGenerationRun(runId: string): Promise<DraftGenerationRunResponse> {
  const response = await api.post<DraftGenerationRunResponse>(`${BASE_URL}/${runId}/retry`);
  return response.data;
}

export async function compareDraftGenerationRuns(
  data: DraftGenerationCompareRequest
): Promise<DraftGenerationCompareResponse> {
  const response = await api.post<DraftGenerationCompareResponse>(`${BASE_URL}/compare`, data);
  return response.data;
}
