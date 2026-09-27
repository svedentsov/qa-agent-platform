import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { afterEach, beforeAll, beforeEach, describe, expect, it, vi } from 'vitest';
import * as scheduleApi from '../api/scheduleApi';
import {
  ScheduleFailureDashboardResponse,
  ScheduleReliabilityLoadDashboardResponse,
  ScheduleTimelineResponse,
} from '../types/schedule.types';
import { RouterProvider } from '../../../hooks/useRouter';
import { SchedulePage } from './SchedulePage';

vi.mock('../api/scheduleApi', () => ({
  getJobs: vi.fn(),
  getStats: vi.fn(),
  getJobExecutions: vi.fn(),
  getReliabilityLoadDashboard: vi.fn(),
  getFailureDashboard: vi.fn(),
  getFailureDetail: vi.fn(),
  getScheduleTimeline: vi.fn(),
  deleteJob: vi.fn(),
  executeJob: vi.fn(),
  cancelJob: vi.fn(),
  enableJob: vi.fn(),
  disableJob: vi.fn(),
  retryFailureNow: vi.fn(),
  cancelFailure: vi.fn(),
  escalateFailure: vi.fn(),
  createFailureIssue: vi.fn(),
  updateJobTimeout: vi.fn(),
}));

beforeAll(() => {
  class ResizeObserverMock {
    observe() {}
    unobserve() {}
    disconnect() {}
  }
  global.ResizeObserver = ResizeObserverMock as typeof ResizeObserver;
});

beforeEach(() => {
  window.history.pushState({}, '', '/schedule');
});

const reliabilityDashboard: ScheduleReliabilityLoadDashboardResponse = {
  windowStart: '2026-05-06T00:00:00Z',
  windowEnd: '2026-05-07T00:00:00Z',
  generatedAt: '2026-05-07T00:00:00Z',
  kpis: [],
  runsOverTime: [],
  durationTrend: [],
  retryDistribution: [],
  loadForecast: [],
  unstableSchedules: [],
  handlerBottlenecks: [],
  scheduleConflicts: [],
  recommendations: [],
  scheduleRows: [],
};

const richReliabilityDashboard: ScheduleReliabilityLoadDashboardResponse = {
  ...reliabilityDashboard,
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
      hint: 'Доля успешных запусков',
      thresholdWarning: 98,
      thresholdCritical: 95,
    },
    {
      id: 'runCost',
      title: 'Стоимость',
      value: 1842.47,
      unit: 'currency',
      delta: -6.4,
      direction: 'improved',
      severity: 'success',
      dataQuality: 'ok',
      hint: 'Стоимость запусков',
      thresholdWarning: null,
      thresholdCritical: null,
    },
  ],
  runsOverTime: [
    { bucketStart: '2026-05-06T01:00:00Z', successfulRuns: 12, failedRuns: 2, missedRuns: 1 },
  ],
  durationTrend: [
    { bucketStart: '2026-05-06T01:00:00Z', averageDurationMs: 145000, p95DurationMs: 982000 },
  ],
  retryDistribution: [
    { label: '1 попытка', runs: 815, percent: 65.3 },
    { label: '2 попытки', runs: 295, percent: 23.7 },
    { label: '3 попытки', runs: 95, percent: 7.6 },
    { label: '4+ попытки', runs: 42, percent: 3.4 },
  ],
  loadForecast: [
    { bucketStart: '2026-05-06T01:00:00Z', actualRuns: 1200, forecastRuns: null },
    { bucketStart: '2026-05-07T01:00:00Z', actualRuns: null, forecastRuns: 1500 },
  ],
  unstableSchedules: [
    {
      scheduledJobId: 10,
      name: 'billing.reconcile',
      handlerClass: 'com.example.BillingHandler',
      status: 'FAILED',
      enabled: true,
      reliability: 61.32,
      failedRuns: 124,
      totalRuns: 202,
      p95DurationMs: 978000,
    },
  ],
  handlerBottlenecks: [
    {
      handlerClass: 'com.example.ReportHandler',
      utilization: 92,
      totalRuns: 77,
      failedRuns: 9,
      p95DurationMs: 1122000,
      activeRuns: 3,
      estimated: true,
    },
  ],
  scheduleConflicts: [
    {
      conflictAt: '2026-05-07T00:15:00Z',
      handlerClass: null,
      scheduledJobIds: [10, 11],
      scheduleNames: ['billing.reconcile', 'report.generate'],
      reason: 'Превышена емкость ресурса: Пул обработчиков',
      estimatedLoad: 100,
      resourceCodes: ['WORKER_POOL'],
      conflictType: 'RESOURCE_CAPACITY',
      recommendation: 'Разнесите запуски или увеличьте емкость ресурса.',
    },
  ],
  recommendations: [
    {
      id: 'global-cost-retry-waste',
      severity: 'warning',
      title: 'Снизить стоимость повторных запусков',
      description: 'Стоимость запусков уже доступна в телеметрии, а доля повторных попыток повышена.',
      evidence: 'стоимость=1842.47',
      targetType: 'планировщик',
      targetId: 'глобально',
      suggestedAction: 'Сначала стабилизируйте дорогие расписания.',
      impact: 'Снижение прямых затрат выполнения',
      effort: 'medium',
      relatedScheduleIds: [10],
    },
  ],
  scheduleRows: [
    {
      scheduledJobId: 10,
      name: 'billing.reconcile',
      handlerClass: 'com.example.BillingHandler',
      reliability: 61.32,
      failedRuns: 124,
      totalRuns: 202,
      averageDurationMs: 507000,
      p95DurationMs: 978000,
      nextExecutionAt: '2026-05-07T00:07:00Z',
      trend: [90, 82, 61],
      lastFailureType: 'TIMEOUT',
      lastError: 'TimeoutError: ETIMEOUT',
      ownerTeam: 'billing-team',
      retryState: 'EXHAUSTED',
      timeoutMs: 900000,
      cost: 287.33,
      costPerSuccessfulRun: 3.68,
    },
  ],
};

const timelineDashboard: ScheduleTimelineResponse = {
  windowStart: '2026-05-13T00:00:00Z',
  windowEnd: '2026-05-14T00:00:00Z',
  generatedAt: '2026-05-13T07:30:00Z',
  now: '2026-05-13T07:30:00Z',
  timeZone: 'Europe/Moscow',
  bucketMinutes: 60,
  groups: [],
  intervals: [],
  conflicts: [],
  resourceUtilization: [],
  filters: {
    statuses: [],
    handlers: [],
    triggerTypes: [],
    targetTypes: [],
    projects: [],
  },
  summary: {
    totalJobs: 0,
    enabledJobs: 0,
    totalItems: 0,
    conflictCount: 0,
    warningCount: 0,
    criticalCount: 0,
  },
};

const failureDashboard: ScheduleFailureDashboardResponse = {
  windowStart: '2026-05-06T00:00:00Z',
  windowEnd: '2026-05-07T00:00:00Z',
  generatedAt: '2026-05-07T00:00:00Z',
  kpis: [
    {
      id: 'failuresToday',
      title: 'Сбои',
      value: 128,
      unit: 'шт.',
      delta: 23,
      direction: 'degraded',
      severity: 'critical',
      dataQuality: 'ok',
      hint: null,
    },
    {
      id: 'retryQueueSize',
      title: 'Очередь повторов',
      value: 37,
      unit: 'шт.',
      delta: 15,
      direction: 'degraded',
      severity: 'warning',
      dataQuality: 'ok',
      hint: null,
    },
  ],
  rows: [
    {
      executionId: 101,
      scheduledJobId: 7,
      jobName: 'sync-accounts-job',
      handlerClass: 'com.example.SyncAccountsHandler',
      status: 'FAILED',
      failureType: 'TIMEOUT',
      lastError: 'TimeoutError: ETIMEOUT',
      retryAttempts: 5,
      maxRetries: 5,
      retryExhausted: true,
      retryState: 'EXHAUSTED',
      nextRetryAt: null,
      timeoutMs: 30000,
      nextExecutionAt: null,
      ownerTeam: 'billing-team',
      failureClusterId: 'cluster-abcdef12',
      severity: 'critical',
      availableActions: [
        { id: 'retry_now', label: 'Повторить сейчас', enabled: true, reason: null },
        { id: 'cancel', label: 'Отменить', enabled: true, reason: null },
        { id: 'increase_timeout', label: 'Увеличить таймаут', enabled: true, reason: null },
        { id: 'escalate', label: 'Эскалировать', enabled: true, reason: null },
        { id: 'create_issue', label: 'Создать задачу', enabled: true, reason: null },
      ],
    },
  ],
  selectedFailure: {
    executionId: 101,
    scheduledJobId: 7,
    jobName: 'sync-accounts-job',
    handlerClass: 'com.example.SyncAccountsHandler',
    status: 'FAILED',
    failureType: 'TIMEOUT',
    lastError: 'TimeoutError: ETIMEOUT',
    errorMessage: 'Таймаут сервиса Accounts',
    stackTrace: 'TimeoutError: ETIMEOUT\n    at SyncAccountsHandler.run',
    resultData: '{"status":"failed","endpoint":"https://accounts.internal/api/v1/summary"}',
    failureClusterId: 'cluster-abcdef12',
    failureSignature: 'SyncAccountsHandler|TIMEOUT|accounts',
    externalService: 'AccountsService',
    externalEndpoint: 'https://accounts.internal/api/v1/summary',
    ownerTeam: 'billing-team',
    firstSeenAt: '2026-05-07T06:12:04Z',
    lastSeenAt: '2026-05-07T09:21:45Z',
    frequency: 18,
    similarFailuresCount: 18,
    retryAttempts: 5,
    maxRetries: 5,
    retryExhausted: true,
    retryState: 'EXHAUSTED',
    timeoutMs: 30000,
    nextRetryAt: null,
    retryExhaustedAt: '2026-05-07T09:21:45Z',
    retryHistory: [
      {
        attemptNumber: 1,
        status: 'FAILED',
        startedAt: '2026-05-07T06:12:04Z',
        finishedAt: '2026-05-07T06:12:34Z',
        durationMs: 30000,
        errorMessage: 'TimeoutError: ETIMEOUT',
        failureType: 'TIMEOUT',
        timedOut: true,
      },
    ],
    relatedExecutions: [],
    availableActions: [
      { id: 'retry_now', label: 'Повторить сейчас', enabled: true, reason: null },
      { id: 'increase_timeout', label: 'Увеличить таймаут', enabled: true, reason: null },
      { id: 'escalate', label: 'Эскалировать', enabled: true, reason: null },
      { id: 'create_issue', label: 'Создать задачу', enabled: true, reason: null },
    ],
  },
  page: {
    totalRows: 1,
    limit: 25,
    offset: 0,
  },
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
      <RouterProvider>
        <SchedulePage />
      </RouterProvider>
    </QueryClientProvider>
  );
};

describe('Дашборд сбоев расписаний', () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('показывает полноширинную оболочку с описанием и без верхнего счётчика', async () => {
    vi.mocked(scheduleApi.getJobs).mockResolvedValue([]);
    vi.mocked(scheduleApi.getStats).mockResolvedValue({
      totalJobs: 0,
      enabledJobs: 0,
      runningJobs: 0,
      completedToday: 0,
      failedToday: 0,
    });
    vi.mocked(scheduleApi.getScheduleTimeline).mockResolvedValue(timelineDashboard);
    vi.mocked(scheduleApi.getReliabilityLoadDashboard).mockResolvedValue(reliabilityDashboard);
    vi.mocked(scheduleApi.getFailureDashboard).mockResolvedValue(failureDashboard);

    const { container } = renderPage();

    await waitFor(() => expect(scheduleApi.getScheduleTimeline).toHaveBeenCalled());

    expect(screen.getByRole('heading', { name: 'Расписание задач' })).toBeTruthy();
    expect(screen.getByText('Планирование и выполнение')).toBeTruthy();
    expect(screen.queryByText(/0 всего/)).toBeNull();
    expect(container.querySelector('[data-schedule-page="true"]')).toBeTruthy();
    expect(container.querySelector('[data-schedule-content="true"]')).toBeTruthy();
    const headerTabs = container.querySelector('[data-elevenlabs-tabs="true"]');
    const timelineTab = screen.getByRole('tab', { name: 'Лента' });
    expect(headerTabs?.classList.contains('elevenlabs-tabs')).toBe(true);
    expect(headerTabs?.querySelector('[role="tablist"]')).toBeTruthy();
    expect(headerTabs?.parentElement?.getAttribute('data-schedule-content')).toBe('true');
    expect(timelineTab.getAttribute('aria-selected')).toBe('true');
    expect(timelineTab.tabIndex).toBe(0);
    const failuresTab = screen.getByRole('tab', { name: 'Сбои' });
    expect(failuresTab.getAttribute('aria-selected')).toBe('false');
    expect(failuresTab.tabIndex).toBe(-1);
  });

  it('показывает triage сбоев без действий импорта и экспорта', async () => {
    vi.mocked(scheduleApi.getJobs).mockResolvedValue([]);
    vi.mocked(scheduleApi.getStats).mockResolvedValue({
      totalJobs: 0,
      enabledJobs: 0,
      runningJobs: 0,
      completedToday: 0,
      failedToday: 0,
    });
    vi.mocked(scheduleApi.getScheduleTimeline).mockResolvedValue(timelineDashboard);
    vi.mocked(scheduleApi.getReliabilityLoadDashboard).mockResolvedValue(reliabilityDashboard);
    vi.mocked(scheduleApi.getFailureDashboard).mockResolvedValue(failureDashboard);

    window.history.pushState({}, '', '/schedule/failures');
    renderPage();

    await waitFor(() => expect(scheduleApi.getFailureDashboard).toHaveBeenCalled());

    expect(screen.getAllByText('sync-accounts-job').length).toBeGreaterThan(0);
    expect(screen.getAllByText('cluster-abcdef12').length).toBeGreaterThan(0);
    expect(screen.getByText('AccountsService')).toBeTruthy();
    expect(screen.getAllByText(/ETIMEOUT/).length).toBeGreaterThan(0);
    expect(screen.queryByText(/Export|Import|Экспорт|Импорт/i)).toBeNull();
  });

  it('оставляет панель пустой после сброса выбранного сбоя', async () => {
    vi.mocked(scheduleApi.getJobs).mockResolvedValue([]);
    vi.mocked(scheduleApi.getStats).mockResolvedValue({
      totalJobs: 0,
      enabledJobs: 0,
      runningJobs: 0,
      completedToday: 0,
      failedToday: 0,
    });
    vi.mocked(scheduleApi.getScheduleTimeline).mockResolvedValue(timelineDashboard);
    vi.mocked(scheduleApi.getReliabilityLoadDashboard).mockResolvedValue(reliabilityDashboard);
    vi.mocked(scheduleApi.getFailureDashboard).mockResolvedValue(failureDashboard);

    window.history.pushState({}, '', '/schedule/failures');
    renderPage();

    const close = await screen.findByRole('button', { name: 'Сбросить выбор сбоя' });
    fireEvent.click(close);

    const panel = screen.getByRole('complementary', { name: 'Детали сбоя' });
    expect(panel.querySelector('[data-details-drawer-heading]')?.textContent).toBe('Сбой не выбран');
    expect(screen.queryByRole('button', { name: 'Сбросить выбор сбоя' })).toBeNull();
  });

  it('показывает панель надежности со стоимостью, ресурсными конфликтами и рекомендациями', async () => {
    vi.mocked(scheduleApi.getJobs).mockResolvedValue([]);
    vi.mocked(scheduleApi.getStats).mockResolvedValue({
      totalJobs: 0,
      enabledJobs: 0,
      runningJobs: 0,
      completedToday: 0,
      failedToday: 0,
    });
    vi.mocked(scheduleApi.getScheduleTimeline).mockResolvedValue(timelineDashboard);
    vi.mocked(scheduleApi.getReliabilityLoadDashboard).mockResolvedValue(richReliabilityDashboard);
    vi.mocked(scheduleApi.getFailureDashboard).mockResolvedValue(failureDashboard);

    window.history.pushState({}, '', '/schedule/reliability');
    renderPage();

    await waitFor(() => expect(scheduleApi.getReliabilityLoadDashboard).toHaveBeenCalled());

    expect(screen.getByText('Расписания: надежность и нагрузка')).toBeTruthy();
    expect(screen.getAllByText('billing.reconcile').length).toBeGreaterThan(0);
    expect(screen.getByText('WORKER_POOL')).toBeTruthy();
    expect(screen.getByText(/Снизить стоимость повторных запусков/)).toBeTruthy();
    expect(screen.getByText('$287,33')).toBeTruthy();
    expect(screen.queryByText(/Export|Import|Экспорт|Импорт/i)).toBeNull();
  });
});
