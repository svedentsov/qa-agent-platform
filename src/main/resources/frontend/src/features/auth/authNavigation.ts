const DEFAULT_AUTHENTICATED_PATH = '/welcome';
export type AuthNavigationReason = 'session-expired' | 'logged-out' | 'logout-failed' | 'password-changed';
const AUTH_REASONS = new Set<AuthNavigationReason>(['session-expired', 'logged-out', 'logout-failed', 'password-changed']);

const internalPath = (candidate: string): string | null => {
  const value = candidate.trim();
  if (!value.startsWith('/') || value.startsWith('//') || value.includes('\\')) return null;

  try {
    const url = new URL(value, window.location.origin);
    if (url.origin !== window.location.origin || url.pathname === '/login') return null;
    return `${url.pathname}${url.search}${url.hash}`;
  } catch {
    return null;
  }
};

export const safeReturnTo = (
  search: string,
  fallback = DEFAULT_AUTHENTICATED_PATH,
): string => {
  const candidate = new URLSearchParams(search).get('returnTo');
  return candidate ? internalPath(candidate) ?? fallback : fallback;
};

export const createLoginPath = (
  pathname: string,
  search = '',
  reason?: AuthNavigationReason,
): string => {
  const target = internalPath(`${pathname}${search}`) ?? DEFAULT_AUTHENTICATED_PATH;
  const params = new URLSearchParams({ returnTo: target });
  if (reason) params.set('reason', reason);
  return `/login?${params.toString()}`;
};

export const authReason = (search: string): AuthNavigationReason | null => {
  const reason = new URLSearchParams(search).get('reason') as AuthNavigationReason | null;
  return reason && AUTH_REASONS.has(reason) ? reason : null;
};
