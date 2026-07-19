import { expect, test } from '@playwright/test';
import type { Page, TestInfo } from '@playwright/test';
import { installAuthenticatedSessionMock } from './fixtures/auth-session-mock';

const jsonHeaders = {
  'content-type': 'application/json; charset=utf-8',
};

const candidate = {
  id: 'candidate-1',
  candidateType: 'SKILL_PATCH',
  status: 'EVALUATED',
  gateVerdict: 'PASSED',
  tenantId: 'tenant-1',
  projectId: '11111111-1111-1111-1111-111111111111',
  workspaceId: 'workspace',
  sessionId: '22222222-2222-2222-2222-222222222222',
  sourceProposalId: 'proposal-1',
  sourceTrajectoryId: 'trajectory-1',
  sourceExecutionId: '33333333-3333-3333-3333-333333333333',
  sourceAgent: 'agent-skill-curator',
  targetRef: 'skill-1',
  runtimeModeId: 'AGENT_DEFAULT',
  summary: 'Improve reusable test design skill',
  rationale: 'Replay shows stronger evidence handling.',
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
  id: 'evaluation-1',
  candidateId: 'candidate-1',
  status: 'PASSED',
  gateVerdict: 'PASSED',
  trajectorySetId: 'source:trajectory-1',
  baselineVersionRef: 'skillVersion:old',
  candidateVersionRef: 'candidate:candidate-1',
  scoreBefore: 0.72,
  scoreAfter: 0.81,
  scoreDelta: 0.09,
  hardFailures: [],
  softFindings: ['small_evidence_set:1'],
  summaryRedacted: true,
  createdAt: '2026-07-03T07:36:00Z',
  finishedAt: '2026-07-03T07:36:02Z',
};

const event = {
  id: 'event-1',
  candidateId: 'candidate-1',
  evaluationRunId: 'evaluation-1',
  eventType: 'evaluation_completed',
  actor: 'agent-learning',
  detailsRedacted: true,
  createdAt: '2026-07-03T07:36:03Z',
};

const candidateDetails = {
  candidate,
  patchPreview: {
    content: '[скрыто]',
    evidenceRefs: ['trajectory:1', 'trace:0'],
  },
  riskPreview: {
    scopeExpansion: true,
    runtimeModeFingerprint: '',
  },
  evaluationSummary: {
    scoreDelta: 0.09,
  },
  evidenceRefs: ['trajectory:1', 'trace:0'],
  warnings: ['missing_runtime_mode_fingerprint', 'scope_expansion_requires_review'],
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
    BLOCKED: 1,
  },
  candidatesByType: {
    SKILL_PATCH: 1,
  },
  gateVerdicts: {
    PASSED: 1,
    BLOCKED: 1,
  },
  eventsByType: {
    EVALUATION_COMPLETED: 1,
    CANDIDATE_ROLLED_BACK: 1,
  },
  killSwitches: [
    'app.agent-learning.canary-enabled=false',
    'app.agent-learning.auto-promotion-enabled=false',
  ],
  alerts: [
    {
      code: 'blocked_candidates_present',
      severity: 'warning',
      message: 'Blocked candidates are present.',
    },
    {
      code: 'rollback_events_present',
      severity: 'critical',
      message: 'Rollback events are present.',
    },
  ],
  generatedAt: '2026-07-03T07:37:00Z',
};

async function installLearningMocks(page: Page, counters: { evaluate: number; promote: number }) {
  await page.route('**/api/v1/**', async (route) => {
    const url = new URL(route.request().url());
    if (url.pathname === '/api/v1/system/metrics') {
      await route.fulfill({
        status: 200,
        headers: jsonHeaders,
        body: JSON.stringify({
          cpuUsage: 24.2,
          memory: { usedMb: 4096, totalMb: 16384, usagePercent: 25 },
          gpu: null,
        }),
      });
      return;
    }
    await route.fulfill({ status: 200, headers: jsonHeaders, body: route.request().method() === 'GET' ? '[]' : '{}' });
  });

  await page.route('**/api/v1/orchestrator/agent-runtime/learning/**', async (route) => {
    const url = new URL(route.request().url());
    const path = url.pathname.replace('/api/v1/orchestrator/agent-runtime/learning', '');
    if (path === '/diagnostics') {
      await route.fulfill({ status: 200, headers: jsonHeaders, body: JSON.stringify(learningDiagnostics) });
      return;
    }
    if (path === '/candidates') {
      await route.fulfill({ status: 200, headers: jsonHeaders, body: JSON.stringify([candidate]) });
      return;
    }
    if (path === '/candidates/candidate-1/evaluations') {
      await route.fulfill({ status: 200, headers: jsonHeaders, body: JSON.stringify([evaluation]) });
      return;
    }
    if (path === '/candidates/candidate-1/events') {
      await route.fulfill({ status: 200, headers: jsonHeaders, body: JSON.stringify([event]) });
      return;
    }
    if (path === '/candidates/candidate-1/details') {
      await route.fulfill({ status: 200, headers: jsonHeaders, body: JSON.stringify(candidateDetails) });
      return;
    }
    if (path === '/candidates/candidate-1/evaluate') {
      counters.evaluate += 1;
      await route.fulfill({ status: 200, headers: jsonHeaders, body: JSON.stringify(evaluation) });
      return;
    }
    if (path === '/candidates/candidate-1/promote') {
      counters.promote += 1;
      await route.fulfill({
        status: 200,
        headers: jsonHeaders,
        body: JSON.stringify({
          candidateId: 'candidate-1',
          status: 'PROMOTED',
          promotedRef: 'skillVersion:new',
          rollbackRef: 'skillVersion:old',
          auditEventId: 'event-2',
          createdAt: '2026-07-03T07:40:00Z',
        }),
      });
      return;
    }
    await route.fulfill({ status: 200, headers: jsonHeaders, body: JSON.stringify({}) });
  });
  await installAuthenticatedSessionMock(page);
}

test.describe('Agent Learning UI', () => {
  test('desktop page evaluates and promotes selected candidate', async ({ page }, testInfo) => {
    const diagnostics = collectBrowserDiagnostics(page);
    const counters = { evaluate: 0, promote: 0 };
    await installLearningMocks(page, counters);
    await page.goto('/agent-learning');

    try {
      await expect(page.getByRole('heading', { name: 'Контур оценки' })).toBeVisible();
      await expect(page.getByText('Improve reusable test design skill').first()).toBeVisible();
      await expect(page.getByText('source:trajectory-1')).toBeVisible();
      await expect(page.getByText('small_evidence_set:1')).toBeVisible();
      await expect(page.getByRole('region', { name: 'Контур эксплуатации' })).toBeVisible();
      await expect(page.getByText('Ручное продвижение')).toBeVisible();
      await expect(page.getByText('app.agent-learning.canary-enabled=false')).toBeVisible();
      await expect(page.getByText('Есть заблокированные кандидаты или вердикты проверки. Нужен разбор перед расширением развертывания.')).toBeVisible();
      await expect(page.getByText('Безопасный предпросмотр')).toBeVisible();
      await expect(page.getByText('[скрыто]')).toBeVisible();

      await page.getByRole('button', { name: 'Оценить' }).click();
      await expect.poll(() => counters.evaluate).toBe(1);

      await page.getByRole('button', { name: 'Продвинуть' }).click();
      await page.getByLabel('Причина продвижения').fill('продвижение после успешного повторного запуска');
      await page.getByRole('button', { name: 'Продвинуть кандидата' }).click();
      await expect.poll(() => counters.promote).toBe(1);
    } catch (error) {
      await attachBrowserDiagnostics(page, testInfo, diagnostics.messages);
      throw error;
    } finally {
      diagnostics.dispose();
    }
  });

  test('mobile page keeps controls reachable without horizontal overflow', async ({ page }, testInfo) => {
    const diagnostics = collectBrowserDiagnostics(page);
    const counters = { evaluate: 0, promote: 0 };
    await installLearningMocks(page, counters);
    await page.setViewportSize({ width: 390, height: 844 });
    await page.goto('/agent-learning');

    try {
      await expect(page.getByText('Improve reusable test design skill').first()).toBeVisible();
      await expect(page.getByRole('region', { name: 'Контур эксплуатации' })).toBeVisible();
      await expect(page.getByRole('button', { name: 'Оценить' })).toBeVisible();
      await expect(page.getByRole('button', { name: 'Продвинуть' })).toBeVisible();
      const overflow = await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth);
      expect(overflow).toBeLessThanOrEqual(1);
    } catch (error) {
      await attachBrowserDiagnostics(page, testInfo, diagnostics.messages);
      throw error;
    } finally {
      diagnostics.dispose();
    }
  });
});

function collectBrowserDiagnostics(page: Page) {
  const messages: string[] = [];
  const onConsole = (message: Parameters<Page['on']>[1]) => {
    if (['error', 'warning'].includes(message.type())) {
      messages.push(`[console:${message.type()}] ${message.text()}`);
    }
  };
  const onPageError = (error: Error) => {
    messages.push(`[pageerror] ${error.message}`);
  };
  const onRequestFailed = (request: Parameters<Page['on']>[1]) => {
    messages.push(`[requestfailed] ${request.method()} ${request.url()} ${request.failure()?.errorText ?? ''}`);
  };
  page.on('console', onConsole);
  page.on('pageerror', onPageError);
  page.on('requestfailed', onRequestFailed);
  return {
    messages,
    dispose: () => {
      page.off('console', onConsole);
      page.off('pageerror', onPageError);
      page.off('requestfailed', onRequestFailed);
    },
  };
}

async function attachBrowserDiagnostics(page: Page, testInfo: TestInfo, messages: string[]) {
  await testInfo.attach('browser-diagnostics', {
    body: messages.join('\n') || 'no browser diagnostics captured',
    contentType: 'text/plain',
  });
  await testInfo.attach('page-html', {
    body: await page.content(),
    contentType: 'text/html',
  });
}
