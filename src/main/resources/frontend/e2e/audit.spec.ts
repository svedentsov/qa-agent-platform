import { expect, test, type Page } from '@playwright/test';
import AxeBuilder from '@axe-core/playwright';

const expectNoBlockingAxeViolations = async (page: Page) => {
  // Fluent UI uses Tabster focus sentinels for roving-tabindex and focus trapping.
  // They are intentionally hidden from the accessibility tree while remaining
  // keyboard-focusable, which is reported by axe as aria-hidden-focus.
  const result = await new AxeBuilder({ page })
    .exclude('[data-tabster-dummy]')
    .analyze();
  const blocking = result.violations.filter((violation) => violation.impact === 'critical' || violation.impact === 'serious');
  expect(blocking, blocking.map((violation) => `${violation.id}: ${violation.help}`).join('\n')).toEqual([]);
};

type IdentityMode = 'admin' | 'user';

const headers = { 'cache-control': 'no-store', 'content-type': 'application/json; charset=utf-8' };
const newestId = '11111111-1111-4111-8111-111111111111';
const relatedId = '22222222-2222-4222-8222-222222222222';
const exportJobId = '33333333-3333-4333-8333-333333333333';
const exportToken = 'audit-export-one-time-token-with-safe-length-12345';

const event = (eventId: string, eventType: string, occurredAt: string) => ({
  eventId,
  eventType,
  schemaVersion: 1,
  category: 'SECURITY_ACCESS',
  occurredAt,
  observedAt: occurredAt,
  recordedAt: occurredAt,
  environment: 'e2e',
  action: eventType.split('.').at(-1),
  outcome: eventType.endsWith('failed') ? 'FAILURE' : 'SUCCESS',
  severity: eventType.endsWith('failed') ? 'WARNING' : 'INFO',
  summaryCode: `audit.${eventType}`,
  reasonCode: eventType.endsWith('failed') ? 'INVALID_CREDENTIALS' : null,
  diagnosticRef: null,
  actor: { type: 'SYSTEM', id: 'authentication-gateway', displaySnapshot: 'Authentication gateway' },
  initiator: null,
  parentActor: null,
  target: { type: 'authentication-attempt', id: eventId, displaySnapshot: 'Masked attempt' },
  scope: { type: 'INSTANCE', id: 'platform', tenantId: null, projectId: null },
  correlation: { requestId: 'request-e2e-1', correlationId: 'correlation-e2e-1', traceId: null, sessionId: null, taskId: null, runId: null, executionId: null },
  source: { system: 'authentication', recordType: 'login-attempt', recordId: eventId, sequence: 0, provenance: 'NATIVE' },
  dataClassification: 'SENSITIVE',
  redactionStatus: 'REDACTED',
  retentionClass: 'SECURITY_ACCESS',
});

const newest = event(newestId, 'auth.login.succeeded', '2026-07-16T10:00:00Z');
const related = event(relatedId, 'auth.login.failed', '2026-07-16T09:58:00Z');
const exportRequested = event('44444444-4444-4444-8444-444444444444', 'audit.export.requested', '2026-07-16T10:03:00Z');
const exportCompleted = event('55555555-5555-4555-8555-555555555555', 'audit.export.completed', '2026-07-16T10:03:02Z');
const exportDownloaded = event('66666666-6666-4666-8666-666666666666', 'audit.export.downloaded', '2026-07-16T10:04:00Z');

const productEvent = (
  eventId: string,
  eventType: string,
  occurredAt: string,
  overrides: Record<string, unknown> = {},
) => ({ ...event(eventId, eventType, occurredAt), ...overrides });

const productRunId = 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa';
const parentExecutionId = 'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb';
const childRunId = 'cccccccc-cccc-4ccc-8ccc-cccccccccccc';
const childExecutionId = 'dddddddd-dddd-4ddd-8ddd-dddddddddddd';
const productSessionId = 'eeeeeeee-eeee-4eee-8eee-eeeeeeeeeeee';
const iamChangeId = '70000000-0000-4000-8000-000000000001';
const deniedLoginId = '70000000-0000-4000-8000-000000000002';
const agentRequestId = '80000000-0000-4000-8000-000000000001';
const agentDelegationId = '80000000-0000-4000-8000-000000000002';
const agentApprovalRequestId = '80000000-0000-4000-8000-000000000003';
const agentApprovalId = '80000000-0000-4000-8000-000000000004';
const agentSideEffectId = '80000000-0000-4000-8000-000000000005';
const agentOutcomeId = '80000000-0000-4000-8000-000000000006';
const schedulerRunId = '90000000-0000-4000-8000-000000000001';

const iamChange = productEvent(iamChangeId, 'access.role.permissions_replaced', '2026-07-16T11:00:00Z', {
  category: 'CONTROL_PLANE',
  actor: { type: 'HUMAN', id: 'security-admin', displaySnapshot: 'Security Admin' },
  initiator: { type: 'HUMAN', id: 'platform-owner', displaySnapshot: 'Platform Owner' },
  target: { type: 'role', id: 'USER', displaySnapshot: 'Роль USER' },
  source: { system: 'iam', recordType: 'role-access-change', recordId: iamChangeId, sequence: 1, provenance: 'NATIVE' },
});
const deniedLogin = productEvent(deniedLoginId, 'auth.login.failed', '2026-07-16T10:59:00Z', {
  outcome: 'FAILURE',
  severity: 'WARNING',
  reasonCode: 'INVALID_CREDENTIALS',
  actor: { type: 'SYSTEM', id: 'authentication-gateway', displaySnapshot: 'Authentication gateway' },
  initiator: null,
  target: { type: 'authentication-attempt', id: deniedLoginId, displaySnapshot: 'Masked login attempt' },
  source: { system: 'authentication', recordType: 'login-attempt', recordId: deniedLoginId, sequence: 2, provenance: 'NATIVE' },
});

const humanInitiator = { type: 'HUMAN', id: 'qa-lead', displaySnapshot: 'QA Lead' };
const parentAgent = { type: 'AGENT', id: 'parent-orchestrator', displaySnapshot: 'Parent Orchestrator' };
const childAgent = { type: 'AGENT', id: 'child-specialist', displaySnapshot: 'Child Specialist' };
const parentAgentCorrelation = {
  requestId: 'agent-request-safe-1', correlationId: 'agent-correlation-safe-1', traceId: null,
  sessionId: productSessionId, taskId: null, runId: productRunId, executionId: parentExecutionId,
  parentRunId: null,
};
const childAgentCorrelation = {
  ...parentAgentCorrelation,
  runId: childRunId,
  executionId: childExecutionId,
  parentRunId: productRunId,
};
const agentScope = { type: 'INSTANCE', id: 'platform', tenantId: null, projectId: null };
const agentSource = (recordId: string, sequence: number) => ({
  system: 'agent-runtime', recordType: 'lifecycle', recordId, sequence, provenance: 'NATIVE',
});
const agentRequest = productEvent(agentRequestId, 'agent.run.requested', '2026-07-16T10:50:00Z', {
  category: 'AGENT_LIFECYCLE', actor: parentAgent, initiator: humanInitiator, parentActor: null,
  target: { type: 'agent-run', id: productRunId, displaySnapshot: 'Quality review run' },
  scope: agentScope, correlation: parentAgentCorrelation, source: agentSource(agentRequestId, 1),
});
const agentDelegation = productEvent(agentDelegationId, 'agent.delegation.started', '2026-07-16T10:50:02Z', {
  category: 'AGENT_LIFECYCLE', actor: childAgent, initiator: humanInitiator, parentActor: parentAgent,
  target: { type: 'delegated-task', id: 'safe-task-reference', displaySnapshot: 'Review task' },
  scope: agentScope, correlation: childAgentCorrelation, source: agentSource(agentDelegationId, 2),
});
const agentApprovalRequest = productEvent(agentApprovalRequestId, 'agent.approval.requested', '2026-07-16T10:50:04Z', {
  category: 'AGENT_LIFECYCLE', actor: childAgent, initiator: humanInitiator, parentActor: parentAgent,
  target: { type: 'approval', id: 'approval-safe-1', displaySnapshot: 'External action approval' },
  scope: agentScope, correlation: childAgentCorrelation, source: agentSource(agentApprovalRequestId, 3),
});
const agentApproval = productEvent(agentApprovalId, 'agent.approval.approved', '2026-07-16T10:50:06Z', {
  category: 'AGENT_LIFECYCLE', actor: { type: 'HUMAN', id: 'approver', displaySnapshot: 'Release Approver' },
  initiator: humanInitiator, parentActor: childAgent,
  target: { type: 'approval', id: 'approval-safe-1', displaySnapshot: 'External action approval' },
  scope: agentScope, correlation: childAgentCorrelation, source: agentSource(agentApprovalId, 4),
});
const agentSideEffect = productEvent(agentSideEffectId, 'agent.side_effect.completed', '2026-07-16T10:50:08Z', {
  category: 'AGENT_LIFECYCLE', actor: childAgent, initiator: humanInitiator, parentActor: parentAgent,
  target: { type: 'external-ticket', id: 'ticket-safe-42', displaySnapshot: 'Ticket QA-42' },
  scope: agentScope, correlation: childAgentCorrelation, source: agentSource(agentSideEffectId, 5),
});
const agentOutcome = productEvent(agentOutcomeId, 'agent.run.completed', '2026-07-16T10:50:10Z', {
  category: 'AGENT_LIFECYCLE', actor: childAgent, initiator: humanInitiator, parentActor: parentAgent,
  target: { type: 'agent-run', id: childRunId, displaySnapshot: 'Delegated quality review run' },
  scope: agentScope, correlation: childAgentCorrelation, source: agentSource(agentOutcomeId, 6),
});
const schedulerRun = productEvent(schedulerRunId, 'agent.run.started', '2026-07-16T10:49:00Z', {
  category: 'AGENT_LIFECYCLE',
  actor: { type: 'AGENT', id: 'scheduled-agent', displaySnapshot: 'Scheduled Agent' },
  initiator: { type: 'SYSTEM', id: 'nightly-scheduler', displaySnapshot: 'Nightly Scheduler' },
  parentActor: null,
  target: { type: 'agent-run', id: schedulerRunId, displaySnapshot: 'Nightly audit run' },
  scope: agentScope,
  correlation: { ...parentAgentCorrelation, requestId: 'scheduler-request-safe-1', runId: schedulerRunId, executionId: schedulerRunId },
  source: agentSource(schedulerRunId, 1),
});

async function installAuditMocks(
  page: Page,
  mode: IdentityMode,
  uiEnabled = true,
  exportEnabled = false,
  viewSensitive = true,
  sourceStatus = 'UNKNOWN',
) {
  const state = {
    listRequests: 0,
    listRequestUrls: [] as string[],
    detailRequests: [] as string[],
    reauthenticated: false,
    reauthenticationBody: null as Record<string, unknown> | null,
    reauthenticationCsrf: '',
    sensitiveCsrf: '',
    reauthenticationCount: 0,
    exportCreateBody: null as Record<string, unknown> | null,
    exportCreateCsrf: '',
    exportStatusRequests: 0,
    exportDownloadToken: '',
    exportDownloadUrl: '',
    exportDownloaded: false,
    exportRevoked: false,
  };

  await page.context().addCookies([{
    name: 'XSRF-TOKEN', value: 'audit-e2e-csrf', domain: '127.0.0.1', path: '/', sameSite: 'Lax',
  }]);

  await page.route('**/api/v1/**', async (route) => {
    await route.fulfill({ status: 404, headers, body: JSON.stringify({ code: 'E2E_ROUTE_NOT_FOUND' }) });
  });

  await page.route('**/api/v1/auth/**', async (route) => {
    const request = route.request();
    const { pathname } = new URL(request.url());
    if (pathname === '/api/v1/auth/reauthenticate' && request.method() === 'POST' && mode === 'admin') {
      state.reauthenticationCount += 1;
      state.reauthenticationBody = JSON.parse(request.postData() || '{}') as Record<string, unknown>;
      state.reauthenticationCsrf = request.headers()['x-xsrf-token'] || '';
      state.reauthenticated = true;
      await route.fulfill({
        status: 200,
        headers,
        body: JSON.stringify({ user: {
          userId: 'admin-1', username: 'audit.admin@example.test', displayName: 'Audit Admin', email: 'audit.admin@example.test',
          roles: ['ADMIN'],
          permissions: ['AUDIT_VIEW', ...(viewSensitive ? ['AUDIT_VIEW_SENSITIVE'] : []), ...(exportEnabled ? ['AUDIT_EXPORT'] : [])],
          authorizationStamp: 'audit-e2e-stamp',
          authenticatedAt: '2026-07-16T10:02:00Z', mustChangePassword: false,
        } }),
      });
      return;
    }
    if (pathname === '/api/v1/auth/me' && request.method() === 'GET') {
      const admin = mode === 'admin';
      await route.fulfill({
        status: 200,
        headers,
        body: JSON.stringify({ user: {
          userId: admin ? 'admin-1' : 'user-1',
          username: admin ? 'audit.admin@example.test' : 'user@example.test',
          displayName: admin ? 'Audit Admin' : 'Regular User',
          email: admin ? 'audit.admin@example.test' : 'user@example.test',
          roles: [admin ? 'ADMIN' : 'USER'],
          permissions: admin
            ? ['AUDIT_VIEW', ...(viewSensitive ? ['AUDIT_VIEW_SENSITIVE'] : []), ...(exportEnabled ? ['AUDIT_EXPORT'] : [])]
            : ['PLATFORM_USE'],
          authorizationStamp: admin ? 'audit-e2e-stamp' : 'user-e2e-stamp',
          authenticatedAt: '2026-07-16T09:50:00Z', mustChangePassword: false,
        } }),
      });
      return;
    }
    await route.fulfill({ status: 404, headers, body: '{}' });
  });

  await page.route('**/api/v1/audit/**', async (route) => {
    const request = route.request();
    const url = new URL(request.url());
    const { pathname } = url;
    const admin = mode === 'admin';
    if (pathname === '/api/v1/audit/capabilities') {
      await route.fulfill({ status: 200, headers, body: JSON.stringify({
        uiEnabled,
        view: admin,
        viewSensitive: admin && viewSensitive,
        export: admin && exportEnabled,
        administer: false,
        instanceScopeOnly: true,
        maxPageSize: 100,
        maxRangeDays: 31,
      }) });
      return;
    }
    if (!admin || !uiEnabled) {
      await route.fulfill({ status: 403, headers, body: JSON.stringify({ code: 'AUDIT_ACCESS_DENIED', message: 'Forbidden' }) });
      return;
    }
    if (pathname === '/api/v1/audit/exports' && request.method() === 'POST') {
      state.exportCreateBody = JSON.parse(request.postData() || '{}') as Record<string, unknown>;
      state.exportCreateCsrf = request.headers()['x-xsrf-token'] || '';
      if (!exportEnabled || state.exportRevoked) {
        await route.fulfill({ status: 403, headers, body: JSON.stringify({ code: 'AUDIT_ACCESS_DENIED', message: 'Export permission denied' }) });
        return;
      }
      if (!state.reauthenticated) {
        await route.fulfill({ status: 403, headers, body: JSON.stringify({ code: 'RECENT_AUTH_REQUIRED', message: 'Fresh authentication required' }) });
        return;
      }
      await route.fulfill({ status: 202, headers, body: JSON.stringify({
        jobId: exportJobId,
        status: 'PENDING',
        downloadToken: exportToken,
        snapshotAt: '2026-07-16T10:03:00Z',
        expiresAt: '2026-07-16T10:18:00Z',
      }) });
      return;
    }
    if (pathname === `/api/v1/audit/exports/${exportJobId}` && request.method() === 'GET') {
      state.exportStatusRequests += 1;
      await route.fulfill({ status: 200, headers, body: JSON.stringify({
        jobId: exportJobId,
        status: 'COMPLETED',
        format: 'CSV',
        snapshotAt: '2026-07-16T10:03:00Z',
        rowCount: 1,
        byteCount: 96,
        failureCode: null,
        downloadUrl: `/api/v1/audit/exports/${exportJobId}/download`,
        createdAt: '2026-07-16T10:03:00Z',
        completedAt: '2026-07-16T10:03:02Z',
        expiresAt: '2026-07-16T10:18:00Z',
      }) });
      return;
    }
    if (pathname === `/api/v1/audit/exports/${exportJobId}/download` && request.method() === 'GET') {
      state.exportDownloadToken = request.headers()['x-audit-download-token'] || '';
      state.exportDownloadUrl = request.url();
      if (state.exportRevoked) {
        await route.fulfill({ status: 403, headers, body: JSON.stringify({ code: 'AUDIT_ACCESS_DENIED', message: 'Export permission revoked' }) });
        return;
      }
      state.exportDownloaded = true;
      await route.fulfill({
        status: 200,
        headers: {
          'cache-control': 'no-store',
          'content-type': 'text/csv; charset=utf-8',
          'content-disposition': `attachment; filename="audit-${exportJobId}.csv"`,
        },
        body: `eventId,eventType\n${newestId},auth.login.succeeded\n`,
      });
      return;
    }
    if (pathname === '/api/v1/audit/event-types') {
      const types = [
        { eventType: newest.eventType, schemaVersion: 1, category: newest.category, severity: newest.severity, summaryCode: newest.summaryCode, dataClassification: 'SENSITIVE', retentionClass: 'SECURITY_ACCESS' },
        { eventType: related.eventType, schemaVersion: 1, category: related.category, severity: related.severity, summaryCode: related.summaryCode, dataClassification: 'SENSITIVE', retentionClass: 'SECURITY_ACCESS' },
      ];
      if (exportEnabled) {
        types.push(...[exportRequested, exportCompleted, exportDownloaded].map((item) => ({
          eventType: item.eventType, schemaVersion: 1, category: item.category, severity: item.severity,
          summaryCode: item.summaryCode, dataClassification: 'INTERNAL', retentionClass: 'SECURITY_ACCESS',
        })));
      }
      await route.fulfill({ status: 200, headers, body: JSON.stringify(types) });
      return;
    }
    if (pathname === '/api/v1/audit/events/new') {
      expect(url.searchParams.get('sinceSnapshot')).toBe('2026-07-16T10:01:00Z');
      expect(url.searchParams.has('cursor')).toBe(false);
      await route.fulfill({ status: 200, headers, body: JSON.stringify({
        hasNewEvents: true, newestRecordedAt: '2026-07-16T10:02:00Z', checkedAt: '2026-07-16T10:02:01Z',
      }) });
      return;
    }
    if (pathname === '/api/v1/audit/events' && request.method() === 'GET') {
      state.listRequests += 1;
      state.listRequestUrls.push(request.url());
      const items = state.exportDownloaded
        ? [exportDownloaded, exportCompleted, exportRequested]
        : state.listRequests > 1 ? [newest, related] : [newest];
      await route.fulfill({ status: 200, headers, body: JSON.stringify({
        items, nextCursor: null, hasMore: false, snapshotAt: '2026-07-16T10:01:00Z',
        sourceHealth: [
          { source: 'canonical-audit-store', status: 'CURRENT', lagSeconds: 0 },
          { source: 'producer-runtime-completeness', status: sourceStatus, lagSeconds: sourceStatus === 'CURRENT' ? 0 : 37 },
        ],
        appliedFilters: { from: '2026-07-15T10:01:00Z', to: '2026-07-16T10:01:00Z', categories: [], eventTypes: [], outcomes: [], severities: [], projectId: null },
      }) });
      return;
    }
    if (pathname === `/api/v1/audit/events/${newestId}/related`) {
      await route.fulfill({ status: 200, headers, body: JSON.stringify({ items: [{ event: related, relation: 'SAME_TARGET' }] }) });
      return;
    }
    if (pathname.endsWith('/related')) {
      await route.fulfill({ status: 200, headers, body: JSON.stringify({ items: [] }) });
      return;
    }
    if (pathname === `/api/v1/audit/events/${newestId}/sensitive-view` && request.method() === 'POST') {
      state.sensitiveCsrf = request.headers()['x-xsrf-token'] || '';
      if (!state.reauthenticated) {
        await route.fulfill({ status: 403, headers, body: JSON.stringify({ code: 'RECENT_AUTH_REQUIRED', message: 'Fresh authentication required' }) });
        return;
      }
      await route.fulfill({ status: 200, headers, body: JSON.stringify({
        event: newest,
        changes: [{ field: 'status', before: 'LOCKED', after: 'ACTIVE' }],
        metadata: { failureCode: 'INVALID_CREDENTIALS' },
        restrictedFieldsOmitted: false,
      }) });
      return;
    }
    const detailMatch = pathname.match(/^\/api\/v1\/audit\/events\/([0-9a-f-]+)$/i);
    if (detailMatch && request.method() === 'GET') {
      state.detailRequests.push(detailMatch[1]);
      const selected = detailMatch[1] === relatedId ? related : newest;
      await route.fulfill({ status: 200, headers, body: JSON.stringify({
        event: selected, changes: [], metadata: {}, restrictedFieldsOmitted: true,
      }) });
      return;
    }
    await route.fulfill({ status: 404, headers, body: JSON.stringify({ code: 'AUDIT_EVENT_NOT_FOUND' }) });
  });

  return state;
}

async function installAnonymousAuditMocks(page: Page) {
  const state = { auditRequests: 0 };
  await page.route('**/api/v1/**', async (route) => {
    const { pathname } = new URL(route.request().url());
    if (pathname === '/api/v1/auth/me') {
      await route.fulfill({
        status: 401,
        headers,
        body: JSON.stringify({ code: 'AUTHENTICATION_REQUIRED', message: 'Authentication required' }),
      });
      return;
    }
    if (pathname.startsWith('/api/v1/audit/')) {
      state.auditRequests += 1;
      await route.fulfill({
        status: 401,
        headers,
        body: JSON.stringify({ code: 'AUTHENTICATION_REQUIRED', message: 'Authentication required' }),
      });
      return;
    }
    await route.fulfill({ status: 404, headers, body: '{}' });
  });
  return state;
}

async function installProductJourneyMocks(page: Page) {
  await installAuditMocks(page, 'admin');
  const agentJourney = [agentRequest, agentDelegation, agentApprovalRequest, agentApproval, agentSideEffect, agentOutcome];
  const items = [iamChange, deniedLogin, agentOutcome, agentSideEffect, agentApproval, agentApprovalRequest, agentDelegation, agentRequest, schedulerRun];
  const state = { trajectoryRequests: [] as string[] };

  await page.route('**/api/v1/orchestrator/agent-runtime/trajectories*', async (route) => {
    const url = new URL(route.request().url());
    state.trajectoryRequests.push(url.searchParams.get('sessionId') || '');
    await route.fulfill({ status: 200, headers, body: '[]' });
  });

  await page.route('**/api/v1/audit/**', async (route) => {
    const request = route.request();
    const url = new URL(request.url());
    const { pathname } = url;
    if (pathname === '/api/v1/audit/capabilities') {
      await route.fulfill({ status: 200, headers, body: JSON.stringify({
        uiEnabled: true, view: true, viewSensitive: true, export: false, administer: false,
        instanceScopeOnly: true, maxPageSize: 100, maxRangeDays: 31,
      }) });
      return;
    }
    if (pathname === '/api/v1/audit/event-types') {
      const types = Array.from(new Map(items.map((item) => [item.eventType, item])).values())
        .map((item) => ({
          eventType: item.eventType,
          schemaVersion: 1,
          category: item.category,
          severity: item.severity,
          summaryCode: item.summaryCode,
          dataClassification: 'INTERNAL',
          retentionClass: item.category,
        }));
      await route.fulfill({ status: 200, headers, body: JSON.stringify(types) });
      return;
    }
    if (pathname === '/api/v1/audit/events/new') {
      await route.fulfill({ status: 200, headers, body: JSON.stringify({
        hasNewEvents: false, newestRecordedAt: null, checkedAt: '2026-07-16T11:01:00Z',
      }) });
      return;
    }
    if (pathname === '/api/v1/audit/events' && request.method() === 'GET') {
      await route.fulfill({ status: 200, headers, body: JSON.stringify({
        items, nextCursor: null, hasMore: false, snapshotAt: '2026-07-16T11:00:30Z',
        sourceHealth: [{ source: 'canonical-audit-store', status: 'CURRENT', lagSeconds: 0 }],
        appliedFilters: {
          from: '2026-07-15T11:00:30Z', to: '2026-07-16T11:00:30Z',
          categories: [], eventTypes: [], outcomes: [], severities: [], projectId: null,
        },
      }) });
      return;
    }
    const relatedMatch = pathname.match(/^\/api\/v1\/audit\/events\/([0-9a-f-]+)\/related$/i);
    if (relatedMatch) {
      const selectedId = relatedMatch[1];
      const relatedItems = agentJourney.some((item) => item.eventId === selectedId)
        ? agentJourney.filter((item) => item.eventId !== selectedId).map((item) => ({
          event: item,
          relation: item.eventId === agentRequestId
            ? 'PARENT_CHILD_RUN'
            : item.eventType.includes('approval')
              ? 'APPROVAL_CHAIN'
              : item.eventType.includes('side_effect')
                ? 'CAUSED_BY'
                : 'SAME_EXECUTION',
        }))
        : [];
      await route.fulfill({ status: 200, headers, body: JSON.stringify({ items: relatedItems }) });
      return;
    }
    const detailMatch = pathname.match(/^\/api\/v1\/audit\/events\/([0-9a-f-]+)$/i);
    if (detailMatch) {
      const selected = items.find((item) => item.eventId === detailMatch[1]);
      if (!selected) {
        await route.fulfill({ status: 404, headers, body: JSON.stringify({ code: 'AUDIT_EVENT_NOT_FOUND' }) });
        return;
      }
      const changes = selected.eventId === iamChangeId
        ? [{ field: 'permissions', before: ['PLATFORM_USE'], after: ['PLATFORM_USE', 'AUDIT_VIEW'] }]
        : [];
      const metadata = selected.eventId === iamChangeId
        ? { reason: 'Quarterly access review', evidence: '[REDACTED]' }
        : selected.eventId === deniedLoginId
          ? { clientFingerprint: 'masked:4ab2', authMethod: 'PASSWORD', failureCode: 'INVALID_CREDENTIALS' }
          : { evidenceReference: `trace:${selected.eventId}`, contentIncluded: false };
      await route.fulfill({ status: 200, headers, body: JSON.stringify({
        event: selected,
        changes,
        metadata,
        restrictedFieldsOmitted: selected.eventId === deniedLoginId,
        targetLink: selected.eventId === agentRequestId
          ? {
              kind: 'AGENT_TRAJECTORY',
              label: 'Открыть траекторию агента',
              href: `/ai-agent-testing/trajectories?sessionId=${productSessionId}&executionId=${parentExecutionId}`,
            }
          : null,
      }) });
      return;
    }
    await route.fulfill({ status: 404, headers, body: JSON.stringify({ code: 'E2E_PRODUCT_ROUTE_NOT_FOUND' }) });
  });

  return state;
}

test('E2E-001: anonymous deep link в Аудит переводит в login flow с safe return', async ({ page }) => {
  const state = await installAnonymousAuditMocks(page);
  const deepLink = `/audit?correlationId=correlation-e2e-1&event=${newestId}`;

  await page.goto(deepLink);

  await expect(page).toHaveURL((url) => (
    url.pathname === '/login' && url.searchParams.get('returnTo') === deepLink
  ));
  await expect(page.getByRole('heading', { name: 'С возвращением' })).toBeVisible();
  await expect(page.getByLabel('Логин')).toBeFocused();
  expect(state.auditRequests).toBe(0);
});

test('audit header keeps the chat header height with no title-to-description gap', async ({ page }) => {
  await installAuditMocks(page, 'admin');

  for (const viewport of [
    { width: 1440, height: 900 },
    { width: 390, height: 844 },
  ]) {
    await page.setViewportSize(viewport);
    await page.goto('/audit');

    const header = page.locator('[data-app-page-header="true"]');
    await expect(header).toBeVisible();

    const metrics = await header.evaluate((element) => {
      const headerRect = element.getBoundingClientRect();
      const titleRect = element.querySelector('[data-app-page-header-title="true"]')?.getBoundingClientRect();
      const descriptionRect = element.querySelector('[data-app-page-header-meta="true"]')?.getBoundingClientRect();
      const expectedHeight = Number.parseFloat(
        getComputedStyle(document.documentElement).getPropertyValue('--app-page-header-height'),
      );

      return {
        height: headerRect.height,
        expectedHeight,
        position: getComputedStyle(element).position,
        top: getComputedStyle(element).top,
        titleToDescriptionGap: titleRect && descriptionRect ? descriptionRect.top - titleRect.bottom : null,
        contentFits:
          Boolean(titleRect && descriptionRect)
          && titleRect!.top >= headerRect.top
          && descriptionRect!.bottom <= headerRect.bottom,
      };
    });

    expect(metrics.height).toBe(metrics.expectedHeight);
    expect(metrics.position).toBe('sticky');
    expect(metrics.top).toBe('0px');
    expect(metrics.titleToDescriptionGap).toBeLessThanOrEqual(0.5);
    expect(metrics.contentFits).toBe(true);
  }
});

test('ADMIN расследует snapshot, related и sensitive event без утечки credential', async ({ page }) => {
  const state = await installAuditMocks(page, 'admin');
  await page.goto('/audit');

  await expect(page.getByRole('heading', { name: 'Аудит', exact: true })).toBeVisible();
  await expect(page.getByRole('navigation').getByRole('button', { name: 'Аудит' })).toBeVisible();
  await expect(page.getByRole('button', { name: 'Подтвердить и создать экспорт' })).toHaveCount(0);
  await expect(page.getByText('Полнота данных не подтверждена')).toBeVisible();
  const eventGrid = page.getByRole('grid');
  await expect(eventGrid.getByText('Вход выполнен', { exact: true })).toBeVisible();
  await expect(eventGrid.getByText('Неудачная попытка входа', { exact: true })).toHaveCount(0);
  await expect(page.getByText(/После текущего snapshot появились новые события/)).toBeVisible();

  await page.getByRole('button', { name: 'Показать новые события' }).click();
  await expect(eventGrid.getByText('Неудачная попытка входа', { exact: true })).toBeVisible();
  expect(state.listRequests).toBe(2);

  const opener = page.getByRole('button', { name: 'Открыть событие: Вход выполнен' });
  await opener.click();
  const drawer = page.getByRole('dialog', { name: 'Вход выполнен' });
  await expect(drawer).toBeVisible();
  await expect(drawer.getByRole('button', { name: /Неудачная попытка входа.*Тот же объект/i })).toBeVisible();
  await drawer.getByRole('button', { name: 'Показать чувствительные поля' }).click();

  await expect(page.getByRole('heading', { name: 'Подтвердите действие' })).toBeVisible();
  await page.getByLabel('Текущий пароль').fill('Current-Password!42');
  await page.getByRole('button', { name: 'Подтвердить', exact: true }).click();
  await expect(drawer.getByText(/Чувствительные поля раскрыты после серверной проверки/)).toBeVisible();
  await drawer.getByRole('button', { name: 'Показать' }).click();
  await expect(drawer.getByText('INVALID_CREDENTIALS', { exact: true }).first()).toBeVisible();
  await expect(drawer).not.toContainText('Current-Password!42');
  expect(state.reauthenticationBody).toEqual({ password: 'Current-Password!42' });
  expect(state.reauthenticationCsrf).toBe('audit-e2e-csrf');
  expect(state.sensitiveCsrf).toBe('audit-e2e-csrf');
});

test('E2E-002: rollout оставляет ADMIN nav discoverable, а USER permission закрывает nav, route и direct API', async ({ page }) => {
  await installAuditMocks(page, 'admin', false);
  await page.goto('/audit');
  await expect(page.getByRole('heading', { name: 'Раздел аудита отключён' })).toBeVisible();
  await expect(page.getByRole('navigation').getByRole('button', { name: 'Аудит' })).toBeVisible();
  const disabledDirectApiResult = await page.evaluate(async () => {
    const response = await fetch('/api/v1/audit/events', { cache: 'no-store' });
    return { status: response.status, body: await response.json() as { code?: string } };
  });
  expect(disabledDirectApiResult).toEqual({
    status: 403,
    body: { code: 'AUDIT_ACCESS_DENIED', message: 'Forbidden' },
  });

  await page.unrouteAll({ behavior: 'wait' });
  const userState = await installAuditMocks(page, 'user', true);
  await page.reload();
  await expect(page.getByRole('heading', { name: 'Недостаточно прав' })).toBeVisible();
  await expect(page.getByRole('navigation').getByRole('button', { name: 'Аудит' })).toHaveCount(0);
  await expect(page.getByRole('grid')).toHaveCount(0);
  await expect(page.getByText('Вход выполнен', { exact: true })).toHaveCount(0);

  const directApiResult = await page.evaluate(async () => {
    const response = await fetch('/api/v1/audit/events', { cache: 'no-store' });
    return { status: response.status, body: await response.json() as { code?: string } };
  });
  expect(directApiResult).toEqual({
    status: 403,
    body: { code: 'AUDIT_ACCESS_DENIED', message: 'Forbidden' },
  });
  expect(userState.listRequests).toBe(0);
});

test('E2E-005: server-authorized deep link открывает разрешённую trajectory', async ({ page }) => {
  const state = await installProductJourneyMocks(page);
  await page.goto(`/audit?event=${agentRequestId}`);

  const drawer = page.getByRole('dialog', { name: 'Запуск агента запрошен' });
  await expect(drawer).toBeVisible();
  await expect(drawer.getByText(productRunId, { exact: true })).toBeVisible();
  await drawer.getByRole('link', { name: 'Открыть траекторию агента' }).click();
  await expect(page).toHaveURL((url) => (
    url.pathname === '/ai-agent-testing/trajectories'
    && url.searchParams.get('sessionId') === productSessionId
    && url.searchParams.get('executionId') === parentExecutionId
  ));
  await expect.poll(() => state.trajectoryRequests.at(-1)).toBe(productSessionId);
  await expect(page.getByRole('heading', { name: 'Записи выполнения агента' })).toBeVisible();
});

test('E2E-006: browser refresh восстанавливает URL filters и открытую detail', async ({ page }) => {
  const state = await installAuditMocks(page, 'admin');
  const deepLink = `/audit?category=SECURITY_ACCESS&severity=WARNING&correlationId=correlation-e2e-1&event=${newestId}`;
  await page.goto(deepLink);

  const drawer = page.getByRole('dialog', { name: 'Вход выполнен' });
  await expect(drawer).toBeVisible();
  await expect(page.getByLabel('Категория')).toHaveValue('SECURITY_ACCESS');
  await expect(page.getByLabel('Важность')).toHaveValue('WARNING');
  const listRequestsBeforeRefresh = state.listRequests;
  const detailRequestsBeforeRefresh = state.detailRequests.length;

  await page.reload();

  await expect(page).toHaveURL((url) => (
    url.pathname === '/audit'
    && url.searchParams.get('category') === 'SECURITY_ACCESS'
    && url.searchParams.get('severity') === 'WARNING'
    && url.searchParams.get('correlationId') === 'correlation-e2e-1'
    && url.searchParams.get('event') === newestId
  ));
  await expect(page.getByRole('dialog', { name: 'Вход выполнен' })).toBeVisible();
  await expect(page.getByLabel('Категория')).toHaveValue('SECURITY_ACCESS');
  await expect(page.getByLabel('Важность')).toHaveValue('WARNING');
  expect(state.listRequests).toBeGreaterThan(listRequestsBeforeRefresh);
  expect(state.detailRequests.length).toBeGreaterThan(detailRequestsBeforeRefresh);
});

test('CUI-026 regression: обратный локальный период остаётся в форме и не меняет выдачу', async ({ page }) => {
  const state = await installAuditMocks(page, 'admin');
  await page.goto('/audit');
  const grid = page.getByRole('grid');
  await expect(grid.getByText('Вход выполнен', { exact: true })).toBeVisible();

  await page.getByText('Точные фильтры и период', { exact: true }).click();
  await page.getByLabel('От (локальное время)').fill('2026-07-17T12:00');
  await page.getByLabel('До (локальное время)').fill('2026-07-17T11:00');
  await page.getByRole('button', { name: 'Применить фильтры' }).click();

  await expect(page.getByRole('alert')).toContainText('Период должен быть положительным и не длиннее 31 дней.');
  await expect(page.getByLabel('От (локальное время)')).toHaveValue('2026-07-17T12:00');
  await expect(page.getByLabel('До (локальное время)')).toHaveValue('2026-07-17T11:00');
  await expect(grid.getByText('Вход выполнен', { exact: true })).toBeVisible();
  await expect(page).toHaveURL(/\/audit$/);
  expect(state.listRequests).toBe(1);
});

test('E2E-007: source degradation явно предупреждает о неполной выдаче', async ({ page }) => {
  await installAuditMocks(page, 'admin', true, false, true, 'DEGRADED');
  await page.goto('/audit');

  const warning = page.getByText('Результаты могут быть неполными', { exact: false }).first();
  await expect(warning).toBeVisible();
  await page.getByRole('button', { name: 'Подробнее' }).click();
  const sourceDrawer = page.getByRole('dialog', { name: 'Технические сведения об источниках аудита' });
  await expect(sourceDrawer).toContainText('producer-runtime-completeness');
  await expect(sourceDrawer).toContainText('Задержка 37 с');
});

test('drawer удерживает focus, закрывается Escape и работает как mobile full-screen dialog', async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await installAuditMocks(page, 'admin');
  await page.goto('/audit');

  const opener = page.getByRole('button', { name: 'Открыть событие: Вход выполнен' });
  await opener.click();
  const drawer = page.getByRole('dialog', { name: 'Вход выполнен' });
  await expect(drawer).toBeVisible();
  await expect(drawer).toHaveCSS('width', '390px');
  await expect(page.getByRole('button', { name: 'Закрыть детали' })).toBeFocused();

  const unnamedControls = await drawer.locator('button, input, select, textarea, a[href]').evaluateAll((controls) => (
    controls.filter((control) => {
      const element = control as HTMLElement;
      const label = element.getAttribute('aria-label') || element.getAttribute('title') || element.textContent?.trim();
      return !label;
    }).length
  ));
  expect(unnamedControls).toBe(0);
  expect(await page.locator('[id]').evaluateAll((nodes) => {
    const ids = nodes.map((node) => node.id).filter(Boolean);
    return ids.length - new Set(ids).size;
  })).toBe(0);
  await expectNoBlockingAxeViolations(page);

  await page.keyboard.press('Shift+Tab');
  await expect(drawer.locator(':focus')).toHaveCount(1);
  await page.keyboard.press('Tab');
  await expect(page.getByRole('button', { name: 'Закрыть детали' })).toBeFocused();

  await page.keyboard.press('Escape');
  await expect(drawer).toHaveCount(0);
  await expect(opener).toBeFocused();
});

test('UI-013: axe не находит critical/serious violations в обязательных Audit states', async ({ page }) => {
  await test.step('обычный список', async () => {
    await installAuditMocks(page, 'admin');
    await page.goto('/audit');
    await expect(page.getByRole('heading', { name: 'Аудит', exact: true })).toBeVisible();
    await expect(page.getByRole('grid')).toBeVisible();
    await expectNoBlockingAxeViolations(page);
  });

  await test.step('detail drawer', async () => {
    await page.getByRole('button', { name: 'Открыть событие: Вход выполнен' }).click();
    await expect(page.getByRole('dialog', { name: 'Вход выполнен' })).toBeVisible();
    await expectNoBlockingAxeViolations(page);
  });

  await test.step('rollout disabled', async () => {
    await page.unrouteAll({ behavior: 'wait' });
    await installAuditMocks(page, 'admin', false);
    await page.goto('/audit');
    await expect(page.getByRole('heading', { name: 'Раздел аудита отключён' })).toBeVisible();
    await expectNoBlockingAxeViolations(page);
  });

  await test.step('access denied', async () => {
    await page.unrouteAll({ behavior: 'wait' });
    await installAuditMocks(page, 'user', true);
    await page.goto('/audit');
    await expect(page.getByRole('heading', { name: 'Недостаточно прав' })).toBeVisible();
    await expectNoBlockingAxeViolations(page);
  });

  await test.step('degraded source', async () => {
    await page.unrouteAll({ behavior: 'wait' });
    await installAuditMocks(page, 'admin', true, false, true, 'DEGRADED');
    await page.goto('/audit');
    await expect(page.getByText('Результаты могут быть неполными', { exact: false }).first()).toBeVisible();
    await expectNoBlockingAxeViolations(page);
  });

  await test.step('export confirmation', async () => {
    await page.unrouteAll({ behavior: 'wait' });
    await installAuditMocks(page, 'admin', true, true);
    await page.goto('/audit');
    await page.getByRole('button', { name: /Экспорт текущей выборки/ }).click();
    await page.getByRole('button', { name: 'Подтвердить и создать экспорт' }).click();
    const confirmation = page.getByRole('dialog', { name: 'Подтвердите действие' });
    await expect(confirmation).toBeVisible();
    await confirmation.evaluate(async (element) => {
      // Fluent can cancel an outgoing motion while the confirmation dialog is
      // entering. A cancelled animation is already settled for axe purposes.
      await Promise.allSettled(element.getAnimations({ subtree: true }).map((animation) => animation.finished));
    });
    await expectNoBlockingAxeViolations(page);
  });
});

test('E2E-EXP-001: export применяет server filters, reauth, polling и одноразовое скачивание с trail', async ({ page }) => {
  const state = await installAuditMocks(page, 'admin', true, true);
  await page.goto('/audit?from=2026-07-15T10%3A00%3A00.000Z&to=2026-07-16T10%3A00%3A00.000Z&category=SECURITY_ACCESS');

  await page.getByRole('button', { name: /Экспорт текущей выборки/ }).click();
  await page.getByRole('button', { name: 'Подтвердить и создать экспорт' }).click();
  await page.getByLabel('Текущий пароль').fill('Export-Current-Password!42');
  await page.getByRole('button', { name: 'Подтвердить', exact: true }).click();
  const exportPanel = page.getByRole('region', { name: 'Экспорт аудита' });
  await expect(exportPanel.getByText('Готов к скачиванию', { exact: true })).toBeVisible();
  await expect(exportPanel).toContainText('1');

  expect(state.exportCreateCsrf).toBe('audit-e2e-csrf');
  expect(state.exportCreateBody).toMatchObject({
    format: 'CSV',
    timezone: expect.any(String),
    filters: {
      from: '2026-07-15T10:00:00.000Z',
      to: '2026-07-16T10:00:00.000Z',
      categories: ['SECURITY_ACCESS'],
    },
  });
  expect(state.exportStatusRequests).toBeGreaterThan(0);

  await exportPanel.getByRole('button', { name: 'Скачать один раз' }).click();
  await page.getByLabel('Текущий пароль').fill('Export-Current-Password!42');
  const downloadPromise = page.waitForEvent('download');
  await page.getByRole('button', { name: 'Подтвердить', exact: true }).click();
  const download = await downloadPromise;
  expect(download.suggestedFilename()).toBe(`audit-${exportJobId}.csv`);
  const stream = await download.createReadStream();
  let downloadedCsv = '';
  for await (const chunk of stream) downloadedCsv += chunk.toString();
  expect(downloadedCsv).toContain(`${newestId},auth.login.succeeded`);
  expect(downloadedCsv).not.toContain(relatedId);

  await expect(exportPanel.getByText('Скачан и отозван', { exact: true })).toBeVisible();
  expect(state.reauthenticationCount).toBe(2);
  expect(state.exportDownloadToken).toBe(exportToken);
  expect(state.exportDownloadUrl).not.toContain(exportToken);
  expect(await page.evaluate((token) => ({
    url: location.href.includes(token),
    local: Object.values(localStorage).some((value) => value.includes(token)),
    session: Object.values(sessionStorage).some((value) => value.includes(token)),
    dom: document.body.textContent?.includes(token) || false,
  }), exportToken)).toEqual({ url: false, local: false, session: false, dom: false });

  await page.getByRole('button', { name: 'Обновить выдачу' }).click();
  const grid = page.getByRole('grid');
  await expect(grid.getByText('Экспорт аудита запрошен', { exact: true })).toBeVisible();
  await expect(grid.getByText('Экспорт аудита завершён', { exact: true })).toBeVisible();
  await expect(grid.getByText('Экспорт аудита скачан', { exact: true })).toBeVisible();
});

test('E2E-EXP-002: export без sensitive permission не раскрывает restricted fields', async ({ page }) => {
  const restrictedPrompt = 'RAW_PROMPT_MUST_NEVER_REACH_BROWSER';
  const restrictedCredential = 'ATTEMPTED_CREDENTIAL_MUST_NEVER_REACH_BROWSER';
  const auditResponses: string[] = [];
  page.on('response', async (response) => {
    if (!response.url().includes('/api/v1/audit/')) return;
    try { auditResponses.push(await response.text()); } catch { /* binary/download response may be unavailable */ }
  });
  await installAuditMocks(page, 'admin', true, true, false);
  await page.goto('/audit');

  await page.getByRole('button', { name: 'Открыть событие: Вход выполнен' }).click();
  const drawer = page.getByRole('dialog', { name: 'Вход выполнен' });
  await expect(drawer.getByText('Часть полей скрыта')).toBeVisible();
  await expect(drawer.getByRole('button', { name: 'Показать чувствительные поля' })).toHaveCount(0);
  await drawer.getByRole('button', { name: 'Показать' }).click();
  await expect(drawer).not.toContainText(restrictedPrompt);
  await expect(drawer).not.toContainText(restrictedCredential);
  await page.keyboard.press('Escape');

  await page.getByRole('button', { name: /Экспорт текущей выборки/ }).click();
  await page.getByRole('button', { name: 'Подтвердить и создать экспорт' }).click();
  await page.getByLabel('Текущий пароль').fill('Export-Without-Sensitive!42');
  await page.getByRole('button', { name: 'Подтвердить', exact: true }).click();
  const exportPanel = page.getByRole('region', { name: 'Экспорт аудита' });
  await expect(exportPanel.getByText('Готов к скачиванию', { exact: true })).toBeVisible();
  await exportPanel.getByRole('button', { name: 'Скачать один раз' }).click();
  await page.getByLabel('Текущий пароль').fill('Export-Without-Sensitive!42');
  const downloadPromise = page.waitForEvent('download');
  await page.getByRole('button', { name: 'Подтвердить', exact: true }).click();
  const download = await downloadPromise;
  const stream = await download.createReadStream();
  let content = '';
  for await (const chunk of stream) content += chunk.toString();
  expect(content).not.toContain(restrictedPrompt);
  expect(content).not.toContain(restrictedCredential);
  expect(auditResponses.join('\n')).not.toContain(restrictedPrompt);
  expect(auditResponses.join('\n')).not.toContain(restrictedCredential);
  await expect(page.locator('body')).not.toContainText(restrictedPrompt);
  await expect(page.locator('body')).not.toContainText(restrictedCredential);
});

test('E2E-EXP-003: revoked export permission блокирует готовый artifact', async ({ page }) => {
  const state = await installAuditMocks(page, 'admin', true, true);
  let downloadStarted = false;
  page.on('download', () => { downloadStarted = true; });
  await page.goto('/audit');

  await page.getByRole('button', { name: /Экспорт текущей выборки/ }).click();
  await page.getByRole('button', { name: 'Подтвердить и создать экспорт' }).click();
  await page.getByLabel('Текущий пароль').fill('Export-Before-Revoke!42');
  await page.getByRole('button', { name: 'Подтвердить', exact: true }).click();
  const exportPanel = page.getByRole('region', { name: 'Экспорт аудита' });
  await expect(exportPanel.getByText('Готов к скачиванию', { exact: true })).toBeVisible();
  state.exportRevoked = true;

  await exportPanel.getByRole('button', { name: 'Скачать один раз' }).click();
  await page.getByLabel('Текущий пароль').fill('Export-After-Revoke!42');
  await page.getByRole('button', { name: 'Подтвердить', exact: true }).click();
  await expect(exportPanel.getByRole('alert')).toContainText('Право AUDIT_EXPORT было отозвано');
  expect(downloadStarted).toBe(false);
  expect(state.exportDownloadToken).toBe(exportToken);
  expect(state.exportDownloadUrl).not.toContain(exportToken);
  expect(state.reauthenticationCount).toBe(2);
});

test('E2E-003: ADMIN расследует изменение роли от списка до initiator, target и redacted diff', async ({ page }) => {
  const rawRoleSecret = 'RAW_ROLE_SECRET_MUST_NOT_REACH_BROWSER';
  const responseBodies: string[] = [];
  const responseCaptures: Array<Promise<void>> = [];
  page.on('response', (response) => {
    if (!response.url().includes('/api/v1/audit/')) return;
    responseCaptures.push(response.text().then((body) => { responseBodies.push(body); }).catch(() => undefined));
  });
  await installProductJourneyMocks(page);
  await page.goto('/audit?view=users');

  await page.locator(`[data-event-id="${iamChangeId}"]`).getByRole('button').click();
  const drawer = page.getByRole('dialog', { name: 'Права роли заменены' });
  await expect(drawer).toBeVisible();
  await expect(drawer.getByText('Platform Owner')).toBeVisible();
  await expect(drawer.getByText('Security Admin')).toBeVisible();
  await expect(drawer.getByText('Роль USER')).toBeVisible();
  await expect(drawer.getByText('permissions', { exact: true })).toBeVisible();
  await expect(drawer.getByText(/PLATFORM_USE/).first()).toBeVisible();
  await expect(drawer.getByText(/AUDIT_VIEW/).first()).toBeVisible();
  await expect(drawer.getByText('[REDACTED]', { exact: true })).toBeVisible();
  await Promise.all(responseCaptures);
  await expect(page.locator('body')).not.toContainText(rawRoleSecret);
  expect(responseBodies.join('\n')).not.toContain(rawRoleSecret);
});

test('E2E-004: Security расследует denied login без attempted credential', async ({ page }) => {
  const attemptedCredential = 'ATTEMPTED_PASSWORD_MUST_NOT_REACH_BROWSER';
  const responseBodies: string[] = [];
  const responseCaptures: Array<Promise<void>> = [];
  page.on('response', (response) => {
    if (!response.url().includes('/api/v1/audit/')) return;
    responseCaptures.push(response.text().then((body) => { responseBodies.push(body); }).catch(() => undefined));
  });
  await installProductJourneyMocks(page);
  await page.goto('/audit?view=security');

  await page.locator(`[data-event-id="${deniedLoginId}"]`).getByRole('button').click();
  const drawer = page.getByRole('dialog', { name: 'Неудачная попытка входа' });
  await expect(drawer.getByText('INVALID_CREDENTIALS', { exact: true }).first()).toBeVisible();
  await expect(drawer.getByText('Authentication gateway')).toBeVisible();
  await expect(drawer.getByText('Masked login attempt')).toBeVisible();
  await expect(drawer.getByText('masked:4ab2', { exact: true })).toBeVisible();
  await Promise.all(responseCaptures);
  await expect(page.locator('body')).not.toContainText(attemptedCredential);
  expect(responseBodies.join('\n')).not.toContain(attemptedCredential);
});

test('E2E-AGT-001: user → parent → child → approval → side effect → outcome сохраняет responsibility chain', async ({ page }) => {
  const rawPrompt = 'RAW_AGENT_PROMPT_MUST_NOT_REACH_BROWSER';
  const rawToolPayload = 'RAW_TOOL_PAYLOAD_MUST_NOT_REACH_BROWSER';
  const responseBodies: string[] = [];
  const responseCaptures: Array<Promise<void>> = [];
  page.on('response', (response) => {
    if (!response.url().includes('/api/v1/audit/')) return;
    responseCaptures.push(response.text().then((body) => { responseBodies.push(body); }).catch(() => undefined));
  });
  await installProductJourneyMocks(page);
  await page.goto('/audit?view=agents');

  await page.locator(`[data-event-id="${agentDelegationId}"]`).getByRole('button').click();
  let drawer = page.getByRole('dialog', { name: 'Делегирование начато' });
  await expect(drawer.getByText('QA Lead')).toBeVisible();
  await expect(drawer.getByText('Child Specialist')).toBeVisible();
  await expect(drawer.getByText('Parent Orchestrator')).toBeVisible();
  await expect(drawer.getByText(childRunId, { exact: true })).toBeVisible();
  await expect(drawer.getByText(childExecutionId, { exact: true })).toBeVisible();
  await expect(drawer.getByText(productRunId, { exact: true })).toBeVisible();
  await expect(drawer.getByRole('button', { name: /Запуск агента запрошен.*Родительский или дочерний запуск/i })).toBeVisible();
  await expect(drawer.getByRole('button', { name: /Запрошено подтверждение.*Цепочка подтверждения/i })).toBeVisible();
  await expect(drawer.getByRole('button', { name: /Действие подтверждено.*Цепочка подтверждения/i })).toBeVisible();
  await expect(drawer.getByRole('button', { name: /Внешнее действие выполнено.*Причинная связь/i })).toBeVisible();
  await expect(drawer.getByRole('button', { name: /Запуск агента завершён.*То же выполнение/i })).toBeVisible();

  await drawer.getByRole('button', { name: /Действие подтверждено.*Цепочка подтверждения/i }).click();
  drawer = page.getByRole('dialog', { name: 'Действие подтверждено' });
  await expect(drawer.getByText('Release Approver')).toBeVisible();
  await expect(drawer.getByText('QA Lead')).toBeVisible();
  await expect(drawer.getByText('Child Specialist')).toBeVisible();
  await Promise.all(responseCaptures);
  await expect(page.locator('body')).not.toContainText(rawPrompt);
  await expect(page.locator('body')).not.toContainText(rawToolPayload);
  expect(responseBodies.join('\n')).not.toContain(rawPrompt);
  expect(responseBodies.join('\n')).not.toContain(rawToolPayload);
});

test('E2E-AGT-002: scheduler → agent показывает SYSTEM initiator отдельно от effective actor', async ({ page }) => {
  await installProductJourneyMocks(page);
  await page.goto('/audit?view=agents');

  await page.locator(`[data-event-id="${schedulerRunId}"]`).getByRole('button').click();
  const drawer = page.getByRole('dialog', { name: 'Запуск агента начат' });
  await expect(drawer.getByText('Nightly Scheduler')).toBeVisible();
  await expect(drawer.getByText('Система · nightly-scheduler')).toBeVisible();
  await expect(drawer.getByText('Scheduled Agent')).toBeVisible();
  await expect(drawer.getByText('Агент · scheduled-agent')).toBeVisible();
});
