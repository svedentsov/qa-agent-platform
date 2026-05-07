import { cleanup, render, screen, waitFor } from '@testing-library/react';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { afterEach, beforeAll, describe, expect, it, vi } from 'vitest';
import * as scheduleApi from '../api/scheduleApi';
import { ScheduleReliabilityLoadDashboardResponse } from '../types/schedule.types';
import { SchedulePage } from './SchedulePage';

vi.mock('../api/scheduleApi', () => ({
  getJobs: vi.fn(),
  getStats: vi.fn(),
  getJobExecutions: vi.fn(),
  getReliabilityLoadDashboard: vi.fn(),
  deleteJob: vi.fn(),
  executeJob: vi.fn(),
}));

beforeAll(() => {
  class ResizeObserverMock {
    observe() {}
    unobserve() {}
    disconnect() {}
  }
  global.ResizeObserver = ResizeObserverMock as typeof ResizeObserver;
});

const dashboard: ScheduleReliabilityLoadDashboardResponse = {
  windowStart: '2026-05-06T00:00:00Z',
  windowEnd: '2026-05-07T00:00:00Z',
  generatedAt: '2026-05-07T00:00:00Z',
  kpis: [
    {
      id: 'successRate',
      title: 'Успешность',
      value: 98.57,
      unit: '%',
      delta: 2.35,
      direction: 'improved',
      severity: 'success',
      dataQuality: 'ok',
    },
    {
      id: 'failedRuns',
      title: 'Неудачные запуски',
      value: 342,
      unit: 'runs',
      delta: 12,
      direction: 'degraded',
      severity: 'warning',
      dataQuality: 'ok',
    },
  ],
  runsOverTime: [
    { bucketStart: '2026-05-06T00:00:00Z', successfulRuns: 10, failedRuns: 1, missedRuns: 0 },
  ],
  durationTrend: [
    { bucketStart: '2026-05-06T00:00:00Z', averageDurationMs: 120000, p95DurationMs: 300000 },
  ],
  retryDistribution: [
            { label: '1 попытка', runs: 10, percent: 90 },
            { label: '2 попытки', runs: 1, percent: 10 },
  ],
  loadForecast: [
    { bucketStart: '2026-05-06T00:00:00Z', actualRuns: 11, forecastRuns: null },
    { bucketStart: '2026-05-07T00:00:00Z', actualRuns: null, forecastRuns: 14 },
  ],
  unstableSchedules: [
    {
      scheduledJobId: 1,
      name: 'billing.reconcile',
      handlerClass: 'com.example.BillingHandler',
      reliability: 61.32,
      failedRuns: 124,
      totalRuns: 320,
      p95DurationMs: 980000,
    },
  ],
  handlerBottlenecks: [
    {
      handlerClass: 'com.example.BillingHandler',
      utilization: 89,
      totalRuns: 320,
      failedRuns: 124,
      p95DurationMs: 980000,
      activeRuns: 1,
      estimated: true,
    },
  ],
  scheduleConflicts: [
    {
      conflictAt: '2026-05-07T00:12:00Z',
      handlerClass: 'com.example.BillingHandler',
      scheduledJobIds: [1, 2],
      scheduleNames: ['billing.reconcile', 'analytics.aggregate'],
      reason: 'один временной слот',
      estimatedLoad: 120000,
    },
  ],
  recommendations: [
    {
      id: 'schedule-reliability-1',
      severity: 'critical',
      title: 'Повысить надежность расписания',
      description: 'Надежность ниже целевого порога',
      evidence: 'надежность=61.32%',
      targetType: 'расписание',
      targetId: '1',
      suggestedAction: 'Разнести расписание и проверить обработчик.',
    },
  ],
  scheduleRows: [
    {
      scheduledJobId: 1,
      name: 'billing.reconcile',
      handlerClass: 'com.example.BillingHandler',
      reliability: 61.32,
      failedRuns: 124,
      totalRuns: 320,
      averageDurationMs: 240000,
      p95DurationMs: 980000,
      nextExecutionAt: '2026-05-07T00:12:00Z',
      trend: [60, 62, 61],
    },
  ],
};

const renderPage = () => {
  const queryClient = new QueryClient({
    defaultOptions: {
      queries: { retry: false },
      mutations: { retry: false },
    },
  });

  return render(
    <QueryClientProvider client={queryClient}>
      <SchedulePage />
    </QueryClientProvider>
  );
};

describe('Дашборд надежности расписаний', () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('показывает дашборд надежности без действий импорта и экспорта', async () => {
    vi.mocked(scheduleApi.getJobs).mockResolvedValue([]);
    vi.mocked(scheduleApi.getStats).mockResolvedValue({
      totalJobs: 0,
      enabledJobs: 0,
      runningJobs: 0,
      completedToday: 0,
      failedToday: 0,
    });
    vi.mocked(scheduleApi.getReliabilityLoadDashboard).mockResolvedValue(dashboard);

    renderPage();

    await waitFor(() => expect(scheduleApi.getReliabilityLoadDashboard).toHaveBeenCalled());

    expect(await screen.findByText('Расписания: надежность и нагрузка')).toBeTruthy();
    expect(screen.getByText('Успешность')).toBeTruthy();
    expect(screen.getAllByText('billing.reconcile').length).toBeGreaterThan(0);
    expect(screen.getByText('Рекомендации')).toBeTruthy();
    expect(screen.queryByText(/Export|Import|Экспорт|Импорт|Скачать|Загрузить файл/i)).toBeNull();
  });
});
