import {
  cleanup,
  createEvent,
  fireEvent,
  render,
  screen,
} from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import type { ColumnDef } from '../../components/table';
import {
  PUSH_DATA_TABLE_CONFIGURABLE_COLUMN_THRESHOLD,
  PushDataTable,
} from './PushDataTable';

interface Row {
  id: string;
  values: string[];
}

const columns = (count: number): ColumnDef<Row>[] => Array.from(
  { length: count },
  (_, index) => ({
    key: `column-${index}`,
    label: `Колонка ${index + 1}`,
    width: 'minmax(120px, 1fr)',
    sortable: false,
    visible: index !== count - 1,
    order: index,
    render: row => row.values[index],
  }),
);

const row = (count: number): Row => ({
  id: 'row-1',
  values: Array.from({ length: count }, (_, index) => `Значение ${index + 1}`),
});

const defineElementMetric = (
  element: HTMLElement,
  property: string,
  value: number,
) => {
  Object.defineProperty(element, property, {
    configurable: true,
    value,
  });
};

describe('PushDataTable presentation policy', () => {
  afterEach(() => {
    cleanup();
    localStorage.clear();
  });

  it('uses fixed default columns without settings and renders a frame for a compact table', async () => {
    const compactColumns = columns(4);
    render(
      <PushDataTable
        tableId="push-small-table-test"
        ariaLabel="Малая таблица"
        data={[row(compactColumns.length)]}
        defaultColumns={compactColumns}
        contained
        getItemId={item => item.id}
        pagination={false}
      />,
    );

    const table = await screen.findByRole('table', { name: 'Малая таблица' });
    expect(table.parentElement?.classList.contains('data-table-frame')).toBe(true);
    expect(table.parentElement?.classList.contains('data-table-frame-contained')).toBe(true);
    expect(screen.getAllByRole('columnheader')).toHaveLength(3);
    expect(screen.queryByRole('columnheader', { name: 'Колонка 4' })).toBeNull();
    expect(screen.queryByRole('button', { name: /Колонки:/ })).toBeNull();
  });

  it('shows 50 loaded rows by default', async () => {
    const compactColumns = columns(4);
    const rows = Array.from({ length: 75 }, (_, index) => ({
      id: `row-${index + 1}`,
      values: [`Row ${index + 1}`, '', '', ''],
    }));

    render(
      <PushDataTable
        tableId="push-all-rows-default-test"
        ariaLabel="All rows table"
        data={rows}
        defaultColumns={compactColumns}
        getItemId={item => item.id}
      />,
    );

    expect(await screen.findByText('Row 50')).toBeTruthy();
    expect(screen.queryByText('Row 51')).toBeNull();
    expect(screen.getAllByRole('row')).toHaveLength(51);
    expect(screen.getByRole('button', {
      name: /1–50.*75/,
    })).toBeTruthy();
  });

  it('respects a table-specific initial page size', async () => {
    const compactColumns = columns(4);
    const rows = Array.from({ length: 25 }, (_, index) => ({
      id: `paged-row-${index + 1}`,
      values: [`Paged row ${index + 1}`, '', '', ''],
    }));

    render(
      <PushDataTable
        tableId="push-explicit-page-size-test"
        ariaLabel="Paged table"
        data={rows}
        defaultColumns={compactColumns}
        getItemId={item => item.id}
        pagination={{ initialPageSize: 10, pageSizeOptions: [10, 25] }}
      />,
    );

    expect(await screen.findByText('Paged row 10')).toBeTruthy();
    expect(screen.queryByText('Paged row 11')).toBeNull();
    expect(screen.getAllByRole('row')).toHaveLength(11);
    expect(screen.getByRole('button', {
      name: /1–10.*25/,
    })).toBeTruthy();
  });

  it('opens an interactive row with Enter or Space', async () => {
    const compactColumns = columns(4);
    const onRowClick = vi.fn();
    const item = row(compactColumns.length);
    render(
      <PushDataTable
        tableId="push-keyboard-row-test"
        ariaLabel="Таблица с клавиатурной строкой"
        data={[item]}
        defaultColumns={compactColumns}
        getItemId={entry => entry.id}
        pagination={false}
        onRowClick={onRowClick}
      />,
    );

    const interactiveRow = document.querySelector(
      '[data-table-row="true"][data-row-id="row-1"]',
    ) as HTMLElement;
    const interactiveCell = interactiveRow.querySelector(
      '[role="cell"][tabindex="0"]',
    ) as HTMLElement;
    expect(interactiveRow.getAttribute('tabindex')).toBeNull();
    expect(interactiveCell.tabIndex).toBe(0);

    interactiveCell.focus();
    fireEvent.keyDown(interactiveCell, { key: 'Enter' });
    fireEvent.keyDown(interactiveCell, { key: ' ' });

    expect(onRowClick).toHaveBeenNthCalledWith(1, item);
    expect(onRowClick).toHaveBeenNthCalledWith(2, item);
  });

  it('keeps column settings for tables at the large-table threshold', async () => {
    const largeColumns = columns(
      PUSH_DATA_TABLE_CONFIGURABLE_COLUMN_THRESHOLD,
    );
    render(
      <PushDataTable
        tableId="push-large-table-test"
        ariaLabel="Крупная таблица"
        data={[row(largeColumns.length)]}
        defaultColumns={largeColumns}
        getItemId={item => item.id}
        pagination={false}
      />,
    );

    expect(await screen.findByRole('button', {
      name: 'Колонки: отображается 9 из 10',
    })).toBeTruthy();
    expect(screen.queryByRole('columnheader', { name: 'Колонка 10' })).toBeNull();
    const table = screen.getByRole('table', { name: 'Крупная таблица' });
    expect(table.parentElement?.classList.contains('data-table-frame')).toBe(true);
  });

  it('places shared controls and column settings in one external toolbar', async () => {
    const largeColumns = columns(
      PUSH_DATA_TABLE_CONFIGURABLE_COLUMN_THRESHOLD,
    );
    render(
      <PushDataTable
        tableId="push-external-toolbar-test"
        ariaLabel="Таблица с общей панелью"
        data={[row(largeColumns.length)]}
        defaultColumns={largeColumns}
        getItemId={item => item.id}
        pagination={false}
        toolbar={{
          left: <input aria-label="Поиск в таблице" />,
          right: <button type="button">Обновить таблицу</button>,
        }}
      />,
    );

    expect(await screen.findByRole('textbox', {
      name: 'Поиск в таблице',
    })).toBeTruthy();
    expect(screen.getByRole('button', {
      name: 'Настройка колонок: 9 из 10',
    })).toBeTruthy();
    expect(screen.getByRole('button', {
      name: 'Обновить таблицу',
    })).toBeTruthy();
    expect(screen.queryByRole('button', {
      name: 'Колонки: отображается 9 из 10',
    })).toBeNull();
  });

  it('routes vertical wheel navigation to the surrounding page', async () => {
    const compactColumns = columns(4);
    render(
      <div data-testid="page-scroll-host" style={{ overflowY: 'auto' }}>
        <PushDataTable
          tableId="push-wheel-routing-test"
          ariaLabel="Таблица с прокруткой страницы"
          data={[row(compactColumns.length)]}
          defaultColumns={compactColumns}
          getItemId={item => item.id}
          pagination={false}
        />
      </div>,
    );

    const page = screen.getByTestId('page-scroll-host');
    const table = await screen.findByRole('table', {
      name: 'Таблица с прокруткой страницы',
    });
    defineElementMetric(page, 'scrollHeight', 1000);
    defineElementMetric(page, 'clientHeight', 400);
    Object.defineProperty(page, 'scrollTop', {
      configurable: true,
      value: 0,
      writable: true,
    });
    const event = createEvent.wheel(table, { cancelable: true });
    Object.defineProperties(event, {
      deltaMode: { configurable: true, value: 0 },
      deltaX: { configurable: true, value: 0 },
      deltaY: { configurable: true, value: 120 },
    });

    fireEvent(table, event);

    expect(page.scrollTop).toBe(120);
    expect(event.defaultPrevented).toBe(true);
  });

  it('leaves horizontal wheel gestures to the table', async () => {
    const compactColumns = columns(4);
    render(
      <div data-testid="page-scroll-host" style={{ overflowY: 'auto' }}>
        <PushDataTable
          tableId="push-horizontal-wheel-test"
          ariaLabel="Horizontal wheel table"
          data={[row(compactColumns.length)]}
          defaultColumns={compactColumns}
          getItemId={item => item.id}
          pagination={false}
        />
      </div>,
    );

    const page = screen.getByTestId('page-scroll-host');
    const table = await screen.findByRole('table', {
      name: 'Horizontal wheel table',
    });
    defineElementMetric(page, 'scrollHeight', 1000);
    defineElementMetric(page, 'clientHeight', 400);
    Object.defineProperty(page, 'scrollTop', {
      configurable: true,
      value: 0,
      writable: true,
    });
    const event = createEvent.wheel(table, { cancelable: true });
    Object.defineProperties(event, {
      deltaMode: { configurable: true, value: 0 },
      deltaX: { configurable: true, value: 120 },
      deltaY: { configurable: true, value: 10 },
    });

    fireEvent(table, event);

    expect(page.scrollTop).toBe(0);
    expect(event.defaultPrevented).toBe(false);
  });

  it('does not trap vertical wheel events at the page boundary', async () => {
    const compactColumns = columns(4);
    render(
      <div data-testid="page-scroll-host" style={{ overflowY: 'auto' }}>
        <PushDataTable
          tableId="push-wheel-boundary-test"
          ariaLabel="Wheel boundary table"
          data={[row(compactColumns.length)]}
          defaultColumns={compactColumns}
          getItemId={item => item.id}
          pagination={false}
        />
      </div>,
    );

    const page = screen.getByTestId('page-scroll-host');
    const table = await screen.findByRole('table', {
      name: 'Wheel boundary table',
    });
    defineElementMetric(page, 'scrollHeight', 1000);
    defineElementMetric(page, 'clientHeight', 400);
    Object.defineProperty(page, 'scrollTop', {
      configurable: true,
      value: 600,
      writable: true,
    });
    const event = createEvent.wheel(table, { cancelable: true });
    Object.defineProperties(event, {
      deltaMode: { configurable: true, value: 0 },
      deltaX: { configurable: true, value: 0 },
      deltaY: { configurable: true, value: 120 },
    });

    fireEvent(table, event);

    expect(page.scrollTop).toBe(600);
    expect(event.defaultPrevented).toBe(false);
  });
});
