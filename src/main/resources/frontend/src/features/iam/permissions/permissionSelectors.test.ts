import { describe, expect, it } from 'vitest';
import type { UserProfile } from '../../../state/useUserStore';
import { can, canAny, canUseAdminControlPlane, hasRole, PERMISSIONS } from './permissionSelectors';

const profile: UserProfile = {
  id: '42',
  name: 'Admin',
  email: 'admin@example.test',
  initials: 'AD',
  roles: ['ROLE_ADMIN'],
  permissions: ['IAM_USERS_VIEW', 'IAM_ROLES_VIEW'],
};

describe('IAM permission selectors', () => {
  it('normalizes role prefixes but never infers permissions from browser state', () => {
    expect(hasRole(profile, 'ADMIN')).toBe(true);
    expect(hasRole(profile, 'ROLE_ADMIN')).toBe(true);
    expect(can(profile, PERMISSIONS.IAM_USERS_VIEW)).toBe(true);
    expect(can(profile, PERMISSIONS.IAM_USERS_MANAGE)).toBe(false);
  });

  it('requires both ADMIN role and the control-plane permission', () => {
    expect(canUseAdminControlPlane(profile, PERMISSIONS.IAM_USERS_VIEW)).toBe(true);
    expect(canUseAdminControlPlane({ ...profile, roles: ['USER'] }, PERMISSIONS.IAM_USERS_VIEW)).toBe(false);
    expect(canUseAdminControlPlane({ ...profile, permissions: [] }, PERMISSIONS.IAM_USERS_VIEW)).toBe(false);
  });

  it('denies unknown or empty capabilities and supports any-of checks', () => {
    expect(can(profile, '')).toBe(false);
    expect(can(profile, 'INVENTED_PERMISSION')).toBe(false);
    expect(canAny(profile, ['INVENTED_PERMISSION', PERMISSIONS.IAM_ROLES_VIEW])).toBe(true);
  });
});
