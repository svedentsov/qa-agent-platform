// Read-only live acceptance. No screenshots, traces, payload logs or data files.
import { createHash } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { chromium } from 'playwright';

const projectId = '92a32e7d-7dee-4da3-8607-db7f4279a28a';
const runId = '8a71fb2e-71bf-4fc0-b54b-07c33fafe1bf';
const rowId = '99e9a0a3-9d80-8e7e-8b84-1a0a64425bad';
const msk = () => new Intl.DateTimeFormat('sv-SE', { timeZone: 'Europe/Moscow', dateStyle: 'short', timeStyle: 'medium' }).format(new Date()) + ' MSK';
const check = (condition, code) => { if (!condition) throw new Error(code); };
const digest = value => createHash('sha256').update(value).digest('hex');
let browser, stage = 'LOGIN', pageErrors = 0, mutations = 0;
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
  page.on('pageerror', () => pageErrors++);
  page.on('request', request => {
    if (request.method() !== 'GET' && /\/api\/v1\/(push-evaluations|projects)/.test(new URL(request.url()).pathname)) mutations++;
  });
  await page.goto('/login?returnTo=%2Fai-agent-testing%2Fpush-quality%2Fdatasets');
  await page.getByLabel('Логин').fill('pcqg-e2e-admin');
  await page.getByRole('textbox', { name: 'Пароль' }).fill(readFileSync(fileURLToPath(
    new URL('../../../../../.secrets/push-quality-e2e-admin-password', import.meta.url)), 'utf8').trim());
  await page.getByRole('button', { name: 'Войти', exact: true }).click();
  await page.waitForURL(/\/push-quality\/datasets/);

  const nextExchange = () => page.waitForResponse(response => response.request().method() === 'GET'
    && new URL(response.url()).pathname.startsWith('/api/v1/push-evaluations/' + runId + '/rows/' + rowId + '/')
    && new URL(response.url()).pathname.endsWith('/exchange'));
  const verify = async response => {
    check(response.ok(), 'EXCHANGE_HTTP_STATUS');
    const exchange = await response.json();
    const request = exchange.request?.body ?? exchange.llmRequestText;
    check(request != null && typeof exchange.llmResponseText === 'string' && exchange.llmResponseText.length > 0, 'SAVED_EXCHANGE_MISSING');
    const values = { 'Запрос к языковой модели': typeof request === 'string' ? request : JSON.stringify(request),
      'Ответ языковой модели': exchange.llmResponseText };
    const evidence = {};
    for (const [title, text] of Object.entries(values)) {
      const region = page.getByRole('region', { name: title, exact: true });
      await region.waitFor();
      const toggle = region.locator('xpath=ancestor::section[1]').getByRole('button', { name: /Переключить на исходный текст$/ });
      if (await toggle.count()) await toggle.click();
      check(await region.textContent() === text, 'SAVED_EXCHANGE_UI_PARITY');
      evidence[title] = { bytes: Buffer.byteLength(text), sha256: digest(text) };
    }
    return evidence;
  };
  stage = 'EXISTING_AUDIT_EXCHANGE';
  let reading = nextExchange();
  await page.goto('/ai-agent-testing/push-quality/' + runId + '/rows/' + rowId
    + '/next?projectId=' + projectId + '&evaluatorCode=TOV_LETTER_YO');
  await page.locator('[data-push-quality-row-next-page]').waitFor();
  const evidence = await verify(await reading);
  stage = 'RELOAD';
  reading = nextExchange();
  await page.reload();
  check(JSON.stringify(await verify(await reading)) === JSON.stringify(evidence), 'RELOAD_PARITY');
  check(pageErrors === 0 && mutations === 0, 'UNEXPECTED_BROWSER_ACTIVITY');
  console.log(JSON.stringify({ status: 'PASS', projectId, runId, rowId, startedAt, completedAt: msk(),
    evidence, pageErrors, mutations, llmCallsStarted: 0, dataFilesCreated: 0, networkMocks: 0,
    scope: 'Existing persisted exchange matches UI and reload; no claim about historical upstream transformations.' }));
} catch (error) {
  console.log(JSON.stringify({ status: 'FAIL', projectId, runId, rowId, stage, pageErrors, mutations,
    completedAt: msk(), code: /^[A-Z][A-Z0-9_]+$/.test(error?.message ?? '') ? error.message : 'UI_OPERATION_FAILED',
    scriptLine: Number(error?.stack?.match(/verify-audit-plaintext-ui\.mjs:(\d+)/)?.[1] ?? 0) }));
  process.exitCode = 1;
} finally { if (browser) await browser.close().catch(() => {}); }
