// Generated from assistant-contract-v1.schema.json. Do not edit manually.
export const ASSISTANT_SCHEMA_VERSION = 1 as const;
export type AssistantTurnOutcome = 'SUCCEEDED' | 'FAILED' | 'SKIPPED' | 'BLOCKED' | 'PARTIAL' | 'TIMED_OUT' | 'CANCELLED' | 'PENDING_APPROVAL' | 'CONTROLLED_STOP' | 'PROVIDER_ERROR' | 'BUDGET_EXHAUSTED';
export type AssistantErrorCode = 'VALIDATION' | 'AUTHORIZATION' | 'POLICY_DENIED' | 'DEPENDENCY_UNAVAILABLE' | 'TIMEOUT' | 'CONFLICT' | 'INTEGRITY_FAILURE' | 'PAYLOAD_TOO_LARGE' | 'PROVIDER_FAILURE' | 'INTERNAL_FAILURE';
export type AssistantEventType = 'run_started' | 'progress' | 'content' | 'sources' | 'code' | 'statistics' | 'trace' | 'artifact' | 'completed' | 'failed';
export type AssistantTraceEvent = 'ROUTE_RECOMMENDED';

export interface TrustScoreReport {
  finalScore: number;
  confidenceScore: number;
  recencyScore: number;
  authorityScore: number;
  justification: string;
}

export interface AssistantTurnCommand {
  commandId: string;
  sessionId?: string | null;
  parentTurnId?: string | null;
  text: string;
  context?: string | null;
  model?: string | null;
  interactionMode?: string | null;
  attachmentIds: string[];
  knowledgeSourceIds: string[];
  attributes: Record<string, string>;
}

export interface AssistantTurnEventEnvelope<TPayload extends Record<string, unknown> = Record<string, unknown>> {
  schemaVersion: typeof ASSISTANT_SCHEMA_VERSION;
  eventId: string;
  sequence: number;
  runId?: string | null;
  sessionId?: string | null;
  correlationId: string;
  provenance: string;
  eventType: AssistantEventType | `legacy_${string}`;
  occurredAt: string;
  payload: TPayload;
}
