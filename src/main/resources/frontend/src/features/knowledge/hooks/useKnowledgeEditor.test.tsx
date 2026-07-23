import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { act, renderHook, waitFor } from '@testing-library/react';
import type { ReactNode } from 'react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { useKnowledgeEditor } from './useKnowledgeEditor';

const apiMocks = vi.hoisted(() => ({
  getKnowledgePageById: vi.fn(),
  getFileContent: vi.fn(),
  saveKnowledgePage: vi.fn(),
  updateKnowledgePage: vi.fn(),
  updateFileContent: vi.fn(),
}));

vi.mock('../../../api', () => ({
  api: apiMocks,
}));

vi.mock('../store/useKnowledgeStore', () => ({
  useKnowledgeStore: (selector: (state: { selectedSpaceId: string | null }) => unknown) => selector({
    selectedSpaceId: null,
  }),
}));

const createWrapper = () => {
  const queryClient = new QueryClient({
    defaultOptions: {
      queries: { retry: false },
      mutations: { retry: false },
    },
  });

  return ({ children }: { children: ReactNode }) => (
    <QueryClientProvider client={queryClient}>
      {children}
    </QueryClientProvider>
  );
};

describe('useKnowledgeEditor', () => {
  afterEach(() => {
    vi.clearAllMocks();
  });

  it('clears previous page content when switching to a new page', async () => {
    apiMocks.getKnowledgePageById.mockResolvedValue({
      id: 'page-1',
      title: 'Existing page',
      content: 'Existing content',
    });

    const { result, rerender } = renderHook(
      ({ pageId }: { pageId?: string }) => useKnowledgeEditor({ pageId }),
      {
        initialProps: { pageId: 'page-1' },
        wrapper: createWrapper(),
      }
    );

    await waitFor(() => {
      expect(result.current.title).toBe('Existing page');
      expect(result.current.content).toBe('Existing content');
    });

    act(() => {
      result.current.setContent('Changed content');
    });
    expect(result.current.isDirty).toBe(true);

    rerender({ pageId: undefined });

    await waitFor(() => {
      expect(result.current.title).toBe('');
      expect(result.current.content).toBe('');
      expect(result.current.page).toBeNull();
      expect(result.current.isDirty).toBe(false);
    });
  });

  it('creates a new page without a space when no space is selected', async () => {
    apiMocks.saveKnowledgePage.mockResolvedValue({
      id: 'new-page',
      title: 'Unbound page',
      content: 'Unbound content',
      spaceId: null,
    });

    const { result } = renderHook(
      () => useKnowledgeEditor(),
      { wrapper: createWrapper() }
    );

    act(() => {
      result.current.setTitle('Unbound page');
      result.current.setContent('Unbound content');
    });

    let createdId: string | null = null;
    await act(async () => {
      createdId = await result.current.create();
    });

    expect(createdId).toBe('new-page');
    expect(apiMocks.saveKnowledgePage).toHaveBeenCalledWith({
      title: 'Unbound page',
      content: 'Unbound content',
      spaceId: null,
    });
  });

  it('reports a fail-closed load state when an existing page is unavailable', async () => {
    apiMocks.getKnowledgePageById.mockRejectedValue(new Error('not found'));

    const { result } = renderHook(
      () => useKnowledgeEditor({ pageId: 'private-page' }),
      { wrapper: createWrapper() }
    );

    await waitFor(() => {
      expect(result.current.hasLoadFailure).toBe(true);
      expect(result.current.page).toBeNull();
    });
  });
});
