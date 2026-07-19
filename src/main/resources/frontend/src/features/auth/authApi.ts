export interface LoginCredentials {
  username: string;
  password: string;
}

export interface PasswordChangeCredentials {
  currentPassword: string;
  newPassword: string;
}

export interface ProfileUpdate {
  displayName: string;
}

export interface AuthUserPayload {
  username?: string;
  userId?: string;
  id?: string;
  displayName?: string;
  name?: string;
  email?: string;
  initials?: string;
  avatarUrl?: string;
  roles?: string[];
  permissions?: string[];
  mustChangePassword?: boolean;
  authenticatedAt?: string;
  authorizationStamp?: string;
}

interface AuthSessionPayload {
  user?: AuthUserPayload;
}

interface AuthErrorPayload {
  code?: string;
  message?: string;
  retryAfterSeconds?: number;
}

const AUTH_BASE_URL = '/api/v1/auth';
const CSRF_COOKIE_NAME = 'XSRF-TOKEN';

const isRecord = (value: unknown): value is Record<string, unknown> => (
  typeof value === 'object' && value !== null && !Array.isArray(value)
);

const positiveInteger = (value: unknown): number | undefined => {
  const parsed = typeof value === 'number' ? value : Number(value);
  return Number.isFinite(parsed) && parsed > 0 ? Math.ceil(parsed) : undefined;
};

const retryAfterFromHeader = (response: Response): number | undefined => {
  const value = response.headers.get('Retry-After');
  if (!value) return undefined;
  const seconds = positiveInteger(value);
  if (seconds) return seconds;
  const date = Date.parse(value);
  return Number.isFinite(date) ? Math.max(1, Math.ceil((date - Date.now()) / 1_000)) : undefined;
};

const readResponseBody = async (response: Response): Promise<unknown> => {
  const body = await response.text();
  if (!body.trim()) return undefined;
  try {
    return JSON.parse(body) as unknown;
  } catch {
    return { message: body.trim() };
  }
};

const hasCsrfCookie = (): boolean => {
  if (typeof document === 'undefined') return false;
  const prefix = `${encodeURIComponent(CSRF_COOKIE_NAME)}=`;
  return document.cookie.split(';').some((value) => value.trim().startsWith(prefix));
};

export class AuthApiError extends Error {
  constructor(
    message: string,
    public readonly status: number,
    public readonly code: string,
    public readonly retryAfterSeconds?: number,
    public readonly responseBody?: unknown,
  ) {
    super(message);
    this.name = 'AuthApiError';
  }

  get isNetworkError(): boolean {
    return this.status === 0 || this.code === 'NETWORK_ERROR';
  }
}

const authRequest = async (path: string, init: RequestInit, baseUrl = AUTH_BASE_URL): Promise<unknown> => {
  let response: Response;
  try {
    response = await fetch(`${baseUrl}${path}`, {
      credentials: 'same-origin',
      cache: 'no-store',
      ...init,
      headers: {
        Accept: 'application/json',
        ...init.headers,
      },
    });
  } catch (error) {
    throw new AuthApiError(
      error instanceof Error ? error.message : 'Сервер авторизации недоступен',
      0,
      'NETWORK_ERROR',
    );
  }

  const payload = await readResponseBody(response);
  if (!response.ok) {
    const error = isRecord(payload) ? payload as AuthErrorPayload : {};
    throw new AuthApiError(
      typeof error.message === 'string' && error.message.trim()
        ? error.message.trim()
        : 'Не удалось выполнить запрос авторизации',
      response.status,
      typeof error.code === 'string' && error.code.trim() ? error.code.trim() : `HTTP_${response.status}`,
      positiveInteger(error.retryAfterSeconds) ?? retryAfterFromHeader(response),
      payload,
    );
  }

  return payload;
};

const unwrapUser = (payload: unknown): AuthUserPayload => {
  if (!isRecord(payload)) {
    throw new AuthApiError('Сервер вернул некорректный профиль', 502, 'INVALID_PROFILE', undefined, payload);
  }
  const envelope = payload as AuthSessionPayload;
  const user = isRecord(envelope.user) ? envelope.user : payload;
  return user as AuthUserPayload;
};

const ensureCsrfCookie = async (): Promise<void> => {
  if (hasCsrfCookie()) return;
  try {
    // One bounded bootstrap retry is safe: anonymous /me intentionally returns 401
    // while the backend still materializes the readable CSRF cookie.
    await authRequest('/me', { method: 'GET' });
  } catch (error) {
    if (!(error instanceof AuthApiError) || error.status !== 401) throw error;
  }
  if (!hasCsrfCookie()) {
    throw new AuthApiError('Не удалось подготовить защищённый запрос', 0, 'CSRF_UNAVAILABLE');
  }
};

export const authApi = {
  async login(credentials: LoginCredentials): Promise<AuthUserPayload> {
    await ensureCsrfCookie();
    const payload = await authRequest('/login', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(credentials),
    });
    return unwrapUser(payload);
  },

  async me(): Promise<AuthUserPayload> {
    return unwrapUser(await authRequest('/me', { method: 'GET' }));
  },

  async updateProfile(profile: ProfileUpdate): Promise<AuthUserPayload> {
    await ensureCsrfCookie();
    const payload = await authRequest('', {
      method: 'PATCH',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(profile),
    }, '/api/v1/users/me');
    return unwrapUser(payload);
  },

  async reauthenticate(password: string): Promise<AuthUserPayload> {
    await ensureCsrfCookie();
    const payload = await authRequest('/reauthenticate', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ password }),
    });
    return unwrapUser(payload);
  },

  async changePassword(credentials: PasswordChangeCredentials): Promise<void> {
    await ensureCsrfCookie();
    await authRequest('/password', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(credentials),
    }, '/api/v1/users/me');
  },

  async logout(): Promise<void> {
    await ensureCsrfCookie();
    await authRequest('/logout', { method: 'POST' });
  },
};
