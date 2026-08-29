import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import React, { useState } from 'react';
import type { ColumnDef, SortState } from '../../table';
import { TableSortControl } from './TableSortControl';

type Row = { number: number; score: number; hidden: string };

const columns: ColumnDef<Row>[] = [
  {
    key: 'number', label: 'Номер', width: '80px', sortable: true,
    visible: true, order: 0,
  },
  {
    key: 'score', label: 'Оценка', width: '100px', sortable: true,
    visible: true, order: 1,
  },
  {
    key: 'hidden', label: 'Скрытый', width: '120px', sortable: true,
    visible: false, order: 2,
  },
  {
    key: 'actions', label: 'Действия', width: '80px', sortable: false,
    visible: true, order: 3,
  },
];

const Harness = ({ initial = { field: 'number', desc: false } }: {
  initial?: SortState;
}) => {
  const [sortState, setSortState] = useState(initial);
  return (
    <TableSortControl
      columns={columns}
      sortState={sortState}
      onSort={field => setSortState(current => ({
        field,
        desc: current.field === field ? !current.desc : false,
      }))}
    />
  );
};

const MultiHarness = () => {
  const [sortStates, setSortStates] = useState<SortState[]>([{
    field: 'number',
    desc: false,
  }]);
  const primary = sortStates[0] ?? { field: '', desc: false };
  return (
    <TableSortControl
      columns={columns}
      sortState={primary}
      onSort={field => setSortStates([{
        field,
        desc: primary.field === field ? !primary.desc : false,
      }])}
      sortStates={sortStates}
      onSortStatesChange={setSortStates}
    />
  );
};

describe('TableSortControl', () => {
  beforeEach(() => {
    const tooltipRoot = document.createElement('div');
    tooltipRoot.id = 'tooltip-root';
    document.body.appendChild(tooltipRoot);
  });

  afterEach(() => {
    cleanup();
    document.getElementById('tooltip-root')?.remove();
  });

  it('selects a column from the label and toggles direction from the arrow', () => {
    render(<Harness />);

    expect(screen.getByRole('group', {
      name: 'Сортировка таблицы: Номер, по возрастанию',
    })).toBeTruthy();
    fireEvent.click(screen.getByRole('button', {
      name: 'Столбец сортировки: Номер. Открыть список столбцов',
    }));
    expect(screen.getByRole('menuitemradio', { name: 'Номер' })
      .getAttribute('aria-checked')).toBe('true');
    const hiddenColumn = screen.getByRole('menuitemradio', {
      name: 'Скрытый',
    });
    expect(hiddenColumn.getAttribute('aria-checked')).toBe('false');
    expect(screen.queryByRole('menuitemradio', { name: 'Действия' })).toBeNull();

    fireEvent.click(hiddenColumn);
    expect(screen.getByRole('group', {
      name: 'Сортировка таблицы: Скрытый, по возрастанию',
    })).toBeTruthy();
    fireEvent.click(screen.getByRole('button', {
      name: 'Столбец сортировки: Скрытый. Открыть список столбцов',
    }));
    fireEvent.click(screen.getByRole('menuitemradio', { name: 'Оценка' }));
    expect(screen.getByRole('group', {
      name: 'Сортировка таблицы: Оценка, по возрастанию',
    })).toBeTruthy();
    expect(screen.queryByRole('menu')).toBeNull();

    fireEvent.click(screen.getByRole('button', {
      name: 'Направление сортировки: по возрастанию. Изменить на по убыванию',
    }));
    expect(screen.getByRole('group', {
      name: 'Сортировка таблицы: Оценка, по убыванию',
    })).toBeTruthy();
    expect(screen.queryByRole('menu')).toBeNull();
  });

  it('does not toggle when the active option is selected again', () => {
    const onSort = vi.fn();
    render(
      <TableSortControl
        columns={columns}
        sortState={{ field: 'number', desc: false }}
        onSort={onSort}
      />,
    );

    fireEvent.click(screen.getByRole('button', {
      name: 'Столбец сортировки: Номер. Открыть список столбцов',
    }));
    fireEvent.click(screen.getByRole('menuitemradio', { name: 'Номер' }));
    expect(onSort).not.toHaveBeenCalled();
  });

  it('closes the column menu when the page scrolls', () => {
    render(
      <div data-testid="page-scroll-container">
        <Harness />
      </div>,
    );
    fireEvent.click(screen.getByRole('button', {
      name: 'Столбец сортировки: Номер. Открыть список столбцов',
    }));
    expect(screen.getByRole('menu', {
      name: 'Выбор столбца сортировки',
    })).toBeTruthy();

    fireEvent.scroll(screen.getByTestId('page-scroll-container'));

    expect(screen.queryByRole('menu', {
      name: 'Выбор столбца сортировки',
    })).toBeNull();
  });

  it('supports menu arrow keys and includes a hidden active column', () => {
    render(<Harness initial={{ field: 'hidden', desc: true }} />);
    fireEvent.click(screen.getByRole('button', {
      name: 'Столбец сортировки: Скрытый. Открыть список столбцов',
    }));
    const number = screen.getByRole('menuitemradio', { name: 'Номер' });
    const score = screen.getByRole('menuitemradio', { name: 'Оценка' });
    number.focus();
    fireEvent.keyDown(number, { key: 'ArrowDown' });
    expect(document.activeElement).toBe(score);
    fireEvent.keyDown(score, { key: 'End' });
    expect(document.activeElement).toBe(screen.getByRole(
      'menuitemradio',
      { name: 'Скрытый' },
    ));
  });

  it('disables direction until a column is selected', () => {
    render(<Harness initial={{ field: '', desc: false }} />);
    expect(screen.getByRole('group', {
      name: 'Сортировка таблицы: не выбрана',
    })).toBeTruthy();
    expect(screen.getByRole('button', {
      name: 'Направление сортировки: сначала выберите столбец',
    }).hasAttribute('disabled')).toBe(true);
  });

  it('uses the settings label throughout sorting without changing the table label', () => {
    const rowColumn: ColumnDef<Row> = {
      key: 'number',
      label: 'Строка',
      settingsLabel: 'Номер строки',
      width: '96px',
      sortable: true,
      visible: true,
      order: 0,
    };

    render(
      <TableSortControl
        columns={[rowColumn]}
        sortState={{ field: 'number', desc: false }}
        onSort={vi.fn()}
      />,
    );

    expect(screen.getByRole('group', {
      name: 'Сортировка таблицы: Номер строки, по возрастанию',
    })).toBeTruthy();
    fireEvent.click(screen.getByRole('button', {
      name: 'Столбец сортировки: Номер строки. Открыть список столбцов',
    }));
    expect(screen.getByRole('menuitemradio', {
      name: 'Номер строки',
    })).toBeTruthy();
    expect(screen.queryByRole('menuitemradio', { name: 'Строка' })).toBeNull();
    expect(rowColumn.label).toBe('Строка');
  });

  it('adds, reverses and removes independent multi-column rules', () => {
    render(<MultiHarness />);

    fireEvent.click(screen.getByRole('button', {
      name: 'Столбец сортировки: Номер. Открыть список столбцов',
    }));
    const dialog = screen.getByRole('dialog', {
      name: 'Настройка множественной сортировки',
    });
    expect(screen.getByRole('checkbox', {
      name: 'Номер: сортировка по возрастанию',
    }).getAttribute('aria-checked')).toBe('true');
    fireEvent.click(screen.getByRole('checkbox', {
      name: 'Оценка: сортировка выключена',
    }));

    expect(dialog.isConnected).toBe(true);
    expect(screen.getByRole('group', {
      name: 'Сортировка таблицы: Номер, по возрастанию; Оценка, по возрастанию',
    })).toBeTruthy();
    expect(screen.getByLabelText('Приоритет 1').textContent).toBe('1');
    expect(screen.getByLabelText('Приоритет 2').textContent).toBe('2');

    fireEvent.click(screen.getByRole('button', {
      name: 'Оценка: по возрастанию. Изменить на по убыванию',
    }));
    expect(screen.getByRole('group', {
      name: 'Сортировка таблицы: Номер, по возрастанию; Оценка, по убыванию',
    })).toBeTruthy();

    fireEvent.click(screen.getByRole('checkbox', {
      name: 'Номер: сортировка по возрастанию',
    }));
    expect(screen.getByRole('group', {
      name: 'Сортировка таблицы: Оценка, по убыванию',
    })).toBeTruthy();
    expect(screen.getByLabelText('Приоритет 1').textContent).toBe('1');
  });
});
