import { cleanup, createEvent, fireEvent, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import type { ComponentProps } from 'react';
import { afterAll, afterEach, beforeAll, describe, expect, it, vi } from 'vitest';
import { ProjectSidebar } from './organisms';
import type { ProjectSidebarItem } from './types';

class ResizeObserverMock {
  observe() {}
  unobserve() {}
  disconnect() {}
}

const items: ProjectSidebarItem[] = [
  { id: 'a', title: 'Alpha', href: '/projects/a' },
  { id: 'b', title: 'Beta', href: '/projects/b' },
  { id: 'c', title: 'Gamma', href: '/projects/c' },
];

const renderSidebar = (props: Partial<ComponentProps<typeof ProjectSidebar>> = {}) => render(
  <ProjectSidebar
    title="Projects"
    items={items}
    activeId="a"
    searchValue=""
    onSearchChange={() => {}}
    onSelect={() => {}}
    {...props}
  />
);

const createDataTransfer = () => ({
  dropEffect: '',
  effectAllowed: '',
  setData: vi.fn(),
  getData: vi.fn(),
});

describe('ProjectSidebar', () => {
  const originalResizeObserver = globalThis.ResizeObserver;

  beforeAll(() => {
    globalThis.ResizeObserver = ResizeObserverMock as unknown as typeof ResizeObserver;
  });

  afterEach(cleanup);

  afterAll(() => {
    globalThis.ResizeObserver = originalResizeObserver;
  });

  it('uses the shared native vertical scroll area', () => {
    const { container } = renderSidebar();
    const scrollRoot = container.querySelector('[data-storybook-scroll-area="true"]');
    const scrollViewport = container.querySelector('[data-sidebar-scroll-behavior="native"]');

    expect(scrollRoot).not.toBeNull();
    expect(scrollViewport?.parentElement).toBe(scrollRoot);
    expect(scrollRoot?.getAttribute('data-scrollbar-orientation')).toBe('vertical');
  });

  it('renders project rows as accessible links and uses client-side selection for ordinary clicks', async () => {
    const user = userEvent.setup();
    const onSelect = vi.fn();

    renderSidebar({ onSelect });

    const alphaLink = screen.getByRole('link', { name: /Alpha/i });

    expect(alphaLink.getAttribute('href')).toBe('/projects/a');
    expect(alphaLink.getAttribute('aria-current')).toBe('page');

    await user.click(alphaLink);

    expect(onSelect).toHaveBeenCalledWith('a');
  });

  it('does not render a default item icon when icons are disabled', () => {
    renderSidebar({
      items: [
        {
          id: 'plain',
          title: 'Plain item',
          href: '/projects/plain',
          showIcon: false,
        },
      ],
      activeId: null,
    });

    const itemLink = screen.getByRole('link', { name: /Plain item/i });

    expect(itemLink.querySelector('[class*="itemIcon"]')).toBeNull();
  });

  it('handles interactive item icon clicks without selecting the row', async () => {
    const user = userEvent.setup();
    const onSelect = vi.fn();
    const onIconClick = vi.fn();

    renderSidebar({
      items: [
        {
          id: 'tree-parent',
          title: 'Tree parent',
          href: '/projects/tree-parent',
          icon: <span data-testid="tree-parent-icon" />,
          iconAriaLabel: 'Toggle Tree parent',
          iconAriaExpanded: true,
          onIconClick,
        },
      ],
      activeId: null,
      onSelect,
    });

    await user.click(screen.getByRole('button', { name: 'Toggle Tree parent' }));

    expect(onIconClick).toHaveBeenCalledTimes(1);
    expect(onSelect).not.toHaveBeenCalled();
  });

  it('shows an action icon until row hover swaps it for the actions menu button', async () => {
    const user = userEvent.setup();
    const onSelect = vi.fn();
    const onOpen = vi.fn();
    const treeItems: ProjectSidebarItem[] = [
      {
        id: 'tree-parent',
        title: 'Tree parent',
        href: '/projects/tree-parent',
        showIcon: false,
        actionIcon: <span data-testid="tree-parent-action-icon" />,
        actions: [
          {
            key: 'open',
            label: 'Open',
            onClick: onOpen,
          },
        ],
      },
    ];

    const view = renderSidebar({
      items: treeItems,
      activeId: null,
      onSelect,
    });

    const idleIcon = screen.getByTestId('tree-parent-action-icon');
    const actionButton = document.querySelector('[data-project-sidebar-action-button]') as HTMLButtonElement;

    expect(idleIcon).toBeTruthy();
    expect(idleIcon.closest('[data-project-sidebar-action-idle]')).toBeTruthy();
    expect(actionButton.querySelector('[data-project-sidebar-action-menu]')).toBeTruthy();
    expect(actionButton.getAttribute('data-show-menu-icon')).toBeNull();

    await user.hover(screen.getByRole('link', { name: /Tree parent/i }));

    expect(actionButton.getAttribute('data-show-menu-icon')).toBe('true');

    view.rerender(
      <ProjectSidebar
        title="Projects"
        items={treeItems}
        activeId="tree-parent"
        searchValue=""
        onSearchChange={() => {}}
        onSelect={onSelect}
      />
    );

    expect(actionButton.getAttribute('data-show-menu-icon')).toBe('true');

    await user.click(actionButton);

    expect(screen.getByRole('menuitem', { name: 'Open' })).toBeTruthy();
    expect(onSelect).not.toHaveBeenCalled();
  });

  it('keeps the actions menu icon when a clicked row becomes active under the pointer', () => {
    const onSelect = vi.fn();
    const treeItems: ProjectSidebarItem[] = [
      {
        id: 'tree-parent',
        title: 'Tree parent',
        href: '/projects/tree-parent',
        showIcon: false,
        actionIcon: <span data-testid="tree-parent-action-icon" />,
        actions: [
          {
            key: 'open',
            label: 'Open',
            onClick: vi.fn(),
          },
        ],
      },
    ];

    const view = renderSidebar({
      items: treeItems,
      activeId: null,
      onSelect,
    });
    const actionButton = document.querySelector('[data-project-sidebar-action-button]') as HTMLButtonElement;
    const link = screen.getByRole('link', { name: /Tree parent/i });

    expect(actionButton.getAttribute('data-show-menu-icon')).toBeNull();

    fireEvent.mouseDown(link, { clientX: 24, clientY: 24 });
    fireEvent.click(link);

    expect(onSelect).toHaveBeenCalledWith('tree-parent');

    view.rerender(
      <ProjectSidebar
        title="Projects"
        items={treeItems}
        activeId="tree-parent"
        searchValue=""
        onSearchChange={() => {}}
        onSelect={onSelect}
      />
    );

    expect(actionButton.getAttribute('data-show-menu-icon')).toBe('true');
  });

  it('returns to the idle action icon when the active row loses hover', () => {
    const treeItems: ProjectSidebarItem[] = [
      {
        id: 'tree-parent-idle',
        title: 'Tree parent',
        href: '/projects/tree-parent',
        showIcon: false,
        actionIcon: <span data-testid="tree-parent-action-icon" />,
        actions: [
          {
            key: 'open',
            label: 'Open',
            onClick: vi.fn(),
          },
        ],
      },
    ];

    renderSidebar({
      items: treeItems,
      activeId: 'tree-parent-idle',
    });

    const listItem = screen.getByRole('listitem');
    const actionButton = document.querySelector('[data-project-sidebar-action-button]') as HTMLButtonElement;

    expect(actionButton.getAttribute('data-show-menu-icon')).toBeNull();

    fireEvent.pointerEnter(listItem, { clientX: 24, clientY: 24 });

    expect(actionButton.getAttribute('data-show-menu-icon')).toBe('true');

    fireEvent.pointerLeave(listItem, { clientX: 640, clientY: 640 });

    expect(actionButton.getAttribute('data-show-menu-icon')).toBeNull();
  });

  it('keeps the actions menu icon when pointer leave fires while the row is still under the cursor', () => {
    const treeItems: ProjectSidebarItem[] = [
      {
        id: 'tree-parent',
        title: 'Tree parent',
        href: '/projects/tree-parent',
        showIcon: false,
        actionIcon: <span data-testid="tree-parent-action-icon" />,
        actions: [
          {
            key: 'open',
            label: 'Open',
            onClick: vi.fn(),
          },
        ],
      },
    ];

    renderSidebar({
      items: treeItems,
      activeId: 'tree-parent',
    });

    const listItem = screen.getByRole('listitem');
    const actionButton = document.querySelector('[data-project-sidebar-action-button]') as HTMLButtonElement;
    const originalElementFromPoint = document.elementFromPoint;

    fireEvent.pointerEnter(listItem, { clientX: 24, clientY: 24 });

    expect(actionButton.getAttribute('data-show-menu-icon')).toBe('true');

    Object.defineProperty(document, 'elementFromPoint', {
      configurable: true,
      value: vi.fn(() => listItem),
    });

    try {
      fireEvent.pointerLeave(listItem, { clientX: 24, clientY: 24 });

      expect(actionButton.getAttribute('data-show-menu-icon')).toBe('true');
    } finally {
      Object.defineProperty(document, 'elementFromPoint', {
        configurable: true,
        value: originalElementFromPoint,
      });
    }
  });

  it('returns to the idle action icon when the pointer moves outside the active row', async () => {
    const treeItems: ProjectSidebarItem[] = [
      {
        id: 'tree-parent',
        title: 'Tree parent',
        href: '/projects/tree-parent',
        showIcon: false,
        actionIcon: <span data-testid="tree-parent-action-icon" />,
        actions: [
          {
            key: 'open',
            label: 'Open',
            onClick: vi.fn(),
          },
        ],
      },
    ];

    renderSidebar({
      items: treeItems,
      activeId: 'tree-parent',
    });

    const actionButton = document.querySelector('[data-project-sidebar-action-button]') as HTMLButtonElement;
    const originalElementFromPoint = document.elementFromPoint;

    fireEvent.pointerEnter(screen.getByRole('listitem'), { clientX: 24, clientY: 24 });

    expect(actionButton.getAttribute('data-show-menu-icon')).toBe('true');

    Object.defineProperty(document, 'elementFromPoint', {
      configurable: true,
      value: vi.fn(() => document.body),
    });

    try {
      fireEvent.pointerMove(window, { clientX: 640, clientY: 640 });

      await waitFor(() => {
        expect(actionButton.getAttribute('data-show-menu-icon')).toBeNull();
      });
    } finally {
      Object.defineProperty(document, 'elementFromPoint', {
        configurable: true,
        value: originalElementFromPoint,
      });
    }
  });

  it('retains the clicked action menu icon across a sidebar remount', () => {
    const onSelect = vi.fn();
    const treeItems: ProjectSidebarItem[] = [
      {
        id: 'tree-parent',
        title: 'Tree parent',
        href: '/projects/tree-parent',
        showIcon: false,
        actionIcon: <span data-testid="tree-parent-action-icon" />,
        actions: [
          {
            key: 'open',
            label: 'Open',
            onClick: vi.fn(),
          },
        ],
      },
    ];

    const view = renderSidebar({
      items: treeItems,
      activeId: null,
      onSelect,
    });
    const link = screen.getByRole('link', { name: /Tree parent/i });

    fireEvent.mouseDown(link, { clientX: 24, clientY: 24 });
    fireEvent.click(link);
    view.unmount();

    renderSidebar({
      items: treeItems,
      activeId: 'tree-parent',
      onSelect,
    });

    const actionButton = document.querySelector('[data-project-sidebar-action-button]') as HTMLButtonElement;

    expect(actionButton.getAttribute('data-show-menu-icon')).toBe('true');
  });

  it('syncs the hovered action row from the current pointer position after active item changes', async () => {
    const onSelect = vi.fn();
    const treeItems: ProjectSidebarItem[] = [
      {
        id: 'source',
        title: 'Source page',
        href: '/projects/source',
        showIcon: false,
        actionIcon: <span data-testid="source-action-icon" />,
        actions: [{ key: 'open-source', label: 'Open source', onClick: vi.fn() }],
      },
      {
        id: 'target',
        title: 'Target page',
        href: '/projects/target',
        showIcon: false,
        actionIcon: <span data-testid="target-action-icon" />,
        actions: [{ key: 'open-target', label: 'Open target', onClick: vi.fn() }],
      },
    ];

    const view = renderSidebar({
      items: treeItems,
      activeId: 'source',
      onSelect,
    });
    const listItems = screen.getAllByRole('listitem');
    const sourceLink = screen.getByRole('link', { name: /Source page/i });
    const targetActionButton = listItems[1].querySelector('[data-project-sidebar-action-button]') as HTMLButtonElement;
    const originalElementFromPoint = document.elementFromPoint;

    fireEvent.mouseDown(sourceLink, { clientX: 24, clientY: 24 });

    Object.defineProperty(document, 'elementFromPoint', {
      configurable: true,
      value: vi.fn(() => listItems[1]),
    });

    try {
      view.rerender(
        <ProjectSidebar
          title="Projects"
          items={treeItems}
          activeId="target"
          searchValue=""
          onSearchChange={() => {}}
          onSelect={onSelect}
        />
      );

      await waitFor(() => {
        expect(targetActionButton.getAttribute('data-show-menu-icon')).toBe('true');
      });
    } finally {
      Object.defineProperty(document, 'elementFromPoint', {
        configurable: true,
        value: originalElementFromPoint,
      });
    }
  });

  it('syncs the visible order when the items prop is reordered after refetch', () => {
    const { rerender } = renderSidebar();

    expect(screen.getAllByRole('link').map(link => link.textContent)).toEqual([
      'Alpha',
      'Beta',
      'Gamma',
    ]);

    rerender(
      <ProjectSidebar
        title="Projects"
        items={[items[1], items[2], items[0]]}
        activeId="a"
        searchValue=""
        onSearchChange={() => {}}
        onSelect={() => {}}
      />
    );

    expect(screen.getAllByRole('link').map(link => link.textContent)).toEqual([
      'Beta',
      'Gamma',
      'Alpha',
    ]);
  });

  it('rolls optimistic order back when reorder fails', async () => {
    const onReorder = vi.fn(() => Promise.reject(new Error('reorder failed')));

    renderSidebar({ onReorder });

    const listItems = screen.getAllByRole('listitem');
    const dataTransfer = createDataTransfer();

    fireEvent.dragStart(listItems[1], { dataTransfer });
    fireEvent.dragOver(listItems[0], { dataTransfer });
    fireEvent.drop(listItems[0], { dataTransfer });

    expect(onReorder).toHaveBeenCalledWith(['b', 'a', 'c'], ['a', 'b', 'c']);

    await waitFor(() => {
      expect(screen.getAllByRole('link').map(link => link.textContent)).toEqual([
        'Alpha',
        'Beta',
        'Gamma',
      ]);
    });
  });

  it('moves an item to the end when dropped on the lower half of the last row', () => {
    const onReorder = vi.fn(() => Promise.resolve());

    renderSidebar({ onReorder });

    const listItems = screen.getAllByRole('listitem');
    const dataTransfer = createDataTransfer();
    vi.spyOn(listItems[2], 'getBoundingClientRect').mockReturnValue({
      bottom: 200,
      height: 100,
      left: 0,
      right: 200,
      top: 100,
      width: 200,
      x: 0,
      y: 100,
      toJSON: () => ({}),
    });

    const dragOverEvent = createEvent.dragOver(listItems[2], { dataTransfer });
    Object.defineProperty(dragOverEvent, 'clientY', { value: 180 });
    const dropEvent = createEvent.drop(listItems[2], { dataTransfer });
    Object.defineProperty(dropEvent, 'clientY', { value: 180 });

    fireEvent.dragStart(listItems[0], { dataTransfer });
    fireEvent(listItems[2], dragOverEvent);
    fireEvent(listItems[2], dropEvent);

    expect(onReorder).toHaveBeenCalledWith(['b', 'c', 'a'], ['a', 'b', 'c']);
  });

  it('reports an inside drop for tree items that can have children', () => {
    const onMoveItem = vi.fn(() => Promise.resolve());

    renderSidebar({
      allowDropInto: true,
      onMoveItem,
      items: items.map((item) => ({ ...item, canHaveChildren: true })),
    });

    const listItems = screen.getAllByRole('listitem');
    const dataTransfer = createDataTransfer();
    vi.spyOn(listItems[1], 'getBoundingClientRect').mockReturnValue({
      bottom: 200,
      height: 90,
      left: 0,
      right: 200,
      top: 110,
      width: 200,
      x: 0,
      y: 110,
      toJSON: () => ({}),
    });

    const dragOverEvent = createEvent.dragOver(listItems[1], { dataTransfer });
    Object.defineProperty(dragOverEvent, 'clientY', { value: 150 });
    const dropEvent = createEvent.drop(listItems[1], { dataTransfer });
    Object.defineProperty(dropEvent, 'clientY', { value: 150 });

    fireEvent.dragStart(listItems[0], { dataTransfer });
    fireEvent(listItems[1], dragOverEvent);
    fireEvent(listItems[1], dropEvent);

    expect(onMoveItem).toHaveBeenCalledWith({
      itemId: 'a',
      targetId: 'b',
      placement: 'inside',
      nextItemIds: ['a', 'b', 'c'],
      previousItemIds: ['a', 'b', 'c'],
    });
  });
});
