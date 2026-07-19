export type QaIntent =
  | 'J1_REQUIREMENTS_TO_TESTS'
  | 'J2_CHANGE_TO_REGRESSION'
  | 'J3_FAILURE_TO_DEFECT'
  | 'J4_EXPLORATORY_UI'
  | 'J5_API_ACCESS_SECURITY'
  | 'J6_SAFE_TEST_DATA'
  | 'J7_RELEASE_READINESS';

export type SessionState =
  | 'PLANNING'
  | 'AWAITING_CLARIFICATION'
  | 'READY_TO_RUN'
  | 'RUNNING'
  | 'FINISHED';

export type ContextKind =
  | 'REQUIREMENT_SNAPSHOT'
  | 'CHANGE_SET'
  | 'TEST_RUN_RECEIPT'
  | 'EXPLORATION_CHARTER'
  | 'OPENAPI_SNAPSHOT'
  | 'CODE_SNAPSHOT'
  | 'ACCESS_POLICY'
  | 'DATA_SCHEMA'
  | 'PRIVACY_POLICY'
  | 'RELEASE_CANDIDATE'
  | 'QUALITY_EVIDENCE'
  | 'ALLOWED_ENVIRONMENT';

export type ActionRisk = 'READ_ONLY' | 'CONTROLLED_CHANGE' | 'DANGEROUS';
export type PlanStatus = 'NEEDS_CLARIFICATION' | 'READY';
export type RunStatus = 'RUNNING' | 'FINISHED';
export type RunOutcome = 'PASSED' | 'FAILED' | 'NOT_EVALUATED';
export type ProgressStatus = 'STARTED' | 'COMPLETED' | 'FAILED' | 'NOT_EVALUATED';

export interface QaAssistantScope {
  tenantId: string;
  projectId: string;
  sessionId: string;
  workspaceId: string;
}

/** Сервер уже проверил полноту области и доступ текущего пользователя. */
export interface QaAssistantWorkspaceOption extends QaAssistantScope {
  taskTitle?: string | null;
  status: string;
  updatedAt: string;
}

export interface ContextClaim {
  kind: ContextKind;
  artifactRef: string;
  evidenceReceiptRef: string;
  schemaVersion: number;
}

export type ChangeSetCaptureStatus =
  | 'QUEUED'
  | 'RUNNING'
  | 'SUCCEEDED'
  | 'FAILED'
  | 'CANCELLED'
  | 'TIMED_OUT'
  | 'SKIPPED';

export interface ChangeSetCaptureView {
  captureId: string;
  workspaceId: string;
  status: ChangeSetCaptureStatus;
  repositoryId: string;
  baseRef: string;
  headRef: string;
  requestedBy: string;
  baseCommit?: string | null;
  headCommit?: string | null;
  observedAt?: string | null;
  evidenceHash?: string | null;
  contextClaim?: ContextClaim | null;
  failureCode?: string | null;
  createdAt: string;
  completedAt?: string | null;
}

export interface CreateChangeSetCaptureRequest {
  baseRef: string;
  headRef: string;
  idempotencyKey: string;
}

export interface J1AcceptanceCriterion {
  criterionId: string;
  statement: string;
  verifiable: boolean;
}

export interface J1ManualAcceptanceCriterion {
  statement: string;
  verifiable: boolean;
}

/** Утверждённое требование, которое сервер разрешает выбрать в текущей рабочей области. */
export interface J1ApprovedRequirementOption {
  requirementId: string;
  title: string;
  statement: string;
  type: string;
  priority: string;
  sourceType: string;
  sourceReference: string;
  approvedBy: string;
  approvedAt: string;
  updatedAt: string;
  acceptanceCriteria: J1AcceptanceCriterion[];
  businessRules: string[];
  openQuestions: string[];
  sourceReferences: string[];
  canUse: boolean;
  unavailableReason: string;
}

export interface J1RequirementView {
  requirementId: string;
  title: string;
  statement: string;
  acceptanceCriteria: J1AcceptanceCriterion[];
  businessRules: string[];
  openQuestions: string[];
  sourceReferences: string[];
}

export type CreateJ1RequirementContextRequest = {
  source: {
    kind: 'APPROVED_REQUIREMENT';
    requirementId: string;
  } | {
    kind: 'MANUAL_INPUT';
    title: string;
    statement: string;
    acceptanceCriteria: J1ManualAcceptanceCriterion[];
    businessRules: string[];
    openQuestions: string[];
    sourceReferences: string[];
  };
  idempotencyKey: string;
};

/** Неизменяемый снимок требования J1 и проверенная сервером ссылка на него. */
export interface J1RequirementContextCaptureView {
  captureId: string;
  workspaceId: string;
  sourceKind: 'APPROVED_REQUIREMENT' | 'MANUAL_INPUT';
  sourceRequirementId?: string | null;
  requirement: J1RequirementView;
  requestedBy: string;
  artifactHash: string;
  contextClaim: ContextClaim;
  capturedAt: string;
  createdNew: boolean;
}

export type JourneyContextCaptureStatus =
  | 'QUEUED'
  | 'RUNNING'
  | 'SUCCEEDED'
  | 'FAILED'
  | 'CANCELLED'
  | 'TIMED_OUT'
  | 'SKIPPED';

/**
 * Понятная пользователю строка официального прогона J3. Служебная ссылка
 * используется только как значение выбора и никогда не вводится вручную.
 */
export interface J3OfficialRunOption {
  runRef: string;
  title: string;
  sourceLabel: string;
  status: 'PASSED' | 'FAILED' | 'CANCELLED' | 'TIMED_OUT' | 'INCOMPLETE';
  environment?: string | null;
  branch?: string | null;
  startedAt: string;
  completedAt?: string | null;
  totalTests: number;
  passedTests: number;
  failedTests: number;
  canAnalyze: boolean;
  unavailableReason?: string | null;
}

export interface CreateJ3RunContextCaptureRequest {
  runRef: string;
  idempotencyKey: string;
}

export interface J3RunContextCaptureView {
  captureId: string;
  workspaceId: string;
  status: JourneyContextCaptureStatus;
  run: J3OfficialRunOption;
  requestedBy: string;
  contextClaim?: ContextClaim | null;
  failureCode?: string | null;
  createdAt: string;
  completedAt?: string | null;
}

export type J3PausePhase = 'REPRODUCTION' | 'DEFECT_DRAFT' | 'RETEST';
export type J3PauseDecisionState = 'PENDING' | 'APPROVED' | 'REJECTED';

export interface J3DefectDraftView {
  draftHash: string;
  trackerProject: string;
  issueType: string;
  severity: string;
  title: string;
  description: string;
}

export interface J3SelectedRunView {
  runRef: string;
  title: string;
  status: string;
  commitHash: string;
  configurationHash: string;
  totalTests: number;
  passedTests: number;
  failedTests: number;
  completedAt: string;
}

/** Серверная остановка J3. Решение относится только к указанным снимку и цели. */
export interface J3JourneyPauseView {
  pauseId: string;
  workspaceId: string;
  runId: string;
  stepId: string;
  taskId: string;
  requestId: string;
  approvalId: string;
  phase: J3PausePhase;
  snapshotHash: string;
  targetHash: string;
  requestedBy: string;
  requestedAt: string;
  taskStatus: string;
  decisionState: J3PauseDecisionState;
  decidedBy?: string | null;
  decidedAt?: string | null;
  draft?: J3DefectDraftView | null;
  selectedRun?: J3SelectedRunView | null;
  databaseNow: string;
}

/** Завершённый прогон, который сервер уже проверил на соответствие текущему шагу. */
export interface J3CandidateRun {
  runRef: string;
  title: string;
  sourceLabel: string;
  status: string;
  commitHash: string;
  configurationHash: string;
  totalTests: number;
  passedTests: number;
  failedTests: number;
  completedAt: string;
}

/** Ограничения, которые сервер реально может обеспечить для J4. */
export interface J4ExplorationPolicyView {
  workspaceId: string;
  available: boolean;
  environmentLabel: string;
  defaultStartUrl: string;
  minimumTimeboxMinutes: number;
  maximumTimeboxMinutes: number;
  readOnlyActions: string[];
  unavailableReason?: string | null;
}

export interface CreateJ4ExplorationContextRequest {
  objective: string;
  startUrl: string;
  expectedChecks: string[];
  stopConditions: string[];
  timeboxMinutes: number;
  idempotencyKey: string;
}

export interface J4ExplorationContextCaptureView {
  captureId: string;
  workspaceId: string;
  status: JourneyContextCaptureStatus;
  startUrl: string;
  environmentLabel: string;
  allowedOrigin: string;
  timeboxMinutes: number;
  requestedBy: string;
  contextClaims: ContextClaim[];
  failureCode?: string | null;
  createdAt: string;
  completedAt?: string | null;
}

export type J5SecurityContextKind =
  | 'OPENAPI_SNAPSHOT'
  | 'CODE_SNAPSHOT'
  | 'ACCESS_POLICY'
  | 'ALLOWED_ENVIRONMENT';

export interface J5SecurityContextClaim extends ContextClaim {
  kind: J5SecurityContextKind;
}

export interface J5SecurityProfile {
  profileId: string;
  label: string;
  inlineInputAllowed: boolean;
}

export interface J5SecurityStoredSource {
  sourceId: string;
  label: string;
  observedAt: string;
}

export type J5HttpMethod = 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE' | 'HEAD' | 'OPTIONS';
export type J5EndpointSensitivity = 'PUBLIC' | 'AUTHENTICATED' | 'SENSITIVE';

export interface J5OpenApiInput {
  specificationId: string;
  specificationVersion: string;
  endpoints: Array<{
    operationId: string;
    pathTemplate: string;
    method: J5HttpMethod;
    sensitivity: J5EndpointSensitivity;
    requestSchemaHash: string;
    responseSchemaHash: string;
    pathParameters: string[];
    resourceIdentifierParameters: string[];
  }>;
}

export interface J5CodeInput {
  repositoryId: string;
  commitHash: string;
  files: Array<{ path: string; contentHash: string }>;
}

export interface J5AccessPolicyInput {
  rules: Array<{
    ruleId: string;
    operationId: string;
    effect: 'ALLOW' | 'DENY';
    principal: string;
    resourceBoundary: 'NONE' | 'OWN_RESOURCE' | 'TENANT_RESOURCE' | 'ANY_RESOURCE';
    certainty: 'CONFIRMED' | 'HYPOTHESIS';
    criticality: 'LOW' | 'MEDIUM' | 'HIGH' | 'CRITICAL';
    evidenceKind: 'CODE_RULE' | 'POLICY_RULE' | 'RULE_INFERENCE';
  }>;
  unknownOperationIds: string[];
}

export type J5SecurityContextRequest = {
  profileId: string;
  mode: 'STORED_SOURCE';
  sourceId: string;
  idempotencyKey: string;
} | {
  profileId: string;
  mode: 'INLINE';
  sourceLabel: string;
  openApi: J5OpenApiInput;
  code: J5CodeInput;
  accessPolicy: J5AccessPolicyInput;
  idempotencyKey: string;
};

export interface J5SecurityContextCapture {
  captureId: string;
  workspaceId: string;
  status: 'SUCCEEDED';
  profile: J5SecurityProfile;
  inputMode: 'INLINE' | 'STORED_SOURCE';
  sourceId: string | null;
  sourceLabel: string;
  requestedBy: string;
  contextClaims: J5SecurityContextClaim[];
  createdAt: string;
  completedAt: string;
}

export type J5DangerousApprovalState = 'PENDING' | 'APPROVED' | 'REJECTED' | 'EXPIRED';

export interface J5DangerousApprovalView {
  pauseId: string;
  approvalId: string;
  workspaceId: string;
  workspaceRunId: string;
  assistantRunId: string;
  stepId: string;
  taskId: string;
  journeyId: string;
  snapshotHash: string;
  scopeHash: string;
  planHash: string;
  environmentHash: string;
  dangerousScenarioSetHash: string;
  targetHash: string;
  requestedBy: string;
  requestedAt: string;
  expiresAt: string;
  taskStatus: string;
  approvalState: J5DangerousApprovalState;
  decision?: 'APPROVED' | 'REJECTED' | null;
  decidedBy?: string | null;
  decidedAt?: string | null;
  decisionHash?: string | null;
}

export interface J5DangerousApprovalDecisionRequest {
  workspaceId: string;
  tenantId: string;
  projectId: string;
  sessionId: string;
  reason: string;
  idempotencyKey: string;
}

export type J5SecurityScope = QaAssistantScope;

/** Узкий договор для двух J5-компонентов; общий клиент реализует его целиком. */
export interface J5SecurityUiClient {
  findJ5SecurityProfiles(scope: J5SecurityScope): Promise<J5SecurityProfile[]>;
  findJ5SecuritySources(scope: J5SecurityScope): Promise<J5SecurityStoredSource[]>;
  createJ5SecurityContext(
    scope: J5SecurityScope,
    request: J5SecurityContextRequest,
  ): Promise<J5SecurityContextCapture>;
  findJ5SecurityContext(
    scope: J5SecurityScope,
    captureId: string,
  ): Promise<J5SecurityContextCapture>;
  findJ5DangerousApprovalByAssistantRun(
    scope: J5SecurityScope,
    assistantRunId: string,
  ): Promise<J5DangerousApprovalView>;
  approveJ5DangerousApproval(
    pauseId: string,
    approvalId: string,
    request: J5DangerousApprovalDecisionRequest,
  ): Promise<J5DangerousApprovalView>;
  rejectJ5DangerousApproval(
    pauseId: string,
    approvalId: string,
    request: J5DangerousApprovalDecisionRequest,
  ): Promise<J5DangerousApprovalView>;
}

export type J6FieldType =
  | 'STRING'
  | 'INTEGER'
  | 'DECIMAL'
  | 'BOOLEAN'
  | 'DATE'
  | 'TIMESTAMP'
  | 'UUID';

export type J6TestDataStrategy = 'SYNTHETIC' | 'MASKED' | 'SUBSET';

export interface J6StrategyView {
  strategy: J6TestDataStrategy;
  label: string;
  available: boolean;
  unavailableReason?: string | null;
}

/** Ограничения, которые сервер действительно может обеспечить в текущем J6. */
export interface J6TestDataPolicyView {
  workspaceId: string;
  available: boolean;
  environmentId: string;
  environmentLabel: string;
  environmentClass: string;
  maximumRows: number;
  maximumRetentionSeconds: number;
  fieldTypes: J6FieldType[];
  strategies: J6StrategyView[];
  storageDescription: string;
  unavailableReason?: string | null;
}

export interface J6FieldDefinition {
  name: string;
  type: J6FieldType;
  required: boolean;
  sensitive: boolean;
}

export interface CreateJ6TestDataContextRequest {
  purpose: string;
  strategy: J6TestDataStrategy;
  requestedRows: number;
  retentionHours: number;
  fields: J6FieldDefinition[];
  testId: string;
  idempotencyKey: string;
}

export interface J6TestDataContextCaptureView {
  captureId: string;
  workspaceId: string;
  status: 'SUCCEEDED';
  purpose: string;
  strategy: J6TestDataStrategy;
  requestedRows: number;
  retentionSeconds: number;
  testId: string;
  environmentLabel: string;
  requestedBy: string;
  contextClaims: ContextClaim[];
  createdAt: string;
  completedAt: string;
}

export type J7JourneySource =
  | 'J1_REQUIREMENTS'
  | 'J2_REGRESSION'
  | 'J3_DEFECT_RETEST'
  | 'J4_EXPLORATORY_UI'
  | 'J5_SECURITY'
  | 'J6_TEST_DATA';

/** Завершённый запуск J1–J6, который сервер допустил к оценке выпуска. */
export interface J7SourceRunOption {
  source: J7JourneySource;
  sourceLabel: string;
  runId: string;
  startedAt: string;
  completedAt: string;
}

export interface CreateJ7ReleaseContextRequest {
  releaseId: string;
  releaseVersion: string;
  candidateId: string;
  environment: string;
  sourceRuns: Record<J7JourneySource, string>;
  idempotencyKey: string;
}

export interface J7SelectedSourceRun {
  source: J7JourneySource;
  runId: string;
  completedAt: string;
}

/**
 * Серверный снимок кандидата и доказательств качества. Два контекста из него
 * передаются в план; браузер не создаёт их идентификаторы самостоятельно.
 */
export interface J7ReleaseContextCaptureView {
  captureId: string;
  workspaceId: string;
  releaseId: string;
  releaseVersion: string;
  candidateId: string;
  environment: string;
  sourceRevision: string;
  asOf: string;
  sourceRuns: J7SelectedSourceRun[];
  sourceReceiptSetHash: string;
  requestedBy: string;
  contextClaims: ContextClaim[];
  createdAt: string;
  completedAt: string;
}

export type J7ReleaseOutcome = 'GO' | 'NO_GO' | 'CONDITIONAL' | 'NOT_EVALUATED';
export type J7ReviewState = 'PENDING' | 'ACKNOWLEDGED' | 'REJECTED' | 'EXPIRED';

export interface J7ReviewRequestView {
  requestId: string;
  reviewId: string;
  decisionId: string;
  snapshotId: string;
  workspaceId: string;
  releaseRunId: string;
  decisionStepId: string;
  publicationStepId: string;
  publicationTaskId: string;
  decisionHash: string;
  snapshotHash: string;
  reviewedOutcome: J7ReleaseOutcome;
  requestedBy: string;
  requestedAt: string;
  expiresAt: string;
  requestHash: string;
}

/** Состояние остановки J7 перед публикацией решения о выпуске. */
export interface J7ReviewView {
  request: J7ReviewRequestView;
  state: J7ReviewState;
  authorityDecisionId?: string | null;
  reviewerSubject?: string | null;
  reviewedAt?: string | null;
  serverReceiptId?: string | null;
  serverReceiptHash?: string | null;
  tenantId: string;
  projectId: string;
  sessionId: string;
  databaseNow: string;
}

export interface J7ReviewDecisionRequest {
  workspaceId: string;
  tenantId: string;
  projectId: string;
  sessionId: string;
  reason: string;
  idempotencyKey: string;
}

export interface ClarificationQuestion {
  questionId: string;
  contextKind: ContextKind;
  prompt: string;
  blocksExecution: boolean;
}

export interface PlanStep {
  stepCode: string;
  title: string;
  description: string;
  effect: 'READ_ONLY' | 'CREATES_ARTIFACT' | 'EXTERNAL_CHANGE' | 'ATTACK_LIKE';
  requiresApproval: boolean;
  requiredContext: ContextKind[];
  stepHash: string;
}

export interface AssistantPlan {
  planId: string;
  scopeHash: string;
  intent: QaIntent;
  intentTitle: string;
  objective: string;
  objectiveHash: string;
  status: PlanStatus;
  risk: ActionRisk;
  questions: ClarificationQuestion[];
  steps: PlanStep[];
  planHash: string;
  createdAt: string;
}

export interface ProgressEvent {
  sequence: number;
  stepCode: string;
  status: ProgressStatus;
  message: string;
  occurredAt: string;
  eventHash: string;
}

export interface AssistantRun {
  runId: string;
  events: ProgressEvent[];
  status: RunStatus;
  outcome?: RunOutcome | null;
  startedAt: string;
  updatedAt: string;
  runHash: string;
}

export interface AssistantSessionSnapshot {
  scope: QaAssistantScope;
  sequence: number;
  intent: QaIntent;
  state: SessionState;
  eventType: string;
  latestPlan?: AssistantPlan | null;
  activeRun?: AssistantRun | null;
  createdAt: string;
  snapshotHash: string;
}

export interface IntentOption {
  intent: QaIntent;
  journeyCode: string;
  title: string;
  description: string;
  risk: ActionRisk;
  requiredContext: ContextKind[];
}

export interface CreateSessionRequest {
  scope: QaAssistantScope;
  intent: QaIntent;
  idempotencyKey: string;
  requestedAt: string;
}

export interface ShowPlanRequest {
  scope: QaAssistantScope;
  planId: string;
  intent: QaIntent;
  objective: string;
  contextClaims: ContextClaim[];
  idempotencyKey: string;
  requestedAt: string;
}

export interface AnswerClarificationsRequest {
  scope: QaAssistantScope;
  planId: string;
  currentPlanHash: string;
  answers: Array<{ questionId: string; answer: string }>;
  additionalContextClaims: ContextClaim[];
  idempotencyKey: string;
  requestedAt: string;
}

export interface StartRunRequest {
  scope: QaAssistantScope;
  runId: string;
  planHash: string;
  executionConfirmed: boolean;
  dangerousApproval?: { approvalId: string; serverReceiptRef: string } | null;
  idempotencyKey: string;
  requestedAt: string;
}

export interface SynchronizeRunRequest {
  scope: QaAssistantScope;
  runId: string;
  idempotencyKey: string;
  requestedAt: string;
}

export type ApprovalStatus = 'PENDING' | 'APPROVED' | 'REJECTED';

export interface ApprovalView {
  approvalId: string;
  scope: QaAssistantScope;
  planHash: string;
  requestedBy: string;
  requestedAt: string;
  expiresAt: string;
  status: ApprovalStatus;
  decisionId?: string | null;
  decidedBy?: string | null;
  decidedAt?: string | null;
  serverReceiptRef: string;
  /** Время базы данных в момент чтения. Оно используется вместо часов браузера. */
  databaseNow: string;
}

export interface ApprovalRequestRequest {
  scope: QaAssistantScope;
  approvalId: string;
  planHash: string;
  idempotencyKey: string;
}

export interface ApprovalDecisionRequest {
  scope: QaAssistantScope;
  decisionId: string;
  planHash: string;
  reason: string;
  idempotencyKey: string;
}

export type J1PublishApprovalState = 'MISSING' | 'PENDING' | 'APPROVED' | 'REJECTED' | 'EXPIRED';

/**
 * Проверенная сервером пауза между J1-review и публикацией тест-кейсов.
 * Рабочий запуск намеренно не передаётся в запросе на действие из браузера:
 * сервер выводит его из неизменяемой связки запуска помощника.
 */
export interface J1PublishPauseView {
  pauseId: string;
  workspaceId: string;
  runId: string;
  scope: Pick<QaAssistantScope, 'tenantId' | 'projectId' | 'sessionId'>;
  approvalId: string;
  requestedBy: string;
  requestedAt: string;
  expiresAt: string;
  approvalState: J1PublishApprovalState;
  decidedBy?: string | null;
  decidedAt?: string | null;
  resumeId?: string | null;
  databaseNow: string;
}

export type J2CiApprovalState = 'PENDING' | 'APPROVED' | 'REJECTED' | 'EXPIRED';

/**
 * Серверная пауза перед запуском точного набора регрессионных тестов J2.
 * Все идентификаторы привязки предназначены для проверки ответа, а не для
 * самостоятельного построения запроса подтверждения в браузере.
 */
export interface J2CiPauseView {
  pauseId: string;
  workspaceId: string;
  runId: string;
  planStepId: string;
  planTaskId: string;
  ciStepId: string;
  ciTaskId: string;
  ciRequestId: string;
  ciIdempotencyKey: string;
  journeyId: string;
  scopeHash: string;
  assessmentHash: string;
  planHash: string;
  selectedTestSetHash: string;
  ciConfigurationHash: string;
  targetHash: string;
  selectedTestIds: string[];
  requestedBy: string;
  approvalId: string;
  requestedAt: string;
  expiresAt: string;
  taskStatus: string;
  approvalState: J2CiApprovalState;
  decidedBy?: string | null;
  decidedAt?: string | null;
  resumeId?: string | null;
  databaseNow: string;
}

export type J4FindingVerdict = 'CONFIRMED' | 'REJECTED' | 'NEEDS_MORE_EVIDENCE';

export interface J4FindingMaterialView {
  artifactId: string;
  kind: string;
  safeStorageRef: string;
  contentHash: string;
  byteSize: number;
}

export interface J4FindingDecisionView {
  decisionId: string;
  verdict: J4FindingVerdict;
  reproducedByHuman: boolean;
  reviewerSubject: string;
  noteHash: string;
  decidedAt: string;
  decisionHash: string;
}

export interface J4FindingView {
  findingId: string;
  severity: string;
  title: string;
  observed: string;
  expected: string;
  reproductionActionIds: string[];
  materials: J4FindingMaterialView[];
  decision?: J4FindingDecisionView | null;
}

export interface J4FindingReviewPauseView {
  pauseId: string;
  reviewId: string;
  packageId: string;
  workspaceId: string;
  workspaceRunId: string;
  assistantRunId: string;
  reviewStepId: string;
  reviewTaskId: string;
  packageHash: string;
  runHash: string;
  requestedBy: string;
  requestedAt: string;
  pauseHash: string;
  taskStatus: string;
  reviewState: 'PENDING' | 'COMPLETED';
  findings: J4FindingView[];
  databaseNow: string;
}

export interface J4FindingDecisionRequest {
  verdict: J4FindingVerdict;
  reproducedByHuman: boolean;
  note: string;
  idempotencyKey: string;
}

export interface J4FindingMaterialContentView {
  artifactId: string;
  kind: string;
  mediaType: string;
  contentHash: string;
  byteSize: number;
  base64Content: string;
}

export interface QaAssistantClient {
  listWorkspaceScopes(): Promise<QaAssistantWorkspaceOption[]>;
  resolveWorkspaceScope(workspaceId: string): Promise<QaAssistantScope>;
  createChangeSetCapture(scope: QaAssistantScope, request: CreateChangeSetCaptureRequest): Promise<ChangeSetCaptureView>;
  findChangeSetCapture(scope: QaAssistantScope, captureId: string): Promise<ChangeSetCaptureView>;
  listJ1ApprovedRequirements(scope: QaAssistantScope): Promise<J1ApprovedRequirementOption[]>;
  createJ1RequirementContextCapture(scope: QaAssistantScope, request: CreateJ1RequirementContextRequest): Promise<J1RequirementContextCaptureView>;
  findJ1RequirementContextCapture(scope: QaAssistantScope, captureId: string): Promise<J1RequirementContextCaptureView>;
  listJ3OfficialRuns(scope: QaAssistantScope): Promise<J3OfficialRunOption[]>;
  createJ3RunContextCapture(scope: QaAssistantScope, request: CreateJ3RunContextCaptureRequest): Promise<J3RunContextCaptureView>;
  findJ3RunContextCapture(scope: QaAssistantScope, captureId: string): Promise<J3RunContextCaptureView>;
  findJ3JourneyPause(scope: QaAssistantScope, assistantRunId: string): Promise<J3JourneyPauseView>;
  listJ3CandidateRuns(scope: QaAssistantScope, pauseId: string): Promise<J3CandidateRun[]>;
  approveJ3JourneyPause(scope: QaAssistantScope, pauseId: string, approvalId: string, selectedRunRef: string, reason: string, idempotencyKey: string): Promise<J3JourneyPauseView>;
  rejectJ3JourneyPause(scope: QaAssistantScope, pauseId: string, approvalId: string, reason: string, idempotencyKey: string): Promise<J3JourneyPauseView>;
  findJ4ExplorationPolicy(scope: QaAssistantScope): Promise<J4ExplorationPolicyView>;
  createJ4ExplorationContextCapture(scope: QaAssistantScope, request: CreateJ4ExplorationContextRequest): Promise<J4ExplorationContextCaptureView>;
  findJ4ExplorationContextCapture(scope: QaAssistantScope, captureId: string): Promise<J4ExplorationContextCaptureView>;
  findJ5SecurityProfiles(scope: QaAssistantScope): Promise<J5SecurityProfile[]>;
  findJ5SecuritySources(scope: QaAssistantScope): Promise<J5SecurityStoredSource[]>;
  createJ5SecurityContext(scope: QaAssistantScope, request: J5SecurityContextRequest): Promise<J5SecurityContextCapture>;
  findJ5SecurityContext(scope: QaAssistantScope, captureId: string): Promise<J5SecurityContextCapture>;
  findJ5DangerousApprovalByAssistantRun(scope: QaAssistantScope, assistantRunId: string): Promise<J5DangerousApprovalView>;
  approveJ5DangerousApproval(pauseId: string, approvalId: string, request: J5DangerousApprovalDecisionRequest): Promise<J5DangerousApprovalView>;
  rejectJ5DangerousApproval(pauseId: string, approvalId: string, request: J5DangerousApprovalDecisionRequest): Promise<J5DangerousApprovalView>;
  findJ6TestDataPolicy(scope: QaAssistantScope): Promise<J6TestDataPolicyView>;
  createJ6TestDataContextCapture(scope: QaAssistantScope, request: CreateJ6TestDataContextRequest): Promise<J6TestDataContextCaptureView>;
  findJ6TestDataContextCapture(scope: QaAssistantScope, captureId: string): Promise<J6TestDataContextCaptureView>;
  listJ7EligibleRuns(scope: QaAssistantScope): Promise<J7SourceRunOption[]>;
  createJ7ReleaseContextCapture(scope: QaAssistantScope, request: CreateJ7ReleaseContextRequest): Promise<J7ReleaseContextCaptureView>;
  findJ7ReleaseContextCapture(scope: QaAssistantScope, captureId: string): Promise<J7ReleaseContextCaptureView>;
  findJ7ReleaseContextByAssistantRun(scope: QaAssistantScope, assistantRunId: string): Promise<J7ReleaseContextCaptureView>;
  findJ7Review(scope: QaAssistantScope, requestId: string): Promise<J7ReviewView>;
  findJ7ReviewByAssistantRun(scope: QaAssistantScope, assistantRunId: string): Promise<J7ReviewView>;
  acknowledgeJ7Review(scope: QaAssistantScope, requestId: string, reason: string, idempotencyKey: string): Promise<J7ReviewView>;
  rejectJ7Review(scope: QaAssistantScope, requestId: string, reason: string, idempotencyKey: string): Promise<J7ReviewView>;
  createSession(request: CreateSessionRequest): Promise<AssistantSessionSnapshot>;
  showPlan(sessionId: string, request: ShowPlanRequest): Promise<AssistantSessionSnapshot>;
  answerClarifications(sessionId: string, request: AnswerClarificationsRequest): Promise<AssistantSessionSnapshot>;
  startRun(sessionId: string, request: StartRunRequest): Promise<AssistantSessionSnapshot>;
  synchronizeRun(sessionId: string, request: SynchronizeRunRequest): Promise<AssistantSessionSnapshot>;
  reconnect(scope: QaAssistantScope): Promise<AssistantSessionSnapshot>;
  requestApproval(sessionId: string, request: ApprovalRequestRequest): Promise<ApprovalView>;
  findApproval(scope: QaAssistantScope, approvalId: string): Promise<ApprovalView>;
  approveApproval(sessionId: string, approvalId: string, request: ApprovalDecisionRequest): Promise<ApprovalView>;
  rejectApproval(sessionId: string, approvalId: string, request: ApprovalDecisionRequest): Promise<ApprovalView>;
  findJ1PublishPause(scope: QaAssistantScope, assistantRunId: string): Promise<J1PublishPauseView>;
  renewJ1PublishApproval(scope: QaAssistantScope, pauseId: string, idempotencyKey: string): Promise<J1PublishPauseView>;
  approveJ1PublishApproval(scope: QaAssistantScope, pauseId: string, approvalId: string, reason: string, idempotencyKey: string): Promise<J1PublishPauseView>;
  rejectJ1PublishApproval(scope: QaAssistantScope, pauseId: string, approvalId: string, reason: string, idempotencyKey: string): Promise<J1PublishPauseView>;
  findJ2CiPause(scope: QaAssistantScope, assistantRunId: string): Promise<J2CiPauseView>;
  renewJ2CiApproval(scope: QaAssistantScope, pauseId: string, idempotencyKey: string): Promise<J2CiPauseView>;
  approveJ2CiApproval(scope: QaAssistantScope, pauseId: string, approvalId: string, reason: string, idempotencyKey: string): Promise<J2CiPauseView>;
  rejectJ2CiApproval(scope: QaAssistantScope, pauseId: string, approvalId: string, reason: string, idempotencyKey: string): Promise<J2CiPauseView>;
  findJ4FindingReview(scope: QaAssistantScope, assistantRunId: string): Promise<J4FindingReviewPauseView>;
  decideJ4Finding(scope: QaAssistantScope, pauseId: string, findingId: string, decisionId: string, request: J4FindingDecisionRequest): Promise<J4FindingReviewPauseView>;
  loadJ4FindingMaterial(scope: QaAssistantScope, pauseId: string, artifactId: string): Promise<J4FindingMaterialContentView>;
}
