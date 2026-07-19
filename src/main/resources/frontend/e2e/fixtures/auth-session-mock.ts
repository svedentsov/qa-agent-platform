import type { Page } from '@playwright/test';

export const E2E_AUTH_PROFILE = {
  username: 'svedentsov@gmail.com',
  userId: '1',
  displayName: 'Игорь Сведенцов',
  email: 'svedentsov@gmail.com',
  initials: 'ИС',
  roles: ['ROLE_ADMIN'],
  permissions: ['AGENTOPS_MANAGE'],
};

const jsonHeaders = {
  'cache-control': 'no-store',
  'content-type': 'application/json; charset=utf-8',
};

/**
 * Keeps existing mocked UI journeys authenticated after the application starts
 * bootstrapping its identity from the server. Register this after a spec's broad
 * API route because Playwright evaluates page routes newest first.
 */
export async function installAuthenticatedSessionMock(page: Page): Promise<void> {
  await page.route('**/api/v1/auth/**', async (route) => {
    const request = route.request();
    const { pathname } = new URL(request.url());
    const method = request.method();

    if (pathname === '/api/v1/auth/me' && method === 'GET') {
      await route.fulfill({
        status: 200,
        headers: jsonHeaders,
        body: JSON.stringify({ user: E2E_AUTH_PROFILE }),
      });
      return;
    }

    if (pathname === '/api/v1/auth/login' && method === 'POST') {
      await route.fulfill({
        status: 200,
        headers: jsonHeaders,
        body: JSON.stringify({ user: E2E_AUTH_PROFILE }),
      });
      return;
    }

    if (pathname === '/api/v1/auth/logout' && method === 'POST') {
      await route.fulfill({ status: 204, headers: { 'cache-control': 'no-store' } });
      return;
    }

    await route.fulfill({
      status: 404,
      headers: jsonHeaders,
      body: JSON.stringify({ code: 'AUTH_MOCK_ROUTE_NOT_FOUND', message: `${method} ${pathname}` }),
    });
  });
}
