import { api } from '../../../../api';
import {
  ScenarioCoverageMatrixQuery,
  ScenarioCoverageMatrixResponse,
  ScenarioCoverageRecommendationRequest,
  ScenarioCoverageSavedViewDto,
  ScenarioCoverageSavedViewRequest,
} from '../types';

const stripEmpty = (value: Record<string, unknown>) =>
  Object.fromEntries(
    Object.entries(value).filter(([, item]) => item !== undefined && item !== null && item !== '')
  );

export async function getScenarioCoverageMatrix(
  query: ScenarioCoverageMatrixQuery = {}
): Promise<ScenarioCoverageMatrixResponse> {
  const response = await api.get<ScenarioCoverageMatrixResponse>('/agentops/scenario-coverage-matrix', {
    params: stripEmpty(query),
  });
  return response.data;
}

export async function getScenarioCoverageMatrixSavedViews(): Promise<ScenarioCoverageSavedViewDto[]> {
  const response = await api.get<ScenarioCoverageSavedViewDto[]>('/agentops/scenario-coverage-matrix/saved-views');
  return response.data;
}

export async function saveScenarioCoverageMatrixView(
  payload: ScenarioCoverageSavedViewRequest
): Promise<ScenarioCoverageSavedViewDto> {
  const response = await api.post<ScenarioCoverageSavedViewDto>('/agentops/scenario-coverage-matrix/saved-views', payload);
  return response.data;
}

export async function deleteScenarioCoverageMatrixView(viewId: string): Promise<void> {
  await api.delete<void>(`/agentops/scenario-coverage-matrix/saved-views/${viewId}`);
}

export async function createScenarioCoverageRecommendation(
  payload: ScenarioCoverageRecommendationRequest
): Promise<unknown> {
  const response = await api.post<unknown>('/agentops/recommendations', payload);
  return response.data;
}
