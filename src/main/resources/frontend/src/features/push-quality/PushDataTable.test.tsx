import {
  cleanup,
  createEvent,
  fireEvent,
  render,
  screen,
  waitFor,
  within,
} from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { ColumnDef } from '../../components/table';
import { cspClassName } from '../../security/cspDynamicStyles';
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
  beforeEach(() => {
    const tooltipRoot = document.createElement('div');
    tooltipRoot.id = 'tooltip-root';
    document.body.appendChild(tooltipRoot);
  });

  afterEach(() => {
    cleanup();
    localStorage.clear();
    document.getElementById('tooltip-root')?.remove();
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
    expect(screen.queryByRole('group', { name: /Сортировка таблицы/ })).toBeNull();
  });

  it('adopts revised default visibility without resetting a saved column order', async () => {
    const revisedColumns = columns(3);
    localStorage.setItem(
      'table-settings-push-column-visibility-revision-test',
      JSON.stringify({
        columns: [
          { key: 'column-0', visible: false, order: 2 },
          { key: 'column-1', visible: true, order: 1 },
          { key: 'column-2', visible: true, order: 0 },
        ],
      }),
    );

    render(
      <PushDataTable
        tableId="push-column-visibility-revision-test"
        ariaLabel="Таблица с новой видимостью"
        data={[row(revisedColumns.length)]}
        defaultColumns={revisedColumns}
        columnVisibilityRevision={1}
        configurable
        getItemId={item => item.id}
        pagination={false}
      />,
    );

    const table = await screen.findByRole('table', {
      name: 'Таблица с новой видимостью',
    });
    expect(within(table).getAllByRole('columnheader')
      .map(header => header.textContent)).toEqual([
        'Колонка 2',
        'Колонка 1',
      ]);
    expect(screen.queryByRole('columnheader', {
      name: 'Колонка 3',
    })).toBeNull();
    expect(screen.getByRole('button', {
      name: 'Колонки: отображается 2 из 3',
    })).toBeTruthy();

    await waitFor(() => {
      const stored = JSON.parse(localStorage.getItem(
        'table-settings-push-column-visibility-revision-test',
      ) ?? '{}') as {
        columnVisibilityRevision?: number;
        columns?: Array<{ key: string; visible: boolean; order: number }>;
      };
      expect(stored.columnVisibilityRevision).toBe(1);
      expect(stored.columns).toEqual(expect.arrayContaining([
        expect.objectContaining({ key: 'column-0', visible: true, order: 2 }),
        expect.objectContaining({ key: 'column-1', visible: true, order: 1 }),
        expect.objectContaining({ key: 'column-2', visible: false, order: 0 }),
      ]));
    });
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
      name: /Показано 1-50 из 75/,
    })).toBeTruthy();
    const footer = document.querySelector<HTMLElement>(
      '[data-table-footer-placement="outside"]',
    );
    expect(footer).toBeTruthy();
    expect(footer?.parentElement?.matches('[data-storybook-scroll-area="true"]'))
      .toBe(false);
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
      name: /Показано 1-10 из 25/,
    })).toBeTruthy();
  });

  it('can render pagination in an external heading target', async () => {
    const compactColumns = columns(4);
    const paginationTarget = document.createElement('div');
    document.body.appendChild(paginationTarget);

    render(
      <PushDataTable
        tableId="push-external-pagination-test"
        ariaLabel="Таблица с пагинацией в заголовке"
        data={Array.from({ length: 25 }, (_, index) => ({
          id: `external-row-${index + 1}`,
          values: [`External row ${index + 1}`, '', '', ''],
        }))}
        defaultColumns={compactColumns}
        getItemId={item => item.id}
        pagination={{
          initialPageSize: 10,
          pageSizeOptions: [10, 25],
          showSummaryLabel: false,
        }}
        paginationTarget={paginationTarget}
      />,
    );

    const navigation = await within(paginationTarget).findByRole('navigation', {
      name: 'Навигация по страницам таблицы',
    });
    expect(paginationTarget.contains(navigation)).toBe(true);
    expect(navigation.textContent).toContain('1-10 из 25');
    paginationTarget.remove();
  });

  it('splits header row navigation from the selection summary below the table', async () => {
    const compactColumns = columns(4);
    const paginationTarget = document.createElement('div');
    document.body.appendChild(paginationTarget);
    const onSelectIds = vi.fn();

    render(
      <PushDataTable
        tableId="push-split-pagination-test"
        ariaLabel="Таблица с раздельной пагинацией"
        data={Array.from({ length: 25 }, (_, index) => ({
          id: `split-row-${index + 1}`,
          values: [`Split row ${index + 1}`, '', '', ''],
        }))}
        defaultColumns={compactColumns}
        getItemId={item => item.id}
        selectedIds={new Set(['split-row-1'])}
        onSelectIds={onSelectIds}
        pagination={{
          initialPageSize: 10,
          pageSizeOptions: [10, 25],
          showSummaryLabel: false,
          variant: 'numbered',
          placement: 'header',
          splitSummary: true,
        }}
        paginationTarget={paginationTarget}
      />,
    );

    const navigation = await within(paginationTarget).findByRole('navigation', {
      name: 'Навигация по страницам таблицы',
    });
    const table = screen.getByRole('table', {
      name: 'Таблица с раздельной пагинацией',
    });
    const selectionSummary = screen.getByRole('button', {
      name: 'Управление выбором: Выбрано 1 из 25',
    });

    expect(paginationTarget.textContent).toContain('1-10 из 25');
    expect(navigation.compareDocumentPosition(table)
      & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(table.compareDocumentPosition(selectionSummary)
      & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(within(paginationTarget).queryByText(/Выбрано 1 из 25/)).toBeNull();
    paginationTarget.remove();
  });

  it('supports an audit-style footer without exposing the selection summary', async () => {
    const compactColumns = columns(4);
    const paginationTarget = document.createElement('div');
    document.body.appendChild(paginationTarget);

    render(
      <PushDataTable
        tableId="push-audit-footer-pagination-test"
        ariaLabel="Таблица с аудитной пагинацией"
        data={Array.from({ length: 25 }, (_, index) => ({
          id: `audit-footer-row-${index + 1}`,
          values: [`Audit footer row ${index + 1}`, '', '', ''],
        }))}
        defaultColumns={compactColumns}
        getItemId={item => item.id}
        selectedIds={new Set(['audit-footer-row-1'])}
        pagination={{
          initialPageSize: 10,
          pageSizeOptions: [10, 25],
          showSummaryLabel: false,
          variant: 'numbered',
          placement: 'header',
          splitSummary: true,
          splitFooter: {
            variant: 'default',
            showNavigation: true,
            showSummaryLabel: true,
            showSelectionSummary: false,
          },
        }}
        paginationTarget={paginationTarget}
      />,
    );

    expect(paginationTarget.textContent).toContain('1-10 из 25');
    const footer = document.querySelector<HTMLElement>(
      '[data-table-pagination-variant="default"][data-table-pagination-placement="footer"]',
    );
    expect(footer).not.toBeNull();
    expect(footer?.textContent).toContain('Показано 1-10 из 25');
    expect(footer?.textContent).toContain('Страница 1 из 3');
    expect(footer?.textContent).not.toContain('Выбрано');
    expect(footer?.querySelector('[data-table-pagination-navigation="true"]'))
      .toBeTruthy();
    paginationTarget.remove();
  });

  it('restores a table-specific persisted page size', async () => {
    localStorage.setItem('push-table-page-size-test', '25');
    const compactColumns = columns(4);
    const rows = Array.from({ length: 30 }, (_, index) => ({
      id: `persisted-row-${index + 1}`,
      values: [`Persisted row ${index + 1}`, '', '', ''],
    }));

    render(
      <PushDataTable
        tableId="push-persisted-page-size-test"
        ariaLabel="Persisted table"
        data={rows}
        defaultColumns={compactColumns}
        getItemId={item => item.id}
        pagination={{
          initialPageSize: 10,
          pageSizeOptions: [10, 25],
          storageKey: 'push-table-page-size-test',
        }}
      />,
    );

    expect(await screen.findByText('Persisted row 25')).toBeTruthy();
    expect(screen.queryByText('Persisted row 26')).toBeNull();
    expect(screen.getByRole('button', {
      name: /Показано 1-25 из 30/,
    })).toBeTruthy();

    fireEvent.click(screen.getByRole('button', {
      name: /Показано 1-25 из 30/,
    }));
    fireEvent.click(screen.getByRole('menuitem', { name: '10 строк' }));
    expect(localStorage.getItem('push-table-page-size-test')).toBe('10');
    expect(screen.queryByText('Persisted row 11')).toBeNull();
  });

  it('sorts sortable columns locally when a table does not provide sort state', async () => {
    const sortableColumns: ColumnDef<Row>[] = [{
      key: 'name',
      label: 'Название',
      width: 'minmax(160px, 1fr)',
      sortable: true,
      visible: true,
      order: 0,
      render: item => item.values[0],
      sortValue: item => item.values[0],
    }];
    render(
      <PushDataTable
        tableId="push-local-sort-test"
        ariaLabel="Сортируемая таблица"
        data={[
          { id: 'b', values: ['Бета'] },
          { id: 'a', values: ['Альфа'] },
        ]}
        defaultColumns={sortableColumns}
        getItemId={item => item.id}
        pagination={false}
      />,
    );

    expect(await screen.findByRole('group', {
      name: 'Сортировка таблицы: не выбрана',
    })).toBeTruthy();
    fireEvent.click(screen.getByRole('button', {
      name: 'Столбец сортировки не выбран. Открыть список столбцов',
    }));
    fireEvent.click(screen.getByRole('menuitemradio', { name: 'Название' }));
    let rows = screen.getAllByRole('row').slice(1);
    expect(rows.map(item => item.textContent)).toEqual(['Альфа', 'Бета']);
    expect(screen.getByRole('group', {
      name: 'Сортировка таблицы: Название, по возрастанию',
    })).toBeTruthy();

    fireEvent.click(screen.getByRole('button', {
      name: 'Направление сортировки: по возрастанию. Изменить на по убыванию',
    }));
    rows = screen.getAllByRole('row').slice(1);
    expect(rows.map(item => item.textContent)).toEqual(['Бета', 'Альфа']);

    fireEvent.click(screen.getByRole('button', { name: 'Название' }));
    expect(screen.getByRole('group', {
      name: 'Сортировка таблицы: Название, по возрастанию',
    })).toBeTruthy();
  });

  it('sorts by a hidden column without displaying that column', async () => {
    const sortableColumns: ColumnDef<Row>[] = [
      {
        key: 'name',
        label: 'Название',
        width: 'minmax(160px, 1fr)',
        sortable: false,
        visible: true,
        order: 0,
        render: item => item.values[0],
      },
      {
        key: 'priority',
        label: 'Приоритет',
        width: '120px',
        sortable: true,
        visible: false,
        order: 1,
        sortValue: item => item.values[1],
      },
    ];
    render(
      <PushDataTable
        tableId="push-hidden-column-sort-test"
        ariaLabel="Сортировка по скрытой колонке"
        data={[
          { id: 'first', values: ['Первая строка', '2'] },
          { id: 'second', values: ['Вторая строка', '1'] },
        ]}
        defaultColumns={sortableColumns}
        getItemId={item => item.id}
        pagination={false}
      />,
    );

    expect(screen.queryByRole('columnheader', {
      name: 'Приоритет',
    })).toBeNull();
    fireEvent.click(await screen.findByRole('button', {
      name: 'Столбец сортировки не выбран. Открыть список столбцов',
    }));
    fireEvent.click(screen.getByRole('menuitemradio', {
      name: 'Приоритет',
    }));

    const rows = screen.getAllByRole('row').slice(1);
    expect(rows.map(item => item.textContent)).toEqual([
      'Вторая строка',
      'Первая строка',
    ]);
    expect(screen.queryByRole('columnheader', {
      name: 'Приоритет',
    })).toBeNull();
    expect(screen.getByRole('group', {
      name: 'Сортировка таблицы: Приоритет, по возрастанию',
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

  it('supports the source-table icon-only column settings trigger', async () => {
    const largeColumns = columns(
      PUSH_DATA_TABLE_CONFIGURABLE_COLUMN_THRESHOLD,
    );
    render(
      <PushDataTable
        tableId="push-icon-column-settings-test"
        ariaLabel="Таблица с иконкой настроек"
        data={[row(largeColumns.length)]}
        defaultColumns={largeColumns}
        getItemId={item => item.id}
        columnSettingsIconOnly
        stablePaginationHeight
        pagination={{ initialPageSize: 10, pageSizeOptions: [10, 20] }}
        toolbar={{ right: <button type="button">Обновить таблицу</button> }}
      />,
    );

    const settings = await screen.findByRole('button', {
      name: 'Настройка колонок: 9 из 10',
    });
    expect(settings.textContent).toBe('');
    expect(settings.querySelector('.lucide-columns3')).toBeTruthy();
    const table = screen.getByRole('table', {
      name: 'Таблица с иконкой настроек',
    });
    const scrollRoot = table.closest('[data-storybook-scroll-area="true"]');
    expect(scrollRoot).toBeTruthy();
  });

  it('routes vertical wheel navigation to the surrounding page', async () => {
    const compactColumns = columns(4);
    render(
      <div
        data-testid="page-scroll-host"
        className={cspClassName({ overflowY: 'auto' })}
      >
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

  it('scrolls grouped table overflow before routing the wheel to the page', async () => {
    const compactColumns = columns(4);
    render(
      <div
        data-testid="page-scroll-host"
        className={cspClassName({ overflowY: 'auto' })}
      >
        <PushDataTable
          tableId="push-grouped-wheel-test"
          ariaLabel="Таблица с группировкой"
          data={[row(compactColumns.length)]}
          defaultColumns={compactColumns}
          getItemId={item => item.id}
          pagination={false}
          grouping={{
            enabled: true,
            getGroupKey: () => 'group',
          }}
        />
      </div>,
    );

    const page = screen.getByTestId('page-scroll-host');
    const table = await screen.findByRole('table', {
      name: 'Таблица с группировкой',
    });
    table.classList.add(cspClassName({ overflowY: 'auto' }));
    defineElementMetric(page, 'scrollHeight', 1000);
    defineElementMetric(page, 'clientHeight', 400);
    Object.defineProperty(page, 'scrollTop', {
      configurable: true,
      value: 0,
      writable: true,
    });
    defineElementMetric(table, 'scrollHeight', 500);
    defineElementMetric(table, 'clientHeight', 300);
    Object.defineProperty(table, 'scrollTop', {
      configurable: true,
      value: 0,
      writable: true,
    });
    const tableEvent = createEvent.wheel(table, { cancelable: true });
    Object.defineProperties(tableEvent, {
      deltaMode: { configurable: true, value: 0 },
      deltaX: { configurable: true, value: 0 },
      deltaY: { configurable: true, value: 120 },
    });

    fireEvent(table, tableEvent);

    expect(table.scrollTop).toBe(120);
    expect(page.scrollTop).toBe(0);
    expect(tableEvent.defaultPrevented).toBe(true);

    table.scrollTop = 200;
    const pageEvent = createEvent.wheel(table, { cancelable: true });
    Object.defineProperties(pageEvent, {
      deltaMode: { configurable: true, value: 0 },
      deltaX: { configurable: true, value: 0 },
      deltaY: { configurable: true, value: 120 },
    });

    fireEvent(table, pageEvent);

    expect(table.scrollTop).toBe(200);
    expect(page.scrollTop).toBe(120);
    expect(pageEvent.defaultPrevented).toBe(true);
  });

  it('leaves horizontal wheel gestures to the table', async () => {
    const compactColumns = columns(4);
    render(
      <div
        data-testid="page-scroll-host"
        className={cspClassName({ overflowY: 'auto' })}
      >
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
      <div
        data-testid="page-scroll-host"
        className={cspClassName({ overflowY: 'auto' })}
      >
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
