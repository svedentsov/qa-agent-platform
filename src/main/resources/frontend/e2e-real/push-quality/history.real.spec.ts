import { expect, test } from '@playwright/test';
import type { TestInfo } from '@playwright/test';
import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { createInMemoryCsvFileFromBase64 } from './support/apiCsv';
import { loadPushQualityRuntime, requirePushQualityProject } from './support/runtime';

type HistoryResponse = {
  projectId: string;
  page: number;
  size: number;
  totalItems: number;
  totalPages: number;
  items: Array<{
    runId: string;
    sourceSha256: string;
    sourceState: string;
    status: string;
    verdict: string | null;
    totalRows: number;
    processedRows: number;
    inputTokens: number;
    outputTokens: number;
    totalTokens: number;
    durationMillis: number;
    resultUrl: string;
  }>;
};

type RowsResponse = {
  totalItems: number;
  items: Array<{
    rowId: string;
    rowNumber: number;
  }>;
};

type UploadedRun = {
  runId: string;
  projectId: string;
  sourceSha256: string;
  sourceState: string;
  status: string;
  totalRows: number;
};

const enabled = process.env.PUSH_QUALITY_E2E_ENABLED === 'true';
const expectedBaseUrl = 'http://127.0.0.1:8080';
const repositoryRoot = resolve(process.cwd(), '..', '..', '..', '..');
const passwordPath = resolve(
  repositoryRoot,
  '.secrets',
  'push-quality-e2e-user-a-password',
);
let projectId = '';
const disposableFixtureName = 'UI-E2E-SINGLE-PUSH.csv';
const disposableFixture = createInMemoryCsvFileFromBase64(disposableFixtureName, 'dXNlcl9pZCx0aXRsZSxkZXNjcmlwdGlvbgpzaW5nbGUtMDAxLNCh0LrQuNC00LrQsCA3MCUg0YPQttC1INCy0LDRiNCwLNCj0YHQv9C10LnRgtC1INC60YPQv9C40YLRjCDQu9GD0YfRiNC40Lkg0YLQvtCy0LDRgCDQs9C+0LTQsCDQv9GA0Y/QvNC+INGB0LXQudGH0LDRgQo=');
const expectedHistoryColumns = [
  'Файл',
  'Тип проверки',
  'ID запуска',
  'Создано',
  'Статус',
  'Итог',
  'Строки',
  'Токены',
  'Время',
  'Оценка',
  'Обновлено',
];
const expectedHistorySettingsColumns = [
  'Файл',
  'Тип',
  ...expectedHistoryColumns.slice(1),
];
const expectedSourceColumns = [
  'Строка',
  'Получатель',
  'Заголовок',
  'Описание',
  'Статус обработки',
  'Системный вердикт',
  'Итоговый вердикт',
  'Оценка',
  'Критичность',
  'Детали',
];

const formatAuditDuration = (durationMillis: number): string => {
  if (durationMillis <= 0) return '—';
  if (durationMillis < 1000) return `${durationMillis} мс`;
  if (durationMillis < 60_000) {
    return `${(durationMillis / 1000).toFixed(1)} сек`;
  }
  const totalSeconds = Math.round(durationMillis / 1000);
  const hours = Math.floor(totalSeconds / 3600);
  const minutes = Math.floor((totalSeconds % 3600) / 60);
  const seconds = totalSeconds % 60;
  if (hours > 0) return `${hours} ч ${minutes} мин`;
  return `${minutes} мин ${seconds} сек`;
};

test.describe.configure({ mode: 'serial' });

test.skip(
  !enabled,
  'Set PUSH_QUALITY_E2E_ENABLED=true after provisioning the 8080 contour.',
);

test('audits the latest push history UI against the real backend', async ({
  page,
  baseURL,
}, testInfo) => {
  await page.setViewportSize({ width: 1920, height: 1080 });
  expect(baseURL).toBe(expectedBaseUrl);
  const password = readFileSync(passwordPath, 'utf8').trim();
  expect(password.length).toBeGreaterThanOrEqual(40);

  const diagnostics: string[] = [];
  let authenticated = false;
  let expectedConnectionLoss = false;
  page.on('console', message => {
    if (message.type() === 'error' || message.type() === 'warning') {
      if (message.text().startsWith('Failed to load resource:')) return;
      diagnostics.push(`[console:${message.type()}] ${message.text()}`);
    }
  });
  page.on('pageerror', error => diagnostics.push(`[pageerror] ${error.message}`));
  page.on('requestfailed', request => {
    if (request.failure()?.errorText === 'net::ERR_ABORTED') return;
    if (expectedConnectionLoss) return;
    diagnostics.push(
      `[requestfailed] ${request.method()} ${request.url()} `
      + `${request.failure()?.errorText ?? ''}`,
    );
  });
  page.on('response', response => {
    if (response.status() < 400) return;
    const url = new URL(response.url());
    const expectedAnonymousProbe = !authenticated
      && response.status() === 401
      && url.pathname === '/api/v1/auth/me';
    if (!expectedAnonymousProbe) {
      diagnostics.push(
        `[http:${response.status()}] ${response.request().method()} ${url.pathname}`,
      );
    }
  });

  try {
    const historyResponsePromise = page.waitForResponse(response => (
      response.status() === 200
      && response.request().method() === 'GET'
      && /\/api\/v1\/projects\/[0-9a-f-]+\/push-evaluations$/i.test(
        new URL(response.url()).pathname,
      )
    ));
    await page.goto('/login?returnTo=%2Fai-agent-testing%2Fpush-quality');
    await page.getByLabel('Логин').fill('pcqg-e2e-user-a');
    await page.getByRole('textbox', { name: 'Пароль' }).fill(password);
    await page.getByRole('button', { name: 'Войти' }).click();
    await expect(page).toHaveURL(
      `${expectedBaseUrl}/ai-agent-testing/push-quality`,
      { timeout: 30_000 },
    );
    authenticated = true;
    const runtime = await loadPushQualityRuntime(page);
    projectId = requirePushQualityProject(
      runtime,
      'PCQG E2E Project A',
    ).id;
    expect(projectId).toMatch(/^[0-9a-f-]{36}$/i);

    await expect(page.getByRole('heading', {
      name: 'Ранее проверенные файлы',
    })).toBeVisible();
    const historyResponse = await historyResponsePromise;
    const history = await historyResponse.json() as HistoryResponse;
    expect(history.projectId).toBe(projectId);
    expect(history.totalItems).toBeGreaterThan(0);
    expect(history.items.length).toBeGreaterThan(0);
    const completed = history.items.find(item => (
      item.status === 'COMPLETED'
      && item.sourceState === 'AVAILABLE'
      && item.totalTokens > 0
    ));
    expect(completed).toBeTruthy();
    expect(completed!.totalTokens).toBeGreaterThan(0);
    expect(completed!.totalTokens).toBe(
      completed!.inputTokens + completed!.outputTokens,
    );
    expect(completed!.durationMillis).toBeGreaterThan(0);

    const historyTable = page.getByRole('table', {
      name: 'История проверок push-контента',
    });
    const historyHeaders = await historyTable
      .getByRole('columnheader')
      .allTextContents();
    expect(historyHeaders.map(value => value.trim()).filter(Boolean))
      .toEqual(expectedHistoryColumns);
    await expect(historyTable.getByRole('columnheader', { name: 'Проверка' }))
      .toHaveCount(0);
    await expect(historyTable.getByRole('columnheader', {
      name: 'Тип',
      exact: true,
    })).toHaveCount(0);
    await expect(page.getByRole('button', { name: /^Открыть результат/ }))
      .toHaveCount(0);

    const row = page.locator(
      `[data-table-row="true"][data-row-id="${completed!.runId}"]`,
    );
    await expect(row).toBeVisible();
    const selectAllCheckbox = historyTable.getByRole('row').first()
      .getByRole('checkbox');
    const rowCheckboxes = historyTable.locator(
      '[data-table-row="true"] input[type="checkbox"]',
    );
    const completedRowCheckbox = row.getByRole('checkbox');
    await expect(selectAllCheckbox).toBeVisible();
    await expect(rowCheckboxes).toHaveCount(history.items.length);

    await completedRowCheckbox.check();
    await expect(completedRowCheckbox).toBeChecked();
    await expect(page.getByText(
      `1 из ${history.totalItems} строк выбрано`,
    )).toBeVisible();
    if (history.items.length > 1) {
      await expect(selectAllCheckbox).toHaveJSProperty('indeterminate', true);
    } else {
      await expect(selectAllCheckbox).toBeChecked();
    }

    await selectAllCheckbox.check();
    expect(await rowCheckboxes.evaluateAll(inputs => inputs.every(input => (
      (input as HTMLInputElement).checked
    )))).toBe(true);
    await selectAllCheckbox.uncheck();
    expect(await rowCheckboxes.evaluateAll(inputs => inputs.every(input => (
      !(input as HTMLInputElement).checked
    )))).toBe(true);
    expect(new URL(page.url()).pathname).toBe(
      '/ai-agent-testing/push-quality',
    );
    await expect(row).toContainText(
      `${completed!.sourceSha256.slice(0, 12)}…`,
    );
    await expect(row).toContainText(
      `${completed!.processedRows} / ${completed!.totalRows}`,
    );
    const tokenColumnIndex = historyHeaders.findIndex(
      value => value.trim() === 'Токены',
    );
    expect(tokenColumnIndex).toBeGreaterThanOrEqual(0);
    const tokenCell = row.getByRole('cell').nth(tokenColumnIndex);
    const tokenText = (await tokenCell.innerText()).replace(/\s/g, '');
    expect(tokenText).toBe(String(completed!.totalTokens));
    await tokenCell.getByText(
      completed!.totalTokens.toLocaleString('ru-RU'),
      { exact: true },
    ).hover();
    const tokenTooltip = page.getByRole('tooltip');
    await expect(tokenTooltip).toBeVisible();
    await expect(tokenTooltip.getByText(
      completed!.inputTokens.toLocaleString('ru-RU'),
      { exact: true },
    )).toBeVisible();
    await expect(tokenTooltip.getByText(
      completed!.outputTokens.toLocaleString('ru-RU'),
      { exact: true },
    )).toBeVisible();
    await expect(tokenTooltip.getByText(
      completed!.totalTokens.toLocaleString('ru-RU'),
      { exact: true },
    )).toBeVisible();
    const durationColumnIndex = historyHeaders.findIndex(
      value => value.trim() === 'Время',
    );
    expect(durationColumnIndex).toBeGreaterThanOrEqual(0);
    await expect(row.getByRole('cell').nth(durationColumnIndex))
      .toHaveText(formatAuditDuration(completed!.durationMillis));

    const viewport = await page.evaluate(() => ({
      width: window.innerWidth,
      height: window.innerHeight,
      pageClientWidth: document.documentElement.clientWidth,
      pageScrollWidth: document.documentElement.scrollWidth,
    }));
    expect(viewport).toMatchObject({ width: 1920, height: 1080 });
    expect(viewport.pageScrollWidth).toBeLessThanOrEqual(
      viewport.pageClientWidth,
    );
    const tableScrollArea = page.locator(
      '[data-storybook-scroll-area="true"]',
    );
    const wideTableOverflow = await tableScrollArea.evaluate((root) => {
      const tableViewport = root.firstElementChild as HTMLElement | null;
      return {
        clientWidth: tableViewport?.clientWidth ?? 0,
        scrollWidth: tableViewport?.scrollWidth ?? 0,
      };
    });
    expect(wideTableOverflow.scrollWidth)
      .toBeLessThanOrEqual(wideTableOverflow.clientWidth);
    const historyLayout = await page
      .locator('[data-history-view="true"]')
      .evaluate((body) => {
        const tableFrame = body.querySelector('.data-table-frame');
        if (!(tableFrame instanceof HTMLElement)) {
          throw new Error('History table frame is missing');
        }
        const style = getComputedStyle(tableFrame);
        const bodyRect = body.getBoundingClientRect();
        const tableRect = tableFrame.getBoundingClientRect();
        return {
          marginLeft: style.marginLeft,
          marginRight: style.marginRight,
          leftGap: tableRect.left - bodyRect.left,
          rightGap: bodyRect.right - tableRect.right,
        };
      });
    expect(historyLayout.marginLeft).toBe('8px');
    expect(historyLayout.marginRight).toBe('8px');
    expect(Math.abs(historyLayout.leftGap - 8)).toBeLessThanOrEqual(1);
    expect(Math.abs(historyLayout.rightGap - 8)).toBeLessThanOrEqual(1);
    await expect(page.getByRole('navigation', {
      name: 'Навигация по страницам таблицы',
    })).toBeInViewport();
    await testInfo.attach('push-history-1920x1080', {
      contentType: 'image/png',
      body: await page.screenshot(),
    });

    const pageSizeButton = page.getByRole('button', {
      name: `Изменить количество отображаемых строк: 0-${
        Math.min(50, history.totalItems)
      } из ${history.totalItems} строк показано`,
    });
    await pageSizeButton.click();
    const resizedHistoryResponsePromise = page.waitForResponse(response => (
      response.status() === 200
      && response.request().method() === 'GET'
      && new URL(response.url()).pathname
        === `/api/v1/projects/${projectId}/push-evaluations`
      && new URL(response.url()).searchParams.get('page') === '0'
      && new URL(response.url()).searchParams.get('size') === '100'
    ));
    await expect(page.getByRole('menuitem', { name: '20 строк' })).toHaveCount(0);
    await page.getByRole('menuitem', { name: '100 строк' }).click();
    const resizedHistory = await (
      await resizedHistoryResponsePromise
    ).json() as HistoryResponse;
    expect(resizedHistory.page).toBe(0);
    expect(resizedHistory.size).toBe(100);
    expect(resizedHistory.items.length).toBeLessThanOrEqual(100);

    const columnSettingsButton = page.getByRole('button', {
      name: /Настройка колонок:/,
    });
    await expect(columnSettingsButton).toBeVisible();
    await expect(columnSettingsButton).toHaveAccessibleName(
      'Настройка колонок: 11 из 12',
    );
    await columnSettingsButton.click();
    const columnSettingsHeading = page.getByRole('heading', {
      name: 'Настройка колонок',
    });
    await expect(columnSettingsHeading).toBeVisible();
    const columnSettingsPopover = columnSettingsHeading.locator('xpath=../..');
    for (const column of expectedHistorySettingsColumns) {
      await expect(columnSettingsPopover.getByText(column, { exact: true }))
        .toBeVisible();
    }
    const typeSetting = columnSettingsPopover.getByText('Тип', { exact: true });
    await typeSetting.locator('..').getByTitle('Показать').click();
    await expect(columnSettingsButton).toHaveAccessibleName(
      'Настройка колонок: 12 из 12',
    );
    await expect(historyTable.getByRole('columnheader', {
      name: 'Тип',
      exact: true,
    })).toBeVisible();
    const historyHeadersWithType = await historyTable
      .getByRole('columnheader')
      .allTextContents();
    const fileTypeColumnIndex = historyHeadersWithType.findIndex(
      value => value.trim() === 'Тип',
    );
    expect(fileTypeColumnIndex).toBeGreaterThanOrEqual(0);
    await expect(row.getByRole('cell').nth(fileTypeColumnIndex))
      .toHaveText('CSV');
    await typeSetting.locator('..').getByTitle('Скрыть').click();
    await expect(columnSettingsButton).toHaveAccessibleName(
      'Настройка колонок: 11 из 12',
    );
    await expect(historyTable.getByRole('columnheader', {
      name: 'Тип',
      exact: true,
    })).toHaveCount(0);
    await page.keyboard.press('Escape');

    const sourceDownloadPromise = page.waitForEvent('download');
    await row.getByRole('button', {
      name: `Скачать исходный CSV запуска ${completed!.runId}`,
    }).click();
    const sourceDownload = await sourceDownloadPromise;
    expect(sourceDownload.suggestedFilename()).toMatch(/\.csv$/i);
    expect(await sourceDownload.path()).toBeTruthy();

    await expect(tableScrollArea)
      .toHaveAttribute('data-scrollbar-orientation', 'both');
    const columnGeometry = await tableScrollArea.evaluate((root) => {
      const viewport = root.firstElementChild;
      const header = viewport?.firstElementChild;
      const dataRow = root.querySelector('[data-table-row="true"]');
      const geometry = (element: Element | null | undefined) => (
        element
          ? Array.from(element.children).map((child) => {
              const rect = child.getBoundingClientRect();
              return { left: rect.left, width: rect.width };
            })
          : []
      );
      return {
        header: geometry(header),
        row: geometry(dataRow),
      };
    });
    expect(columnGeometry.row).toHaveLength(columnGeometry.header.length);
    columnGeometry.header.forEach((headerColumn, index) => {
      const rowColumn = columnGeometry.row[index];
      if (!rowColumn) {
        throw new Error(`Missing body column geometry at index ${index}`);
      }
      expect(Math.abs(
        headerColumn.left - rowColumn.left,
      )).toBeLessThanOrEqual(1);
      expect(Math.abs(
        headerColumn.width - rowColumn.width,
      )).toBeLessThanOrEqual(1);
    });

    const initialViewport = page.viewportSize();
    const projectSidebarToggle = page.locator(
      '[data-sidebar-layout-toggle="true"]',
    );
    await expect(projectSidebarToggle)
      .toHaveAttribute('aria-expanded', 'true');
    await projectSidebarToggle.click();
    await expect(projectSidebarToggle)
      .toHaveAttribute('aria-expanded', 'false');
    await page.setViewportSize({ width: 640, height: 720 });
    await expect(tableScrollArea).toBeVisible();
    const narrowOverflow = await tableScrollArea.evaluate((root) => {
      const viewport = root.firstElementChild as HTMLElement | null;
      return {
        viewportClientWidth: viewport?.clientWidth ?? 0,
        viewportScrollWidth: viewport?.scrollWidth ?? 0,
        pageClientWidth: document.documentElement.clientWidth,
        pageScrollWidth: document.documentElement.scrollWidth,
      };
    });
    expect(narrowOverflow.viewportScrollWidth)
      .toBeGreaterThan(narrowOverflow.viewportClientWidth);
    expect(narrowOverflow.pageScrollWidth)
      .toBeLessThanOrEqual(narrowOverflow.pageClientWidth);
    if (initialViewport) {
      await page.setViewportSize(initialViewport);
    }

    await row.getByRole('button', {
      name: `Действия запуска ${completed!.runId}`,
    }).click();
    const auditAction = page.getByRole('menuitem', {
      name: 'Аудит',
      exact: true,
    });
    await expect(auditAction).toBeVisible();
    await expect(page.getByRole('menuitem', { name: 'Повторный аудит' }))
      .toBeVisible();
    await expect(page.getByRole('menuitem', { name: 'Удалить' })).toBeVisible();
    await expect(page.getByRole('menuitem', { name: 'Редактировать' }))
      .toHaveCount(0);
    await auditAction.click();

    await expect(page).toHaveURL(
      `${expectedBaseUrl}${completed!.resultUrl}`,
    );
    await expect(page.getByText(completed!.runId, { exact: true }).first())
      .toBeVisible({ timeout: 30_000 });

    const runNavigation = page.getByRole('navigation', {
      name: 'Разделы выбранного файла',
    });
    await expect(runNavigation).toBeVisible();
    await expect(page.getByRole('navigation', {
      name: 'Разделы аудита push-контента',
    })).toHaveCount(0);
    await expect(runNavigation.getByRole('tab')).toHaveCount(4);
    for (const tabName of ['Итоги', 'Строки файла', 'Замечания', 'Сравнение']) {
      await expect(runNavigation.getByRole('tab', { name: tabName }))
        .toBeVisible();
    }
    await expect(page.getByText('Квантили оценки качества', { exact: true }))
      .toHaveCount(0);
    const runDetailPadding = await page.locator('[data-run-detail="true"]')
      .evaluate((element) => {
        const style = getComputedStyle(element);
        return {
          left: style.paddingLeft,
          right: style.paddingRight,
        };
      });
    expect(runDetailPadding).toEqual({ left: '8px', right: '8px' });

    const rowsResponsePromise = page.waitForResponse(response => (
      response.status() === 200
      && response.request().method() === 'GET'
      && new URL(response.url()).pathname
        === `/api/v1/push-evaluations/${completed!.runId}/rows`
    ));
    await runNavigation.getByRole('tab', { name: 'Строки файла' }).click();
    const rowsResponse = await rowsResponsePromise;
    const rows = await rowsResponse.json() as RowsResponse;
    expect(rows.totalItems).toBeGreaterThan(0);
    expect(rows.items.length).toBeGreaterThan(0);
    await expect(page.getByRole('heading', {
      name: 'Строки файла и статусы обработки',
    })).toBeVisible();
    const sourceRowsTable = page.getByRole('table', {
      name: 'Строки загруженного файла',
    });
    await expect(sourceRowsTable).toBeVisible();
    const sourceHeaders = await sourceRowsTable
      .getByRole('columnheader')
      .allTextContents();
    expect(sourceHeaders.map(value => value.trim()).filter(Boolean))
      .toEqual(expectedSourceColumns);
    await expect(page.getByRole('button', {
      name: 'Настройка колонок: 10 из 12',
    })).toBeVisible();
    const firstSourceRow = sourceRowsTable.getByRole('row').nth(1);
    await expect(firstSourceRow).toBeVisible();
    await expect(firstSourceRow).not.toContainText('Загрузка…', {
      timeout: 30_000,
    });
    const sourceCellTexts = await firstSourceRow
      .getByRole('cell')
      .allTextContents();
    for (const index of [0, 1, 2, 3, 4]) {
      expect(sourceCellTexts[index]?.trim().length).toBeGreaterThan(0);
      expect(sourceCellTexts[index]).not.toContain('Недоступно');
    }
    const sourceTextStyle = await firstSourceRow
      .getByRole('cell')
      .nth(2)
      .locator('[title]')
      .first()
      .evaluate((element) => {
        const style = getComputedStyle(element);
        return {
          overflow: style.overflow,
          textOverflow: style.textOverflow,
          whiteSpace: style.whiteSpace,
        };
      });
    expect(sourceTextStyle).toEqual({
      overflow: 'hidden',
      textOverflow: 'ellipsis',
      whiteSpace: 'nowrap',
    });

    await runNavigation.getByRole('tab', { name: 'Замечания' }).click();
    await expect(page.getByRole('heading', { name: 'Замечания по строкам' }))
      .toBeVisible({ timeout: 30_000 });
    await expect(page.getByRole('table', {
      name: 'Результаты проверки push-сообщений',
    })).toBeVisible();
    const findingsPageSizeButton = page.getByRole('button', {
      name: /Изменить количество отображаемых строк:/,
    });
    await findingsPageSizeButton.scrollIntoViewIfNeeded();
    await findingsPageSizeButton.click();
    await expect(page.getByRole('menuitem', { name: '20 строк' })).toHaveCount(0);
    const findingsPageSize100 = page.getByRole('menuitem', {
      name: '100 строк',
    });
    await expect(findingsPageSize100).toBeVisible();
    const resizedFindingsResponsePromise = page.waitForResponse(response => (
      response.status() === 200
      && response.request().method() === 'GET'
      && new URL(response.url()).pathname
        === `/api/v1/push-evaluations/${completed!.runId}/rows`
      && new URL(response.url()).searchParams.get('page') === '0'
      && new URL(response.url()).searchParams.get('size') === '100'
    ));
    await findingsPageSize100.click();
    const resizedFindings = await (
      await resizedFindingsResponsePromise
    ).json() as RowsResponse;
    expect(resizedFindings.items.length).toBeLessThanOrEqual(100);
    await runNavigation.getByRole('tab', { name: 'Строки файла' }).click();
    await expect(sourceRowsTable).toBeVisible();

    const firstSourceRowText = (await firstSourceRow.innerText())
      .replace(/\s/g, '');
    const rowsRoutePattern = `**/api/v1/push-evaluations/${
      completed!.runId
    }/rows**`;
    let refusedRowsRequests = 0;
    await page.route(rowsRoutePattern, async (route) => {
      refusedRowsRequests += 1;
      await route.abort('connectionrefused');
    });
    expectedConnectionLoss = true;
    await runNavigation.getByRole('tab', { name: 'Итоги' }).click();
    await runNavigation.getByRole('tab', { name: 'Строки файла' }).click();
    await expect(page.getByText(/Связь с сервером прервана/).first())
      .toBeVisible({ timeout: 30_000 });
    expect(refusedRowsRequests).toBeGreaterThan(0);
    await expect.poll(async () => (
      await sourceRowsTable.getByRole('row').nth(1).innerText()
    ).replace(/\s/g, '')).toBe(firstSourceRowText);
    await page.unroute(rowsRoutePattern);
    expectedConnectionLoss = false;

    await runNavigation.getByRole('tab', { name: 'Замечания' }).click();
    await expect(page.getByRole('heading', { name: 'Замечания по строкам' }))
      .toBeVisible({ timeout: 30_000 });
    await expect(page.getByRole('table', {
      name: 'Результаты проверки push-сообщений',
    })).toBeVisible();
    await expect(runNavigation.getByRole('tab', { name: 'Сравнение' }))
      .toHaveCount(0);
    await expect(page.getByRole('heading', { name: 'Сравнение запусков' }))
      .toHaveCount(0);

    await runNavigation.getByRole('tab', { name: 'Итоги' }).click();
    await expect(page.getByRole('heading', { name: 'Качество push-контента' }))
      .toBeVisible({ timeout: 60_000 });
    await page.setViewportSize({ width: 1920, height: 600 });
    const runScrollRoot = page.locator('[data-push-quality-page]');
    await expect(runScrollRoot).toBeVisible();
    const lowHeightMetrics = await runScrollRoot.evaluate((element) => {
      const node = element as HTMLElement;
      node.scrollTop = 0;
      return {
        clientHeight: node.clientHeight,
        scrollHeight: node.scrollHeight,
        overflowY: getComputedStyle(node).overflowY,
      };
    });
    expect(lowHeightMetrics.scrollHeight).toBeGreaterThan(
      lowHeightMetrics.clientHeight,
    );
    expect(['auto', 'scroll']).toContain(lowHeightMetrics.overflowY);
    await runScrollRoot.hover({ position: { x: 12, y: 120 } });
    await page.mouse.wheel(0, 700);
    await expect.poll(() => runScrollRoot.evaluate(element => (
      (element as HTMLElement).scrollTop
    ))).toBeGreaterThan(0);
    await page.setViewportSize({ width: 1920, height: 1080 });
    await testInfo.attach('push-selected-file-1920x1080', {
      contentType: 'image/png',
      body: await page.screenshot(),
    });

    await page.reload();
    await expect(page).toHaveURL(
      `${expectedBaseUrl}${completed!.resultUrl}`,
    );
    await expect(page.getByText(completed!.runId, { exact: true }).first())
      .toBeVisible({ timeout: 30_000 });
    await expect(page.getByRole('heading', { name: 'Качество push-контента' }))
      .toBeVisible({ timeout: 60_000 });
    await expect(page.getByRole('navigation', {
      name: 'Разделы выбранного файла',
    })).toBeVisible();
    expect(diagnostics).toEqual([]);
    await attachEvidence(testInfo, history, completed!.runId, diagnostics);
  } catch (error) {
    if (!page.isClosed()) {
      await page.screenshot({
        path: testInfo.outputPath('push-history-failure.png'),
        fullPage: true,
      }).catch(() => undefined);
    }
    await attachEvidence(testInfo, null, null, diagnostics);
    throw error;
  }
});

test('renders every push validation section at 1920x1080 with low-height scroll', async ({
  page,
  baseURL,
}, testInfo) => {
  await page.setViewportSize({ width: 1920, height: 1080 });
  expect(baseURL).toBe(expectedBaseUrl);
  const password = readFileSync(passwordPath, 'utf8').trim();
  expect(password.length).toBeGreaterThanOrEqual(40);

  const diagnostics: string[] = [];
  let authenticated = false;
  page.on('console', message => {
    if (message.type() !== 'error' && message.type() !== 'warning') return;
    if (message.text().startsWith('Failed to load resource:')) return;
    diagnostics.push(`[console:${message.type()}] ${message.text()}`);
  });
  page.on('pageerror', error => diagnostics.push(`[pageerror] ${error.message}`));
  page.on('requestfailed', request => {
    if (request.failure()?.errorText === 'net::ERR_ABORTED') return;
    diagnostics.push(
      `[requestfailed] ${request.method()} ${request.url()} `
      + `${request.failure()?.errorText ?? ''}`,
    );
  });
  page.on('response', response => {
    if (response.status() < 400) return;
    const url = new URL(response.url());
    const expectedAnonymousProbe = !authenticated
      && response.status() === 401
      && url.pathname === '/api/v1/auth/me';
    if (!expectedAnonymousProbe) {
      diagnostics.push(
        `[http:${response.status()}] ${response.request().method()} ${url.pathname}`,
      );
    }
  });

  try {
    await page.goto('/login?returnTo=%2Fai-agent-testing%2Fpush-quality');
    await page.getByLabel('Логин').fill('pcqg-e2e-user-a');
    await page.getByRole('textbox', { name: 'Пароль' }).fill(password);
    await page.getByRole('button', { name: 'Войти' }).click();
    await expect(page).toHaveURL(
      `${expectedBaseUrl}/ai-agent-testing/push-quality`,
      { timeout: 30_000 },
    );
    authenticated = true;
    const runtime = await loadPushQualityRuntime(page);
    projectId = requirePushQualityProject(
      runtime,
      'PCQG E2E Project A',
    ).id;
    expect(projectId).toMatch(/^[0-9a-f-]{36}$/i);

    const sections = [
      {
        tab: 'Аудиты',
        title: 'Аудит push-контента',
        path: '/ai-agent-testing/push-quality',
        root: '[data-push-quality-page]',
        evidence: 'audits',
      },
      {
        tab: 'Источники истины',
        title: 'Источники истины для качества push-сообщений',
        path: '/ai-agent-testing/push-quality/references',
        root: '[data-push-reference-snapshots]',
        evidence: 'references',
      },
      {
        tab: 'Персонализация',
        title: 'Персонализация push и онлайн-оценка',
        path: '/ai-agent-testing/push-quality/personalization',
        root: '[data-push-personalization-lab]',
        evidence: 'personalization',
      },
      {
        tab: 'Операционные метрики',
        title: 'Операционные метрики качества push-сообщений',
        path: '/ai-agent-testing/push-quality/operations',
        root: '[data-push-operational-dashboard]',
        evidence: 'operations',
      },
    ] as const;

    const sectionNavigation = page.getByRole('navigation', {
      name: 'Разделы аудита push-контента',
    });
    for (const [index, section] of sections.entries()) {
      if (index > 0) {
        await sectionNavigation.getByRole('tab', {
          name: section.tab,
        }).click();
      }
      await expect.poll(() => new URL(page.url()).pathname)
        .toBe(section.path);
      if (index > 0) {
        expect(new URL(page.url()).searchParams.get('projectId'))
          .toBe(projectId);
      }
      await expect(page.getByRole('heading', {
        name: section.title,
        level: 1,
      })).toBeVisible({ timeout: 30_000 });
      const sectionRoot = page.locator(section.root);
      await expect(sectionRoot).toBeVisible();
      if (section.evidence === 'audits') {
        await expect(page.getByRole('table', {
          name: 'История проверок push-контента',
        })).toBeVisible({ timeout: 30_000 });
      } else if (section.evidence === 'references') {
        await expect(page.getByRole('heading', {
          name: 'Опубликованные снимки',
          level: 2,
        })).toBeVisible({ timeout: 30_000 });
      } else if (section.evidence === 'personalization') {
        await expect(page.getByRole('heading', {
          name: '1. Безопасный снимок контекста пользователя',
          level: 2,
        })).toBeVisible({ timeout: 30_000 });
      } else {
        await expect(sectionRoot.getByText('Покрытие', { exact: false }).first())
          .toBeVisible({ timeout: 30_000 });
      }

      const wideMetrics = await sectionRoot.evaluate((element) => ({
        width: window.innerWidth,
        height: window.innerHeight,
        pageClientWidth: document.documentElement.clientWidth,
        pageScrollWidth: document.documentElement.scrollWidth,
        overflowY: getComputedStyle(element).overflowY,
      }));
      expect(wideMetrics).toMatchObject({ width: 1920, height: 1080 });
      expect(wideMetrics.pageScrollWidth).toBeLessThanOrEqual(
        wideMetrics.pageClientWidth,
      );
      expect(['auto', 'scroll']).toContain(wideMetrics.overflowY);

      const visibleTables = page.getByRole('table');
      const tableCount = await visibleTables.count();
      for (let tableIndex = 0; tableIndex < tableCount; tableIndex += 1) {
        if (!(await visibleTables.nth(tableIndex).isVisible())) continue;
        await expect(visibleTables.nth(tableIndex).locator(
          'xpath=ancestor::*[@data-storybook-scroll-area="true"]',
        )).toHaveCount(1);
      }

      await testInfo.attach(`push-section-${section.evidence}-1920x1080`, {
        contentType: 'image/png',
        body: await page.screenshot(),
      });

      await page.setViewportSize({ width: 1920, height: 500 });
      const lowMetrics = await sectionRoot.evaluate((element) => {
        const node = element as HTMLElement;
        node.scrollTop = 0;
        const candidates = [
          node,
          ...Array.from(element.querySelectorAll(
            '[data-storybook-scroll-area="true"] > [role="table"]',
          )),
        ];
        candidates.forEach((candidate) => {
          if (candidate instanceof HTMLElement) candidate.scrollTop = 0;
        });
        const scrollTarget = candidates.find((candidate) => (
          candidate instanceof HTMLElement
          && candidate.scrollHeight > candidate.clientHeight + 1
        ));
        const targetRect = scrollTarget?.getBoundingClientRect();
        return {
          clientHeight: node.clientHeight,
          scrollHeight: node.scrollHeight,
          overflowY: getComputedStyle(node).overflowY,
          scrollTarget: targetRect ? {
            x: targetRect.left + Math.min(24, targetRect.width / 2),
            y: targetRect.top + Math.min(24, targetRect.height / 2),
          } : null,
        };
      });
      if (lowMetrics.scrollTarget) {
        if (lowMetrics.scrollHeight > lowMetrics.clientHeight) {
          expect(['auto', 'scroll']).toContain(lowMetrics.overflowY);
        }
        await page.mouse.move(
          lowMetrics.scrollTarget.x,
          lowMetrics.scrollTarget.y,
        );
        await page.mouse.wheel(0, 700);
        await expect.poll(() => sectionRoot.evaluate((element) => {
          const offsets = [(element as HTMLElement).scrollTop];
          element.querySelectorAll(
            '[data-storybook-scroll-area="true"]',
          ).forEach((scrollArea) => {
            const viewport = scrollArea.firstElementChild;
            if (viewport instanceof HTMLElement) {
              offsets.push(viewport.scrollTop);
            }
          });
          return Math.max(...offsets);
        })).toBeGreaterThan(0);
      }
      await sectionRoot.evaluate((element) => {
        (element as HTMLElement).scrollTop = 0;
        element.querySelectorAll(
          '[data-storybook-scroll-area="true"]',
        ).forEach((scrollArea) => {
          const viewport = scrollArea.firstElementChild;
          if (viewport instanceof HTMLElement) viewport.scrollTop = 0;
        });
      });
      await page.setViewportSize({ width: 1920, height: 1080 });
    }

    expect(diagnostics).toEqual([]);
  } catch (error) {
    await page.screenshot({
      path: testInfo.outputPath('push-sections-failure.png'),
      fullPage: true,
    });
    await testInfo.attach('push-sections-diagnostics', {
      contentType: 'application/json',
      body: Buffer.from(JSON.stringify({ diagnostics }, null, 2)),
    });
    throw error;
  }
});

test('deletes a disposable uploaded CSV through the history row menu', async ({
  page,
  baseURL,
}, testInfo) => {
  await page.setViewportSize({ width: 1920, height: 1080 });
  expect(baseURL).toBe(expectedBaseUrl);
  const password = readFileSync(passwordPath, 'utf8').trim();
  expect(password.length).toBeGreaterThanOrEqual(40);

  let uploadedRunId = '';
  try {
    await page.goto('/login?returnTo=%2Fai-agent-testing%2Fpush-quality');
    await page.getByLabel('Логин').fill('pcqg-e2e-user-a');
    await page.getByRole('textbox', { name: 'Пароль' }).fill(password);
    await page.getByRole('button', { name: 'Войти' }).click();
    await expect(page).toHaveURL(
      `${expectedBaseUrl}/ai-agent-testing/push-quality`,
      { timeout: 30_000 },
    );
    const runtime = await loadPushQualityRuntime(page);
    projectId = requirePushQualityProject(
      runtime,
      'PCQG E2E Project A',
    ).id;
    expect(projectId).toMatch(/^[0-9a-f-]{36}$/i);

    const uploadResponsePromise = page.waitForResponse(response => (
      response.status() === 201
      && response.request().method() === 'POST'
      && new URL(response.url()).pathname
        === `/api/v1/projects/${projectId}/push-evaluations`
    ));
    await page.locator('input[type="file"]').setInputFiles(disposableFixture);
    const uploaded = await (await uploadResponsePromise).json() as UploadedRun;
    uploadedRunId = uploaded.runId;
    expect(uploaded).toMatchObject({
      projectId,
      sourceState: 'AVAILABLE',
      status: 'UPLOADED',
      totalRows: 1,
    });
    expect(uploadedRunId).toMatch(/^[0-9a-f-]{36}$/i);

    const historyResponsePromise = page.waitForResponse(response => (
      response.status() === 200
      && response.request().method() === 'GET'
      && new URL(response.url()).pathname
        === `/api/v1/projects/${projectId}/push-evaluations`
    ));
    await page.goto(
      `/ai-agent-testing/push-quality?projectId=${projectId}`,
    );
    await historyResponsePromise;
    const uploadedRow = page.locator(
      `[data-table-row="true"][data-row-id="${uploadedRunId}"]`,
    );
    await expect(uploadedRow).toBeVisible();

    const actionsButton = uploadedRow.getByRole('button', {
      name: `Действия запуска ${uploadedRunId}`,
    });
    await actionsButton.scrollIntoViewIfNeeded();
    await expect(actionsButton).toBeInViewport();
    await actionsButton.click();
    await expect(page.getByRole('menuitem', { name: 'Удалить' }))
      .toBeVisible();
    await page.getByRole('menuitem', { name: 'Удалить' }).click();
    const confirmation = page.getByRole('alertdialog', {
      name: 'Удалить загруженный файл?',
    });
    await expect(confirmation).toBeVisible();
    await expect(confirmation).toContainText(
      'Запись аудита, исходный CSV и результаты обработки станут недоступны.',
    );
    const deleteResponsePromise = page.waitForResponse(response => (
      response.status() === 204
      && response.request().method() === 'DELETE'
      && new URL(response.url()).pathname
        === `/api/v1/push-evaluations/${uploadedRunId}`
    ));
    await confirmation.getByRole('button', { name: 'Удалить' }).click();
    await deleteResponsePromise;
    await expect(uploadedRow).toHaveCount(0);

    await testInfo.attach('push-delete-evidence', {
      contentType: 'application/json',
      body: Buffer.from(JSON.stringify({
        projectId,
        uploadedRunId,
        uploadStatus: 201,
        deleteStatus: 204,
        removedFromHistory: true,
      }, null, 2)),
    });
  } catch (error) {
    await page.screenshot({
      path: testInfo.outputPath('push-delete-failure.png'),
      fullPage: true,
    });
    throw error;
  }
});

async function attachEvidence(
  testInfo: TestInfo,
  history: HistoryResponse | null,
  openedRunId: string | null,
  diagnostics: string[],
) {
  await testInfo.attach('push-history-evidence', {
    contentType: 'application/json',
    body: Buffer.from(JSON.stringify({
      expectedBaseUrl,
      projectId,
      history: history && {
        page: history.page,
        size: history.size,
        totalItems: history.totalItems,
        totalPages: history.totalPages,
      },
      openedRunId,
      diagnostics,
    }, null, 2)),
  });
}
