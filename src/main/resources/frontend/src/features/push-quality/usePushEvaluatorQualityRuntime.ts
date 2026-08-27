import { useQuery } from '@tanstack/react-query';
import { useMemo } from 'react';
import type { UserProfile } from '../../state/useUserStore';
import { getPushEvaluatorQualityRuntimeCapabilities } from './pushEvaluatorQualityHttpClient';
import {
  isPushEvaluatorQualityLocallyTrustedBuild,
  resolvePushEvaluatorQualityRuntime,
  type PushEvaluatorQualityRuntime,
} from './pushEvaluatorQualityRuntime';

export interface PushEvaluatorQualityRuntimeState {
  runtime: PushEvaluatorQualityRuntime;
  isResolving: boolean;
}

export const usePushEvaluatorQualityRuntime = (
  user: UserProfile | null | undefined,
  search: string,
): PushEvaluatorQualityRuntimeState => {
  const projectId = useMemo(
    () => new URLSearchParams(search).get('projectId') ?? '',
    [search],
  );
  const local = isPushEvaluatorQualityLocallyTrustedBuild(user);
  const shouldResolveServerCapability = Boolean(projectId) && !local;
  const authorizationIdentity = user?.authorizationStamp ?? user?.id ?? 'anonymous';
  const capability = useQuery({
    queryKey: [
      'push-evaluator-quality',
      'runtime-capabilities',
      projectId,
      authorizationIdentity,
    ] as const,
    queryFn: ({ signal }) => getPushEvaluatorQualityRuntimeCapabilities(projectId, signal),
    enabled: shouldResolveServerCapability,
    retry: false,
    staleTime: 30_000,
  });
  const runtime = useMemo(
    () => resolvePushEvaluatorQualityRuntime(user, search, capability.data),
    [capability.data, search, user],
  );

  return {
    runtime,
    isResolving: shouldResolveServerCapability && capability.isPending,
  };
};
