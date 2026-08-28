export const PUSH_OPERATION_JOURNAL_VERSION = 3;
export const PUSH_OPERATION_JOURNAL_PREFIX =
  'push-quality:operation-journal:v3:';

const MAXIMUM_AGE_MS = 60 * 60 * 1_000;
const MAXIMUM_FUTURE_SKEW_MS = 5 * 60 * 1_000;
const MAXIMUM_GENERATION = 999_999_999;
const UUID_PATTERN =
  /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const SHA_256_PATTERN = /^[0-9a-f]{64}$/;
const LEGACY_KEY_PATTERN = /^[A-Za-z0-9][A-Za-z0-9._:/-]{0,199}$/;
const VERSIONED_KEY_PATTERN = new RegExp(
  '^push-op-v1:([a-z][a-z0-9-]{1,39}):g([1-9][0-9]{0,8}):'
  + '([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-'
  + '[0-9a-f]{4}-[0-9a-f]{12})$',
);
const LIFECYCLE_TOKEN_PATTERN = /^[A-Za-z0-9][A-Za-z0-9._:/|=-]{0,319}$/;

export const PUSH_OPERATION_KINDS = [
  'run-retry',
  'row-create',
  'row-retry',
  'row-cancel',
  'corrected-run',
  'corrected-export',
  'personalization-decision',
  'personalization-send',
  'personalization-outcome',
  'golden-program-create',
  'golden-participants-assign',
  'golden-risk-decisions',
  'golden-registry-freeze',
  'golden-corpus-import',
  'golden-overlap-review',
  'golden-corpus-attest',
  'golden-corpus-freeze',
  'golden-labeling-start',
  'golden-readiness-assess',
  'golden-labeling-expand',
  'golden-policy-publish',
  'golden-release-materialize',
  'golden-release-decision',
] as const;

export type PushOperationKind = typeof PUSH_OPERATION_KINDS[number];
export type PushOperationState =
  | 'PENDING'
  | 'ACKNOWLEDGED'
  | 'TERMINAL';

export type PreparedPushOperation = {
  kind: PushOperationKind;
  scope: readonly string[];
  requestFingerprint: string;
  lifecycleToken: string;
  generation: number;
  idempotencyKey: string;
  createdAt: string;
  occurredAt: string | null;
  state: PushOperationState;
};

type StoredPushOperation = PreparedPushOperation & {
  version: typeof PUSH_OPERATION_JOURNAL_VERSION;
};

type PreparePushOperation = {
  kind: PushOperationKind;
  scope: readonly string[];
  requestFingerprint: string;
  lifecycleToken: string;
  captureOccurredAt?: boolean;
  occurredAt?: string;
};

type AdoptLegacyPushOperation = PreparePushOperation & {
  idempotencyKey: string;
  createdAt: string;
  occurredAt?: string | null;
};

const volatileJournal = new Map<string, string>();

const browserStorage = (): Storage | null => {
  try {
    return typeof window === 'undefined' ? null : window.sessionStorage;
  } catch {
    return null;
  }
};

const isRecord = (value: unknown): value is Record<string, unknown> => (
  typeof value === 'object' && value !== null && !Array.isArray(value)
);

const isKind = (value: unknown): value is PushOperationKind => (
  typeof value === 'string'
  && (PUSH_OPERATION_KINDS as readonly string[]).includes(value)
);

const normalizedScope = (scope: readonly string[]): readonly string[] => {
  if (scope.length < 1 || scope.length > 4) {
    throw new Error('Push operation scope must contain 1..4 identifiers');
  }
  return scope.map((value) => {
    const normalized = value.trim().toLowerCase();
    if (!UUID_PATTERN.test(normalized)) {
      throw new Error('Push operation scope must contain UUID identifiers');
    }
    return normalized;
  });
};

const normalizedFingerprint = (value: string): string => {
  const normalized = value.trim();
  if (!SHA_256_PATTERN.test(normalized)) {
    throw new Error('Push operation request fingerprint must be SHA-256');
  }
  return normalized;
};

const normalizedLifecycleToken = (value: string): string => {
  const normalized = value.trim();
  if (!LIFECYCLE_TOKEN_PATTERN.test(normalized)) {
    throw new Error('Push operation lifecycle token is invalid');
  }
  return normalized;
};

const scopeMatches = (
  left: readonly string[],
  right: readonly string[],
): boolean => left.length === right.length
  && left.every((value, index) => value === right[index]);

const storageKey = (
  kind: PushOperationKind,
  scope: readonly string[],
): string => `${PUSH_OPERATION_JOURNAL_PREFIX}${kind}:`
  + scope.map(encodeURIComponent).join(':');

const readRaw = (key: string): string | null => {
  try {
    const target = browserStorage();
    return target
      ? target.getItem(key)
      : volatileJournal.get(key) ?? null;
  } catch {
    return volatileJournal.get(key) ?? null;
  }
};

const writeRaw = (key: string, value: string): void => {
  try {
    const target = browserStorage();
    if (target) {
      target.setItem(key, value);
      volatileJournal.delete(key);
    } else {
      volatileJournal.set(key, value);
    }
  } catch {
    volatileJournal.set(key, value);
  }
};

const removeRaw = (key: string): void => {
  volatileJournal.delete(key);
  try {
    browserStorage()?.removeItem(key);
  } catch {
    // The server ledger remains authoritative.
  }
};

const validInstant = (value: unknown, currentTime: number): value is string => {
  if (typeof value !== 'string') return false;
  const parsed = Date.parse(value);
  return Number.isFinite(parsed)
    && parsed <= currentTime + MAXIMUM_FUTURE_SKEW_MS
    && currentTime - parsed <= MAXIMUM_AGE_MS;
};

const validStored = (
  value: unknown,
  expectedKind: PushOperationKind,
  expectedScope: readonly string[],
  currentTime: number,
): value is StoredPushOperation => {
  if (!isRecord(value)
    || value.version !== PUSH_OPERATION_JOURNAL_VERSION
    || value.kind !== expectedKind
    || !Array.isArray(value.scope)
    || !value.scope.every((part) => (
      typeof part === 'string' && UUID_PATTERN.test(part)
    ))
    || !scopeMatches(value.scope as string[], expectedScope)
    || typeof value.requestFingerprint !== 'string'
    || !SHA_256_PATTERN.test(value.requestFingerprint)
    || typeof value.lifecycleToken !== 'string'
    || !LIFECYCLE_TOKEN_PATTERN.test(value.lifecycleToken)
    || !Number.isSafeInteger(value.generation)
    || (value.generation as number) < 0
    || (value.generation as number) > MAXIMUM_GENERATION
    || typeof value.idempotencyKey !== 'string'
    || !LEGACY_KEY_PATTERN.test(value.idempotencyKey)
    || !validInstant(value.createdAt, currentTime)
    || (value.occurredAt !== null
      && !validInstant(value.occurredAt, currentTime))
    || (value.state !== 'PENDING'
      && value.state !== 'ACKNOWLEDGED'
      && value.state !== 'TERMINAL')) {
    return false;
  }
  if (value.generation === 0) {
    return !value.idempotencyKey.startsWith('push-op-v1:');
  }
  const versionedKey = value.idempotencyKey.match(VERSIONED_KEY_PATTERN);
  return versionedKey !== null
    && versionedKey[1] === expectedKind
    && Number(versionedKey[2]) === value.generation;
};

export const readPushOperation = (
  kind: PushOperationKind,
  rawScope: readonly string[],
  currentTime = Date.now(),
): PreparedPushOperation | null => {
  const scope = normalizedScope(rawScope);
  const key = storageKey(kind, scope);
  const raw = readRaw(key);
  if (!raw) return null;
  try {
    const parsed: unknown = JSON.parse(raw);
    if (!validStored(parsed, kind, scope, currentTime)) {
      removeRaw(key);
      return null;
    }
    return parsed;
  } catch {
    removeRaw(key);
    return null;
  }
};

const secureUuid = (): string => {
  const value = globalThis.crypto?.randomUUID?.().toLowerCase();
  if (!value || !UUID_PATTERN.test(value)) {
    throw new Error('Secure Push operation identity is unavailable');
  }
  return value;
};

const persist = (operation: PreparedPushOperation): PreparedPushOperation => {
  const stored: StoredPushOperation = {
    version: PUSH_OPERATION_JOURNAL_VERSION,
    ...operation,
  };
  writeRaw(storageKey(operation.kind, operation.scope), JSON.stringify(stored));
  return operation;
};

export const preparePushOperation = (
  input: PreparePushOperation,
  currentTime = Date.now(),
  createUuid: () => string = secureUuid,
): PreparedPushOperation => {
  if (!isKind(input.kind)) throw new Error('Push operation kind is invalid');
  const scope = normalizedScope(input.scope);
  const requestFingerprint = normalizedFingerprint(input.requestFingerprint);
  const lifecycleToken = normalizedLifecycleToken(input.lifecycleToken);
  const existing = readPushOperation(input.kind, scope, currentTime);
  if (existing
    && existing.state !== 'TERMINAL'
    && existing.requestFingerprint === requestFingerprint
    && existing.lifecycleToken === lifecycleToken) {
    return existing;
  }
  const generation = (existing?.generation ?? 0) + 1;
  if (generation > MAXIMUM_GENERATION) {
    throw new Error('Push operation generation is exhausted');
  }
  const uuid = createUuid().trim().toLowerCase();
  if (!UUID_PATTERN.test(uuid)) {
    throw new Error('Push operation UUID is invalid');
  }
  const createdAt = new Date(currentTime).toISOString();
  const occurredAt = input.occurredAt ?? (
    input.captureOccurredAt ? createdAt : null
  );
  if (occurredAt !== null && !validInstant(occurredAt, currentTime)) {
    throw new Error('Push operation occurredAt is invalid');
  }
  return persist({
    kind: input.kind,
    scope,
    requestFingerprint,
    lifecycleToken,
    generation,
    idempotencyKey: `push-op-v1:${input.kind}:g${generation}:${uuid}`,
    createdAt,
    occurredAt,
    state: 'PENDING',
  });
};

export const adoptLegacyPushOperation = (
  input: AdoptLegacyPushOperation,
  currentTime = Date.now(),
): PreparedPushOperation | null => {
  const scope = normalizedScope(input.scope);
  const existing = readPushOperation(input.kind, scope, currentTime);
  if (existing) return existing;
  if (!LEGACY_KEY_PATTERN.test(input.idempotencyKey)
    || input.idempotencyKey.startsWith('push-op-v1:')
    || !validInstant(input.createdAt, currentTime)
    || (input.occurredAt != null
      && !validInstant(input.occurredAt, currentTime))) {
    return null;
  }
  return persist({
    kind: input.kind,
    scope,
    requestFingerprint: normalizedFingerprint(input.requestFingerprint),
    lifecycleToken: normalizedLifecycleToken(input.lifecycleToken),
    generation: 0,
    idempotencyKey: input.idempotencyKey,
    createdAt: input.createdAt,
    occurredAt: input.occurredAt ?? null,
    state: 'PENDING',
  });
};

const transition = (
  kind: PushOperationKind,
  scope: readonly string[],
  state: Exclude<PushOperationState, 'PENDING'>,
  currentTime: number,
): PreparedPushOperation | null => {
  const current = readPushOperation(kind, scope, currentTime);
  return current ? persist({ ...current, state }) : null;
};

export const acknowledgePushOperation = (
  kind: PushOperationKind,
  scope: readonly string[],
  currentTime = Date.now(),
): PreparedPushOperation | null => transition(
  kind,
  scope,
  'ACKNOWLEDGED',
  currentTime,
);

export const completePushOperation = (
  kind: PushOperationKind,
  scope: readonly string[],
  currentTime = Date.now(),
): PreparedPushOperation | null => transition(
  kind,
  scope,
  'TERMINAL',
  currentTime,
);

export const clearPushOperation = (
  kind: PushOperationKind,
  rawScope: readonly string[],
): void => {
  const scope = normalizedScope(rawScope);
  removeRaw(storageKey(kind, scope));
};

const canonicalJson = (value: unknown): string => {
  if (value === null) return 'null';
  if (typeof value === 'string' || typeof value === 'boolean') {
    return JSON.stringify(value);
  }
  if (typeof value === 'number') {
    if (!Number.isFinite(value)) {
      throw new Error('Push operation payload contains a non-finite number');
    }
    return JSON.stringify(value);
  }
  if (Array.isArray(value)) {
    return `[${value.map(canonicalJson).join(',')}]`;
  }
  if (isRecord(value)) {
    return `{${Object.keys(value)
      .filter((key) => value[key] !== undefined)
      .sort()
      .map((key) => `${JSON.stringify(key)}:${canonicalJson(value[key])}`)
      .join(',')}}`;
  }
  throw new Error('Push operation payload is not canonicalizable');
};

export const fingerprintPushOperationPayload = async (
  payload: unknown,
): Promise<string> => {
  if (!globalThis.crypto?.subtle) {
    throw new Error('Secure Push operation fingerprint is unavailable');
  }
  const digest = await globalThis.crypto.subtle.digest(
    'SHA-256',
    new TextEncoder().encode(canonicalJson(payload)),
  );
  return Array.from(new Uint8Array(digest))
    .map((byte) => byte.toString(16).padStart(2, '0'))
    .join('');
};
