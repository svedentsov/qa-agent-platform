import React from 'react';
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { DataTable } from './DataTable';
import { reorderColumnKeys } from './columnOrder';
import type { ColumnDef } from './types';

interface Row {
  id: string;
  name: string;
}

const columns: ColumnDef<Row>[] = [
  {
    key: 'name',
    label: 'Название',
    width: 'minmax(180px, 1fr)',
    sortable: false,
    visible: true,
    order: 0,
    render: row => row.name,
  },
];

describe('DataTable shared controls', () => {
  afterEach(cleanup);

  it('exposes table, row, column and cell semantics with an accessible name', () => {
    render(
      <DataTable
        ariaLabel="Проверочная таблица"
        data={[{ id: '1', name: 'Строка 1' }]}
        columns={columns}
        getItemId={row => row.id}
        pagination={false}
      />,
    );

    expect(screen.getByRole('table', {
      name: 'Проверочная таблица',
    })).toBeTruthy();
    expect(screen.getAllByRole('row')).toHaveLength(2);
    expect(screen.getByRole('columnheader')).toBeTruthy();
    expect(screen.getByRole('cell')).toBeTruthy();
  });

  it('renders controlled group headings and returns to a flat row list', () => {
    const data = [
      { id: 'style-1', name: 'Стиль' },
      { id: 'content-1', name: 'Содержание' },
    ];
    const { rerender } = render(
      <DataTable
        ariaLabel="Сгруппированная таблица"
        data={data}
        columns={columns}
        getItemId={row => row.id}
        grouping={{
          enabled: true,
          getGroupKey: row => row.id.split('-')[0],
          renderGroupHeader: (groupKey, rows) => (
            <>
              <span>{groupKey}</span>
              <strong>{rows.length}</strong>
            </>
          ),
        }}
        pagination={false}
      />,
    );

    expect(screen.getAllByRole('rowheader').map(header => header.textContent))
      .toEqual(['style1', 'content1']);
    expect(screen.getAllByRole('row')).toHaveLength(5);

    rerender(
      <DataTable
        ariaLabel="Сгруппированная таблица"
        data={data}
        columns={columns}
        getItemId={row => row.id}
        grouping={{
          enabled: false,
          getGroupKey: row => row.id.split('-')[0],
        }}
        pagination={false}
      />,
    );

    expect(screen.queryAllByRole('rowheader')).toHaveLength(0);
    expect(screen.getAllByRole('row')).toHaveLength(3);
  });

  it('does not advertise sorting when no sort handler is connected', () => {
    render(
      <DataTable
        ariaLabel="Таблица без сортировки"
        data={[{ id: '1', name: 'Строка 1' }]}
        columns={[{ ...columns[0], sortable: true }]}
        getItemId={row => row.id}
        pagination={false}
      />,
    );

    const header = screen.getByRole('columnheader', { name: 'Название' });
    expect(header.querySelector('button')).toBeNull();
    expect(header.querySelector('svg')).toBeNull();
  });

  it('shows a sort chevron only on the actively sorted column', () => {
    const onSort = vi.fn();
    const sortableColumns: ColumnDef<Row>[] = [
      {
        ...columns[0],
        label: 'Name',
        sortable: true,
      },
      {
        key: 'id',
        label: 'ID',
        width: '120px',
        sortable: true,
        visible: true,
        order: 1,
        render: row => row.id,
      },
    ];

    render(
      <DataTable
        ariaLabel="Sortable table"
        data={[{ id: '1', name: 'Row 1' }]}
        columns={sortableColumns}
        getItemId={row => row.id}
        pagination={false}
        sortState={{ field: 'name', desc: true }}
        onSort={onSort}
      />,
    );

    const activeHeader = screen.getByRole('columnheader', { name: 'Name' });
    const inactiveHeader = screen.getByRole('columnheader', { name: 'ID' });

    expect(activeHeader.getAttribute('aria-sort')).toBe('descending');
    expect(activeHeader.querySelector('svg')).not.toBeNull();
    expect(inactiveHeader.getAttribute('aria-sort')).toBeNull();
    expect(inactiveHeader.querySelector('svg')).toBeNull();

    fireEvent.click(screen.getByRole('button', { name: 'ID' }));
    expect(onSort).toHaveBeenCalledWith('id');
  });

  it('sorts computed numeric values through a column accessor', () => {
    const computedColumns: ColumnDef<Row>[] = [{
      key: 'computedCost',
      label: 'Computed cost',
      width: '120px',
      sortable: true,
      visible: true,
      order: 0,
      sortValue: row => Number(row.id),
      render: row => row.name,
    }];

    render(
      <DataTable
        ariaLabel="Computed values"
        data={[
          { id: '10', name: 'Ten' },
          { id: '2', name: 'Two' },
        ]}
        columns={computedColumns}
        getItemId={row => row.id}
        pagination={false}
        sortState={{ field: 'computedCost', desc: false }}
        onSort={vi.fn()}
      />,
    );

    expect(screen.getAllByRole('row').slice(1).map(row => row.textContent))
      .toEqual(['Two', 'Ten']);
  });

  it('keeps every column title and value left-aligned independently of column alignment', () => {
    render(
      <DataTable
        ariaLabel="Aligned table"
        data={[{ id: '1', name: 'Row 1' }]}
        columns={[{
          ...columns[0],
          label: 'Numeric value',
          align: 'right',
          sortable: true,
        }]}
        getItemId={row => row.id}
        pagination={false}
        sortState={{ field: 'name', desc: false }}
        onSort={vi.fn()}
      />,
    );

    const header = screen.getByRole('columnheader', { name: 'Numeric value' });
    const sortButton = screen.getByRole('button', { name: 'Numeric value' });
    const cell = screen.getByRole('cell');

    expect(header.className).not.toMatch(/(?:Right|Center)/);
    expect(sortButton.className).not.toMatch(/(?:Right|Center)/);
    expect(cell.className).not.toMatch(/(?:Right|Center)/);
  });

  it('aligns row checkboxes with the centered header checkbox', () => {
    const selectableColumns: ColumnDef<Row>[] = [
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
      <DataTable
        ariaLabel="Selectable table"
        data={[{ id: '1', name: 'Row 1' }]}
        columns={selectableColumns}
        getItemId={row => row.id}
        pagination={false}
      />,
    );

    const [headerCheckbox, rowCheckbox] = screen.getAllByRole('checkbox');

    expect(headerCheckbox.parentElement?.className).toMatch(/headerCheckboxCell/);
    expect(headerCheckbox.parentElement?.className).toMatch(/checkboxCell/);
    expect(rowCheckbox.parentElement?.className).not.toMatch(/headerCheckboxCell/);
    expect(rowCheckbox.parentElement?.className).toMatch(/checkboxCell/);
  });

  it('renders a frame around the table by default', () => {
    render(
      <DataTable
        ariaLabel="Framed table"
        data={[{ id: '1', name: 'Row 1' }]}
        columns={columns}
        getItemId={row => row.id}
        pagination={false}
      />,
    );

    const frame = screen.getByRole('table', { name: 'Framed table' })
      .closest<HTMLElement>('[data-storybook-scroll-area="true"]');
    expect(frame).toBeTruthy();
    expect(frame?.className).toMatch(/tableScrollRoot/);
  });

  it('uses the whole data cell as a tooltip area', () => {
    render(
      <DataTable
        ariaLabel="Tooltip table"
        data={[{ id: '1', name: 'Full visible value' }]}
        columns={columns}
        getItemId={row => row.id}
        pagination={false}
      />,
    );

    const cell = screen.getByRole('cell');
    fireEvent.mouseEnter(cell);

    expect(cell.getAttribute('title')).toBe('Full visible value');
  });

  it('allows a column to disable the shared full-cell tooltip', () => {
    render(
      <DataTable
        ariaLabel="Tooltip opt-out table"
        data={[{ id: '1', name: 'Value without a tooltip' }]}
        columns={[{ ...columns[0], cellTooltip: false }]}
        getItemId={row => row.id}
        pagination={false}
      />,
    );

    const cell = screen.getByRole('cell');
    fireEvent.mouseEnter(cell);

    expect(cell.getAttribute('data-table-cell-tooltip-disabled')).toBe('true');
    expect(cell.getAttribute('title')).toBeNull();
  });

  it('expands a child title to the whole cell without duplicating owned tooltips', () => {
    const tooltipColumns: ColumnDef<Row>[] = [
      {
        ...columns[0],
        key: 'titled',
        label: 'Titled',
        render: () => <span title="Full untruncated value">Short</span>,
      },
      {
        ...columns[0],
        key: 'owned',
        label: 'Owned',
        order: 1,
        render: () => (
          <span data-table-cell-tooltip-owner="true">Custom tooltip</span>
        ),
      },
    ];

    render(
      <DataTable
        ariaLabel="Mixed tooltip table"
        data={[{ id: '1', name: 'Row 1' }]}
        columns={tooltipColumns}
        getItemId={row => row.id}
        pagination={false}
      />,
    );

    const [titledCell, ownedCell] = screen.getAllByRole('cell');
    fireEvent.mouseEnter(titledCell);
    fireEvent.mouseEnter(ownedCell);

    expect(titledCell.getAttribute('title')).toBe('Full untruncated value');
    expect(ownedCell.getAttribute('title')).toBeNull();
  });

  it('paginates rows with the shared navigation by default', () => {
    const rows = Array.from({ length: 75 }, (_, index) => ({
      id: String(index + 1),
      name: `Строка ${index + 1}`,
    }));

    render(
      <DataTable
        data={rows}
        columns={columns}
        getItemId={row => row.id}
      />,
    );

    expect(screen.getByText('Строка 1')).toBeTruthy();
    expect(screen.queryByText('Строка 51')).toBeNull();
    expect(screen.getByText('Показано 1-50 из 75')).toBeTruthy();
    expect(screen.getByText('Страница 1 из 2')).toBeTruthy();
    expect(screen.getByRole('button', { name: 'Перейти на первую страницу' })).toBeTruthy();
    expect(screen.getByRole('button', { name: 'Перейти на предыдущую страницу' })).toBeTruthy();
    expect(screen.getByRole('button', { name: 'Перейти на следующую страницу' })).toBeTruthy();
    expect(screen.getByRole('button', { name: 'Перейти на последнюю страницу' })).toBeTruthy();

    fireEvent.click(screen.getByRole('button', { name: 'Перейти на следующую страницу' }));

    expect(screen.queryByText('Строка 1')).toBeNull();
    expect(screen.getByText('Строка 51')).toBeTruthy();
  });

  it('manages current-page, all-row and clear selection from the shared summary', () => {
    const rows = Array.from({ length: 75 }, (_, index) => ({
      id: String(index + 1),
      name: `Строка ${index + 1}`,
    }));
    const selectableColumns: ColumnDef<Row>[] = [
      {
        key: 'checkbox', label: '', width: '32px', sortable: false,
        visible: true, order: 0,
      },
      { ...columns[0], order: 1 },
    ];

    render(
      <DataTable
        ariaLabel="Таблица с глобальным выбором"
        data={rows}
        columns={selectableColumns}
        getItemId={row => row.id}
      />,
    );

    const [, firstRowCheckbox] = screen.getAllByRole<HTMLInputElement>('checkbox');
    fireEvent.click(firstRowCheckbox);

    const selectionButton = screen.getByRole('button', {
      name: 'Управление выбором: Выбрано 1 из 75',
    });
    expect(screen.queryByText('Показано 1-50 из 75')).toBeNull();

    fireEvent.click(selectionButton);
    fireEvent.click(screen.getByRole('menuitem', {
      name: 'Выбрать все строки (75)',
    }));
    expect(screen.getByRole('button', {
      name: 'Управление выбором: Выбрано 75 из 75',
    })).toBeTruthy();

    fireEvent.click(screen.getByRole('button', {
      name: 'Управление выбором: Выбрано 75 из 75',
    }));
    fireEvent.click(screen.getByRole('menuitem', { name: 'Снять выбор' }));

    expect(firstRowCheckbox.checked).toBe(false);
    expect(screen.getByRole('button', {
      name: 'Изменить количество отображаемых строк: Показано 1-50 из 75',
    })).toBeTruthy();
  });

  it('stretches a small set of fixed-width columns across the table', () => {
    const sparseColumns: ColumnDef<Row>[] = [
      { ...columns[0], width: '180px' },
      {
        key: 'id',
        label: 'ID',
        width: '120px',
        sortable: false,
        visible: true,
        order: 1,
        render: row => row.id,
      },
    ];

    render(
      <DataTable
        ariaLabel="Sparse table"
        data={[{ id: '1', name: 'Row 1' }]}
        columns={sparseColumns}
        getItemId={row => row.id}
        pagination={false}
      />,
    );

    expect(getComputedStyle(screen.getAllByRole('row')[0]).gridTemplateColumns)
      .toBe('minmax(180px, 1fr) minmax(120px, 1fr)');
  });

  it('keeps structural and wide-table tracks fixed', () => {
    const wideColumns: ColumnDef<Row>[] = [
      {
        key: 'checkbox', label: '', width: '32px', sortable: false,
        visible: true, order: 0,
      },
      ...Array.from({ length: 6 }, (_, index): ColumnDef<Row> => ({
        key: `value-${index}`,
        label: `Value ${index}`,
        width: '120px',
        sortable: false,
        visible: true,
        order: index + 1,
        render: row => row.name,
      })),
    ];

    render(
      <DataTable
        ariaLabel="Wide table"
        data={[{ id: '1', name: 'Row 1' }]}
        columns={wideColumns}
        getItemId={row => row.id}
        pagination={false}
      />,
    );

    expect(getComputedStyle(screen.getAllByRole('row')[0]).gridTemplateColumns)
      .toBe('32px 120px 120px 120px 120px 120px 120px');
  });

  it('makes ordinary headers draggable while structural columns stay fixed', () => {
    const reorderableColumns: ColumnDef<Row>[] = [
      {
        key: 'checkbox', label: '', width: '32px', sortable: false,
        visible: true, order: 0,
      },
      { ...columns[0], label: 'Name', order: 1 },
      {
        key: 'id', label: 'ID', width: '120px', sortable: false,
        visible: true, order: 2, render: row => row.id,
      },
      {
        key: 'actions', label: '', width: '40px', sortable: false,
        visible: true, order: 3,
      },
    ];

    render(
      <DataTable
        ariaLabel="Reorderable table"
        data={[{ id: '1', name: 'Row 1' }]}
        columns={reorderableColumns}
        getItemId={row => row.id}
        pagination={false}
      />,
    );

    const table = screen.getByRole('table', { name: 'Reorderable table' });
    const header = table.querySelector('[data-table-header="true"]');
    const reorderTargets = Array.from(
      header?.querySelectorAll('[data-column-reorderable="true"]') ?? [],
    );

    expect(reorderTargets.map(target => target.getAttribute('data-column-key')))
      .toEqual(['name', 'id']);
    expect(header?.querySelector('[data-column-key="checkbox"]')).toBeNull();
    expect(header?.querySelector('[data-column-key="actions"]')).toBeNull();
    expect(reorderColumnKeys(['name', 'status', 'owner'], 'owner', 'name'))
      .toEqual(['owner', 'name', 'status']);
  });

  it('routes a vertical wheel gesture from the table to its scroll host', () => {
    const { container } = render(
      <div data-testid="scroll-host" style={{ overflowY: 'auto' }}>
        <DataTable
          ariaLabel="Scrollable table"
          data={[{ id: '1', name: 'Row 1' }]}
          columns={columns}
          getItemId={row => row.id}
          pagination={false}
          routeVerticalWheelToAncestor
        />
      </div>,
    );
    const host = screen.getByTestId('scroll-host');
    Object.defineProperty(host, 'clientHeight', {
      configurable: true,
      value: 300,
    });
    Object.defineProperty(host, 'scrollHeight', {
      configurable: true,
      value: 1200,
    });
    Object.defineProperty(host, 'scrollTop', {
      configurable: true,
      value: 0,
      writable: true,
    });

    fireEvent.wheel(screen.getByRole('table', { name: 'Scrollable table' }), {
      deltaY: 120,
    });

    expect(host.scrollTop).toBe(120);
    expect(container).toBeTruthy();
  });

  it('renders column settings above the table as a text-only control', () => {
    render(
      <DataTable
        data={[{ id: '1', name: 'Строка 1' }]}
        columns={columns}
        getItemId={row => row.id}
        columnSettings={{
          allColumns: columns,
          onToggleVisibility: vi.fn(),
          onMoveColumn: vi.fn(),
          onReset: vi.fn(),
        }}
      />,
    );

    const button = screen.getByRole('button', {
      name: 'Колонки: отображается 1 из 1',
    });

    expect(button.textContent).toContain('Колонки 1/1');
    expect(button.querySelector('svg')).toBeNull();
  });
});
