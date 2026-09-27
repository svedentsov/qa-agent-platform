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
import { afterEach, describe, expect, it, vi } from 'vitest';
import toast from 'react-hot-toast';
import * as pushApi from './api';
import type { PushEvaluatorRerunOperationV1 } from './pushQualityAuditApiContract.generated';
import { pushQualityKeys } from './pushQualityQueryKeys';
import { usePushEvaluatorRerunAction } from './usePushEvaluatorRerunAction';

vi.mock('react-hot-toast', () => ({
  default: {
    error: vi.fn(),
    success: vi.fn(),
  },
}));

vi.mock('./api', () => ({
  createPushEvaluatorRerun: vi.fn(),
  getPushEvaluatorRerun: vi.fn(),
}));

const RUN_ID = '11111111-1111-4111-8111-111111111111';
const OPERATION_ID = '11111111-1111-4111-8111-111111111113';
const VERSION_ID = '11111111-1111-4111-8111-111111111114';

const accepted = (): PushEvaluatorRerunOperationV1 => ({
  operationId: OPERATION_ID,
  sourceRunId: RUN_ID,
  evaluatorCode: 'SAFE_LENGTH',
  target: { kind: 'AUDIT' },
  status: 'QUEUED',
  targetCount: 1,
  completedCount: 0,
  failedCount: 0,
  completedAt: null,
  pinnedEvaluatorVersionId: VERSION_ID,
  statusUrl: `/api/v1/push-evaluations/${RUN_ID}/evaluator-reruns/${OPERATION_ID}`,
});

const completed = (): PushEvaluatorRerunOperationV1 => ({
  ...accepted(),
  status: 'COMPLETED',
  completedCount: 1,
  completedAt: '2026-09-27T10:00:00Z',
});

const ActionHarness: React.FC = () => {
  const { getRerunActionItems } = usePushEvaluatorRerunAction(RUN_ID);
  const [action] = getRerunActionItems('SAFE_LENGTH');
  return (
    <button
      type="button"
      disabled={action.disabled}
      onClick={action.onClick}
    >
      {action.label}
    </button>
  );
};

describe('usePushEvaluatorRerunAction', () => {
  afterEach(() => {
    cleanup();
    vi.restoreAllMocks();
    vi.clearAllMocks();
  });

  it('submits one audit-scoped evaluator and polls to terminal refresh', async () => {
    vi.spyOn(globalThis.crypto, 'randomUUID').mockReturnValue(OPERATION_ID);
    vi.mocked(pushApi.createPushEvaluatorRerun).mockResolvedValue(accepted());
    vi.mocked(pushApi.getPushEvaluatorRerun).mockResolvedValue(completed());
    const queryClient = new QueryClient({
      defaultOptions: { queries: { retry: false } },
    });
    const invalidate = vi.spyOn(queryClient, 'invalidateQueries');
    render(
      <QueryClientProvider client={queryClient}>
        <ActionHarness />
      </QueryClientProvider>,
    );

    await act(async () => {
      fireEvent.click(screen.getByRole('button', { name: 'Запуск проверки' }));
    });

    await waitFor(() => {
      expect(pushApi.createPushEvaluatorRerun).toHaveBeenCalledWith(
        RUN_ID,
        { evaluatorCode: 'SAFE_LENGTH', target: { kind: 'AUDIT' } },
        OPERATION_ID,
      );
      expect(pushApi.getPushEvaluatorRerun).toHaveBeenCalledWith(
        RUN_ID,
        OPERATION_ID,
      );
      expect(toast.success).toHaveBeenCalledWith('Повторная проверка завершена · Завершена · 1/1');
    });

    expect(invalidate).toHaveBeenCalledWith({
      queryKey: pushQualityKeys.evaluatorResultsSummary(RUN_ID),
    });
    expect(invalidate).toHaveBeenCalledWith({
      queryKey: ['push-quality-all-evaluator-rows', RUN_ID],
    });
    expect(invalidate.mock.calls.some(([filters]) => (
      filters.queryKey?.[0] === 'push-quality-row'
    ))).toBe(false);
    queryClient.clear();
  });
});
