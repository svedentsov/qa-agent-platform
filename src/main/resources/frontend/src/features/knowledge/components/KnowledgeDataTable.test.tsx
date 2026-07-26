import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { fireEvent, render, screen } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import type { UnifiedItem } from '../types';
import { KNOWLEDGE_COLUMNS, KnowledgeDataTable } from './KnowledgeDataTable';

vi.mock('../api/spaceApi', () => ({
  getSpaces: vi.fn().mockResolvedValue([]),
}));

const item: UnifiedItem = {
  id: 'page-1',
  type: 'page',
  title: 'Страница 1',
  size: 128,
  status: 'SUCCESS',
  createdAt: '2026-07-25T10:00:00Z',
  updatedAt: '2026-07-25T11:00:00Z',
  originalItem: {} as UnifiedItem['originalItem'],
};

const secondItem: UnifiedItem = {
  ...item,
  id: 'page-2',
  title: 'Страница 2',
};

const renderTable = (
  items: UnifiedItem[] = [item],
  selectedIds: Set<string> = new Set(),
) => {
  const queryClient = new QueryClient({
    defaultOptions: {
      queries: { retry: false },
      mutations: { retry: false },
    },
  });
  const handlers = {
    onDownloadItems: vi.fn(),
    onReindexItems: vi.fn(),
    onGenerateTestsItems: vi.fn(),
    onBulkDelete: vi.fn(),
  };

  render(
    <QueryClientProvider client={queryClient}>
      <KnowledgeDataTable
        items={items}
        selectedIds={selectedIds}
        sortBy="title"
        sortDirection="asc"
        isLoading={false}
        searchTerm=""
        onSort={vi.fn()}
        onSelectAll={vi.fn()}
        onSelectIds={vi.fn()}
        onSelectRow={vi.fn()}
        onView={vi.fn()}
        onDelete={vi.fn()}
        onEdit={vi.fn()}
        onMoveToSpace={vi.fn()}
        onGenerateTestsItems={handlers.onGenerateTestsItems}
        onDownloadItems={handlers.onDownloadItems}
        onReindexItems={handlers.onReindexItems}
        onBulkDelete={handlers.onBulkDelete}
        allColumns={KNOWLEDGE_COLUMNS}
        areColumnSettingsLoaded
      />
    </QueryClientProvider>,
  );

  return handlers;
};

describe('KnowledgeDataTable actions', () => {
  it('keeps row operations in the context menu without an actions column', () => {
    const handlers = renderTable();

    expect(KNOWLEDGE_COLUMNS.some(column => column.key === 'actions')).toBe(false);
    expect(screen.queryByRole('button', { name: 'Действия' })).toBeNull();

    fireEvent.contextMenu(screen.getByText('Страница 1'), { clientX: 120, clientY: 120 });

    fireEvent.click(screen.getByRole('menuitem', { name: 'Скачать' }));
    expect(handlers.onDownloadItems).toHaveBeenCalledWith([item]);
  });

  it('exposes reindexing and import through the row context menu', () => {
    const handlers = renderTable();

    fireEvent.contextMenu(screen.getByText('Страница 1'), { clientX: 120, clientY: 120 });
    fireEvent.click(screen.getByRole('menuitem', { name: 'Переиндексировать' }));
    expect(handlers.onReindexItems).toHaveBeenCalledWith([item]);

    fireEvent.contextMenu(screen.getByText('Страница 1'), { clientX: 120, clientY: 120 });
    fireEvent.click(screen.getByRole('menuitem', { name: 'Импортировать в проект' }));
    expect(handlers.onGenerateTestsItems).toHaveBeenCalledWith([item]);
  });

  it('applies context actions to the current multi-selection', () => {
    const items = [item, secondItem];
    const handlers = renderTable(items, new Set(items.map(currentItem => currentItem.id)));

    fireEvent.contextMenu(screen.getByText('Страница 1'), { clientX: 120, clientY: 120 });
    fireEvent.click(screen.getByRole('menuitem', { name: 'Скачать (2)' }));

    expect(handlers.onDownloadItems).toHaveBeenCalledWith(items);
  });
});
