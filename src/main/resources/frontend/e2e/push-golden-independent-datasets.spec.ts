import AxeBuilder from '@axe-core/playwright';
import { expect, test, type Page, type TestInfo } from '@playwright/test';
import { installAuthenticatedSessionMock } from './fixtures/auth-session-mock';

const PROJECT_ID = '76940000-0000-4000-8000-000000000001';
const PROFILE_ID = '76940000-0000-4000-8000-000000000002';
const PUBLICATION_ID = '76940000-0000-4000-8000-000000000003';
const PROGRAM_ID = '76940000-0000-4000-8000-000000000004';
const DATASET_A_ID = '76940000-0000-4000-8000-000000000101';
const DATASET_B_ID = '76940000-0000-4000-8000-000000000102';
const DATASET_A_CODE = 'TOV_MESSAGE_SPECIFICITY';
const DATASET_B_CODE = 'TOV_HUMOR_SAFETY';
const CANDIDATE_ID = '76940000-0000-4000-8000-000000000201';
const PUBLISHED_DATASET_ID = '76940000-0000-4000-8000-000000000202';
const REVISION_ID = '76940000-0000-4000-8000-000000000203';
const REPLAY_COMPARISON_ID = '76940000-0000-4000-8000-000000000206';
const PRODUCTION_REVISION_ID = '76940000-0000-4000-8000-000000000207';
const TARGET_COUNT = 60;

const jsonHeaders = {
  'cache-control': 'no-store',
  'content-type': 'application/json; charset=utf-8',
};

const hash = (character: string): string => character.repeat(64);
const datasetId = (index: number): string => (
  `76940000-0000-4000-8000-${String(100 + index).padStart(12, '0')}`
);
const versionId = (index: number): string => (
  `76940000-0000-4000-9000-${String(index).padStart(12, '0')}`
);
const evaluatorCode = (index: number): string => {
  if (index === 1) return DATASET_A_CODE;
  if (index === 2) return DATASET_B_CODE;
  return `TOV_INDEPENDENT_CHECK_${String(index).padStart(2, '0')}`;
};

const evaluator = (index: number) => ({
  evaluatorCode: evaluatorCode(index),
  label: `Независимая LLM-проверка ${String(index).padStart(2, '0')}`,
  familyCode: index % 2 === 0 ? 'STYLE' : 'COMPOSITION',
  currentVersionId: versionId(index),
  currentVersionNumber: 5,
  productionVersionId: versionId(index),
  productionVersionNumber: 5,
  contentDigest: hash('a'),
  promptDigest: hash('b'),
  missingContextOutcome: 'NOT_APPLICABLE',
  profileBinding: {
    evaluatorCode: evaluatorCode(index),
    evaluatorVersionId: versionId(index),
  },
  profileBindingExact: true,
  publishedPolicyAvailable: true,
  existingAdjudicatedItems: 0,
  plannedTargetItems: 120,
  requiredNewItems: 120,
  systemRiskRecommendation: 'BALANCED',
});

const baseDataset = (index: number) => ({
  id: datasetId(index),
  programId: PROGRAM_ID,
  evaluatorPlanId: `76940000-0000-4000-a000-${String(index).padStart(12, '0')}`,
  projectId: PROJECT_ID,
  evaluatorCode: evaluatorCode(index),
  anchorEvaluatorVersionId: versionId(index),
  anchorEvaluatorVersionNumber: 5,
  oracleContractHash: hash('c'),
  compatibilityPolicyHash: hash('d'),
  status: 'DRAFT',
  sourceCutoffAt: null,
  participantCount: 0,
  sourceItemCount: 0,
  currentWaveNumber: 0,
  requiredTarget: 120,
  maximumTarget: 600,
  labeledCount: 0,
  overlapStatus: 'PENDING',
  pendingOverlapCount: 0,
  readinessHash: null,
  contaminationStatus: 'UNKNOWN',
  publishedDatasetId: null,
  publishedRevisionId: null,
  publishedReleaseHash: null,
  aggregateRevision: 1,
  updatedAt: '2026-09-06T09:00:00Z',
});

const datasetB = () => ({
  ...baseDataset(2),
  status: 'INSUFFICIENT_EVIDENCE',
  participantCount: 5,
  sourceItemCount: 60,
  currentWaveNumber: 1,
  labeledCount: 60,
  overlapStatus: 'PASS',
  readinessHash: hash('e'),
  contaminationStatus: 'CLEAN',
  aggregateRevision: 6,
});

type WriteRecord = {
  path: string;
  body: string | null;
  ifMatch: string | undefined;
  idempotencyKey: string | undefined;
};

const installGoldenMocks = async (page: Page): Promise<{
  writes: WriteRecord[];
  datasetBSnapshots: string[];
}> => {
  let candidateCreated = false;
  let published = false;
  const writes: WriteRecord[] = [];
  const datasetBSnapshots: string[] = [];

  const registry = () => {
    const a = {
      ...baseDataset(1),
      status: published ? 'PUBLISHED' : 'READY_TO_PUBLISH',
      participantCount: 5,
      sourceItemCount: 120,
      currentWaveNumber: 1,
      labeledCount: 120,
      overlapStatus: 'PASS',
      readinessHash: hash('f'),
      contaminationStatus: 'CLEAN',
      publishedDatasetId: published ? PUBLISHED_DATASET_ID : null,
      publishedRevisionId: published ? REVISION_ID : null,
      publishedReleaseHash: published ? hash('9') : null,
      aggregateRevision: published ? 9 : candidateCreated ? 8 : 7,
    };
    const b = datasetB();
    datasetBSnapshots.push(JSON.stringify(b));
    return {
      progress: {
        projectId: PROJECT_ID,
        programId: PROGRAM_ID,
        published: published ? 1 : 0,
        ready: published ? 0 : 1,
        blocked: 1,
        inProgress: TARGET_COUNT - 2,
        total: TARGET_COUNT,
        allPublished: false,
      },
      datasets: [a, b, ...Array.from({ length: TARGET_COUNT - 2 }, (_, offset) => (
        baseDataset(offset + 3)
      ))],
    };
  };

  const releaseStatus = () => ({
    goldenDatasetId: DATASET_A_ID,
    programId: PROGRAM_ID,
    projectId: PROJECT_ID,
    evaluatorCode: DATASET_A_CODE,
    anchorEvaluatorVersionId: versionId(1),
    anchorEvaluatorVersionNumber: 5,
    status: published ? 'PUBLISHED' : 'READY_TO_PUBLISH',
    aggregateRevision: published ? 9 : candidateCreated ? 8 : 7,
    itemCount: 120,
    registryHash: hash('1'),
    sourceManifestHash: hash('2'),
    readinessHash: hash('f'),
    contaminationStatus: 'CLEAN',
    attestationId: '76940000-0000-4000-8000-000000000204',
    attestationHash: hash('4'),
    oracleContractHash: hash('c'),
    compatibilityPolicyHash: hash('d'),
    candidateId: candidateCreated ? CANDIDATE_ID : null,
    datasetId: candidateCreated ? PUBLISHED_DATASET_ID : null,
    revisionId: candidateCreated ? REVISION_ID : null,
    revisionContentHash: candidateCreated ? hash('7') : null,
    oracleManifestHash: candidateCreated ? hash('8') : null,
    releaseHash: candidateCreated ? hash('9') : null,
    replayComparisonId: published ? REPLAY_COMPARISON_ID : null,
    replayProductionRevisionId: published ? PRODUCTION_REVISION_ID : null,
    replayComparisonType: published ? 'INITIAL_BASELINE' : null,
    replayRecommendation: published ? 'INITIAL_BASELINE_READY' : null,
    replayContentHash: published ? hash('a') : null,
    replayMetricSnapshotHash: published ? hash('b') : null,
    replayEvidenceHash: published ? hash('c') : null,
    qaLeadVerdict: published ? 'APPROVED' : null,
    qaLeadRationale: published
      ? 'QA-лид подтвердил provenance и независимость набора A.'
      : null,
    decidedAt: published ? '2026-09-06T09:20:00Z' : null,
    publishedAt: published ? '2026-09-06T09:20:00Z' : null,
  });

  await page.route('**/api/v1/**', async route => {
    const request = route.request();
    const url = new URL(request.url());
    const { pathname } = url;
    const method = request.method();
    const respond = (body: unknown, status = 200) => route.fulfill({
      status,
      headers: jsonHeaders,
      body: JSON.stringify(body),
    });

    if (pathname === '/api/v1/push-quality/projects' && method === 'GET') {
      await respond([{
        id: PROJECT_ID,
        name: 'Golden isolation E2E',
        status: 'ACTIVE',
        totalTestCases: 0,
        activeTestCases: 0,
        draftTestCases: 0,
        createdBy: 'golden-e2e',
        createdAt: '2026-09-06T08:00:00Z',
        updatedAt: '2026-09-06T08:00:00Z',
      }]);
      return;
    }
    if (pathname.endsWith('/push-evaluation-profiles') && method === 'GET') {
      await respond([{
        id: PROFILE_ID,
        profileFamilyId: PROFILE_ID,
        name: `Golden ${TARGET_COUNT}/${TARGET_COUNT}`,
        version: 1,
        defaultProfile: true,
        aiMode: 'ADVISORY',
      }]);
      return;
    }
    if (pathname.endsWith('/evaluator-publication') && method === 'GET') {
      await respond({
        id: PUBLICATION_ID,
        publication: {
          publicationVersion: 'push-evaluator-profile-v1-publication-v1',
          projectId: PROJECT_ID,
          profileId: PROFILE_ID,
          profileVersion: 1,
          bindings: Array.from({ length: TARGET_COUNT }, (_, index) => ({
            evaluatorCode: evaluatorCode(index + 1),
            evaluatorVersionId: versionId(index + 1),
          })),
          executionPlanDigest: hash('6'),
          publishedAt: '2026-09-06T08:10:00Z',
        },
        publishedBy: 'golden-e2e',
        persistedAt: '2026-09-06T08:10:00Z',
      });
      return;
    }
    if (pathname.endsWith('/golden-programs/preflight') && method === 'GET') {
      await respond({
        status: 'READY_TO_CREATE',
        draftStatus: 'READY_TO_CREATE',
        generatedAt: '2026-09-06T09:00:00Z',
        profile: {
          id: PUBLICATION_ID,
          projectId: PROJECT_ID,
          profileId: PROFILE_ID,
          profileVersion: 1,
          executionPlanDigest: hash('6'),
          bindingCount: TARGET_COUNT,
          bindings: [],
          publishedAt: '2026-09-06T08:10:00Z',
        },
        activeCatalogDigest: hash('5'),
        activeLlmEvaluatorCount: TARGET_COUNT,
        exactProfileBindingCount: TARGET_COUNT,
        publishedPolicyCount: TARGET_COUNT,
        samplePolicy: {
          initialTargetPerEvaluator: 120,
          targetIncrement: 60,
          maximumTargetPerEvaluator: 600,
          minimumOraclePositive: 60,
          minimumOracleNegative: 60,
          minimumSliceSize: 20,
          minimumAgreementAlpha: 0.8,
          maximumAgreementCiHalfWidth: 0.05,
        },
        participants: {
          activeHumanMembers: 8,
          annotators: 3,
          adjudicators: 2,
          qaLeads: 1,
          goldenCurators: 2,
          distinctWorkflowTeamAvailable: true,
          independentCuratorAvailable: true,
        },
        existingEvidence: {
          heldOutRevisions: published ? 1 : 0,
          cleanHeldOutRevisions: published ? 1 : 0,
          evaluatorCodesWithHeldOutOracle: published ? 1 : 0,
          latestProgramId: PROGRAM_ID,
          latestProgramStatus: 'DRAFT',
          latestProgramSourceItems: 180,
          latestProgramUpdatedAt: '2026-09-06T09:00:00Z',
        },
        evaluators: Array.from(
          { length: TARGET_COUNT },
          (_, index) => evaluator(index + 1),
        ),
        blockers: [],
        draftBlockers: [],
      });
      return;
    }
    if (pathname.endsWith('/evaluator-quality/capabilities') && method === 'GET') {
      await respond({
        canViewOracleRows: false,
        canCreateComparison: false,
        canCancelOrRetry: false,
        canDecide: true,
        canOverride: false,
        canPinBaseline: false,
        canAnnotate: true,
        canAdjudicate: true,
        canCurateGolden: true,
        earlyUiEnabled: true,
        fixtureModeAllowed: false,
        readModelEnabled: true,
        commandsEnabled: true,
        canonicalRoutesEnabled: true,
        reasonCodes: [],
      });
      return;
    }
    if (pathname.endsWith('/push-quality/golden-datasets') && method === 'GET') {
      await respond(registry());
      return;
    }
    if (pathname.endsWith(`/push-quality/datasets/${DATASET_A_ID}`)
      && method === 'GET') {
      await respond({ code: 'PUSH_DATASET_NOT_FOUND' }, 404);
      return;
    }
    if (pathname.endsWith(`/push-quality/datasets/${DATASET_B_ID}`)
      && method === 'GET') {
      await respond({ code: 'PUSH_DATASET_NOT_FOUND' }, 404);
      return;
    }
    if (pathname.endsWith(`/push-quality/golden-datasets/${DATASET_A_ID}`)
      && method === 'GET') {
      await respond(registry().datasets[0]);
      return;
    }
    if (pathname.endsWith(`/push-quality/golden-datasets/${DATASET_B_ID}`)
      && method === 'GET') {
      await respond(registry().datasets[1]);
      return;
    }
    if (pathname.endsWith(`/push-quality/datasets/${PUBLISHED_DATASET_ID}`)
      && method === 'GET') {
      await respond({
        id: PUBLISHED_DATASET_ID,
        projectId: PROJECT_ID,
        name: `Golden-набор · ${DATASET_A_CODE}`,
        description: 'Опубликованный контрольный набор',
        purpose: 'HELD_OUT',
        status: 'ACTIVE',
        revision: 1,
        itemCount: 120,
        labeledItemCount: 120,
        createdAt: '2026-09-06T09:20:00Z',
        updatedAt: '2026-09-06T09:20:00Z',
      });
      return;
    }
    if (pathname.endsWith(`/push-quality/datasets/${PUBLISHED_DATASET_ID}/items`)
      && method === 'GET') {
      await respond([]);
      return;
    }
    if (pathname.endsWith(`/golden-datasets/${DATASET_A_ID}/release-status`)
      && method === 'GET') {
      await respond(releaseStatus());
      return;
    }
    if (pathname.endsWith(`/golden-datasets/${DATASET_A_ID}/release-candidates`)
      && method === 'POST') {
      writes.push({
        path: pathname,
        body: request.postData(),
        ifMatch: request.headers()['if-match'],
        idempotencyKey: request.headers()['idempotency-key'],
      });
      candidateCreated = true;
      await respond({
        candidateId: CANDIDATE_ID,
        goldenDatasetId: DATASET_A_ID,
        projectId: PROJECT_ID,
        evaluatorCode: DATASET_A_CODE,
        anchorEvaluatorVersionId: versionId(1),
        datasetId: PUBLISHED_DATASET_ID,
        revisionId: REVISION_ID,
        status: 'PENDING_QA_DECISION',
        itemCount: 120,
        revisionContentHash: hash('7'),
        oracleManifestHash: hash('8'),
        releaseHash: hash('9'),
        datasetRevision: 8,
        materializedAt: '2026-09-06T09:15:00Z',
        idempotentReplay: false,
      });
      return;
    }
    if (pathname.endsWith(
      `/golden-datasets/${DATASET_A_ID}/release-candidates/${CANDIDATE_ID}/decision`,
    ) && method === 'POST') {
      writes.push({
        path: pathname,
        body: request.postData(),
        ifMatch: request.headers()['if-match'],
        idempotencyKey: request.headers()['idempotency-key'],
      });
      published = true;
      await respond({
        decisionId: '76940000-0000-4000-8000-000000000205',
        candidateId: CANDIDATE_ID,
        goldenDatasetId: DATASET_A_ID,
        projectId: PROJECT_ID,
        evaluatorCode: DATASET_A_CODE,
        datasetId: PUBLISHED_DATASET_ID,
        revisionId: REVISION_ID,
        verdict: 'APPROVED',
        status: 'PUBLISHED',
        releaseHash: hash('9'),
        replayComparisonId: REPLAY_COMPARISON_ID,
        replayProductionRevisionId: PRODUCTION_REVISION_ID,
        replayComparisonType: 'INITIAL_BASELINE',
        replayRecommendation: 'INITIAL_BASELINE_READY',
        replayContentHash: hash('a'),
        replayMetricSnapshotHash: hash('b'),
        replayEvidenceHash: hash('c'),
        datasetRevision: 9,
        decidedAt: '2026-09-06T09:20:00Z',
        idempotentReplay: false,
      });
      return;
    }
    if (pathname.endsWith(`/golden-programs/${PROGRAM_ID}/release-status`)
      && method === 'GET') {
      await respond({
        programId: PROGRAM_ID,
        projectId: PROJECT_ID,
        status: 'DRAFT',
        aggregateRevision: 1,
        evaluatorCount: TARGET_COUNT,
        participantCount: 0,
        riskDecisionCount: 0,
        sourceItemCount: 0,
        pendingNearDuplicateCount: 0,
        overlapStatus: 'PENDING',
        contaminationStatus: 'UNKNOWN',
        contaminationAttestationId: null,
        contaminationAttestationStatus: null,
        selectedItemCount: 0,
        systemRecommendation: null,
        candidateId: null,
        datasetId: null,
        revisionId: null,
        releaseHash: null,
        qaLeadVerdict: null,
        decidedAt: null,
      });
      return;
    }

    await respond([]);
  });
  await installAuthenticatedSessionMock(page);
  return { writes, datasetBSnapshots };
};

const attachScreenshot = async (
  page: Page,
  testInfo: TestInfo,
  name: string,
): Promise<void> => {
  await testInfo.attach(name, {
    body: await page.screenshot(),
    contentType: 'image/png',
  });
};

test.describe('independent Golden datasets', () => {
  // The application entry intentionally exposes the complete route catalog.
  // A cold Windows/Vite dependency crawl can therefore consume most of the
  // global 30 s limit before this focused isolation scenario starts asserting.
  // Keep the larger budget local to this one heavy browser contract.
  test.describe.configure({ timeout: 180_000 });

  test('publishing dataset A leaves blocked dataset B byte-for-byte unchanged', async ({
    page,
  }, testInfo) => {
    const { writes, datasetBSnapshots } = await installGoldenMocks(page);
    await page.setViewportSize({ width: 1440, height: 900 });
    await page.goto(
      `/ai-agent-testing/push-quality/datasets?projectId=${PROJECT_ID}`,
    );

    const catalog = page.getByRole('table', { name: 'Датасеты проекта' });
    await expect(catalog).toBeVisible();
    await page.getByRole('searchbox', { name: 'Поиск датасетов' }).fill(DATASET_A_CODE);
    const datasetARow = catalog.locator(
      `[role="row"][data-row-id="${DATASET_A_ID}"]`,
    );
    await datasetARow.getByRole('link', {
      name: `Golden-набор · ${DATASET_A_CODE}`,
    }).click();
    await page.getByRole('tablist', { name: 'Разделы датасета' })
      .getByRole('tab', { name: 'Жизненный цикл' }).click();
    await expect(page.getByRole('heading', {
      name: `Создать HELD_OUT · ${DATASET_A_CODE}`,
    })).toBeVisible();
    await page.getByRole('checkbox', {
      name: new RegExp(`materialize только dataset ${DATASET_A_CODE}`),
    }).check();
    await page.getByRole('button', { name: 'Создать HELD_OUT-кандидат' }).click();

    await expect(page.getByRole('heading', {
      name: `Решение QA-лида · ${DATASET_A_CODE}`,
    })).toBeVisible();
    await page.getByRole('textbox', {
      name: /UUID завершённого точного повтора/,
    }).fill(REPLAY_COMPARISON_ID);
    await page.getByRole('textbox', {
      name: 'Обоснование решения QA-лида',
    }).fill('QA-лид подтвердил provenance и независимость набора A.');
    await page.getByRole('checkbox', {
      name: new RegExp(`QA-решение только по dataset ${DATASET_A_CODE}`),
    }).check();
    await page.getByRole('button', { name: 'Одобрить этот dataset' }).click();

    await expect(page.getByText(
      `${DATASET_A_CODE}: HELD_OUT/CLEAN опубликован`,
      { exact: true },
    )).toBeVisible();
    await page.goto(`/ai-agent-testing/push-quality/datasets?projectId=${PROJECT_ID}`);
    await page.reload();
    await page.getByRole('searchbox', { name: 'Поиск датасетов' }).fill(DATASET_B_CODE);
    const refreshedCatalog = page.getByRole('table', { name: 'Датасеты проекта' });
    const datasetBRow = refreshedCatalog.locator(
      `[role="row"][data-row-id="${DATASET_B_ID}"]`,
    );
    await expect(datasetBRow).toContainText('Недостаточно данных');
    await expect(datasetBRow).toContainText('60 / 60');
    await expect(datasetBRow).toContainText('r6');

    await datasetBRow.getByRole('link', {
      name: `Golden-набор · ${DATASET_B_CODE}`,
    }).click();
    await expect(page.getByText('Недостаточно данных', { exact: true })).toBeVisible();
    await page.getByRole('tablist', { name: 'Разделы датасета' })
      .getByRole('tab', { name: 'Жизненный цикл' }).click();
    await expect(page.getByText('Готовность ниже зафиксированного порога.'))
      .toBeVisible();
    await expect(page.getByRole('heading', {
      name: new RegExp(`HELD_OUT.*${DATASET_B_CODE}`),
    })).toHaveCount(0);

    expect(writes).toHaveLength(2);
    expect(writes.map(write => write.path)).toEqual([
      `/api/v1/projects/${PROJECT_ID}/push-quality/golden-datasets/${DATASET_A_ID}/release-candidates`,
      `/api/v1/projects/${PROJECT_ID}/push-quality/golden-datasets/${DATASET_A_ID}/release-candidates/${CANDIDATE_ID}/decision`,
    ]);
    expect(writes.map(write => write.ifMatch)).toEqual(['"7"', '"8"']);
    expect(writes.every(write => Boolean(write.idempotencyKey))).toBe(true);
    const writeEnvelope = JSON.stringify(writes);
    expect(writeEnvelope).not.toContain(DATASET_B_ID);
    expect(writeEnvelope).not.toContain(DATASET_B_CODE);
    expect(writeEnvelope).not.toMatch(/sourceRows|oracleRows|sourcePayload|oraclePayload/i);
    expect(new Set(datasetBSnapshots).size).toBe(1);

    const accessibility = await new AxeBuilder({ page })
      .withTags(['wcag2a', 'wcag2aa'])
      .analyze();
    expect(accessibility.violations.filter(violation => (
      violation.impact === 'critical' || violation.impact === 'serious'
    ))).toEqual([]);
    await attachScreenshot(page, testInfo, 'dataset-a-published-dataset-b-blocked');

    await page.setViewportSize({ width: 390, height: 844 });
    await expect(page.locator(`[data-golden-dataset-lifecycle="${DATASET_B_ID}"]`))
      .toBeVisible();
    const overflow = await page.evaluate(() => (
      document.documentElement.scrollWidth - window.innerWidth
    ));
    expect(overflow).toBeLessThanOrEqual(1);
    await attachScreenshot(page, testInfo, 'dataset-isolation-mobile');
  });
});
