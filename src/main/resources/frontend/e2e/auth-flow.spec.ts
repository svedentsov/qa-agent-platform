import { expect, test } from '@playwright/test';
import type { Page } from '@playwright/test';
import { E2E_AUTH_PROFILE } from './fixtures/auth-session-mock';

type LoginMode = 'success' | 'invalid' | 'rate-limited';

type AuthFlowProfile = typeof E2E_AUTH_PROFILE & { mustChangePassword?: boolean };

type AuthFlowState = {
  authenticated: boolean;
  loginMode: LoginMode;
  meCalls: number;
  loginRequests: Array<{
    body: Record<string, unknown>;
    csrfHeader?: string;
  }>;
  logoutRequests: Array<{ csrfHeader?: string }>;
  changePasswordRequests: Array<{
    body: Record<string, unknown>;
    csrfHeader?: string;
  }>;
  protectedEndpointUnauthorized: boolean;
  profile: AuthFlowProfile;
};

const jsonHeaders = {
  'cache-control': 'no-store',
  'content-type': 'application/json; charset=utf-8',
};

const createState = (authenticated = false): AuthFlowState => ({
  authenticated,
  loginMode: 'success',
  meCalls: 0,
  loginRequests: [],
  logoutRequests: [],
  changePasswordRequests: [],
  protectedEndpointUnauthorized: false,
  profile: { ...E2E_AUTH_PROFILE },
});

async function installAuthFlowMocks(page: Page, state: AuthFlowState): Promise<void> {
  await page.context().addCookies([{
    name: 'XSRF-TOKEN',
    value: 'e2e-csrf-token',
    domain: '127.0.0.1',
    path: '/',
    sameSite: 'Lax',
  }]);

  // Keep the authenticated shell deterministic without coupling these tests to
  // unrelated feature APIs. The exact auth handler is deliberately registered last.
  await page.route('**/api/v1/**', async (route) => {
    const request = route.request();
    const { pathname } = new URL(request.url());

    if (pathname === '/api/v1/users/me/password' && request.method() === 'POST') {
      state.changePasswordRequests.push({
        body: JSON.parse(request.postData() || '{}') as Record<string, unknown>,
        csrfHeader: request.headers()['x-xsrf-token'],
      });
      state.authenticated = false;
      state.profile = { ...state.profile, mustChangePassword: false };
      await route.fulfill({ status: 204, headers: { 'cache-control': 'no-store' } });
      return;
    }

    if (pathname === '/api/v1/session-probe' && state.protectedEndpointUnauthorized) {
      await route.fulfill({
        status: 401,
        headers: jsonHeaders,
        body: JSON.stringify({ code: 'UNAUTHENTICATED', message: 'Session expired' }),
      });
      return;
    }

    if (pathname === '/api/v1/system/metrics') {
      await route.fulfill({
        status: 200,
        headers: jsonHeaders,
        body: JSON.stringify({
          cpuUsage: 12,
          memory: { usedMb: 1024, totalMb: 8192, usagePercent: 12.5 },
          gpu: null,
        }),
      });
      return;
    }

    await route.fulfill({
      status: 200,
      headers: jsonHeaders,
      body: request.method() === 'GET' ? '[]' : '{}',
    });
  });

  await page.route('**/api/v1/auth/**', async (route) => {
    const request = route.request();
    const { pathname } = new URL(request.url());
    const method = request.method();

    if (pathname === '/api/v1/auth/me' && method === 'GET') {
      state.meCalls += 1;
      if (state.authenticated) {
        await route.fulfill({
          status: 200,
          headers: jsonHeaders,
          body: JSON.stringify({ user: state.profile }),
        });
      } else {
        await route.fulfill({
          status: 401,
          headers: jsonHeaders,
          body: JSON.stringify({ code: 'UNAUTHENTICATED', message: 'Authentication required' }),
        });
      }
      return;
    }

    if (pathname === '/api/v1/auth/login' && method === 'POST') {
      state.loginRequests.push({
        body: JSON.parse(request.postData() || '{}') as Record<string, unknown>,
        csrfHeader: request.headers()['x-xsrf-token'],
      });

      if (state.loginMode === 'invalid') {
        await route.fulfill({
          status: 401,
          headers: jsonHeaders,
          body: JSON.stringify({ code: 'INVALID_CREDENTIALS', message: 'Do not expose account state' }),
        });
        return;
      }
      if (state.loginMode === 'rate-limited') {
        await route.fulfill({
          status: 429,
          headers: { ...jsonHeaders, 'retry-after': '2' },
          body: JSON.stringify({
            code: 'TOO_MANY_ATTEMPTS',
            message: 'Too many attempts',
            retryAfterSeconds: 2,
          }),
        });
        return;
      }

      state.authenticated = true;
      await route.fulfill({
        status: 200,
        headers: jsonHeaders,
        body: JSON.stringify({ user: state.profile }),
      });
      return;
    }

    if (pathname === '/api/v1/auth/logout' && method === 'POST') {
      state.logoutRequests.push({ csrfHeader: request.headers()['x-xsrf-token'] });
      state.authenticated = false;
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

async function fillCredentials(page: Page, username = 'e2e-admin', password = 'correct horse battery staple') {
  await page.locator('#auth-username').fill(username);
  await page.locator('#auth-password').fill(password);
}

test.describe('Authentication UI contract', () => {
  test('anonymous deep link is replaced by login without mounting protected chrome', async ({ page }) => {
    const state = createState(false);
    await installAuthFlowMocks(page, state);
    await page.addInitScript(() => {
      const trackedWindow = window as Window & { __protectedShellMounted?: boolean };
      trackedWindow.__protectedShellMounted = false;
      const observer = new MutationObserver(() => {
        if (document.querySelector('#root-layout')) trackedWindow.__protectedShellMounted = true;
      });
      observer.observe(document, { childList: true, subtree: true });
    });

    await page.goto('/welcome?source=e2e');
    await expect(page.getByRole('heading', { name: 'С возвращением' })).toBeVisible();

    const current = new URL(page.url());
    expect(current.pathname).toBe('/login');
    expect(current.searchParams.get('returnTo')).toBe('/welcome?source=e2e');
    await expect(page.locator('#root-layout')).toHaveCount(0);
    expect(await page.evaluate(() => (
      window as Window & { __protectedShellMounted?: boolean }
    ).__protectedShellMounted)).toBe(false);
    expect(state.meCalls).toBe(1);
  });

  test('invalid credentials stay generic and throttling exposes a bounded retry state', async ({ page }) => {
    const state = createState(false);
    state.loginMode = 'invalid';
    await installAuthFlowMocks(page, state);
    await page.goto('/login');
    await expect(page.getByRole('button', { name: 'Войти' })).toBeEnabled();

    await fillCredentials(page, 'missing-user', 'wrong-password');
    await page.getByRole('button', { name: 'Войти' }).click();
    await expect(page.getByRole('alert')).toHaveText('Не удалось войти. Проверьте логин и пароль.');
    expect(state.loginRequests[0]).toEqual({
      body: { username: 'missing-user', password: 'wrong-password' },
      csrfHeader: 'e2e-csrf-token',
    });

    state.loginMode = 'rate-limited';
    await page.locator('#auth-password').fill('another-wrong-password');
    await page.getByRole('button', { name: 'Войти' }).click();
    await expect(page.getByRole('alert')).toHaveText('Слишком много попыток входа. Подождите перед повтором.');
    await expect(page.getByRole('button', { name: /Повторить через [12] с/ })).toBeDisabled();
  });

  test('successful login returns to a safe deep link with history replacement', async ({ page }) => {
    const state = createState(false);
    await installAuthFlowMocks(page, state);
    await page.goto('/login?returnTo=%2Fwelcome%3Fsource%3Dauth');
    await expect(page.getByRole('button', { name: 'Войти' })).toBeEnabled();
    const historyLength = await page.evaluate(() => window.history.length);

    await fillCredentials(page);
    await page.getByRole('button', { name: 'Войти' }).click();

    await expect(page).toHaveURL(/\/welcome\?source=auth$/);
    await expect(page.locator('#root-layout')).toBeVisible();
    await expect(page.locator('#auth-username')).toHaveCount(0);
    expect(await page.evaluate(() => window.history.length)).toBe(historyLength);
    expect(state.authenticated).toBe(true);
  });

  test('external returnTo is rejected in favor of the authenticated default', async ({ page }) => {
    const state = createState(false);
    await installAuthFlowMocks(page, state);
    const unsafe = encodeURIComponent('https://attacker.example/phishing');
    await page.goto(`/login?returnTo=${unsafe}`);
    await expect(page.getByRole('button', { name: 'Войти' })).toBeEnabled();

    await fillCredentials(page);
    await page.getByRole('button', { name: 'Войти' }).click();

    await expect(page).toHaveURL(/\/welcome$/);
    expect(new URL(page.url()).hostname).toBe('127.0.0.1');
  });

  test('logout sends CSRF, clears protected UI and remains anonymous after reload', async ({ page }) => {
    const state = createState(true);
    await installAuthFlowMocks(page, state);
    await page.goto('/welcome');
    await expect(page.locator('#root-layout')).toBeVisible();
    await page.evaluate(() => {
      window.localStorage.setItem('agents.customAgents.v1', 'sensitive prompt');
      window.localStorage.setItem('qa-agent-platform:data-tools-history', 'sensitive history');
      window.localStorage.setItem('tms_generation_history', 'sensitive project history');
      window.localStorage.setItem('schedule.timeline.view.v1', 'sensitive handler query');
      window.localStorage.setItem('toggle-group:/projects/project-42:list,board', 'board');
      window.localStorage.setItem(
        'ui-theme-storage',
        JSON.stringify({ state: { theme: 'default', radius: 0.5, colorMode: 'light' }, version: 0 }),
      );
      window.sessionStorage.setItem('requirementMatchingTask_project-42', 'sensitive task');
    });

    await page.getByRole('button', { name: 'Меню пользователя' }).click();
    await page.getByRole('menuitem', { name: 'Выйти' }).click();
    await page.getByRole('menuitem', { name: 'Подтвердить выход' }).click();

    await expect(page).toHaveURL(/\/login\?reason=logged-out$/);
    await expect(page.getByText('Вы безопасно вышли из системы.')).toBeVisible();
    await expect(page.locator('#root-layout')).toHaveCount(0);
    expect(state.logoutRequests).toEqual([{ csrfHeader: 'e2e-csrf-token' }]);
    expect(state.authenticated).toBe(false);
    expect(await page.evaluate(() => ({
      customAgents: window.localStorage.getItem('agents.customAgents.v1'),
      dataToolsHistory: window.localStorage.getItem('qa-agent-platform:data-tools-history'),
      generationHistory: window.localStorage.getItem('tms_generation_history'),
      scheduleView: window.localStorage.getItem('schedule.timeline.view.v1'),
      scopedToggle: window.localStorage.getItem('toggle-group:/projects/project-42:list,board'),
      traceabilityTask: window.sessionStorage.getItem('requirementMatchingTask_project-42'),
      theme: window.localStorage.getItem('ui-theme-storage'),
    }))).toEqual({
      customAgents: null,
      dataToolsHistory: null,
      generationHistory: null,
      scheduleView: null,
      scopedToggle: null,
      traceabilityTask: null,
      theme: JSON.stringify({ state: { theme: 'default', radius: 0.5, colorMode: 'light' }, version: 0 }),
    });

    await page.reload();
    await expect(page.getByRole('heading', { name: 'С возвращением' })).toBeVisible();
    await expect(page.locator('#root-layout')).toHaveCount(0);
  });

  test('temporary credential is restricted until password change and requires a fresh login', async ({ page }) => {
    const state = createState(true);
    state.profile = { ...E2E_AUTH_PROFILE, mustChangePassword: true };
    await installAuthFlowMocks(page, state);

    await page.goto('/welcome');
    await expect(page.getByRole('heading', { name: 'Задайте постоянный пароль' })).toBeVisible();
    await expect(page.locator('#root-layout')).toHaveCount(0);

    await page.getByLabel('Текущий временный пароль').fill('Temporary credential 2026!');
    await page.getByLabel('Новый пароль', { exact: true }).fill('Permanent passphrase 2026!');
    await page.getByLabel('Повторите новый пароль').fill('Permanent passphrase 2026!');
    await page.getByRole('button', { name: 'Изменить пароль' }).click();

    await expect(page).toHaveURL(/\/login\?returnTo=%2Fwelcome&reason=password-changed$/);
    await expect(page.getByText('Пароль изменён. Войдите снова с новым паролем.')).toBeVisible();
    expect(state.changePasswordRequests).toEqual([{
      body: {
        currentPassword: 'Temporary credential 2026!',
        newPassword: 'Permanent passphrase 2026!',
      },
      csrfHeader: 'e2e-csrf-token',
    }]);
    expect(state.authenticated).toBe(false);

    await fillCredentials(page, 'svedentsov@gmail.com', 'Permanent passphrase 2026!');
    await page.getByRole('button', { name: 'Войти' }).click();

    await expect(page).toHaveURL(/\/welcome$/);
    await expect(page.locator('#root-layout')).toBeVisible();
    expect(state.loginRequests.at(-1)?.body).toEqual({
      username: 'svedentsov@gmail.com',
      password: 'Permanent passphrase 2026!',
    });
  });

  test('a protected API 401 expires the session and preserves the current route', async ({ page }) => {
    const state = createState(true);
    await installAuthFlowMocks(page, state);
    await page.goto('/welcome?panel=agents');
    await expect(page.locator('#root-layout')).toBeVisible();

    state.authenticated = false;
    state.protectedEndpointUnauthorized = true;
    const status = await page.evaluate(async () => (await fetch('/api/v1/session-probe')).status);
    expect(status).toBe(401);

    await expect(page.getByText('Сессия завершилась. Войдите снова, чтобы продолжить с прежней страницы.')).toBeVisible();
    const current = new URL(page.url());
    expect(current.pathname).toBe('/login');
    expect(current.searchParams.get('reason')).toBe('session-expired');
    expect(current.searchParams.get('returnTo')).toBe('/welcome?panel=agents');
    await expect(page.locator('#root-layout')).toHaveCount(0);
  });

  test('mobile dark login keeps semantic controls reachable without overflow', async ({ page }) => {
    const state = createState(false);
    await installAuthFlowMocks(page, state);
    await page.emulateMedia({ reducedMotion: 'reduce' });
    await page.setViewportSize({ width: 390, height: 844 });
    await page.addInitScript(() => {
      window.localStorage.setItem('ui-theme-storage', JSON.stringify({
        state: { theme: 'default', radius: 0.5, colorMode: 'dark' },
        version: 0,
      }));
    });

    await page.goto('/login');
    await expect(page.getByRole('heading', { name: 'С возвращением' })).toBeVisible();
    await expect(page.locator('html')).toHaveAttribute('data-color-mode', 'dark');
    await expect(page.getByRole('complementary', { name: 'QA Agent Platform' })).toBeHidden();

    const username = page.locator('#auth-username');
    const password = page.locator('#auth-password');
    await expect(username).toHaveAttribute('autocomplete', 'username');
    await expect(password).toHaveAttribute('autocomplete', 'current-password');
    await fillCredentials(page);
    await page.getByRole('button', { name: 'Показать пароль' }).click();
    await expect(password).toHaveAttribute('type', 'text');
    await expect(page.getByRole('button', { name: 'Скрыть пароль' })).toHaveAttribute('aria-pressed', 'true');

    await username.focus();
    await page.keyboard.press('Tab');
    await expect(password).toBeFocused();
    await page.keyboard.press('Tab');
    await expect(page.getByRole('button', { name: 'Скрыть пароль' })).toBeFocused();

    const overflow = await page.evaluate(() => (
      document.documentElement.scrollWidth - document.documentElement.clientWidth
    ));
    expect(overflow).toBeLessThanOrEqual(1);
  });

  test('wide short viewport keeps the complete form reachable without horizontal overflow', async ({ page }) => {
    const state = createState(false);
    await installAuthFlowMocks(page, state);
    await page.setViewportSize({ width: 1100, height: 420 });

    await page.goto('/login');
    await expect(page.locator('#auth-username')).toBeVisible();

    const metrics = await page.evaluate(() => {
      const authPage = document.querySelector<HTMLElement>('#auth-username')?.closest('main')?.parentElement;
      if (!authPage) throw new Error('Auth page root was not rendered');
      return {
        clientHeight: authPage.clientHeight,
        scrollHeight: authPage.scrollHeight,
        horizontalOverflow: authPage.scrollWidth - authPage.clientWidth,
      };
    });
    expect(metrics.scrollHeight).toBeGreaterThanOrEqual(metrics.clientHeight);
    expect(metrics.horizontalOverflow).toBeLessThanOrEqual(1);

    await expect(page.locator('#auth-username')).toBeInViewport();
    await expect(page.locator('#auth-password')).toBeInViewport();
    const submit = page.getByRole('button', { name: 'Войти' });
    await submit.scrollIntoViewIfNeeded();
    await expect(submit).toBeVisible();
    await expect(submit).toBeInViewport();
  });
});
