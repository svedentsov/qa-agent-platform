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
  getPushEvaluationRows: vi.fn(),
  getPushRowDetail: vi.fn(),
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
    updatedAt: '2026-08-02T00:00:00Z',
    detailUrl: `/api/v1/push-evaluations/${RUN_A}/rows/${rowId}`,
  };
};

const page = (
  runId: string,
  size: number,
  totalItems = size,
): PushEvaluationRowsResponse => ({
  runId,
  page: 0,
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
    (_, index) => row(index),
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
) => (
  <QueryClientProvider client={client}>
    <PushSourceRowsTable
      runId={runId}
      live={live}
      sourceState="AVAILABLE"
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
    localStorage.removeItem('table-settings-push-quality-source-rows-v2');
    setVisibility('visible');
  });

  afterEach(() => {
    cleanup();
    vi.useRealTimers();
    vi.clearAllMocks();
    setVisibility('visible');
  });

  it('loads a 200-row page with one rows request and no detail requests', async () => {
    vi.mocked(pushApi.getPushEvaluationRows).mockImplementation(
      async (runId, _filters, _page, size) => page(runId, size, 200),
    );
    const client = queryClient();
    render(table(client, RUN_A, false));

    expect(await screen.findByRole('link', {
      name: 'Открыть оценку строки #1: 75',
    })).toBeTruthy();

    const pageSizeButton = await screen.findByRole('button', {
      name: 'Изменить количество отображаемых строк: 1–200 из 200 строк показано',
    });
    fireEvent.click(pageSizeButton);
    expect(screen.getByRole('menuitem', { name: 'Все строки' })).toBeTruthy();
    expect(pushApi.getPushEvaluationRows).toHaveBeenCalledTimes(1);
    expect(pushApi.getPushEvaluationRows).toHaveBeenCalledWith(
      RUN_A,
      {},
      0,
      200,
      `snapshot-${RUN_A}`,
      false,
    );
    expect(await screen.findByText('#200')).toBeTruthy();
    expect(pushApi.getPushRowDetail).not.toHaveBeenCalled();
  });

  it('uses the shared table search and sends selected filters to the rows API', async () => {
    vi.mocked(pushApi.getPushEvaluationRows).mockImplementation(
      async (runId) => page(runId, 2, 2),
    );
    const client = queryClient();
    render(table(client, RUN_A, false));

    expect(await screen.findByText('#1')).toBeTruthy();
    expect(screen.getByText('#2')).toBeTruthy();

    fireEvent.change(screen.getByRole('searchbox', {
      name: 'Поиск по строкам на текущей странице',
    }), { target: { value: 'Description 2' } });

    expect(screen.queryByText('#1')).toBeNull();
    expect(screen.getByText('#2')).toBeTruthy();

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

  it('shows icons on every action button above the source rows table', async () => {
    vi.mocked(pushApi.getPushEvaluationRows).mockImplementation(
      async (runId, _filters, _page, size) => page(runId, size, 1),
    );
    const client = queryClient();
    render(table(client, RUN_A, false));

    expect(await screen.findByText('#1')).toBeTruthy();

    const actionNames = [
      'Скачать CSV строк файла',
      'Скачать JSON оценки',
      'Скачать текстовый отчёт',
    ];
    actionNames.forEach((name) => {
      expect(screen.getByRole('button', { name }).querySelector('svg'))
        .toBeTruthy();
    });
    expect(screen.queryByRole('button', {
      name: 'Скачать план исправлений',
    })).toBeNull();

    const columnSettings = await screen.findByRole('button', {
      name: /Настройка колонок:/,
    });
    expect(columnSettings.querySelector('svg')).toBeTruthy();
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
      200,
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
      200,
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
