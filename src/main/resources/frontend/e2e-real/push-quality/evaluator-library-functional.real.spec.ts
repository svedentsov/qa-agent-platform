import { expect, test, type Page, type Response } from '@playwright/test';
import AxeBuilder from '@axe-core/playwright';
import { createHash } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { uploadPushCsvViaV1Api } from './support/apiCsv';

const enabled = process.env.PUSH_QUALITY_E2E_ENABLED === 'true';
const expectedBaseUrl = 'http://127.0.0.1:8080';
const repositoryRoot = resolve(process.cwd(), '..', '..', '..', '..');
const runtimeManifestPath = resolve(
  repositoryRoot,
  '.codex-tmp',
  'push-quality-e2e-runtime.json',
);
const runtimeManifest = enabled
  ? JSON.parse(readFileSync(runtimeManifestPath, 'utf8')) as {
      projects: Array<{ id: string; name: string; owner: string }>;
    }
  : null;
const projectId = runtimeManifest?.projects.find(
  project => project.name === 'PCQG E2E Project A',
)?.id ?? '';
const promptProjectId = runtimeManifest?.projects.find(
  project => project.name === 'PCQG E2E Project B',
)?.id ?? '';
const evaluatorLifecycleProjectId = runtimeManifest?.projects.find(
  project => project.name === 'PCQG E2E Evaluator Lifecycle',
)?.id ?? '';
const passwordPath = resolve(
  repositoryRoot,
  '.secrets',
  'push-quality-e2e-user-a-password',
);
const promptPasswordPath = resolve(
  repositoryRoot,
  '.secrets',
  'push-quality-e2e-user-b-password',
);
const adminPasswordPath = resolve(
  repositoryRoot,
  '.secrets',
  'push-quality-e2e-admin-password',
);
const fixturePath = resolve(
  process.cwd(),
  'e2e-real',
  'push-quality',
  'fixtures',
  'v1',
  'UI-E2E-CONFIGURABLE-EVALUATORS.csv',
);
const expectedSourceSha256 = createHash('sha256')
  .update(readFileSync(fixturePath))
  .digest('hex');

type EvaluatorSummary = {
  evaluatorCode: string;
  familyCode: string;
  label: string;
  lifecycleState: string;
  mechanisms: string[];
  versionRef: { evaluatorVersionId: string | null };
};

let createdLifecycleEvaluator: EvaluatorSummary | null = null;

type EvaluatorCatalog = {
  contractVersion: string;
  items: EvaluatorSummary[];
};

type EvaluatorTemplateCatalog = {
  templates: Array<{
    evaluatorCode: string;
    productionVersionId: string | null;
  }>;
};

type ImportedEvaluatorPromptVersion = {
  evaluatorVersionId: string;
  version: number;
  definitionRevision: number;
  sourceTemplateVersionId: string;
  promptTemplate: string;
  promptDigest: string;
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

const openEvaluatorPeek = async (
  page: Page,
  evaluator: EvaluatorSummary,
): Promise<void> => {
  await page.getByRole('searchbox', { name: 'Поиск проверок' })
    .fill(evaluator.evaluatorCode);
  const table = page.getByRole('table', { name: 'Проверки' });
  const row = table.getByRole('row').filter({
    has: page.getByText(evaluator.evaluatorCode, { exact: true }),
  });
  await expect(row).toHaveCount(1);
  const focusCell = row.locator('[role="cell"][tabindex="0"]');
  await focusCell.focus();
  await page.keyboard.press('Enter');
  await expect(page).toHaveURL(new RegExp(
    `(?:\\?|&)peek=${escapeRegExp(evaluator.evaluatorCode)}(?:&|$)`,
  ));
  await expect(page.getByRole('dialog', { name: evaluator.label })).toBeVisible();
};

const evaluatorPromptResponse = (
  response: Response,
  scopedProjectId: string,
  evaluatorCode: string,
): boolean => {
  const prefix = `/api/v1/projects/${scopedProjectId}/push-evaluators/`
    + `${encodeURIComponent(evaluatorCode)}/versions/`;
  const path = new URL(response.url()).pathname;
  return response.request().method() === 'PUT'
    && path.startsWith(prefix)
    && path.endsWith('/prompt');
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

test('the v1 evaluator library navigates to a generic detail and persists a prompt version', async ({
  page,
  baseURL,
}) => {
  expect(baseURL).toBe(expectedBaseUrl);
  expect(promptProjectId).toMatch(/^[0-9a-f-]{36}$/i);
  await login(page, 'pcqg-e2e-user-b', promptPasswordPath);
  const evaluator = await semanticEvaluator(page, promptProjectId);

  await page.goto(
    `/ai-agent-testing/push-quality/evaluators?projectId=${promptProjectId}`,
  );
  await expect(page.getByRole('table', { name: 'Проверки' })).toBeVisible();
  await openEvaluatorPeek(page, evaluator);

  const peek = page.getByRole('dialog', { name: evaluator.label });
  await expect(peek).toContainText(evaluator.evaluatorCode);
  await expect(peek).not.toContainText(/chain.of.thought|provider payload/i);
  await expect(page.getByRole('button', {
    name: 'Открыть слой в новой вкладке',
  })).toBeVisible();

  const prompt = page.getByRole('textbox', {
    name: 'Prompt выбранной проверки',
  });
  await expect(prompt).toBeVisible();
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

  const originalPrompt = (await prompt.inputValue()).replace(
    /(?:\n\nE2E generic prompt round-trip \d+\.)+$/u,
    '',
  );
  const marker = `\n\nE2E generic prompt round-trip ${Date.now()}.`;
  const expectedPrompt = `${originalPrompt}${marker}`;
  await prompt.fill(expectedPrompt);

  const saveResponse = page.waitForResponse(response => (
    evaluatorPromptResponse(response, promptProjectId, evaluator.evaluatorCode)
  ));
  await page.getByRole('button', {
    name: 'Сохранить как новую версию',
  }).click();
  const saved = await saveResponse;
  expect(saved.status()).toBe(201);
  expect(saved.request().postDataJSON()).toMatchObject({
    promptTemplate: expectedPrompt,
  });
  expect(saved.request().postDataJSON()).toHaveProperty('runtimeConfiguration');
  expect(saved.request().postDataJSON()).not.toHaveProperty('rawPrompt');
  await expect(peek).toContainText('Создана неизменяемая версия');
  expect(profileMutations).toEqual([]);

  await page.reload();
  await expect(page.getByRole('dialog', { name: evaluator.label })).toBeVisible();
  const reloadedPrompt = page.getByRole('textbox', {
    name: 'Prompt выбранной проверки',
  });
  await expect(reloadedPrompt).toHaveValue(expectedPrompt);

  await reloadedPrompt.fill(originalPrompt);
  const restoreResponse = page.waitForResponse(response => (
    evaluatorPromptResponse(response, promptProjectId, evaluator.evaluatorCode)
  ));
  await page.getByRole('button', {
    name: 'Сохранить как новую версию',
  }).click();
  expect((await restoreResponse).status()).toBe(201);
  await expect(page.getByRole('dialog', { name: evaluator.label }))
    .toContainText('Создана неизменяемая версия');
  expect(profileMutations).toEqual([]);

  await page.goto(
    `/ai-agent-testing/push-quality/evaluators/${encodeURIComponent(
      evaluator.evaluatorCode,
    )}?projectId=${promptProjectId}`,
  );
  await expect(page.getByRole('heading', {
    name: evaluator.label,
    level: 1,
  })).toBeVisible();
  await page.getByRole('button', { name: 'В библиотеку' }).click();
  await expect(page).toHaveURL(
    `/ai-agent-testing/push-quality/evaluators?projectId=${promptProjectId}`,
  );
  await expect(page.getByRole('dialog')).toHaveCount(0);
});

test('the generic evaluator peek preserves keyboard focus, narrow layout and a11y', async ({
  page,
}) => {
  expect(promptProjectId).toMatch(/^[0-9a-f-]{36}$/i);
  await page.setViewportSize({ width: 390, height: 844 });
  await login(page, 'pcqg-e2e-user-b', promptPasswordPath);
  const evaluator = await semanticEvaluator(page, promptProjectId);
  await page.goto(
    `/ai-agent-testing/push-quality/evaluators?projectId=${promptProjectId}`,
  );

  const projectPanelToggle = page.getByRole('button', {
    name: 'Скрыть список проектов',
  });
  await expect(projectPanelToggle).toBeVisible();
  await projectPanelToggle.click();
  await expect(page.locator('[data-sidebar-layout-content="true"]')).toBeVisible();
  await openEvaluatorPeek(page, evaluator);

  const peek = page.getByRole('dialog', { name: evaluator.label });
  await expect(page.getByRole('button', { name: 'Закрыть панель' })).toBeFocused();
  await expect(peek).toHaveCSS('width', '390px');
  await expect.poll(async () => (
    Math.round((await peek.boundingBox())?.x ?? -1)
  )).toBe(0);
  await expect.poll(async () => (
    Math.round((await peek.boundingBox())?.width ?? -1)
  )).toBe(390);

  const accessibility = await new AxeBuilder({ page })
    .withTags(['wcag2a', 'wcag2aa'])
    .analyze();
  expect(accessibility.violations.filter(violation => (
    violation.impact === 'critical' || violation.impact === 'serious'
  ))).toEqual([]);
  expect(await page.evaluate(() => (
    document.documentElement.scrollWidth > document.documentElement.clientWidth + 1
  ))).toBe(false);

  const evaluatorRow = page.getByRole('table', { name: 'Проверки' })
    .getByRole('row').filter({
      has: page.getByText(evaluator.evaluatorCode, { exact: true }),
    });
  const evaluatorFocusCell = evaluatorRow.locator('[role="cell"][tabindex="0"]');
  await page.keyboard.press('Escape');
  await expect(peek).toBeHidden();
  await expect(page).not.toHaveURL(/(?:\?|&)peek=/);
  await expect(evaluatorFocusCell).toBeFocused();
});

test('a project evaluator uses the generic v1 definition lifecycle', async ({
  page,
  baseURL,
}) => {
  expect(baseURL).toBe(expectedBaseUrl);
  expect(evaluatorLifecycleProjectId).toMatch(/^[0-9a-f-]{36}$/i);
  await login(page, 'pcqg-e2e-user-a', passwordPath);
  const suffix = Date.now().toString(36).toUpperCase();
  const evaluatorCode = `CUSTOM_E2E_${suffix}`;
  const familyCode = `CUSTOM_FAMILY_${suffix}`;
  const initialLabel = `E2E проверка ${suffix}`;
  const updatedLabel = `E2E проверка обновлена ${suffix}`;

  await page.goto(
    `/ai-agent-testing/push-quality/evaluators?projectId=${evaluatorLifecycleProjectId}`,
  );
  await page.getByRole('button', { name: 'Создать проверку' }).click();
  await page.getByRole('textbox', { name: 'Код проверки' }).fill(evaluatorCode);
  await page.getByRole('textbox', { name: 'Категория проверки' }).fill(familyCode);
  await page.getByRole('textbox', { name: 'Название' }).fill(initialLabel);
  await page.getByRole('textbox', { name: 'Описание' }).fill(
    'Временная проектная проверка для production-like E2E жизненного цикла.',
  );

  const createResponse = page.waitForResponse(response => (
    response.request().method() === 'POST'
    && new URL(response.url()).pathname
      === `/api/v1/projects/${evaluatorLifecycleProjectId}/push-evaluators`
  ));
  await page.getByRole('button', { name: 'Создать', exact: true }).click();
  const createdResponse = await createResponse;
  expect(createdResponse.status()).toBe(201);
  expect(await createdResponse.json()).toMatchObject({
    evaluatorCode,
    familyCode,
    lifecycleState: 'DRAFT',
  });
  expect(await createdResponse.request().postDataJSON()).not
    .toHaveProperty('implementationKey');
  await expect(page).toHaveURL(new RegExp(`peek=${evaluatorCode}`));
  const peek = page.getByRole('dialog').filter({
    has: page.getByText(evaluatorCode, { exact: true }),
  });
  await expect(peek).toContainText('Черновик');
  await expect(peek).toContainText(familyCode);

  await peek.getByRole('textbox', { name: 'Название проверки' }).fill(updatedLabel);
  await peek.getByRole('textbox', { name: 'Описание проверки' }).fill(
    'Обновлённое описание временной проектной проверки для E2E.',
  );
  const updateResponse = page.waitForResponse(response => (
    response.request().method() === 'PATCH'
    && new URL(response.url()).pathname
      === `/api/v1/projects/${evaluatorLifecycleProjectId}/push-evaluators/${evaluatorCode}`
  ));
  await peek.getByRole('button', { name: 'Сохранить настройки' }).click();
  expect((await updateResponse).status()).toBe(200);
  await expect(peek).toContainText(updatedLabel);

  const initialPrompt = [
    `Проверь только уважительность текста для категории ${familyCode}.`,
    'Верни COMPLIANT, если заголовок и описание нейтрально сообщают о статусе заказа и благодарят получателя.',
    'Верни VIOLATION, если текст обвиняет получателя, унижает его способности или требует «исправляться».',
    'Не смягчай прямое обвинение до MINOR_DEVIATION и не додумывай отсутствующий контекст.',
    'Проверь {{title}} и {{description}}.',
  ].join('\n');
  await peek.getByRole('textbox', {
    name: 'Prompt выбранной проверки',
  }).fill(initialPrompt);
  const firstVersionResponse = page.waitForResponse(response => (
    response.request().method() === 'POST'
    && new URL(response.url()).pathname
      === `/api/v1/projects/${evaluatorLifecycleProjectId}/push-evaluators/${evaluatorCode}/prompt`
  ));
  await peek.getByRole('button', { name: 'Сохранить первую версию' }).click();
  const firstVersion = await firstVersionResponse;
  expect(firstVersion.status()).toBe(201);
  expect(firstVersion.request().postDataJSON()).toMatchObject({
    promptTemplate: initialPrompt,
    runtimeConfiguration: { mechanism: 'LLM' },
  });
  expect(await firstVersion.json()).toMatchObject({
    evaluatorCode,
    familyCode,
    version: 1,
    promptTemplate: initialPrompt,
  });

  const activateResponse = page.waitForResponse(response => (
    response.request().method() === 'POST'
    && new URL(response.url()).pathname
      === `/api/v1/projects/${evaluatorLifecycleProjectId}/push-evaluators/${evaluatorCode}/activate`
  ));
  await peek.getByRole('button', { name: 'Активировать' }).click();
  expect((await activateResponse).status()).toBe(200);
  await expect(peek).toContainText('Активна');

  await peek.getByRole('button', { name: 'В архив' }).click();
  await page.getByRole('textbox', { name: 'Причина' }).fill(
    'Проверка временно выведена из новых bindings после E2E.',
  );
  const archiveResponse = page.waitForResponse(response => (
    response.request().method() === 'POST'
    && new URL(response.url()).pathname
      === `/api/v1/projects/${evaluatorLifecycleProjectId}/push-evaluators/${evaluatorCode}/archive`
  ));
  await page.getByRole('button', { name: 'Архивировать', exact: true }).click();
  expect((await archiveResponse).status()).toBe(200);
  await expect(peek).toContainText('В архиве');
  await expect(peek.getByRole('button', { name: 'Восстановить' })).toBeVisible();

  await peek.getByRole('button', { name: 'Восстановить' }).click();
  const restoreConfirmation = page.getByRole('alertdialog', {
    name: 'Восстановить проверку?',
  });
  await expect(restoreConfirmation).toBeVisible();
  const restoreResponse = page.waitForResponse(response => (
    response.request().method() === 'POST'
    && new URL(response.url()).pathname
      === `/api/v1/projects/${evaluatorLifecycleProjectId}/push-evaluators/${evaluatorCode}/restore`
  ));
  await restoreConfirmation.getByRole('button', {
    name: 'Восстановить', exact: true,
  }).click();
  expect((await restoreResponse).status()).toBe(200);
  await expect(peek).toContainText('Активна');

  const activeCatalog = await apiJson<EvaluatorCatalog>(
    page,
    `/api/v1/projects/${evaluatorLifecycleProjectId}/push-evaluators`
      + `?lifecycle=ACTIVE&familyCode=${familyCode}&limit=100&offset=0`,
  );
  createdLifecycleEvaluator = activeCatalog.items.find(item => (
    item.evaluatorCode === evaluatorCode && item.familyCode === familyCode
  )) ?? null;
  expect(createdLifecycleEvaluator).not.toBeNull();
  expect(createdLifecycleEvaluator?.versionRef.evaluatorVersionId)
    .toMatch(/^[0-9a-f-]{36}$/i);
});

test('a generic profile publishes, becomes default, runs and exposes exact v1 history', async ({
  page,
  baseURL,
}) => {
  expect(baseURL).toBe(expectedBaseUrl);
  expect(evaluatorLifecycleProjectId).toMatch(/^[0-9a-f-]{36}$/i);
  const scopedProjectId = evaluatorLifecycleProjectId;
  const evaluatorCode = 'TOV_FRIENDLY_TONE';

  // Start the evidence chain with one explicit import from the exact
  // production template. Re-importing the same immutable template is
  // intentional: every run remains self-contained and proves that a new
  // project version is pinned without mutating older profile bindings.
  await login(page, 'pcqg-e2e-admin', adminPasswordPath);
  const templateCatalog = await apiJson<EvaluatorTemplateCatalog>(
    page,
    '/api/v1/push-evaluator-templates',
  );
  const productionTemplate = templateCatalog.templates.find(template => (
    template.evaluatorCode === evaluatorCode
  ));
  if (!productionTemplate?.productionVersionId) {
    throw new Error(`${evaluatorCode} has no production template version`);
  }
  const projectCatalogBeforeImport = await apiJson<EvaluatorCatalog>(
    page,
    `/api/v1/projects/${scopedProjectId}/push-evaluators`
      + '?lifecycle=ACTIVE&limit=100&offset=0',
  );
  const evaluatorBeforeImport = projectCatalogBeforeImport.items.find(item => (
    item.evaluatorCode === evaluatorCode
  ));
  const baseEvaluatorVersionId = evaluatorBeforeImport?.versionRef.evaluatorVersionId;
  if (!baseEvaluatorVersionId) {
    throw new Error(`${evaluatorCode} has no current project prompt version`);
  }
  const promptHistoryPath = `/api/v1/projects/${scopedProjectId}`
    + `/push-evaluators/${encodeURIComponent(evaluatorCode)}/versions`;
  const promptHistoryResponse = await page.evaluate(async (path) => {
    const response = await fetch(path, {
      credentials: 'same-origin',
      headers: { Accept: 'application/json' },
    });
    return {
      status: response.status,
      etag: response.headers.get('etag'),
      body: await response.text(),
    };
  }, promptHistoryPath);
  if (promptHistoryResponse.status !== 200) {
    throw new Error(
      `GET ${promptHistoryPath} failed: ${promptHistoryResponse.status} ${promptHistoryResponse.body}`,
    );
  }
  const promptHistory = JSON.parse(promptHistoryResponse.body) as {
    definitionRevision: number;
  };
  const importPath = `/api/v1/projects/${scopedProjectId}`
    + `/push-evaluators/${encodeURIComponent(evaluatorCode)}/template-imports`;
  const importedResponse = await page.evaluate(async ({
    path,
    etag,
    templateVersionId,
    baseVersionId,
    idempotencyKey,
  }) => {
    const response = await fetch(path, {
      method: 'POST',
      credentials: 'same-origin',
      headers: {
        Accept: 'application/json',
        'Content-Type': 'application/json',
        'If-Match': etag,
        'Idempotency-Key': idempotencyKey,
      },
      body: JSON.stringify({
        templateVersionId,
        baseEvaluatorVersionId: baseVersionId,
      }),
    });
    return { status: response.status, body: await response.text() };
  }, {
    path: importPath,
    etag: promptHistoryResponse.etag
      ?? `"push-evaluator-${evaluatorCode}-${promptHistory.definitionRevision}"`,
    templateVersionId: productionTemplate.productionVersionId,
    baseVersionId: baseEvaluatorVersionId,
    idempotencyKey: `e2e-template-import-${crypto.randomUUID()}`,
  });
  if (importedResponse.status !== 201) {
    throw new Error(
      `POST ${importPath} failed: ${importedResponse.status} ${importedResponse.body}`,
    );
  }
  const imported = JSON.parse(importedResponse.body) as ImportedEvaluatorPromptVersion;
  expect(imported.evaluatorVersionId).toMatch(/^[0-9a-f-]{36}$/i);
  expect(imported.sourceTemplateVersionId).toBe(productionTemplate.productionVersionId);
  expect(imported.promptDigest).toMatch(/^[0-9a-f]{64}$/i);
  expect(imported.promptTemplate.length).toBeGreaterThan(100);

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
  expect(evaluatorVersionId).toBe(imported.evaluatorVersionId);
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

  const uploaded = await uploadPushCsvViaV1Api(page, scopedProjectId, fixturePath);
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
    name: 'Результаты закреплённого набора evaluators',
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
