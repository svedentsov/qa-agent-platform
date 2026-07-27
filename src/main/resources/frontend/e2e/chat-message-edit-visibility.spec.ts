import { expect, test } from '@playwright/test';
import type { Page } from '@playwright/test';
import { installAuthenticatedSessionMock } from './fixtures/auth-session-mock';

const sessionId = '00000000-0000-4000-8000-000000000201';
const now = '2026-07-26T14:00:00.000Z';
const originalPrompt = 'Обычный пользователь может добавить не более 37 единиц товара.';

const jsonHeaders = {
  'content-type': 'application/json; charset=utf-8',
};

async function installChatMocks(page: Page) {
  await page.route('**/api/v1/**', async (route) => {
    const request = route.request();
    const url = new URL(request.url());
    const apiPath = url.pathname.replace('/api/v1', '') || '/';
    const method = request.method();

    if (apiPath === '/chats' && method === 'GET') {
      await route.fulfill({
        status: 200,
        headers: jsonHeaders,
        body: JSON.stringify([{
          sessionId,
          chatName: 'Регрессия редактирования сообщения',
          lastMessageContent: 'Правило принято.',
          lastMessageTimestamp: now,
          activeBranches: {},
        }]),
      });
      return;
    }

    if (apiPath === `/chats/${sessionId}/messages` && method === 'GET') {
      await route.fulfill({
        status: 200,
        headers: jsonHeaders,
        body: JSON.stringify([
          {
            id: 'edit-user-1',
            parentId: null,
            role: 'USER',
            content: originalPrompt,
            createdAt: now,
            interactionMode: 'AGENT',
          },
          {
            id: 'edit-assistant-1',
            parentId: 'edit-user-1',
            role: 'ASSISTANT',
            content: 'Правило принято.',
            createdAt: now,
            interactionMode: 'AGENT',
          },
        ]),
      });
      return;
    }

    if (apiPath === '/models' && method === 'GET') {
      await route.fulfill({
        status: 200,
        headers: jsonHeaders,
        body: JSON.stringify([]),
      });
      return;
    }

    if (
      ['/registry/agents', '/files', '/knowledge-base', '/system-prompts']
        .includes(apiPath)
      && method === 'GET'
    ) {
      await route.fulfill({
        status: 200,
        headers: jsonHeaders,
        body: JSON.stringify(apiPath === '/files'
          ? { content: [], totalPages: 0, totalElements: 0, number: 0, size: 20 }
          : []),
      });
      return;
    }

    if (apiPath === '/settings' && method === 'GET') {
      await route.fulfill({ status: 200, headers: jsonHeaders, body: '{}' });
      return;
    }

    if (apiPath === '/system/metrics' && method === 'GET') {
      await route.fulfill({
        status: 200,
        headers: jsonHeaders,
        body: JSON.stringify({
          cpuUsage: 0,
          memory: { usedMb: 0, totalMb: 1, usagePercent: 0 },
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

test('a normal pointer click opens the editor for a hidden user-message action', async ({ page }) => {
  await installChatMocks(page);
  await page.goto(`/chat?sessionId=${sessionId}`);

  const userMessage = page.locator('[data-chat-message-type="user"]');
  await expect(userMessage).toContainText(originalPrompt);

  const actions = userMessage.locator('[data-chat-message-actions="true"]');
  const editButton = actions.getByRole('button', { name: 'Редактировать' });

  await expect(editButton).toHaveCount(1);
  await expect(actions).toHaveCSS('pointer-events', 'auto');
  await editButton.click();

  const editor = userMessage.getByRole('textbox', { name: 'Редактирование сообщения' });
  await expect(editor).toBeVisible();
  await expect(editor).toHaveValue(originalPrompt);
});
