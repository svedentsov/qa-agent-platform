import {
  fireEvent,
  screen,
  within,
  waitFor,
} from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import type { PushEvaluationResponse } from './types';
import {
  cancelled,
  completed,
  confirmActionMock,
  getPushApi,
  renderPage,
  retryable,
  sourceRow,
  sourceRowsPage,
} from './PushQualityPage.testHarness';

const pushApi = getPushApi();

describe('PushQualityPage workflow commands', () => {
  it('pauses after the current row and resumes the same run checkpoint', async () => {
    const active: PushEvaluationResponse = {
      ...retryable,
      allowedActions: ['PAUSE', 'CANCEL'],
      job: {
        ...retryable.job!,
        status: 'CLAIMED',
        pauseRequestedAt: null,
      },
    };
    const paused: PushEvaluationResponse = {
      ...active,
      allowedActions: ['RESUME', 'CANCEL'],
      job: {
        ...active.job,
        status: 'PAUSED',
        pauseRequestedAt: '2026-07-28T00:03:30Z',
      },
    };
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue(active);
    vi.mocked(pushApi.pausePushEvaluation).mockResolvedValue(paused);
    vi.mocked(pushApi.resumePushEvaluation).mockResolvedValue(active);
    const view = renderPage(active.runId);

    const pauseButton = await screen.findByRole('button', {
      name: 'Поставить на паузу',
    });
    expect(pauseButton.closest('[data-push-quality-navigation-row="true"]'))
      .toBeTruthy();
    const cancelButton = screen.getByRole('button', {
      name: 'Отменить аудит',
    });
    expect(cancelButton.closest('[data-push-quality-navigation-row="true"]'))
      .toBeTruthy();
    expect(cancelButton.compareDocumentPosition(pauseButton)
      & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    fireEvent.click(pauseButton);
    await waitFor(() => expect(pushApi.pausePushEvaluation)
      .toHaveBeenCalledWith(active.runId));
    const resumeButton = await screen.findByRole('button', {
      name: 'Возобновить аудит',
    });
    expect(resumeButton.closest('[data-push-quality-navigation-row="true"]'))
      .toBeTruthy();
    fireEvent.click(resumeButton);
    await waitFor(() => expect(pushApi.resumePushEvaluation)
      .toHaveBeenCalledWith(active.runId));
    expect(await screen.findByRole('button', {
      name: 'Поставить на паузу',
    })).toBeTruthy();
    expect(view.container.textContent).not.toContain('Текущий файл');
  });

  it('offers row commands only for directly executable table records', async () => {
    const repeatableRun: PushEvaluationResponse = {
      ...completed,
      allowedActions: ['RESCORE'],
    };
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue(repeatableRun);
    vi.mocked(pushApi.getPushEvaluationRows).mockResolvedValue({
      ...sourceRowsPage,
      runId: repeatableRun.runId,
    });
    renderPage(repeatableRun.runId);

    const sourceRowsTable = await screen.findByRole('table', {
      name: 'Строки загруженного файла',
    });
    const sourceTableRow = within(sourceRowsTable)
      .getByText(sourceRow.content.title)
      .closest('[data-table-row]');
    expect(sourceTableRow).toBeTruthy();

    fireEvent.contextMenu(sourceTableRow as HTMLElement, {
      clientX: 240,
      clientY: 180,
    });

    expect(screen.getByRole('menuitem', {
      name: 'Запустить проверки',
    }).getAttribute('disabled')).not.toBeNull();
    expect(screen.getByRole('menuitem', {
      name: 'Перезапустить проверки',
    }).getAttribute('disabled')).toBeNull();
    expect(screen.getByRole('menuitem', {
      name: 'Остановить проверки',
    }).getAttribute('disabled')).toBeNull();
    expect(screen.queryByRole('menuitem', {
      name: /проверки аудита/,
    })).toBeNull();

    fireEvent.keyDown(screen.getByRole('menu'), { key: 'Escape' });
    await waitFor(() => expect(screen.queryByRole('menu')).toBeNull());
    const unavailableMetricsTable = await screen.findByRole('table', {
      name: 'Недоступные, пустые и частичные продуктовые метрики',
    });
    const metricTableRow = unavailableMetricsTable.querySelector(
      '[data-table-row="true"]',
    );
    expect(metricTableRow).toBeTruthy();

    fireEvent.contextMenu(metricTableRow as HTMLElement, {
      clientX: 320,
      clientY: 240,
    });
    expect(within(screen.getByRole('menu')).queryByRole('menuitem', {
      name: /проверки/,
    })).toBeNull();
    expect(pushApi.rescorePushEvaluation).not.toHaveBeenCalled();
    expect(pushApi.retryPushEvaluation).not.toHaveBeenCalled();
    expect(pushApi.cancelPushEvaluation).not.toHaveBeenCalled();
  });

  it('creates a new immutable full-batch run from a cancelled run', async () => {
    vi.mocked(pushApi.getPushEvaluationStatus)
      .mockResolvedValue(cancelled);
    confirmActionMock.mockResolvedValue(true);
    const view = renderPage(cancelled.runId);

    const rescoreButton = await screen.findByRole('button', {
      name: 'Повторить весь аудит',
    });
    expect(rescoreButton.closest('[data-push-quality-navigation-row="true"]'))
      .toBeTruthy();
    fireEvent.click(rescoreButton);

    expect(confirmActionMock).toHaveBeenCalledWith(expect.objectContaining({
      message: expect.stringContaining(
        'Исходный запуск и его диагностика не изменятся',
      ),
    }));
    await waitFor(() => expect(
      pushApi.rescorePushEvaluation,
    ).toHaveBeenCalledWith(
      cancelled.runId,
      expect.any(String),
    ));
    const created = await vi.mocked(
      pushApi.rescorePushEvaluation,
    ).mock.results[0].value;
    vi.mocked(pushApi.getPushEvaluationStatus)
      .mockResolvedValue(created);
    view.rerenderRun(created.runId);
    expect(await screen.findByRole('complementary', {
      name: 'Сводка аудита',
    })).toBeTruthy();
    expect(screen.queryByLabelText('Связи повторного запуска')).toBeNull();
    expect(screen.queryByText('Полный повторный расчёт')).toBeNull();
  });

  it('treats the route run as authoritative across back navigation', async () => {
    const parentRun: PushEvaluationResponse = {
      ...cancelled,
      runId: '20000000-0000-0000-0000-000000000010',
      runType: 'INITIAL',
      parentRunId: null,
      rootRunId: null,
    };
    const childRun: PushEvaluationResponse = {
      ...cancelled,
      runId: '20000000-0000-0000-0000-000000000011',
      runType: 'FULL_RESCORE',
      parentRunId: parentRun.runId,
      rootRunId: parentRun.runId,
    };
    vi.mocked(pushApi.getPushEvaluationStatus)
      .mockImplementation(async (runId) => (
        runId === childRun.runId ? childRun : parentRun
      ));
    const view = renderPage(childRun.runId);

    await waitFor(() => expect(pushApi.getPushEvaluationStatus)
      .toHaveBeenCalledWith(childRun.runId));
    expect(screen.queryByText('Полный повторный расчёт')).toBeNull();

    view.rerenderRun(parentRun.runId);

    expect(screen.queryByText(childRun.runId)).toBeNull();
    await waitFor(() => expect(pushApi.getPushEvaluationStatus)
      .toHaveBeenCalledWith(parentRun.runId));
    expect(screen.queryByText(parentRun.runId)).toBeNull();
    expect(screen.queryByText('Полный повторный расчёт')).toBeNull();
    expect(pushApi.getPushEvaluationStatus)
      .toHaveBeenCalledWith(parentRun.runId);

    view.rerenderRun();

    expect(screen.queryByText(parentRun.runId)).toBeNull();
    expect(screen.queryByText(childRun.runId)).toBeNull();
    expect(await screen.findByRole('heading', {
      name: 'Загрузите CSV или XLSX с push и пользовательскими инсайтами',
    })).toBeTruthy();
    expect(screen.queryByRole('list', { name: 'Этапы аудита' })).toBeNull();
  });
});
