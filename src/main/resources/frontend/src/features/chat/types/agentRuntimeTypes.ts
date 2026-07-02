export type AgentRuntimeJsonObject = Record<string, unknown>;

export interface WorkflowTraceEvent {
  event: string;
  message?: string;
  details?: AgentRuntimeJsonObject;
}

export type CapabilityProfile = 'CHAT' | 'AGENT' | 'TMS' | 'CI_CD' | 'ADMIN' | 'WEBHOOK_SAFE';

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
  type: 'RUNTIME_ACTION' | 'SYSTEM_AGENT' | 'TOOL_AGENT' | 'CUSTOM_AGENT' | 'PIPELINE' | 'RAG';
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
  stability?: AgentRuntimeStability;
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
