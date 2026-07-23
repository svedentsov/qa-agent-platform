import type { AgentRuntimeJsonObject, AgentRuntimeStatus, WorkflowTraceEvent } from './agentRuntimeTypes';
import type {
  AssistantErrorCode,
  AssistantEventType,
  AssistantTurnOutcome,
  TrustScoreReport,
} from '../../../generated/assistantContract';
export type { TrustScoreReport } from '../../../generated/assistantContract';

export interface Attachment {
    id: string;
    name: string;
    type: 'FILE' | 'KNOWLEDGE';
}

export interface PromptUsage {
  promptId: string;
  promptName?: string;
  variables?: Record<string, unknown>;
  renderedContentHash?: string;
  insertMode?: 'insert' | 'replace' | 'send';
}

export interface ChatAgentMention {
  id?: string;
  name: string;
  description?: string;
  prompt?: string;
  modelName?: string;
  skills?: ChatSkillMention[];
  skillIds?: string[];
  custom?: boolean;
}

export interface ChatSkillMention {
  id?: string;
  name: string;
  description?: string;
  skillMd: string;
  sourceUrl?: string;
  version?: string;
  versionId?: string;
  contentHash?: string;
  validationStatus?: string;
  sourceType?: string;
  files?: ChatSkillFileMention[];
}

export interface ChatSkillFileMention {
  path: string;
  mimeType?: string;
  contentText?: string;
  sizeBytes?: number;
  sha256?: string;
}

export interface ValidationReport {
    isValid: boolean;
    findings: Array<{ type: string; description: string }>;
    wasRefined?: boolean;
}

export interface QueryFormationStep {
  stepName: string;
  description: string;
  result: string | string[];
}

export interface SourceCitation {
  sourceName: string;
  textSnippet: string;
  chunkId: string;
  similarityScore?: number;
  metadata: AgentRuntimeJsonObject;
}

export interface ThinkingStep {
    name: string;
    status: 'RUNNING' | 'COMPLETED';
}

export interface GenerationStats {
    model?: string | null;
    totalTokens?: number | null;
    durationMs?: number | null;
    tokensPerSecond?: number | null;
    tokenMetricsApplicable?: boolean | null;
}

export interface ServerMessageDto {
  id: string;
  parentId: string | null;
  branchId?: string;
  turnId?: string;
  role: 'USER' | 'ASSISTANT';
  content: string;
  createdAt: string;
  taskId?: string;
  requestId?: string;
  sourceCitations?: SourceCitation[];
  queryFormationHistory?: QueryFormationStep[];
  finalPrompt?: string;
  trustScoreReport?: TrustScoreReport;
  validationReport?: ValidationReport;
  generationStats?: GenerationStats;
  attachments?: Attachment[];
  promptUsages?: PromptUsage[];
  workflowTrace?: WorkflowTraceEvent[];
  runtimeStatus?: AgentRuntimeStatus;
  agentMentions?: ChatAgentMention[];
  interactionMode?: ChatInteractionMode;
}

export type ChatInteractionMode = 'CHAT' | 'AGENT';

export interface Message {
  id: string;
  branchId?: string;
  turnId?: string;
  taskId?: string;
  requestId?: string;
  type: 'user' | 'assistant';
  text: string;
  createdAt: string;
  parentId?: string;
  sources?: SourceCitation[];
  queryFormationHistory?: QueryFormationStep[];
  thinkingProcess?: ThinkingStep[];
  finalPrompt?: string;
  trustScoreReport?: TrustScoreReport;
  validationReport?: ValidationReport;
  generationStats?: GenerationStats;
  attachments?: Attachment[];
  promptUsages?: PromptUsage[];
  workflowTrace?: WorkflowTraceEvent[];
  runtimeStatus?: AgentRuntimeStatus;
  assistantOutcome?: AssistantTurnOutcome;
  errorCode?: AssistantErrorCode;
  errorDiagnosticReference?: string;
  artifacts?: AssistantArtifact[];
  agentMentions?: ChatAgentMention[];
  error?: string;
  isStreaming?: boolean;
  fileIds?: string[];
  knowledgePageIds?: string[];
  modelName?: string;
  interactionMode?: ChatInteractionMode;
}

export interface AssistantArtifact {
  artifactId: string;
  kind: string;
  mediaType: string;
  checksum: string;
  length: number;
  verificationStatus: string;
  sessionId?: string | null;
}

export interface AssistantStreamEventMetadata {
  eventId: string;
  sequence: number;
  runId?: string | null;
  sessionId?: string | null;
  correlationId: string;
  eventType: AssistantEventType | `legacy_${string}`;
  occurredAt: string;
  terminal: boolean;
}

export type UniversalStreamResponse =
  | { type: 'task_started'; taskId: string }
  | { type: 'status_update'; text: string }
  | { type: 'thinking_thought'; stepName: string; status: 'RUNNING' | 'COMPLETED' }
  | { type: 'content'; text: string }
  | { type: 'sources'; sources: SourceCitation[], queryFormationHistory?: QueryFormationStep[], finalPrompt?: string, trustScoreReport?: TrustScoreReport, validationReport?: ValidationReport }
  | { type: 'workflow_trace'; event: string, title?: string, message?: string, details?: AgentRuntimeJsonObject }
  | { type: 'code', generatedCode: string, language: string, finalPrompt?: string }
  | { type: 'artifact'; artifact: AssistantArtifact }
  | { type: 'bugAnalysis', analysis: unknown }
  | { type: 'stats', model?: string | null, totalTokens?: number | null, durationMs?: number | null, tokensPerSecond?: number | null, tokenMetricsApplicable?: boolean | null }
  | { type: 'done'; message: string; runtimeStatus?: AgentRuntimeStatus; outcome?: AssistantTurnOutcome }
  | { type: 'error'; message: string; outcome?: AssistantTurnOutcome; errorCode?: AssistantErrorCode; diagnosticReference?: string };

export interface ChatSession {
  sessionId: string;
  chatName: string;
  lastMessageContent?: string;
  lastMessageTimestamp?: string;
  pinned?: boolean;
  activeBranchId?: string;
  activeBranches?: Record<string, string>;
}

export interface ChatBranchOption {
  branchId: string;
  parentBranchId?: string;
  forkPointTurnId?: string;
  forkPointInclusive: boolean;
  active: boolean;
  assistantMessageId: string;
  createdAt: string;
}
