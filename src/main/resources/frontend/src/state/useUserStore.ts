import { create } from 'zustand';

export interface UserProfile {
  id: string;
  name: string;
  email: string;
  initials: string;
  avatarUrl?: string;
  roles?: string[];
  permissions?: string[];
}

interface UserState {
  user: UserProfile | null;
  isAuthenticated: boolean;
  login: (profile?: Partial<UserProfile>) => void;
  logout: () => void;
}

const USER_PROFILE_STORAGE_KEY = 'user.profile';
const DEFAULT_LOCAL_ADMIN_ROLES = ['ADMIN'];
const DEFAULT_AGENTOPS_PERMISSIONS = ['AGENTOPS_MANAGE'];

export const DEFAULT_USER_PROFILE: UserProfile = {
  id: '1',
  name: 'Игорь Сведенцов',
  email: 'svedentsov@gmail.com',
  roles: DEFAULT_LOCAL_ADMIN_ROLES,
  permissions: DEFAULT_AGENTOPS_PERMISSIONS,
  initials: 'ИС',
};

const text = (value: unknown): string => (typeof value === 'string' ? value.trim() : '');

export const userAuditActor = (profile?: UserProfile | null): string =>
  text(profile?.email) || text(profile?.id) || text(profile?.name) || 'ui-reviewer';

const stringList = (value: unknown): string[] | undefined => {
  if (Array.isArray(value)) {
    const values = value.map(text).filter(Boolean);
    return values.length > 0 ? Array.from(new Set(values)) : undefined;
  }
  const raw = text(value);
  if (!raw) {
    return undefined;
  }
  const values = raw.split(/[,;\s]+/).map((item) => item.trim()).filter(Boolean);
  return values.length > 0 ? Array.from(new Set(values)) : undefined;
};

const initialsFrom = (value: string): string => {
  const parts = value.split(/\s+/).filter(Boolean);
  const initials = (parts.length > 1 ? `${parts[0][0]}${parts[1][0]}` : value.slice(0, 2)).toUpperCase();
  return initials || 'U';
};

const normalizeUserProfile = (profile?: Partial<UserProfile> | null): UserProfile | null => {
  if (!profile) {
    return null;
  }
  const id = text(profile.id);
  const name = text(profile.name);
  const email = text(profile.email);
  const displayName = name || email || id;
  const resolvedId = id || email || displayName;
  if (!resolvedId || !displayName) {
    return null;
  }

  const normalized: UserProfile = {
    id: resolvedId,
    name: displayName,
    email: email || resolvedId,
    initials: text(profile.initials) || initialsFrom(displayName),
  };
  const avatarUrl = text(profile.avatarUrl);
  const roles = stringList(profile.roles);
  const permissions = stringList(profile.permissions);
  if (avatarUrl) {
    normalized.avatarUrl = avatarUrl;
  }
  if (roles) {
    normalized.roles = roles;
  }
  if (permissions) {
    normalized.permissions = permissions;
  }
  return withDefaultLocalAuthorizations(normalized);
};

const hasValues = (values?: string[]): boolean => Boolean(values?.length);

const isDefaultLocalProfile = (profile: UserProfile): boolean =>
  profile.id === DEFAULT_USER_PROFILE.id || profile.email === DEFAULT_USER_PROFILE.email;

const withDefaultLocalAuthorizations = (profile: UserProfile | null): UserProfile | null => {
  if (!profile || !isDefaultLocalProfile(profile)) {
    return profile;
  }
  return {
    ...profile,
    roles: hasValues(profile.roles) ? profile.roles : DEFAULT_USER_PROFILE.roles,
    permissions: hasValues(profile.permissions) ? profile.permissions : DEFAULT_USER_PROFILE.permissions,
  };
};

const readStoredUser = (): UserProfile | null => {
  if (typeof window === 'undefined') {
    return null;
  }
  const raw = window.localStorage.getItem(USER_PROFILE_STORAGE_KEY);
  if (!raw) {
    return null;
  }
  try {
    return normalizeUserProfile(JSON.parse(raw));
  } catch {
    return null;
  }
};

const writeStoredUser = (profile: UserProfile | null): void => {
  if (typeof window === 'undefined') {
    return;
  }
  if (!profile) {
    window.localStorage.removeItem(USER_PROFILE_STORAGE_KEY);
    return;
  }
  window.localStorage.setItem(USER_PROFILE_STORAGE_KEY, JSON.stringify(profile));
};

const initialUser = readStoredUser() ?? DEFAULT_USER_PROFILE;

export const useUserStore = create<UserState>((set) => ({
  user: initialUser,
  isAuthenticated: Boolean(initialUser),
  login: (profile) => {
    const normalized = normalizeUserProfile(profile ?? readStoredUser() ?? DEFAULT_USER_PROFILE);
    writeStoredUser(normalized);
    set({ user: normalized, isAuthenticated: Boolean(normalized) });
  },
  logout: () => {
    writeStoredUser(null);
    set({ user: null, isAuthenticated: false });
  },
}));
