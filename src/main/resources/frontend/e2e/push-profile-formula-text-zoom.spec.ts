import { expect, test, type Page } from '@playwright/test';

const projectId = '91000000-0000-4000-8000-000000000001';
const draftId = '92000000-0000-4000-8000-000000000001';
const familyId = '93000000-0000-4000-8000-000000000001';
const groupCheckVersion = '94000000-0000-4000-8000-000000000001';
const standaloneVersion = '95000000-0000-4000-8000-000000000001';

const evaluator = (code: string, label: string, versionId: string) => ({
  evaluatorCode: code,
  familyCode: 'TEXT_COMPOSITION',
  label,
  description: `${label}: настройка профиля`,
  mechanisms: ['DETERMINISTIC'],
  resultContract: {
    valueKind: 'CATEGORICAL',
    direction: 'HIGHER_IS_BETTER',
    categories: ['COMPLIANT'],
    specialStates: ['REVIEW'],
    outcomeMapping: 'BINARY_DETERMINISTIC_100_0',
    evidenceRequired: true,
    reasoningStored: false,
  },
  authority: 'DECISION_ELIGIBLE',
  applicability: 'ALWAYS',
  missingContextOutcome: 'NO_CONTEXT_REQUIRED',
  severity: 'LOW',
  referenceRequired: false,
  versionRef: {
    policyId: 'push-tov-policy-ru',
    policyVersion: 'push-tov-policy-ru-v1',
    policyDigest: 'a'.repeat(64),
    evaluatorCode: code,
    evaluatorVersionId: versionId,
    definitionDigest: 'b'.repeat(64),
  },
  maintainer: 'EDITORIAL_POLICY_OWNER',
  sourceStatus: 'RULE_MAPPED',
  usageSummary: {
    available: true,
    publishedProfileCount: 0,
    activeDraftCount: 1,
    defaultProfileCount: 0,
    historicalPublishedProfileCount: 0,
    resolutionMode: 'EXACT_VERSION',
    reasonCode: 'AVAILABLE',
  },
  actions: [],
});

const groupCheck = evaluator(
  'TOV_GROUP_CHECK',
  'Длинная проверка внутри группы для проверки переноса русского текста',
  groupCheckVersion,
);
const standaloneCheck = evaluator(
  'TOV_STANDALONE_CHECK',
  'Самостоятельная проверка с длинным русским названием и пояснением',
  standaloneVersion,
);

const form = {
  schemaVersion: 'push-evaluation-profile-v1',
  name: 'Профиль проверки увеличенного текста',
  description: 'Проверка доступности формулы',
  preset: 'RECOMMENDED',
  evaluatorBindings: [
    { evaluatorCode: groupCheck.evaluatorCode, evaluatorVersionId: groupCheckVersion },
    { evaluatorCode: standaloneCheck.evaluatorCode, evaluatorVersionId: standaloneVersion },
  ],
  scoreFormula: {
    schemaVersion: 'push-profile-score-formula-v2',
    reducer: 'WEIGHTED_MEAN',
    groups: [{
      groupId: 'CONTENT',
      label: 'Очень длинное название группы проверок качества текста',
      weight: 70,
      order: 0,
      aggregation: 'AVERAGE',
    }],
    evaluatorWeights: [
      {
        evaluatorCode: groupCheck.evaluatorCode,
        evaluatorVersionId: groupCheckVersion,
        groupId: 'CONTENT',
        weight: 100,
      },
      {
        evaluatorCode: standaloneCheck.evaluatorCode,
        evaluatorVersionId: standaloneVersion,
        groupId: null,
        weight: 30,
      },
    ],
    missingResultPolicy: 'EXCLUDE_WITH_COVERAGE',
    minimumCoverage: 0.9,
    displayBands: [],
    roundingPolicy: { mode: 'HALF_UP', displayScale: 1 },
  },
};

const responseHeaders = {
  'cache-control': 'no-store',
  'content-type': 'application/json; charset=utf-8',
};

const installMocks = async (page: Page): Promise<void> => {
  await page.route('**/api/v1/**', async route => {
    const { pathname } = new URL(route.request().url());
    const respond = (body: unknown) => route.fulfill({
      status: 200,
      headers: responseHeaders,
      body: JSON.stringify(body),
    });

    if (pathname === '/api/v1/auth/me') {
      await respond({
        user: {
          userId: '90000000-0000-4000-8000-000000000001',
          username: 'formula-accessibility@example.test',
          displayName: 'Formula accessibility',
          email: 'formula-accessibility@example.test',
          initials: 'FA',
          roles: ['ADMIN', 'ROLE_ADMIN'],
          permissions: [
            'PLATFORM_USE',
            'PUSH_QUALITY_PROFILE_READ',
            'PUSH_QUALITY_PROFILE_EDIT',
          ],
          mustChangePassword: false,
        },
      });
      return;
    }
    if (pathname === '/api/v1/push-quality/projects') {
      await respond([{ id: projectId, name: 'Проект проверки формулы', status: 'ACTIVE' }]);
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
        projectId,
        contractVersion: 'push-quality-profile-api-v1',
        profileSchemaVersion: 'push-evaluation-profile-v1',
        readOnly: false,
        operations: ['READ_CATALOG', 'EDIT_PROFILE'].map(code => ({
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
    if (pathname.endsWith(`/push-evaluation-profile-drafts/${draftId}`)) {
      await respond({
        id: draftId,
        projectId,
        profileFamilyId: familyId,
        status: 'DRAFT',
        revision: 1,
        form,
        validationState: 'DIRTY',
        validationIssues: [],
        configFingerprint: null,
        createdBy: 'formula-accessibility',
        createdAt: '2026-09-23T00:00:00Z',
        updatedBy: 'formula-accessibility',
        updatedAt: '2026-09-23T00:00:00Z',
      });
      return;
    }
    if (pathname.endsWith('/push-evaluators')) {
      await respond({
        contractVersion: 'push-evaluator-catalog-api-v1',
        catalogVersion: 'push-evaluator-catalog-ru-v1',
        projectId,
        locale: 'ru-RU',
        generatedAt: '2026-09-23T00:00:00Z',
        currentPolicyRef: {
          policyId: 'push-tov-policy-ru',
          policyVersion: 'push-tov-policy-ru-v1',
          policyDigest: 'a'.repeat(64),
          ruleCatalogDigest: 'b'.repeat(64),
        },
        total: 2,
        filteredTotal: 2,
        limit: 100,
        offset: 0,
        filters: {},
        facets: {
          families: [], mechanisms: [], authorities: [], applicabilities: [],
          sourceStatuses: [], lifecycleStates: [],
        },
        items: [groupCheck, standaloneCheck],
      });
      return;
    }
    const evaluatorCode = decodeURIComponent(pathname.match(/\/push-evaluators\/([^/]+)$/)?.[1] ?? '');
    if (evaluatorCode) {
      const item = [groupCheck, standaloneCheck].find(value => value.evaluatorCode === evaluatorCode);
      await respond({ summary: item, versionHistory: item ? [item.versionRef] : [] });
      return;
    }
    await respond([]);
  });
};

test.use({ trace: 'off', screenshot: 'off', video: 'off' });

test('formula stays readable at 200% text size', async ({ page }) => {
  await installMocks(page);
  await page.setViewportSize({ width: 1280, height: 900 });
  await page.goto(
    `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`,
    { waitUntil: 'domcontentloaded' },
  );

  await page.getByRole('tab', { name: 'Формула' }).click();
  const formula = page.getByRole('tabpanel', { name: 'Формула' });
  await expect(formula.getByText('Формула расчёта')).toBeVisible();
  await expect(formula.getByRole('heading', { name: 'Итоговая оценка' })).toHaveCount(0);

  const topLevelConnectorStyles = await formula
    .locator('[data-formula-term-list="top"] > div')
    .evaluateAll(elements => elements.map(element => {
      const style = getComputedStyle(element);
      return {
        borderLeftWidth: style.borderLeftWidth,
        paddingLeft: style.paddingLeft,
      };
    }));
  expect(topLevelConnectorStyles.length).toBeGreaterThan(0);
  expect(topLevelConnectorStyles.every(style => (
    style.borderLeftWidth === '0px' && style.paddingLeft === '0px'
  ))).toBe(true);

  const fullBleed = await formula.evaluate(panel => {
    const mathSection = panel.querySelector('[data-formula-disclosure]');
    if (!mathSection) return false;
    const panelRect = panel.getBoundingClientRect();
    const sectionRect = mathSection.getBoundingClientRect();
    return Math.abs(panelRect.left - sectionRect.left) <= 1
      && Math.abs(panelRect.right - sectionRect.right) <= 1;
  });
  expect(fullBleed).toBe(true);

  await page.evaluate(() => { document.body.style.zoom = '200%'; });
  await expect.poll(() => page.evaluate(() => (
    Number.parseFloat(getComputedStyle(document.body).zoom)
  ))).toBe(2);

  for (const width of [1280, 720]) {
    await page.setViewportSize({ width, height: 900 });
    await expect(formula.getByRole('math')).toBeVisible();
    await expect(formula.getByRole('button', { name: /Группа «Очень длинное название/ })).toBeVisible();
    await expect(formula.getByRole('button', { name: /Самостоятельная проверка «Самостоятельная проверка/ })).toBeVisible();
    const dimensions = await formula.evaluate(element => ({
      viewport: element.clientWidth,
      content: element.scrollWidth,
    }));
    expect(dimensions.content).toBeLessThanOrEqual(dimensions.viewport + 1);
  }

  await page.evaluate(() => { document.body.style.zoom = '100%'; });
  await page.setViewportSize({ width: 320, height: 700 });
  await formula.getByText('Формула расчёта').click();
  await expect(formula.getByText(/x — оценка группы или самостоятельной проверки/)).toBeVisible();
  await formula.getByRole('button', { name: /Группа «Очень длинное название/ }).click();
  const narrowDimensions = await formula.evaluate(element => ({
    viewport: element.clientWidth,
    content: element.scrollWidth,
  }));
  expect(narrowDimensions.content).toBeLessThanOrEqual(narrowDimensions.viewport + 1);
});
