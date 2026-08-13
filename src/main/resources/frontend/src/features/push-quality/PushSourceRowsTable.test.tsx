import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import {
  act,
  cleanup,
  fireEvent,
  render,
  screen,
  waitFor,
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
  getPushDashboardJsonUrl: vi.fn((runId: string) => (
    `/api/v1/push-evaluations/${runId}/dashboard`
  )),
  getPushEvaluationRows: vi.fn(),
  getPushHumanSummaryUrl: vi.fn((runId: string) => (
    `/api/v1/push-evaluations/${runId}/export/summary`
  )),
  getPushRowDetail: vi.fn(),
}));

vi.mock('./pushQualityDownloads', () => ({
  savePushDownload: vi.fn(),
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
    contentVisibility: index % 2 === 0 ? 'FULL' : 'MASKED',
    maskedUserId: `u-***-${(index + 1).toString().padStart(4, '0')}`,
    content: {
      title: index % 2 === 0 ? `Title ${index + 1}` : '[REDACTED]',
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
    localStorage.removeItem('table-settings-push-quality-source-rows-v3');
    setVisibility('visible');
  });

  afterEach(() => {
    cleanup();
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

    expect(await screen.findByRole('link', {
      name: 'Открыть оценку строки 1: 75',
    })).toBeTruthy();

    const pageSizeButton = await screen.findByRole('button', {
      name: 'Изменить количество отображаемых строк: 1–10 из 200 строк показано',
    });
    fireEvent.click(pageSizeButton);
    expect(screen.getByRole('menuitem', { name: 'Все строки' })).toBeTruthy();
    expect(pushApi.getPushEvaluationRows).toHaveBeenCalledTimes(1);
    expect(pushApi.getPushEvaluationRows).toHaveBeenCalledWith(
      RUN_A,
      {},
      0,
      10,
      `snapshot-${RUN_A}`,
      false,
    );
    expect(await screen.findByText('10')).toBeTruthy();
    expect(screen.queryByText('11')).toBeNull();
    expect(pushApi.getPushRowDetail).not.toHaveBeenCalled();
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
    expect(screen.getByText('Страница 1 из 3')).toBeTruthy();

    await act(async () => {
      finishNextPage?.(page(RUN_A, 10, 30, 1));
      await Promise.resolve();
    });

    expect(await screen.findByText('Title 11')).toBeTruthy();
    expect(screen.queryByText('Title 1')).toBeNull();
    expect(screen.getByText('Страница 2 из 3')).toBeTruthy();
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

    fireEvent.change(screen.getByRole('searchbox', {
      name: 'Поиск по строкам на текущей странице',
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
      10,
      `snapshot-${RUN_A}`,
      false,
    );
  });

  it('keeps original source values visible while evaluation status is pending', async () => {
    const pendingRow: PushEvaluationRow = {
      ...row(0),
      maskedUserId: 'user-42',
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
    expect(screen.getByText('user-42')).toBeTruthy();
    expect(screen.getByText('Ещё не обработано')).toBeTruthy();
    expect(screen.getAllByText('Ещё не обработано')).toHaveLength(1);
    expect(screen.getByText('0/51')).toBeTruthy();
    expect(screen.getByText('0 с')).toBeTruthy();

    expect(screen.getByText('Исходный заголовок').closest('a')).toBeNull();
    expect(screen.getAllByText('Нет данных').every((element) => (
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

  it('combines exports and keeps only the disclosure chevron', async () => {
    vi.mocked(pushApi.getPushEvaluationRows).mockImplementation(
      async (runId, _filters, _page, size) => page(runId, size, 1),
    );
    const csvBlob = new Blob(['result'], { type: 'text/csv' });
    vi.mocked(pushApi.downloadPushAnnotatedExport).mockResolvedValue({
      blob: csvBlob,
      filename: 'results.csv',
    });
    const client = queryClient();
    render(table(client, RUN_A, false));

    expect(await screen.findByText('Title 1')).toBeTruthy();

    const exportButton = screen.getByRole('button', {
      name: 'Экспорт строк файла',
    });
    expect(exportButton.querySelectorAll('svg')).toHaveLength(1);
    expect(exportButton.querySelector('.lucide-chevron-down')).toBeTruthy();
    fireEvent.click(exportButton);
    expect(screen.getByRole('menuitem', { name: 'CSV с результатами' }))
      .toBeTruthy();
    expect(screen.getByRole('menuitem', { name: 'JSON оценки' }))
      .toBeTruthy();
    expect(screen.getByRole('menuitem', { name: 'Текстовый отчёт' }))
      .toBeTruthy();
    const pageUrlBeforeDownload = window.location.href;
    fireEvent.click(screen.getByRole('menuitem', {
      name: 'CSV с результатами',
    }));
    await waitFor(() => expect(
      pushApi.downloadPushAnnotatedExport,
    ).toHaveBeenCalledWith(RUN_A, {}, `snapshot-${RUN_A}`));
    expect(pushDownloads.savePushDownload).toHaveBeenCalledWith(
      csvBlob,
      'results.csv',
    );
    expect(window.location.href).toBe(pageUrlBeforeDownload);
    expect(screen.queryByRole('button', { name: 'Скачать CSV строк файла' }))
      .toBeNull();
    expect(screen.queryByRole('button', {
      name: 'Скачать план исправлений',
    })).toBeNull();

    const columnSettings = await screen.findByRole('button', {
      name: /Настройка колонок:/,
    });
    expect(columnSettings.querySelector('svg')).toBeNull();
    const rowNumberHeader = screen.getByRole('columnheader', { name: '№' });
    expect(rowNumberHeader.querySelector('button')).toBeNull();
    expect(rowNumberHeader.querySelector('svg')).toBeNull();
    const sourceRowsHeader = rowNumberHeader.closest('[role="row"]') as HTMLElement;
    const sourceRowsGrid = getComputedStyle(sourceRowsHeader).gridTemplateColumns;
    expect(sourceRowsGrid.startsWith('32px ')).toBe(true);
    expect(sourceRowsGrid).toContain(
      '136px 88px 144px 112px 112px 96px 88px 96px 72px 132px',
    );
    expect(screen.getAllByRole('columnheader').every(
      header => header.querySelector('svg') == null,
    )).toBe(true);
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
      name: 'Поиск по строкам на текущей странице',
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
