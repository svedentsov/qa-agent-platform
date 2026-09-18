import type {
  PushRowEvaluationCreated,
  PushRowEvaluationRequest,
  PushSemanticCachePolicy,
} from './types';
import {
  acknowledgePushOperation,
  completePushOperation,
  preparePushOperation,
} from './pushOperationJournal';

const FORMAT_VERSION = 2;
const COMMAND_KIND = 'ROW_EVALUATION';
const MAXIMUM_AGE_MS = 60 * 60 * 1_000;
const MAXIMUM_FUTURE_SKEW_MS = 5 * 60 * 1_000;
const UUID_PATTERN =
  /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const ETAG_PATTERN = /^"push-row-[0-9]+"$/;
const CURRENT_OPERATION_KEY_PATTERN = /^push-op-v1:[a-z][a-z0-9-]{1,39}:g[1-9][0-9]{0,8}:[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;
const SHA_256_PATTERN = /^[0-9a-f]{64}$/;
const ROW_RETRY_FINGERPRINT =
  '1bd5ada127022455539f47cc02cef0f66026f11d0080bec71eef3fe80d3d199a';

export const PUSH_QUALITY_PENDING_COMMAND_PREFIX =
  'push-quality:row-command:v2:';

export type PendingPushRowCommand = {
  runId: string;
  rowId: string;
  sourceRowEvaluationId: string;
  sourceEtag: string;
  idempotencyKey: string;
  mode: PushRowEvaluationRequest['mode'];
  semanticCachePolicy: PushSemanticCachePolicy;
  requestFingerprint: string;
  createdAt: string;
  createdRowEvaluationId: string | null;
  statusUrl: string | null;
};

type StoredPendingPushRowCommand = PendingPushRowCommand & {
  version: number;
  kind: typeof COMMAND_KIND;
};

type EnsurePendingPushRowCommand = {
  runId: string;
  rowId: string;
  sourceRowEvaluationId: string;
  sourceEtag: string;
  mode: PushRowEvaluationRequest['mode'];
  semanticCachePolicy: PushSemanticCachePolicy;
  requestFingerprint: string;
};

const storageKey = (runId: string, rowId: string): string => (
  `${PUSH_QUALITY_PENDING_COMMAND_PREFIX}`
  + `${encodeURIComponent(runId)}:${encodeURIComponent(rowId)}`
);

const storage = (): Storage | null => {
  try {
    return typeof window === 'undefined' ? null : window.sessionStorage;
  } catch {
    return null;
  }
};

const operationUuidFactory = (
  createIdempotencyKey: () => string,
): (() => string) => () => {
  const candidate = createIdempotencyKey().trim().toLowerCase();
  if (UUID_PATTERN.test(candidate)) return candidate;
  const secure = globalThis.crypto?.randomUUID?.().toLowerCase();
  if (!secure || !UUID_PATTERN.test(secure)) {
    throw new Error('Secure Push operation identity is unavailable');
  }
  return secure;
};

const rowCreateLifecycle = (command: EnsurePendingPushRowCommand): string => {
  const etagVersion = command.sourceEtag.match(/[0-9]+/)?.[0];
  if (!etagVersion) throw new Error('Push row ETag is invalid');
  return `${command.sourceRowEvaluationId}|etag-${etagVersion}`;
};

const isRecord = (value: unknown): value is Record<string, unknown> => (
  typeof value === 'object' && value !== null && !Array.isArray(value)
);

const validPending = (
  value: unknown,
  runId: string,
  rowId: string,
  currentTime: number,
): value is StoredPendingPushRowCommand => {
  if (!isRecord(value)
    || value.version !== FORMAT_VERSION
    || value.kind !== COMMAND_KIND
    || value.runId !== runId
    || value.rowId !== rowId
    || !UUID_PATTERN.test(runId)
    || !UUID_PATTERN.test(rowId)
    || typeof value.sourceRowEvaluationId !== 'string'
    || !UUID_PATTERN.test(value.sourceRowEvaluationId)
    || typeof value.sourceEtag !== 'string'
    || !ETAG_PATTERN.test(value.sourceEtag)
    || typeof value.idempotencyKey !== 'string'
    || !CURRENT_OPERATION_KEY_PATTERN.test(value.idempotencyKey)
    || (value.mode !== 'SAME_CONTENT' && value.mode !== 'EDITED_CONTENT')
    || (value.semanticCachePolicy !== 'ALLOW_REUSE'
      && value.semanticCachePolicy !== 'BYPASS')
    || typeof value.requestFingerprint !== 'string'
    || !SHA_256_PATTERN.test(value.requestFingerprint)
    || typeof value.createdAt !== 'string') {
    return false;
  }
  const createdAt = Date.parse(value.createdAt);
  const createdId = value.createdRowEvaluationId;
  const statusUrl = value.statusUrl;
  return Number.isFinite(createdAt)
    && createdAt <= currentTime + MAXIMUM_FUTURE_SKEW_MS
    && currentTime - createdAt <= MAXIMUM_AGE_MS
    && (createdId === null
      || (typeof createdId === 'string' && UUID_PATTERN.test(createdId)))
    && (statusUrl === null
      || (typeof statusUrl === 'string'
        && statusUrl.startsWith('/api/v1/push-evaluations/')));
};

const canonicalRequest = (request: PushRowEvaluationRequest): string => (
  request.mode === 'SAME_CONTENT'
    ? JSON.stringify({
      mode: request.mode,
      semanticCachePolicy: request.semanticCachePolicy,
      reason: request.reason,
    })
    : JSON.stringify({
      mode: request.mode,
      title: request.title,
      description: request.description,
      insightTitle: request.insightTitle,
      insightDescription: request.insightDescription,
      semanticCachePolicy: request.semanticCachePolicy,
      reason: request.reason,
    })
);

export const fingerprintPushRowEvaluationRequest = async (
  request: PushRowEvaluationRequest,
): Promise<string> => {
  if (!globalThis.crypto?.subtle) {
    throw new Error('Secure request fingerprint is unavailable');
  }
  const digest = await globalThis.crypto.subtle.digest(
    'SHA-256',
    new TextEncoder().encode(canonicalRequest(request)),
  );
  return Array.from(new Uint8Array(digest))
    .map((byte) => byte.toString(16).padStart(2, '0'))
    .join('');
};

export const fingerprintPushCorrectedRunRequest = async (
  rowEvaluationId: string,
  parentDecisionVersion: number,
  reason: string,
): Promise<string> => {
  if (!globalThis.crypto?.subtle) {
    throw new Error('Secure request fingerprint is unavailable');
  }
  const canonical = JSON.stringify({
    parentDecisionVersion,
    reason,
    rowEvaluationId,
  });
  const digest = await globalThis.crypto.subtle.digest(
    'SHA-256',
    new TextEncoder().encode(canonical),
  );
  return Array.from(new Uint8Array(digest))
    .map((byte) => byte.toString(16).padStart(2, '0'))
    .join('');
};

export const loadPendingPushRowCommand = (
  runId: string,
  rowId: string,
  currentTime = Date.now(),
): PendingPushRowCommand | null => {
  const target = storage();
  if (!target) return null;
  const key = storageKey(runId, rowId);
  try {
    const raw = target.getItem(key);
    if (!raw) return null;
    const parsed: unknown = JSON.parse(raw);
    if (!validPending(parsed, runId, rowId, currentTime)) {
      target.removeItem(key);
      return null;
    }
    return {
      runId: parsed.runId,
      rowId: parsed.rowId,
      sourceRowEvaluationId: parsed.sourceRowEvaluationId,
      sourceEtag: parsed.sourceEtag,
      idempotencyKey: parsed.idempotencyKey,
      mode: parsed.mode,
      semanticCachePolicy: parsed.semanticCachePolicy,
      requestFingerprint: parsed.requestFingerprint,
      createdAt: parsed.createdAt,
      createdRowEvaluationId: parsed.createdRowEvaluationId,
      statusUrl: parsed.statusUrl,
    };
  } catch {
    target.removeItem(key);
    return null;
  }
};

const persist = (command: PendingPushRowCommand): boolean => {
  const target = storage();
  if (!target) return false;
  const stored: StoredPendingPushRowCommand = {
    version: FORMAT_VERSION,
    kind: COMMAND_KIND,
    ...command,
  };
  try {
    target.setItem(
      storageKey(command.runId, command.rowId),
      JSON.stringify(stored),
    );
    return true;
  } catch {
    return false;
  }
};

export const ensurePendingPushRowCommand = (
  command: EnsurePendingPushRowCommand,
  createIdempotencyKey: () => string,
  currentTime = Date.now(),
): PendingPushRowCommand => {
  const existing = loadPendingPushRowCommand(
    command.runId,
    command.rowId,
    currentTime,
  );
  const lifecycleToken = rowCreateLifecycle(command);
  const operation = preparePushOperation({
    kind: 'row-create',
    scope: [command.runId, command.rowId],
    requestFingerprint: command.requestFingerprint,
    lifecycleToken,
  }, currentTime, operationUuidFactory(createIdempotencyKey));
  if (existing
    && existing.sourceRowEvaluationId === command.sourceRowEvaluationId
    && existing.sourceEtag === command.sourceEtag
    && existing.createdRowEvaluationId === null
    && existing.mode === command.mode
    && existing.semanticCachePolicy === command.semanticCachePolicy
    && existing.requestFingerprint === command.requestFingerprint
    && existing.idempotencyKey === operation.idempotencyKey) {
    return existing;
  }
  const created: PendingPushRowCommand = {
    ...command,
    idempotencyKey: operation.idempotencyKey,
    createdAt: operation.createdAt,
    createdRowEvaluationId: null,
    statusUrl: null,
  };
  persist(created);
  return created;
};

export const markPendingPushRowCommandCreated = (
  runId: string,
  rowId: string,
  created: Pick<
    PushRowEvaluationCreated,
    'rowEvaluationId' | 'statusUrl'
  >,
  currentTime = Date.now(),
): PendingPushRowCommand | null => {
  const pending = loadPendingPushRowCommand(runId, rowId, currentTime);
  if (!pending) return null;
  const updated = {
    ...pending,
    createdRowEvaluationId: created.rowEvaluationId,
    statusUrl: created.statusUrl,
  };
  persist(updated);
  acknowledgePushOperation('row-create', [runId, rowId], currentTime);
  return updated;
};

export const clearPendingPushRowCommand = (
  runId: string,
  rowId: string,
  currentTime = Date.now(),
): void => {
  completePushOperation('row-create', [runId, rowId], currentTime);
  const target = storage();
  if (!target) return;
  try {
    target.removeItem(storageKey(runId, rowId));
  } catch {
    // The server remains authoritative when browser storage is unavailable.
  }
};

export const ensurePendingPushRowRetryKey = (
  runId: string,
  rowId: string,
  rowEvaluationId: string,
  createIdempotencyKey: () => string,
  currentTime = Date.now(),
): string => {
  const scope = [runId, rowId, rowEvaluationId] as const;
  const lifecycleToken = `${rowEvaluationId}|retry`;
  return preparePushOperation({
    kind: 'row-retry',
    scope,
    requestFingerprint: ROW_RETRY_FINGERPRINT,
    lifecycleToken,
  }, currentTime, operationUuidFactory(createIdempotencyKey)).idempotencyKey;
};

export const clearPendingPushRowRetryKey = (
  runId: string,
  rowId: string,
  rowEvaluationId: string,
  currentTime = Date.now(),
): void => {
  completePushOperation(
    'row-retry',
    [runId, rowId, rowEvaluationId],
    currentTime,
  );
};

export const ensurePendingCorrectedRunKey = (
  runId: string,
  rowId: string,
  rowEvaluationId: string,
  parentDecisionVersion: number,
  requestFingerprint: string,
  createIdempotencyKey: () => string,
  currentTime = Date.now(),
): string => {
  const scope = [runId, rowId, rowEvaluationId] as const;
  const lifecycleToken = `${rowEvaluationId}|decision-${parentDecisionVersion}`;
  return preparePushOperation({
    kind: 'corrected-run',
    scope,
    requestFingerprint,
    lifecycleToken,
  }, currentTime, operationUuidFactory(createIdempotencyKey)).idempotencyKey;
};

export const clearPendingCorrectedRunKey = (
  runId: string,
  rowId: string,
  rowEvaluationId: string,
  currentTime = Date.now(),
): void => {
  completePushOperation(
    'corrected-run',
    [runId, rowId, rowEvaluationId],
    currentTime,
  );
};
