import type {
  AnswerClarificationsRequest,
  ApprovalDecisionRequest,
  ApprovalRequestRequest,
  ApprovalView,
  AssistantSessionSnapshot,
  ChangeSetCaptureView,
  CreateSessionRequest,
  CreateChangeSetCaptureRequest,
  CreateJ1RequirementContextRequest,
  CreateJ3RunContextCaptureRequest,
  CreateJ4ExplorationContextRequest,
  CreateJ6TestDataContextRequest,
  CreateJ7ReleaseContextRequest,
  J3OfficialRunOption,
  J1ApprovedRequirementOption,
  J1RequirementContextCaptureView,
  J3CandidateRun,
  J3JourneyPauseView,
  J3RunContextCaptureView,
  J4ExplorationContextCaptureView,
  J4ExplorationPolicyView,
  J5DangerousApprovalDecisionRequest,
  J5DangerousApprovalView,
  J5SecurityContextCapture,
  J5SecurityContextRequest,
  J5SecurityProfile,
  J5SecurityStoredSource,
  J6TestDataContextCaptureView,
  J6TestDataPolicyView,
  J7ReleaseContextCaptureView,
  J7ReviewView,
  J7SourceRunOption,
  J4FindingDecisionRequest,
  J4FindingMaterialContentView,
  J4FindingReviewPauseView,
  QaAssistantClient,
  QaAssistantScope,
  QaAssistantWorkspaceOption,
  J1PublishPauseView,
  J2CiPauseView,
  ShowPlanRequest,
  StartRunRequest,
  SynchronizeRunRequest,
} from './types';
import { buildIdentityHeaders } from '../../api';

const ROOT = '/api/v1/orchestrator/qa-assistant';
const J1_REQUIREMENT_CONTEXTS_ROOT = '/api/v1/orchestrator/j1/requirement-contexts';
const J1_PAUSES_ROOT = '/api/v1/orchestrator/j1/publish-pauses';
const J2_CI_PAUSES_ROOT = '/api/v1/orchestrator/j2/ci-pauses';
const J3_RUN_CONTEXTS_ROOT = '/api/v1/orchestrator/j3/run-contexts';
const J3_PAUSES_ROOT = '/api/v1/orchestrator/j3/pauses';
const J4_EXPLORATION_CONTEXTS_ROOT = '/api/v1/orchestrator/j4/exploration-contexts';
const J4_FINDING_REVIEWS_ROOT = '/api/v1/orchestrator/j4/finding-reviews';
const J5_SECURITY_CONTEXTS_ROOT = '/api/v1/orchestrator/j5/security-contexts';
const J5_DANGEROUS_APPROVALS_ROOT = '/api/v1/orchestrator/j5/dangerous-approvals';
const J6_TEST_DATA_CONTEXTS_ROOT = '/api/v1/orchestrator/j6/test-data-contexts';
const J7_RELEASE_CONTEXTS_ROOT = '/api/v1/orchestrator/j7/release-contexts';
const J7_REVIEW_PAUSES_ROOT = '/api/v1/orchestrator/j7/review-pauses';

const segment = (value: string) => encodeURIComponent(value);

const scopeQuery = (scope: QaAssistantScope) => new URLSearchParams({
  tenantId: scope.tenantId,
  projectId: scope.projectId,
  workspaceId: scope.workspaceId,
});

const pauseScopePayload = (scope: QaAssistantScope) => ({
  workspaceId: scope.workspaceId,
  tenantId: scope.tenantId,
  projectId: scope.projectId,
  sessionId: scope.sessionId,
});

interface ServerErrorDetails {
  detail: string;
  code?: string;
}

export class QaAssistantHttpError extends Error {
  constructor(
    public readonly status: number,
    public readonly detail: string,
    public readonly code?: string,
  ) {
    super(`Помощник тестировщика: ${detail}`);
    this.name = 'QaAssistantHttpError';
  }
}

const serverErrorDetails = async (response: Response): Promise<ServerErrorDetails> => {
  try {
    const body = await response.json() as Record<string, unknown>;
    const detail = [body.detail, body.message, body.error]
      .find((value): value is string => typeof value === 'string' && Boolean(value.trim()));
    const properties = body.properties && typeof body.properties === 'object'
      ? body.properties as Record<string, unknown>
      : undefined;
    const rawCode = typeof body.code === 'string' ? body.code : properties?.code;
    const code = typeof rawCode === 'string' && rawCode.trim() ? rawCode.trim() : undefined;
    if (detail) return { detail, code };
  } catch {
    // Не каждый серверный ответ содержит JSON. Ниже останется понятный общий текст.
  }
  return { detail: `сервер вернул ${response.status}` };
};

export const createQaAssistantClient = (
  request: typeof fetch = fetch,
): QaAssistantClient => {
  const json = async <T>(url: string, init?: RequestInit): Promise<T> => {
    const headers = new Headers(init?.headers);
    if (!headers.has('Content-Type')) headers.set('Content-Type', 'application/json');
    Object.entries(buildIdentityHeaders(url.replace('/api/v1', '')))
      .forEach(([name, value]) => headers.set(name, value));
    const response = await request(url, {
      ...init,
      credentials: init?.credentials || 'same-origin',
      headers,
    });
    if (!response.ok) {
      const problem = await serverErrorDetails(response);
      throw new QaAssistantHttpError(response.status, problem.detail, problem.code);
    }
    return response.json() as Promise<T>;
  };

  const post = <T>(url: string, body: unknown) => json<T>(url, {
    method: 'POST',
    body: JSON.stringify(body),
  });

  return {
    listWorkspaceScopes: () => json<QaAssistantWorkspaceOption[]>(`${ROOT}/workspace-scopes`),
    resolveWorkspaceScope: (workspaceId: string) => (
      json<QaAssistantScope>(`${ROOT}/workspace-scopes/${segment(workspaceId)}`)
    ),
    createChangeSetCapture: (
      scope: QaAssistantScope,
      body: CreateChangeSetCaptureRequest,
    ) => post<ChangeSetCaptureView>(
      `${ROOT}/workspace-scopes/${segment(scope.workspaceId)}/change-set-captures`,
      body,
    ),
    findChangeSetCapture: (scope: QaAssistantScope, captureId: string) => (
      json<ChangeSetCaptureView>(
        `${ROOT}/workspace-scopes/${segment(scope.workspaceId)}/change-set-captures/${segment(captureId)}`,
      )
    ),
    listJ1ApprovedRequirements: (scope: QaAssistantScope) => (
      json<J1ApprovedRequirementOption[]>(
        `${J1_REQUIREMENT_CONTEXTS_ROOT}/workspace-scopes/${segment(scope.workspaceId)}/approved-requirements`,
      )
    ),
    createJ1RequirementContextCapture: (
      scope: QaAssistantScope,
      body: CreateJ1RequirementContextRequest,
    ) => post<J1RequirementContextCaptureView>(
      `${J1_REQUIREMENT_CONTEXTS_ROOT}/workspace-scopes/${segment(scope.workspaceId)}/captures`,
      body,
    ),
    findJ1RequirementContextCapture: (scope: QaAssistantScope, captureId: string) => (
      json<J1RequirementContextCaptureView>(
        `${J1_REQUIREMENT_CONTEXTS_ROOT}/workspace-scopes/${segment(scope.workspaceId)}/captures/${segment(captureId)}`,
      )
    ),
    listJ3OfficialRuns: (scope: QaAssistantScope) => (
      json<J3OfficialRunOption[]>(
        `${J3_RUN_CONTEXTS_ROOT}/workspace-scopes/${segment(scope.workspaceId)}/official-runs`,
      )
    ),
    createJ3RunContextCapture: (
      scope: QaAssistantScope,
      body: CreateJ3RunContextCaptureRequest,
    ) => post<J3RunContextCaptureView>(
      `${J3_RUN_CONTEXTS_ROOT}/workspace-scopes/${segment(scope.workspaceId)}/captures`,
      body,
    ),
    findJ3RunContextCapture: (scope: QaAssistantScope, captureId: string) => (
      json<J3RunContextCaptureView>(
        `${J3_RUN_CONTEXTS_ROOT}/workspace-scopes/${segment(scope.workspaceId)}/captures/${segment(captureId)}`,
      )
    ),
    findJ3JourneyPause: (scope: QaAssistantScope, assistantRunId: string) => (
      json<J3JourneyPauseView>(
        `${J3_PAUSES_ROOT}/by-assistant-runs/${segment(assistantRunId)}?${scopeQuery(scope).toString()}&sessionId=${segment(scope.sessionId)}`,
      )
    ),
    listJ3CandidateRuns: (scope: QaAssistantScope, pauseId: string) => (
      json<J3CandidateRun[]>(
        `${J3_PAUSES_ROOT}/${segment(pauseId)}/candidate-runs?${scopeQuery(scope).toString()}&sessionId=${segment(scope.sessionId)}`,
      )
    ),
    approveJ3JourneyPause: (
      scope: QaAssistantScope,
      pauseId: string,
      approvalId: string,
      selectedRunRef: string,
      reason: string,
      idempotencyKey: string,
    ) => post<J3JourneyPauseView>(
      `${J3_PAUSES_ROOT}/${segment(pauseId)}/approvals/${segment(approvalId)}/approve`,
      {
        ...pauseScopePayload(scope), selectedRunRef, reason, idempotencyKey,
      },
    ),
    rejectJ3JourneyPause: (
      scope: QaAssistantScope,
      pauseId: string,
      approvalId: string,
      reason: string,
      idempotencyKey: string,
    ) => post<J3JourneyPauseView>(
      `${J3_PAUSES_ROOT}/${segment(pauseId)}/approvals/${segment(approvalId)}/reject`,
      {
        ...pauseScopePayload(scope), selectedRunRef: '', reason, idempotencyKey,
      },
    ),
    findJ4ExplorationPolicy: (scope: QaAssistantScope) => (
      json<J4ExplorationPolicyView>(
        `${J4_EXPLORATION_CONTEXTS_ROOT}/workspace-scopes/${segment(scope.workspaceId)}/policy`,
      )
    ),
    createJ4ExplorationContextCapture: (
      scope: QaAssistantScope,
      body: CreateJ4ExplorationContextRequest,
    ) => post<J4ExplorationContextCaptureView>(
      `${J4_EXPLORATION_CONTEXTS_ROOT}/workspace-scopes/${segment(scope.workspaceId)}/captures`,
      body,
    ),
    findJ4ExplorationContextCapture: (scope: QaAssistantScope, captureId: string) => (
      json<J4ExplorationContextCaptureView>(
        `${J4_EXPLORATION_CONTEXTS_ROOT}/workspace-scopes/${segment(scope.workspaceId)}/captures/${segment(captureId)}`,
      )
    ),
    findJ5SecurityProfiles: (scope: QaAssistantScope) => (
      json<J5SecurityProfile[]>(
        `${J5_SECURITY_CONTEXTS_ROOT}/workspace-scopes/${segment(scope.workspaceId)}/profiles`,
      )
    ),
    findJ5SecuritySources: (scope: QaAssistantScope) => (
      json<J5SecurityStoredSource[]>(
        `${J5_SECURITY_CONTEXTS_ROOT}/workspace-scopes/${segment(scope.workspaceId)}/sources`,
      )
    ),
    createJ5SecurityContext: (
      scope: QaAssistantScope,
      body: J5SecurityContextRequest,
    ) => post<J5SecurityContextCapture>(
      `${J5_SECURITY_CONTEXTS_ROOT}/workspace-scopes/${segment(scope.workspaceId)}/captures`,
      body,
    ),
    findJ5SecurityContext: (scope: QaAssistantScope, captureId: string) => (
      json<J5SecurityContextCapture>(
        `${J5_SECURITY_CONTEXTS_ROOT}/workspace-scopes/${segment(scope.workspaceId)}/captures/${segment(captureId)}`,
      )
    ),
    findJ5DangerousApprovalByAssistantRun: (
      scope: QaAssistantScope,
      assistantRunId: string,
    ) => {
      const query = new URLSearchParams({
        workspaceId: scope.workspaceId,
        tenantId: scope.tenantId,
        projectId: scope.projectId,
        sessionId: scope.sessionId,
      });
      return json<J5DangerousApprovalView>(
        `${J5_DANGEROUS_APPROVALS_ROOT}/by-assistant-runs/${segment(assistantRunId)}?${query.toString()}`,
      );
    },
    approveJ5DangerousApproval: (
      pauseId: string,
      approvalId: string,
      body: J5DangerousApprovalDecisionRequest,
    ) => post<J5DangerousApprovalView>(
      `${J5_DANGEROUS_APPROVALS_ROOT}/${segment(pauseId)}/approvals/${segment(approvalId)}/approve`,
      body,
    ),
    rejectJ5DangerousApproval: (
      pauseId: string,
      approvalId: string,
      body: J5DangerousApprovalDecisionRequest,
    ) => post<J5DangerousApprovalView>(
      `${J5_DANGEROUS_APPROVALS_ROOT}/${segment(pauseId)}/approvals/${segment(approvalId)}/reject`,
      body,
    ),
    findJ6TestDataPolicy: (scope: QaAssistantScope) => (
      json<J6TestDataPolicyView>(
        `${J6_TEST_DATA_CONTEXTS_ROOT}/workspace-scopes/${segment(scope.workspaceId)}/policy`,
      )
    ),
    createJ6TestDataContextCapture: (
      scope: QaAssistantScope,
      body: CreateJ6TestDataContextRequest,
    ) => post<J6TestDataContextCaptureView>(
      `${J6_TEST_DATA_CONTEXTS_ROOT}/workspace-scopes/${segment(scope.workspaceId)}/captures`,
      body,
    ),
    findJ6TestDataContextCapture: (scope: QaAssistantScope, captureId: string) => (
      json<J6TestDataContextCaptureView>(
        `${J6_TEST_DATA_CONTEXTS_ROOT}/workspace-scopes/${segment(scope.workspaceId)}/captures/${segment(captureId)}`,
      )
    ),
    listJ7EligibleRuns: (scope: QaAssistantScope) => (
      json<J7SourceRunOption[]>(
        `${J7_RELEASE_CONTEXTS_ROOT}/workspace-scopes/${segment(scope.workspaceId)}/eligible-runs`,
      )
    ),
    createJ7ReleaseContextCapture: (
      scope: QaAssistantScope,
      body: CreateJ7ReleaseContextRequest,
    ) => post<J7ReleaseContextCaptureView>(
      `${J7_RELEASE_CONTEXTS_ROOT}/workspace-scopes/${segment(scope.workspaceId)}/captures`,
      body,
    ),
    findJ7ReleaseContextCapture: (
      scope: QaAssistantScope,
      captureId: string,
    ) => json<J7ReleaseContextCaptureView>(
      `${J7_RELEASE_CONTEXTS_ROOT}/workspace-scopes/${segment(scope.workspaceId)}/captures/${segment(captureId)}`,
    ),
    findJ7ReleaseContextByAssistantRun: (
      scope: QaAssistantScope,
      assistantRunId: string,
    ) => json<J7ReleaseContextCaptureView>(
      `${J7_RELEASE_CONTEXTS_ROOT}/workspace-scopes/${segment(scope.workspaceId)}/captures/by-assistant-runs/${segment(assistantRunId)}`,
    ),
    findJ7Review: (scope: QaAssistantScope, requestId: string) => (
      json<J7ReviewView>(
        `${J7_REVIEW_PAUSES_ROOT}/${segment(requestId)}?${scopeQuery(scope).toString()}&sessionId=${segment(scope.sessionId)}`,
      )
    ),
    findJ7ReviewByAssistantRun: (
      scope: QaAssistantScope,
      assistantRunId: string,
    ) => json<J7ReviewView>(
      `${J7_REVIEW_PAUSES_ROOT}/workspace-scopes/${segment(scope.workspaceId)}/by-assistant-runs/${segment(assistantRunId)}`,
    ),
    acknowledgeJ7Review: (
      scope: QaAssistantScope,
      requestId: string,
      reason: string,
      idempotencyKey: string,
    ) => post<J7ReviewView>(
      `${J7_REVIEW_PAUSES_ROOT}/${segment(requestId)}/approvals/acknowledge`,
      { ...pauseScopePayload(scope), reason, idempotencyKey },
    ),
    rejectJ7Review: (
      scope: QaAssistantScope,
      requestId: string,
      reason: string,
      idempotencyKey: string,
    ) => post<J7ReviewView>(
      `${J7_REVIEW_PAUSES_ROOT}/${segment(requestId)}/approvals/reject`,
      { ...pauseScopePayload(scope), reason, idempotencyKey },
    ),
    createSession: (body: CreateSessionRequest) => post(`${ROOT}/sessions`, body),
    showPlan: (sessionId: string, body: ShowPlanRequest) => (
      post(`${ROOT}/sessions/${segment(sessionId)}/plan`, body)
    ),
    answerClarifications: (sessionId: string, body: AnswerClarificationsRequest) => (
      post(`${ROOT}/sessions/${segment(sessionId)}/clarifications`, body)
    ),
    startRun: (sessionId: string, body: StartRunRequest) => (
      post(`${ROOT}/sessions/${segment(sessionId)}/run`, body)
    ),
    synchronizeRun: (sessionId: string, body: SynchronizeRunRequest) => (
      post(`${ROOT}/sessions/${segment(sessionId)}/synchronize`, body)
    ),
    reconnect: (scope: QaAssistantScope) => {
      const query = new URLSearchParams({
        tenantId: scope.tenantId,
        projectId: scope.projectId,
        workspaceId: scope.workspaceId,
      });
      return json<AssistantSessionSnapshot>(
        `${ROOT}/sessions/${segment(scope.sessionId)}?${query.toString()}`,
      );
    },
    requestApproval: (sessionId: string, body: ApprovalRequestRequest) => (
      post<ApprovalView>(`${ROOT}/sessions/${segment(sessionId)}/approvals`, body)
    ),
    findApproval: (scope: QaAssistantScope, approvalId: string) => {
      const query = new URLSearchParams({
        tenantId: scope.tenantId,
        projectId: scope.projectId,
        workspaceId: scope.workspaceId,
      });
      return json<ApprovalView>(
        `${ROOT}/sessions/${segment(scope.sessionId)}/approvals/${segment(approvalId)}?${query.toString()}`,
      );
    },
    approveApproval: (
      sessionId: string,
      approvalId: string,
      body: ApprovalDecisionRequest,
    ) => post<ApprovalView>(`${ROOT}/sessions/${segment(sessionId)}/approvals/${segment(approvalId)}/approve`, body),
    rejectApproval: (
      sessionId: string,
      approvalId: string,
      body: ApprovalDecisionRequest,
    ) => post<ApprovalView>(`${ROOT}/sessions/${segment(sessionId)}/approvals/${segment(approvalId)}/reject`, body),
    findJ1PublishPause: (scope: QaAssistantScope, assistantRunId: string) => (
      json<J1PublishPauseView>(
        `${J1_PAUSES_ROOT}/by-assistant-runs/${segment(assistantRunId)}?${scopeQuery(scope).toString()}&sessionId=${segment(scope.sessionId)}`,
      )
    ),
    renewJ1PublishApproval: (scope: QaAssistantScope, pauseId: string, idempotencyKey: string) => (
      post<J1PublishPauseView>(`${J1_PAUSES_ROOT}/${segment(pauseId)}/approvals/renew`, {
        ...pauseScopePayload(scope), idempotencyKey,
      })
    ),
    approveJ1PublishApproval: (
      scope: QaAssistantScope,
      pauseId: string,
      approvalId: string,
      reason: string,
      idempotencyKey: string,
    ) => post<J1PublishPauseView>(
      `${J1_PAUSES_ROOT}/${segment(pauseId)}/approvals/${segment(approvalId)}/approve`,
      { ...pauseScopePayload(scope), reason, idempotencyKey },
    ),
    rejectJ1PublishApproval: (
      scope: QaAssistantScope,
      pauseId: string,
      approvalId: string,
      reason: string,
      idempotencyKey: string,
    ) => post<J1PublishPauseView>(
      `${J1_PAUSES_ROOT}/${segment(pauseId)}/approvals/${segment(approvalId)}/reject`,
      { ...pauseScopePayload(scope), reason, idempotencyKey },
    ),
    findJ2CiPause: (scope: QaAssistantScope, assistantRunId: string) => (
      json<J2CiPauseView>(
        `${J2_CI_PAUSES_ROOT}/by-assistant-runs/${segment(assistantRunId)}?${scopeQuery(scope).toString()}&sessionId=${segment(scope.sessionId)}`,
      )
    ),
    renewJ2CiApproval: (scope: QaAssistantScope, pauseId: string, idempotencyKey: string) => (
      post<J2CiPauseView>(`${J2_CI_PAUSES_ROOT}/${segment(pauseId)}/approvals/renew`, {
        ...pauseScopePayload(scope), idempotencyKey,
      })
    ),
    approveJ2CiApproval: (
      scope: QaAssistantScope,
      pauseId: string,
      approvalId: string,
      reason: string,
      idempotencyKey: string,
    ) => post<J2CiPauseView>(
      `${J2_CI_PAUSES_ROOT}/${segment(pauseId)}/approvals/${segment(approvalId)}/approve`,
      { ...pauseScopePayload(scope), reason, idempotencyKey },
    ),
    rejectJ2CiApproval: (
      scope: QaAssistantScope,
      pauseId: string,
      approvalId: string,
      reason: string,
      idempotencyKey: string,
    ) => post<J2CiPauseView>(
      `${J2_CI_PAUSES_ROOT}/${segment(pauseId)}/approvals/${segment(approvalId)}/reject`,
      { ...pauseScopePayload(scope), reason, idempotencyKey },
    ),
    findJ4FindingReview: (scope: QaAssistantScope, assistantRunId: string) => (
      json<J4FindingReviewPauseView>(
        `${J4_FINDING_REVIEWS_ROOT}/workspace-scopes/${segment(scope.workspaceId)}/by-assistant-runs/${segment(assistantRunId)}`,
      )
    ),
    decideJ4Finding: (
      scope: QaAssistantScope,
      pauseId: string,
      findingId: string,
      decisionId: string,
      body: J4FindingDecisionRequest,
    ) => post<J4FindingReviewPauseView>(
      `${J4_FINDING_REVIEWS_ROOT}/workspace-scopes/${segment(scope.workspaceId)}/pauses/${segment(pauseId)}/findings/${segment(findingId)}/decisions/${segment(decisionId)}`,
      body,
    ),
    loadJ4FindingMaterial: (
      scope: QaAssistantScope,
      pauseId: string,
      artifactId: string,
    ) => json<J4FindingMaterialContentView>(
      `${J4_FINDING_REVIEWS_ROOT}/workspace-scopes/${segment(scope.workspaceId)}/pauses/${segment(pauseId)}/materials/${segment(artifactId)}`,
    ),
  };
};
