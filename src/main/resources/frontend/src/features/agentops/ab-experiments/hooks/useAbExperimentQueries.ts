import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { abExperimentsApi } from '../api/abExperimentsApi';
import { AbExperimentCreateRequest, AbExperimentPromoteRequest, AbExperimentRunRequest } from '../types';

export const useAbExperiments = (query: { projectId?: string; status?: string; limit?: number } = {}) =>
  useQuery({
    queryKey: ['agentops', 'ab-experiments', 'list', query],
    queryFn: () => abExperimentsApi.list(query),
  });

export const useAbExperimentDetails = (experimentId?: string, running = false) =>
  useQuery({
    queryKey: ['agentops', 'ab-experiments', 'details', experimentId],
    queryFn: () => abExperimentsApi.details(experimentId as string),
    enabled: Boolean(experimentId),
    refetchInterval: running ? 3_000 : false,
  });

export const useCreateAbExperiment = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (payload: AbExperimentCreateRequest) => abExperimentsApi.create(payload),
    onSuccess: (result) => {
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'ab-experiments', 'list'] });
      void queryClient.setQueryData(['agentops', 'ab-experiments', 'details', result.header.id], result);
    },
  });
};

export const useLaunchAbRun = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ experimentId, payload }: { experimentId: string; payload?: AbExperimentRunRequest }) =>
      abExperimentsApi.launchRun(experimentId, payload),
    onSuccess: (_result, variables) => {
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'ab-experiments', 'details', variables.experimentId] });
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'ab-experiments', 'list'] });
    },
  });
};

export const usePromoteAbVariant = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ experimentId, payload }: { experimentId: string; payload?: AbExperimentPromoteRequest }) =>
      abExperimentsApi.promoteVariant(experimentId, payload),
    onSuccess: (_result, variables) => {
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'ab-experiments', 'details', variables.experimentId] });
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'ab-experiments', 'list'] });
    },
  });
};

export const useCancelAbRun = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (experimentId: string) => abExperimentsApi.cancelRun(experimentId),
    onSuccess: (_result, experimentId) => {
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'ab-experiments', 'details', experimentId] });
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'ab-experiments', 'list'] });
    },
  });
};
