// Raw Playwright gate: actual local Golden pipeline UI, no mocks, mutations,
// runner artifacts, payload output, or filesystem fixtures.
import { chromium } from 'playwright';

const origin = process.env.PUSH_QUALITY_E2E_ORIGIN ?? 'http://localhost:8080';
const projectId = process.env.PUSH_QUALITY_E2E_PROJECT_ID
  ?? '92a32e7d-7dee-4da3-8607-db7f4279a28a';
const programId = process.env.PUSH_QUALITY_E2E_PROGRAM_ID
  ?? 'b707374b-d6fd-4b0d-a8ce-f5593e3824a5';
const username = process.env.PUSH_QUALITY_E2E_USERNAME ?? 'pcqg-e2e-admin';
const password = process.env.PUSH_QUALITY_E2E_PASSWORD;
const api = `/api/v1/projects/${projectId}/push-quality`;
const route = `/ai-agent-testing/push-quality/datasets?projectId=${projectId}`;
const msk = () => new Intl.DateTimeFormat('sv-SE', {
  timeZone: 'Europe/Moscow', dateStyle: 'short', timeStyle: 'medium',
}).format(new Date()) + ' MSK';
const requireCheck = (condition, code) => {
  if (!condition) throw new Error(code);
};
const safeFailureCode = error => /^[A-Z][A-Z0-9_]+$/.test(error?.message ?? '')
  ? error.message
  : 'GOLDEN_PIPELINE_UI_E2E_FAILED';

let browser;
let context;
let stage = 'BOOT';
let writeRequests = 0;
let pageErrors = 0;
let httpErrors = 0;
const startedAt = msk();

try {
  requireCheck(Boolean(password), 'PUSH_QUALITY_E2E_PASSWORD_REQUIRED');
  requireCheck(/^[0-9a-f-]{36}$/i.test(projectId), 'GOLDEN_PIPELINE_PROJECT_ID_INVALID');
  requireCheck(/^[0-9a-f-]{36}$/i.test(programId), 'GOLDEN_PIPELINE_PROGRAM_ID_INVALID');

  browser = await chromium.launch({ headless: true });
  context = await browser.newContext({
    baseURL: origin,
    viewport: { width: 1440, height: 900 },
    serviceWorkers: 'block',
  });
  const page = await context.newPage();
  const network = await context.newCDPSession(page);
  await network.send('Network.enable');
  await network.send('Network.setCacheDisabled', { cacheDisabled: true });
  page.setDefaultTimeout(30_000);
  page.setDefaultNavigationTimeout(60_000);
  page.on('pageerror', () => { pageErrors++; });
  page.on('request', request => {
    const url = new URL(request.url());
    if (url.origin === origin && url.pathname.startsWith(api)
      && !['GET', 'HEAD', 'OPTIONS'].includes(request.method())) {
      writeRequests++;
    }
  });
  page.on('response', response => {
    const url = new URL(response.url());
    if (url.origin === origin && url.pathname.startsWith('/api/')
      && response.status() >= 400 && url.pathname !== '/api/v1/auth/me') {
      httpErrors++;
    }
  });

  stage = 'LOGIN';
  await page.goto(`/login?returnTo=${encodeURIComponent(route)}`);
  await page.getByLabel('Логин').fill(username);
  await page.getByRole('textbox', { name: 'Пароль' }).fill(password);
  await page.getByRole('button', { name: 'Войти' }).click();
  await page.waitForURL(url => url.pathname === '/ai-agent-testing/push-quality/datasets');

  stage = 'CATALOG';
  await page.goto(route);
  const catalog = page.getByRole('table', { name: 'Датасеты проекта' });
  await catalog.waitFor();
  const registryResponse = await page.request.get(`${api}/golden-datasets`);
  requireCheck(registryResponse.status() === 200, 'GOLDEN_PIPELINE_REGISTRY_HTTP_STATUS');
  const registry = await registryResponse.json();
  requireCheck(Array.isArray(registry.datasets) && registry.datasets.length === 60,
    'GOLDEN_PIPELINE_REGISTRY_CARDINALITY');
  requireCheck(new Set(registry.datasets.map(dataset => dataset.evaluatorCode)).size === 60,
    'GOLDEN_PIPELINE_EVALUATOR_UNIQUENESS');

  stage = 'PIPELINE_PROGRESS';
  const runResponse = await page.request.get(
    `${api}/golden-pipeline-runs/current?programId=${programId}`,
  );
  requireCheck(runResponse.status() === 200, 'GOLDEN_PIPELINE_CURRENT_HTTP_STATUS');
  const run = await runResponse.json();
  requireCheck(run.projectId === projectId && run.programId === programId,
    'GOLDEN_PIPELINE_CURRENT_SCOPE');
  const progress = page.getByRole('region', { name: 'Прогресс подготовки Golden-наборов' });
  await progress.waitFor();
  await page.waitForFunction(expected => {
    const element = document.querySelector('[data-golden-pipeline-run-id]');
    return element?.getAttribute('data-golden-pipeline-run-id') === expected.id
      && element?.getAttribute('data-golden-pipeline-status') === expected.status
      && element?.getAttribute('data-golden-pipeline-stage') === expected.stage;
  }, { id: run.id, status: run.status, stage: run.stage });
  const meter = progress.locator('progress');
  requireCheck(Number(await meter.getAttribute('value')) === run.completedCount,
    'GOLDEN_PIPELINE_UI_COMPLETED_PARITY');
  requireCheck(Number(await meter.getAttribute('max')) === run.requiredCount,
    'GOLDEN_PIPELINE_UI_REQUIRED_PARITY');
  const progressText = await progress.textContent();
  requireCheck(progressText.includes('Последняя серверная активность:'),
    'GOLDEN_PIPELINE_UI_ACTIVITY_MISSING');

  stage = 'PIPELINE_HISTORY';
  const historyResponse = await page.request.get(
    `${api}/golden-pipeline-runs/history?programId=${programId}&limit=25`,
  );
  requireCheck(historyResponse.status() === 200, 'GOLDEN_PIPELINE_HISTORY_HTTP_STATUS');
  const history = await historyResponse.json();
  requireCheck(Array.isArray(history.runs) && history.runs.some(item => item.id === run.id),
    'GOLDEN_PIPELINE_HISTORY_CURRENT_MISSING');
  const previous = history.runs.filter(item => item.id !== run.id);
  if (previous.length > 0) {
    const summary = progress.locator('summary');
    await summary.click();
    await page.getByText(previous[0].id, { exact: true }).waitFor();
  }

  requireCheck(writeRequests === 0, 'GOLDEN_PIPELINE_UI_UNEXPECTED_MUTATION');
  requireCheck(pageErrors === 0, 'GOLDEN_PIPELINE_UI_PAGE_ERROR');
  requireCheck(httpErrors === 0, 'GOLDEN_PIPELINE_UI_HTTP_ERROR');
  console.log(JSON.stringify({
    status: 'PASS',
    mode: 'GOLDEN_PIPELINE_READ_ONLY_UI',
    startedAt,
    completedAt: msk(),
    projectId,
    programId,
    currentRun: {
      id: run.id,
      status: run.status,
      stage: run.stage,
      completedCount: run.completedCount,
      requiredCount: run.requiredCount,
      revision: run.revision,
    },
    goldenDatasetCount: registry.datasets.length,
    historyCount: history.runs.length,
    networkMocks: 0,
    mutations: writeRequests,
    pageErrors,
    httpErrors,
    dataFilesCreated: 0,
  }));
} catch (error) {
  console.log(JSON.stringify({
    status: 'FAIL',
    stage,
    failureCode: safeFailureCode(error),
    projectId,
    programId,
    mutations: writeRequests,
    pageErrors,
    httpErrors,
    completedAt: msk(),
  }));
  process.exitCode = 1;
} finally {
  await context?.close().catch(() => {});
  await browser?.close().catch(() => {});
}
