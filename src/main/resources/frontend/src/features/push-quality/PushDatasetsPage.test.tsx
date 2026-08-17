import {
  cleanup,
  fireEvent,
  screen,
  waitFor,
} from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import * as testCaseApi from '../tms/api/testCaseApi';
import { useTestCasesStore } from '../tms/useTestCasesStore';
import * as pushApi from './api';
import * as datasetApi from './pushDatasetMvpStore';
import * as profileApi from './pushEvaluatorProfileV1Api';
import * as evaluatorApi from './pushGlobalEvaluatorApi';
import { PushDatasetsPage } from './PushDatasetsPage';
import type { PushDataset } from './pushDatasetMvpStore';
import { renderPushQualityTest } from './pushQualityTestHarness';

vi.mock('../tms/api/testCaseApi', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../tms/api/testCaseApi')>()),
  getProjects: vi.fn(),
}));

vi.mock('./api', async (importOriginal) => ({
  ...(await importOriginal<typeof import('./api')>()),
  listPushEvaluationProjects: vi.fn(),
}));

vi.mock('./pushDatasetMvpStore', async (importOriginal) => ({
  ...(await importOriginal<typeof import('./pushDatasetMvpStore')>()),
  listPushDatasetsMvp: vi.fn(),
  createPushDatasetMvp: vi.fn(),
  createPushDatasetItemMvp: vi.fn(),
  createPushDatasetRevision: vi.fn(),
  listPushDatasetRevisions: vi.fn(),
  listPushDatasetTestRuns: vi.fn(),
  listPushDatasetTestRunItems: vi.fn(),
  launchPushDatasetTestRun: vi.fn(),
  retryPushDatasetTestRun: vi.fn(),
}));

vi.mock('./pushEvaluatorProfileV1Api', async (importOriginal) => ({
  ...(await importOriginal<typeof import('./pushEvaluatorProfileV1Api')>()),
  getPushEvaluatorProfileV1Default: vi.fn(),
}));

vi.mock('./pushGlobalEvaluatorApi', async (importOriginal) => ({
  ...(await importOriginal<typeof import('./pushGlobalEvaluatorApi')>()),
  getGlobalPushEvaluator: vi.fn(),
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
  updatedAt: '2026-08-16T09:30:00.000Z',
  items: [{
    id: '30000000-0000-0000-0000-000000000001',
    datasetId: '20000000-0000-0000-0000-000000000001',
    title: 'Скидка 20% только сегодня',
    description: 'Оформите заказ до 23:59.',
    locale: 'ru-RU',
    platform: 'ANDROID',
    campaignType: 'PROMO',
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

let datasets: PushDataset[];

beforeEach(() => {
  datasets = [regressionDataset()];
  useTestCasesStore.setState({ selectedProjectId: project.id });
  vi.mocked(pushApi.listPushEvaluationProjects).mockResolvedValue([project]);
  vi.mocked(testCaseApi.getProjects).mockResolvedValue([project]);
  vi.mocked(datasetApi.listPushDatasetsMvp).mockImplementation(async () => datasets);
  vi.mocked(datasetApi.listPushDatasetRevisions).mockResolvedValue([]);
  vi.mocked(datasetApi.listPushDatasetTestRuns).mockResolvedValue([]);
  vi.mocked(datasetApi.listPushDatasetTestRunItems).mockResolvedValue([]);
  vi.mocked(profileApi.getPushEvaluatorProfileV1Default).mockResolvedValue({
    event: {
      id: 'default-1',
      projectId: project.id,
      publicationId: 'publication-1',
      selectedBy: 'owner',
      selectedAt: '2026-08-16T09:00:00.000Z',
    },
    publication: {
      id: 'publication-1',
      publication: {
        publicationVersion: 'push-evaluator-profile-v1-publication-v1',
        projectId: project.id,
        profileId: 'profile-1',
        profileVersion: 3,
        bindings: [{
          evaluatorCode: 'READABILITY',
          familyCode: 'CONTENT',
          taskType: 'CONFIGURABLE_EVALUATOR_EXECUTE',
          evaluatorVersionId: 'evaluator-version-1',
          evaluatorVersion: 4,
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
        }],
        executionPlanDigest: 'b'.repeat(64),
        publishedAt: '2026-08-16T09:00:00.000Z',
      },
      publishedBy: 'owner',
      persistedAt: '2026-08-16T09:00:00.000Z',
    },
  });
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
  vi.mocked(datasetApi.createPushDatasetMvp).mockImplementation(async (projectId, input) => {
    const created: PushDataset = {
      id: '20000000-0000-0000-0000-000000000002',
      projectId,
      ...input,
      status: 'ACTIVE',
      revision: 1,
      readyRevision: null,
      updatedAt: '2026-08-16T10:00:00.000Z',
      items: [],
    };
    datasets = [created, ...datasets];
    return created;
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
  it('shows a project-scoped catalog backed by the server API', async () => {
    renderPushQualityTest(<PushDatasetsPage />);

    expect(await screen.findByRole('heading', { name: 'Датасеты' })).toBeTruthy();
    expect(screen.getByText('Серверный MVP.')).toBeTruthy();
    expect(await screen.findByText('Регрессия промо-пушей')).toBeTruthy();
    expect(screen.getByRole('tab', { name: 'Датасеты' }).getAttribute('aria-selected'))
      .toBe('true');
    expect(screen.getByRole('button', { name: 'Новый датасет' })).toBeTruthy();
  });

  it('opens a dataset workspace and an item detail through safe routes', async () => {
    renderPushQualityTest(<PushDatasetsPage />);
    const datasetButton = await screen.findByRole('button', {
      name: /Регрессия промо-пушей/,
    });
    fireEvent.click(datasetButton);

    await waitFor(() => expect(window.location.pathname).toContain(
      '/push-quality/datasets/20000000-0000-0000-0000-000000000001',
    ));
    expect(await screen.findByRole('heading', { name: 'Примеры' })).toBeTruthy();
    expect(screen.getByRole('heading', { name: 'Тестовые прогоны' })).toBeTruthy();
    expect(screen.getByRole('button', { name: 'Запустить прогон' })).toBeTruthy();
    expect(screen.getByRole('button', { name: 'Добавить пример' })).toBeTruthy();

    const itemButtons = await screen.findAllByRole('button', {
      name: /Скидка 20% только сегодня/,
    });
    fireEvent.click(itemButtons[0]);
    await waitFor(() => expect(window.location.pathname).toContain('/items/'));
    expect(await screen.findByRole('heading', { name: 'Что отправится в проверку' })).toBeTruthy();
    expect(screen.getByRole('heading', { name: 'Что считается правильным' })).toBeTruthy();
    expect(screen.getByText('Не отправляется в LLM')).toBeTruthy();
    expect(screen.getByText('TONE_OF_VOICE')).toBeTruthy();
    expect(screen.getByRole('button', { name: 'К примерам' })).toBeTruthy();
  });

  it('creates a server dataset and navigates to its empty workspace', async () => {
    renderPushQualityTest(<PushDatasetsPage />);
    fireEvent.click(await screen.findByRole('button', { name: 'Новый датасет' }));
    fireEvent.change(screen.getByRole('textbox', { name: 'Название' }), {
      target: { value: 'Smoke-набор' },
    });
    fireEvent.change(screen.getByRole('textbox', { name: 'Описание' }), {
      target: { value: 'Минимальный набор перед релизом' },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Создать датасет' }));

    expect(await screen.findByRole('heading', { name: 'Smoke-набор' })).toBeTruthy();
    expect(screen.getByText('В датасете пока нет примеров')).toBeTruthy();
    expect(window.location.pathname).toContain('/push-quality/datasets/20000000-0000-0000-0000-000000000002');
  });
});
