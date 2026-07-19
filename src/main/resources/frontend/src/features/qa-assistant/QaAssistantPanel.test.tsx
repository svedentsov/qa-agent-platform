import { act, cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { QaAssistantPanel } from './QaAssistantPanel';
import { peekPendingStartCommand } from './qaAssistantPendingCommandStore';
import type {
  AssistantPlan,
  AssistantSessionSnapshot,
  ApprovalDecisionRequest,
  ApprovalRequestRequest,
  ApprovalView,
  ChangeSetCaptureView,
  ContextClaim,
  J1ApprovedRequirementOption,
  J1PublishPauseView,
  J1RequirementContextCaptureView,
  J2CiPauseView,
  J5DangerousApprovalView,
  J5SecurityContextCapture,
  J5SecurityProfile,
  J5SecurityStoredSource,
  J7ReleaseContextCaptureView,
  J7SourceRunOption,
  QaAssistantClient,
  QaAssistantScope,
} from './types';

const scope: QaAssistantScope = {
  tenantId: 'tenant-j8',
  projectId: '41800000-0000-0000-0000-000000000001',
  sessionId: '41800000-0000-0000-0000-000000000002',
  workspaceId: '41800000-0000-0000-0000-000000000003',
};

const hash = 'a'.repeat(64);
const approvalId = '41800000-0000-4000-8000-000000000006';
const receipt = 'b'.repeat(64);
const changeSetClaim: ContextClaim = {
  kind: 'CHANGE_SET',
  artifactRef: '41800000-0000-4000-8000-000000000030',
  evidenceReceiptRef: '41800000-0000-4000-8000-000000000031',
  schemaVersion: 1,
};
const changeSetCapture = (
  status: ChangeSetCaptureView['status'],
  overrides: Partial<ChangeSetCaptureView> = {},
): ChangeSetCaptureView => ({
  captureId: '41800000-0000-4000-8000-000000000032',
  workspaceId: scope.workspaceId,
  status,
  repositoryId: `local:${'7'.repeat(64)}`,
  baseRef: 'main',
  headRef: 'HEAD',
  requestedBy: 'qa-user',
  baseCommit: status === 'SUCCEEDED' ? '8'.repeat(40) : null,
  headCommit: status === 'SUCCEEDED' ? '9'.repeat(40) : null,
  observedAt: status === 'SUCCEEDED' ? '2026-07-11T12:00:00Z' : null,
  evidenceHash: status === 'SUCCEEDED' ? 'a'.repeat(64) : null,
  contextClaim: status === 'SUCCEEDED' ? changeSetClaim : null,
  failureCode: status === 'FAILED' ? 'CONTEXT_CAPTURE_SCM_UNAVAILABLE' : null,
  createdAt: '2026-07-11T11:59:59Z',
  completedAt: status === 'SUCCEEDED' || status === 'FAILED'
    ? '2026-07-11T12:00:00Z'
    : null,
  ...overrides,
});
const j1RequirementClaim: ContextClaim = {
  kind: 'REQUIREMENT_SNAPSHOT',
  artifactRef: '41800000-0000-4000-8000-000000000034',
  evidenceReceiptRef: '41800000-0000-4000-8000-000000000035',
  schemaVersion: 1,
};
const j1RequirementOption: J1ApprovedRequirementOption = {
  requirementId: '41800000-0000-4000-8000-000000000033',
  title: 'Вход пользователя',
  statement: 'Пользователь входит с действующими данными.',
  type: 'FUNCTIONAL',
  priority: 'HIGH',
  sourceType: 'TMS',
  sourceReference: 'REQ-418',
  approvedBy: 'qa-lead',
  approvedAt: '2026-07-11T10:00:00Z',
  updatedAt: '2026-07-11T10:01:00Z',
  acceptanceCriteria: [{
    criterionId: 'AC-LOGIN',
    statement: 'После входа открывается личный кабинет.',
    verifiable: true,
  }],
  businessRules: [],
  openQuestions: [],
  sourceReferences: ['https://requirements.local/REQ-418'],
  canUse: true,
  unavailableReason: '',
};
const j1RequirementCapture: J1RequirementContextCaptureView = {
  captureId: '41800000-0000-4000-8000-000000000036',
  workspaceId: scope.workspaceId,
  sourceKind: 'APPROVED_REQUIREMENT',
  sourceRequirementId: j1RequirementOption.requirementId,
  requirement: {
    requirementId: j1RequirementOption.requirementId,
    title: j1RequirementOption.title,
    statement: j1RequirementOption.statement,
    acceptanceCriteria: j1RequirementOption.acceptanceCriteria,
    businessRules: j1RequirementOption.businessRules,
    openQuestions: j1RequirementOption.openQuestions,
    sourceReferences: j1RequirementOption.sourceReferences,
  },
  requestedBy: 'qa-user',
  artifactHash: 'c'.repeat(64),
  contextClaim: j1RequirementClaim,
  capturedAt: '2026-07-11T10:02:00Z',
  createdNew: true,
};
const j5Profile: J5SecurityProfile = {
  profileId: 'local-security-sandbox',
  label: 'Локальная изолированная среда',
  inlineInputAllowed: false,
};
const j5Source: J5SecurityStoredSource = {
  sourceId: '41800000-0000-4000-8000-000000000060',
  label: 'Снимок API заказов',
  observedAt: '2026-07-11T10:00:00Z',
};
const j5Claims: J5SecurityContextCapture['contextClaims'] = [{
  kind: 'OPENAPI_SNAPSHOT',
  artifactRef: '41800000-0000-4000-8000-000000000061',
  evidenceReceiptRef: '41800000-0000-4000-8000-000000000062',
  schemaVersion: 1,
}, {
  kind: 'CODE_SNAPSHOT',
  artifactRef: '41800000-0000-4000-8000-000000000063',
  evidenceReceiptRef: '41800000-0000-4000-8000-000000000064',
  schemaVersion: 1,
}, {
  kind: 'ACCESS_POLICY',
  artifactRef: '41800000-0000-4000-8000-000000000065',
  evidenceReceiptRef: '41800000-0000-4000-8000-000000000066',
  schemaVersion: 1,
}, {
  kind: 'ALLOWED_ENVIRONMENT',
  artifactRef: '41800000-0000-4000-8000-000000000067',
  evidenceReceiptRef: '41800000-0000-4000-8000-000000000068',
  schemaVersion: 1,
}];
const j5Capture: J5SecurityContextCapture = {
  captureId: '41800000-0000-4000-8000-000000000069',
  workspaceId: scope.workspaceId,
  status: 'SUCCEEDED',
  profile: j5Profile,
  inputMode: 'STORED_SOURCE',
  sourceId: j5Source.sourceId,
  sourceLabel: j5Source.label,
  requestedBy: 'qa-user',
  contextClaims: j5Claims,
  createdAt: '2026-07-11T10:00:01Z',
  completedAt: '2026-07-11T10:00:02Z',
};
const j5AssistantRunId = '41800000-0000-4000-8000-000000000070';
const j5DangerousPause: J5DangerousApprovalView = {
  pauseId: '41800000-0000-4000-8000-000000000071',
  approvalId: '41800000-0000-4000-8000-000000000072',
  workspaceId: scope.workspaceId,
  workspaceRunId: '41800000-0000-4000-8000-000000000073',
  assistantRunId: j5AssistantRunId,
  stepId: '41800000-0000-4000-8000-000000000074',
  taskId: '41800000-0000-4000-8000-000000000075',
  journeyId: '41800000-0000-4000-8000-000000000076',
  snapshotHash: '1'.repeat(64),
  scopeHash: '2'.repeat(64),
  planHash: '3'.repeat(64),
  environmentHash: '4'.repeat(64),
  dangerousScenarioSetHash: '5'.repeat(64),
  targetHash: '6'.repeat(64),
  requestedBy: 'security-run-author',
  requestedAt: '2026-07-11T10:00:00Z',
  expiresAt: '2026-07-11T11:00:00Z',
  taskStatus: 'WAITING_APPROVAL',
  approvalState: 'PENDING',
  decision: null,
  decidedBy: null,
  decidedAt: null,
  decisionHash: null,
};
const j7Sources = [
  'J1_REQUIREMENTS',
  'J2_REGRESSION',
  'J3_DEFECT_RETEST',
  'J4_EXPLORATORY_UI',
  'J5_SECURITY',
  'J6_TEST_DATA',
] as const;
const j7Options: J7SourceRunOption[] = j7Sources.map((source, index) => ({
  source,
  sourceLabel: `${source.slice(0, 2)} — завершённый проверенный запуск`,
  runId: `41800000-0000-4000-8000-00000000004${index}`,
  startedAt: `2026-07-11T0${index}:00:00Z`,
  completedAt: `2026-07-11T0${index}:30:00Z`,
}));
const j7Claims: ContextClaim[] = [{
  kind: 'QUALITY_EVIDENCE',
  artifactRef: '41800000-0000-4000-8000-000000000050',
  evidenceReceiptRef: '41800000-0000-4000-8000-000000000051',
  schemaVersion: 1,
}, {
  kind: 'RELEASE_CANDIDATE',
  artifactRef: '41800000-0000-4000-8000-000000000052',
  evidenceReceiptRef: '41800000-0000-4000-8000-000000000053',
  schemaVersion: 1,
}];
const j7Capture: J7ReleaseContextCaptureView = {
  captureId: '41800000-0000-4000-8000-000000000054',
  workspaceId: scope.workspaceId,
  releaseId: 'release-1',
  releaseVersion: '1.0.0',
  candidateId: 'candidate-1',
  environment: 'staging',
  sourceRevision: '7'.repeat(40),
  asOf: '2026-07-11T10:00:00Z',
  sourceRuns: j7Options.map((option) => ({
    source: option.source, runId: option.runId, completedAt: option.completedAt,
  })),
  sourceReceiptSetHash: '8'.repeat(64),
  requestedBy: 'qa-user',
  contextClaims: j7Claims,
  createdAt: '2026-07-11T10:00:00Z',
  completedAt: '2026-07-11T10:00:01Z',
};
const plan = (
  status: AssistantPlan['status'],
  dangerous = true,
  planHash = hash,
): AssistantPlan => ({
  planId: '41800000-0000-0000-0000-000000000004',
  scopeHash: hash,
  intent: dangerous ? 'J5_API_ACCESS_SECURITY' : 'J1_REQUIREMENTS_TO_TESTS',
  intentTitle: dangerous ? 'Проверить API и права доступа' : 'Спроектировать тестирование по требованиям',
  objective: 'Проверить пользовательский сценарий',
  objectiveHash: hash,
  status,
  risk: dangerous ? 'DANGEROUS' : 'CONTROLLED_CHANGE',
  questions: status === 'NEEDS_CLARIFICATION' ? [{
    questionId: 'missing:openapi_snapshot',
    contextKind: 'OPENAPI_SNAPSHOT',
    prompt: 'Какую проверенную версию OpenAPI использовать?',
    blocksExecution: true,
  }] : [],
  steps: [{
    stepCode: dangerous ? 'J5-1' : 'J1-1',
    title: 'Проверить входные данные',
    description: 'Зафиксировать точную версию источников.',
    effect: 'READ_ONLY',
    requiresApproval: false,
    requiredContext: dangerous ? ['OPENAPI_SNAPSHOT'] : ['REQUIREMENT_SNAPSHOT'],
    stepHash: hash,
  }],
  planHash,
  createdAt: '2026-07-11T12:00:01Z',
});

const j2Plan = (
  status: AssistantPlan['status'],
  objective = 'Проверить изменение заказа',
): AssistantPlan => ({
  ...plan(status, false),
  intent: 'J2_CHANGE_TO_REGRESSION',
  intentTitle: 'Проверить изменение',
  objective,
  status,
  questions: status === 'NEEDS_CLARIFICATION' ? [{
    questionId: 'missing:change_set',
    contextKind: 'CHANGE_SET',
    prompt: 'Какой проверенный набор изменений использовать?',
    blocksExecution: true,
  }] : [],
  steps: [{
    ...plan(status, false).steps[0],
    stepCode: 'J2-1',
    title: 'Оценить влияние изменения',
    requiredContext: ['CHANGE_SET'],
  }],
});

const j7Plan = (objective = 'Оценить выпуск 1.0.0'): AssistantPlan => ({
  ...plan('READY', false),
  intent: 'J7_RELEASE_READINESS',
  intentTitle: 'Оценить готовность релиза',
  objective,
  questions: [],
  steps: [{
    ...plan('READY', false).steps[0],
    stepCode: 'J7-1',
    title: 'Проверить состав релиза',
    requiredContext: ['RELEASE_CANDIDATE', 'QUALITY_EVIDENCE'],
  }],
});

const approval = (
  status: ApprovalView['status'],
  overrides: Partial<ApprovalView> = {},
): ApprovalView => ({
  approvalId,
  scope,
  planHash: hash,
  requestedBy: 'requester-418',
  requestedAt: '2026-07-11T12:01:00Z',
  expiresAt: '2026-07-11T12:31:00Z',
  status,
  decisionId: status === 'PENDING' ? null : '41800000-0000-4000-8000-000000000007',
  decidedBy: status === 'PENDING' ? null : 'reviewer-418',
  decidedAt: status === 'PENDING' ? null : '2026-07-11T12:02:00Z',
  serverReceiptRef: status === 'APPROVED' ? receipt : '',
  databaseNow: '2026-07-11T12:03:00Z',
  ...overrides,
});

const j1Pause = (
  approvalState: J1PublishPauseView['approvalState'],
  overrides: Partial<J1PublishPauseView> = {},
): J1PublishPauseView => ({
  pauseId: '41800000-0000-4000-8000-000000000014',
  workspaceId: scope.workspaceId,
  runId: '41800000-0000-4000-8000-000000000015',
  scope: {
    tenantId: scope.tenantId,
    projectId: scope.projectId,
    sessionId: scope.sessionId,
  },
  approvalId: '41800000-0000-4000-8000-000000000016',
  requestedBy: 'requester-j1',
  requestedAt: '2026-07-11T12:01:00Z',
  expiresAt: '2026-07-11T12:31:00Z',
  approvalState,
  decidedBy: approvalState === 'APPROVED' ? 'reviewer-j1' : null,
  decidedAt: approvalState === 'APPROVED' ? '2026-07-11T12:02:00Z' : null,
  resumeId: approvalState === 'APPROVED' ? '41800000-0000-4000-8000-000000000017' : null,
  databaseNow: '2026-07-11T12:03:00Z',
  ...overrides,
});

const j2Pause = (
  approvalState: J2CiPauseView['approvalState'],
  overrides: Partial<J2CiPauseView> = {},
): J2CiPauseView => ({
  pauseId: '41800000-0000-4000-8000-000000000020',
  workspaceId: scope.workspaceId,
  runId: '41800000-0000-4000-8000-000000000021',
  planStepId: '41800000-0000-4000-8000-000000000022',
  planTaskId: '41800000-0000-4000-8000-000000000023',
  ciStepId: '41800000-0000-4000-8000-000000000024',
  ciTaskId: '41800000-0000-4000-8000-000000000025',
  ciRequestId: '41800000-0000-4000-8000-000000000026',
  ciIdempotencyKey: 'j2-ci-exact-run',
  journeyId: '41800000-0000-4000-8000-000000000027',
  scopeHash: '1'.repeat(64),
  assessmentHash: '2'.repeat(64),
  planHash: '3'.repeat(64),
  selectedTestSetHash: '4'.repeat(64),
  ciConfigurationHash: '5'.repeat(64),
  targetHash: '6'.repeat(64),
  selectedTestIds: ['com.example.OrderTest', 'com.example.PaymentTest'],
  requestedBy: 'requester-j2',
  approvalId: '41800000-0000-4000-8000-000000000028',
  requestedAt: '2026-07-11T12:01:00Z',
  expiresAt: '2026-07-11T12:31:00Z',
  taskStatus: 'WAITING_APPROVAL',
  approvalState,
  decidedBy: approvalState === 'APPROVED' || approvalState === 'REJECTED' ? 'reviewer-j2' : null,
  decidedAt: approvalState === 'APPROVED' || approvalState === 'REJECTED'
    ? '2026-07-11T12:02:00Z'
    : null,
  resumeId: approvalState === 'APPROVED' ? '41800000-0000-4000-8000-000000000029' : null,
  databaseNow: '2026-07-11T12:03:00Z',
  ...overrides,
});

const snapshot = (
  state: AssistantSessionSnapshot['state'],
  latestPlan?: AssistantPlan | null,
): AssistantSessionSnapshot => ({
  scope,
  sequence: state === 'PLANNING' ? 1 : 2,
  intent: latestPlan?.intent || 'J5_API_ACCESS_SECURITY',
  state,
  eventType: state === 'PLANNING' ? 'SESSION_CREATED' : 'PLAN_SHOWN',
  latestPlan,
  activeRun: null,
  createdAt: '2026-07-11T12:00:01Z',
  snapshotHash: hash,
});

const runningSnapshot: AssistantSessionSnapshot = {
  ...snapshot('RUNNING', plan('READY', false)),
  sequence: 3,
  activeRun: {
    runId: '41800000-0000-0000-0000-000000000005',
    status: 'RUNNING',
    outcome: null,
    events: [{
      sequence: 1,
      stepCode: 'J1-1',
      status: 'STARTED',
      message: 'Проверяем требования',
      occurredAt: '2026-07-11T12:00:03Z',
      eventHash: hash,
    }],
    startedAt: '2026-07-11T12:00:02Z',
    updatedAt: '2026-07-11T12:00:03Z',
    runHash: hash,
  },
};

const finishedSnapshot: AssistantSessionSnapshot = {
  ...runningSnapshot,
  state: 'FINISHED',
  sequence: 4,
  activeRun: {
    ...runningSnapshot.activeRun!,
    status: 'FINISHED',
    outcome: 'PASSED',
    events: [{
      ...runningSnapshot.activeRun!.events[0],
      status: 'COMPLETED',
      message: 'Требования проверены',
    }],
  },
};

const j2RunningSnapshot: AssistantSessionSnapshot = {
  ...runningSnapshot,
  intent: 'J2_CHANGE_TO_REGRESSION',
  latestPlan: {
    ...runningSnapshot.latestPlan!,
    intent: 'J2_CHANGE_TO_REGRESSION',
    intentTitle: 'Проверить изменение',
    steps: [{
      ...runningSnapshot.latestPlan!.steps[0],
      stepCode: 'J2-CI',
      title: 'Запустить выбранные регрессионные тесты',
    }],
  },
  activeRun: {
    ...runningSnapshot.activeRun!,
    runId: '41800000-0000-4000-8000-000000000021',
    events: [{
      ...runningSnapshot.activeRun!.events[0],
      stepCode: 'J2-CI',
      message: 'Ожидаем подтверждение запуска выбранных тестов',
    }],
  },
};

const j5RunningSnapshot: AssistantSessionSnapshot = {
  ...runningSnapshot,
  intent: 'J5_API_ACCESS_SECURITY',
  latestPlan: plan('READY', true),
  activeRun: {
    ...runningSnapshot.activeRun!,
    runId: j5AssistantRunId,
    events: [{
      ...runningSnapshot.activeRun!.events[0],
      stepCode: 'J5-DANGEROUS',
      message: 'Ожидаем независимое подтверждение опасных сценариев',
    }],
  },
};

const client = (): QaAssistantClient => ({
  listWorkspaceScopes: vi.fn().mockResolvedValue([]),
  resolveWorkspaceScope: vi.fn().mockResolvedValue(scope),
  createChangeSetCapture: vi.fn().mockResolvedValue(changeSetCapture('SUCCEEDED')),
  findChangeSetCapture: vi.fn().mockResolvedValue(changeSetCapture('SUCCEEDED')),
  listJ1ApprovedRequirements: vi.fn().mockResolvedValue([]),
  createJ1RequirementContextCapture: vi.fn().mockRejectedValue(new Error('not used')),
  findJ1RequirementContextCapture: vi.fn().mockRejectedValue(new Error('not used')),
  listJ3OfficialRuns: vi.fn().mockResolvedValue([]),
  createJ3RunContextCapture: vi.fn().mockRejectedValue(new Error('not used')),
  findJ3RunContextCapture: vi.fn().mockRejectedValue(new Error('not used')),
  findJ3JourneyPause: vi.fn().mockRejectedValue(new Error('not used')),
  listJ3CandidateRuns: vi.fn().mockResolvedValue([]),
  approveJ3JourneyPause: vi.fn().mockRejectedValue(new Error('not used')),
  rejectJ3JourneyPause: vi.fn().mockRejectedValue(new Error('not used')),
  findJ4ExplorationPolicy: vi.fn().mockRejectedValue(new Error('not used')),
  createJ4ExplorationContextCapture: vi.fn().mockRejectedValue(new Error('not used')),
  findJ4ExplorationContextCapture: vi.fn().mockRejectedValue(new Error('not used')),
  findJ5SecurityProfiles: vi.fn().mockResolvedValue([j5Profile]),
  findJ5SecuritySources: vi.fn().mockResolvedValue([j5Source]),
  createJ5SecurityContext: vi.fn().mockResolvedValue(j5Capture),
  findJ5SecurityContext: vi.fn().mockResolvedValue(j5Capture),
  findJ5DangerousApprovalByAssistantRun: vi.fn().mockResolvedValue(j5DangerousPause),
  approveJ5DangerousApproval: vi.fn().mockRejectedValue(new Error('not used')),
  rejectJ5DangerousApproval: vi.fn().mockRejectedValue(new Error('not used')),
  findJ6TestDataPolicy: vi.fn().mockRejectedValue(new Error('not used')),
  createJ6TestDataContextCapture: vi.fn().mockRejectedValue(new Error('not used')),
  findJ6TestDataContextCapture: vi.fn().mockRejectedValue(new Error('not used')),
  listJ7EligibleRuns: vi.fn().mockResolvedValue([]),
  createJ7ReleaseContextCapture: vi.fn().mockRejectedValue(new Error('not used')),
  findJ7ReleaseContextCapture: vi.fn().mockRejectedValue(new Error('not used')),
  findJ7ReleaseContextByAssistantRun: vi.fn().mockRejectedValue(new Error('not used')),
  findJ7Review: vi.fn().mockRejectedValue(new Error('not used')),
  findJ7ReviewByAssistantRun: vi.fn().mockRejectedValue(new Error('not used')),
  acknowledgeJ7Review: vi.fn().mockRejectedValue(new Error('not used')),
  rejectJ7Review: vi.fn().mockRejectedValue(new Error('not used')),
  createSession: vi.fn().mockResolvedValue(snapshot('PLANNING')),
  showPlan: vi.fn().mockResolvedValue(snapshot('AWAITING_CLARIFICATION', plan('NEEDS_CLARIFICATION'))),
  answerClarifications: vi.fn().mockResolvedValue(snapshot('AWAITING_CLARIFICATION', plan('NEEDS_CLARIFICATION'))),
  startRun: vi.fn().mockResolvedValue(runningSnapshot),
  synchronizeRun: vi.fn().mockResolvedValue(finishedSnapshot),
  reconnect: vi.fn().mockRejectedValue(new Error('not found')),
  requestApproval: vi.fn().mockImplementation((
    _sessionId: string,
    request: ApprovalRequestRequest,
  ) => Promise.resolve(approval('PENDING', { approvalId: request.approvalId }))),
  findApproval: vi.fn().mockResolvedValue(approval('PENDING')),
  approveApproval: vi.fn().mockImplementation((
    _sessionId: string,
    exactApprovalId: string,
    _request: ApprovalDecisionRequest,
  ) => Promise.resolve(approval('APPROVED', { approvalId: exactApprovalId }))),
  rejectApproval: vi.fn().mockImplementation((
    _sessionId: string,
    exactApprovalId: string,
    _request: ApprovalDecisionRequest,
  ) => Promise.resolve(approval('REJECTED', { approvalId: exactApprovalId }))),
  findJ1PublishPause: vi.fn().mockRejectedValue(new Error('J1 review is not ready')),
  renewJ1PublishApproval: vi.fn().mockRejectedValue(new Error('not used')),
  approveJ1PublishApproval: vi.fn().mockRejectedValue(new Error('not used')),
  rejectJ1PublishApproval: vi.fn().mockRejectedValue(new Error('not used')),
  findJ2CiPause: vi.fn().mockRejectedValue(new Error('J2_CI_APPROVAL_PAUSE_NOT_READY_FOR_ASSISTANT_RUN')),
  renewJ2CiApproval: vi.fn().mockRejectedValue(new Error('not used')),
  approveJ2CiApproval: vi.fn().mockRejectedValue(new Error('not used')),
  rejectJ2CiApproval: vi.fn().mockRejectedValue(new Error('not used')),
  findJ4FindingReview: vi.fn().mockRejectedValue(new Error('J4_FINDING_REVIEW_NOT_READY_FOR_ASSISTANT_RUN')),
  decideJ4Finding: vi.fn().mockRejectedValue(new Error('not used')),
  loadJ4FindingMaterial: vi.fn().mockRejectedValue(new Error('not used')),
});

const configureJ1RequirementContext = (api: QaAssistantClient) => {
  vi.mocked(api.listJ1ApprovedRequirements).mockResolvedValue([j1RequirementOption]);
  vi.mocked(api.createJ1RequirementContextCapture).mockResolvedValue(j1RequirementCapture);
  vi.mocked(api.findJ1RequirementContextCapture).mockResolvedValue({
    ...j1RequirementCapture,
    createdNew: false,
  });
};

const captureJ1RequirementContext = async (api: QaAssistantClient) => {
  await screen.findByRole('option', { name: j1RequirementOption.title });
  const prepareButton = screen.getByRole('button', { name: 'Проверить и сохранить требование' });
  await waitFor(() => expect((prepareButton as HTMLButtonElement).disabled).toBe(false));
  fireEvent.click(prepareButton);
  await waitFor(() => expect(api.createJ1RequirementContextCapture).toHaveBeenCalledTimes(1));
  await waitFor(() => expect(
    (screen.getByRole('button', { name: /Показать план/i }) as HTMLButtonElement).disabled,
  ).toBe(false));
};

const captureJ5SecurityContext = async (api: QaAssistantClient) => {
  await screen.findByRole('option', { name: /Снимок API заказов/i });
  const prepareButton = screen.getByRole('button', { name: 'Проверить и сохранить материалы' });
  await waitFor(() => expect((prepareButton as HTMLButtonElement).disabled).toBe(false));
  fireEvent.click(prepareButton);
  await waitFor(() => expect(api.createJ5SecurityContext).toHaveBeenCalledTimes(1));
  await waitFor(() => expect(
    (screen.getByRole('button', { name: /Показать план/i }) as HTMLButtonElement).disabled,
  ).toBe(false));
};

const refreshReadyPlanAfterContextCapture = async (api: QaAssistantClient) => {
  fireEvent.click(screen.getByRole('button', { name: /Показать план/i }));
  await waitFor(() => expect(api.showPlan).toHaveBeenCalledTimes(1));
  await screen.findByRole('button', { name: /Запустить настоящий процесс/i });
};

describe('QaAssistantPanel', () => {
  afterEach(() => {
    cleanup();
    window.sessionStorage.clear();
    vi.clearAllMocks();
    vi.useRealTimers();
  });

  it('offers seven understandable QA tasks and shows a plan without starting it', async () => {
    const api = client();
    render(<QaAssistantPanel scope={scope} client={api} restoreOnMount={false} />);

    expect(screen.getAllByRole('radio')).toHaveLength(7);
    expect(screen.queryByText(/autonomous-developer/i)).toBeNull();
    fireEvent.click(screen.getByLabelText(/Проверить API и доступ/i));
    await screen.findByRole('option', { name: /Снимок API заказов/i });
    fireEvent.change(screen.getByPlaceholderText('Что именно нужно проверить?'), {
      target: { value: 'Проверить роли заказа' },
    });
    const showPlan = screen.getByRole('button', { name: /Показать план/i });
    expect((showPlan as HTMLButtonElement).disabled).toBe(true);
    fireEvent.click(screen.getByRole('button', { name: 'Проверить и сохранить материалы' }));
    await waitFor(() => expect((showPlan as HTMLButtonElement).disabled).toBe(false));
    fireEvent.click(showPlan);

    await waitFor(() => expect(api.createSession).toHaveBeenCalledTimes(1));
    await waitFor(() => expect(api.showPlan).toHaveBeenCalledTimes(1));
    expect(api.showPlan).toHaveBeenCalledWith(scope.sessionId, expect.objectContaining({
      intent: 'J5_API_ACCESS_SECURITY',
      contextClaims: j5Claims,
    }));
    expect(api.startRun).not.toHaveBeenCalled();
    expect(await screen.findByText('Что нужно уточнить')).toBeTruthy();
    expect(screen.getByText(/никогда не запускают выполнение/i)).toBeTruthy();
    expect(screen.getByText(/подставятся только из проверенного серверного снимка J5/i)).toBeTruthy();
    expect(screen.queryByLabelText(/Источник: Какую проверенную версию OpenAPI/i)).toBeNull();
    expect(screen.queryByLabelText(/Квитанция: Какую проверенную версию OpenAPI/i)).toBeNull();
  });

  it('shows a real reconnect failure but keeps a missing new session quiet', async () => {
    const denied = client();
    vi.mocked(denied.reconnect).mockRejectedValue(new Error('Недостаточно прав для восстановления работы'));
    const deniedView = render(<QaAssistantPanel scope={scope} client={denied} />);

    expect(await screen.findByText('Недостаточно прав для восстановления работы')).toBeTruthy();
    deniedView.unmount();

    const missing = client();
    vi.mocked(missing.reconnect).mockRejectedValue(new Error('QA_ASSISTANT_SESSION_NOT_FOUND'));
    render(<QaAssistantPanel scope={scope} client={missing} />);
    await waitFor(() => expect(missing.reconnect).toHaveBeenCalledTimes(1));
    expect(screen.queryByText('QA_ASSISTANT_SESSION_NOT_FOUND')).toBeNull();
  });

  it('shows the exact J5 dangerous pause for the active run without editable identifiers', async () => {
    const api = client();
    render(
      <QaAssistantPanel
        scope={scope}
        client={api}
        initialSnapshot={j5RunningSnapshot}
        restoreOnMount={false}
      />,
    );

    expect(await screen.findByText('Ожидается решение другого пользователя')).toBeTruthy();
    expect(api.findJ5DangerousApprovalByAssistantRun).toHaveBeenCalledWith(
      scope,
      j5AssistantRunId,
    );
    expect(screen.getByText(j5DangerousPause.targetHash)).toBeTruthy();
    expect(screen.queryByLabelText(/UUID остановки|UUID подтверждения|адрес исполнителя|секрет/i))
      .toBeNull();
  });

  it('adds the server-created requirement snapshot to the J1 plan without UUID fields', async () => {
    const api = client();
    vi.mocked(api.listJ1ApprovedRequirements).mockResolvedValue([j1RequirementOption]);
    vi.mocked(api.createJ1RequirementContextCapture).mockResolvedValue(j1RequirementCapture);
    vi.mocked(api.findJ1RequirementContextCapture).mockResolvedValue({
      ...j1RequirementCapture,
      createdNew: false,
    });
    vi.mocked(api.showPlan).mockResolvedValue(snapshot('READY_TO_RUN', plan('READY', false)));
    render(<QaAssistantPanel scope={scope} client={api} restoreOnMount={false} />);

    const prepareButton = screen.getByRole('button', { name: 'Проверить и сохранить требование' });
    await waitFor(() => expect((prepareButton as HTMLButtonElement).disabled).toBe(false));
    expect(screen.queryByLabelText(/UUID|квитанц|артефакт/i)).toBeNull();
    fireEvent.change(screen.getByPlaceholderText('Что именно нужно проверить?'), {
      target: { value: 'Проверить пользовательский сценарий' },
    });
    const showButton = screen.getByRole('button', { name: /Показать план/i });
    expect((showButton as HTMLButtonElement).disabled).toBe(true);
    fireEvent.click(prepareButton);

    await waitFor(() => expect((showButton as HTMLButtonElement).disabled).toBe(false));
    fireEvent.click(showButton);

    await waitFor(() => expect(api.showPlan).toHaveBeenCalledWith(
      scope.sessionId,
      expect.objectContaining({
        intent: 'J1_REQUIREMENTS_TO_TESTS',
        contextClaims: [j1RequirementClaim],
      }),
    ));
  });

  it('adds the two server-created J7 claims to the plan and never asks for their UUIDs', async () => {
    const api = client();
    vi.mocked(api.listJ7EligibleRuns).mockResolvedValue(j7Options);
    vi.mocked(api.createJ7ReleaseContextCapture).mockResolvedValue(j7Capture);
    vi.mocked(api.findJ7ReleaseContextCapture).mockResolvedValue(j7Capture);
    vi.mocked(api.showPlan).mockResolvedValue(
      snapshot('READY_TO_RUN', j7Plan()),
    );
    render(<QaAssistantPanel scope={scope} client={api} restoreOnMount={false} />);

    fireEvent.click(screen.getByLabelText(/Оценить готовность релиза/i));
    const prepareButton = screen.getByRole('button', { name: 'Проверить и сохранить выпуск' });
    await waitFor(() => expect((prepareButton as HTMLButtonElement).disabled).toBe(false));
    expect(screen.queryByLabelText(/UUID артефакта|UUID доказательства/i)).toBeNull();
    fireEvent.change(screen.getByPlaceholderText('Что именно нужно проверить?'), {
      target: { value: 'Оценить выпуск 1.0.0' },
    });
    const showButton = screen.getByRole('button', { name: /Показать план/i });
    expect((showButton as HTMLButtonElement).disabled).toBe(true);
    fireEvent.click(prepareButton);

    await waitFor(() => expect((showButton as HTMLButtonElement).disabled).toBe(false));
    fireEvent.click(showButton);

    await waitFor(() => expect(api.showPlan).toHaveBeenCalledWith(
      scope.sessionId,
      expect.objectContaining({
        intent: 'J7_RELEASE_READINESS',
        contextClaims: [j7Claims[1], j7Claims[0]],
      }),
    ));
    expect(screen.getByRole('button', { name: /Запустить настоящий процесс/i })).toBeTruthy();
  });

  it('captures the exact J2 change set and adds its verified claim to the plan automatically', async () => {
    const api = client();
    vi.mocked(api.showPlan).mockResolvedValue(
      snapshot('READY_TO_RUN', j2Plan('READY')),
    );
    render(<QaAssistantPanel scope={scope} client={api} restoreOnMount={false} />);

    fireEvent.click(screen.getByLabelText(/Проверить изменение/i));
    fireEvent.change(screen.getByPlaceholderText('Что именно нужно проверить?'), {
      target: { value: 'Проверить изменение заказа' },
    });
    const showButton = screen.getByRole('button', { name: /Показать план/i }) as HTMLButtonElement;
    expect(showButton.disabled).toBe(true);

    fireEvent.click(screen.getByRole('button', { name: 'Зафиксировать набор изменений' }));

    await waitFor(() => expect(api.createChangeSetCapture).toHaveBeenCalledWith(scope, {
      baseRef: 'main',
      headRef: 'HEAD',
      idempotencyKey: expect.stringMatching(/^j2-context-/),
    }));
    await waitFor(() => expect(showButton.disabled).toBe(false));
    expect(screen.getByText(/Проверенная ссылка будет добавлена в план автоматически/i)).toBeTruthy();

    fireEvent.click(showButton);

    await waitFor(() => expect(api.showPlan).toHaveBeenCalledWith(
      scope.sessionId,
      expect.objectContaining({
        scope,
        intent: 'J2_CHANGE_TO_REGRESSION',
        contextClaims: [changeSetClaim],
      }),
    ));
  });

  it('polls only the capture returned by the server until the J2 evidence is ready', async () => {
    vi.useFakeTimers();
    const api = client();
    vi.mocked(api.createChangeSetCapture).mockResolvedValue(changeSetCapture('QUEUED'));
    vi.mocked(api.findChangeSetCapture).mockResolvedValue(changeSetCapture('SUCCEEDED'));
    render(<QaAssistantPanel scope={scope} client={api} restoreOnMount={false} />);

    fireEvent.click(screen.getByLabelText(/Проверить изменение/i));
    await act(async () => {
      fireEvent.click(screen.getByRole('button', { name: 'Зафиксировать набор изменений' }));
      await Promise.resolve();
      await Promise.resolve();
    });
    expect(api.createChangeSetCapture).toHaveBeenCalledTimes(1);
    expect(screen.getByText(/захват поставлен в надёжную очередь/i)).toBeTruthy();

    await act(async () => {
      await vi.advanceTimersByTimeAsync(500);
    });

    expect(api.findChangeSetCapture).toHaveBeenCalledWith(
      scope,
      '41800000-0000-4000-8000-000000000032',
    );
    expect(screen.getByText(/набор изменений проверен и готов/i)).toBeTruthy();
  });

  it('repeats an uncertain J2 capture with the same idempotency key', async () => {
    const api = client();
    vi.mocked(api.createChangeSetCapture)
      .mockRejectedValueOnce(new Error('Связь прервана после постановки захвата в очередь'))
      .mockResolvedValueOnce(changeSetCapture('SUCCEEDED'));
    render(<QaAssistantPanel scope={scope} client={api} restoreOnMount={false} />);

    fireEvent.click(screen.getByLabelText(/Проверить изменение/i));
    fireEvent.click(screen.getByRole('button', { name: 'Зафиксировать набор изменений' }));
    expect(await screen.findByText(/Связь прервана после постановки захвата в очередь/i)).toBeTruthy();
    const firstCall = vi.mocked(api.createChangeSetCapture).mock.calls[0];

    fireEvent.click(screen.getByRole('button', { name: 'Зафиксировать набор изменений' }));
    await waitFor(() => expect(api.createChangeSetCapture).toHaveBeenCalledTimes(2));

    expect(vi.mocked(api.createChangeSetCapture).mock.calls[1]).toEqual(firstCall);
    expect(await screen.findByText(/набор изменений проверен и готов/i)).toBeTruthy();
  });

  it('never asks for manual CHANGE_SET UUID values and rejects a capture from another workspace', async () => {
    const api = client();
    const waiting = snapshot('AWAITING_CLARIFICATION', j2Plan('NEEDS_CLARIFICATION'));
    vi.mocked(api.createChangeSetCapture)
      .mockResolvedValueOnce(changeSetCapture('SUCCEEDED', {
        workspaceId: '41800000-0000-4000-8000-000000000099',
      }))
      .mockResolvedValueOnce(changeSetCapture('SUCCEEDED'));
    vi.mocked(api.answerClarifications).mockResolvedValue(waiting);
    render(<QaAssistantPanel
      scope={scope}
      client={api}
      initialSnapshot={waiting}
      restoreOnMount={false}
    />);

    expect(screen.queryByLabelText(/Источник: Какой проверенный набор изменений/i)).toBeNull();
    expect(screen.queryByLabelText(/Квитанция: Какой проверенный набор изменений/i)).toBeNull();
    expect(screen.getByText(/подставятся автоматически/i)).toBeTruthy();

    fireEvent.click(screen.getByRole('button', { name: 'Зафиксировать набор изменений' }));
    expect(await screen.findByText(/для другой рабочей области/i)).toBeTruthy();
    fireEvent.change(screen.getByLabelText(/Ответ: Какой проверенный набор изменений/i), {
      target: { value: 'Использовать сравнение main и HEAD' },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Отправить уточнения' }));
    expect(screen.getByRole('alert').textContent).toContain('Сначала автоматически зафиксируйте');
    expect(api.answerClarifications).not.toHaveBeenCalled();

    fireEvent.click(screen.getByRole('button', { name: 'Зафиксировать набор изменений' }));
    await screen.findByText(/набор изменений проверен и готов/i);
    fireEvent.click(screen.getByRole('button', { name: 'Отправить уточнения' }));

    await waitFor(() => expect(api.answerClarifications).toHaveBeenCalledWith(
      scope.sessionId,
      expect.objectContaining({ additionalContextClaims: [changeSetClaim] }),
    ));
  });

  it('sends clarification only to the planning endpoint', async () => {
    const api = client();
    const waiting = snapshot('AWAITING_CLARIFICATION', plan('NEEDS_CLARIFICATION'));
    vi.mocked(api.answerClarifications)
      .mockRejectedValueOnce(new Error('Ответ сохранён, но связь прервана'))
      .mockResolvedValueOnce(waiting);
    render(<QaAssistantPanel scope={scope} client={api} initialSnapshot={waiting} restoreOnMount={false} />);

    await captureJ5SecurityContext(api);

    fireEvent.change(screen.getByLabelText(/Ответ: Какую проверенную версию OpenAPI/i), {
      target: { value: 'Использовать версию 2026.07' },
    });
    expect(screen.queryByLabelText(/Источник: Какую проверенную версию OpenAPI/i)).toBeNull();
    expect(screen.queryByLabelText(/Квитанция: Какую проверенную версию OpenAPI/i)).toBeNull();
    fireEvent.click(screen.getByRole('button', { name: 'Отправить уточнения' }));

    expect(await screen.findByText('Ответ сохранён, но связь прервана')).toBeTruthy();
    const firstRequest = vi.mocked(api.answerClarifications).mock.calls[0];
    expect(firstRequest).toEqual([
      scope.sessionId,
      {
        scope,
        planId: expect.any(String),
        currentPlanHash: hash,
        answers: [{
          questionId: 'missing:openapi_snapshot',
          answer: 'Использовать версию 2026.07',
        }],
        additionalContextClaims: j5Claims,
        idempotencyKey: expect.stringMatching(/^j8-answer-/),
        requestedAt: expect.any(String),
      },
    ]);
    fireEvent.click(screen.getByRole('button', { name: 'Отправить уточнения' }));
    await waitFor(() => expect(api.answerClarifications).toHaveBeenCalledTimes(2));
    expect(vi.mocked(api.answerClarifications).mock.calls[1]).toEqual(firstRequest);
    expect(api.startRun).not.toHaveBeenCalled();
  });

  it('repeats uncertain session and plan creation without changing their coordinates', async () => {
    const api = client();
    configureJ1RequirementContext(api);
    const created = snapshot('PLANNING');
    const planned = snapshot('AWAITING_CLARIFICATION', plan('NEEDS_CLARIFICATION', false));
    vi.mocked(api.createSession)
      .mockRejectedValueOnce(new Error('Связь прервана после создания сеанса'))
      .mockResolvedValueOnce(created);
    vi.mocked(api.showPlan)
      .mockRejectedValueOnce(new Error('Связь прервана после создания плана'))
      .mockResolvedValueOnce(planned);
    render(<QaAssistantPanel scope={scope} client={api} restoreOnMount={false} />);

    await captureJ1RequirementContext(api);

    fireEvent.change(screen.getByPlaceholderText('Что именно нужно проверить?'), {
      target: { value: 'Проверить требование 418' },
    });
    fireEvent.click(screen.getByRole('button', { name: /Показать план/i }));
    expect(await screen.findByText('Связь прервана после создания сеанса')).toBeTruthy();
    const firstCreate = vi.mocked(api.createSession).mock.calls[0];

    fireEvent.click(screen.getByRole('button', { name: /Показать план/i }));
    expect(await screen.findByText('Связь прервана после создания плана')).toBeTruthy();
    expect(vi.mocked(api.createSession).mock.calls[1]).toEqual(firstCreate);
    const firstPlan = vi.mocked(api.showPlan).mock.calls[0];

    fireEvent.click(screen.getByRole('button', { name: /Показать план/i }));
    await waitFor(() => expect(api.showPlan).toHaveBeenCalledTimes(2));
    expect(vi.mocked(api.showPlan).mock.calls[1]).toEqual(firstPlan);
  });

  it('starts a dangerous process only after a separate reviewer decision read from the server', async () => {
    const api = client();
    const ready = snapshot('READY_TO_RUN', plan('READY'));
    vi.mocked(api.showPlan).mockResolvedValue(ready);
    render(<QaAssistantPanel scope={scope} client={api} initialSnapshot={ready} restoreOnMount={false} />);

    await captureJ5SecurityContext(api);
    await refreshReadyPlanAfterContextCapture(api);

    fireEvent.click(screen.getByRole('button', { name: /Запустить настоящий процесс/i }));
    expect(api.startRun).not.toHaveBeenCalled();
    expect(screen.getByRole('alert').textContent).toMatch(/решение другого проверяющего/i);

    fireEvent.click(screen.getByRole('button', { name: /Запросить независимое подтверждение/i }));
    await waitFor(() => expect(api.requestApproval).toHaveBeenCalledWith(
      scope.sessionId,
      expect.objectContaining({ scope, planHash: hash }),
    ));
    const createdApprovalId = vi.mocked(api.requestApproval).mock.calls[0][1].approvalId;
    expect(await screen.findByText('Состояние: PENDING')).toBeTruthy();

    fireEvent.change(screen.getByLabelText('Причина решения'), {
      target: { value: 'Проверено в разрешённой песочнице' },
    });
    fireEvent.click(screen.getByRole('button', { name: /Подтвердить как независимый проверяющий/i }));
    await waitFor(() => expect(api.approveApproval).toHaveBeenCalledTimes(1));
    expect(await screen.findByText('Решил: reviewer-418')).toBeTruthy();
    expect((screen.getByLabelText('Подтверждение решения') as HTMLInputElement).value).toBe(receipt);

    fireEvent.click(screen.getByRole('button', { name: /Запустить настоящий процесс/i }));

    await waitFor(() => expect(api.startRun).toHaveBeenCalledWith(
      scope.sessionId,
      expect.objectContaining({
        executionConfirmed: true,
        dangerousApproval: expect.objectContaining({
          approvalId: createdApprovalId,
          serverReceiptRef: receipt,
        }),
      }),
    ));
  });

  it('restores a server-verified dangerous approval and the exact start request after reload', async () => {
    const ready = snapshot('READY_TO_RUN', plan('READY'));
    const firstApi = client();
    vi.mocked(firstApi.showPlan).mockResolvedValue(ready);
    vi.mocked(firstApi.startRun).mockRejectedValueOnce(new Error('Связь прервана после запуска'));
    const firstView = render(
      <QaAssistantPanel scope={scope} client={firstApi} initialSnapshot={ready} restoreOnMount={false} />,
    );

    await captureJ5SecurityContext(firstApi);
    await refreshReadyPlanAfterContextCapture(firstApi);
    fireEvent.click(screen.getByRole('button', { name: /Запросить независимое подтверждение/i }));
    await screen.findByText('Состояние: PENDING');
    fireEvent.change(screen.getByLabelText('Причина решения'), {
      target: { value: 'Проверено независимым участником' },
    });
    fireEvent.click(screen.getByRole('button', { name: /Подтвердить как независимый проверяющий/i }));
    await screen.findByText('Состояние: APPROVED');
    fireEvent.click(screen.getByRole('button', { name: /Запустить настоящий процесс/i }));
    expect(await screen.findByText('Связь прервана после запуска')).toBeTruthy();
    const firstRequest = vi.mocked(firstApi.startRun).mock.calls[0][1];
    const exactApprovalId = firstRequest.dangerousApproval!.approvalId;
    expect(window.sessionStorage.length).toBe(1);
    expect(peekPendingStartCommand(scope)?.request).toEqual(firstRequest);
    firstView.unmount();

    const secondApi = client();
    vi.mocked(secondApi.showPlan).mockResolvedValue(ready);
    vi.mocked(secondApi.findApproval).mockResolvedValue(approval('APPROVED', {
      approvalId: exactApprovalId,
    }));
    vi.mocked(secondApi.startRun).mockResolvedValue(j5RunningSnapshot);
    render(
      <QaAssistantPanel scope={scope} client={secondApi} initialSnapshot={ready} restoreOnMount={false} />,
    );

    await captureJ5SecurityContext(secondApi);
    await refreshReadyPlanAfterContextCapture(secondApi);
    await waitFor(() => expect(secondApi.findApproval).toHaveBeenCalledWith(scope, exactApprovalId));
    await waitFor(() => expect(
      (screen.getByLabelText('Номер запроса подтверждения') as HTMLInputElement).value,
    ).toBe(exactApprovalId));
    expect((screen.getByLabelText('Подтверждение решения') as HTMLInputElement).value).toBe(receipt);
    fireEvent.click(screen.getByRole('button', { name: /Запустить настоящий процесс/i }));

    await waitFor(() => expect(secondApi.startRun).toHaveBeenCalledTimes(1));
    expect(vi.mocked(secondApi.startRun).mock.calls[0][1]).toEqual(firstRequest);
  });

  it('keeps a rejection blocking and clears a receipt when the approval id or draft changes', async () => {
    const api = client();
    const ready = snapshot('READY_TO_RUN', plan('READY'));
    vi.mocked(api.showPlan).mockResolvedValue(ready);
    vi.mocked(api.findApproval).mockResolvedValue(approval('APPROVED'));
    render(<QaAssistantPanel scope={scope} client={api} initialSnapshot={ready} restoreOnMount={false} />);

    await captureJ5SecurityContext(api);
    await refreshReadyPlanAfterContextCapture(api);

    fireEvent.change(screen.getByLabelText('Номер запроса подтверждения'), {
      target: { value: approvalId },
    });
    fireEvent.click(screen.getByRole('button', { name: /Проверить решение/i }));
    await waitFor(() => expect(api.findApproval).toHaveBeenCalledWith(scope, approvalId));
    expect((screen.getByLabelText('Подтверждение решения') as HTMLInputElement).value).toBe(receipt);

    fireEvent.change(screen.getByLabelText('Номер запроса подтверждения'), {
      target: { value: '41800000-0000-4000-8000-000000000008' },
    });
    expect((screen.getByLabelText('Подтверждение решения') as HTMLInputElement).value).toBe('');
    expect(screen.queryByText('Состояние: APPROVED')).toBeNull();

    vi.mocked(api.findApproval).mockResolvedValue(approval('PENDING'));
    fireEvent.change(screen.getByLabelText('Номер запроса подтверждения'), {
      target: { value: approvalId },
    });
    fireEvent.click(screen.getByRole('button', { name: /Проверить решение/i }));
    await screen.findByText('Состояние: PENDING');
    fireEvent.change(screen.getByLabelText('Причина решения'), {
      target: { value: 'Риск неприемлем' },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Отклонить' }));
    await waitFor(() => expect(api.rejectApproval).toHaveBeenCalledTimes(1));
    expect(await screen.findByText('Состояние: REJECTED')).toBeTruthy();
    expect((screen.getByLabelText('Подтверждение решения') as HTMLInputElement).value).toBe('');

    fireEvent.change(screen.getByPlaceholderText('Что именно нужно проверить?'), {
      target: { value: 'Другая цель проверки' },
    });
    expect(screen.getByText(/получите новый план/i)).toBeTruthy();
    expect(screen.queryByRole('button', { name: /Запустить настоящий процесс/i })).toBeNull();
    expect(api.startRun).not.toHaveBeenCalled();
  });

  it('repeats uncertain approval request and decision with exactly the same coordinates', async () => {
    const api = client();
    vi.mocked(api.requestApproval)
      .mockRejectedValueOnce(new Error('Связь прервана после отправки запроса'))
      .mockImplementationOnce((_sessionId, request) => (
        Promise.resolve(approval('PENDING', { approvalId: request.approvalId }))
      ));
    vi.mocked(api.approveApproval)
      .mockRejectedValueOnce(new Error('Связь прервана после решения'))
      .mockImplementationOnce((_sessionId, exactApprovalId) => (
        Promise.resolve(approval('APPROVED', { approvalId: exactApprovalId }))
      ));
    const ready = snapshot('READY_TO_RUN', plan('READY'));
    vi.mocked(api.showPlan).mockResolvedValue(ready);
    render(<QaAssistantPanel scope={scope} client={api} initialSnapshot={ready} restoreOnMount={false} />);

    await captureJ5SecurityContext(api);
    await refreshReadyPlanAfterContextCapture(api);

    fireEvent.click(screen.getByRole('button', { name: /Запросить независимое подтверждение/i }));
    expect(await screen.findByText(/Связь прервана после отправки запроса/i)).toBeTruthy();
    const firstApprovalRequest = vi.mocked(api.requestApproval).mock.calls[0];
    fireEvent.click(screen.getByRole('button', { name: /Запросить независимое подтверждение/i }));
    await screen.findByText('Состояние: PENDING');
    const secondApprovalRequest = vi.mocked(api.requestApproval).mock.calls[1];
    expect(secondApprovalRequest).toEqual(firstApprovalRequest);

    fireEvent.change(screen.getByLabelText('Причина решения'), {
      target: { value: 'Проверено другим участником' },
    });
    fireEvent.click(screen.getByRole('button', { name: /Подтвердить как независимый проверяющий/i }));
    expect(await screen.findByText(/Связь прервана после решения/i)).toBeTruthy();
    const firstDecision = vi.mocked(api.approveApproval).mock.calls[0];
    fireEvent.click(screen.getByRole('button', { name: /Подтвердить как независимый проверяющий/i }));
    await screen.findByText('Состояние: APPROVED');
    const secondDecision = vi.mocked(api.approveApproval).mock.calls[1];
    expect(secondDecision).toEqual(firstDecision);
  });

  it('rejects an approval returned by the same reviewer or already expired', async () => {
    const api = client();
    const ready = snapshot('READY_TO_RUN', plan('READY'));
    vi.mocked(api.showPlan).mockResolvedValue(ready);
    vi.mocked(api.findApproval)
      .mockResolvedValueOnce(approval('APPROVED', {
        requestedBy: 'reviewer-418',
        decidedBy: 'reviewer-418',
      }))
      .mockResolvedValueOnce(approval('APPROVED', {
        databaseNow: '2026-07-11T12:31:00Z',
      }));
    render(<QaAssistantPanel scope={scope} client={api} initialSnapshot={ready} restoreOnMount={false} />);

    await captureJ5SecurityContext(api);
    await refreshReadyPlanAfterContextCapture(api);

    fireEvent.change(screen.getByLabelText('Номер запроса подтверждения'), {
      target: { value: approvalId },
    });
    fireEvent.click(screen.getByRole('button', { name: /Проверить решение/i }));
    expect(await screen.findByText(/не является независимым/i)).toBeTruthy();
    expect((screen.getByLabelText('Подтверждение решения') as HTMLInputElement).value).toBe('');

    fireEvent.click(screen.getByRole('button', { name: /Проверить решение/i }));
    expect(await screen.findByText(/просрочено/i)).toBeTruthy();
    expect(api.startRun).not.toHaveBeenCalled();
  });

  it('clears the old approval when reconnecting to a newer plan', async () => {
    const api = client();
    const ready = snapshot('READY_TO_RUN', plan('READY'));
    vi.mocked(api.showPlan).mockResolvedValue(ready);
    vi.mocked(api.findApproval).mockResolvedValue(approval('APPROVED'));
    const newerPlan = {
      ...plan('READY'),
      objective: 'Новая цель после переподключения',
      planHash: 'c'.repeat(64),
    };
    vi.mocked(api.reconnect).mockResolvedValue(snapshot('READY_TO_RUN', newerPlan));
    render(<QaAssistantPanel scope={scope} client={api} initialSnapshot={ready} restoreOnMount={false} />);

    await captureJ5SecurityContext(api);
    await refreshReadyPlanAfterContextCapture(api);

    fireEvent.change(screen.getByLabelText('Номер запроса подтверждения'), {
      target: { value: approvalId },
    });
    fireEvent.click(screen.getByRole('button', { name: /Проверить решение/i }));
    await screen.findByText('Состояние: APPROVED');
    fireEvent.click(screen.getByRole('button', { name: /Восстановить после переподключения/i }));

    await waitFor(() => expect(
      (screen.getByPlaceholderText('Что именно нужно проверить?') as HTMLTextAreaElement).value,
    ).toBe('Новая цель после переподключения'));
    expect((screen.getByLabelText('Номер запроса подтверждения') as HTMLInputElement).value).toBe('');
    expect((screen.getByLabelText('Подтверждение решения') as HTMLInputElement).value).toBe('');
  });

  it('restores durable progress and updates it from the official run', async () => {
    const api = client();
    vi.mocked(api.reconnect).mockResolvedValue(runningSnapshot);
    vi.mocked(api.synchronizeRun)
      .mockRejectedValueOnce(new Error('Связь прервана после обновления'))
      .mockResolvedValueOnce(finishedSnapshot);
    render(<QaAssistantPanel scope={scope} client={api} />);

    expect(await screen.findByText('Проверяем требования')).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: /Обновить настоящий ход/i }));
    expect(await screen.findByText('Связь прервана после обновления')).toBeTruthy();
    const firstRequest = vi.mocked(api.synchronizeRun).mock.calls[0];
    fireEvent.click(screen.getByRole('button', { name: /Обновить настоящий ход/i }));

    await waitFor(() => expect(api.synchronizeRun).toHaveBeenCalledTimes(2));
    expect(vi.mocked(api.synchronizeRun).mock.calls[1]).toEqual(firstRequest);
    expect(await screen.findByText('Итог: PASSED')).toBeTruthy();
    expect(screen.getByText('Требования проверены')).toBeTruthy();
  });

  it('shows the exact J1 publication pause and sends a reviewer decision only to that pause', async () => {
    const api = client();
    vi.mocked(api.findJ1PublishPause).mockResolvedValue(j1Pause('PENDING'));
    vi.mocked(api.approveJ1PublishApproval).mockImplementation((
      _scope, pauseId, approvalId, _reason, _idempotencyKey,
    ) => Promise.resolve(j1Pause('APPROVED', { pauseId, approvalId })),
    );
    render(<QaAssistantPanel scope={scope} client={api} initialSnapshot={runningSnapshot} restoreOnMount={false} />);

    expect(await screen.findByText('Подтверждение публикации тест-кейсов')).toBeTruthy();
    await waitFor(() => expect(api.findJ1PublishPause).toHaveBeenCalledWith(
      scope, runningSnapshot.activeRun!.runId,
    ));
    fireEvent.change(screen.getByLabelText('Причина решения по публикации'), {
      target: { value: 'Проверено независимо перед публикацией' },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Подтвердить публикацию тестов' }));

    await waitFor(() => expect(api.approveJ1PublishApproval).toHaveBeenCalledWith(
      scope,
      '41800000-0000-4000-8000-000000000014',
      '41800000-0000-4000-8000-000000000016',
      'Проверено независимо перед публикацией',
      expect.stringMatching(/^j1-publish-approve-/),
    ));
    expect(await screen.findByText('Состояние: APPROVED')).toBeTruthy();
    expect(screen.getByText(/Сервер возобновил точную задачу публикации/i)).toBeTruthy();
  });

  it('retries J1 pause discovery when review has not registered the pause yet', async () => {
    vi.useFakeTimers();
    const api = client();
    vi.mocked(api.findJ1PublishPause)
      .mockRejectedValueOnce(new Error('J1_PUBLISH_PAUSE_NOT_READY_FOR_ASSISTANT_RUN'))
      .mockResolvedValueOnce(j1Pause('PENDING'));
    render(<QaAssistantPanel scope={scope} client={api} initialSnapshot={runningSnapshot} restoreOnMount={false} />);

    await act(async () => {
      await Promise.resolve();
      await Promise.resolve();
    });
    expect(api.findJ1PublishPause).toHaveBeenCalledTimes(1);

    await act(async () => {
      await vi.advanceTimersByTimeAsync(1_000);
    });

    expect(api.findJ1PublishPause).toHaveBeenCalledTimes(2);
    expect(api.findJ1PublishPause).toHaveBeenLastCalledWith(
      scope, runningSnapshot.activeRun!.runId,
    );
  });

  it('refreshes a pending J1 pause until an approved decision appears', async () => {
    vi.useFakeTimers();
    const api = client();
    vi.mocked(api.findJ1PublishPause)
      .mockResolvedValueOnce(j1Pause('PENDING'))
      .mockResolvedValueOnce(j1Pause('APPROVED'));
    render(<QaAssistantPanel scope={scope} client={api} initialSnapshot={runningSnapshot} restoreOnMount={false} />);

    await act(async () => {
      await Promise.resolve();
      await Promise.resolve();
      await vi.advanceTimersByTimeAsync(2_000);
    });

    expect(api.findJ1PublishPause).toHaveBeenCalledTimes(2);
    expect(screen.getByText(/APPROVED/)).toBeTruthy();
  });

  it('never replaces a terminal J1 decision with a stale pending response', async () => {
    vi.useFakeTimers();
    const api = client();
    let resolveStale!: (value: J1PublishPauseView) => void;
    const staleResponse = new Promise<J1PublishPauseView>((resolve) => {
      resolveStale = resolve;
    });
    vi.mocked(api.findJ1PublishPause)
      .mockResolvedValueOnce(j1Pause('PENDING'))
      .mockReturnValueOnce(staleResponse);
    vi.mocked(api.approveJ1PublishApproval).mockResolvedValue(j1Pause('APPROVED'));
    render(<QaAssistantPanel scope={scope} client={api} initialSnapshot={runningSnapshot} restoreOnMount={false} />);

    await act(async () => {
      await Promise.resolve();
      await Promise.resolve();
      await vi.advanceTimersByTimeAsync(2_000);
    });
    expect(api.findJ1PublishPause).toHaveBeenCalledTimes(2);

    fireEvent.change(screen.getByLabelText('Причина решения по публикации'), {
      target: { value: 'Проверено независимым специалистом' },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Подтвердить публикацию тестов' }));
    await act(async () => {
      await Promise.resolve();
      await Promise.resolve();
    });
    expect(screen.getByText(/APPROVED/)).toBeTruthy();

    await act(async () => {
      resolveStale(j1Pause('PENDING'));
      await Promise.resolve();
      await Promise.resolve();
    });

    expect(screen.getByText(/APPROVED/)).toBeTruthy();
  });

  it('cancels J1 pause polling when the panel is unmounted', async () => {
    vi.useFakeTimers();
    const api = client();
    vi.mocked(api.findJ1PublishPause)
      .mockRejectedValue(new Error('J1_PUBLISH_PAUSE_NOT_READY_FOR_ASSISTANT_RUN'));
    const view = render(
      <QaAssistantPanel scope={scope} client={api} initialSnapshot={runningSnapshot} restoreOnMount={false} />,
    );
    await act(async () => {
      await Promise.resolve();
      await Promise.resolve();
    });
    expect(api.findJ1PublishPause).toHaveBeenCalledTimes(1);

    view.unmount();
    await act(async () => {
      await vi.advanceTimersByTimeAsync(2_000);
    });

    expect(api.findJ1PublishPause).toHaveBeenCalledTimes(1);
  });

  it('shows a pending J2 confirmation with the exact selected tests and no CI launch button', async () => {
    const api = client();
    vi.mocked(api.findJ2CiPause).mockResolvedValue(j2Pause('PENDING'));

    render(<QaAssistantPanel scope={scope} client={api} initialSnapshot={j2RunningSnapshot} restoreOnMount={false} />);

    expect(await screen.findByText('Подтверждение запуска регрессионных тестов')).toBeTruthy();
    expect(screen.getByText('com.example.OrderTest')).toBeTruthy();
    expect(screen.getByText('com.example.PaymentTest')).toBeTruthy();
    expect(screen.getByText(/Автоматический запуск проверок ещё не разрешён/i)).toBeTruthy();
    expect(screen.queryByRole('button', { name: 'Запустить CI' })).toBeNull();
    expect(api.findJ2CiPause).toHaveBeenCalledWith(scope, j2RunningSnapshot.activeRun!.runId);
  });

  it('retries J2 pause discovery when the durable pause appears after the run starts', async () => {
    vi.useFakeTimers();
    const api = client();
    vi.mocked(api.findJ2CiPause)
      .mockRejectedValueOnce(new Error('J2_CI_APPROVAL_PAUSE_NOT_READY_FOR_ASSISTANT_RUN'))
      .mockResolvedValueOnce(j2Pause('PENDING'));

    render(<QaAssistantPanel scope={scope} client={api} initialSnapshot={j2RunningSnapshot} restoreOnMount={false} />);
    await act(async () => {
      await Promise.resolve();
      await Promise.resolve();
    });
    expect(api.findJ2CiPause).toHaveBeenCalledTimes(1);

    await act(async () => {
      await vi.advanceTimersByTimeAsync(1_000);
    });

    expect(api.findJ2CiPause).toHaveBeenCalledTimes(2);
    expect(screen.getByText('Подтверждение запуска регрессионных тестов')).toBeTruthy();
    expect(screen.getByText('com.example.OrderTest')).toBeTruthy();
  });

  it('approves only the exact pending J2 pause and shows that the server resumed it', async () => {
    const api = client();
    vi.mocked(api.findJ2CiPause).mockResolvedValue(j2Pause('PENDING'));
    vi.mocked(api.approveJ2CiApproval).mockImplementation((
      _scope, pauseId, approvalId, _reason, _idempotencyKey,
    ) => Promise.resolve(j2Pause('APPROVED', { pauseId, approvalId })),
    );
    render(<QaAssistantPanel scope={scope} client={api} initialSnapshot={j2RunningSnapshot} restoreOnMount={false} />);

    await screen.findByText('Подтверждение запуска регрессионных тестов');
    fireEvent.change(screen.getByLabelText('Причина решения по запуску проверок'), {
      target: { value: 'Набор и область проверены независимо' },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Подтвердить запуск выбранных тестов' }));

    await waitFor(() => expect(api.approveJ2CiApproval).toHaveBeenCalledWith(
      scope,
      '41800000-0000-4000-8000-000000000020',
      '41800000-0000-4000-8000-000000000028',
      'Набор и область проверены независимо',
      expect.stringMatching(/^j2-ci-approve-/),
    ));
    expect(await screen.findByText('Состояние: APPROVED')).toBeTruthy();
    expect(screen.getByText(/Сервер разрешил и возобновил точный запуск проверок/i)).toBeTruthy();
  });

  it('keeps a rejected J2 decision visible', async () => {
    const api = client();
    vi.mocked(api.findJ2CiPause).mockResolvedValue(j2Pause('PENDING'));
    vi.mocked(api.rejectJ2CiApproval).mockResolvedValue(j2Pause('REJECTED'));
    render(<QaAssistantPanel scope={scope} client={api} initialSnapshot={j2RunningSnapshot} restoreOnMount={false} />);

    await screen.findByText('Подтверждение запуска регрессионных тестов');
    fireEvent.change(screen.getByLabelText('Причина решения по запуску проверок'), {
      target: { value: 'Набор тестов требует исправления' },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Отклонить запуск выбранных тестов' }));

    expect(await screen.findByText('Состояние: REJECTED')).toBeTruthy();
    expect(screen.getByText(/Решение сохранено и не скрыто/i)).toBeTruthy();
    expect(screen.queryByRole('button', { name: 'Подтвердить запуск выбранных тестов' })).toBeNull();
  });

  it('keeps an expired J2 confirmation visible and renews that exact pause', async () => {
    const api = client();
    vi.mocked(api.findJ2CiPause).mockResolvedValue(j2Pause('EXPIRED', {
      databaseNow: '2026-07-11T12:32:00Z',
    }));
    vi.mocked(api.renewJ2CiApproval).mockImplementation((
      _scope, pauseId, _idempotencyKey,
    ) => Promise.resolve(j2Pause('PENDING', { pauseId })),
    );
    render(<QaAssistantPanel scope={scope} client={api} initialSnapshot={j2RunningSnapshot} restoreOnMount={false} />);

    expect(await screen.findByText('Состояние: EXPIRED')).toBeTruthy();
    expect(screen.getByText(/Срок действия истёк по времени базы данных/i)).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: 'Создать новый запрос подтверждения запуска' }));

    await waitFor(() => expect(api.renewJ2CiApproval).toHaveBeenCalledWith(
      scope,
      '41800000-0000-4000-8000-000000000020',
      expect.stringMatching(/^j2-ci-renew-/),
    ));
    expect(await screen.findByText('Состояние: PENDING')).toBeTruthy();
  });

  it('shows a J2 access failure instead of treating the confirmation as absent', async () => {
    const api = client();
    vi.mocked(api.findJ2CiPause).mockRejectedValue(
      new Error('Помощник тестировщика: Недостаточно полномочий для этой рабочей области'),
    );
    render(<QaAssistantPanel scope={scope} client={api} initialSnapshot={j2RunningSnapshot} restoreOnMount={false} />);

    expect((await screen.findByRole('alert')).textContent).toContain('Недостаточно полномочий');
    expect(screen.queryByText('Подтверждение запуска регрессионных тестов')).toBeNull();
  });

  it('repeats an uncertain J2 decision with the same confirmation coordinates', async () => {
    const api = client();
    vi.mocked(api.findJ2CiPause).mockResolvedValue(j2Pause('PENDING'));
    vi.mocked(api.approveJ2CiApproval)
      .mockRejectedValueOnce(new Error('Связь прервана после сохранения решения'))
      .mockResolvedValueOnce(j2Pause('APPROVED'));
    render(<QaAssistantPanel scope={scope} client={api} initialSnapshot={j2RunningSnapshot} restoreOnMount={false} />);

    await screen.findByText('Подтверждение запуска регрессионных тестов');
    fireEvent.change(screen.getByLabelText('Причина решения по запуску проверок'), {
      target: { value: 'Проверено для безопасного повтора' },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Подтвердить запуск выбранных тестов' }));
    expect(await screen.findByText('Связь прервана после сохранения решения')).toBeTruthy();
    const firstCall = vi.mocked(api.approveJ2CiApproval).mock.calls[0];

    fireEvent.click(screen.getByRole('button', { name: 'Подтвердить запуск выбранных тестов' }));
    await waitFor(() => expect(api.approveJ2CiApproval).toHaveBeenCalledTimes(2));
    expect(vi.mocked(api.approveJ2CiApproval).mock.calls[1]).toEqual(firstCall);
    expect(await screen.findByText('Состояние: APPROVED')).toBeTruthy();
  });

  it('retries an uncertain start with the same idempotency coordinates', async () => {
    const api = client();
    configureJ1RequirementContext(api);
    vi.mocked(api.startRun)
      .mockRejectedValueOnce(new Error('Соединение прервано'))
      .mockResolvedValueOnce(runningSnapshot);
    const ready = snapshot('READY_TO_RUN', plan('READY', false));
    vi.mocked(api.showPlan).mockResolvedValue(ready);
    render(<QaAssistantPanel scope={scope} client={api} initialSnapshot={ready} restoreOnMount={false} />);

    await captureJ1RequirementContext(api);
    await refreshReadyPlanAfterContextCapture(api);

    fireEvent.click(screen.getByRole('button', { name: /Запустить настоящий процесс/i }));
    expect(await screen.findByText('Соединение прервано')).toBeTruthy();
    const firstRequest = vi.mocked(api.startRun).mock.calls[0][1];

    fireEvent.click(screen.getByRole('button', { name: /Запустить настоящий процесс/i }));
    await waitFor(() => expect(api.startRun).toHaveBeenCalledTimes(2));
    const secondRequest = vi.mocked(api.startRun).mock.calls[1][1];

    expect(secondRequest).toEqual(firstRequest);
  });

  it('restores exact start coordinates after the page component is reloaded', async () => {
    const readyPlan = j2Plan('READY');
    const ready = snapshot('READY_TO_RUN', readyPlan);
    const firstApi = client();
    vi.mocked(firstApi.startRun).mockRejectedValueOnce(new Error('Соединение прервано'));
    const firstView = render(
      <QaAssistantPanel scope={scope} client={firstApi} initialSnapshot={ready} restoreOnMount={false} />,
    );

    fireEvent.click(screen.getByRole('button', { name: /Запустить настоящий процесс/i }));
    expect(await screen.findByText('Соединение прервано')).toBeTruthy();
    const firstRequest = vi.mocked(firstApi.startRun).mock.calls[0][1];
    firstView.unmount();

    const secondApi = client();
    vi.mocked(secondApi.startRun).mockResolvedValue(j2RunningSnapshot);
    render(<QaAssistantPanel scope={scope} client={secondApi} initialSnapshot={ready} restoreOnMount={false} />);
    fireEvent.click(screen.getByRole('button', { name: /Запустить настоящий процесс/i }));

    await waitFor(() => expect(secondApi.startRun).toHaveBeenCalledTimes(1));
    expect(vi.mocked(secondApi.startRun).mock.calls[0][1]).toEqual(firstRequest);
  });
});
