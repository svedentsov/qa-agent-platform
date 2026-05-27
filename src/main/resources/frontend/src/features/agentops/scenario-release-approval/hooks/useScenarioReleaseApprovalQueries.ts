import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { scenarioReleaseApprovalApi } from '../api/scenarioReleaseApprovalApi';
import type {
  AddReleaseCommentRequest,
  PublishPackageRequest,
  ReviewerDecisionRequest,
  SchedulePublicationRequest,
} from '../types';

export const scenarioReleaseApprovalQueryKey = (
  packageId?: string,
  params: { projectId?: string; targetEnvironment?: string } = {}
) => ['agentops', 'scenario-release-approval', packageId ?? null, params.projectId ?? null, params.targetEnvironment ?? null] as const;

export const useScenarioReleaseApproval = (
  packageId?: string,
  params: { projectId?: string; targetEnvironment?: string } = {}
) =>
  useQuery({
    queryKey: scenarioReleaseApprovalQueryKey(packageId, params),
    queryFn: () => scenarioReleaseApprovalApi.getReadiness(packageId as string, params),
    enabled: Boolean(packageId),
  });

const useRefresh = (packageId?: string) => {
  const queryClient = useQueryClient();
  return () => {
    void queryClient.invalidateQueries({ queryKey: ['agentops', 'scenario-release-approval', packageId ?? null] });
    void queryClient.invalidateQueries({ queryKey: ['agentops', 'scenario-library'] });
    void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'support-quality'] });
  };
};

export const useRunReleaseChecks = (packageId?: string, params: { projectId?: string; targetEnvironment?: string } = {}) => {
  const refresh = useRefresh(packageId);
  return useMutation({
    mutationFn: () => scenarioReleaseApprovalApi.runChecks(packageId as string, params),
    onSuccess: refresh,
  });
};

export const useAddReleaseComment = (packageId?: string, params: { projectId?: string; targetEnvironment?: string } = {}) => {
  const refresh = useRefresh(packageId);
  return useMutation({
    mutationFn: (payload: AddReleaseCommentRequest) => scenarioReleaseApprovalApi.addComment(packageId as string, payload, params),
    onSuccess: refresh,
  });
};

export const useDecideReleaseReviewer = (packageId?: string, params: { projectId?: string; targetEnvironment?: string } = {}) => {
  const refresh = useRefresh(packageId);
  return useMutation({
    mutationFn: ({ roleCode, payload }: { roleCode: string; payload: ReviewerDecisionRequest }) =>
      scenarioReleaseApprovalApi.decideReviewer(packageId as string, roleCode, payload, params),
    onSuccess: refresh,
  });
};

export const usePublishScenarioPackage = (packageId?: string, params: { projectId?: string } = {}) => {
  const refresh = useRefresh(packageId);
  return useMutation({
    mutationFn: (payload: PublishPackageRequest) => scenarioReleaseApprovalApi.publish(packageId as string, payload, params),
    onSuccess: refresh,
  });
};

export const useScheduleScenarioPackagePublication = (packageId?: string, params: { projectId?: string } = {}) => {
  const refresh = useRefresh(packageId);
  return useMutation({
    mutationFn: (payload: SchedulePublicationRequest) => scenarioReleaseApprovalApi.schedule(packageId as string, payload, params),
    onSuccess: refresh,
  });
};

export const useRunRollbackTest = (packageId?: string, params: { projectId?: string; targetEnvironment?: string } = {}) => {
  const refresh = useRefresh(packageId);
  return useMutation({
    mutationFn: () => scenarioReleaseApprovalApi.runRollbackTest(packageId as string, params),
    onSuccess: refresh,
  });
};

export const useSendApprovalReminders = (packageId?: string, params: { projectId?: string; targetEnvironment?: string } = {}) => {
  const refresh = useRefresh(packageId);
  return useMutation({
    mutationFn: () => scenarioReleaseApprovalApi.sendReminders(packageId as string, params),
    onSuccess: refresh,
  });
};
