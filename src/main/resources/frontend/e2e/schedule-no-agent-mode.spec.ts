import { expect, test } from '@playwright/test';
import type { Page } from '@playwright/test';
import { installAuthenticatedSessionMock } from './fixtures/auth-session-mock';

const jsonHeaders = {
  'content-type': 'application/json; charset=utf-8',
};

type RequestBody = Record<string, unknown>;

const stats = {
  totalJobs: 0,
  enabledJobs: 0,
  runningJobs: 0,
  completedToday: 0,
  failedToday: 0,
};

const previewResponse = {
  valid: true,
  timeZone: 'Europe/Moscow',
  errors: [],
  warnings: [
    {
      code: 'llm_skipped',
      severity: 'info',
      message: 'NO_AGENT will execute without waking the LLM runtime.',
    },
  ],
  nextRuns: [
    {
      ordinal: 1,
      scheduledAt: '2026-07-03T21:00:00Z',
      localDateTime: '2026-07-04T00:00:00',
    },
  ],
  executionEstimate: {
    estimatedDurationMs: 30000,
    maxDurationMs: 600000,
  },
  reliability: {
    maxRetries: 3,
    timeoutMs: 600000,
    enabled: true,
  },
};

async function installScheduleMocks(
  page: Page,
  captured: { previewRequests: RequestBody[]; createRequests: RequestBody[] }
) {
  const jobs: RequestBody[] = [];

  await page.route('**/api/v1/**', async (route) => {
    const request = route.request();
    const url = new URL(request.url());
    const method = request.method();

    if (url.pathname === '/api/v1/system/metrics') {
      await route.fulfill({
        status: 200,
        headers: jsonHeaders,
        body: JSON.stringify({
          cpuUsage: 18.5,
          memory: { usedMb: 2048, totalMb: 16384, usagePercent: 12.5 },
          gpu: null,
        }),
      });
      return;
    }

    if (url.pathname === '/api/v1/schedule/stats') {
      await route.fulfill({ status: 200, headers: jsonHeaders, body: JSON.stringify(stats) });
      return;
    }

    if (url.pathname === '/api/v1/schedule/preview' && method === 'POST') {
      captured.previewRequests.push(JSON.parse(request.postData() || '{}'));
      await route.fulfill({ status: 200, headers: jsonHeaders, body: JSON.stringify(previewResponse) });
      return;
    }

    if (url.pathname === '/api/v1/schedule' && method === 'GET') {
      await route.fulfill({ status: 200, headers: jsonHeaders, body: JSON.stringify(jobs) });
      return;
    }

    if (url.pathname === '/api/v1/schedule' && method === 'POST') {
      const body = JSON.parse(request.postData() || '{}');
      captured.createRequests.push(body);
      const created = {
        id: 101,
        name: body.name,
        description: body.description,
        triggerType: body.triggerType,
        cronExpression: body.cronExpression,
        intervalMs: body.intervalMs,
        executeAt: body.executeAt,
        timeZone: body.timeZone,
        nextExecutionAt: '2026-07-03T21:00:00Z',
        handlerClass: body.handlerClass,
        parameters: body.parameters,
        executionMode: body.executionMode,
        deterministicHandlerClass: body.deterministicHandlerClass,
        deterministicParameters: body.deterministicParameters,
        gateHandlerClass: body.gateHandlerClass,
        gateParameters: body.gateParameters,
        status: 'PENDING',
        createdAt: '2026-07-03T18:00:00Z',
        updatedAt: '2026-07-03T18:00:00Z',
        lastExecutionAt: null,
        retryCount: 0,
        maxRetries: body.maxRetries,
        timeoutMs: body.timeoutMs,
        enabled: body.enabled,
        projectId: null,
        pipelineName: null,
        targetType: body.targetType,
        targetName: body.targetName,
        mappingLevel: body.mappingLevel,
        owner: body.owner,
        parameterSchemaId: body.parameterSchemaId,
        lastValidationAt: null,
        lastValidationStatus: 'SUCCESS',
        lastValidationMessage: null,
      };
      jobs.push(created);
      await route.fulfill({ status: 200, headers: jsonHeaders, body: JSON.stringify(created) });
      return;
    }

    await route.fulfill({
      status: 200,
      headers: jsonHeaders,
      body: method === 'GET' ? '[]' : '{}',
    });
  });
  await installAuthenticatedSessionMock(page);
}

test.describe('Schedule NO_AGENT mode', () => {
  test('creates a no-agent schedule through preview and create payloads', async ({ page }) => {
    const captured = { previewRequests: [] as RequestBody[], createRequests: [] as RequestBody[] };
    await installScheduleMocks(page, captured);

    await page.goto('/schedule/list');
    await page.locator('header').getByRole('button', { name: 'Создать задачу' }).click();

    const form = page.locator('form#create-job-form');
    await form.locator('input').first().fill('No-agent heartbeat');
    await form.locator('textarea').first().fill('Deterministic heartbeat without LLM wake.');
    await page.getByPlaceholder('com.svedentsov.qa.schedule.handlers.MyJobHandler').fill(
      'com.svedentsov.qa.orchestration.runtime.schedule.ScheduledAgentRuntimeJobHandler'
    );
    await page.getByRole('radio', { name: 'NO_AGENT' }).click();
    await page.getByPlaceholder('com.example.DeterministicHandler').fill('com.example.NoAgentHandler');

    await expect.poll(() => captured.previewRequests.some((request) =>
      request.executionMode === 'NO_AGENT'
      && request.deterministicHandlerClass === 'com.example.NoAgentHandler'
      && request.gateHandlerClass === null
    )).toBe(true);

    await expect(page.locator('button[data-submit-mode="save"]')).toBeEnabled();
    await page.locator('button[data-submit-mode="save"]').click();

    await expect.poll(() => captured.createRequests.length).toBe(1);
    expect(captured.createRequests[0]).toMatchObject({
      name: 'No-agent heartbeat',
      executionMode: 'NO_AGENT',
      deterministicHandlerClass: 'com.example.NoAgentHandler',
      deterministicParameters: '{}',
      gateHandlerClass: null,
      gateParameters: null,
    });
    await expect(page.getByText('No-agent heartbeat')).toBeVisible();
  });
});
