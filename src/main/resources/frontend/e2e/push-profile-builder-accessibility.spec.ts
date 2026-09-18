import AxeBuilder from '@axe-core/playwright';
import { expect, test, type Page } from '@playwright/test';

const PROJECT_ID = '038c43ce-ce1a-4edd-9b4d-a035009f1a4f';
const DRAFT_ID = '138c43ce-ce1a-4edd-9b4d-a035009f1a4f';
const FAMILY_ID = '238c43ce-ce1a-4edd-9b4d-a035009f1a4f';

const profileDraft = {
  id: DRAFT_ID,
  projectId: PROJECT_ID,
  profileFamilyId: FAMILY_ID,
  status: 'DRAFT',
  revision: 1,
  form: {
    schemaVersion: 'push-evaluation-profile-v1',
    name: 'Профиль доступности',
    description: 'Структурированный серверный черновик',
    preset: 'RECOMMENDED',
    scope: {
      campaignTypes: ['PROMO'],
      locales: ['ru-RU'],
      platforms: ['ANDROID'],
      providers: ['FCM'],
    },
    evaluatorBindings: [],
  },
  validationState: 'DIRTY',
  validationIssues: [],
  configFingerprint: null,
  createdBy: 'profile-audit',
  createdAt: '2026-08-02T15:00:00Z',
  updatedBy: 'profile-audit',
  updatedAt: '2026-08-02T15:00:00Z',
};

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
      await respond({
        contractVersion: 'push-quality-profile-api-v1',
        catalogVersion: 'push-profile-catalog-ru-v1',
        formSchemaVersion: 'push-profile-builder-form-v1',
        profileSchemaVersion: 'push-evaluation-profile-v1',
        locale: 'ru-RU',
        readOnly: true,
        arbitraryJsonAccepted: false,
      });
      return;
    }

    if (pathname.endsWith('/push-evaluation-profile-capabilities')) {
      await respond({
        projectId: PROJECT_ID,
        contractVersion: 'push-quality-profile-api-v1',
        profileSchemaVersion: 'push-evaluation-profile-v1',
        readOnly: false,
        operations: [
          'READ_CATALOG',
          'EDIT_PROFILE',
          'PUBLISH_PROFILE',
          'EDIT_PROJECT_DICTIONARIES',
        ].map((code) => ({
          code,
          implemented: true,
          permissionRegistered: true,
          authorized: true,
          allowed: true,
          requiredPermission: 'TEST',
          reasonCode: 'AVAILABLE',
        })),
      });
      return;
    }

    if (pathname.endsWith('/push-evaluation-profile-families')) {
      await respond([]);
      return;
    }

    if (pathname.endsWith('/push-evaluation-profile-drafts')
      && request.method() === 'POST') {
      await respond(profileDraft, 201);
      return;
    }

    if (pathname.endsWith(`/push-evaluation-profile-drafts/${DRAFT_ID}`)) {
      await respond(profileDraft);
      return;
    }

    if (pathname.endsWith('/push-evaluators')) {
      await respond({
        contractVersion: 'push-evaluator-catalog-api-v1',
        catalogVersion: 'push-evaluator-catalog-ru-v1',
        projectId: PROJECT_ID,
        locale: 'ru-RU',
        generatedAt: '2026-08-02T15:00:00Z',
        currentPolicyRef: {
          policyId: 'push-tov-policy-ru',
          policyVersion: 'push-tov-policy-ru-v1',
          policyDigest: 'a'.repeat(64),
          ruleCatalogDigest: 'b'.repeat(64),
        },
        total: 0,
        filteredTotal: 0,
        limit: 100,
        offset: 0,
        filters: {},
        facets: {
          families: [],
          mechanisms: [],
          authorities: [],
          applicabilities: [],
          sourceStatuses: [],
          lifecycleStates: [],
        },
        items: [],
      });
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
  const result = await new AxeBuilder({ page }).analyze();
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

async function openProfileDraft(page: Page): Promise<void> {
  await page.goto(
    `/ai-agent-testing/push-quality/profiles?projectId=${PROJECT_ID}`,
    { waitUntil: 'domcontentloaded' },
  );
  await expect(page.locator('[data-push-profile-v1-ui="api-backed-v1"]'))
    .toHaveCount(1);
  await closeResponsiveProjectPicker(page);
  await page.getByRole('button', { name: 'Создать профиль' }).click();
  await expect(page).toHaveURL(new RegExp(
    `/ai-agent-testing/push-quality/profiles/${FAMILY_ID}\\?projectId=${PROJECT_ID}&draftId=${DRAFT_ID}`,
  ));
  await expect(page.locator(`[data-push-profile-v1-draft="${DRAFT_ID}"]`))
    .toBeVisible();
  await closeResponsiveProjectPicker(page);
}

const viewports = [
  { label: 'desktop', width: 1440, height: 900 },
  { label: 'mobile', width: 390, height: 844 },
  { label: 'zoom-200-equivalent', width: 720, height: 450 },
] as const;

test.describe('Push profile builder accessibility gate', () => {
  for (const viewport of viewports) {
    test(`catalog and unified profile sections · ${viewport.label}`, async ({ page }) => {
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
      await expect(page.locator('[data-push-profile-v1-ui="api-backed-v1"]'))
        .toHaveCount(1);
      await closeResponsiveProjectPicker(page);
      await expect(page.getByRole('button', { name: 'Создать профиль' }))
        .toBeVisible();
      await expectNoHorizontalPageOverflow(page);
      await expectResolvedAriaReferences(page);
      await expectNoBlockingAxeViolations(page);

      await page.getByRole('button', { name: 'Создать профиль' }).click();
      await expect(page.locator(`[data-push-profile-v1-draft="${DRAFT_ID}"]`))
        .toBeVisible();
      await closeResponsiveProjectPicker(page);
      const sectionLabels = [
        'Обзор',
        'Группы',
        'Проверки',
        'Параметры расчёта',
        'Расчёт оценки',
      ];
      if (viewport.label === 'desktop') {
        const sections = page.getByRole('navigation', {
          name: 'Разделы профиля',
        }).getByRole('link');
        await expect(sections).toHaveCount(5);
        await expect(sections).toHaveText(sectionLabels);
        await expect(sections.first()).toHaveAttribute('aria-current', 'location');
        await sections.nth(1).click();
        await expect(sections.nth(1)).toHaveAttribute('aria-current', 'location');
      } else {
        const sectionPicker = page.getByRole('combobox', {
          name: 'Разделы профиля',
        });
        await expect(sectionPicker.locator('option')).toHaveText(sectionLabels);
        await expect(sectionPicker).toHaveValue('identity');
        await sectionPicker.selectOption('checks');
        await expect(sectionPicker).toHaveValue('checks');
      }
      await expect(page.locator('main main')).toHaveCount(0);
      await expectNoHorizontalPageOverflow(page);
      await expectResolvedAriaReferences(page);
      await expectNoBlockingAxeViolations(page);
      expect(pageErrors).toEqual([]);
    });
  }

  test('profile draft stays structured and exposes its server actions', async ({ page }) => {
    const pageErrors: string[] = [];
    page.on('pageerror', (error) => pageErrors.push(error.stack ?? error.message));
    await installProfileBuilderMocks(page);
    await openProfileDraft(page);

    expect(pageErrors, 'Profile builder page errors').toEqual([]);
    await expect(page.locator('.app-error-state')).toHaveCount(0);
    await expect(page.getByRole('textbox', { name: 'Название профиля' }))
      .toHaveValue('Профиль доступности');
    await expect(page.getByRole('group', { name: 'Действия с черновиком' }))
      .toBeVisible();
    const draftActions = page.getByRole('group', { name: 'Действия с черновиком' });
    await expect(draftActions.getByRole('button', { name: 'Опубликовать', exact: true }))
      .toBeVisible();
    await draftActions.getByRole('button', {
      name: 'Дополнительные действия с черновиком',
    }).click();
    const actionMenu = page.getByRole('menu', {
      name: 'Дополнительные действия с черновиком',
    });
    await expect(actionMenu.getByRole('menuitem', { name: 'Проверить настройки' }))
      .toBeVisible();
    await expect(actionMenu.getByRole('menuitem', { name: 'Отказаться от черновика…' }))
      .toBeVisible();
    await expect(page.locator('[contenteditable="true"]')).toHaveCount(0);
    await expect(page.getByText(/Произвольный JSON/)).toHaveCount(0);
    await expectResolvedAriaReferences(page);
    await expectNoBlockingAxeViolations(page);
  });
});
