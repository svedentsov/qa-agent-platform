import { expect, test } from '@playwright/test';
import type { Page, TestInfo } from '@playwright/test';
import { installAuthenticatedSessionMock } from './fixtures/auth-session-mock';

const jsonHeaders = {
  'content-type': 'application/json; charset=utf-8',
};

const diagnostics = {
  enabled: true,
  backgroundEnabled: true,
  autoProposalEnabled: true,
  writerEnabled: false,
  globalScopeApprovalRequired: true,
  candidatesByStatus: { BLOCKED_BY_SAFETY: 1 },
  proposalsByStatus: { READY_FOR_REVIEW: 1, APPROVED: 0, APPLIED: 0 },
  safetyBlockedTotal: 1,
  duplicateRiskTotal: 1,
  appliedTotal: 0,
  checkedAt: '2026-07-03T00:00:00Z',
};

const proposal = {
  proposalId: 'proposal-1',
  candidateId: 'candidate-1',
  action: 'MERGE',
  targetSkillId: 'skill-1',
  targetSkillVersionId: 'version-1',
  targetSkillSlug: 'test-design-existing',
  title: 'Reusable test design skill',
  summary: 'Evidence-backed checklist extracted from a successful runtime trajectory.',
  proposedSkillMd: '# Reusable test design skill\n\n## When to use\nUse for similar test design work.',
  diff: 'MERGE into test-design-existing\n--- candidate addition',
  status: 'READY_FOR_REVIEW',
  score: {
    usefulness: 0.84,
    safety: 0.95,
    freshness: 0.7,
    reusePotential: 0.81,
    duplicateRisk: 0.28,
    evidenceStrength: 0.74,
    overall: 0.82,
    reasons: ['candidate_has_reusable_procedure'],
  },
  review: {
    decisionStatus: 'READY_FOR_REVIEW',
    actor: '',
    reason: '',
    decidedAt: '1970-01-01T00:00:00Z',
  },
  provenance: {
    createdBy: 'agent-skill-curator',
    createdByAgent: 'agent-skill-curator',
    sourceTraceId: 'trace-1',
    sourceTaskId: 'task-1',
    evidenceArtifactIds: ['trajectory:trace-1', 'task:task-1'],
    modelProvider: '',
    modelName: '',
    runtimeModeId: 'AGENT',
    runtimeModeFingerprint: '',
    createdAt: '2026-07-03T00:00:00Z',
  },
  safety: {
    safeToPropose: true,
    containsSecrets: false,
    containsPii: false,
    promptInjectionRisk: false,
    unsafeShellRisk: false,
    externalIntegrationRisk: false,
    hiddenInstructionRisk: false,
    verdict: 'SAFE_TO_PROPOSE',
    warnings: ['external integration reviewed'],
    blockers: [],
    checkedAt: '2026-07-03T00:00:00Z',
  },
  duplicates: {
    level: 'NEAR',
    targetSkillId: 'skill-1',
    targetSkillSlug: 'test-design-existing',
    similarity: 0.67,
    recommendation: 'merge_with_existing_skill',
    evidence: ["matched skill 'test-design-existing' with similarity 0.67"],
  },
  metadata: {},
  createdAt: '2026-07-03T07:30:00Z',
  updatedAt: '2026-07-03T07:30:00Z',
};

async function installCuratorMocks(page: Page) {
  await page.route('**/api/v1/**', async (route) => {
    const url = new URL(route.request().url());
    if (url.pathname === '/api/v1/system/metrics') {
      await route.fulfill({
        status: 200,
        headers: jsonHeaders,
        body: JSON.stringify({
          cpuUsage: 24.2,
          memory: {
            usedMb: 4096,
            totalMb: 16384,
            usagePercent: 25,
          },
          gpu: null,
        }),
      });
      return;
    }
    await route.fulfill({ status: 200, headers: jsonHeaders, body: route.request().method() === 'GET' ? '[]' : '{}' });
  });
  await page.route('**/api/v1/agent-skill-curator/**', async (route) => {
    const url = new URL(route.request().url());
    const path = url.pathname.replace('/api/v1/agent-skill-curator', '');
    if (path === '/diagnostics') {
      await route.fulfill({ status: 200, headers: jsonHeaders, body: JSON.stringify(diagnostics) });
      return;
    }
    if (path === '/proposals') {
      await route.fulfill({ status: 200, headers: jsonHeaders, body: JSON.stringify([proposal]) });
      return;
    }
    await route.fulfill({ status: 200, headers: jsonHeaders, body: JSON.stringify({}) });
  });
  await installAuthenticatedSessionMock(page);
}

test.describe('Agent Skill Curator UI', () => {
  test.beforeEach(async ({ page }) => {
    await installCuratorMocks(page);
  });

  test('desktop proposal inbox exposes evidence, safety and duplicate context', async ({ page }, testInfo) => {
    const diagnostics = collectBrowserDiagnostics(page);
    await page.goto('/agent-skill-curator');

    try {
      await expect(page.getByRole('heading', { name: 'Входящие предложения' })).toBeVisible();
      await expect(page.getByText('Reusable test design skill').first()).toBeVisible();
      await expect(page.getByText('Безопасно для предложения')).toBeVisible();
      await expect(page.getByRole('heading', { name: 'Доказательства' })).toBeVisible();
      await expect(page.getByText('trajectory:trace-1')).toBeVisible();
      await expect(page.getByText('Объединить с существующим скилом')).toBeVisible();
      await expect(page.getByRole('button', { name: /Применить/i })).toBeDisabled();
    } catch (error) {
      await attachBrowserDiagnostics(page, testInfo, diagnostics.messages);
      throw error;
    } finally {
      diagnostics.dispose();
    }
  });

  test('mobile layout keeps action buttons reachable without horizontal overflow', async ({ page }, testInfo) => {
    const diagnostics = collectBrowserDiagnostics(page);
    await page.setViewportSize({ width: 390, height: 844 });
    await page.goto('/agent-skill-curator');

    try {
      await expect(page.getByText('Reusable test design skill').first()).toBeVisible();
      await expect(page.getByRole('button', { name: /Одобрить/i })).toBeVisible();
      await expect(page.getByRole('button', { name: /Отклонить/i })).toBeVisible();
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
