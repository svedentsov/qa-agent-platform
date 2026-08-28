import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import {
  act,
  cleanup,
  fireEvent,
  render,
  screen,
  waitFor,
  within,
} from '@testing-library/react';
import React from 'react';
import {
  afterEach,
  beforeEach,
  describe,
  expect,
  it,
  vi,
} from 'vitest';
import * as pushApi from './api';
import * as pushDownloads from './pushQualityDownloads';
import {
  PushSourceRowsTable,
  pushSourceRowsPollInterval,
} from './PushSourceRowsTable';
import type {
  PushEvaluationRow,
  PushEvaluationRowsResponse,
} from './types';

const navigate = vi.hoisted(() => vi.fn());

vi.mock('../../hooks/useRouter', () => ({
  useRouter: () => ({ navigate }),
}));

vi.mock('./api', () => ({
  downloadPushAnnotatedExport: vi.fn(),
  downloadPushDocumentExport: vi.fn(),
  downloadPushEvaluatorResultsExport: vi.fn(),
  getPushDashboardJsonUrl: vi.fn((runId: string) => (
    `/api/v1/push-evaluations/${runId}/dashboard`
  )),
  getPushEvaluatorResultsSummary: vi.fn(async (runId: string) => ({
    runId,
    totalRows: 0,
    totalEvaluators: 0,
    items: [],
  })),
  getPushAllEvaluatorRows: vi.fn(async (
    runId: string,
    _filters: Record<string, string>,
    pageIndex: number,
    size: number,
  ) => ({
    runId,
    page: pageIndex,
    size,
    totalItems: 0,
    totalPages: 0,
    items: [],
  })),
  getPushEvaluationRows: vi.fn(),
  getPushHumanSummaryUrl: vi.fn((runId: string) => (
    `/api/v1/push-evaluations/${runId}/export/summary`
  )),
  getPushRowDetail: vi.fn(),
  getTokenCosts: vi.fn(async () => ({
    inputCostPer1k: 0.001,
    outputCostPer1k: 0.003,
  })),
}));

vi.mock('./pushQualityDownloads', () => ({
  savePushDownload: vi.fn(),
}));

vi.mock('./PushAllEvaluatorResultsTable', () => ({
  PushAllEvaluatorResultsTable: () => null,
}));

const RUN_A = '69000000-0000-0000-0000-000000000001';
const RUN_B = '69000000-0000-0000-0000-000000000002';

const row = (index: number): PushEvaluationRow => {
  const suffix = (index + 1).toString(16).padStart(12, '0');
  const rowId = `69000000-0000-0000-0001-${suffix}`;
  const evaluationId = `69000000-0000-0000-0002-${suffix}`;
  return {
    rowId,
    rowNumber: index + 1,
    systemVerdict: 'REVIEW',
    effectiveVerdict: 'REVIEW',
    qualityScore: 75,
    maxSeverity: 'HIGH',
    requiresHumanReview: true,
    clusterId: null,
    clusterSize: 0,
    semanticNearDuplicate: false,
    semanticState: 'RUNNING',
    reviewState: 'PENDING',
    sourceState: 'AVAILABLE',
    contentVisibility: 'FULL',
    id: `Пользователь-${(index + 1)
      .toString(16).padStart(8, '0').toUpperCase()}`,
    content: {
      title: `Title ${index + 1}`,
      description: `Description ${index + 1}`,
    },
    rowVersion: 1,
    reviewVersion: 0,
    initialRowEvaluationId: evaluationId,
    latestRowEvaluationId: evaluationId,
    latestRevisionNumber: 1,
    latestRevisionStatus: 'EVALUATING',
    inputTokens: 1_200,
    outputTokens: 300,
    processingDurationMillis: 65_000,
    completedChecks: 13,
    totalChecks: 51,
    updatedAt: '2026-08-02T00:00:00Z',
    detailUrl: `/api/v1/push-evaluations/${RUN_A}/rows/${rowId}`,
  };
};

const page = (
  runId: string,
  size: number,
  totalItems = size,
  pageIndex = 0,
): PushEvaluationRowsResponse => ({
  runId,
  page: pageIndex,
  size,
  totalItems,
  totalPages: Math.ceil(totalItems / size),
  runDecisionVersion: 1,
  reviewCutoff: '2026-08-02T00:00:00Z',
  dataWatermark: '2026-08-02T00:00:00Z',
  filtersFingerprint: 'a'.repeat(64),
  appliedFilters: {},
  snapshotTokenHashReference: 'b'.repeat(64),
  isCurrent: true,
  items: Array.from(
    { length: Math.min(size, totalItems) },
    (_, index) => row((pageIndex * size) + index),
  ),
});

const queryClient = () => new QueryClient({
  defaultOptions: {
    queries: {
      retry: false,
      gcTime: Infinity,
    },
  },
});

const table = (
  client: QueryClient,
  runId: string,
  live: boolean,
  expectedTotalChecks?: number,
) => (
  <QueryClientProvider client={client}>
    <PushSourceRowsTable
      runId={runId}
      live={live}
      sourceState="AVAILABLE"
      expectedTotalChecks={expectedTotalChecks}
      snapshotToken={live ? undefined : `snapshot-${runId}`}
    />
  </QueryClientProvider>
);

const setVisibility = (value: DocumentVisibilityState) => {
  Object.defineProperty(document, 'visibilityState', {
    configurable: true,
    value,
  });
  document.dispatchEvent(new Event('visibilitychange'));
};

describe('PushSourceRowsTable request budget', () => {
  beforeEach(() => {
    window.history.replaceState(
      {},
      '',
      '/ai-agent-testing/push-quality/run?projectId=project-1',
    );
    localStorage.removeItem('table-settings-push-quality-source-rows-v5');
    localStorage.removeItem('push-quality-source-rows-page-size');
    setVisibility('visible');
  });

  afterEach(() => {
    cleanup();
    document.getElementById('tooltip-root')?.remove();
    vi.useRealTimers();
    vi.clearAllMocks();
    setVisibility('visible');
  });

  it('loads a 10-row page by default with one rows request and no detail requests', async () => {
    vi.mocked(pushApi.getPushEvaluationRows).mockImplementation(
      async (runId, _filters, _page, size) => page(runId, size, 200),
    );
    const client = queryClient();
    render(table(client, RUN_A, false));

    const rowLink = await screen.findByRole('link', {
      name: 'Title 1',
    });
    expect(rowLink.getAttribute('href')).toBe(
      `/ai-agent-testing/push-quality/${RUN_A}/rows/${row(0).rowId}`
      + '/next?projectId=project-1',
    );

    const pageSizeButton = await screen.findByRole('button', {
      name: 'Изменить количество отображаемых строк: 1-10 из 200',
    });
    const pagination = screen.getByRole('navigation', {
      name: 'Навигация по страницам таблицы',
    });
    const sourceRowsTable = screen.getByRole('table', {
      name: 'Строки загруженного файла',
    });
    expect(pagination.compareDocumentPosition(sourceRowsTable)
      & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(screen.getByText('1-10 из 200')).toBeTruthy();
    expect(screen.getByRole('button', { name: 'Страница 1' })
      .getAttribute('aria-current')).toBe('page');
    fireEvent.click(pageSizeButton);
    expect(screen.getByRole('menuitem', { name: 'Все строки' })).toBeTruthy();
    expect(screen.getByRole('menuitem', { name: '10 строк' })).toBeTruthy();
    expect(pushApi.getPushEvaluationRows).toHaveBeenCalledTimes(1);
    expect(pushApi.getPushEvaluationRows).toHaveBeenCalledWith(
      RUN_A,
      {},
      0,
      10,
      `snapshot-${RUN_A}`,
      false,
    );
    expect(sourceRowsTable.textContent).toContain('10');
    expect(screen.queryByText('11')).toBeNull();
    expect(pushApi.getPushRowDetail).not.toHaveBeenCalled();
    expect(screen.getAllByText('75.00').every(element => (
      element.closest('a') == null
    ))).toBe(true);
    expect(screen.getAllByText('1.500K')).toHaveLength(10);
    expect(screen.getAllByText('00:01:05')).toHaveLength(10);
    const processingBadge = screen.getAllByText('Выполняется')[0].closest(
      '[data-table-status-badge="true"]',
    ) as HTMLElement;
    expect(processingBadge.getAttribute('data-status')).toBe('PARTIAL');
    expect(processingBadge.getAttribute('data-tone')).toBe('warning');

    fireEvent.click(screen.getByRole('menuitem', { name: '20 строк' }));
    await waitFor(() => expect(pushApi.getPushEvaluationRows)
      .toHaveBeenLastCalledWith(
        RUN_A,
        {},
        0,
        20,
        `snapshot-${RUN_A}`,
        false,
      ));
    expect(localStorage.getItem('push-quality-source-rows-page-size'))
      .toBe('20');
  });

  it('sorts the loaded source rows by a column heading', async () => {
    const response = page(RUN_A, 2);
    response.items[0].content = {
      ...response.items[0].content!,
      title: 'Бета',
    };
    response.items[1].content = {
      ...response.items[1].content!,
      title: 'Альфа',
    };
    vi.mocked(pushApi.getPushEvaluationRows).mockResolvedValue(response);

    render(table(queryClient(), RUN_A, false));

    const titleSort = await screen.findByRole('button', { name: 'Заголовок пуша' });
    fireEvent.click(titleSort);
    expect(screen.getByRole('group', {
      name: 'Сортировка: Заголовок пуша, по возрастанию',
    }).textContent).toContain('Заголовок пуша');
    let dataRows = screen.getAllByRole('row').slice(1);
    expect(dataRows.map(item => item.textContent).join('|').indexOf('Альфа'))
      .toBeLessThan(dataRows.map(item => item.textContent).join('|').indexOf('Бета'));

    fireEvent.click(titleSort);
    expect(screen.getByRole('group', {
      name: 'Сортировка: Заголовок пуша, по убыванию',
    })).toBeTruthy();
    dataRows = screen.getAllByRole('row').slice(1);
    expect(dataRows.map(item => item.textContent).join('|').indexOf('Бета'))
      .toBeLessThan(dataRows.map(item => item.textContent).join('|').indexOf('Альфа'));
  });

  it('selects a sort column from the label and toggles direction from the arrow', async () => {
    const response = page(RUN_A, 3);
    response.items[0].qualityScore = 90;
    response.items[1].qualityScore = 10;
    response.items[2].qualityScore = null;
    vi.mocked(pushApi.getPushEvaluationRows).mockResolvedValue(response);
    const tooltipRoot = document.createElement('div');
    tooltipRoot.id = 'tooltip-root';
    document.body.appendChild(tooltipRoot);

    render(table(queryClient(), RUN_A, false));

    const sourceRowsTable = await screen.findByRole('table', {
      name: 'Строки загруженного файла',
    });
    const sourceRowsSection = sourceRowsTable.closest('section') as HTMLElement;
    const sourceRows = within(sourceRowsSection);

    const initialTrigger = sourceRows.getByRole('button', {
      name: 'Столбец сортировки: Номер строки. Открыть список столбцов',
    });
    expect(initialTrigger.textContent).toContain('Номер строки');
    expect(sourceRows.getByRole('group', {
      name: 'Сортировка: Номер строки, по возрастанию',
    })).toBeTruthy();
    fireEvent.click(initialTrigger);

    expect(screen.getByRole('menuitemradio', { name: 'Номер строки' })
      .getAttribute('aria-checked')).toBe('true');
    fireEvent.click(screen.getByRole('menuitemradio', { name: 'Оценка' }));

    expect(screen.queryByRole('menu', { name: 'Выбор столбца сортировки' }))
      .toBeNull();
    expect(sourceRows.getByRole('group', {
      name: 'Сортировка: Оценка, по возрастанию',
    }).textContent).toContain('Оценка');
    let dataRows = within(sourceRowsTable).getAllByRole('row').slice(1);
    expect(dataRows.map(rowItem => rowItem.textContent)).toEqual(expect.arrayContaining([
      expect.stringContaining('10.00'),
      expect.stringContaining('90.00'),
      expect.stringContaining('N/A'),
    ]));
    expect(dataRows[0].textContent).toContain('N/A');
    expect(dataRows[1].textContent).toContain('10.00');

    fireEvent.click(sourceRows.getByRole('button', {
      name: 'Направление сортировки: по возрастанию. Изменить на по убыванию',
    }));
    expect(screen.queryByRole('menu', { name: 'Выбор столбца сортировки' }))
      .toBeNull();
    expect(sourceRows.getByRole('group', {
      name: 'Сортировка: Оценка, по убыванию',
    })).toBeTruthy();
    dataRows = within(sourceRowsTable).getAllByRole('row').slice(1);
    expect(dataRows[0].textContent).toContain('90.00');
    expect(dataRows.at(-1)?.textContent).toContain('N/A');

    const updatedTrigger = sourceRows.getByRole('button', {
      name: 'Столбец сортировки: Оценка. Открыть список столбцов',
    });
    fireEvent.click(updatedTrigger);
    expect(screen.getByRole('menu', { name: 'Выбор столбца сортировки' }))
      .toBeTruthy();
    fireEvent.mouseDown(updatedTrigger);
    fireEvent.click(updatedTrigger);
    expect(screen.queryByRole('menu', { name: 'Выбор столбца сортировки' }))
      .toBeNull();
  });

  it('sorts row numbers numerically from the number column', async () => {
    const response = page(RUN_A, 3);
    response.items = [row(9), row(1), row(0)];
    vi.mocked(pushApi.getPushEvaluationRows).mockResolvedValue(response);

    render(table(queryClient(), RUN_A, false));

    await screen.findByRole('group', {
      name: 'Сортировка: Номер строки, по возрастанию',
    });
    const sourceRowsTable = screen.getByRole('table', {
      name: 'Строки загруженного файла',
    });
    const sourceRowsSection = sourceRowsTable.closest('section') as HTMLElement;
    let dataRows = within(sourceRowsTable).getAllByRole('row').slice(1);
    expect(dataRows.map(item => (
      item.querySelector('[data-column-key="title"]')?.textContent
    )))
      .toEqual(['Title 1', 'Title 2', 'Title 10']);

    fireEvent.click(within(sourceRowsSection).getByRole('button', {
      name: 'Направление сортировки: по возрастанию. Изменить на по убыванию',
    }));
    dataRows = within(sourceRowsTable).getAllByRole('row').slice(1);
    expect(dataRows.map(item => (
      item.querySelector('[data-column-key="title"]')?.textContent
    )))
      .toEqual(['Title 10', 'Title 2', 'Title 1']);
  });

  it('loads and sorts the complete result set instead of the current page', async () => {
    const allRows = Array.from({ length: 25 }, (_, index) => row(index));
    allRows.forEach((item, index) => {
      item.content = {
        ...item.content!,
        title: `Title ${String(25 - index).padStart(2, '0')}`,
      };
    });
    vi.mocked(pushApi.getPushEvaluationRows).mockImplementation(
      async (runId, _filters, requestedPage, size) => {
        if (size === 200) {
          return {
            ...page(runId, size, allRows.length),
            items: allRows,
          };
        }
        return {
          ...page(runId, size, allRows.length, requestedPage),
          items: allRows.slice(requestedPage * size, (requestedPage + 1) * size),
        };
      },
    );

    render(table(queryClient(), RUN_A, false));
    await screen.findByText('Title 25');

    fireEvent.click(await screen.findByRole('button', { name: 'Заголовок пуша' }));

    await waitFor(() => expect(pushApi.getPushEvaluationRows)
      .toHaveBeenCalledWith(
        RUN_A,
        {},
        0,
        200,
        `snapshot-${RUN_A}`,
        false,
      ));
    await screen.findByText('Title 01');
    const dataRows = within(screen.getByRole('table', {
      name: 'Строки загруженного файла',
    })).getAllByRole('row').slice(1);
    expect(dataRows[0].textContent).toContain('Title 01');
    expect(dataRows.at(-1)?.textContent).toContain('Title 10');
    expect(screen.getByRole('button', { name: 'Страница 1' })
      .getAttribute('aria-current')).toBe('page');
  });

  it('keeps the selected source page when sorting the complete result set', async () => {
    const allRows = Array.from({ length: 25 }, (_, index) => row(index));
    allRows.forEach((item, index) => {
      item.content = {
        ...item.content!,
        title: `Title ${String(25 - index).padStart(2, '0')}`,
      };
    });
    vi.mocked(pushApi.getPushEvaluationRows).mockImplementation(
      async (runId, _filters, requestedPage, size) => {
        if (size === 200) {
          return {
            ...page(runId, size, allRows.length),
            items: allRows,
          };
        }
        return {
          ...page(runId, size, allRows.length, requestedPage),
          items: allRows.slice(requestedPage * size, (requestedPage + 1) * size),
        };
      },
    );

    render(table(queryClient(), RUN_A, false));
    await screen.findByText('Title 25');

    fireEvent.click(screen.getByRole('button', {
      name: 'Перейти на следующую страницу',
    }));
    await screen.findByText('Title 15');

    fireEvent.click(screen.getByRole('button', { name: 'Заголовок пуша' }));
    await waitFor(() => expect(pushApi.getPushEvaluationRows).toHaveBeenCalledWith(
      RUN_A,
      {},
      0,
      200,
      `snapshot-${RUN_A}`,
      false,
    ));

    expect(screen.getByRole('button', { name: 'Страница 2' })
      .getAttribute('aria-current')).toBe('page');
    expect(await screen.findByText('Title 14')).toBeTruthy();
  });

  it('navigates only from the title link, not from other row cells', async () => {
    vi.mocked(pushApi.getPushEvaluationRows).mockResolvedValue(page(RUN_A, 1, 1));

    render(table(queryClient(), RUN_A, false));

    const titleLink = await screen.findByRole('link', {
      name: 'Title 1',
    });
    expect(titleLink.getAttribute('href')).toContain(
      `/ai-agent-testing/push-quality/${RUN_A}/rows/`,
    );
    fireEvent.click(screen.getByText('Description 1'));
    expect(navigate).not.toHaveBeenCalled();
  });

  it('keeps the table mounted while the next page is loading', async () => {
    let finishNextPage: ((value: PushEvaluationRowsResponse) => void) | null = null;
    vi.mocked(pushApi.getPushEvaluationRows).mockImplementation(
      async (_runId, _filters, requestedPage, size) => {
        if (requestedPage === 0) return page(RUN_A, size, 30);
        return new Promise((resolve) => {
          finishNextPage = resolve;
        });
      },
    );

    render(table(queryClient(), RUN_A, false));

    expect(await screen.findByText('Title 1')).toBeTruthy();
    const tableElement = screen.getByRole('table', {
      name: 'Строки загруженного файла',
    });

    fireEvent.click(screen.getByRole('button', {
      name: 'Перейти на следующую страницу',
    }));

    await waitFor(() => expect(pushApi.getPushEvaluationRows)
      .toHaveBeenLastCalledWith(
        RUN_A,
        {},
        1,
        10,
        `snapshot-${RUN_A}`,
        false,
      ));
    expect(screen.getByText('Title 1')).toBeTruthy();
    expect(screen.getByRole('table', {
      name: 'Строки загруженного файла',
    })).toBe(tableElement);
    expect(screen.getByRole('button', { name: 'Страница 1' })
      .getAttribute('aria-current')).toBe('page');

    await act(async () => {
      finishNextPage?.(page(RUN_A, 10, 30, 1));
      await Promise.resolve();
    });

    expect(await screen.findByText('Title 11')).toBeTruthy();
    expect(screen.queryByText('Title 1')).toBeNull();
    expect(screen.getByRole('button', { name: 'Страница 2' })
      .getAttribute('aria-current')).toBe('page');
    expect(screen.getByRole('table', {
      name: 'Строки загруженного файла',
    })).toBe(tableElement);
  });

  it('uses the shared table search and sends selected filters to the rows API', async () => {
    vi.mocked(pushApi.getPushEvaluationRows).mockImplementation(
      async (runId) => page(runId, 2, 2),
    );
    const client = queryClient();
    render(table(client, RUN_A, false));

    expect(await screen.findByText('Description 1')).toBeTruthy();
    expect(screen.getByText('Description 2')).toBeTruthy();

    fireEvent.click(screen.getByRole('button', {
      name: 'Настройка колонок: 13 из 23',
    }));
    const recipientVisibility = screen.getByRole('checkbox', {
      name: 'Пользователь',
    }) as HTMLInputElement;
    expect(recipientVisibility.checked).toBe(false);
    fireEvent.click(recipientVisibility);
    fireEvent.click(screen.getByRole('button', {
      name: 'Закрыть настройки колонок',
    }));

    fireEvent.click(screen.getByRole('button', {
      name: 'Показать кандидатов Пользователь-00000002',
    }));
    expect((screen.getByRole('searchbox', {
      name: 'Поиск по строкам',
    }) as HTMLInputElement).value).toBe('Пользователь-00000002');
    expect(screen.queryByText('Description 1')).toBeNull();
    expect(screen.getByText('Description 2')).toBeTruthy();

    fireEvent.change(screen.getByRole('searchbox', {
      name: 'Поиск по строкам',
    }), { target: { value: 'Description 2' } });

    expect(screen.queryByText('Description 1')).toBeNull();
    expect(screen.getByText('Description 2')).toBeTruthy();

    vi.mocked(pushApi.getPushEvaluationRows).mockClear();
    fireEvent.click(screen.getByRole('button', { name: 'Фильтры строк' }));
    fireEvent.click(screen.getByRole('button', { name: 'Нужна проверка' }));

    await waitFor(() => expect(pushApi.getPushEvaluationRows)
      .toHaveBeenCalledTimes(1));
    expect(pushApi.getPushEvaluationRows).toHaveBeenCalledWith(
      RUN_A,
      { effectiveVerdict: 'REVIEW' },
      0,
      200,
      `snapshot-${RUN_A}`,
      false,
    );
  });

  it('finds source rows outside the currently visible server page', async () => {
    const allRows = Array.from({ length: 25 }, (_, index) => row(index));
    vi.mocked(pushApi.getPushEvaluationRows).mockImplementation(
      async (runId, _filters, requestedPage, size) => {
        if (size === 200) {
          return {
            ...page(runId, size, allRows.length),
            items: allRows,
          };
        }
        return {
          ...page(runId, size, allRows.length, requestedPage),
          items: allRows.slice(requestedPage * size, (requestedPage + 1) * size),
        };
      },
    );

    render(table(queryClient(), RUN_A, false));
    expect(await screen.findByText('Description 1')).toBeTruthy();

    fireEvent.click(screen.getByRole('button', {
      name: 'Перейти на следующую страницу',
    }));
    expect(await screen.findByText('Description 11')).toBeTruthy();

    fireEvent.change(screen.getByRole('searchbox', {
      name: 'Поиск по строкам',
    }), { target: { value: 'Description 25' } });

    await waitFor(() => expect(pushApi.getPushEvaluationRows).toHaveBeenCalledWith(
      RUN_A,
      {},
      0,
      200,
      `snapshot-${RUN_A}`,
      false,
    ));
    expect(await screen.findByText('Description 25')).toBeTruthy();
    expect(screen.queryByText('Description 11')).toBeNull();
    expect(screen.getByRole('button', {
      name: 'Изменить количество отображаемых строк: 1-1 из 1',
    })).toBeTruthy();
  });

  it('keeps original source values visible while evaluation status is pending', async () => {
    const pendingRow: PushEvaluationRow = {
      ...row(0),
      id: 'user-42',
      content: {
        title: 'Исходный заголовок',
        description: 'Исходное содержимое пуша',
      },
      systemVerdict: null,
      effectiveVerdict: null,
      qualityScore: null,
      maxSeverity: null,
      initialRowEvaluationId: null,
      latestRowEvaluationId: null,
      latestRevisionNumber: null,
      latestRevisionStatus: null,
      inputTokens: 0,
      outputTokens: 0,
      processingDurationMillis: 0,
      completedChecks: 0,
      totalChecks: 51,
    };
    vi.mocked(pushApi.getPushEvaluationRows).mockResolvedValue({
      ...page(RUN_A, 1, 1),
      items: [pendingRow],
    });

    render(table(queryClient(), RUN_A, true));

    expect(await screen.findByText('Исходный заголовок')).toBeTruthy();
    expect(screen.getByText('Исходное содержимое пуша')).toBeTruthy();
    expect(screen.queryByText('user-42')).toBeNull();
    expect(screen.getByText('Ещё не обработано')).toBeTruthy();
    expect(screen.getAllByText('Ещё не обработано')).toHaveLength(1);
    expect(screen.getByText('0/51')).toBeTruthy();
    expect(screen.getByText('00:00:00')).toBeTruthy();

    expect(screen.getByText('Исходный заголовок').closest('a')).toBeNull();
    expect(screen.getAllByText('N/A').every((element) => (
      element.closest('a') == null
    ))).toBe(true);
    fireEvent.click(screen.getByText('Исходное содержимое пуша'));
    expect(navigate).not.toHaveBeenCalled();

    fireEvent.contextMenu(screen.getByText('Исходное содержимое пуша'));
    expect(screen.queryByRole('menuitem', { name: 'Открыть строку' })).toBeNull();
  });

  it('degrades safely while the frontend is newer than the row API', async () => {
    const legacyRow = {
      ...row(0),
      inputTokens: undefined,
      outputTokens: undefined,
      processingDurationMillis: undefined,
      completedChecks: undefined,
      totalChecks: undefined,
      latestRevisionStatus: 'COMPLETED',
    } as unknown as PushEvaluationRow;
    vi.mocked(pushApi.getPushEvaluationRows).mockResolvedValue({
      ...page(RUN_A, 1, 1),
      items: [legacyRow],
    });

    render(table(queryClient(), RUN_A, true, 51));

    expect(await screen.findByText('51/51')).toBeTruthy();
    expect(screen.getAllByText('—').length).toBeGreaterThanOrEqual(2);
    expect(screen.queryByText(/undefined|NaN/)).toBeNull();
  });

  it('combines exports behind a compact context-menu styled trigger', async () => {
    vi.mocked(pushApi.getPushEvaluationRows).mockImplementation(
      async (runId, _filters, _page, size) => page(runId, size, 1),
    );
    const csvBlob = new Blob(['result'], { type: 'text/csv' });
    vi.mocked(pushApi.downloadPushAnnotatedExport).mockResolvedValue({
      blob: csvBlob,
      filename: 'results.csv',
    });
    const detailedCsvBlob = new Blob(['detailed'], { type: 'text/csv' });
    vi.mocked(pushApi.downloadPushEvaluatorResultsExport).mockResolvedValue({
      blob: detailedCsvBlob,
      filename: 'evaluator-results.csv',
    });
    const client = queryClient();
    const tooltipRoot = document.createElement('div');
    tooltipRoot.id = 'tooltip-root';
    document.body.appendChild(tooltipRoot);
    render(table(client, RUN_A, false));

    expect(await screen.findByText('Title 1')).toBeTruthy();

    const exportButton = screen.getByRole('button', {
      name: 'Экспорт строк файла',
    });
    expect(exportButton.textContent).toBe('');
    expect(exportButton.getAttribute('aria-haspopup')).toBe('menu');
    expect(exportButton.querySelectorAll('svg')).toHaveLength(1);
    const tooltip = screen.getAllByRole('tooltip', { hidden: true })
      .find((element) => element.textContent === 'Экспорт строк файла');
    expect(tooltip).toBeTruthy();
    fireEvent.mouseEnter(exportButton.parentElement?.parentElement ?? exportButton);
    expect(tooltip?.getAttribute('aria-hidden')).toBe('false');
    fireEvent.mouseLeave(exportButton.parentElement?.parentElement ?? exportButton);
    fireEvent.click(exportButton);
    expect(screen.getByRole('menu')).toBeTruthy();
    expect(screen.getByRole('menuitem', { name: 'CSV по строкам' }))
      .toBeTruthy();
    expect(screen.getByRole('menuitem', {
      name: 'Подробный CSV по проверкам',
    }))
      .toBeTruthy();
    expect(screen.getByRole('menuitem', { name: 'JSON оценки' }))
      .toBeTruthy();
    expect(screen.getByRole('menuitem', { name: 'Текстовый отчёт' }))
      .toBeTruthy();
    const pageUrlBeforeDownload = window.location.href;
    fireEvent.click(screen.getByRole('menuitem', {
      name: 'CSV по строкам',
    }));
    await waitFor(() => expect(
      pushApi.downloadPushAnnotatedExport,
    ).toHaveBeenCalledWith(RUN_A, {}, `snapshot-${RUN_A}`));
    expect(pushDownloads.savePushDownload).toHaveBeenCalledWith(
      csvBlob,
      'results.csv',
    );
    fireEvent.click(exportButton);
    fireEvent.click(screen.getByRole('menuitem', {
      name: 'Подробный CSV по проверкам',
    }));
    await waitFor(() => expect(
      pushApi.downloadPushEvaluatorResultsExport,
    ).toHaveBeenCalledWith(RUN_A, {}, `snapshot-${RUN_A}`));
    expect(pushDownloads.savePushDownload).toHaveBeenCalledWith(
      detailedCsvBlob,
      'evaluator-results.csv',
    );
    expect(window.location.href).toBe(pageUrlBeforeDownload);
    expect(screen.queryByRole('button', { name: 'Скачать CSV строк файла' }))
      .toBeNull();
    expect(screen.queryByRole('button', {
      name: 'Скачать план исправлений',
    })).toBeNull();

    const columnSettings = await screen.findByRole('button', {
      name: 'Настройка колонок: 13 из 23',
    });
    expect(columnSettings.querySelector('.lucide-columns3')).toBeTruthy();
    const sourceRowsTable = screen.getByRole('table', {
      name: 'Строки загруженного файла',
    });
    expect(within(sourceRowsTable).queryByRole('columnheader', {
      name: 'Строка',
    })).toBeNull();
    expect(within(sourceRowsTable).queryByRole('columnheader', {
      name: 'Пользователь',
    })).toBeNull();
    const titleHeader = within(sourceRowsTable).getByRole('columnheader', {
      name: 'Заголовок пуша',
    });
    expect(titleHeader.querySelector('button')).toBeTruthy();
    expect(titleHeader.querySelector('svg')).toBeNull();
    const sourceRowsHeader = titleHeader.closest('[role="row"]') as HTMLElement;
    const sourceRowsGrid = getComputedStyle(sourceRowsHeader).gridTemplateColumns;
    expect(sourceRowsGrid.startsWith('32px minmax(144px, 1fr) ')).toBe(true);
    expect(sourceRowsGrid).toContain(
      '32px minmax(144px, 1fr) minmax(192px, 1fr) '
      + 'minmax(176px, 1fr) minmax(192px, 1fr) '
      + '56px 82px minmax(80px, 1fr) '
      + 'minmax(96px, 1fr) minmax(88px, 1fr) minmax(72px, 1fr) '
      + 'minmax(72px, 1fr) minmax(56px, 1fr) minmax(96px, 1fr)',
    );
    expect(within(sourceRowsTable).getAllByRole('columnheader').every(
      header => header.querySelector('svg') == null,
    )).toBe(true);
    for (const label of ['Статус', 'Вердикт', 'Оценка']) {
      expect(within(sourceRowsTable).getByRole('columnheader', {
        name: label,
      })).toBeTruthy();
    }

    fireEvent.click(columnSettings);
    const rowNumberVisibility = screen.getByRole('checkbox', {
      name: 'Номер строки',
    }) as HTMLInputElement;
    const recipientVisibility = screen.getByRole('checkbox', {
      name: 'Пользователь',
    }) as HTMLInputElement;
    expect(rowNumberVisibility.checked).toBe(false);
    expect(recipientVisibility.checked).toBe(false);
    fireEvent.click(rowNumberVisibility);
    fireEvent.click(recipientVisibility);
    fireEvent.click(screen.getByRole('button', {
      name: 'Закрыть настройки колонок',
    }));
    expect(within(sourceRowsTable).getByRole('columnheader', {
      name: 'Строка',
    })).toBeTruthy();
    expect(within(sourceRowsTable).getByRole('columnheader', {
      name: 'Пользователь',
    })).toBeTruthy();
  });

  it('keeps rows and toolbar stable during an automatic background refresh', async () => {
    vi.useFakeTimers();
    let finishRefresh: ((value: PushEvaluationRowsResponse) => void) | null = null;
    vi.mocked(pushApi.getPushEvaluationRows)
      .mockResolvedValueOnce(page(RUN_A, 20, 20))
      .mockImplementationOnce(() => new Promise((resolve) => {
        finishRefresh = resolve;
      }));

    render(table(queryClient(), RUN_A, true));
    await act(async () => {
      await vi.advanceTimersByTimeAsync(0);
    });
    expect(screen.getByText('Title 1')).toBeTruthy();

    await act(async () => {
      await vi.advanceTimersByTimeAsync(2_000);
    });

    expect(screen.getByText('Title 1')).toBeTruthy();
    expect(screen.getByRole('searchbox', {
      name: 'Поиск по строкам',
    })).toBeTruthy();
    expect(screen.getByRole('button', {
      name: 'Экспорт строк файла',
    })).toBeTruthy();
    expect(screen.queryByText('Обновление строк')).toBeNull();
    expect(screen.getByRole('button', {
      name: 'Обновить строки файла',
    }).querySelector('svg')).toBeTruthy();

    await act(async () => {
      finishRefresh?.(page(RUN_A, 20, 20));
      await Promise.resolve();
    });
  });

  it('owns one visibility-aware poll and drops old scope and terminal timers', async () => {
    vi.useFakeTimers();
    vi.mocked(pushApi.getPushEvaluationRows).mockImplementation(
      async (runId, _filters, _page, size) => page(runId, size, 1),
    );
    const client = queryClient();
    const view = render(table(client, RUN_A, true));

    await act(async () => {
      await vi.advanceTimersByTimeAsync(0);
    });
    expect(pushApi.getPushEvaluationRows).toHaveBeenCalledTimes(1);
    expect(pushApi.getPushRowDetail).not.toHaveBeenCalled();

    vi.mocked(pushApi.getPushEvaluationRows).mockClear();
    await act(async () => {
      await vi.advanceTimersByTimeAsync(2_000);
    });
    expect(pushApi.getPushEvaluationRows).toHaveBeenCalledTimes(1);
    expect(pushApi.getPushRowDetail).not.toHaveBeenCalled();

    await act(async () => setVisibility('hidden'));
    vi.mocked(pushApi.getPushEvaluationRows).mockClear();
    await act(async () => {
      await vi.advanceTimersByTimeAsync(14_999);
    });
    expect(pushApi.getPushEvaluationRows).not.toHaveBeenCalled();
    await act(async () => {
      await vi.advanceTimersByTimeAsync(1);
    });
    expect(pushApi.getPushEvaluationRows).toHaveBeenCalledTimes(1);

    await act(async () => setVisibility('visible'));
    vi.mocked(pushApi.getPushEvaluationRows).mockClear();
    view.rerender(table(client, RUN_B, true));
    await act(async () => {
      await vi.advanceTimersByTimeAsync(0);
    });
    expect(pushApi.getPushEvaluationRows).toHaveBeenCalledTimes(1);
    expect(pushApi.getPushEvaluationRows).toHaveBeenLastCalledWith(
      RUN_B,
      {},
      0,
      10,
      undefined,
      true,
    );

    vi.mocked(pushApi.getPushEvaluationRows).mockClear();
    await act(async () => {
      await vi.advanceTimersByTimeAsync(2_000);
    });
    expect(pushApi.getPushEvaluationRows).toHaveBeenCalledTimes(1);
    expect(vi.mocked(pushApi.getPushEvaluationRows).mock.calls
      .every(call => call[0] === RUN_B)).toBe(true);

    vi.mocked(pushApi.getPushEvaluationRows).mockClear();
    view.rerender(table(client, RUN_B, false));
    await act(async () => {
      await vi.advanceTimersByTimeAsync(0);
    });
    expect(pushApi.getPushEvaluationRows).toHaveBeenCalledTimes(1);
    expect(pushApi.getPushEvaluationRows).toHaveBeenLastCalledWith(
      RUN_B,
      {},
      0,
      10,
      `snapshot-${RUN_B}`,
      false,
    );
    vi.mocked(pushApi.getPushEvaluationRows).mockClear();
    await act(async () => {
      await vi.advanceTimersByTimeAsync(20_000);
    });
    expect(pushApi.getPushEvaluationRows).not.toHaveBeenCalled();
    expect(pushApi.getPushRowDetail).not.toHaveBeenCalled();
  });

  it('uses a 2s active interval, 15s hidden backoff, and no terminal interval', () => {
    expect(pushSourceRowsPollInterval(true, 'visible')).toBe(2_000);
    expect(pushSourceRowsPollInterval(true, 'hidden')).toBe(15_000);
    expect(pushSourceRowsPollInterval(false, 'visible')).toBe(false);
  });
});
