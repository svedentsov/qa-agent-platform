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
