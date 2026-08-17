import { cleanup, fireEvent, screen, waitFor, within } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { useTestCasesStore } from '../tms/useTestCasesStore';
import { PushEvaluatorLibraryWorkspace } from './PushEvaluatorLibraryWorkspace';
import { renderPushQualityTest } from './pushQualityTestHarness';

const mocks = vi.hoisted(() => ({
  listProjects: vi.fn(),
  listEvaluators: vi.fn(),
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
    listGlobalPushEvaluators: mocks.listEvaluators,
  };
});

vi.mock('./PushGlobalEvaluatorCatalogPage', () => ({
  PushGlobalEvaluatorEditor: ({ evaluatorCode }: { evaluatorCode: string }) => (
    <div>Редактор {evaluatorCode}</div>
  ),
}));

const projectId = '92a32e7d-7dee-4da3-8607-db7f4279a28a';

beforeEach(() => {
  vi.clearAllMocks();
  window.history.replaceState(
    {},
    '',
    `/ai-agent-testing/push-quality/evaluators?projectId=${projectId}`,
  );
  useTestCasesStore.getState().setSelectedProjectId(projectId);
  mocks.listProjects.mockResolvedValue([{ id: projectId, name: 'Проект' }]);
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
    expect(within(table).getByRole('columnheader', { name: 'Название' })).toBeTruthy();
    expect(within(table).getByRole('columnheader', { name: 'Описание' })).toBeTruthy();
    expect(within(table).getByRole('cell', { name: 'Длина заголовка' })).toBeTruthy();
    expect(within(table).getByRole('cell', {
      name: 'Проверяет допустимую длину заголовка.',
    })).toBeTruthy();
    expect(within(catalogArea).getByRole('searchbox', {
      name: 'Поиск проверок',
    })).toBeTruthy();
    expect(within(catalogArea).getByRole('button', {
      name: 'Настройка колонок: 9 из 9',
    })).toBeTruthy();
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
      name: 'Открыть проверку',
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
});
