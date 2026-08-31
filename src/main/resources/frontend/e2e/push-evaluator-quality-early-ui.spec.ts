import AxeBuilder from '@axe-core/playwright';
import { expect, test, type Page, type TestInfo } from '@playwright/test';
import { installAuthenticatedSessionMock } from './fixtures/auth-session-mock';

const PROJECT_ID = '11111111-1111-4111-8111-111111111111';
const EVALUATOR_CODE = 'TOV_TITLE_LENGTH';
const COMPARISON_ID = '33333333-3333-4333-8333-333333333301';
const BATCH_ID = '77777777-7777-4777-8777-777777777701';

const matrixUrl = (
  `/ai-agent-testing/push-quality/check-matrix?projectId=${PROJECT_ID}`
  + '&fixtureScenario=normal-pair'
);

const installPlatformMocks = async (page: Page): Promise<string[]> => {
  const productionWrites: string[] = [];
  await page.route('**/api/v1/**', async (route) => {
    const request = route.request();
    const url = new URL(request.url());
    if (!['GET', 'HEAD', 'OPTIONS'].includes(request.method())) {
      productionWrites.push(`${request.method()} ${url.pathname}`);
    }
    await route.fulfill({
      status: 200,
      headers: { 'content-type': 'application/json; charset=utf-8' },
      body: JSON.stringify([]),
    });
  });
  await installAuthenticatedSessionMock(page);
  return productionWrites;
};

const attachViewportEvidence = async (
  page: Page,
  testInfo: TestInfo,
  name: string,
): Promise<void> => {
  await testInfo.attach(name, {
    body: await page.screenshot({ fullPage: true }),
    contentType: 'image/png',
  });
};

const expectNoSeriousA11yViolations = async (page: Page): Promise<void> => {
  const result = await new AxeBuilder({ page })
    .withTags(['wcag2a', 'wcag2aa'])
    .analyze();
  expect(result.violations.filter(item => (
    item.impact === 'critical' || item.impact === 'serious'
  ))).toEqual([]);
};

test.describe('push evaluator quality early UI', () => {
  test('desktop Matrix → evaluator → comparison → annotation stays fixture-only', async ({
    page,
  }, testInfo) => {
    const productionWrites = await installPlatformMocks(page);
    await page.setViewportSize({ width: 1440, height: 900 });
    await page.goto(matrixUrl);

    await expect(page.locator('[data-push-evaluator-quality-matrix]')).toBeVisible();
    await expect(page.getByRole('table')).toBeVisible();
    await expect(page.getByRole('columnheader', { name: /Проверка/ })).toBeVisible();
    await expect(page.getByText('Тестовый контур', { exact: false }).first()).toBeVisible();
    const matrixCell = page.getByRole('button', { name: /Длина заголовка:/ }).first();
    await matrixCell.focus();
    await page.keyboard.press('Enter');
    const openEvaluator = page.getByRole('link', { name: 'Открыть проверку' });
    await expect(openEvaluator).toBeVisible();
    await openEvaluator.focus();
    await page.keyboard.press('Enter');

    await expect(page).toHaveURL(new RegExp(`/push-quality/evaluators/${EVALUATOR_CODE}`));
    await expect(page.locator('[data-push-evaluator-quality-detail]')).toBeVisible();
    await page.reload();
    await expect(page.locator('[data-push-evaluator-quality-detail]')).toBeVisible();
    await page.goBack();
    await expect(page.locator('[data-push-evaluator-quality-matrix]')).toBeVisible();
    await page.goForward();
    await expect(page.locator('[data-push-evaluator-quality-detail]')).toBeVisible();
    await page.getByRole('button', { name: 'Выполнить preflight' }).click();
    await expect(page.getByRole('button', { name: 'Создать comparison' })).toBeEnabled();
    await page.getByRole('button', { name: 'Создать comparison' }).click();

    await expect(page).toHaveURL(new RegExp(`/quality-comparisons/${COMPARISON_ID}`));
    await expect(page.getByRole('heading', { name: 'Решение проверяющего' })).toBeVisible();
    await expect(page.getByRole('heading', { name: 'Golden evidence' })).toBeVisible();
    await expect(page.getByRole('heading', { name: 'Production evidence' })).toBeVisible();
    await page.getByRole('link', { name: 'Разметка' }).click();

    await expect(page).toHaveURL(new RegExp(`/annotation-batches/${BATCH_ID}`));
    await expect(page.locator('[data-push-quality-annotation-workspace]')).toBeVisible();
    await expectNoSeriousA11yViolations(page);
    await attachViewportEvidence(page, testInfo, 'desktop-annotation-workspace');
    expect(productionWrites).toEqual([]);
  });

  test('200% zoom and forced-colors preserve the core comparison workflow', async ({
    page,
  }, testInfo) => {
    const productionWrites = await installPlatformMocks(page);
    // A 640 CSS-pixel viewport is the reflow-equivalent of a 1280px desktop
    // viewport at 200% browser zoom, without CSS zoom's artificial scroll box.
    await page.setViewportSize({ width: 640, height: 450 });
    await page.emulateMedia({ forcedColors: 'active' });
    await page.goto(
      `/ai-agent-testing/push-quality/evaluators/${EVALUATOR_CODE}`
      + `/quality-comparisons/${COMPARISON_ID}?projectId=${PROJECT_ID}`
      + '&fixtureScenario=no-change',
    );
    await expect(page.getByRole('heading', { name: 'Golden evidence' })).toBeVisible();
    await expect(page.getByRole('heading', { name: 'Production evidence' })).toBeVisible();
    await expect(page.getByRole('heading', { name: 'Решение проверяющего' })).toBeVisible();
    const overflow = await page.evaluate(() => (
      document.documentElement.scrollWidth - document.documentElement.clientWidth
    ));
    expect(overflow).toBeLessThanOrEqual(1);
    await expectNoSeriousA11yViolations(page);
    await attachViewportEvidence(page, testInfo, 'forced-colors-zoom-200-comparison');
    expect(productionWrites).toEqual([]);
  });

  test('explicit cancel and retry mutate only the fixture aggregate', async ({ page }) => {
    const productionWrites = await installPlatformMocks(page);
    const comparisonPath = (
      `/ai-agent-testing/push-quality/evaluators/${EVALUATOR_CODE}`
      + `/quality-comparisons/${COMPARISON_ID}?projectId=${PROJECT_ID}`
    );

    await page.goto(`${comparisonPath}&fixtureScenario=in-progress-cancel`);
    await page.getByRole('button', { name: 'Отменить' }).click();
    await expect(page.getByText(/Отмена принята:/)).toBeVisible();

    await page.goto(`${comparisonPath}&fixtureScenario=failed-retry`);
    await page.getByRole('button', { name: 'Повторить failed slots' }).click();
    await expect(page.getByText(/Retry принят:/)).toBeVisible();

    expect(productionWrites).toEqual([]);
  });

  test('mobile comparison and annotation have readable fixture states without overflow', async ({
    page,
  }, testInfo) => {
    const productionWrites = await installPlatformMocks(page);
    await page.setViewportSize({ width: 390, height: 844 });
    await page.goto(
      `/ai-agent-testing/push-quality/evaluators/${EVALUATOR_CODE}`
      + `/quality-comparisons/${COMPARISON_ID}?projectId=${PROJECT_ID}`
      + '&fixtureScenario=technical-blocked',
    );

    await expect(
      page.locator('[data-push-evaluator-quality-comparison]')
        .locator('[data-app-status-badge="true"]', { hasText: 'Техническая блокировка' })
        .first(),
    ).toBeVisible();
    await expect(page.getByRole('heading', { name: 'Решение проверяющего' })).toBeVisible();
    await expect(page.locator('[data-push-evaluator-quality-comparison]')).toBeVisible();
    const comparisonOverflow = await page.evaluate(() => (
      document.documentElement.scrollWidth - window.innerWidth
    ));
    expect(comparisonOverflow).toBeLessThanOrEqual(1);
    await expectNoSeriousA11yViolations(page);
    await attachViewportEvidence(page, testInfo, 'mobile-technical-blocked-comparison');

    await page.goto(
      `/ai-agent-testing/push-quality/annotation-batches/${BATCH_ID}`
      + `?projectId=${PROJECT_ID}&fixtureScenario=adjudicator`,
    );
    await expect(page.locator('[data-push-quality-annotation-workspace]')).toBeVisible();
    await expect(page.getByRole('heading', {
      name: 'Adjudicator · очередь расхождений',
    })).toBeVisible();
    const primaryVotes = page.getByRole('heading', { name: 'Два первичных голоса' })
      .locator('..');
    await expect(primaryVotes.getByRole('listitem')).toHaveCount(2);
    await expect(primaryVotes.getByText('Reviewer A')).toBeVisible();
    await expect(primaryVotes.getByText('Reviewer B')).toBeVisible();
    await expect(primaryVotes).not.toContainText('fixture-reviewer');
    const annotationOverflow = await page.evaluate(() => (
      document.documentElement.scrollWidth - window.innerWidth
    ));
    expect(annotationOverflow).toBeLessThanOrEqual(1);
    await expectNoSeriousA11yViolations(page);
    await attachViewportEvidence(page, testInfo, 'mobile-adjudicator-workspace');
    expect(productionWrites).toEqual([]);
  });
});
