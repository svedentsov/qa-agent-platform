import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { scenarioBuilderApi } from '../api/scenarioBuilderApi';
import { ScenarioBuilderDraftRequest } from '../types';

export const useScenarioBuilderWorkspace = () =>
  useQuery({
    queryKey: ['agentops', 'scenario-builder', 'workspace'],
    queryFn: () => scenarioBuilderApi.getWorkspace(),
  });

export const useScenarioBuilderDraft = (draftId?: string | null) =>
  useQuery({
    queryKey: ['agentops', 'scenario-builder', 'draft', draftId],
    queryFn: () => scenarioBuilderApi.getDraft(draftId as string),
    enabled: Boolean(draftId),
  });

export const useCreateScenarioDraft = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (payload: ScenarioBuilderDraftRequest) => scenarioBuilderApi.createDraft(payload),
    onSuccess: (draft) => {
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'scenario-builder', 'draft', draft.draftId] });
    },
  });
};

export const useUpdateScenarioDraft = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ draftId, payload }: { draftId: string; payload: ScenarioBuilderDraftRequest }) =>
      scenarioBuilderApi.updateDraft(draftId, payload),
    onSuccess: (draft) => {
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'scenario-builder', 'draft', draft.draftId] });
    },
  });
};

export const useScenarioPreview = () =>
  useMutation({
    mutationFn: (payload: ScenarioBuilderDraftRequest) => scenarioBuilderApi.preview(payload),
  });

export const useScenarioEstimate = () =>
  useMutation({
    mutationFn: (payload: ScenarioBuilderDraftRequest) => scenarioBuilderApi.estimate(payload),
  });

export const useLaunchScenario = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (payload: ScenarioBuilderDraftRequest) => scenarioBuilderApi.launch(payload),
    onSuccess: (response) => {
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'scenario-builder', 'draft', response.draftId] });
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'scenario-builder', 'run-steps', response.runId] });
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'support-quality'] });
    },
  });
};

export const useScenarioRunSteps = (runId?: string | null) =>
  useQuery({
    queryKey: ['agentops', 'scenario-builder', 'run-steps', runId],
    queryFn: () => scenarioBuilderApi.getRunSteps(runId as string),
    enabled: Boolean(runId),
    refetchInterval: (query) => {
      const steps = query.state.data;
      if (!steps || steps.length === 0) {
        return 3000;
      }
      return steps.some((step) => step.status === 'RUNNING' || step.status === 'PENDING') ? 3000 : false;
    },
  });
