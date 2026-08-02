import { cleanup, fireEvent, render, screen } from '@testing-library/react';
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
  const item = screen.getByText(title).closest('[role="button"]');
  expect(item).not.toBeNull();
  return item as HTMLElement;
};

const getNavigationTitles = () => (
  screen.getAllByRole('button').map((item) => item.textContent ?? '')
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
    expect(firstItem.getAttribute('data-selected')).toBeNull();
    expect(secondItem.getAttribute('data-selected')).toBe('true');
    expect(thirdItem.getAttribute('data-selected')).toBe('true');
    expect(fourthItem.getAttribute('data-selected')).toBe('true');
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
    (key) => {
      const { onNavigate } = renderNavigationList();
      const firstItem = getNavigationItem('Item 1');

      firstItem.focus();
      fireEvent.keyDown(firstItem, { key });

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

    expect(getNavigationTitles()).toEqual(['Item 1One', 'Item 2Two', 'Item 3Three', 'Item 4Four']);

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

    expect(getNavigationTitles()).toEqual(['Item 3Three', 'Item 1One', 'Item 4Four', 'Item 2Two']);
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
