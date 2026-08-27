import { cleanup, fireEvent, screen, waitFor, within } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { useTestCasesStore } from '../tms/useTestCasesStore';
import { PushEvaluatorLibraryWorkspace } from './PushEvaluatorLibraryWorkspace';
import { renderPushQualityTest } from './pushQualityTestHarness';

const mocks = vi.hoisted(() => ({
  confirmAction: vi.fn(),
  deleteEvaluator: vi.fn(),
  getEvaluator: vi.fn(),
  listProjects: vi.fn(),
  listEvaluators: vi.fn(),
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
    deleteGlobalPushEvaluator: mocks.deleteEvaluator,
    getGlobalPushEvaluator: mocks.getEvaluator,
    listGlobalPushEvaluators: mocks.listEvaluators,
  };
});

vi.mock('./PushGlobalEvaluatorCatalogPage', () => ({
  PushGlobalEvaluatorEditor: ({
    evaluatorCode,
    onDirtyChange,
  }: {
    evaluatorCode: string;
    onDirtyChange?: (dirty: boolean) => void;
  }) => (
    <div>
      <span>Редактор {evaluatorCode}</span>
      <button type="button" onClick={() => onDirtyChange?.(true)}>
        Изменить проверку
      </button>
    </div>
  ),
}));

const projectId = '92a32e7d-7dee-4da3-8607-db7f4279a28a';

beforeEach(() => {
  vi.clearAllMocks();
  mocks.confirmAction.mockResolvedValue(true);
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
  mocks.listEvaluators.mockResolvedValue({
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
        createdAt: '2026-08-01T09:53:27Z',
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
        createdAt: '2026-08-02T09:53:27Z',
        updatedAt: '2026-08-15T10:00:00Z',
      },
      {
        evaluatorCode: 'CUSTOM_EMPTY_DRAFT',
        familyCode: 'GENERAL',
        label: 'Черновик без версий',
        description: 'Пустой черновик для проверки управления.',
        lifecycleState: 'DRAFT',
        definitionRevision: 1,
        currentVersionId: null,
        productionVersionId: null,
        createdAt: '2026-08-03T09:53:27Z',
        updatedAt: '2026-08-14T10:00:00Z',
      },
    ],
  });
});

afterEach(() => {
  cleanup();
  window.history.replaceState({}, '', '/');
});

describe('PushEvaluatorLibraryWorkspace', () => {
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
    expect(within(table).getByRole('columnheader', { name: 'Название проверки' })
      .getAttribute('aria-sort')).toBe('ascending');
    expect(within(table).getByRole('columnheader', { name: 'Описание проверки' })).toBeTruthy();
    expect(within(table).getByRole('columnheader', { name: 'Создано' })).toBeTruthy();
    expect(within(table).getByRole('cell', { name: 'Длина заголовка' })).toBeTruthy();
    expect(within(table).getByRole('cell', {
      name: 'Проверяет допустимую длину заголовка.',
    })).toBeTruthy();
    expect(within(table).getByRole('cell', { name: 'Длина текста' })).toBeTruthy();
    expect(within(table).getByRole('cell', { name: 'Стиль' })).toBeTruthy();
    expect(within(table).queryByRole('cell', { name: 'LENGTH' })).toBeNull();
    expect(within(table).queryByRole('cell', { name: 'STYLE' })).toBeNull();
    expect(within(catalogArea).getByRole('searchbox', {
      name: 'Поиск проверок',
    })).toBeTruthy();
    expect(within(catalogArea).getByRole('button', {
      name: 'Настройка колонок: 10 из 10',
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
      name: 'Открыть',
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
    expect(within(table).queryByText('Длина заголовка')).toBeNull();
    expect(within(table).getByText('Простой язык')).toBeTruthy();

    fireEvent.click(within(catalogArea).getByRole('button', {
      name: 'Сбросить фильтры',
    }));
    expect(await within(table).findByText('Длина заголовка')).toBeTruthy();

    fireEvent.click(within(table).getByText('Длина заголовка'));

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
    expect(within(editorArea).getByRole('heading', {
      name: 'Длина заголовка',
    })).toBeTruthy();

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
    expect(within(nextDrawer).getByRole('heading', {
      name: 'Простой язык',
    })).toBeTruthy();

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

    expect(await screen.findByRole('menuitem', { name: 'Открыть' })).toBeTruthy();
    expect(screen.getByRole('menuitem', { name: 'Редактировать' })).toBeTruthy();
    expect(screen.getByRole('menuitem', { name: 'Новая проверка' })).toBeTruthy();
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
    mocks.listEvaluators.mockResolvedValue({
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

  it('navigates the drawer in the active table sort order', async () => {
    renderPushQualityTest(
      <PushEvaluatorLibraryWorkspace canManageGlobalCatalog={false} />,
    );

    const table = await screen.findByRole('table', {
      name: 'Глобальный каталог проверок',
    });
    fireEvent.click(within(table).getByRole('button', { name: 'Код' }));

    expect(within(table).getAllByRole('row').slice(1).map(row => (
      within(row).getAllByRole('cell')[3]?.textContent
    ))).toEqual([
      'CUSTOM_EMPTY_DRAFT',
      'TOV_SIMPLE_LANGUAGE',
      'TOV_TITLE_LENGTH',
    ]);

    fireEvent.click(within(table).getByText('Длина заголовка'));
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
    fireEvent.click(within(table).getByText('Длина заголовка'));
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

  it('protects unsaved editor changes when navigating in the drawer', async () => {
    renderPushQualityTest(
      <PushEvaluatorLibraryWorkspace canManageGlobalCatalog />,
    );

    const table = await screen.findByRole('table', {
      name: 'Глобальный каталог проверок',
    });
    fireEvent.click(within(table).getByText('Длина заголовка'));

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
