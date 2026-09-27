const PROVISIONAL_AUDIT_SESSION_KEY = 'push-quality-provisional-audit-route-v1:';

export type ProvisionalPushQualityAuditRoute = {
  runId: string;
  projectId: string;
};

const provisionalAuditSessionKey = (runId: string): string => (
  `${PROVISIONAL_AUDIT_SESSION_KEY}${encodeURIComponent(runId)}`
);

export const readProvisionalPushQualityAuditRoute = (
  runId: string,
): ProvisionalPushQualityAuditRoute | null => {
  try {
    const projectId = globalThis.sessionStorage.getItem(
      provisionalAuditSessionKey(runId),
    );
    return projectId ? { runId, projectId } : null;
  } catch {
    return null;
  }
};

export const storeProvisionalPushQualityAuditRoute = (
  route: ProvisionalPushQualityAuditRoute,
): boolean => {
  try {
    globalThis.sessionStorage.setItem(
      provisionalAuditSessionKey(route.runId),
      route.projectId,
    );
    return true;
  } catch {
    return false;
  }
};

export const clearProvisionalPushQualityAuditRoute = (runId: string): void => {
  try {
    globalThis.sessionStorage.removeItem(provisionalAuditSessionKey(runId));
  } catch {
    // The route can still be replaced even when browser storage is unavailable.
  }
};

export const createProvisionalPushQualityAuditId = (): string | null => {
  try {
    const cryptography = globalThis.crypto;
    if (!cryptography) return null;
    if (cryptography.randomUUID) return cryptography.randomUUID();

    const bytes = cryptography.getRandomValues(new Uint8Array(16));
    bytes[6] = (bytes[6] & 0x0f) | 0x40;
    bytes[8] = (bytes[8] & 0x3f) | 0x80;
    const hex = Array.from(bytes, byte => byte.toString(16).padStart(2, '0'))
      .join('');
    return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`;
  } catch {
    return null;
  }
};

export const buildPushQualityRunUrl = (
  runId: string,
  projectId?: string,
): string => {
  const query = projectId
    ? `?projectId=${encodeURIComponent(projectId)}`
    : '';
  return `/ai-agent-testing/push-quality/${encodeURIComponent(runId)}${query}`;
};
