import { cleanup, createEvent, fireEvent, screen, waitFor, within } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { useTestCasesStore } from '../tms/useTestCasesStore';
import { useUserStore } from '../../state/useUserStore';
import { PushEvaluatorLibraryWorkspace } from './PushEvaluatorLibraryWorkspace';
import { renderPushQualityTest } from './pushQualityTestHarness';

const mocks = vi.hoisted(() => ({
  archiveEvaluator: vi.fn(),
  confirmAction: vi.fn(),
  deleteEvaluator: vi.fn(),
  getEvaluator: vi.fn(),
  listProjects: vi.fn(),
  listEvaluators: vi.fn(),
  listProjectEvaluators: vi.fn(),
}));

vi.mock('../../components/confirmation', () => ({
  confirmAction: mocks.confirmAction,
}));

vi.mock('./api', async (importOriginal) => {
  const original = await importOriginal<typeof import('./api')>();
  return {
    ...original,
    listPushEvaluationProjects: mocks.listProjects,
  };
});

vi.mock('./pushGlobalEvaluatorApi', async (importOriginal) => {
  const original = await importOriginal<typeof import('./pushGlobalEvaluatorApi')>();
  return {
    ...original,
    archiveGlobalPushEvaluator: mocks.archiveEvaluator,
    deleteGlobalPushEvaluator: mocks.deleteEvaluator,
    getGlobalPushEvaluator: mocks.getEvaluator,
    listGlobalPushEvaluators: mocks.listEvaluators,
    listProjectPushEvaluatorDefinitions: mocks.listProjectEvaluators,
  };
});

vi.mock('./PushGlobalEvaluatorCatalogPage', () => ({
  PushGlobalEvaluatorEditor: ({
    evaluatorCode,
    readOnly,
    onEvaluatorVersionChange,
    onDirtyChange,
  }: {
    evaluatorCode: string;
    readOnly?: boolean;
    onEvaluatorVersionChange?: (versionId: string) => void;
    onDirtyChange?: (dirty: boolean) => void;
  }) => (
    <div data-editor-read-only={readOnly ? 'true' : 'false'}>
      <span>Редактор {evaluatorCode}</span>
      <button type="button" onClick={() => onDirtyChange?.(true)}>
        Изменить проверку
      </button>
      <button type="button" onClick={() => onEvaluatorVersionChange?.('historical-version')}>
        Выбрать историческую версию
      </button>
    </div>
  ),
}));

vi.mock('./PushEvaluatorReviewComments', () => ({
  PushEvaluatorReviewComments: ({
    evaluatorCode,
    active,
    canCreate,
  }: {
    evaluatorCode: string;
    active: boolean;
    canCreate: boolean;
  }) => (
    <div data-review-comments-active={active ? 'true' : 'false'}
      data-review-comments-can-create={canCreate ? 'true' : 'false'}>
      Отзывы для {evaluatorCode}
    </div>
  ),
}));

const projectId = '92a32e7d-7dee-4da3-8607-db7f4279a28a';

beforeEach(() => {
  vi.clearAllMocks();
  mocks.confirmAction.mockReset();
  mocks.confirmAction.mockResolvedValue(true);
  useUserStore.getState().markAnonymous();
  window.history.replaceState(
    {},
    '',
    `/ai-agent-testing/push-quality/evaluators?projectId=${projectId}`,
  );
  useTestCasesStore.getState().setSelectedProjectId(projectId);
  mocks.listProjects.mockResolvedValue([{ id: projectId, name: 'Проект' }]);
  mocks.getEvaluator.mockImplementation((evaluatorCode: string) => Promise.resolve({
    etag: `"push-global-evaluator-${evaluatorCode}-1"`,
    resource: {},
  }));
  mocks.deleteEvaluator.mockImplementation((evaluatorCode: string) => Promise.resolve({
    evaluatorCode,
    deleted: true,
  }));
  mocks.archiveEvaluator.mockImplementation((evaluatorCode: string) => Promise.resolve({
    etag: `"push-global-evaluator-${evaluatorCode}-2"`,
    resource: { definition: { lifecycleState: 'ARCHIVED' } },
  }));
  const catalog = {
    contractVersion: 'push-global-evaluator-contract-v1',
    evaluators: [
      {
        evaluatorCode: 'TOV_TITLE_LENGTH',
        familyCode: 'LENGTH',
        label: 'Длина заголовка',
        description: 'Проверяет допустимую длину заголовка.',
        executionMechanism: 'DETERMINISTIC',
        lifecycleState: 'ACTIVE',
        definitionRevision: 14,
        currentVersionId: 'stored-evaluator-version-14',
        productionVersionId: 'stored-evaluator-version-14',
        createdAt: '2026-08-01T09:53:27Z',
        updatedAt: '2026-08-16T10:00:00Z',
      },
      {
        evaluatorCode: 'TOV_SIMPLE_LANGUAGE',
        familyCode: 'STYLE',
        label: 'Простой язык',
        description: 'Проверяет понятность формулировок.',
        executionMechanism: 'LLM',
        lifecycleState: 'DRAFT',
        definitionRevision: 3,
        currentVersionId: 'stored-evaluator-version-3',
        productionVersionId: null,
        createdAt: '2026-08-02T09:53:27Z',
        updatedAt: '2026-08-15T10:00:00Z',
      },
      {
        evaluatorCode: 'CUSTOM_EMPTY_DRAFT',
        familyCode: 'GENERAL',
        label: 'Черновик без версий',
        description: 'Пустой черновик для проверки управления.',
        executionMechanism: null,
        lifecycleState: 'DRAFT',
        definitionRevision: 1,
        currentVersionId: null,
        productionVersionId: null,
        createdAt: '2026-08-03T09:53:27Z',
        updatedAt: '2026-08-14T10:00:00Z',
      },
    ],
  };
  mocks.listEvaluators.mockResolvedValue(catalog);
  mocks.listProjectEvaluators.mockResolvedValue(catalog);
});

afterEach(() => {
  cleanup();
  useUserStore.getState().markAnonymous();
  window.history.replaceState({}, '', '/');
});

describe('PushEvaluatorLibraryWorkspace', () => {
  it('loads reader catalog through the selected project without requesting admin data', async () => {
    renderPushQualityTest(<PushEvaluatorLibraryWorkspace canManageGlobalCatalog={false} />);

    expect(await screen.findByRole('link', { name: 'Длина заголовка' })).toBeTruthy();
    expect(mocks.listProjectEvaluators).toHaveBeenCalledWith(projectId);
    expect(mocks.listEvaluators).not.toHaveBeenCalled();
    expect(screen.queryByRole('button', { name: 'Создать проверку' })).toBeNull();
  });

  it('keeps global authoring catalog for administrators', async () => {
    renderPushQualityTest(<PushEvaluatorLibraryWorkspace canManageGlobalCatalog />);

    expect(await screen.findByRole('link', { name: 'Длина заголовка' })).toBeTruthy();
    expect(mocks.listEvaluators).toHaveBeenCalledOnce();
    expect(mocks.listProjectEvaluators).not.toHaveBeenCalled();
  });

  it('opens the evaluator in a peek drawer and navigates between checks', async () => {
    renderPushQualityTest(
      <PushEvaluatorLibraryWorkspace canManageGlobalCatalog={false} />,
    );

    const catalogArea = await screen.findByRole('region', {
      name: 'Список проверок',
    });
    expect(screen.queryByRole('dialog')).toBeNull();

    const table = within(catalogArea).getByRole('table', {
      name: 'Глобальный каталог проверок',
    });
    const headerRow = table.querySelector<HTMLElement>('[data-table-header="true"]');
    expect(headerRow).toBeTruthy();
    expect(getComputedStyle(headerRow!).gridTemplateColumns).toBe(
      '32px minmax(240px, max-content) minmax(240px, 1fr) 112px '
      + 'minmax(180px, max-content) minmax(180px, max-content) 112px 84px '
      + 'minmax(150px, max-content) minmax(150px, max-content) 152px 152px',
    );
    expect(within(table).getByRole('columnheader', { name: 'Название проверки' })
      .getAttribute('aria-sort')).toBe('ascending');
    expect(within(table).getByRole('columnheader', { name: 'Описание проверки' })).toBeTruthy();
    expect(within(table).getByRole('columnheader', { name: 'Тип' })).toBeTruthy();
    expect(within(table).getByRole('columnheader', { name: 'Создано' })).toBeTruthy();
    expect(within(table).getByRole('columnheader', { name: 'Обновлено' })).toBeTruthy();
    expect(within(table).getByRole('cell', { name: 'Длина заголовка' })).toBeTruthy();
    expect(within(table).getByRole('cell', {
      name: 'Проверяет допустимую длину заголовка.',
    })).toBeTruthy();
    expect(within(table).getByRole('cell', { name: 'Длина текста' })).toBeTruthy();
    expect(within(table).getByRole('cell', { name: 'Стиль' })).toBeTruthy();
    expect(within(table).getByRole('cell', { name: 'Обычная' })).toBeTruthy();
    expect(within(table).getByRole('cell', { name: 'Языковая модель' })).toBeTruthy();
    expect(within(table).getByRole('cell', { name: 'Не задан' })).toBeTruthy();
    expect(within(table).queryByRole('cell', { name: 'LENGTH' })).toBeNull();
    expect(within(table).queryByRole('cell', { name: 'STYLE' })).toBeNull();
    expect(within(catalogArea).getByRole('searchbox', {
      name: 'Поиск проверок',
    })).toBeTruthy();
    expect(within(catalogArea).getByRole('button', {
      name: 'Настройка колонок: 11 из 11',
    })).toBeTruthy();
    expect(within(table).getAllByRole('time')[0]?.getAttribute('datetime'))
      .toBe('2026-08-01T09:53:27.000Z');
    expect(within(catalogArea).getByRole('button', {
      name: 'Обновить каталог проверок',
    })).toBeTruthy();
    const selectFirst = within(table).getByRole('checkbox', {
      name: 'Выбрать строку TOV_TITLE_LENGTH',
    }) as HTMLInputElement;
    fireEvent.click(selectFirst);
    expect(selectFirst.checked).toBe(true);
    const selectAll = within(table).getByRole('checkbox', {
      name: 'Выбрать все строки',
    }) as HTMLInputElement;
    expect(selectAll.indeterminate).toBe(true);

    fireEvent.contextMenu(within(table).getByText('Длина заголовка'));
    fireEvent.click(await screen.findByRole('menuitem', {
      name: 'Быстрый просмотр',
    }));
    await waitFor(() => expect(
      new URLSearchParams(window.location.search).get('peek'),
    ).toBe('TOV_TITLE_LENGTH'));
    fireEvent.click((await screen.findByRole('dialog', {
      name: 'Длина заголовка',
    })).querySelector('[aria-label="Закрыть панель"]') as HTMLElement);
    await waitFor(() => expect(
      new URLSearchParams(window.location.search).get('peek'),
    ).toBeNull());

    fireEvent.click(within(catalogArea).getByRole('button', {
      name: 'Фильтры текущей страницы',
    }));
    const filters = within(catalogArea).getByRole('region', {
      name: 'Фильтры каталога проверок',
    });
    fireEvent.change(within(filters).getByRole('combobox', {
      name: 'Состояние проверки',
    }), { target: { value: 'DRAFT' } });
    await waitFor(() => expect(within(table).queryByText('Длина заголовка')).toBeNull());
    expect(within(table).getByText('Простой язык')).toBeTruthy();

    fireEvent.click(within(catalogArea).getByRole('button', {
      name: 'Сбросить фильтры',
    }));
    expect(await within(table).findByText('Длина заголовка')).toBeTruthy();

    fireEvent.click(within(table).getByText('Проверяет допустимую длину заголовка.'));

    await waitFor(() => expect(
      new URLSearchParams(window.location.search).get('peek'),
    ).toBe('TOV_TITLE_LENGTH'));

    const drawer = await screen.findByRole('dialog', {
      name: 'Длина заголовка',
    });
    const editorArea = within(drawer).getByRole('region', {
      name: 'Редактор выбранной проверки',
    });
    expect(catalogArea.contains(drawer)).toBe(false);
    expect(within(editorArea).getByText('Редактор TOV_TITLE_LENGTH')
      .closest('[data-editor-read-only]')?.getAttribute('data-editor-read-only')).toBe('true');
    expect(within(drawer).getByRole('tab', {
      name: 'Инструкция',
    }).getAttribute('aria-selected')).toBe('true');
    const commentsTab = within(drawer).getByRole('tab', {
      name: 'Комментарии',
    });
    fireEvent.click(commentsTab);
    expect(commentsTab.getAttribute('aria-selected')).toBe('true');
    expect(within(drawer).getByText('Отзывы для TOV_TITLE_LENGTH')
      .getAttribute('data-review-comments-active')).toBe('true');
    fireEvent.click(within(drawer).getByRole('tab', {
      name: 'Инструкция',
    }));

    const previous = within(drawer).getByRole('button', {
      name: 'Предыдущая проверка (K)',
    }) as HTMLButtonElement;
    expect(previous.disabled).toBe(true);

    fireEvent.click(within(drawer).getByRole('button', {
      name: 'Следующая проверка (J)',
    }));
    await waitFor(() => expect(
      new URLSearchParams(window.location.search).get('peek'),
    ).toBe('TOV_SIMPLE_LANGUAGE'));

    const nextDrawer = await screen.findByRole('dialog', {
      name: 'Простой язык',
    });
    expect(within(nextDrawer).getByText('Редактор TOV_SIMPLE_LANGUAGE')).toBeTruthy();

    fireEvent.click(within(nextDrawer).getByRole('button', {
      name: 'Развернуть панель',
    }));
    expect(within(nextDrawer).getByRole('button', {
      name: 'Свернуть панель',
    })).toBeTruthy();

    fireEvent.click(within(nextDrawer).getByRole('button', {
      name: 'Закрыть панель',
    }));
    await waitFor(() => expect(
      new URLSearchParams(window.location.search).get('peek'),
    ).toBeNull());
    expect(screen.queryByRole('dialog')).toBeNull();
  });

  it('provides guarded CRUD actions from the evaluator row context menu', async () => {
    renderPushQualityTest(
      <PushEvaluatorLibraryWorkspace canManageGlobalCatalog />,
    );

    const table = await screen.findByRole('table', {
      name: 'Глобальный каталог проверок',
    });
    fireEvent.contextMenu(within(table).getByText('Длина заголовка'));

    expect(await screen.findByRole('menuitem', { name: 'Быстрый просмотр' })).toBeTruthy();
    expect(screen.getByRole('menuitem', { name: 'Открыть страницу проверки' })).toBeTruthy();
    expect(screen.getByRole('menuitem', { name: 'Редактировать' })).toBeTruthy();
    expect(screen.getByRole('menuitem', { name: 'Новая проверка' })).toBeTruthy();
    expect(screen.getByRole('menuitem', { name: 'Архивировать' })
      .getAttribute('aria-disabled')).toBeNull();
    expect(screen.getByRole('menuitem', { name: 'Удалить' })
      .getAttribute('aria-disabled')).toBe('true');

    fireEvent.click(screen.getByRole('menuitem', { name: 'Новая проверка' }));
    expect(await screen.findByRole('heading', {
      name: 'Новая глобальная проверка',
    })).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: 'Отмена' }));

    fireEvent.contextMenu(within(table).getByText('Длина заголовка'));
    fireEvent.click(await screen.findByRole('menuitem', {
      name: 'Редактировать',
    }));
    const drawer = await screen.findByRole('dialog', {
      name: 'Длина заголовка',
    });
    expect(within(drawer).getByText('Редактор TOV_TITLE_LENGTH')).toBeTruthy();
    fireEvent.click(within(drawer).getByRole('button', {
      name: 'Закрыть панель',
    }));

    mocks.listEvaluators.mockResolvedValueOnce({
      contractVersion: 'push-global-evaluator-contract-v1',
      evaluators: [
        {
          evaluatorCode: 'TOV_TITLE_LENGTH',
          familyCode: 'LENGTH',
          label: 'Длина заголовка',
          description: 'Проверяет допустимую длину заголовка.',
          lifecycleState: 'ACTIVE',
          definitionRevision: 14,
          currentVersionId: 'stored-evaluator-version-14',
          productionVersionId: 'stored-evaluator-version-14',
          updatedAt: '2026-08-16T10:00:00Z',
        },
        {
          evaluatorCode: 'TOV_SIMPLE_LANGUAGE',
          familyCode: 'STYLE',
          label: 'Простой язык',
          description: 'Проверяет понятность формулировок.',
          lifecycleState: 'DRAFT',
          definitionRevision: 3,
          currentVersionId: 'stored-evaluator-version-3',
          productionVersionId: null,
          updatedAt: '2026-08-15T10:00:00Z',
        },
      ],
    });
    fireEvent.contextMenu(within(table).getByText('Черновик без версий'));
    const deleteItem = await screen.findByRole('menuitem', { name: 'Удалить' });
    expect(deleteItem.getAttribute('aria-disabled')).toBeNull();
    fireEvent.click(deleteItem);

    await waitFor(() => expect(mocks.confirmAction).toHaveBeenCalledWith({
      title: 'Удалить проверку «Черновик без версий»?',
      message: 'Будет удалён пустой черновик без версий. '
        + 'Это действие нельзя отменить через интерфейс.',
      confirmLabel: 'Удалить',
      tone: 'danger',
    }));
    await waitFor(() => expect(mocks.deleteEvaluator).toHaveBeenCalledWith(
      'CUSTOM_EMPTY_DRAFT',
      '"push-global-evaluator-CUSTOM_EMPTY_DRAFT-1"',
    ));
    await waitFor(() => expect(
      within(table).queryByText('Черновик без версий'),
    ).toBeNull());
    expect(screen.getByText('Проверка «Черновик без версий» удалена.'))
      .toBeTruthy();
  });

  it('archives an active evaluator only after confirmation and with a fresh ETag', async () => {
    renderPushQualityTest(
      <PushEvaluatorLibraryWorkspace canManageGlobalCatalog />,
    );
    const table = await screen.findByRole('table', {
      name: 'Глобальный каталог проверок',
    });
    fireEvent.contextMenu(within(table).getByText('Длина заголовка'));
    fireEvent.click(await screen.findByRole('menuitem', {
      name: 'Архивировать',
    }));

    await waitFor(() => expect(mocks.confirmAction).toHaveBeenCalledWith({
      title: 'Архивировать проверку «Длина заголовка»?',
      message: 'Проверка больше не будет доступна для новых профилей. '
        + 'Опубликованные версии и результаты завершённых аудитов сохранятся.',
      confirmLabel: 'Архивировать',
      tone: 'danger',
    }));
    await waitFor(() => expect(mocks.archiveEvaluator).toHaveBeenCalledWith(
      'TOV_TITLE_LENGTH',
      '"push-global-evaluator-TOV_TITLE_LENGTH-1"',
    ));
    expect(screen.getByText('Проверка «Длина заголовка» архивирована.'))
      .toBeTruthy();
  });

  it('shows every loaded evaluator on the first page by default', async () => {
    const evaluators = Array.from({ length: 12 }, (_, index) => ({
      evaluatorCode: `CHECK_${String(index + 1).padStart(2, '0')}`,
      familyCode: 'GENERAL',
      label: `Проверка ${String(index + 1).padStart(2, '0')}`,
      description: `Описание проверки ${index + 1}.`,
      lifecycleState: 'ACTIVE',
      definitionRevision: index + 1,
      currentVersionId: `version-${index + 1}`,
      productionVersionId: `version-${index + 1}`,
      updatedAt: '2026-08-16T10:00:00Z',
    }));
    mocks.listProjectEvaluators.mockResolvedValue({
      contractVersion: 'push-global-evaluator-contract-v1',
      evaluators,
    });

    renderPushQualityTest(
      <PushEvaluatorLibraryWorkspace canManageGlobalCatalog={false} />,
    );

    const table = await screen.findByRole('table', {
      name: 'Глобальный каталог проверок',
    });
    expect(within(table).getAllByRole('row')).toHaveLength(13);
    expect(screen.getByText('Показано 1-12 из 12')).toBeTruthy();

    fireEvent.click(within(table).getByRole('checkbox', {
      name: 'Выбрать все строки',
    }));
    expect(within(table).getByRole('checkbox', {
      name: 'Снять выбор со всех строк',
    })).toBeTruthy();
    expect(within(table).getAllByRole('checkbox', { checked: true }))
      .toHaveLength(13);
  });

  it('opens the evaluator page from its name and preserves the catalog sort', async () => {
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/evaluators?projectId=${projectId}&sort=lifecycleState`,
    );
    renderPushQualityTest(<PushEvaluatorLibraryWorkspace />);

    const table = await screen.findByRole('table', {
      name: 'Глобальный каталог проверок',
    });
    const link = within(table).getByRole('link', { name: 'Длина заголовка' });
    const target = new URL(link.getAttribute('href') ?? '', window.location.origin);

    expect(target.pathname)
      .toBe('/ai-agent-testing/push-quality/evaluators/TOV_TITLE_LENGTH');
    expect(target.searchParams.get('tab')).toBe('definition');
    expect(target.searchParams.get('evaluatorVersionId'))
      .toBe('stored-evaluator-version-14');
    expect(target.searchParams.get('catalogSort')).toBe('lifecycleState');
    expect(target.searchParams.has('peek')).toBe(false);

    fireEvent.click(link);
    await waitFor(() => expect(window.location.pathname)
      .toBe('/ai-agent-testing/push-quality/evaluators/TOV_TITLE_LENGTH'));
    expect(new URLSearchParams(window.location.search).get('tab')).toBe('definition');
    expect(new URLSearchParams(window.location.search).get('catalogSort'))
      .toBe('lifecycleState');
  });

  it('navigates the drawer in the active table sort order', async () => {
    renderPushQualityTest(
      <PushEvaluatorLibraryWorkspace canManageGlobalCatalog={false} />,
    );

    const table = await screen.findByRole('table', {
      name: 'Глобальный каталог проверок',
    });
    fireEvent.click(within(table).getByRole('button', { name: 'Код' }));

    await waitFor(() => expect(within(table).getAllByRole('row').slice(1).map(row => (
      within(row).getAllByRole('cell')[4]?.textContent
    ))).toEqual([
      'CUSTOM_EMPTY_DRAFT',
      'TOV_SIMPLE_LANGUAGE',
      'TOV_TITLE_LENGTH',
    ]));

    fireEvent.click(within(table).getByText('Проверяет допустимую длину заголовка.'));
    const drawer = await screen.findByRole('dialog', {
      name: 'Длина заголовка',
    });
    expect((within(drawer).getByRole('button', {
      name: 'Следующая проверка (J)',
    }) as HTMLButtonElement).disabled).toBe(true);

    fireEvent.click(within(drawer).getByRole('button', {
      name: 'Предыдущая проверка (K)',
    }));
    await waitFor(() => expect(
      new URLSearchParams(window.location.search).get('peek'),
    ).toBe('TOV_SIMPLE_LANGUAGE'));

    fireEvent.click(screen.getByRole('button', {
      name: 'Направление сортировки: по возрастанию. Изменить на по убыванию',
    }));
    await waitFor(() => expect(new URLSearchParams(window.location.search).get('desc')).toBe('true'));
    const reverseDrawer = await screen.findByRole('dialog', {
      name: 'Простой язык',
    });
    fireEvent.click(within(reverseDrawer).getByRole('button', {
      name: 'Следующая проверка (J)',
    }));
    await waitFor(() => expect(
      new URLSearchParams(window.location.search).get('peek'),
    ).toBe('CUSTOM_EMPTY_DRAFT'));
  });

  it('handles repeated keyboard navigation in the same direction', async () => {
    renderPushQualityTest(
      <PushEvaluatorLibraryWorkspace canManageGlobalCatalog={false} />,
    );

    const table = await screen.findByRole('table', {
      name: 'Глобальный каталог проверок',
    });
    fireEvent.click(within(table).getByText('Проверяет допустимую длину заголовка.'));
    const drawer = await screen.findByRole('dialog', {
      name: 'Длина заголовка',
    });
    const closeButton = within(drawer).getByRole('button', {
      name: 'Закрыть панель',
    });
    closeButton.focus();

    fireEvent.keyDown(closeButton, { key: 'ArrowDown' });
    await waitFor(() => expect(
      new URLSearchParams(window.location.search).get('peek'),
    ).toBe('TOV_SIMPLE_LANGUAGE'));

    fireEvent.keyDown(document.activeElement ?? document.body, {
      key: 'ArrowDown',
    });
    await waitFor(() => expect(
      new URLSearchParams(window.location.search).get('peek'),
    ).toBe('CUSTOM_EMPTY_DRAFT'));

    fireEvent.keyDown(document.activeElement ?? document.body, {
      key: 'ArrowUp',
    });
    await waitFor(() => expect(
      new URLSearchParams(window.location.search).get('peek'),
    ).toBe('TOV_SIMPLE_LANGUAGE'));

    fireEvent.keyDown(document.activeElement ?? document.body, { key: 'k' });
    await waitFor(() => expect(
      new URLSearchParams(window.location.search).get('peek'),
    ).toBe('TOV_TITLE_LENGTH'));

    fireEvent.keyDown(document.activeElement ?? document.body, { key: 'j' });
    await waitFor(() => expect(
      new URLSearchParams(window.location.search).get('peek'),
    ).toBe('TOV_SIMPLE_LANGUAGE'));
  });

  it('exposes the exact historical version as a native new-tab link', async () => {
    const catalogHref = `/ai-agent-testing/push-quality/evaluators?projectId=${projectId}`
      + '&q=язык&lifecycle=DRAFT&family=STYLE&sort=updatedAt&desc=true';
    window.history.replaceState({}, '', catalogHref);
    renderPushQualityTest(<PushEvaluatorLibraryWorkspace canManageGlobalCatalog />);

    const table = await screen.findByRole('table', { name: 'Глобальный каталог проверок' });
    expect((screen.getByRole('searchbox', { name: 'Поиск проверок' }) as HTMLInputElement).value)
      .toBe('язык');
    expect((screen.getByRole('combobox', { name: 'Группа проверки' }) as HTMLSelectElement).value)
      .toBe('STYLE');
    expect(within(table).queryByText('Длина заголовка')).toBeNull();
    expect(within(table).getByRole('columnheader', { name: 'Обновлено' })
      .getAttribute('aria-sort')).toBe('descending');

    fireEvent.click(within(table).getByText('Проверяет понятность формулировок.'));
    const drawer = await screen.findByRole('dialog', { name: 'Простой язык' });
    fireEvent.click(within(drawer).getByRole('button', { name: 'Выбрать историческую версию' }));
    await waitFor(() => expect(new URLSearchParams(window.location.search).get('evaluatorVersionId'))
      .toBe('historical-version'));
    const peekHref = window.location.pathname + window.location.search;
    const pageLink = within(drawer).getByRole('link', { name: 'Открыть страницу проверки' });
    const target = new URL(pageLink.getAttribute('href') ?? '', window.location.origin);
    expect(target.pathname).toBe('/ai-agent-testing/push-quality/evaluators/TOV_SIMPLE_LANGUAGE');
    expect(target.searchParams.get('tab')).toBe('definition');
    expect(target.searchParams.get('evaluatorVersionId')).toBe('historical-version');
    expect(target.searchParams.has('peek')).toBe(false);
    expect(target.searchParams.get('catalogQuery')).toBe('язык');
    expect(pageLink.getAttribute('target')).toBe('_blank');
    expect(pageLink.getAttribute('rel')).toBe('noopener noreferrer');
    let browserHandlesClick = false;
    document.body.addEventListener('click', event => {
      browserHandlesClick = !event.defaultPrevented;
      event.preventDefault();
    }, { once: true });
    const event = createEvent.click(pageLink, { button: 0 });
    fireEvent(pageLink, event);
    expect(browserHandlesClick).toBe(true);
    expect(window.location.pathname + window.location.search).toBe(peekHref);
    expect(await screen.findByRole('dialog', { name: 'Простой язык' })).toBeTruthy();
    expect((screen.getByRole('searchbox', { name: 'Поиск проверок' }) as HTMLInputElement).value)
      .toBe('язык');
    expect(within(table).queryByText('Длина заголовка')).toBeNull();
  });

  it('keeps search, filters and sort after a catalog remount', async () => {
    const view = renderPushQualityTest(<PushEvaluatorLibraryWorkspace />);
    const table = await screen.findByRole('table', { name: 'Глобальный каталог проверок' });
    fireEvent.change(screen.getByRole('searchbox', { name: 'Поиск проверок' }), {
      target: { value: 'язык' },
    });
    await waitFor(() => expect(new URLSearchParams(window.location.search).get('q')).toBe('язык'));
    fireEvent.click(screen.getByRole('button', { name: 'Фильтры текущей страницы' }));
    fireEvent.change(screen.getByRole('combobox', { name: 'Состояние проверки' }), {
      target: { value: 'DRAFT' },
    });
    await waitFor(() => expect(new URLSearchParams(window.location.search).get('lifecycle')).toBe('DRAFT'));
    fireEvent.click(within(table).getByRole('button', { name: 'Код' }));
    await waitFor(() => expect(new URLSearchParams(window.location.search).get('sort')).toBe('evaluatorCode'));
    view.unmount();

    renderPushQualityTest(<PushEvaluatorLibraryWorkspace />);
    const restoredTable = await screen.findByRole('table', { name: 'Глобальный каталог проверок' });
    expect((screen.getByRole('searchbox', { name: 'Поиск проверок' }) as HTMLInputElement).value)
      .toBe('язык');
    expect((screen.getByRole('combobox', { name: 'Состояние проверки' }) as HTMLSelectElement).value)
      .toBe('DRAFT');
    expect(within(restoredTable).getByRole('columnheader', { name: 'Код' })
      .getAttribute('aria-sort')).toBe('ascending');
    expect(within(restoredTable).queryByText('Длина заголовка')).toBeNull();
  });

  it('provides native new-tab links and a separate page action in the row menu', async () => {
    renderPushQualityTest(<PushEvaluatorLibraryWorkspace canManageGlobalCatalog />);
    const table = await screen.findByRole('table', { name: 'Глобальный каталог проверок' });
    fireEvent.click(within(table).getByText('Проверяет допустимую длину заголовка.'));
    const drawer = await screen.findByRole('dialog', { name: 'Длина заголовка' });
    fireEvent.click(within(drawer).getByRole('button', { name: 'Изменить проверку' }));
    const pageLink = within(drawer).getByRole('link', { name: 'Открыть страницу проверки' });
    for (const init of [{ ctrlKey: true }, { metaKey: true }, { shiftKey: true }, { button: 1 }]) {
      let browserHandlesClick = false;
      // Observe after the application handlers, then stop jsdom's unsupported navigation.
      document.body.addEventListener('click', event => {
        browserHandlesClick = !event.defaultPrevented;
        event.preventDefault();
      }, { once: true });
      const event = createEvent.click(pageLink, init);
      fireEvent(pageLink, event);
      expect(browserHandlesClick).toBe(true);
    }
    expect(mocks.confirmAction).not.toHaveBeenCalled();
    expect(new URLSearchParams(window.location.search).get('peek')).toBe('TOV_TITLE_LENGTH');
    fireEvent.contextMenu(within(table).getByText('Простой язык'));
    fireEvent.click(await screen.findByRole('menuitem', { name: 'Открыть страницу проверки' }));
    await waitFor(() => expect(window.location.pathname)
      .toBe('/ai-agent-testing/push-quality/evaluators/TOV_SIMPLE_LANGUAGE'));
    expect(new URLSearchParams(window.location.search).get('evaluatorVersionId'))
      .toBe('stored-evaluator-version-3');
    expect(mocks.confirmAction).toHaveBeenCalledTimes(1);
  });

  it('allows project annotators to comment without global catalog editing', async () => {
    useUserStore.getState().setAuthenticatedUser({
      id: 'reviewer', name: 'Reviewer', email: 'reviewer@example.invalid', initials: 'R',
      roles: ['USER'], permissions: ['PUSH_QUALITY_PROFILE_READ', 'PUSH_QUALITY_ANNOTATE'],
    });
    renderPushQualityTest(<PushEvaluatorLibraryWorkspace />);
    const table = await screen.findByRole('table', { name: 'Глобальный каталог проверок' });
    fireEvent.click(within(table).getByText('Проверяет допустимую длину заголовка.'));
    const drawer = await screen.findByRole('dialog', { name: 'Длина заголовка' });
    fireEvent.click(within(drawer).getByRole('tab', { name: 'Комментарии' }));
    expect(within(drawer).getByText('Отзывы для TOV_TITLE_LENGTH')
      .getAttribute('data-review-comments-can-create')).toBe('true');
  });

  it('keeps a dirty drawer open while opening its page in a new tab', async () => {
    renderPushQualityTest(<PushEvaluatorLibraryWorkspace canManageGlobalCatalog />);
    const table = await screen.findByRole('table', { name: 'Глобальный каталог проверок' });
    fireEvent.click(within(table).getByText('Проверяет допустимую длину заголовка.'));
    const drawer = await screen.findByRole('dialog', { name: 'Длина заголовка' });
    fireEvent.click(within(drawer).getByRole('button', { name: 'Изменить проверку' }));
    const beforeHref = window.location.pathname + window.location.search;
    const pageLink = within(drawer).getByRole('link', { name: 'Открыть страницу проверки' });
    let browserHandlesClick = false;
    document.body.addEventListener('click', event => {
      browserHandlesClick = !event.defaultPrevented;
      event.preventDefault();
    }, { once: true });
    const event = createEvent.click(pageLink, { button: 0 });
    fireEvent(pageLink, event);
    expect(browserHandlesClick).toBe(true);
    expect(mocks.confirmAction).not.toHaveBeenCalled();
    expect(window.location.pathname + window.location.search).toBe(beforeHref);
    expect(screen.getByRole('dialog', { name: 'Длина заголовка' })).toBeTruthy();
  });

  it('protects unsaved editor changes when navigating in the drawer', async () => {
    renderPushQualityTest(
      <PushEvaluatorLibraryWorkspace canManageGlobalCatalog />,
    );

    const table = await screen.findByRole('table', {
      name: 'Глобальный каталог проверок',
    });
    fireEvent.click(within(table).getByText('Проверяет допустимую длину заголовка.'));

    const drawer = await screen.findByRole('dialog', {
      name: 'Длина заголовка',
    });
    fireEvent.click(within(drawer).getByRole('button', {
      name: 'Изменить проверку',
    }));

    mocks.confirmAction.mockResolvedValueOnce(false);
    fireEvent.click(within(drawer).getByRole('button', {
      name: 'Следующая проверка (J)',
    }));

    await waitFor(() => expect(mocks.confirmAction).toHaveBeenCalledWith({
      title: 'Перейти без сохранения?',
      message: 'В проверке есть несохранённые изменения. Если продолжить, они будут потеряны.',
      confirmLabel: 'Продолжить без сохранения',
      cancelLabel: 'Остаться в редакторе',
      tone: 'warning',
    }));
    expect(new URLSearchParams(window.location.search).get('peek'))
      .toBe('TOV_TITLE_LENGTH');

    fireEvent.click(within(drawer).getByRole('button', {
      name: 'Развернуть панель',
    }));
    mocks.confirmAction.mockResolvedValueOnce(false);
    fireEvent.click(within(drawer).getByRole('button', {
      name: 'Закрыть панель',
    }));
    await waitFor(() => expect(mocks.confirmAction).toHaveBeenCalledTimes(2));
    expect(new URLSearchParams(window.location.search).get('peek'))
      .toBe('TOV_TITLE_LENGTH');
    expect(within(drawer).getByRole('button', {
      name: 'Свернуть панель',
    })).toBeTruthy();

    mocks.confirmAction.mockResolvedValueOnce(true);
    fireEvent.click(within(drawer).getByRole('button', {
      name: 'Следующая проверка (J)',
    }));
    await waitFor(() => expect(
      new URLSearchParams(window.location.search).get('peek'),
    ).toBe('TOV_SIMPLE_LANGUAGE'));
  });
});
