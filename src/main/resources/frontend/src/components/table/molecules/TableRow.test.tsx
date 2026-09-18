import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import type { ColumnDef } from '../types';
import { TableRow } from './TableRow';

interface Item {
  id: string;
  title: string;
}

const items: Item[] = [
  { id: 'one', title: 'One' },
  { id: 'two', title: 'Two' },
];

const columns: ColumnDef<Item>[] = [
  {
    key: 'title',
    label: 'Title',
    width: '1fr',
    sortable: false,
    visible: true,
    order: 0,
  },
];

afterEach(cleanup);

describe('TableRow context actions', () => {
  it.each([{ ctrlKey: true }, { metaKey: true }, { shiftKey: true }])(
    'preserves native modified link navigation: %j', modifiers => {
      const onSelect = vi.fn();
      render(<TableRow item={items[0]} columns={[{
        ...columns[0], render: () => <a href="#destination"><span>Open</span></a>,
      }]} gridTemplateColumns="1fr" getItemId={item => item.id} onSelect={onSelect} />);
      const click = new MouseEvent('click', { bubbles: true, cancelable: true, ...modifiers });
      fireEvent(screen.getByText('Open'), click);
      expect(click.defaultPrevented).toBe(false);
      expect(onSelect).not.toHaveBeenCalled();
    },
  );

  it('selects modifier clicks on row controls without activating the control', () => {
    const onSelect = vi.fn();
    const onControlClick = vi.fn();
    const selectableColumns: ColumnDef<Item>[] = [
      {
        key: 'checkbox',
        label: '',
        width: '32px',
        sortable: false,
        visible: true,
        order: 0,
      },
      {
        ...columns[0],
        order: 1,
        render: () => (
          <button type="button" onClick={onControlClick}>
            Open
          </button>
        ),
      },
    ];

    render(
      <TableRow
        item={items[0]}
        columns={selectableColumns}
        gridTemplateColumns="32px 1fr"
        getItemId={item => item.id}
        onSelect={onSelect}
      />,
    );

    const click = new MouseEvent('click', { bubbles: true, cancelable: true, ctrlKey: true });
    fireEvent(screen.getByRole('button', { name: 'Open' }), click);

    expect(click.defaultPrevented).toBe(true);
    expect(onSelect).toHaveBeenCalledTimes(1);
    expect(onControlClick).not.toHaveBeenCalled();
  });

  it('selects the row when Ctrl-click targets the row container', () => {
    const onSelect = vi.fn();
    const selectableColumns: ColumnDef<Item>[] = [
      {
        key: 'checkbox',
        label: '',
        width: '32px',
        sortable: false,
        visible: true,
        order: 0,
      },
      { ...columns[0], order: 1 },
    ];

    render(
      <TableRow
        item={items[0]}
        columns={selectableColumns}
        gridTemplateColumns="32px 1fr"
        getItemId={item => item.id}
        onSelect={onSelect}
      />,
    );

    const row = screen.getByRole('row');
    fireEvent.click(row, { ctrlKey: true });

    expect(onSelect).toHaveBeenCalledTimes(1);
  });

  it('does not double-toggle when Ctrl-click targets the row checkbox', () => {
    const onSelect = vi.fn();
    const selectableColumns: ColumnDef<Item>[] = [
      {
        key: 'checkbox',
        label: '',
        width: '32px',
        sortable: false,
        visible: true,
        order: 0,
      },
      { ...columns[0], order: 1 },
    ];

    render(
      <TableRow
        item={items[0]}
        columns={selectableColumns}
        gridTemplateColumns="32px 1fr"
        getItemId={item => item.id}
        onSelect={onSelect}
      />,
    );

    fireEvent.click(screen.getByRole('checkbox', { name: 'Выбрать строку one' }), {
      ctrlKey: true,
    });

    expect(onSelect).toHaveBeenCalledTimes(1);
  });

  it('exposes column metadata for responsive row layouts', () => {
    const { container } = render(
      <TableRow
        item={items[0]}
        columns={columns}
        gridTemplateColumns="1fr"
        getItemId={item => item.id}
      />
    );

    const cell = container.querySelector('[role="cell"]');
    expect(cell?.getAttribute('data-column-key')).toBe('title');
    expect(cell?.getAttribute('data-label')).toBe('Title');
    expect(cell?.getAttribute('data-table-cell-cardinality')).toBe('one');
    expect(cell?.querySelector('[data-table-cell-value="true"]')?.textContent).toBe('One');
  });

  it('adds table-specific actions for the current multi-selection', () => {
    const onAdditionalAction = vi.fn();
    const getAdditionalContextMenuItems = vi.fn((_item: Item, actionItems: Item[]) => [
      {
        key: 'additional',
        label: `Дополнительное действие (${actionItems.length})`,
        onClick: onAdditionalAction,
      },
    ]);

    render(
      <TableRow
        item={items[0]}
        columns={columns}
        gridTemplateColumns="1fr"
        isSelected
        onEdit={vi.fn()}
        onClone={vi.fn()}
        onDelete={vi.fn()}
        getItemId={item => item.id}
        selectedIds={new Set(items.map(item => item.id))}
        selectedItems={items}
        getAdditionalContextMenuItems={getAdditionalContextMenuItems}
      />
    );

    fireEvent.contextMenu(screen.getByText('One'), { clientX: 120, clientY: 120 });

    expect(screen.getByRole('menuitem', { name: 'Клонировать (2)' })).toBeTruthy();
    expect(screen.getByRole('menuitem', { name: 'Удалить (2)' })).toBeTruthy();
    fireEvent.click(screen.getByRole('menuitem', { name: 'Дополнительное действие (2)' }));

    expect(getAdditionalContextMenuItems).toHaveBeenCalledWith(items[0], items);
    expect(onAdditionalAction).toHaveBeenCalledTimes(1);
  });

  it('keeps pending clone and delete actions disabled', () => {
    render(
      <TableRow
        item={items[0]}
        columns={columns}
        gridTemplateColumns="1fr"
        onEdit={vi.fn()}
        onClone={vi.fn()}
        onDelete={vi.fn()}
        getItemId={item => item.id}
        cloneDisabled
        deleteDisabled
      />
    );

    fireEvent.contextMenu(screen.getByText('One'), { clientX: 120, clientY: 120 });

    expect(screen.getByRole('menuitem', { name: 'Клонировать' })).toHaveProperty('disabled', true);
    expect(screen.getByRole('menuitem', { name: 'Удалить' })).toHaveProperty('disabled', true);
  });

  it('does not render default actions without matching handlers', () => {
    render(
      <TableRow
        item={items[0]}
        columns={columns}
        gridTemplateColumns="1fr"
        getItemId={item => item.id}
        getAdditionalContextMenuItems={() => [{
          key: 'custom',
          label: 'Пользовательское действие',
          onClick: vi.fn(),
        }]}
      />
    );

    fireEvent.contextMenu(screen.getByText('One'), { clientX: 120, clientY: 120 });

    expect(screen.queryByRole('menuitem', { name: 'Редактировать' })).toBeNull();
    expect(screen.queryByRole('menuitem', { name: 'Удалить' })).toBeNull();
    expect(screen.getByRole('menuitem', { name: 'Пользовательское действие' })).toBeTruthy();
  });

  it('keeps the global context-menu rhythm when actions are separated', () => {
    render(
      <TableRow
        item={items[0]}
        columns={columns}
        gridTemplateColumns="1fr"
        getItemId={item => item.id}
        getAdditionalContextMenuItems={() => [
          { key: 'before', label: 'Before divider', onClick: vi.fn() },
          { key: 'divider', label: '', type: 'divider' },
          { key: 'after', label: 'After divider', onClick: vi.fn() },
        ]}
      />
    );

    fireEvent.contextMenu(screen.getByText('One'), { clientX: 120, clientY: 120 });

    const menuItems = screen.getAllByRole('menuitem');
    const separator = screen.getByRole('separator');

    expect(menuItems).toHaveLength(2);
    expect(separator.previousElementSibling).toBe(menuItems[0]);
    expect(separator.nextElementSibling).toBe(menuItems[1]);
  });
});
