import type { UserProfile } from '../../../state/useUserStore';

const isAdminCandidate = (profile?: UserProfile | null): boolean => (
  Boolean(profile?.roles?.some((role) => role.trim().toUpperCase().replace(/^ROLE_/, '') === 'ADMIN'))
);

/**
 * Keep Audit discoverable in the main navigation for administrators.
 * The page and backend still enforce rollout flags and Audit permissions.
 */
export const useAuditNavigationCapability = (profile?: UserProfile | null): boolean => (
  isAdminCandidate(profile)
);
