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
  createPushDatasetRevision: vi.fn(),
  listPushDatasetRevisions: vi.fn(),
  listPushDatasetTestRuns: vi.fn(),
  listPushDatasetTestRunItems: vi.fn(),
  launchPushDatasetTestRun: vi.fn(),
  retryPushDatasetTestRun: vi.fn(),
}));

vi.mock('./pushEvaluatorProfileV1Api', async (importOriginal) => ({
  ...(await importOriginal<typeof import('./pushEvaluatorProfileV1Api')>()),
  getPushEvaluatorProfileV1Publication: vi.fn(),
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
  itemCount: 1,
  labeledItemCount: 1,
  createdAt: '2026-08-16T09:00:00.000Z',
  updatedAt: '2026-08-16T09:30:00.000Z',
  items: [{
    id: '30000000-0000-0000-0000-000000000001',
    datasetId: '20000000-0000-0000-0000-000000000001',
    title: 'Скидка 20% только сегодня',
    description: 'Оформите заказ до 23:59.',
    locale: 'ru-RU',
    platform: 'ANDROID',
    campaignType: 'PROMO',
    userId: 'customer-42',
    insightTitle: 'Интерес к кофе',
    insightDescription: 'Покупал кофе дважды за месяц',
    subjectGroupKey: 'coffee-cohort',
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

beforeEach(() => {
  datasets = [regressionDataset()];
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
  vi.mocked(datasetApi.listPushDatasetsMvp).mockImplementation(async () => (
    datasets.map(({ items: _items, ...summary }) => summary)
  ));
  vi.mocked(datasetApi.getPushDatasetMvp).mockImplementation(async (_projectId, datasetId) => (
    datasets.find(dataset => dataset.id === datasetId) ?? null
  ));
  vi.mocked(datasetApi.listPushDatasetRevisions).mockResolvedValue([]);
  vi.mocked(datasetApi.listPushDatasetTestRuns).mockResolvedValue([]);
  vi.mocked(datasetApi.listPushDatasetTestRunItems).mockResolvedValue([]);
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
    expect(screen.getByText('О хранении данных')).toBeTruthy();
    await waitFor(() => expect(
      screen.getAllByText('Регрессия промо-пушей'),
    ).toHaveLength(1));
    expect(screen.getByRole('tab', { name: 'Датасеты' }).getAttribute('aria-selected'))
      .toBe('true');
    expect(screen.getByRole('button', { name: 'Новый датасет' })).toBeTruthy();
    expect(screen.getByRole('link', { name: 'Golden-набор' }).getAttribute('href'))
      .toBe(`/ai-agent-testing/push-quality/datasets/golden?projectId=${project.id}`);
    const catalogTable = screen.getByRole('table', { name: 'Датасеты проекта' });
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
      name: 'Настройка колонок: 8 из 8',
    })).toBeTruthy();
    expect(screen.queryByRole('list', { name: 'Датасеты проекта' })).toBeNull();
    expect(within(catalogTable)
      .getByRole('columnheader', { name: 'Датасет' })
      .getAttribute('aria-sort')).toBe('ascending');
    expect(within(catalogTable)
      .getByRole('slider', { name: 'Изменить ширину столбца «Датасет»' })
      .getAttribute('aria-valuenow')).toBe('320');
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
    expect(await screen.findByRole('heading', { name: 'Примеры' })).toBeTruthy();
    expect(screen.getByRole('heading', { name: 'Тестовые прогоны' })).toBeTruthy();
    expect(screen.getByRole('button', { name: 'Запустить прогон' })).toBeTruthy();
    expect(screen.getByRole('button', { name: 'Добавить пример' })).toBeTruthy();
    const examplesTable = screen.getByRole('table', { name: 'Примеры датасета' });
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
      name: 'Настройка колонок: 6 из 6',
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
    await waitFor(() => expect(window.location.pathname).toContain('/items/'));
    expect(await screen.findByRole('heading', { name: 'Что отправится в проверку' })).toBeTruthy();
    expect(screen.getByRole('heading', { name: 'Что считается правильным' })).toBeTruthy();
    expect(screen.getByText('customer-42')).toBeTruthy();
    expect(screen.getByText('Интерес к кофе')).toBeTruthy();
    expect(screen.getByText('Покупал кофе дважды за месяц')).toBeTruthy();
    expect(screen.getByText('Не передаётся языковой модели')).toBeTruthy();
    expect(screen.getByRole('heading', { name: 'Ожидаемые результаты по проверкам' })).toBeTruthy();
    expect(screen.queryByText(/oracle|output evaluator|LLM/i)).toBeNull();
    expect(screen.getByText('TONE_OF_VOICE')).toBeTruthy();
    expect(screen.getByRole('link', { name: 'К примерам' })).toBeTruthy();
  });

  it('loads exact evaluator versions in bounded batches', async () => {
    const bindings = Array.from({ length: 14 }, (_, index) => (
      evaluatorBinding(`CHECK_${String(index + 1).padStart(2, '0')}`, 1)
    ));
    vi.mocked(profileApi.getPushEvaluatorProfileV1Publication)
      .mockResolvedValue(storedPublication(bindings));
    renderPushQualityTest(<PushDatasetsPage />);

    fireEvent.click(await screen.findByRole('link', {
      name: /Регрессия промо-пушей/,
    }));
    const modeSelect = await screen.findByRole('combobox', {
      name: 'Способ выбора версий проверок',
    });
    fireEvent.change(modeSelect, { target: { value: 'EXACT' } });

    expect(await screen.findByRole('heading', {
      name: 'Конкретные версии проверок',
    })).toBeTruthy();
    await waitFor(() => expect(evaluatorApi.getGlobalPushEvaluator)
      .toHaveBeenCalledTimes(12));
    expect(screen.getByText('Показано 12 из 14')).toBeTruthy();

    fireEvent.click(screen.getByRole('button', { name: 'Показать ещё 2' }));
    await waitFor(() => expect(evaluatorApi.getGlobalPushEvaluator)
      .toHaveBeenCalledTimes(14));
    expect(screen.getByText('Показано 14 из 14')).toBeTruthy();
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
    vi.mocked(datasetApi.createPushDatasetRevision).mockResolvedValue({
      id: 'revision-1',
      projectId: project.id,
      datasetId: regressionDataset().id,
      revisionNumber: 1,
      datasetRevision: 2,
      purpose: 'REGRESSION',
      itemCount: 1,
      contentSha256: 'c'.repeat(64),
      createdBy: 'owner',
      createdAt: '2026-08-16T10:00:00.000Z',
    });
    vi.mocked(datasetApi.launchPushDatasetTestRun).mockResolvedValue({
      id: 'run-calibration',
      projectId: project.id,
      datasetId: regressionDataset().id,
      datasetRevisionId: 'revision-1',
      profilePublicationId: 'publication-calibration',
      profileId: 'profile-calibration',
      profileVersion: 1,
      executionPlanDigest: 'b'.repeat(64),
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
    const profileSelect = await screen.findByRole('combobox', {
      name: 'Профиль проверок',
    });
    await waitFor(() => expect((profileSelect as HTMLSelectElement).value)
      .toBe('profile-1:3'));
    fireEvent.change(profileSelect, {
      target: { value: 'profile-calibration:1' },
    });

    expect(await screen.findByText('Профиль не по умолчанию')).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: 'Запустить прогон' }));
    await waitFor(() => expect(datasetApi.launchPushDatasetTestRun)
      .toHaveBeenCalledWith(project.id, regressionDataset().id, {
        datasetRevisionId: 'revision-1',
        profilePublicationId: 'publication-calibration',
        evaluatorVersions: [],
      }));
  });
});
