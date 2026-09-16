import type { UserProfile } from '../../state/useUserStore';
import { canUseAdminControlPlane, PERMISSIONS } from '../iam/permissions/permissionSelectors';
import { listGlobalPushEvaluators, listProjectPushEvaluatorDefinitions } from './pushGlobalEvaluatorApi';
import { pushIdentityQuery } from './pushQualityQueryKeys';

/** Shared by route preparation and the library; never reuse an admin result for a reader. */
export const pushEvaluatorCatalogQuery = (
  user: UserProfile | null,
  projectId: string,
  canManage = canUseAdminControlPlane(user, PERMISSIONS.PUSH_QUALITY_PROMPT_EDIT),
) => ({
  ...pushIdentityQuery,
  queryKey: [
    'push-quality', 'global-evaluator-catalog', user?.id, user?.authorizationStamp,
    canManage ? 'admin' : 'project', canManage ? null : projectId,
  ] as const,
  queryFn: () => canManage ? listGlobalPushEvaluators()
    : listProjectPushEvaluatorDefinitions(projectId),
  enabled: canManage || Boolean(projectId),
  staleTime: 30_000,
  retry: false,
});
