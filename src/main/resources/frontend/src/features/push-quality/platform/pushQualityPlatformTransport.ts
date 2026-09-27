import {ApiError, requestApiResponse} from '../../../api';
import type {
    PushQualityJsonResponse,
    PushQualityTransport,
} from './PushQualityHost';

const API_PREFIX = '/api/v1';

const platformPath = (path: string): string => {
    if (/^[a-z][a-z\d+.-]*:\/\//i.test(path) || path === API_PREFIX
        || path.startsWith(`${API_PREFIX}/`) || path.startsWith(`${API_PREFIX}?`)) {
        return path;
    }
    return `${API_PREFIX}${path.startsWith('/') ? path : `/${path}`}`;
};

const requestHeaders = (init: RequestInit, json: boolean): Headers => {
    const headers = new Headers(init.headers);
    if (json && !headers.has('Accept')) headers.set('Accept', 'application/json');
    if (json && typeof init.body === 'string' && !headers.has('Content-Type')) {
        headers.set('Content-Type', 'application/json');
    }
    return headers;
};

const responseData = async <T>(response: Response): Promise<T> => {
    if (response.status === 204) return undefined as T;
    const text = await response.text();
    if (!text) {
        if (!response.ok) return {message: `HTTP ${response.status}`} as T;
        throw new SyntaxError('Unexpected end of JSON input');
    }
    try {
        return JSON.parse(text) as T;
    } catch {
        if (response.ok) throw new SyntaxError('Unexpected end of JSON input');
        return {message: text} as T;
    }
};

/** Builds the one platform-owned transport used by all Push Quality core clients. */
export const createPushQualityPlatformTransport = (
    requestResponse: typeof requestApiResponse = requestApiResponse,
): PushQualityTransport => Object.freeze({
    json: async <T>(path: string, init: RequestInit = {}): Promise<PushQualityJsonResponse<T>> => {
        const response = await requestResponse(platformPath(path), {
            ...init,
            headers: requestHeaders(init, true),
        });
        return {
            data: await responseData<T>(response),
            status: response.status,
            headers: response.headers,
        };
    },
    raw: (path: string, init: RequestInit = {}): Promise<Response> => (
        requestResponse(platformPath(path), {
            ...init,
            headers: requestHeaders(init, false),
        })
    ),
});

export const pushQualityPlatformTransport = createPushQualityPlatformTransport();

export const isSuccessfulPushQualityStatus = (status: number): boolean => (
    status >= 200 && status < 300
);

export const createPushQualityJsonRequest = (transport: PushQualityTransport) => (
    <T>(path: string, init: RequestInit = {}): Promise<PushQualityJsonResponse<T>> => (
        transport.json<T>(path, init)
    )
);

export const createPushQualityRawRequest = (transport: PushQualityTransport) => (
    (path: string, init: RequestInit = {}): Promise<Response> => transport.raw(path, init)
);

type PushQualityApiRequestOptions = {
    params?: object;
    signal?: AbortSignal;
    headers?: HeadersInit;
};

const apiErrorMessage = (responseBody: unknown, fallback: string): string => {
    const errorRecord = typeof responseBody === 'object' && responseBody !== null
        ? responseBody as Record<string, unknown>
        : {};
    const details = typeof errorRecord.details === 'object' && errorRecord.details !== null
        ? errorRecord.details as Record<string, unknown>
        : {};
    const candidates = [
        errorRecord.detail,
        errorRecord.message,
        errorRecord.error,
        errorRecord.summary,
        details.error,
        errorRecord.title,
    ];
    for (const candidate of candidates) {
        if (typeof candidate === 'string' && candidate.trim()) return candidate.trim();
    }
    return fallback;
};

/** Creates the legacy-shaped feature API facade over an injected host transport. */
export const createPushQualityApiClient = (transport: PushQualityTransport) => {
    const jsonRequest = createPushQualityJsonRequest(transport);

    const request = async <T>(endpoint: string, init: RequestInit = {}): Promise<T> => {
        const headers = new Headers({
            Accept: 'application/json',
            'Content-Type': 'application/json',
        });
        new Headers(init.headers).forEach((value, name) => headers.set(name, value));
        const response = await jsonRequest<T>(endpoint, {...init, headers});
        if (!isSuccessfulPushQualityStatus(response.status)) {
            throw new ApiError(
                response.status,
                response.data,
                apiErrorMessage(response.data, `Ошибка HTTP при запросе ${endpoint}`),
            );
        }
        return response.data;
    };

    const withParams = (endpoint: string, params?: object): string => {
        if (!params) return endpoint;
        const queryParams = new URLSearchParams();
        Object.entries(params).forEach(([key, value]) => {
            if (value !== undefined && value !== null) queryParams.append(key, String(value));
        });
        const queryString = queryParams.toString();
        return queryString ? `${endpoint}?${queryString}` : endpoint;
    };

    return {
        get: async <T = unknown>(endpoint: string, options?: PushQualityApiRequestOptions): Promise<{data: T}> => ({
            data: await request<T>(withParams(endpoint, options?.params), {
                signal: options?.signal,
                headers: options?.headers,
            }),
        }),
        post: async <T = unknown>(endpoint: string, data?: unknown, options?: PushQualityApiRequestOptions): Promise<{data: T}> => ({
            data: await request<T>(endpoint, {
                method: 'POST',
                body: data !== undefined ? JSON.stringify(data) : undefined,
                signal: options?.signal,
                headers: options?.headers,
            }),
        }),
        put: async <T = unknown>(endpoint: string, data?: unknown, options?: PushQualityApiRequestOptions): Promise<{data: T}> => ({
            data: await request<T>(endpoint, {
                method: 'PUT',
                body: data !== undefined ? JSON.stringify(data) : undefined,
                signal: options?.signal,
                headers: options?.headers,
            }),
        }),
        delete: async <T = unknown>(endpoint: string, options?: PushQualityApiRequestOptions): Promise<{data: T}> => ({
            data: await request<T>(endpoint, {
                method: 'DELETE',
                signal: options?.signal,
                headers: options?.headers,
            }),
        }),
        patch: async <T = unknown>(endpoint: string, data?: unknown, options?: PushQualityApiRequestOptions): Promise<{data: T}> => ({
            data: await request<T>(endpoint, {
                method: 'PATCH',
                body: data !== undefined ? JSON.stringify(data) : undefined,
                signal: options?.signal,
                headers: options?.headers,
            }),
        }),
    };
};
