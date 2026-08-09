import { cleanup, fireEvent, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { PushDictionariesPage } from './PushDictionariesPage';
import { renderPushQualityTest } from './pushQualityTestHarness';

const mocks = vi.hoisted(() => ({
  createDraft: vi.fn(),
  updateDraft: vi.fn(),
  publishDraft: vi.fn(),
}));

const projectId = '10000000-0000-0000-0000-000000000001';

vi.mock('./pushProfileApi', async (importOriginal) => {
  const original = await importOriginal<typeof import('./pushProfileApi')>();
  return {
    ...original,
    createPushProjectDictionaryDraft: mocks.createDraft,
    updatePushProjectDictionaryDraft: mocks.updateDraft,
    publishPushProjectDictionaryDraft: mocks.publishDraft,
    createPushProfileIdempotencyKey: () => 'dictionary-test-key',
  };
});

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
              editor: 'CHIPS',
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
  usePushProjectDictionaryResources: () => ({
    state: {
      data: [
        {
          type: 'LEGAL_REFERENCE',
          editor: 'TWO_COLUMN_TABLE',
          draft: {
            id: '20000000-0000-0000-0000-000000000010',
            revision: 1,
            entries: [{
              entryId: '30000000-0000-0000-0000-000000000010',
              term: 'law',
              value: 'allowed wording',
              note: null,
            }],
          },
          latestPublished: null,
        },
        {
          type: 'PRODUCT_CATALOG',
          editor: 'TWO_COLUMN_TABLE',
          draft: {
            id: '20000000-0000-0000-0000-000000000011',
            revision: 1,
            entries: [{
              entryId: '30000000-0000-0000-0000-000000000011',
              term: 'sku',
              value: 'Product name',
              note: null,
            }],
          },
          latestPublished: null,
        },
        {
          type: 'EDITORIAL_LEXICON',
          editor: 'CHIPS',
          draft: null,
          latestPublished: null,
        },
        {
          type: 'WORD_REPLACEMENTS',
          editor: 'TWO_COLUMN_TABLE',
          draft: null,
          latestPublished: null,
        },
      ],
      isLoading: false,
      isError: false,
      error: null,
    },
    versions: [
      { data: [], refetch: vi.fn() },
      { data: [], refetch: vi.fn() },
    ],
  }),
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
});

afterEach(() => {
  cleanup();
  window.history.replaceState({}, '', '/');
});

describe('PushDictionariesPage', () => {
  it('shows the independent dictionaries section after sources of truth', async () => {
    renderPushQualityTest(<PushDictionariesPage />);

    expect(await screen.findByRole('table', { name: 'Справочники проекта' })).toBeTruthy();
    expect(screen.getByRole('tab', { name: 'Справочники' }).getAttribute('aria-selected'))
      .toBe('true');
    const sources = screen.getByRole('tab', { name: 'Источники истины' });
    const dictionaries = screen.getByRole('tab', { name: 'Справочники' });
    expect(sources.compareDocumentPosition(dictionaries)
      & Node.DOCUMENT_POSITION_FOLLOWING).not.toBe(0);
    expect(screen.getByText('Редакционный словарь')).toBeTruthy();
    expect(screen.getByText('Замены')).toBeTruthy();
  });

  it('creates a draft for the selected dictionary type', async () => {
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/dictionaries?projectId=${projectId}&dictionary=EDITORIAL_LEXICON`,
    );
    renderPushQualityTest(<PushDictionariesPage />);

    fireEvent.click(await screen.findByRole('button', { name: 'Создать черновик' }));

    await waitFor(() => expect(mocks.createDraft).toHaveBeenCalledWith(
      projectId,
      'EDITORIAL_LEXICON',
      null,
      [],
      'dictionary-test-key',
    ));
    expect(screen.getByRole('dialog')).toBeTruthy();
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
});
