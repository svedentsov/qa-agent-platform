import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { NavigationList } from './NavigationList';
import type { NavigationListProps } from './NavigationList';
import type { NavigationListEntry } from '../types';

class ResizeObserverMock {
  observe() {}
  unobserve() {}
  disconnect() {}
}

const items: NavigationListEntry[] = [
  { id: 'item-1', title: 'Item 1', description: 'One' },
  { id: 'item-2', title: 'Item 2', description: 'Two' },
  { id: 'item-3', title: 'Item 3', description: 'Three' },
  { id: 'item-4', title: 'Item 4', description: 'Four' },
];

const getNavigationItem = (title: string) => {
  return screen.getByRole('button', {
    name: accessibleName => accessibleName === title || accessibleName.startsWith(`${title}.`),
  });
};

const getNavigationTitles = () => (
  screen.getAllByRole('button', { name: /^Item \d\./ })
    .map(item => item.getAttribute('aria-label')?.split('.')[0] ?? '')
);

const renderNavigationList = (props: Partial<NavigationListProps> = {}) => {
  const onNavigate = props.onNavigate ?? vi.fn();
  const onDelete = props.onDelete ?? vi.fn();

  render(
    <NavigationList
      items={items}
      isLoading={false}
      activeItemId={null}
      activeProgressIds={new Set()}
      notificationIds={new Set()}
      searchTerm=""
      onNavigate={onNavigate}
      onDelete={onDelete}
      onRename={vi.fn()}
      onReorder={vi.fn()}
      {...props}
    />
  );

  return { onNavigate, onDelete };
};

describe('NavigationList selection', () => {
  const originalResizeObserver = globalThis.ResizeObserver;

  beforeEach(() => {
    globalThis.ResizeObserver = ResizeObserverMock as unknown as typeof ResizeObserver;
  });

  afterEach(() => {
    cleanup();
    globalThis.ResizeObserver = originalResizeObserver;
  });

  it('selects items with ctrl and extends the selection with shift', () => {
    const { onNavigate } = renderNavigationList();

    const firstItem = getNavigationItem('Item 1');
    const secondItem = getNavigationItem('Item 2');
    const thirdItem = getNavigationItem('Item 3');
    const fourthItem = getNavigationItem('Item 4');

    fireEvent.keyDown(window, { key: 'Control', ctrlKey: true });
    fireEvent.mouseDown(secondItem, { button: 0 });
    fireEvent.click(secondItem);
    fireEvent.keyUp(window, { key: 'Control' });
    fireEvent.keyDown(window, { key: 'Shift', shiftKey: true });
    fireEvent.mouseDown(fourthItem, { button: 0 });
    fireEvent.click(fourthItem);
    fireEvent.keyUp(window, { key: 'Shift' });

    expect(onNavigate).not.toHaveBeenCalled();
    expect(firstItem.getAttribute('aria-pressed')).toBeNull();
    expect(secondItem.getAttribute('aria-pressed')).toBe('true');
    expect(thirdItem.getAttribute('aria-pressed')).toBe('true');
    expect(fourthItem.getAttribute('aria-pressed')).toBe('true');
  });

  it('keeps a regular left click as item navigation', () => {
    const { onNavigate } = renderNavigationList();
    const firstItem = getNavigationItem('Item 1');

    fireEvent.click(firstItem);

    expect(onNavigate).toHaveBeenCalledWith('item-1');
    expect(firstItem.getAttribute('data-selected')).toBeNull();
  });

  it.each(['Enter', ' '])(
    'navigates a focused item with the %s key',
    async (key) => {
      const { onNavigate } = renderNavigationList();
      const firstItem = getNavigationItem('Item 1');
      const user = userEvent.setup();

      firstItem.focus();
      await user.keyboard(key === 'Enter' ? '{Enter}' : ' ');

      expect(onNavigate).toHaveBeenCalledWith('item-1');
    },
  );

  it('reorders focused items with the accessible Alt+Arrow shortcut', () => {
    const onReorder = vi.fn();
    renderNavigationList({ onReorder });
    const secondItem = getNavigationItem('Item 2');

    expect(secondItem.closest('li')?.getAttribute('aria-keyshortcuts'))
      .toBe('Alt+ArrowUp Alt+ArrowDown');

    fireEvent.keyDown(secondItem, { key: 'ArrowUp', altKey: true });

    expect(onReorder).toHaveBeenCalledWith(['item-2', 'item-1', 'item-3', 'item-4']);
    expect(
      Array.from(document.querySelectorAll('li[data-highlight-id]'))
        .map((item) => item.getAttribute('data-highlight-id'))
    ).toEqual(['item-2', 'item-1', 'item-3', 'item-4']);
  });

  it('follows incoming item order when manual reordering is disabled', () => {
    const { rerender } = render(
      <NavigationList
        items={items}
        isLoading={false}
        activeItemId={null}
        activeProgressIds={new Set()}
        notificationIds={new Set()}
        searchTerm=""
        onNavigate={vi.fn()}
      />
    );

    expect(getNavigationTitles()).toEqual(['Item 1', 'Item 2', 'Item 3', 'Item 4']);

    rerender(
      <NavigationList
        items={[items[2], items[0], items[3], items[1]]}
        isLoading={false}
        activeItemId={null}
        activeProgressIds={new Set()}
        notificationIds={new Set()}
        searchTerm=""
        onNavigate={vi.fn()}
      />
    );

    expect(getNavigationTitles()).toEqual(['Item 3', 'Item 1', 'Item 4', 'Item 2']);
  });

  it('keeps row actions as siblings of the navigation target', () => {
    renderNavigationList();
    const firstItem = getNavigationItem('Item 1');
    const row = firstItem.closest('[data-navigation-list-item="true"]');

    expect(row).not.toBeNull();
    expect(firstItem.querySelector('button, a, input, select, textarea')).toBeNull();
    expect(row?.querySelector('button[aria-label="Действия"]')).not.toBeNull();
    expect(firstItem.contains(row?.querySelector('button[aria-label="Действия"]') ?? null)).toBe(false);
  });

  it('deletes the selected group from a selected item delete menu', () => {
    const onDelete = vi.fn(() => true);
    renderNavigationList({ onDelete });

    const secondItem = getNavigationItem('Item 2');
    const fourthItem = getNavigationItem('Item 4');

    fireEvent.keyDown(window, { key: 'Control', ctrlKey: true });
    fireEvent.mouseDown(secondItem, { button: 0 });
    fireEvent.click(secondItem);
    fireEvent.keyUp(window, { key: 'Control' });
    fireEvent.keyDown(window, { key: 'Shift', shiftKey: true });
    fireEvent.mouseDown(fourthItem, { button: 0 });
    fireEvent.click(fourthItem);
    fireEvent.keyUp(window, { key: 'Shift' });

    fireEvent.contextMenu(secondItem, { clientX: 120, clientY: 120 });
    const menuItems = screen.getAllByRole('menuitem');
    fireEvent.click(menuItems[1]);

    expect(onDelete).toHaveBeenCalledWith(['item-2', 'item-3', 'item-4']);
  });

  it('keeps the context menu when visible item actions are hidden', () => {
    renderNavigationList({ showItemActions: false });
    const firstItem = getNavigationItem('Item 1');

    fireEvent.contextMenu(firstItem, { clientX: 120, clientY: 120 });

    expect(screen.getAllByRole('menuitem')).toHaveLength(2);
  });

  it('deduplicates context menu items by key', () => {
    const duplicateItems: NavigationListEntry[] = [
      {
        ...items[0],
        actions: [
          { key: 'rename', label: 'Duplicate rename', onClick: vi.fn() },
          { key: 'open', label: 'Open', onClick: vi.fn() },
        ],
      },
    ];

    renderNavigationList({
      items: duplicateItems,
      onDelete: undefined,
      onRename: vi.fn(),
    });
    const firstItem = getNavigationItem('Item 1');

    fireEvent.contextMenu(firstItem, { clientX: 120, clientY: 120 });

    expect(screen.getAllByRole('menuitem')).toHaveLength(2);
    expect(screen.queryByText('Duplicate rename')).toBeNull();
    expect(screen.getByText('Open')).toBeTruthy();
  });

  it('uses the item delete action when the list has no delete handler', () => {
    const onItemDelete = vi.fn();
    const customItems: NavigationListEntry[] = [
      {
        ...items[0],
        actions: [
          { key: 'delete', label: 'Custom delete', onClick: onItemDelete },
        ],
      },
    ];

    renderNavigationList({
      items: customItems,
      onDelete: undefined,
      onRename: undefined,
    });
    const firstItem = getNavigationItem('Item 1');

    fireEvent.contextMenu(firstItem, { clientX: 120, clientY: 120 });
    fireEvent.click(screen.getByRole('menuitem', { name: 'Custom delete' }));

    expect(onItemDelete).toHaveBeenCalledTimes(1);
  });
});
