import {
  cleanup,
  createEvent,
  fireEvent,
  render,
  screen,
} from '@testing-library/react';
import { afterEach, describe, expect, it } from 'vitest';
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
        getItemId={item => item.id}
        pagination={false}
      />,
    );

    const table = await screen.findByRole('table', { name: 'Малая таблица' });
    expect(table.parentElement?.classList.contains('data-table-frame')).toBe(true);
    expect(screen.getAllByRole('columnheader')).toHaveLength(3);
    expect(screen.queryByRole('columnheader', { name: 'Колонка 4' })).toBeNull();
    expect(screen.queryByRole('button', { name: /Колонки:/ })).toBeNull();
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
