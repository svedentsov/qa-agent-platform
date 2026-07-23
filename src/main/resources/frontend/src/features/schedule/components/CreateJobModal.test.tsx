import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { afterEach, describe, expect, it, vi } from 'vitest';
import * as scheduleApi from '../api/scheduleApi';
import { SchedulePreviewResponse } from '../types/schedule.types';
import { CreateJobModal } from './CreateJobModal';

vi.mock('../api/scheduleApi', () => ({
  previewJob: vi.fn(),
  createJob: vi.fn(),
  executeJob: vi.fn(),
}));

const preview: SchedulePreviewResponse = {
  valid: true,
  timeZone: 'Europe/Moscow',
  errors: [],
  warnings: [
    { code: 'external_source', severity: 'low', message: 'Task depends on an external source: crm' },
  ],
  nextRuns: [
    { ordinal: 1, scheduledAt: '2026-04-29T23:00:00Z', localDateTime: '2026-04-30T02:00' },
  ],
  executionEstimate: {
    estimatedDurationMs: 75000,
    maxDurationMs: 300000,
  },
  reliability: {
    maxRetries: 3,
    timeoutMs: 300000,
    enabled: true,
  },
};

const renderModal = () => {
  const queryClient = new QueryClient({
    defaultOptions: {
      queries: { retry: false },
      mutations: { retry: false },
    },
  });

  return render(
    <QueryClientProvider client={queryClient}>
      <CreateJobModal isOpen onClose={vi.fn()} onSuccess={vi.fn()} />
    </QueryClientProvider>
  );
};

describe('CreateJobModal', () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('показывает предпросмотр расписания без действий импорта и экспорта', async () => {
    vi.mocked(scheduleApi.previewJob).mockResolvedValue(preview);

    renderModal();

    await waitFor(() => expect(scheduleApi.previewJob).toHaveBeenCalled());

    expect(screen.getByText('Предпросмотр')).toBeTruthy();
    expect(screen.getByText('Расписание валидно')).toBeTruthy();
    expect(screen.getByText('Следующие 5 запусков')).toBeTruthy();
    expect(screen.getByText(/Задача зависит от внешнего источника/i)).toBeTruthy();
    expect(screen.queryByText(/Export|Import|Экспорт|Импорт|Скачать|Загрузить файл/i)).toBeNull();
  });

  it('показывает серверную ошибку рядом с полем и оставляет submit доступным для повторной проверки', async () => {
    vi.mocked(scheduleApi.previewJob).mockResolvedValue({
      ...preview,
      valid: false,
      errors: [
        { field: 'cronExpression', code: 'invalid_cron', message: 'Недопустимое cron-выражение' },
      ],
      nextRuns: [],
    });

    renderModal();

    await waitFor(() => expect(scheduleApi.previewJob).toHaveBeenCalled());
    await waitFor(() => expect(screen.getAllByText('Недопустимое cron-выражение').length).toBeGreaterThan(0));

    const saveButton = screen.getByRole('button', { name: 'Сохранить' }) as HTMLButtonElement;
    expect(saveButton.disabled).toBe(false);
    expect(screen.getByLabelText('Выражение расписания').getAttribute('aria-invalid')).toBe('true');
  });

  it('запускает задачу при отправке через кнопку сохранить и запустить', async () => {
    vi.mocked(scheduleApi.previewJob).mockResolvedValue(preview);
    vi.mocked(scheduleApi.createJob).mockResolvedValue({ id: 42 } as never);
    vi.mocked(scheduleApi.executeJob).mockResolvedValue({ id: 100, scheduledJobId: 42 } as never);

    renderModal();

    await waitFor(() => expect(scheduleApi.previewJob).toHaveBeenCalled());

    fireEvent.change(screen.getByLabelText(/^Название/), { target: { value: 'Ночной анализ' } });
    fireEvent.change(screen.getByLabelText(/^Класс обработчика/), { target: { value: 'com.example.NightlyJob' } });
    fireEvent.click(screen.getByRole('button', { name: 'Сохранить и запустить' }));

    await waitFor(() => expect(scheduleApi.createJob).toHaveBeenCalled());
    expect(scheduleApi.executeJob).toHaveBeenCalledWith(42);
  });

  it('отправляет first-class поля режима NO_AGENT в preview payload', async () => {
    vi.mocked(scheduleApi.previewJob).mockResolvedValue(preview);

    renderModal();

    await waitFor(() => expect(scheduleApi.previewJob).toHaveBeenCalled());

    fireEvent.click(screen.getByRole('radio', { name: 'NO_AGENT' }));
    fireEvent.change(screen.getByPlaceholderText('com.example.DeterministicHandler'), {
      target: { value: 'com.example.NoAgentHandler' },
    });

    await waitFor(() => {
      const payload = vi.mocked(scheduleApi.previewJob).mock.calls.at(-1)?.[0];
      expect(payload?.executionMode).toBe('NO_AGENT');
      expect(payload?.deterministicHandlerClass).toBe('com.example.NoAgentHandler');
      expect(payload?.deterministicParameters).toBe('{}');
      expect(payload?.gateHandlerClass).toBeNull();
    });
  });
});
