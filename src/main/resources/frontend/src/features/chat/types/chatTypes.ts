import type { AgentRuntimeJsonObject, WorkflowTraceEvent } from './agentRuntimeTypes';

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

export interface TrustScoreReport {
  finalScore: number;
  confidenceScore: number;
  recencyScore: number;
  authorityScore: number;
  justification: string;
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
  agentMentions?: ChatAgentMention[];
  interactionMode?: ChatInteractionMode;
}

export type ChatInteractionMode = 'CHAT' | 'AGENT';

export interface Message {
  id: string;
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
  agentMentions?: ChatAgentMention[];
  error?: string;
  isStreaming?: boolean;
  fileIds?: string[];
  knowledgePageIds?: string[];
  modelName?: string;
  interactionMode?: ChatInteractionMode;
}

export type UniversalStreamResponse =
  | { type: 'task_started'; taskId: string }
  | { type: 'status_update'; text: string }
  | { type: 'thinking_thought'; stepName: string; status: 'RUNNING' | 'COMPLETED' }
  | { type: 'content'; text: string }
  | { type: 'sources'; sources: SourceCitation[], queryFormationHistory?: QueryFormationStep[], finalPrompt?: string, trustScoreReport?: TrustScoreReport, validationReport?: ValidationReport }
  | { type: 'workflow_trace'; event: string, message?: string, details?: AgentRuntimeJsonObject }
  | { type: 'code', generatedCode: string, language: string, finalPrompt?: string }
  | { type: 'bugAnalysis', analysis: unknown }
  | { type: 'stats', model?: string | null, totalTokens?: number | null, durationMs?: number | null, tokensPerSecond?: number | null, tokenMetricsApplicable?: boolean | null }
  | { type: 'done'; message: string }
  | { type: 'error'; message: string };

export interface ChatSession {
  sessionId: string;
  chatName: string;
  lastMessageContent?: string;
  lastMessageTimestamp?: string;
  pinned?: boolean;
  activeBranches?: Record<string, string>;
}
