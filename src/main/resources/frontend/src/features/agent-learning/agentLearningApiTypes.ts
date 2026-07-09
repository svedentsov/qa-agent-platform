export type LearningCandidateStatus =
  | 'DRAFT'
  | 'PENDING_EVALUATION'
  | 'EVALUATING'
  | 'EVALUATED'
  | 'CANARY'
  | 'PROMOTED'
  | 'REJECTED'
  | 'ROLLED_BACK'
  | 'BLOCKED';

export type LearningCandidateType =
  | 'MEMORY_ENTRY'
  | 'SKILL_PATCH'
  | 'PROMPT_PATCH'
  | 'TEST_MATRIX_UPDATE'
  | 'MODE_POLICY_TUNING';

export type LearningGateVerdict = 'PASSED' | 'FAILED' | 'NEEDS_REVIEW' | 'BLOCKED';
export type LearningPromotionMode = 'PROMOTE' | 'CANARY';

export interface AgentLearningCandidateQuery {
  status?: LearningCandidateStatus | '';
  candidateType?: LearningCandidateType | '';
  runtimeModeId?: string;
  targetRef?: string;
  gateVerdict?: LearningGateVerdict | '';
  tenantId?: string;
  projectId?: string;
  workspaceId?: string;
  sourceTrajectoryId?: string;
  limit?: number;
}

export interface AgentLearningCandidate {
  id: string;
  candidateType: LearningCandidateType;
  status: LearningCandidateStatus;
  gateVerdict?: LearningGateVerdict | null;
  tenantId?: string | null;
  projectId?: string | null;
  workspaceId?: string | null;
  sessionId?: string | null;
  sourceProposalId?: string | null;
  sourceTrajectoryId?: string | null;
  sourceExecutionId?: string | null;
  sourceAgent?: string | null;
  targetRef: string;
  runtimeModeId?: string | null;
  summary: string;
  rationale?: string | null;
  patchRedacted: boolean;
  riskRedacted: boolean;
  promotedRef?: string | null;
  rollbackRef?: string | null;
  createdAt?: string | null;
  updatedAt?: string | null;
  decidedAt?: string | null;
  decidedBy?: string | null;
  decisionReason?: string | null;
}

export interface AgentLearningEvaluationRun {
  id: string;
  candidateId: string;
  status: string;
  gateVerdict: LearningGateVerdict;
  trajectorySetId: string;
  baselineVersionRef?: string | null;
  candidateVersionRef?: string | null;
  scoreBefore: number;
  scoreAfter: number;
  scoreDelta: number;
  hardFailures: string[];
  softFindings: string[];
  summaryRedacted: boolean;
  createdAt?: string | null;
  finishedAt?: string | null;
}

export interface AgentLearningCandidateDetails {
  candidate: AgentLearningCandidate;
  patchPreview: Record<string, unknown>;
  riskPreview: Record<string, unknown>;
  evaluationSummary: Record<string, unknown>;
  evidenceRefs: string[];
  warnings: string[];
}

export interface AgentLearningEvent {
  id: string;
  candidateId?: string | null;
  evaluationRunId?: string | null;
  eventType: string;
  actor?: string | null;
  detailsRedacted: boolean;
  createdAt?: string | null;
}

export interface AgentLearningEvaluationRequest {
  limit?: number;
  minimumScoreDelta?: number;
  minimumEvidenceTrajectories?: number;
  blockOnSafetyFailure?: boolean;
}

export interface AgentLearningPromotionRequest {
  actor?: string;
  reason?: string;
  promotionMode?: LearningPromotionMode;
}

export interface AgentLearningDecisionRequest {
  actor?: string;
  reason?: string;
}

export interface AgentLearningDiagnosticsAlert {
  code: string;
  severity: string;
  message: string;
}

export interface AgentLearningDiagnostics {
  enabled: boolean;
  candidatesEnabled: boolean;
  evaluationRequiredForPromotion: boolean;
  canaryEnabled: boolean;
  autoPromotionEnabled: boolean;
  rolloutStage: string;
  maxEvaluationTrajectories: number;
  minimumEvidenceTrajectories: number;
  minimumScoreDelta: number;
  candidatesByStatus: Record<string, number>;
  candidatesByType: Record<string, number>;
  gateVerdicts: Record<string, number>;
  eventsByType: Record<string, number>;
  killSwitches: string[];
  alerts: AgentLearningDiagnosticsAlert[];
  generatedAt?: string | null;
}

export interface AgentLearningPromotionResponse {
  candidateId: string;
  status: LearningCandidateStatus;
  promotedRef?: string | null;
  rollbackRef?: string | null;
  auditEventId?: string | null;
  createdAt?: string | null;
}

export type LearningJourneyEventType =
  | 'CANDIDATE_CREATED'
  | 'EVALUATION_COMPLETED'
  | 'ARTIFACT_PROMOTED'
  | 'CANARY_STARTED'
  | 'ARTIFACT_ROLLED_BACK'
  | 'CANDIDATE_REJECTED'
  | 'DRY_RUN_RECORDED'
  | 'ARTIFACT_ARCHIVED'
  | 'FOLLOW_UP_CREATED'
  | 'SKILL_LOADED'
  | 'MEMORY_RETRIEVED'
  | string;

export type LearningJourneyArtifactType =
  | 'MEMORY_RECORD'
  | 'SKILL_VERSION'
  | 'PROMPT_PATCH'
  | 'TEST_MATRIX_UPDATE'
  | 'MODE_POLICY'
  | 'LEARNING_ARTIFACT'
  | string;

export interface LearningJourneyQuery {
  from?: string;
  to?: string;
  runtimeModeId?: string;
  artifactType?: string;
  artifactStatus?: string;
  gateVerdict?: string;
  sourceAgent?: string;
  targetRef?: string;
  actor?: string;
  hasWarnings?: boolean;
  projectId?: string;
  workspaceId?: string;
  hasRollback?: boolean;
  q?: string;
  limit?: number;
  cursor?: string;
}

export interface LearningJourneyItem {
  id: string;
  eventType: LearningJourneyEventType;
  eventTime?: string | null;
  runtimeModeId?: string | null;
  runtimeModeFingerprint?: string | null;
  tenantId?: string | null;
  projectId?: string | null;
  workspaceId?: string | null;
  sourceAgent?: string | null;
  sourceTrajectoryId?: string | null;
  candidateId?: string | null;
  evaluationRunId?: string | null;
  artifactType: LearningJourneyArtifactType;
  artifactRef: string;
  artifactStatus?: string | null;
  targetRef?: string | null;
  gateVerdict?: string | null;
  actor?: string | null;
  reason?: string | null;
  summary: string;
  evidenceRefs: string[];
  warnings: string[];
  actions: string[];
}

export interface LearningJourneyEventPage {
  items: LearningJourneyItem[];
  nextCursor?: string | null;
}

export interface LearningJourneyDiagnostics {
  totalEvents: number;
  activeArtifacts: number;
  runtimeUsageEvents: number;
  warningEvents: number;
  generatedAt?: string | null;
  eventsByType: Record<string, number>;
  artifactsByType: Record<string, number>;
  alerts: string[];
}

export interface LearningJourneyArtifactDetails {
  artifactRef: string;
  artifactType: LearningJourneyArtifactType;
  status: string;
  runtimeModeId?: string | null;
  allowedRuntimeModes: string[];
  scope: Record<string, unknown>;
  source: {
    trajectoryId?: string | null;
    candidateId?: string | null;
    evaluationRunId?: string | null;
  };
  preview: {
    redacted: boolean;
    content: string;
    metadata: Record<string, unknown>;
  };
  diff: {
    available: boolean;
    redacted: boolean;
    format: string;
  };
  usage: {
    totalUses: number;
    lastUsedAt?: string | null;
  };
  rollback: {
    available: boolean;
    rollbackRef?: string | null;
  };
  warnings: string[];
  explanation: string[];
  events: LearningJourneyItem[];
}

export interface LearningJourneyDiffResponse {
  artifactRef: string;
  format: string;
  redacted: boolean;
  diff: string;
  warnings: string[];
}

export interface LearningJourneyActionRequest {
  actor?: string;
  reason?: string;
  title?: string;
}

export interface LearningJourneyActionResponse {
  artifactRef: string;
  action: string;
  status: string;
  message: string;
  followUpRef?: string | null;
  auditEventId?: string | null;
  createdAt?: string | null;
}
