import { expect, test } from '@playwright/test';
import type { Page } from '@playwright/test';
import AxeBuilder from '@axe-core/playwright';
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
    await page.getByRole('group', { name: 'Подтверждение выхода' })
      .getByRole('menuitem', { name: 'Выйти' })
      .click();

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

    await fillCredentials(page, 'demo-admin', 'Permanent passphrase 2026!');
    await page.getByRole('button', { name: 'Войти' }).click();

    await expect(page).toHaveURL(/\/welcome$/);
    await expect(page.locator('#root-layout')).toBeVisible();
    expect(state.loginRequests.at(-1)?.body).toEqual({
      username: 'demo-admin',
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

  test('saved dark application theme does not affect the mobile light login', async ({ page }) => {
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
    await expect(page.locator('[data-auth-scroll]')).toHaveAttribute('data-color-mode', 'light');
    await expect(page.getByRole('button', { name: /Включить (?:светлую|тёмную) тему/ })).toHaveCount(0);
    await expect(page.getByRole('complementary', { name: 'QA Agent Platform' })).toBeHidden();

    const username = page.locator('#auth-username');
    const password = page.locator('#auth-password');
    const submit = page.getByRole('button', { name: 'Войти' });
    await expect(username).toHaveAttribute('autocomplete', 'username');
    await expect(username).toHaveAttribute('enterkeyhint', 'next');
    await expect(password).toHaveAttribute('autocomplete', 'current-password');
    await expect(password).toHaveAttribute('enterkeyhint', 'go');
    await expect(submit).toBeEnabled();
    await username.fill('demo-user');
    await expect(submit).toBeEnabled();
    await password.fill('Correct horse battery staple');
    await expect(submit).toBeEnabled();
    await username.fill('   ');
    await expect(submit).toBeEnabled();
    await username.fill('demo-user');
    await expect(submit).toBeEnabled();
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

  test('login remains light for a dark system preference without overwriting the app theme', async ({ page }) => {
    const state = createState(false);
    await installAuthFlowMocks(page, state);
    await page.emulateMedia({ colorScheme: 'dark', reducedMotion: 'reduce' });
    await page.addInitScript(() => {
      window.localStorage.setItem('ui-theme-storage', JSON.stringify({
        state: { theme: 'default', radius: 0.5, colorMode: 'dark' },
        version: 0,
      }));
    });

    await page.goto('/login');
    await expect(page.locator('[data-auth-scroll]')).toHaveAttribute('data-color-mode', 'light');
    await expect(page.getByRole('button', { name: /Включить (?:светлую|тёмную) тему/ })).toHaveCount(0);
    expect(await page.evaluate(() => (
      JSON.parse(window.localStorage.getItem('ui-theme-storage') || '{}').state?.colorMode
    ))).toBe('dark');
    await page.reload();
    await expect(page.locator('[data-auth-scroll]')).toHaveAttribute('data-color-mode', 'light');
  });

  test('login passes serious and critical axe checks in light interaction states', async ({ page }) => {
    const state = createState(false);
    await installAuthFlowMocks(page, state);
    await page.emulateMedia({ reducedMotion: 'reduce' });
    await page.goto('/login');

    const expectNoBlockingViolations = async () => {
      const results = await new AxeBuilder({ page }).analyze();
      const blocking = results.violations.filter(
        ({ impact }) => impact === 'critical' || impact === 'serious',
      );
      expect(
        blocking,
        blocking.map(({ id, help, nodes }) => `${id}: ${help} (${nodes.length})`).join('\n'),
      ).toEqual([]);
    };

    await expectNoBlockingViolations();
    state.loginMode = 'invalid';
    await fillCredentials(page);
    await page.getByRole('button', { name: 'Войти' }).click();
    await expect(page.getByRole('alert')).toBeVisible();
    await expectNoBlockingViolations();
  });

  test('validation and server messages do not shift the authentication controls', async ({ page }) => {
    const state = createState(false);
    state.loginMode = 'invalid';
    await installAuthFlowMocks(page, state);
    await page.emulateMedia({ reducedMotion: 'reduce' });
    await page.setViewportSize({ width: 390, height: 844 });
    await page.goto('/login');
    await expect(page.locator('[data-auth-form]')).toBeVisible();

    const readGeometry = () => page.evaluate(() => {
      const card = document.querySelector<HTMLElement>('[data-auth-form]');
      const username = document.querySelector<HTMLInputElement>('#auth-username');
      const password = document.querySelector<HTMLInputElement>('#auth-password');
      const submit = document.querySelector<HTMLButtonElement>('button[type="submit"]');
      if (!card || !username || !password || !submit) {
        throw new Error('Authentication layout contract is incomplete');
      }
      const rect = (element: HTMLElement) => {
        const box = element.getBoundingClientRect();
        return { top: box.top, bottom: box.bottom, height: box.height };
      };
      return {
        card: rect(card),
        username: rect(username),
        password: rect(password),
        submit: rect(submit),
      };
    });

    const initial = await readGeometry();
    await page.locator('form').evaluate((form) => (form as HTMLFormElement).requestSubmit());
    await expect(page.locator('#auth-username-error')).toBeVisible();
    await expect(page.locator('#auth-password-error')).toBeVisible();
    expect(await readGeometry()).toEqual(initial);
    const inlineErrors = await page.evaluate(() => {
      const usernameLabel = document.querySelector<HTMLElement>('label[for="auth-username"]');
      const passwordLabel = document.querySelector<HTMLElement>('label[for="auth-password"]');
      const usernameError = document.querySelector<HTMLElement>('#auth-username-error');
      const passwordError = document.querySelector<HTMLElement>('#auth-password-error');
      const username = document.querySelector<HTMLInputElement>('#auth-username');
      const password = document.querySelector<HTMLInputElement>('#auth-password');
      if (!usernameLabel || !passwordLabel || !usernameError || !passwordError || !username || !password) {
        throw new Error('Inline validation layout is incomplete');
      }
      const rect = (element: HTMLElement) => element.getBoundingClientRect();
      const usernameLabelRect = rect(usernameLabel);
      const passwordLabelRect = rect(passwordLabel);
      const usernameErrorRect = rect(usernameError);
      const passwordErrorRect = rect(passwordError);
      return {
        username: {
          labelTop: usernameLabelRect.top,
          labelRight: usernameLabelRect.right,
          errorTop: usernameErrorRect.top,
          errorLeft: usernameErrorRect.left,
          errorRight: usernameErrorRect.right,
          inputRight: rect(username).right,
        },
        password: {
          labelTop: passwordLabelRect.top,
          labelRight: passwordLabelRect.right,
          errorTop: passwordErrorRect.top,
          errorLeft: passwordErrorRect.left,
          errorRight: passwordErrorRect.right,
          inputRight: rect(password).right,
        },
      };
    });
    for (const field of Object.values(inlineErrors)) {
      expect(Math.abs(field.errorTop - field.labelTop)).toBeLessThanOrEqual(1);
      expect(field.errorLeft - field.labelRight).toBeGreaterThanOrEqual(8);
      expect(field.errorRight).toBeLessThanOrEqual(field.inputRight + 0.1);
    }

    await fillCredentials(page, 'missing-user', 'wrong-password');
    await page.getByRole('button', { name: 'Войти' }).click();
    await expect(page.getByRole('alert')).toHaveText(
      'Не удалось войти. Проверьте логин и пароль.',
    );
    expect(await readGeometry()).toEqual(initial);

    state.loginMode = 'rate-limited';
    await page.locator('#auth-password').fill('another-wrong-password');
    await page.getByRole('button', { name: 'Войти' }).click();
    await expect(page.getByRole('alert')).toHaveText(
      'Слишком много попыток входа. Подождите перед повтором.',
    );
    expect(await readGeometry()).toEqual(initial);
  });

  test('uses the shadcn login v2 component geometry', async ({ page }) => {
    const state = createState(false);
    await installAuthFlowMocks(page, state);
    await page.setViewportSize({ width: 1280, height: 720 });
    await page.goto('/login');
    await expect(page.locator('[data-auth-form]')).toBeVisible();

    const geometry = await page.evaluate(() => {
      const card = document.querySelector<HTMLElement>('[data-auth-form]');
      const heading = document.querySelector<HTMLElement>('#login-title');
      const input = document.querySelector<HTMLInputElement>('#auth-username');
      const submit = document.querySelector<HTMLButtonElement>('button[type="submit"]');
      if (!card || !heading || !input || !submit) {
        throw new Error('Login component contract is incomplete');
      }
      const cardStyle = getComputedStyle(card);
      const headingStyle = getComputedStyle(heading.parentElement as HTMLElement);
      const inputStyle = getComputedStyle(input);
      const submitStyle = getComputedStyle(submit);
      return {
        cardWidth: card.getBoundingClientRect().width,
        cardPadding: cardStyle.padding,
        cardBorderWidth: cardStyle.borderTopWidth,
        cardRadius: cardStyle.borderRadius,
        headingAlign: headingStyle.textAlign,
        inputHeight: input.getBoundingClientRect().height,
        inputRadius: inputStyle.borderRadius,
        inputShadow: inputStyle.boxShadow,
        submitHeight: submit.getBoundingClientRect().height,
        submitRadius: submitStyle.borderRadius,
      };
    });

    expect(geometry.cardWidth).toBe(384);
    expect(geometry.cardPadding).toBe('24px');
    expect(geometry.cardBorderWidth).toBe('1px');
    expect(geometry.cardRadius).toBe('12px');
    expect(geometry.headingAlign).toBe('left');
    expect(geometry.inputHeight).toBe(44);
    expect(geometry.inputRadius).toBe('6px');
    expect(geometry.inputShadow).not.toBe('none');
    expect(geometry.submitHeight).toBeCloseTo(44, 2);
    expect(geometry.submitRadius).toBe('6px');
  });

  test('phone, tablet, desktop and landscape layouts remain usable', async ({ page }) => {
    const state = createState(false);
    await installAuthFlowMocks(page, state);
    const viewports = [
      { name: 'small phone', width: 320, height: 568 },
      { name: 'phone', width: 390, height: 844 },
      { name: 'tablet portrait', width: 768, height: 1024 },
      { name: 'tablet landscape', width: 1024, height: 768 },
      { name: 'short landscape', width: 844, height: 390 },
      { name: 'desktop', width: 1440, height: 900 },
    ];

    for (const viewport of viewports) {
      await test.step(viewport.name, async () => {
        await page.setViewportSize({ width: viewport.width, height: viewport.height });
        await page.goto('/login');
        await expect(page.getByRole('heading', { name: 'С возвращением' })).toBeVisible();

        const metrics = await page.evaluate(() => {
          const root = document.querySelector<HTMLElement>('[data-auth-scroll]');
          const form = document.querySelector<HTMLElement>('[data-auth-form]');
          const username = document.querySelector<HTMLInputElement>('#auth-username');
          const password = document.querySelector<HTMLInputElement>('#auth-password');
          const submit = document.querySelector<HTMLButtonElement>('button[type="submit"]');
          if (!root || !form || !username || !password || !submit) {
            throw new Error('Login layout is incomplete');
          }
          const formRect = form.getBoundingClientRect();
          const rootRect = root.getBoundingClientRect();
          return {
            documentHorizontalOverflow:
              document.documentElement.scrollWidth - document.documentElement.clientWidth,
            pageHorizontalOverflow: root.scrollWidth - root.clientWidth,
            formRightOverflow: Math.max(0, formRect.right - rootRect.right),
            usernameHeight: username.getBoundingClientRect().height,
            passwordHeight: password.getBoundingClientRect().height,
            submitHeight: submit.getBoundingClientRect().height,
          };
        });

        expect(metrics.documentHorizontalOverflow).toBeLessThanOrEqual(1);
        expect(metrics.pageHorizontalOverflow).toBeLessThanOrEqual(1);
        expect(metrics.formRightOverflow).toBeLessThanOrEqual(1);
        expect(metrics.usernameHeight).toBeGreaterThanOrEqual(43.9);
        expect(metrics.passwordHeight).toBeGreaterThanOrEqual(43.9);
        expect(metrics.submitHeight).toBeGreaterThanOrEqual(43.9);

        const submit = page.getByRole('button', { name: 'Войти' });
        await submit.scrollIntoViewIfNeeded();
        await expect(submit).toBeVisible();
        await expect(submit).toBeInViewport();
      });
    }
  });

  test('200 percent text zoom remains readable and fully reachable on a small phone', async ({ page }) => {
    const state = createState(false);
    await installAuthFlowMocks(page, state);
    await page.setViewportSize({ width: 320, height: 568 });
    await page.goto('/login');
    await page.evaluate(() => {
      document.documentElement.style.fontSize = '200%';
    });

    const metrics = await page.evaluate(() => {
      const root = document.querySelector<HTMLElement>('[data-auth-scroll]');
      const heading = document.querySelector<HTMLElement>('#login-title');
      if (!root || !heading) throw new Error('Login layout was not rendered');
      return {
        documentHorizontalOverflow:
          document.documentElement.scrollWidth - document.documentElement.clientWidth,
        pageHorizontalOverflow: root.scrollWidth - root.clientWidth,
        headingFontSize: Number.parseFloat(getComputedStyle(heading).fontSize),
      };
    });

    expect(metrics.documentHorizontalOverflow).toBeLessThanOrEqual(1);
    expect(metrics.pageHorizontalOverflow).toBeLessThanOrEqual(1);
    expect(metrics.headingFontSize).toBeGreaterThanOrEqual(48);
    const submit = page.getByRole('button', { name: 'Войти' });
    await submit.scrollIntoViewIfNeeded();
    await expect(submit).toBeVisible();
    await expect(submit).toBeInViewport();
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
