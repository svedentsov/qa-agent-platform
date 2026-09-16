import type { QueryClient } from '@tanstack/react-query';
import type { NavigationPreparationRequest } from '../../hooks/useRouter';
import {
  matchPushQualityPreparedRoute,
  parsePushQualityTarget,
} from './pushQualityRoutes';
import { preparePushQualityRoute } from './pushQualityNavigationPreparation';

export type { PushQualityPreparedRoute } from './pushQualityRoutes';
export { matchPushQualityPreparedRoute };
export {
  getPreparedPushQualityWindowTo,
} from './pushQualityNavigationPreparation';

/** Coordinates feature route matching and delegates route-owned preparation. */
export const preparePushQualityNavigation = async (
  queryClient: QueryClient,
  request: NavigationPreparationRequest,
): Promise<void> => {
  const target = parsePushQualityTarget(request.target);
  const route = matchPushQualityPreparedRoute(target);
  if (!route) return;
  const currentHash = typeof window === 'undefined' ? '' : window.location.hash;
  if (route.pathname === request.fromPathname
    && route.search === request.fromSearch
    && target.hash === currentHash) return;
  await preparePushQualityRoute(
    queryClient,
    route,
    request.target,
    target.hash,
  );
};
