import { afterEach, describe, expect, it, vi } from 'vitest';
import { createQaAssistantClient, QaAssistantHttpError } from './qaAssistantClient';
import type { ApprovalDecisionRequest, QaAssistantScope, QaAssistantWorkspaceOption } from './types';

const scope: QaAssistantScope = {
  tenantId: 'tenant-j8',
  projectId: '41800000-0000-4000-8000-000000000001',
  sessionId: '41800000-0000-4000-8000-000000000002',
  workspaceId: '41800000-0000-4000-8000-000000000003',
};

const jsonResponse = (body: unknown, status = 200) => new Response(JSON.stringify(body), {
  status,
  headers: { 'Content-Type': 'application/json' },
});

describe('qaAssistantClient', () => {
  afterEach(() => {
    vi.clearAllMocks();
    window.localStorage.clear();
  });

  it('loads the protected server list of complete workspace scopes', async () => {
    const option: QaAssistantWorkspaceOption = {
      ...scope,
      taskTitle: 'Проверить оплату',
      status: 'READY',
      updatedAt: '2026-07-13T20:00:00Z',
    };
    const request = vi.fn<typeof fetch>().mockResolvedValue(jsonResponse([option]));
    const api = createQaAssistantClient(request);

    await expect(api.listWorkspaceScopes()).resolves.toEqual([option]);

    expect(request).toHaveBeenCalledTimes(1);
    expect(request.mock.calls[0][0]).toBe('/api/v1/orchestrator/qa-assistant/workspace-scopes');
    expect(request.mock.calls[0][1]?.credentials).toBe('same-origin');
  });

  it('reads a workspace scope with same-origin credentials and no client-authored role claims', async () => {
    const request = vi.fn<typeof fetch>().mockResolvedValue(jsonResponse(scope));
    window.localStorage.setItem('user.roles', 'QA_LEAD');
    const api = createQaAssistantClient(request);

    await expect(api.resolveWorkspaceScope(scope.workspaceId)).resolves.toEqual(scope);

    expect(request).toHaveBeenCalledTimes(1);
    const [url, init] = request.mock.calls[0];
    expect(url).toBe(`/api/v1/orchestrator/qa-assistant/workspace-scopes/${scope.workspaceId}`);
    expect(init?.credentials).toBe('same-origin');
    const headers = new Headers(init?.headers);
    expect(headers.get('Content-Type')).toBe('application/json');
    expect(headers.get('X-User-Roles')).toBeNull();
  });

  it('keeps the server status and nested error code for safe UI decisions', async () => {
    const request = vi.fn<typeof fetch>().mockResolvedValue(jsonResponse({
      detail: 'Параметры запроса недопустимы.',
      properties: { code: 'VALIDATION' },
    }, 400));
    const api = createQaAssistantClient(request);

    const failure = await api.resolveWorkspaceScope(scope.workspaceId)
      .then(() => null, (error: unknown) => error);

    expect(failure).toBeInstanceOf(QaAssistantHttpError);
    expect(failure).toMatchObject({
      status: 400,
      code: 'VALIDATION',
      detail: 'Параметры запроса недопустимы.',
    });
  });

  it('creates and reads the exact durable change-set capture for the workspace', async () => {
    const captureId = '41800000-0000-4000-8000-000000000032';
    const request = vi.fn<typeof fetch>()
      .mockResolvedValueOnce(jsonResponse({ captureId, status: 'QUEUED' }))
      .mockResolvedValueOnce(jsonResponse({ captureId, status: 'SUCCEEDED' }));
    const api = createQaAssistantClient(request);
    const body = {
      baseRef: 'main',
      headRef: 'HEAD',
      idempotencyKey: 'j2-context-exact-test',
    };

    await api.createChangeSetCapture(scope, body);
    await api.findChangeSetCapture(scope, captureId);

    expect(request.mock.calls[0][0]).toBe(
      `/api/v1/orchestrator/qa-assistant/workspace-scopes/${scope.workspaceId}/change-set-captures`,
    );
    expect(request.mock.calls[0][1]?.method).toBe('POST');
    expect(JSON.parse(String(request.mock.calls[0][1]?.body))).toEqual(body);
    expect(request.mock.calls[1][0]).toBe(
      `/api/v1/orchestrator/qa-assistant/workspace-scopes/${scope.workspaceId}`
      + `/change-set-captures/${captureId}`,
    );
    expect(request.mock.calls[1][1]?.method).toBeUndefined();
  });

  it('lists, creates and reads the exact J1 requirement snapshot without client evidence ids', async () => {
    const requirementId = '41100000-0000-4000-8000-000000000010';
    const captureId = '41100000-0000-4000-8000-000000000011';
    const request = vi.fn<typeof fetch>()
      .mockResolvedValueOnce(jsonResponse([]))
      .mockResolvedValueOnce(jsonResponse({ captureId }))
      .mockResolvedValueOnce(jsonResponse({ captureId }));
    const api = createQaAssistantClient(request);
    const body = {
      source: {
        kind: 'APPROVED_REQUIREMENT' as const,
        requirementId,
      },
      idempotencyKey: 'j1-requirement-context-test',
    };

    await api.listJ1ApprovedRequirements(scope);
    await api.createJ1RequirementContextCapture(scope, body);
    await api.findJ1RequirementContextCapture(scope, captureId);

    expect(request.mock.calls[0][0]).toBe(
      `/api/v1/orchestrator/j1/requirement-contexts/workspace-scopes/${scope.workspaceId}/approved-requirements`,
    );
    expect(request.mock.calls[1][0]).toBe(
      `/api/v1/orchestrator/j1/requirement-contexts/workspace-scopes/${scope.workspaceId}/captures`,
    );
    expect(request.mock.calls[1][1]?.method).toBe('POST');
    expect(JSON.parse(String(request.mock.calls[1][1]?.body))).toEqual(body);
    expect(JSON.parse(String(request.mock.calls[1][1]?.body))).not.toHaveProperty('artifactRef');
    expect(JSON.parse(String(request.mock.calls[1][1]?.body))).not.toHaveProperty('evidenceReceiptRef');
    expect(request.mock.calls[2][0]).toBe(
      `/api/v1/orchestrator/j1/requirement-contexts/workspace-scopes/${scope.workspaceId}`
      + `/captures/${captureId}`,
    );
  });

  it('uses dedicated J3 endpoints to list and capture an official run', async () => {
    const captureId = '41300000-0000-4000-8000-000000000006';
    const request = vi.fn<typeof fetch>()
      .mockResolvedValueOnce(jsonResponse([]))
      .mockResolvedValueOnce(jsonResponse({ captureId, status: 'QUEUED' }))
      .mockResolvedValueOnce(jsonResponse({ captureId, status: 'SUCCEEDED' }));
    const api = createQaAssistantClient(request);
    const body = {
      runRef: 'official-run-413',
      idempotencyKey: 'j3-run-context-test',
    };

    await api.listJ3OfficialRuns(scope);
    await api.createJ3RunContextCapture(scope, body);
    await api.findJ3RunContextCapture(scope, captureId);

    expect(request.mock.calls[0][0]).toBe(
      `/api/v1/orchestrator/j3/run-contexts/workspace-scopes/${scope.workspaceId}/official-runs`,
    );
    expect(request.mock.calls[1][0]).toBe(
      `/api/v1/orchestrator/j3/run-contexts/workspace-scopes/${scope.workspaceId}/captures`,
    );
    expect(JSON.parse(String(request.mock.calls[1][1]?.body))).toEqual(body);
    expect(request.mock.calls[2][0]).toBe(
      `/api/v1/orchestrator/j3/run-contexts/workspace-scopes/${scope.workspaceId}/captures/${captureId}`,
    );
  });

  it('reads and decides the exact J3 pause with the full workspace scope', async () => {
    const request = vi.fn<typeof fetch>()
      .mockImplementation(async () => jsonResponse({ decisionState: 'PENDING' }));
    const api = createQaAssistantClient(request);
    const assistantRunId = '43300000-0000-4000-8000-000000000040';
    const pauseId = '43300000-0000-4000-8000-000000000041';
    const approvalId = '43300000-0000-4000-8000-000000000042';
    const runRef = 'tms:43300000-0000-4000-8000-000000000043';

    await api.findJ3JourneyPause(scope, assistantRunId);
    await api.listJ3CandidateRuns(scope, pauseId);
    await api.approveJ3JourneyPause(
      scope, pauseId, approvalId, runRef, 'Прогон проверен', 'j3-approve-test',
    );

    expect(request.mock.calls[0][0]).toBe(
      `/api/v1/orchestrator/j3/pauses/by-assistant-runs/${assistantRunId}`
      + `?tenantId=${scope.tenantId}&projectId=${scope.projectId}&workspaceId=${scope.workspaceId}&sessionId=${scope.sessionId}`,
    );
    expect(request.mock.calls[1][0]).toBe(
      `/api/v1/orchestrator/j3/pauses/${pauseId}/candidate-runs`
      + `?tenantId=${scope.tenantId}&projectId=${scope.projectId}&workspaceId=${scope.workspaceId}&sessionId=${scope.sessionId}`,
    );
    expect(request.mock.calls[2][0]).toBe(
      `/api/v1/orchestrator/j3/pauses/${pauseId}/approvals/${approvalId}/approve`,
    );
    expect(JSON.parse(String(request.mock.calls[2][1]?.body))).toEqual({
      workspaceId: scope.workspaceId,
      tenantId: scope.tenantId,
      projectId: scope.projectId,
      sessionId: scope.sessionId,
      selectedRunRef: runRef,
      reason: 'Прогон проверен',
      idempotencyKey: 'j3-approve-test',
    });
  });

  it('uses dedicated J4 endpoints for policy and a server-checked exploration charter', async () => {
    const captureId = '41400000-0000-4000-8000-000000000008';
    const request = vi.fn<typeof fetch>()
      .mockResolvedValueOnce(jsonResponse({ available: true }))
      .mockResolvedValueOnce(jsonResponse({ captureId, status: 'QUEUED' }))
      .mockResolvedValueOnce(jsonResponse({ captureId, status: 'SUCCEEDED' }));
    const api = createQaAssistantClient(request);
    const body = {
      objective: 'Проверить вход',
      startUrl: 'http://127.0.0.1:8080/',
      expectedChecks: ['Страница открывается'],
      stopConditions: ['Остановиться при внешнем переходе'],
      timeboxMinutes: 15,
      idempotencyKey: 'j4-exploration-context-test',
    };

    await api.findJ4ExplorationPolicy(scope);
    await api.createJ4ExplorationContextCapture(scope, body);
    await api.findJ4ExplorationContextCapture(scope, captureId);

    expect(request.mock.calls[0][0]).toBe(
      `/api/v1/orchestrator/j4/exploration-contexts/workspace-scopes/${scope.workspaceId}/policy`,
    );
    expect(request.mock.calls[1][0]).toBe(
      `/api/v1/orchestrator/j4/exploration-contexts/workspace-scopes/${scope.workspaceId}/captures`,
    );
    expect(JSON.parse(String(request.mock.calls[1][1]?.body))).toEqual(body);
    expect(request.mock.calls[2][0]).toBe(
      `/api/v1/orchestrator/j4/exploration-contexts/workspace-scopes/${scope.workspaceId}/captures/${captureId}`,
    );
  });

  it('uses the protected J5 material and exact dangerous-approval endpoints', async () => {
    const captureId = '41500000-0000-4000-8000-000000000010';
    const sourceId = '41500000-0000-4000-8000-000000000011';
    const assistantRunId = '41500000-0000-4000-8000-000000000012';
    const pauseId = '41500000-0000-4000-8000-000000000013';
    const approvalId = '41500000-0000-4000-8000-000000000014';
    const request = vi.fn<typeof fetch>().mockImplementation(async () => jsonResponse({}));
    const api = createQaAssistantClient(request);
    const captureRequest = {
      profileId: 'local-security-sandbox',
      mode: 'STORED_SOURCE' as const,
      sourceId,
      idempotencyKey: 'j5-context-test',
    };
    const decisionRequest = {
      workspaceId: scope.workspaceId,
      tenantId: scope.tenantId,
      projectId: scope.projectId,
      sessionId: scope.sessionId,
      reason: 'Точная область и контрольные суммы проверены',
      idempotencyKey: 'j5-approval-test',
    };

    await api.findJ5SecurityProfiles(scope);
    await api.findJ5SecuritySources(scope);
    await api.createJ5SecurityContext(scope, captureRequest);
    await api.findJ5SecurityContext(scope, captureId);
    await api.findJ5DangerousApprovalByAssistantRun(scope, assistantRunId);
    await api.approveJ5DangerousApproval(pauseId, approvalId, decisionRequest);
    await api.rejectJ5DangerousApproval(pauseId, approvalId, decisionRequest);

    expect(request.mock.calls[0][0]).toBe(
      `/api/v1/orchestrator/j5/security-contexts/workspace-scopes/${scope.workspaceId}/profiles`,
    );
    expect(request.mock.calls[1][0]).toBe(
      `/api/v1/orchestrator/j5/security-contexts/workspace-scopes/${scope.workspaceId}/sources`,
    );
    expect(request.mock.calls[2][0]).toBe(
      `/api/v1/orchestrator/j5/security-contexts/workspace-scopes/${scope.workspaceId}/captures`,
    );
    expect(JSON.parse(String(request.mock.calls[2][1]?.body))).toEqual(captureRequest);
    expect(request.mock.calls[3][0]).toBe(
      `/api/v1/orchestrator/j5/security-contexts/workspace-scopes/${scope.workspaceId}/captures/${captureId}`,
    );
    expect(request.mock.calls[4][0]).toBe(
      `/api/v1/orchestrator/j5/dangerous-approvals/by-assistant-runs/${assistantRunId}`
      + `?workspaceId=${scope.workspaceId}&tenantId=${scope.tenantId}`
      + `&projectId=${scope.projectId}&sessionId=${scope.sessionId}`,
    );
    expect(request.mock.calls[5][0]).toBe(
      `/api/v1/orchestrator/j5/dangerous-approvals/${pauseId}/approvals/${approvalId}/approve`,
    );
    expect(JSON.parse(String(request.mock.calls[5][1]?.body))).toEqual(decisionRequest);
    expect(request.mock.calls[6][0]).toBe(
      `/api/v1/orchestrator/j5/dangerous-approvals/${pauseId}/approvals/${approvalId}/reject`,
    );
  });

  it('uses the protected J7 context and QA-lead review endpoints without client-made evidence ids', async () => {
    const captureId = '41700000-0000-4000-8000-000000000010';
    const assistantRunId = '41700000-0000-4000-8000-000000000011';
    const requestId = '41700000-0000-4000-8000-000000000012';
    const sourceRuns = {
      J1_REQUIREMENTS: '41700000-0000-4000-8000-000000000001',
      J2_REGRESSION: '41700000-0000-4000-8000-000000000002',
      J3_DEFECT_RETEST: '41700000-0000-4000-8000-000000000003',
      J4_EXPLORATORY_UI: '41700000-0000-4000-8000-000000000004',
      J5_SECURITY: '41700000-0000-4000-8000-000000000005',
      J6_TEST_DATA: '41700000-0000-4000-8000-000000000006',
    };
    const body = {
      releaseId: 'release-17',
      releaseVersion: '1.7.0',
      candidateId: 'candidate-3',
      environment: 'staging',
      sourceRuns,
      idempotencyKey: 'j7-release-context-test',
    };
    const request = vi.fn<typeof fetch>()
      .mockResolvedValueOnce(jsonResponse([]))
      .mockResolvedValueOnce(jsonResponse({ captureId }))
      .mockResolvedValueOnce(jsonResponse({ captureId }))
      .mockResolvedValueOnce(jsonResponse({ captureId }))
      .mockResolvedValueOnce(jsonResponse({ request: { requestId }, state: 'PENDING' }))
      .mockResolvedValueOnce(jsonResponse({ request: { requestId }, state: 'PENDING' }))
      .mockResolvedValueOnce(jsonResponse({ request: { requestId }, state: 'ACKNOWLEDGED' }));
    const api = createQaAssistantClient(request);

    await api.listJ7EligibleRuns(scope);
    await api.createJ7ReleaseContextCapture(scope, body);
    await api.findJ7ReleaseContextCapture(scope, captureId);
    await api.findJ7ReleaseContextByAssistantRun(scope, assistantRunId);
    await api.findJ7ReviewByAssistantRun(scope, assistantRunId);
    await api.findJ7Review(scope, requestId);
    await api.acknowledgeJ7Review(
      scope, requestId, 'Снимок и итог проверены', 'j7-review-ack-test',
    );

    expect(request.mock.calls[0][0]).toBe(
      `/api/v1/orchestrator/j7/release-contexts/workspace-scopes/${scope.workspaceId}/eligible-runs`,
    );
    expect(request.mock.calls[1][0]).toBe(
      `/api/v1/orchestrator/j7/release-contexts/workspace-scopes/${scope.workspaceId}/captures`,
    );
    expect(JSON.parse(String(request.mock.calls[1][1]?.body))).toEqual(body);
    expect(JSON.parse(String(request.mock.calls[1][1]?.body))).not.toHaveProperty('candidateArtifactId');
    expect(request.mock.calls[2][0]).toBe(
      `/api/v1/orchestrator/j7/release-contexts/workspace-scopes/${scope.workspaceId}/captures/${captureId}`,
    );
    expect(request.mock.calls[3][0]).toBe(
      `/api/v1/orchestrator/j7/release-contexts/workspace-scopes/${scope.workspaceId}`
      + `/captures/by-assistant-runs/${assistantRunId}`,
    );
    expect(request.mock.calls[4][0]).toBe(
      `/api/v1/orchestrator/j7/review-pauses/workspace-scopes/${scope.workspaceId}`
      + `/by-assistant-runs/${assistantRunId}`,
    );
    expect(request.mock.calls[5][0]).toBe(
      `/api/v1/orchestrator/j7/review-pauses/${requestId}`
      + `?tenantId=${scope.tenantId}&projectId=${scope.projectId}&workspaceId=${scope.workspaceId}&sessionId=${scope.sessionId}`,
    );
    expect(request.mock.calls[6][0]).toBe(
      `/api/v1/orchestrator/j7/review-pauses/${requestId}/approvals/acknowledge`,
    );
    expect(JSON.parse(String(request.mock.calls[6][1]?.body))).toEqual({
      workspaceId: scope.workspaceId,
      tenantId: scope.tenantId,
      projectId: scope.projectId,
      sessionId: scope.sessionId,
      reason: 'Снимок и итог проверены',
      idempotencyKey: 'j7-review-ack-test',
    });
  });

  it('sends an approval decision to the exact session and approval path', async () => {
    const request = vi.fn<typeof fetch>().mockResolvedValue(jsonResponse({ status: 'APPROVED' }));
    const api = createQaAssistantClient(request);
    const decision: ApprovalDecisionRequest = {
      scope,
      decisionId: '41800000-0000-4000-8000-000000000004',
      planHash: 'a'.repeat(64),
      reason: 'Проверено другим участником',
      idempotencyKey: 'j8-approval-test',
    };

    await api.approveApproval(
      scope.sessionId,
      '41800000-0000-4000-8000-000000000005',
      decision,
    );

    const [url, init] = request.mock.calls[0];
    expect(url).toBe(
      `/api/v1/orchestrator/qa-assistant/sessions/${scope.sessionId}/approvals/41800000-0000-4000-8000-000000000005/approve`,
    );
    expect(init?.method).toBe('POST');
    expect(JSON.parse(String(init?.body))).toEqual(decision);
  });

  it('resolves and decides the J1 publication pause through the assistant run and exact scope', async () => {
    const request = vi.fn<typeof fetch>()
      .mockResolvedValueOnce(jsonResponse({ approvalState: 'PENDING' }))
      .mockResolvedValueOnce(jsonResponse({ approvalState: 'APPROVED' }));
    const api = createQaAssistantClient(request);
    const assistantRunId = '41800000-0000-4000-8000-000000000006';
    const pauseId = '41800000-0000-4000-8000-000000000007';
    const approvalId = '41800000-0000-4000-8000-000000000008';

    await api.findJ1PublishPause(scope, assistantRunId);
    await api.approveJ1PublishApproval(
      scope, pauseId, approvalId, 'Проверено другим тестировщиком', 'j1-publish-approve-test',
    );

    expect(request.mock.calls[0][0]).toBe(
      `/api/v1/orchestrator/j1/publish-pauses/by-assistant-runs/${assistantRunId}`
      + `?tenantId=${scope.tenantId}&projectId=${scope.projectId}&workspaceId=${scope.workspaceId}&sessionId=${scope.sessionId}`,
    );
    expect(request.mock.calls[1][0]).toBe(
      `/api/v1/orchestrator/j1/publish-pauses/${pauseId}/approvals/${approvalId}/approve`,
    );
    expect(JSON.parse(String(request.mock.calls[1][1]?.body))).toEqual({
      workspaceId: scope.workspaceId,
      tenantId: scope.tenantId,
      projectId: scope.projectId,
      sessionId: scope.sessionId,
      reason: 'Проверено другим тестировщиком',
      idempotencyKey: 'j1-publish-approve-test',
    });
  });

  it('uses the exact J2 run, pause, approval and scope for every CI confirmation action', async () => {
    const request = vi.fn<typeof fetch>().mockImplementation(
      () => Promise.resolve(jsonResponse({ approvalState: 'PENDING' })),
    );
    const api = createQaAssistantClient(request);
    const assistantRunId = '41800000-0000-4000-8000-000000000020';
    const pauseId = '41800000-0000-4000-8000-000000000021';
    const approvalId = '41800000-0000-4000-8000-000000000022';

    await api.findJ2CiPause(scope, assistantRunId);
    await api.approveJ2CiApproval(
      scope, pauseId, approvalId, 'Набор проверен', 'j2-ci-approve-test',
    );
    await api.rejectJ2CiApproval(
      scope, pauseId, approvalId, 'Набор отклонён', 'j2-ci-reject-test',
    );
    await api.renewJ2CiApproval(scope, pauseId, 'j2-ci-renew-test');

    expect(request.mock.calls[0][0]).toBe(
      `/api/v1/orchestrator/j2/ci-pauses/by-assistant-runs/${assistantRunId}`
      + `?tenantId=${scope.tenantId}&projectId=${scope.projectId}&workspaceId=${scope.workspaceId}&sessionId=${scope.sessionId}`,
    );
    expect(request.mock.calls[1][0]).toBe(
      `/api/v1/orchestrator/j2/ci-pauses/${pauseId}/approvals/${approvalId}/approve`,
    );
    expect(JSON.parse(String(request.mock.calls[1][1]?.body))).toEqual({
      workspaceId: scope.workspaceId,
      tenantId: scope.tenantId,
      projectId: scope.projectId,
      sessionId: scope.sessionId,
      reason: 'Набор проверен',
      idempotencyKey: 'j2-ci-approve-test',
    });
    expect(request.mock.calls[2][0]).toBe(
      `/api/v1/orchestrator/j2/ci-pauses/${pauseId}/approvals/${approvalId}/reject`,
    );
    expect(request.mock.calls[3][0]).toBe(
      `/api/v1/orchestrator/j2/ci-pauses/${pauseId}/approvals/renew`,
    );
    expect(JSON.parse(String(request.mock.calls[3][1]?.body))).toEqual({
      workspaceId: scope.workspaceId,
      tenantId: scope.tenantId,
      projectId: scope.projectId,
      sessionId: scope.sessionId,
      idempotencyKey: 'j2-ci-renew-test',
    });
  });

  it('shows a safe server explanation instead of losing the failure reason', async () => {
    const request = vi.fn<typeof fetch>().mockResolvedValue(jsonResponse({
      detail: 'Запрос подтверждения уже истёк',
    }, 409));
    const api = createQaAssistantClient(request);

    await expect(api.findApproval(scope, '41800000-0000-4000-8000-000000000005'))
      .rejects.toThrow('Помощник тестировщика: Запрос подтверждения уже истёк');
  });
});
