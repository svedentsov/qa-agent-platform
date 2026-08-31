import { expect, test } from '@playwright/test';
import type { Page, TestInfo } from '@playwright/test';
import { installAuthenticatedSessionMock } from './fixtures/auth-session-mock';

const jsonHeaders = {
  'content-type': 'application/json; charset=utf-8',
};

const promotedEvent = {
  id: 'journey:event-promoted',
  eventType: 'ARTIFACT_PROMOTED',
  eventTime: '2026-07-04T09:30:00Z',
  runtimeModeId: 'AGENT_DEFAULT',
  runtimeModeFingerprint: 'fp-safe',
  tenantId: 'tenant-1',
  projectId: '11111111-1111-1111-1111-111111111111',
  workspaceId: 'workspace-main',
  sourceAgent: 'agent-learning',
  sourceTrajectoryId: '22222222-2222-2222-2222-222222222222',
  candidateId: '33333333-3333-3333-3333-333333333333',
  evaluationRunId: '44444444-4444-4444-4444-444444444444',
  artifactType: 'SKILL_VERSION',
  artifactRef: 'skillVersion:55555555-5555-5555-5555-555555555555',
  artifactStatus: 'ACTIVE',
  targetRef: 'skill-journey',
  gateVerdict: 'PASSED',
  actor: 'demo-admin',
    reason: 'продвижение после успешного повторного запуска',
  summary: 'Патч навыка продвинут после успешного replay',
  evidenceRefs: ['trajectory:22222222-2222-2222-2222-222222222222', 'trace:safe-1'],
  warnings: ['rollback_history'],
  actions: ['OPEN_EVIDENCE', 'VIEW_DIFF', 'ROLLBACK', 'CREATE_FOLLOW_UP', 'ARCHIVE'],
};

const rejectedEvent = {
  ...promotedEvent,
  id: 'journey:event-rejected',
  eventType: 'CANDIDATE_REJECTED',
  eventTime: '2026-07-04T08:30:00Z',
  artifactType: 'MEMORY_RECORD',
  artifactRef: 'experience:66666666-6666-6666-6666-666666666666',
  artifactStatus: 'REJECTED',
  targetRef: 'memory-old-pattern',
  gateVerdict: 'BLOCKED',
  actor: 'qa-reviewer',
  sourceAgent: 'test-case-reviewer',
  reason: 'Недостаточно evidence',
  summary: 'Кандидат памяти отклонен из-за слабого evidence',
  evidenceRefs: ['trajectory:blocked'],
  warnings: [],
  actions: ['OPEN_EVIDENCE', 'CREATE_FOLLOW_UP'],
};

const baseDetails = {
  artifactRef: promotedEvent.artifactRef,
  artifactType: 'SKILL_VERSION',
  status: 'ACTIVE',
  runtimeModeId: 'AGENT_DEFAULT',
  allowedRuntimeModes: ['AGENT_DEFAULT'],
  scope: {
    tenantId: 'tenant-1',
    projectId: promotedEvent.projectId,
    workspaceId: promotedEvent.workspaceId,
    allowedRuntimeModes: ['AGENT_DEFAULT'],
  },
  source: {
    trajectoryId: promotedEvent.sourceTrajectoryId,
    candidateId: promotedEvent.candidateId,
    evaluationRunId: promotedEvent.evaluationRunId,
  },
  preview: {
    redacted: true,
    content: 'Безопасный предпросмотр: [скрыто], без сырого вывода инструментов.',
    metadata: {
      validationStatus: 'valid',
    },
  },
  diff: {
    available: true,
    redacted: true,
    format: 'UNIFIED',
  },
  usage: {
    totalUses: 7,
    lastUsedAt: '2026-07-04T09:40:00Z',
  },
  rollback: {
    available: true,
    rollbackRef: 'skillVersion:old-safe',
  },
  warnings: ['rollback_history'],
  explanation: [
    'Знание активно, потому что candidate имеет статус PROMOTED.',
    'Знание ограничено режимом выполнения AGENT_DEFAULT.',
    'Последняя оценка дала проверку PASSED.',
    'Решение принял actor demo-admin.',
    'Артефакт уже использовался в среде выполнения: 7 раз.',
  ],
  events: [promotedEvent],
};

interface JourneyMockState {
  detailsStatus: string;
  empty?: boolean;
  failEvents?: boolean;
  archiveBody?: unknown;
  rollbackBody?: unknown;
  followUpBody?: unknown;
}

async function installJourneyMocks(page: Page, state: JourneyMockState = { detailsStatus: 'ACTIVE' }) {
  await page.route('**/api/v1/**', async (route) => {
    const request = route.request();
    const url = new URL(request.url());

    if (url.pathname === '/api/v1/system/metrics') {
      await route.fulfill({
        status: 200,
        headers: jsonHeaders,
        body: JSON.stringify({
          cpuUsage: 19.4,
          memory: { usedMb: 4096, totalMb: 16384, usagePercent: 25 },
          gpu: null,
        }),
      });
      return;
    }

    const journeyBasePath = '/api/v1/orchestrator/agent-runtime/learning/journey';
    if (!url.pathname.startsWith(journeyBasePath)) {
      await route.fulfill({ status: 200, headers: jsonHeaders, body: request.method() === 'GET' ? '[]' : '{}' });
      return;
    }
    const journeyPath = url.pathname.slice(journeyBasePath.length);

    if (request.method() === 'GET' && journeyPath === '/events') {
      if (state.failEvents) {
        await route.fulfill({ status: 500, headers: jsonHeaders, body: JSON.stringify({ message: 'journey unavailable' }) });
        return;
      }
      const items = state.empty ? [] : filterEvents(url.searchParams, [promotedEvent, rejectedEvent]);
      await route.fulfill({ status: 200, headers: jsonHeaders, body: JSON.stringify({ items, nextCursor: null }) });
      return;
    }

    if (request.method() === 'GET' && journeyPath === '/diagnostics') {
      await route.fulfill({
        status: 200,
        headers: jsonHeaders,
        body: JSON.stringify({
          totalEvents: state.empty ? 0 : 2,
          activeArtifacts: state.empty ? 0 : 1,
          runtimeUsageEvents: state.empty ? 0 : 1,
          warningEvents: state.empty ? 0 : 1,
          generatedAt: '2026-07-04T10:10:00Z',
          eventsByType: { ARTIFACT_PROMOTED: 1, CANDIDATE_REJECTED: 1 },
          artifactsByType: { SKILL_VERSION: 1, MEMORY_RECORD: 1 },
          alerts: state.empty ? ['Событий Learning Journey пока нет.'] : ['Есть события с предупреждениями: 1.'],
        }),
      });
      return;
    }

    if (request.method() === 'GET' && journeyPath.endsWith('/details')) {
      await route.fulfill({
        status: 200,
        headers: jsonHeaders,
        body: JSON.stringify({ ...baseDetails, status: state.detailsStatus }),
      });
      return;
    }

    if (request.method() === 'GET' && journeyPath.endsWith('/diff')) {
      await route.fulfill({
        status: 200,
        headers: jsonHeaders,
        body: JSON.stringify({
          artifactRef: promotedEvent.artifactRef,
          format: 'UNIFIED',
          redacted: true,
          diff: '--- old\n+++ new\n@@ -1 +1 @@\n-old safe line\n+new safe line',
          warnings: ['Изменения очищены: секреты и сырой вывод инструментов скрыты.'],
        }),
      });
      return;
    }

    if (request.method() === 'POST' && journeyPath.endsWith('/archive')) {
      state.archiveBody = request.postDataJSON();
      state.detailsStatus = 'ARCHIVED';
      await route.fulfill({
        status: 200,
        headers: jsonHeaders,
        body: JSON.stringify({
          artifactRef: promotedEvent.artifactRef,
          action: 'ARCHIVE',
          status: 'ARCHIVED',
          message: 'Запись памяти архивирована.',
          auditEventId: '77777777-7777-7777-7777-777777777777',
          createdAt: '2026-07-04T10:12:00Z',
        }),
      });
      return;
    }

    if (request.method() === 'POST' && journeyPath.endsWith('/rollback')) {
      state.rollbackBody = request.postDataJSON();
      await route.fulfill({
        status: 200,
        headers: jsonHeaders,
        body: JSON.stringify({
          artifactRef: promotedEvent.artifactRef,
          action: 'ROLLBACK',
          status: 'ROLLED_BACK',
          message: 'Откат выполнен через существующий путь отката обучения.',
          auditEventId: '88888888-8888-8888-8888-888888888888',
          createdAt: '2026-07-04T10:13:00Z',
        }),
      });
      return;
    }

    if (request.method() === 'POST' && journeyPath.endsWith('/follow-up')) {
      state.followUpBody = request.postDataJSON();
      await route.fulfill({
        status: 200,
        headers: jsonHeaders,
        body: JSON.stringify({
          artifactRef: promotedEvent.artifactRef,
          action: 'CREATE_FOLLOW_UP',
          status: 'QUEUED',
          message: 'Связанная задача создана в доске задач агентского режима.',
          followUpRef: 'task-board:1/task:2',
          auditEventId: '99999999-9999-9999-9999-999999999999',
          createdAt: '2026-07-04T10:14:00Z',
        }),
      });
      return;
    }

    await route.fulfill({ status: 404, headers: jsonHeaders, body: JSON.stringify({ message: `No mock route for ${journeyPath}` }) });
  });
  await installAuthenticatedSessionMock(page);
}

function filterEvents(params: URLSearchParams, items: typeof promotedEvent[]) {
  return items.filter((item) => {
    if (params.get('hasWarnings') === 'true' && item.warnings.length === 0) return false;
    if (params.get('hasRollback') === 'true' && !item.warnings.includes('rollback_history') && !item.actions.includes('ROLLBACK')) return false;
    if (params.get('artifactStatus') && item.artifactStatus !== params.get('artifactStatus')) return false;
    if (params.get('runtimeModeId') && item.runtimeModeId !== params.get('runtimeModeId')) return false;
    if (params.get('artifactType') && item.artifactType !== params.get('artifactType')) return false;
    if (params.get('gateVerdict') && item.gateVerdict !== params.get('gateVerdict')) return false;
    if (params.get('sourceAgent') && !item.sourceAgent.includes(params.get('sourceAgent') ?? '')) return false;
    if (params.get('actor') && !item.actor.includes(params.get('actor') ?? '')) return false;
    if (params.get('projectId') && item.projectId !== params.get('projectId')) return false;
    if (params.get('workspaceId') && item.workspaceId !== params.get('workspaceId')) return false;
    if (params.get('targetRef')) {
      const value = params.get('targetRef') ?? '';
      if (!item.targetRef.includes(value) && !item.artifactRef.includes(value)) return false;
    }
    if (params.get('q')) {
      const value = (params.get('q') ?? '').toLowerCase();
      const haystack = [
        item.targetRef,
        item.artifactRef,
        item.summary,
        item.reason,
        item.actor,
        item.sourceAgent,
        ...item.evidenceRefs,
      ].join('\n').toLowerCase();
      if (!haystack.includes(value)) return false;
    }
    return true;
  });
}

test.describe('Learning Journey UI', () => {
  test('desktop journey covers filters, evidence, diff and operator actions', async ({ page }, testInfo) => {
    const diagnostics = collectBrowserDiagnostics(page);
    const state: JourneyMockState = { detailsStatus: 'ACTIVE' };
    await installJourneyMocks(page, state);

    try {
      await page.goto('/agent-learning/journey');

      await expect(page.getByRole('heading', {
        name: 'Путь обучения',
        exact: true,
      })).toBeVisible();
      await expect(page.getByLabel('Фильтры пути обучения')).toBeVisible();
      await expect(page.getByText('Патч навыка продвинут после успешного replay')).toBeVisible();
      await expect(page.getByText('Кандидат памяти отклонен из-за слабого evidence')).toBeVisible();

      await page.getByLabel('Только риски').check();
      await expect(page).toHaveURL(/hasWarnings=true/);
      await expect(page.getByText('Кандидат памяти отклонен из-за слабого evidence')).toHaveCount(0);
      await expect(page.getByText('Патч навыка продвинут после успешного replay')).toBeVisible();

      await page.getByLabel('С откатом').check();
      await expect(page).toHaveURL(/hasRollback=true/);
      await page.getByLabel('Поиск').fill('trace:safe-1');
      await page.getByRole('textbox', { name: 'Агент' }).fill('agent-learning');
      await page.getByRole('textbox', { name: 'Автор' }).fill(promotedEvent.actor);
      await page.getByRole('textbox', { name: 'Проект' }).fill(promotedEvent.projectId);
      await page.getByRole('textbox', { name: 'Рабочая область' }).fill(promotedEvent.workspaceId);
      await expect(page).toHaveURL(/q=trace%3Asafe-1/);
      await expect(page.getByText('Патч навыка продвинут после успешного replay')).toBeVisible();

      await expect(page.getByText(promotedEvent.sourceTrajectoryId)).toBeVisible();
      await expect(page.getByText(promotedEvent.candidateId)).toBeVisible();
      await expect(page.getByText(promotedEvent.evaluationRunId)).toBeVisible();
      await expect(page.getByText('Почему это знание активно')).toBeVisible();
      await expect(page.getByText('Артефакт уже использовался в среде выполнения: 7 раз.')).toBeVisible();
      await expect(page.getByText('Безопасный предпросмотр: [скрыто], без сырого вывода инструментов.')).toBeVisible();
      await expect(page.getByText('SECRET_TOKEN')).toHaveCount(0);

      await page.getByRole('button', { name: 'Показать изменения' }).click();
      const diffDialog = page.getByRole('dialog', { name: 'Безопасные изменения' });
      await expect(diffDialog).toBeVisible();
      await expect(diffDialog).toHaveAttribute('aria-modal', 'true');
      await expect(diffDialog.getByText('+++ new')).toBeVisible();
      await expect(diffDialog.getByText('SECRET_TOKEN')).toHaveCount(0);
      await diffDialog.getByRole('button', {
        name: 'Закрыть',
        exact: true,
      }).click();

      await page.getByRole('button', { name: 'Архивировать' }).click();
      const archiveDialog = page.getByRole('dialog', { name: 'Архивировать знание?' });
      await archiveDialog.getByRole('button', { name: 'Архивировать' }).click();
      await expect(archiveDialog.getByText('Укажите причину действия')).toBeVisible();
      await archiveDialog.getByLabel('Причина архивирования').fill('Знание устарело после изменения workflow');
      await archiveDialog.getByRole('button', { name: 'Архивировать' }).click();
      await expect.poll(() => state.archiveBody).toEqual({
        actor: 'demo-admin',
        reason: 'Знание устарело после изменения workflow',
        title: '',
      });
      await expect(page.getByText('Архив').first()).toBeVisible();

      await page.getByRole('button', { name: 'Откатить' }).click();
      const rollbackDialog = page.getByRole('dialog', { name: 'Откатить знание?' });
      await rollbackDialog.getByRole('button', { name: 'Откатить' }).click();
      await expect(rollbackDialog.getByText('Укажите причину действия')).toBeVisible();
      await rollbackDialog.getByLabel('Причина отката').fill('После продвижения выросли регрессионные падения');
      await rollbackDialog.getByRole('button', { name: 'Откатить' }).click();
      await expect.poll(() => state.rollbackBody).toEqual({
        actor: 'demo-admin',
        reason: 'После продвижения выросли регрессионные падения',
        title: '',
      });

      await page.getByRole('button', { name: 'Создать задачу' }).click();
      const followUpDialog = page.getByRole('dialog', { name: 'Создать связанную задачу' });
      await followUpDialog.getByRole('button', { name: 'Создать связанную задачу' }).click();
      await expect(followUpDialog.getByText('Укажите заголовок задачи')).toBeVisible();
      await followUpDialog.getByLabel('Заголовок задачи').fill('Уточнить разрешенные режимы выполнения для skill-journey');
      await followUpDialog.getByRole('button', { name: 'Создать связанную задачу' }).click();
      await expect(followUpDialog.getByText('Укажите причину действия')).toBeVisible();
      await followUpDialog.getByLabel('Причина').fill('Нужно уточнить область перед следующим развертыванием');
      await followUpDialog.getByRole('button', { name: 'Создать связанную задачу' }).click();
      await expect.poll(() => state.followUpBody).toEqual({
        actor: 'demo-admin',
        title: 'Уточнить разрешенные режимы выполнения для skill-journey',
        reason: 'Нужно уточнить область перед следующим развертыванием',
      });

      expect(diagnostics.messages).toEqual([]);
    } catch (error) {
      await attachBrowserDiagnostics(page, testInfo, diagnostics.messages);
      throw error;
    } finally {
      diagnostics.dispose();
    }
  });

  test('mobile layout has reachable controls without horizontal overflow', async ({ page }, testInfo) => {
    const diagnostics = collectBrowserDiagnostics(page);
    await installJourneyMocks(page, { detailsStatus: 'ACTIVE' });
    await page.setViewportSize({ width: 390, height: 844 });

    try {
      await page.goto('/agent-learning/journey');
      await expect(page.getByRole('heading', {
        name: 'Путь обучения',
        exact: true,
      })).toBeVisible();
      await expect(page.getByRole('button', { name: 'Показать изменения' })).toBeVisible();
      await expect(page.getByRole('button', { name: 'Создать задачу' })).toBeVisible();
      const overflow = await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth);
      expect(overflow).toBeLessThanOrEqual(1);
      expect(diagnostics.messages).toEqual([]);
    } catch (error) {
      await attachBrowserDiagnostics(page, testInfo, diagnostics.messages);
      throw error;
    } finally {
      diagnostics.dispose();
    }
  });

  test('empty and API error states are shown in Russian', async ({ page }) => {
    await installJourneyMocks(page, { detailsStatus: 'ACTIVE', empty: true });
    await page.goto('/agent-learning/journey');
    await expect(page.getByRole('status', {
      name: 'Событий обучения не найдено',
    })).toBeVisible();

    await page.unroute('**/api/v1/**');
    await installJourneyMocks(page, { detailsStatus: 'ACTIVE', failEvents: true });
    await page.reload();
    await expect(page.getByRole('alert', {
      name: 'Не удалось загрузить путь обучения',
    })).toBeVisible();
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
