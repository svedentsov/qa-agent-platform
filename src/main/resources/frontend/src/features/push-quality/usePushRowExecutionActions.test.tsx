import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { act, cleanup, renderHook, waitFor } from '@testing-library/react';
import React from 'react';
import {
  afterEach,
  beforeEach,
  describe,
  expect,
  it,
  vi,
} from 'vitest';
import toast from 'react-hot-toast';
import * as pushApi from './api';
import type { PushRowDetail, PushRowEvaluationCreated } from './types';
import {
  type PushRowExecutionTarget,
  usePushRowExecutionActions,
} from './usePushRowExecutionActions';

vi.mock('react-hot-toast', () => ({
  default: {
    error: vi.fn(),
    success: vi.fn(),
  },
}));

vi.mock('./api', () => ({
  cancelPushRowEvaluation: vi.fn(),
  createPushRowEvaluation: vi.fn(),
  getPushRowDetail: vi.fn(),
  retryPushRowEvaluation: vi.fn(),
}));

const RUN_ID = '11111111-1111-4111-8111-111111111111';
const ROW_ONE = '11111111-1111-4111-8111-111111111112';
const ROW_TWO = '11111111-1111-4111-8111-111111111113';
const EVALUATION_ONE = '11111111-1111-4111-8111-111111111114';
const EVALUATION_TWO = '11111111-1111-4111-8111-111111111115';

const allowedAction = (code: string) => ({
  code,
  enabled: true,
  disabledReason: null,
});

const detail = (
  rowId: string,
  rowEvaluationId: string,
  status: string,
  contributesToBatchVerdict: boolean,
  actions: string[],
): PushRowDetail => ({
  runId: RUN_ID,
  rowId,
  rowEvaluationId,
  evaluationStatus: status,
  contributesToBatchVerdict,
  etag: '"push-row-1"',
  allowedActions: actions.map(allowedAction),
} as PushRowDetail);

const created = (
  rowId: string,
  rowEvaluationId: string,
): PushRowEvaluationCreated => ({
  rowEvaluationId,
  sourceRunId: RUN_ID,
  sourceRowId: rowId,
  originRowId: rowId,
  parentRowEvaluationId: EVALUATION_ONE,
  revisionNumber: 2,
  status: 'QUEUED',
  contributesToBatchVerdict: false,
  semanticCachePolicy: 'ALLOW_REUSE',
  cacheStatus: null,
  statusUrl: `/api/v1/push-evaluations/${RUN_ID}/rows/${rowId}`,
  etag: '"push-row-2"',
});

const wrapper = ({ children }: React.PropsWithChildren) => (
  <QueryClientProvider client={new QueryClient({
    defaultOptions: { queries: { retry: false } },
  })}>
    {children}
  </QueryClientProvider>
);

const action = (
  actions: ReturnType<ReturnType<
    typeof usePushRowExecutionActions
  >['getExecutionActionItems']>,
  key: string,
) => {
  const item = actions.find(candidate => candidate.key === key);
  if (!item) throw new Error(`Action ${key} was not rendered`);
  return item;
};

describe('usePushRowExecutionActions', () => {
  beforeEach(() => {
    localStorage.clear();
    vi.spyOn(window, 'confirm').mockReturnValue(true);
    vi.spyOn(globalThis.crypto, 'randomUUID').mockReturnValue(
      '22222222-2222-4222-8222-222222222222',
    );
  });

  afterEach(() => {
    cleanup();
    localStorage.clear();
    vi.restoreAllMocks();
    vi.clearAllMocks();
  });

  it('starts one selected batch row with cache reuse', async () => {
    const rowDetail = detail(
      ROW_ONE,
      EVALUATION_ONE,
      'COMPLETED',
      true,
      ['REEVALUATE_SAME_CONTENT'],
    );
    vi.mocked(pushApi.getPushRowDetail).mockResolvedValue(rowDetail);
    vi.mocked(pushApi.createPushRowEvaluation).mockResolvedValue(
      created(ROW_ONE, EVALUATION_TWO),
    );
    const { result } = renderHook(
      () => usePushRowExecutionActions(RUN_ID),
      { wrapper },
    );

    act(() => action(result.current.getExecutionActionItems([{
      rowId: ROW_ONE,
      rowEvaluationId: EVALUATION_ONE,
      evaluationStatus: 'COMPLETED',
      latestIsBatch: true,
    }]), 'push-row-start-checks').onClick?.());

    await waitFor(() => expect(pushApi.createPushRowEvaluation)
      .toHaveBeenCalledTimes(1));
    expect(pushApi.createPushRowEvaluation).toHaveBeenCalledWith(
      rowDetail,
      expect.objectContaining({
        mode: 'SAME_CONTENT',
        semanticCachePolicy: 'ALLOW_REUSE',
      }),
      expect.stringMatching(/^push-op-v1:row-create:/),
    );
    expect(window.confirm).not.toHaveBeenCalled();
    expect(toast.success).toHaveBeenCalledWith('Запущено строк: 1');
  });

  it('starts one source row through a single run action and reuses eligible work', async () => {
    const rowDetail = detail(
      ROW_ONE,
      EVALUATION_ONE,
      'COMPLETED',
      true,
      ['REEVALUATE_SAME_CONTENT'],
    );
    vi.mocked(pushApi.getPushRowDetail).mockResolvedValue(rowDetail);
    vi.mocked(pushApi.createPushRowEvaluation).mockResolvedValue(
      created(ROW_ONE, EVALUATION_TWO),
    );
    const { result } = renderHook(
      () => usePushRowExecutionActions(RUN_ID),
      { wrapper },
    );
    const targets: PushRowExecutionTarget[] = [{
      rowId: ROW_ONE,
      rowEvaluationId: EVALUATION_ONE,
      evaluationStatus: 'COMPLETED',
      latestIsBatch: true,
    }];
    const sourceActions = result.current.getSourceRowActionItems(targets);

    expect(sourceActions).toHaveLength(2);
    expect(action(sourceActions, 'push-row-run-check').label)
      .toBe('Запуск проверки');
    expect(sourceActions.map(item => item.key)).not.toContain(
      'push-row-start-checks',
    );
    expect(sourceActions.map(item => item.key)).not.toContain(
      'push-row-restart-checks',
    );

    act(() => action(sourceActions, 'push-row-run-check').onClick?.());

    await waitFor(() => expect(pushApi.createPushRowEvaluation)
      .toHaveBeenCalledTimes(1));
    expect(pushApi.createPushRowEvaluation).toHaveBeenCalledWith(
      rowDetail,
      expect.objectContaining({ semanticCachePolicy: 'ALLOW_REUSE' }),
      expect.stringMatching(/^push-op-v1:row-create:/),
    );
    expect(pushApi.retryPushRowEvaluation).not.toHaveBeenCalled();
  });

  it('uses one source run action for mixed selected rows and deduplicates targets', async () => {
    const failed = detail(
      ROW_ONE,
      EVALUATION_ONE,
      'FAILED',
      false,
      ['RETRY_TECHNICAL_FAILURE'],
    );
    const completed = detail(
      ROW_TWO,
      EVALUATION_TWO,
      'COMPLETED',
      false,
      ['REEVALUATE_SAME_CONTENT'],
    );
    vi.mocked(pushApi.getPushRowDetail).mockImplementation(
      async (_runId, rowId) => rowId === ROW_ONE ? failed : completed,
    );
    vi.mocked(pushApi.retryPushRowEvaluation).mockResolvedValue(
      created(ROW_ONE, EVALUATION_ONE),
    );
    vi.mocked(pushApi.createPushRowEvaluation).mockResolvedValue(
      created(ROW_TWO, EVALUATION_ONE),
    );
    const { result } = renderHook(
      () => usePushRowExecutionActions(RUN_ID),
      { wrapper },
    );
    const targets: PushRowExecutionTarget[] = [
      { rowId: ROW_ONE },
      { rowId: ROW_ONE },
      { rowId: ROW_TWO },
    ];
    const run = action(
      result.current.getSourceRowActionItems(targets),
      'push-row-run-check',
    );

    act(() => run.onClick?.());

    await waitFor(() => {
      expect(pushApi.getPushRowDetail).toHaveBeenCalledTimes(2);
      expect(pushApi.retryPushRowEvaluation).toHaveBeenCalledTimes(1);
      expect(pushApi.createPushRowEvaluation).toHaveBeenCalledTimes(1);
    });
    expect(pushApi.retryPushRowEvaluation).toHaveBeenCalledWith(
      failed,
      expect.stringMatching(/^push-op-v1:row-retry:/),
    );
    expect(pushApi.createPushRowEvaluation).toHaveBeenCalledWith(
      completed,
      expect.objectContaining({ semanticCachePolicy: 'BYPASS' }),
      expect.stringMatching(/^push-op-v1:row-create:/),
    );
  });

  it('creates a new revision when a failed row permits reevaluation but not technical retry', async () => {
    const failed = detail(
      ROW_ONE,
      EVALUATION_ONE,
      'FAILED',
      true,
      ['REEVALUATE_SAME_CONTENT'],
    );
    vi.mocked(pushApi.getPushRowDetail).mockResolvedValue(failed);
    vi.mocked(pushApi.createPushRowEvaluation).mockResolvedValue(
      created(ROW_ONE, EVALUATION_TWO),
    );
    const { result } = renderHook(
      () => usePushRowExecutionActions(RUN_ID),
      { wrapper },
    );
    const run = action(result.current.getSourceRowActionItems([{
      rowId: ROW_ONE,
      evaluationStatus: 'FAILED',
      latestIsBatch: true,
    }]), 'push-row-run-check');

    act(() => run.onClick?.());

    await waitFor(() => expect(pushApi.createPushRowEvaluation)
      .toHaveBeenCalledTimes(1));
    expect(pushApi.createPushRowEvaluation).toHaveBeenCalledWith(
      failed,
      expect.objectContaining({ semanticCachePolicy: 'BYPASS' }),
      expect.stringMatching(/^push-op-v1:row-create:/),
    );
    expect(pushApi.retryPushRowEvaluation).not.toHaveBeenCalled();
  });

  it('keeps the source run action disabled for active rows and validates server permissions', async () => {
    const { result } = renderHook(
      () => usePushRowExecutionActions(RUN_ID),
      { wrapper },
    );
    const activeRun = action(result.current.getSourceRowActionItems([{
      rowId: ROW_ONE,
      evaluationStatus: 'EVALUATING',
    }]), 'push-row-run-check');
    expect(activeRun.disabled).toBe(true);

    const forbidden = detail(
      ROW_ONE,
      EVALUATION_ONE,
      'COMPLETED',
      true,
      [],
    );
    vi.mocked(pushApi.getPushRowDetail).mockResolvedValue(forbidden);
    const run = action(result.current.getSourceRowActionItems([{
      rowId: ROW_ONE,
      evaluationStatus: 'COMPLETED',
      latestIsBatch: true,
    }]), 'push-row-run-check');

    act(() => run.onClick?.());

    await waitFor(() => expect(pushApi.getPushRowDetail)
      .toHaveBeenCalledTimes(1));
    expect(pushApi.createPushRowEvaluation).not.toHaveBeenCalled();
    expect(pushApi.retryPushRowEvaluation).not.toHaveBeenCalled();
    await waitFor(() => expect(toast.error).toHaveBeenCalled());
  });

  it('marks the source run action pending while authoritative row state loads', async () => {
    let resolveDetail!: (value: PushRowDetail) => void;
    vi.mocked(pushApi.getPushRowDetail).mockReturnValue(
      new Promise<PushRowDetail>(resolve => { resolveDetail = resolve; }),
    );
    const { result } = renderHook(
      () => usePushRowExecutionActions(RUN_ID),
      { wrapper },
    );
    const targets: PushRowExecutionTarget[] = [{ rowId: ROW_ONE }];
    const run = action(
      result.current.getSourceRowActionItems(targets),
      'push-row-run-check',
    );

    act(() => run.onClick?.());

    await waitFor(() => {
      const pendingRun = action(
        result.current.getSourceRowActionItems(targets),
        'push-row-run-check',
      );
      expect(pendingRun.label).toBe('Запускаем проверку…');
      expect(pendingRun.disabled).toBe(true);
    });
    resolveDetail(detail(
      ROW_ONE,
      EVALUATION_ONE,
      'COMPLETED',
      true,
      ['REEVALUATE_SAME_CONTENT'],
    ));
    await waitFor(() => expect(pushApi.createPushRowEvaluation)
      .toHaveBeenCalledTimes(1));
  });

  it('restarts multiple selected rows and deduplicates evaluator records', async () => {
    const failed = detail(
      ROW_ONE,
      EVALUATION_ONE,
      'FAILED',
      false,
      ['RETRY_TECHNICAL_FAILURE'],
    );
    const completed = detail(
      ROW_TWO,
      EVALUATION_TWO,
      'COMPLETED',
      false,
      ['REEVALUATE_SAME_CONTENT'],
    );
    vi.mocked(pushApi.getPushRowDetail).mockImplementation(
      async (_runId, rowId) => rowId === ROW_ONE ? failed : completed,
    );
    vi.mocked(pushApi.retryPushRowEvaluation).mockResolvedValue(
      created(ROW_ONE, EVALUATION_ONE),
    );
    vi.mocked(pushApi.createPushRowEvaluation).mockResolvedValue(
      created(ROW_TWO, EVALUATION_TWO),
    );
    const { result } = renderHook(
      () => usePushRowExecutionActions(RUN_ID),
      { wrapper },
    );
    const targets: PushRowExecutionTarget[] = [
      { rowId: ROW_ONE },
      { rowId: ROW_ONE },
      { rowId: ROW_TWO },
    ];
    const restart = action(
      result.current.getExecutionActionItems(targets),
      'push-row-restart-checks',
    );
    expect(restart.label).toBe('Перезапустить проверки (2)');

    act(() => restart.onClick?.());

    await waitFor(() => {
      expect(pushApi.getPushRowDetail).toHaveBeenCalledTimes(2);
      expect(pushApi.retryPushRowEvaluation).toHaveBeenCalledTimes(1);
      expect(pushApi.createPushRowEvaluation).toHaveBeenCalledTimes(1);
    });
    expect(pushApi.retryPushRowEvaluation).toHaveBeenCalledWith(
      failed,
      expect.stringMatching(/^push-op-v1:row-retry:/),
    );
    expect(pushApi.createPushRowEvaluation).toHaveBeenCalledWith(
      completed,
      expect.objectContaining({ semanticCachePolicy: 'BYPASS' }),
      expect.stringMatching(/^push-op-v1:row-create:/),
    );
    expect(window.confirm).not.toHaveBeenCalled();
    expect(toast.success).toHaveBeenCalledWith('Перезапущено строк: 2');
  });

  it('stops one active individual row evaluation', async () => {
    const active = detail(
      ROW_ONE,
      EVALUATION_ONE,
      'EVALUATING',
      false,
      ['CANCEL_ROW_EVALUATION'],
    );
    vi.mocked(pushApi.getPushRowDetail).mockResolvedValue(active);
    vi.mocked(pushApi.cancelPushRowEvaluation).mockResolvedValue(
      created(ROW_ONE, EVALUATION_ONE),
    );
    const { result } = renderHook(
      () => usePushRowExecutionActions(RUN_ID),
      { wrapper },
    );

    act(() => action(result.current.getExecutionActionItems([{
      rowId: ROW_ONE,
      rowEvaluationId: EVALUATION_ONE,
      evaluationStatus: 'EVALUATING',
      latestIsBatch: false,
    }]), 'push-row-stop-checks').onClick?.());

    await waitFor(() => expect(pushApi.cancelPushRowEvaluation)
      .toHaveBeenCalledTimes(1));
    expect(pushApi.cancelPushRowEvaluation).toHaveBeenCalledWith(
      active,
      expect.stringMatching(/^push-op-v1:row-cancel:/),
    );
    expect(window.confirm).not.toHaveBeenCalled();
    expect(toast.success).toHaveBeenCalledWith('Остановлено строк: 1');
  });

  it('keeps stop available for a stable batch snapshot and revalidates it', async () => {
    const stableBatch = detail(
      ROW_ONE,
      EVALUATION_ONE,
      'COMPLETED',
      true,
      [],
    );
    stableBatch.allowedActions = [{
      code: 'CANCEL_ROW_EVALUATION',
      enabled: false,
      disabledReason: 'ACTIVE_REVISION_REQUIRED',
    }];
    vi.mocked(pushApi.getPushRowDetail).mockResolvedValue(stableBatch);
    const { result } = renderHook(
      () => usePushRowExecutionActions(RUN_ID),
      { wrapper },
    );
    const stop = action(result.current.getExecutionActionItems([{
      rowId: ROW_ONE,
      rowEvaluationId: EVALUATION_ONE,
      evaluationStatus: 'COMPLETED',
      latestIsBatch: true,
    }]), 'push-row-stop-checks');

    expect(stop.disabled).toBe(false);
    act(() => stop.onClick?.());

    await waitFor(() => expect(pushApi.getPushRowDetail)
      .toHaveBeenCalledTimes(1));
    expect(pushApi.cancelPushRowEvaluation).not.toHaveBeenCalled();
    expect(toast.error).toHaveBeenCalledWith(
      'У строки нет активных проверок · пропущено: 1 · ошибок: 0',
    );
  });

  it('reports an expired canonical source as a skipped start', async () => {
    const expired = detail(
      ROW_ONE,
      EVALUATION_ONE,
      'COMPLETED',
      true,
      [],
    );
    expired.allowedActions = [{
      code: 'REEVALUATE_SAME_CONTENT',
      enabled: false,
      disabledReason: 'SOURCE_EXPIRED',
    }];
    vi.mocked(pushApi.getPushRowDetail).mockResolvedValue(expired);
    const { result } = renderHook(
      () => usePushRowExecutionActions(RUN_ID),
      { wrapper },
    );

    act(() => action(result.current.getExecutionActionItems([{
      rowId: ROW_ONE,
      rowEvaluationId: EVALUATION_ONE,
      evaluationStatus: 'COMPLETED',
      latestIsBatch: true,
    }]), 'push-row-start-checks').onClick?.());

    await waitFor(() => expect(pushApi.getPushRowDetail)
      .toHaveBeenCalledTimes(1));
    expect(pushApi.createPushRowEvaluation).not.toHaveBeenCalled();
    expect(toast.error).toHaveBeenCalledWith(
      'Срок хранения исходных данных истёк · пропущено: 1 · ошибок: 0',
    );
  });
});
