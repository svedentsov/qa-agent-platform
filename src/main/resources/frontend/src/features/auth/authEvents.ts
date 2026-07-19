export const AUTH_UNAUTHORIZED_EVENT = 'qa-agent-platform:unauthorized';

const AUTH_ENDPOINT_PREFIX = '/api/v1/auth/';
let notificationScheduled = false;

export const shouldNotifyUnauthorized = (input: RequestInfo | URL, response: Response): boolean => {
  if (response.status !== 401 || typeof window === 'undefined') return false;
  try {
    const url = new URL(input instanceof Request ? input.url : String(input), window.location.href);
    return url.origin === window.location.origin
      && url.pathname.startsWith('/api/')
      && !url.pathname.startsWith(AUTH_ENDPOINT_PREFIX);
  } catch {
    return false;
  }
};

export const notifyUnauthorized = (): void => {
  if (notificationScheduled) return;
  notificationScheduled = true;
  queueMicrotask(() => {
    notificationScheduled = false;
    window.dispatchEvent(new CustomEvent(AUTH_UNAUTHORIZED_EVENT));
  });
};
