import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { cleanup, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import type { ComponentProps, ReactNode } from 'react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { KnowledgeTreeSidebar } from './KnowledgeTreeSidebar';
import type { UnifiedItem } from '../types';

vi.mock('react-hot-toast', () => ({
  default: {
    success: vi.fn(),
    error: vi.fn(),
  },
}));

vi.mock('../../../components', () => ({
  Button: ({ children, ...props }: { children: ReactNode }) => <button {...props}>{children}</button>,
  ModalOverlay: ({ isOpen, children }: { isOpen: boolean; children: ReactNode }) => (
    isOpen ? <div>{children}</div> : null
  ),
}));

vi.mock('../hooks/useKnowledgeRouteTransition', () => ({
  useKnowledgeRouteTransition: () => ({
    navigateWithTransition: vi.fn(),
  }),
}));

vi.mock('../store/useKnowledgeStore', () => ({
  useKnowledgeStore: (selector: (state: { itemSearchTerm: string; setItemSearchTerm: (value: string) => void }) => unknown) => selector({
    itemSearchTerm: '',
    setItemSearchTerm: vi.fn(),
  }),
}));

class ResizeObserverMock {
  observe() {}
  unobserve() {}
  disconnect() {}
}

const getNavigationItem = (title: string) => {
  const escapedTitle = title.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
  return screen.getByRole('button', {
    name: new RegExp(`^${escapedTitle}(?:\\.|$)`),
  });
};

const makePage = (overrides: Partial<UnifiedItem>): UnifiedItem => ({
  id: 'page',
  type: 'page',
  title: 'Page',
  size: 0,
  status: 'SUCCESS',
  treeNodeId: 'node-page',
  parentTreeNodeId: null,
  treeDepth: 0,
  originalItem: {} as UnifiedItem['originalItem'],
  ...overrides,
});

const makeFile = (overrides: Partial<UnifiedItem>): UnifiedItem => ({
  id: 'file',
  type: 'file',
  title: 'File',
  size: 0,
  status: 'SUCCESS',
  treeNodeId: 'node-file',
  parentTreeNodeId: null,
  treeDepth: 0,
  originalItem: {} as UnifiedItem['originalItem'],
  ...overrides,
});

const renderSidebar = (
  items: UnifiedItem[],
  props: Partial<ComponentProps<typeof KnowledgeTreeSidebar>> = {},
) => {
  const queryClient = new QueryClient({
    defaultOptions: {
      queries: { retry: false },
      mutations: { retry: false },
    },
  });

  return render(
    <QueryClientProvider client={queryClient}>
      <KnowledgeTreeSidebar items={items} activeItemId={null} {...props} />
    </QueryClientProvider>
  );
};

describe('KnowledgeTreeSidebar', () => {
  const originalResizeObserver = globalThis.ResizeObserver;

  beforeEach(() => {
    globalThis.ResizeObserver = ResizeObserverMock as unknown as typeof ResizeObserver;
  });

  afterEach(() => {
    cleanup();
    sessionStorage.clear();
    vi.clearAllMocks();
    globalThis.ResizeObserver = originalResizeObserver;
  });

  it('uses the shared native vertical scroll area', () => {
    const { container } = renderSidebar([]);
    const scrollRoot = container.querySelector('[data-storybook-scroll-area="true"]');
    const scrollViewport = container.querySelector('[data-sidebar-scroll-behavior="native"]');

    expect(scrollRoot).not.toBeNull();
    expect(scrollViewport?.parentElement).toBe(scrollRoot);
    expect(scrollRoot?.getAttribute('data-scrollbar-orientation')).toBe('vertical');
  });

  it('does not render folder indicators for nested pages', () => {
    renderSidebar([
      makePage({ id: 'parent', title: 'Parent page', treeNodeId: 'node-parent', updatedAt: '2026-06-04T01:00:00Z' }),
      makePage({ id: 'child', title: 'Child page', treeNodeId: 'node-child', parentTreeNodeId: 'node-parent', treeDepth: 1 }),
      makePage({ id: 'file-parent', title: 'Page with file', treeNodeId: 'node-file-parent', createdAt: '2026-06-04T00:00:00Z' }),
      makeFile({ id: 'child-file', title: 'Child file', treeNodeId: 'node-child-file', parentTreeNodeId: 'node-file-parent', treeDepth: 1 }),
      makePage({ id: 'leaf', title: 'Leaf page', treeNodeId: 'node-leaf', updatedAt: '2026-06-04T02:00:00Z' }),
    ]);

    const parentLink = getNavigationItem('Parent page');
    const pageWithFileLink = getNavigationItem('Page with file');
    const leafLink = getNavigationItem('Leaf page');

    expect(parentLink.querySelector('svg.lucide-folder-open')).toBeNull();
    expect(parentLink.querySelector('svg.lucide-folder')).toBeNull();
    expect(pageWithFileLink.querySelector('svg.lucide-folder-open')).toBeNull();
    expect(leafLink.querySelector('svg.lucide-folder')).toBeNull();

    expect(screen.queryByTestId('trailing-tree:node-parent')).toBeNull();
    expect(screen.queryByTestId('trailing-tree:node-file-parent')).toBeNull();
    expect(screen.queryByTestId('trailing-tree:node-leaf')).toBeNull();
    expect(screen.queryByTestId('action-slot-tree:node-parent')).toBeNull();
    expect(screen.queryByTestId('action-slot-tree:node-file-parent')).toBeNull();
    expect(screen.queryByTestId('action-slot-tree:node-leaf')).toBeNull();
    expect(screen.queryByTestId('action-slot-tree:node-child-file')).toBeNull();
  });

  it('hides nested pages when a page folder is closed', async () => {
    const user = userEvent.setup();

    renderSidebar([
      makePage({ id: 'parent', title: 'Parent page', treeNodeId: 'node-parent' }),
      makePage({ id: 'child', title: 'Child page', treeNodeId: 'node-child', parentTreeNodeId: 'node-parent', treeDepth: 1 }),
    ], { activeItemId: 'parent' });

    expect(screen.getByText('Child page')).toBeTruthy();

    await user.click(getNavigationItem('Parent page'));

    expect(screen.queryByText('Child page')).toBeNull();

    const closedParentLink = getNavigationItem('Parent page');
    expect(closedParentLink.querySelector('svg.lucide-folder')).toBeNull();
    expect(screen.queryByTestId('trailing-tree:node-parent')).toBeNull();
    expect(screen.queryByTestId('action-slot-tree:node-parent')).toBeNull();
    expect(screen.getByRole('button', { name: 'Показать вложения' })).toBeTruthy();

    await user.click(closedParentLink);

    expect(screen.getByText('Child page')).toBeTruthy();
  });

  it('opens an inactive parent page and toggles nested pages only on an active page click', async () => {
    const user = userEvent.setup();
    const onOpenItem = vi.fn();
    const parent = makePage({ id: 'parent', title: 'Parent page', treeNodeId: 'node-parent' });
    const child = makePage({ id: 'child', title: 'Child page', treeNodeId: 'node-child', parentTreeNodeId: 'node-parent', treeDepth: 1 });

    const view = renderSidebar([parent, child], { onOpenItem });

    await user.click(getNavigationItem('Parent page'));

    expect(onOpenItem).toHaveBeenCalledTimes(1);
    expect(onOpenItem).toHaveBeenCalledWith(parent);
    expect(screen.getByText('Child page')).toBeTruthy();

    view.rerender(
      <QueryClientProvider client={new QueryClient({
        defaultOptions: {
          queries: { retry: false },
          mutations: { retry: false },
        },
      })}>
        <KnowledgeTreeSidebar items={[parent, child]} activeItemId="parent" onOpenItem={onOpenItem} />
      </QueryClientProvider>
    );

    await user.click(getNavigationItem('Parent page'));

    expect(onOpenItem).toHaveBeenCalledTimes(2);
    expect(screen.queryByText('Child page')).toBeNull();
  });

  it('restores collapsed tree state after remount', async () => {
    const user = userEvent.setup();
    const items = [
      makePage({ id: 'parent', title: 'Parent page', treeNodeId: 'node-parent' }),
      makePage({ id: 'child', title: 'Child page', treeNodeId: 'node-child', parentTreeNodeId: 'node-parent', treeDepth: 1 }),
    ];

    let view = renderSidebar(items, { activeItemId: 'parent' });

    await user.click(getNavigationItem('Parent page'));

    expect(screen.queryByText('Child page')).toBeNull();

    await waitFor(() => {
      expect(JSON.parse(sessionStorage.getItem('knowledge-tree-collapsed:all') ?? '[]')).toContain('node-parent');
    });

    view.unmount();
    view = renderSidebar(items, { activeItemId: 'parent' });

    expect(screen.queryByText('Child page')).toBeNull();

    await user.click(getNavigationItem('Parent page'));

    expect(screen.getByText('Child page')).toBeTruthy();

    await waitFor(() => {
      expect(sessionStorage.getItem('knowledge-tree-collapsed:all')).toBeNull();
    });

    view.unmount();
    renderSidebar(items, { activeItemId: 'parent' });

    expect(screen.getByText('Child page')).toBeTruthy();
  });
});
