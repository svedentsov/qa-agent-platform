// Live DB-only acceptance. Existing values stay in PostgreSQL/browser memory.
// No fixtures, screenshots, traces, exports, data files or mocked requests.
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { chromium } from 'playwright';

const projectId = '92a32e7d-7dee-4da3-8607-db7f4279a28a';
const code = 'TOV_LETTER_YO';
const api = '/api/v1/projects/' + projectId + '/push-quality';
const route = '/ai-agent-testing/push-quality/datasets';
const msk = () => new Intl.DateTimeFormat('sv-SE', { timeZone: 'Europe/Moscow',
  dateStyle: 'short', timeStyle: 'medium' }).format(new Date()) + ' MSK';
const check = (value, reason) => { if (!value) throw new Error(reason); };
const suppliedDatasetId = process.argv.find(value => value.startsWith('--dataset-id='))?.split('=')[1];
const retryRunId = process.argv.find(value => value.startsWith('--retry-run-id='))?.split('=')[1];
const observeRunId = process.argv.find(value => value.startsWith('--observe-run-id='))?.split('=')[1];
const excludeDatasetIds = process.argv.filter(value => value.startsWith('--exclude-dataset-id='))
  .map(value => value.split('=')[1]);
for (const id of [suppliedDatasetId, retryRunId, observeRunId, ...excludeDatasetIds])
  check(!id || /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/.test(id), 'UUID_ARGUMENT_INVALID');
check(!(retryRunId && observeRunId) && (!(retryRunId || observeRunId) || suppliedDatasetId), 'RUN_MODE_ARGUMENT_INVALID');
check(excludeDatasetIds.length === 0 || !(retryRunId || observeRunId), 'EXCLUDE_REQUIRES_NEW_RUN');
let browser, stage = 'LOGIN', datasetId = suppliedDatasetId, runId, operationalRunId, pageErrors = 0;
let historicalRead = false;
const startedAt = msk();
try {
  browser = await chromium.launch({ headless: true });
  const context = await browser.newContext({ baseURL: 'http://localhost:8080',
    viewport: { width: 1440, height: 900 }, serviceWorkers: 'block' });
  const page = await context.newPage();
  const network = await context.newCDPSession(page);
  await network.send('Network.enable');
  await network.send('Network.setCacheDisabled', { cacheDisabled: true });
  page.setDefaultTimeout(30_000);
  page.setDefaultNavigationTimeout(60_000);
  page.on('pageerror', () => pageErrors++);
  const responseFor = (method, path) => page.waitForResponse(response =>
    response.request().method() === method && new URL(response.url()).pathname === path);
  const get = async path => {
    const response = await page.request.get(path);
    if (!response.ok()) console.log(JSON.stringify({ status: 'READ_FAILED', stage, httpStatus: response.status() }));
    check(response.ok(), 'READ_HTTP_STATUS');
    return response.json();
  };
  await page.goto('/login?returnTo=%2Fai-agent-testing%2Fpush-quality%2Fdatasets');
  await page.getByLabel('Логин').fill('pcqg-e2e-admin');
  await page.getByRole('textbox', { name: 'Пароль' }).fill(readFileSync(fileURLToPath(
    new URL('../../../../../.secrets/push-quality-e2e-admin-password', import.meta.url)), 'utf8').trim());
  await page.getByRole('button', { name: 'Войти', exact: true }).click();
  await page.waitForURL(/\/push-quality\/datasets/);

  stage = 'HISTORICAL_HISTORY_UI';
  // This old audit failed before row evaluation (initial evaluation is NULL),
  // so row-detail 404 is not evidence of lost source content. The production
  // migration preflight separately verifies its source and normalized hashes.
  const oldDatasetId = '200ce64c-b4e3-4731-829b-c7ab3df9a35f';
  const historical = await get(api + '/datasets/' + oldDatasetId + '/test-runs');
  check(historical.some(run => run.id === 'a068ca09-487b-40df-930a-6e412d64ce2c'
    && run.status === 'FAILED'), 'HISTORICAL_FAILURE_CHANGED');
  await page.goto(route + '/' + oldDatasetId + '?projectId=' + projectId + '&tab=calls');
  await page.getByRole('list', { name: 'История тестовых прогонов' }).waitFor();
  historicalRead = true;

  stage = 'SELECT_EXISTING_GOLDEN_VALUE';
  const registry = await get(api + '/golden-datasets');
  const golden = registry.datasets.find(item => item.evaluatorCode === code);
  check(golden, 'GOLDEN_EVALUATOR_MISSING');
  const values = await get(api + '/datasets/' + golden.id + '/items');
  // Select another existing DB value instead of repeating the completed model
  // call from an earlier acceptance run. Comparisons remain only in memory.
  const inputIdentity = input => JSON.stringify([input.title ?? '', input.body ?? '',
    input.insightTitle ?? '', input.insightDescription ?? '']);
  const excluded = new Set();
  for (const excludedId of excludeDatasetIds)
    for (const item of await get(api + '/datasets/' + excludedId + '/items'))
      excluded.add(inputIdentity(item.input));
  if (excludeDatasetIds.length) console.log(JSON.stringify({ status: 'PRIOR_INPUTS_EXCLUDED',
    datasets: excludeDatasetIds.length, distinctInputs: excluded.size, checkedAt: msk() }));
  let source = values.find(item => item.labelStatus !== 'UNLABELED'
    && item.input.title && item.input.body && item.oracle.evaluatorExpectations[code]
    && !excluded.has(inputIdentity(item.input)));
  check(source, 'LABELED_SOURCE_MISSING');
  const expected = source.oracle.evaluatorExpectations[code].decision;
  check(['PASS', 'WARN', 'REVIEW', 'BLOCK'].includes(expected), 'ORACLE_DECISION_INVALID');

  stage = 'CREATE_DATASET_UI';
  if (!datasetId) {
  await page.goto(route + '?projectId=' + projectId);
  await page.getByRole('button', { name: 'Новый датасет', exact: true }).click();
  const form = page.getByRole('heading', { name: 'Создать датасет', exact: true }).locator('xpath=ancestor::form');
  await form.getByRole('textbox', { name: 'Название датасета' }).fill('Приёмка хранения в БД · ' + msk());
  await form.getByRole('combobox', { name: 'Назначение датасета' }).selectOption('REGRESSION');
  const creation = responseFor('POST', api + '/datasets:idempotent');
  await form.getByRole('button', { name: 'Создать датасет', exact: true }).click();
  const created = await creation;
  check(created.ok(), 'DATASET_CREATE_HTTP_STATUS');
  datasetId = (await created.json()).id;
  check(datasetId, 'DATASET_ID_MISSING');
  console.log(JSON.stringify({ status: 'UI_DATASET_CREATED', datasetId, checkedAt: msk() }));
  }

  let run;
  if (retryRunId || observeRunId) {
    stage = retryRunId ? 'RETRY_EXISTING_RUN_UI' : 'OBSERVE_EXISTING_RUN_UI';
    const existingItems = await get(api + '/datasets/' + datasetId + '/items');
    check(existingItems.length === 1, 'EXISTING_DATASET_SELECTION_CHANGED');
    source = existingItems[0];
    const priorRuns = await get(api + '/datasets/' + datasetId + '/test-runs');
    const prior = priorRuns.find(value => value.id === (retryRunId || observeRunId));
    check(prior && prior.itemCount === 1, 'EXISTING_RUN_MISSING');
    if (observeRunId) run = prior;
    else {
      check(['FAILED', 'PARTIAL'].includes(prior.status), 'RETRY_REQUIRES_FAILED_RUN');
      check(!priorRuns.some(value => value.parentRunId === retryRunId
        && ['PREPARING', 'RUNNING'].includes(value.status)), 'ACTIVE_RETRY_ALREADY_EXISTS');
      await page.goto(route + '/' + datasetId + '?projectId=' + projectId + '&tab=calls');
      const history = page.getByRole('list', { name: 'История тестовых прогонов' });
      await history.waitFor();
      const selectedIndex = priorRuns.findIndex(value => value.id === retryRunId);
      check(selectedIndex >= 0 && selectedIndex < 8, 'RETRY_OUTSIDE_VISIBLE_HISTORY');
      await history.getByRole('button').nth(selectedIndex).click();
      const retrying = responseFor('POST', api + '/dataset-test-runs/' + retryRunId + '/retry');
      await page.getByRole('button', { name: 'Повторить', exact: true }).click();
      const response = await retrying;
      check(response.ok(), 'RETRY_HTTP_STATUS');
      run = await response.json();
      runId = run.id;
      check(run.parentRunId === retryRunId && run.datasetRevisionId === prior.datasetRevisionId
        && run.executionPlanDigest === prior.executionPlanDigest
        && JSON.stringify(run.evaluatorVersions) === JSON.stringify(prior.evaluatorVersions), 'RETRY_FROZEN_IDENTITY_CHANGED');
    }
  } else {
  stage = 'CREATE_ITEM_UI';
  check((await get(api + '/datasets/' + datasetId + '/items')).length === 0, 'RESUME_REQUIRES_EMPTY_DATASET');
  await page.goto(route + '/' + datasetId + '?projectId=' + projectId + '&tab=items');
  await page.getByRole('button', { name: 'Добавить пример', exact: true }).click();
  const itemForm = page.getByRole('heading', { name: 'Добавить пример', exact: true }).locator('xpath=ancestor::form');
  for (const [label, value] of Object.entries({ 'Заголовок push-сообщения': source.input.title,
    'Текст push-сообщения': source.input.body, 'Название инсайта': source.input.insightTitle ?? '',
    'Описание инсайта': source.input.insightDescription ?? '' })) {
    await itemForm.getByRole('textbox', { name: label }).fill(value);
  }
  await itemForm.getByRole('combobox', { name: 'Ожидаемый результат', exact: true }).selectOption(expected);
  await itemForm.getByRole('button', { name: 'Добавить проверку', exact: true }).click();
  await itemForm.getByRole('combobox', { name: 'Код проверки 1' }).fill(code);
  await itemForm.getByRole('combobox', { name: 'Решение проверки 1' }).selectOption(expected);
  const adding = responseFor('POST', api + '/datasets/' + datasetId + '/items:idempotent');
  await itemForm.getByRole('button', { name: 'Добавить пример', exact: true }).click();
  check((await adding).ok(), 'ITEM_CREATE_HTTP_STATUS');
  console.log(JSON.stringify({ status: 'UI_SAMPLE_CREATED', projectId, datasetId,
    sourceDatasetId: golden.id, sourceItemId: source.id, evaluatorCode: code, checkedAt: msk() }));

  stage = 'LAUNCH_SINGLE_EVALUATOR_UI';
  await page.goto(route + '/' + datasetId + '?projectId=' + projectId + '&tab=runs');
  await page.getByRole('combobox', { name: 'Что запустить', exact: true }).selectOption('SINGLE');
  await page.getByRole('combobox', { name: 'Конкретная проверка', exact: true }).selectOption(code);
  const launching = responseFor('POST', api + '/datasets/' + datasetId + '/test-runs:exact-single-evaluator');
  await page.getByRole('button', { name: 'Запустить', exact: true }).click();
  const launched = await launching;
  check(launched.ok(), 'RUN_CREATE_HTTP_STATUS');
  run = await launched.json();
  }
  runId = run.id;
  check(runId && run.itemCount === 1, 'RUN_SELECTION_INVALID');
  console.log(JSON.stringify({ status: observeRunId ? 'UI_EXISTING_RUN_OBSERVED' : 'UI_SINGLE_RUN_CREATED', datasetId, runId, itemCount: run.itemCount,
    evaluatorCode: code, checkedAt: msk() }));

  stage = 'PROGRESS_AND_RELOAD_UI';
  let latest, observed = [], lastProgress;
  const deadline = Date.now() + 360_000;
  do {
    await page.goto(route + '/' + datasetId + '?projectId=' + projectId + '&tab=calls');
    await page.getByRole('list', { name: 'История тестовых прогонов' }).waitFor();
    const runs = await get(api + '/datasets/' + datasetId + '/test-runs');
    latest = runs.find(value => value.id === runId);
    check(latest && latest.itemCount === 1, 'RUN_HISTORY_MISSING');
    const selectedIndex = runs.findIndex(value => value.id === runId);
    check(selectedIndex < 8, 'RUN_OUTSIDE_VISIBLE_HISTORY');
    await page.getByRole('list', { name: 'История тестовых прогонов' }).getByRole('button').nth(selectedIndex).click();
    operationalRunId = latest.operationalRunId;
    const progress = latest.status + ':' + latest.completedItemCount;
    check((await page.getByRole('list', { name: 'История тестовых прогонов' }).textContent()).includes('из 1'), 'VISIBLE_PROGRESS_MISSING');
    if (progress !== lastProgress) {
    observed.push({ status: latest.status, completed: latest.completedItemCount });
    console.log(JSON.stringify({ status: 'UI_RUN_PROGRESS', datasetId, runId, operationalRunId,
      runStatus: latest.status, completed: latest.completedItemCount, checkedAt: msk() }));
    lastProgress = progress;
    }
    if (['COMPLETED', 'FAILED', 'PARTIAL', 'CANCELLED'].includes(latest.status)) break;
    await new Promise(resolve => setTimeout(resolve, 5_000));
  } while (Date.now() < deadline);
  check(latest.status === 'COMPLETED' && latest.completedItemCount === 1, 'RUN_NOT_COMPLETED');
  stage = 'RESULT_SOURCE_UI';
  const nextExchange = () => page.waitForResponse(response => response.request().method() === 'GET'
    && new URL(response.url()).pathname.startsWith('/api/v1/push-evaluations/' + operationalRunId + '/rows/')
    && new URL(response.url()).pathname.endsWith('/exchange'));
  const exchangeRead = nextExchange();
  await page.getByRole('link', { name: 'Открыть запрос и ответ', exact: true }).click();
  await page.locator('[data-push-quality-row-next-page]').waitFor();
  await page.getByText(source.input.title, { exact: true }).first().waitFor();
  const verifyExchange = async response => {
    if (!response.ok()) {
      const body = await response.text();
      let failure = {};
      try { failure = JSON.parse(body); } catch { /* A proxy may return a non-JSON error. */ }
      const responseCode = [failure.code, failure.errorCode, failure.error?.code, failure.properties?.code]
        .find(value => typeof value === 'string' && /^[A-Z][A-Z0-9_]{0,100}$/.test(value));
      console.log(JSON.stringify({ status: 'EXCHANGE_READ_FAILED', stage,
        httpStatus: response.status(), responseCode: responseCode ?? 'UNAVAILABLE',
        bodyBytes: Buffer.byteLength(body), jsonProblem: Boolean(failure.status),
        oversizedHeaders: /Request Header Or Cookie Too Large|Request Header Fields Too Large/i.test(body),
        expiredAccess: /token.{0,30}expir|reauthentication|повторн.{0,30}авторизац/i.test(body),
        problemFields: ['type', 'title', 'status', 'detail', 'code', 'properties', 'message', 'error']
          .filter(key => Object.hasOwn(failure, key)) }));
    }
    check(response.ok(), 'EXCHANGE_HTTP_STATUS');
    const exchange = await response.json();
    const request = exchange.request?.body ?? exchange.llmRequestText;
    check(request != null && typeof exchange.llmResponseText === 'string'
      && exchange.llmResponseText.length > 0, 'EXACT_EXCHANGE_MISSING');
    const texts = { 'Запрос к языковой модели': typeof request === 'string' ? request : JSON.stringify(request),
      'Ответ языковой модели': exchange.llmResponseText };
    for (const [title, expectedText] of Object.entries(texts)) {
      const region = page.getByRole('region', { name: title, exact: true });
      await region.waitFor();
      const rawToggle = region.locator('xpath=ancestor::section[1]')
        .getByRole('button', { name: /Переключить на исходный текст$/ });
      if (await rawToggle.count()) await rawToggle.click();
      check(await region.textContent() === expectedText, 'EXCHANGE_UI_API_PARITY_FAILED');
    }
    return { requestBytes: Buffer.byteLength(texts['Запрос к языковой модели']),
      responseBytes: Buffer.byteLength(exchange.llmResponseText) };
  };
  stage = 'EXACT_REQUEST_RESPONSE_UI';
  const exchangeMetadata = await verifyExchange(await exchangeRead);
  const exchangeReload = nextExchange();
  await page.reload();
  await page.getByText(source.input.title, { exact: true }).first().waitFor();
  check(JSON.stringify(await verifyExchange(await exchangeReload)) === JSON.stringify(exchangeMetadata),
    'EXCHANGE_RELOAD_CHANGED');
  check(pageErrors === 0, 'BROWSER_ERROR');
  console.log(JSON.stringify({ status: 'PASS', mode: 'DATASET_RUN_DATABASE_UI', projectId,
    datasetId, runId, operationalRunId, historicalHistoryVisible: historicalRead,
    historicalRowDetail: 'UNAVAILABLE_NO_INITIAL_EVALUATION', observed, startedAt, completedAt: msk(),
    pageErrors, networkMocks: 0, dataFilesCreated: 0, sourceCount: 1, exchangeMetadata,
    note: 'Storage/UI acceptance only; not Golden quality readiness. Retained in PostgreSQL.' }));
} catch (error) {
  console.log(JSON.stringify({ status: 'FAIL', stage, projectId, datasetId, runId, operationalRunId,
    historicalRead, pageErrors, completedAt: msk(), failureCode: /^[A-Z][A-Z0-9_]+$/.test(error?.message ?? '')
      ? error.message : 'UI_OPERATION_FAILED', scriptLine: Number(error?.stack?.match(/verify-dataset-run-database-ui\.mjs:(\d+)/)?.[1] ?? 0) }));
  process.exitCode = 1;
} finally {
  if (browser) await browser.close().catch(() => {});
}
