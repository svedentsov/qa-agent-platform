import type {
  PushRowEvaluationCreated,
  PushRowEvaluationRequest,
  PushSemanticCachePolicy,
} from './types';
import {
  acknowledgePushOperation,
  adoptLegacyPushOperation,
  completePushOperation,
  preparePushOperation,
  readPushOperation,
} from './pushOperationJournal';

const FORMAT_VERSION = 2;
const COMMAND_KIND = 'ROW_EVALUATION';
const MAXIMUM_AGE_MS = 60 * 60 * 1_000;
const MAXIMUM_FUTURE_SKEW_MS = 5 * 60 * 1_000;
const UUID_PATTERN =
  /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const ETAG_PATTERN = /^"push-row-[0-9]+"$/;
const IDEMPOTENCY_KEY_PATTERN =
  /^[A-Za-z0-9][A-Za-z0-9._:/-]{0,159}$/;
const SHA_256_PATTERN = /^[0-9a-f]{64}$/;
const ROW_RETRY_FINGERPRINT =
  '1bd5ada127022455539f47cc02cef0f66026f11d0080bec71eef3fe80d3d199a';

export const PUSH_QUALITY_PENDING_COMMAND_PREFIX =
  'push-quality:row-command:v2:';
export const PUSH_QUALITY_PENDING_RETRY_PREFIX =
  'push-quality:row-retry:v1:';
export const PUSH_QUALITY_PENDING_CORRECTED_RUN_PREFIX =
  'push-quality:corrected-run:v1:';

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
    || !IDEMPOTENCY_KEY_PATTERN.test(value.idempotencyKey)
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
  readPushOperation('row-create', [runId, rowId], currentTime);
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
  if (existing
    && existing.sourceRowEvaluationId === command.sourceRowEvaluationId
    && existing.sourceEtag === command.sourceEtag
    && existing.createdRowEvaluationId === null
    && existing.mode === command.mode
    && existing.semanticCachePolicy === command.semanticCachePolicy
    && existing.requestFingerprint === command.requestFingerprint) {
    adoptLegacyPushOperation({
      kind: 'row-create',
      scope: [command.runId, command.rowId],
      requestFingerprint: command.requestFingerprint,
      lifecycleToken,
      idempotencyKey: existing.idempotencyKey,
      createdAt: existing.createdAt,
    }, currentTime);
  }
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

type StoredPendingPushRowRetry = {
  version: 1;
  kind: 'ROW_EVALUATION_RETRY';
  runId: string;
  rowId: string;
  rowEvaluationId: string;
  idempotencyKey: string;
  createdAt: string;
};

const retryStorageKey = (
  runId: string,
  rowId: string,
  rowEvaluationId: string,
): string => (
  `${PUSH_QUALITY_PENDING_RETRY_PREFIX}`
  + `${encodeURIComponent(runId)}:${encodeURIComponent(rowId)}:`
  + encodeURIComponent(rowEvaluationId)
);

const validPendingRetry = (
  value: unknown,
  runId: string,
  rowId: string,
  rowEvaluationId: string,
  currentTime: number,
): value is StoredPendingPushRowRetry => {
  if (!isRecord(value)
    || value.version !== 1
    || value.kind !== 'ROW_EVALUATION_RETRY'
    || value.runId !== runId
    || value.rowId !== rowId
    || value.rowEvaluationId !== rowEvaluationId
    || !UUID_PATTERN.test(runId)
    || !UUID_PATTERN.test(rowId)
    || !UUID_PATTERN.test(rowEvaluationId)
    || typeof value.idempotencyKey !== 'string'
    || !IDEMPOTENCY_KEY_PATTERN.test(value.idempotencyKey)
    || typeof value.createdAt !== 'string') {
    return false;
  }
  const createdAt = Date.parse(value.createdAt);
  return Number.isFinite(createdAt)
    && createdAt <= currentTime + MAXIMUM_FUTURE_SKEW_MS
    && currentTime - createdAt <= MAXIMUM_AGE_MS;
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
  const target = storage();
  const key = retryStorageKey(runId, rowId, rowEvaluationId);
  if (target) try {
    const raw = target.getItem(key);
    const parsed: unknown = raw ? JSON.parse(raw) : null;
    if (validPendingRetry(
      parsed,
      runId,
      rowId,
      rowEvaluationId,
      currentTime,
    )) {
      adoptLegacyPushOperation({
        kind: 'row-retry',
        scope,
        requestFingerprint: ROW_RETRY_FINGERPRINT,
        lifecycleToken,
        idempotencyKey: parsed.idempotencyKey,
        createdAt: parsed.createdAt,
      }, currentTime);
    }
    target.removeItem(key);
  } catch {
    // The privacy-safe in-memory journal remains available.
  }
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
  const target = storage();
  if (!target) return;
  try {
    target.removeItem(retryStorageKey(runId, rowId, rowEvaluationId));
  } catch {
    // Exact server-side idempotency still protects an acknowledged retry.
  }
};

type StoredPendingCorrectedRun = {
  version: 1;
  kind: 'CORRECTED_RUN';
  runId: string;
  rowId: string;
  rowEvaluationId: string;
  parentDecisionVersion: number;
  requestFingerprint: string;
  idempotencyKey: string;
  createdAt: string;
};

const correctedRunStorageKey = (
  runId: string,
  rowId: string,
  rowEvaluationId: string,
): string => (
  `${PUSH_QUALITY_PENDING_CORRECTED_RUN_PREFIX}`
  + `${encodeURIComponent(runId)}:${encodeURIComponent(rowId)}:`
  + encodeURIComponent(rowEvaluationId)
);

const validPendingCorrectedRun = (
  value: unknown,
  runId: string,
  rowId: string,
  rowEvaluationId: string,
  parentDecisionVersion: number,
  requestFingerprint: string,
  currentTime: number,
): value is StoredPendingCorrectedRun => {
  if (!isRecord(value)
    || value.version !== 1
    || value.kind !== 'CORRECTED_RUN'
    || value.runId !== runId
    || value.rowId !== rowId
    || value.rowEvaluationId !== rowEvaluationId
    || value.parentDecisionVersion !== parentDecisionVersion
    || value.requestFingerprint !== requestFingerprint
    || !UUID_PATTERN.test(runId)
    || !UUID_PATTERN.test(rowId)
    || !UUID_PATTERN.test(rowEvaluationId)
    || !Number.isSafeInteger(parentDecisionVersion)
    || parentDecisionVersion < 0
    || !SHA_256_PATTERN.test(requestFingerprint)
    || typeof value.idempotencyKey !== 'string'
    || !IDEMPOTENCY_KEY_PATTERN.test(value.idempotencyKey)
    || typeof value.createdAt !== 'string') {
    return false;
  }
  const createdAt = Date.parse(value.createdAt);
  return Number.isFinite(createdAt)
    && createdAt <= currentTime + MAXIMUM_FUTURE_SKEW_MS
    && currentTime - createdAt <= MAXIMUM_AGE_MS;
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
  const target = storage();
  const key = correctedRunStorageKey(runId, rowId, rowEvaluationId);
  if (target) try {
    const raw = target.getItem(key);
    const parsed: unknown = raw ? JSON.parse(raw) : null;
    if (validPendingCorrectedRun(
      parsed,
      runId,
      rowId,
      rowEvaluationId,
      parentDecisionVersion,
      requestFingerprint,
      currentTime,
    )) {
      adoptLegacyPushOperation({
        kind: 'corrected-run',
        scope,
        requestFingerprint,
        lifecycleToken,
        idempotencyKey: parsed.idempotencyKey,
        createdAt: parsed.createdAt,
      }, currentTime);
    }
    target.removeItem(key);
  } catch {
    // The privacy-safe in-memory journal remains available.
  }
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
  const target = storage();
  if (!target) return;
  try {
    target.removeItem(correctedRunStorageKey(
      runId,
      rowId,
      rowEvaluationId,
    ));
  } catch {
    // Server-side idempotency remains authoritative.
  }
};
