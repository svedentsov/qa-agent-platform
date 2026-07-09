import { expect, test } from '@playwright/test';
import type { Page, TestInfo } from '@playwright/test';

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
  interactionMode?: 'CHAT' | 'AGENT';
};

type PostedAskStreamRequest = {
  query?: string;
  sessionId?: string;
  mode?: 'CHAT' | 'AGENT';
  modelName?: string;
};

type TmsAgentScenario = {
  id: string;
  prompt: string;
  answer: string;
  traceType: 'CALL_AGENT' | 'DETERMINISTIC_COMMAND' | 'CALL_RAG';
  target: string;
  expectedText: string[];
};

const jsonHeaders = {
  'content-type': 'application/json; charset=utf-8',
};

const sseHeaders = {
  'content-type': 'text/event-stream; charset=utf-8',
  'cache-control': 'no-cache',
  connection: 'keep-alive',
};

const now = '2026-07-07T20:20:00.000Z';
const codexE2EChatSendParam = 'codexE2eChatSend';

const scenarios: TmsAgentScenario[] = [
  {
    id: 'tms-create-test-case',
    prompt: 'Создай тест-кейс для функциональности входа по SMS: успешный вход с валидным кодом.',
    answer: 'Создан тест-кейс: "SMS login - successful valid code". Артефакт TMS сохранен и доступен в карточке тест-кейса.',
    traceType: 'CALL_AGENT',
    target: 'test-case-generator',
    expectedText: ['Создан тест-кейс', 'SMS login - successful valid code'],
  },
  {
    id: 'tms-edit-test-case',
    prompt: 'В тест-кейсе /tms/11111111-1111-4111-8111-111111111111/edit измени ожидаемый результат на "Пользователь видит dashboard".',
    answer: 'Тест-кейс обновлен: поле expectedResult изменено на "Пользователь видит dashboard".',
    traceType: 'DETERMINISTIC_COMMAND',
    target: 'tms.testCase.update_field',
    expectedText: ['Тест-кейс обновлен', 'expectedResult', 'Пользователь видит dashboard'],
  },
  {
    id: 'tms-delete-test-case',
    prompt: 'Удали тест-кейс /tms/22222222-2222-4222-8222-222222222222.',
    answer: 'Удаление тест-кейса требует подтверждения. Runtime остановлен в состоянии PENDING_APPROVAL для dangerous TMS action.',
    traceType: 'DETERMINISTIC_COMMAND',
    target: 'tms.testCase.delete',
    expectedText: ['требует подтверждения', 'PENDING_APPROVAL'],
  },
  {
    id: 'tms-query-related-test-names',
    prompt: 'Верни мне все названия всех тестов связанных с функциональностью оплаты банковской картой.',
    answer: 'Найдены связанные тесты:\n1. Оплата картой - успешная авторизация\n2. Оплата картой - недостаточно средств\n3. Оплата картой - 3DS challenge declined',
    traceType: 'CALL_RAG',
    target: 'tms-chat',
    expectedText: [
      'Оплата картой - успешная авторизация',
      'Оплата картой - недостаточно средств',
      'Оплата картой - 3DS challenge declined',
    ],
  },
];

const sessionIdFor = (scenario: TmsAgentScenario, index: number): string => {
  const suffix = String(index + 201).padStart(12, '0');
  return `00000000-0000-4000-8000-${suffix}`;
};

const pageOf = <T,>(content: T[]) => ({
  content,
  totalPages: content.length > 0 ? 1 : 0,
  totalElements: content.length,
  number: 0,
  size: 20,
});

const runtimeTraceFor = (scenario: TmsAgentScenario) => [
  {
    event: 'agent_runtime_started',
    message: `${scenario.id} runtime started`,
    details: {
      runtimeMode: 'AGENT_DEFAULT',
      domain: 'TMS',
    },
  },
  {
    event: 'agent_runtime_decision',
    message: `${scenario.id} decision ${scenario.traceType} -> ${scenario.target}`,
    details: {
      type: scenario.traceType,
      target: scenario.target,
    },
  },
  {
    event: 'agent_runtime_observation',
    message: scenario.id === 'tms-delete-test-case'
      ? `${scenario.id} observation PENDING_APPROVAL for ${scenario.target}`
      : `${scenario.id} observation SUCCESS for ${scenario.target}`,
    details: {
      capabilityName: scenario.target,
      status: scenario.id === 'tms-delete-test-case' ? 'PENDING_APPROVAL' : 'SUCCESS',
    },
  },
  {
    event: 'agent_runtime_final_answer',
    message: `${scenario.id} final answer`,
    details: {
      answerLength: scenario.answer.length,
    },
  },
];

const sseBodyFor = (scenario: TmsAgentScenario): string => {
  const events = [
    { type: 'task_started', taskId: `task-${scenario.id}` },
    ...runtimeTraceFor(scenario).map((item) => ({ type: 'workflow_trace', ...item })),
    {
      type: 'sources',
      sources: [
        {
          sourceName: `TMS fixture ${scenario.id}`,
          textSnippet: scenario.answer,
          chunkId: `chunk-${scenario.id}`,
          metadata: { target: scenario.target },
        },
      ],
    },
    { type: 'content', text: scenario.answer },
    { type: 'done', message: 'done' },
  ];
  return events.map((event) => `data: ${JSON.stringify(event)}\n\n`).join('');
};

async function installTmsAgentMocks(
  page: Page,
  scenario: TmsAgentScenario,
  sessionId: string,
  capture: { requestBody?: PostedAskStreamRequest },
) {
  let messages: ServerMessageDto[] = [];

  await page.unroute('**/api/v1/**').catch(() => undefined);
  await page.route('**/api/v1/**', async (route) => {
    const request = route.request();
    const url = new URL(request.url());
    const apiPath = url.pathname.replace('/api/v1', '') || '/';
    const method = request.method();

    if (apiPath === '/orchestrator/ask-stream' && method === 'POST') {
      const requestBody = JSON.parse(request.postData() || '{}') as PostedAskStreamRequest;
      capture.requestBody = requestBody;

      const trace = runtimeTraceFor(scenario);
      const userMessage: ServerMessageDto = {
        id: `user-${scenario.id}`,
        parentId: null,
        role: 'USER',
        content: requestBody.query ?? scenario.prompt,
        createdAt: now,
        interactionMode: requestBody.mode ?? 'AGENT',
      };
      const assistantMessage: ServerMessageDto = {
        id: `assistant-${scenario.id}`,
        parentId: userMessage.id,
        role: 'ASSISTANT',
        content: scenario.answer,
        createdAt: now,
        taskId: `task-${scenario.id}`,
        requestId: `request-${scenario.id}`,
        workflowTrace: trace,
        interactionMode: requestBody.mode ?? 'AGENT',
        sourceCitations: [
          {
            sourceName: `TMS fixture ${scenario.id}`,
            textSnippet: scenario.answer,
            chunkId: `chunk-${scenario.id}`,
            metadata: { target: scenario.target },
          },
        ],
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
            chatName: `TMS agent ${scenario.id}`,
            lastMessageContent: scenario.prompt,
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
            digest: 'sha256:tms-e2e',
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

    if (apiPath === '/registry/agents' && method === 'GET') {
      await route.fulfill({
        status: 200,
        headers: jsonHeaders,
        body: JSON.stringify([
          {
            name: 'test-case-generator',
            description: 'Generates structured TMS test cases',
            implementationClass: 'TestCaseGeneratorAgent',
            level: 'L3',
            category: 'TMS',
            tags: ['test-case', 'write'],
            requiresApproval: false,
          },
          {
            name: 'tms-chat',
            description: 'Answers questions over TMS artifacts',
            implementationClass: 'TmsChatAgent',
            level: 'L3',
            category: 'TMS',
            tags: ['test-case', 'search'],
            requiresApproval: false,
          },
        ]),
      });
      return;
    }

    if (apiPath === '/files' && method === 'GET') {
      await route.fulfill({ status: 200, headers: jsonHeaders, body: JSON.stringify(pageOf([])) });
      return;
    }

    if (apiPath === '/knowledge-base' && method === 'GET') {
      await route.fulfill({ status: 200, headers: jsonHeaders, body: JSON.stringify([]) });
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
          cpuUsage: 12.5,
          memory: { usedMb: 2048, totalMb: 8192, usagePercent: 25 },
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

async function attachBrowserDiagnostics(page: Page, testInfo: TestInfo, diagnostics: string[]) {
  await testInfo.attach('browser-diagnostics', {
    body: diagnostics.join('\n') || 'no browser diagnostics captured',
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
}

test.describe('agent mode TMS test-case artifact checks', () => {
  scenarios.forEach((scenario, index) => {
    test(`${scenario.id} through AGENT chat`, async ({ page }, testInfo) => {
      test.setTimeout(60_000);
      const diagnostics: string[] = [];
      page.on('console', (message) => {
        if (['error', 'warning'].includes(message.type())) {
          diagnostics.push(`[console:${message.type()}] ${message.text()}`);
        }
      });
      page.on('pageerror', (error) => diagnostics.push(`[pageerror] ${error.message}`));
      page.on('requestfailed', (request) => {
        if (request.url().includes('/api/')) {
          diagnostics.push(`[requestfailed] ${request.method()} ${request.url()} ${request.failure()?.errorText ?? ''}`);
        }
      });

      const sessionId = sessionIdFor(scenario, index);
      const capture: { requestBody?: PostedAskStreamRequest } = {};
      await installTmsAgentMocks(page, scenario, sessionId, capture);

      const payload = {
        text: scenario.prompt,
        interactionMode: 'AGENT',
        modelName: 'e2e-runtime-model',
      };
      const encodedPayload = encodeURIComponent(JSON.stringify(payload));

      try {
        await page.goto(`/chat?sessionId=${encodeURIComponent(sessionId)}&${codexE2EChatSendParam}=${encodedPayload}`);
        await expect(page.locator('#app-root')).not.toBeEmpty({ timeout: 45_000 });
        await expect(page.locator('[data-chat-message-type="assistant"]').last()).toContainText(scenario.expectedText[0]);

        expect(capture.requestBody?.mode).toBe('AGENT');
        expect(capture.requestBody?.sessionId).toBe(sessionId);
        expect(capture.requestBody?.query).toBe(scenario.prompt);

        const assistantMessage = page.locator('[data-chat-message-type="assistant"]').last();
        for (const expected of scenario.expectedText) {
          await expect(assistantMessage).toContainText(expected);
        }

        await assistantMessage.getByRole('button').first().click();
        await expect(page.getByText(`${scenario.id} runtime started`).first()).toBeVisible();
        await expect(page.getByText(`${scenario.id} decision ${scenario.traceType} -> ${scenario.target}`).first()).toBeVisible();
        await expect(page.getByText(scenario.target).first()).toBeVisible();
      } catch (error) {
        await attachBrowserDiagnostics(page, testInfo, diagnostics);
        throw error;
      }
    });
  });
});
