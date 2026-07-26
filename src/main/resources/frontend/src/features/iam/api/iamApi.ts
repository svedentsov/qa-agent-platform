import type {
  CreatedIamUser,
  CreateIamUserRequest,
  DeleteIamUserRequest,
  IamPermissionItem,
  IamRoleSummary,
  IamUserDetail,
  IamUserPage,
  IamUsersQuery,
  RoleImpact,
  TemporaryPasswordResult,
  UpdateIamRolePermissionsRequest,
  UpdateIamUserAccessRequest,
  UpdateIamUserRequest,
} from './iamApiTypes';

const ADMIN_BASE = '/api/v1/admin';

type ErrorPayload = {
  code?: string;
  message?: string;
  detail?: string;
  retryAfterSeconds?: number;
};

export class IamApiError extends Error {
  constructor(
    public readonly status: number,
    public readonly code: string,
    message: string,
    public readonly retryAfterSeconds?: number,
    public readonly payload?: unknown,
  ) {
    super(message);
    this.name = 'IamApiError';
  }
}

const parseBody = async (response: Response): Promise<unknown> => {
  const text = await response.text();
  if (!text.trim()) return undefined;
  try {
    return JSON.parse(text) as unknown;
  } catch {
    return { message: text.trim() };
  }
};

const request = async <T>(path: string, init: RequestInit = {}): Promise<T> => {
  let response: Response;
  try {
    response = await fetch(`${ADMIN_BASE}${path}`, {
      ...init,
      credentials: 'same-origin',
      cache: 'no-store',
      headers: {
        Accept: 'application/json',
        ...(init.body ? { 'Content-Type': 'application/json' } : {}),
        ...init.headers,
      },
    });
  } catch (error) {
    throw new IamApiError(0, 'NETWORK_ERROR', error instanceof Error ? error.message : 'Сервер недоступен');
  }

  const payload = await parseBody(response);
  if (!response.ok) {
    const error = (payload && typeof payload === 'object' ? payload : {}) as ErrorPayload;
    throw new IamApiError(
      response.status,
      error.code?.trim() || `HTTP_${response.status}`,
      error.message?.trim() || error.detail?.trim() || 'Не удалось выполнить операцию',
      error.retryAfterSeconds,
      payload,
    );
  }
  return payload as T;
};

const json = (value: unknown): string => JSON.stringify(value);

const usersQuery = (query: IamUsersQuery): string => {
  const params = new URLSearchParams();
  Object.entries(query).forEach(([key, value]) => {
    if (value !== undefined && value !== null && value !== '') params.set(key, String(value));
  });
  const encoded = params.toString();
  return encoded ? `?${encoded}` : '';
};

export const iamApi = {
  listUsers: (query: IamUsersQuery, signal?: AbortSignal) =>
    request<IamUserPage>(`/users${usersQuery(query)}`, { signal }),

  getUser: (userId: string, signal?: AbortSignal) =>
    request<IamUserDetail>(`/users/${encodeURIComponent(userId)}`, { signal }),

  createUser: (body: CreateIamUserRequest) =>
    request<CreatedIamUser>('/users', { method: 'POST', body: json(body) }),

  deleteUser: (userId: string, body: DeleteIamUserRequest) =>
    request<void>(`/users/${encodeURIComponent(userId)}`, { method: 'DELETE', body: json(body) }),

  updateUser: (userId: string, body: UpdateIamUserRequest) =>
    request<IamUserDetail>(`/users/${encodeURIComponent(userId)}`, { method: 'PATCH', body: json(body) }),

  replaceUserAccess: (userId: string, body: UpdateIamUserAccessRequest) =>
    request<IamUserDetail>(`/users/${encodeURIComponent(userId)}/access`, { method: 'PUT', body: json(body) }),

  resetTemporaryPassword: (userId: string, reason: string) =>
    request<TemporaryPasswordResult>(`/users/${encodeURIComponent(userId)}/temporary-password`, {
      method: 'POST',
      body: json({ reason }),
    }),

  revokeSessions: (userId: string, reason: string) =>
    request<void>(`/users/${encodeURIComponent(userId)}/sessions/revoke`, {
      method: 'POST',
      body: json({ reason }),
    }),

  resetLoginThrottle: (username: string, reason: string) =>
    request<void>('/login-throttle/reset', {
      method: 'POST',
      body: json({ username, reason }),
    }),

  listRoles: (signal?: AbortSignal) => request<IamRoleSummary[]>('/roles', { signal }),
  getRole: (roleId: string, signal?: AbortSignal) =>
    request<IamRoleSummary>(`/roles/${encodeURIComponent(roleId)}`, { signal }),
  listPermissions: (signal?: AbortSignal) => request<IamPermissionItem[]>('/permissions', { signal }),
  replaceRolePermissions: (roleId: string, body: UpdateIamRolePermissionsRequest) =>
    request<RoleImpact>(`/roles/${encodeURIComponent(roleId)}/permissions`, {
      method: 'PUT',
      body: json(body),
    }),
};
