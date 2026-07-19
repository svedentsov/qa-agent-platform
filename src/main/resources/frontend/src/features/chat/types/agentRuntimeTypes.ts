export type AgentRuntimeJsonObject = Record<string, unknown>;

export type AgentRuntimeStatus =
  | 'COMPLETED'
  | 'PENDING_APPROVAL'
  | 'CONTROLLED_STOP'
  | 'PROVIDER_ERROR'
  | 'BUDGET_EXHAUSTED'
  | 'TIMEOUT'
  | 'CANCELLED'
  | 'INCOMPLETE'
  | 'FAILED';

export interface WorkflowTraceEvent {
  event: string;
  title?: string;
  message?: string;
  details?: AgentRuntimeJsonObject;
}

export type CapabilityProfile = 'CHAT' | 'AGENT' | 'TMS' | 'CI_CD' | 'ADMIN' | 'TASK_WORKER' | 'WEBHOOK_SAFE';

export type AgentRuntimeChatInteractionMode = 'CHAT' | 'AGENT';

export interface CapabilityAvailability {
  status: 'AVAILABLE' | 'UNAVAILABLE' | 'REQUIRES_CONFIGURATION' | 'FORBIDDEN';
  reason?: string | null;
  requiredIntegration?: string | null;
  checkedAt: string;
  metadata: AgentRuntimeJsonObject;
}

export interface AgentCapability {
  name: string;
  type: 'RUNTIME_ACTION' | 'SYSTEM_AGENT' | 'TOOL_AGENT' | 'CUSTOM_AGENT' | 'SKILL' | 'PIPELINE' | 'RAG';
  description: string;
  profile: CapabilityProfile;
  coreVisible: boolean;
  deferrable: boolean;
  requiresApproval: boolean;
  availability: CapabilityAvailability;
  metadata: AgentRuntimeJsonObject;
  tags: string[];
}

export interface AgentCapabilityCatalog {
  generation: number;
  profile: CapabilityProfile;
  builtAt: string;
  visible: AgentCapability[];
  deferrable: AgentCapability[];
  toolsetSnapshot?: AgentRuntimeJsonObject | null;
  runtimeMode?: AgentRuntimeJsonObject | null;
}

export interface AgentRuntimeIsolationEnvelope {
  sessionId?: string | null;
  username?: string | null;
  userId?: string | null;
  roles: string[];
  permissions: string[];
  tenantId?: string | null;
  projectId?: string | null;
  authorizedTenantIds: string[];
  authorizedProjectIds: string[];
  mode?: AgentRuntimeChatInteractionMode | null;
  capabilityProfile: CapabilityProfile;
  requestSource: string;
  runtimeModeId?: string | null;
  runtimeModeFingerprint?: string | null;
  runtimeModeSelectedBy?: string | null;
}

export interface AgentRuntimeFlags {
  workflowEnabled: boolean;
  routeAgentModeFirst: boolean;
  runtimeLoopEnabled: boolean;
  runtimeModelPlannerEnabled: boolean;
  runtimePlannerCapability: string;
  trajectoryEnabled: boolean;
  progressiveDisclosureEnabled: boolean;
  controlPlaneEnabled: boolean;
  strictSideEffectPreflight: boolean;
  runtimeModesEnabled: boolean;
  runtimeModesCustomConfigEnabled: boolean;
  runtimeModesCustomConfigAllowScopeExpansion: boolean;
  runtimeModesStrictEnforcement: boolean;
  runtimeModesConfigLocation: string;
  emitTrace: boolean;
}

export interface AgentRuntimeLimits {
  runtimeMaxIterations: number;
  runtimeMaxAgentCalls: number;
  runtimeMaxDurationSeconds: number;
  runtimeMaxEstimatedTokens: number;
  runtimeCostProvider: string;
  runtimeCostCurrency: string;
  runtimeInputCostPer1kTokens: number;
  runtimeOutputCostPer1kTokens: number;
  runtimeMaxEstimatedCost: number;
  runtimeModelPricingCount: number;
  availabilityCacheTtlSeconds: number;
}

export interface AgentRuntimeDiagnosticsResponse {
  flags: AgentRuntimeFlags;
  limits: AgentRuntimeLimits;
  isolation: AgentRuntimeIsolationEnvelope;
  catalog: AgentCapabilityCatalog;
  runtimeMode?: AgentRuntimeModeDiagnostics | null;
  stability?: AgentRuntimeStability;
}

export interface AgentRuntimeModeDiagnostics {
  requestedModeId: string;
  runtimeModeId: string;
  displayName: string;
  capabilityProfile: CapabilityProfile | string;
  selectedBy: string;
  fingerprint: string;
  fallbackFrom?: string | null;
  fallbackReason?: string | null;
  strictEnforcement: boolean;
  policy: AgentRuntimeJsonObject;
}

export interface AgentRuntimeStability {
  projectInstructionBoundaryEnabled: boolean;
  sessionLifecycleEnabled: boolean;
  controlCommandBypassEnabled: boolean;
  ordinaryTurnQueuePolicy: string;
  gatewayEnvelopeRequired: boolean;
  safePathValidatorEnabled: boolean;
  approvalUnknownModeManualFallback: boolean;
  redactionExpansionEnabled: boolean;
  scheduledSkillRetentionRequired: boolean;
  localEndpointNormalizationRequired: boolean;
  liveProcessObservabilityEnabled: boolean;
  projectInstructionBoundary: AgentRuntimeJsonObject;
  sessionLifecycle: AgentRuntimeJsonObject;
}

export type AgentRuntimeControlCommandType =
  | 'APPROVE'
  | 'REJECT'
  | 'CANCEL'
  | 'INTERRUPT'
  | 'STEER'
  | 'STATUS'
  | 'RESUME';

export interface AgentRuntimeControlCommand {
  type: AgentRuntimeControlCommandType;
  taskId?: string | null;
  sessionId?: string | null;
  actorUserId?: string | null;
  message?: string | null;
  requestedAt?: string | null;
}

export interface AgentRuntimeControlResponse {
  type: AgentRuntimeControlCommandType;
  taskId?: string | null;
  sessionId?: string | null;
  accepted: boolean;
  status: string;
  message: string;
  handledAt: string;
}

export type AgentAsyncDelegationStatus =
  | 'RUNNING'
  | 'SUCCEEDED'
  | 'FAILED'
  | 'CANCELLED'
  | 'REJECTED';

export interface AgentAsyncDelegationEntry {
  handleId: string;
  parentExecutionId?: string | null;
  childExecutionId?: string | null;
  target?: string | null;
  subtaskPreview?: string | null;
  status: AgentAsyncDelegationStatus | string;
  createdAt: string;
  updatedAt: string;
  metadata: AgentRuntimeJsonObject;
  resultSummaryPreview?: string | null;
  failureReason?: string | null;
}

export interface AgentRuntimeProcessEntry {
  processId: string;
  parentExecutionId?: string | null;
  childExecutionId?: string | null;
  target?: string | null;
  status: string;
  createdAt: string;
  updatedAt: string;
  readOnly: boolean;
  redacted: boolean;
  outputPreview?: string | null;
  links: AgentRuntimeJsonObject;
}

export interface AgentAsyncDelegationDecisionRequest {
  actorUserId?: string | null;
  actor?: string | null;
  comment?: string | null;
  reason?: string | null;
}

export type AgentRuntimeApprovalStatus =
  | 'PENDING'
  | 'APPROVED'
  | 'REJECTED'
  | 'EXPIRED'
  | 'CANCELLED';

export interface AgentRuntimeApprovalDecisionRequest {
  actorUserId?: string | null;
  actor?: string | null;
  comment?: string | null;
  reason?: string | null;
  rejectionReason?: string | null;
}

export interface AgentRuntimeApprovalResponse {
  id: string;
  actionToApprove: string;
  approver?: string | null;
  context?: string | null;
  status: AgentRuntimeApprovalStatus;
  createdAt?: string | null;
  expiresAt?: string | null;
  approvedBy?: string | null;
  approvedAt?: string | null;
  rejectedBy?: string | null;
  rejectedAt?: string | null;
  rejectionReason?: string | null;
  comment?: string | null;
  execution?: {
    capabilityName?: string | null;
    status?: 'SUCCESS' | 'FAILURE' | 'UNSUPPORTED' | 'PENDING_APPROVAL' | null;
    summary?: string | null;
    details?: Record<string, unknown> | null;
  } | null;
}

export type AgentRuntimeUpdateProposalStatus =
  | 'PENDING'
  | 'APPROVED'
  | 'REJECTED';

export interface AgentRuntimeUpdateProposalDecisionRequest {
  actorUserId?: string | null;
  actor?: string | null;
  comment?: string | null;
  reason?: string | null;
  rejectionReason?: string | null;
}

export interface AgentRuntimeUpdateProposalResponse {
  id: string;
  proposalType: 'MEMORY_UPDATE' | 'SKILL_UPDATE' | string;
  status: AgentRuntimeUpdateProposalStatus;
  tenantId?: string | null;
  projectId?: string | null;
  workspaceId?: string | null;
  sessionId?: string | null;
  sourceExecutionId?: string | null;
  sourceAgent?: string | null;
  targetRef?: string | null;
  summary?: string | null;
  rationale?: string | null;
  createdAt?: string | null;
  updatedAt?: string | null;
  decidedAt?: string | null;
  decidedBy?: string | null;
  decisionReason?: string | null;
  payloadRedacted: boolean;
  detailsRedacted: boolean;
}

export interface AgentRuntimeCheckpointResumeRequest {
  actorUserId?: string | null;
  actor?: string | null;
  comment?: string | null;
}

export interface AgentRuntimeCheckpointResumeResponse {
  taskId: string;
  sessionId: string;
  status: 'RESUMED' | string;
  answer: string;
  marker?: string | null;
  resumed: boolean;
}

export interface AgentRuntimeTrajectory {
  id: string;
  sessionId: string;
  userMessageId?: string | null;
  assistantMessageId?: string | null;
  taskId?: string | null;
  interactionMode?: AgentRuntimeChatInteractionMode | string | null;
  status: string;
  eventCount: number;
  finalEvent?: string | null;
  containsError: boolean;
  userContentHash?: string | null;
  assistantContentHash?: string | null;
  trace: AgentRuntimeJsonObject[];
  replayFixture: AgentRuntimeJsonObject;
  evalSummary: AgentRuntimeJsonObject;
  createdAt: string;
}

export interface AgentRuntimeReplayEvaluation {
  trajectoryId: string;
  sessionId: string;
  assistantMessageId?: string | null;
  trajectoryStatus: string;
  replayReady: boolean;
  evalPassed: boolean;
  checks: string[];
  failures: string[];
  summary: AgentRuntimeJsonObject;
  checkedAt: string;
}

export type AgentPostRunReviewStatus =
  | 'QUEUED'
  | 'RUNNING'
  | 'COMPLETED'
  | 'SKIPPED'
  | 'FAILED_RETRYABLE'
  | 'FAILED_FINAL';

export type AgentPostRunReviewOutcome =
  | 'NO_OP'
  | 'CANDIDATES_CREATED'
  | 'BLOCKED_BY_SAFETY'
  | 'SKIPPED_BY_POLICY'
  | 'FAILED';

export interface AgentPostRunCandidateRef {
  refType?: string | null;
  refId?: string | null;
  decisionType?: string | null;
  targetRef?: string | null;
  status?: string | null;
  message?: string | null;
  [key: string]: unknown;
}

export interface AgentPostRunReviewDisplay {
  statusLabel?: string | null;
  outcomeLabel?: string | null;
  failureTypeLabel?: string | null;
  sourceLabel?: string | null;
  runtimeModeLabel?: string | null;
  retryableLabel?: string | null;
}

export interface AgentPostRunReviewDiagnostics {
  state?: string | null;
  stateLabel?: string | null;
  terminal?: boolean;
  safetyBlocked?: boolean;
  hasCandidates?: boolean;
  hasRoutingFailures?: boolean;
  candidateCount?: number;
  durationMs?: number;
  warnings?: string[];
}

export interface AgentPostRunReview {
  id: string;
  trajectoryId: string;
  sourceTaskId?: string | null;
  tenantId?: string | null;
  projectId?: string | null;
  workspaceId?: string | null;
  sessionId?: string | null;
  runtimeModeId?: string | null;
  runtimeModeFingerprint?: string | null;
  reviewerVersion?: string | null;
  source?: string | null;
  status: AgentPostRunReviewStatus | string;
  outcome?: AgentPostRunReviewOutcome | string | null;
  failureType?: string | null;
  failureMessage?: string | null;
  evidenceSummary?: string | null;
  candidateRefs: AgentPostRunCandidateRef[];
  retryCount?: number | null;
  nextRetryAt?: string | null;
  createdAt?: string | null;
  startedAt?: string | null;
  completedAt?: string | null;
  updatedAt?: string | null;
  display?: AgentPostRunReviewDisplay | null;
  diagnostics?: AgentPostRunReviewDiagnostics | null;
  retryable: boolean;
}

export interface AgentPostRunDiagnosticsSnapshot {
  generatedAt: string;
  operationalState: {
    code: string;
    label: string;
    summary: string;
  };
  queue: {
    total: number;
    queued: number;
    running: number;
    completed: number;
    skipped: number;
    failedRetryable: number;
    failedFinal: number;
    overdueRetryable: number;
    maxQueuedReviews: number;
    maxFailedRetryableReviews: number;
  };
  outcomes: {
    noOp: number;
    candidatesCreated: number;
    blockedBySafety: number;
    skippedByPolicy: number;
    failed: number;
  };
  runtimePolicy: {
    enabled: boolean;
    asyncEnabled: boolean;
    shadowMode: boolean;
    createCandidatesInShadow: boolean;
    autoPromote: boolean;
    aiReviewerEnabled: boolean;
    retryLimit: number;
    reviewerVersion: string;
  };
  qualityGates: {
    promotionPolicy: string;
    memoryActivation: string;
    skillPromotion: string;
    policyRecommendation: string;
    duplicateSuppression: string;
    shadowMode: string;
    autoApply: string;
  };
  diagnostics: Array<{
    code: string;
    label: string;
    severity: string;
    help: string;
  }>;
  traceEvents: string[];
  auditEvents: string[];
  metricNames: string[];
}

export interface AgentPostRunReviewReplayRequest {
  reviewId: string;
  force: boolean;
  approved: boolean;
  dryRun?: boolean;
  approvalScope: 'ADMIN' | 'POST_RUN_REVIEW_REPLAY' | string;
  actor: string;
  reason: string;
}

export type AgentRuntimeTaskStatus =
  | 'QUEUED'
  | 'CLAIMED'
  | 'RUNNING'
  | 'SUCCEEDED'
  | 'FAILED'
  | 'BLOCKED'
  | 'CANCELLED';

export interface AgentTaskBoard {
  id: string;
  name: string;
  tenantId?: string | null;
  projectId?: string | null;
  workspaceId?: string | null;
  sessionId?: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface AgentRuntimeTask {
  id: string;
  boardId: string;
  parentTaskId?: string | null;
  status: AgentRuntimeTaskStatus;
  assignedAgent?: string | null;
  capabilityProfile?: string | null;
  inputPayload?: string | null;
  resultPayload?: string | null;
  failureCount?: number | null;
  blockedReason?: string | null;
  traceId?: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface AgentRuntimeTaskLease {
  taskId: string;
  workerId: string;
  claimedAt: string;
  heartbeatAt: string;
  expiresAt: string;
}

export interface AgentRuntimeTaskClaim {
  task: AgentRuntimeTask;
  lease: AgentRuntimeTaskLease;
}

export interface AgentRuntimeTaskBoardSnapshot {
  board: AgentTaskBoard;
  tasks: AgentRuntimeTask[];
  leases: AgentRuntimeTaskLease[];
  counts: Partial<Record<AgentRuntimeTaskStatus, number>>;
  generatedAt: string;
}

export interface AgentRuntimeTaskWorkerCommand {
  workerId?: string;
  leaseTtlSeconds?: number;
  reason?: string;
  result?: AgentRuntimeJsonObject;
}

export interface CreateAgentTaskBoardRequest {
  name?: string;
  tenantId?: string | null;
  projectId?: string | null;
  workspaceId?: string | null;
  sessionId?: string | null;
}

export interface CreateAgentRuntimeTaskRequest {
  boardId?: string;
  parentTaskId?: string | null;
  assignedAgent?: string | null;
  capabilityProfile?: CapabilityProfile;
  input?: AgentRuntimeJsonObject;
  traceId?: string | null;
}

export type AgentTaskWorkspaceStatus =
  | 'REQUESTED'
  | 'PREPARING'
  | 'READY'
  | 'RUNNING'
  | 'CHECKING'
  | 'DEFECT_FOUND'
  | 'READY_FOR_REVIEW'
  | 'MERGE_BLOCKED'
  | 'MERGING'
  | 'MERGED'
  | 'ABANDONED'
  | 'CLEANED'
  | 'FAILED';

export type AgentTaskWorkspaceRouteRole = 'ORCHESTRATOR' | 'WORKER' | 'REVIEWER' | 'GATE' | string;

export type AgentTaskWorkspaceRouteStatus = 'RECOMMENDED' | 'PLANNING_ONLY' | 'FROZEN' | 'RUNNING' | 'COMPLETED' | 'BLOCKED' | 'FAILED' | string;

export interface AgentTaskWorkspaceRouteStep {
  stepId: string;
  parentStepId?: string | null;
  agentId: string;
  role: AgentTaskWorkspaceRouteRole;
  status: string;
  displayName?: string | null;
  reason?: string | null;
  workingDirectory?: string | null;
  runtimeModeId?: string | null;
  runtimeModeFingerprint?: string | null;
  capabilitySnapshot: AgentRuntimeJsonObject;
  workerScope: AgentRuntimeJsonObject;
  expectedArtifacts: string[];
  requiredChecks: string[];
  evidence: AgentRuntimeJsonObject;
}

export interface AgentTaskWorkspaceRouteAlternative {
  routeKey: string;
  label: string;
  reason?: string | null;
  agentIds: string[];
}

export interface RouteOutcomeDescriptor {
  resultItems: string[];
  safetyNotice?: string | null;
  evidenceRequirements: string[];
}

export interface AgentTaskWorkspaceRoute {
  routeId: string;
  workspaceId?: string | null;
  runId?: string | null;
  status: AgentTaskWorkspaceRouteStatus;
  title?: string | null;
  summary?: string | null;
  recommendationReason?: string | null;
  confidence?: number | null;
  primaryAgentId?: string | null;
  outcome?: RouteOutcomeDescriptor | null;
  steps: AgentTaskWorkspaceRouteStep[];
  alternatives: AgentTaskWorkspaceRouteAlternative[];
  completionGate: AgentRuntimeJsonObject;
  environment: AgentRuntimeJsonObject;
  frozenAt?: string | null;
  startedAt?: string | null;
  finishedAt?: string | null;
}

export interface AgentTaskWorkspace {
  id: string;
  taskBoardId?: string | null;
  taskId?: string | null;
  taskTitle?: string | null;
  status: AgentTaskWorkspaceStatus;
  repoRoot: string;
  worktreePath: string;
  baseRef: string;
  branchName: string;
  runtimeModeId: string;
  runtimeModeFingerprint: string;
  runtimeProfileStatus: string;
  runtimeProfile: AgentRuntimeJsonObject;
  createdBy?: string | null;
  lastRunId?: string | null;
  agentRouteId?: string | null;
  routeStatus?: AgentTaskWorkspaceRouteStatus | null;
  agentRoute?: AgentTaskWorkspaceRoute | AgentRuntimeJsonObject | null;
  worktreeLifecycle?: AgentRuntimeJsonObject | null;
  cleanupRequired: boolean;
  failureType?: string | null;
  failureMessage?: string | null;
  warnings: unknown[];
  createdAt: string;
  updatedAt: string;
}

export interface AgentTaskWorkspaceCheck {
  id: string;
  workspaceId: string;
  checkType: string;
  command?: string | null;
  status: 'PENDING' | 'RUNNING' | 'PASSED' | 'FAILED' | 'SKIPPED' | string;
  exitCode?: number | null;
  startedAt?: string | null;
  finishedAt?: string | null;
  summary?: string | null;
  logRef?: string | null;
  routeStepId?: string | null;
  assignedAgentId?: string | null;
  evidence: AgentRuntimeJsonObject;
  createdAt: string;
  updatedAt: string;
}

export interface AgentTaskWorkspaceDefect {
  id: string;
  workspaceId: string;
  scenarioId?: string | null;
  severity: string;
  status: 'OPEN' | 'FIXED' | 'RETEST_PASSED' | 'RETEST_FAILED' | 'CLOSED' | string;
  observed?: string | null;
  expected?: string | null;
  fixSummary?: string | null;
  retestStatus?: string | null;
  routeStepId?: string | null;
  assignedAgentId?: string | null;
  evidence: AgentRuntimeJsonObject;
  createdAt: string;
  updatedAt: string;
  closedAt?: string | null;
}

export interface AgentTaskWorkspaceEvent {
  id: string;
  workspaceId: string;
  eventType: string;
  actor?: string | null;
  reason?: string | null;
  statusBefore?: string | null;
  statusAfter?: string | null;
  details: AgentRuntimeJsonObject;
  evidenceRefs: unknown[];
  createdAt: string;
}

export interface AgentTaskWorkspaceDetail {
  workspace: AgentTaskWorkspace;
  checks: AgentTaskWorkspaceCheck[];
  defects: AgentTaskWorkspaceDefect[];
  events: AgentTaskWorkspaceEvent[];
}

export interface AgentTaskWorkspaceDiff {
  summary: string;
  unifiedDiff: string;
  changedFiles: string[];
  warnings: string[];
}

export interface AgentTaskWorkspaceMergeGate {
  workspaceId: string;
  allowed: boolean;
  nextStatus: string;
  passed: string[];
  blockedReasons: string[];
  evidence: AgentRuntimeJsonObject;
}

export interface CreateAgentTaskWorkspaceRequest {
  taskBoardId?: string | null;
  taskId?: string | null;
  taskTitle?: string | null;
  repoRoot?: string | null;
  baseRef?: string | null;
  runtimeModeId?: string | null;
  actor?: string | null;
  reason: string;
}

export interface AgentTaskWorkspaceCommand {
  actor?: string | null;
  reason?: string | null;
  evidence?: AgentRuntimeJsonObject;
}

export interface RecordAgentTaskWorkspaceCheckRequest {
  checkType: string;
  command?: string | null;
  status: 'UNKNOWN' | 'PASSED' | 'FAILED' | 'SKIPPED' | 'PENDING' | 'RUNNING';
  exitCode?: number | null;
  summary?: string | null;
  logRef?: string | null;
  routeStepId?: string | null;
  assignedAgentId?: string | null;
  runId?: string | null;
  evidence?: AgentRuntimeJsonObject;
}

export interface RecordAgentTaskWorkspaceDefectRequest {
  scenarioId?: string | null;
  severity?: string | null;
  observed: string;
  expected: string;
  routeStepId?: string | null;
  assignedAgentId?: string | null;
  runId?: string | null;
  evidence?: AgentRuntimeJsonObject;
}

export interface RecordAgentTaskWorkspaceRouteArtifactRequest {
  routeStepId: string;
  assignedAgentId?: string | null;
  runId?: string | null;
  artifactType?: string | null;
  summary?: string | null;
  evidence?: AgentRuntimeJsonObject;
}

export interface RetestAgentTaskWorkspaceDefectRequest {
  fixSummary: string;
  summary?: string | null;
  runId?: string | null;
  executionReceiptId?: string | null;
  evidence?: AgentRuntimeJsonObject;
}
