import { notifyUnauthorized, shouldNotifyUnauthorized } from '../features/auth/authEvents';

const CSRF_COOKIE_NAME = 'XSRF-TOKEN';
const CSRF_HEADER_NAME = 'X-XSRF-TOKEN';
const INSTALLATION_FLAG = '__qaAgentCsrfFetchInstalled__';
const AUTH_SESSION_PROBE_PATH = '/api/v1/auth/me';
const SAFE_METHODS = new Set(['GET', 'HEAD', 'OPTIONS', 'TRACE']);

type WindowWithCsrfFetchFlag = Window & {
    [INSTALLATION_FLAG]?: boolean;
};

const isRequest = (value: RequestInfo | URL): value is Request => (
    typeof Request !== 'undefined' && value instanceof Request
);

const readCookie = (name: string): string | null => {
    const prefix = `${encodeURIComponent(name)}=`;
    for (const item of document.cookie.split(';')) {
        const value = item.trim();
        if (!value.startsWith(prefix)) {
            continue;
        }
        return decodeURIComponent(value.slice(prefix.length));
    }
    return null;
};

const isSameOrigin = (input: RequestInfo | URL): boolean => {
    try {
        const address = input instanceof URL
            ? input.toString()
            : isRequest(input)
                ? input.url
                : String(input);
        return new URL(address, window.location.href).origin === window.location.origin;
    } catch {
        return false;
    }
};

const requestMethod = (input: RequestInfo | URL, init?: RequestInit): string => (
    init?.method ?? (isRequest(input) ? input.method : 'GET')
).toUpperCase();

const headersWithCsrfToken = (
    input: RequestInfo | URL,
    init: RequestInit | undefined,
    token: string,
): Headers => {
    const headers = new Headers(isRequest(input) ? input.headers : undefined);
    if (init?.headers) {
        new Headers(init.headers).forEach((value, name) => headers.set(name, value));
    }
    headers.set(CSRF_HEADER_NAME, token);
    return headers;
};

/**
 * Adds the CSRF header to every same-origin, data-changing browser request. Keeping it at
 * the fetch boundary prevents a new screen from accidentally omitting the security token.
 */
export const installCsrfFetchInterceptor = (): void => {
    if (typeof window === 'undefined') {
        return;
    }

    const browserWindow = window as WindowWithCsrfFetchFlag;
    if (browserWindow[INSTALLATION_FLAG]) {
        return;
    }

    const nativeFetch = window.fetch.bind(window);
    let sessionProbe: Promise<void> | null = null;
    const confirmSessionExpired = (): void => {
        if (sessionProbe) {
            return;
        }
        sessionProbe = nativeFetch(AUTH_SESSION_PROBE_PATH, {
            credentials: 'same-origin',
            cache: 'no-store',
            headers: { 'Accept': 'application/json' },
        })
            .then((response) => {
                if (response.status === 401) {
                    notifyUnauthorized();
                }
            })
            // A transient probe failure must not destroy a previously authenticated UI state.
            .catch(() => undefined)
            .finally(() => {
                sessionProbe = null;
            });
    };
    window.fetch = ((input: RequestInfo | URL, init?: RequestInit): Promise<Response> => {
        const method = requestMethod(input, init);
        const token = !SAFE_METHODS.has(method) && isSameOrigin(input)
            ? readCookie(CSRF_COOKIE_NAME)
            : null;

        const request = token
            ? nativeFetch(input, { ...init, headers: headersWithCsrfToken(input, init, token) })
            : nativeFetch(input, init);

        return request.then((response) => {
            if (shouldNotifyUnauthorized(input, response)) confirmSessionExpired();
            return response;
        });
    }) as typeof window.fetch;
    browserWindow[INSTALLATION_FLAG] = true;
};
