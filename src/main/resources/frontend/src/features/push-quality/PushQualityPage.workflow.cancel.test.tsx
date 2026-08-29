import {
  fireEvent,
  screen,
  waitFor,
} from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import {
  confirmActionMock,
  draft,
  getPushApi,
  renderPage,
  retryable,
  waitForUploadReady,
} from './PushQualityPage.testHarness';

const pushApi = getPushApi();

describe('PushQualityPage workflow cancellation', () => {
  it('requires confirmation and preserves the cancelled run diagnostics', async () => {
    vi.mocked(pushApi.getPushEvaluationStatus)
      .mockResolvedValue(retryable);
    confirmActionMock.mockResolvedValue(true);
    const view = renderPage();
    await waitForUploadReady();
    const input = view.container.querySelector(
      'input[type="file"]',
    ) as HTMLInputElement;
    fireEvent.change(input, {
      target: {
        files: [new File(['a,b,c'], 'pushes.csv', { type: 'text/csv' })],
      },
    });
    const startButton = await screen.findByRole('button', {
      name: 'Запустить аудит',
    });
    await waitFor(() => expect(
      (startButton as HTMLButtonElement).disabled,
    ).toBe(false));
    fireEvent.click(startButton);
    const cancelButton = await screen.findByRole('button', {
      name: 'Отменить аудит',
    });
    expect(cancelButton.closest('[data-push-quality-navigation-row="true"]'))
      .toBeTruthy();
    fireEvent.click(cancelButton);

    expect(confirmActionMock).toHaveBeenCalledTimes(1);
    await waitFor(() => expect(
      pushApi.cancelPushEvaluation,
    ).toHaveBeenCalledWith(draft.runId));
    await waitFor(() => expect(screen.queryByRole('button', {
      name: 'Отменить аудит',
    })).toBeNull());
    expect(screen.queryByText('Аудит отменён')).toBeNull();
    expect(screen.queryByText('DETERMINISTIC_TIMEOUT')).toBeNull();
  });
});
