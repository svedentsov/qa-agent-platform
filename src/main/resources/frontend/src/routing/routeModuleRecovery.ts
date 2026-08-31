const ROUTE_MODULE_RELOAD_KEY = 'qa-platform:route-module-reload';
const ROUTE_MODULE_RELOAD_GUARD_MS = 15_000;

const routeModuleErrorPatterns = [
  /failed to fetch dynamically imported module/i,
  /error loading dynamically imported module/i,
  /importing a module script failed/i,
  /loading (?:css )?chunk [^\s]+ failed/i,
  /chunkloaderror/i,
  /unable to preload css/i,
];

type RouteModuleReloadMarker = {
  at: number;
  target: string;
};

const errorMessage = (error: unknown): string => {
  if (error instanceof Error) return `${error.name}: ${error.message}`;
  return String(error ?? '');
};

export const isStaleRouteModuleError = (error: unknown): boolean => (
  routeModuleErrorPatterns.some(pattern => pattern.test(errorMessage(error)))
);

const recoveryTarget = (target: string): string => {
  const url = new URL(target, window.location.origin);
  return `${url.pathname}${url.search}${url.hash}`;
};

const readMarker = (): RouteModuleReloadMarker | null => {
  try {
    const raw = window.sessionStorage.getItem(ROUTE_MODULE_RELOAD_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as Partial<RouteModuleReloadMarker>;
    return typeof parsed.at === 'number' && typeof parsed.target === 'string'
      ? { at: parsed.at, target: parsed.target }
      : null;
  } catch {
    return null;
  }
};

/**
 * An already-open tab can reference a hashed route asset removed by a newer
 * deployment. Keep the current document visible and perform one guarded full
 * navigation to the intended route so the browser receives the new manifest.
 */
export const recoverStaleRouteModule = (
  error: unknown,
  target: string,
  navigate: (next: string) => void = next => window.location.assign(next),
): boolean => {
  if (typeof window === 'undefined' || !isStaleRouteModuleError(error)) {
    return false;
  }

  const nextTarget = recoveryTarget(target);
  const marker = readMarker();
  const now = Date.now();
  if (
    marker
    && marker.target === nextTarget
    && now - marker.at < ROUTE_MODULE_RELOAD_GUARD_MS
  ) {
    return false;
  }

  try {
    window.sessionStorage.setItem(ROUTE_MODULE_RELOAD_KEY, JSON.stringify({
      at: now,
      target: nextTarget,
    } satisfies RouteModuleReloadMarker));
  } catch {
    // Session storage can be unavailable in hardened browser contexts. The
    // navigation is still preferable to leaving the user on a broken route.
  }
  navigate(nextTarget);
  return true;
};

export const loadRouteModuleWithRecovery = async <Module>(
  load: () => Promise<Module>,
  target = typeof window === 'undefined'
    ? '/'
    : `${window.location.pathname}${window.location.search}${window.location.hash}`,
): Promise<Module> => {
  try {
    return await load();
  } catch (error) {
    if (recoverStaleRouteModule(error, target)) {
      // Keep the existing screen mounted until the replacement document is
      // ready. The promise intentionally settles only when the page unloads.
      return await new Promise<Module>(() => undefined);
    }
    throw error;
  }
};

export const clearRouteModuleRecoveryForTests = (): void => {
  try {
    window.sessionStorage.removeItem(ROUTE_MODULE_RELOAD_KEY);
  } catch {
    // No-op in environments without session storage.
  }
};
