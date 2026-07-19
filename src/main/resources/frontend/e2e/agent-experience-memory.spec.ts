import { expect, test } from '@playwright/test';
import type { Page, TestInfo } from '@playwright/test';
import { installAuthenticatedSessionMock } from './fixtures/auth-session-mock';

const jsonHeaders = {
  'content-type': 'application/json; charset=utf-8',
};

const diagnostics = {
  enabled: true,
  extractionEnabled: true,
  retrievalEnabled: true,
  curatorEnabled: true,
  recordsByStatus: {
    ACTIVE: 1,
    REVIEW_REQUIRED: 1,
    STALE: 0,
  },
  totalRecords: 2,
  checkedAt: '2026-07-03T08:10:00Z',
};

const record = {
  id: 'memory-1',
  type: 'FAILURE_LESSON',
  status: 'REVIEW_REQUIRED',
  title: 'Checkout retry lesson',
  summary: 'Retries need PSP outage evidence before rollout.',
  lesson: 'Verify PSP retry coverage before promoting checkout regression changes.',
  applicability: ['checkout', 'payment retry'],
  constraints: ['requires fresh PSP telemetry'],
  scope: { projectId: 'qa-agent-platform', runtimeModes: ['agent-default'] },
  evidence: { sourceTrajectoryId: 'trajectory-1', artifactRefs: ['trace:checkout'] },
  confidence: { overall: 0.78, evidenceScore: 0.7 },
  tags: ['checkout', 'retry'],
  metadata: { extracted: true },
  tenantId: 'tenant-1',
  projectId: 'qa-agent-platform',
  repository: 'qa-agent-platform',
  domain: 'payments',
  globalScope: false,
  confidenceOverall: 0.78,
  createdAt: '2026-07-03T08:00:00Z',
  updatedAt: '2026-07-03T08:05:00Z',
  expiresAt: '2026-10-01T08:00:00Z',
};

const event = {
  id: 'event-1',
  recordId: 'memory-1',
  eventType: 'record_created',
  actor: 'agent-experience-memory',
  reason: 'extracted from trajectory',
  createdAt: '2026-07-03T08:01:00Z',
};

const retrieval = {
  records: [{
    recordId: 'memory-1',
    title: 'Checkout retry lesson',
    summary: 'Retries need PSP outage evidence before rollout.',
    lesson: 'Verify PSP retry coverage before promoting checkout regression changes.',
    confidence: 0.78,
    relevance: 0.83,
    citations: ['trajectory:trajectory-1'],
    reasons: ['query_match:retry'],
  }],
  tokenEstimate: 64,
  omitted: [],
};

async function installExperienceMemoryMocks(page: Page, counters: { activate: number; extract: number; retrieve: number }) {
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

  await page.route('**/api/v1/agent-experience-memory/**', async (route) => {
    const url = new URL(route.request().url());
    const path = url.pathname.replace('/api/v1/agent-experience-memory', '');
    if (path === '/diagnostics') {
      await route.fulfill({ status: 200, headers: jsonHeaders, body: JSON.stringify(diagnostics) });
      return;
    }
    if (path === '/records') {
      await route.fulfill({ status: 200, headers: jsonHeaders, body: JSON.stringify([record]) });
      return;
    }
    if (path === '/records/memory-1/events') {
      await route.fulfill({ status: 200, headers: jsonHeaders, body: JSON.stringify([event]) });
      return;
    }
    if (path === '/records/memory-1/activate') {
      counters.activate += 1;
      await route.fulfill({ status: 200, headers: jsonHeaders, body: JSON.stringify({ ...record, status: 'ACTIVE' }) });
      return;
    }
    if (path === '/extract/trajectory/trajectory-2') {
      counters.extract += 1;
      await route.fulfill({ status: 200, headers: jsonHeaders, body: JSON.stringify({ ...record, id: 'memory-2', status: 'DRAFT' }) });
      return;
    }
    if (path === '/retrieve') {
      counters.retrieve += 1;
      await route.fulfill({ status: 200, headers: jsonHeaders, body: JSON.stringify(retrieval) });
      return;
    }
    if (path === '/curator/run') {
      await route.fulfill({ status: 200, headers: jsonHeaders, body: JSON.stringify({ reviewed: 1 }) });
      return;
    }
    await route.fulfill({ status: 200, headers: jsonHeaders, body: JSON.stringify({}) });
  });
  await installAuthenticatedSessionMock(page);
}

test.describe('Agent Experience Memory UI', () => {
  test('desktop page retrieves, activates and extracts memory', async ({ page }, testInfo) => {
    const diagnosticsLog = collectBrowserDiagnostics(page);
    const counters = { activate: 0, extract: 0, retrieve: 0 };
    await installExperienceMemoryMocks(page, counters);
    await page.goto('/agent-experience-memory');

    try {
      await expect(page.getByRole('heading', { name: 'Память опыта' })).toBeVisible();
      await expect(page.getByText('Checkout retry lesson').first()).toBeVisible();
      await expect(page.getByText('Verify PSP retry coverage before promoting checkout regression changes.')).toBeVisible();

      await page.getByRole('button', { name: 'Найти' }).click();
      await expect.poll(() => counters.retrieve).toBe(1);
      await expect(page.getByText('Релевантность 83%')).toBeVisible();
      await expect(page.getByText('query_match:retry')).toBeVisible();

      await page.getByRole('button', { name: 'Активировать' }).click();
      await page.getByLabel('Причина: Активировать').fill('проверка пройдена');
      await page.getByRole('button', { name: 'Активировать' }).last().click();
      await expect.poll(() => counters.activate).toBe(1);

      await page.getByLabel('Траектория').fill('trajectory-2');
      await page.getByRole('button', { name: 'Извлечь' }).click();
      await expect.poll(() => counters.extract).toBe(1);
    } catch (error) {
      await attachBrowserDiagnostics(page, testInfo, diagnosticsLog.messages);
      throw error;
    } finally {
      diagnosticsLog.dispose();
    }
  });

  test('mobile page keeps memory controls reachable without horizontal overflow', async ({ page }, testInfo) => {
    const diagnosticsLog = collectBrowserDiagnostics(page);
    const counters = { activate: 0, extract: 0, retrieve: 0 };
    await installExperienceMemoryMocks(page, counters);
    await page.setViewportSize({ width: 390, height: 844 });
    await page.goto('/agent-experience-memory');

    try {
      await expect(page.getByText('Checkout retry lesson').first()).toBeVisible();
      await expect(page.getByRole('button', { name: 'Найти' })).toBeVisible();
      await expect(page.getByRole('button', { name: 'Активировать' })).toBeVisible();
      const overflow = await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth);
      expect(overflow).toBeLessThanOrEqual(1);
    } catch (error) {
      await attachBrowserDiagnostics(page, testInfo, diagnosticsLog.messages);
      throw error;
    } finally {
      diagnosticsLog.dispose();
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
