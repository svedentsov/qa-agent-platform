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
import type {
  PushQualityChecksFilterState,
  PushQualityResultsFilterState,
  PushQualitySourceRowsFilterState,
  PushQualityTableFilterError,
} from './pushQualityTableFilterUrl';

const navigate = vi.hoisted(() => vi.fn());

vi.mock('../../hooks/useRouter', () => ({
  useRouter: () => ({ navigate }),
}));

vi.mock('./api', () => ({
  createPushEvaluatorRerun: vi.fn(),
  downloadPushAnnotatedExport: vi.fn(),
  downloadPushDocumentExport: vi.fn(),
  downloadPushEvaluatorResultsExport: vi.fn(),
  getPushDashboardJsonUrl: vi.fn((runId: string) => (
    `/api/v1/push-evaluations/${runId}/dashboard`
  )),
  getPushEvaluatorResultsExportUrl: vi.fn((runId: string) => (
    `/api/v1/push-evaluations/${runId}/export?format=evaluator_results_csv`
  )),
  getPushEvaluatorResultsSummary: vi.fn(async (runId: string) => ({
    runId,
    totalRows: 0,
    totalEvaluators: 0,
    items: [],
  })),
  getPushEvaluatorRerun: vi.fn(),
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
  startPushUrlDownload: vi.fn(),
}));

vi.mock('./PushAllEvaluatorResultsTable', () => ({
  PushAllEvaluatorResultsTable: () => null,
}));

const RUN_A = '69000000-0000-0000-0000-000000000001';
const RUN_B = '69000000-0000-0000-0000-000000000002';
const EMPTY_CHECKS_FILTER_STATE: PushQualityChecksFilterState = {
  status: null,
  group: null,
  evaluatorCode: null,
};
const EMPTY_RESULTS_FILTER_STATE: PushQualityResultsFilterState = {
  statuses: [],
  evaluatorCodes: [],
  evaluatorMode: 'include',
  minimumScore: null,
  maximumScore: null,
};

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
  effectiveVerdictCounts: {
    PASS: 0,
    REVIEW: totalItems,
    WARN: 0,
    BLOCK: 0,
  },
  severityCounts: {
    INFO: 0,
    LOW: 0,
    MEDIUM: 0,
    HIGH: totalItems,
    CRITICAL: 0,
  },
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
  filters?: PushQualitySourceRowsFilterState,
  sourceFilterErrors: readonly PushQualityTableFilterError[] = [],
  onFiltersChange: (
    next: PushQualitySourceRowsFilterState,
  ) => void = () => undefined,
) => (
  <QueryClientProvider client={client}>
    <PushSourceRowsTable
      runId={runId}
      live={live}
      sourceState="AVAILABLE"
      expectedTotalChecks={expectedTotalChecks}
      snapshotToken={live ? undefined : `snapshot-${runId}`}
      filters={filters}
      onFiltersChange={onFiltersChange}
      checksFilterState={EMPTY_CHECKS_FILTER_STATE}
      onChecksFilterStateChange={() => undefined}
      resultsFilterState={EMPTY_RESULTS_FILTER_STATE}
      onResultsFilterStateChange={() => undefined}
      sourceFilterErrors={sourceFilterErrors}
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
    vi.mocked(pushApi.getPushEvaluatorResultsSummary).mockImplementation(
      async (runId: string) => ({
        runId,
        totalRows: 0,
        totalEvaluators: 0,
        items: [],
      }),
    );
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
    expect(screen.queryByText('1.500K')).toBeNull();
    expect(screen.queryByText('00:01:05')).toBeNull();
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

  it('places verdict after status and renders semantic verdict colors', async () => {
    const response = page(RUN_A, 3, 3);
    response.items[0].effectiveVerdict = 'BLOCK';
    response.items[1].effectiveVerdict = 'PASS';
    response.items[2].effectiveVerdict = 'REVIEW';
    vi.mocked(pushApi.getPushEvaluationRows).mockResolvedValue(response);

    render(table(queryClient(), RUN_A, false));

    const sourceRowsTable = await screen.findByRole('table', {
      name: 'Строки загруженного файла',
    });
    const headerRow = within(sourceRowsTable).getAllByRole('row')[0];
    const headerOrder = Array.from(
      headerRow.querySelectorAll('[role="columnheader"]'),
    ).map(column => (
      column.getAttribute('data-column-key')
      ?? column.getAttribute('aria-label')
    ));
    expect(headerOrder).toEqual([
      'Выбор строк',
      'title',
      'description',
      'qualityScore',
      'processingStatus',
      'effectiveVerdict',
      'checks',
      'maxSeverity',
      'revision',
      'requiresHumanReview',
    ]);

    const verdictBadges = within(sourceRowsTable).getAllByText(
      /Заблокировано|Пройдено|Требует проверки/,
    ).map(value => value.closest('[data-table-status-badge="true"]'));
    expect(verdictBadges).toHaveLength(3);
    expect(verdictBadges.map(badge => badge?.getAttribute('data-verdict')))
      .toEqual(['BLOCK', 'PASS', 'REVIEW']);
    expect(verdictBadges.map(badge => badge?.getAttribute('data-tone')))
      .toEqual(['danger', 'success', 'info']);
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
    fireEvent.click(screen.getByRole('button', { name: 'Заголовок пуша' }));
    expect(screen.getByRole('group', {
      name: 'Сортировка: Заголовок пуша, по возрастанию',
    }).textContent).toContain('Заголовок пуша');
    await waitFor(() => expect(pushApi.getPushEvaluationRows)
      .toHaveBeenLastCalledWith(
        RUN_A,
        {},
        0,
        200,
        `snapshot-${RUN_A}`,
        false,
      ));
    await screen.findByText('Альфа');
    let dataRows = screen.getAllByRole('row').slice(1);
    expect(dataRows.map(item => item.textContent).join('|').indexOf('Альфа'))
      .toBeLessThan(dataRows.map(item => item.textContent).join('|').indexOf('Бета'));

    fireEvent.click(screen.getByRole('button', { name: 'Заголовок пуша' }));
    expect(screen.getByRole('group', {
      name: 'Сортировка: Заголовок пуша, по убыванию',
    })).toBeTruthy();
    await waitFor(() => expect(pushApi.getPushEvaluationRows)
      .toHaveBeenLastCalledWith(
        RUN_A,
        {},
        0,
        200,
        `snapshot-${RUN_A}`,
        false,
      ));
    await screen.findByText('Бета');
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
    await waitFor(() => expect(pushApi.getPushEvaluationRows)
      .toHaveBeenLastCalledWith(
        RUN_A,
        {},
        0,
        200,
        `snapshot-${RUN_A}`,
        false,
      ));
    let dataRows: HTMLElement[] = [];
    await waitFor(() => {
      dataRows = within(screen.getByRole('table', {
        name: 'Строки загруженного файла',
      })).getAllByRole('row').slice(1);
      expect(dataRows.map(rowItem => rowItem.textContent)).toEqual(expect.arrayContaining([
        expect.stringContaining('10.00'),
        expect.stringContaining('90.00'),
        expect.stringContaining('N/A'),
      ]));
      expect(dataRows[0]?.textContent).toContain('N/A');
      expect(dataRows[1]?.textContent).toContain('10.00');
    });

    fireEvent.click(sourceRows.getByRole('button', {
      name: 'Направление сортировки: по возрастанию. Изменить на по убыванию',
    }));
    expect(screen.queryByRole('menu', { name: 'Выбор столбца сортировки' }))
      .toBeNull();
    expect(sourceRows.getByRole('group', {
      name: 'Сортировка: Оценка, по убыванию',
    })).toBeTruthy();
    await waitFor(() => expect(pushApi.getPushEvaluationRows)
      .toHaveBeenLastCalledWith(
        RUN_A,
        {},
        0,
        200,
        `snapshot-${RUN_A}`,
        false,
      ));
    await waitFor(() => {
      dataRows = within(screen.getByRole('table', {
        name: 'Строки загруженного файла',
      })).getAllByRole('row').slice(1);
      expect(dataRows[0]?.textContent).toContain('90.00');
      expect(dataRows.at(-1)?.textContent).toContain('N/A');
    });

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
    await waitFor(() => expect(pushApi.getPushEvaluationRows)
      .toHaveBeenLastCalledWith(
        RUN_A,
        {},
        0,
        200,
        `snapshot-${RUN_A}`,
        false,
      ));
    await waitFor(() => {
      dataRows = within(screen.getByRole('table', {
        name: 'Строки загруженного файла',
      })).getAllByRole('row').slice(1);
      expect(dataRows.map(item => (
        item.querySelector('[data-column-key="title"]')?.textContent
      ))).toEqual(['Title 10', 'Title 2', 'Title 1']);
    });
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

    expect(await screen.findByText('Title 14')).toBeTruthy();
    expect(screen.getByRole('button', { name: 'Страница 2' })
      .getAttribute('aria-current')).toBe('page');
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

  it('keeps the table section and controls mounted while the next page is loading', async () => {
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
    expect(screen.getByRole('region', { name: 'Строки файла' })).toBeTruthy();
    expect(screen.queryByRole('table', {
      name: 'Строки загруженного файла',
    })).toBeNull();
    expect(screen.getByRole('button', {
      name: 'Фильтр по итогу: Все итоги',
    })).toBeTruthy();
    expect(screen.getByRole('region', { name: 'Строки файла' })
      .getAttribute('aria-busy')).toBe('true');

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
    })).toBeTruthy();
  });

  it('keeps separate filter controls available while a URL filter waits for the next snapshot', async () => {
    vi.mocked(pushApi.getPushEvaluationRows).mockImplementation(
      async (runId, _filters, _page, size) => page(runId, size, 2),
    );
    let completeSnapshotTransition: (() => void) | null = null;
    const SnapshotTransitionHarness: React.FC = () => {
      const [filters, setFilters] = React.useState<PushQualitySourceRowsFilterState>({});
      const [snapshotReady, setSnapshotReady] = React.useState(true);
      const [snapshotToken, setSnapshotToken] = React.useState<string | undefined>(
        `snapshot-${RUN_A}`,
      );
      completeSnapshotTransition = () => {
        setSnapshotToken(`snapshot-${RUN_A}-review`);
        setSnapshotReady(true);
      };

      return (
        <PushSourceRowsTable
          runId={RUN_A}
          live={false}
          sourceState="AVAILABLE"
          snapshotToken={snapshotToken}
          snapshotReady={snapshotReady}
          filters={filters}
          onFiltersChange={(next) => {
            setFilters(next);
            setSnapshotToken(undefined);
            setSnapshotReady(false);
          }}
          checksFilterState={EMPTY_CHECKS_FILTER_STATE}
          onChecksFilterStateChange={() => undefined}
          resultsFilterState={EMPTY_RESULTS_FILTER_STATE}
          onResultsFilterStateChange={() => undefined}
        />
      );
    };

    render(
      <QueryClientProvider client={queryClient()}>
        <SnapshotTransitionHarness />
      </QueryClientProvider>,
    );

    expect(await screen.findByText('Description 1')).toBeTruthy();
    const tooltipRoot = document.createElement('div');
    tooltipRoot.id = 'tooltip-root';
    document.body.appendChild(tooltipRoot);
    fireEvent.click(screen.getByRole('button', {
      name: 'Фильтр по итогу: Все итоги',
    }));
    fireEvent.click(screen.getByRole('radio', { name: 'Нужна проверка' }));

    expect(screen.getByRole('button', {
      name: 'Фильтр по итогу: Нужна проверка',
    })).toBeTruthy();
    expect(screen.getByRole('button', {
      name: 'Фильтр по критичности: Все уровни',
    })).toBeTruthy();
    expect(pushApi.getPushEvaluationRows).toHaveBeenCalledTimes(1);

    act(() => {
      completeSnapshotTransition?.();
    });
    await waitFor(() => expect(pushApi.getPushEvaluationRows)
      .toHaveBeenLastCalledWith(
        RUN_A,
        { effectiveVerdict: 'REVIEW' },
        0,
        200,
        `snapshot-${RUN_A}-review`,
        false,
      ));
    expect(screen.getByRole('button', {
      name: 'Фильтр по итогу: Нужна проверка',
    })).toBeTruthy();
  });

  it('uses the shared table search and sends selected filters to the rows API', async () => {
    vi.mocked(pushApi.getPushEvaluationRows).mockImplementation(
      async (runId) => page(runId, 2, 2),
    );
    const tooltipRoot = document.createElement('div');
    tooltipRoot.id = 'tooltip-root';
    document.body.appendChild(tooltipRoot);
    const client = queryClient();
    render(table(client, RUN_A, false));

    expect(await screen.findByText('Description 1')).toBeTruthy();
    expect(screen.getByText('Description 2')).toBeTruthy();

    fireEvent.click(screen.getByRole('button', {
      name: 'Настройка колонок: 9 из 23',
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
    expect(await screen.findByText('Description 2')).toBeTruthy();

    fireEvent.change(screen.getByRole('searchbox', {
      name: 'Поиск по строкам',
    }), { target: { value: 'Description 2' } });

    expect(screen.queryByText('Description 1')).toBeNull();
    expect(screen.getByText('Description 2')).toBeTruthy();

    fireEvent.change(screen.getByRole('searchbox', {
      name: 'Поиск по строкам',
    }), { target: { value: '' } });
    await waitFor(() => expect(pushApi.getPushEvaluationRows)
      .toHaveBeenLastCalledWith(
        RUN_A,
        {},
        0,
        10,
        `snapshot-${RUN_A}`,
        false,
      ));

    vi.mocked(pushApi.getPushEvaluationRows).mockClear();
    fireEvent.click(screen.getByRole('button', {
      name: 'Фильтр по итогу: Все итоги',
    }));
    fireEvent.click(screen.getByRole('radio', { name: 'Нужна проверка' }));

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
    expect(screen.getByRole('button', {
      name: 'Фильтр по итогу: Нужна проверка',
    })).toBeTruthy();
    fireEvent.click(screen.getByRole('button', {
      name: 'Фильтр по критичности: Все уровни',
    }));
    fireEvent.click(screen.getByRole('radio', { name: 'Высокая' }));
    await waitFor(() => expect(pushApi.getPushEvaluationRows)
      .toHaveBeenLastCalledWith(
        RUN_A,
        { effectiveVerdict: 'REVIEW', severity: 'HIGH' },
        0,
        200,
        `snapshot-${RUN_A}`,
        false,
      ));
    expect(screen.getByRole('button', {
      name: 'Фильтр по критичности: Высокая',
    })).toBeTruthy();
  });

  it('keeps the blocking evaluator in the rows request and exposes a clearable filter', async () => {
    vi.mocked(pushApi.getPushEvaluatorResultsSummary).mockImplementation(
      async (runId: string) => ({
        runId,
        totalRows: 2,
        totalEvaluators: 2,
        blockedRowsCompleteness: 'COMPLETE' as const,
        items: [
          {
            evaluatorCode: 'CHECK-BLOCK',
            evaluatorName: 'Проверка блокировки',
            evaluatorDescription: null,
            familyCode: 'STYLE',
            scoreGroupId: 'OVERALL_QUALITY',
            expectedRows: 2,
            observedRows: 2,
            scoredRows: 2,
            notApplicableRows: 0,
            failedRows: 0,
            missingRows: 0,
            coveragePercent: 100,
            averageScore: 80,
            inputTokens: 0,
            outputTokens: 0,
            processingDurationMillis: 0,
            blockedRows: 2,
            usageAvailable: false,
            status: 'COMPLETED',
          },
          {
            evaluatorCode: 'CHECK-OTHER',
            evaluatorName: 'Другая проверка',
            evaluatorDescription: null,
            familyCode: 'STYLE',
            scoreGroupId: 'OVERALL_QUALITY',
            expectedRows: 2,
            observedRows: 2,
            scoredRows: 2,
            notApplicableRows: 0,
            failedRows: 0,
            missingRows: 0,
            coveragePercent: 100,
            averageScore: 90,
            inputTokens: 0,
            outputTokens: 0,
            processingDurationMillis: 0,
            blockedRows: 1,
            usageAvailable: false,
            status: 'COMPLETED',
          },
        ],
      }),
    );
    vi.mocked(pushApi.getPushEvaluationRows).mockResolvedValue(page(RUN_A, 2, 2));
    const onFiltersChange = vi.fn();
    const tooltipRoot = document.createElement('div');
    tooltipRoot.id = 'tooltip-root';
    document.body.appendChild(tooltipRoot);

    render(table(
      queryClient(),
      RUN_A,
      false,
      undefined,
      { evaluatorCode: 'CHECK-BLOCK' },
      [],
      onFiltersChange,
    ));

    expect(await screen.findByText('Description 1')).toBeTruthy();
    expect(pushApi.getPushEvaluationRows).toHaveBeenCalledWith(
      RUN_A,
      { evaluatorCode: 'CHECK-BLOCK' },
      0,
      200,
      `snapshot-${RUN_A}`,
      false,
    );
    fireEvent.click(screen.getByRole('button', {
      name: 'Фильтр по блокирующей проверке: Проверка блокировки',
    }));
    expect(screen.getByRole('radio', { name: 'Другая проверка' })).toBeTruthy();
    fireEvent.click(screen.getByRole('button', {
      name: 'Фильтр по итогу: Все итоги',
    }));
    fireEvent.click(screen.getByRole('button', { name: 'Фильтры строк: 1' }));
    fireEvent.click(screen.getByRole('switch', {
      name: 'Блокирующая проверка',
    }));
    expect(onFiltersChange).toHaveBeenCalledWith({});
  });

  it('keeps separate filters available when the applied result is empty', async () => {
    vi.mocked(pushApi.getPushEvaluationRows).mockResolvedValue(
      page(RUN_A, 10, 0),
    );
    const tooltipRoot = document.createElement('div');
    tooltipRoot.id = 'tooltip-root';
    document.body.appendChild(tooltipRoot);

    render(table(queryClient(), RUN_A, false));

    expect(await screen.findByText('Строк пока нет')).toBeTruthy();
    expect(screen.getByRole('button', {
      name: 'Фильтр по итогу: Все итоги',
    })).toBeTruthy();
    expect(screen.getByRole('button', {
      name: 'Фильтр по критичности: Все уровни',
    })).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: 'Фильтры строк' }));
    const visibilityDialog = screen.getByRole('dialog', {
      name: 'Отображаемые фильтры строк',
    });
    expect(within(visibilityDialog).getByRole('switch', {
      name: 'Итог',
    })).toBeTruthy();
  });

  it('distinguishes an empty filtered result and keeps filter reset available', async () => {
    vi.mocked(pushApi.getPushEvaluationRows).mockResolvedValue(
      page(RUN_A, 10, 0),
    );
    const onFiltersChange = vi.fn();
    const tooltipRoot = document.createElement('div');
    tooltipRoot.id = 'tooltip-root';
    document.body.appendChild(tooltipRoot);

    render(table(
      queryClient(),
      RUN_A,
      false,
      undefined,
      { effectiveVerdict: 'REVIEW' },
      [],
      onFiltersChange,
    ));

    expect(await screen.findByText(
      'Строки по выбранным фильтрам не найдены',
    )).toBeTruthy();
    expect(screen.queryByText('Строк пока нет')).toBeNull();
    expect(pushApi.getPushEvaluationRows).toHaveBeenCalledWith(
      RUN_A,
      { effectiveVerdict: 'REVIEW' },
      0,
      200,
      `snapshot-${RUN_A}`,
      false,
    );

    expect(screen.getByRole('button', {
      name: 'Фильтр по итогу: Нужна проверка',
    })).toBeTruthy();
    fireEvent.click(screen.getByRole('button', {
      name: 'Сбросить фильтры',
    }));
    expect(onFiltersChange).toHaveBeenCalledWith({});
  });

  it('keeps the filter panel available when the initial rows request fails', async () => {
    vi.mocked(pushApi.getPushEvaluationRows).mockRejectedValue(
      new Error('rows unavailable'),
    );
    const tooltipRoot = document.createElement('div');
    tooltipRoot.id = 'tooltip-root';
    document.body.appendChild(tooltipRoot);

    render(table(queryClient(), RUN_A, false));

    expect(await screen.findByText(/Не удалось загрузить строки файла/))
      .toBeTruthy();
    expect(screen.getByRole('button', {
      name: 'Фильтр по критичности: Все уровни',
    })).toBeTruthy();
    fireEvent.click(screen.getByRole('button', {
      name: 'Фильтр по критичности: Все уровни',
    }));
    expect(screen.getByRole('radiogroup', {
      name: 'Выбор критичности',
    })).toBeTruthy();
  });

  it('blocks a broad source request for invalid URL filters and clears its scope', async () => {
    const sourceFilterErrors: readonly PushQualityTableFilterError[] = [{
      scope: 'sourceRows',
      key: 'severity',
      code: 'INVALID_ENUM',
      value: 'BROKEN',
      message: 'Некорректное значение фильтра «severity»: «BROKEN».',
    }];
    const onFiltersChange = vi.fn();
    vi.mocked(pushApi.getPushEvaluationRows).mockResolvedValue(
      page(RUN_A, 10, 3),
    );
    const tooltipRoot = document.createElement('div');
    tooltipRoot.id = 'tooltip-root';
    document.body.appendChild(tooltipRoot);

    render(table(
      queryClient(),
      RUN_A,
      false,
      undefined,
      undefined,
      sourceFilterErrors,
      onFiltersChange,
    ));

    expect(await screen.findByText(
      /Некорректные параметры фильтров таблицы «Строки файла»/,
    )).toBeTruthy();
    expect(pushApi.getPushEvaluationRows).not.toHaveBeenCalled();
    expect(screen.getByRole('button', {
      name: 'Фильтры строк: 1',
    })).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: 'Сбросить фильтры' }));
    expect(onFiltersChange).toHaveBeenCalledWith({});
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
    expect(screen.queryByText('00:00:00')).toBeNull();

    expect(screen.getByText('Исходный заголовок').closest('a')).toBeNull();
    expect(screen.getAllByText('N/A').every((element) => (
      element.closest('a') == null
    ))).toBe(true);
    fireEvent.click(screen.getByText('Исходное содержимое пуша'));
    expect(navigate).not.toHaveBeenCalled();

    fireEvent.contextMenu(screen.getByText('Исходное содержимое пуша'));
    expect(screen.queryByRole('menuitem', { name: 'Открыть строку' })).toBeNull();
  });

  it('requires an evaluator choice and launches that type for the whole audit', async () => {
    vi.mocked(pushApi.getPushEvaluationRows).mockResolvedValue(
      page(RUN_A, 1, 1),
    );
    vi.mocked(pushApi.getPushEvaluatorResultsSummary).mockResolvedValue({
      runId: RUN_A,
      totalRows: 1,
      totalEvaluators: 2,
      items: [
        {
          evaluatorCode: 'CHECK-A',
          evaluatorName: 'Проверка A',
          evaluatorDescription: null,
          familyCode: 'STYLE',
          scoreGroupId: 'OVERALL_QUALITY',
          expectedRows: 1,
          observedRows: 1,
          scoredRows: 1,
          notApplicableRows: 0,
          failedRows: 0,
          missingRows: 0,
          coveragePercent: 100,
          averageScore: 80,
          inputTokens: 0,
          outputTokens: 0,
          processingDurationMillis: 0,
          blockedRows: 0,
          usageAvailable: false,
          status: 'COMPLETED',
        },
        {
          evaluatorCode: 'CHECK-B',
          evaluatorName: 'Проверка B',
          evaluatorDescription: null,
          familyCode: 'STYLE',
          scoreGroupId: 'OVERALL_QUALITY',
          expectedRows: 1,
          observedRows: 1,
          scoredRows: 1,
          notApplicableRows: 0,
          failedRows: 0,
          missingRows: 0,
          coveragePercent: 100,
          averageScore: 90,
          inputTokens: 0,
          outputTokens: 0,
          processingDurationMillis: 0,
          blockedRows: 0,
          usageAvailable: false,
          status: 'COMPLETED',
        },
      ],
    });
    const operation = {
      operationId: 'audit-rerun-source-rows',
      sourceRunId: RUN_A,
      evaluatorCode: 'CHECK-B',
      target: { kind: 'AUDIT' },
      status: 'QUEUED',
      targetCount: 1,
      completedCount: 0,
      failedCount: 0,
      completedAt: null,
      pinnedEvaluatorVersionId: 'evaluator-version-1',
      statusUrl: `/api/v1/push-evaluations/${RUN_A}/evaluator-reruns/audit-rerun-source-rows`,
    };
    vi.mocked(pushApi.createPushEvaluatorRerun).mockResolvedValue(
      operation as never,
    );
    vi.mocked(pushApi.getPushEvaluatorRerun).mockResolvedValue(
      operation as never,
    );
    vi.spyOn(globalThis.crypto, 'randomUUID')
      .mockReturnValue('audit-rerun-source-rows-key');
    const client = queryClient();

    render(table(client, RUN_A, false));

    const rowsTable = await screen.findByRole('table', {
      name: 'Строки загруженного файла',
    });
    const sourceRow = within(rowsTable).getByText('Title 1')
      .closest('[data-table-row]') as HTMLElement;
    fireEvent.contextMenu(sourceRow, { clientX: 200, clientY: 140 });
    fireEvent.click(screen.getByRole('menuitem', {
      name: 'Запуск проверки',
    }));

    const picker = await screen.findByRole('dialog', {
      name: 'Выбрать тип проверки',
    });
    expect(within(picker).getByText(
      'Повтор выбранного типа проверки будет запущен по всем строкам этого аудита.',
    )).toBeTruthy();
    const evaluatorSelect = within(picker).getByRole('combobox', {
      name: 'Тип проверки',
    });
    fireEvent.change(evaluatorSelect, { target: { value: 'CHECK-B' } });
    fireEvent.click(within(picker).getByRole('button', {
      name: 'Запустить по аудиту',
    }));

    await waitFor(() => expect(pushApi.createPushEvaluatorRerun)
      .toHaveBeenCalledWith(
        RUN_A,
        { evaluatorCode: 'CHECK-B', target: { kind: 'AUDIT' } },
        'audit-rerun-source-rows-key',
      ));
    expect(pushApi.getPushRowDetail).not.toHaveBeenCalled();
    client.clear();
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
    expect(screen.queryByText('—')).toBeNull();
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
    expect(pushDownloads.startPushUrlDownload).toHaveBeenCalledWith(
      `/api/v1/push-evaluations/${RUN_A}`
      + '/export?format=evaluator_results_csv',
    );
    expect(pushApi.downloadPushEvaluatorResultsExport).not.toHaveBeenCalled();
    expect(window.location.href).toBe(pageUrlBeforeDownload);
    expect(screen.queryByRole('button', { name: 'Скачать CSV строк файла' }))
      .toBeNull();
    expect(screen.queryByRole('button', {
      name: 'Скачать план исправлений',
    })).toBeNull();

    const columnSettings = await screen.findByRole('button', {
      name: 'Настройка колонок: 9 из 23',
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
    expect(within(sourceRowsTable).queryByRole('columnheader', {
      name: 'Токены',
    })).toBeNull();
    expect(within(sourceRowsTable).queryByRole('columnheader', {
      name: 'Время',
    })).toBeNull();
    expect(within(sourceRowsTable).queryByRole('columnheader', {
      name: 'Название инсайта',
    })).toBeNull();
    expect(within(sourceRowsTable).queryByRole('columnheader', {
      name: 'Описание инсайта',
    })).toBeNull();
    const titleHeader = within(sourceRowsTable).getByRole('columnheader', {
      name: 'Заголовок пуша',
    });
    expect(titleHeader.querySelector('button')).toBeTruthy();
    expect(titleHeader.querySelector('svg')).toBeNull();
    const sourceRowsHeader = titleHeader.closest('[role="row"]') as HTMLElement;
    const sourceRowsGrid = getComputedStyle(sourceRowsHeader).gridTemplateColumns;
    expect(sourceRowsGrid.startsWith('32px minmax(240px, max-content) ')).toBe(true);
    expect(sourceRowsGrid).toContain(
      '32px minmax(240px, max-content) minmax(240px, 1fr) '
      + '56px 82px 123px 80px '
      + '88px 56px 96px',
    );
    expect(within(sourceRowsTable).getAllByRole('columnheader').every(
      header => header.querySelector('svg') == null,
    )).toBe(true);
    for (const label of ['Статус', 'Вердикт', 'Оценка']) {
      expect(within(sourceRowsTable).getByRole('columnheader', {
        name: label,
      })).toBeTruthy();
    }
    for (const label of [
      'Заголовок пуша',
      'Текст пуша',
      'Оценка',
      'Статус',
      'Проверок',
      'Вердикт',
      'Критичность',
      'Ревизия',
      'Ручная проверка',
    ]) {
      expect(within(sourceRowsTable).getByRole('columnheader', {
        name: label,
      }).querySelector('[class*="tooltipContainer"]')).toBeTruthy();
    }

    fireEvent.click(columnSettings);
    const rowNumberVisibility = screen.getByRole('checkbox', {
      name: 'Номер строки',
    }) as HTMLInputElement;
    const recipientVisibility = screen.getByRole('checkbox', {
      name: 'Пользователь',
    }) as HTMLInputElement;
    const tokensVisibility = screen.getByRole('checkbox', {
      name: 'Токены',
    }) as HTMLInputElement;
    const durationVisibility = screen.getByRole('checkbox', {
      name: 'Время',
    }) as HTMLInputElement;
    const insightTitleVisibility = screen.getByRole('checkbox', {
      name: 'Название инсайта',
    }) as HTMLInputElement;
    const insightDescriptionVisibility = screen.getByRole('checkbox', {
      name: 'Описание инсайта',
    }) as HTMLInputElement;
    expect(rowNumberVisibility.checked).toBe(false);
    expect(recipientVisibility.checked).toBe(false);
    expect(tokensVisibility.checked).toBe(false);
    expect(durationVisibility.checked).toBe(false);
    expect(insightTitleVisibility.checked).toBe(false);
    expect(insightDescriptionVisibility.checked).toBe(false);
    fireEvent.click(rowNumberVisibility);
    fireEvent.click(recipientVisibility);
    fireEvent.click(tokensVisibility);
    fireEvent.click(durationVisibility);
    fireEvent.click(insightTitleVisibility);
    fireEvent.click(insightDescriptionVisibility);
    fireEvent.click(screen.getByRole('button', {
      name: 'Закрыть настройки колонок',
    }));
    expect(within(sourceRowsTable).getByRole('columnheader', {
      name: 'Строка',
    })).toBeTruthy();
    expect(within(sourceRowsTable).getByRole('columnheader', {
      name: 'Пользователь',
    })).toBeTruthy();
    expect(within(sourceRowsTable).getByRole('columnheader', {
      name: 'Токены',
    })).toBeTruthy();
    expect(within(sourceRowsTable).getByRole('columnheader', {
      name: 'Время',
    })).toBeTruthy();
    expect(within(sourceRowsTable).getByRole('columnheader', {
      name: 'Название инсайта',
    })).toBeTruthy();
    expect(within(sourceRowsTable).getByRole('columnheader', {
      name: 'Описание инсайта',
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
