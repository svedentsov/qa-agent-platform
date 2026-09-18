import type {UserProfile} from '../../../state/useUserStore';

export const PERMISSIONS = {
    PLATFORM_USE: 'PLATFORM_USE',
    IAM_USERS_VIEW: 'IAM_USERS_VIEW',
    IAM_USERS_MANAGE: 'IAM_USERS_MANAGE',
    IAM_ROLES_VIEW: 'IAM_ROLES_VIEW',
    IAM_ROLES_MANAGE: 'IAM_ROLES_MANAGE',
    SYSTEM_SETTINGS_VIEW: 'SYSTEM_SETTINGS_VIEW',
    SYSTEM_SETTINGS_MANAGE: 'SYSTEM_SETTINGS_MANAGE',
    PUSH_QUALITY_PROMPT_EDIT: 'PUSH_QUALITY_PROMPT_EDIT',
    PUSH_QUALITY_PROFILE_READ: 'PUSH_QUALITY_PROFILE_READ',
    PUSH_QUALITY_PROFILE_EDIT: 'PUSH_QUALITY_PROFILE_EDIT',
    PUSH_QUALITY_EVALUATOR_APPROVE: 'PUSH_QUALITY_EVALUATOR_APPROVE',
    PUSH_QUALITY_LLM_TRACE_READ: 'PUSH_QUALITY_LLM_TRACE_READ',
} as const;

export type PermissionCode = string;
export type RoleCode = string;

const normalize = (value: string): string => value.trim().toUpperCase();
const normalizeRole = (value: string): string => normalize(value).replace(/^ROLE_/, '');

export const hasRole = (profile: UserProfile | null | undefined, role: RoleCode): boolean => {
    const expected = normalizeRole(role);
    return Boolean(expected && profile?.roles?.some((candidate) => normalizeRole(candidate) === expected));
};

export const can = (profile: UserProfile | null | undefined, permission: PermissionCode): boolean => {
    const expected = normalize(permission);
    return Boolean(expected && profile?.permissions?.some((candidate) => normalize(candidate) === expected));
};

export const canAny = (profile: UserProfile | null | undefined, permissions: PermissionCode[]): boolean =>
    permissions.some((permission) => can(profile, permission));

export const canUseAdminControlPlane = (
    profile: UserProfile | null | undefined,
    permission: PermissionCode,
): boolean => hasRole(profile, 'ADMIN') && can(profile, permission);
