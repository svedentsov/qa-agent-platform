import React from 'react';
import {
  cleanup,
  fireEvent,
  render,
  screen,
  within,
} from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { DataTable } from './DataTable';
import { DataTableContextMenuActionsProvider } from './DataTableContextMenuActions';
import { reorderColumnKeys } from './columnOrder';
import {
  TABLE_SCORE_COLUMN_PRESET,
  TABLE_STATUS_COLUMN_PRESET,
  type ColumnDef,
} from './types';

interface Row {
  id: string;
  name: string;
  score?: number;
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

    const table = screen.getByRole('table', {
      name: 'Проверочная таблица',
    });
    expect(table).toBeTruthy();
    expect(table.getAttribute('aria-describedby')).toBeNull();
    expect(screen.queryByText('Таблица прокручивается по горизонтали.')).toBeNull();
    expect(screen.getAllByRole('row')).toHaveLength(2);
    expect(screen.getByRole('columnheader')).toBeTruthy();
    expect(screen.getByRole('cell')).toBeTruthy();
  });

  it('renders column descriptions through the shared tooltip atom', () => {
    const tooltipRoot = document.createElement('div');
    tooltipRoot.id = 'tooltip-root';
    document.body.append(tooltipRoot);

    render(
      <DataTable
        ariaLabel="Таблица с описанием колонок"
        data={[{ id: '1', name: 'Строка 1' }]}
        columns={[{
          ...columns[0],
          headerTooltip: 'Описание колонки',
        }]}
        getItemId={row => row.id}
        pagination={false}
      />,
    );

    const header = screen.getByRole('columnheader', { name: 'Название' });
    const trigger = header.querySelector('[class*="tooltipContainer"]');
    const tooltip = screen.getByRole('tooltip', { hidden: true });

    expect(header.getAttribute('title')).toBeNull();
    expect(trigger).toBeTruthy();

    fireEvent.mouseEnter(trigger as HTMLElement);
    expect(tooltip.textContent).toContain('Описание колонки');
    expect(tooltip.getAttribute('aria-hidden')).toBe('false');
    tooltipRoot.remove();
  });

  it('merges page-scoped commands into every row context menu', () => {
    const openLocal = vi.fn();
    const restartAudit = vi.fn();
    render(
      <DataTableContextMenuActionsProvider actions={[
        {
          key: 'start-audit',
          label: 'Запустить проверки аудита',
          disabled: true,
        },
        {
          key: 'restart-audit',
          label: 'Перезапустить проверки аудита',
          onClick: restartAudit,
        },
        {
          key: 'stop-audit',
          label: 'Остановить проверки аудита',
          disabled: true,
          variant: 'danger',
        },
      ]}>
        <DataTable
          ariaLabel="Таблица с командами аудита"
          data={[{ id: '1', name: 'Строка 1' }]}
          columns={columns}
          getItemId={row => row.id}
          getAdditionalContextMenuItems={() => [{
            key: 'open-local',
            label: 'Открыть строку',
            onClick: openLocal,
          }]}
          pagination={false}
        />
      </DataTableContextMenuActionsProvider>,
    );

    const row = screen.getByText('Строка 1').closest('[data-table-row]');
    fireEvent.contextMenu(row as HTMLElement, {
      clientX: 160,
      clientY: 120,
    });

    expect(screen.getAllByRole('menuitem').map(item => item.textContent))
      .toEqual([
        'Открыть строку',
        'Запустить проверки аудита',
        'Перезапустить проверки аудита',
        'Остановить проверки аудита',
      ]);
    expect(screen.getByRole('separator')).toBeTruthy();
    expect(screen.getByRole('menuitem', {
      name: 'Запустить проверки аудита',
    }).getAttribute('disabled')).not.toBeNull();
    fireEvent.click(screen.getByRole('menuitem', {
      name: 'Перезапустить проверки аудита',
    }));
    expect(restartAudit).toHaveBeenCalledTimes(1);
    expect(openLocal).not.toHaveBeenCalled();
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

  it('sorts groups by an aggregate before sorting rows inside each group', () => {
    const scoreColumn: ColumnDef<Row> = {
      key: 'score',
      label: 'Балл',
      width: '120px',
      sortable: true,
      visible: true,
      order: 0,
      render: row => row.score,
    };
    const data = [
      { id: 'a-high', name: 'A high', score: 100 },
      { id: 'a-low', name: 'A low', score: 10 },
      { id: 'b-high', name: 'B high', score: 80 },
      { id: 'b-low', name: 'B low', score: 60 },
    ];

    render(
      <DataTable
        ariaLabel="Иерархическая сортировка"
        data={data}
        columns={[scoreColumn]}
        getItemId={row => row.id}
        grouping={{
          enabled: true,
          getGroupKey: row => row.id.slice(0, 1).toUpperCase(),
          getGroupSortValue: (_groupKey, rows) => (
            rows.reduce((sum, row) => sum + (row.score ?? 0), 0) / rows.length
          ),
          renderGroupHeader: (groupKey, rows) => `${groupKey} ${rows.length}`,
        }}
        pagination={false}
        sortState={{ field: 'score', desc: true }}
        onSort={vi.fn()}
      />,
    );

    expect(screen.getAllByRole('row').slice(1).map(row => row.textContent))
      .toEqual(['B 2', '80', '60', 'A 2', '100', '10']);
  });

  it('applies every client-side sort rule in priority order', () => {
    const sortableColumns: ColumnDef<Row>[] = [
      {
        ...columns[0],
        sortable: true,
      },
      {
        key: 'score',
        label: 'Балл',
        width: '120px',
        sortable: true,
        visible: true,
        order: 1,
        render: row => row.score,
      },
    ];

    render(
      <DataTable
        ariaLabel="Множественная сортировка"
        data={[
          { id: 'beta', name: 'Beta', score: 2 },
          { id: 'alpha-low', name: 'Alpha', score: 1 },
          { id: 'alpha-high', name: 'Alpha', score: 3 },
        ]}
        columns={sortableColumns}
        getItemId={row => row.id}
        pagination={false}
        sortStates={[
          { field: 'name', desc: false },
          { field: 'score', desc: true },
        ]}
      />,
    );

    expect(screen.getAllByRole('row').slice(1).map(row => (
      within(row).getAllByRole('cell').map(cell => cell.textContent)
    ))).toEqual([
      ['Alpha', '3'],
      ['Alpha', '1'],
      ['Beta', '2'],
    ]);
  });

  it('sorts groups first and then applies all rules inside each group', () => {
    const sortableColumns: ColumnDef<Row>[] = [
      {
        ...columns[0],
        sortable: true,
      },
      {
        key: 'score',
        label: 'Балл',
        width: '120px',
        sortable: true,
        visible: true,
        order: 1,
        render: row => row.score,
      },
    ];

    render(
      <DataTable
        ariaLabel="Группы с множественной сортировкой"
        data={[
          { id: 'a-zebra', name: 'Zebra', score: 90 },
          { id: 'b-charlie', name: 'Charlie', score: 80 },
          { id: 'a-alpha', name: 'Alpha', score: 90 },
          { id: 'b-bravo', name: 'Bravo', score: 80 },
        ]}
        columns={sortableColumns}
        getItemId={row => row.id}
        grouping={{
          enabled: true,
          getGroupKey: row => row.id.slice(0, 1).toUpperCase(),
          getGroupSortValue: (_groupKey, rows, field) => field === 'score'
            ? rows.reduce((sum, row) => sum + (row.score ?? 0), 0)
              / rows.length
            : undefined,
          renderGroupHeader: (groupKey, rows) => `${groupKey} ${rows.length}`,
        }}
        pagination={false}
        sortStates={[
          { field: 'name', desc: false },
          { field: 'score', desc: true },
        ]}
      />,
    );

    const renderedRows = screen.getAllByRole('row').slice(1).map((row) => {
      const cells = within(row).queryAllByRole('cell');
      return cells.length > 0
        ? cells.map(cell => cell.textContent).join('|')
        : row.textContent;
    });
    expect(renderedRows).toEqual([
      'A 2',
      'Alpha|90',
      'Zebra|90',
      'B 2',
      'Bravo|80',
      'Charlie|80',
    ]);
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

  it('places N/A first when sorting ascending and last when descending', () => {
    const scoreColumns: ColumnDef<Row>[] = [{
      key: 'score',
      label: 'Score',
      width: '120px',
      sortable: true,
      visible: true,
      order: 0,
      sortValue: row => row.score,
      render: row => row.score ?? 'N/A',
    }];
    const data: Row[] = [
      { id: 'high', name: 'High', score: 90 },
      { id: 'missing', name: 'Missing' },
      { id: 'low', name: 'Low', score: 10 },
    ];
    const view = render(
      <DataTable
        ariaLabel="N/A ascending"
        data={data}
        columns={scoreColumns}
        getItemId={row => row.id}
        pagination={false}
        sortState={{ field: 'score', desc: false }}
        onSort={vi.fn()}
      />,
    );

    expect(screen.getAllByRole('row').slice(1).map(row => row.textContent))
      .toEqual(['N/A', '10', '90']);

    view.rerender(
      <DataTable
        ariaLabel="N/A descending"
        data={data}
        columns={scoreColumns}
        getItemId={row => row.id}
        pagination={false}
        sortState={{ field: 'score', desc: true }}
        onSort={vi.fn()}
      />,
    );

    expect(screen.getAllByRole('row').slice(1).map(row => row.textContent))
      .toEqual(['90', '10', 'N/A']);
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

  it('adds the toolbar-aligned leading gutter when no checkbox column is present', () => {
    render(
      <DataTable
        ariaLabel="Таблица без выбора строк"
        data={[{ id: '1', name: 'Строка 1' }]}
        columns={columns}
        getItemId={row => row.id}
        pagination={false}
      />,
    );

    expect(screen.getByRole('columnheader', { name: 'Название' }).firstElementChild?.className)
      .toMatch(/headerCellFirstNoCheckbox/);
    expect(screen.getByRole('cell').className)
      .toMatch(/cellFirstNoCheckbox/);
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
    expect(screen.getByRole('columnheader', { name: 'Название' }).firstElementChild?.className)
      .toMatch(/headerCellFirst/);
    expect(screen.getByRole('columnheader', { name: 'Название' }).firstElementChild?.className)
      .not.toMatch(/NoCheckbox/);
    expect(screen.getByRole('cell', { name: 'Row 1' }).className)
      .toMatch(/cellFirst/);
    expect(screen.getByRole('cell', { name: 'Row 1' }).className)
      .not.toMatch(/NoCheckbox/);
  });

  it('keeps checkbox selection out of ordinary row clicks by default', () => {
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
        ariaLabel="Selectable table without row-click selection"
        data={[{ id: '1', name: 'Row 1' }]}
        columns={selectableColumns}
        getItemId={row => row.id}
        pagination={false}
      />,
    );

    const checkbox = screen.getByRole('checkbox', {
      name: 'Выбрать строку 1',
    }) as HTMLInputElement;
    fireEvent.click(screen.getByRole('cell', { name: 'Row 1' }));
    expect(checkbox.checked).toBe(false);

    fireEvent.click(checkbox);
    expect(checkbox.checked).toBe(true);
  });

  it('opens a row on a plain click and selects only modified row clicks', () => {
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
    const rows = [
      { id: '1', name: 'Row 1' },
      { id: '2', name: 'Row 2' },
    ];
    const onRowClick = vi.fn();

    render(
      <DataTable
        ariaLabel="Selectable table with row details"
        data={rows}
        columns={selectableColumns}
        getItemId={row => row.id}
        onRowClick={onRowClick}
        pagination={false}
      />,
    );

    const firstCell = screen.getByRole('cell', { name: 'Row 1' });
    const secondCell = screen.getByRole('cell', { name: 'Row 2' });
    const firstCheckbox = screen.getByRole('checkbox', {
      name: 'Выбрать строку 1',
    }) as HTMLInputElement;
    const secondCheckbox = screen.getByRole('checkbox', {
      name: 'Выбрать строку 2',
    }) as HTMLInputElement;

    fireEvent.click(firstCell);
    expect(onRowClick).toHaveBeenCalledWith(rows[0]);
    expect(firstCheckbox.checked).toBe(false);

    fireEvent.click(firstCell, { ctrlKey: true });
    expect(firstCheckbox.checked).toBe(true);

    fireEvent.click(secondCell, { shiftKey: true });
    expect(firstCheckbox.checked).toBe(true);
    expect(secondCheckbox.checked).toBe(true);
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

  it('bounds the table body when vertical scrolling is enabled', () => {
    render(
      <DataTable
        ariaLabel="Vertically scrollable table"
        data={[{ id: '1', name: 'Row 1' }]}
        columns={columns}
        getItemId={row => row.id}
        pagination={false}
        verticalScroll
      />,
    );

    const frame = screen.getByRole('table', { name: 'Vertically scrollable table' })
      .closest<HTMLElement>('[data-storybook-scroll-area="true"]');
    expect(frame?.className).toMatch(/verticalScroll/);
  });

  it('does not create an automatic tooltip for ordinary data cells', () => {
    render(
      <DataTable
        ariaLabel="Table without automatic tooltips"
        data={[{ id: '1', name: 'Full visible value' }]}
        columns={columns}
        getItemId={row => row.id}
        pagination={false}
      />,
    );

    const cell = screen.getByRole('cell');
    fireEvent.mouseEnter(cell);

    expect(document.getElementById('shared-table-cell-tooltip')).toBeNull();
    expect(cell.getAttribute('aria-describedby')).toBeNull();
  });

  it('preserves an explicitly authored native title', () => {
    render(
      <DataTable
        ariaLabel="Table with an explicit title"
        data={[{ id: '1', name: 'Row 1' }]}
        columns={[{
          ...columns[0],
          render: () => <span title="Full untruncated value">Short</span>,
        }]}
        getItemId={row => row.id}
        pagination={false}
      />,
    );

    const cell = screen.getByRole('cell');
    fireEvent.mouseEnter(cell);

    expect(cell.querySelector('[title]')?.getAttribute('title'))
      .toBe('Full untruncated value');
    expect(document.getElementById('shared-table-cell-tooltip')).toBeNull();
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

  it('owns the lower pagination in a shared footer that can be hidden by configuration', () => {
    const rows = Array.from({ length: 75 }, (_, index) => ({
      id: String(index + 1),
      name: 'Строка ' + (index + 1),
    }));
    const { rerender } = render(
      <DataTable
        data={rows}
        columns={columns}
        getItemId={row => row.id}
      />,
    );

    const footer = document.querySelector('[data-table-footer="true"]');
    expect(footer).toBeTruthy();
    expect(footer?.querySelector('[data-table-pagination-placement="footer"]'))
      .toBeTruthy();
    expect(footer?.parentElement?.matches('[data-storybook-scroll-area="true"]'))
      .toBe(true);

    rerender(
      <DataTable
        data={rows}
        columns={columns}
        getItemId={row => row.id}
        pagination={{ showFooter: false }}
      />,
    );

    expect(document.querySelector('[data-table-footer="true"]')).toBeNull();
    expect(screen.queryByText('Показано 1-50 из 75')).toBeNull();
  });

  it('can render the lower pagination as a sibling of the table frame', () => {
    const rows = Array.from({ length: 75 }, (_, index) => ({
      id: String(index + 1),
      name: 'Строка ' + (index + 1),
    }));

    render(
      <DataTable
        data={rows}
        columns={columns}
        getItemId={row => row.id}
        footerPlacement="outside"
      />,
    );

    const footer = document.querySelector<HTMLElement>(
      '[data-table-footer-placement="outside"]',
    );
    const tableFrame = document.querySelector<HTMLElement>(
      '[data-storybook-scroll-area="true"][data-scrollbar-orientation="both"]',
    );

    expect(footer).toBeTruthy();
    expect(footer?.querySelector('[data-table-pagination-placement="footer"]'))
      .toBeTruthy();
    expect(footer?.parentElement?.matches('[data-storybook-scroll-area="true"]'))
      .toBe(false);
    expect(tableFrame?.querySelector('[data-table-footer="true"]')).toBeNull();
  });

  it('keeps custom footer content in the shared table layout and hides it parametrically', () => {
    const customFooter = (
      <span data-testid="custom-table-footer">Состояние таблицы</span>
    );
    const { rerender } = render(
      <DataTable
        data={[{ id: '1', name: 'Строка 1' }]}
        columns={columns}
        getItemId={row => row.id}
        pagination={false}
        footer={customFooter}
      />,
    );

    const footer = document.querySelector('[data-table-footer="true"]');
    expect(footer?.querySelector('[data-testid="custom-table-footer"]'))
      .toBeTruthy();

    rerender(
      <DataTable
        data={[{ id: '1', name: 'Строка 1' }]}
        columns={columns}
        getItemId={row => row.id}
        pagination={false}
        footer={customFooter}
        showFooter={false}
      />,
    );

    expect(document.querySelector('[data-table-footer="true"]')).toBeNull();
  });

  it('keeps the current page when live data refreshes row values', () => {
    const rows = Array.from({ length: 75 }, (_, index) => ({
      id: String(index + 1),
      name: `Строка ${index + 1}`,
    }));
    const { rerender } = render(
      <DataTable
        data={rows}
        columns={columns}
        getItemId={row => row.id}
      />,
    );

    fireEvent.click(screen.getByRole('button', { name: 'Перейти на следующую страницу' }));
    expect(screen.getByText('Строка 51')).toBeTruthy();

    rerender(
      <DataTable
        data={rows.map(row => ({ ...row, name: `${row.name} · обновлено` }))}
        columns={columns}
        getItemId={row => row.id}
      />,
    );

    expect(screen.queryByText('Строка 1 · обновлено')).toBeNull();
    expect(screen.getByText('Строка 51 · обновлено')).toBeTruthy();
  });

  it('keeps the current page when the active sort changes', () => {
    const rows = Array.from({ length: 75 }, (_, index) => ({
      id: String(index + 1),
      name: `Строка ${index + 1}`,
    }));
    const sortableColumns = [{ ...columns[0], sortable: true }];
    const { rerender } = render(
      <DataTable
        data={rows}
        columns={sortableColumns}
        getItemId={row => row.id}
        sortState={{ field: '', desc: false }}
        onSort={vi.fn()}
      />,
    );

    fireEvent.click(screen.getByRole('button', { name: 'Перейти на следующую страницу' }));
    expect(screen.getByText('Строка 51')).toBeTruthy();

    rerender(
      <DataTable
        data={rows}
        columns={sortableColumns}
        getItemId={row => row.id}
        sortState={{ field: 'name', desc: false }}
        onSort={vi.fn()}
      />,
    );

    expect(screen.queryByText('Строка 1')).toBeNull();
    expect(screen.getByRole('button', {
      name: 'Изменить количество отображаемых строк: Показано 51-75 из 75',
    })).toBeTruthy();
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

  it('stretches every flexible track while structural tracks stay fixed', () => {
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
      {
        key: 'actions', label: '', width: '40px', sortable: false,
        visible: true, order: 7,
      },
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
      .toBe(
        '32px minmax(120px, 1fr) minmax(120px, 1fr) '
        + 'minmax(120px, 1fr) minmax(120px, 1fr) '
        + 'minmax(120px, 1fr) minmax(120px, 1fr) 40px',
      );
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
    expect(reorderTargets.every(target => target.getAttribute('role') === 'columnheader'))
      .toBe(true);
    expect(reorderTargets.every(target => target.querySelector('[role="columnheader"]') === null))
      .toBe(true);
    expect(header?.querySelector('[data-column-key="checkbox"]')).toBeNull();
    expect(header?.querySelector('[data-column-key="actions"]')).toBeNull();
    expect(reorderColumnKeys(['name', 'status', 'owner'], 'owner', 'name'))
      .toEqual(['owner', 'name', 'status']);

    fireEvent.keyDown(reorderTargets[0], { key: 'ArrowRight', altKey: true });
    expect(Array.from(
      header?.querySelectorAll('[data-column-reorderable="true"]') ?? [],
    ).map(target => target.getAttribute('data-column-key')))
      .toEqual(['id', 'name']);
  });

  it('resizes ordinary columns and auto-fits visible content from the edge handle', async () => {
    const onSort = vi.fn();
    const resizableColumns: ColumnDef<Row>[] = [
      {
        key: 'checkbox', label: '', width: '32px', sortable: false,
        visible: true, order: 0,
      },
      { ...columns[0], label: 'Name', sortable: true, order: 1 },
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
        ariaLabel="Resizable table"
        data={[
          { id: '1', name: 'Row 1' },
          { id: '2', name: 'Longest visible row content' },
        ]}
        columns={resizableColumns}
        getItemId={row => row.id}
        onSort={onSort}
        pagination={false}
      />,
    );

    const table = screen.getByRole('table', { name: 'Resizable table' });
    const headerRow = table.querySelector<HTMLElement>('[data-table-header="true"]')!;
    const nameHeader = screen.getByRole('columnheader', { name: 'Name' });
    const resizeHandle = screen.getByRole('slider', {
      name: 'Изменить ширину столбца «Name»',
    });

    expect(screen.getAllByRole('slider')).toHaveLength(2);
    expect(nameHeader.getAttribute('data-column-resizable')).toBe('true');
    expect(resizeHandle.getAttribute('title')).toContain('Двойной клик');
    expect(resizeHandle.getAttribute('aria-keyshortcuts')).toContain('Enter');
    expect(resizeHandle.getAttribute('aria-valuemin')).toBe('1');
    expect(resizeHandle.getAttribute('aria-valuemax')).toBe(String(Number.MAX_SAFE_INTEGER));
    expect(getComputedStyle(headerRow).gridTemplateColumns).toBe(
      '32px minmax(180px, 1fr) minmax(120px, 1fr) 40px',
    );

    vi.spyOn(nameHeader, 'getBoundingClientRect').mockReturnValue({
      x: 32,
      y: 0,
      left: 32,
      top: 0,
      right: 212,
      bottom: 40,
      width: 180,
      height: 40,
      toJSON: () => ({}),
    });

    const pointerEvent = (type: string, clientX: number) => {
      const event = new MouseEvent(type, {
        bubbles: true,
        button: 0,
        clientX,
      });
      Object.defineProperty(event, 'pointerId', { value: 7 });
      return event;
    };
    fireEvent(resizeHandle, pointerEvent('pointerdown', 212));
    // Movement continues after the pointer leaves the narrow header hit area.
    fireEvent(window, pointerEvent('pointermove', 272));
    fireEvent(window, pointerEvent('pointerup', 272));

    expect(onSort).not.toHaveBeenCalled();
    expect(nameHeader.getAttribute('data-column-resizing')).toBeNull();
    expect(getComputedStyle(headerRow).gridTemplateColumns).toBe(
      '32px 240px minmax(120px, 1fr) 40px',
    );
    expect(getComputedStyle(table.querySelector('[role="rowgroup"]')!).gridTemplateColumns)
      .toBe('32px 240px minmax(120px, 1fr) 40px');

    fireEvent(resizeHandle, pointerEvent('pointerdown', 212));
    fireEvent(window, pointerEvent('pointermove', -500));
    fireEvent(window, pointerEvent('pointerup', -500));
    expect(getComputedStyle(headerRow).gridTemplateColumns).toBe(
      '32px 1px minmax(120px, 1fr) 40px',
    );

    fireEvent(resizeHandle, pointerEvent('pointerdown', 212));
    fireEvent(window, pointerEvent('pointermove', 2212));
    fireEvent(window, pointerEvent('pointerup', 2212));
    expect(getComputedStyle(headerRow).gridTemplateColumns).toBe(
      '32px 2180px minmax(120px, 1fr) 40px',
    );

    await new Promise(resolve => window.setTimeout(resolve, 0));
    fireEvent.click(screen.getByRole('button', { name: 'Name' }));
    expect(onSort).toHaveBeenCalledTimes(1);

    let longestContentWidth = 318;
    const scrollWidthSpy = vi.spyOn(
      HTMLElement.prototype,
      'scrollWidth',
      'get',
    ).mockImplementation(function measureTestCell(this: HTMLElement) {
      return this.textContent?.includes('Longest visible row content')
        ? longestContentWidth
        : 80;
    });

    fireEvent.doubleClick(resizeHandle);
    expect(getComputedStyle(headerRow).gridTemplateColumns).toBe(
      '32px 320px minmax(120px, 1fr) 40px',
    );
    expect(resizeHandle.getAttribute('aria-valuenow')).toBe('320');

    longestContentWidth = 2_000;
    fireEvent.keyDown(resizeHandle, { key: 'Enter' });
    expect(getComputedStyle(headerRow).gridTemplateColumns).toBe(
      '32px 2002px minmax(120px, 1fr) 40px',
    );

    fireEvent.keyDown(resizeHandle, { key: 'Home' });
    expect(getComputedStyle(headerRow).gridTemplateColumns).toBe(
      '32px minmax(180px, 1fr) minmax(120px, 1fr) 40px',
    );
    scrollWidthSpy.mockRestore();
  });

  it('restores the shared score width on auto-fit', () => {
    render(
      <DataTable
        ariaLabel="Score width table"
        data={[{ id: '1', name: 'Row 1', score: 97.25 }]}
        columns={[
          {
            key: 'score',
            label: 'Оценка',
            ...TABLE_SCORE_COLUMN_PRESET,
            sortable: false,
            visible: true,
            order: 0,
            render: row => row.score,
          },
        ]}
        getItemId={row => row.id}
        pagination={false}
      />,
    );

    const header = screen.getByRole('columnheader', { name: 'Оценка' });
    const headerRow = header.closest('[role="row"]') as HTMLElement;
    const resizeHandle = screen.getByRole('slider', {
      name: 'Изменить ширину столбца «Оценка»',
    });

    expect(getComputedStyle(headerRow).gridTemplateColumns).toBe('56px');
    expect(resizeHandle.getAttribute('title'))
      .toContain('стандартную ширину 56px');

    vi.spyOn(header, 'getBoundingClientRect').mockReturnValue({
      x: 0,
      y: 0,
      left: 0,
      top: 0,
      right: 56,
      bottom: 40,
      width: 56,
      height: 40,
      toJSON: () => ({}),
    });
    fireEvent.keyDown(resizeHandle, { key: 'ArrowRight' });
    expect(getComputedStyle(headerRow).gridTemplateColumns).toBe('64px');

    fireEvent.doubleClick(resizeHandle);
    expect(getComputedStyle(headerRow).gridTemplateColumns).toBe('56px');
    expect(resizeHandle.getAttribute('aria-valuenow')).toBe('56');
  });

  it('restores the shared status width on auto-fit', () => {
    render(
      <DataTable
        ariaLabel="Status width table"
        data={[{ id: '1', status: 'Завершено' }]}
        columns={[
          {
            key: 'status',
            label: 'Статус',
            ...TABLE_STATUS_COLUMN_PRESET,
            sortable: false,
            visible: true,
            order: 0,
            render: row => row.status,
          },
        ]}
        getItemId={row => row.id}
        pagination={false}
      />,
    );

    const header = screen.getByRole('columnheader', { name: 'Статус' });
    const headerRow = header.closest('[role="row"]') as HTMLElement;
    const resizeHandle = screen.getByRole('slider', {
      name: 'Изменить ширину столбца «Статус»',
    });

    expect(getComputedStyle(headerRow).gridTemplateColumns).toBe('82px');
    expect(resizeHandle.getAttribute('title'))
      .toContain('стандартную ширину 82px');

    vi.spyOn(header, 'getBoundingClientRect').mockReturnValue({
      x: 0,
      y: 0,
      left: 0,
      top: 0,
      right: 82,
      bottom: 40,
      width: 82,
      height: 40,
      toJSON: () => ({}),
    });
    fireEvent.keyDown(resizeHandle, { key: 'ArrowRight' });
    expect(getComputedStyle(headerRow).gridTemplateColumns).toBe('90px');

    fireEvent.doubleClick(resizeHandle);
    expect(getComputedStyle(headerRow).gridTemplateColumns).toBe('82px');
    expect(resizeHandle.getAttribute('aria-valuenow')).toBe('82');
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

  it('keeps loading, error and empty states inside the table contract', () => {
    const { rerender } = render(
      <DataTable
        ariaLabel="Stateful table"
        data={[]}
        columns={columns}
        getItemId={row => row.id}
        isLoading
        loadingMessage="Загружаем строки"
      />,
    );

    const table = screen.getByRole('table', { name: 'Stateful table' });
    expect(table.getAttribute('aria-busy')).toBe('true');
    expect(screen.getByText('Загружаем строки')).toBeTruthy();
    expect(screen.getAllByRole('row')).toHaveLength(2);

    rerender(
      <DataTable
        ariaLabel="Stateful table"
        data={[]}
        columns={columns}
        getItemId={row => row.id}
        error={new Error('Сервис таблицы недоступен')}
        renderErrorState={error => (
          <button type="button">Повторить: {error instanceof Error ? error.message : error}</button>
        )}
      />,
    );

    expect(table.getAttribute('aria-busy')).toBeNull();
    expect(screen.getByRole('alert').textContent).toContain('Сервис таблицы недоступен');
    expect(screen.getByRole('button', { name: /Повторить/ })).toBeTruthy();

    rerender(
      <DataTable
        ariaLabel="Stateful table"
        data={[]}
        columns={columns}
        getItemId={row => row.id}
        renderEmptyState={() => <span>Ничего не найдено по текущим фильтрам</span>}
      />,
    );

    expect(screen.getByText('Ничего не найдено по текущим фильтрам')).toBeTruthy();
  });

  it('fits a single ready row to its inside footer and restores the multi-row frame', () => {
    const rows = [
      { id: '1', name: 'Строка 1' },
      { id: '2', name: 'Строка 2' },
    ];
    const { rerender } = render(
      <DataTable
        ariaLabel="One row table"
        data={rows.slice(0, 1)}
        columns={columns}
        getItemId={row => row.id}
        stablePaginationHeight
        stablePageSize={10}
      />,
    );

    const table = screen.getByRole('table', { name: 'One row table' });
    const frame = table.closest<HTMLElement>('[data-storybook-scroll-area="true"]');
    const footer = frame?.querySelector('[data-table-footer="true"]');

    expect(frame?.className).toMatch(/singleRowTableState/);
    expect(frame?.className).toMatch(/stablePaginationHeight10/);
    expect(footer).toBeTruthy();
    expect(footer?.parentElement).toBe(frame);

    rerender(
      <DataTable
        ariaLabel="One row table"
        data={rows}
        columns={columns}
        getItemId={row => row.id}
        stablePaginationHeight
        stablePageSize={10}
      />,
    );

    expect(frame?.className).not.toMatch(/singleRowTableState/);
    expect(screen.getByText('Строка 1')).toBeTruthy();
    expect(screen.getByText('Строка 2')).toBeTruthy();

    rerender(
      <DataTable
        ariaLabel="One row table"
        data={rows.slice(0, 1)}
        columns={columns}
        getItemId={row => row.id}
        isLoading
      />,
    );

    expect(table.getAttribute('data-table-state')).toBe('loading');
    expect(frame?.className).not.toMatch(/singleRowTableState/);
  });

  it('fits empty columns to the table width and restores configured widths when rows return', () => {
    const widthColumns: ColumnDef<Row>[] = [
      {
        key: 'checkbox', label: '', width: '32px', sortable: false,
        visible: true, order: 0,
      },
      {
        key: 'id', label: 'ID', width: '120px', stretch: false,
        sortable: false, visible: true, order: 1,
      },
      {
        key: 'name', label: 'Название', width: 'minmax(240px, 1fr)',
        sortable: false, visible: true, order: 2,
      },
      {
        key: 'actions', label: '', width: '40px', sortable: false,
        visible: true, order: 3,
      },
    ];
    const props = {
      ariaLabel: 'Table width state',
      columns: widthColumns,
      getItemId: (row: Row) => row.id,
      pagination: false as const,
      responsiveCards: true,
      stablePaginationHeight: true,
      stablePageSize: 10,
    };
    const { rerender } = render(
      <DataTable {...props} data={[]} emptyMessage="Нет строк" />,
    );

    const table = screen.getByRole('table', { name: 'Table width state' });
    const frame = table.closest<HTMLElement>('[data-storybook-scroll-area="true"]');
    const header = table.querySelector<HTMLElement>('[data-table-header="true"]')!;
    const rowGroup = table.querySelector<HTMLElement>('[role="rowgroup"]')!;

    expect(screen.getByRole('status').textContent).toBe('Нет строк');
    expect(screen.getByRole('status').firstElementChild?.className).toMatch(/emptyStateText/);
    expect(frame?.className).toMatch(/emptyTableState/);
    expect(frame?.className).toMatch(/stablePaginationHeight/);
    expect(frame?.className).toMatch(/stablePaginationHeight10/);
    expect(frame?.className).toMatch(/responsiveCards/);
    expect(getComputedStyle(header).gridTemplateColumns).toBe(
      '32px minmax(0, 120fr) minmax(0, 240fr) 40px',
    );
    expect(getComputedStyle(header).width).toBe('100%');
    expect(getComputedStyle(rowGroup).width).toBe('100%');

    rerender(
      <DataTable
        {...props}
        data={[{ id: '1', name: 'Filled row' }]}
        emptyMessage="Нет строк"
      />,
    );

    expect(frame?.className).not.toMatch(/emptyTableState/);
    expect(getComputedStyle(header).gridTemplateColumns).toBe(
      '32px 120px minmax(240px, 1fr) 40px',
    );
    expect(getComputedStyle(header).width).toBe('432px');
    expect(table.querySelector('[data-row-id="1"]')).toBeTruthy();
  });

  it('exposes selected and actionable row semantics through a stable row label', () => {
    const selectableColumns: ColumnDef<Row>[] = [
      {
        key: 'checkbox', label: '', width: '32px', sortable: false,
        visible: true, order: 0,
      },
      { ...columns[0], order: 1 },
      {
        key: 'actions', label: '', width: '40px', sortable: false,
        visible: true, order: 2,
      },
    ];

    render(
      <DataTable
        ariaLabel="Actionable table"
        data={[{ id: 'row-1', name: 'Очень длинное имя строки' }]}
        columns={selectableColumns}
        getItemId={row => row.id}
        getRowLabel={row => `Запись ${row.name}`}
        selectedIds={new Set(['row-1'])}
        renderActions={() => <button type="button">Открыть действия</button>}
        pagination={false}
      />,
    );

    const row = screen.getByRole('row', { name: 'Запись Очень длинное имя строки' });
    expect(row.getAttribute('aria-selected')).toBe('true');
    expect(screen.getByRole('checkbox', { name: 'Выбрать строку row-1' })).toBeTruthy();
    expect(screen.getByRole('cell', {
      name: 'Действия: Запись Очень длинное имя строки',
    })).toBeTruthy();
  });

  it('provides an explicit responsive-card contract without truncating source data', () => {
    const longId = 'evaluation-result-'.repeat(12);
    render(
      <DataTable
        ariaLabel="Responsive table"
        data={[{ id: longId, name: 'نتيجة проверки 東京 🚦' }]}
        columns={[
          { ...columns[0], width: '180px' },
          {
            key: 'id', label: 'Идентификатор', width: '160px', sortable: false,
            visible: true, order: 1, render: row => <code>{row.id}</code>,
          },
        ]}
        getItemId={row => row.id}
        pagination={false}
        responsiveCards
      />,
    );

    const table = screen.getByRole('table', { name: 'Responsive table' });
    const frame = table.closest<HTMLElement>('[data-storybook-scroll-area="true"]');
    const idCell = screen.getByRole('cell', { name: longId });

    expect(frame?.className).toMatch(/responsiveCards/);
    expect(table.getAttribute('aria-describedby')).toBeNull();
    expect(idCell.getAttribute('data-label')).toBe('Идентификатор');
    expect(idCell.textContent).toBe(longId);
    expect(screen.getByText('نتيجة проверки 東京 🚦')).toBeTruthy();
  });

  it('shows horizontal depth only toward content that remains offscreen', () => {
    render(
      <DataTable
        ariaLabel="Overflow indicators table"
        data={[{ id: '1', name: 'Wide row' }]}
        columns={columns}
        getItemId={row => row.id}
        pagination={false}
      />,
    );

    const viewport = screen.getByRole('table', {
      name: 'Overflow indicators table',
    }) as HTMLDivElement;
    const frame = viewport.closest<HTMLElement>('[data-storybook-scroll-area="true"]');
    let scrollLeft = 0;

    Object.defineProperties(viewport, {
      clientWidth: { configurable: true, value: 400 },
      scrollWidth: { configurable: true, value: 900 },
      scrollLeft: {
        configurable: true,
        get: () => scrollLeft,
        set: value => { scrollLeft = Number(value); },
      },
    });

    fireEvent.scroll(viewport);
    expect(frame?.hasAttribute('data-overflow-left')).toBe(false);
    expect(frame?.hasAttribute('data-overflow-right')).toBe(true);

    viewport.scrollLeft = 250;
    fireEvent.scroll(viewport);
    expect(frame?.hasAttribute('data-overflow-left')).toBe(true);
    expect(frame?.hasAttribute('data-overflow-right')).toBe(true);

    viewport.scrollLeft = 500;
    fireEvent.scroll(viewport);
    expect(frame?.hasAttribute('data-overflow-left')).toBe(true);
    expect(frame?.hasAttribute('data-overflow-right')).toBe(false);
  });

  it('uses CSP-generated classes instead of inline style attributes', () => {
    const { container } = render(
      <DataTable
        ariaLabel="CSP table"
        data={[{ id: '1', name: 'Row 1' }]}
        columns={columns}
        getItemId={row => row.id}
        pagination={false}
      />,
    );

    expect(container.querySelector('[style]')).toBeNull();
    expect(screen.getByRole('table', { name: 'CSP table' }).className)
      .toMatch(/tableContainer/);
  });
});
