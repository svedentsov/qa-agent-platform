import { create } from 'zustand';
import {
  authApi,
  AuthApiError,
  type AuthUserPayload,
  type LoginCredentials,
} from '../features/auth/authApi';

export interface UserProfile {
  id: string;
  name: string;
  email: string;
  username?: string;
  initials: string;
  avatarUrl?: string;
  roles?: string[];
  permissions?: string[];
  mustChangePassword?: boolean;
  authenticatedAt?: string;
  authorizationStamp?: string;
}

/** @deprecated Test fixture only. Runtime authentication never reads this value. */
export const DEFAULT_USER_PROFILE: UserProfile = {
  id: '1',
  username: 'svedentsov@gmail.com',
  name: 'Игорь Сведенцов',
  email: 'svedentsov@gmail.com',
  initials: 'ИС',
  roles: ['ADMIN'],
  permissions: ['AGENTOPS_MANAGE'],
};

export type AuthStatus = 'unknown' | 'loading' | 'authenticated' | 'anonymous';
export type AuthIssue = 'offline' | 'bootstrap-failed' | 'session-expired' | 'logout-failed' | 'password-changed' | null;

interface UserState {
  user: UserProfile | null;
  status: AuthStatus;
  authIssue: AuthIssue;
  isAuthenticated: boolean;
  bootstrap: () => Promise<UserProfile | null>;
  login: (credentials: LoginCredentials) => Promise<UserProfile>;
  logout: () => Promise<void>;
  setAuthenticatedUser: (profile: AuthUserPayload | UserProfile) => UserProfile;
  markAnonymous: (issue?: AuthIssue) => void;
}

const text = (value: unknown): string => (typeof value === 'string' ? value.trim() : '');

export const userAuditActor = (profile?: UserProfile | null): string =>
  text(profile?.username) || text(profile?.email) || text(profile?.id) || text(profile?.name) || 'ui-reviewer';

const stringList = (value: unknown): string[] | undefined => {
  if (!Array.isArray(value)) return undefined;
  const values = value.map(text).filter(Boolean);
  return values.length ? Array.from(new Set(values)) : undefined;
};

const initialsFrom = (value: string): string => {
  const parts = value.split(/\s+/).filter(Boolean);
  const initials = (parts.length > 1
    ? `${parts[0].charAt(0)}${parts[1].charAt(0)}`
    : value.slice(0, 2)).toUpperCase();
  return initials || 'U';
};

export const normalizeServerUser = (profile: AuthUserPayload | UserProfile): UserProfile => {
  const raw = profile as AuthUserPayload & Partial<UserProfile>;
  const username = text(raw.username);
  const id = text(raw.userId) || text(raw.id) || username;
  const email = text(raw.email) || username;
  const name = text(raw.displayName) || text(raw.name) || email || id;

  if (!id || !name) {
    throw new AuthApiError('Сервер не вернул идентификатор пользователя', 502, 'INVALID_PROFILE', undefined, profile);
  }

  const normalized: UserProfile = {
    id,
    name,
    email: email || id,
    username: username || email || id,
    initials: text(raw.initials) || initialsFrom(name),
    mustChangePassword: Boolean(raw.mustChangePassword),
  };
  const avatarUrl = text(raw.avatarUrl);
  const roles = stringList(raw.roles);
  const permissions = stringList(raw.permissions);
  if (avatarUrl) normalized.avatarUrl = avatarUrl;
  if (roles) normalized.roles = roles;
  if (permissions) normalized.permissions = permissions;
  const authenticatedAt = text(raw.authenticatedAt);
  const authorizationStamp = text(raw.authorizationStamp);
  if (authenticatedAt) normalized.authenticatedAt = authenticatedAt;
  if (authorizationStamp) normalized.authorizationStamp = authorizationStamp;
  return normalized;
};

let bootstrapPromise: Promise<UserProfile | null> | null = null;
let authEpoch = 0;

export const useUserStore = create<UserState>((set, get) => ({
  user: null,
  status: 'unknown',
  authIssue: null,
  isAuthenticated: false,

  setAuthenticatedUser: (profile) => {
    const user = normalizeServerUser(profile);
    authEpoch += 1;
    set({ user, status: 'authenticated', authIssue: null, isAuthenticated: true });
    return user;
  },

  markAnonymous: (issue = null) => {
    authEpoch += 1;
    set({ user: null, status: 'anonymous', authIssue: issue, isAuthenticated: false });
  },

  bootstrap: async () => {
    const state = get();
    if (state.status === 'authenticated') return state.user;
    if (bootstrapPromise) return bootstrapPromise;

    const requestEpoch = authEpoch;
    set({ status: 'loading', authIssue: null });
    bootstrapPromise = authApi.me()
      .then((payload) => {
        if (authEpoch !== requestEpoch) return get().user;
        return get().setAuthenticatedUser(payload);
      })
      .catch((error: unknown) => {
        if (authEpoch !== requestEpoch) return get().user;
        if (error instanceof AuthApiError && error.status === 401) {
          get().markAnonymous(null);
          return null;
        }
        get().markAnonymous(error instanceof AuthApiError && error.isNetworkError ? 'offline' : 'bootstrap-failed');
        return null;
      })
      .finally(() => {
        bootstrapPromise = null;
      });
    return bootstrapPromise;
  },

  login: async (credentials) => {
    authEpoch += 1;
    const requestEpoch = authEpoch;
    set({ status: 'loading', authIssue: null, user: null, isAuthenticated: false });
    try {
      const payload = await authApi.login(credentials);
      if (authEpoch !== requestEpoch) {
        throw new AuthApiError('Запрос входа был отменён', 0, 'AUTH_SUPERSEDED');
      }
      return get().setAuthenticatedUser(payload);
    } catch (error) {
      if (authEpoch !== requestEpoch) throw error;
      get().markAnonymous(error instanceof AuthApiError && error.isNetworkError ? 'offline' : null);
      throw error;
    }
  },

  logout: async () => {
    authEpoch += 1;
    try {
      await authApi.logout();
      get().markAnonymous(null);
    } catch (error) {
      get().markAnonymous('logout-failed');
      throw error;
    }
  },
}));

// Auth and user data intentionally share one store so legacy permission selectors keep
// reading the server-issued profile. This alias is the preferred name in new auth code.
export const useAuthStore = useUserStore;
