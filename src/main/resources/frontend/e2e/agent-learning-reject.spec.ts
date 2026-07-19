import { expect, test } from '@playwright/test';
import type { Page } from '@playwright/test';
import { installAuthenticatedSessionMock } from './fixtures/auth-session-mock';

const jsonHeaders = {
  'content-type': 'application/json; charset=utf-8',
};

const baseCandidate = {
  id: 'candidate-reject-1',
  candidateType: 'SKILL_PATCH',
  status: 'EVALUATED',
  gateVerdict: 'PASSED',
  tenantId: 'tenant-1',
  projectId: '11111111-1111-1111-1111-111111111111',
  workspaceId: 'workspace',
  sessionId: '22222222-2222-2222-2222-222222222222',
  sourceProposalId: 'proposal-reject-1',
  sourceTrajectoryId: 'trajectory-reject-1',
  sourceExecutionId: '33333333-3333-3333-3333-333333333333',
  sourceAgent: 'agent-skill-curator',
  targetRef: 'skill-reject-1',
  runtimeModeId: 'AGENT_DEFAULT',
  summary: 'Кандидат для отклонения',
  rationale: 'Replay показал риск без достаточного evidence.',
  patchRedacted: true,
  riskRedacted: true,
  promotedRef: null,
  rollbackRef: null,
  createdAt: '2026-07-03T07:30:00Z',
  updatedAt: '2026-07-03T07:35:00Z',
  decidedAt: null,
  decidedBy: null,
  decisionReason: null,
};

const evaluation = {
  id: 'evaluation-reject-1',
  candidateId: baseCandidate.id,
  status: 'PASSED',
  gateVerdict: 'PASSED',
  trajectorySetId: 'source:trajectory-reject-1',
  baselineVersionRef: 'skillVersion:old',
  candidateVersionRef: `candidate:${baseCandidate.id}`,
  scoreBefore: 0.72,
  scoreAfter: 0.81,
  scoreDelta: 0.09,
  hardFailures: [],
  softFindings: ['scope_expansion_requires_review'],
  summaryRedacted: true,
  createdAt: '2026-07-03T07:36:00Z',
  finishedAt: '2026-07-03T07:36:02Z',
};

const learningDiagnostics = {
  enabled: true,
  candidatesEnabled: true,
  evaluationRequiredForPromotion: true,
  canaryEnabled: false,
  autoPromotionEnabled: false,
  rolloutStage: 'MANUAL_PROMOTION',
  maxEvaluationTrajectories: 12,
  minimumEvidenceTrajectories: 3,
  minimumScoreDelta: 0.04,
  candidatesByStatus: {
    EVALUATED: 1,
  },
  candidatesByType: {
    SKILL_PATCH: 1,
  },
  gateVerdicts: {
    PASSED: 1,
  },
  eventsByType: {
    EVALUATION_COMPLETED: 1,
  },
  killSwitches: [
    'app.agent-learning.canary-enabled=false',
    'app.agent-learning.auto-promotion-enabled=false',
  ],
  alerts: [],
  generatedAt: '2026-07-03T07:37:00Z',
};

async function installRejectMocks(page: Page, state: { reject: number; body?: unknown }) {
  let candidate = { ...baseCandidate };

  await page.route('**/api/v1/**', async (route) => {
    const url = new URL(route.request().url());
    if (url.pathname === '/api/v1/system/metrics') {
      await route.fulfill({
        status: 200,
        headers: jsonHeaders,
        body: JSON.stringify({
          cpuUsage: 18.5,
          memory: { usedMb: 4096, totalMb: 16384, usagePercent: 25 },
          gpu: null,
        }),
      });
      return;
    }
    await route.fulfill({
      status: 200,
      headers: jsonHeaders,
      body: route.request().method() === 'GET' ? '[]' : '{}',
    });
  });

  await page.route('**/api/v1/orchestrator/agent-runtime/learning/**', async (route) => {
    const request = route.request();
    const url = new URL(request.url());
    const path = url.pathname.replace('/api/v1/orchestrator/agent-runtime/learning', '');

    if (request.method() === 'GET' && path === '/diagnostics') {
      await route.fulfill({ status: 200, headers: jsonHeaders, body: JSON.stringify(learningDiagnostics) });
      return;
    }
    if (request.method() === 'GET' && path === '/candidates') {
      await route.fulfill({ status: 200, headers: jsonHeaders, body: JSON.stringify([candidate]) });
      return;
    }
    if (request.method() === 'GET' && path === `/candidates/${baseCandidate.id}`) {
      await route.fulfill({ status: 200, headers: jsonHeaders, body: JSON.stringify(candidate) });
      return;
    }
    if (request.method() === 'GET' && path === `/candidates/${baseCandidate.id}/details`) {
      await route.fulfill({
        status: 200,
        headers: jsonHeaders,
        body: JSON.stringify({
          candidate,
          patchPreview: { content: '[скрыто]', evidenceRefs: ['trajectory:reject', 'trace:0'] },
          riskPreview: { scopeExpansion: true, runtimeModeFingerprint: '' },
          evaluationSummary: { scoreDelta: 0.09 },
          evidenceRefs: ['trajectory:reject', 'trace:0'],
          warnings: ['scope_expansion_requires_review'],
        }),
      });
      return;
    }
    if (request.method() === 'GET' && path === `/candidates/${baseCandidate.id}/evaluations`) {
      await route.fulfill({ status: 200, headers: jsonHeaders, body: JSON.stringify([evaluation]) });
      return;
    }
    if (request.method() === 'GET' && path === `/candidates/${baseCandidate.id}/events`) {
      await route.fulfill({
        status: 200,
        headers: jsonHeaders,
        body: JSON.stringify([
          {
            id: candidate.status === 'REJECTED' ? 'event-rejected-1' : 'event-evaluated-1',
            candidateId: baseCandidate.id,
            evaluationRunId: evaluation.id,
            eventType: candidate.status === 'REJECTED' ? 'candidate_rejected' : 'evaluation_completed',
            actor: candidate.status === 'REJECTED' ? candidate.decidedBy : 'agent-learning',
            detailsRedacted: true,
            createdAt: '2026-07-03T07:36:03Z',
          },
        ]),
      });
      return;
    }
    if (request.method() === 'POST' && path === `/candidates/${baseCandidate.id}/reject`) {
      state.reject += 1;
      state.body = request.postDataJSON();
      candidate = {
        ...candidate,
        status: 'REJECTED',
        decidedAt: '2026-07-03T07:42:00Z',
        decidedBy: 'svedentsov@gmail.com',
        decisionReason: 'Риск выше пользы',
      };
      await route.fulfill({ status: 200, headers: jsonHeaders, body: JSON.stringify(candidate) });
      return;
    }

    await route.fulfill({ status: 404, headers: jsonHeaders, body: JSON.stringify({ message: `No mock route for ${path}` }) });
  });
  await installAuthenticatedSessionMock(page);
}

test.describe('Agent Learning reject workflow', () => {
  test('rejects selected candidate with reviewer reason and refreshed Russian status', async ({ page }) => {
    const state = { reject: 0, body: undefined as unknown };
    await installRejectMocks(page, state);

    await page.goto('/agent-learning');

    await expect(page.getByRole('heading', { name: 'Контур оценки' })).toBeVisible();
    await expect(page.getByRole('region', { name: 'Контур эксплуатации' })).toBeVisible();
    await expect(page.getByText('Ручное продвижение')).toBeVisible();
    await expect(page.getByRole('heading', { name: 'Кандидат для отклонения' })).toBeVisible();
    await expect(page.getByText('scope_expansion_requires_review')).toBeVisible();

    await page.getByRole('button', { name: 'Отклонить' }).click();
    await expect(page.getByLabel('Причина отклонения')).toBeVisible();
    await page.getByRole('button', { name: 'Отклонить кандидата' }).click();
    await expect(page.getByText('Укажите причину действия')).toBeVisible();

    await page.getByLabel('Причина отклонения').fill('Риск выше пользы');
    await page.getByRole('button', { name: 'Отклонить кандидата' }).click();

    await expect.poll(() => state.reject).toBe(1);
    expect(state.body).toEqual({
      actor: 'svedentsov@gmail.com',
      reason: 'Риск выше пользы',
    });
    await expect(page.getByText('Отклонен').first()).toBeVisible();
    const auditSection = page.locator('section').filter({ has: page.getByRole('heading', { name: 'События аудита' }) });
    await expect(auditSection.getByText('Кандидат отклонен')).toBeVisible();
    await expect(page.getByText('Риск выше пользы')).toBeVisible();

    const overflow = await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth);
    expect(overflow).toBeLessThanOrEqual(1);
  });
});
