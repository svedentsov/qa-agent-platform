import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { expect, test, type Page } from '@playwright/test';

type RouteCase = {
  label: string;
  normalized: string;
  samplePath: string;
};

type RedirectCase = {
  label: string;
  sourcePath: string;
  targetPath: string;
};

const SAMPLE_UUIDS = {
  agent: '11111111-1111-4111-8111-111111111111',
  run: '22222222-2222-4222-8222-222222222222',
  row: '33333333-3333-4333-8333-333333333333',
  evaluation: '44444444-4444-4444-8444-444444444444',
  scenario: '55555555-5555-4555-8555-555555555555',
  page: '66666666-6666-4666-8666-666666666666',
  file: '77777777-7777-4777-8777-777777777777',
  project: '88888888-8888-4888-8888-888888888888',
  item: '99999999-9999-4999-8999-999999999999',
} as const;

const adminProfile = {
  userId: '00000000-0000-0000-0000-000000000010',
  username: 'route-smoke-admin@example.test',
  displayName: 'Route smoke admin',
  email: 'route-smoke-admin@example.test',
  initials: 'RS',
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

const mainSource = readFileSync(resolve(process.cwd(), 'src', 'main.tsx'), 'utf8');
const staticRouteEntries = Array.from(
  mainSource.matchAll(/\{path:\s*'([^']+)',\s*PageComponent:/g),
  (match) => match[1],
);

const normalizeRoute = (path: string): string => (
  path.length > 1 && path.endsWith('/') ? path.slice(0, -1) : path
);

const shadowedStaticRoutePaths = new Set([
  '/agentops/scenarios/new',
  '/agentops/scenario-coverage-matrix',
  '/agentops/scenario-library',
]);

const staticRouteCases: RouteCase[] = staticRouteEntries
  .filter((path) => !shadowedStaticRoutePaths.has(normalizeRoute(path)))
  .map((path) => {
    const normalized = normalizeRoute(path);
    return {
      label: normalized,
      normalized,
      samplePath: normalized === '/agentops/metrics'
        ? '/agentops/metrics/seed_stability/risk-dashboard'
        : normalized,
    };
  });

const manualDispatchRoutes: RouteCase[] = [
  { label: 'welcome', normalized: '/welcome', samplePath: '/welcome' },
  {
    label: 'push row-next with evaluation',
    normalized: '/ai-agent-testing/push-quality/:runId/rows/:rowId/next/evaluations/:evaluationId',
    samplePath: `/ai-agent-testing/push-quality/${SAMPLE_UUIDS.run}/rows/${SAMPLE_UUIDS.row}/next/evaluations/${SAMPLE_UUIDS.evaluation}`,
  },
  {
    label: 'push evaluator detail',
    normalized: '/ai-agent-testing/push-quality/evaluators/:evaluatorCode',
    samplePath: '/ai-agent-testing/push-quality/evaluators/TOV_FRIENDLY_TONE',
  },
  {
    label: 'chat session',
    normalized: '/chat/:sessionId',
    samplePath: `/chat/${SAMPLE_UUIDS.run}`,
  },
  {
    label: 'agent runtime task board',
    normalized: '/ai-agent-testing/task-board',
    samplePath: '/ai-agent-testing/task-board',
  },
  {
    label: 'push run detail',
    normalized: '/ai-agent-testing/push-quality/:runId',
    samplePath: `/ai-agent-testing/push-quality/${SAMPLE_UUIDS.run}`,
  },
  {
    label: 'agent task workspaces',
    normalized: '/agent-runtime/task-workspaces',
    samplePath: '/agent-runtime/task-workspaces',
  },
  {
    label: 'runtime trajectories',
    normalized: '/ai-agent-testing/trajectories',
    samplePath: `/ai-agent-testing/trajectories?sessionId=${SAMPLE_UUIDS.run}&executionId=${SAMPLE_UUIDS.item}`,
  },
  {
    label: 'post-run reviews',
    normalized: '/ai-agent-testing/post-run-reviews',
    samplePath: `/ai-agent-testing/post-run-reviews?runId=${SAMPLE_UUIDS.run}`,
  },
  {
    label: 'AI run diagnostics',
    normalized: '/ai-agent-testing/runs/:runId/diagnostics',
    samplePath: `/ai-agent-testing/runs/${SAMPLE_UUIDS.run}/diagnostics`,
  },
  {
    label: 'AI run detail',
    normalized: '/ai-agent-testing/runs/:runId',
    samplePath: `/ai-agent-testing/runs/${SAMPLE_UUIDS.run}`,
  },
  {
    label: 'AI run comparison',
    normalized: '/ai-agent-testing/compare',
    samplePath: `/ai-agent-testing/compare?baselineRunId=${SAMPLE_UUIDS.run}&candidateRunId=${SAMPLE_UUIDS.item}`,
  },
  {
    label: 'AI scenarios explicit dispatch',
    normalized: '/ai-agent-testing/scenarios',
    samplePath: '/ai-agent-testing/scenarios',
  },
  {
    label: 'scenario release approval',
    normalized: '/ai-agent-testing/scenario-library/:scenarioId/release-approval',
    samplePath: `/ai-agent-testing/scenario-library/${SAMPLE_UUIDS.scenario}/release-approval`,
  },
  {
    label: 'scenario detail',
    normalized: '/ai-agent-testing/scenarios/:scenarioId',
    samplePath: `/ai-agent-testing/scenarios/${SAMPLE_UUIDS.scenario}`,
  },
  {
    label: 'AgentOps run review',
    normalized: '/agentops/runs/:runId/review',
    samplePath: `/agentops/runs/${SAMPLE_UUIDS.run}/review`,
  },
  {
    label: 'AgentOps run monitoring',
    normalized: '/agentops/runs/:runId/monitoring',
    samplePath: `/agentops/runs/${SAMPLE_UUIDS.run}/monitoring`,
  },
  {
    label: 'AgentOps run failure diagnostics',
    normalized: '/agentops/runs/:runId/failure-diagnostics',
    samplePath: `/agentops/runs/${SAMPLE_UUIDS.run}/failure-diagnostics`,
  },
  {
    label: 'draft generator testbench',
    normalized: '/agents/test-case-draft-generator/testbench',
    samplePath: '/agents/test-case-draft-generator/testbench',
  },
  {
    label: 'agent testbench',
    normalized: '/agents/:agentName/testbench',
    samplePath: '/agents/accessibility-auditor/testbench',
  },
  {
    label: 'knowledge new',
    normalized: '/knowledge/new',
    samplePath: '/knowledge/new',
  },
  {
    label: 'knowledge file edit',
    normalized: '/knowledge/files/:fileId/edit',
    samplePath: `/knowledge/files/${SAMPLE_UUIDS.file}/edit`,
  },
  {
    label: 'knowledge file view',
    normalized: '/knowledge/files/:fileId',
    samplePath: `/knowledge/files/${SAMPLE_UUIDS.file}`,
  },
  {
    label: 'knowledge page edit',
    normalized: '/knowledge/:pageId/edit',
    samplePath: `/knowledge/${SAMPLE_UUIDS.page}/edit`,
  },
  {
    label: 'knowledge page view',
    normalized: '/knowledge/:pageId',
    samplePath: `/knowledge/${SAMPLE_UUIDS.page}`,
  },
  {
    label: 'TMS project',
    normalized: '/tms/projects/:projectId',
    samplePath: `/tms/projects/${SAMPLE_UUIDS.project}`,
  },
  { label: 'TMS new', normalized: '/tms/new', samplePath: '/tms/new' },
  {
    label: 'TMS test edit',
    normalized: '/tms/:testCaseId/edit',
    samplePath: `/tms/${SAMPLE_UUIDS.item}/edit`,
  },
  {
    label: 'issues project',
    normalized: '/issues/projects/:projectId',
    samplePath: `/issues/projects/${SAMPLE_UUIDS.project}`,
  },
  {
    label: 'issue edit',
    normalized: '/issues/:issueId/edit',
    samplePath: `/issues/${SAMPLE_UUIDS.item}/edit`,
  },
  {
    label: 'issue detail',
    normalized: '/issues/:issueId',
    samplePath: `/issues/${SAMPLE_UUIDS.item}`,
  },
];

const redirectRoutes: RedirectCase[] = [
  { label: 'QA assistant', sourcePath: '/qa-assistant', targetPath: '/welcome' },
  { label: 'legacy files', sourcePath: `/files/${SAMPLE_UUIDS.file}`, targetPath: '/knowledge' },
  { label: 'AgentOps root', sourcePath: '/agentops', targetPath: '/agentops/observability' },
  {
    label: 'AgentOps scenarios new',
    sourcePath: '/agentops/scenarios/new?source=route-smoke',
    targetPath: '/ai-agent-testing/scenarios/new?source=route-smoke',
  },
  {
    label: 'AgentOps scenario library',
    sourcePath: `/agentops/scenario-library/${SAMPLE_UUIDS.scenario}/release-approval?source=route-smoke`,
    targetPath: `/ai-agent-testing/scenario-library/${SAMPLE_UUIDS.scenario}/release-approval?source=route-smoke`,
  },
  {
    label: 'AgentOps coverage matrix',
    sourcePath: '/agentops/scenario-coverage-matrix?source=route-smoke',
    targetPath: '/ai-agent-testing/scenario-coverage-matrix?source=route-smoke',
  },
  {
    label: 'AgentOps scenario generator',
    sourcePath: '/agentops/scenario-generator?source=route-smoke',
    targetPath: '/ai-agent-testing/scenarios/new?source=route-smoke',
  },
  {
    label: 'legacy TMS test case',
    sourcePath: `/tms/test-cases/${SAMPLE_UUIDS.item}?source=route-smoke`,
    targetPath: `/tms/${SAMPLE_UUIDS.item}/edit?source=route-smoke`,
  },
  {
    label: 'TMS UUID detail',
    sourcePath: `/tms/${SAMPLE_UUIDS.item}`,
    targetPath: `/tms/${SAMPLE_UUIDS.item}/edit`,
  },
];

const installApiFallback = async (page: Page, authenticated = true): Promise<void> => {
  await page.route(/^https?:\/\/[^/]+\/api\//, async (route) => {
    const request = route.request();
    const url = new URL(request.url());

    if (url.pathname === '/api/v1/auth/me' && request.method() === 'GET') {
      await route.fulfill({
        status: authenticated ? 200 : 401,
        headers: { 'cache-control': 'no-store', 'content-type': 'application/json; charset=utf-8' },
        body: JSON.stringify(authenticated
          ? { user: adminProfile }
          : { code: 'AUTH_REQUIRED', message: 'Authentication required' }),
      });
      return;
    }

    await route.fulfill({
      status: 503,
      headers: { 'cache-control': 'no-store', 'content-type': 'application/json; charset=utf-8' },
      body: JSON.stringify({
        code: 'ROUTE_SMOKE_EMPTY',
        message: `No domain fixture for ${request.method()} ${url.pathname}`,
      }),
    });
  });
};

const isReactConsoleProblem = (type: string, message: string): boolean => (
  (type === 'error' || type === 'warning')
  && /(?:react|warning:|invalid hook|validateDOMNesting|error boundary|ошибка рендера приложения|the above error occurred)/i.test(message)
);

const expectHealthyRenderedRoute = async (
  page: Page,
  routeLabel: string,
  pageErrors: string[],
  reactConsoleProblems: string[],
): Promise<void> => {
  const appRoot = page.locator('#app-root');
  await expect(appRoot, `${routeLabel}: app root is blank`).not.toBeEmpty({ timeout: 20_000 });
  await expect(appRoot.locator(':scope > *').first(), `${routeLabel}: app root has no visible surface`).toBeVisible();
  await expect(page.locator('.page-loading'), `${routeLabel}: lazy page never resolved`).toHaveCount(0, { timeout: 20_000 });
  await expect(page.locator('.app-error-state'), `${routeLabel}: application error boundary rendered`).toHaveCount(0);

  const dimensions = await page.evaluate(() => ({
    clientWidth: document.documentElement.clientWidth,
    scrollWidth: document.documentElement.scrollWidth,
  }));
  expect(
    dimensions.scrollWidth,
    `${routeLabel}: document overflows horizontally (${dimensions.scrollWidth} > ${dimensions.clientWidth})`,
  ).toBeLessThanOrEqual(dimensions.clientWidth + 1);

  const inlineStyleSentinels = await page.locator('[style]').evaluateAll((elements) => elements.map((element) => ({
    tag: element.tagName.toLowerCase(),
    id: element.id,
    className: typeof element.className === 'string' ? element.className : '',
    style: element.getAttribute('style'),
  })));
  expect(inlineStyleSentinels, `${routeLabel}: inline style attribute rendered`).toEqual([]);
  expect(pageErrors, `${routeLabel}: uncaught page errors`).toEqual([]);
  expect(reactConsoleProblems, `${routeLabel}: React console errors`).toEqual([]);
};

const openRoute = async (
  page: Page,
  routeCase: RouteCase,
): Promise<void> => {
  const pageErrors: string[] = [];
  const reactConsoleProblems: string[] = [];
  page.on('pageerror', (error) => pageErrors.push(error.message));
  page.on('console', (message) => {
    if (isReactConsoleProblem(message.type(), message.text())) {
      reactConsoleProblems.push(`${message.type()}: ${message.text()}`);
    }
  });
  await installApiFallback(page);
  await page.goto(routeCase.samplePath, { waitUntil: 'domcontentloaded' });
  await expectHealthyRenderedRoute(
    page,
    `${routeCase.normalized} (${routeCase.samplePath})`,
    pageErrors,
    reactConsoleProblems,
  );
};

test.describe('platform route inventory contract', () => {
  test('main.tsx exposes exactly 80 static entries and 77 unique reachable normalized routes', () => {
    const normalizedStaticEntries = staticRouteEntries.map(normalizeRoute);
    const normalizedReachableRoutes = staticRouteCases.map((route) => route.normalized);

    expect(staticRouteEntries).toHaveLength(80);
    expect(new Set(normalizedStaticEntries).size).toBe(80);
    expect([...shadowedStaticRoutePaths].every((path) => normalizedStaticEntries.includes(path))).toBe(true);
    expect(normalizedReachableRoutes).toHaveLength(77);
    expect(new Set(normalizedReachableRoutes).size).toBe(77);
    expect(normalizedReachableRoutes).not.toContain('/login');
    expect(manualDispatchRoutes).toHaveLength(31);
    expect(new Set(manualDispatchRoutes.map((route) => route.normalized)).size).toBe(31);
    expect(redirectRoutes).toHaveLength(9);
  });
});

test.describe('77 normalized reachable static routes', () => {
  for (const routeCase of staticRouteCases) {
    test(`direct navigation · ${routeCase.label}`, async ({ page }) => {
      await openRoute(page, routeCase);
    });
  }
});

test.describe('31 manual dispatch branches', () => {
  for (const routeCase of manualDispatchRoutes) {
    test(`direct navigation · ${routeCase.label}`, async ({ page }) => {
      await openRoute(page, routeCase);
    });
  }
});

test.describe('9 redirect route entries', () => {
  for (const redirect of redirectRoutes) {
    test(`${redirect.label} redirects to its canonical route`, async ({ page }) => {
      const pageErrors: string[] = [];
      const reactConsoleProblems: string[] = [];
      page.on('pageerror', (error) => pageErrors.push(error.message));
      page.on('console', (message) => {
        if (isReactConsoleProblem(message.type(), message.text())) {
          reactConsoleProblems.push(`${message.type()}: ${message.text()}`);
        }
      });
      await installApiFallback(page);
      await page.goto(redirect.sourcePath, { waitUntil: 'domcontentloaded' });
      await expect(page).toHaveURL(new RegExp(
        `${redirect.targetPath.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')}(?:#.*)?$`,
      ));
      await expectHealthyRenderedRoute(
        page,
        `${redirect.sourcePath} → ${redirect.targetPath}`,
        pageErrors,
        reactConsoleProblems,
      );
    });
  }
});

test.describe('separate shell routes', () => {
  test('/login renders the public shell outside the 77 authenticated routes', async ({ page }) => {
    const pageErrors: string[] = [];
    const reactConsoleProblems: string[] = [];
    page.on('pageerror', (error) => pageErrors.push(error.message));
    page.on('console', (message) => {
      if (isReactConsoleProblem(message.type(), message.text())) {
        reactConsoleProblems.push(`${message.type()}: ${message.text()}`);
      }
    });
    await installApiFallback(page, false);
    await page.goto('/login', { waitUntil: 'domcontentloaded' });
    await expect(page.locator('#auth-username')).toBeVisible();
    await expect(page.locator('#auth-password')).toBeVisible();
    await expectHealthyRenderedRoute(page, '/login', pageErrors, reactConsoleProblems);
  });

  test('/ renders the authenticated Chat shell', async ({ page }) => {
    await openRoute(page, { label: 'authenticated root', normalized: '/', samplePath: '/' });
    await expect(page.getByRole('navigation', { name: 'Основная навигация' })).toBeVisible();
  });
});
