import {
  act,
  fireEvent,
  screen,
  within,
  waitFor,
} from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import type {
  PushEvaluationHistoryItem,
  PushEvaluationResponse,
} from './types';
import {
  cancelled,
  completed,
  confirmActionMock,
  draft,
  getPushApi,
  historyItem,
  mappingRequiredDraft,
  openRunTab,
  project,
  renderPage,
  retryable,
  secondProject,
  sourceRow,
  sourceRowsPage,
  started,
  waitForUploadReady,
} from './PushQualityPage.testHarness';

const pushApi = getPushApi();

describe('PushQualityPage workflow lifecycle', () => {
  it('keeps upload as a draft and starts only after the explicit action', async () => {
    const view = renderPage();
    expect(await screen.findByRole('heading', {
      name: 'Загрузите CSV с push-сообщениями',
    })).toBeTruthy();
    expect(screen.getByRole('button', {
      name: 'Загрузить файлы',
    })).toBeTruthy();
    expect(screen.queryByText('Необязательные колонки Tone of Voice (v3)'))
      .toBeNull();
    expect(screen.getByRole('combobox', {
      name: 'Разделы аудита push-контента',
    })).toBeTruthy();
    expect(screen.queryByText('Профиль оценки')).toBeNull();
    expect(screen.queryByRole('list', { name: 'Этапы аудита' })).toBeNull();

    await waitForUploadReady();
    const input = view.container.querySelector(
      'input[type="file"]',
    ) as HTMLInputElement;
    const file = new File(
      ['user_id,title,description\nrecipient-1,Скидка,Только сегодня'],
      'pushes.csv',
      { type: 'text/csv' },
    );
    fireEvent.change(input, { target: { files: [file] } });

    expect(await screen.findByText(
      /Файл загружен — оценка ещё не запущена/,
    )).toBeTruthy();
    expect(pushApi.uploadPushEvaluationCsv)
      .toHaveBeenCalledWith(project.id, file);
    expect(pushApi.startPushEvaluation).not.toHaveBeenCalled();
    expect(screen.getByText('recipient-1')).toBeTruthy();

    const startButton = await screen.findByRole('button', {
      name: 'Запустить аудит',
    });
    await waitFor(() => expect(
      (startButton as HTMLButtonElement).disabled,
    ).toBe(false));
    fireEvent.click(startButton);

    await waitFor(() => {
      expect(pushApi.startPushEvaluation).toHaveBeenCalledTimes(1);
    });
    expect(pushApi.startPushEvaluation).toHaveBeenCalledWith(
      expect.objectContaining({
        ...draft,
        apiVersion: 'v1',
      }),
      expect.objectContaining({
        columnMapping: draft.preflight.proposedColumnMapping,
        evaluationProfileId:
          '30000000-0000-0000-0000-000000000001',
        campaignType: 'promo',
        locale: 'ru-RU',
        platform: 'ANDROID',
      }),
      expect.any(String),
    );
    expect(await screen.findByRole('heading', {
      name: 'Проверяем структуру и данные',
    })).toBeTruthy();
  });

  it('preselects the default profile even when it is not first in the catalog', async () => {
    const firstProfile = {
      id: '30000000-0000-0000-0000-000000000010',
      profileFamilyId: '30000000-0000-0000-0000-000000000011',
      name: 'First non-default profile',
      version: 1,
      defaultProfile: false,
      aiMode: 'ADVISORY' as const,
      apiVersion: 'v1' as const,
    };
    const defaultProfile = {
      ...firstProfile,
      id: '30000000-0000-0000-0000-000000000020',
      profileFamilyId: '30000000-0000-0000-0000-000000000021',
      name: 'Default Tone of Voice profile',
      version: 2,
      defaultProfile: true,
      apiVersion: 'v1' as const,
    };
    vi.mocked(pushApi.listPushEvaluationProfiles)
      .mockResolvedValue([firstProfile, defaultProfile]);
    const view = renderPage();
    await waitForUploadReady();
    await waitFor(() => expect(pushApi.listPushEvaluationProfiles)
      .toHaveBeenCalledWith(project.id));
    const input = view.container.querySelector(
      'input[type="file"]',
    ) as HTMLInputElement;
    const file = new File(
      ['user_id,title,description\nu-1,Title,Body'],
      'default-profile.csv',
      { type: 'text/csv' },
    );

    fireEvent.change(input, { target: { files: [file] } });

    await waitFor(() => expect(pushApi.uploadPushEvaluationCsv)
      .toHaveBeenCalledWith(project.id, file));
    expect(await screen.findByRole('option', {
      name: 'Default Tone of Voice profile · v2 · По умолчанию',
      selected: true,
    })).toBeTruthy();
  });

  it('uploads every selected profile through the canonical V1 transport', async () => {
    const v1Profile = {
      id: '30000000-0000-0000-0000-000000000001',
      profileFamilyId: '30000000-0000-0000-0000-000000000011',
      name: 'Legacy profile',
      version: 1,
      defaultProfile: true,
      aiMode: 'ADVISORY' as const,
      apiVersion: 'v1' as const,
    };
    const v3Profile = {
      ...v1Profile,
      id: '30000000-0000-0000-0000-000000000003',
      name: 'Tone of Voice profile',
      version: 3,
      defaultProfile: false,
      apiVersion: 'v1' as const,
    };
    vi.mocked(pushApi.listPushEvaluationProfiles)
      .mockResolvedValue([v1Profile, v3Profile]);
    const view = renderPage();
    await waitForUploadReady();
    await waitFor(() => expect(pushApi.listPushEvaluationProfiles)
      .toHaveBeenCalledWith(project.id));
    await act(async () => {
      await vi.mocked(pushApi.listPushEvaluationProfiles).mock.results[0].value;
    });
    const file = new File(
      ['user_id,title,description\nu-1,Title,Body'],
      'transport.csv',
      { type: 'text/csv' },
    );
    const input = view.container.querySelector(
      'input[type="file"]',
    ) as HTMLInputElement;

    fireEvent.change(input, { target: { files: [file] } });
    await waitFor(() => expect(pushApi.uploadPushEvaluationCsv)
      .toHaveBeenCalledTimes(1));
    await act(async () => {
      await vi.mocked(pushApi.uploadPushEvaluationCsv).mock.results[0].value;
    });
    const v3ProfileOption = await screen.findByRole('option', {
      name: /Tone of Voice profile/,
    });
    fireEvent.change(v3ProfileOption.parentElement!, {
      target: { value: v3Profile.id },
    });

    await waitFor(() => expect(pushApi.uploadPushEvaluationCsv)
      .toHaveBeenCalledTimes(2));
    expect(vi.mocked(pushApi.uploadPushEvaluationCsv).mock.calls).toEqual([
      [project.id, file],
      [project.id, file],
    ]);
    const startButton = await screen.findByRole('button', {
      name: 'Запустить аудит',
    });
    await waitFor(() => expect(
      (startButton as HTMLButtonElement).disabled,
    ).toBe(false));
    fireEvent.click(startButton);

    await waitFor(() => expect(pushApi.startPushEvaluation)
      .toHaveBeenCalledTimes(1));
    expect(pushApi.startPushEvaluation).toHaveBeenCalledWith(
      expect.objectContaining({ apiVersion: 'v1' }),
      expect.objectContaining({ evaluationProfileId: v3Profile.id }),
      expect.any(String),
    );
  });

  it('ignores a late upload response after the project changes', async () => {
    let resolveUpload!: (value: PushEvaluationResponse) => void;
    const pendingUpload = new Promise<PushEvaluationResponse>((resolve) => {
      resolveUpload = resolve;
    });
    vi.mocked(pushApi.listPushEvaluationProjects)
      .mockResolvedValue([project, secondProject]);
    vi.mocked(pushApi.uploadPushEvaluationCsv)
      .mockReturnValue(pendingUpload);

    const view = renderPage();
    await waitForUploadReady();
    const input = view.container.querySelector(
      'input[type="file"]',
    ) as HTMLInputElement;
    expect(input.hidden).toBe(true);

    fireEvent.change(input, {
      target: {
        files: [new File(['a,b,c'], 'pushes.csv', { type: 'text/csv' })],
      },
    });
    await waitFor(() => expect(input.disabled).toBe(true));

    const secondProjectButton = screen.getByText(secondProject.name)
      .closest('[role="button"]');
    expect(secondProjectButton).toBeTruthy();
    fireEvent.click(secondProjectButton!);
    await waitForUploadReady();

    await act(async () => {
      resolveUpload(draft);
      await pendingUpload;
    });

    expect(screen.queryByText(
      /Файл загружен — оценка ещё не запущена/,
    )).toBeNull();
    expect(screen.getByRole('button', {
      name: 'Загрузить файлы',
    })).toBeTruthy();
  });

  it('enables explicit start after a user fixes a mapping-required draft', async () => {
    vi.mocked(pushApi.uploadPushEvaluationCsv)
      .mockResolvedValue(mappingRequiredDraft);
    const view = renderPage();
    await waitForUploadReady();
    const input = view.container.querySelector(
      'input[type="file"]',
    ) as HTMLInputElement;
    const file = new File(
      ['recipient,title,message\nrecipient-1,Скидка,Только сегодня'],
      'mapping.csv',
      { type: 'text/csv' },
    );
    fireEvent.change(input, { target: { files: [file] } });

    const startButton = await screen.findByRole('button', {
      name: 'Запустить аудит',
    });
    expect((startButton as HTMLButtonElement).disabled).toBe(true);
    fireEvent.change(screen.getByLabelText('Контекст кампании (необязательно)'), {
      target: { value: 'Контекст должен сохраниться' },
    });
    fireEvent.change(screen.getByLabelText('Идентификатор получателя'), {
      target: { value: 'recipient' },
    });
    fireEvent.change(screen.getByLabelText('Описание'), {
      target: { value: 'message' },
    });

    await waitFor(() => expect(
      (startButton as HTMLButtonElement).disabled,
    ).toBe(false));
    expect(screen.getByDisplayValue('Контекст должен сохраниться')).toBeTruthy();
    expect(pushApi.startPushEvaluation).not.toHaveBeenCalled();
    fireEvent.click(startButton);

    await waitFor(() => {
      expect(pushApi.startPushEvaluation).toHaveBeenCalledTimes(1);
    });
    expect(pushApi.startPushEvaluation).toHaveBeenCalledWith(
      expect.objectContaining({
        ...mappingRequiredDraft,
        apiVersion: 'v1',
      }),
      expect.objectContaining({
        columnMapping: {
          userId: 'recipient',
          title: 'title',
          description: 'message',
        },
        campaignContext: 'Контекст должен сохраниться',
      }),
      expect.any(String),
    );
  });

  it('keeps the configured draft visible when start fails', async () => {
    vi.mocked(pushApi.startPushEvaluation)
      .mockRejectedValue(new Error('DRAFT_VERSION_MISMATCH'));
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

    expect(await screen.findByText(
      'Не удалось выполнить запрос. Техническая причина: '
      + 'DRAFT_VERSION_MISMATCH',
    )).toBeTruthy();
    expect(screen.getByRole('heading', { name: 'Настройте аудит' }))
      .toBeTruthy();
    expect(screen.queryByText('Шаг 2')).toBeNull();
    expect(screen.queryByText('Предварительная проверка')).toBeNull();
    expect(screen.getByDisplayValue('ru-RU')).toBeTruthy();
  });

  it('shows persisted diagnostics and retries only the retryable stage', async () => {
    vi.mocked(pushApi.getPushEvaluationStatus)
      .mockResolvedValue(retryable);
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
    await waitFor(() => expect(view.queryClient.getQueryData(
      ['push-quality-run', draft.runId],
    )).toEqual(started));
    await view.queryClient.refetchQueries({
      queryKey: ['push-quality-run', draft.runId],
    });

    expect(await screen.findByText('Ожидает повтора')).toBeTruthy();
    expect(screen.getByText('1 из 3 строк')).toBeTruthy();
    expect(screen.getAllByText('DETERMINISTIC_TIMEOUT').length)
      .toBeGreaterThan(0);
    expect(screen.getByText('VALIDATION_COMPLETED')).toBeTruthy();

    fireEvent.click(screen.getByRole('button', {
      name: 'Повторить этап',
    }));
    await waitFor(() => expect(
      pushApi.retryPushEvaluation,
    ).toHaveBeenCalledWith(draft.runId, expect.any(String)));
    expect(vi.mocked(pushApi.retryPushEvaluation).mock.calls[0][1]).toMatch(
      /^push-op-v1:run-retry:g1:[0-9a-f-]{36}$/,
    );
  });

  it('replays a lost retry response and rotates after the job advances', async () => {
    const advancedRetryable: PushEvaluationResponse = {
      ...retryable,
      job: {
        ...retryable.job!,
        attemptCount: 3,
        nextAttemptAt: '2026-07-28T00:04:00Z',
      },
    };
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue(retryable);
    vi.mocked(pushApi.retryPushEvaluation)
      .mockRejectedValueOnce(new TypeError('Failed to fetch'))
      .mockResolvedValue({
        runId: retryable.runId,
        command: 'RETRY_TECHNICAL_FAILURE',
        runStatus: 'EVALUATING',
        jobStatus: 'QUEUED',
        checkpointRowNumber: 1,
        reasonCode: 'TECHNICAL_RETRY_QUEUED',
        occurredAt: '2026-07-28T00:04:00Z',
        statusUrl: retryable.statusUrl,
      });

    const view = renderPage(retryable.runId);
    const retryButton = await screen.findByRole('button', {
      name: 'Повторить этап',
    });
    fireEvent.click(retryButton);
    await waitFor(() => expect(
      pushApi.retryPushEvaluation,
    ).toHaveBeenCalledTimes(1));
    await waitFor(() => expect(
      (retryButton as HTMLButtonElement).disabled,
    ).toBe(false));

    vi.mocked(pushApi.getPushEvaluationStatus)
      .mockResolvedValue(advancedRetryable);
    fireEvent.click(retryButton);
    await waitFor(() => expect(
      pushApi.retryPushEvaluation,
    ).toHaveBeenCalledTimes(2));
    const firstKey = vi.mocked(
      pushApi.retryPushEvaluation,
    ).mock.calls[0][1];
    const replayedKey = vi.mocked(
      pushApi.retryPushEvaluation,
    ).mock.calls[1][1];
    expect(firstKey).toMatch(
      /^push-op-v1:run-retry:g1:[0-9a-f-]{36}$/,
    );
    expect(replayedKey).toBe(firstKey);
    await waitFor(() => expect(view.queryClient.getQueryData(
      ['push-quality-run', retryable.runId],
    )).toEqual(advancedRetryable));
    await waitFor(() => expect(
      (retryButton as HTMLButtonElement).disabled,
    ).toBe(false));

    fireEvent.click(retryButton);
    await waitFor(() => expect(
      pushApi.retryPushEvaluation,
    ).toHaveBeenCalledTimes(3));
    const advancedKey = vi.mocked(
      pushApi.retryPushEvaluation,
    ).mock.calls[2][1];
    expect(advancedKey).toMatch(
      /^push-op-v1:run-retry:g2:[0-9a-f-]{36}$/,
    );
    expect(advancedKey).not.toBe(firstKey);
  });

  it('derives live row count and percentage from the current job checkpoint', async () => {
    const liveRun: PushEvaluationResponse = {
      ...started,
      totalRows: 100_000,
      progress: 0,
      processedRows: 0,
      job: {
        status: 'RUNNING',
        checkpointRowNumber: 32_768,
        attemptCount: 1,
        nextAttemptAt: null,
        failureCode: null,
      },
    };
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue(liveRun);

    renderPage(liveRun.runId);

    expect(await screen.findByText('33%')).toBeTruthy();
    expect(screen.getByText((_, element) => (
      element?.textContent?.replace(/\s+/g, ' ')
        === '32 768 из 100 000 строк'
    ))).toBeTruthy();
    expect(Number(screen.getByRole('progressbar', {
      name: 'Прогресс аудита',
    }).getAttribute('aria-valuenow'))).toBeCloseTo(0.32768);
    expect(screen.queryByText('Шаг 3')).toBeNull();
  });

  it('renders a completed audit as a compact status summary', async () => {
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue(completed);

    renderPage(completed.runId);

    const heading = await screen.findByRole('heading', {
      name: 'Аудит завершён',
    });
    const statusCard = heading.closest('section');
    expect(statusCard?.getAttribute('data-status')).toBe('COMPLETED');
    expect(within(statusCard!).getByText('Требует проверки')).toBeTruthy();
    expect(within(statusCard!).getByText('CSV · aaaaaaaaaaaa')).toBeTruthy();
    expect(within(statusCard!).getByText('Mobile campaigns')).toBeTruthy();
    expect(within(statusCard!).getByText('Снимок метрик:')).toBeTruthy();
    expect(within(statusCard!).getByText('Запуск:')).toBeTruthy();
    await waitFor(() => expect(statusCard?.querySelector(
      'time[datetime="2026-07-28T00:05:00Z"]',
    )).toBeTruthy());
    expect(within(statusCard!).getByRole('progressbar', {
      name: 'Прогресс аудита',
    })).toBeTruthy();
    expect(within(statusCard!).queryByText(/Итоговый вердикт:/)).toBeNull();
  });

  it('keeps the audit context in a dedicated summary rail', async () => {
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue(completed);

    const { container } = renderPage(completed.runId);

    const rail = await screen.findByRole('complementary', {
      name: 'CSV · aaaaaaaaaaaa',
    });
    expect(container.querySelector(
      '[data-run-summary="true"]',
    )).toBeTruthy();
    expect(within(rail).getByText('72')).toBeTruthy();
    expect(within(rail).getByText('из 100')).toBeTruthy();
    expect(within(rail).getByText('Требует проверки')).toBeTruthy();
    expect(within(rail).getByText('Проверено строк')).toBeTruthy();
    expect(within(rail).getByText('Версия решения')).toBeTruthy();
    expect(within(rail).queryAllByRole('separator')).toHaveLength(0);
    const provenanceToggle = within(rail).getByRole('button', {
      name: 'Показать доказательства запуска',
    });
    expect(provenanceToggle.getAttribute('aria-expanded')).toBe('false');
    fireEvent.click(provenanceToggle);
    expect(within(rail).getByRole('button', {
      name: 'Скрыть доказательства запуска',
    }).getAttribute('aria-expanded')).toBe('true');
    expect(within(rail).queryByRole('button', {
      name: 'Открыть строки файла',
    })).toBeNull();
    expect(within(rail).queryByRole('button', {
      name: 'Открыть расчёт оценки',
    })).toBeNull();
  });

  it('uses the reset checkpoint instead of a previous live-stage snapshot', async () => {
    const resetStageRun: PushEvaluationResponse = {
      ...started,
      status: 'EVALUATING',
      totalRows: 100_000,
      progress: 0.1,
      processedRows: 100_000,
      job: {
        status: 'QUEUED',
        checkpointRowNumber: 0,
        attemptCount: 0,
        nextAttemptAt: '2026-07-28T00:02:00Z',
        failureCode: null,
      },
    };
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue(resetStageRun);

    renderPage(resetStageRun.runId);

    expect(await screen.findByText('0%')).toBeTruthy();
    expect(screen.getByText((_, element) => (
      element?.textContent?.replace(/\s+/g, ' ')
        === '0 из 100 000 строк'
    ))).toBeTruthy();
    expect(screen.getByRole('progressbar', {
      name: 'Прогресс аудита',
    }).getAttribute('aria-valuenow')).toBe('0');
  });

  it('preserves persisted progress for a terminal run', async () => {
    const terminalRun: PushEvaluationResponse = {
      ...cancelled,
      progress: 0.42,
      totalRows: 100_000,
      processedRows: 42_000,
      job: {
        ...cancelled.job!,
        checkpointRowNumber: 128,
      },
    };
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue(terminalRun);

    renderPage(terminalRun.runId);

    expect(await screen.findByText('42%')).toBeTruthy();
    expect(screen.getByText((_, element) => (
      element?.textContent?.replace(/\s+/g, ' ')
        === '42 000 из 100 000 строк'
    ))).toBeTruthy();
    expect(Number(screen.getByRole('progressbar', {
      name: 'Прогресс аудита',
    }).getAttribute('aria-valuenow'))).toBeCloseTo(0.42);
  });

  it('shows paginated rows while a large run is still processing', async () => {
    vi.mocked(pushApi.getPushEvaluationStatus)
      .mockResolvedValue(retryable);
    renderPage(retryable.runId);
    await openRunTab('Строки файла');

    expect(await screen.findByRole('heading', {
      name: 'Строки файла и статусы обработки',
    })).toBeTruthy();
    expect(screen.queryByRole('heading', {
      name: 'Замечания по строкам',
    })).toBeNull();
    await waitFor(() => expect(
      pushApi.getPushEvaluationRows,
    ).toHaveBeenCalledWith(
      retryable.runId,
      {},
      0,
        20,
        undefined,
        true,
      ));
  });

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
    expect(await screen.findByRole('heading', {
      name: 'Аудит отменён',
    })).toBeTruthy();
    expect(screen.getAllByText('DETERMINISTIC_TIMEOUT').length)
      .toBeGreaterThan(0);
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
    expect(screen.getByRole('button', {
      name: 'Отменить аудит',
    }).closest('[data-push-quality-navigation-row="true"]')).toBeTruthy();
    fireEvent.click(pauseButton);
    await waitFor(() => expect(pushApi.pausePushEvaluation)
      .toHaveBeenCalledWith(active.runId));
    expect(await screen.findByText('Аудит приостановлен')).toBeTruthy();
    expect(screen.getByText('На паузе')).toBeTruthy();
    const resumeButton = screen.getByRole('button', {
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
    expect(view.container.textContent).toContain('1 из 3 строк');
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
    expect(await screen.findByLabelText(
      'Связи повторного запуска',
    )).toBeTruthy();
    expect(screen.getByText('Полный повторный расчёт')).toBeTruthy();
    expect(screen.getAllByText(cancelled.runId).length)
      .toBeGreaterThan(0);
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

    expect(await screen.findByText('Полный повторный расчёт')).toBeTruthy();
    expect(screen.getByText(childRun.runId)).toBeTruthy();

    view.rerenderRun(parentRun.runId);

    expect(screen.queryByText(childRun.runId)).toBeNull();
    expect(await screen.findByText(parentRun.runId)).toBeTruthy();
    expect(screen.queryByText('Полный повторный расчёт')).toBeNull();
    expect(pushApi.getPushEvaluationStatus)
      .toHaveBeenCalledWith(parentRun.runId);

    view.rerenderRun();

    expect(screen.queryByText(parentRun.runId)).toBeNull();
    expect(screen.queryByText(childRun.runId)).toBeNull();
    expect(await screen.findByRole('heading', {
      name: 'Загрузите CSV с push-сообщениями',
    })).toBeTruthy();
    expect(screen.queryByRole('list', { name: 'Этапы аудита' })).toBeNull();
  });

});
