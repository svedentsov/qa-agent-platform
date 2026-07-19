import { afterEach, describe, expect, it, vi } from 'vitest';
import { installCsrfFetchInterceptor } from './csrfFetch';
import { AUTH_UNAUTHORIZED_EVENT } from '../features/auth/authEvents';

const INSTALLATION_FLAG = '__qaAgentCsrfFetchInstalled__';
const originalFetch = window.fetch;

const flushAsyncWork = async () => {
    await new Promise(resolve => setTimeout(resolve, 0));
};

const resetBrowserFetch = () => {
    window.fetch = originalFetch;
    delete (window as Window & Record<string, unknown>)[INSTALLATION_FLAG];
    document.cookie = 'XSRF-TOKEN=; Max-Age=0; path=/';
};

afterEach(resetBrowserFetch);

describe('installCsrfFetchInterceptor', () => {
    it('adds the browser CSRF token to a same-origin POST request', async () => {
        document.cookie = 'XSRF-TOKEN=token-from-cookie; path=/';
        const nativeFetch = vi.fn().mockResolvedValue(new Response());
        window.fetch = nativeFetch as typeof window.fetch;

        installCsrfFetchInterceptor();
        await window.fetch('/api/v1/chats', {
            method: 'POST',
            headers: {'Content-Type': 'application/json'},
        });

        const init = nativeFetch.mock.calls[0]?.[1] as RequestInit;
        expect(new Headers(init.headers).get('X-XSRF-TOKEN')).toBe('token-from-cookie');
    });

    it('does not add a token to a safe request', async () => {
        document.cookie = 'XSRF-TOKEN=token-from-cookie; path=/';
        const nativeFetch = vi.fn().mockResolvedValue(new Response());
        window.fetch = nativeFetch as typeof window.fetch;

        installCsrfFetchInterceptor();
        await window.fetch('/api/v1/chats');

        expect(nativeFetch).toHaveBeenCalledWith('/api/v1/chats', undefined);
    });

    it('does not send the token to another origin', async () => {
        document.cookie = 'XSRF-TOKEN=token-from-cookie; path=/';
        const nativeFetch = vi.fn().mockResolvedValue(new Response());
        window.fetch = nativeFetch as typeof window.fetch;

        installCsrfFetchInterceptor();
        await window.fetch('https://example.test/api/v1/chats', {method: 'POST'});

        expect(nativeFetch).toHaveBeenCalledWith('https://example.test/api/v1/chats', {method: 'POST'});
    });

    it('announces a protected API 401 only after the session probe is also unauthorized', async () => {
        const unauthorized = vi.fn();
        window.addEventListener(AUTH_UNAUTHORIZED_EVENT, unauthorized, { once: true });
        const nativeFetch = vi.fn().mockResolvedValue(new Response('', { status: 401 }));
        window.fetch = nativeFetch as typeof window.fetch;

        installCsrfFetchInterceptor();
        await window.fetch('/api/v1/chats');
        await flushAsyncWork();

        expect(unauthorized).toHaveBeenCalledTimes(1);
        expect(nativeFetch).toHaveBeenNthCalledWith(2, '/api/v1/auth/me', {
            credentials: 'same-origin',
            cache: 'no-store',
            headers: { 'Accept': 'application/json' },
        });
    });

    it('keeps the authenticated UI state when an endpoint-local 401 has a healthy session', async () => {
        const unauthorized = vi.fn();
        window.addEventListener(AUTH_UNAUTHORIZED_EVENT, unauthorized);
        const nativeFetch = vi.fn()
            .mockResolvedValueOnce(new Response('', { status: 401 }))
            .mockResolvedValueOnce(new Response('{}', { status: 200 }));
        window.fetch = nativeFetch as typeof window.fetch;

        installCsrfFetchInterceptor();
        await window.fetch('/api/v1/orchestrator/ask-stream');
        await flushAsyncWork();

        expect(nativeFetch).toHaveBeenCalledTimes(2);
        expect(unauthorized).not.toHaveBeenCalled();
        window.removeEventListener(AUTH_UNAUTHORIZED_EVENT, unauthorized);
    });

    it('deduplicates concurrent session probes and unauthorized notifications', async () => {
        const unauthorized = vi.fn();
        window.addEventListener(AUTH_UNAUTHORIZED_EVENT, unauthorized);
        let resolveProbe: ((response: Response) => void) | undefined;
        const pendingProbe = new Promise<Response>((resolve) => {
            resolveProbe = resolve;
        });
        const nativeFetch = vi.fn((input: RequestInfo | URL) => (
            String(input) === '/api/v1/auth/me'
                ? pendingProbe
                : Promise.resolve(new Response('', { status: 401 }))
        ));
        window.fetch = nativeFetch as typeof window.fetch;

        installCsrfFetchInterceptor();
        await Promise.all([
            window.fetch('/api/v1/chats'),
            window.fetch('/api/v1/settings'),
        ]);

        expect(nativeFetch).toHaveBeenCalledTimes(3);
        expect(nativeFetch.mock.calls.filter(([input]) => String(input) === '/api/v1/auth/me')).toHaveLength(1);
        resolveProbe?.(new Response('', { status: 401 }));
        await flushAsyncWork();

        expect(unauthorized).toHaveBeenCalledTimes(1);
        window.removeEventListener(AUTH_UNAUTHORIZED_EVENT, unauthorized);
    });

    it('does not expire the authenticated UI state when the session probe has a network failure', async () => {
        const unauthorized = vi.fn();
        window.addEventListener(AUTH_UNAUTHORIZED_EVENT, unauthorized);
        const nativeFetch = vi.fn()
            .mockResolvedValueOnce(new Response('', { status: 401 }))
            .mockRejectedValueOnce(new TypeError('offline'));
        window.fetch = nativeFetch as typeof window.fetch;

        installCsrfFetchInterceptor();
        await window.fetch('/api/v1/chats');
        await flushAsyncWork();

        expect(nativeFetch).toHaveBeenCalledTimes(2);
        expect(unauthorized).not.toHaveBeenCalled();
        window.removeEventListener(AUTH_UNAUTHORIZED_EVENT, unauthorized);
    });

    it('does not turn an expected /auth/me 401 into a redirect loop', async () => {
        const unauthorized = vi.fn();
        window.addEventListener(AUTH_UNAUTHORIZED_EVENT, unauthorized, { once: true });
        const nativeFetch = vi.fn().mockResolvedValue(new Response('', { status: 401 }));
        window.fetch = nativeFetch as typeof window.fetch;

        installCsrfFetchInterceptor();
        await window.fetch('/api/v1/auth/me');
        await flushAsyncWork();

        expect(unauthorized).not.toHaveBeenCalled();
        expect(nativeFetch).toHaveBeenCalledTimes(1);
        window.removeEventListener(AUTH_UNAUTHORIZED_EVENT, unauthorized);
    });
});
