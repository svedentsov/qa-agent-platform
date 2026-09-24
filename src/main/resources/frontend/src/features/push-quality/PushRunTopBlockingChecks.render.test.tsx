import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import {
  act,
  cleanup,
  fireEvent,
  waitFor,
  render,
  screen,
  within,
} from '@testing-library/react';
import React from 'react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import * as pushApi from './api';
import { PushRunTopBlockingChecks } from './PushRunTopBlockingChecks';
import type {
  PushEvaluatorResultSummary,
  PushEvaluatorResultSummaryItem,
} from './types';

vi.mock('./api', () => ({
  createPushEvaluatorRerun: vi.fn(),
  getPushEvaluatorResultsSummary: vi.fn(),
  getPushEvaluatorRerun: vi.fn(),
}));

const item = (
  evaluatorCode: string,
  blockedRows: number | null,
  averageScore: number | null,
): PushEvaluatorResultSummaryItem => ({
  evaluatorCode,
  evaluatorName: evaluatorCode,
  evaluatorDescription: null,
  familyCode: 'STYLE',
  scoreGroupId: 'OVERALL_QUALITY',
  expectedRows: 3,
  observedRows: 3,
  scoredRows: 3,
  notApplicableRows: 0,
  failedRows: 0,
  missingRows: 0,
  coveragePercent: 100,
  averageScore,
  inputTokens: 0,
  outputTokens: 0,
  processingDurationMillis: 0,
  blockedRows,
  usageAvailable: false,
  status: 'COMPLETED',
});

const summary = (
  runId: string,
  blockedRowsCompleteness: PushEvaluatorResultSummary['blockedRowsCompleteness'],
  items: PushEvaluatorResultSummaryItem[],
): PushEvaluatorResultSummary => ({
  runId,
  totalRows: 3,
  totalEvaluators: items.length,
  blockedRowsCompleteness,
  items,
});

const renderPanel = (runId: string, active = true) => {
  const client = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  const onEvaluatorSelect = vi.fn();
  const view = (id: string, enabled: boolean) => (
    <QueryClientProvider client={client}>
      <PushRunTopBlockingChecks
        runId={id}
        live={false}
        active={enabled}
        onEvaluatorSelect={onEvaluatorSelect}
      />
    </QueryClientProvider>
  );
  const result = render(view(runId, active));
  return {
    ...result,
    onEvaluatorSelect,
    rerenderPanel: (id: string, enabled = true) => {
      result.rerender(view(id, enabled));
    },
  };
};

describe('PushRunTopBlockingChecks states', () => {
  beforeEach(() => {
    const tooltipRoot = document.createElement('div');
    tooltipRoot.id = 'tooltip-root';
    document.body.appendChild(tooltipRoot);
  });

  afterEach(() => {
    cleanup();
    document.getElementById('tooltip-root')?.remove();
    vi.clearAllMocks();
  });

  it('loads only when active and marks known partial counts as preliminary', async () => {
    let resolveSummary!: (value: PushEvaluatorResultSummary) => void;
    vi.mocked(pushApi.getPushEvaluatorResultsSummary).mockReturnValue(
      new Promise(resolve => { resolveSummary = resolve; }),
    );

    const view = renderPanel('run-partial', false);
    expect(pushApi.getPushEvaluatorResultsSummary).not.toHaveBeenCalled();
    view.rerenderPanel('run-partial');
    expect(document.querySelector('[data-top-blocking-checks]')
      ?.getAttribute('aria-busy')).toBe('true');

    await act(async () => {
      resolveSummary(summary('run-partial', 'PARTIAL', [
        item('CHECK-KNOWN', 2, 80),
        item('CHECK-UNKNOWN', null, 90),
      ]));
    });

    fireEvent.mouseEnter(screen.getByText('Блокирующие проверки'));
    const tooltip = await screen.findByRole('tooltip', { hidden: true });
    expect(tooltip.getAttribute('aria-hidden')).toBe('false');
    expect(tooltip.textContent).toContain(
      'Показан предварительный рейтинг по доступным причинам блокировки.',
    );
    const ranking = screen.getByRole('table', {
      name: 'Топ-10 блокирующих проверок',
    });
    expect(getComputedStyle(within(ranking).getAllByRole('row')[0]).gridTemplateColumns)
      .toBe('minmax(0, 1fr) 56px');
    expect(ranking.querySelectorAll('[data-table-row="true"]')).toHaveLength(1);
    expect(within(ranking).getByLabelText('2 строки')).toBeTruthy();
  });

  it('does not carry unavailable counts or below-perfect checks to another run', async () => {
    vi.mocked(pushApi.getPushEvaluatorResultsSummary).mockImplementation(
      async runId => runId === 'run-unavailable'
        ? summary(runId, 'UNAVAILABLE', [item('CHECK-OLD', null, 82)])
        : summary(runId, 'COMPLETE', [item('CHECK-NEW', 0, 100)]),
    );

    const view = renderPanel('run-unavailable');
    expect(await screen.findByText(
      'Причины блокировки для этого аудита недоступны. Числа не показываем.',
    )).toBeTruthy();
    expect(screen.queryByRole('table', {
      name: 'Топ-10 блокирующих проверок',
    })).toBeNull();
    expect(screen.queryByText('Проверки с отклонениями')).toBeNull();

    view.rerenderPanel('run-complete');
    expect(await screen.findByText('Блокирующих проверок нет.')).toBeTruthy();
    expect(screen.queryByText(
      'Причины блокировки для этого аудита недоступны. Числа не показываем.',
    )).toBeNull();
    expect(screen.queryByText('Проверки с отклонениями')).toBeNull();
  });

  it('offers a retry after an error and then shows the recovered ranking', async () => {
    vi.mocked(pushApi.getPushEvaluatorResultsSummary)
      .mockRejectedValueOnce(new Error('summary unavailable'))
      .mockResolvedValueOnce(summary('run-retry', 'COMPLETE', [
        item('CHECK-RECOVERED', 1, 95),
      ]));

    renderPanel('run-retry');
    fireEvent.click(await screen.findByRole('button', { name: 'Повторить' }));
    const ranking = await screen.findByRole('table', {
      name: 'Топ-10 блокирующих проверок',
    });
    expect(within(ranking).getByRole('button', {
      name: 'Показать строки с прямой блокировкой: CHECK-RECOVERED',
    })).toBeTruthy();
    expect(within(ranking).getByLabelText('1 строка')).toBeTruthy();
    expect(screen.queryByRole('button', { name: 'Повторить' })).toBeNull();
  });

  it('keeps only the evaluator name interactive and emits its code', async () => {
    vi.mocked(pushApi.getPushEvaluatorResultsSummary).mockResolvedValue(
      summary('run-click', 'COMPLETE', [
        {
          ...item('CHECK-CLICK', 2, 82),
          evaluatorName: 'Проверка текста',
        },
      ]),
    );

    const view = renderPanel('run-click');
    const ranking = await screen.findByRole('table', {
      name: 'Топ-10 блокирующих проверок',
    });
    expect(screen.queryByText('По всему аудиту')).toBeNull();
    expect(screen.queryByText('CHECK-CLICK')).toBeNull();
    expect(screen.queryByText('Проверки с отклонениями')).toBeNull();

    fireEvent.click(within(ranking).getByRole('button', {
      name: 'Показать строки с прямой блокировкой: Проверка текста',
    }));
    expect(view.onEvaluatorSelect).toHaveBeenCalledWith('CHECK-CLICK');
    expect(within(ranking).queryByRole('button', { name: /^2$/ })).toBeNull();
  });

  it('offers one audit-wide launch for the clicked blocking evaluator', async () => {
    vi.mocked(pushApi.getPushEvaluatorResultsSummary).mockResolvedValue(
      summary('run-rerun', 'COMPLETE', [
        item('CHECK-SELECTED', 2, 82),
        item('CHECK-OTHER', 1, 79),
      ]),
    );
    const operation = {
      operationId: 'rerun-operation-2',
      sourceRunId: 'run-rerun',
      evaluatorCode: 'CHECK-SELECTED',
      target: { kind: 'AUDIT' },
      status: 'QUEUED',
      targetCount: 3,
      completedCount: 0,
      failedCount: 0,
      completedAt: null,
      pinnedEvaluatorVersionId: 'version-2',
      statusUrl: '/api/v1/push-evaluations/run-rerun/evaluator-reruns/rerun-operation-2',
    };
    vi.mocked(pushApi.createPushEvaluatorRerun).mockResolvedValue(
      operation as never,
    );
    vi.mocked(pushApi.getPushEvaluatorRerun).mockResolvedValue({
      ...operation,
      status: 'COMPLETED',
      completedCount: 3,
      completedAt: '2026-09-27T10:00:00Z',
    } as never);
    vi.spyOn(globalThis.crypto, 'randomUUID')
      .mockReturnValue('rerun-idempotency-key');

    const view = renderPanel('run-rerun');
    const ranking = await screen.findByRole('table', {
      name: 'Топ-10 блокирующих проверок',
    });
    const clickedRow = within(ranking).getByRole('button', {
      name: 'Показать строки с прямой блокировкой: CHECK-SELECTED',
    }).closest('[data-table-row]');
    fireEvent.contextMenu(clickedRow as HTMLElement, {
      clientX: 160,
      clientY: 120,
    });
    expect(screen.getAllByRole('menuitem').filter(
      menuItem => menuItem.textContent === 'Запуск проверки',
    )).toHaveLength(1);
    fireEvent.click(screen.getByRole('menuitem', { name: 'Запуск проверки' }));

    await waitFor(() => expect(pushApi.createPushEvaluatorRerun)
      .toHaveBeenCalledWith(
        'run-rerun',
        {
          evaluatorCode: 'CHECK-SELECTED',
          target: { kind: 'AUDIT' },
        },
        'rerun-idempotency-key',
      ));
    view.unmount();
  });
});
