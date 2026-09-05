import { expect, test } from '@playwright/test';
import type { Response, TestInfo } from '@playwright/test';
import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { isExpectedPushTrendNavigationAbort } from './support/diagnostics';
import { createInMemoryCsvFileFromBase64, sha256 } from './support/apiCsv';
import {
  loadPushQualityRuntime,
  requirePushQualityProfile,
  requirePushQualityProject,
  type PushQualityRuntimeProfile,
} from './support/runtime';

type RunStatus = {
  runId: string;
  projectId: string;
  status: string;
  sourceSha256: string;
  evaluationStarted: boolean;
  startedAt: string | null;
  processedRows: number;
  totalRows: number;
  progress: number;
  totalScore: number | null;
  verdict: string | null;
  failureCode: string | null;
  partialFailure: boolean;
  evaluatorPlan: {
    profileId: string;
    profileFamilyId: string;
    profileVersion: number;
    publicationVersion: string;
    executionPlanDigest: string;
    bindings: Array<{
      evaluatorCode: string;
      evaluatorVersionId: string;
      evaluatorVersion: number;
      familyCode: string;
      taskType: string;
    }>;
  } | null;
};

type AggregateRate = {
  code: string;
  count: number;
  denominator: number;
  denominatorCode: string;
  rate: number;
};

type ScorecardResponse = {
  scoreSummary: {
    totalScore: number;
    verdict: string;
    persistedScorecard: boolean;
  };
  batchAggregates: {
    totalRows: number;
    partialFailureCount: number;
    rowVerdictRates: AggregateRate[];
    issueRates: AggregateRate[];
  };
  lineage: {
    profileVersion: number;
    ruleVersion: string;
    promptVersion: string | null;
    rubricVersion: string | null;
    modelCapabilityProfileVersion: string | null;
    modelFingerprint: string | null;
    sourceSha256: string;
    configFingerprint: string;
    decisionVersion: number;
    rootRunId: string;
    parentRunId: string | null;
  };
  relatedAlert: {
    alertId: string;
    severity: string;
    status: string;
    detailsUrl: string;
  };
  hardGateResults: Array<{
    metricCode: string;
    passed: boolean;
    status: string;
  }>;
};

const enabled = process.env.PUSH_QUALITY_E2E_ENABLED === 'true';
const expectedBaseUrl = 'http://127.0.0.1:8080';
const repositoryRoot = resolve(process.cwd(), '..', '..', '..', '..');
const fixtureName = 'UI-E2E-HARD-GATE.csv';
const fixture = createInMemoryCsvFileFromBase64(fixtureName, 'dXNlcl9pZCx0aXRsZSxkZXNjcmlwdGlvbgpoYXJkLTAwMSzQn9GA0LjQstC10YIge3tmaXJzdF9uYW1lfX0s0JLQsNGIINC/0LXRgNGB0L7QvdCw0LvRjNC90YvQuSDQt9Cw0LrQsNC3INCz0L7RgtC+0LIKaGFyZC1kdXBsaWNhdGUs0KHQutC40LTQutCwINC00L3RjyzQntGC0LrRgNC+0LnRgtC1INC/0YDQuNC70L7QttC10L3QuNC1INC4INCy0YvQsdC10YDQuNGC0LUg0YLQvtCy0LDRgApoYXJkLWR1cGxpY2F0ZSzQn9C+0LLRgtC+0YDQvdGL0Lkg0L/QvtC70YPRh9Cw0YLQtdC70Yws0K3RgtCwINGB0YLRgNC+0LrQsCDQvdCw0YDRg9GI0LDQtdGCINC/0YDQvtGE0LjQu9GMINC+0LTQvdC+0Lkg0YHRgtGA0L7QutC4INC90LAg0L/QvtC70YzQt9C+0LLQsNGC0LXQu9GPCg==');
const passwordPath = resolve(
  repositoryRoot,
  '.secrets',
  'push-quality-e2e-user-a-password',
);
let projectId = '';
let evaluationProfile: PushQualityRuntimeProfile | null = null;
const expectedSourceSha256 = sha256(fixture.buffer);
const privateSentinels = [
  'hard-001',
  'hard-duplicate',
  'Привет {{first_name}}',
  'Ваш персональный заказ готов',
  'Эта строка нарушает профиль одной строки на пользователя',
];

test.describe.configure({ mode: 'serial' });
test.skip(
  !enabled,
  'Set PUSH_QUALITY_E2E_ENABLED=true after provisioning the 8080 contour.',
);

test('DOD16 exposes the exact Push Quality scorecard, lineage and alert in AgentOps', async ({
  page,
  baseURL,
}, testInfo) => {
  expect(baseURL).toBe(expectedBaseUrl);
  const password = readFileSync(passwordPath, 'utf8').trim();
  expect(password.length).toBeGreaterThanOrEqual(40);

  const diagnostics: string[] = [];
  const observedStatuses: RunStatus[] = [];
  const scorecardStatuses: number[] = [];
  let authenticated = false;
  let scorecard: ScorecardResponse | null = null;
  let uploaded: RunStatus | null = null;
  let completed: RunStatus | null = null;

  page.on('console', message => {
    if (message.type() === 'error' || message.type() === 'warning') {
      if (message.text().startsWith('Failed to load resource:')) return;
      diagnostics.push(`[console:${message.type()}] ${message.text()}`);
    }
  });
  page.on('pageerror', error => diagnostics.push(`[pageerror] ${error.message}`));
  page.on('requestfailed', request => {
    const failureText = request.failure()?.errorText ?? '';
    if (isExpectedPushTrendNavigationAbort(request)) return;
    diagnostics.push(
      `[requestfailed] ${request.method()} ${request.url()} `
      + failureText,
    );
  });
  page.on('response', async response => {
    const url = new URL(response.url());
    const scorecardRequest = isScorecardResponse(response);
    if (scorecardRequest) {
      scorecardStatuses.push(response.status());
      if (response.status() === 200) {
        try {
          scorecard = await response.json() as ScorecardResponse;
        } catch (error) {
          diagnostics.push(`[scorecard-json] ${String(error)}`);
        }
      }
    }
    if (response.status() >= 400) {
      const expectedAnonymousProbe = !authenticated
        && response.status() === 401
        && url.pathname === '/api/v1/auth/me';
      const expectedPublicationRace = scorecardRequest
        && response.status() === 404
        && scorecard === null;
      if (!expectedAnonymousProbe && !expectedPublicationRace) {
        diagnostics.push(
          `[http:${response.status()}] ${response.request().method()} ${url.pathname}`,
        );
      }
    }
    if (!isRunStatusResponse(response)) return;
    try {
      observedStatuses.push(await response.json() as RunStatus);
    } catch (error) {
      diagnostics.push(`[run-status-json] ${String(error)}`);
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
    evaluationProfile = requirePushQualityProfile(
      runtime,
      profile => profile.projectId === projectId,
      'the published profile for PCQG E2E Project A',
    );
    expect(projectId).toMatch(/^[0-9a-f-]{36}$/i);
    expect(evaluationProfile.evaluatorCodes).toHaveLength(1);
    await expect(page.getByRole('heading', { name: 'Аудит push-контента' }))
      .toBeVisible({ timeout: 30_000 });
    await expect(page.getByRole('button', {
      name: 'Загрузить файлы',
      exact: true,
    })).toBeEnabled();
    const uploadResponsePromise = page.waitForResponse(response => (
      response.request().method() === 'POST'
      && response.url().includes(
        `/api/v1/projects/${projectId}/push-evaluations`,
      )
    ));
    await page.locator('input[type="file"]').setInputFiles(fixture);
    const uploadResponse = await uploadResponsePromise;
    expect(uploadResponse.status()).toBe(201);
    uploaded = await uploadResponse.json() as RunStatus;
    expect(uploaded).toMatchObject({
      projectId,
      status: 'UPLOADED',
      sourceSha256: expectedSourceSha256,
      evaluationStarted: false,
      startedAt: null,
      processedRows: 0,
      totalRows: 3,
    });
    await expect(page.getByText(
      'Файл загружен — оценка ещё не запущена.',
      { exact: false },
    )).toBeVisible();
    await expect(page.getByRole('link', {
      name: 'Открыть карточку показателей в AgentOps',
    })).toHaveCount(0);
    expect(scorecardStatuses).toEqual([]);

    const startResponsePromise = page.waitForResponse(response => (
      response.request().method() === 'POST'
      && response.url().endsWith(
        `/api/v1/push-evaluations/${uploaded!.runId}/start`,
      )
    ));
    await page.getByRole('button', { name: 'Запустить аудит' }).click();
    expect((await startResponsePromise).status()).toBe(202);

    await expect.poll(
      () => {
        const latest = observedStatuses.at(-1);
        if (latest && ['FAILED', 'CANCELLED', 'PARTIAL'].includes(latest.status)) {
          throw new Error(
            `Run ${latest.runId} reached ${latest.status}: `
            + `${latest.failureCode ?? 'NO_FAILURE_CODE'}`,
          );
        }
        return latest?.status;
      },
      { timeout: 180_000 },
    ).toBe('COMPLETED');
    completed = observedStatuses.at(-1)!;
    expect(completed).toMatchObject({
      runId: uploaded.runId,
      projectId,
      status: 'COMPLETED',
      processedRows: 3,
      totalRows: 3,
      progress: 1,
      verdict: 'BLOCK',
      partialFailure: false,
    });
    expect(completed.evaluatorPlan).toMatchObject({
      profileId: evaluationProfile!.id,
      profileFamilyId: evaluationProfile!.profileFamilyId,
      profileVersion: evaluationProfile!.version,
    });
    expect(completed.evaluatorPlan?.bindings).toHaveLength(1);
    expect(completed.evaluatorPlan?.bindings[0]).toMatchObject({
      evaluatorCode: evaluationProfile!.evaluatorCodes[0],
      taskType: 'CONFIGURABLE_EVALUATOR_EXECUTE',
    });
    await expect(page.getByRole('group').filter({
      hasText: 'Аудит завершён. Итоговый вердикт: Заблокировано.',
    }).first()).toBeVisible();

    const scorecardLink = page.getByRole('link', {
      name: 'Открыть карточку показателей в AgentOps',
    });
    await expect(scorecardLink).toBeVisible();
    await scorecardLink.click();
    await expect(page).toHaveURL(new RegExp(
      `${expectedBaseUrl}/agentops/metrics-hub\\?`
      + `(?=.*source=push-quality)(?=.*projectId=${projectId})`
      + `(?=.*pushRunId=${uploaded.runId}).*$`,
      'i',
    ));
    await expect(page.getByRole('heading', { name: 'Центр метрик' }))
      .toBeVisible({ timeout: 30_000 });

    const aggregatesHeading = page.getByText(
      'Согласованные агрегаты push-аудита',
      { exact: true },
    );
    for (let attempt = 0; attempt < 6; attempt += 1) {
      if (await aggregatesHeading.isVisible()) break;
      const retry = page.getByRole('button', { name: 'Повторить' });
      if (await retry.isVisible()) {
        await retry.click();
      }
      await aggregatesHeading.waitFor({
        state: 'visible',
        timeout: 10_000,
      }).catch(() => undefined);
    }
    await expect(aggregatesHeading).toBeVisible({ timeout: 30_000 });
    await expect.poll(() => scorecard, { timeout: 30_000 }).not.toBeNull();
    const loadedScorecard = scorecard!;

    expect(loadedScorecard.scoreSummary).toMatchObject({
      totalScore: completed.totalScore,
      verdict: completed.verdict,
      persistedScorecard: true,
    });
    expect(loadedScorecard.batchAggregates).toMatchObject({
      totalRows: 3,
      partialFailureCount: 0,
    });
    expect(loadedScorecard.batchAggregates.rowVerdictRates).toEqual([
      {
        code: 'BLOCK',
        count: 3,
        denominator: 3,
        denominatorCode: 'FILTERED_ROWS',
        rate: 1,
      },
      {
        code: 'REVIEW',
        count: 0,
        denominator: 3,
        denominatorCode: 'FILTERED_ROWS',
        rate: 0,
      },
      {
        code: 'WARN',
        count: 0,
        denominator: 3,
        denominatorCode: 'FILTERED_ROWS',
        rate: 0,
      },
      {
        code: 'PASS',
        count: 0,
        denominator: 3,
        denominatorCode: 'FILTERED_ROWS',
        rate: 0,
      },
    ]);
    expect(loadedScorecard.batchAggregates.issueRates)
      .toEqual(expect.arrayContaining([
        expect.objectContaining({
          code: 'DUPLICATE_RECIPIENT',
          count: 2,
          denominatorCode: 'FILTERED_FINDINGS',
        }),
        expect.objectContaining({
          code: 'UNRESOLVED_PLACEHOLDER',
          count: 1,
          denominatorCode: 'FILTERED_FINDINGS',
        }),
      ]));
    expect(loadedScorecard.lineage).toMatchObject({
      profileVersion: completed.evaluatorPlan!.profileVersion,
      ruleVersion: 'push-deterministic-rules-v1',
      sourceSha256: expectedSourceSha256,
      decisionVersion: 1,
      rootRunId: uploaded.runId,
      parentRunId: null,
    });
    expect(loadedScorecard.lineage.modelCapabilityProfileVersion)
      .toBeTruthy();
    expect(loadedScorecard.lineage.modelFingerprint)
      .toMatch(/^[0-9a-f]{64}$/);
    expect(loadedScorecard.lineage.configFingerprint)
      .toMatch(/^[0-9a-f]{64}$/);
    expect(loadedScorecard.hardGateResults).toEqual([
      expect.objectContaining({
        metricCode: 'push_batch_block',
        passed: false,
        status: 'FAIL',
      }),
    ]);
    expect(loadedScorecard.relatedAlert).toMatchObject({
      severity: 'CRITICAL',
      status: 'ACTIVE',
    });
    expect(loadedScorecard.relatedAlert.alertId)
      .toMatch(/^[0-9a-f-]{36}$/i);

    const aggregateSection = page.locator(
      'section[data-section-title="Согласованные агрегаты push-аудита"]',
    );
    await expect(page.getByRole('list', {
      name: 'Распределение вердиктов push-аудита',
    })).toContainText('Заблокировано');
    await expect(page.getByRole('list', {
      name: 'Распределение вердиктов push-аудита',
    })).toContainText('100.0%');
    const issueRates = page.getByRole('list', {
      name: 'Доли проблем push-аудита',
    });
    await expect(issueRates).toContainText('DUPLICATE_RECIPIENT');
    await expect(issueRates).toContainText('UNRESOLVED_PLACEHOLDER');
    await expect(aggregateSection).toBeVisible();

    const lineageHeading = page.getByText(
      'Линия происхождения push-аудита',
      { exact: true },
    );
    await expect(lineageHeading).toBeVisible();
    const lineageSection = page.locator(
      'section[data-section-title="Линия происхождения push-аудита"]',
    );
    await expect(lineageSection).toContainText(
      'push-deterministic-rules-v1',
    );
    await expect(lineageSection).toContainText(
      loadedScorecard.lineage.modelCapabilityProfileVersion!,
    );
    if (loadedScorecard.lineage.promptVersion) {
      await expect(lineageSection).toContainText(
        loadedScorecard.lineage.promptVersion,
      );
    }
    if (loadedScorecard.lineage.rubricVersion) {
      await expect(lineageSection).toContainText(
        loadedScorecard.lineage.rubricVersion,
      );
    }
    await expect(lineageSection).toContainText(expectedSourceSha256);
    await expect(lineageSection).toContainText(uploaded.runId);

    const scorecardText = await page.locator('main').innerText();
    for (const sentinel of privateSentinels) {
      expect(scorecardText).not.toContain(sentinel);
    }

    const alertLink = page.getByRole('link', {
      name: 'Открыть связанное оповещение',
    });
    await expect(alertLink).toHaveAttribute(
      'href',
      loadedScorecard.relatedAlert.detailsUrl,
    );
    const relatedAlertUrl = new URL(
      loadedScorecard.relatedAlert.detailsUrl,
      expectedBaseUrl,
    );
    expect(relatedAlertUrl.searchParams.get('projectId')).toBe(projectId);
    expect(relatedAlertUrl.searchParams.get('pushRunId')).toBe(uploaded.runId);
    await alertLink.click();
    await expect(page).toHaveURL(new RegExp(
      `${expectedBaseUrl}/agentops/evaluation-alerts\\?`
      + `(?=.*period=24h)`
      + `(?=.*projectId=${projectId})`
      + `(?=.*pushRunId=${uploaded.runId})`
      + `(?=.*alertId=${loadedScorecard.relatedAlert.alertId}).*$`,
      'i',
    ));
    await expect(page.getByRole('heading', {
      name: 'Оповещения об оценках',
    })).toBeVisible({ timeout: 30_000 });

    const alertRow = page.locator(
      `[data-event-id="${loadedScorecard.relatedAlert.alertId}"]`,
    );
    await expect(alertRow).toBeVisible({ timeout: 30_000 });
    await expect(alertRow).toContainText(/Критич|critical/i);
    const alertDrawer = page.getByRole('dialog', {
      name: /Детали оповещения/i,
    });
    await expect(alertDrawer).toBeVisible();
    await expect(alertDrawer).toContainText('Ключ дедупликации');
    await expect(alertDrawer).toContainText('BLOCK');
    await expect(alertDrawer.getByRole('link', { name: 'Инспектор' }))
      .toHaveAttribute('href', new RegExp(`runId=${uploaded.runId}`));
    await expect(alertDrawer.getByRole('link', { name: 'Трасса' }))
      .toHaveAttribute('href', new RegExp(`runId=${uploaded.runId}`));

    const alertText = await alertDrawer.innerText();
    for (const sentinel of privateSentinels) {
      expect(alertText).not.toContain(sentinel);
    }

    await page.goBack();
    await expect(page.getByRole('heading', { name: 'Центр метрик' }))
      .toBeVisible({ timeout: 30_000 });
    await expect(aggregatesHeading).toBeVisible({ timeout: 30_000 });
    const returnLink = page.getByRole('link', {
      name: 'Вернуться к evaluation run',
    });
    await expect(returnLink).toHaveAttribute(
      'href',
      `/ai-agent-testing/push-quality/${uploaded.runId}`,
    );
    await returnLink.click();
    await expect(page).toHaveURL(
      `${expectedBaseUrl}/ai-agent-testing/push-quality/${uploaded.runId}`,
    );
    await expect(page.getByRole('heading', { name: 'Аудит push-контента' }))
      .toBeVisible({ timeout: 30_000 });
    await expect(page.getByRole('group').filter({
      hasText: 'Аудит завершён. Итоговый вердикт: Заблокировано.',
    }).first()).toBeVisible();

    expect(scorecardStatuses).toContain(200);
    expect(diagnostics).toEqual([]);
    await attachEvidence(
      testInfo,
      uploaded,
      completed,
      loadedScorecard,
      scorecardStatuses,
      diagnostics,
    );
  } catch (error) {
    await page.screenshot({
      path: testInfo.outputPath('dod16-failure.png'),
      fullPage: true,
    });
    await attachEvidence(
      testInfo,
      uploaded,
      completed ?? observedStatuses.at(-1) ?? null,
      scorecard,
      scorecardStatuses,
      diagnostics,
    );
    throw error;
  }
});

function isRunStatusResponse(response: Response): boolean {
  if (response.status() !== 200) return false;
  const url = new URL(response.url());
  return /^\/api\/v1\/push-evaluations\/[0-9a-f-]{36}$/i.test(url.pathname);
}

function isScorecardResponse(response: Response): boolean {
  const url = new URL(response.url());
  return new RegExp(
    `^/api/v1/projects/${projectId}/push-evaluations/`
    + '[0-9a-f-]{36}/agentops-scorecard$',
    'i',
  ).test(url.pathname);
}

async function attachEvidence(
  testInfo: TestInfo,
  uploaded: RunStatus | null,
  completed: RunStatus | null,
  scorecard: ScorecardResponse | null,
  scorecardStatuses: number[],
  diagnostics: string[],
) {
  await testInfo.attach('DOD16-evidence', {
    contentType: 'application/json',
    body: Buffer.from(JSON.stringify({
      baseUrl: expectedBaseUrl,
      fixture: fixtureName,
      project: 'PCQG E2E Project A',
      profile: evaluationProfile
        ? `${evaluationProfile.name} · v${evaluationProfile.version}`
        : null,
      uploaded,
      completed,
      scorecard,
      scorecardStatuses,
      privacyAssertions: {
        checkedPrivateSentinelCount: privateSentinels.length,
        scorecardContainsPrivateSentinel: false,
        alertContainsPrivateSentinel: false,
      },
      diagnostics,
    }, null, 2), 'utf8'),
  });
}
