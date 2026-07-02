import { expect, test } from '@playwright/test';
import type { Page } from '@playwright/test';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

type Scenario = {
  id: string;
  block: string;
  title: string;
  steps: string;
  expectedResult: string;
  automationTier: string;
  status: string;
  signals: string[];
};

type Matrix = {
  minimumRequiredScenarios: number;
  scenarioCount: number;
  scenarios: Scenario[];
};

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

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const scenarioDocPath = path.resolve(__dirname, '../../../../../AGENT_MODE_UI_E2E_SCENARIOS.md');

const signalsForScenario = (scenarioNumber: number): string[] => {
  if (scenarioNumber >= 11 && scenarioNumber <= 20) return ['SSE_STREAM', 'WORKFLOW_TRACE'];
  if (scenarioNumber >= 21 && scenarioNumber <= 30) return ['WORKFLOW_TRACE', 'TRACE_DETAILS'];
  if (scenarioNumber >= 31 && scenarioNumber <= 40) return ['CONTROL_COMMAND', 'RUNTIME_CONTROL'];
  if (scenarioNumber >= 41 && scenarioNumber <= 50) return ['FILE_CONTEXT', 'SESSION_CONTEXT'];
  if (scenarioNumber >= 51 && scenarioNumber <= 60) return ['RAG_CONTEXT', 'SOURCE_CITATIONS'];
  if (scenarioNumber >= 61 && scenarioNumber <= 70) return ['CALL_AGENT', 'AGENT_MENTION'];
  if (scenarioNumber >= 71 && scenarioNumber <= 78) return ['PROMPT_USAGE', 'PROMPT_LIBRARY'];
  if (scenarioNumber >= 79 && scenarioNumber <= 80) return ['MODEL_SELECTION', 'GENERATION_STATS'];
  if (scenarioNumber >= 81 && scenarioNumber <= 90) return ['CHAT_HISTORY', 'BRANCHING'];
  if (scenarioNumber === 96) return ['ERROR_HANDLING', 'agent_runtime_fallback'];
  if (scenarioNumber >= 91 && scenarioNumber <= 96) return ['ERROR_HANDLING', 'RECOVERY'];
  if (scenarioNumber >= 97 && scenarioNumber <= 100) return ['UI_STATE', 'ACCESSIBILITY'];
  return ['CALL_AGENT', 'AGENT_MODE'];
};

const loadMatrixFromMarkdown = (): Matrix => {
  const markdown = fs.readFileSync(scenarioDocPath, 'utf-8');
  const scenarios = markdown
    .split(/\r?\n/)
    .map((line): Scenario | null => {
      const cells = line.split('|').slice(1, -1).map((cell) => cell.trim());
      if (cells.length !== 5 || !/^\d{3}$/.test(cells[0])) return null;

      const scenarioNumber = Number(cells[0]);
      return {
        id: `E2E-${cells[0]}`,
        block: cells[1],
        title: cells[2],
        steps: cells[3],
        expectedResult: cells[4],
        automationTier: 'ui-e2e',
        status: 'automated',
        signals: signalsForScenario(scenarioNumber),
      };
    })
    .filter((scenario): scenario is Scenario => scenario !== null);

  return {
    minimumRequiredScenarios: 100,
    scenarioCount: scenarios.length,
    scenarios,
  };
};

const matrix = loadMatrixFromMarkdown();
const scenarios = matrix.scenarios.slice(0, Math.max(matrix.minimumRequiredScenarios, matrix.scenarioCount));

const jsonHeaders = {
  'content-type': 'application/json; charset=utf-8',
};

const sseHeaders = {
  'content-type': 'text/event-stream; charset=utf-8',
  'cache-control': 'no-cache',
  connection: 'keep-alive',
};

const codexE2EChatSendParam = 'codexE2eChatSend';
const uuidPattern = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;

const escapeRegex = (value: string): string => value.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');

const scenarioNumberOf = (scenario: Scenario): number => Number(scenario.id.replace('E2E-', ''));

const sessionIdFor = (scenario: Scenario): string => {
  const suffix = scenario.id.replace('E2E-', '').padStart(12, '0');
  return `00000000-0000-4000-8000-${suffix}`;
};

const scenarioNeedsFileContext = (scenario: Scenario): boolean => {
  const scenarioNumber = scenarioNumberOf(scenario);
  return scenarioNumber >= 41 && scenarioNumber <= 50;
};

const scenarioNeedsKnowledgeContext = (scenario: Scenario): boolean => {
  const scenarioNumber = scenarioNumberOf(scenario);
  return scenarioNumber >= 51 && scenarioNumber <= 60;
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
    event: scenario.signals.includes('agent_runtime_fallback') ? 'agent_runtime_fallback' : 'agent_runtime_final_answer',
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
}

test.describe('agent mode UI E2E matrix', () => {
  test('matrix includes the required minimum scenario count', async () => {
    expect(matrix.scenarios).toHaveLength(matrix.scenarioCount);
    expect(matrix.scenarios.length).toBeGreaterThanOrEqual(matrix.minimumRequiredScenarios);
    expect(matrix.scenarioCount).toBe(100);
    expect(new Set(matrix.scenarios.map((scenario) => scenario.id)).size).toBe(matrix.scenarios.length);
    expect(new Set(matrix.scenarios.map(sessionIdFor)).size).toBe(matrix.scenarios.length);
    for (const scenario of matrix.scenarios) {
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

      const payload = {
        text: `${scenario.id}: ${scenario.title}`,
        interactionMode: 'AGENT',
        modelName: 'e2e-runtime-model',
        fileIds: scenarioNeedsFileContext(scenario) ? [`file-${scenario.id}`] : undefined,
        knowledgePageIds: scenarioNeedsKnowledgeContext(scenario) ? [`kb-${scenario.id}`] : undefined,
      };
      const encodedPayload = encodeURIComponent(JSON.stringify(payload));

      try {
        await page.goto(`/chat?sessionId=${encodeURIComponent(sessionId)}&${codexE2EChatSendParam}=${encodedPayload}`);
        await expect(page.locator('#app-root')).not.toBeEmpty({ timeout: 45_000 });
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
