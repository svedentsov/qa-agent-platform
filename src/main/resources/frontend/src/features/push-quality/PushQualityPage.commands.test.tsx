import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import {
  fireEvent,
  render,
  screen,
  within,
  waitFor,
} from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { RouterProvider } from '../../hooks/useRouter';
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
  it('continues a technically failed audit using retry, not full rescore', async () => {
    const failed: PushEvaluationResponse = {
      ...retryable,
      status: 'FAILED',
      allowedActions: ['RETRY', 'RESCORE'],
      failureCode: 'DETERMINISTIC_EVALUATION_FAILED',
      job: { ...retryable.job!, status: 'FAILED' },
    };
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue(failed);
    renderPage(failed.runId);
    const button = await screen.findByRole('button', { name: 'Продолжить аудит' });
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue({
      ...retryable, allowedActions: ['PAUSE', 'CANCEL'],
    });
    fireEvent.click(button);
    await waitFor(() => expect(pushApi.retryPushEvaluation)
      .toHaveBeenCalledWith(failed.runId, expect.any(String)));
    expect(pushApi.rescorePushEvaluation).not.toHaveBeenCalled();
    await waitFor(() => expect(screen.queryByRole('button', { name: 'Продолжить аудит' })).toBeNull());
  });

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

  it('requires one evaluator choice before the source-row action runs across the audit', async () => {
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
      name: 'Запуск проверки',
    }).getAttribute('disabled')).toBeNull();
    expect(screen.queryByRole('menuitem', {
      name: 'Запустить проверки',
    })).toBeNull();
    expect(screen.queryByRole('menuitem', {
      name: 'Перезапустить проверки',
    })).toBeNull();
    expect(screen.queryByRole('menuitem', {
      name: 'Остановить проверки',
    })).toBeNull();
    expect(screen.queryByRole('menuitem', {
      name: /проверки аудита/,
    })).toBeNull();

    fireEvent.click(screen.getByRole('menuitem', {
      name: 'Запуск проверки',
    }));
    const picker = await screen.findByRole('dialog', {
      name: 'Выбрать тип проверки',
    });
    expect(within(picker).getByText(
      'Повтор выбранного типа проверки будет запущен по всем строкам этого аудита.',
    )).toBeTruthy();
    expect(within(picker).getByRole('button', {
      name: 'Запустить по аудиту',
    }).getAttribute('disabled')).not.toBeNull();
    fireEvent.click(within(picker).getByRole('button', { name: 'Отмена' }));
    await waitFor(() => expect(screen.queryByRole('dialog', {
      name: 'Выбрать тип проверки',
    })).toBeNull());
    expect(pushApi.rescorePushEvaluation).not.toHaveBeenCalled();
    expect(pushApi.retryPushEvaluation).not.toHaveBeenCalled();
    expect(pushApi.cancelPushEvaluation).not.toHaveBeenCalled();
  });

  it('requires an evaluator choice from the findings table as well', async () => {
    const { PushFindingsTable } = await import('./PushFindingsTable');
    vi.mocked(pushApi.getPushEvaluationRows).mockResolvedValue({
      ...sourceRowsPage,
      runId: completed.runId,
    });
    const client = new QueryClient({
      defaultOptions: { queries: { retry: false } },
    });

    render(
      <RouterProvider>
        <QueryClientProvider client={client}>
          <PushFindingsTable
            runId={completed.runId}
            live={false}
            sourceState="AVAILABLE"
            snapshotToken="snapshot-findings"
          />
        </QueryClientProvider>
      </RouterProvider>,
    );

    const findingsTable = await screen.findByRole('table', {
      name: 'Результаты проверки push-сообщений',
    });
    const firstRow = within(findingsTable).getByText('#7')
      .closest('[data-table-row]') as HTMLElement;
    fireEvent.contextMenu(firstRow, { clientX: 240, clientY: 180 });
    expect(screen.getAllByRole('menuitem').filter(
      menuItem => menuItem.textContent === 'Запуск проверки',
    )).toHaveLength(1);
    fireEvent.click(screen.getByRole('menuitem', {
      name: 'Запуск проверки',
    }));

    const picker = await screen.findByRole('dialog', {
      name: 'Выбрать тип проверки',
    });
    expect(within(picker).getByRole('button', {
      name: 'Запустить по аудиту',
    }).getAttribute('disabled')).not.toBeNull();
    client.clear();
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
      {
        evaluationProfileId: '30000000-0000-0000-0000-000000000001',
        evaluationProfileVersion: 1,
      },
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

  it('sends the selected replacement profile when recalculating a terminal run', async () => {
    vi.mocked(pushApi.getPushEvaluationStatus)
      .mockResolvedValue(cancelled);
    confirmActionMock.mockResolvedValue(true);
    renderPage(cancelled.runId);

    const profileSelect = await screen.findByRole('combobox', {
      name: 'Профиль оценки для пересчёта',
    });
    await waitFor(() => expect(
      (profileSelect as HTMLSelectElement).disabled,
    ).toBe(false));
    fireEvent.change(profileSelect, {
      target: {
        value: '30000000-0000-0000-0000-000000000002:4',
      },
    });

    const rescoreButton = screen.getByRole('button', {
      name: 'Пересчитать аудит с новым профилем',
    });
    fireEvent.click(rescoreButton);

    expect(confirmActionMock).toHaveBeenCalledWith(expect.objectContaining({
      title: 'Пересчитать аудит с новым профилем?',
      message: expect.stringContaining('Strict mobile quality'),
      confirmLabel: 'Пересчитать аудит',
    }));
    await waitFor(() => expect(
      pushApi.rescorePushEvaluation,
    ).toHaveBeenCalledWith(
      cancelled.runId,
      {
        evaluationProfileId: '30000000-0000-0000-0000-000000000002',
        evaluationProfileVersion: 4,
      },
      expect.any(String),
    ));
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
    expect(await screen.findByRole('button', {
      name: 'Новый аудит',
    })).toBeTruthy();
    expect(view.container.querySelector('[data-history-view="true"]'))
      .toBeTruthy();
    expect(screen.queryByRole('list', { name: 'Этапы аудита' })).toBeNull();
  });
});
