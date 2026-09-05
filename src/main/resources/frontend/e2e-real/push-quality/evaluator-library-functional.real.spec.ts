import { expect, test, type Page, type Response } from '@playwright/test';
import AxeBuilder from '@axe-core/playwright';
import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import {
  createInMemoryCsvFileFromBase64,
  sha256,
  uploadPushCsvViaV1Api,
} from './support/apiCsv';
import {
  loadPushQualityRuntime,
  requirePushQualityProject,
} from './support/runtime';

const enabled = process.env.PUSH_QUALITY_E2E_ENABLED === 'true';
const expectedBaseUrl = 'http://127.0.0.1:8080';
const repositoryRoot = resolve(process.cwd(), '..', '..', '..', '..');
let promptProjectId = '';
let evaluatorLifecycleProjectId = '';
const passwordPath = resolve(
  repositoryRoot,
  '.secrets',
  'push-quality-e2e-user-a-password',
);
const adminPasswordPath = resolve(
  repositoryRoot,
  '.secrets',
  'push-quality-e2e-admin-password',
);
const fixtureName = 'UI-E2E-CONFIGURABLE-EVALUATORS.csv';
const fixture = createInMemoryCsvFileFromBase64(fixtureName, 'dXNlcl9pZCx0aXRsZSxkZXNjcmlwdGlvbgpldmFsdWF0b3ItcG9zaXRpdmUtMDAxLNCX0LDQutCw0Lcg0LPQvtGC0L7Qsiwi0JLQsNGIINC30LDQutCw0Lcg0LPQvtGC0L7Qsi4g0KHQv9Cw0YHQuNCx0L4sINGH0YLQviDQstGLINGBINC90LDQvNC4ISIKZXZhbHVhdG9yLW5lZ2F0aXZlLTAwMSzQktGLINC+0L/Rj9GC0Ywg0LLRgdGRINC40YHQv9C+0YDRgtC40LvQuCDigJQg0LjRgdC/0YDQsNCy0LvRj9C50YLQtdGB0Yws0JTQsNC20LUg0YLQsNC60YPRjiDQv9GA0L7RgdGC0YPRjiDQt9Cw0LTQsNGH0YMg0LLRiyDRgdC90L7QstCwINGB0LTQtdC70LDQu9C4INC90LXQv9GA0LDQstC40LvRjNC90L4K');
const expectedSourceSha256 = sha256(fixture.buffer);

type EvaluatorSummary = {
  evaluatorCode: string;
  familyCode: string;
  label: string;
  lifecycleState: string;
  mechanisms: string[];
  versionRef: { evaluatorVersionId: string | null };
};

type EvaluatorCatalog = {
  contractVersion: string;
  items: EvaluatorSummary[];
};

type EvaluatorGlobalEvaluatorCatalog = {
  evaluators: Array<{
    evaluatorCode: string;
    productionVersionId: string | null;
  }>;
};

const escapeRegExp = (value: string): string => (
  value.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')
);

const login = async (
  page: Page,
  username: string,
  secretPath: string,
): Promise<string> => {
  const password = readFileSync(secretPath, 'utf8').trim();
  await page.goto('/login');
  await page.getByLabel('Логин').fill(username);
  const passwordInput = page.getByRole('textbox', { name: 'Пароль' });
  await passwordInput.fill(password);
  await page.getByRole('button', { name: 'Войти' }).click();
  await page.waitForFunction(() => (
    window.location.pathname !== '/login'
    || Boolean(document.querySelector('[role="alert"]'))
  ));
  if (new URL(page.url()).pathname === '/login') {
    await passwordInput.fill('');
    throw new Error(
      `Authentication failed for ${username}; re-run the local E2E provisioner.`,
    );
  }
  return password;
};

const apiJson = async <T>(page: Page, path: string): Promise<T> => {
  const response = await page.evaluate(async (requestPath) => {
    const result = await fetch(requestPath, {
      credentials: 'same-origin',
      headers: { Accept: 'application/json' },
    });
    return { status: result.status, body: await result.text() };
  }, path);
  if (response.status < 200 || response.status >= 300) {
    throw new Error(`GET ${path} failed: ${response.status} ${response.body}`);
  }
  return JSON.parse(response.body) as T;
};

const semanticEvaluator = async (
  page: Page,
  scopedProjectId: string,
): Promise<EvaluatorSummary> => {
  const catalog = await apiJson<EvaluatorCatalog>(
    page,
    `/api/v1/projects/${scopedProjectId}/push-evaluators?lifecycle=ACTIVE&limit=100&offset=0`,
  );
  expect(catalog.contractVersion).toBe('push-evaluator-catalog-api-v1');
  const selected = catalog.items.find(item => (
    item.lifecycleState === 'ACTIVE'
    && item.versionRef.evaluatorVersionId !== null
    && item.mechanisms.some(mechanism => (
      mechanism === 'SEMANTIC' || mechanism === 'HYBRID'
    ))
  ));
  if (!selected) {
    throw new Error('The v1 catalog has no active configurable LLM evaluator.');
  }
  return selected;
};

const openEvaluatorEditor = async (
  page: Page,
  evaluator: EvaluatorSummary,
): Promise<void> => {
  await page.getByRole('searchbox', { name: 'Поиск проверок' })
    .fill(evaluator.evaluatorCode);
  const item = page.getByRole('button').filter({
    has: page.getByText(evaluator.evaluatorCode, { exact: true }),
  });
  await expect(item).toHaveCount(1);
  await item.focus();
  await page.keyboard.press('Enter');
  await expect(page).toHaveURL(new RegExp(
    `(?:\\?|&)peek=${escapeRegExp(evaluator.evaluatorCode)}(?:&|$)`,
  ));
  await expect(page.getByRole('region', {
    name: 'Редактор глобальной проверки',
  })).toBeVisible();
};

const globalEvaluatorVersionResponse = (
  response: Response,
  evaluatorCode: string,
): boolean => {
  const path = `/api/v1/push-evaluators/`
    + `${encodeURIComponent(evaluatorCode)}/versions`;
  return response.request().method() === 'POST'
    && new URL(response.url()).pathname === path;
};

async function waitForPushAuditCompletion(
  page: Page,
  scopedProjectId: string,
  runId: string,
  username: string,
  password: string,
): Promise<void> {
  const runUrl = `/ai-agent-testing/push-quality/${runId}?projectId=${scopedProjectId}`;
  const deadline = Date.now() + 8 * 60_000;
  let resumedSessions = 0;

  while (Date.now() < deadline) {
    if (new URL(page.url()).pathname === '/login') {
      resumedSessions += 1;
      if (resumedSessions > 1) {
        throw new Error('Push audit outlived more than one authenticated browser session.');
      }
      await page.getByLabel('Логин').fill(username);
      const passwordInput = page.getByRole('textbox', { name: 'Пароль' });
      await passwordInput.fill(password);
      await page.getByRole('button', { name: 'Войти' }).click();
      await page.waitForFunction(() => (
        window.location.pathname !== '/login'
        || Boolean(document.querySelector('[role="alert"]'))
      ));
      if (new URL(page.url()).pathname === '/login') {
        await passwordInput.fill('');
        throw new Error(`Session resume failed for ${username}.`);
      }
      await page.goto(runUrl);
      continue;
    }
    if (await page.getByRole('heading', { name: 'Аудит завершён' }).isVisible()) {
      return;
    }
    await page.waitForTimeout(1_000);
  }

  throw new Error(`Push audit ${runId} did not complete before the E2E deadline.`);
}

test.describe.configure({ mode: 'serial' });
test.skip(
  !enabled,
  'Set PUSH_QUALITY_E2E_ENABLED=true after provisioning the 8080 contour.',
);

test('the global evaluator catalog persists one immutable global version chain', async ({
  page,
  baseURL,
}) => {
  expect(baseURL).toBe(expectedBaseUrl);
  await login(page, 'pcqg-e2e-admin', adminPasswordPath);
  const runtime = await loadPushQualityRuntime(page, [
    'PCQG E2E Project A',
    'PCQG E2E Project B',
    'PCQG E2E Evaluator Lifecycle',
  ]);
  promptProjectId = requirePushQualityProject(
    runtime,
    'PCQG E2E Project B',
  ).id;
  expect(promptProjectId).toMatch(/^[0-9a-f-]{36}$/i);
  const evaluator = await semanticEvaluator(page, promptProjectId);

  await page.goto(
    `/ai-agent-testing/push-quality/evaluators?projectId=${promptProjectId}`,
  );
  await openEvaluatorEditor(page, evaluator);
  const editor = page.getByRole('region', {
    name: 'Редактор глобальной проверки',
  });
  await expect(editor).toContainText(evaluator.evaluatorCode);
  await expect(editor).not.toContainText(/chain.of.thought|provider payload/i);

  const objective = page.getByRole('textbox', { name: 'Цель проверки' });
  await expect(objective).toBeVisible();
  const profileMutations: string[] = [];
  page.on('request', request => {
    const path = new URL(request.url()).pathname;
    if (
      ['POST', 'PUT', 'PATCH'].includes(request.method())
      && /\/push-evaluation-profile-drafts(?:\/|$)/.test(path)
    ) {
      profileMutations.push(`${request.method()} ${path}`);
    }
  });

  const originalObjective = (await objective.inputValue()).replace(
    /(?:\n\nE2E global catalog round-trip \d+\.)+$/u,
    '',
  );
  const marker = `\n\nE2E global catalog round-trip ${Date.now()}.`;
  const expectedObjective = `${originalObjective}${marker}`;
  await objective.fill(expectedObjective);

  const saveResponse = page.waitForResponse(response => (
    globalEvaluatorVersionResponse(response, evaluator.evaluatorCode)
  ));
  await page.getByRole('button', {
    name: 'Создать новую версию',
  }).click();
  const saved = await saveResponse;
  expect(saved.status()).toBe(201);
  expect(saved.request().postDataJSON()).toMatchObject({
    content: { objective: expectedObjective },
    runtimeConfiguration: {
      configurationVersion: 'push-configurable-evaluator-runtime-v2',
    },
  });
  expect(saved.request().postDataJSON()).not.toHaveProperty('projectId');
  await expect(editor).toContainText('Создана неизменяемая версия');
  expect(profileMutations).toEqual([]);

  await page.reload();
  await expect(page.getByRole('region', {
    name: 'Редактор глобальной проверки',
  })).toBeVisible();
  const reloadedObjective = page.getByRole('textbox', {
    name: 'Цель проверки',
  });
  await expect(reloadedObjective).toHaveValue(expectedObjective);

  await reloadedObjective.fill(originalObjective);
  const restoreResponse = page.waitForResponse(response => (
    globalEvaluatorVersionResponse(response, evaluator.evaluatorCode)
  ));
  await page.getByRole('button', {
    name: 'Создать новую версию',
  }).click();
  expect((await restoreResponse).status()).toBe(201);
  await expect(page.getByRole('region', { name: 'Редактор глобальной проверки' }))
    .toContainText('Создана неизменяемая версия');
  expect(profileMutations).toEqual([]);
});

test('the global evaluator catalog supports keyboard selection, narrow layout and a11y', async ({
  page,
}) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await login(page, 'pcqg-e2e-admin', adminPasswordPath);
  const runtime = await loadPushQualityRuntime(page, [
    'PCQG E2E Project A',
    'PCQG E2E Project B',
    'PCQG E2E Evaluator Lifecycle',
  ]);
  promptProjectId = requirePushQualityProject(runtime, 'PCQG E2E Project B').id;
  expect(promptProjectId).toMatch(/^[0-9a-f-]{36}$/i);
  const evaluator = await semanticEvaluator(page, promptProjectId);
  await page.goto(
    `/ai-agent-testing/push-quality/evaluators?projectId=${promptProjectId}`,
  );

  await openEvaluatorEditor(page, evaluator);
  await expect(page.getByRole('region', {
    name: 'Редактор глобальной проверки',
  })).toBeVisible();

  const accessibility = await new AxeBuilder({ page })
    .withTags(['wcag2a', 'wcag2aa'])
    .analyze();
  expect(accessibility.violations.filter(violation => (
    violation.impact === 'critical' || violation.impact === 'serious'
  ))).toEqual([]);
  expect(await page.evaluate(() => (
    document.documentElement.scrollWidth > document.documentElement.clientWidth + 1
  ))).toBe(false);

});

test('a generic profile publishes, becomes default, runs and exposes exact v1 history', async ({
  page,
  baseURL,
}) => {
  expect(baseURL).toBe(expectedBaseUrl);
  expect(evaluatorLifecycleProjectId).toMatch(/^[0-9a-f-]{36}$/i);
  const scopedProjectId = evaluatorLifecycleProjectId;
  const evaluatorCode = 'TOV_FRIENDLY_TONE';

  // Start with the one global production version. The project catalog is a
  // read-only contextual projection and must expose that exact same ID.
  await login(page, 'pcqg-e2e-admin', adminPasswordPath);
  const runtime = await loadPushQualityRuntime(page, [
    'PCQG E2E Project A',
    'PCQG E2E Project B',
    'PCQG E2E Evaluator Lifecycle',
  ]);
  evaluatorLifecycleProjectId = requirePushQualityProject(
    runtime,
    'PCQG E2E Evaluator Lifecycle',
  ).id;
  expect(evaluatorLifecycleProjectId).toMatch(/^[0-9a-f-]{36}$/i);
  const globalCatalog = await apiJson<EvaluatorGlobalEvaluatorCatalog>(
    page,
    '/api/v1/push-evaluators',
  );
  const productionEvaluator = globalCatalog.evaluators.find(evaluator => (
    evaluator.evaluatorCode === evaluatorCode
  ));
  if (!productionEvaluator?.productionVersionId) {
    throw new Error(`${evaluatorCode} has no production global version`);
  }
  const projectCatalog = await apiJson<EvaluatorCatalog>(
    page,
    `/api/v1/projects/${scopedProjectId}/push-evaluators`
      + '?lifecycle=ACTIVE&limit=100&offset=0',
  );
  const globalProjection = projectCatalog.items.find(item => (
    item.evaluatorCode === evaluatorCode
  ));
  expect(globalProjection?.versionRef.evaluatorVersionId)
    .toBe(productionEvaluator.productionVersionId);

  await page.context().clearCookies();
  const password = await login(page, 'pcqg-e2e-user-a', passwordPath);
  const catalog = await apiJson<EvaluatorCatalog>(
    page,
    `/api/v1/projects/${scopedProjectId}/push-evaluators`
      + '?lifecycle=ACTIVE&limit=100&offset=0',
  );
  const evaluator = catalog.items.find(item => (
    item.evaluatorCode === evaluatorCode
  ));
  if (!evaluator) throw new Error(`${evaluatorCode} is not active`);
  const evaluatorVersionId = evaluator.versionRef.evaluatorVersionId;
  expect(evaluatorVersionId).toBe(productionEvaluator.productionVersionId);
  const profileName = `E2E generic evaluator ${Date.now()}`;

  await page.goto(
    `/ai-agent-testing/push-quality/profiles/new?projectId=${scopedProjectId}`,
  );
  await page.getByRole('button', {
    name: 'Создать рекомендуемый черновик',
  }).click();
  await expect(page).toHaveURL(/\/push-quality\/profiles\/drafts\/[0-9a-f-]+/i);
  const draftId = new URL(page.url()).pathname.match(/\/profiles\/drafts\/([^/]+)/)?.[1];
  expect(draftId).toMatch(/^[0-9a-f-]{36}$/i);
  await page.getByRole('textbox', { name: 'Название профиля' }).fill(profileName);

  const targetCheckbox = page.getByRole('checkbox', {
    name: `Включить проверку «${evaluator.label}»`,
  });
  await expect(targetCheckbox).toBeVisible();
  const evaluatorCheckboxes = page.getByRole('checkbox', {
    name: /^Включить проверку/,
  });
  for (let index = 0; index < await evaluatorCheckboxes.count(); index += 1) {
    const checkbox = evaluatorCheckboxes.nth(index);
    if (await checkbox.isChecked() && !(await checkbox.getAttribute('aria-label'))
      ?.includes(evaluator.label)) {
      await checkbox.uncheck();
    }
  }
  if (!await targetCheckbox.isChecked()) await targetCheckbox.check();
  await expect(page.getByLabel(`Версия проверки «${evaluator.label}»`))
    .toHaveValue(evaluatorVersionId!);

  const publishPath = `/api/v1/projects/${scopedProjectId}`
    + `/push-evaluation-profile-drafts/${draftId}/publish`;
  const publishResponse = page.waitForResponse(response => (
    response.request().method() === 'POST'
    && new URL(response.url()).pathname === publishPath
  ));
  await page.getByRole('button', {
    name: 'Проверить и опубликовать',
    exact: true,
  }).click();
  const publishedResponse = await publishResponse;
  expect(publishedResponse.ok()).toBe(true);
  const publishedProfile = await publishedResponse.json() as {
    profileId: string;
    name: string;
    version: number;
  };
  expect(publishedProfile).toMatchObject({
    name: profileName,
    version: 1,
  });
  expect(publishedProfile.profileId).toMatch(/^[0-9a-f-]{36}$/i);
  await expect(page).toHaveURL(
    /\/push-quality\/profiles\/[0-9a-f-]+\/versions\/1\?projectId=/i,
  );
  const publishedUrl = new URL(page.url());
  const familyId = publishedUrl.pathname.match(/\/profiles\/([^/]+)\/versions\/1/)?.[1];
  expect(familyId).toMatch(/^[0-9a-f-]{36}$/i);
  await expect(page.getByText('Опубликован', { exact: true }).first()).toBeVisible();
  const bindings = page.getByRole('table', { name: 'Проверки и версии' });
  await expect(bindings).toContainText(evaluator.evaluatorCode);
  await expect(bindings).toContainText(evaluatorVersionId!);
  await expect(bindings).toContainText(evaluator.familyCode);
  await expect(page.getByRole('table', { name: `Версии профиля ${profileName}` }))
    .toContainText('Версия 1');

  const defaultPath = `/api/v1/projects/${scopedProjectId}`
    + `/push-evaluation-profile-families/${familyId}/versions/1/make-default`;
  const defaultResponse = page.waitForResponse(response => (
    response.request().method() === 'POST'
    && new URL(response.url()).pathname === defaultPath
  ));
  await page.getByRole('button', { name: 'Использовать по умолчанию' }).click();
  expect((await defaultResponse).ok()).toBe(true);
  await expect(page.getByText('По умолчанию', { exact: true }).first()).toBeVisible();

  const uploaded = await uploadPushCsvViaV1Api(page, scopedProjectId, fixture);
  expect(uploaded).toMatchObject({
    projectId: scopedProjectId,
    status: 'UPLOADED',
    sourceSha256: expectedSourceSha256,
    evaluationStarted: false,
    processedRows: 0,
    totalRows: 2,
  });
  await page.goto(
    `/ai-agent-testing/push-quality/${uploaded.runId}?projectId=${scopedProjectId}`,
  );
  const profileSelector = page.getByRole('combobox', { name: /Профиль оценки/ });
  await expect(profileSelector).toHaveValue(publishedProfile.profileId);
  await expect(profileSelector.locator('option:checked')).toHaveText(
    'Configurable: push-evaluation-profile-v1 · v1 · По умолчанию',
  );
  const startResponse = page.waitForResponse(response => (
    response.request().method() === 'POST'
    && new URL(response.url()).pathname
      === `/api/v1/push-evaluations/${uploaded.runId}/start`
  ));
  await page.getByRole('button', { name: 'Запустить аудит' }).click();
  expect((await startResponse).ok()).toBe(true);
  await waitForPushAuditCompletion(
    page,
    scopedProjectId,
    uploaded.runId,
    'pcqg-e2e-user-a',
    password,
  );
  await expect(page.getByText('2 из 2 строк', { exact: true })).toBeVisible();

  // Exact LLM traces are intentionally ADMIN_ONLY. The project owner runs
  // the audit, while the recovered local administrator performs the
  // privileged evidence review below.
  await page.context().clearCookies();
  await login(page, 'pcqg-e2e-admin', adminPasswordPath);
  await page.goto(
    `/ai-agent-testing/push-quality/${uploaded.runId}?projectId=${scopedProjectId}`,
  );

  await page.getByRole('tab', { name: 'Строки файла' }).click();
  await page.getByRole('link', {
    name: /Открыть оценку строки #1:/,
  }).click();
  await expect(page.getByRole('heading', {
    name: 'Результаты закреплённого набора проверок',
  })).toBeVisible();
  const evaluatorResult = page.locator('[data-evaluator-result]').filter({
    hasText: evaluator.evaluatorCode,
  });
  await expect(evaluatorResult).toHaveAttribute(
    'data-evaluator-result-status',
    'COMPLETED',
  );

  const exchangeButton = page.getByRole('button', {
    name: new RegExp(
      `^Показать промпт и ответ: ${escapeRegExp(evaluator.evaluatorCode)} .*`,
    ),
  }).first();
  await expect(exchangeButton).toBeVisible();
  await exchangeButton.click();
  const requestHeading = page.getByRole('heading', {
    name: 'Отправленный промпт (полный запрос)',
  });
  const responseHeading = page.getByRole('heading', {
    name: 'Принятый ответ LLM',
  });
  await expect(requestHeading).toBeVisible();
  await expect(responseHeading).toBeVisible();
  const requestPayload = requestHeading.locator('..').locator('..');
  const responsePayload = responseHeading.locator('..').locator('..');
  await expect(requestPayload.locator('[data-trace-state="AVAILABLE"]')).toBeVisible();
  await expect(responsePayload.locator('[data-trace-state="AVAILABLE"]')).toBeVisible();
  const promptAnchor = imported.promptTemplate
    .split(/\r?\n/u)
    .map(line => line.trim())
    .find(line => line.length >= 32);
  expect(promptAnchor).toBeTruthy();
  await expect(requestPayload).toContainText(promptAnchor!);
  await expect(requestPayload).toContainText('Заказ готов');
  await expect(responsePayload.locator('pre')).not.toHaveText('');
  await expect(responsePayload.locator('pre')).toContainText('COMPLIANT');

  await page.goto(
    `/ai-agent-testing/push-quality/${uploaded.runId}?projectId=${scopedProjectId}`,
  );
  await page.getByRole('tab', { name: 'Строки файла' }).click();
  await page.getByRole('link', {
    name: /Открыть оценку строки #2:/,
  }).click();
  await expect(evaluatorResult).toHaveAttribute(
    'data-evaluator-result-status',
    'COMPLETED',
  );
  await expect(exchangeButton).toBeVisible();
  await exchangeButton.click();
  await expect(requestPayload.locator('[data-trace-state="AVAILABLE"]')).toBeVisible();
  await expect(responsePayload.locator('[data-trace-state="AVAILABLE"]')).toBeVisible();
  await expect(requestPayload).toContainText('Вы опять всё испортили');
  await expect(responsePayload.locator('pre')).not.toHaveText('');
  await expect(responsePayload.locator('pre')).toContainText('VIOLATION');

  await page.goto(
    `/ai-agent-testing/push-quality/evaluators/${encodeURIComponent(
      evaluator.evaluatorCode,
    )}?projectId=${scopedProjectId}#push-evaluator-detail-section-runs`,
  );
  const executionHistory = page.getByRole('table', {
    name: 'История вызовов проверки',
  });
  const runRow = executionHistory.locator(
    `[data-table-row="true"][data-row-id="${uploaded.runId}"]`,
  );
  await expect(runRow).toContainText(profileName);
  await expect(runRow).toContainText(evaluator.familyCode);
  await runRow.getByRole('button', { name: 'Посмотреть' }).click();
  const executionDetail = page.getByLabel('Детали выбранного запуска');
  await expect(executionDetail).toContainText(`Запуск ${uploaded.runId}`);
  await expect(executionDetail.getByText('Запрос в LLM', { exact: true }).first())
    .toBeVisible();
  await expect(executionDetail.getByText('Ответ LLM', { exact: true }).first())
    .toBeVisible();
  await expect(executionDetail).toContainText('Заказ готов');
  await expect(executionDetail.getByText('Отправлено на проверку', { exact: true }).first())
    .toBeVisible();
  await expect(executionDetail.getByText('Получено от проверки', { exact: true }).first())
    .toBeVisible();
});
