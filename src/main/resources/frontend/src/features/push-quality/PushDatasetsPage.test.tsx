import {
  cleanup,
  fireEvent,
  screen,
  waitFor,
  within,
} from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ConfirmationDialogHost } from '../../components/confirmation';
import * as testCaseApi from '../tms/api/testCaseApi';
import { useTestCasesStore } from '../tms/useTestCasesStore';
import * as pushApi from './api';
import * as datasetApi from './pushDatasetMvpStore';
import * as goldenApi from './pushGoldenProgramApi';
import * as inferenceApi from './pushGoldenInferenceApi';
import * as qualityHttp from './pushEvaluatorQualityHttpClient';
import * as profileApi from './pushEvaluatorProfileV1Api';
import * as evaluatorApi from './pushGlobalEvaluatorApi';
import { PushDatasetsPage } from './PushDatasetsPage';
import type {
  PushQualityGoldenDatasetProgressV1,
  PushQualityGoldenPipelineRunV1,
} from './pushEvaluatorQualityApiContract.generated';
import type { PushSemanticExchangeV1 } from './pushQualityAuditApiContract.generated';
import type { PushDataset, PushDatasetSummary } from './pushDatasetMvpStore';
import { pushMessageEvaluatorSubjectSchema } from './pushDatasetSubjectAdapterRegistry';
import { renderPushQualityTest } from './pushQualityTestHarness';

vi.mock('../tms/api/testCaseApi', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../tms/api/testCaseApi')>()),
  getProjects: vi.fn(),
}));

vi.mock('./api', async (importOriginal) => ({
  ...(await importOriginal<typeof import('./api')>()),
  listPushEvaluationProjects: vi.fn(),
  listPushEvaluationProfiles: vi.fn(),
}));

vi.mock('./pushDatasetMvpStore', async (importOriginal) => ({
  ...(await importOriginal<typeof import('./pushDatasetMvpStore')>()),
  listPushDatasetsMvp: vi.fn(),
  getPushDatasetMvp: vi.fn(),
  createPushDatasetMvp: vi.fn(),
  updatePushDatasetMvp: vi.fn(),
  deletePushDatasetMvp: vi.fn(),
  createPushDatasetItemMvp: vi.fn(),
  updatePushDatasetItemMvp: vi.fn(),
  deletePushDatasetItemMvp: vi.fn(),
  labelPushDatasetItemMvp: vi.fn(),
  reviewPushDatasetItemMvp: vi.fn(),
  adjudicatePushDatasetItemMvp: vi.fn(),
  createPushDatasetTestRevision: vi.fn(),
  attestPushDatasetRevisionClean: vi.fn(),
  createPushDatasetIndependentControlIsolationReceipt: vi.fn(),
  launchPushGoldenWorkingEvaluation: vi.fn(),
  getPushGoldenWorkingRevisionGate: vi.fn(),
  listPushDatasetRevisions: vi.fn(),
  listPushDatasetTestRevisions: vi.fn(),
  listPushDatasetTestRuns: vi.fn(),
  listPushDatasetTestRunItems: vi.fn(),
  getPushDatasetTestRunItemEvaluatorExchange: vi.fn(),
  launchPushDatasetTestRun: vi.fn(),
  launchPushDatasetExactSingleEvaluatorRun: vi.fn(),
  launchPushDatasetIndependentControlExactSingleEvaluatorRun: vi.fn(),
  retryPushDatasetTestRun: vi.fn(),
}));

vi.mock('./pushGoldenProgramApi', async (importOriginal) => ({
  ...(await importOriginal<typeof import('./pushGoldenProgramApi')>()),
  listCurrentPushGoldenDatasets: vi.fn(),
  listPushGoldenDatasets: vi.fn(),
  listPushGoldenDatasetValues: vi.fn(),
  getPushGoldenDatasetOrNull: vi.fn(),
  getCurrentPushGoldenPipelineRunOrNull: vi.fn(),
  listPushGoldenPipelineRunHistory: vi.fn(),
}));

vi.mock('./pushGoldenInferenceApi', async importOriginal => ({
  ...(await importOriginal<typeof import('./pushGoldenInferenceApi')>()),
  listPushGoldenInferences: vi.fn(), readPushGoldenInferencePayload: vi.fn(),
}));

vi.mock('./pushEvaluatorQualityHttpClient', async (importOriginal) => ({
  ...(await importOriginal<typeof import('./pushEvaluatorQualityHttpClient')>()),
  getPushEvaluatorQualityRuntimeCapabilities: vi.fn(),
}));

vi.mock('./PushGoldenDatasetLifecyclePanel', () => ({
  GoldenDatasetLifecyclePanel: ({
    dataset,
  }: {
    dataset: { id: string };
  }) => (
    <div data-testid="golden-dataset-lifecycle">{dataset.id}</div>
  ),
}));

vi.mock('./pushEvaluatorProfileV1Api', async (importOriginal) => ({
  ...(await importOriginal<typeof import('./pushEvaluatorProfileV1Api')>()),
  getPushEvaluatorProfileV1Publication: vi.fn(),
}));

vi.mock('./pushGlobalEvaluatorApi', async (importOriginal) => ({
  ...(await importOriginal<typeof import('./pushGlobalEvaluatorApi')>()),
  getGlobalPushEvaluator: vi.fn(),
  listProjectPushEvaluatorDefinitions: vi.fn(),
}));

const project = {
  id: '10000000-0000-0000-0000-000000000001',
  name: 'Mobile campaigns',
  status: 'ACTIVE',
  createdBy: 'owner',
  createdAt: '2026-08-01T00:00:00.000Z',
  updatedAt: '2026-08-01T00:00:00.000Z',
  totalTestCases: 0,
  activeTestCases: 0,
  draftTestCases: 0,
} as const;

const regressionDataset = (): PushDataset => ({
  id: '20000000-0000-0000-0000-000000000001',
  projectId: project.id,
  name: 'Регрессия промо-пушей',
  description: 'Базовые позитивные и критические примеры.',
  purpose: 'REGRESSION',
  status: 'ACTIVE',
  revision: 2,
  readyRevision: null,
  itemCount: 1,
  labeledItemCount: 1,
  createdAt: '2026-08-16T09:00:00.000Z',
  updatedAt: '2026-08-16T09:30:00.000Z',
  subject: pushMessageEvaluatorSubjectSchema(),
  items: [{
    id: '30000000-0000-0000-0000-000000000001',
    datasetId: '20000000-0000-0000-0000-000000000001',
    title: 'Скидка 20% только сегодня',
    description: 'Оформите заказ до 23:59.',
    insightTitle: 'Интерес к кофе',
    insightDescription: 'Покупал кофе дважды за месяц',
    expectedVerdict: 'PASS',
    oracleVisible: true,
    evaluatorExpectations: [{
      code: 'TONE_OF_VOICE',
      decision: 'PASS',
      minimumScore: 0.8,
      maximumScore: 1,
      findingCodes: [],
    }],
    labelStatus: 'REVIEWED',
    tags: [],
    revision: 1,
    updatedAt: '2026-08-16T09:30:00.000Z',
  }],
});

const goldenDataset = {
  id: '20000000-0000-0000-0000-000000000060',
  programId: '21000000-0000-0000-0000-000000000060',
  evaluatorPlanId: '22000000-0000-0000-0000-000000000060',
  projectId: project.id,
  evaluatorCode: 'TOV_LETTER_YO',
  anchorEvaluatorVersionId: '23000000-0000-0000-0000-000000000060',
  anchorEvaluatorVersionNumber: 4,
  oracleContractHash: 'a'.repeat(64),
  compatibilityPolicyHash: 'b'.repeat(64),
  authorityModel: 'AI_OPERATED' as const,
  authorityManifestHash: 'c'.repeat(64),
  status: 'LABELING' as const,
  sourceCutoffAt: '2026-09-11T08:00:00.000Z',
  participantCount: 5,
  sourceItemCount: 600,
  currentWaveNumber: 1,
  requiredTarget: 600,
  maximumTarget: 600,
  labeledCount: 420,
  overlapStatus: 'PASS' as const,
  pendingOverlapCount: 0,
  readinessHash: null,
  contaminationStatus: 'CLEAN' as const,
  publishedDatasetId: null,
  publishedRevisionId: null,
  publishedReleaseHash: null,
  aggregateRevision: 17,
  updatedAt: '2026-09-11T08:30:00.000Z',
};

const goldenProgress = (
  overrides: Partial<PushQualityGoldenDatasetProgressV1> = {},
): PushQualityGoldenDatasetProgressV1 => ({
  projectId: project.id,
  programId: goldenDataset.programId,
  published: 0,
  ready: 0,
  blocked: 0,
  inProgress: 1,
  total: 1,
  allPublished: false,
  stage: 'ANNOTATION',
  runStatus: 'RUNNING',
  stageCompleted: 420,
  stageRequired: 600,
  sourceItemCount: 600,
  requiredSourceItemCount: 600,
  annotationUnitCount: 600,
  reviewVoteCount: 840,
  oracleCount: 420,
  readinessDatasetCount: 0,
  releaseCandidateCount: 0,
  completedControlCount: 0,
  failedControlCount: 0,
  publishedRevisionCount: 0,
  currentEvaluatorCode: goldenDataset.evaluatorCode,
  startedAt: '2026-09-11T08:00:00.000Z',
  updatedAt: '2026-09-11T08:30:00.000Z',
  activityFresh: true,
  staleAfterSeconds: 900,
  failureCode: null,
  ...overrides,
});

const canonicalGoldenDataset = (): PushDatasetSummary => ({
  id: goldenDataset.id,
  projectId: goldenDataset.projectId,
  name: `Golden-набор · ${goldenDataset.evaluatorCode}`,
  description: `Независимый эталонный набор для проверки ${goldenDataset.evaluatorCode}.`,
  purpose: 'HELD_OUT',
  status: 'ACTIVE',
  revision: goldenDataset.aggregateRevision,
  readyRevision: null,
  itemCount: goldenDataset.sourceItemCount,
  labeledItemCount: goldenDataset.labeledCount,
  createdAt: goldenDataset.sourceCutoffAt,
  updatedAt: goldenDataset.updatedAt,
  subject: pushMessageEvaluatorSubjectSchema(),
  golden: {
    programId: goldenDataset.programId,
    evaluatorCode: goldenDataset.evaluatorCode,
    anchorEvaluatorVersionId: goldenDataset.anchorEvaluatorVersionId,
    anchorEvaluatorVersionNumber: goldenDataset.anchorEvaluatorVersionNumber,
    lifecycleStage: goldenDataset.status,
    sourceCutoffAt: goldenDataset.sourceCutoffAt,
    sourceItemCount: goldenDataset.sourceItemCount,
    labeledItemCount: goldenDataset.labeledCount,
    readinessReady: goldenDataset.readinessHash !== null,
    materialized: false,
    published: goldenDataset.publishedDatasetId !== null,
  },
});

const goldenPipelineRun = (
  overrides: Partial<PushQualityGoldenPipelineRunV1> = {},
): PushQualityGoldenPipelineRunV1 => ({
  id: '25000000-0000-0000-0000-000000000060',
  projectId: project.id,
  programId: goldenDataset.programId,
  configurationFingerprint: 'd'.repeat(64),
  stage: 'ANNOTATION',
  status: 'RUNNING',
  completedCount: 14,
  requiredCount: 60,
  sourceItemCount: 36_000,
  packetCount: 360,
  currentEvaluatorCode: goldenDataset.evaluatorCode,
  failureCode: null,
  workerId: 'ai-golden:fixture',
  fenceGeneration: 3,
  leaseUntil: new Date(Date.now() + 1_200_000).toISOString(),
  heartbeatAt: new Date().toISOString(),
  revision: 42,
  startedAt: new Date(Date.now() - 3_600_000).toISOString(),
  updatedAt: new Date().toISOString(),
  completedAt: null,
  datasets: [{
    goldenDatasetId: goldenDataset.id,
    evaluatorCode: goldenDataset.evaluatorCode,
    stage: 'ANNOTATION',
    status: 'RUNNING',
    completedCount: 0,
    requiredCount: 1,
    failureCode: null,
    revision: 5,
    updatedAt: new Date().toISOString(),
  }],
  ...overrides,
});

const evaluatorBinding = (
  evaluatorCode = 'READABILITY',
  index = 1,
): profileApi.PushEvaluatorProfileV1EvaluatorBinding => ({
  evaluatorCode,
  familyCode: 'CONTENT',
  taskType: 'CONFIGURABLE_EVALUATOR_EXECUTE',
  evaluatorVersionId: `evaluator-version-${index}`,
  evaluatorVersion: index,
  definitionDigest: 'a'.repeat(64),
  executionConfiguration: {
    configurationVersion: 'push-configurable-evaluator-runtime-v1',
    mechanism: 'LLM',
    inputs: [],
    output: {
      schemaVersion: 'configurable-evaluator-score-v2',
      evidenceRequired: false,
    },
    failureAction: 'ABSTAIN',
  },
});

const storedPublication = (
  bindings: profileApi.PushEvaluatorProfileV1EvaluatorBinding[] = [evaluatorBinding()],
): profileApi.PushEvaluatorProfileV1StoredPublication => ({
  id: 'publication-1',
  publication: {
    publicationVersion: 'push-evaluator-profile-v1-publication-v1',
    projectId: project.id,
    profileId: 'profile-1',
    profileVersion: 3,
    bindings,
    executionPlanDigest: 'b'.repeat(64),
    publishedAt: '2026-08-16T09:00:00.000Z',
  },
  publishedBy: 'owner',
  persistedAt: '2026-08-16T09:00:00.000Z',
});

let datasets: PushDataset[];
let canonicalGoldenDatasets: PushDatasetSummary[];
let canonicalGoldenProgress: PushQualityGoldenDatasetProgressV1 | null;

const includeGoldenInCatalog = (
  progress: PushQualityGoldenDatasetProgressV1 = goldenProgress(),
) => {
  canonicalGoldenDatasets = [canonicalGoldenDataset()];
  canonicalGoldenProgress = progress;
};

beforeEach(() => {
  vi.mocked(inferenceApi.listPushGoldenInferences).mockResolvedValue([]);
  datasets = [regressionDataset()];
  canonicalGoldenDatasets = [];
  canonicalGoldenProgress = null;
  useTestCasesStore.setState({ selectedProjectId: project.id });
  vi.mocked(pushApi.listPushEvaluationProjects).mockResolvedValue([project]);
  vi.mocked(pushApi.listPushEvaluationProfiles).mockResolvedValue([{
    id: 'profile-1',
    profileFamilyId: 'profile-family-1',
    name: 'Основной профиль',
    version: 3,
    defaultProfile: true,
    aiMode: 'ADVISORY',
    apiVersion: 'v1',
  }]);
  vi.mocked(testCaseApi.getProjects).mockResolvedValue([project]);
  vi.mocked(datasetApi.listPushDatasetsMvp).mockImplementation(async () => {
    const rows = new Map<string, PushDatasetSummary>();
    datasets.forEach(({ items: _items, ...summary }) => rows.set(summary.id, summary));
    canonicalGoldenDatasets.forEach(summary => rows.set(summary.id, summary));
    return {
      projectId: project.id,
      datasets: [...rows.values()],
      goldenProgramProgress: canonicalGoldenProgress,
    };
  });
  vi.mocked(datasetApi.getPushDatasetMvp).mockImplementation(async (_projectId, datasetId) => (
    datasets.find(dataset => dataset.id === datasetId) ?? null
  ));
  vi.mocked(datasetApi.listPushDatasetTestRevisions).mockResolvedValue([]);
  vi.mocked(datasetApi.listPushDatasetTestRuns).mockResolvedValue([]);
  vi.mocked(datasetApi.getPushGoldenWorkingRevisionGate).mockResolvedValue(null);
  vi.mocked(datasetApi.listPushDatasetTestRunItems).mockResolvedValue([]);
  vi.mocked(goldenApi.listCurrentPushGoldenDatasets).mockResolvedValue(null);
  vi.mocked(goldenApi.getCurrentPushGoldenPipelineRunOrNull)
    .mockResolvedValue(null);
  vi.mocked(goldenApi.listPushGoldenPipelineRunHistory)
    .mockResolvedValue({ runs: [] });
  vi.mocked(goldenApi.listPushGoldenDatasets).mockResolvedValue({
    progress: goldenProgress(),
    datasets: [goldenDataset],
  });
  vi.mocked(goldenApi.getPushGoldenDatasetOrNull).mockResolvedValue(null);
  vi.mocked(goldenApi.listPushGoldenDatasetValues).mockResolvedValue({
    goldenDatasetId: goldenDataset.id,
    evaluatorCode: goldenDataset.evaluatorCode,
    offset: 0,
    limit: 100,
    total: 0,
    nextOffset: null,
    items: [],
  });
  vi.mocked(qualityHttp.getPushEvaluatorQualityRuntimeCapabilities)
    .mockResolvedValue({} as never);
  vi.mocked(profileApi.getPushEvaluatorProfileV1Publication)
    .mockResolvedValue(storedPublication());
  vi.mocked(evaluatorApi.getGlobalPushEvaluator).mockResolvedValue({
    etag: '"global-1"',
    resource: {
      contractVersion: 'push-global-evaluator-contract-v1',
      definition: {
        evaluatorCode: 'READABILITY', familyCode: 'CONTENT', label: 'Читаемость',
        description: 'Проверяет читаемость.', lifecycleState: 'ACTIVE',
        definitionRevision: 2, currentVersionId: 'evaluator-version-1',
        productionVersionId: 'evaluator-version-1', updatedAt: '2026-08-16T09:00:00.000Z',
      },
      versions: [{
        versionId: 'evaluator-version-1', version: 4, baseVersionId: null,
        contentDigest: 'c'.repeat(64), promptDigest: 'd'.repeat(64),
        current: true, production: true, createdBy: 'owner',
        createdAt: '2026-08-16T09:00:00.000Z',
      }],
    },
  });
  vi.mocked(evaluatorApi.listProjectPushEvaluatorDefinitions).mockResolvedValue({
    contractVersion: 'push-global-evaluator-contract-v1',
    evaluators: [
      {
        evaluatorCode: 'TONE_OF_VOICE',
        familyCode: 'CONTENT',
        label: 'Тональность',
        description: 'Проверяет тональность.',
        executionMechanism: 'LLM',
        lifecycleState: 'ACTIVE',
        definitionRevision: 1,
        currentVersionId: 'evaluator-version-tone',
        productionVersionId: 'evaluator-version-tone',
        createdAt: '2026-08-16T08:00:00.000Z',
        updatedAt: '2026-08-16T09:00:00.000Z',
      },
      {
        evaluatorCode: 'TOV_LETTER_YO',
        familyCode: 'CONTENT',
        label: 'Буква ё',
        description: 'Проверяет употребление буквы ё.',
        executionMechanism: 'LLM',
        lifecycleState: 'ACTIVE',
        definitionRevision: 1,
        currentVersionId: 'evaluator-version-yo',
        productionVersionId: 'evaluator-version-yo',
        createdAt: '2026-08-16T08:00:00.000Z',
        updatedAt: '2026-08-16T09:00:00.000Z',
      },
    ],
  });
  vi.mocked(datasetApi.createPushDatasetMvp).mockImplementation(async (projectId, input) => {
    const created: PushDataset = {
      id: '20000000-0000-0000-0000-000000000002',
      projectId,
      ...input,
      status: 'ACTIVE',
      revision: 1,
      readyRevision: null,
      itemCount: 0,
      labeledItemCount: 0,
      createdAt: '2026-08-16T10:00:00.000Z',
      updatedAt: '2026-08-16T10:00:00.000Z',
      subject: pushMessageEvaluatorSubjectSchema(),
      items: [],
    };
    datasets = [created, ...datasets];
    return created;
  });
  vi.mocked(datasetApi.updatePushDatasetMvp).mockImplementation(async (
    _projectId,
    datasetId,
    revision,
    input,
  ) => {
    const current = datasets.find(dataset => dataset.id === datasetId)!;
    const updated: PushDataset = {
      ...current,
      ...input,
      revision: revision + 1,
      updatedAt: '2026-08-16T10:30:00.000Z',
    };
    datasets = datasets.map(dataset => dataset.id === datasetId ? updated : dataset);
    const { items: _items, ...summary } = updated;
    return summary;
  });
  vi.mocked(datasetApi.deletePushDatasetMvp).mockImplementation(async (
    _projectId,
    datasetId,
  ) => {
    datasets = datasets.filter(dataset => dataset.id !== datasetId);
  });
  vi.mocked(datasetApi.updatePushDatasetItemMvp).mockImplementation(async (
    _projectId,
    dataset,
    item,
    input,
  ) => {
    const updatedItem = {
      ...item,
      ...input,
      revision: dataset.revision + 1,
      updatedAt: '2026-08-16T10:31:00.000Z',
    };
    datasets = datasets.map(current => current.id === dataset.id ? {
      ...current,
      revision: current.revision + 1,
      updatedAt: updatedItem.updatedAt,
      items: current.items.map(value => value.id === item.id ? updatedItem : value),
    } : current);
    return updatedItem;
  });
  vi.mocked(datasetApi.deletePushDatasetItemMvp).mockImplementation(async (
    _projectId,
    datasetId,
    itemId,
  ) => {
    datasets = datasets.map(dataset => dataset.id === datasetId ? {
      ...dataset,
      revision: dataset.revision + 1,
      itemCount: dataset.itemCount - 1,
      labeledItemCount: dataset.labeledItemCount - 1,
      items: dataset.items.filter(item => item.id !== itemId),
    } : dataset);
  });
  window.history.replaceState(
    {},
    '',
    `/ai-agent-testing/push-quality/datasets?projectId=${project.id}`,
  );
});

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
  window.history.replaceState({}, '', '/');
});

describe('PushDatasetsPage', () => {
  it('shows preparation history on the existing dataset calls tab without a working revision', async () => {
    vi.mocked(goldenApi.getPushGoldenDatasetOrNull).mockResolvedValue(goldenDataset);
    vi.mocked(goldenApi.listCurrentPushGoldenDatasets).mockResolvedValue({
      progress: goldenProgress(), datasets: [goldenDataset],
    });
    window.history.replaceState({}, '',
      `/ai-agent-testing/push-quality/datasets/${goldenDataset.id}?projectId=${project.id}#push-dataset-section-calls`);
    renderPushQualityTest(<PushDatasetsPage />);
    await screen.findByRole('region', { name: 'История подготовки датасета' });
    expect(screen.getByRole('link', { name: 'История вызовов' }).getAttribute('aria-selected')).toBe('true');
    await waitFor(() => expect(inferenceApi.listPushGoldenInferences).toHaveBeenCalledWith(
      project.id, goldenDataset.id, undefined, expect.any(AbortSignal)));
    expect(window.location.pathname).toBe(`/ai-agent-testing/push-quality/datasets/${goldenDataset.id}`);
    expect(screen.queryByText('История пока пуста')).toBeNull();
  });

  it('opens a preparation call in the unified portal drawer without changing the dataset route', async () => {
    const call: inferenceApi.PushGoldenInference = {
      id: 'preparation-call-rail-1',
      goldenDatasetId: goldenDataset.id,
      evaluatorCode: goldenDataset.evaluatorCode,
      evaluatorVersionId: goldenDataset.anchorEvaluatorVersionId,
      stage: 'ANNOTATION',
      role: 'REVIEWER_A',
      attempt: 2,
      settings: null,
      state: 'RECORDED',
      failureCode: null,
      fingerprint: 'e'.repeat(64),
      revision: 3,
      createdAt: '2026-09-14T10:00:00.000Z',
      updatedAt: '2026-09-14T10:00:01.000Z',
      origin: 'RECORDED_CALL',
      requestAvailable: false,
      responseAvailable: false,
      requestMissingReason: 'EXACT_REQUEST_NOT_RECORDED',
    };
    vi.mocked(goldenApi.getPushGoldenDatasetOrNull).mockResolvedValue(goldenDataset);
    vi.mocked(goldenApi.listCurrentPushGoldenDatasets).mockResolvedValue({
      progress: goldenProgress(), datasets: [goldenDataset],
    });
    vi.mocked(inferenceApi.listPushGoldenInferences).mockResolvedValue([call]);
    window.history.replaceState({}, '',
      `/ai-agent-testing/push-quality/datasets/${goldenDataset.id}?projectId=${project.id}#push-dataset-section-calls`);

    renderPushQualityTest(<PushDatasetsPage />);

    const historyTable = await screen.findByRole('table', {
      name: 'Вызовы подготовки датасета',
    });
    const trigger = within(historyTable).getByRole('button', {
      name: `Открыть вызов ${call.id}`,
    });
    fireEvent.click(trigger);
    const rail = await screen.findByTestId('push-dataset-selection-preparation');
    expect(rail.getAttribute('data-inline')).toBeNull();
    expect(rail.parentElement).toBe(document.body);
    expect(window.location.pathname).toBe(
      `/ai-agent-testing/push-quality/datasets/${goldenDataset.id}`,
    );
    expect(within(rail).getByRole('heading', {
      name: 'Разметка · Разметчик А',
    })).toBeTruthy();
    expect(within(rail).getByText(/История вызова хранится в БД/)).toBeTruthy();
    expect(screen.queryByRole('heading', {
      name: 'Подробности вызова подготовки',
    })).toBeNull();
    fireEvent.click(within(rail).getByRole('button', { name: 'Закрыть панель' }));
    expect(screen.queryByTestId('push-dataset-selection-preparation')).toBeNull();
    await waitFor(() => expect(document.activeElement?.getAttribute('aria-label')).toBe(
      `Открыть вызов ${call.id}`,
    ));
  });

  it('shows a project-scoped catalog backed by the server API', async () => {
    renderPushQualityTest(<PushDatasetsPage />);

    expect(await screen.findByRole('heading', { name: 'Датасеты' })).toBeTruthy();
    expect(screen.getByText('О хранении данных')).toBeTruthy();
    await waitFor(() => expect(
      screen.getAllByText('Регрессия промо-пушей'),
    ).toHaveLength(1));
    expect(screen.getByRole('tab', { name: 'Датасеты' }).getAttribute('aria-selected'))
      .toBe('true');
    expect(screen.getByRole('button', { name: 'Новый датасет' })).toBeTruthy();
    expect(screen.queryByRole('link', { name: 'Golden-набор' })).toBeNull();
    const catalogTable = screen.getByRole('table', { name: 'Датасеты проекта' });
    for (const header of within(catalogTable).getAllByRole('columnheader')) {
      expect(header.getAttribute('aria-label')).toBeTruthy();
    }
    const catalogInformation = screen.getByRole('complementary', { name: 'Информация о датасетах' });
    expect(within(catalogInformation).getByText('О хранении данных')).toBeTruthy();
    expect(within(catalogInformation).queryByRole('table', { name: 'Датасеты проекта' })).toBeNull();
    const catalogSection = catalogTable.closest<HTMLElement>(
      '[data-table-section="true"]',
    );
    const catalogPage = catalogTable.closest<HTMLElement>('main');
    const catalogToolbar = catalogSection?.querySelector<HTMLElement>(
      '[data-table-toolbar="true"]',
    );
    expect(catalogSection).toBeTruthy();
    expect(catalogPage?.className).toContain('tablePageWorkspace');
    expect(catalogToolbar).toBeTruthy();
    expect(catalogToolbar?.contains(screen.getByRole('searchbox', {
      name: 'Поиск датасетов',
    }))).toBe(true);
    expect(screen.getByRole('group', {
      name: 'Сортировка таблицы: Датасет, по возрастанию',
    })).toBeTruthy();
    expect(screen.getByRole('button', {
      name: 'Обновить датасеты',
    })).toBeTruthy();
    expect(screen.getByRole('button', {
      name: 'Настройка колонок: 14 из 14',
    })).toBeTruthy();
    expect(screen.queryByRole('list', { name: 'Датасеты проекта' })).toBeNull();
    expect(within(catalogTable)
      .getByRole('columnheader', { name: 'Датасет' })
      .getAttribute('aria-sort')).toBe('ascending');
    expect(within(catalogTable)
      .getByRole('slider', { name: 'Изменить ширину столбца «Датасет»' })
      .getAttribute('aria-valuenow')).toBe('245');
    expect(within(catalogTable).getByRole('columnheader', { name: 'Описание' }))
      .toBeTruthy();
    expect(within(catalogTable).getByRole('columnheader', { name: 'Создано' }))
      .toBeTruthy();
    expect(within(catalogTable).getByRole('columnheader', { name: 'Обновлено' }))
      .toBeTruthy();
    const createdTime = catalogTable.querySelector<HTMLTimeElement>(
      'time[datetime="2026-08-16T09:00:00.000Z"]',
    );
    const updatedTime = catalogTable.querySelector<HTMLTimeElement>(
      'time[datetime="2026-08-16T09:30:00.000Z"]',
    );
    expect(createdTime?.textContent).toMatch(/16\.08\.2026 \d{2}:00:00/);
    expect(updatedTime?.textContent).toMatch(/16\.08\.2026 \d{2}:30:00/);
    const catalogRow = catalogTable.querySelector(
      `[role="row"][data-row-id="${regressionDataset().id}"]`,
    );
    expect(catalogRow?.querySelector('[data-column-key="name"]')?.textContent)
      .toBe('Регрессия промо-пушей');
    expect(catalogRow?.querySelector('[data-column-key="description"]')?.textContent)
      .toBe('Базовые позитивные и критические примеры.');
    const datasetNameCell = catalogRow?.querySelector<HTMLElement>(
      '[data-column-key="name"]',
    );
    const datasetLink = within(datasetNameCell as HTMLElement).getByRole('link', {
      name: 'Регрессия промо-пушей',
    });
    expect(datasetLink.className).toContain('titleLink');

    fireEvent.click(datasetNameCell as HTMLElement);
    expect(window.location.pathname).toBe('/ai-agent-testing/push-quality/datasets');
    expect(datasetApi.getPushDatasetMvp).not.toHaveBeenCalled();

    fireEvent.click(datasetLink);
    expect(window.location.pathname).toContain(`/datasets/${regressionDataset().id}`);
  });

  it('shows every Golden dataset as an independent row on the unified route', async () => {
    includeGoldenInCatalog(goldenProgress({
      inProgress: 60,
      total: 60,
      sourceItemCount: 36_000,
      requiredSourceItemCount: 36_000,
      annotationUnitCount: 7_200,
      reviewVoteCount: 1_214,
      oracleCount: 498,
      stageCompleted: 498,
      stageRequired: 7_200,
    }));
    vi.mocked(goldenApi.listCurrentPushGoldenDatasets).mockResolvedValue({
      progress: goldenProgress({
        inProgress: 60,
        total: 60,
        sourceItemCount: 36_000,
        requiredSourceItemCount: 36_000,
        annotationUnitCount: 7_200,
        reviewVoteCount: 1_214,
        oracleCount: 498,
        stageCompleted: 498,
        stageRequired: 7_200,
      }),
      datasets: [goldenDataset],
    });

    renderPushQualityTest(<PushDatasetsPage />);

    const link = await screen.findByRole('link', {
      name: 'Golden-набор · TOV_LETTER_YO',
    });
    expect(link.getAttribute('href')).toBe(
      `/ai-agent-testing/push-quality/datasets/${goldenDataset.id}?projectId=${project.id}`,
    );
    const row = link.closest('[role="row"]');
    expect(row?.textContent).toContain('Golden · проверка');
    expect(row?.textContent).toContain('420 / 600');
    expect(row?.textContent).toContain('r17');
    const progress = screen.getByRole('region', {
      name: 'Прогресс подготовки Golden-наборов',
    });
    expect(within(progress).getByText('Машинная разметка')).toBeTruthy();
    expect(within(progress).getByText('Выполняется')).toBeTruthy();
    expect(within(progress).getByText('1 214')).toBeTruthy();
    expect(within(progress).getByText('498 / 7 200')).toBeTruthy();
    expect(progress.textContent?.replaceAll('\u00a0', ' '))
      .toContain('36 000 / 36 000');
    const meter = within(progress).getByRole('progressbar');
    expect(meter.getAttribute('value')).toBe('498');
    expect(meter.getAttribute('max')).toBe('7200');
    expect(screen.queryByRole('link', { name: 'Golden-набор' })).toBeNull();
  });

  it('shows complete Golden catalog facts and finds an evaluator by code', async () => {
    includeGoldenInCatalog();

    renderPushQualityTest(<PushDatasetsPage />);

    const table = await screen.findByRole('table', { name: 'Датасеты проекта' });
    for (const name of [
      'Проверка / версия',
      'Этап источника / разметки',
      'Строки',
      'Готовность',
      'Контроль',
      'Публикация',
      'Обновлено',
    ]) {
      expect(within(table).getByRole('columnheader', { name })).toBeTruthy();
    }
    const row = table.querySelector<HTMLElement>(
      `[role="row"][data-row-id="${goldenDataset.id}"]`,
    );
    expect(row?.querySelector('[data-column-key="evaluator"]')?.textContent)
      .toContain('TOV_LETTER_YO · v4');
    expect(row?.querySelector('[data-column-key="goldenStage"]')?.textContent)
      .toContain('Идёт разметка');
    expect(row?.querySelector('[data-column-key="goldenRows"]')?.textContent)
      .toContain('600 / 420');
    expect(row?.querySelector('[data-column-key="goldenReadiness"]')?.textContent)
      .toContain('Не готов');
    expect(row?.querySelector('[data-column-key="goldenControl"]')?.textContent)
      .toContain('Не начат');
    expect(row?.querySelector('[data-column-key="goldenPublication"]')?.textContent)
      .toContain('Не опубликован');
    const changed = row?.querySelector<HTMLTimeElement>(
      'time[datetime="2026-09-11T08:30:00.000Z"]',
    );
    expect(changed?.textContent).toMatch(/11\.09\.2026 \d{2}:30:00/);

    fireEvent.change(screen.getByRole('searchbox', { name: 'Поиск датасетов' }), {
      target: { value: 'TOV_LETTER_YO' },
    });
    expect(await screen.findByRole('link', {
      name: 'Golden-набор · TOV_LETTER_YO',
    })).toBeTruthy();
  });

  it.each([
    ['NOT_STARTED', 'NOT_STARTED', 'Не запускалось', 'Прогон не запускался'],
    ['FAILED', 'CONTROL', 'Завершено с ошибкой', 'Независимый контроль'],
  ] as const)('shows persisted %s without inventing a running pipeline', async (
    runStatus, stage, statusLabel, stageLabel,
  ) => {
    includeGoldenInCatalog(goldenProgress({
      runStatus, stage, stageCompleted: 0, stageRequired: 0, activityFresh: false,
    }));
    vi.mocked(goldenApi.getCurrentPushGoldenPipelineRunOrNull).mockResolvedValue(null);
    vi.mocked(goldenApi.listCurrentPushGoldenDatasets).mockResolvedValue({
      progress: goldenProgress({
        runStatus, stage, stageCompleted: 0, stageRequired: 0, activityFresh: false,
      }),
      datasets: [goldenDataset],
    });

    renderPushQualityTest(<PushDatasetsPage />);

    const progress = await screen.findByRole('region', {
      name: 'Прогресс подготовки Golden-наборов',
    });
    expect(within(progress).getByText(statusLabel)).toBeTruthy();
    expect(within(progress).getByText(stageLabel)).toBeTruthy();
    expect(within(progress).queryByText('Выполняется')).toBeNull();
    expect(within(progress).queryByText('Нет свежей активности')).toBeNull();
    expect(progress.getAttribute('data-golden-pipeline-status')).toBe(runStatus);
    if (runStatus === 'NOT_STARTED') {
      expect(within(progress).queryByText(/^Прошло:/)).toBeNull();
    }
  });

  it('prefers durable fenced progress while retaining live DB counters', async () => {
    includeGoldenInCatalog(goldenProgress({
      total: 60,
      sourceItemCount: 36_000,
      requiredSourceItemCount: 36_000,
      annotationUnitCount: 7_200,
      reviewVoteCount: 3_815,
      oracleCount: 1_717,
    }));
    vi.mocked(goldenApi.listCurrentPushGoldenDatasets).mockResolvedValue({
      progress: goldenProgress({
        total: 60,
        sourceItemCount: 36_000,
        requiredSourceItemCount: 36_000,
        annotationUnitCount: 7_200,
        reviewVoteCount: 3_815,
        oracleCount: 1_717,
      }),
      datasets: [goldenDataset],
    });
    vi.mocked(goldenApi.getCurrentPushGoldenPipelineRunOrNull)
      .mockResolvedValue(goldenPipelineRun({
        stage: 'CONTROL',
        completedCount: 7,
        requiredCount: 60,
        currentEvaluatorCode: 'TOV_LETTER_YO',
        packetCount: 411,
      }));

    renderPushQualityTest(<PushDatasetsPage />);

    const progress = await screen.findByRole('region', {
      name: 'Прогресс подготовки Golden-наборов',
    });
    expect(within(progress).getByText('Независимый контроль')).toBeTruthy();
    expect(progress.textContent?.replaceAll('\u00a0', ' '))
      .toContain('7 из 60');
    expect(within(progress).getByText('3 815')).toBeTruthy();
    expect(within(progress).getByText('1 717 / 7 200')).toBeTruthy();
    expect(within(progress).getByText('411')).toBeTruthy();
    expect(progress.textContent).toContain('ревизия 42');
    expect(progress.getAttribute('data-golden-pipeline-run-id'))
      .toBe('25000000-0000-0000-0000-000000000060');
  });

  it('shows terminal Golden pipeline history in Russian on the unified page', async () => {
    const currentTerminal = goldenPipelineRun({
      stage: 'COMPLETE',
      status: 'COMPLETED',
      completedCount: 60,
      requiredCount: 60,
      currentEvaluatorCode: null,
      completedAt: '2026-09-12T06:00:00.000Z',
      updatedAt: '2026-09-12T06:00:00.000Z',
    });
    includeGoldenInCatalog(goldenProgress({ total: 60 }));
    vi.mocked(goldenApi.listCurrentPushGoldenDatasets).mockResolvedValue({
      progress: goldenProgress({ total: 60 }),
      datasets: [goldenDataset],
    });
    vi.mocked(goldenApi.getCurrentPushGoldenPipelineRunOrNull)
      .mockResolvedValue(currentTerminal);
    vi.mocked(goldenApi.listPushGoldenPipelineRunHistory).mockResolvedValue({
      runs: [currentTerminal, goldenPipelineRun({
        id: '25000000-0000-0000-0000-000000000061',
        stage: 'COMPLETE',
        status: 'COMPLETED_WITH_REJECTIONS',
        completedCount: 58,
        requiredCount: 60,
        currentEvaluatorCode: null,
        completedAt: '2026-09-11T22:00:00.000Z',
        updatedAt: '2026-09-11T22:00:00.000Z',
      })],
    });

    renderPushQualityTest(<PushDatasetsPage />);

    const history = await screen.findByText('Предыдущие запуски (1)');
    fireEvent.click(history);
    expect(await screen.findByText('Завершено с отклонениями')).toBeTruthy();
    const details = history.closest('details');
    expect(details?.textContent).toContain('58 из 60');
    expect(details?.textContent).not.toContain(currentTerminal.id);
    expect(screen.getByText(
      '25000000-0000-0000-0000-000000000061',
    )).toBeTruthy();
  });

  it('shows an honest stale-activity warning without losing saved counters', async () => {
    includeGoldenInCatalog(goldenProgress({
      activityFresh: false,
      reviewVoteCount: 1_216,
      oracleCount: 499,
      stageCompleted: 499,
    }));
    vi.mocked(goldenApi.listCurrentPushGoldenDatasets).mockResolvedValue({
      progress: goldenProgress({
        activityFresh: false,
        reviewVoteCount: 1_216,
        oracleCount: 499,
        stageCompleted: 499,
      }),
      datasets: [goldenDataset],
    });

    renderPushQualityTest(<PushDatasetsPage />);

    const progress = await screen.findByRole('region', {
      name: 'Прогресс подготовки Golden-наборов',
    });
    expect(within(progress).getByText('Нет свежей активности')).toBeTruthy();
    expect(within(progress).getByRole('alert').textContent)
      .toContain('Сохранённый прогресс не потерян');
    expect(within(progress).getByText('499 / 600')).toBeTruthy();
  });

  it('deduplicates one canonical dataset ID and searches Golden metadata', async () => {
    datasets = [{ ...regressionDataset(), id: goldenDataset.id }];
    includeGoldenInCatalog();
    vi.mocked(goldenApi.listCurrentPushGoldenDatasets).mockResolvedValue({
      progress: goldenProgress(),
      datasets: [goldenDataset],
    });
    vi.mocked(goldenApi.getCurrentPushGoldenPipelineRunOrNull)
      .mockResolvedValue(goldenPipelineRun());

    renderPushQualityTest(<PushDatasetsPage />);

    const table = await screen.findByRole('table', { name: 'Датасеты проекта' });
    expect(table.querySelectorAll(
      `[role="row"][data-row-id="${goldenDataset.id}"]`,
    )).toHaveLength(1);

    fireEvent.change(screen.getByRole('searchbox', { name: 'Поиск датасетов' }), {
      target: { value: goldenDataset.anchorEvaluatorVersionId },
    });
    expect(await screen.findByRole('link', {
      name: 'Golden-набор · TOV_LETTER_YO',
    })).toBeTruthy();
  });

  it('keeps catalog search working when a legacy dataset has incomplete optional metadata', async () => {
    datasets = [{
      ...regressionDataset(),
      description: undefined,
      purpose: 'LEGACY_UNKNOWN',
    } as unknown as PushDataset];
    includeGoldenInCatalog();
    vi.mocked(goldenApi.listCurrentPushGoldenDatasets).mockResolvedValue({
      progress: goldenProgress(),
      datasets: [goldenDataset],
    });

    renderPushQualityTest(<PushDatasetsPage />);

    const search = await screen.findByRole('searchbox', { name: 'Поиск датасетов' });
    fireEvent.change(search, { target: { value: 'Golden-набор' } });

    expect(await screen.findByRole('link', {
      name: 'Golden-набор · TOV_LETTER_YO',
    })).toBeTruthy();
    expect(screen.queryByText('Не удалось отобразить страницу')).toBeNull();
  });

  it('keeps the catalog query and revision on the canonical Golden workspace link', async () => {
    includeGoldenInCatalog();
    vi.mocked(goldenApi.listCurrentPushGoldenDatasets).mockResolvedValue({
      progress: goldenProgress(),
      datasets: [goldenDataset],
    });
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/datasets?projectId=${project.id}&q=TOV_LETTER_YO&revision=${goldenDataset.aggregateRevision}`,
    );

    renderPushQualityTest(<PushDatasetsPage />);

    const search = await screen.findByRole('searchbox', { name: 'Поиск датасетов' });
    expect((search as HTMLInputElement).value).toBe('TOV_LETTER_YO');
    const link = await screen.findByRole('link', {
      name: 'Golden-набор · TOV_LETTER_YO',
    });
    expect(goldenApi.listCurrentPushGoldenDatasets).not.toHaveBeenCalled();
    expect(link.getAttribute('href')).toBe(
      `/ai-agent-testing/push-quality/datasets/${goldenDataset.id}?projectId=${project.id}&q=TOV_LETTER_YO&revision=${goldenDataset.aggregateRevision}`,
    );

    fireEvent.click(link);

    await waitFor(() => expect(window.location.pathname).toBe(
      `/ai-agent-testing/push-quality/datasets/${goldenDataset.id}`,
    ));
    expect(window.location.search).toBe(
      `?projectId=${project.id}&q=TOV_LETTER_YO&revision=${goldenDataset.aggregateRevision}`,
    );
  });

  it('opens Golden lifecycle inside the common dataset workspace route', async () => {
    vi.mocked(goldenApi.getPushGoldenDatasetOrNull).mockResolvedValue(goldenDataset);
    vi.mocked(goldenApi.listCurrentPushGoldenDatasets).mockResolvedValue({
      progress: goldenProgress(),
      datasets: [goldenDataset],
    });
    vi.mocked(goldenApi.getCurrentPushGoldenPipelineRunOrNull)
      .mockResolvedValue(goldenPipelineRun());
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/datasets/${goldenDataset.id}?projectId=${project.id}`,
    );

    renderPushQualityTest(<PushDatasetsPage />);

    expect(await screen.findByRole('heading', {
      name: 'Golden-набор · TOV_LETTER_YO',
    })).toBeTruthy();
    expect(screen.getByText('Единый Golden-датасет')).toBeTruthy();
    expect(screen.getByRole('region', {
      name: 'Прогресс подготовки Golden-наборов',
    })).toBeTruthy();
    expect(await screen.findByText(/Этот набор: Машинная разметка/))
      .toBeTruthy();
    const workspaceTabs = within(screen.getByRole('tablist', { name: 'Разделы датасета' }));
    expect(screen.getByRole('tablist', { name: 'Разделы датасета' })
      .closest('[data-push-quality-navigation-row="true"]')).not.toBeNull();
    const datasetRail = screen.getByRole('complementary', { name: 'Информация о датасете' });
    expect(within(datasetRail).getByRole('region', {
      name: 'Прогресс подготовки Golden-наборов',
    }).className).toContain('goldenPipelineProgressCompact');
    expect(screen.getByRole('region', { name: 'Обзор' })
      .contains(datasetRail)).toBe(false);
    expect(workspaceTabs.getByRole('link', { name: 'Обзор' }).getAttribute('aria-selected'))
      .toBe('true');
    expect(screen.getByTestId('golden-dataset-lifecycle')).toBeTruthy();
    fireEvent.click(workspaceTabs.getByRole('link', { name: 'Жизненный цикл' }));
    expect(screen.getByTestId('golden-dataset-lifecycle').textContent)
      .toBe(goldenDataset.id);
    expect(window.location.pathname).toBe(
      `/ai-agent-testing/push-quality/datasets/${goldenDataset.id}`,
    );
  });

  it('uses ordinary editable values while Golden is still labeling', async () => {
    vi.mocked(goldenApi.getPushGoldenDatasetOrNull).mockResolvedValue({
      ...goldenDataset, status: 'LABELING', publishedDatasetId: null,
    });
    datasets = [{
      ...regressionDataset(), id: goldenDataset.id, itemCount: 2,
      items: [1, 2].map(ordinal => ({
        ...regressionDataset().items[0]!,
        id: `working-value-${ordinal}`, datasetId: goldenDataset.id,
        title: `Ёжик получает скидку ${ordinal}`,
        description: `Текст значения ${ordinal}`,
        labelStatus: 'UNLABELED', evaluatorExpectations: [],
      })),
    }];
    window.history.replaceState({}, '',
      `/ai-agent-testing/push-quality/datasets/${goldenDataset.id}?projectId=${project.id}&tab=items`);
    renderPushQualityTest(<PushDatasetsPage />);
    const table = await screen.findByRole('table', { name: 'Значения Golden-датасета' });
    expect(within(table).getByRole('link', { name: 'Ёжик получает скидку 1' })).toBeTruthy();
    expect(within(table).getByRole('link', { name: 'Ёжик получает скидку 2' })).toBeTruthy();
    expect((screen.getByRole('button', { name: 'Добавить значение' }) as HTMLButtonElement).disabled).toBe(false);
    expect(goldenApi.listPushGoldenDatasetValues).not.toHaveBeenCalled();
    fireEvent.click(within(table).getByRole('link', { name: 'Ёжик получает скидку 1' }));
    expect(await screen.findByRole('button', { name: 'Редактировать значение' })).toBeTruthy();
    expect(screen.getByRole('button', { name: 'Удалить значение' })).toBeTruthy();
  });

  it('does not present the certified Golden status as the state of an edited working revision', async () => {
    const workingDataset: PushDataset = {
      ...regressionDataset(),
      id: goldenDataset.id,
      name: 'Golden-набор · TOV_LETTER_YO',
      revision: 7,
    };
    datasets = [workingDataset];
    vi.mocked(goldenApi.getPushGoldenDatasetOrNull).mockResolvedValue({
      ...goldenDataset,
      status: 'PUBLISHED',
      publishedDatasetId: goldenDataset.id,
      publishedRevisionId: '27000000-0000-0000-0000-000000000060',
      publishedReleaseHash: 'f'.repeat(64),
    });
    vi.mocked(datasetApi.listPushDatasetTestRevisions).mockResolvedValue([]);
    vi.mocked(datasetApi.listPushDatasetTestRuns).mockResolvedValue([]);
    window.history.replaceState({}, '',
      `/ai-agent-testing/push-quality/datasets/${goldenDataset.id}?projectId=${project.id}`);

    renderPushQualityTest(<PushDatasetsPage />);

    const warning = await screen.findByText('Рабочая ревизия требует проверки');
    expect(warning.closest('[data-working-revision-state]')
      ?.getAttribute('data-working-revision-state')).toBe('SNAPSHOT_REQUIRED');
    expect(screen.getByText(/Значения r7 ещё не входят/)).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: 'Открыть запуск' }));
    expect(within(screen.getByRole('tablist', { name: 'Разделы датасета' }))
      .getByRole('link', { name: 'Запуск' }).getAttribute('aria-selected')).toBe('true');
  });

  it('does not attribute an unrelated evaluator run to the Golden working revision', async () => {
    const workingDataset: PushDataset = {
      ...regressionDataset(),
      id: goldenDataset.id,
      name: 'Golden-набор · TOV_LETTER_YO',
      revision: 7,
    };
    datasets = [workingDataset];
    vi.mocked(goldenApi.getPushGoldenDatasetOrNull).mockResolvedValue({
      ...goldenDataset,
      status: 'PUBLISHED',
      publishedDatasetId: goldenDataset.id,
      publishedRevisionId: '27000000-0000-0000-0000-000000000060',
      publishedReleaseHash: 'f'.repeat(64),
    });
    vi.mocked(datasetApi.listPushDatasetTestRevisions).mockResolvedValue([{
      id: 'revision-golden-working', projectId: project.id,
      datasetId: goldenDataset.id, revisionNumber: 1,
      datasetRevision: 7, purpose: 'CALIBRATION', itemCount: 1,
      contentSha256: 'a'.repeat(64), sourceReadyManifestId: null,
      sourceReadyManifestSha256: null, contaminationStatus: 'UNKNOWN', createdBy: 'curator',
      createdAt: '2026-09-14T05:15:00.000Z',
    }]);
    vi.mocked(datasetApi.listPushDatasetTestRuns).mockResolvedValue([{
      id: 'run-unrelated', projectId: project.id,
      datasetId: goldenDataset.id,
      datasetRevisionId: 'revision-golden-working',
      profilePublicationId: 'publication-other', profileId: 'profile-other',
      profileVersion: 1, executionPlanDigest: 'b'.repeat(64), target: 'EVALUATOR_VERSION',
      evaluatorVersions: [{
        evaluatorCode: 'TOV_OTHER',
        evaluatorVersionId: 'evaluator-version-other', evaluatorVersion: 1,
      }],
      purpose: 'CALIBRATION', status: 'COMPLETED', revision: 1,
      attempt: 1, itemCount: 1, completedItemCount: 1, failedItemCount: 0,
      createdAt: '2026-09-14T05:16:00.000Z',
      updatedAt: '2026-09-14T05:17:00.000Z',
      completedAt: '2026-09-14T05:17:00.000Z',
    }]);
    window.history.replaceState({}, '',
      `/ai-agent-testing/push-quality/datasets/${goldenDataset.id}?projectId=${project.id}`);

    renderPushQualityTest(<PushDatasetsPage />);

    const warning = await screen.findByText('Снимок создан, проверка не запускалась');
    expect(warning.closest('[data-working-revision-state]')
      ?.getAttribute('data-working-revision-state')).toBe('RUN_REQUIRED');
  });

  it('shows durable progress and the terminal code of the exact Golden evaluator run', async () => {
    const workingDataset: PushDataset = {
      ...regressionDataset(), id: goldenDataset.id,
      name: 'Golden-набор · TOV_LETTER_YO', revision: 7,
    };
    datasets = [workingDataset];
    vi.mocked(goldenApi.getPushGoldenDatasetOrNull).mockResolvedValue(goldenDataset);
    vi.mocked(datasetApi.listPushDatasetTestRevisions).mockResolvedValue([{
      id: 'revision-golden-working', projectId: project.id,
      datasetId: goldenDataset.id, revisionNumber: 1,
      datasetRevision: 7, purpose: 'CALIBRATION', itemCount: 120,
      contentSha256: 'a'.repeat(64), sourceReadyManifestId: null,
      sourceReadyManifestSha256: null, contaminationStatus: 'UNKNOWN', createdBy: 'curator',
      createdAt: '2026-09-14T05:15:00.000Z',
    }]);
    vi.mocked(datasetApi.listPushDatasetTestRuns).mockResolvedValue([{
      id: 'run-golden-working', projectId: project.id,
      datasetId: goldenDataset.id,
      datasetRevisionId: 'revision-golden-working',
      profilePublicationId: 'publication-golden', profileId: 'profile-1',
      profileVersion: 3, executionPlanDigest: 'b'.repeat(64), target: 'EVALUATOR_VERSION',
      evaluatorVersions: [{
        evaluatorCode: goldenDataset.evaluatorCode,
        evaluatorVersionId: goldenDataset.anchorEvaluatorVersionId,
        evaluatorVersion: goldenDataset.anchorEvaluatorVersionNumber,
      }],
      purpose: 'CALIBRATION', status: 'FAILED', revision: 4,
      attempt: 1, itemCount: 120, completedItemCount: 87, failedItemCount: 1,
      failureCode: 'PUSH_DATASET_TEST_RUN_EXECUTION_FAILED',
      createdAt: '2026-09-14T05:16:00.000Z',
      updatedAt: '2026-09-14T05:17:00.000Z',
      completedAt: '2026-09-14T05:17:00.000Z',
    }]);
    vi.mocked(datasetApi.getPushGoldenWorkingRevisionGate).mockResolvedValue({
      id: 'gate-golden-working', projectId: project.id,
      programId: goldenDataset.programId, goldenDatasetId: goldenDataset.id,
      datasetRevisionId: 'revision-golden-working', datasetRevision: 7,
      datasetContentSha256: 'a'.repeat(64),
      evaluatorCode: goldenDataset.evaluatorCode,
      evaluatorVersionId: goldenDataset.anchorEvaluatorVersionId,
      profilePublicationId: 'publication-golden', testRunId: 'run-golden-working',
      state: 'READINESS_FAILED',
      failureCode: 'PUSH_DATASET_TEST_RUN_EXECUTION_FAILED',
      readiness: {
        requiredItems: 600, immutableItems: 120, labeledItems: 120,
        exactOracleItems: 120, distinctInputs: 120, evaluatedItems: 87,
        exactDecisionMatches: 85,
      },
      revision: 2, createdAt: '2026-09-14T05:16:00.000Z',
      updatedAt: '2026-09-14T05:17:00.000Z',
      completedAt: '2026-09-14T05:17:00.000Z',
    });
    window.history.replaceState({}, '',
      `/ai-agent-testing/push-quality/datasets/${goldenDataset.id}?projectId=${project.id}`);

    renderPushQualityTest(<PushDatasetsPage />);

    const banner = (await screen.findByText(
      'Рабочая ревизия не прошла проверку готовности',
    )).closest('[data-working-revision-state]');
    expect(banner?.getAttribute('data-working-revision-state')).toBe('READINESS_FAILED');
    expect(banner?.getAttribute('data-working-revision-run-id')).toBe('run-golden-working');
    expect(within(banner as HTMLElement).getByRole('progressbar')
      .getAttribute('value')).toBe('87');
    expect(banner?.textContent).toContain('PUSH_DATASET_TEST_RUN_EXECUTION_FAILED');
    expect(banner?.textContent).toContain(goldenDataset.anchorEvaluatorVersionId);
    expect(banner?.textContent).toContain('Неизменяемые: 120 из 600');
  });

  it('shows readiness success without presenting it as Golden publication', async () => {
    const workingDataset: PushDataset = {
      ...regressionDataset(), id: goldenDataset.id,
      name: 'Golden-набор · TOV_LETTER_YO', revision: 8,
    };
    datasets = [workingDataset];
    vi.mocked(goldenApi.getPushGoldenDatasetOrNull).mockResolvedValue(goldenDataset);
    vi.mocked(datasetApi.listPushDatasetTestRevisions).mockResolvedValue([{
      id: 'revision-golden-ready', projectId: project.id,
      datasetId: goldenDataset.id, revisionNumber: 2,
      datasetRevision: 8, purpose: 'CALIBRATION', itemCount: 600,
      contentSha256: 'c'.repeat(64), sourceReadyManifestId: null,
      sourceReadyManifestSha256: null, contaminationStatus: 'UNKNOWN', createdBy: 'server',
      createdAt: '2026-09-14T05:20:00.000Z',
    }]);
    vi.mocked(datasetApi.listPushDatasetTestRuns).mockResolvedValue([{
      id: 'run-golden-ready', projectId: project.id,
      datasetId: goldenDataset.id,
      datasetRevisionId: 'revision-golden-ready',
      profilePublicationId: 'publication-golden', profileId: 'profile-1',
      profileVersion: 3, executionPlanDigest: 'd'.repeat(64), target: 'EVALUATOR_VERSION',
      evaluatorVersions: [{
        evaluatorCode: goldenDataset.evaluatorCode,
        evaluatorVersionId: goldenDataset.anchorEvaluatorVersionId,
        evaluatorVersion: goldenDataset.anchorEvaluatorVersionNumber,
      }],
      purpose: 'CALIBRATION', status: 'COMPLETED', revision: 603,
      attempt: 1, itemCount: 600, completedItemCount: 600, failedItemCount: 0,
      createdAt: '2026-09-14T05:20:00.000Z',
      updatedAt: '2026-09-14T05:40:00.000Z',
      completedAt: '2026-09-14T05:40:00.000Z',
    }]);
    vi.mocked(datasetApi.getPushGoldenWorkingRevisionGate).mockResolvedValue({
      id: 'gate-golden-ready', projectId: project.id,
      programId: goldenDataset.programId, goldenDatasetId: goldenDataset.id,
      datasetRevisionId: 'revision-golden-ready', datasetRevision: 8,
      datasetContentSha256: 'c'.repeat(64),
      evaluatorCode: goldenDataset.evaluatorCode,
      evaluatorVersionId: goldenDataset.anchorEvaluatorVersionId,
      profilePublicationId: 'publication-golden', testRunId: 'run-golden-ready',
      state: 'READINESS_PASSED', failureCode: null,
      readiness: {
        requiredItems: 600, immutableItems: 600, labeledItems: 600,
        exactOracleItems: 600, distinctInputs: 600, evaluatedItems: 600,
        exactDecisionMatches: 600,
      },
      successor: {
        id: 'successor-golden-ready', candidateHash: 'd'.repeat(64),
        state: 'CONTROL_PENDING', controlDatasetId: null,
        controlRevisionId: null, controlRunId: null,
        isolationEvidenceHash: null, decision: null, failureCode: null,
        releasedRevisionId: null, releasedContentSha256: null,
        revision: 1, createdAt: '2026-09-14T05:30:00Z',
        updatedAt: '2026-09-14T05:30:00Z', completedAt: null,
      },
      revision: 2, createdAt: '2026-09-14T05:20:00.000Z',
      updatedAt: '2026-09-14T05:40:00.000Z',
      completedAt: '2026-09-14T05:40:00.000Z',
    });
    window.history.replaceState({}, '',
      `/ai-agent-testing/push-quality/datasets/${goldenDataset.id}?projectId=${project.id}`);

    renderPushQualityTest(<PushDatasetsPage />);

    const banner = (await screen.findByText(
      'Кандидат зафиксирован, контроль ожидает запуска',
    )).closest('[data-working-revision-state]');
    expect(banner?.getAttribute('data-working-revision-state'))
      .toBe('CONTROL_PENDING');
    expect(banner?.textContent).toContain(
      'Версионированный кандидат сохранён в БД. До независимого контроля публикации нет.',
    );
    expect(banner?.textContent).toContain('Точные совпадения: 600');
  });

  it('starts Golden working evaluation only through the special lifecycle and opens history', async () => {
    const workingDataset: PushDataset = {
      ...regressionDataset(),
      id: goldenDataset.id,
      name: 'Golden-набор · TOV_LETTER_YO',
      revision: 7,
    };
    datasets = [workingDataset];
    vi.mocked(qualityHttp.getPushEvaluatorQualityRuntimeCapabilities)
      .mockResolvedValue({ canCurateGolden: true } as never);
    vi.mocked(goldenApi.getPushGoldenDatasetOrNull)
      .mockResolvedValue(goldenDataset);
    vi.mocked(datasetApi.listPushDatasetTestRevisions).mockResolvedValue([]);
    vi.mocked(datasetApi.listPushDatasetTestRuns).mockResolvedValue([]);
    vi.mocked(datasetApi.launchPushGoldenWorkingEvaluation).mockResolvedValue({
      programId: goldenDataset.programId,
      evaluatorCode: goldenDataset.evaluatorCode,
      evaluatorVersionId: goldenDataset.anchorEvaluatorVersionId,
      profilePublicationId: 'publication-golden',
      datasetRevision: {
        id: 'revision-golden-working', projectId: project.id,
        datasetId: goldenDataset.id, revisionNumber: 1,
        datasetRevision: 7, purpose: 'CALIBRATION', itemCount: 1,
        contentSha256: 'a'.repeat(64), sourceReadyManifestId: null,
        sourceReadyManifestSha256: null, contaminationStatus: 'UNKNOWN', createdBy: 'curator',
        createdAt: '2026-09-14T05:15:00.000Z',
      },
      testRun: {
        id: 'run-golden-working', projectId: project.id,
        datasetId: goldenDataset.id,
        datasetRevisionId: 'revision-golden-working',
        profilePublicationId: 'publication-golden', profileId: 'profile-1',
        profileVersion: 3, executionPlanDigest: 'b'.repeat(64), target: 'EVALUATOR_VERSION',
        evaluatorVersions: [], purpose: 'CALIBRATION', status: 'PREPARING',
        revision: 1, attempt: 1, itemCount: 1,
        completedItemCount: 0, failedItemCount: 0,
        createdAt: '2026-09-14T05:15:00.000Z',
        updatedAt: '2026-09-14T05:15:00.000Z',
      },
    });
    window.history.replaceState({}, '',
      `/ai-agent-testing/push-quality/datasets/${goldenDataset.id}?projectId=${project.id}`);

    renderPushQualityTest(<PushDatasetsPage />);
    fireEvent.click(await screen.findByRole('button', {
      name: 'Запустить Golden-проверку',
    }));

    await waitFor(() => expect(
      datasetApi.launchPushGoldenWorkingEvaluation,
    ).toHaveBeenCalledWith(project.id, goldenDataset.id, 7));
    await waitFor(() => expect(within(screen.getByRole('tablist', {
      name: 'Разделы датасета',
    })).getByRole('link', { name: 'История вызовов' }).getAttribute('aria-selected'))
      .toBe('true'));
    expect(screen.getByTestId('push-dataset-selection-run')).toBeTruthy();
    expect(datasetApi.createPushDatasetTestRevision).not.toHaveBeenCalled();
    expect(datasetApi.launchPushDatasetTestRun).not.toHaveBeenCalled();
    expect(datasetApi.launchPushDatasetExactSingleEvaluatorRun)
      .not.toHaveBeenCalled();
  });

  it('opens the Golden evaluator exchange directly and keeps preparation history separate', async () => {
    const workingDataset: PushDataset = {
      ...regressionDataset(),
      id: goldenDataset.id,
      name: 'Golden-набор · TOV_LETTER_YO',
      revision: 7,
    };
    const runId = 'run-golden-history';
    const itemId = 'item-golden-history';
    datasets = [workingDataset];
    vi.mocked(goldenApi.getPushGoldenDatasetOrNull).mockResolvedValue({
      ...goldenDataset,
      status: 'PUBLISHED',
      publishedDatasetId: goldenDataset.id,
      publishedRevisionId: '27000000-0000-0000-0000-000000000060',
      publishedReleaseHash: 'f'.repeat(64),
    });
    vi.mocked(datasetApi.listPushDatasetTestRuns).mockResolvedValue([{
      id: runId,
      projectId: project.id,
      datasetId: goldenDataset.id,
      datasetRevisionId: 'revision-golden-history',
      profilePublicationId: 'publication-golden',
      profileId: 'profile-1',
      profileVersion: 3,
      executionPlanDigest: 'b'.repeat(64),
      target: 'EVALUATOR_VERSION',
      evaluatorVersions: [{
        evaluatorCode: goldenDataset.evaluatorCode,
        evaluatorVersionId: goldenDataset.anchorEvaluatorVersionId,
        evaluatorVersion: goldenDataset.anchorEvaluatorVersionNumber,
      }],
      purpose: 'CALIBRATION',
      status: 'COMPLETED',
      revision: 1,
      attempt: 1,
      itemCount: 1,
      completedItemCount: 1,
      failedItemCount: 0,
      createdAt: '2026-09-14T05:15:00.000Z',
      updatedAt: '2026-09-14T05:16:00.000Z',
      completedAt: '2026-09-14T05:16:00.000Z',
    }]);
    vi.mocked(datasetApi.listPushDatasetTestRunItems).mockResolvedValue([{
      itemId,
      ordinal: 1,
      name: 'Golden item',
      input: { title: '', body: '', insightTitle: null, insightDescription: null },
      status: 'COMPLETED',
      predictions: {},
      quality: {},
      detailsRedacted: false,
      startedAt: '2026-09-14T05:15:00.000Z',
      completedAt: '2026-09-14T05:16:00.000Z',
    }]);
    const exchange: PushSemanticExchangeV1 = {
      contractVersion: 'push-score-explanation-v1',
      runId,
      rowId: 'row-golden-history',
      rowEvaluationId: 'evaluation-golden-history',
      stageAttemptId: 'attempt-golden-history',
      taskType: 'CONFIGURABLE_EVALUATOR_EXECUTE',
      attemptNumber: 1,
      attemptStatus: 'COMPLETED',
      failureReasonCode: null,
      startedAt: '2026-09-14T05:15:00.000Z',
      completedAt: '2026-09-14T05:16:00.000Z',
      retentionDeadline: '2026-10-14T05:16:00.000Z',
      requestState: 'NOT_PRODUCED',
      requestReasonCode: null,
      request: null,
      llmRequestText: null,
      responseState: 'NOT_PRODUCED',
      responseReasonCode: null,
      response: null,
      llmResponseText: null,
      llmResponseUnavailableReason: null,
      rawProviderResponseStored: false,
      reasoningStored: false,
    };
    vi.mocked(datasetApi.getPushDatasetTestRunItemEvaluatorExchange)
      .mockResolvedValue(exchange);
    window.history.replaceState({}, '',
      `/ai-agent-testing/push-quality/datasets/${goldenDataset.id}?projectId=${project.id}`
      + '#push-dataset-section-calls');

    renderPushQualityTest(<PushDatasetsPage />);

    expect(await screen.findByText(
      'Подготовка Golden-данных и выполнение evaluator — разные истории',
    )).toBeTruthy();
    expect(screen.getByText(/Это не evaluator execution trace/)).toBeTruthy();
    expect(screen.getByRole('heading', { name: 'Вызовы подготовки' })).toBeTruthy();
    const runTrigger = await screen.findByRole('list', {
      name: 'История тестовых прогонов',
    });
    fireEvent.click(within(runTrigger).getByRole('button'));

    const rail = await screen.findByTestId('push-dataset-selection-run');
    const traceAction = within(rail).getByRole('button', {
      name: 'Открыть запрос и ответ',
    });
    expect(within(rail).queryByRole('link', {
      name: 'Открыть запрос и ответ',
    })).toBeNull();
    fireEvent.click(traceAction);

    await waitFor(() => expect(
      datasetApi.getPushDatasetTestRunItemEvaluatorExchange,
    ).toHaveBeenCalledWith(
      project.id,
      runId,
      itemId,
      goldenDataset.evaluatorCode,
      expect.any(AbortSignal),
    ));
    expect(within(rail).getByRole('region', {
      name: 'Запрос и ответ тестового прогона',
    })).toBeTruthy();
    expect(within(rail).getByRole('heading', {
      name: 'Запрос к языковой модели',
    })).toBeTruthy();
    expect(within(rail).getByRole('heading', {
      name: 'Ответ языковой модели',
    })).toBeTruthy();
  });

  it('exposes published Golden values through the common CRUD workspace', async () => {
    const publishedDatasetId = '26000000-0000-0000-0000-000000000060';
    const publishedDataset: PushDataset = {
      ...regressionDataset(),
      id: goldenDataset.id,
      name: 'Golden-набор · TOV_LETTER_YO',
      purpose: 'HELD_OUT',
      items: [{
        ...regressionDataset().items[0]!,
        id: '28000000-0000-0000-0000-000000000060',
        datasetId: goldenDataset.id,
        title: 'Опубликованное Golden-значение',
        evaluatorExpectations: [{
          code: goldenDataset.evaluatorCode,
          decision: 'PASS',
          minimumScore: null,
          maximumScore: null,
          findingCodes: [],
        }],
      }],
    };
    const publishedGolden = {
      ...goldenDataset,
      status: 'PUBLISHED' as const,
      labeledCount: 600,
      publishedDatasetId,
      publishedRevisionId: '27000000-0000-0000-0000-000000000060',
      publishedReleaseHash: 'f'.repeat(64),
    };
    datasets = [publishedDataset];
    vi.mocked(goldenApi.getPushGoldenDatasetOrNull)
      .mockResolvedValue(publishedGolden);
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/datasets/${goldenDataset.id}?projectId=${project.id}&tab=items`,
    );

    renderPushQualityTest(<PushDatasetsPage />);

    const addValue = await screen.findByRole('button', {
      name: 'Добавить значение',
    });
    expect(addValue).toBeTruthy();
    fireEvent.click(addValue);
    expect(await screen.findByRole('heading', {
      name: 'Добавить значение',
    })).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: 'Отмена' }));
    const table = screen.getByRole('table', {
      name: 'Значения Golden-датасета',
    });
    const valueLink = within(table).getByRole('link', {
      name: 'Опубликованное Golden-значение',
    });
    expect(valueLink.getAttribute('href')).toContain(
      `/datasets/${goldenDataset.id}/items/28000000-0000-0000-0000-000000000060`,
    );
    fireEvent.click(valueLink);

    expect(window.location.pathname).toBe(
      `/ai-agent-testing/push-quality/datasets/${goldenDataset.id}`,
    );
    expect(await screen.findByTestId('push-dataset-selection-item')).toBeTruthy();
    expect(await screen.findByRole('heading', {
      name: 'Что считается правильным',
    })).toBeTruthy();
    expect(screen.getByRole('button', { name: 'Редактировать значение' })).toBeTruthy();
    expect(screen.getByRole('button', { name: 'Удалить значение' })).toBeTruthy();
  });

  it('keeps a materialized candidate frozen while enabling CRUD on its working head', async () => {
    const materializedDatasetId = '26000000-0000-0000-0000-000000000061';
    const materializedDataset: PushDataset = {
      ...regressionDataset(),
      id: goldenDataset.id,
      name: 'Golden-набор · TOV_LETTER_YO',
      purpose: 'HELD_OUT',
      items: [{
        ...regressionDataset().items[0]!,
        id: '28000000-0000-0000-0000-000000000061',
        datasetId: goldenDataset.id,
        title: 'Размеченное кандидатное значение',
      }],
    };
    const candidateGolden = {
      ...goldenDataset,
      status: 'READY_TO_PUBLISH' as const,
      labeledCount: 120,
      materializedDatasetId,
      materializedRevisionId: '27000000-0000-0000-0000-000000000061',
      publishedDatasetId: null,
      publishedRevisionId: null,
      publishedReleaseHash: null,
    };
    datasets = [materializedDataset];
    vi.mocked(goldenApi.getPushGoldenDatasetOrNull)
      .mockResolvedValue(candidateGolden);
    vi.mocked(goldenApi.listCurrentPushGoldenDatasets).mockResolvedValue({
      progress: goldenProgress(),
      datasets: [candidateGolden],
    });
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/datasets/${goldenDataset.id}?projectId=${project.id}&tab=items`,
    );

    renderPushQualityTest(<PushDatasetsPage />);

    expect(await screen.findByText('Рабочая ревизия Golden-набора'))
      .toBeTruthy();
    expect(screen.getByText('Размеченное кандидатное значение')).toBeTruthy();
    const addValue = screen.getByRole('button', { name: 'Добавить значение' });
    expect((addValue as HTMLButtonElement).disabled).toBe(false);
    fireEvent.click(addValue);
    expect(await screen.findByRole('heading', { name: 'Добавить значение' }))
      .toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: 'Отмена' }));
    fireEvent.click(screen.getByText('Размеченное кандидатное значение'));
    expect(window.location.pathname).toBe(
      `/ai-agent-testing/push-quality/datasets/${goldenDataset.id}`,
    );
    expect(await screen.findByTestId('push-dataset-selection-item')).toBeTruthy();
    expect(await screen.findByRole('heading', {
      name: 'Что считается правильным',
    })).toBeTruthy();
    expect(screen.getByRole('button', { name: 'Редактировать значение' })).toBeTruthy();
    expect(screen.getByRole('button', { name: 'Удалить значение' })).toBeTruthy();
  });

  it('provides create, read and update actions from the dataset row context menu', async () => {
    renderPushQualityTest(<PushDatasetsPage />);
    const table = await screen.findByRole('table', { name: 'Датасеты проекта' });
    const rowSelector = `[role="row"][data-row-id="${regressionDataset().id}"]`;
    const row = table.querySelector<HTMLElement>(rowSelector)!;

    fireEvent.contextMenu(row);
    expect(screen.getByRole('menuitem', { name: 'Открыть' })).toBeTruthy();
    expect(screen.getByRole('menuitem', { name: 'Редактировать' })).toBeTruthy();
    expect(screen.getByRole('menuitem', { name: 'Новый датасет' })).toBeTruthy();
    expect(screen.getByRole('menuitem', { name: 'Удалить' })).toBeTruthy();

    fireEvent.click(screen.getByRole('menuitem', { name: 'Новый датасет' }));
    expect(await screen.findByRole('heading', { name: 'Создать датасет' })).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: 'Отмена' }));

    fireEvent.contextMenu(row);
    fireEvent.click(screen.getByRole('menuitem', { name: 'Редактировать' }));
    expect(await screen.findByRole('heading', { name: 'Редактировать датасет' }))
      .toBeTruthy();
    const nameInput = screen.getByRole('textbox', { name: 'Название датасета' });
    const descriptionInput = screen.getByRole('textbox', { name: 'Описание датасета' });
    expect((nameInput as HTMLInputElement).value).toBe('Регрессия промо-пушей');
    expect((screen.getByRole('combobox', {
      name: 'Назначение датасета',
    }) as HTMLSelectElement).disabled).toBe(true);
    fireEvent.change(nameInput, { target: { value: 'Регрессионный каталог' } });
    fireEvent.change(descriptionInput, { target: { value: 'Обновлённое описание' } });
    fireEvent.click(screen.getByRole('button', { name: 'Сохранить изменения' }));

    await waitFor(() => expect(datasetApi.updatePushDatasetMvp).toHaveBeenCalledWith(
      project.id,
      regressionDataset().id,
      2,
      { name: 'Регрессионный каталог', description: 'Обновлённое описание' },
    ));
    expect(await screen.findByText('Регрессионный каталог')).toBeTruthy();

    fireEvent.contextMenu(table.querySelector<HTMLElement>(rowSelector)!);
    fireEvent.click(screen.getByRole('menuitem', { name: 'Открыть' }));
    await waitFor(() => expect(window.location.pathname).toContain(
      `/datasets/${regressionDataset().id}`,
    ));
  });

  it('configures an ordinary dataset from its workspace and recovers a descriptor conflict without losing the draft', async () => {
    const dataset = regressionDataset();
    renderPushQualityTest(<PushDatasetsPage />);
    const table = await screen.findByRole('table', { name: 'Датасеты проекта' });
    fireEvent.click(within(table).getByRole('link', { name: dataset.name }));
    await screen.findByRole('heading', { name: dataset.name, level: 1 });

    fireEvent.click(screen.getByRole('button', { name: 'Настроить набор' }));
    const form = (await screen.findByRole('heading', {
      name: 'Редактировать датасет',
    })).closest('form')!;
    const description = within(form).getByRole('textbox', {
      name: 'Описание датасета',
    });
    const unsaved = globalThis.crypto.randomUUID();
    fireEvent.change(description, { target: { value: unsaved } });
    vi.mocked(datasetApi.updatePushDatasetMvp).mockRejectedValueOnce(
      Object.assign(new Error('revision changed'), { status: 412 }),
    );
    fireEvent.click(within(form).getByRole('button', { name: 'Сохранить изменения' }));

    expect(await screen.findByRole('button', {
      name: 'Загрузить актуальную ревизию',
    })).toBeTruthy();
    expect((description as HTMLTextAreaElement).value).toBe(unsaved);

    const getCallsBeforeRefresh = vi.mocked(datasetApi.getPushDatasetMvp).mock.calls.length;
    fireEvent.click(screen.getByRole('button', {
      name: 'Загрузить актуальную ревизию',
    }));
    await waitFor(() => expect(
      vi.mocked(datasetApi.getPushDatasetMvp).mock.calls.length,
    ).toBeGreaterThan(getCallsBeforeRefresh));
    expect((description as HTMLTextAreaElement).value).toBe(unsaved);
  });

  it('deletes a dataset from its row context menu after confirmation', async () => {
    renderPushQualityTest(<>
      <PushDatasetsPage />
      <ConfirmationDialogHost />
    </>);
    const table = await screen.findByRole('table', { name: 'Датасеты проекта' });
    const rowSelector = `[role="row"][data-row-id="${regressionDataset().id}"]`;
    fireEvent.contextMenu(table.querySelector<HTMLElement>(rowSelector)!);
    fireEvent.click(screen.getByRole('menuitem', { name: 'Удалить' }));

    const dialog = await screen.findByRole('alertdialog');
    expect(dialog.textContent).toContain('Удалить датасет «Регрессия промо-пушей»?');
    fireEvent.click(within(dialog).getByRole('button', { name: 'Удалить' }));

    await waitFor(() => expect(datasetApi.deletePushDatasetMvp).toHaveBeenCalledWith(
      project.id,
      regressionDataset().id,
      2,
    ));
    await waitFor(() => expect(table.querySelector(rowSelector)).toBeNull());
  });

  it('announces the create panel and restores focus after cancellation', async () => {
    renderPushQualityTest(<PushDatasetsPage />);
    const trigger = await screen.findByRole('button', { name: 'Новый датасет' });

    expect(trigger.getAttribute('aria-controls')).toBeNull();
    expect(trigger.getAttribute('aria-expanded')).toBe('false');
    trigger.focus();
    fireEvent.click(trigger);

    const nameInput = await screen.findByRole('textbox', { name: 'Название датасета' });
    const panelId = trigger.getAttribute('aria-controls');
    expect(panelId).toBeTruthy();
    expect(trigger.getAttribute('aria-expanded')).toBe('true');
    expect(document.getElementById(panelId!)).not.toBeNull();
    expect(nameInput.getAttribute('maxlength')).toBe('160');
    expect(document.activeElement).toBe(nameInput);

    fireEvent.click(screen.getByRole('button', { name: 'Отмена' }));

    await waitFor(() => expect(document.activeElement).toBe(trigger));
    expect(trigger.getAttribute('aria-expanded')).toBe('false');
    expect(trigger.getAttribute('aria-controls')).toBeNull();
    expect(document.getElementById(panelId!)).toBeNull();
  });

  it('requires an explicit published evaluator binding to create HELD_OUT', async () => {
    const exactVersionId = '40000000-0000-4000-8000-000000000002';
    vi.mocked(profileApi.getPushEvaluatorProfileV1Publication).mockResolvedValueOnce(
      storedPublication([{
        ...evaluatorBinding('READABILITY', 1),
        evaluatorVersionId: exactVersionId,
      }]),
    );
    renderPushQualityTest(<PushDatasetsPage />);
    fireEvent.click(await screen.findByRole('button', { name: 'Новый датасет' }));
    const form = (await screen.findByRole('heading', { name: 'Создать датасет' }))
      .closest('form')!;
    const withinForm = within(form);
    fireEvent.change(withinForm.getByRole('textbox', { name: 'Название датасета' }), {
      target: { value: 'Independent control' },
    });
    fireEvent.change(withinForm.getByRole('combobox', { name: 'Назначение датасета' }), {
      target: { value: 'HELD_OUT' },
    });

    const createButton = withinForm.getByRole('button', { name: 'Создать датасет' });
    expect((createButton as HTMLButtonElement).disabled).toBe(true);
    const profileSelect = await withinForm.findByRole('combobox', {
      name: 'Опубликованный профиль и версия',
    });
    await waitFor(() => expect((profileSelect as HTMLSelectElement).disabled).toBe(false));
    fireEvent.change(profileSelect, { target: { value: 'profile-1:3' } });
    await waitFor(() => expect(
      profileApi.getPushEvaluatorProfileV1Publication,
    ).toHaveBeenCalledWith(project.id, 'profile-1', 3));

    const bindingSelect = withinForm.getByRole('combobox', {
      name: 'Опубликованная проверка и точная версия',
    });
    await waitFor(() => expect(
      within(bindingSelect).getByRole('option', {
        name: `READABILITY · версия 1 · ${exactVersionId}`,
      }),
    ).toBeTruthy());
    expect((createButton as HTMLButtonElement).disabled).toBe(true);
    fireEvent.change(bindingSelect, {
      target: { value: `READABILITY:${exactVersionId}` },
    });
    expect((createButton as HTMLButtonElement).disabled).toBe(false);
    fireEvent.click(createButton);

    await waitFor(() => expect(datasetApi.createPushDatasetMvp).toHaveBeenCalledWith(
      project.id,
      {
        name: 'Independent control',
        description: '',
        purpose: 'HELD_OUT',
        targetEvaluatorCode: 'READABILITY',
        anchorEvaluatorVersionId: exactVersionId,
      },
    ));
  });

  it('keeps item creation disabled for a legacy HELD_OUT dataset with unknown target', async () => {
    const legacyHeldOut: PushDataset = {
      ...regressionDataset(),
      purpose: 'HELD_OUT',
      targetEvaluatorCode: null,
      anchorEvaluatorVersionId: null,
    };
    datasets = [legacyHeldOut];
    renderPushQualityTest(<PushDatasetsPage />);

    fireEvent.click(await screen.findByRole('link', { name: legacyHeldOut.name }));
    await screen.findByRole('heading', { name: legacyHeldOut.name, level: 1 });
    fireEvent.click(screen.getByRole('link', { name: 'Значения' }));
    fireEvent.click(screen.getByRole('button', { name: 'Добавить пример' }));

    const form = (await screen.findByRole('heading', { name: 'Добавить пример' }))
      .closest('form')!;
    expect(within(form).getByText(/нет подтверждённой привязки к проверке/)).toBeTruthy();
    const addItemButton = within(screen.getByTestId('push-dataset-selection-editor'))
      .getByRole('button', { name: 'Добавить пример' });
    expect((addItemButton as HTMLButtonElement).disabled).toBe(true);
    expect(datasetApi.createPushDatasetItemMvp).not.toHaveBeenCalled();
  });

  it('turns server validation codes into actionable form errors', async () => {
    vi.mocked(datasetApi.createPushDatasetMvp)
      .mockRejectedValueOnce(new Error('PUSH_DATASET_NAME_INVALID'));
    renderPushQualityTest(<PushDatasetsPage />);

    fireEvent.click(await screen.findByRole('button', { name: 'Новый датасет' }));
    fireEvent.change(screen.getByRole('textbox', { name: 'Название датасета' }), {
      target: { value: 'Некорректный набор' },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Создать датасет' }));

    expect(await screen.findByText('Укажите название датасета длиной от 1 до 160 символов.'))
      .toBeTruthy();
    expect(screen.getByRole('alert')).toBeTruthy();
  });

  it('opens a dataset workspace and an item detail through safe routes', async () => {
    const dataset = datasets[0]!;
    const firstItem = dataset.items[0]!;
    datasets = [{
      ...dataset,
      itemCount: 2,
      labeledItemCount: 2,
      items: [
        firstItem,
        {
          ...firstItem,
          id: '30000000-0000-0000-0000-000000000002',
          title: 'Акция для вас',
          description: 'Персональное предложение уже доступно.',
        },
      ],
    }];
    renderPushQualityTest(<PushDatasetsPage />);
    const datasetButton = await screen.findByRole('link', {
      name: /Регрессия промо-пушей/,
    });
    fireEvent.click(datasetButton);

    await waitFor(() => expect(window.location.pathname).toContain(
      '/push-quality/datasets/20000000-0000-0000-0000-000000000001',
    ));
    await waitFor(() => expect(datasetApi.getPushDatasetMvp).toHaveBeenCalledWith(
      project.id,
      regressionDataset().id,
    ));
    const workspaceTabs = within(await screen.findByRole('tablist', {
      name: 'Разделы датасета',
    }));
    expect(workspaceTabs.getByRole('link', { name: 'Обзор' }).getAttribute('aria-selected'))
      .toBe('true');
    expect(screen.getByRole('tablist', { name: 'Разделы датасета' })
      .closest('[data-push-quality-navigation-row="true"]')).not.toBeNull();
    const datasetRail = screen.getByRole('complementary', { name: 'Информация о датасете' });
    expect(within(datasetRail).getByRole('region', { name: 'Сводка датасета' })).toBeTruthy();
    expect(screen.getByRole('region', { name: 'Обзор' }).contains(datasetRail)).toBe(false);
    expect(screen.getByRole('heading', { name: 'Примеры' })).toBeTruthy();
    const scrollToItems = vi.fn();
    const matchMediaBefore = window.matchMedia;
    window.matchMedia = vi.fn().mockReturnValue({ matches: false });
    Object.defineProperty(screen.getByRole('region', { name: 'Значения' }), 'scrollIntoView', {
      configurable: true,
      value: scrollToItems,
    });
    fireEvent.click(workspaceTabs.getByRole('link', { name: 'Значения' }));
    expect(scrollToItems).toHaveBeenCalledWith({ block: 'start', behavior: 'smooth' });
    window.matchMedia = matchMediaBefore;
    expect(await screen.findByRole('heading', { name: 'Примеры' })).toBeTruthy();
    expect(screen.getByRole('button', { name: 'Добавить пример' })).toBeTruthy();
    const examplesTable = screen.getByRole('table', { name: 'Примеры датасета' });
    expect(examplesTable.closest('[class*="responsiveCards"]')).toBeNull();
    expect(window.location.hash).toBe('#push-dataset-section-items');
    const examplesSection = examplesTable.closest<HTMLElement>(
      '[data-table-section="true"]',
    );
    const examplesToolbar = examplesSection?.querySelector<HTMLElement>(
      '[data-table-toolbar="true"]',
    );
    expect(examplesSection).toBeTruthy();
    expect(examplesToolbar).toBeTruthy();
    expect(examplesTable.closest('main')?.className).toContain('tablePageWorkspace');
    expect(examplesToolbar?.contains(screen.getByRole('searchbox', {
      name: 'Поиск примеров',
    }))).toBe(true);
    expect(screen.getByRole('button', { name: 'Обновить примеры' })).toBeTruthy();
    expect(screen.getByRole('button', {
      name: 'Настройка колонок: 5 из 5',
    })).toBeTruthy();
    expect(within(examplesTable).getByRole('columnheader', {
      name: 'Заголовок пуша',
    }).getAttribute('aria-sort')).toBe('ascending');
    expect(within(examplesTable).getByRole('columnheader', {
      name: 'Текст пуша',
    })).toBeTruthy();
    expect(screen.getByRole('group', {
      name: 'Сортировка таблицы: Заголовок пуша, по возрастанию',
    })).toBeTruthy();
    expect(within(examplesTable).getAllByRole('row')[1]?.textContent)
      .toContain('Акция для вас');
    const firstItemRow = examplesTable.querySelector(
      `[role="row"][data-row-id="${firstItem.id}"]`,
    );
    expect(firstItemRow?.querySelector('[data-column-key="push"]')?.textContent)
      .toBe('Скидка 20% только сегодня');
    expect(firstItemRow?.querySelector('[data-column-key="description"]')?.textContent)
      .toBe('Оформите заказ до 23:59.');
    expect(screen.queryByRole('list', { name: 'Примеры датасета' })).toBeNull();

    const itemButtons = await screen.findAllByRole('link', {
      name: /Скидка 20% только сегодня/,
    });
    fireEvent.click(itemButtons[0]);
    expect(window.location.pathname).toBe(
      `/ai-agent-testing/push-quality/datasets/${dataset.id}`,
    );
    const itemRail = await screen.findByTestId('push-dataset-selection-item');
    expect(itemRail).toBeTruthy();
    expect(within(itemRail).getByRole('heading', {
      name: 'Что отправится в проверку',
    })).toBeTruthy();
    expect(within(itemRail).getByRole('heading', {
      name: 'Что считается правильным',
    })).toBeTruthy();
    expect(within(itemRail).getByText('Интерес к кофе')).toBeTruthy();
    expect(within(itemRail).getByText('Покупал кофе дважды за месяц')).toBeTruthy();
    expect(within(itemRail).getByText('Не передаётся языковой модели')).toBeTruthy();
    expect(within(itemRail).getByRole('heading', {
      name: 'Ожидаемый результат проверки',
    })).toBeTruthy();
    const itemForm = itemRail.querySelector('form[data-panel-mode="view"]');
    expect(itemForm).not.toBeNull();
    const orderedBlocks = Array.from(itemForm!.querySelectorAll('label'))
      .map(label => label.textContent?.replace(/\s*\*\s*$/, '').trim())
      .filter(Boolean);
    expect(orderedBlocks.slice(0, 5)).toEqual([
      'Заголовок push-сообщения',
      'Текст push-сообщения',
      'Название инсайта',
      'Описание инсайта',
      'Ожидаемый результат',
    ]);
    const expectedBlockValues = [
      'Скидка 20% только сегодня',
      'Оформите заказ до 23:59.',
      'Интерес к кофе',
      'Покупал кофе дважды за месяц',
      'Пропустить (PASS)',
    ];
    Array.from(itemForm.querySelectorAll('label')).slice(0, 5).forEach((label, index) => {
      expect(label.parentElement?.querySelector('[role="textbox"]')?.textContent?.trim())
        .toBe(expectedBlockValues[index]);
    });
    for (const field of [
      'ID пользователя', 'Тестовая группа', 'Локаль', 'Платформа',
      'Тип кампании', 'Контекст кампании',
    ]) {
      expect(within(itemRail).queryByText(field)).toBeNull();
    }
    for (const value of [
      'customer-42', 'coffee-cohort', 'ru-RU', 'ANDROID', 'PROMO',
      'Контекст кампании',
    ]) {
      expect(within(itemRail).queryByText(value)).toBeNull();
    }
    expect(screen.queryByRole('heading', { name: 'Ожидаемые результаты по проверкам' })).toBeNull();
    expect(screen.queryByText(/oracle|output evaluator|LLM/i)).toBeNull();
    expect(screen.queryByRole('combobox', { name: 'Код проверки' })).toBeNull();
    expect(screen.queryByText('TONE_OF_VOICE')).toBeNull();
    expect(screen.getByRole('button', { name: 'Редактировать пример' })).toBeTruthy();
  });

  it('creates a universal oracle without an evaluator-code input', async () => {
    const dataset = datasets[0]!;
  vi.mocked(datasetApi.createPushDatasetItemMvp).mockImplementation(async (
    _projectId,
    dataset,
    input,
  ) => ({
    id: '30000000-0000-0000-0000-000000000099',
    datasetId: dataset.id,
      ...input,
      oracleVisible: true,
      labelStatus: 'LABELED',
      tags: [],
      revision: 1,
      updatedAt: '2026-09-11T14:00:00.000Z',
    }));
    renderPushQualityTest(<PushDatasetsPage />);

    fireEvent.click(await screen.findByRole('link', {
      name: /Регрессия промо-пушей/,
    }));
    fireEvent.click(await screen.findByRole('link', { name: 'Значения' }));
    fireEvent.click(screen.getByRole('button', { name: 'Добавить пример' }));
    const form = (await screen.findByRole('heading', { name: 'Добавить пример' }))
      .closest('form')!;
    const itemForm = within(form);
    const itemDrawer = within(screen.getByTestId('push-dataset-selection-editor'));
    fireEvent.change(itemForm.getByRole('textbox', {
      name: 'Заголовок push-сообщения',
    }), { target: { value: 'Ёлка уже рядом' } });
    fireEvent.change(itemForm.getByRole('textbox', {
      name: 'Текст push-сообщения',
    }), { target: { value: 'Ещё один тёплый подарок со скидкой.' } });
    expect(itemForm.queryByRole('button', { name: 'Добавить ожидаемый результат' })).toBeNull();
    expect(itemForm.getAllByRole('region', {
      name: 'Ожидаемый результат проверки',
    })).toHaveLength(1);
    expect(itemForm.queryByRole('combobox', { name: 'Код проверки' })).toBeNull();
    fireEvent.change(itemForm.getByRole('combobox', { name: 'Ожидаемый результат' }), {
      target: { value: 'WARN' },
    });
    fireEvent.change(itemForm.getByRole('combobox', { name: 'Статус разметки' }), {
      target: { value: 'LABELED' },
    });
    fireEvent.click(itemDrawer.getByRole('button', { name: 'Добавить пример' }));

    await waitFor(() => expect(datasetApi.createPushDatasetItemMvp).toHaveBeenCalledWith(
      project.id,
      expect.objectContaining({ id: dataset.id, revision: dataset.revision }),
      expect.objectContaining({
        title: 'Ёлка уже рядом',
        description: 'Ещё один тёплый подарок со скидкой.',
        expectedVerdict: 'WARN',
        evaluatorExpectations: [],
        labelStatus: 'LABELED',
      }),
    ));
    expect(await screen.findByTestId('push-dataset-selection-item')).toBeTruthy();
    expect(screen.getAllByText('Ёлка уже рядом').length).toBeGreaterThan(0);
  });

  it('fails closed instead of rendering an unknown subject as a push editor', async () => {
    const unsupportedDataset: PushDataset = {
      ...regressionDataset(),
      subject: {
        ...pushMessageEvaluatorSubjectSchema(),
        subjectType: 'UNSUPPORTED_AGENT_EVALUATOR',
      },
    };
    datasets = [unsupportedDataset];
    renderPushQualityTest(<PushDatasetsPage />);

    fireEvent.click(await screen.findByRole('link', {
      name: unsupportedDataset.name,
    }));
    fireEvent.click(await screen.findByRole('link', { name: 'Значения' }));
    fireEvent.click(screen.getByRole('button', { name: 'Добавить пример' }));

    const form = (await screen.findByRole('heading', { name: 'Добавить пример' }))
      .closest('form')!;
    expect(within(form).getByText('Схема типа датасета не поддерживается'))
      .toBeTruthy();
    expect(within(form).queryByRole('textbox', {
      name: 'Заголовок push-сообщения',
    })).toBeNull();
    expect(within(form).queryByRole('button', {
      name: 'Добавить пример',
    })).toBeNull();
  });

  it.each([
    [401, 'Недостаточно прав для изменения датасета. Обновите сессию или обратитесь к администратору.'],
    [403, 'Недостаточно прав для изменения датасета. Обновите сессию или обратитесь к администратору.'],
    [409, 'Датасет изменился в другой сессии. Обновите страницу и повторите действие.'],
    [412, 'Датасет изменился в другой сессии. Обновите страницу и повторите действие.'],
    [429, 'Слишком много запросов. Подождите немного и повторите действие.'],
    [500, 'Сервис датасетов временно недоступен. Повторите действие позже.'],
    [503, 'Сервис датасетов временно недоступен. Повторите действие позже.'],
    [400, 'Не удалось сохранить изменения. Проверьте данные и повторите действие.'],
  ])('uses HTTP status %s without parsing digits in error detail and preserves the draft', async (status, message) => {
    const dataset = datasets[0]!;
    const item = dataset.items[0]!;
    // The number in a response detail must never override the typed HTTP status.
    vi.mocked(datasetApi.updatePushDatasetItemMvp).mockRejectedValueOnce(
      Object.assign(new Error('Diagnostic reference 403'), { status }),
    );
    window.history.replaceState({}, '',
      `/ai-agent-testing/push-quality/datasets/${dataset.id}/items/${item.id}?projectId=${project.id}`);
    renderPushQualityTest(<PushDatasetsPage />);
    await screen.findByRole('heading', { name: item.title, level: 1 });
    fireEvent.click(screen.getByRole('button', { name: 'Редактировать пример' }));
    const unsaved = globalThis.crypto.randomUUID();
    const field = screen.getByRole('textbox', { name: 'Текст push-сообщения' });
    fireEvent.change(field, { target: { value: unsaved } });
    fireEvent.click(screen.getByRole('button', { name: 'Сохранить изменения' }));
    await waitFor(() => expect(screen.queryAllByText(message).length > 0).toBe(true));
    expect((field as HTMLTextAreaElement).value === unsaved).toBe(true);
    expect(datasetApi.updatePushDatasetItemMvp).toHaveBeenCalledTimes(1);
  });

  it('reloads the current revision after a logical-delete conflict', async () => {
    const dataset = datasets[0]!;
    const item = dataset.items[0]!;
    vi.mocked(datasetApi.deletePushDatasetItemMvp).mockRejectedValueOnce(
      Object.assign(new Error('The item revision is stale.'), {
        status: 412,
        code: 'PUSH_DATASET_ITEM_REVISION_CONFLICT',
      }),
    );
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/datasets/${dataset.id}/items/${item.id}?projectId=${project.id}`,
    );
    renderPushQualityTest(<>
      <PushDatasetsPage />
      <ConfirmationDialogHost />
    </>);

    await screen.findByRole('heading', { name: item.title, level: 1 });
    expect(datasetApi.getPushDatasetMvp).toHaveBeenCalledTimes(1);
    fireEvent.click(screen.getByRole('button', { name: 'Удалить пример' }));
    const dialog = await screen.findByRole('alertdialog');
    fireEvent.click(within(dialog).getByRole('button', { name: 'Удалить' }));

    const reload = await screen.findByRole('button', {
      name: 'Загрузить актуальную ревизию',
    });
    fireEvent.click(reload);
    await waitFor(() => expect(datasetApi.getPushDatasetMvp).toHaveBeenCalledTimes(2));
  });

  it('exposes separate label, review, and adjudication actions with safe reason codes', async () => {
    const original = regressionDataset();
    const item = {
      ...original.items[0]!,
      labelStatus: 'UNLABELED' as const,
      reviewState: 'PENDING' as const,
      adjudicationState: 'NOT_REQUIRED' as const,
      revision: original.revision,
    };
    const dataset: PushDataset = { ...original, items: [item] };
    const labeledItem = {
      ...item,
      labelStatus: 'LABELED' as const,
      reviewState: 'PENDING' as const,
      adjudicationState: 'NOT_REQUIRED' as const,
      revision: dataset.revision + 1,
    };
    const labeled: PushDataset = {
      ...dataset,
      revision: dataset.revision + 1,
      items: [labeledItem],
    };
    const conflictedItem = {
      ...labeledItem,
      reviewState: 'CONFLICT' as const,
      adjudicationState: 'PENDING' as const,
      revision: labeled.revision + 1,
    };
    const conflicted: PushDataset = {
      ...labeled,
      revision: labeled.revision + 1,
      items: [conflictedItem],
    };
    const adjudicated: PushDataset = {
      ...conflicted,
      revision: conflicted.revision + 1,
      items: [{
        ...conflictedItem,
        labelStatus: 'ADJUDICATED',
        adjudicationState: 'RESOLVED',
        revision: conflicted.revision + 1,
      }],
    };
    datasets = [dataset];
    vi.mocked(datasetApi.labelPushDatasetItemMvp).mockResolvedValueOnce(labeled);
    vi.mocked(datasetApi.reviewPushDatasetItemMvp).mockResolvedValueOnce(conflicted);
    vi.mocked(datasetApi.adjudicatePushDatasetItemMvp).mockResolvedValueOnce(adjudicated);
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/datasets/${dataset.id}/items/${item.id}?projectId=${project.id}`,
    );
    renderPushQualityTest(<PushDatasetsPage />);

    expect(await screen.findByRole('region', {
      name: 'Разметка и проверка значения',
    })).toBeTruthy();
    expect(screen.getByText(/должны быть разными участниками согласно политике/))
      .toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: 'Завершить разметку' }));
    await waitFor(() => expect(datasetApi.labelPushDatasetItemMvp).toHaveBeenCalledWith(
      project.id,
      { id: dataset.id, revision: dataset.revision },
      item.id,
    ));

    const decision = screen.getByRole('combobox', { name: 'Решение проверки' });
    const reason = screen.getByRole('textbox', { name: 'Безопасный код причины' });
    const submit = screen.getByRole('button', { name: 'Отправить проверку' });
    expect((submit as HTMLButtonElement).disabled).toBe(true);
    fireEvent.change(decision, { target: { value: 'CONFLICT' } });
    fireEvent.change(reason, { target: { value: 'review reason' } });
    expect((submit as HTMLButtonElement).disabled).toBe(true);
    fireEvent.change(reason, { target: { value: 'INDEPENDENT_REVIEW' } });
    expect((submit as HTMLButtonElement).disabled).toBe(false);
    fireEvent.click(submit);

    await waitFor(() => expect(datasetApi.reviewPushDatasetItemMvp).toHaveBeenCalledWith(
      project.id,
      { id: dataset.id, revision: labeled.revision },
      item.id,
      'CONFLICT',
      'INDEPENDENT_REVIEW',
    ));

    fireEvent.change(screen.getByRole('textbox', {
      name: 'Безопасный код причины арбитража',
    }), { target: { value: 'THIRD_PARTY_REVIEW' } });
    fireEvent.click(screen.getByRole('button', { name: 'Завершить арбитраж' }));
    await waitFor(() => expect(datasetApi.adjudicatePushDatasetItemMvp)
      .toHaveBeenCalledWith(
        project.id,
        { id: dataset.id, revision: conflicted.revision },
        item.id,
        'THIRD_PARTY_REVIEW',
      ));
    expect(await screen.findByText('Согласован')).toBeTruthy();
    expect(screen.queryByRole('combobox', { name: 'Решение проверки' })).toBeNull();
  });

  it('edits and removes a dataset value through visible optimistic UI controls', async () => {
    const dataset = datasets[0]!;
    const item = dataset.items[0]!;
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/datasets/${dataset.id}/items/${item.id}?projectId=${project.id}`,
    );
    renderPushQualityTest(<>
      <PushDatasetsPage />
      <ConfirmationDialogHost />
    </>);

    expect(await screen.findByRole('heading', { name: item.title, level: 1 })).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: 'Редактировать пример' }));
    expect(await screen.findByRole('heading', { name: 'Редактировать пример' })).toBeTruthy();

    fireEvent.change(screen.getByRole('textbox', { name: 'Заголовок push-сообщения' }), {
      target: { value: 'Скидка 25% только сегодня' },
    });
    fireEvent.change(screen.getByRole('textbox', { name: 'Текст push-сообщения' }), {
      target: { value: 'Оформите заказ до 22:00.' },
    });
    expect(screen.queryByRole('combobox', { name: 'Код проверки' })).toBeNull();
    fireEvent.change(screen.getByRole('combobox', { name: 'Решение проверки' }), {
      target: { value: 'WARN' },
    });
    fireEvent.change(screen.getByRole('textbox', { name: 'Минимальная оценка' }), {
      target: { value: '0,75' },
    });
    fireEvent.change(screen.getByRole('textbox', { name: 'Максимальная оценка' }), {
      target: { value: '1' },
    });
    fireEvent.change(screen.getByRole('textbox', { name: 'Коды нарушений' }), {
      target: { value: 'LETTER_E, MISSING_YO, LETTER_E' },
    });
    expect(screen.queryByRole('combobox', { name: 'Статус разметки' })).toBeNull();
    fireEvent.click(screen.getByRole('button', { name: 'Сохранить изменения' }));

    await waitFor(() => expect(datasetApi.updatePushDatasetItemMvp).toHaveBeenCalledWith(
      project.id,
      dataset,
      item,
      expect.objectContaining({
        title: 'Скидка 25% только сегодня',
        description: 'Оформите заказ до 22:00.',
        expectedVerdict: 'PASS',
        evaluatorExpectations: [{
          code: 'TONE_OF_VOICE',
          decision: 'WARN',
          minimumScore: 0.75,
          maximumScore: 1,
          findingCodes: ['LETTER_E', 'MISSING_YO'],
        }],
      }),
    ));
    expect(await screen.findByRole('heading', {
      name: 'Скидка 25% только сегодня',
      level: 1,
    })).toBeTruthy();
    expect(screen.queryByText('TOV_LETTER_YO')).toBeNull();

    fireEvent.click(screen.getByRole('button', { name: 'Удалить пример' }));
    const dialog = await screen.findByRole('alertdialog');
    expect(dialog.textContent).toContain('Удалить пример «Скидка 25% только сегодня»?');
    fireEvent.click(within(dialog).getByRole('button', { name: 'Удалить' }));

    await waitFor(() => expect(datasetApi.deletePushDatasetItemMvp).toHaveBeenCalledWith(
      project.id,
      dataset.id,
      item.id,
      3,
    ));
    await waitFor(() => expect(window.location.pathname).toBe(
      `/ai-agent-testing/push-quality/datasets/${dataset.id}`,
    ));
    expect(window.location.hash).toBe('#push-dataset-section-items');
  });

  it('opens the exact audit row with its saved request and response from run history', async () => {
    vi.mocked(datasetApi.listPushDatasetTestRuns).mockResolvedValue([{
      id: 'run-history-1',
      projectId: project.id,
      datasetId: regressionDataset().id,
      datasetRevisionId: 'revision-history-1',
      operationalRunId: '40000000-0000-0000-0000-000000000001',
      profilePublicationId: 'publication-1',
      profileId: 'profile-1',
      profileVersion: 3,
      executionPlanDigest: 'b'.repeat(64),
      target: 'EVALUATOR_VERSION',
      evaluatorVersions: [{
        evaluatorCode: 'TOV_LETTER_YO',
        evaluatorVersionId: 'evaluator-version-history-1',
        evaluatorVersion: 7,
      }],
      purpose: 'REGRESSION',
      status: 'COMPLETED',
      revision: 3,
      attempt: 1,
      itemCount: 1,
      completedItemCount: 1,
      failedItemCount: 0,
      createdAt: '2026-08-16T10:00:00.000Z',
      updatedAt: '2026-08-16T10:01:00.000Z',
      completedAt: '2026-08-16T10:01:00.000Z',
    }]);
    vi.mocked(datasetApi.listPushDatasetTestRunItems).mockResolvedValue([{
      itemId: regressionDataset().items[0]!.id,
      operationalRowId: '50000000-0000-0000-0000-000000000001',
      ordinal: 1,
      name: 'Скидка 20% только сегодня',
      input: {
        title: 'Скидка 20% только сегодня',
        body: 'Оформите заказ до 23:59.',
        insightTitle: 'Интерес к кофе',
        insightDescription: 'Покупал кофе дважды за месяц',
      },
      status: 'COMPLETED',
      predictions: {},
      quality: {},
      detailsRedacted: false,
      startedAt: '2026-08-16T10:00:00.000Z',
      completedAt: '2026-08-16T10:01:00.000Z',
    }]);

    renderPushQualityTest(<PushDatasetsPage />);
    fireEvent.click(await screen.findByRole('link', { name: /Регрессия промо-пушей/ }));
    fireEvent.click(await screen.findByRole('link', { name: 'История вызовов' }));

    const runTrigger = await screen.findByRole('list', {
      name: 'История тестовых прогонов',
    });
    const runRow = within(runTrigger).getByRole('button');
    expect(within(runTrigger).getByText('Конкретная проверка')).toBeTruthy();
    fireEvent.click(runRow);
    const rail = await screen.findByTestId('push-dataset-selection-run');
    expect(within(rail).getByText('TOV_LETTER_YO')).toBeTruthy();
    expect(screen.getAllByRole('heading', { name: 'Результат прогона' }))
      .toHaveLength(1);

    expect(within(rail).getByText('TOV_LETTER_YO')).toBeTruthy();
    expect(within(rail).getByText(/v7/)).toBeTruthy();

    const exchangeLink = await within(rail).findByRole('link', {
      name: 'Открыть запрос и ответ',
    });
    expect(exchangeLink.getAttribute('href')).toBe(
      `/ai-agent-testing/push-quality/40000000-0000-0000-0000-000000000001/rows/50000000-0000-0000-0000-000000000001/next?projectId=${project.id}`,
    );
  });

  it('loads versions only for the selected evaluator and launches exactly one check', async () => {
    const bindings = Array.from({ length: 14 }, (_, index) => (
      evaluatorBinding(`CHECK_${String(index + 1).padStart(2, '0')}`, 1)
    ));
    vi.mocked(profileApi.getPushEvaluatorProfileV1Publication)
      .mockResolvedValue(storedPublication(bindings));
    const frozenRevision = {
      id: 'revision-exact',
      projectId: project.id,
      datasetId: regressionDataset().id,
      revisionNumber: 1,
      datasetRevision: 2,
      purpose: 'REGRESSION',
      itemCount: 1,
      contentSha256: 'c'.repeat(64),
      sourceReadyManifestId: '40000000-0000-4000-8000-000000000001',
      sourceReadyManifestSha256: 'd'.repeat(64),
      contaminationStatus: 'UNKNOWN',
      createdBy: 'owner',
      createdAt: '2026-08-16T10:00:00.000Z',
    } as const;
    vi.mocked(datasetApi.createPushDatasetTestRevision).mockResolvedValue(frozenRevision);
    vi.mocked(datasetApi.listPushDatasetTestRevisions)
      .mockResolvedValueOnce([])
      .mockResolvedValue([frozenRevision]);
    vi.mocked(datasetApi.launchPushDatasetExactSingleEvaluatorRun).mockResolvedValue({
      id: 'run-exact',
      projectId: project.id,
      datasetId: regressionDataset().id,
      datasetRevisionId: 'revision-exact',
      profilePublicationId: 'publication-1',
      profileId: 'profile-1',
      profileVersion: 3,
      executionPlanDigest: 'b'.repeat(64),
      target: 'EVALUATOR_VERSION',
      evaluatorVersions: [{
        evaluatorCode: 'CHECK_14',
        evaluatorVersionId: 'evaluator-version-1',
        evaluatorVersion: 1,
      }],
      purpose: 'REGRESSION',
      status: 'PREPARING',
      revision: 1,
      attempt: 1,
      itemCount: 1,
      completedItemCount: 0,
      failedItemCount: 0,
      createdAt: '2026-08-16T10:00:00.000Z',
      updatedAt: '2026-08-16T10:00:00.000Z',
    });
    datasets = datasets.map(dataset => ({
      ...dataset,
      items: dataset.items.map(item => ({
        ...item,
        evaluatorExpectations: [{
          code: 'CHECK_14',
          decision: 'PASS',
          minimumScore: null,
          maximumScore: null,
          findingCodes: [],
        }],
      })),
    }));
    renderPushQualityTest(<PushDatasetsPage />);

    fireEvent.click(await screen.findByRole('link', {
      name: /Регрессия промо-пушей/,
    }));
    fireEvent.click(await screen.findByRole('link', { name: 'Запуск' }));
    const modeSelect = await screen.findByRole('combobox', {
      name: 'Цель запуска',
    });
    fireEvent.change(modeSelect, { target: { value: 'EVALUATOR_VERSION' } });

    expect(await screen.findByRole('heading', {
      name: 'Конкретная проверка',
    })).toBeTruthy();
    expect(screen.getByText('Зафиксированная конфигурация')).toBeTruthy();
    await waitFor(() => expect(evaluatorApi.getGlobalPushEvaluator)
      .toHaveBeenCalledTimes(1));
    fireEvent.change(screen.getByRole('textbox', {
      name: 'Поиск конкретной проверки',
    }), {
      target: { value: 'CHECK_14' },
    });
    fireEvent.change(screen.getByRole('combobox', { name: 'Конкретная проверка' }), {
      target: { value: 'CHECK_14' },
    });
    await waitFor(() => expect(evaluatorApi.getGlobalPushEvaluator)
      .toHaveBeenCalledTimes(2));
    expect(evaluatorApi.getGlobalPushEvaluator).toHaveBeenLastCalledWith('CHECK_14');

    const ordinaryRunButton = screen.getByRole('button', { name: 'Обычный запуск' });
    expect((ordinaryRunButton as HTMLButtonElement).disabled).toBe(true);
    expect(datasetApi.createPushDatasetTestRevision).not.toHaveBeenCalled();
    fireEvent.click(screen.getByRole('button', { name: 'Зафиксировать текущую r2' }));
    await waitFor(() => expect(datasetApi.createPushDatasetTestRevision)
      .toHaveBeenCalledWith(project.id, regressionDataset().id, 2));
    await waitFor(() => expect((ordinaryRunButton as HTMLButtonElement).disabled)
      .toBe(false));
    fireEvent.click(ordinaryRunButton);
    await waitFor(() => expect(datasetApi.launchPushDatasetExactSingleEvaluatorRun)
      .toHaveBeenCalledWith(project.id, regressionDataset().id, {
        datasetRevisionId: 'revision-exact',
        profilePublicationId: 'publication-1',
        evaluatorVersion: {
          evaluatorCode: 'CHECK_14',
          evaluatorVersionId: 'evaluator-version-1',
        },
      }));
    expect(datasetApi.launchPushDatasetTestRun).not.toHaveBeenCalled();
    expect(datasetApi.launchPushDatasetIndependentControlExactSingleEvaluatorRun)
      .not.toHaveBeenCalled();
  });

  it('requires a human CLEAN attestation before requesting the isolation receipt', async () => {
    const heldOutDataset: PushDataset = {
      ...regressionDataset(),
      purpose: 'HELD_OUT',
      items: regressionDataset().items.map(item => ({
        ...item,
        evaluatorExpectations: [{
          code: 'READABILITY',
          decision: 'PASS',
          minimumScore: null,
          maximumScore: null,
          findingCodes: [],
        }],
      })),
    };
    datasets = [heldOutDataset];
    const frozenRevision = {
      id: 'revision-held-out-unknown',
      projectId: project.id,
      datasetId: heldOutDataset.id,
      revisionNumber: 1,
      datasetRevision: heldOutDataset.revision,
      purpose: 'HELD_OUT',
      itemCount: 120,
      contentSha256: 'c'.repeat(64),
      sourceReadyManifestId: '40000000-0000-4000-8000-000000000014',
      sourceReadyManifestSha256: 'd'.repeat(64),
      contaminationStatus: 'UNKNOWN',
      createdBy: 'owner',
      createdAt: '2026-09-24T10:00:00.000Z',
    } as const;
    const cleanRevision = { ...frozenRevision, contaminationStatus: 'CLEAN' } as const;
    vi.mocked(datasetApi.listPushDatasetTestRevisions)
      .mockResolvedValueOnce([frozenRevision])
      .mockResolvedValue([cleanRevision]);
    vi.mocked(datasetApi.attestPushDatasetRevisionClean).mockResolvedValue(cleanRevision);

    renderPushQualityTest(<PushDatasetsPage />);
    fireEvent.click(await screen.findByRole('link', { name: /Регрессия промо-пушей/ }));
    fireEvent.click(await screen.findByRole('link', { name: 'Запуск' }));
    fireEvent.change(await screen.findByRole('combobox', { name: 'Замороженная ревизия' }), {
      target: { value: frozenRevision.id },
    });
    fireEvent.change(await screen.findByRole('combobox', { name: 'Цель запуска' }), {
      target: { value: 'EVALUATOR_VERSION' },
    });
    await screen.findByRole('heading', { name: 'Конкретная проверка' });
    fireEvent.change(screen.getByRole('textbox', { name: 'Поиск конкретной проверки' }), {
      target: { value: 'READABILITY' },
    });
    fireEvent.change(screen.getByRole('combobox', { name: 'Конкретная проверка' }), {
      target: { value: 'READABILITY' },
    });

    const receiptButton = await screen.findByRole('button', {
      name: 'Создать подтверждение изоляции',
    });
    expect((receiptButton as HTMLButtonElement).disabled).toBe(true);
    expect(screen.getByText(/статус HELD_OUT-ревизии пока UNKNOWN/i)).toBeTruthy();
    expect(datasetApi.createPushDatasetIndependentControlIsolationReceipt)
      .not.toHaveBeenCalled();

    const rationale = 'Ручная проверка завершена.';
    fireEvent.change(screen.getByRole('textbox', {
      name: 'Обоснование ручного подтверждения CLEAN',
    }), { target: { value: rationale } });
    const attestButton = screen.getByRole('button', { name: 'Подтвердить CLEAN вручную' });
    expect((attestButton as HTMLButtonElement).disabled).toBe(false);
    fireEvent.click(attestButton);

    await waitFor(() => expect(datasetApi.attestPushDatasetRevisionClean)
      .toHaveBeenCalledWith(project.id, heldOutDataset.id, frozenRevision.id, rationale));
    await waitFor(() => expect(screen.getByText('Статус загрязнения: CLEAN')).toBeTruthy());
    expect(screen.queryByRole('textbox', {
      name: 'Обоснование ручного подтверждения CLEAN',
    })).toBeNull();
    await waitFor(() => expect((receiptButton as HTMLButtonElement).disabled).toBe(false));
    expect(datasetApi.createPushDatasetIndependentControlIsolationReceipt)
      .not.toHaveBeenCalled();
    fireEvent.click(receiptButton);
    await waitFor(() => expect(
      datasetApi.createPushDatasetIndependentControlIsolationReceipt,
    ).toHaveBeenCalledWith(
      project.id,
      heldOutDataset.id,
      frozenRevision.id,
      'publication-1',
    ));
  });

  it('uses the strict independent-control command only for a selected temporal-v3 HELD_OUT snapshot', async () => {
    const heldOutDataset: PushDataset = {
      ...regressionDataset(),
      purpose: 'HELD_OUT',
      items: regressionDataset().items.map(item => ({
        ...item,
        evaluatorExpectations: [{
          code: 'READABILITY',
          decision: 'PASS',
          minimumScore: null,
          maximumScore: null,
          findingCodes: [],
        }],
      })),
    };
    datasets = [heldOutDataset];
    const frozenRevision = {
      id: 'revision-held-out-v3',
      projectId: project.id,
      datasetId: heldOutDataset.id,
      revisionNumber: 1,
      datasetRevision: heldOutDataset.revision,
      purpose: 'HELD_OUT',
      itemCount: 120,
      contentSha256: 'c'.repeat(64),
      sourceReadyManifestId: '40000000-0000-4000-8000-000000000004',
      sourceReadyManifestSha256: 'd'.repeat(64),
      contaminationStatus: 'CLEAN',
      createdBy: 'owner',
      createdAt: '2026-09-24T10:00:00.000Z',
    } as const;
    vi.mocked(datasetApi.listPushDatasetTestRevisions).mockResolvedValue([frozenRevision]);
    vi.mocked(datasetApi.createPushDatasetIndependentControlIsolationReceipt).mockResolvedValue({
      id: 'receipt-held-out-v3',
      projectId: project.id,
      datasetId: heldOutDataset.id,
      revisionId: frozenRevision.id,
      contentSha256: frozenRevision.contentSha256,
      sourceReadyManifestId: frozenRevision.sourceReadyManifestId,
      sourceReadyManifestSha256: frozenRevision.sourceReadyManifestSha256,
      profilePublicationId: 'publication-1',
      evaluatorCode: 'READABILITY',
      evaluatorVersionId: 'evaluator-version-1',
      evaluatorVersionNumber: 1,
      bindingSha256: 'e'.repeat(64),
      sourceCutoffAt: '2026-09-24T10:00:00.000Z',
      referenceScopeSha256: 'f'.repeat(64),
      referenceCount: 12,
      comparableReferenceCount: 8,
      reviewedItemCount: 120,
      actorSeparationSha256: '1'.repeat(64),
      evidenceSha256: '2'.repeat(64),
      status: 'CLEAN',
      issuedAt: '2026-09-24T10:00:01.000Z',
      idempotentReplay: false,
    });
    vi.mocked(datasetApi.launchPushDatasetIndependentControlExactSingleEvaluatorRun)
      .mockResolvedValue({ id: 'run-independent-control' } as never);

    renderPushQualityTest(<PushDatasetsPage />);
    fireEvent.click(await screen.findByRole('link', { name: /Регрессия промо-пушей/ }));
    fireEvent.click(await screen.findByRole('link', { name: 'Запуск' }));
    fireEvent.change(await screen.findByRole('combobox', { name: 'Замороженная ревизия' }), {
      target: { value: frozenRevision.id },
    });
    fireEvent.change(await screen.findByRole('combobox', { name: 'Цель запуска' }), {
      target: { value: 'EVALUATOR_VERSION' },
    });
    await screen.findByRole('heading', { name: 'Конкретная проверка' });
    fireEvent.change(screen.getByRole('textbox', { name: 'Поиск конкретной проверки' }), {
      target: { value: 'READABILITY' },
    });
    fireEvent.change(screen.getByRole('combobox', { name: 'Конкретная проверка' }), {
      target: { value: 'READABILITY' },
    });

    const independentControlButton = await screen.findByRole('button', {
      name: 'Независимый контроль',
    });
    expect((independentControlButton as HTMLButtonElement).disabled).toBe(true);
    fireEvent.click(screen.getByRole('button', {
      name: 'Создать подтверждение изоляции',
    }));
    await waitFor(() => expect(
      datasetApi.createPushDatasetIndependentControlIsolationReceipt,
    ).toHaveBeenCalledWith(
      project.id,
      heldOutDataset.id,
      frozenRevision.id,
      'publication-1',
    ));
    await waitFor(() => expect((independentControlButton as HTMLButtonElement).disabled)
      .toBe(false));
    expect(await screen.findByText(/проверено примеров: 120/)).toBeTruthy();
    fireEvent.click(independentControlButton);

    await waitFor(() => expect(
      datasetApi.launchPushDatasetIndependentControlExactSingleEvaluatorRun,
    ).toHaveBeenCalledWith(project.id, heldOutDataset.id, {
      datasetRevisionId: frozenRevision.id,
      profilePublicationId: 'publication-1',
      evaluatorVersion: {
        evaluatorCode: 'READABILITY',
        evaluatorVersionId: 'evaluator-version-1',
      },
    }));
    expect(datasetApi.launchPushDatasetExactSingleEvaluatorRun).not.toHaveBeenCalled();
    expect(datasetApi.launchPushDatasetTestRun).not.toHaveBeenCalled();
    expect(await screen.findByText(/принятие команды само по себе не означает PASS/))
      .toBeTruthy();
  });

  it.each([
    [403, 'Недостаточно прав: нужны доступ к проекту и право согласования качества, чтобы создать receipt.'],
    [409, 'Сервер не подтвердил независимость выбранной ревизии, публикации и проверок. Receipt не создан.'],
    [422, 'Сервер отказал в выдаче receipt по результатам проверки допуска. Исправьте состояние набора и повторите действие.'],
  ] as const)(
    'shows a safe HTTP %s error when the server refuses an isolation receipt',
    async (status, safeMessage) => {
      const heldOutDataset: PushDataset = {
        ...regressionDataset(),
        purpose: 'HELD_OUT',
        items: regressionDataset().items.map(item => ({
          ...item,
          evaluatorExpectations: [{
            code: 'READABILITY',
            decision: 'PASS',
            minimumScore: null,
            maximumScore: null,
            findingCodes: [],
          }],
        })),
      };
      datasets = [heldOutDataset];
      const frozenRevision = {
        id: 'revision-held-out-errors',
        projectId: project.id,
        datasetId: heldOutDataset.id,
        revisionNumber: 1,
        datasetRevision: heldOutDataset.revision,
        purpose: 'HELD_OUT',
        itemCount: 120,
        contentSha256: 'c'.repeat(64),
        sourceReadyManifestId: '40000000-0000-4000-8000-000000000005',
        sourceReadyManifestSha256: 'd'.repeat(64),
        contaminationStatus: 'CLEAN',
        createdBy: 'owner',
        createdAt: '2026-09-24T10:00:00.000Z',
      } as const;
      vi.mocked(datasetApi.listPushDatasetTestRevisions).mockResolvedValue([frozenRevision]);
      vi.mocked(datasetApi.createPushDatasetIndependentControlIsolationReceipt).mockRejectedValue(
        Object.assign(new Error('private error details'), { status }),
      );

      renderPushQualityTest(<PushDatasetsPage />);
      fireEvent.click(await screen.findByRole('link', { name: /Регрессия промо-пушей/ }));
      fireEvent.click(await screen.findByRole('link', { name: 'Запуск' }));
      fireEvent.change(await screen.findByRole('combobox', { name: 'Замороженная ревизия' }), {
        target: { value: frozenRevision.id },
      });
      fireEvent.change(await screen.findByRole('combobox', { name: 'Цель запуска' }), {
        target: { value: 'EVALUATOR_VERSION' },
      });
      await screen.findByRole('heading', { name: 'Конкретная проверка' });
      fireEvent.change(screen.getByRole('textbox', { name: 'Поиск конкретной проверки' }), {
        target: { value: 'READABILITY' },
      });
      fireEvent.change(screen.getByRole('combobox', { name: 'Конкретная проверка' }), {
        target: { value: 'READABILITY' },
      });
      fireEvent.click(await screen.findByRole('button', {
        name: 'Создать подтверждение изоляции',
      }));

      expect(await screen.findByText(new RegExp(safeMessage))).toBeTruthy();
      expect(screen.queryByText('private error details')).toBeNull();
      expect((screen.getByRole('button', {
        name: 'Независимый контроль',
      }) as HTMLButtonElement).disabled).toBe(true);
      expect(datasetApi.launchPushDatasetIndependentControlExactSingleEvaluatorRun)
        .not.toHaveBeenCalled();
    },
  );

  it('keeps strict independent launch disabled when the receipt version differs from the selection', async () => {
    const heldOutDataset: PushDataset = {
      ...regressionDataset(),
      purpose: 'HELD_OUT',
      items: regressionDataset().items.map(item => ({
        ...item,
        evaluatorExpectations: [{
          code: 'READABILITY',
          decision: 'PASS',
          minimumScore: null,
          maximumScore: null,
          findingCodes: [],
        }],
      })),
    };
    datasets = [heldOutDataset];
    const frozenRevision = {
      id: 'revision-held-out-version-mismatch',
      projectId: project.id,
      datasetId: heldOutDataset.id,
      revisionNumber: 1,
      datasetRevision: heldOutDataset.revision,
      purpose: 'HELD_OUT',
      itemCount: 120,
      contentSha256: 'c'.repeat(64),
      sourceReadyManifestId: '40000000-0000-4000-8000-000000000006',
      sourceReadyManifestSha256: 'd'.repeat(64),
      contaminationStatus: 'CLEAN',
      createdBy: 'owner',
      createdAt: '2026-09-24T10:00:00.000Z',
    } as const;
    vi.mocked(datasetApi.listPushDatasetTestRevisions).mockResolvedValue([frozenRevision]);
    vi.mocked(datasetApi.createPushDatasetIndependentControlIsolationReceipt).mockResolvedValue({
      id: 'receipt-version-mismatch',
      projectId: project.id,
      datasetId: heldOutDataset.id,
      revisionId: frozenRevision.id,
      contentSha256: frozenRevision.contentSha256,
      sourceReadyManifestId: frozenRevision.sourceReadyManifestId,
      sourceReadyManifestSha256: frozenRevision.sourceReadyManifestSha256,
      profilePublicationId: 'publication-1',
      evaluatorCode: 'READABILITY',
      evaluatorVersionId: 'evaluator-version-1',
      evaluatorVersionNumber: 2,
      bindingSha256: 'e'.repeat(64),
      sourceCutoffAt: '2026-09-24T10:00:00.000Z',
      referenceScopeSha256: 'f'.repeat(64),
      referenceCount: 12,
      comparableReferenceCount: 8,
      reviewedItemCount: 120,
      actorSeparationSha256: '1'.repeat(64),
      evidenceSha256: '2'.repeat(64),
      status: 'CLEAN',
      issuedAt: '2026-09-24T10:00:01.000Z',
      idempotentReplay: false,
    });

    renderPushQualityTest(<PushDatasetsPage />);
    fireEvent.click(await screen.findByRole('link', { name: /Регрессия промо-пушей/ }));
    fireEvent.click(await screen.findByRole('link', { name: 'Запуск' }));
    fireEvent.change(await screen.findByRole('combobox', { name: 'Замороженная ревизия' }), {
      target: { value: frozenRevision.id },
    });
    fireEvent.change(await screen.findByRole('combobox', { name: 'Цель запуска' }), {
      target: { value: 'EVALUATOR_VERSION' },
    });
    await screen.findByRole('heading', { name: 'Конкретная проверка' });
    fireEvent.change(screen.getByRole('textbox', { name: 'Поиск конкретной проверки' }), {
      target: { value: 'READABILITY' },
    });
    fireEvent.change(screen.getByRole('combobox', { name: 'Конкретная проверка' }), {
      target: { value: 'READABILITY' },
    });
    fireEvent.click(await screen.findByRole('button', {
      name: 'Создать подтверждение изоляции',
    }));

    expect(await screen.findByText('Receipt выдан для другой версии проверки'))
      .toBeTruthy();
    expect((screen.getByRole('button', {
      name: 'Независимый контроль',
    }) as HTMLButtonElement).disabled).toBe(true);
    expect(datasetApi.launchPushDatasetIndependentControlExactSingleEvaluatorRun)
      .not.toHaveBeenCalled();
  });

  it('keeps legacy same-revision snapshots unknown and reports failed ready-manifest freeze honestly', async () => {
    const heldOutDataset: PushDataset = {
      ...regressionDataset(),
      purpose: 'HELD_OUT',
    };
    datasets = [heldOutDataset];
    vi.mocked(datasetApi.listPushDatasetTestRevisions).mockResolvedValue([{
      id: 'revision-legacy',
      projectId: project.id,
      datasetId: heldOutDataset.id,
      revisionNumber: 1,
      datasetRevision: heldOutDataset.revision,
      purpose: 'HELD_OUT',
      itemCount: 120,
      contentSha256: 'c'.repeat(64),
      sourceReadyManifestId: null,
      sourceReadyManifestSha256: null,
      contaminationStatus: 'CLEAN',
      createdBy: 'owner',
      createdAt: '2026-09-24T10:00:00.000Z',
    }]);
    vi.mocked(datasetApi.createPushDatasetTestRevision).mockRejectedValue(
      Object.assign(new Error('HTTP 422'), { status: 422 }),
    );

    renderPushQualityTest(<PushDatasetsPage />);
    fireEvent.click(await screen.findByRole('link', { name: /Регрессия промо-пушей/ }));
    fireEvent.click(await screen.findByRole('link', { name: 'Запуск' }));
    fireEvent.change(await screen.findByRole('combobox', { name: 'Замороженная ревизия' }), {
      target: { value: 'revision-legacy' },
    });

    expect(await screen.findByText(/legacy\/unknown ревизия без ready-manifest receipt/))
      .toBeTruthy();
    expect(screen.getByRole('button', { name: 'Зафиксировать текущую r2' })).toBeTruthy();
    expect((screen.getByRole('button', {
      name: 'Независимый контроль',
    }) as HTMLButtonElement).disabled).toBe(true);

    fireEvent.click(screen.getByRole('button', { name: 'Зафиксировать текущую r2' }));
    expect(await screen.findByText(/Сервер не подтвердил готовность и актуальность текущей ревизии/))
      .toBeTruthy();
  });

  it('blocks an exact run when a visible example has no expectation for that check', async () => {
    vi.mocked(datasetApi.listPushDatasetTestRevisions).mockResolvedValue([{
      id: 'revision-current',
      projectId: project.id,
      datasetId: regressionDataset().id,
      revisionNumber: 1,
      datasetRevision: 2,
      purpose: 'REGRESSION',
      itemCount: 1,
      contentSha256: 'c'.repeat(64),
      sourceReadyManifestId: '40000000-0000-4000-8000-000000000002',
      sourceReadyManifestSha256: 'd'.repeat(64),
      contaminationStatus: 'UNKNOWN',
      createdBy: 'owner',
      createdAt: '2026-08-16T10:00:00.000Z',
    }]);
    renderPushQualityTest(<PushDatasetsPage />);

    fireEvent.click(await screen.findByRole('link', {
      name: /Регрессия промо-пушей/,
    }));
    fireEvent.click(await screen.findByRole('link', { name: 'Запуск' }));
    fireEvent.change(await screen.findByRole('combobox', {
      name: 'Цель запуска',
    }), { target: { value: 'EVALUATOR_VERSION' } });
    fireEvent.change(screen.getByRole('combobox', {
      name: 'Замороженная ревизия',
    }), { target: { value: 'revision-current' } });

    expect((await screen.findByRole('alert')).textContent).toContain(
      'Для проверки READABILITY не задан ожидаемый результат у 1 примера.',
    );
    expect((screen.getByRole('button', {
      name: 'Обычный запуск',
    }) as HTMLButtonElement).disabled).toBe(true);
    expect(screen.getByRole('link', { name: 'Открыть значения' }).getAttribute('href'))
      .toContain('#push-dataset-section-items');
    expect(datasetApi.launchPushDatasetExactSingleEvaluatorRun).not.toHaveBeenCalled();
  });

  it('creates a server dataset and navigates to its empty workspace', async () => {
    renderPushQualityTest(<PushDatasetsPage />);
    fireEvent.click(await screen.findByRole('button', { name: 'Новый датасет' }));
    fireEvent.change(screen.getByRole('textbox', { name: 'Название датасета' }), {
      target: { value: 'Smoke-набор' },
    });
    fireEvent.change(screen.getByRole('textbox', { name: 'Описание датасета' }), {
      target: { value: 'Минимальный набор перед релизом' },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Создать датасет' }));

    expect(await screen.findByRole('heading', { name: 'Smoke-набор' })).toBeTruthy();
    fireEvent.click(screen.getByRole('link', { name: 'Значения' }));
    expect(screen.getByText('В датасете пока нет примеров')).toBeTruthy();
    expect(window.location.pathname).toContain('/push-quality/datasets/20000000-0000-0000-0000-000000000002');
  });

  it('runs a dataset with a separate published profile without changing the default', async () => {
    vi.mocked(pushApi.listPushEvaluationProfiles).mockResolvedValue([
      {
        id: 'profile-1',
        profileFamilyId: 'profile-family-1',
        name: 'Основной профиль',
        version: 3,
        defaultProfile: true,
        aiMode: 'ADVISORY',
        apiVersion: 'v1',
      },
      {
        id: 'profile-calibration',
        profileFamilyId: 'profile-family-calibration',
        name: 'Insight P0 · калибровка',
        version: 1,
        defaultProfile: false,
        aiMode: 'ADVISORY',
        apiVersion: 'v1',
      },
    ]);
    vi.mocked(profileApi.getPushEvaluatorProfileV1Publication)
      .mockImplementation(async (_, profileId, profileVersion) => ({
        id: profileId === 'profile-calibration'
          ? 'publication-calibration'
          : 'publication-1',
        publication: {
          publicationVersion: 'push-evaluator-profile-v1-publication-v1',
          projectId: project.id,
          profileId,
          profileVersion,
          bindings: [{
            evaluatorCode: profileId === 'profile-calibration'
              ? 'TOV_PERSONALIZATION_GROUNDING'
              : 'READABILITY',
            familyCode: 'PERSONALIZATION',
            taskType: 'CONFIGURABLE_EVALUATOR_EXECUTE',
            evaluatorVersionId: profileId === 'profile-calibration'
              ? 'a6290001-0000-4000-8000-000000000001'
              : 'evaluator-version-1',
            evaluatorVersion: 1,
            definitionDigest: 'a'.repeat(64),
            executionConfiguration: {
              configurationVersion: 'push-configurable-evaluator-runtime-v2',
              mechanism: 'LLM',
              inputs: [],
              output: {
                schemaVersion: 'configurable-evaluator-score-v2',
                evidenceRequired: true,
              },
              failureAction: 'ABSTAIN',
            },
          }],
          executionPlanDigest: 'b'.repeat(64),
          publishedAt: '2026-08-16T09:00:00.000Z',
        },
        publishedBy: 'owner',
        persistedAt: '2026-08-16T09:00:00.000Z',
      }));
    const frozenRevision = {
      id: 'revision-1',
      projectId: project.id,
      datasetId: regressionDataset().id,
      revisionNumber: 1,
      datasetRevision: 2,
      purpose: 'REGRESSION',
      itemCount: 1,
      contentSha256: 'c'.repeat(64),
      sourceReadyManifestId: '40000000-0000-4000-8000-000000000003',
      sourceReadyManifestSha256: 'e'.repeat(64),
      contaminationStatus: 'UNKNOWN',
      createdBy: 'owner',
      createdAt: '2026-08-16T10:00:00.000Z',
    } as const;
    vi.mocked(datasetApi.createPushDatasetTestRevision).mockResolvedValue(frozenRevision);
    vi.mocked(datasetApi.listPushDatasetTestRevisions)
      .mockResolvedValueOnce([])
      .mockResolvedValue([frozenRevision]);
    vi.mocked(datasetApi.launchPushDatasetTestRun).mockResolvedValue({
      id: 'run-calibration',
      projectId: project.id,
      datasetId: regressionDataset().id,
      datasetRevisionId: 'revision-1',
      profilePublicationId: 'publication-calibration',
      profileId: 'profile-calibration',
      profileVersion: 1,
      executionPlanDigest: 'b'.repeat(64),
      target: 'PROFILE',
      evaluatorVersions: [{
        evaluatorCode: 'CHECK_CALIBRATION',
        evaluatorVersionId: 'evaluator-version-calibration',
        evaluatorVersion: 1,
      }],
      purpose: 'REGRESSION',
      status: 'PREPARING',
      revision: 1,
      attempt: 1,
      itemCount: 1,
      completedItemCount: 0,
      failedItemCount: 0,
      createdAt: '2026-08-16T10:00:00.000Z',
      updatedAt: '2026-08-16T10:00:00.000Z',
    });

    renderPushQualityTest(<PushDatasetsPage />);
    fireEvent.click(await screen.findByRole('link', {
      name: /Регрессия промо-пушей/,
    }));
    fireEvent.click(await screen.findByRole('link', { name: 'Запуск' }));
    const profileSelect = await screen.findByRole('combobox', {
      name: 'Профиль оценки',
    });
    await waitFor(() => expect((profileSelect as HTMLSelectElement).value)
      .toBe('profile-1:3'));
    fireEvent.change(profileSelect, {
      target: { value: 'profile-calibration:1' },
    });

    expect(await screen.findByText('Настройки не по умолчанию')).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: 'Зафиксировать текущую r2' }));
    await waitFor(() => expect(datasetApi.createPushDatasetTestRevision)
      .toHaveBeenCalledWith(project.id, regressionDataset().id, 2));
    await waitFor(() => expect((screen.getByRole('button', {
      name: 'Обычный запуск',
    }) as HTMLButtonElement).disabled).toBe(false));
    fireEvent.click(screen.getByRole('button', { name: 'Обычный запуск' }));
    await waitFor(() => expect(datasetApi.launchPushDatasetTestRun)
      .toHaveBeenCalledWith(project.id, regressionDataset().id, {
        datasetRevisionId: 'revision-1',
        profilePublicationId: 'publication-calibration',
        evaluatorVersionOverrides: [],
      }));
  });
});
