import { expect, test, type Locator, type Page } from '@playwright/test';

const PROJECT_ID = 'c4398a85-6516-423a-9bc4-e5e5dc992f08';
const CHAT_SESSION_ID = 'e959add1-47bb-429b-a791-6ad4643a5e04';

const headers = {
  'cache-control': 'no-store',
  'content-type': 'application/json; charset=utf-8',
};

const profile = {
  username: 'header-layout-admin',
  userId: 'header-layout-admin-id',
  displayName: 'Header Layout Admin',
  email: 'header-layout-admin@example.invalid',
  initials: 'HA',
  roles: ['ROLE_ADMIN'],
  permissions: ['AGENTOPS_MANAGE'],
};

const project = {
  id: PROJECT_ID,
  name: 'Header typography project',
  description: 'Project used by the page-header typography contract.',
  status: 'ACTIVE',
  createdAt: '2026-07-26T10:00:00Z',
  updatedAt: '2026-07-26T10:00:00Z',
};

const chatSession = {
  sessionId: CHAT_SESSION_ID,
  chatName: 'Header typography baseline',
  lastMessageContent: '',
  lastMessageTimestamp: '2026-07-26T10:00:00Z',
  pinned: false,
  activeBranches: {},
};

const targetRoutes = [
  { label: 'knowledge', path: '/knowledge' },
  { label: 'tms', path: `/tms/projects/${PROJECT_ID}?tab=list` },
  { label: 'issues', path: `/issues/projects/${PROJECT_ID}` },
  { label: 'integrations', path: '/integrations' },
  { label: 'agents', path: '/agents' },
] as const;

const viewports = [
  { label: 'desktop', width: 1440, height: 900 },
  { label: 'mid', width: 900, height: 900 },
  { label: 'above-breakpoint', width: 769, height: 900 },
  { label: 'breakpoint', width: 768, height: 900 },
  { label: 'mobile', width: 390, height: 844 },
] as const;

type HeaderTitleMetrics = {
  fontFamily: string;
  fontSize: string;
  fontWeight: string;
  lineHeight: string;
  headerLeft: number;
  headerRight: number;
  headerClientWidth: number;
  headerScrollWidth: number;
  titleLeft: number;
  titleRight: number;
  titleClientWidth: number;
  titleScrollWidth: number;
  documentClientWidth: number;
  documentScrollWidth: number;
};

async function installHeaderMocks(page: Page): Promise<void> {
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

async function readHeaderTitleMetrics(header: Locator): Promise<HeaderTitleMetrics> {
  return header.evaluate((headerElement) => {
    const title = headerElement.querySelector<HTMLElement>('h1, h2, h3, h4, h5, h6');
    if (!title) {
      throw new Error('The page header does not contain a heading.');
    }

    const titleStyle = getComputedStyle(title);
    const headerRect = headerElement.getBoundingClientRect();
    const titleRect = title.getBoundingClientRect();

    return {
      fontFamily: titleStyle.fontFamily,
      fontSize: titleStyle.fontSize,
      fontWeight: titleStyle.fontWeight,
      lineHeight: titleStyle.lineHeight,
      headerLeft: headerRect.left,
      headerRight: headerRect.right,
      headerClientWidth: headerElement.clientWidth,
      headerScrollWidth: headerElement.scrollWidth,
      titleLeft: titleRect.left,
      titleRight: titleRect.right,
      titleClientWidth: title.clientWidth,
      titleScrollWidth: title.scrollWidth,
      documentClientWidth: document.documentElement.clientWidth,
      documentScrollWidth: document.documentElement.scrollWidth,
    };
  });
}

function expectTitleContained(
  metrics: HeaderTitleMetrics,
  context: string,
): void {
  expect.soft(
    metrics.titleLeft,
    `${context}: title must not cross the left header edge`,
  ).toBeGreaterThanOrEqual(metrics.headerLeft - 1);
  expect.soft(
    metrics.titleRight,
    `${context}: title must not cross the right header edge`,
  ).toBeLessThanOrEqual(metrics.headerRight + 1);
  expect.soft(
    metrics.headerScrollWidth,
    `${context}: header must not overflow horizontally`,
  ).toBeLessThanOrEqual(metrics.headerClientWidth + 1);
  expect.soft(
    metrics.titleScrollWidth,
    `${context}: title must not overflow horizontally`,
  ).toBeLessThanOrEqual(metrics.titleClientWidth + 1);
  expect.soft(
    metrics.documentScrollWidth,
    `${context}: page must not overflow horizontally`,
  ).toBeLessThanOrEqual(metrics.documentClientWidth + 1);
}

test.describe('page-header typography matches the real chat header', () => {
  for (const viewport of viewports) {
    test(`header typography parity · ${viewport.label}`, async ({ page }) => {
      const pageErrors: string[] = [];
      page.on('pageerror', (error) => pageErrors.push(error.message));

      await installHeaderMocks(page);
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
      await expect(chatHeader).toBeVisible();
      await expect(chatHeader.locator('h1')).toHaveText(chatSession.chatName);

      const chatMetrics = await readHeaderTitleMetrics(chatHeader);
      expect({
        fontSize: chatMetrics.fontSize,
        fontWeight: chatMetrics.fontWeight,
        lineHeight: chatMetrics.lineHeight,
      }).toEqual({
        fontSize: '14px',
        fontWeight: '500',
        lineHeight: '20px',
      });
      expect(chatMetrics.fontFamily.trim()).not.toBe('');
      expectTitleContained(chatMetrics, `chat @ ${viewport.label}`);

      for (const route of targetRoutes) {
        await page.goto(route.path, { waitUntil: 'domcontentloaded' });

        const targetHeader = page.locator(
          '[data-sidebar-layout-shell="true"] > [data-app-page-header="true"]',
        ).first();
        await expect(targetHeader).toBeVisible();
        await expect(targetHeader.locator('h1, h2, h3, h4, h5, h6').first()).toBeVisible();

        const targetMetrics = await readHeaderTitleMetrics(targetHeader);
        expect.soft(
          {
            fontFamily: targetMetrics.fontFamily,
            fontSize: targetMetrics.fontSize,
            fontWeight: targetMetrics.fontWeight,
            lineHeight: targetMetrics.lineHeight,
          },
          `${route.label} @ ${viewport.label} must match the chat title`,
        ).toEqual({
          fontFamily: chatMetrics.fontFamily,
          fontSize: '14px',
          fontWeight: '500',
          lineHeight: '20px',
        });
        expectTitleContained(targetMetrics, `${route.label} @ ${viewport.label}`);
      }

      expect(pageErrors).toEqual([]);
    });
  }
});
