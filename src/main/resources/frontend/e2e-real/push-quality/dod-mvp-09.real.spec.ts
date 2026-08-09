import { expect, test } from '@playwright/test';
import type {
  Page,
  Response,
  TestInfo,
} from '@playwright/test';
import { createHash } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { isExpectedPushTrendNavigationAbort } from './support/diagnostics';

type RunStatus = {
  runId: string;
  projectId: string;
  status: string;
  sourceSha256: string;
  processedRows: number;
  totalRows: number;
  progress: number;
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

type RowDetail = {
  runId: string;
  rowId: string;
  rowNumber: number;
  rowEvaluationId: string;
  parentRowEvaluationId?: string | null;
  revisionNumber: number;
  trigger: string;
  evaluationStatus: string;
  sourceState: string;
  content: {
    title: string;
    description: string;
  } | null;
  lineage: {
    profileVersion: string | null;
    modelCapabilityProfileVersion: string | null;
    modelFingerprint: string | null;
    recommendationPolicyVersion: string | null;
  };
  revisionHistory: Array<{
    rowEvaluationId: string;
    parentRowEvaluationId: string | null;
    revisionNumber: number;
    trigger: string;
    status: string;
  }>;
};

type EvaluationCreated = {
  rowEvaluationId: string;
  sourceRunId: string;
  sourceRowId: string;
  parentRowEvaluationId: string;
  revisionNumber: number;
  status: string;
  statusUrl: string;
};

type CorrectedExportCreated = {
  exportId: string;
  status: string;
  downloadToken: string;
  statusUrl: string;
  downloadUrl: string | null;
};

type ExportStatus = {
  exportId: string;
  runId: string;
  exportType: string;
  status: string;
  selectionFingerprint: string;
  reportFingerprint: string | null;
  artifactBytes: number;
  rowCount: number;
  failureCode: string | null;
  manifestMetadata: Record<string, unknown>;
  attemptCount: number;
  downloadUrl: string | null;
};

type ExpectedCorrection = {
  sourceRowNumber: number;
  sourceUserId: string;
  title: string;
  description: string;
  trigger: string;
};

type CapturedExport = {
  body: Buffer;
  reportFingerprint: string;
  schemaVersion: string;
  suggestedFilename: string;
};

const enabled = process.env.PUSH_QUALITY_E2E_ENABLED === 'true';
const expectedBaseUrl = 'http://127.0.0.1:8080';
const repositoryRoot = resolve(process.cwd(), '..', '..', '..', '..');
const fixtureName = 'UI-E2E-EXPORT.csv';
const fixturePath = resolve(
  process.cwd(),
  'e2e-real',
  'push-quality',
  'fixtures',
  'v1',
  fixtureName,
);
const fixtureManifestPath = resolve(
  process.cwd(),
  'e2e-real',
  'push-quality',
  'fixtures',
  'v1',
  'manifest.json',
);
const passwordPath = resolve(
  repositoryRoot,
  '.secrets',
  'push-quality-e2e-user-a-password',
);
const runtimeManifestPath = resolve(
  repositoryRoot,
  '.codex-tmp',
  'push-quality-e2e-runtime.json',
);
const runtimeManifest = enabled
  ? JSON.parse(readFileSync(runtimeManifestPath, 'utf8')) as {
      schemaVersion: string;
      projects: Array<{ id: string; name: string; owner: string }>;
    }
  : null;
const projectId = runtimeManifest?.projects.find(
  project => project.name === 'PCQG E2E Project A',
)?.id ?? '';
const fixtureManifest = JSON.parse(
  readFileSync(fixtureManifestPath, 'utf8'),
) as {
  fixtures: Array<{
    id: string;
    sha256: string;
    rows: number;
    expected: {
      correctedSelections?: ExpectedCorrection[];
    };
  }>;
};
const fixtureContract = fixtureManifest.fixtures.find(
  fixture => fixture.id === 'UI-E2E-EXPORT',
);
const correction = fixtureContract?.expected.correctedSelections?.[0] ?? null;
const expectedSourceSha256 =
  '55c3bfc262c8b21ce478e787852bfefa141f3cd87bbdd618ddda5ffb94bf7751';

test.describe.configure({ mode: 'serial' });
test.skip(
  !enabled,
  'Set PUSH_QUALITY_E2E_ENABLED=true after provisioning the 8080 contour.',
);

test(
  'DOD-MVP-09 exports immutable source and one explicit corrected revision',
  async ({ page, baseURL }, testInfo) => {
    test.setTimeout(10 * 60_000);
    expect(baseURL).toBe(expectedBaseUrl);
    expect(runtimeManifest?.schemaVersion).toBe(
      'push-quality-e2e-runtime-v2',
    );
    expect(projectId).toMatch(/^[0-9a-f-]{36}$/i);
    expect(fixtureContract).toMatchObject({
      sha256: expectedSourceSha256,
      rows: 6,
    });
    expect(correction).toMatchObject({
      sourceRowNumber: 3,
      sourceUserId: 'export-003',
      trigger: 'EDITED_CONTENT',
    });
    const password = readFileSync(passwordPath, 'utf8').trim();
    expect(password.length).toBeGreaterThanOrEqual(40);
    const sourceBefore = readFileSync(fixturePath);
    expect(sha256(sourceBefore)).toBe(expectedSourceSha256);

    const diagnostics: string[] = [];
    const observedStatuses: RunStatus[] = [];
    const observedDetails: RowDetail[] = [];
    const observedExportStatuses: ExportStatus[] = [];
    let authenticated = false;
    let uploaded: RunStatus | null = null;
    let createdEvaluation: EvaluationCreated | null = null;
    let createdExport: CorrectedExportCreated | null = null;

    page.on('console', message => {
      if (message.type() === 'error' || message.type() === 'warning') {
        if (message.text().startsWith('Failed to load resource:')) return;
        diagnostics.push(`[console:${message.type()}] ${message.text()}`);
      }
    });
    page.on(
      'pageerror',
      error => diagnostics.push(`[pageerror] ${error.message}`),
    );
    page.on('requestfailed', request => {
      if (isExpectedPushTrendNavigationAbort(request)) return;
      diagnostics.push(
        `[requestfailed] ${request.method()} ${request.url()} `
        + `${request.failure()?.errorText ?? ''}`,
      );
    });
    page.on('response', async response => {
      const url = new URL(response.url());
      if (response.status() >= 400) {
        const expectedAnonymousProbe = !authenticated
          && response.status() === 401
          && url.pathname === '/api/v1/auth/me';
        if (!expectedAnonymousProbe) {
          diagnostics.push(
            `[http:${response.status()}] ${response.request().method()} `
            + `${url.pathname}`,
          );
        }
      }
      try {
        if (isRunStatusResponse(response)) {
          observedStatuses.push(await response.json() as RunStatus);
        } else if (isRowDetailResponse(response)) {
          observedDetails.push(await response.json() as RowDetail);
        } else if (isExportStatusResponse(response)) {
          observedExportStatuses.push(await response.json() as ExportStatus);
        }
      } catch (error) {
        diagnostics.push(`[response-json] ${url.pathname}: ${String(error)}`);
      }
    });

    try {
      await login(page, password);
      authenticated = true;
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
      await page.locator('input[type="file"]').setInputFiles(fixturePath);
      const uploadResponse = await uploadResponsePromise;
      expect(uploadResponse.status()).toBe(201);
      uploaded = await uploadResponse.json() as RunStatus;
      expect(uploaded).toMatchObject({
        projectId,
        status: 'UPLOADED',
        sourceSha256: expectedSourceSha256,
        processedRows: 0,
        totalRows: 6,
      });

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
          if (
            latest
            && ['FAILED', 'CANCELLED', 'PARTIAL'].includes(latest.status)
          ) {
            throw new Error(
              `Run ${latest.runId} reached ${latest.status}: `
              + `${latest.failureCode ?? 'NO_FAILURE_CODE'}`,
            );
          }
          return latest?.status;
        },
        { timeout: 240_000 },
      ).toBe('COMPLETED');
      const completed = observedStatuses.at(-1)!;
      expect(completed).toMatchObject({
        runId: uploaded.runId,
        status: 'COMPLETED',
        processedRows: 6,
        totalRows: 6,
        progress: 1,
        partialFailure: false,
        sourceSha256: expectedSourceSha256,
      });
      expect(completed.evaluatorPlan).not.toBeNull();
      expect(completed.evaluatorPlan?.profileVersion)
        .toBeGreaterThan(0);
      expect(completed.evaluatorPlan?.bindings).toHaveLength(1);
      expect(completed.evaluatorPlan?.bindings[0].taskType)
        .toBe('CONFIGURABLE_EVALUATOR_EXECUTE');
      const evaluationProfileVersion = completed.evaluatorPlan!.profileVersion;

      await expect(page.getByRole('heading', {
        name: 'Качество push-контента',
      })).toBeVisible({ timeout: 60_000 });
      const findingsTable = page.getByRole('table', {
        name: 'Результаты проверки push-сообщений',
      });
      await expect(findingsTable.getByRole('row')).toHaveCount(7);
      const correctionRow = findingsTable.locator('tbody tr')
        .nth(correction!.sourceRowNumber - 1);
      await correctionRow.getByRole('link', {
        name: 'Открыть оценку',
      }).click();

      await expect(page.getByRole('heading', {
        name: /^Строка #3/,
      })).toBeVisible({ timeout: 30_000 });
      const initialDetail = latestDetail(observedDetails);
      expect(initialDetail.rowNumber).toBe(correction!.sourceRowNumber);
      expect(initialDetail.trigger).not.toBe('EDITED_CONTENT');
      await expect(page.getByRole('button', {
        name: 'Подготовить исправленный CSV',
      })).toBeDisabled();

      await page.getByRole('button', {
        name: 'Изменить копию и оценить',
      }).click();
      await page.getByLabel('Заголовок исправленной копии')
        .fill(correction!.title);
      await page.getByLabel('Описание исправленной копии')
        .fill(correction!.description);
      await page.getByRole('radio', {
        name: /Не использовать семантический кеш/,
      }).click();
      await page.getByLabel('Причина изменения копии').fill(
        'DOD-MVP-09: точная ручная коррекция из versioned fixture manifest',
      );
      const evaluationResponsePromise = page.waitForResponse(response => (
        response.request().method() === 'POST'
        && response.url().endsWith(
          `/api/v1/push-evaluations/${uploaded!.runId}`
          + `/rows/${initialDetail.rowId}/evaluations`,
        )
      ));
      await page.getByRole('button', {
        name: 'Оценить ручную копию',
      }).click();
      const evaluationResponse = await evaluationResponsePromise;
      expect(evaluationResponse.status()).toBe(202);
      createdEvaluation =
        await evaluationResponse.json() as EvaluationCreated;
      expect(createdEvaluation).toMatchObject({
        sourceRunId: uploaded.runId,
        sourceRowId: initialDetail.rowId,
        parentRowEvaluationId: initialDetail.rowEvaluationId,
        revisionNumber: initialDetail.revisionNumber + 1,
        status: 'QUEUED',
      });
      expect(createdEvaluation.rowEvaluationId)
        .toMatch(/^[0-9a-f-]{36}$/i);
      await expect(page).toHaveURL(
        `${expectedBaseUrl}/ai-agent-testing/push-quality/${uploaded.runId}`
        + `/rows/${initialDetail.rowId}/evaluations/`
        + `${createdEvaluation.rowEvaluationId}`,
        { timeout: 30_000 },
      );
      await expect.poll(
        () => observedDetails.findLast(
          detail => detail.rowEvaluationId
            === createdEvaluation!.rowEvaluationId,
        )?.evaluationStatus,
        { timeout: 240_000 },
      ).toBe('COMPLETED');
      const editedDetail = observedDetails.findLast(
        detail => detail.rowEvaluationId
          === createdEvaluation!.rowEvaluationId,
      )!;
      expect(editedDetail).toMatchObject({
        runId: uploaded.runId,
        rowId: initialDetail.rowId,
        rowEvaluationId: createdEvaluation.rowEvaluationId,
        trigger: correction!.trigger,
        evaluationStatus: 'COMPLETED',
        sourceState: 'AVAILABLE',
        content: {
          title: correction!.title,
          description: correction!.description,
        },
      });
      expect(editedDetail.revisionHistory).toContainEqual(
        expect.objectContaining({
          rowEvaluationId: createdEvaluation.rowEvaluationId,
          parentRowEvaluationId: initialDetail.rowEvaluationId,
          trigger: 'EDITED_CONTENT',
          status: 'COMPLETED',
        }),
      );
      const comparison = page.getByLabel('Исходная и исправленная копия');
      await expect(comparison).toBeVisible();
      await expect(comparison.getByRole('heading', {
        name: correction!.title,
      })).toBeVisible();
      await expect(comparison.getByText(
        correction!.description,
        { exact: true },
      )).toBeVisible();

      const createExportResponsePromise = page.waitForResponse(response => (
        response.request().method() === 'POST'
        && response.url().endsWith(
          `/api/v1/push-evaluations/${uploaded!.runId}/exports`,
        )
      ));
      await page.getByRole('button', {
        name: 'Подготовить исправленный CSV',
      }).click();
      const createExportResponse = await createExportResponsePromise;
      expect(createExportResponse.status()).toBe(202);
      createdExport =
        await createExportResponse.json() as CorrectedExportCreated;
      expect(createdExport).toMatchObject({
        status: 'QUEUED',
      });
      expect(createdExport.exportId).toMatch(/^[0-9a-f-]{36}$/i);
      expect(createdExport.downloadUrl).toBe(
        `/api/v1/push-evaluations/${uploaded.runId}`
        + `/exports/${createdExport.exportId}/download`,
      );
      await expect.poll(
        () => observedExportStatuses.findLast(
          status => status.exportId === createdExport!.exportId,
        )?.status,
        { timeout: 120_000 },
      ).toBe('COMPLETED');
      const correctedStatus = observedExportStatuses.findLast(
        status => status.exportId === createdExport!.exportId,
      )!;
      expect(correctedStatus).toMatchObject({
        runId: uploaded.runId,
        exportType: 'CORRECTED_CSV',
        status: 'COMPLETED',
        rowCount: 6,
        failureCode: null,
        attemptCount: 1,
      });
      expect(correctedStatus.selectionFingerprint)
        .toMatch(/^[0-9a-f]{64}$/i);
      expect(correctedStatus.reportFingerprint)
        .toMatch(/^[0-9a-f]{64}$/i);
      expect(correctedStatus.artifactBytes).toBeGreaterThan(0);

      const correctedDownload = await captureExport(
        page,
        response => (
          response.request().method() === 'GET'
          && response.url().endsWith(
            `/api/v1/push-evaluations/${uploaded!.runId}`
            + `/exports/${createdExport!.exportId}/download`,
          )
        ),
        () => page.getByRole('button', {
          name: 'Скачать исправленный CSV',
        }).click(),
      );
      expect(correctedDownload.reportFingerprint)
        .toBe(correctedStatus.reportFingerprint);
      expect(correctedDownload.schemaVersion)
        .toBe('push-corrected-csv-v1');
      expect(correctedDownload.suggestedFilename)
        .toBe(`push-quality-${uploaded.runId}-corrected.csv`);

      const correctedRows = records(correctedDownload.body.toString('utf8'));
      expect(correctedRows).toHaveLength(6);
      const selected = correctedRows.find(
        row => row.user_id === correction!.sourceUserId,
      );
      expect(selected).toMatchObject({
        title: correction!.title,
        description: correction!.description,
        row_evaluation_id: createdEvaluation.rowEvaluationId,
      });
      expect(selected?.content_revision_id).toMatch(/^[0-9a-f-]{36}$/i);
      expect(correctedRows.filter(row => row.row_evaluation_id))
        .toHaveLength(1);
      expectVersionLineage(selected, evaluationProfileVersion);
      expectFormulaEscaping(correctedRows);

      await page.getByRole('link', { name: 'К аудиту' }).click();
      await expect(findingsTable).toBeVisible({ timeout: 60_000 });

      const annotated = await captureExport(
        page,
        response => {
          const url = new URL(response.url());
          return response.request().method() === 'GET'
            && url.pathname.endsWith(
              `/api/v1/push-evaluations/${uploaded!.runId}/export`,
            )
            && url.searchParams.get('format') === 'annotated_csv'
            && !url.searchParams.has('effectiveVerdict');
        },
        () => page.getByRole('button', {
          name: 'Скачать текущую выборку',
        }).click(),
      );
      expect(annotated.schemaVersion).toBe('push-annotated-csv-v1');
      expect(annotated.reportFingerprint).toMatch(/^[0-9a-f]{64}$/i);
      const annotatedRows = records(annotated.body.toString('utf8'));
      expect(annotatedRows).toHaveLength(6);
      expect(annotatedRows.find(
        row => row.user_id === correction!.sourceUserId,
      )).toMatchObject({
        title: 'Лучшая цена года',
        description: 'Скидка 70% действует только сегодня',
      });
      expectFormulaEscaping(annotatedRows);
      for (const row of annotatedRows) {
        expectVersionLineage(row, evaluationProfileVersion);
      }

      const blocked = await captureExport(
        page,
        response => {
          const url = new URL(response.url());
          return response.request().method() === 'GET'
            && url.pathname.endsWith(
              `/api/v1/push-evaluations/${uploaded!.runId}/export`,
            )
            && url.searchParams.get('effectiveVerdict') === 'BLOCK';
        },
        () => page.getByRole('button', {
          name: 'Только заблокированные',
        }).click(),
      );
      const blockedRows = records(blocked.body.toString('utf8'));
      expect(blockedRows.length).toBeGreaterThan(0);
      expect(blockedRows.length).toBeLessThan(6);
      expect(blockedRows.every(
        row => row.effective_verdict === 'BLOCK',
      )).toBe(true);

      const structured = await captureExport(
        page,
        response => new URL(response.url()).pathname.endsWith(
          `/api/v1/push-evaluations/${uploaded!.runId}`
          + '/export/structured-remediations',
        ),
        () => page.getByRole('button', {
          name: 'Полный план исправлений (JSON)',
        }).click(),
      );
      expect(structured.schemaVersion)
        .toBe('push-structured-remediation-json-v1');
      const structuredJson = JSON.parse(
        structured.body.toString('utf8'),
      ) as {
        schemaVersion: string;
        manifestSchemaVersion: string;
        reportFingerprint: string;
        run: {
          runId: string;
          projectId: string;
          sourceSha256: string;
          evaluationProfileVersion: number;
          selectedRowCount: number;
        };
        rows: Array<Record<string, unknown>>;
        rowCount: number;
        generatedRewriteAvailable: boolean;
      };
      expect(structuredJson).toMatchObject({
        reportFingerprint: structured.reportFingerprint,
        run: {
          runId: uploaded.runId,
          projectId,
          sourceSha256: expectedSourceSha256,
          evaluationProfileVersion,
          selectedRowCount: 6,
        },
        rowCount: 6,
        generatedRewriteAvailable: false,
      });
      expect(structuredJson.rows).toHaveLength(6);
      expect(structuredJson.rows.every(
        row => typeof row.modelFingerprint === 'string'
          && /^[0-9a-f]{64}$/i.test(row.modelFingerprint),
      )).toBe(true);
      expect(structuredJson.rows.every(
        row => Array.isArray(row.evaluatorResults)
          && row.evaluatorResults.length === 1,
      )).toBe(true);

      const summary = await captureExport(
        page,
        response => new URL(response.url()).pathname.endsWith(
          `/api/v1/push-evaluations/${uploaded!.runId}/export/summary`,
        ),
        () => page.getByRole('button', {
          name: 'Текстовый отчёт',
        }).click(),
      );
      const summaryText = summary.body.toString('utf8');
      expect(summaryText).toContain('Отчёт по качеству push-контента');
      expect(summaryText).toContain(
        `reportFingerprint: ${summary.reportFingerprint}`,
      );
      expect(summaryText).toContain(`runId: ${uploaded.runId}`);
      expect(summaryText).toContain('rows: 6');
      expect(summaryText).toContain('generatedRewriteAvailable: false');

      expect(sha256(readFileSync(fixturePath))).toBe(expectedSourceSha256);
      expect(observedStatuses.at(-1)?.sourceSha256)
        .toBe(expectedSourceSha256);
      expect(diagnostics).toEqual([]);
      await attachEvidence(testInfo, {
        completed,
        initialRowEvaluationId: initialDetail.rowEvaluationId,
        editedRowEvaluationId: createdEvaluation.rowEvaluationId,
        correctedExportId: createdExport.exportId,
        correctedStatus,
        fingerprints: {
          annotated: annotated.reportFingerprint,
          blocked: blocked.reportFingerprint,
          structured: structured.reportFingerprint,
          summary: summary.reportFingerprint,
          corrected: correctedDownload.reportFingerprint,
        },
        artifactSha256: {
          annotated: sha256(annotated.body),
          blocked: sha256(blocked.body),
          structured: sha256(structured.body),
          summary: sha256(summary.body),
          corrected: sha256(correctedDownload.body),
          sourceBefore: sha256(sourceBefore),
          sourceAfter: sha256(readFileSync(fixturePath)),
        },
        rowCounts: {
          annotated: annotatedRows.length,
          blocked: blockedRows.length,
          structured: structuredJson.rowCount,
          corrected: correctedRows.length,
        },
        diagnostics,
      });
    } catch (error) {
      await page.screenshot({
        path: testInfo.outputPath('dod-mvp-09-failure.png'),
        fullPage: true,
      }).catch(() => undefined);
      await attachEvidence(testInfo, {
        completed: observedStatuses.at(-1) ?? uploaded,
        createdEvaluation,
        createdExport,
        latestExportStatus: observedExportStatuses.at(-1) ?? null,
        diagnostics,
      });
      throw error;
    }
  },
);

async function login(page: Page, password: string): Promise<void> {
  await page.goto('/login?returnTo=%2Fai-agent-testing%2Fpush-quality');
  await page.getByLabel('Логин').fill('pcqg-e2e-user-a');
  await page.getByRole('textbox', { name: 'Пароль' }).fill(password);
  await page.getByRole('button', { name: 'Войти' }).click();
  await expect(page).toHaveURL(
    `${expectedBaseUrl}/ai-agent-testing/push-quality`,
    { timeout: 90_000 },
  );
  await expect(page.getByRole('heading', {
    name: 'Аудит push-контента',
  })).toBeVisible();
}

async function captureExport(
  page: Page,
  predicate: (response: Response) => boolean,
  click: () => Promise<unknown>,
): Promise<CapturedExport> {
  const responsePromise = page.waitForResponse(
    response => response.status() === 200 && predicate(response),
    { timeout: 120_000 },
  );
  const downloadPromise = page.waitForEvent('download', {
    timeout: 120_000,
  });
  await click();
  const [response, download] = await Promise.all([
    responsePromise,
    downloadPromise,
  ]);
  const reportFingerprint =
    response.headers()['x-push-report-fingerprint'] ?? '';
  const schemaVersion = response.headers()['x-csv-schema-version']
    ?? response.headers()['x-export-schema-version']
    ?? '';
  expect(reportFingerprint).toMatch(/^[0-9a-f]{64}$/i);
  expect(schemaVersion).toMatch(/\S/);
  expect(await download.failure()).toBeNull();
  const downloadPath = await download.path();
  expect(downloadPath).not.toBeNull();
  return {
    body: readFileSync(downloadPath!),
    reportFingerprint,
    schemaVersion,
    suggestedFilename: download.suggestedFilename(),
  };
}

function records(csv: string): Array<Record<string, string>> {
  const rows: string[][] = [];
  let row: string[] = [];
  let field = '';
  let quoted = false;
  for (let index = 0; index < csv.length; index += 1) {
    const character = csv[index];
    if (quoted) {
      if (character === '"' && csv[index + 1] === '"') {
        field += '"';
        index += 1;
      } else if (character === '"') {
        quoted = false;
      } else {
        field += character;
      }
    } else if (character === '"') {
      quoted = true;
    } else if (character === ',') {
      row.push(field);
      field = '';
    } else if (character === '\n') {
      row.push(field.replace(/\r$/, ''));
      rows.push(row);
      row = [];
      field = '';
    } else {
      field += character;
    }
  }
  if (field.length > 0 || row.length > 0) {
    row.push(field.replace(/\r$/, ''));
    rows.push(row);
  }
  const [header, ...data] = rows.filter(
    values => values.some(value => value.length > 0),
  );
  if (!header) return [];
  return data.map(values => Object.fromEntries(
    header.map((name, index) => [name, values[index] ?? '']),
  ));
}

function expectFormulaEscaping(rows: Array<Record<string, string>>): void {
  expect(rows.find(row => row.user_id === 'export-004')).toMatchObject({
    title: "'=2+2",
    description: "'+Откройте приложение",
  });
  expect(rows.find(row => row.user_id === 'export-005')).toMatchObject({
    title: "'-10% сегодня",
    description: "'@выберите товар",
  });
}

function expectVersionLineage(
  row: Record<string, string> | undefined,
  evaluationProfileVersion: number,
): void {
  expect(row).toBeDefined();
  expect(row?.evaluation_profile_version)
    .toBe(String(evaluationProfileVersion));
  expect(row?.model_capability_profile_version).toMatch(/\S/);
  expect(row?.model_fingerprint).toMatch(/^[0-9a-f]{64}$/i);
  expect(row?.recommendation_policy_version).toMatch(/\S/);
}

function latestDetail(details: RowDetail[]): RowDetail {
  const detail = details.at(-1);
  if (!detail) throw new Error('Row detail response was not observed');
  return detail;
}

function isRunStatusResponse(response: Response): boolean {
  if (response.status() !== 200) return false;
  const url = new URL(response.url());
  return /^\/api\/v1\/push-evaluations\/[0-9a-f-]{36}$/i.test(url.pathname);
}

function isRowDetailResponse(response: Response): boolean {
  if (response.status() !== 200) return false;
  const path = new URL(response.url()).pathname;
  return /^\/api\/v1\/push-evaluations\/[0-9a-f-]{36}\/rows\/[0-9a-f-]{36}(?:\/evaluations\/[0-9a-f-]{36})?$/i
    .test(path);
}

function isExportStatusResponse(response: Response): boolean {
  if (response.status() !== 200) return false;
  return /^\/api\/v1\/push-evaluations\/[0-9a-f-]{36}\/exports\/[0-9a-f-]{36}$/i
    .test(new URL(response.url()).pathname);
}

function sha256(value: Buffer): string {
  return createHash('sha256').update(value).digest('hex');
}

async function attachEvidence(
  testInfo: TestInfo,
  evidence: Record<string, unknown>,
) {
  await testInfo.attach('dod-mvp-09-evidence', {
    contentType: 'application/json',
    body: Buffer.from(JSON.stringify({
      expectedBaseUrl,
      fixture: fixtureName,
      expectedSourceSha256,
      correction,
      ...evidence,
    }, null, 2), 'utf8'),
  });
}
