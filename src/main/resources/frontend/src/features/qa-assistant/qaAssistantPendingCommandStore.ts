import type { QaAssistantScope, StartRunRequest } from './types';

const FORMAT_VERSION = 1;
const COMMAND_KIND = 'START_RUN';
const MAXIMUM_AGE_MS = 30 * 60 * 1_000;
const MAXIMUM_FUTURE_SKEW_MS = 5 * 60 * 1_000;
const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const HASH_PATTERN = /^[0-9a-f]{64}$/;
const IDEMPOTENCY_KEY_PATTERN = /^[A-Za-z0-9][A-Za-z0-9._:/-]{0,159}$/;

export interface PendingStartCommand {
  fingerprint: string;
  request: StartRunRequest;
}

interface StoredPendingStartCommand extends PendingStartCommand {
  version: number;
  kind: typeof COMMAND_KIND;
}

const key = (scope: QaAssistantScope) => [
  'qa-assistant',
  'pending-start',
  `v${FORMAT_VERSION}`,
  scope.tenantId,
  scope.projectId,
  scope.sessionId,
  scope.workspaceId,
].map(encodeURIComponent).join(':');

const isRecord = (value: unknown): value is Record<string, unknown> => (
  typeof value === 'object' && value !== null && !Array.isArray(value)
);

const sameScope = (left: QaAssistantScope, right: QaAssistantScope) => (
  left.tenantId === right.tenantId
  && left.projectId === right.projectId
  && left.sessionId === right.sessionId
  && left.workspaceId === right.workspaceId
);

const validScope = (value: unknown): value is QaAssistantScope => {
  if (!isRecord(value)) return false;
  return typeof value.tenantId === 'string' && value.tenantId.length > 0
    && typeof value.projectId === 'string' && UUID_PATTERN.test(value.projectId)
    && typeof value.sessionId === 'string' && UUID_PATTERN.test(value.sessionId)
    && typeof value.workspaceId === 'string' && UUID_PATTERN.test(value.workspaceId);
};

const validApproval = (value: unknown) => {
  if (value === null || value === undefined) return true;
  return isRecord(value)
    && typeof value.approvalId === 'string'
    && UUID_PATTERN.test(value.approvalId)
    && typeof value.serverReceiptRef === 'string'
    && HASH_PATTERN.test(value.serverReceiptRef);
};

const validRequest = (
  value: unknown,
  expectedScope: QaAssistantScope,
  currentTime: number,
): value is StartRunRequest => {
  if (!isRecord(value) || !validScope(value.scope) || !sameScope(value.scope, expectedScope)) {
    return false;
  }
  const requestedAt = typeof value.requestedAt === 'string'
    ? Date.parse(value.requestedAt)
    : Number.NaN;
  return typeof value.runId === 'string' && UUID_PATTERN.test(value.runId)
    && typeof value.planHash === 'string' && HASH_PATTERN.test(value.planHash)
    && value.executionConfirmed === true
    && validApproval(value.dangerousApproval)
    && typeof value.idempotencyKey === 'string'
    && IDEMPOTENCY_KEY_PATTERN.test(value.idempotencyKey)
    && Number.isFinite(requestedAt)
    && requestedAt <= currentTime + MAXIMUM_FUTURE_SKEW_MS
    && currentTime - requestedAt <= MAXIMUM_AGE_MS;
};

const storage = () => {
  try {
    return typeof window === 'undefined' ? null : window.sessionStorage;
  } catch {
    return null;
  }
};

const readPendingStartCommand = (
  scope: QaAssistantScope,
  currentTime: number,
): PendingStartCommand | null => {
  const target = storage();
  if (!target) return null;
  const storageKey = key(scope);
  try {
    const raw = target.getItem(storageKey);
    if (!raw) return null;
    const parsed: unknown = JSON.parse(raw);
    if (!isRecord(parsed)
      || parsed.version !== FORMAT_VERSION
      || parsed.kind !== COMMAND_KIND
      || typeof parsed.fingerprint !== 'string'
      || !parsed.fingerprint
      || parsed.fingerprint.length > 512
      || !validRequest(parsed.request, scope, currentTime)) {
      target.removeItem(storageKey);
      return null;
    }
    return {
      fingerprint: parsed.fingerprint,
      request: parsed.request,
    };
  } catch {
    target.removeItem(storageKey);
    return null;
  }
};

export const peekPendingStartCommand = (
  scope: QaAssistantScope,
  currentTime = Date.now(),
): PendingStartCommand | null => readPendingStartCommand(scope, currentTime);

export const loadPendingStartCommand = (
  scope: QaAssistantScope,
  fingerprint: string,
  currentTime = Date.now(),
): PendingStartCommand | null => {
  const pending = readPendingStartCommand(scope, currentTime);
  if (!pending) return null;
  if (pending.fingerprint === fingerprint) return pending;
  clearPendingStartCommand(scope);
  return null;
};

export const savePendingStartCommand = (
  scope: QaAssistantScope,
  command: PendingStartCommand,
) => {
  const target = storage();
  if (!target || !command.fingerprint || command.fingerprint.length > 512
    || !validRequest(command.request, scope, Date.now())) return false;
  const stored: StoredPendingStartCommand = {
    version: FORMAT_VERSION,
    kind: COMMAND_KIND,
    fingerprint: command.fingerprint,
    request: command.request,
  };
  try {
    target.setItem(key(scope), JSON.stringify(stored));
    return true;
  } catch {
    return false;
  }
};

export const clearPendingStartCommand = (scope: QaAssistantScope) => {
  const target = storage();
  if (!target) return;
  try {
    target.removeItem(key(scope));
  } catch {
    // The server remains the source of truth when browser storage is unavailable.
  }
};
