import { expect, test } from '@playwright/test';
import type { Page } from '@playwright/test';
import { installAuthenticatedSessionMock } from './fixtures/auth-session-mock';
import {
  agentModeMockedUiContract,
  type MockedAgentModeScenario as Scenario,
} from './fixtures/agent-mode-ui-contract';

type ServerMessageDto = {
  id: string;
  parentId: string | null;
  role: 'USER' | 'ASSISTANT';
  content: string;
  createdAt: string;
  taskId?: string;
  requestId?: string;
  workflowTrace?: Array<{ event: string; message?: string; details?: Record<string, unknown> }>;
  sourceCitations?: Array<{ sourceName: string; textSnippet: string; chunkId: string; metadata: Record<string, unknown> }>;
  generationStats?: Record<string, unknown>;
  attachments?: Array<{ id: string; name: string; type: 'FILE' | 'KNOWLEDGE' }>;
  interactionMode?: 'CHAT' | 'AGENT';
};

const matrix = agentModeMockedUiContract;
const scenarios = matrix.scenarios.slice(0, Math.max(matrix.minimumRequiredScenarios, matrix.scenarioCount));

const jsonHeaders = {
  'content-type': 'application/json; charset=utf-8',
};

const sseHeaders = {
  'content-type': 'text/event-stream; charset=utf-8',
  'cache-control': 'no-cache',
  connection: 'keep-alive',
};

const uuidPattern = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;

const escapeRegex = (value: string): string => value.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');

const sessionIdFor = (scenario: Scenario): string => {
  const suffix = scenario.id.replace('E2E-', '').padStart(12, '0');
  return `00000000-0000-4000-8000-${suffix}`;
};

const pageOf = <T,>(content: T[]) => ({
  content,
  totalPages: content.length > 0 ? 1 : 0,
  totalElements: content.length,
  number: 0,
  size: 20,
});

const runtimeTraceFor = (scenario: Scenario) => [
  {
    event: 'agent_runtime_started',
    message: `${scenario.id} runtime started for ${scenario.block}`,
    details: {
      scenarioId: scenario.id,
      block: scenario.block,
      visibleCapabilities: 7,
      deferrableCapabilities: 12,
    },
  },
  {
    event: 'agent_runtime_decision',
    message: `${scenario.id} decision uses ${scenario.signals.join(', ')}`,
    details: {
      scenarioId: scenario.id,
      type: scenario.signals.includes('CAPABILITY_SEARCH')
        ? 'CAPABILITY_SEARCH'
        : scenario.signals.includes('CALL_PIPELINE')
          ? 'CALL_PIPELINE'
          : scenario.signals.includes('DELEGATE_TASK')
            ? 'DELEGATE_TASK'
            : 'CALL_AGENT',
      signalCount: scenario.signals.length,
    },
  },
  {
    event: 'agent_runtime_observation',
    message: `${scenario.id} observation captured ${scenario.signals.join(', ')}`,
    details: {
      scenarioId: scenario.id,
      capabilityName: scenario.signals[0] ?? 'runtime',
      status: 'SUCCESS',
    },
  },
  {
    event: 'agent_runtime_final_answer',
    message: `${scenario.id} completed with signals ${scenario.signals.join(', ')}`,
    details: {
      scenarioId: scenario.id,
      answerLength: 96,
    },
  },
];

const sseBodyFor = (scenario: Scenario): string => {
  const trace = runtimeTraceFor(scenario);
  const events = [
    { type: 'task_started', taskId: `task-${scenario.id}` },
    ...trace.map((item) => ({ type: 'workflow_trace', ...item })),
    {
      type: 'sources',
      sources: [
        {
          sourceName: `E2E source ${scenario.id}`,
          textSnippet: `Evidence for ${scenario.title}`,
          chunkId: `chunk-${scenario.id}`,
          metadata: { scenarioId: scenario.id, block: scenario.block },
        },
      ],
    },
    {
      type: 'content',
      text: `${scenario.id} PASS ${scenario.block}: ${scenario.title}. Signals: ${scenario.signals.join(', ')}.`,
    },
    {
      type: 'stats',
      model: 'e2e-runtime-model',
      totalTokens: 128,
      durationMs: 250,
      tokensPerSecond: 512,
      tokenMetricsApplicable: true,
    },
    { type: 'done', message: 'done' },
  ];
  return events.map((event) => `data: ${JSON.stringify(event)}\n\n`).join('');
};

async function installAgentModeMocks(page: Page, scenario: Scenario, sessionId: string) {
  let messages: ServerMessageDto[] = [];
  const now = new Date('2026-06-27T00:00:00.000Z').toISOString();
  const files = [
    {
      id: `file-${scenario.id}`,
      fileName: `${scenario.id}.openapi.yaml`,
      filePath: `/e2e/${scenario.id}.openapi.yaml`,
      mimeType: 'application/yaml',
      fileSize: 512,
      createdAt: now,
      updatedAt: now,
      userName: 'e2e-user',
      projectId: 'e2e-project',
    },
  ];
  const knowledgePages = [
    {
      id: `kb-${scenario.id}`,
      title: `${scenario.id} knowledge page`,
      content: `Knowledge evidence for ${scenario.title}`,
      status: 'SUCCESS',
      createdAt: now,
      updatedAt: now,
    },
  ];

  await page.unroute('**/api/v1/**').catch(() => undefined);
  await page.route('**/api/v1/**', async (route) => {
    const request = route.request();
    const url = new URL(request.url());
    const apiPath = url.pathname.replace('/api/v1', '') || '/';
    const method = request.method();

    if (apiPath === '/orchestrator/ask-stream' && method === 'POST') {
      const requestBody = JSON.parse(request.postData() || '{}') as {
        query?: string;
        sessionId?: string;
        mode?: 'CHAT' | 'AGENT';
        fileIds?: string[];
        knowledgePageIds?: string[];
      };
      if (requestBody.sessionId !== sessionId) {
        await route.fulfill({
          status: 400,
          headers: jsonHeaders,
          body: JSON.stringify({
            message: `Expected isolated chat session ${sessionId}, got ${requestBody.sessionId ?? 'missing'}`,
          }),
        });
        return;
      }
      const trace = runtimeTraceFor(scenario);
      const userMessage: ServerMessageDto = {
        id: `user-${scenario.id}`,
        parentId: null,
        role: 'USER',
        content: requestBody.query ?? scenario.title,
        createdAt: now,
        interactionMode: requestBody.mode ?? 'AGENT',
        attachments: [
          ...(requestBody.fileIds ?? []).map((id) => ({ id, name: `${id}.yaml`, type: 'FILE' as const })),
          ...(requestBody.knowledgePageIds ?? []).map((id) => ({ id, name: `${id} page`, type: 'KNOWLEDGE' as const })),
        ],
      };
      const assistantMessage: ServerMessageDto = {
        id: `assistant-${scenario.id}`,
        parentId: userMessage.id,
        role: 'ASSISTANT',
        content: `${scenario.id} PASS ${scenario.block}: ${scenario.title}. Signals: ${scenario.signals.join(', ')}.`,
        createdAt: now,
        taskId: `task-${scenario.id}`,
        requestId: `request-${scenario.id}`,
        workflowTrace: trace,
        interactionMode: requestBody.mode ?? 'AGENT',
        sourceCitations: [
          {
            sourceName: `E2E source ${scenario.id}`,
            textSnippet: `Evidence for ${scenario.title}`,
            chunkId: `chunk-${scenario.id}`,
            metadata: { scenarioId: scenario.id, block: scenario.block },
          },
        ],
        generationStats: {
          model: 'e2e-runtime-model',
          totalTokens: 128,
          durationMs: 250,
          tokensPerSecond: 512,
          tokenMetricsApplicable: true,
        },
      };
      messages = [userMessage, assistantMessage];
      await route.fulfill({ status: 200, headers: sseHeaders, body: sseBodyFor(scenario) });
      return;
    }

    if (apiPath === '/chats' && method === 'GET') {
      await route.fulfill({
        status: 200,
        headers: jsonHeaders,
        body: JSON.stringify([
          {
            sessionId,
            chatName: `Agent mode ${scenario.id}`,
            lastMessageContent: scenario.title,
            lastMessageTimestamp: now,
            activeBranches: {},
          },
        ]),
      });
      return;
    }

    if (apiPath === `/chats/${sessionId}/messages` && method === 'GET') {
      await route.fulfill({ status: 200, headers: jsonHeaders, body: JSON.stringify(messages) });
      return;
    }

    if (apiPath === '/models' && method === 'GET') {
      await route.fulfill({
        status: 200,
        headers: jsonHeaders,
        body: JSON.stringify([
          {
            name: 'e2e-runtime-model',
            model: 'e2e-runtime-model',
            modified_at: now,
            size: 1,
            digest: 'sha256:e2e',
            details: {
              parent_model: '',
              format: 'gguf',
              family: 'llama',
              families: ['llama'],
              parameter_size: '8B',
              quantization_level: 'Q4',
            },
          },
        ]),
      });
      return;
    }

    if (apiPath === '/files' && method === 'GET') {
      await route.fulfill({ status: 200, headers: jsonHeaders, body: JSON.stringify(pageOf(files)) });
      return;
    }

    if (apiPath === '/knowledge-base' && method === 'GET') {
      await route.fulfill({ status: 200, headers: jsonHeaders, body: JSON.stringify(knowledgePages) });
      return;
    }

    if (apiPath === '/registry/agents' && method === 'GET') {
      await route.fulfill({
        status: 200,
        headers: jsonHeaders,
        body: JSON.stringify([
          {
            name: 'root-cause-analyzer',
            description: 'Read-only root cause analyzer',
            implementationClass: 'RootCauseAnalyzer',
            level: 'L4',
            category: 'TESTING',
            tags: ['read-only'],
            requiresApproval: false,
          },
        ]),
      });
      return;
    }

    if (apiPath === '/system-prompts' && method === 'GET') {
      await route.fulfill({ status: 200, headers: jsonHeaders, body: JSON.stringify([]) });
      return;
    }

    if (apiPath === '/settings' && method === 'GET') {
      await route.fulfill({ status: 200, headers: jsonHeaders, body: JSON.stringify({}) });
      return;
    }

    if (apiPath === '/system/metrics' && method === 'GET') {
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

    await route.fulfill({
      status: 200,
      headers: jsonHeaders,
      body: method === 'GET' ? '[]' : '{}',
    });
  });
  await installAuthenticatedSessionMock(page);
}

test.describe('ui-contract-mocked: agent mode matrix', () => {
  test('matrix includes the required minimum scenario count', async () => {
    expect(matrix.suiteKind).toBe('ui-contract-mocked');
    expect(matrix.scenarios).toHaveLength(matrix.scenarioCount);
    expect(matrix.scenarios.length).toBeGreaterThanOrEqual(matrix.minimumRequiredScenarios);
    expect(matrix.scenarioCount).toBe(100);
    expect(new Set(matrix.scenarios.map((scenario) => scenario.id)).size).toBe(matrix.scenarios.length);
    expect(new Set(matrix.scenarios.map(sessionIdFor)).size).toBe(matrix.scenarios.length);
    for (const scenario of matrix.scenarios) {
      expect(scenario.automationTier, `${scenario.id} must remain a mocked UI contract`).toBe('ui-contract-mocked');
      expect(scenario.status, `${scenario.id} must declare its automation status`).toBe('automated');
      expect(scenario.steps, `${scenario.id} must describe UI steps`).not.toHaveLength(0);
      expect(scenario.expectedResult, `${scenario.id} must describe expected final result`).not.toHaveLength(0);
      expect(scenario.signals, `${scenario.id} must include runtime signals`).not.toHaveLength(0);
      expect(sessionIdFor(scenario), `${scenario.id} must use a ChatPage-compatible UUID session`).toMatch(uuidPattern);
    }
  });

  for (const scenario of scenarios) {
    test(`${scenario.id} ${scenario.block} ${scenario.title}`, async ({ page }, testInfo) => {
      test.setTimeout(90_000);
      const browserDiagnostics: string[] = [];
      const onConsole = (message: Parameters<Page['on']>[1]) => {
        if (['error', 'warning'].includes(message.type())) {
          browserDiagnostics.push(`[console:${message.type()}] ${message.text()}`);
        }
      };
      const onPageError = (error: Error) => {
        browserDiagnostics.push(`[pageerror] ${error.message}`);
      };
      const onRequestFailed = (request: Parameters<Page['on']>[1]) => {
        if (request.url().includes('/api/')) {
          browserDiagnostics.push(`[requestfailed] ${request.method()} ${request.url()} ${request.failure()?.errorText ?? ''}`);
        }
      };
      page.on('console', onConsole);
      page.on('pageerror', onPageError);
      page.on('requestfailed', onRequestFailed);

      const sessionId = sessionIdFor(scenario);
      await installAgentModeMocks(page, scenario, sessionId);

      try {
        await page.goto(`/chat?sessionId=${encodeURIComponent(sessionId)}`);
        await expect(page.locator('#app-root')).not.toBeEmpty({ timeout: 45_000 });
        await page.getByTestId('chat-composer').fill(`${scenario.id}: ${scenario.title}`);
        await page.getByRole('button', { name: 'Отправить запрос' }).click();
        await expect(page.getByText(`${scenario.id} PASS`).first()).toBeVisible();
        const assistantMessage = page.locator('[data-chat-message-type="assistant"]').last();
        await assistantMessage.getByRole('button').first().click();
        await expect(page.getByText(`${scenario.id} runtime started`).first()).toBeVisible();
        await expect(page.getByText(`${scenario.id} decision uses`).first()).toBeVisible();
        await expect(page.getByText(`${scenario.id} observation captured`).first()).toBeVisible();
        await expect(page.getByText(new RegExp(escapeRegex(scenario.signals[0] ?? scenario.id))).first()).toBeVisible();
        await expect(assistantMessage).toContainText(scenario.id);
      } catch (error) {
        await testInfo.attach('browser-diagnostics', {
          body: browserDiagnostics.join('\n') || 'no browser diagnostics captured',
          contentType: 'text/plain',
        });
        await testInfo.attach('page-html', {
          body: await page.content(),
          contentType: 'text/html',
        });
        await testInfo.attach('failure-screenshot', {
          body: await page.screenshot({ fullPage: true }),
          contentType: 'image/png',
        });
        throw error;
      } finally {
        page.off('console', onConsole);
        page.off('pageerror', onPageError);
        page.off('requestfailed', onRequestFailed);
      }
    });
  }
});
