import { expect, test, type ElementHandle, type Page } from '@playwright/test';

const PROJECT_ID = 'c4398a85-6516-423a-9bc4-e5e5dc992f08';

const project = {
  id: PROJECT_ID,
  name: 'Layout contract project',
  description: 'Project used by the sidebar/header layout contract.',
  status: 'ACTIVE',
  createdAt: '2026-07-26T10:00:00Z',
  updatedAt: '2026-07-26T10:00:00Z',
};

const headers = {
  'cache-control': 'no-store',
  'content-type': 'application/json; charset=utf-8',
};

const profile = {
  username: 'layout-admin',
  userId: 'layout-admin-id',
  displayName: 'Layout Admin',
  email: 'layout-admin@example.invalid',
  initials: 'LA',
  roles: ['ROLE_ADMIN'],
  permissions: ['AGENTOPS_MANAGE'],
};

const createDeferred = () => {
  let resolve!: () => void;
  const promise = new Promise<void>((resolvePromise) => {
    resolve = resolvePromise;
  });

  return { promise, resolve };
};

async function expectSidebarAligned(
  sidebar: ElementHandle<HTMLElement>,
  phase: string,
): Promise<void> {
  const geometry = await sidebar.evaluate((sidebarElement) => {
    const workspace = sidebarElement.closest<HTMLElement>(
      '[data-sidebar-layout-workspace="true"]',
    );
    const shell = workspace?.closest<HTMLElement>(
      '[data-sidebar-layout-shell="true"]',
    );
    const header = shell?.querySelector<HTMLElement>(
      ':scope > [data-app-page-header="true"]',
    );

    if (!workspace || !shell || !header) {
      throw new Error('TMS sidebar layout contract nodes are missing.');
    }

    const headerRect = header.getBoundingClientRect();
    const workspaceRect = workspace.getBoundingClientRect();
    const sidebarRect = sidebarElement.getBoundingClientRect();

    return {
      connected: sidebarElement.isConnected,
      headerBottom: headerRect.bottom,
      workspaceTop: workspaceRect.top,
      sidebarTop: sidebarRect.top,
    };
  });

  expect(geometry.connected, `${phase}: sidebar must remain connected`).toBe(true);
  expect(
    Math.abs(geometry.workspaceTop - geometry.headerBottom),
    `${phase}: workspace must start below the header`,
  ).toBeLessThanOrEqual(1);
  expect(
    Math.abs(geometry.sidebarTop - geometry.headerBottom),
    `${phase}: sidebar must start below the header`,
  ).toBeLessThanOrEqual(1);
}

async function installLayoutMocks(page: Page): Promise<void> {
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
      await respond({ user: profile });
      return;
    }

    if (pathname === '/api/v1/system/metrics' && method === 'GET') {
      await respond({
        cpuUsage: 12,
        memory: { usedMb: 1024, totalMb: 8192, usagePercent: 12.5 },
        gpu: null,
      });
      return;
    }

    if (pathname === '/api/v1/tms/projects' && method === 'GET') {
      await respond([project]);
      return;
    }

    if (pathname === `/api/v1/tms/projects/${PROJECT_ID}` && method === 'GET') {
      await respond(project);
      return;
    }

    if (pathname.startsWith('/api/v1/tms/') && method === 'GET') {
      await respond([]);
      return;
    }

    if (pathname === '/api/v1/issues/search' && method === 'POST') {
      await respond({ content: [], totalElements: 0, totalPages: 0 });
      return;
    }

    if (pathname === '/api/v1/integrations-config' && method === 'GET') {
      await respond([]);
      return;
    }

    if (pathname === '/api/v1/registry/agents' && method === 'GET') {
      await respond([]);
      return;
    }

    if (pathname === '/api/v1/registry/agents/categories' && method === 'GET') {
      await respond([]);
      return;
    }

    if (pathname === '/api/v1/registry/agents/stats' && method === 'GET') {
      await respond({
        totalAgents: 0,
        byCategory: {},
        byLevel: {},
        requiresApprovalCount: 0,
      });
      return;
    }

    if (pathname === '/api/v1/knowledge-base' && method === 'GET') {
      await respond([]);
      return;
    }

    if (pathname === '/api/v1/knowledge/page-tree' && method === 'GET') {
      await respond([]);
      return;
    }

    if (pathname === '/api/v1/knowledge/spaces/active' && method === 'GET') {
      await respond([]);
      return;
    }

    if (pathname === '/api/v1/files' && method === 'GET') {
      await respond({
        content: [],
        totalElements: 0,
        totalPages: 0,
        size: 20,
        number: 0,
      });
      return;
    }

    await respond([]);
  });
}

const routes = [
  { path: '/knowledge', title: 'База знаний', sidebarLabel: 'дерево базы знаний' },
  { path: `/tms/projects/${PROJECT_ID}?tab=list`, title: 'Тестирование', sidebarLabel: 'список проектов' },
  { path: `/issues/projects/${PROJECT_ID}`, title: 'Задачи', sidebarLabel: 'список проектов' },
  { path: '/integrations', title: 'Интеграции', sidebarLabel: 'фильтры интеграций' },
  { path: '/agents', title: 'Каталог агентов', sidebarLabel: 'фильтры агентов' },
] as const;

const viewports = [
  { label: 'desktop', width: 1440, height: 900 },
  { label: 'mid', width: 900, height: 900 },
  { label: 'above-breakpoint', width: 769, height: 900 },
  { label: 'breakpoint', width: 768, height: 900 },
  { label: 'mobile', width: 390, height: 844 },
] as const;

test.describe('sidebar lists start below the global page header', () => {
  for (const route of routes) {
    for (const viewport of viewports) {
      test(`${route.path} · ${viewport.label}`, async ({ page }) => {
        const pageErrors: string[] = [];
        page.on('pageerror', (error) => pageErrors.push(error.message));
        await installLayoutMocks(page);
        await page.setViewportSize({ width: viewport.width, height: viewport.height });
        await page.goto(route.path, { waitUntil: 'domcontentloaded' });

        const shell = page.locator('[data-sidebar-layout-shell="true"]').first();
        const header = shell.locator(':scope > [data-app-page-header="true"]');
        const workspace = shell.locator(':scope > [data-sidebar-layout-workspace="true"]');
        const sidebar = workspace.locator(':scope > aside').first();
        const sidebarToggle = header.locator('[data-sidebar-layout-toggle="true"]');

        await expect(shell).toBeVisible();
        await expect(header).toBeVisible();
        await expect(header.getByRole('heading', { name: route.title })).toBeVisible();
        await expect(workspace).toBeVisible();
        await expect(sidebar).toBeVisible();
        await expect(sidebarToggle).toHaveAttribute(
          'aria-label',
          `Скрыть ${route.sidebarLabel}`,
        );
        await expect(sidebarToggle).toHaveAttribute('aria-expanded', 'true');

        const lastAgentAction = route.path === '/agents'
          ? header.getByRole('button', { name: 'Конструктор' })
          : null;

        if (lastAgentAction) {
          await expect(lastAgentAction).toBeVisible();
        }

        const geometry = await shell.evaluate((element) => {
          const pageHeader = element.querySelector<HTMLElement>(
            ':scope > [data-app-page-header="true"]',
          );
          const pageWorkspace = element.querySelector<HTMLElement>(
            ':scope > [data-sidebar-layout-workspace="true"]',
          );
          const pageSidebar = pageWorkspace?.querySelector<HTMLElement>(':scope > aside');

          if (!pageHeader || !pageWorkspace || !pageSidebar) {
            throw new Error('Sidebar layout contract nodes are missing.');
          }

          const shellRect = element.getBoundingClientRect();
          const headerRect = pageHeader.getBoundingClientRect();
          const workspaceRect = pageWorkspace.getBoundingClientRect();
          const sidebarRect = pageSidebar.getBoundingClientRect();

          return {
            shellLeft: shellRect.left,
            shellRight: shellRect.right,
            headerLeft: headerRect.left,
            headerRight: headerRect.right,
            headerHeight: headerRect.height,
            headerBottom: headerRect.bottom,
            workspaceTop: workspaceRect.top,
            sidebarTop: sidebarRect.top,
            documentClientWidth: document.documentElement.clientWidth,
            documentScrollWidth: document.documentElement.scrollWidth,
          };
        });

        expect(Math.abs(geometry.headerLeft - geometry.shellLeft)).toBeLessThanOrEqual(1);
        expect(Math.abs(geometry.headerRight - geometry.shellRight)).toBeLessThanOrEqual(1);
        expect(Math.abs(geometry.workspaceTop - geometry.headerBottom)).toBeLessThanOrEqual(1);
        expect(Math.abs(geometry.sidebarTop - geometry.headerBottom)).toBeLessThanOrEqual(1);
        expect(geometry.documentScrollWidth).toBeLessThanOrEqual(geometry.documentClientWidth + 1);

        if (viewport.label === 'desktop') {
          expect(Math.round(geometry.headerHeight)).toBe(48);
        }

        if (lastAgentAction) {
          const [headerBounds, actionBounds] = await Promise.all([
            header.boundingBox(),
            lastAgentAction.boundingBox(),
          ]);

          expect(headerBounds).not.toBeNull();
          expect(actionBounds).not.toBeNull();
          expect(actionBounds!.x).toBeGreaterThanOrEqual(headerBounds!.x - 1);
          expect(actionBounds!.x + actionBounds!.width).toBeLessThanOrEqual(
            headerBounds!.x + headerBounds!.width + 1,
          );
          expect(actionBounds!.y).toBeGreaterThanOrEqual(headerBounds!.y - 1);
          expect(actionBounds!.y + actionBounds!.height).toBeLessThanOrEqual(
            headerBounds!.y + headerBounds!.height + 1,
          );
        }

        await sidebarToggle.click();
        await expect(shell).toHaveAttribute('data-sidebar-layout-sidebar-visible', 'false');
        await expect(sidebar).toBeHidden();
        await expect(sidebarToggle).toHaveAttribute(
          'aria-label',
          `Показать ${route.sidebarLabel}`,
        );
        await expect(sidebarToggle).toHaveAttribute('aria-expanded', 'false');

        const collapsedGeometry = await shell.evaluate((element) => {
          const pageWorkspace = element.querySelector<HTMLElement>(
            ':scope > [data-sidebar-layout-workspace="true"]',
          );
          const pageContent = pageWorkspace?.querySelector<HTMLElement>(
            ':scope > [data-sidebar-layout-content="true"]',
          );
          const pageSidebar = pageWorkspace?.querySelector<HTMLElement>(':scope > aside');

          if (!pageWorkspace || !pageContent || !pageSidebar) {
            throw new Error('Collapsed sidebar layout contract nodes are missing.');
          }

          const workspaceRect = pageWorkspace.getBoundingClientRect();
          const contentRect = pageContent.getBoundingClientRect();

          return {
            sidebarConnected: pageSidebar.isConnected,
            sidebarDisplay: getComputedStyle(pageSidebar).display,
            workspaceLeft: workspaceRect.left,
            workspaceTop: workspaceRect.top,
            contentLeft: contentRect.left,
            contentTop: contentRect.top,
            documentClientWidth: document.documentElement.clientWidth,
            documentScrollWidth: document.documentElement.scrollWidth,
          };
        });

        expect(collapsedGeometry.sidebarConnected).toBe(true);
        expect(collapsedGeometry.sidebarDisplay).toBe('none');
        expect(Math.abs(collapsedGeometry.contentLeft - collapsedGeometry.workspaceLeft))
          .toBeLessThanOrEqual(1);
        expect(Math.abs(collapsedGeometry.contentTop - collapsedGeometry.workspaceTop))
          .toBeLessThanOrEqual(1);
        expect(collapsedGeometry.documentScrollWidth)
          .toBeLessThanOrEqual(collapsedGeometry.documentClientWidth + 1);

        await sidebarToggle.click();
        await expect(shell).toHaveAttribute('data-sidebar-layout-sidebar-visible', 'true');
        await expect(sidebar).toBeVisible();
        await expect(sidebarToggle).toHaveAttribute(
          'aria-label',
          `Скрыть ${route.sidebarLabel}`,
        );
        await expect(sidebarToggle).toHaveAttribute('aria-expanded', 'true');

        expect(pageErrors).toEqual([]);
      });
    }
  }

  test('keeps the TMS project sidebar mounted while project data loads', async ({ page }) => {
    const projectDetailRequested = createDeferred();
    const testCasesRequested = createDeferred();
    const releaseProjectDetail = createDeferred();
    const releaseTestCases = createDeferred();
    const projectDetailFulfilled = createDeferred();
    const testCasesFulfilled = createDeferred();

    await installLayoutMocks(page);

    await page.route(`**/api/v1/tms/projects/${PROJECT_ID}`, async (route) => {
      projectDetailRequested.resolve();
      await releaseProjectDetail.promise;
      await route.fulfill({
        status: 200,
        headers,
        body: JSON.stringify(project),
      });
      projectDetailFulfilled.resolve();
    });

    await page.route(`**/api/v1/tms/projects/${PROJECT_ID}/test-cases`, async (route) => {
      testCasesRequested.resolve();
      await releaseTestCases.promise;
      await route.fulfill({
        status: 200,
        headers,
        body: JSON.stringify([]),
      });
      testCasesFulfilled.resolve();
    });

    await page.setViewportSize({ width: 1440, height: 900 });
    await page.goto(`/tms/projects/${PROJECT_ID}?tab=list`, {
      waitUntil: 'domcontentloaded',
    });
    await Promise.all([
      projectDetailRequested.promise,
      testCasesRequested.promise,
    ]);

    const shell = page.locator('[data-sidebar-layout-shell="true"]').first();
    const header = shell.locator(':scope > [data-app-page-header="true"]');
    const content = shell.locator(':scope > [data-sidebar-layout-workspace="true"] > [data-sidebar-layout-content="true"]');
    const sidebarSelector = [
      '[data-sidebar-layout-shell="true"]',
      '> [data-sidebar-layout-workspace="true"]',
      '> aside',
    ].join(' ');

    await expect(shell).toBeVisible();
    await expect(header).toBeVisible();

    const sidebarBefore = await page.$<HTMLElement>(sidebarSelector);
    expect(sidebarBefore).not.toBeNull();
    await expectSidebarAligned(sidebarBefore!, 'before responses');

    releaseProjectDetail.resolve();
    await projectDetailFulfilled.promise;
    await expect(header.locator('h2')).toBeVisible();
    await expect(content.locator('.data-table-list-shell')).toHaveCount(0);

    const sidebarDuring = await page.$<HTMLElement>(sidebarSelector);
    expect(sidebarDuring).not.toBeNull();
    expect(
      await sidebarBefore!.evaluate(
        (originalSidebar, currentSidebar) => originalSidebar === currentSidebar,
        sidebarDuring!,
      ),
      'during loading: sidebar must be the original DOM node',
    ).toBe(true);
    await expectSidebarAligned(sidebarDuring!, 'during loading');

    releaseTestCases.resolve();
    await testCasesFulfilled.promise;
    await expect(content.locator('.data-table-list-shell')).toBeVisible();

    const sidebarAfter = await page.$<HTMLElement>(sidebarSelector);
    expect(sidebarAfter).not.toBeNull();
    expect(
      await sidebarBefore!.evaluate(
        (originalSidebar, currentSidebar) => originalSidebar === currentSidebar,
        sidebarAfter!,
      ),
      'after loading: sidebar must be the original DOM node',
    ).toBe(true);
    await expectSidebarAligned(sidebarAfter!, 'after loading');

    expect(await sidebarBefore!.evaluate((sidebar) => sidebar.isConnected)).toBe(true);
    await sidebarBefore!.dispose();
    await sidebarDuring!.dispose();
    await sidebarAfter!.dispose();
  });
});
