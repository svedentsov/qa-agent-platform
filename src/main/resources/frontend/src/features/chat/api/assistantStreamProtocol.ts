import {
  ASSISTANT_SCHEMA_VERSION,
  type AssistantErrorCode,
  type AssistantEventType,
  type AssistantTurnOutcome,
  type AssistantTurnEventEnvelope,
} from '../../../generated/assistantContract';
import type {
  AssistantArtifact,
  AssistantStreamEventMetadata,
  SourceCitation,
  UniversalStreamResponse,
} from '../types/chatTypes';
import type { AgentRuntimeJsonObject } from '../types/agentRuntimeTypes';

const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const SHA_256_PATTERN = /^[0-9a-f]{64}$/i;
const DATE_TIME_PATTERN = /^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2}):(\d{2})(?:\.\d+)?(?:Z|[+-](\d{2}):(\d{2}))$/;
const KNOWN_EVENT_TYPES = new Set<AssistantEventType>([
  'run_started',
  'progress',
  'content',
  'sources',
  'code',
  'statistics',
  'trace',
  'artifact',
  'completed',
  'failed',
]);
const OUTCOMES = new Set<AssistantTurnOutcome>([
  'SUCCEEDED', 'FAILED', 'SKIPPED', 'BLOCKED', 'PARTIAL', 'TIMED_OUT', 'CANCELLED',
  'PENDING_APPROVAL', 'CONTROLLED_STOP', 'PROVIDER_ERROR', 'BUDGET_EXHAUSTED',
]);
const ERROR_CODES = new Set<AssistantErrorCode>([
  'VALIDATION', 'AUTHORIZATION', 'POLICY_DENIED', 'DEPENDENCY_UNAVAILABLE', 'TIMEOUT',
  'CONFLICT', 'INTEGRITY_FAILURE', 'PAYLOAD_TOO_LARGE', 'PROVIDER_FAILURE', 'INTERNAL_FAILURE',
]);
const ENVELOPE_FIELDS = new Set([
  'schemaVersion', 'eventId', 'sequence', 'runId', 'sessionId', 'correlationId',
  'provenance', 'eventType', 'occurredAt', 'payload',
]);

const metadataByEvent = new WeakMap<object, AssistantStreamEventMetadata>();

export class AssistantStreamProtocolError extends Error {
  readonly code = 'ASSISTANT_STREAM_PROTOCOL_ERROR';

  constructor(message: string) {
    super(message);
    this.name = 'AssistantStreamProtocolError';
  }
}

const fail = (message: string): never => {
  throw new AssistantStreamProtocolError(message);
};

const isRecord = (value: unknown): value is Record<string, unknown> => (
  typeof value === 'object' && value !== null && !Array.isArray(value)
);

const requiredString = (record: Record<string, unknown>, field: string): string => {
  const value = record[field];
  if (typeof value !== 'string' || !value.trim()) {
    fail(`Assistant event field ${field} must be a non-empty string`);
  }
  return value as string;
};

const stringValue = (record: Record<string, unknown>, field: string): string => {
  const value = record[field];
  if (typeof value !== 'string') fail(`Assistant event field ${field} must be a string`);
  return value as string;
};

const optionalString = (record: Record<string, unknown>, field: string): string | undefined => {
  const value = record[field];
  if (value === undefined || value === null) return undefined;
  if (typeof value !== 'string') fail(`Assistant event field ${field} must be a string`);
  return value as string;
};

const uuid = (value: unknown, field: string, nullable = false): string | null => {
  if (nullable && (value === undefined || value === null)) return null;
  if (typeof value !== 'string' || !UUID_PATTERN.test(value)) {
    fail(`Assistant event field ${field} must be a UUID`);
  }
  return (value as string).toLowerCase();
};

const sseField = (eventText: string, expectedField: string): string | null => {
  for (const line of eventText.split(/\r?\n/)) {
    const separatorIndex = line.indexOf(':');
    const field = separatorIndex === -1 ? line : line.slice(0, separatorIndex);
    if (field !== expectedField) continue;
    const value = separatorIndex === -1 ? '' : line.slice(separatorIndex + 1).trimStart();
    return value || null;
  }
  return null;
};

const dataPayload = (eventText: string): string | null => {
  const dataLines: string[] = [];
  for (const line of eventText.split(/\r?\n/)) {
    if (!line || line.startsWith(':')) continue;
    const separatorIndex = line.indexOf(':');
    const field = separatorIndex === -1 ? line : line.slice(0, separatorIndex);
    let value = separatorIndex === -1 ? '' : line.slice(separatorIndex + 1);
    if (value.startsWith(' ')) value = value.slice(1);
    if (field === 'data') dataLines.push(value);
  }
  if (dataLines.length === 0) return null;
  const value = dataLines.join('\n').trim();
  return !value || value === '[DONE]' ? null : value;
};

const validDateTime = (value: string): boolean => {
  const match = DATE_TIME_PATTERN.exec(value);
  if (!match || Number.isNaN(Date.parse(value))) return false;
  const year = Number(match[1]);
  const month = Number(match[2]);
  const day = Number(match[3]);
  const hour = Number(match[4]);
  const minute = Number(match[5]);
  const second = Number(match[6]);
  const offsetHour = match[7] === undefined ? 0 : Number(match[7]);
  const offsetMinute = match[8] === undefined ? 0 : Number(match[8]);
  const daysInMonth = month >= 1 && month <= 12
    ? new Date(Date.UTC(year, month, 0)).getUTCDate()
    : 0;
  return day >= 1
    && day <= daysInMonth
    && hour <= 23
    && minute <= 59
    && second <= 60
    && offsetHour <= 23
    && offsetMinute <= 59;
};

const validateEnvelope = (
  value: unknown,
  sseId: string | null,
  sseEventType: string | null,
): AssistantTurnEventEnvelope => {
  if (!isRecord(value)) fail('Assistant v1 event envelope must be an object');
  const record = value as Record<string, unknown>;
  for (const field of Object.keys(record)) {
    if (!ENVELOPE_FIELDS.has(field)) fail(`Unknown assistant event envelope field: ${field}`);
  }
  if (record.schemaVersion !== ASSISTANT_SCHEMA_VERSION) {
    fail(`Unsupported assistant event schema: ${String(record.schemaVersion)}`);
  }
  const eventId = uuid(record.eventId, 'eventId') as string;
  if (!sseId || !UUID_PATTERN.test(sseId) || sseId.toLowerCase() !== eventId) {
    fail('SSE id must be the same UUID as envelope eventId');
  }
  if (!Number.isSafeInteger(record.sequence) || (record.sequence as number) < 0) {
    fail('Assistant event sequence must be a non-negative safe integer');
  }
  const eventTypeValue = requiredString(record, 'eventType');
  const eventType = eventTypeValue as AssistantEventType | `legacy_${string}`;
  if (!KNOWN_EVENT_TYPES.has(eventType as AssistantEventType) && !eventType.startsWith('legacy_')) {
    fail(`Unsupported assistant event type: ${eventType}`);
  }
  if (sseEventType !== `assistant.v1.${eventType}`) {
    fail('SSE event field must match envelope eventType');
  }
  uuid(record.correlationId, 'correlationId');
  uuid(record.runId, 'runId', true);
  uuid(record.sessionId, 'sessionId', true);
  requiredString(record, 'provenance');
  const occurredAt = requiredString(record, 'occurredAt');
  if (!validDateTime(occurredAt)) {
    fail('Assistant event occurredAt must be an RFC 3339 date-time');
  }
  if (!isRecord(record.payload)) fail('Assistant event payload must be an object');
  return record as unknown as AssistantTurnEventEnvelope;
};

const validOutcome = (value: unknown): AssistantTurnOutcome => {
  if (typeof value !== 'string' || !OUTCOMES.has(value as AssistantTurnOutcome)) {
    fail('Assistant terminal event outcome is invalid');
  }
  return value as AssistantTurnOutcome;
};

const validErrorCode = (value: unknown): AssistantErrorCode => {
  if (typeof value !== 'string' || !ERROR_CODES.has(value as AssistantErrorCode)) {
    fail('Assistant failed event error code is invalid');
  }
  return value as AssistantErrorCode;
};

const finiteNumberOrNull = (value: unknown, field: string): number | null => {
  if (value === undefined || value === null) return null;
  if (typeof value !== 'number' || !Number.isFinite(value)) fail(`${field} must be a finite number`);
  return value as number;
};

const artifact = (value: unknown): AssistantArtifact => {
  if (!isRecord(value)) fail('Assistant artifact payload must contain an artifact object');
  const record = value as Record<string, unknown>;
  const length = record.length;
  if (!Number.isSafeInteger(length) || (length as number) < 0) {
    fail('Assistant artifact length must be a non-negative safe integer');
  }
  const sessionId = uuid(record.sessionId, 'artifact.sessionId', true);
  return {
    artifactId: requiredString(record, 'artifactId'),
    kind: requiredString(record, 'kind'),
    mediaType: requiredString(record, 'mediaType'),
    checksum: stringValue(record, 'checksum'),
    length: length as number,
    verificationStatus: requiredString(record, 'verificationStatus'),
    sessionId,
  };
};

const citationMetadataText = (
  metadata: Record<string, unknown>,
  camelKey: string,
  snakeKey: string,
): string | undefined => {
  const camel = metadata[camelKey];
  const snake = metadata[snakeKey];
  if (camel !== undefined && (typeof camel !== 'string' || !camel.trim())) {
    fail(`Assistant citation metadata ${camelKey} must be a non-empty string`);
  }
  if (snake !== undefined && (typeof snake !== 'string' || !snake.trim())) {
    fail(`Assistant citation metadata ${snakeKey} must be a non-empty string`);
  }
  if (typeof camel === 'string' && typeof snake === 'string' && camel.trim() !== snake.trim()) {
    fail(`Assistant citation metadata ${camelKey} disagrees with ${snakeKey}`);
  }
  return typeof camel === 'string' ? camel.trim() : typeof snake === 'string' ? snake.trim() : undefined;
};

const sourceCitation = (value: unknown, index: number): SourceCitation => {
  if (!isRecord(value)) fail(`Assistant source citation ${index} must be an object`);
  const record = value as Record<string, unknown>;
  if (!isRecord(record.metadata)) {
    fail(`Assistant source citation ${index} metadata must be an object`);
  }
  const metadata = record.metadata as Record<string, unknown>;
  const citationId = citationMetadataText(metadata, 'citationId', 'citation_id');
  const evidenceId = citationMetadataText(metadata, 'evidenceId', 'evidence_id');
  const sourceId = citationMetadataText(metadata, 'sourceId', 'source_id');
  const versionId = citationMetadataText(metadata, 'versionId', 'version_id');
  const contentHash = citationMetadataText(metadata, 'contentHash', 'content_hash');
  const lineage = [citationId, evidenceId, sourceId, versionId, contentHash];
  const lineageFields = lineage.filter((item) => item !== undefined).length;
  if (lineageFields !== 0 && lineageFields !== lineage.length) {
    fail(`Assistant source citation ${index} must contain complete lineage metadata`);
  }
  if (lineageFields === lineage.length) {
    uuid(citationId, `payload.sources[${index}].metadata.citationId`);
    uuid(evidenceId, `payload.sources[${index}].metadata.evidenceId`);
    uuid(sourceId, `payload.sources[${index}].metadata.sourceId`);
    uuid(versionId, `payload.sources[${index}].metadata.versionId`);
    if (!contentHash || !SHA_256_PATTERN.test(contentHash)) {
      fail(`Assistant source citation ${index} contentHash must be a SHA-256 hash`);
    }
  }
  const similarityScore = finiteNumberOrNull(
    record.similarityScore,
    `payload.sources[${index}].similarityScore`,
  );
  if (similarityScore !== null && similarityScore < 0) {
    fail(`payload.sources[${index}].similarityScore must be non-negative`);
  }
  return {
    sourceName: requiredString(record, 'sourceName'),
    textSnippet: requiredString(record, 'textSnippet'),
    chunkId: requiredString(record, 'chunkId'),
    ...(similarityScore === null ? {} : { similarityScore }),
    metadata: {
      ...metadata,
      transportValidationStatus: 'UNVERIFIED',
    } as AgentRuntimeJsonObject,
  };
};

const legacyEvent = (value: unknown): UniversalStreamResponse => {
  if (!isRecord(value) || typeof value.type !== 'string') {
    fail('Legacy SSE payload must contain a known type');
  }
  const record = value as Record<string, unknown>;
  switch (record.type) {
    case 'task_started':
      return { type: 'task_started', taskId: requiredString(record, 'taskId') };
    case 'status_update':
      return { type: 'status_update', text: requiredString(record, 'text') };
    case 'thinking_thought': {
      const status = requiredString(record, 'status');
      if (status !== 'RUNNING' && status !== 'COMPLETED') fail('Thinking status is invalid');
      return { type: 'thinking_thought', stepName: requiredString(record, 'stepName'), status: status as 'RUNNING' | 'COMPLETED' };
    }
    case 'content':
      return { type: 'content', text: stringValue(record, 'text') };
    case 'workflow_trace':
      return {
        type: 'workflow_trace',
        event: requiredString(record, 'event'),
        title: optionalString(record, 'title'),
        message: optionalString(record, 'message'),
        details: isRecord(record.details) ? record.details as AgentRuntimeJsonObject : undefined,
      };
    case 'done':
      return { type: 'done', message: optionalString(record, 'message') ?? '' };
    case 'error':
      return { type: 'error', message: requiredString(record, 'message') };
    default:
      // Other legacy payloads are retained for non-chat SSE consumers during the v1 migration.
      return record as unknown as UniversalStreamResponse;
  }
};

const envelopeEvent = (envelope: AssistantTurnEventEnvelope): UniversalStreamResponse => {
  const payload = envelope.payload as Record<string, unknown>;
  switch (envelope.eventType) {
    case 'run_started':
      return { type: 'task_started', taskId: uuid(payload.runId, 'payload.runId') as string };
    case 'progress':
      return { type: 'status_update', text: optionalString(payload, 'message') ?? requiredString(payload, 'stage') };
    case 'content':
      return { type: 'content', text: stringValue(payload, 'text') };
    case 'sources':
      {
      const rawSources = payload.sources;
      const rawQuerySteps = payload.querySteps;
      if (!Array.isArray(rawSources) || !Array.isArray(rawQuerySteps)) {
        fail('Assistant sources payload must contain sources and querySteps arrays');
      }
      const sources = rawSources as unknown[];
      const querySteps = rawQuerySteps as unknown[];
      return {
        type: 'sources',
        sources: sources.map(sourceCitation),
        queryFormationHistory: querySteps as never[],
        finalPrompt: optionalString(payload, 'finalPrompt'),
      };
      }
    case 'code':
      return {
        type: 'code',
        generatedCode: stringValue(payload, 'generatedCode'),
        language: stringValue(payload, 'language'),
        finalPrompt: optionalString(payload, 'finalPrompt'),
      };
    case 'statistics':
      return {
        type: 'stats',
        model: optionalString(payload, 'model') ?? null,
        totalTokens: finiteNumberOrNull(payload.totalTokens, 'payload.totalTokens'),
        durationMs: finiteNumberOrNull(payload.durationMs, 'payload.durationMs'),
        tokensPerSecond: finiteNumberOrNull(payload.tokensPerSecond, 'payload.tokensPerSecond'),
        tokenMetricsApplicable: payload.tokenMetricsApplicable === true,
      };
    case 'trace':
      if (payload.details !== undefined && !isRecord(payload.details)) {
        fail('Assistant trace details must be an object');
      }
      return {
        type: 'workflow_trace',
        event: requiredString(payload, 'event'),
        title: optionalString(payload, 'title'),
        message: optionalString(payload, 'message'),
        details: payload.details as AgentRuntimeJsonObject | undefined,
      };
    case 'artifact': {
      const parsedArtifact = artifact(payload.artifact);
      if (
        parsedArtifact.sessionId
        && envelope.sessionId
        && parsedArtifact.sessionId.toLowerCase() !== envelope.sessionId.toLowerCase()
      ) {
        fail('Assistant artifact sessionId does not match the envelope sessionId');
      }
      return { type: 'artifact', artifact: parsedArtifact };
    }
    case 'completed':
      return {
        type: 'done',
        message: optionalString(payload, 'message') ?? '',
        outcome: validOutcome(payload.outcome),
      };
    case 'failed': {
      if (!isRecord(payload.error)) fail('Assistant failed event must contain error metadata');
      const error = payload.error as Record<string, unknown>;
      return {
        type: 'error',
        message: requiredString(error, 'safeMessage'),
        outcome: validOutcome(payload.outcome),
        errorCode: validErrorCode(error.code),
        diagnosticReference: optionalString(error, 'diagnosticReference'),
      };
    }
    default:
      if (envelope.eventType.startsWith('legacy_') && isRecord(payload.data)) {
        if (payload.kind === 'bugAnalysis') {
          return { type: 'bugAnalysis', analysis: payload.data };
        }
        return legacyEvent(payload.data);
      }
      return fail(`Unsupported assistant event type: ${envelope.eventType}`);
  }
};

export const parseAssistantSSEEvent = (eventText: string): UniversalStreamResponse | null => {
  const jsonData = dataPayload(eventText);
  if (!jsonData) return null;

  let parsed: unknown;
  try {
    parsed = JSON.parse(jsonData) as unknown;
  } catch {
    fail('Assistant SSE data is not valid JSON');
  }

  if (!isRecord(parsed) || !('schemaVersion' in parsed)) {
    return legacyEvent(parsed);
  }

  const envelope = validateEnvelope(parsed, sseField(eventText, 'id'), sseField(eventText, 'event'));
  const event = envelopeEvent(envelope);
  metadataByEvent.set(event as object, {
    eventId: envelope.eventId.toLowerCase(),
    sequence: envelope.sequence,
    runId: envelope.runId?.toLowerCase() ?? null,
    sessionId: envelope.sessionId?.toLowerCase() ?? null,
    correlationId: envelope.correlationId.toLowerCase(),
    eventType: envelope.eventType,
    occurredAt: envelope.occurredAt,
    terminal: envelope.eventType === 'completed' || envelope.eventType === 'failed',
  });
  return event;
};

export const assistantStreamEventMetadata = (
  event: UniversalStreamResponse,
): AssistantStreamEventMetadata | undefined => metadataByEvent.get(event as object);
