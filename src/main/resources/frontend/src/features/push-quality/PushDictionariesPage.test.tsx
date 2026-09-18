import { cleanup, fireEvent, screen, waitFor, within } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { PushDictionariesPage } from './PushDictionariesPage';
import { renderPushQualityTest } from './pushQualityTestHarness';

const mocks = vi.hoisted(() => ({
  createDraft: vi.fn(),
  updateDraft: vi.fn(),
  deleteDraft: vi.fn(),
  publishDraft: vi.fn(),
  confirmAction: vi.fn(),
  dictionaryResources: vi.fn(),
}));

const projectId = '10000000-0000-0000-0000-000000000001';

vi.mock('./pushProfileApi', async (importOriginal) => {
  const original = await importOriginal<typeof import('./pushProfileApi')>();
  return {
    ...original,
    createPushProjectDictionaryDraft: mocks.createDraft,
    updatePushProjectDictionaryDraft: mocks.updateDraft,
    deletePushProjectDictionaryDraft: mocks.deleteDraft,
    publishPushProjectDictionaryDraft: mocks.publishDraft,
    createPushProfileIdempotencyKey: () => 'dictionary-test-key',
  };
});

vi.mock('../../components/confirmation/confirmAction', () => ({
  confirmAction: mocks.confirmAction,
}));

vi.mock('./usePushProfileResources', () => ({
  usePushProfileFoundation: () => ({
    catalog: {
      data: {
        references: {
          projectOwnedTypes: [
            {
              type: 'EDITORIAL_LEXICON',
              label: 'Редакционный словарь',
              description: 'Редакционные слова и формулировки.',
              editor: 'TWO_COLUMN_TABLE',
              versioned: true,
              mutationEndpointAvailable: true,
              requiredPermission: 'PUSH_QUALITY_PROFILE_EDIT',
            },
            {
              type: 'WORD_REPLACEMENTS',
              label: 'Замены',
              description: 'Термины и рекомендуемые замены.',
              editor: 'TWO_COLUMN_TABLE',
              versioned: true,
              mutationEndpointAvailable: true,
              requiredPermission: 'PUSH_QUALITY_PROFILE_EDIT',
            },
          ],
        },
      },
      isLoading: false,
      isError: false,
      error: null,
    },
    capabilities: {
      data: {
        operations: [{ code: 'EDIT_PROJECT_DICTIONARIES', allowed: true }],
      },
    },
  }),
  usePushProjectDictionaryResources: (
    projectIdValue: string,
    types: string[],
    enabled: boolean,
  ) => {
    mocks.dictionaryResources(projectIdValue, types, enabled);
    return {
      state: {
      data: [
        {
          type: 'LEGAL_REFERENCE',
          editor: 'TWO_COLUMN_TABLE',
          draft: {
            id: '20000000-0000-0000-0000-000000000010',
            displayName: 'Юридические справки',
            description: 'Правовые формулировки проекта.',
            revision: 1,
            createdAt: '2026-08-04T12:00:00.000Z',
            updatedAt: '2026-08-04T12:01:02.000Z',
            entries: [{
              entryId: '30000000-0000-0000-0000-000000000010',
              term: 'law',
              value: 'allowed wording',
              note: null,
            }],
          },
          latestPublished: null,
          evaluatorUsages: [],
        },
        {
          type: 'PRODUCT_CATALOG',
          editor: 'TWO_COLUMN_TABLE',
          draft: {
            id: '20000000-0000-0000-0000-000000000011',
            displayName: 'Каталог продуктов',
            description: 'Продукты проекта.',
            revision: 1,
            createdAt: '2026-08-04T13:00:00.000Z',
            updatedAt: '2026-08-04T13:01:02.000Z',
            entries: [{
              entryId: '30000000-0000-0000-0000-000000000011',
              term: 'sku',
              value: 'Product name',
              note: null,
            }],
          },
          latestPublished: null,
          evaluatorUsages: [],
        },
        {
          type: 'EDITORIAL_LEXICON',
          editor: 'TWO_COLUMN_TABLE',
          draft: null,
          latestPublished: null,
          evaluatorUsages: [{
            type: 'EDITORIAL_LEXICON',
            evaluatorCode: 'TOV_HUMOR_SAFETY',
            evaluatorLabel: 'Безопасность юмора',
            lifecycleState: 'ACTIVE',
            versionId: '40000000-0000-0000-0000-000000000001',
            version: 29,
            current: true,
            production: true,
          }],
        },
        {
          type: 'WORD_REPLACEMENTS',
          editor: 'TWO_COLUMN_TABLE',
          draft: null,
          latestPublished: null,
          evaluatorUsages: [],
        },
      ],
        isLoading: false,
        isError: false,
        error: null,
        refetch: vi.fn(),
      },
      versions: [
        { data: [], isLoading: false, isError: false, refetch: vi.fn() },
        { data: [], isLoading: false, isError: false, refetch: vi.fn() },
      ],
    };
  },
}));

beforeEach(() => {
  vi.clearAllMocks();
  window.history.replaceState(
    {},
    '',
    `/ai-agent-testing/push-quality/dictionaries?projectId=${projectId}`,
  );
  mocks.createDraft.mockResolvedValue({
    resource: {
      id: '20000000-0000-0000-0000-000000000001',
      revision: 1,
    },
    etag: '"push-project-dictionary-draft-1"',
  });
  mocks.updateDraft.mockResolvedValue({
    resource: {
      id: '20000000-0000-0000-0000-000000000010',
      revision: 2,
    },
    etag: '"push-project-dictionary-draft-2"',
  });
  mocks.deleteDraft.mockResolvedValue(undefined);
  mocks.confirmAction.mockResolvedValue(false);
});

afterEach(() => {
  cleanup();
  window.history.replaceState({}, '', '/');
});

describe('PushDictionariesPage', () => {
  it('shows the independent dictionaries section before datasets and sources of truth', async () => {
    renderPushQualityTest(<PushDictionariesPage />);

    const table = await screen.findByRole('table', { name: 'Справочники проекта' });
    expect(table).toBeTruthy();
    const headerRow = table.querySelector<HTMLElement>('[data-table-header="true"]');
    expect(headerRow).toBeTruthy();
    expect(getComputedStyle(headerRow!).gridTemplateColumns).toBe(
      'minmax(260px, max-content) minmax(210px, max-content) '
      + '160px 100px 130px 140px 152px 152px 96px',
    );
    const tableFrame = table.closest<HTMLElement>('[data-storybook-scroll-area="true"]');
    expect(tableFrame?.getAttribute('data-scrollbar-orientation')).toBe('both');
    expect(tableFrame?.className).not.toMatch(/responsiveCards/);
    const pagination = screen.getByRole('navigation', {
      name: 'Навигация по страницам таблицы',
    });
    const rangeButton = within(pagination).getByRole('button', {
      name: /Изменить количество отображаемых строк:/,
    });
    fireEvent.click(rangeButton);
    expect(screen.getByRole('menuitem', { name: '100 строк' }).className)
      .toContain('rangeMenuItemSelected');
    fireEvent.click(rangeButton);
    expect(within(table).getByRole('columnheader', { name: 'Справочник' })
      .getAttribute('aria-sort')).toBe('ascending');
    expect(within(table).getByRole('columnheader', { name: 'Создано' })).toBeTruthy();
    expect(within(table).getByRole('columnheader', { name: 'Обновлено' })).toBeTruthy();
    expect(within(table).getByRole('columnheader', {
      name: 'Действия со строкой',
    })).toBeTruthy();
    const createdTime = table.querySelector<HTMLTimeElement>(
      'time[datetime="2026-08-04T12:00:00.000Z"]',
    );
    const updatedTime = table.querySelector<HTMLTimeElement>(
      'time[datetime="2026-08-04T12:01:02.000Z"]',
    );
    expect(createdTime?.textContent).toMatch(/04\.08\.2026 \d{2}:00:00/);
    expect(updatedTime?.textContent).toMatch(/04\.08\.2026 \d{2}:01:02/);
    expect(within(table).getByRole('button', {
      name: 'Редактировать Юридические справки',
    })).toBeTruthy();
    expect(within(table).getByRole('button', {
      name: 'Удалить черновик Юридические справки',
    })).toBeTruthy();
    expect(screen.getByRole('group', {
      name: 'Сортировка таблицы: Справочник, по возрастанию',
    })).toBeTruthy();
    expect(within(table).getAllByRole('row')[1]?.textContent)
      .toContain('BRAND_DICTIONARY');
    expect(screen.getByRole('tab', { name: 'Справочники' }).getAttribute('aria-selected'))
      .toBe('true');
    const sources = screen.getByRole('tab', { name: 'Источники истины' });
    const dictionaries = screen.getByRole('tab', { name: 'Справочники' });
    expect(dictionaries.compareDocumentPosition(sources)
      & Node.DOCUMENT_POSITION_FOLLOWING).not.toBe(0);
    expect(screen.getAllByText('EDITORIAL_LEXICON')).toHaveLength(2);
    expect(screen.getAllByText('WORD_REPLACEMENTS')).toHaveLength(2);
    expect(mocks.dictionaryResources).toHaveBeenLastCalledWith(projectId, [], true);
  });

  it('creates a draft for the selected dictionary type', async () => {
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/dictionaries?projectId=${projectId}&dictionary=EDITORIAL_LEXICON`,
    );
    renderPushQualityTest(<PushDictionariesPage />);

    fireEvent.change(await screen.findByRole('textbox', { name: 'Название' }), {
      target: { value: '  Редакторский словарь команды  ' },
    });
    fireEvent.change(screen.getByRole('textbox', { name: 'Описание' }), {
      target: { value: '  Формулировки команды проекта.  ' },
    });
    fireEvent.click(await screen.findByRole('button', { name: 'Создать черновик' }));

    await waitFor(() => expect(mocks.createDraft).toHaveBeenCalledWith(
      projectId,
      'EDITORIAL_LEXICON',
      null,
      'Редакторский словарь команды',
      'Формулировки команды проекта.',
      [],
      'dictionary-test-key',
    ));
    expect(screen.getByRole('dialog')).toBeTruthy();
  });

  it('offers draft CRUD from row actions and the context menu', async () => {
    mocks.confirmAction.mockResolvedValue(true);
    renderPushQualityTest(<PushDictionariesPage />);

    const table = await screen.findByRole('table', { name: 'Справочники проекта' });
    const legalRow = table.querySelector<HTMLElement>(
      '[role="row"][data-row-id="LEGAL_REFERENCE"]',
    );
    expect(legalRow).toBeTruthy();
    fireEvent.contextMenu(legalRow!);
    expect(await screen.findByRole('menuitem', { name: 'Открыть' })).toBeTruthy();
    expect(screen.getByRole('menuitem', { name: 'Редактировать' })).toBeTruthy();
    expect(screen.getByRole('menuitem', { name: 'Удалить черновик' })).toBeTruthy();
    fireEvent.keyDown(document, { key: 'Escape' });

    fireEvent.click(within(table).getByRole('button', {
      name: 'Удалить черновик Юридические справки',
    }));

    await waitFor(() => expect(mocks.confirmAction).toHaveBeenCalledWith({
      title: 'Удалить черновик справочника?',
      message: 'Черновик «Юридические справки» будет удалён. Опубликованные версии останутся без изменений.',
      confirmLabel: 'Удалить черновик',
      cancelLabel: 'Отмена',
      tone: 'danger',
    }));
    await waitFor(() => expect(mocks.deleteDraft).toHaveBeenCalledWith(
      projectId,
      '20000000-0000-0000-0000-000000000010',
      '"push-project-dictionary-draft-1"',
    ));
  });

  it('shows the reverse evaluator links and immutable deletion policy', async () => {
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/dictionaries?projectId=${projectId}&dictionary=EDITORIAL_LEXICON`,
    );
    renderPushQualityTest(<PushDictionariesPage />);

    const drawer = await screen.findByRole('dialog', { name: 'EDITORIAL_LEXICON' });
    expect(drawer.getAttribute('data-variant')).toBe('peek');
    const usageTable = within(drawer).getByRole('table', { name: 'Связанные проверки' });
    expect(within(usageTable).getByRole('columnheader', { name: 'Проверка' })).toBeTruthy();
    const usageLink = within(usageTable).getByRole('link', { name: /Безопасность юмора/ });

    expect(usageLink.className).toContain('titleLink');
    expect(usageLink.getAttribute('href')).toContain('peek=TOV_HUMOR_SAFETY');
    expect(usageLink.getAttribute('href')).toContain(
      'evaluatorVersionId=40000000-0000-0000-0000-000000000001',
    );
    expect(usageLink.getAttribute('target')).toBe('_blank');
    expect(usageLink.getAttribute('rel')).toBe('noopener noreferrer');
    expect(within(usageTable).getByText('TOV_HUMOR_SAFETY')).toBeTruthy();
    expect(within(drawer).getByText('Связь защищена')).toBeTruthy();
    expect(within(drawer).getByText(/Опубликованные версии справочника неизменяемы/))
      .toBeTruthy();
  });

  it('selects the two-column editor for EDITORIAL_LEXICON', async () => {
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/dictionaries?projectId=${projectId}&dictionary=EDITORIAL_LEXICON`,
    );
    renderPushQualityTest(<PushDictionariesPage />);

    const dialog = await screen.findByRole('dialog', { name: 'EDITORIAL_LEXICON' });
    expect(within(dialog).getByText('Термин и замена')).toBeTruthy();
  });

  it.each([
    ['LEGAL_REFERENCE', 'Юридические справки'],
    ['PRODUCT_CATALOG', 'Каталог продуктов'],
  ])('selects the two-column editor for %s', async (type, label) => {
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/dictionaries?projectId=${projectId}&dictionary=${type}`,
    );
    renderPushQualityTest(<PushDictionariesPage />);

    expect(await screen.findByRole('dialog', { name: label })).toBeTruthy();
    expect(screen.getByRole('textbox', { name: 'Замена строки 1' })).toBeTruthy();
  });

  it('validates required replacement before sending the draft', async () => {
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/dictionaries?projectId=${projectId}&dictionary=LEGAL_REFERENCE`,
    );
    renderPushQualityTest(<PushDictionariesPage />);

    const replacement = await screen.findByRole('textbox', { name: 'Замена строки 1' });
    fireEvent.change(replacement, { target: { value: '' } });

    expect(await screen.findByText('Укажите замену.')).toBeTruthy();
    expect(screen.getByRole('button', { name: 'Сохранить' }).hasAttribute('disabled')).toBe(true);
    expect(mocks.updateDraft).not.toHaveBeenCalled();
  });

  it('trims editable values before saving', async () => {
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/dictionaries?projectId=${projectId}&dictionary=LEGAL_REFERENCE`,
    );
    renderPushQualityTest(<PushDictionariesPage />);

    fireEvent.change(await screen.findByRole('textbox', { name: 'Название' }), {
      target: { value: '  Юридический справочник команды  ' },
    });
    fireEvent.change(screen.getByRole('textbox', { name: 'Описание' }), {
      target: { value: '  Формулировки из редактора проекта.  ' },
    });
    fireEvent.change(await screen.findByRole('textbox', { name: 'Значение строки 1' }), {
      target: { value: '  revised law  ' },
    });
    fireEvent.change(screen.getByRole('textbox', { name: 'Замена строки 1' }), {
      target: { value: '  approved wording  ' },
    });
    fireEvent.change(screen.getByRole('textbox', { name: 'Комментарий строки 1' }), {
      target: { value: '  internal note  ' },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Сохранить' }));

    await waitFor(() => expect(mocks.updateDraft).toHaveBeenCalledWith(
      projectId,
      '20000000-0000-0000-0000-000000000010',
      '"push-project-dictionary-draft-1"',
      'Юридический справочник команды',
      'Формулировки из редактора проекта.',
      [{
        entryId: '30000000-0000-0000-0000-000000000010',
        term: 'revised law',
        value: 'approved wording',
        note: 'internal note',
      }],
    ));
  });

  it('keeps the drawer open when leaving with unsaved changes is cancelled', async () => {
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/dictionaries?projectId=${projectId}&dictionary=LEGAL_REFERENCE`,
    );
    renderPushQualityTest(<PushDictionariesPage />);

    const drawer = await screen.findByRole('dialog', { name: 'Юридические справки' });
    fireEvent.change(within(drawer).getByRole('textbox', { name: 'Значение строки 1' }), {
      target: { value: 'changed law' },
    });
    fireEvent.click(within(drawer).getByRole('button', { name: 'Закрыть панель' }));

    await waitFor(() => expect(mocks.confirmAction).toHaveBeenCalledWith({
      title: 'Перейти без сохранения?',
      message: 'В справочнике есть несохранённые изменения. Если продолжить, они будут потеряны.',
      confirmLabel: 'Продолжить без сохранения',
      cancelLabel: 'Остаться в редакторе',
      tone: 'warning',
    }));
    expect(screen.getByRole('dialog', { name: 'Юридические справки' })).toBeTruthy();
    expect(new URLSearchParams(window.location.search).get('dictionary')).toBe('LEGAL_REFERENCE');
  });

  it('loads version history only for the opened dictionary', async () => {
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/dictionaries?projectId=${projectId}&dictionary=PRODUCT_CATALOG`,
    );
    renderPushQualityTest(<PushDictionariesPage />);

    expect(await screen.findByRole('dialog', { name: 'Каталог продуктов' })).toBeTruthy();
    expect(mocks.dictionaryResources).toHaveBeenLastCalledWith(
      projectId,
      ['PRODUCT_CATALOG'],
      true,
    );
  });
});
