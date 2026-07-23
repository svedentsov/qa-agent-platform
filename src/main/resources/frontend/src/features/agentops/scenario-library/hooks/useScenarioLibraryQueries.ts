import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { scenarioLibraryApi } from '../api/scenarioLibraryApi';
import type {
  ScenarioLibraryQuery,
  ScenarioLibrarySavedViewRequest,
  ScenarioPackageBulkActionRequest,
  ScenarioPackageCopyRequest,
  ScenarioPackageRunRequest,
  ScenarioPackageStatusUpdateRequest,
  ScenarioQualityPolicyUpdateRequest,
} from '../types';

export const scenarioLibraryQueryKey = (query: ScenarioLibraryQuery = {}) =>
  [
    'agentops',
    'scenario-library',
    query.projectId ?? null,
    query.modelVersionId ?? null,
    query.environment ?? null,
    query.query ?? null,
    query.agentLevel ?? null,
    query.agentType ?? null,
    query.domain ?? null,
    query.checkType ?? null,
    query.status ?? null,
    query.owner ?? null,
    query.attentionRequired ?? null,
    query.selectedPackageId ?? null,
    query.sort ?? null,
    query.direction ?? null,
    query.page ?? null,
    query.pageSize ?? null,
  ] as const;

export const useScenarioLibrary = (query: ScenarioLibraryQuery = {}) =>
  useQuery({
    queryKey: scenarioLibraryQueryKey(query),
    queryFn: () => scenarioLibraryApi.getLibrary(query),
    placeholderData: (previousData) => previousData,
  });

export const useScenarioPackageDetail = (packageId?: string, projectId?: string) =>
  useQuery({
    queryKey: ['agentops', 'scenario-library', 'package', packageId, projectId],
    queryFn: () => scenarioLibraryApi.getPackageDetail(packageId as string, projectId),
    enabled: Boolean(packageId),
  });

export const useRunScenarioPackage = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ packageId, payload }: { packageId: string; payload: ScenarioPackageRunRequest }) =>
      scenarioLibraryApi.runPackage(packageId, payload),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'scenario-library'] });
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'support-quality'] });
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'run-monitoring'] });
    },
  });
};

export const useCopyScenarioPackage = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ packageId, payload }: { packageId: string; payload: ScenarioPackageCopyRequest }) =>
      scenarioLibraryApi.copyPackage(packageId, payload),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'scenario-library'] });
    },
  });
};

export const useUpdateScenarioPackageStatus = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ packageId, payload }: { packageId: string; payload: ScenarioPackageStatusUpdateRequest }) =>
      scenarioLibraryApi.updateStatus(packageId, payload),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'scenario-library'] });
    },
  });
};

export const useRequestScenarioPackageApproval = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ packageId, payload }: { packageId: string; payload: ScenarioPackageStatusUpdateRequest }) =>
      scenarioLibraryApi.requestApproval(packageId, payload),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'scenario-library'] });
    },
  });
};

export const useApproveScenarioPackage = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ packageId, payload }: { packageId: string; payload: ScenarioPackageStatusUpdateRequest }) =>
      scenarioLibraryApi.approve(packageId, payload),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'scenario-library'] });
    },
  });
};

export const useUpdateScenarioPackageQualityPolicy = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ packageId, payload }: { packageId: string; payload: ScenarioQualityPolicyUpdateRequest }) =>
      scenarioLibraryApi.updateQualityPolicy(packageId, payload),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'scenario-library'] });
    },
  });
};

export const useSaveScenarioLibraryView = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (payload: ScenarioLibrarySavedViewRequest) => scenarioLibraryApi.saveView(payload),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'scenario-library'] });
    },
  });
};

export const useDeleteScenarioLibraryView = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (viewId: string) => scenarioLibraryApi.deleteView(viewId),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'scenario-library'] });
    },
  });
};

export const useScenarioPackageBulkAction = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (payload: ScenarioPackageBulkActionRequest) => scenarioLibraryApi.applyBulkAction(payload),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'scenario-library'] });
    },
  });
};
