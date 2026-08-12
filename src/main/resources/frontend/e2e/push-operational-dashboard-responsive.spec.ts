import { expect, test, type Page } from '@playwright/test';
import AxeBuilder from '@axe-core/playwright';
import { installAuthenticatedSessionMock } from './fixtures/auth-session-mock';

const projectId = '92a32e7d-7dee-4da3-8607-db7f4279a28a';
const headers = {
  'cache-control': 'no-store',
  'content-type': 'application/json; charset=utf-8',
};

const observation = (
  groupKey: string,
  metricKey: string,
  value: number | null,
  bucketStart: string | null,
  status: 'AVAILABLE' | 'PARTIAL' | 'NOT_AVAILABLE' | 'EMPTY' = 'AVAILABLE',
  reasonCode: string | null = null,
) => ({
  groupKey,
  metricKey,
  label: metricKey,
  kind: bucketStart ? 'TIME_SERIES' : 'KPI',
  status,
  unit: 'runs',
  value,
  numerator: null,
  denominator: null,
  bucketStart,
  category: null,
  reasonCode,
});

const dashboard = {
  schemaVersion: 'push-project-operational-dashboard-v2',
  operationalCatalogVersion: 'push-ops-metrics-v1',
  rollupVersion: 'push-project-operational-rollup-v2',
  readModelVersion: 'push-project-operational-snapshot-v2',
  projectId,
  from: '2026-08-03T12:00:00Z',
  to: '2026-08-10T12:00:00Z',
  asOf: '2026-08-10T12:00:01Z',
  generatedAt: '2026-08-10T12:00:01Z',
  registeredGroupCount: 11,
  presentedGroupCount: 11,
  groups: [
    {
      groupKey: 'THROUGHPUT',
      label: 'Throughput',
      status: 'PARTIAL',
      observations: [
        observation('THROUGHPUT', 'runs_per_day', 2, '2026-08-03T12:00:00Z'),
        observation('THROUGHPUT', 'runs_per_day', 8, '2026-08-10T12:00:00Z'),
        observation(
          'THROUGHPUT',
          'runs_per_day',
          null,
          '2026-08-09T12:00:00Z',
          'NOT_AVAILABLE',
          'NO_SAMPLES',
        ),
      ],
    },
    {
      groupKey: 'FAILURES',
      label: 'Failures',
      status: 'NOT_AVAILABLE',
      observations: [observation(
        'FAILURES',
        'failed_runs_total',
        null,
        null,
        'NOT_AVAILABLE',
        'NO_SAMPLES',
      )],
    },
    ...[
      'UPLOAD_PREFLIGHT',
      'LATENCY',
      'QUEUE',
      'LLM',
      'CACHE',
      'REVIEW_BLOCK',
      'ROW_REEVALUATION',
      'CORRECTED_RUNS',
      'DASHBOARD_HEALTH',
    ].map(groupKey => ({
      groupKey,
      label: groupKey,
      status: 'EMPTY',
      observations: [],
    })),
  ],
};

async function installMocks(page: Page): Promise<void> {
  await page.route('**/api/v1/**', async route => {
    const request = route.request();
    const requestUrl = new URL(request.url());
    const { pathname } = requestUrl;

    if (pathname === '/api/v1/push-quality/projects') {
      await route.fulfill({
        status: 200,
        headers,
        body: JSON.stringify([{ id: projectId, name: 'Push Quality E2E' }]),
      });
      return;
    }

    if (pathname === `/api/v1/projects/${projectId}/push-quality/operations`) {
      const from = requestUrl.searchParams.get('from') ?? dashboard.from;
      const to = requestUrl.searchParams.get('to') ?? dashboard.to;
      await route.fulfill({
        status: 200,
        headers,
        body: JSON.stringify({
          ...dashboard,
          from,
          to,
          asOf: to,
          generatedAt: to,
        }),
      });
      return;
    }

    await route.fulfill({
      status: 404,
      headers,
      body: JSON.stringify({ code: 'E2E_ROUTE_NOT_MOCKED' }),
    });
  });
  await installAuthenticatedSessionMock(page);
}

async function expectNoHorizontalOverflow(page: Page): Promise<void> {
  const dimensions = await page.evaluate(() => ({
    clientWidth: document.documentElement.clientWidth,
    scrollWidth: document.documentElement.scrollWidth,
    dashboardClientWidth: document.querySelector<HTMLElement>(
      '[data-push-operational-dashboard]',
    )?.clientWidth ?? 0,
    dashboardScrollWidth: document.querySelector<HTMLElement>(
      '[data-push-operational-dashboard]',
    )?.scrollWidth ?? 0,
    offenders: [...document.querySelectorAll<HTMLElement>(
      '[data-push-operational-dashboard] *',
    )]
      .filter(element => element.scrollWidth > element.clientWidth + 1)
      .slice(0, 12)
      .map(element => ({
        tag: element.tagName,
        className: element.className,
        clientWidth: element.clientWidth,
        scrollWidth: element.scrollWidth,
        text: element.textContent?.trim().slice(0, 80),
      })),
  }));
  expect(dimensions.scrollWidth).toBeLessThanOrEqual(dimensions.clientWidth + 1);
  expect(
    dimensions.dashboardScrollWidth,
    JSON.stringify(dimensions.offenders, null, 2),
  ).toBeLessThanOrEqual(
    dimensions.dashboardClientWidth + 1,
  );
}

async function expectNoBlockingAxeViolations(page: Page): Promise<void> {
  const result = await new AxeBuilder({ page })
    .exclude('[data-tabster-dummy]')
    .analyze();
  const blocking = result.violations.filter(violation => (
    violation.impact === 'critical' || violation.impact === 'serious'
  ));
  expect(
    blocking,
    blocking.map(violation => `${violation.id}: ${violation.help}`).join('\n'),
  ).toEqual([]);
}

test.describe('Push operational dashboard responsive contract', () => {
  for (const viewport of [
    { label: 'desktop', width: 1440, height: 900 },
    { label: 'mobile', width: 390, height: 844 },
    { label: 'zoom-200-equivalent', width: 720, height: 450 },
  ] as const) {
    test(`${viewport.label} keeps triage reachable without clipping`, async ({ page }) => {
      await installMocks(page);
      await page.setViewportSize(viewport);
      await page.goto(
        `/ai-agent-testing/push-quality/operations?projectId=${projectId}&windowDays=7`,
        { waitUntil: 'domcontentloaded' },
      );

      await expect(page.getByRole('heading', {
        level: 1,
        name: 'Операционные метрики push-аудита',
      })).toBeVisible();
      if (viewport.width <= 760) {
        const closeProjectList = page.getByRole('button', {
          name: 'Скрыть список проектов',
        });
        if (await closeProjectList.isVisible()) await closeProjectList.click();
      }
      await expect(page.getByRole('heading', {
        level: 2,
        name: 'Часть операционных данных недоступна',
      })).toBeVisible();
      await expect(page.getByRole('heading', {
        level: 3,
        name: 'Сначала проверьте',
      })).toBeVisible();
      await expect(page.getByRole('button', {
        name: /Ошибки.*За выбранный период нет наблюдений/,
      })).toBeVisible();
      await expect(page.getByRole('button', { name: 'Обновить' })).toBeVisible();
      await expect(page.getByRole('link', {
        name: 'Расширенный анализ в AgentOps',
      })).toBeVisible();

      if (viewport.width <= 560) {
        const sectionPicker = page.getByRole('combobox', {
          name: 'Разделы аудита push-контента',
        });
        await expect(sectionPicker).toBeVisible();
        await expect(sectionPicker).toHaveValue('operations');
        await expect(page.getByRole('button', {
          name: 'Показать все группы',
        })).toBeVisible();
        await expect(page.getByRole('heading', { name: 'Ошибки' })).toBeHidden();

        await page.getByRole('button', {
          name: /Ошибки.*За выбранный период нет наблюдений/,
        }).click();
        await expect(page.getByRole('heading', { name: 'Ошибки' })).toBeVisible();
        await expect(page.getByRole('heading', { name: 'Ошибки' })).toBeFocused();
      } else {
        await expect(page.getByText(/2 → 8 · рост, \+6/)).toBeVisible();
        const technicalDetails = page.getByText(
          'Технические детали сводки',
        ).locator('..');
        await expect(technicalDetails).not.toHaveAttribute('open', '');
      }

      await expectNoHorizontalOverflow(page);
      await expectNoBlockingAxeViolations(page);
    });
  }
});
