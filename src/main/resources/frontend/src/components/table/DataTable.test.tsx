import React from 'react';
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { DataTable } from './DataTable';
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

    fireEvent.click(screen.getByRole('button', { name: 'Перейти на следующую страницу' }));

    expect(screen.queryByText('Строка 1')).toBeNull();
    expect(screen.getByText('Строка 51')).toBeTruthy();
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
