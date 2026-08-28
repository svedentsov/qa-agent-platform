import {
  waitFor,
} from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { ApiError } from '../../api';
import { createQueryClient } from '../../queryClient';
import { pushQualityKeys } from './pushQualityQueryKeys';
import {
  completed,
  getPushApi,
  renderPage,
} from './PushQualityPage.testHarness';

const pushApi = getPushApi();

describe('PushQualityPage anchored snapshot recovery', () => {
  it('recovers an expired anchored snapshot without reloading the page', async () => {
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue(completed);
    const initialDashboard = await vi.mocked(pushApi.getPushDashboard)(
      completed.runId,
      {},
    );
    vi.mocked(pushApi.getPushDashboard).mockReset();
    vi.mocked(pushApi.getPushDashboard)
      .mockResolvedValueOnce({
        ...initialDashboard,
        snapshotToken: 'expired-snapshot-token',
      })
      .mockRejectedValueOnce(new ApiError(
        410,
        { detail: 'SNAPSHOT_EXPIRED' },
        'SNAPSHOT_EXPIRED',
      ))
      .mockResolvedValueOnce({
        ...initialDashboard,
        snapshotToken: 'replacement-snapshot-token',
        runDecisionVersion: initialDashboard.runDecisionVersion + 1,
      });

    const client = createQueryClient({
      defaultOptions: {
        queries: { retry: false, staleTime: 0 },
        mutations: { retry: false },
      },
    });
    renderPage(completed.runId, 0, true, client);

    await waitFor(() => expect(
      pushApi.getPushDashboard,
    ).toHaveBeenCalledTimes(1));
    await client.invalidateQueries({
      queryKey: pushQualityKeys.dashboardRoot(completed.runId),
    });

    await waitFor(() => expect(
      pushApi.getPushDashboard,
    ).toHaveBeenCalledTimes(3));
    expect(pushApi.getPushDashboard).toHaveBeenNthCalledWith(
      2,
      completed.runId,
      {},
      'expired-snapshot-token',
    );
    expect(pushApi.getPushDashboard).toHaveBeenNthCalledWith(
      3,
      completed.runId,
      {},
    );
    await waitFor(() => expect(
      pushApi.getPushEvaluationRows,
    ).toHaveBeenCalledWith(
      completed.runId,
      {},
      0,
      10,
      'replacement-snapshot-token',
      false,
    ));
  });
});
