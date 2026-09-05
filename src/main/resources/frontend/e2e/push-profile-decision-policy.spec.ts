import { expect, test, type Page } from '@playwright/test';

const PROJECT_ID = '71000000-0000-4000-8000-000000000001';
const DRAFT_ID = '72000000-0000-4000-8000-000000000001';
const FAMILY_ID = '73000000-0000-4000-8000-000000000001';
const OLD_CORE_VERSION = '74000000-0000-4000-8000-000000000001';
const NEW_CORE_VERSION = '74000000-0000-4000-8000-000000000002';
const BENEFIT_VERSION = '75000000-0000-4000-8000-000000000001';
const LANGUAGE_VERSION = '76000000-0000-4000-8000-000000000001';

const headers = {
  'cache-control': 'no-store',
  'content-type': 'application/json; charset=utf-8',
};

const evaluator = (
  evaluatorCode: string,
  label: string,
  familyCode: string,
  evaluatorVersionId: string,
) => ({
  evaluatorCode,
  familyCode,
  label,
  description: `${label}: mocked policy evaluator`,
  mechanisms: ['SEMANTIC'],
  resultContract: {
    valueKind: 'CONTINUOUS',
    direction: 'HIGHER_IS_BETTER',
    categories: [],
    specialStates: ['NOT_APPLICABLE', 'FAILED'],
    outcomeMapping: 'CONTINUOUS_0_1',
    evidenceRequired: true,
    reasoningStored: false,
  },
  authority: 'DECISION_ELIGIBLE',
  applicability: 'ALWAYS',
  missingContextOutcome: 'NO_CONTEXT_REQUIRED',
  severity: 'MEDIUM',
  referenceRequired: false,
  requiredReferenceTypes: [],
  versionRef: {
    policyId: 'push-tov-policy-ru',
    policyVersion: `policy-${evaluatorVersionId.slice(-4)}`,
    policyDigest: 'a'.repeat(64),
    evaluatorCode,
    evaluatorVersionId,
    definitionDigest: 'b'.repeat(64),
  },
  maintainer: 'EDITORIAL_POLICY_OWNER',
  sourceStatus: 'RULE_MAPPED',
  usageSummary: {
    available: true,
    publishedProfileCount: 0,
    activeDraftCount: 1,
    defaultProfileCount: 0,
    historicalPublishedProfileCount: 0,
    resolutionMode: 'EXACT_VERSION',
    reasonCode: 'AVAILABLE',
  },
  actions: [],
});

const coreEvaluator = evaluator(
  'TOV_PART_COHERENCE',
  'Связность частей',
  'TEXT_COMPOSITION',
  NEW_CORE_VERSION,
);
const benefitEvaluator = evaluator(
  'TOV_USER_BENEFIT',
  'Пользовательская выгода',
  'VALUE_PROPOSITION',
  BENEFIT_VERSION,
);
const languageEvaluator = evaluator(
  'TOV_RUSSIAN_SYNTAX',
  'Русский синтаксис',
  'RUSSIAN_LANGUAGE',
  LANGUAGE_VERSION,
);

const form = {
  schemaVersion: 'push-evaluation-profile-v1',
  name: 'Decision policy contract',
  description: 'Mocked browser contract for policy-owned verdict',
  preset: 'RECOMMENDED',
  evaluatorBindings: [
    { evaluatorCode: coreEvaluator.evaluatorCode, evaluatorVersionId: OLD_CORE_VERSION },
    { evaluatorCode: benefitEvaluator.evaluatorCode, evaluatorVersionId: BENEFIT_VERSION },
    { evaluatorCode: languageEvaluator.evaluatorCode, evaluatorVersionId: LANGUAGE_VERSION },
  ],
  scoreFormula: {
    schemaVersion: 'push-profile-score-formula-v2',
    reducer: 'WEIGHTED_MEAN',
    groups: [
      { groupId: 'QUALITY', label: 'Качество', weight: 70, order: 0 },
      { groupId: 'LANGUAGE', label: 'Язык', weight: 30, order: 1 },
    ],
    evaluatorWeights: [
      { evaluatorCode: coreEvaluator.evaluatorCode, evaluatorVersionId: OLD_CORE_VERSION, groupId: 'QUALITY', weight: 60 },
      { evaluatorCode: benefitEvaluator.evaluatorCode, evaluatorVersionId: BENEFIT_VERSION, groupId: 'QUALITY', weight: 40 },
      { evaluatorCode: languageEvaluator.evaluatorCode, evaluatorVersionId: LANGUAGE_VERSION, groupId: 'LANGUAGE', weight: 100 },
    ],
    missingResultPolicy: 'EXCLUDE_WITH_COVERAGE',
    minimumCoverage: 0.9,
    displayBands: [
      { bandCode: 'LOW', label: 'Низкое качество', lowerInclusive: 0, upperExclusive: 0.5, colorToken: 'danger' },
      { bandCode: 'MEDIUM', label: 'Требует внимания', lowerInclusive: 0.5, upperExclusive: 0.8, colorToken: 'warning' },
      { bandCode: 'HIGH', label: 'Высокое качество', lowerInclusive: 0.8, upperExclusive: 1, colorToken: 'success' },
    ],
    roundingPolicy: { mode: 'HALF_UP', displayScale: 1 },
  },
  decisionPolicy: {
    schemaVersion: 'push-score-decision-policy-v1',
    rowVerdictBands: [
      { verdict: 'REVIEW', minInclusive: 0, maxExclusive: 0.65 },
      { verdict: 'WARN', minInclusive: 0.65, maxExclusive: 0.8 },
      { verdict: 'PASS', minInclusive: 0.8, maxInclusive: 1 },
    ],
    floorRules: [{
      scope: 'EVALUATOR',
      targets: [coreEvaluator.evaluatorCode],
      minimumScore: 0.75,
      onBreach: 'REVIEW',
      allowAdvisory: false,
    }],
    incompleteResultAction: 'REVIEW',
    batchPolicy: {
      inheritWorstRowVerdict: true,
      partialFailureAction: 'REVIEW',
      incompleteAuditAction: 'REVIEW',
      minimumScore: 0,
      belowMinimumAction: 'REVIEW',
    },
    platformHardGatePolicyVersion: 'push-hard-gates-v1',
  },
};

const draft = (revision: number, nextForm: typeof form = form) => ({
  id: DRAFT_ID,
  projectId: PROJECT_ID,
  profileFamilyId: FAMILY_ID,
  status: 'DRAFT',
  revision,
  form: nextForm,
  validationState: 'DIRTY',
  validationIssues: [],
  configFingerprint: null,
  createdBy: 'policy-e2e',
  createdAt: '2026-09-02T09:00:00Z',
  updatedBy: 'policy-e2e',
  updatedAt: '2026-09-02T09:00:00Z',
});

async function installMocks(page: Page): Promise<{ saved: () => typeof form | null }> {
  let savedForm: typeof form | null = null;
  await page.route('**/api/v1/**', async route => {
    const request = route.request();
    const { pathname } = new URL(request.url());
    const method = request.method();
    const respond = (body: unknown, status = 200, extraHeaders = {}) => route.fulfill({
      status,
      headers: { ...headers, ...extraHeaders },
      body: JSON.stringify(body),
    });

    if (pathname === '/api/v1/auth/me') {
      await respond({
        user: {
          userId: '70000000-0000-4000-8000-000000000001',
          username: 'policy-e2e@example.test',
          displayName: 'Policy E2E',
          email: 'policy-e2e@example.test',
          initials: 'PE',
          roles: ['ADMIN', 'ROLE_ADMIN'],
          permissions: ['PLATFORM_USE', 'PUSH_QUALITY_PROFILE_READ', 'PUSH_QUALITY_PROFILE_EDIT', 'PUSH_QUALITY_EVALUATION_READ'],
          mustChangePassword: false,
        },
      });
      return;
    }
    if (pathname === '/api/v1/push-quality/projects') {
      await respond([{ id: PROJECT_ID, name: 'Policy test project', status: 'ACTIVE' }]);
      return;
    }
    if (pathname.endsWith('/push-evaluation-profile-catalog')) {
      await respond({
        contractVersion: 'push-quality-profile-api-v1',
        catalogVersion: 'push-profile-catalog-ru-v1',
        formSchemaVersion: 'push-profile-builder-form-v1',
        profileSchemaVersion: 'push-evaluation-profile-v1',
        locale: 'ru-RU',
        readOnly: true,
        arbitraryJsonAccepted: false,
      });
      return;
    }
    if (pathname.endsWith('/push-evaluation-profile-capabilities')) {
      await respond({
        projectId: PROJECT_ID,
        contractVersion: 'push-quality-profile-api-v1',
        profileSchemaVersion: 'push-evaluation-profile-v1',
        readOnly: false,
        operations: ['READ_CATALOG', 'EDIT_PROFILE', 'PUBLISH_PROFILE'].map(code => ({
          code,
          implemented: true,
          permissionRegistered: true,
          authorized: true,
          allowed: true,
          requiredPermission: 'TEST',
          reasonCode: 'AVAILABLE',
        })),
      });
      return;
    }
    if (pathname.endsWith('/push-evaluation-profile-families')) {
      await respond([]);
      return;
    }
    if (pathname.endsWith(`/push-evaluation-profile-drafts/${DRAFT_ID}`)) {
      if (method === 'PATCH') {
        savedForm = (await request.postDataJSON()).form as typeof form;
        await respond(draft(2, savedForm), 200, { etag: '"push-profile-draft-v1-2"' });
      } else {
        await respond(draft(1), 200, { etag: '"push-profile-draft-v1-1"' });
      }
      return;
    }
    if (pathname.endsWith('/push-evaluators')) {
      await respond({
        contractVersion: 'push-evaluator-catalog-api-v1',
        catalogVersion: 'push-evaluator-catalog-ru-v1',
        projectId: PROJECT_ID,
        locale: 'ru-RU',
        generatedAt: '2026-09-02T09:00:00Z',
        currentPolicyRef: {
          policyId: 'push-tov-policy-ru',
          policyVersion: 'push-tov-policy-ru-v1',
          policyDigest: 'a'.repeat(64),
          ruleCatalogDigest: 'c'.repeat(64),
        },
        total: 3,
        filteredTotal: 3,
        limit: 100,
        offset: 0,
        filters: {},
        facets: {
          families: [], mechanisms: [], authorities: [], applicabilities: [],
          sourceStatuses: [], lifecycleStates: [],
        },
        items: [coreEvaluator, benefitEvaluator, languageEvaluator],
      });
      return;
    }
    const evaluatorMatch = pathname.match(/\/push-evaluators\/([^/]+)$/);
    if (evaluatorMatch) {
      const code = decodeURIComponent(evaluatorMatch[1]);
      const current = [coreEvaluator, benefitEvaluator, languageEvaluator]
        .find(item => item.evaluatorCode === code)!;
      await respond({
        summary: current,
        versionHistory: code === coreEvaluator.evaluatorCode
          ? [
            current.versionRef,
            { ...current.versionRef, policyVersion: 'policy-old', evaluatorVersionId: OLD_CORE_VERSION },
          ]
          : [current.versionRef],
      });
      return;
    }
    if (pathname.endsWith('/push-evaluation-profile-score-formula/preview')) {
      const body = await request.postDataJSON();
      if (body.scenario) {
        const applicable = body.scenario.evaluatorResults.filter((cell: {
          executionState: string;
        }) => cell.executionState !== 'NOT_APPLICABLE');
        const completed = applicable.filter((cell: { executionState: string }) => (
          cell.executionState === 'COMPLETED'
        ));
        const coverage = applicable.length === 0 ? null : completed.length / applicable.length;
        const score = completed.length === 0
          ? null
          : completed.reduce((sum: number, cell: { rawScore?: number }) => (
            sum + (cell.rawScore ?? 0)
          ), 0) / completed.length;
        const scoreState = score === null
          ? 'UNAVAILABLE'
          : (coverage ?? 0) < body.formula.minimumCoverage ? 'INCOMPLETE' : 'COMPLETE';
        const band = score === null ? null : body.formula.displayBands.find((candidate: {
          lowerInclusive: number; upperExclusive: number;
        }) => score >= candidate.lowerInclusive
          && (score < candidate.upperExclusive || candidate.upperExclusive === 1));
        const scoreBandVerdict = score === null ? null : body.decisionPolicy.rowVerdictBands.find((candidate: {
          minInclusive: number; maxExclusive?: number; maxInclusive?: number;
        }) => score >= candidate.minInclusive
          && (candidate.maxExclusive !== undefined
            ? score < candidate.maxExclusive
            : score <= (candidate.maxInclusive ?? -1)))?.verdict ?? 'REVIEW';
        const floorEvaluations = body.decisionPolicy.floorRules.flatMap((rule: {
          scope: 'EVALUATOR' | 'GROUP'; targets: string[]; minimumScore: number;
          onBreach: 'REVIEW'; allowAdvisory: boolean;
        }) => rule.targets.map(target => {
          const cell = body.scenario.evaluatorResults.find((candidate: {
            evaluatorCode: string;
          }) => candidate.evaluatorCode === target);
          const observedScore = cell?.executionState === 'COMPLETED'
            ? cell.rawScore ?? null
            : null;
          const state = observedScore === null
            ? 'UNAVAILABLE'
            : observedScore < rule.minimumScore ? 'BREACHED' : 'SATISFIED';
          return {
            scope: rule.scope,
            target,
            evaluatorVersionId: cell?.evaluatorVersionId ?? null,
            minimumScore: rule.minimumScore,
            observedScore,
            action: 'REVIEW',
            state,
            advisory: rule.allowAdvisory,
          };
        }));
        const firedFloors = floorEvaluations.filter((floor: { state: string }) => (
          floor.state === 'BREACHED' || floor.state === 'UNAVAILABLE'
        ));
        const policyVerdict = scoreState !== 'COMPLETE' || firedFloors.length > 0
          ? 'REVIEW'
          : scoreBandVerdict;
        const hardGate = body.scenario.signals.deterministicCriticalHardGate;
        const maximumSeverity = body.scenario.signals.maximumSeverity ?? null;
        const semanticIncomplete = body.scenario.signals.semanticIncomplete;
        const findingRequiresHumanReview = body.scenario.signals.requiresHumanReview;
        const finalVerdict = hardGate
          ? 'BLOCK'
          : policyVerdict === 'REVIEW'
            || semanticIncomplete
            || findingRequiresHumanReview
            || maximumSeverity === 'HIGH'
            ? 'REVIEW'
            : policyVerdict === 'WARN'
              || maximumSeverity === 'MEDIUM'
              || maximumSeverity === 'LOW'
              ? 'WARN'
              : 'PASS';
        const decisionSources = Array.from(new Set([
          ...(scoreBandVerdict ? ['SCORE_BAND'] : []),
          ...(scoreState !== 'COMPLETE' ? ['INCOMPLETE_RESULT'] : []),
          ...firedFloors.map((floor: { scope: string }) => (
            floor.scope === 'GROUP' ? 'GROUP_FLOOR' : 'EVALUATOR_FLOOR'
          )),
          ...(firedFloors.some((floor: { state: string }) => (
            floor.state === 'UNAVAILABLE'
          )) ? ['FLOOR_OBSERVATION_UNAVAILABLE'] : []),
          ...(semanticIncomplete ? ['SEMANTIC_INCOMPLETE'] : []),
          ...(findingRequiresHumanReview
            ? ['FINDING_REQUIRES_HUMAN_REVIEW']
            : []),
          ...(maximumSeverity === 'HIGH' ? ['FINDING_SEVERITY_HIGH'] : []),
          ...(maximumSeverity === 'MEDIUM' ? ['FINDING_SEVERITY_MEDIUM'] : []),
          ...(maximumSeverity === 'LOW' ? ['FINDING_SEVERITY_LOW'] : []),
          ...(hardGate ? ['DETERMINISTIC_CRITICAL_HARD_GATE'] : []),
        ]));
        await respond({
          contractVersion: 'push-score-decision-policy-preview-v1',
          engineVersion: 'push-weighted-group-score-v1',
          formulaDigest: 'd'.repeat(64),
          score,
          displayScore: score === null ? null : score * 100,
          bandCode: band?.bandCode ?? null,
          groups: body.formula.groups.map((group: { groupId: string; label: string; weight: number }) => ({
            groupId: group.groupId,
            label: group.label,
            configuredWeight: group.weight,
            score,
            displayScore: score === null ? null : score * 100,
            weightedContribution: score === null ? null : score * group.weight / 100,
            coverage,
          })),
          evaluators: body.scenario.evaluatorResults.map((cell: {
            evaluatorCode: string; evaluatorVersionId: string; executionState: string; rawScore?: number;
          }) => ({
            evaluatorCode: cell.evaluatorCode,
            evaluatorVersionId: cell.evaluatorVersionId,
            groupId: body.formula.evaluatorWeights.find((weight: { evaluatorCode: string }) => (
              weight.evaluatorCode === cell.evaluatorCode
            ))?.groupId ?? 'ADVISORY',
            rawScore: cell.rawScore ?? null,
            effectiveWeight: cell.executionState === 'COMPLETED' ? 1 / completed.length : null,
            weightedContribution: cell.executionState === 'COMPLETED'
              ? (cell.rawScore ?? 0) / completed.length
              : null,
            applicability: cell.executionState === 'NOT_APPLICABLE'
              ? 'NOT_APPLICABLE'
              : 'APPLICABLE',
            executionStatus: cell.executionState === 'NOT_APPLICABLE'
              ? 'NOT_CALLED'
              : cell.executionState,
          })),
          scoreState,
          coverage,
          finalVerdict,
          decisionPolicyOutcome: {
            policySnapshotVersion: 'push-score-decision-policy-snapshot-v1',
            policyDigest: 'e'.repeat(64),
            observedScore: score,
            scoreBandVerdict,
            policyVerdict,
            incompleteActionApplied: scoreState !== 'COMPLETE',
            floorEvaluations,
            firedFloors,
            decisionSources,
            finalVerdict,
            semanticIncomplete,
            semanticReviewRequired: false,
            findingRequiresHumanReview,
            maximumFindingSeverity: maximumSeverity,
            deterministicCriticalHardGateCount: hardGate ? 1 : 0,
          },
          reasonCodes: hardGate
            ? ['DETERMINISTIC_CRITICAL_HARD_GATE']
            : firedFloors.length > 0 ? ['FLOOR_BREACHED'] : [`POLICY_BAND_${policyVerdict}`],
          decisionPolicyVersion: 'push-score-decision-policy-v1',
          decisionPolicyDigest: 'e'.repeat(64),
        });
        return;
      }
      await respond({
        contractVersion: 'push-score-formula-preview-v1',
        engineVersion: 'push-weighted-group-score-v1',
        formulaDigest: 'd'.repeat(64),
        score: 0.8,
        displayScore: 80,
        bandCode: 'HIGH',
        groups: body.formula.groups.map((group: { groupId: string; label: string; weight: number }) => ({
          groupId: group.groupId,
          label: group.label,
          configuredWeight: group.weight,
          score: 0.8,
          displayScore: 80,
          weightedContribution: group.weight / 100 * 0.8,
        })),
        evaluators: body.formula.evaluatorWeights.map((member: {
          evaluatorCode: string; evaluatorVersionId: string; groupId: string;
        }) => ({
          ...member,
          rawScore: 0.8,
          effectiveWeight: 0.3,
          weightedContribution: 0.24,
        })),
      });
      return;
    }
    if (pathname === '/api/v1/system/metrics') {
      await respond({ cpuUsage: 10, memory: { usedMb: 512, totalMb: 4096, usagePercent: 12.5 }, gpu: null });
      return;
    }
    await respond([]);
  });
  return { saved: () => savedForm };
}

test('policy preview separates display/verdict and rebind preserves unequal weights', async ({ page }) => {
  const mocks = await installMocks(page);
  await page.goto(
    `/ai-agent-testing/push-quality/profiles/${FAMILY_ID}?projectId=${PROJECT_ID}&draftId=${DRAFT_ID}#profile-draft-section-formula`,
    { waitUntil: 'domcontentloaded' },
  );

  await expect(page.getByRole('heading', {
    name: 'Объяснимый предварительный расчёт · локальная иллюстрация',
  })).toBeVisible();
  const serverPreview = page.locator('[data-policy-preview-authority="server"]');
  await expect(serverPreview.getByRole('heading', {
    name: 'Авторитетный серверный расчёт сценариев',
  })).toBeVisible();
  await expect(serverPreview.locator('[data-server-policy-digests]')).toContainText('d'.repeat(64));
  await expect(serverPreview.locator('[data-server-policy-digests]')).toContainText('e'.repeat(64));
  const floorRow = serverPreview.getByRole('row', { name: /Один core LLM = 0.74/ });
  await expect(floorRow).toContainText('Высокое качество (HIGH)');
  await expect(floorRow.locator('td').nth(3)).toHaveText('REVIEW');
  await expect(floorRow).toContainText('FLOOR');

  const fractionalRow = serverPreview.getByRole('row', { name: /Continuous \/ LLM = 0.9999/ });
  await expect(fractionalRow.locator('td').nth(3)).toHaveText('PASS');
  const hardGateRow = serverPreview.getByRole('row', {
    name: /Доказанный deterministic critical hard gate/,
  });
  await expect(hardGateRow.locator('td').nth(3)).toHaveText('BLOCK');

  await page.getByRole('combobox', { name: 'Версия проверки «Связность частей»' })
    .selectOption(NEW_CORE_VERSION);
  await expect(page.getByText('Нужно подтвердить перераспределение весов')).toHaveCount(0);
  await page.getByRole('button', { name: 'Сохранить черновик' }).click();
  await expect.poll(() => mocks.saved()).not.toBeNull();

  expect(mocks.saved()!.scoreFormula.groups.map(group => group.weight)).toEqual([70, 30]);
  expect(mocks.saved()!.scoreFormula.evaluatorWeights.map(member => member.weight))
    .toEqual([60, 40, 100]);
  expect(mocks.saved()!.scoreFormula.evaluatorWeights[0]).toMatchObject({
    evaluatorCode: coreEvaluator.evaluatorCode,
    evaluatorVersionId: NEW_CORE_VERSION,
  });
});
