import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  createScenarioCoverageRecommendation,
  deleteScenarioCoverageMatrixView,
  getScenarioCoverageMatrix,
  getScenarioCoverageMatrixSavedViews,
  saveScenarioCoverageMatrixView,
} from '../api/scenarioCoverageMatrixApi';
import {
  ScenarioCoverageMatrixQuery,
  ScenarioCoverageRecommendationRequest,
  ScenarioCoverageSavedViewRequest,
} from '../types';

export const useScenarioCoverageMatrix = (query: ScenarioCoverageMatrixQuery) =>
  useQuery({
    queryKey: ['agentops', 'scenario-coverage-matrix', query],
    queryFn: () => getScenarioCoverageMatrix(query),
  });

export const useScenarioCoverageMatrixSavedViews = () =>
  useQuery({
    queryKey: ['agentops', 'scenario-coverage-matrix', 'saved-views'],
    queryFn: getScenarioCoverageMatrixSavedViews,
  });

export const useSaveScenarioCoverageMatrixView = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (payload: ScenarioCoverageSavedViewRequest) => saveScenarioCoverageMatrixView(payload),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ['agentops', 'scenario-coverage-matrix', 'saved-views'] }),
  });
};

export const useDeleteScenarioCoverageMatrixView = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (viewId: string) => deleteScenarioCoverageMatrixView(viewId),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ['agentops', 'scenario-coverage-matrix', 'saved-views'] }),
  });
};

export const useCreateScenarioCoverageRecommendation = () =>
  useMutation({
    mutationFn: (payload: ScenarioCoverageRecommendationRequest) => createScenarioCoverageRecommendation(payload),
  });
