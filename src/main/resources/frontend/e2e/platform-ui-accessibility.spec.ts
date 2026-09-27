import AxeBuilder from '@axe-core/playwright';
import { expect, test, type Page } from '@playwright/test';

const headers = {
  'cache-control': 'no-store',
  'content-type': 'application/json; charset=utf-8',
};

const adminProfile = {
  userId: '00000000-0000-0000-0000-000000000010',
  username: 'admin@example.test',
  displayName: 'UI audit admin',
  email: 'admin@example.test',
  initials: 'UA',
  roles: ['ADMIN', 'ROLE_ADMIN'],
  permissions: [
    'PLATFORM_USE',
    'AGENTOPS_MANAGE',
    'IAM_USERS_VIEW',
    'IAM_USERS_MANAGE',
    'IAM_ROLES_VIEW',
    'IAM_ROLES_MANAGE',
    'AUDIT_VIEW',
    'AUDIT_VIEW_SENSITIVE',
    'AUDIT_EXPORT',
  ],
  mustChangePassword: false,
};

const userRole = {
  id: '00000000-0000-0000-0000-000000000002',
  code: 'USER',
  name: 'Пользователь',
  description: 'Базовая роль',
  system: true,
  defaultRole: true,
  editable: true,
  archived: false,
  permissions: ['PLATFORM_USE'],
  userCount: 1,
  securityVersion: 1,
  version: 0,
};

const adminRole = {
  ...userRole,
  id: '00000000-0000-0000-0000-000000000001',
  code: 'ADMIN',
  name: 'Администратор',
  description: 'Полный доступ',
  defaultRole: false,
  editable: false,
  permissions: [],
};

const permissionCatalog = [
  {
    id: 'permission-platform-use',
    code: 'PLATFORM_USE',
    category: 'PLATFORM',
    name: 'Работа в платформе',
    description: 'Базовый доступ',
    riskLevel: 'LOW',
    audience: 'HUMAN',
    grantPolicy: 'BASELINE',
    directGrantAllowed: false,
    displayOrder: 10,
    enabled: true,
    dependencies: [],
  },
];

const auditEvent = {
  eventId: '11111111-1111-4111-8111-111111111111',
  eventType: 'auth.login.succeeded',
  schemaVersion: 1,
  category: 'SECURITY_ACCESS',
  occurredAt: '2026-07-22T09:00:00Z',
  observedAt: '2026-07-22T09:00:00Z',
  recordedAt: '2026-07-22T09:00:00Z',
  environment: 'e2e',
  action: 'succeeded',
  outcome: 'SUCCESS',
  severity: 'INFO',
  summaryCode: 'audit.auth.login.succeeded',
  reasonCode: null,
  diagnosticRef: null,
  actor: { type: 'SYSTEM', id: 'authentication-gateway', displaySnapshot: 'Authentication gateway' },
  initiator: null,
  parentActor: null,
  target: { type: 'authentication-attempt', id: 'attempt-1', displaySnapshot: 'Masked attempt' },
  scope: { type: 'INSTANCE', id: 'platform', tenantId: null, projectId: null },
  correlation: {
    requestId: 'request-e2e-1',
    correlationId: 'correlation-e2e-1',
    traceId: null,
    sessionId: null,
    taskId: null,
    runId: null,
    executionId: null,
  },
  source: {
    system: 'authentication',
    recordType: 'login-attempt',
    recordId: 'attempt-1',
    sequence: 0,
    provenance: 'NATIVE',
  },
  dataClassification: 'SENSITIVE',
  redactionStatus: 'REDACTED',
  retentionClass: 'SECURITY_ACCESS',
};

const scheduleTimeline = {
  windowStart: '2026-07-22T00:00:00Z',
  windowEnd: '2026-07-23T00:00:00Z',
  generatedAt: '2026-07-22T09:00:00Z',
  now: '2026-07-22T09:00:00Z',
  timeZone: 'Europe/Moscow',
  bucketMinutes: 60,
  groups: [],
  intervals: [],
  conflicts: [],
  resourceUtilization: [],
  filters: {
    statuses: [],
    handlers: [],
    triggerTypes: [],
    targetTypes: [],
    projects: [],
  },
  summary: {
    totalJobs: 0,
    enabledJobs: 0,
    totalItems: 0,
    conflictCount: 0,
    warningCount: 0,
    criticalCount: 0,
  },
};

const aiTestingOverview = {
  agents: [
    {
      name: 'accessibility-auditor',
      title: 'Accessibility auditor',
      description: 'Checks agent interfaces for accessibility issues',
      level: 'L3',
      category: 'TESTING',
      categoryLabel: 'Testing',
      status: 'READY',
      latestRunAt: null,
      runCount: 0,
      successRate: null,
    },
  ],
  recentRuns: [],
  analytics: {
    agentsCount: 1,
    totalRuns: 0,
    passedRuns: 0,
    failedRuns: 0,
    runningRuns: 0,
    testbenchRuns: 0,
    successRate: 0,
    successRateDelta: 0,
    avgResponseTimeSeconds: 0,
    avgResponseTimeDeltaSeconds: 0,
  },
  successTrend: [],
  generatedAt: '2026-07-22T09:00:00Z',
};

const metricsHub = {
  headerMeta: {
    generatedAt: '2026-07-22T09:00:00Z',
    dataFreshness: 'current',
  },
  scoreSummary: {
    totalScore: 0,
    verdict: 'NO_DATA',
    persistedScorecard: false,
  },
  compareSummary: null,
  metrics: [],
  hardGateResults: [],
  topContributors: [],
  recommendations: [],
};

async function installTargetMocks(page: Page): Promise<string[]> {
  const unhandled: string[] = [];

  await page.route('**/api/v1/**', async (route) => {
    const request = route.request();
    const { pathname } = new URL(request.url());
    const method = request.method();
    const respond = async (body: unknown, status = 200) => route.fulfill({
      status,
      headers,
      body: JSON.stringify(body),
    });

    if (pathname === '/api/v1/auth/me' && method === 'GET') {
      await respond({ user: adminProfile });
      return;
    }

    if (pathname === '/api/v1/system/metrics' && method === 'GET') {
      await respond({
        cpuUsage: 18.5,
        memory: { usedMb: 2048, totalMb: 16384, usagePercent: 12.5 },
        gpu: null,
      });
      return;
    }

    if (
      method === 'GET'
      && ['/api/v1/tms/projects', '/api/v1/integrations-config', '/api/v1/pipelines', '/api/v1/knowledge-base'].includes(pathname)
    ) {
      await respond([]);
      return;
    }

    if (pathname === '/api/v1/schedule/stats' && method === 'GET') {
      await respond({ totalJobs: 0, enabledJobs: 0, runningJobs: 0, completedToday: 0, failedToday: 0 });
      return;
    }
    if (pathname === '/api/v1/schedule/timeline' && method === 'GET') {
      await respond(scheduleTimeline);
      return;
    }
    if (pathname === '/api/v1/schedule' && method === 'GET') {
      await respond([]);
      return;
    }
    if (pathname === '/api/v1/schedule/reliability-load' && method === 'GET') {
      await respond({
        windowStart: '2026-07-21T00:00:00Z',
        windowEnd: '2026-07-22T00:00:00Z',
        generatedAt: '2026-07-22T09:00:00Z',
        kpis: [],
        runsOverTime: [],
        durationTrend: [],
        retryDistribution: [],
        loadForecast: [],
        unstableSchedules: [],
        handlerBottlenecks: [],
        scheduleConflicts: [],
        recommendations: [],
        scheduleRows: [],
      });
      return;
    }
    if (pathname === '/api/v1/schedule/failures' && method === 'GET') {
      await respond({
        windowStart: '2026-07-21T00:00:00Z',
        windowEnd: '2026-07-22T00:00:00Z',
        generatedAt: '2026-07-22T09:00:00Z',
        kpis: [],
        rows: [],
        selectedFailure: null,
        page: { totalRows: 0, limit: 25, offset: 0 },
      });
      return;
    }

    if (pathname === '/api/v1/agentops/evaluation-models' && method === 'GET') {
      await respond([]);
      return;
    }
    if (pathname === '/api/v1/agentops/metrics-hub' && method === 'GET') {
      await respond(metricsHub);
      return;
    }

    if (pathname === '/api/v1/registry/agents' && method === 'GET') {
      await respond([
        {
          name: 'accessibility-auditor',
          description: 'Checks HTML for accessibility problems',
          implementationClass: 'example.AccessibilityAuditor',
          level: 'L3',
          category: 'TESTING',
          tags: ['a11y', 'ui'],
          requiresApproval: false,
        },
      ]);
      return;
    }
    if (pathname === '/api/v1/registry/agents/categories' && method === 'GET') {
      await respond([
        {
          name: 'TESTING',
          displayName: 'Testing',
          description: 'Testing agents',
          color: '#0f6cbd',
          icon: 'test',
          agentCount: 1,
        },
      ]);
      return;
    }
    if (pathname === '/api/v1/registry/agents/stats' && method === 'GET') {
      await respond({ totalAgents: 1, byCategory: { TESTING: 1 }, byLevel: { L3: 1 }, requiresApprovalCount: 0 });
      return;
    }
    if (/^\/api\/v1\/registry\/agents\/[^/]+$/.test(pathname) && method === 'GET') {
      await respond({
        name: 'accessibility-auditor',
        description: 'Checks HTML for accessibility problems',
        implementationClass: 'example.AccessibilityAuditor',
        level: 'L3',
        category: 'TESTING',
        tags: ['a11y', 'ui'],
        requiresApproval: false,
      });
      return;
    }
    if (/^\/api\/v1\/system-prompts\/[^/]+$/.test(pathname) && method === 'GET') {
      await route.fulfill({
        status: 200,
        headers: { 'cache-control': 'no-store', 'content-type': 'text/plain; charset=utf-8' },
        body: 'Inspect the supplied page for accessibility problems.',
      });
      return;
    }

    if (pathname === '/api/v1/skills' && method === 'GET') {
      await respond([]);
      return;
    }

    if (pathname === '/api/v1/ai-agent-testing/overview' && method === 'GET') {
      await respond(aiTestingOverview);
      return;
    }

    if (pathname === '/api/v1/admin/users' && method === 'GET') {
      await respond({
        items: [
          {
            id: '00000000-0000-0000-0000-000000000020',
            username: 'user@example.test',
            displayName: 'Regular User',
            email: 'user@example.test',
            status: 'ACTIVE',
            mustChangePassword: false,
            roles: ['USER'],
            directPermissionCount: 0,
            effectivePermissionCount: 1,
            lastLoginAt: '2026-07-21T20:00:00Z',
            lastActivityAt: '2026-07-21T20:10:00Z',
            version: 0,
          },
        ],
        page: 0,
        size: 25,
        totalElements: 1,
        totalPages: 1,
      });
      return;
    }
    if (pathname === '/api/v1/admin/roles' && method === 'GET') {
      await respond([adminRole, userRole]);
      return;
    }
    if (pathname === '/api/v1/admin/permissions' && method === 'GET') {
      await respond(permissionCatalog);
      return;
    }

    if (pathname === '/api/v1/audit/capabilities' && method === 'GET') {
      await respond({
        uiEnabled: true,
        view: true,
        viewSensitive: true,
        export: true,
        administer: false,
        instanceScopeOnly: true,
        maxPageSize: 100,
        maxRangeDays: 31,
      });
      return;
    }
    if (pathname === '/api/v1/audit/event-types' && method === 'GET') {
      await respond([
        {
          eventType: auditEvent.eventType,
          schemaVersion: 1,
          category: auditEvent.category,
          severity: auditEvent.severity,
          summaryCode: auditEvent.summaryCode,
          dataClassification: auditEvent.dataClassification,
          retentionClass: auditEvent.retentionClass,
        },
      ]);
      return;
    }
    if (pathname === '/api/v1/audit/events' && method === 'GET') {
      await respond({
        items: [auditEvent],
        nextCursor: null,
        hasMore: false,
        snapshotAt: '2026-07-22T09:01:00Z',
        sourceHealth: [{ source: 'canonical-audit-store', status: 'CURRENT', lagSeconds: 0 }],
        appliedFilters: {
          from: '2026-07-21T09:01:00Z',
          to: '2026-07-22T09:01:00Z',
          categories: [],
          eventTypes: [],
          outcomes: [],
          severities: [],
          projectId: null,
        },
      });
      return;
    }
    if (pathname === '/api/v1/audit/events/new' && method === 'GET') {
      await respond({
        hasNewEvents: false,
        newestRecordedAt: '2026-07-22T09:00:00Z',
        checkedAt: '2026-07-22T09:01:01Z',
      });
      return;
    }
    if (/^\/api\/v1\/audit\/events\/[^/]+\/related$/.test(pathname) && method === 'GET') {
      await respond({ items: [] });
      return;
    }
    if (/^\/api\/v1\/audit\/events\/[^/]+$/.test(pathname) && method === 'GET') {
      await respond({
        event: auditEvent,
        changes: [],
        metadata: {},
        restrictedFieldsOmitted: true,
        targetLink: null,
      });
      return;
    }

    unhandled.push(`${method} ${pathname}`);
    await respond({ code: 'E2E_ROUTE_NOT_MOCKED', message: `${method} ${pathname}` }, 404);
  });

  return unhandled;
}

async function expectNoBlockingAxeViolations(page: Page): Promise<void> {
  const result = await new AxeBuilder({ page }).analyze();
  const blocking = result.violations.filter(
    (violation) => violation.impact === 'critical' || violation.impact === 'serious'
  );
  expect(
    blocking,
    blocking.map((violation) => `${violation.id}: ${violation.help}`).join('\n')
  ).toEqual([]);
}

const targetRoutes = [
  { label: 'Design System', path: '/design-system' },
  { label: 'Schedule', path: '/schedule' },
  { label: 'Metrics', path: '/agentops/metrics-hub' },
  { label: 'AI agent testing', path: '/ai-agent-testing' },
  { label: 'Users', path: '/users' },
  { label: 'Access', path: '/access' },
  { label: 'Audit', path: '/audit' },
] as const;

const acceptanceViewports = [
  { label: 'desktop', width: 1440, height: 900 },
  { label: 'tablet', width: 1024, height: 768 },
  { label: 'mobile', width: 390, height: 844 },
] as const;

const viewports = [
  ...acceptanceViewports,
  { label: 'zoom-200-equivalent', width: 720, height: 450 },
] as const;

test.describe('platform UI route accessibility and architecture gate', () => {
  for (const route of targetRoutes) {
    for (const viewport of viewports) {
      test(`${route.label} · ${viewport.label}`, async ({ page }) => {
        const pageErrors: string[] = [];
        page.on('pageerror', (error) => pageErrors.push(error.message));
        const unhandled = await installTargetMocks(page);
        await page.setViewportSize({ width: viewport.width, height: viewport.height });

        await page.goto(route.path, { waitUntil: 'domcontentloaded' });

        const headings = page.getByRole('heading', { level: 1 });
        await expect(headings).toHaveCount(1, { timeout: 20_000 });
        await expect(headings).toBeVisible();
        await expect(page.getByRole('main')).toHaveCount(1);
        await expect(page.getByRole('navigation', { name: 'Основная навигация' })).toHaveCount(1);

        const dimensions = await page.evaluate(() => ({
          clientWidth: document.documentElement.clientWidth,
          scrollWidth: document.documentElement.scrollWidth,
        }));
        expect(dimensions.scrollWidth).toBeLessThanOrEqual(dimensions.clientWidth + 1);

        if (route.path === '/audit' && viewport.label !== 'desktop') {
          const auditFilters = page.getByRole('form', { name: 'Фильтры аудита' });
          await expect(auditFilters).toHaveCount(1);
          const filterDimensions = await auditFilters.evaluate((element) => ({
            clientWidth: element.clientWidth,
            scrollWidth: element.scrollWidth,
          }));
          expect(filterDimensions.scrollWidth).toBeLessThanOrEqual(filterDimensions.clientWidth + 1);

          const primaryFilterGroup = auditFilters.getByRole('group', { name: 'Основные и точные фильтры' });
          await expect(primaryFilterGroup).toHaveCount(1);
          const primaryFilters = primaryFilterGroup.getByRole('combobox');
          await expect(primaryFilters).toHaveCount(4);
          for (const filter of await primaryFilters.all()) {
            await expect(filter).toBeVisible();
            await filter.scrollIntoViewIfNeeded();
            await expect(filter).toBeInViewport();
          }
        }

        await expectNoBlockingAxeViolations(page);

        expect(unhandled, `Unhandled API requests on ${route.path}`).toEqual([]);
        expect(pageErrors, `Page errors on ${route.path}`).toEqual([]);
      });
    }
  }

  test('Schedule view tabs support keyboard navigation and activation', async ({ page }) => {
    const unhandled = await installTargetMocks(page);
    await page.goto('/schedule', { waitUntil: 'domcontentloaded' });

    const viewTabs = page.locator('main nav [role="tablist"] [role="tab"]');
    await expect(viewTabs).toHaveCount(5);
    await viewTabs.nth(0).focus();
    await page.keyboard.press('ArrowRight');
    await expect(viewTabs.nth(1)).toBeFocused();
    await page.keyboard.press('Enter');
    await expect(page).toHaveURL(/\/schedule\/failures$/);
    expect(unhandled, 'Unhandled API requests in schedule keyboard flow').toEqual([]);
  });

  test('Metrics finite-choice dropdowns use the same platform Select contract as Users', async ({ page }) => {
    const unhandled = await installTargetMocks(page);

    await page.goto('/users', { waitUntil: 'domcontentloaded' });
    const usersSelect = page.getByRole('combobox', { name: 'Статус' });
    await expect(usersSelect).toBeVisible();
    const usersGeometry = await usersSelect.evaluate((element) => ({
      tagName: element.tagName,
      height: Math.round(element.getBoundingClientRect().height),
      borderRadius: getComputedStyle(element).borderRadius,
      hasInlineStyle: element.hasAttribute('style'),
    }));

    await page.goto('/agentops/metrics-hub', { waitUntil: 'domcontentloaded' });
    const metricsFilters = page.getByRole('region', { name: 'Фильтры метрик' });
    await expect(metricsFilters).toBeVisible({ timeout: 20_000 });
    const metricsSelects = metricsFilters.getByRole('combobox');
    await expect(metricsSelects).toHaveCount(2);
    await expect(metricsFilters.getByRole('combobox', { name: 'Модель' })).toBeVisible();
    await expect(metricsFilters.getByRole('combobox', { name: 'Сравнение' })).toBeVisible();

    for (const select of await metricsSelects.all()) {
      const geometry = await select.evaluate((element) => ({
        tagName: element.tagName,
        height: Math.round(element.getBoundingClientRect().height),
        borderRadius: getComputedStyle(element).borderRadius,
        hasInlineStyle: element.hasAttribute('style'),
      }));
      expect(geometry).toEqual(usersGeometry);
    }

    await page.getByRole('combobox', { name: 'Сравнение' }).selectOption('model');
    await page.getByRole('button', { name: 'Дополнительные фильтры' }).click();
    const baselineSelect = page.getByRole('combobox', { name: 'Базовая версия модели' });
    await expect(baselineSelect).toBeVisible();
    await expect(baselineSelect).not.toHaveAttribute('style');
    expect(unhandled, 'Unhandled API requests in metrics dropdown flow').toEqual([]);
  });

  test('Audit detail drawer restores focus after Escape', async ({ page }) => {
    const unhandled = await installTargetMocks(page);
    await page.goto('/audit', { waitUntil: 'domcontentloaded' });

    const auditTable = page.getByRole('table', { name: 'События аудита в порядке от новых к старым' });
    const eventRow = auditTable.getByRole('row', { name: /^Вход выполнен,/ });
    const opener = eventRow.getByRole('cell', { name: /^Вход выполнен,/ });
    await expect(opener).toHaveCount(1);
    await expect(opener).toHaveAttribute('tabindex', '0');
    await opener.click();
    await expect(page.getByRole('dialog')).toBeVisible();
    await page.keyboard.press('Escape');
    await expect(page.getByRole('dialog')).toHaveCount(0);
    await expect(opener).toBeFocused();
    expect(unhandled, 'Unhandled API requests in audit drawer flow').toEqual([]);
  });

  test('Agents platform drawer restores focus after Escape', async ({ page }) => {
    const unhandled = await installTargetMocks(page);
    await page.setViewportSize({ width: 1440, height: 900 });
    await page.goto('/agents', { waitUntil: 'domcontentloaded' });

    const opener = page.getByRole('button', { name: 'accessibility-auditor' });
    await expect(opener).toBeVisible();
    await opener.click();
    const drawer = page.getByRole('dialog', { name: 'Детали агента' });
    await expect(drawer).toBeVisible();
    await expect(page.getByRole('button', { name: 'Закрыть панель' })).toBeFocused();

    await drawer.getByRole('tab', { name: 'Знания' }).click();
    await expect(drawer.getByRole('heading', { name: 'База знаний' })).toBeVisible();

    const resizeHandle = drawer.getByRole('separator', { name: 'Изменить ширину панели деталей' });
    const initialWidth = await drawer.evaluate((element) => element.getBoundingClientRect().width);
    const handleBounds = await resizeHandle.boundingBox();
    expect(handleBounds).not.toBeNull();
    await page.mouse.move(handleBounds!.x + handleBounds!.width / 2, handleBounds!.y + 30);
    await page.mouse.down();
    await page.mouse.move(handleBounds!.x - 36, handleBounds!.y + 30);
    await page.mouse.up();
    await expect.poll(() => drawer.evaluate((element) => element.getBoundingClientRect().width))
      .toBeGreaterThan(initialWidth + 20);

    await page.keyboard.press('Escape');
    await expect(drawer).toHaveCount(0);
    await expect(opener).toBeFocused();

    await page.setViewportSize({ width: 1024, height: 768 });
    await opener.click();
    await expect(drawer).toBeVisible();
    await expect.poll(() => drawer.evaluate((element) => getComputedStyle(element).position))
      .toBe('fixed');
    await expect(page.locator('[data-details-drawer-backdrop="true"]')).toHaveCount(0);
    await page.getByRole('button', { name: 'Закрыть панель' }).click();
    await expect(drawer).toHaveCount(0);
    await expect(opener).toBeFocused();
    expect(unhandled, 'Unhandled API requests in agents drawer flow').toEqual([]);
  });

  for (const route of [
    ...targetRoutes,
    { label: 'Agents', path: '/agents' },
    { label: 'Skills', path: '/skills' },
  ] as const) {
    for (const viewport of acceptanceViewports) {
      test(`${route.label} · ${viewport.label} · dark theme`, async ({ page }) => {
        const pageErrors: string[] = [];
        page.on('pageerror', (error) => pageErrors.push(error.message));
        await page.addInitScript(() => {
          window.localStorage.setItem('ui-theme-storage', JSON.stringify({
            state: { theme: 'default', radius: 0.5, colorMode: 'dark' },
            version: 0,
          }));
        });
        const unhandled = await installTargetMocks(page);
        await page.setViewportSize({ width: viewport.width, height: viewport.height });
        await page.goto(route.path, { waitUntil: 'domcontentloaded' });

        await expect(page.locator('html')).toHaveAttribute('data-color-mode', 'dark');
        await expect(page.locator('main').first()).toBeVisible();
        await expect(page.locator('#root-layout')).toBeVisible();
        const dimensions = await page.evaluate(() => ({
          clientWidth: document.documentElement.clientWidth,
          scrollWidth: document.documentElement.scrollWidth,
        }));
        expect(dimensions.scrollWidth).toBeLessThanOrEqual(dimensions.clientWidth + 1);
        await expectNoBlockingAxeViolations(page);
        expect(unhandled, `Unhandled API requests in ${route.path} ${viewport.label} dark theme`).toEqual([]);
        expect(pageErrors, `Page errors in ${route.path} ${viewport.label} dark theme`).toEqual([]);
      });
    }
  }

  test('Audit is CSP-safe and accessible with forced colors and reduced motion', async ({ page }) => {
    const pageErrors: string[] = [];
    page.on('pageerror', (error) => pageErrors.push(error.message));
    await page.emulateMedia({ forcedColors: 'active', reducedMotion: 'reduce' });
    const unhandled = await installTargetMocks(page);
    await page.setViewportSize({ width: 1024, height: 768 });
    await page.goto('/audit', { waitUntil: 'domcontentloaded' });

    const mediaPreferences = await page.evaluate(() => ({
      forcedColors: window.matchMedia('(forced-colors: active)').matches,
      reducedMotion: window.matchMedia('(prefers-reduced-motion: reduce)').matches,
    }));
    expect(mediaPreferences).toEqual({ forcedColors: true, reducedMotion: true });

    const auditTable = page.getByRole('table', { name: 'События аудита в порядке от новых к старым' });
    const opener = auditTable
      .getByRole('row', { name: /^Вход выполнен,/ })
      .getByRole('cell', { name: /^Вход выполнен,/ });
    await opener.focus();
    await page.keyboard.press('Enter');

    const dialog = page.getByRole('dialog');
    await expect(dialog).toBeVisible();
    await expect(dialog.getByRole('button', { name: 'Закрыть панель' })).toBeFocused();
    expect(await dialog.evaluate((element) => getComputedStyle(element).animationName)).toBe('none');
    await expect(page.locator('body [style]')).toHaveCount(0);
    await expectNoBlockingAxeViolations(page);

    await page.keyboard.press('Escape');
    await expect(dialog).toHaveCount(0);
    await expect(opener).toBeFocused();
    expect(unhandled, 'Unhandled API requests in forced-colors/reduced-motion audit flow').toEqual([]);
    expect(pageErrors, 'Page errors in forced-colors/reduced-motion audit flow').toEqual([]);
  });

  for (const route of [
    { label: 'Agents', path: '/agents' },
    { label: 'Skills', path: '/skills' },
  ] as const) {
    test(`${route.label} uses the platform shell without vendor UI`, async ({ page }) => {
      const pageErrors: string[] = [];
      page.on('pageerror', (error) => pageErrors.push(error.message));
      const unhandled = await installTargetMocks(page);

      await page.goto(route.path, { waitUntil: 'domcontentloaded' });

      await expect(page.getByRole('main')).toHaveCount(1);
      await expect(page.locator('aside').first()).toBeVisible();
      expect(unhandled, `Unhandled API requests on ${route.path}`).toEqual([]);
      expect(pageErrors, `Page errors on ${route.path}`).toEqual([]);
    });
  }

  test('Agents keeps filters and catalog reachable on mobile', async ({ page }) => {
    const unhandled = await installTargetMocks(page);
    await page.setViewportSize({ width: 390, height: 844 });

    await page.goto('/agents', { waitUntil: 'domcontentloaded' });

    await expect(page.getByPlaceholder('Найти агента...')).toBeVisible();
    await expect(page.getByRole('radiogroup')).toBeVisible();
    await expect(page.getByRole('button', { name: 'Конструктор' })).toBeVisible();
    const dimensions = await page.evaluate(() => ({
      clientWidth: document.documentElement.clientWidth,
      scrollWidth: document.documentElement.scrollWidth,
    }));
    expect(dimensions.scrollWidth).toBeLessThanOrEqual(dimensions.clientWidth + 1);
    expect(unhandled, 'Unhandled API requests on /agents mobile').toEqual([]);
  });

  test('Skills keeps primary controls reachable on mobile', async ({ page }) => {
    const unhandled = await installTargetMocks(page);
    await page.setViewportSize({ width: 390, height: 844 });

    await page.goto('/skills', { waitUntil: 'domcontentloaded' });

    await expect(page.getByRole('button', { name: 'Новый скил' })).toBeVisible();
    await expect(page.getByPlaceholder('Поиск скилов...')).toBeVisible();
    await expect(page.getByRole('combobox', { name: 'Фильтр скилов по источнику' })).toBeVisible();
    await expect(page.getByRole('combobox', { name: 'Фильтр скилов по статусу' })).toBeVisible();
    const dimensions = await page.evaluate(() => ({
      clientWidth: document.documentElement.clientWidth,
      scrollWidth: document.documentElement.scrollWidth,
    }));
    expect(dimensions.scrollWidth).toBeLessThanOrEqual(dimensions.clientWidth + 1);
    expect(unhandled, 'Unhandled API requests on /skills mobile').toEqual([]);
  });

  test('Chat uses the shared platform shell without vendor UI', async ({ page }) => {
    await installTargetMocks(page);
    await page.goto('/chat');

    await expect(page.getByRole('navigation', { name: 'Основная навигация' })).toBeVisible();
    await expect(page.locator('aside').first()).toBeVisible();
  });
});
