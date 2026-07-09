export type ExperienceType =
  | 'SUCCESS_PATTERN'
  | 'FAILURE_LESSON'
  | 'DEBUGGING_CLUE'
  | 'PROJECT_FACT'
  | 'TESTING_HEURISTIC'
  | 'DECISION_RATIONALE'
  | 'RISK_OBSERVATION'
  | 'USER_PREFERENCE';

export type ExperienceStatus =
  | 'DRAFT'
  | 'REVIEW_REQUIRED'
  | 'ACTIVE'
  | 'STALE'
  | 'CONTRADICTED'
  | 'ARCHIVED'
  | 'REJECTED';

export type ExperienceFeedbackRating =
  | 'HELPFUL'
  | 'NOT_HELPFUL'
  | 'STALE'
  | 'UNSAFE'
  | 'WRONG_SCOPE';

export interface AgentExperienceMemoryDiagnostics {
  enabled: boolean;
  extractionEnabled: boolean;
  retrievalEnabled: boolean;
  curatorEnabled: boolean;
  recordsByStatus: Record<string, number>;
  totalRecords: number;
  checkedAt?: string | null;
}

export interface AgentExperienceRecord {
  id: string;
  type: ExperienceType;
  status: ExperienceStatus;
  title: string;
  summary: string;
  lesson: string;
  applicability: string[];
  constraints: string[];
  scope: Record<string, unknown>;
  evidence: Record<string, unknown>;
  confidence: Record<string, unknown>;
  tags: string[];
  metadata: Record<string, unknown>;
  tenantId?: string | null;
  projectId?: string | null;
  repository?: string | null;
  domain?: string | null;
  globalScope: boolean;
  confidenceOverall: number;
  createdAt?: string | null;
  updatedAt?: string | null;
  expiresAt?: string | null;
}

export interface AgentExperienceRetrievedRecord {
  recordId: string;
  title: string;
  summary: string;
  lesson: string;
  confidence: number;
  relevance: number;
  citations: string[];
  reasons: string[];
}

export interface AgentExperienceRetrieveRequest {
  taskId?: string | null;
  tenantId?: string | null;
  projectId?: string | null;
  domain?: string | null;
  agentId?: string | null;
  runtimeMode?: string | null;
  query: string;
  limit?: number | null;
  minConfidence?: number | null;
  includeDraft?: boolean | null;
}

export interface AgentExperienceRetrieveResponse {
  records: AgentExperienceRetrievedRecord[];
  tokenEstimate: number;
  omitted: Array<Record<string, unknown>>;
}

export interface AgentExperienceAuditEvent {
  id: string;
  recordId: string;
  eventType: string;
  actor?: string | null;
  reason?: string | null;
  createdAt?: string | null;
}

export interface AgentExperienceReviewRequest {
  actor?: string;
  reason?: string;
}

export interface AgentExperienceFeedbackRequest {
  taskId?: string | null;
  rating: ExperienceFeedbackRating;
  comment?: string;
  actor?: string;
}

export interface AgentExperienceFeedbackResponse {
  feedbackId: string;
  rating: ExperienceFeedbackRating;
}
