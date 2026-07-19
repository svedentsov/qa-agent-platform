import { expect, test, type Page } from '@playwright/test';

const headers = {
  'cache-control': 'no-store',
  'content-type': 'application/json; charset=utf-8',
};

test.beforeEach(async ({ page }) => {
  await page.route('**/api/v1/**', async (route) => {
    const request = route.request();
    const { pathname } = new URL(request.url());

    if (pathname === '/api/v1/auth/me' && request.method() === 'GET') {
      await route.fulfill({
        status: 200,
        headers,
        body: JSON.stringify({
          user: {
            userId: 'settings-admin',
            username: 'admin@example.test',
            displayName: 'Администратор',
            email: 'admin@example.test',
            roles: ['ADMIN'],
            permissions: ['SYSTEM_SETTINGS_VIEW', 'SYSTEM_SETTINGS_MANAGE', 'PLATFORM_USE'],
            mustChangePassword: false,
          },
        }),
      });
      return;
    }

    if (pathname === '/api/v1/settings' && request.method() === 'GET') {
      await route.fulfill({ status: 200, headers, body: '{}' });
      return;
    }

    if (pathname === '/api/v1/models' && request.method() === 'GET') {
      await route.fulfill({ status: 200, headers, body: '[]' });
      return;
    }

    if (pathname === '/api/v1/chats' && request.method() === 'GET') {
      await route.fulfill({ status: 200, headers, body: '[]' });
      return;
    }

    await route.fulfill({ status: 200, headers, body: '{}' });
  });
});

const openSettingsOverCurrentPage = async (page: Page) => {
  await page.goto('/docs');

  const background = page.locator('#root-layout');
  await expect(background).toBeVisible();
  await background.evaluate((element) => element.setAttribute('data-settings-background', 'preserved'));

  await page.locator('[data-sidebar-footer-trigger="true"]').click();
  await page.getByRole('menuitem', { name: 'Настройки' }).click();

  await expect(page).toHaveURL(/\/docs$/);
  await expect(background).toHaveAttribute('data-settings-background', 'preserved');
};

test('settings use the ChatGPT-style modal layout and remain keyboard operable', async ({ page }) => {
  const runtimeErrors: string[] = [];
  page.on('pageerror', (error) => runtimeErrors.push(error.message));
  page.on('console', (message) => {
    if (message.type() === 'error') runtimeErrors.push(message.text());
  });

  await openSettingsOverCurrentPage(page);

  const dialog = page.getByRole('dialog', { name: 'Настройки' });
  await expect(dialog).toBeVisible();
  await expect(dialog).toHaveCSS('width', '680px');
  await expect(dialog).toHaveCSS('height', '600px');

  const generalTab = dialog.getByRole('tab', { name: 'Общее' });
  await expect(generalTab).toHaveAttribute('aria-selected', 'true');
  await expect(dialog.getByRole('tabpanel', { name: 'Общее' })).toBeVisible();
  await expect(dialog.getByText('Учётная запись', { exact: true })).toBeVisible();

  const modelTab = dialog.getByRole('tab', { name: 'Языковая модель' });
  await modelTab.click();
  await expect(page).toHaveURL(/\/docs$/);
  await expect(modelTab).toHaveAttribute('aria-selected', 'true');
  await expect(dialog.getByRole('heading', { name: 'Языковая модель' })).toBeVisible();

  await page.keyboard.press('Escape');
  await expect(page).toHaveURL(/\/docs$/);
  await expect(dialog).toBeHidden();
  expect(runtimeErrors).toEqual([]);
});

test('settings become a full-screen horizontal-tab dialog on a narrow viewport', async ({ page }) => {
  await openSettingsOverCurrentPage(page);
  await page.setViewportSize({ width: 390, height: 844 });

  const dialog = page.getByRole('dialog', { name: 'Настройки' });
  await expect(dialog).toBeVisible();
  await expect(dialog).toHaveCSS('width', '390px');
  await expect(dialog).toHaveCSS('height', '844px');

  const tabList = dialog.getByRole('tablist', { name: 'Разделы настроек' });
  await expect(tabList).toHaveCSS('flex-direction', 'row');
  await expect(dialog.getByRole('tab', { name: 'Общее' })).toHaveAttribute('aria-selected', 'true');
  await expect(dialog.getByRole('button', { name: 'Закрыть' })).toBeVisible();
});
