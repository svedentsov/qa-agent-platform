import { expect, test, type Locator, type Page } from '@playwright/test';

const CHAT_SESSION_ID = 'e959add1-47bb-429b-a791-6ad4643a5e04';
const TEST_CASE_ID = '655383bb-535a-48f6-bde4-07ca3b771eb4';
const KNOWLEDGE_PAGE_ID = 'c2607ad0-9356-477c-9336-5440b082c72c';
const PROJECT_ID = 'c4398a85-6516-423a-9bc4-e5e5dc992f08';

const headers = {
  'cache-control': 'no-store',
  'content-type': 'application/json; charset=utf-8',
};

const profile = {
  username: 'detail-header-admin',
  userId: 'detail-header-admin-id',
  displayName: 'Detail Header Admin',
  email: 'detail-header-admin@example.invalid',
  initials: 'DH',
  roles: ['ROLE_ADMIN'],
  permissions: ['AGENTOPS_MANAGE'],
};

const chatSession = {
  sessionId: CHAT_SESSION_ID,
  chatName: 'Detail header baseline',
  lastMessageContent: '',
  lastMessageTimestamp: '2026-07-26T10:00:00Z',
  pinned: false,
  activeBranches: {},
};

const project = {
  id: PROJECT_ID,
  name: 'Detail header project',
  description: 'Project used by the detail page header contract.',
  status: 'ACTIVE',
  sortOrder: 0,
  createdBy: 'detail-header-admin',
  createdAt: '2026-07-26T10:00:00Z',
  updatedAt: '2026-07-26T10:00:00Z',
  totalTestCases: 1,
  activeTestCases: 0,
  draftTestCases: 1,
};

const testCase = {
  id: TEST_CASE_ID,
  projectId: PROJECT_ID,
  sourceId: '',
  title: 'Header contract test case',
  description: 'A deterministic test case used by Playwright.',
  type: 'POSITIVE',
  priority: 'MEDIUM',
  status: 'DRAFT',
  preconditions: '',
  steps: [{
    order: 1,
    action: 'Open the detail page',
    testData: '',
    expectedResult: 'The shared header is visible',
  }],
  expectedResult: 'The shared header is visible',
  createdBy: 'detail-header-admin',
  updatedBy: 'detail-header-admin',
  createdAt: '2026-07-26T10:00:00Z',
  updatedAt: '2026-07-26T10:00:00Z',
};

const knowledgePage = {
  id: KNOWLEDGE_PAGE_ID,
  title: 'Knowledge header contract',
  content: 'Deterministic content for the detail header layout test.',
  status: 'INDEXED',
  editable: true,
  shareManageable: false,
  spaceId: null,
  createdAt: '2026-07-26T10:00:00Z',
  updatedAt: '2026-07-26T10:00:00Z',
};

const targetRoutes = [
  {
    label: 'tms edit',
    path: `/tms/${TEST_CASE_ID}/edit`,
    title: 'Редактирование теста',
    titleElement: 'heading',
    sidebarLabel: 'список проектов',
  },
  {
    label: 'knowledge view',
    path: `/knowledge/${KNOWLEDGE_PAGE_ID}`,
    title: knowledgePage.title,
    titleElement: 'heading',
    sidebarLabel: 'дерево базы знаний',
  },
  {
    label: 'knowledge edit',
    path: `/knowledge/${KNOWLEDGE_PAGE_ID}/edit`,
    title: knowledgePage.title,
    titleElement: 'input',
    sidebarLabel: 'дерево базы знаний',
  },
] as const;

const viewports = [
  { label: 'desktop', width: 1440, height: 900 },
  { label: 'mobile', width: 390, height: 844 },
] as const;

const titleElementSelector = [
  '[data-app-page-header-title="true"]:is(h1, h2, h3, h4, h5, h6, input)',
  '[data-app-page-header-title="true"] :is(h1, h2, h3, h4, h5, h6, input)',
].join(', ');

type Typography = {
  fontFamily: string;
  fontSize: string;
  fontWeight: string;
  lineHeight: string;
};

type HeaderGeometry = {
  shellLeft: number;
  shellRight: number;
  headerLeft: number;
  headerRight: number;
  headerBottom: number;
  headerHeight: number;
  headerClientWidth: number;
  headerScrollWidth: number;
  workspaceTop: number;
  sidebarTop: number;
  titleLeft: number;
  titleRight: number;
  documentClientWidth: number;
  documentScrollWidth: number;
  backgroundColor: string;
  boxShadow: string;
};

async function installDetailHeaderMocks(page: Page): Promise<void> {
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

    if (pathname === '/api/v1/chats' && method === 'GET') {
      await respond([chatSession]);
      return;
    }

    if (
      (
        pathname === `/api/v1/chats/${CHAT_SESSION_ID}/messages`
        || pathname === `/api/v1/chats/${CHAT_SESSION_ID}/branches`
      )
      && method === 'GET'
    ) {
      await respond([]);
      return;
    }

    if (pathname === '/api/v1/tms/projects' && method === 'GET') {
      await respond([project]);
      return;
    }

    if (pathname === '/api/v1/tms/projects/active' && method === 'GET') {
      await respond([project]);
      return;
    }

    if (pathname === `/api/v1/tms/projects/${PROJECT_ID}` && method === 'GET') {
      await respond(project);
      return;
    }

    if (pathname === `/api/v1/tms/test-cases/${TEST_CASE_ID}` && method === 'GET') {
      await respond(testCase);
      return;
    }

    if (pathname.startsWith('/api/v1/tms/') && method === 'GET') {
      await respond([]);
      return;
    }

    if (pathname === `/api/v1/knowledge-base/${KNOWLEDGE_PAGE_ID}` && method === 'GET') {
      await respond(knowledgePage);
      return;
    }

    if (pathname === '/api/v1/knowledge-base' && method === 'GET') {
      await respond([knowledgePage]);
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
        size: 250,
        number: 0,
      });
      return;
    }

    await respond([]);
  });
}

async function readTypography(element: Locator): Promise<Typography> {
  return element.evaluate((titleElement) => {
    const style = getComputedStyle(titleElement);
    return {
      fontFamily: style.fontFamily,
      fontSize: style.fontSize,
      fontWeight: style.fontWeight,
      lineHeight: style.lineHeight,
    };
  });
}

async function readHeaderGeometry(shell: Locator): Promise<HeaderGeometry> {
  return shell.evaluate((shellElement) => {
    const header = shellElement.querySelector<HTMLElement>(
      ':scope > [data-app-page-header="true"]',
    );
    const workspace = shellElement.querySelector<HTMLElement>(
      ':scope > [data-sidebar-layout-workspace="true"]',
    );
    const sidebar = workspace?.querySelector<HTMLElement>(':scope > aside');
    const titleSlot = header?.querySelector<HTMLElement>(
      '[data-app-page-header-title="true"]',
    );
    const title = titleSlot?.matches('h1, h2, h3, h4, h5, h6, input')
      ? titleSlot
      : titleSlot?.querySelector<HTMLElement>('h1, h2, h3, h4, h5, h6, input');

    if (!header || !workspace || !sidebar || !title) {
      throw new Error('Detail page sidebar/header contract nodes are missing.');
    }

    const shellRect = shellElement.getBoundingClientRect();
    const headerRect = header.getBoundingClientRect();
    const workspaceRect = workspace.getBoundingClientRect();
    const sidebarRect = sidebar.getBoundingClientRect();
    const titleRect = title.getBoundingClientRect();
    const headerStyle = getComputedStyle(header);

    return {
      shellLeft: shellRect.left,
      shellRight: shellRect.right,
      headerLeft: headerRect.left,
      headerRight: headerRect.right,
      headerBottom: headerRect.bottom,
      headerHeight: headerRect.height,
      headerClientWidth: header.clientWidth,
      headerScrollWidth: header.scrollWidth,
      workspaceTop: workspaceRect.top,
      sidebarTop: sidebarRect.top,
      titleLeft: titleRect.left,
      titleRight: titleRect.right,
      documentClientWidth: document.documentElement.clientWidth,
      documentScrollWidth: document.documentElement.scrollWidth,
      backgroundColor: headerStyle.backgroundColor,
      boxShadow: headerStyle.boxShadow,
    };
  });
}

test.describe('detail page headers match the chat header contract', () => {
  for (const viewport of viewports) {
    for (const route of targetRoutes) {
      test(`${route.label} · ${viewport.label}`, async ({ page }) => {
        const pageErrors: string[] = [];
        page.on('pageerror', (error) => pageErrors.push(error.message));

        await installDetailHeaderMocks(page);
        await page.setViewportSize({
          width: viewport.width,
          height: viewport.height,
        });

        await page.goto(`/chat?sessionId=${CHAT_SESSION_ID}`, {
          waitUntil: 'domcontentloaded',
        });

        const chatHeader = page.locator(
          '[data-app-page-header="true"][data-page-header-layout="compact"]',
        ).first();
        const chatTitle = chatHeader.locator(titleElementSelector).first();
        await expect(chatHeader).toBeVisible();
        await expect(chatTitle).toHaveText(chatSession.chatName);

        const chatTypography = await readTypography(chatTitle);
        const chatHeaderHeight = await chatHeader.evaluate(
          (headerElement) => headerElement.getBoundingClientRect().height,
        );
        expect(chatTypography).toEqual({
          fontFamily: chatTypography.fontFamily,
          fontSize: '14px',
          fontWeight: '500',
          lineHeight: '20px',
        });
        expect(chatTypography.fontFamily.trim()).not.toBe('');

        await page.goto(route.path, { waitUntil: 'domcontentloaded' });

        const shell = page.locator('[data-sidebar-layout-shell="true"]').first();
        const header = shell.locator(
          ':scope > [data-app-page-header="true"][data-page-header-layout="compact"]',
        );
        const workspace = shell.locator(
          ':scope > [data-sidebar-layout-workspace="true"]',
        );
        const sidebar = workspace.locator(':scope > aside').first();
        const title = header.locator(titleElementSelector).first();
        const sidebarToggle = header.locator('[data-sidebar-layout-toggle="true"]');

        await expect(shell).toBeVisible();
        await expect(header).toBeVisible();
        await expect(workspace).toBeVisible();
        await expect(sidebar).toBeVisible();
        await expect(title).toBeVisible();
        await expect(sidebarToggle).toHaveAttribute(
          'aria-label',
          `Скрыть ${route.sidebarLabel}`,
        );
        await expect(sidebarToggle).toHaveAttribute('aria-expanded', 'true');

        if (route.titleElement === 'input') {
          await expect(title).toHaveValue(route.title);
        } else {
          await expect(title).toHaveText(route.title);
        }

        expect.soft(
          await readTypography(title),
          `${route.label} @ ${viewport.label} must match the chat title`,
        ).toEqual(chatTypography);

        const geometry = await readHeaderGeometry(shell);
        const context = `${route.label} @ ${viewport.label}`;

        expect.soft(
          Math.abs(geometry.headerLeft - geometry.shellLeft),
          `${context}: header starts at the shell edge`,
        ).toBeLessThanOrEqual(1);
        expect.soft(
          Math.abs(geometry.headerRight - geometry.shellRight),
          `${context}: header ends at the shell edge`,
        ).toBeLessThanOrEqual(1);
        expect.soft(
          Math.abs(geometry.workspaceTop - geometry.headerBottom),
          `${context}: workspace starts below the header`,
        ).toBeLessThanOrEqual(1);
        expect.soft(
          Math.abs(geometry.sidebarTop - geometry.headerBottom),
          `${context}: sidebar starts below the header`,
        ).toBeLessThanOrEqual(1);
        expect.soft(
          geometry.headerScrollWidth,
          `${context}: header has no horizontal overflow`,
        ).toBeLessThanOrEqual(geometry.headerClientWidth + 1);
        expect.soft(
          geometry.documentScrollWidth,
          `${context}: document has no horizontal overflow`,
        ).toBeLessThanOrEqual(geometry.documentClientWidth + 1);
        expect.soft(
          geometry.titleLeft,
          `${context}: title remains inside the header`,
        ).toBeGreaterThanOrEqual(geometry.headerLeft - 1);
        expect.soft(
          geometry.titleRight,
          `${context}: title remains inside the header`,
        ).toBeLessThanOrEqual(geometry.headerRight + 1);
        expect.soft(
          geometry.headerHeight,
          `${context}: header height matches chat`,
        ).toBe(chatHeaderHeight);
        expect.soft(geometry.backgroundColor, `${context}: surface is not transparent`)
          .not.toBe('rgba(0, 0, 0, 0)');
        expect.soft(geometry.boxShadow, `${context}: surface keeps its divider`)
          .not.toBe('none');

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
            throw new Error('Collapsed detail sidebar contract nodes are missing.');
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

        expect.soft(collapsedGeometry.sidebarConnected, `${context}: sidebar remains mounted`)
          .toBe(true);
        expect.soft(collapsedGeometry.sidebarDisplay, `${context}: sidebar is visually hidden`)
          .toBe('none');
        expect.soft(
          Math.abs(collapsedGeometry.contentLeft - collapsedGeometry.workspaceLeft),
          `${context}: content uses the released horizontal space`,
        ).toBeLessThanOrEqual(1);
        expect.soft(
          Math.abs(collapsedGeometry.contentTop - collapsedGeometry.workspaceTop),
          `${context}: content uses the released vertical space`,
        ).toBeLessThanOrEqual(1);
        expect.soft(
          collapsedGeometry.documentScrollWidth,
          `${context}: collapsed layout has no horizontal overflow`,
        ).toBeLessThanOrEqual(collapsedGeometry.documentClientWidth + 1);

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
});
