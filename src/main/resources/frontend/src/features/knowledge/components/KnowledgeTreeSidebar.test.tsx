import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { cleanup, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import type { ReactNode } from 'react';
import { afterEach, describe, expect, it, vi } from 'vitest';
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

vi.mock('../../../components/project-sidebar', () => ({
  ProjectSidebar: ({
    items,
  }: {
    items: Array<{
      id: string;
      href: string;
      title: string;
      icon?: ReactNode;
      iconAriaLabel?: string;
      iconAriaExpanded?: boolean;
      onIconClick?: () => void;
    }>;
  }) => (
    <nav aria-label="mock project sidebar">
      {items.map((item) => (
        <a key={item.id} href={item.href}>
          {item.icon ? (
            <button
              type="button"
              aria-label={item.iconAriaLabel}
              aria-expanded={item.iconAriaExpanded}
              onClick={(event) => {
                event.preventDefault();
                item.onIconClick?.();
              }}
            >
              {item.icon}
            </button>
          ) : null}
          <span>{item.title}</span>
        </a>
      ))}
    </nav>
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

const renderSidebar = (items: UnifiedItem[]) => {
  const queryClient = new QueryClient({
    defaultOptions: {
      queries: { retry: false },
      mutations: { retry: false },
    },
  });

  return render(
    <QueryClientProvider client={queryClient}>
      <KnowledgeTreeSidebar items={items} activeItemId={null} />
    </QueryClientProvider>
  );
};

describe('KnowledgeTreeSidebar', () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('shows an open folder icon only for pages with nested pages', () => {
    renderSidebar([
      makePage({ id: 'parent', title: 'Parent page', treeNodeId: 'node-parent' }),
      makePage({ id: 'child', title: 'Child page', treeNodeId: 'node-child', parentTreeNodeId: 'node-parent', treeDepth: 1 }),
      makePage({ id: 'file-parent', title: 'Page with file', treeNodeId: 'node-file-parent' }),
      makeFile({ id: 'child-file', title: 'Child file', treeNodeId: 'node-child-file', parentTreeNodeId: 'node-file-parent', treeDepth: 1 }),
      makePage({ id: 'leaf', title: 'Leaf page', treeNodeId: 'node-leaf' }),
    ]);

    const parentLink = screen.getByRole('link', { name: /Parent page/i });
    const pageWithFileLink = screen.getByRole('link', { name: /Page with file/i });
    const leafLink = screen.getByRole('link', { name: /Leaf page/i });

    expect(parentLink.querySelector('svg.lucide-folder-open')).not.toBeNull();
    expect(pageWithFileLink.querySelector('svg.lucide-folder')).toBeNull();
    expect(leafLink.querySelector('svg.lucide-folder')).toBeNull();
  });

  it('hides nested pages when a page folder is closed', async () => {
    const user = userEvent.setup();

    renderSidebar([
      makePage({ id: 'parent', title: 'Parent page', treeNodeId: 'node-parent' }),
      makePage({ id: 'child', title: 'Child page', treeNodeId: 'node-child', parentTreeNodeId: 'node-parent', treeDepth: 1 }),
    ]);

    expect(screen.getByText('Child page')).toBeTruthy();

    await user.click(screen.getByRole('button', { name: /Parent page/i }));

    expect(screen.queryByText('Child page')).toBeNull();

    const closedParentLink = screen.getByRole('link', { name: /Parent page/i });
    const closedToggle = screen.getByRole('button', { name: /Parent page/i });
    expect(closedParentLink.querySelector('svg.lucide-folder')).not.toBeNull();
    expect(closedToggle.getAttribute('aria-expanded')).toBe('false');
  });
});
