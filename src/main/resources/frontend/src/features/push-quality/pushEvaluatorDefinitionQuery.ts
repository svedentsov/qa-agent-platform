import type { UserProfile } from '../../state/useUserStore';
import { canUseAdminControlPlane, PERMISSIONS } from '../iam/permissions/permissionSelectors';
import { getGlobalPushEvaluator, getProjectPushEvaluatorDefinition } from './pushGlobalEvaluatorApi';
import { pushIdentityQuery } from './pushQualityQueryKeys';

export const pushEvaluatorDefinitionQuery = (user: UserProfile | null, projectId: string, evaluatorCode: string) => {
  const canManage = canUseAdminControlPlane(user, PERMISSIONS.PUSH_QUALITY_PROMPT_EDIT);
  return {
    ...pushIdentityQuery,
    queryKey: ['push-evaluator-definition', user?.id, user?.authorizationStamp, projectId, evaluatorCode, canManage] as const,
    queryFn: () => canManage ? getGlobalPushEvaluator(evaluatorCode)
      : getProjectPushEvaluatorDefinition(projectId, evaluatorCode),
    staleTime: 30_000,
    retry: false,
  };
};
