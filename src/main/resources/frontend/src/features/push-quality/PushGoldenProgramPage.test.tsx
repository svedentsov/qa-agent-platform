import {
  cleanup,
  fireEvent,
  screen,
  waitFor,
  within,
} from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { useTestCasesStore } from '../tms/useTestCasesStore';
import * as pushApi from './api';
import * as goldenApi from './pushGoldenProgramApi';
import { PushGoldenProgramPage } from './PushGoldenProgramPage';
import type {
  PushEvaluatorQualityCapabilitiesV1,
  PushQualityGoldenPreflightV1,
} from './pushEvaluatorQualityApiContract.generated';
import * as qualityHttp from './pushEvaluatorQualityHttpClient';
import * as profileApi from './pushEvaluatorProfileV1Api';
import { renderPushQualityTest } from './pushQualityTestHarness';

vi.mock('./api', async importOriginal => ({
  ...(await importOriginal<typeof import('./api')>()),
  listPushEvaluationProjects: vi.fn(),
  listPushEvaluationProfiles: vi.fn(),
}));

vi.mock('./pushEvaluatorProfileV1Api', async importOriginal => ({
  ...(await importOriginal<typeof import('./pushEvaluatorProfileV1Api')>()),
  getPushEvaluatorProfileV1Publication: vi.fn(),
}));

vi.mock('./pushGoldenProgramApi', () => ({
  approvePushGoldenRiskDecisions: vi.fn(),
  assessPushGoldenReadiness: vi.fn(),
  assignPushGoldenParticipants: vi.fn(),
  attestPushGoldenCorpus: vi.fn(),
  createPushGoldenProgramDraft: vi.fn(),
  decidePushGoldenReleaseCandidate: vi.fn(),
  expandPushGoldenLabeling: vi.fn(),
  freezePushGoldenCorpus: vi.fn(),
  freezePushGoldenRegistry: vi.fn(),
  getPushGoldenProgramPreflight: vi.fn(),
  getPushGoldenQualityPolicyPlan: vi.fn(),
  getPushGoldenReleaseStatus: vi.fn(),
  importPushGoldenCorpus: vi.fn(),
  listPushGoldenEligibleParticipants: vi.fn(),
  listPushGoldenOverlapCandidates: vi.fn(),
  materializePushGoldenReleaseCandidate: vi.fn(),
  publishPushGoldenQualityPolicies: vi.fn(),
  reviewPushGoldenOverlapCandidate: vi.fn(),
  startPushGoldenLabeling: vi.fn(),
}));

vi.mock('./pushEvaluatorQualityHttpClient', () => ({
  getPushEvaluatorQualityRuntimeCapabilities: vi.fn(),
}));

const project = {
  id: '75730000-0000-4000-8000-000000000001',
  name: 'Push QA',
  status: 'ACTIVE',
  createdBy: 'owner',
  createdAt: '2026-08-31T16:00:00Z',
  updatedAt: '2026-08-31T16:00:00Z',
  totalTestCases: 0,
  activeTestCases: 0,
  draftTestCases: 0,
} as const;

const publicationId = '75730000-0000-4000-8000-000000000002';
const profileId = '75730000-0000-4000-8000-000000000003';
const currentVersionId = '75730000-0000-4000-8000-000000000004';
const productionVersionId = '75730000-0000-4000-8000-000000000005';

const releaseWorkflowFields = {
  participantCount: 4,
  riskDecisionCount: 56,
  sourceItemCount: 120,
  pendingNearDuplicateCount: 0,
  overlapStatus: 'PASS' as const,
  contaminationStatus: 'CLEAN' as const,
  contaminationAttestationId: '75730000-0000-4000-8000-000000000006',
  contaminationAttestationStatus: 'CLEAN' as const,
};

const capabilities = (
  overrides: Partial<PushEvaluatorQualityCapabilitiesV1> = {},
): PushEvaluatorQualityCapabilitiesV1 => ({
  canViewOracleRows: false,
  canCreateComparison: false,
  canCancelOrRetry: false,
  canDecide: false,
  canOverride: false,
  canPinBaseline: false,
  canAnnotate: false,
  canAdjudicate: false,
  canCurateGolden: false,
  earlyUiEnabled: true,
  fixtureModeAllowed: false,
  readModelEnabled: true,
  commandsEnabled: false,
  canonicalRoutesEnabled: false,
  reasonCodes: ['COMMANDS_FEATURE_DISABLED'],
  ...overrides,
});

const preflight = (): PushQualityGoldenPreflightV1 => ({
  status: 'BLOCKED',
  generatedAt: '2026-08-31T17:00:00Z',
  profile: {
    id: publicationId,
    projectId: project.id,
    profileId,
    profileVersion: 37,
    executionPlanDigest: 'a'.repeat(64),
    bindingCount: 95,
    bindings: [],
    publishedAt: '2026-08-31T16:00:00Z',
  },
  activeCatalogDigest: 'b'.repeat(64),
  activeLlmEvaluatorCount: 2,
  exactProfileBindingCount: 1,
  publishedPolicyCount: 1,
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
    activeHumanMembers: 7,
    annotators: 2,
    adjudicators: 1,
    qaLeads: 1,
    goldenCurators: 1,
    distinctWorkflowTeamAvailable: true,
    independentCuratorAvailable: true,
  },
  existingEvidence: {
    heldOutRevisions: 0,
    cleanHeldOutRevisions: 0,
    evaluatorCodesWithHeldOutOracle: 0,
  },
  evaluators: [{
    evaluatorCode: 'TOV_PRODUCT_SCENARIO_FIT',
    label: 'Соответствие продуктовому сценарию',
    familyCode: 'COMPOSITION',
    currentVersionId,
    currentVersionNumber: 13,
    productionVersionId,
    productionVersionNumber: 12,
    contentDigest: 'c'.repeat(64),
    promptDigest: 'd'.repeat(64),
    missingContextOutcome: 'NOT_APPLICABLE',
    profileBinding: {
      evaluatorCode: 'TOV_PRODUCT_SCENARIO_FIT',
      evaluatorVersionId: productionVersionId,
    },
    profileBindingExact: false,
    publishedPolicyAvailable: true,
    existingAdjudicatedItems: 12,
    plannedTargetItems: 120,
    requiredNewItems: 120,
    systemRiskRecommendation: 'BALANCED',
  }, {
    evaluatorCode: 'TOV_HUMOR_SAFETY',
    label: 'Безопасность юмора',
    familyCode: 'STYLE',
    currentVersionId,
    currentVersionNumber: 29,
    productionVersionId: currentVersionId,
    productionVersionNumber: 29,
    contentDigest: 'e'.repeat(64),
    promptDigest: 'f'.repeat(64),
    missingContextOutcome: 'NOT_APPLICABLE',
    profileBinding: {
      evaluatorCode: 'TOV_HUMOR_SAFETY',
      evaluatorVersionId: currentVersionId,
    },
    profileBindingExact: true,
    publishedPolicyAvailable: false,
    existingAdjudicatedItems: 0,
    plannedTargetItems: 120,
    requiredNewItems: 120,
    systemRiskRecommendation: 'FN_SENSITIVE',
  }],
  blockers: [{
    code: 'PROFILE_EVALUATOR_VERSION_DRIFT',
    message: 'Профиль не привязан к точной рабочей версии проверки.',
    evaluatorCodes: ['TOV_PRODUCT_SCENARIO_FIT'],
  }, {
    code: 'GOLDEN_QUALITY_POLICY_MISSING',
    message: 'Для проверки ещё не опубликована статистическая политика качества.',
    evaluatorCodes: ['TOV_HUMOR_SAFETY'],
  }],
});

beforeEach(() => {
  useTestCasesStore.setState({ selectedProjectId: project.id });
  window.history.replaceState(
    {},
    '',
    `/ai-agent-testing/push-quality/datasets/golden?projectId=${project.id}`,
  );
  vi.mocked(pushApi.listPushEvaluationProjects).mockResolvedValue([project]);
  vi.mocked(pushApi.listPushEvaluationProfiles).mockResolvedValue([{
    id: profileId,
    profileFamilyId: profileId,
    name: 'Основной профиль',
    version: 37,
    defaultProfile: true,
    aiMode: 'ADVISORY',
    apiVersion: 'v1',
  }]);
  vi.mocked(profileApi.getPushEvaluatorProfileV1Publication).mockResolvedValue({
    id: publicationId,
    publication: {
      publicationVersion: 'push-evaluator-profile-v1-publication-v1',
      projectId: project.id,
      profileId,
      profileVersion: 37,
      bindings: [],
      executionPlanDigest: 'a'.repeat(64),
      publishedAt: '2026-08-31T16:00:00Z',
    },
    publishedBy: 'owner',
    persistedAt: '2026-08-31T16:00:00Z',
  });
  vi.mocked(goldenApi.getPushGoldenProgramPreflight).mockResolvedValue(preflight());
  vi.mocked(goldenApi.listPushGoldenOverlapCandidates).mockResolvedValue([]);
  vi.mocked(qualityHttp.getPushEvaluatorQualityRuntimeCapabilities)
    .mockResolvedValue(capabilities());
  window.sessionStorage.clear();
});

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
  window.history.replaceState({}, '', '/');
});

describe('PushGoldenProgramPage', () => {
  it('shows exact current and working versions, server targets and blockers', async () => {
    renderPushQualityTest(<PushGoldenProgramPage />);

    expect(await screen.findByRole('heading', {
      name: 'Готовность независимого Golden-набора',
    })).toBeTruthy();
    expect(await screen.findByText('Создание Golden-набора пока заблокировано')).toBeTruthy();
    expect(screen.getByText('7 / минимум 5')).toBeTruthy();
    expect(screen.getByText('Первая волна').nextSibling?.textContent).toBe('120 на проверку');

    const table = screen.getByRole('table', {
      name: 'Точные версии и готовность активных LLM-проверок',
    });
    expect(within(table).getByText('Текущая v13')).toBeTruthy();
    expect(within(table).getByText('Рабочая v12')).toBeTruthy();
    expect(within(table).getAllByText('120 из 120')).toHaveLength(2);
    expect(within(table).getByText('Ранее: 12, не учитываются')).toBeTruthy();
    expect(within(table).getByText('Версия расходится')).toBeTruthy();
    expect(screen.queryByRole('button', { name: 'Создать Golden-набор' })).toBeNull();
    expect(goldenApi.getPushGoldenProgramPreflight)
      .toHaveBeenCalledWith(project.id, publicationId);
  });

  it('filters the evaluator list without changing server truth', async () => {
    renderPushQualityTest(<PushGoldenProgramPage />);
    const table = await screen.findByRole('table', {
      name: 'Точные версии и готовность активных LLM-проверок',
    });

    fireEvent.change(screen.getByRole('textbox', { name: 'Поиск проверки' }), {
      target: { value: 'юмор' },
    });

    await waitFor(() => {
      expect(within(table).queryByText('Соответствие продуктовому сценарию')).toBeNull();
      expect(within(table).getByText('Безопасность юмора')).toBeTruthy();
    });
  });

  it('creates a draft only after curator confirmation', async () => {
    const value = preflight();
    value.draftStatus = 'READY_TO_CREATE';
    value.draftBlockers = [];
    vi.mocked(goldenApi.getPushGoldenProgramPreflight).mockResolvedValue(value);
    vi.mocked(qualityHttp.getPushEvaluatorQualityRuntimeCapabilities)
      .mockResolvedValue(capabilities({
        commandsEnabled: true,
        canCurateGolden: true,
        reasonCodes: [],
      }));
    vi.mocked(goldenApi.createPushGoldenProgramDraft).mockResolvedValue({
      id: '75730000-0000-4000-8000-000000000019',
      projectId: project.id,
      profilePublicationId: publicationId,
      status: 'DRAFT',
      evaluatorPlanCount: 56,
      activeCatalogDigest: value.activeCatalogDigest,
      executionPlanDigest: value.profile.executionPlanDigest,
      requestFingerprint: 'f'.repeat(64),
      aggregateRevision: 1,
      createdAt: '2026-09-01T03:00:00Z',
      idempotentReplay: false,
      location: '/golden-programs/75730000-0000-4000-8000-000000000019',
    });

    renderPushQualityTest(<PushGoldenProgramPage />);

    const button = await screen.findByRole('button', { name: 'Создать программу' });
    expect((button as HTMLButtonElement).disabled).toBe(true);
    fireEvent.click(screen.getByRole('checkbox', {
      name: /Подтверждаю выбранный профиль/,
    }));
    fireEvent.click(button);

    await waitFor(() => {
      expect(goldenApi.createPushGoldenProgramDraft).toHaveBeenCalledWith(
        project.id,
        publicationId,
        expect.stringMatching(/^push-op-v1:golden-program-create:g1:/),
      );
    });
  });

  it('shows and publishes the exact all-LLM quality-policy plan only after confirmation', async () => {
    const value = preflight();
    const policySetHash = '9'.repeat(64);
    vi.mocked(goldenApi.getPushGoldenProgramPreflight).mockResolvedValue(value);
    vi.mocked(qualityHttp.getPushEvaluatorQualityRuntimeCapabilities)
      .mockResolvedValue(capabilities({
        commandsEnabled: true,
        canPinBaseline: true,
        reasonCodes: [],
      }));
    vi.mocked(goldenApi.getPushGoldenQualityPolicyPlan).mockResolvedValue({
      status: 'READY_TO_PUBLISH',
      projectId: project.id,
      profilePublicationId: publicationId,
      activeCatalogDigest: value.activeCatalogDigest,
      policySetHash,
      evaluatorCount: 2,
      currentPolicyCount: 1,
      createCount: 1,
      replaceCount: 1,
      keepCount: 0,
      riskModeCounts: {
        BALANCED: 1,
        FN_SENSITIVE: 1,
        FP_SENSITIVE: 0,
      },
      standard: {
        version: 'push-quality-all-llm-policy-v1',
        numericPassThreshold: 0.75,
        coverageFloor: 0.95,
        decisionCoverageFloor: 0.95,
        abstainRateCeiling: 0.05,
        anyCoverageDropBlocks: true,
        minimumPositiveExamples: 60,
        minimumNegativeExamples: 60,
        confidenceLevel: 0.95,
        maximumCiHalfWidth: 0.05,
        bootstrapReplications: 10_000,
        hardTechnicalLimits: {},
      },
      recommendations: [],
      generatedAt: '2026-09-01T04:00:00Z',
    });
    vi.mocked(goldenApi.publishPushGoldenQualityPolicies).mockResolvedValue({
      projectId: project.id,
      profilePublicationId: publicationId,
      activeCatalogDigest: value.activeCatalogDigest,
      policySetHash,
      evaluatorCount: 2,
      createdCount: 1,
      replacedCount: 1,
      unchangedCount: 0,
      publishedNowCount: 2,
      publishedPolicyVersionIds: [
        '75730000-0000-4000-8000-000000000031',
        '75730000-0000-4000-8000-000000000032',
      ],
      publishedAt: '2026-09-01T04:01:00Z',
      idempotentReplay: false,
    });

    renderPushQualityTest(<PushGoldenProgramPage />);

    expect(await screen.findByRole('heading', {
      name: 'Правила оценки для всех LLM-проверок',
    })).toBeTruthy();
    expect(await screen.findByText(/Точный план сервера: создать/)).toBeTruthy();
    expect(screen.getByText('Coverage ≥ 95%')).toBeTruthy();
    expect(screen.getByText('Любое падение coverage блокирует решение')).toBeTruthy();

    const button = screen.getByRole('button', {
      name: 'Опубликовать правила для 2 проверок',
    });
    expect((button as HTMLButtonElement).disabled).toBe(true);
    fireEvent.click(screen.getByRole('checkbox', {
      name: /Подтверждаю точный состав из 2 проверок/,
    }));
    fireEvent.click(button);

    await waitFor(() => {
      expect(goldenApi.publishPushGoldenQualityPolicies).toHaveBeenCalledWith(
        project.id,
        publicationId,
        policySetHash,
        expect.stringMatching(/^push-op-v1:golden-policy-publish:g1:/),
      );
    });
  });

  it('shows the system recommendation separately from the QA-lead verdict', async () => {
    const value = preflight();
    value.existingEvidence.latestProgramId =
      '75730000-0000-4000-8000-000000000020';
    value.existingEvidence.latestProgramStatus = 'READY_TO_PUBLISH';
    vi.mocked(goldenApi.getPushGoldenProgramPreflight).mockResolvedValue(value);
    vi.mocked(goldenApi.getPushGoldenReleaseStatus).mockResolvedValue({
      programId: value.existingEvidence.latestProgramId,
      projectId: project.id,
      status: 'READY_TO_PUBLISH',
      aggregateRevision: 9,
      evaluatorCount: 56,
      ...releaseWorkflowFields,
      selectedItemCount: 120,
      systemRecommendation: 'READY_TO_PUBLISH',
      candidateId: '75730000-0000-4000-8000-000000000021',
      datasetId: '75730000-0000-4000-8000-000000000022',
      revisionId: '75730000-0000-4000-8000-000000000023',
      releaseHash: '9'.repeat(64),
      qaLeadVerdict: null,
      decidedAt: null,
    });

    renderPushQualityTest(<PushGoldenProgramPage />);

    expect(await screen.findByText(
      'Кандидат ждёт решения QA-лида',
    )).toBeTruthy();
    expect(screen.getByText(
      'Данных достаточно — можно передать QA-лиду',
    )).toBeTruthy();
    expect(screen.getByText('Ещё не вынесен')).toBeTruthy();
    expect(screen.getByText('120 примеров × 56 проверок')).toBeTruthy();
    expect(screen.getByText('Записывающие действия пока выключены')).toBeTruthy();
    const queues = screen.getByRole('link', { name: 'Открыть очереди' });
    expect(queues.getAttribute('href')).toContain(
      `goldenProgramId=${value.existingEvidence.latestProgramId}`,
    );
  });

  it('imports a new CSV only after source time and curator confirmation', async () => {
    const value = preflight();
    value.existingEvidence.latestProgramId =
      '75730000-0000-4000-8000-000000000025';
    value.existingEvidence.latestProgramStatus = 'REGISTRY_FROZEN';
    value.existingEvidence.latestProgramSourceItems = 0;
    vi.mocked(goldenApi.getPushGoldenProgramPreflight).mockResolvedValue(value);
    vi.mocked(qualityHttp.getPushEvaluatorQualityRuntimeCapabilities)
      .mockResolvedValue(capabilities({
        commandsEnabled: true,
        canCurateGolden: true,
        reasonCodes: [],
      }));
    vi.mocked(goldenApi.getPushGoldenReleaseStatus).mockResolvedValue({
      programId: value.existingEvidence.latestProgramId,
      projectId: project.id,
      status: 'REGISTRY_FROZEN',
      aggregateRevision: 4,
      evaluatorCount: 56,
      ...releaseWorkflowFields,
      sourceItemCount: 0,
      contaminationStatus: 'UNKNOWN',
      contaminationAttestationId: null,
      contaminationAttestationStatus: null,
      overlapStatus: 'PENDING',
      selectedItemCount: 0,
      systemRecommendation: null,
      candidateId: null,
      datasetId: null,
      revisionId: null,
      releaseHash: null,
      qaLeadVerdict: null,
      decidedAt: null,
    });
    vi.mocked(goldenApi.importPushGoldenCorpus).mockResolvedValue({
      id: '75730000-0000-4000-8000-000000000026',
      programId: value.existingEvidence.latestProgramId,
      projectId: project.id,
      status: 'NEAR_REVIEW_REQUIRED',
      artifactSha256: 'a'.repeat(64),
      rowCount: 120,
      eligibleCount: 116,
      pendingNearSourceCount: 4,
      nearCandidateCount: 5,
      importManifestHash: 'b'.repeat(64),
      programRevision: 5,
      importedAt: '2026-09-01T03:00:00Z',
      idempotentReplay: false,
      location: '/corpus-imports/75730000-0000-4000-8000-000000000026',
    });
    const file = new File([
      'id,insight_title,insight_description,push_title,push_text\n1,,,Заголовок,Текст',
    ], 'independent.csv', { type: 'text/csv' });
    Object.defineProperty(file, 'arrayBuffer', {
      value: async () => new TextEncoder().encode('independent corpus').buffer,
    });

    renderPushQualityTest(<PushGoldenProgramPage />);

    const button = await screen.findByRole('button', {
      name: 'Загрузить и проверить пересечения',
    });
    expect((button as HTMLButtonElement).disabled).toBe(true);
    fireEvent.change(screen.getByLabelText(/^CSV-файл/), {
      target: { files: [file] },
    });
    fireEvent.change(screen.getByLabelText(/^Время создания источника/), {
      target: { value: '2026-09-01T02:00' },
    });
    fireEvent.click(screen.getByRole('checkbox', {
      name: /Подтверждаю, что источник новый/,
    }));
    fireEvent.click(button);

    await waitFor(() => {
      expect(goldenApi.importPushGoldenCorpus).toHaveBeenCalledWith(
        project.id,
        value.existingEvidence.latestProgramId,
        4,
        file,
        expect.stringMatching(/^2026-/),
        expect.stringMatching(/^push-op-v1:golden-corpus-import:g1:/),
      );
    });
  });

  it('records a curator decision for the exact pending overlap candidate', async () => {
    const value = preflight();
    value.existingEvidence.latestProgramId =
      '75730000-0000-4000-8000-000000000027';
    value.existingEvidence.latestProgramStatus = 'REGISTRY_FROZEN';
    value.existingEvidence.latestProgramSourceItems = 120;
    vi.mocked(goldenApi.getPushGoldenProgramPreflight).mockResolvedValue(value);
    vi.mocked(qualityHttp.getPushEvaluatorQualityRuntimeCapabilities)
      .mockResolvedValue(capabilities({
        commandsEnabled: true,
        canCurateGolden: true,
        reasonCodes: [],
      }));
    vi.mocked(goldenApi.getPushGoldenReleaseStatus).mockResolvedValue({
      programId: value.existingEvidence.latestProgramId,
      projectId: project.id,
      status: 'REGISTRY_FROZEN',
      aggregateRevision: 5,
      evaluatorCount: 56,
      ...releaseWorkflowFields,
      sourceItemCount: 116,
      pendingNearDuplicateCount: 4,
      contaminationStatus: 'UNKNOWN',
      contaminationAttestationId: null,
      contaminationAttestationStatus: null,
      overlapStatus: 'PENDING',
      selectedItemCount: 0,
      systemRecommendation: null,
      candidateId: null,
      datasetId: null,
      revisionId: null,
      releaseHash: null,
      qaLeadVerdict: null,
      decidedAt: null,
    });
    const candidateId = '75730000-0000-4000-8000-000000000028';
    vi.mocked(goldenApi.listPushGoldenOverlapCandidates).mockResolvedValue([{
      id: candidateId,
      programId: value.existingEvidence.latestProgramId,
      sourceItemId: '75730000-0000-4000-8000-000000000029',
      sourceOrdinal: 8,
      sourceKey: 'source-008',
      candidateScope: 'PRODUCTION_RUN',
      candidateKey: 'run-42/row-8',
      candidateHash: 'c'.repeat(64),
      similarity: 0.963,
      status: 'PENDING',
      revision: 1,
      createdAt: '2026-09-01T03:05:00Z',
    }]);
    vi.mocked(goldenApi.reviewPushGoldenOverlapCandidate).mockResolvedValue({
      candidateId,
      sourceItemId: '75730000-0000-4000-8000-000000000029',
      decision: 'EXCLUDE_DUPLICATE',
      sourceEligibilityStatus: 'EXCLUDED',
      remainingCandidatesForSource: 0,
      remainingSourcesForProgram: 0,
      candidateRevision: 2,
      programRevision: 6,
      reviewedAt: '2026-09-01T03:10:00Z',
      idempotentReplay: false,
    });

    renderPushQualityTest(<PushGoldenProgramPage />);

    const card = await screen.findByRole('article', {
      name: 'Строка 8: source-008',
    });
    expect(within(card).getByText('96,3% сходства')).toBeTruthy();
    fireEvent.change(within(card).getByLabelText(/^Решение/), {
      target: { value: 'EXCLUDE_DUPLICATE' },
    });
    fireEvent.change(within(card).getByLabelText(/^Обоснование/), {
      target: { value: 'Повтор строки из рабочего прогона 42.' },
    });
    fireEvent.click(within(card).getByRole('checkbox', {
      name: /Подтверждаю, что строка является повтором/,
    }));
    fireEvent.click(within(card).getByRole('button', {
      name: 'Сохранить решение',
    }));

    await waitFor(() => {
      expect(goldenApi.reviewPushGoldenOverlapCandidate).toHaveBeenCalledWith(
        project.id,
        value.existingEvidence.latestProgramId,
        candidateId,
        1,
        'EXCLUDE_DUPLICATE',
        'Повтор строки из рабочего прогона 42.',
        expect.stringMatching(/^push-op-v1:golden-overlap-review:g1:/),
      );
    });
  });

  it('materializes the exact ready wave only after curator confirmation', async () => {
    const value = preflight();
    value.existingEvidence.latestProgramId =
      '75730000-0000-4000-8000-000000000030';
    vi.mocked(goldenApi.getPushGoldenProgramPreflight).mockResolvedValue(value);
    vi.mocked(qualityHttp.getPushEvaluatorQualityRuntimeCapabilities)
      .mockResolvedValue(capabilities({
        commandsEnabled: true,
        canCurateGolden: true,
        reasonCodes: [],
      }));
    vi.mocked(goldenApi.getPushGoldenReleaseStatus).mockResolvedValue({
      programId: value.existingEvidence.latestProgramId,
      projectId: project.id,
      status: 'LABELING',
      aggregateRevision: 8,
      evaluatorCount: 56,
      ...releaseWorkflowFields,
      selectedItemCount: 120,
      systemRecommendation: 'READY_TO_PUBLISH',
      candidateId: null,
      datasetId: null,
      revisionId: null,
      releaseHash: null,
      qaLeadVerdict: null,
      decidedAt: null,
    });
    vi.mocked(goldenApi.materializePushGoldenReleaseCandidate)
      .mockResolvedValue({
        candidateId: '75730000-0000-4000-8000-000000000031',
        programId: value.existingEvidence.latestProgramId,
        projectId: project.id,
        datasetId: '75730000-0000-4000-8000-000000000032',
        revisionId: '75730000-0000-4000-8000-000000000033',
        status: 'PENDING_QA_DECISION',
        itemCount: 120,
        evaluatorCount: 56,
        revisionContentHash: '8'.repeat(64),
        releaseHash: '9'.repeat(64),
        programRevision: 9,
        materializedAt: '2026-09-01T03:00:00Z',
        idempotentReplay: false,
      });

    renderPushQualityTest(<PushGoldenProgramPage />);

    const button = await screen.findByRole('button', {
      name: 'Создать кандидата',
    });
    expect((button as HTMLButtonElement).disabled).toBe(true);
    fireEvent.click(screen.getByRole('checkbox', {
      name: /Подтверждаю, что общая волна закрыта/,
    }));
    fireEvent.click(button);

    await waitFor(() => {
      expect(goldenApi.materializePushGoldenReleaseCandidate)
        .toHaveBeenCalledWith(
          project.id,
          value.existingEvidence.latestProgramId,
          8,
          expect.stringMatching(/^push-op-v1:golden-release-materialize:g1:/),
        );
    });
  });

  it('records the QA-lead verdict only with rationale and explicit confirmation', async () => {
    const value = preflight();
    value.existingEvidence.latestProgramId =
      '75730000-0000-4000-8000-000000000040';
    const candidateId = '75730000-0000-4000-8000-000000000041';
    vi.mocked(goldenApi.getPushGoldenProgramPreflight).mockResolvedValue(value);
    vi.mocked(qualityHttp.getPushEvaluatorQualityRuntimeCapabilities)
      .mockResolvedValue(capabilities({
        commandsEnabled: true,
        canDecide: true,
        reasonCodes: [],
      }));
    vi.mocked(goldenApi.getPushGoldenReleaseStatus).mockResolvedValue({
      programId: value.existingEvidence.latestProgramId,
      projectId: project.id,
      status: 'READY_TO_PUBLISH',
      aggregateRevision: 9,
      evaluatorCount: 56,
      ...releaseWorkflowFields,
      selectedItemCount: 120,
      systemRecommendation: 'READY_TO_PUBLISH',
      candidateId,
      datasetId: '75730000-0000-4000-8000-000000000042',
      revisionId: '75730000-0000-4000-8000-000000000043',
      releaseHash: '9'.repeat(64),
      qaLeadVerdict: null,
      decidedAt: null,
    });
    vi.mocked(goldenApi.decidePushGoldenReleaseCandidate).mockResolvedValue({
      decisionId: '75730000-0000-4000-8000-000000000044',
      candidateId,
      programId: value.existingEvidence.latestProgramId,
      projectId: project.id,
      datasetId: '75730000-0000-4000-8000-000000000042',
      revisionId: '75730000-0000-4000-8000-000000000043',
      verdict: 'APPROVED',
      systemRecommendation: 'READY_TO_PUBLISH',
      status: 'PUBLISHED',
      releaseHash: '9'.repeat(64),
      programRevision: 10,
      decidedAt: '2026-09-01T03:05:00Z',
      idempotentReplay: false,
    });

    renderPushQualityTest(<PushGoldenProgramPage />);

    const approve = await screen.findByRole('button', {
      name: 'Одобрить и опубликовать',
    });
    expect((approve as HTMLButtonElement).disabled).toBe(true);
    fireEvent.change(screen.getByRole('textbox', {
      name: 'Обоснование решения',
    }), { target: { value: 'Состав и происхождение проверены QA-лидом' } });
    fireEvent.click(screen.getByRole('checkbox', {
      name: /Подтверждаю, что проверил системную рекомендацию/,
    }));
    fireEvent.click(approve);

    await waitFor(() => {
      expect(goldenApi.decidePushGoldenReleaseCandidate).toHaveBeenCalledWith(
        project.id,
        value.existingEvidence.latestProgramId,
        candidateId,
        9,
        {
          verdict: 'APPROVED',
          rationale: 'Состав и происхождение проверены QA-лидом',
        },
        expect.stringMatching(/^push-op-v1:golden-release-decision:g1:/),
      );
    });
  });
});
