import AxeBuilder from '@axe-core/playwright';
import { expect, test, type Page } from '@playwright/test';

const PROJECT_ID = '038c43ce-ce1a-4edd-9b4d-a035009f1a4f';

const headers = {
  'cache-control': 'no-store',
  'content-type': 'application/json; charset=utf-8',
};

async function installProfileBuilderMocks(page: Page): Promise<void> {
  await page.route('**/api/v1/**', async (route) => {
    const request = route.request();
    const { pathname } = new URL(request.url());
    const respond = async (body: unknown, status = 200) => route.fulfill({
      status,
      headers,
      body: JSON.stringify(body),
    });

    if (pathname === '/api/v1/auth/me') {
      await respond({
        user: {
          userId: '00000000-0000-0000-0000-000000000010',
          username: 'profile-audit@example.test',
          displayName: 'Profile accessibility audit',
          email: 'profile-audit@example.test',
          initials: 'PA',
          roles: ['ADMIN', 'ROLE_ADMIN'],
          permissions: [
            'PLATFORM_USE',
            'PUSH_QUALITY_PROFILE_READ',
            'PUSH_QUALITY_PROFILE_EDIT',
            'PUSH_QUALITY_PROMPT_EDIT',
            'PUSH_QUALITY_PROMPT_CALIBRATE',
            'PUSH_QUALITY_PROFILE_PUBLISH',
          ],
          mustChangePassword: false,
        },
      });
      return;
    }

    if (pathname === '/api/v1/push-quality/projects') {
      await respond([{
        id: PROJECT_ID,
        name: 'Проект проверки профилей',
        status: 'ACTIVE',
        createdBy: 'profile-audit',
        createdAt: '2026-08-02T15:00:00Z',
        updatedAt: '2026-08-02T15:00:00Z',
        totalTestCases: 0,
        activeTestCases: 0,
        draftTestCases: 0,
      }]);
      return;
    }

    if (pathname.endsWith('/push-evaluation-profile-catalog')) {
      await respond({ contractVersion: 'push-profile-builder-ui-v1' });
      return;
    }

    if (pathname.endsWith('/push-evaluation-profile-families')) {
      await respond([]);
      return;
    }

    if (pathname === '/api/v1/system/metrics') {
      await respond({
        cpuUsage: 10,
        memory: { usedMb: 512, totalMb: 4096, usagePercent: 12.5 },
        gpu: null,
      });
      return;
    }

    await respond([]);
  });
}

async function expectNoBlockingAxeViolations(page: Page): Promise<void> {
  const result = await new AxeBuilder({ page })
    .exclude('[data-tabster-dummy]')
    .analyze();
  const blocking = result.violations.filter(
    (violation) => violation.impact === 'critical'
      || violation.impact === 'serious',
  );
  expect(
    blocking,
    blocking.map((violation) => `${violation.id}: ${violation.help}`).join('\n'),
  ).toEqual([]);
}

async function expectNoHorizontalPageOverflow(page: Page): Promise<void> {
  const dimensions = await page.evaluate(() => ({
    clientWidth: document.documentElement.clientWidth,
    scrollWidth: document.documentElement.scrollWidth,
  }));
  expect(dimensions.scrollWidth).toBeLessThanOrEqual(dimensions.clientWidth + 1);
}

async function expectResolvedAriaReferences(page: Page): Promise<void> {
  const unresolved = await page.evaluate(() => {
    const attributes = [
      'aria-activedescendant',
      'aria-controls',
      'aria-describedby',
      'aria-labelledby',
      'aria-owns',
    ];
    return Array.from(document.querySelectorAll('*')).flatMap((element) => (
      attributes.flatMap((attribute) => {
        const value = element.getAttribute(attribute);
        if (!value) return [];
        return value.trim().split(/\s+/)
          .filter((id) => !document.getElementById(id))
          .map((id) => ({ attribute, id, tag: element.tagName }));
      })
    ));
  });
  expect(unresolved).toEqual([]);
}

async function closeResponsiveProjectPicker(page: Page): Promise<void> {
  const serverNotice = page.getByText('Черновики подключены к серверу.');
  if (await serverNotice.isVisible()) return;
  const closeButton = page.getByRole('button', {
    name: 'Скрыть список проектов',
  });
  if (await closeButton.isVisible()) {
    await closeButton.click();
    return;
  }
  const selectedProject = page.getByText('Проект проверки профилей', {
    exact: true,
  });
  if (await selectedProject.isVisible()) {
    await selectedProject.click();
  }
}

const viewports = [
  { label: 'desktop', width: 1440, height: 900 },
  { label: 'mobile', width: 390, height: 844 },
  { label: 'zoom-200-equivalent', width: 720, height: 450 },
] as const;

test.describe('Push profile builder accessibility gate', () => {
  for (const viewport of viewports) {
    test(`catalog and seven-step builder · ${viewport.label}`, async ({ page }) => {
      const pageErrors: string[] = [];
      page.on('pageerror', (error) => pageErrors.push(error.message));
      await installProfileBuilderMocks(page);
      await page.setViewportSize({
        width: viewport.width,
        height: viewport.height,
      });

      await page.goto(
        `/ai-agent-testing/push-quality/profiles?projectId=${PROJECT_ID}`,
        { waitUntil: 'domcontentloaded' },
      );

      await expect(page.getByRole('heading', { name: 'Профили проверки' }))
        .toBeVisible();
      await expect(page.locator('[data-push-profile-builder="ui-3"]'))
        .toHaveCount(1);
      await closeResponsiveProjectPicker(page);
      await expect(page.getByText('Черновики подключены к серверу.'))
        .toBeVisible();
      await expect(page.getByRole('group', {
        name: 'Черновики подключены к серверу.',
      })).toBeVisible();
      await expectNoHorizontalPageOverflow(page);
      await expectResolvedAriaReferences(page);
      await expectNoBlockingAxeViolations(page);

      await page.goto(
        `/ai-agent-testing/push-quality/profiles/new?projectId=${PROJECT_ID}`,
        { waitUntil: 'domcontentloaded' },
      );
      await closeResponsiveProjectPicker(page);
      await expect(page.getByText('Шаг 1 из 7')).toBeVisible();
      const steps = page.getByRole('navigation', { name: 'Шаги конструктора' })
        .getByRole('button');
      await expect(steps).toHaveCount(7);
      await expect(steps.first()).toHaveAttribute('aria-current', 'step');
      await expect(page.locator('main main')).toHaveCount(0);
      await steps.first().focus();
      await page.keyboard.press('Tab');
      await expect(steps.nth(1)).toBeFocused();
      await expectNoHorizontalPageOverflow(page);
      await expectResolvedAriaReferences(page);
      await expectNoBlockingAxeViolations(page);
      expect(pageErrors).toEqual([]);
    });
  }

  test('raw prompt editor stays plain-text and exposes protection as read-only', async ({ page }) => {
    await installProfileBuilderMocks(page);
    await page.goto(
      `/ai-agent-testing/push-quality/profiles/new?projectId=${PROJECT_ID}`,
      { waitUntil: 'domcontentloaded' },
    );

    await page.getByRole('button', { name: /Промпты Сырые промпты/ }).click();
    await page.getByRole('button', { name: 'Понимаю, открыть редактор' }).click();

    await expect(page.getByRole('textbox', {
      name: 'Сырой промпт: Факты и обещания',
    })).toBeVisible();
    await expect(page.locator('textarea')).toHaveCount(1);
    await expect(page.locator('[contenteditable="true"]')).toHaveCount(0);
    await page.getByText('Посмотреть итоговую инструкцию').click();
    await expect(page.getByText(/ЗАЩИТА ПЛАТФОРМЫ/)).toBeVisible();
    await expect(page.getByText(
      /Формат ответа, модель и защитная оболочка не редактируются/,
    )).toBeVisible();
    await expectNoBlockingAxeViolations(page);
  });
});
