import { cleanup, render, screen } from '@testing-library/react';
import { afterEach, beforeAll, describe, expect, it, vi } from 'vitest';
import type {
    FailedScheduledJobRow,
    ScheduleFailureDashboardResponse,
    ScheduleReliabilityLoadDashboardResponse,
    ScheduledJobResponse,
} from '../types/schedule.types';
import { ScheduleFailuresView } from './ScheduleFailuresView';
import { ScheduleListView } from './ScheduleListView';
import { ScheduleReliabilityView } from './ScheduleReliabilityView';

const job: ScheduledJobResponse = {
    id: 1,
    name: 'daily-report',
    description: 'Ежедневный отчёт',
    triggerType: 'CRON',
    cronExpression: '0 8 * * *',
    intervalMs: null,
    executeAt: null,
    timeZone: 'Europe/Moscow',
    nextExecutionAt: '2026-07-23T05:00:00Z',
    handlerClass: 'com.example.DailyReportHandler',
    parameters: null,
    status: 'PENDING',
    createdAt: '2026-07-01T00:00:00Z',
    updatedAt: '2026-07-22T00:00:00Z',
    lastExecutionAt: '2026-07-22T05:00:00Z',
    retryCount: 0,
    maxRetries: 3,
    timeoutMs: 60_000,
    enabled: true,
};

const failureRow: FailedScheduledJobRow = {
    executionId: 10,
    scheduledJobId: 1,
    jobName: job.name,
    handlerClass: job.handlerClass,
    status: 'FAILED',
    failureType: 'TIMEOUT',
    lastError: 'Время ожидания истекло',
    retryAttempts: 2,
    maxRetries: 3,
    retryExhausted: false,
    retryState: 'QUEUED',
    nextRetryAt: '2026-07-22T10:30:00Z',
    timeoutMs: 60_000,
    nextExecutionAt: null,
    ownerTeam: 'platform',
    failureClusterId: 'timeout-cluster',
    severity: 'warning',
    availableActions: [],
};

const failureDashboard: ScheduleFailureDashboardResponse = {
    windowStart: '2026-07-21T00:00:00Z',
    windowEnd: '2026-07-22T00:00:00Z',
    generatedAt: '2026-07-22T00:00:00Z',
    kpis: [],
    rows: [failureRow],
    selectedFailure: null,
    page: { totalRows: 1, limit: 25, offset: 0 },
};

const reliabilityDashboard: ScheduleReliabilityLoadDashboardResponse = {
    windowStart: '2026-07-21T00:00:00Z',
    windowEnd: '2026-07-22T00:00:00Z',
    generatedAt: '2026-07-22T00:00:00Z',
    kpis: [],
    runsOverTime: [],
    durationTrend: [],
    retryDistribution: [],
    loadForecast: [],
    unstableSchedules: [],
    handlerBottlenecks: [],
    scheduleConflicts: [],
    recommendations: [],
    scheduleRows: [{
        scheduledJobId: 1,
        name: job.name,
        handlerClass: job.handlerClass,
        status: 'WARNING',
        enabled: true,
        reliability: 97.5,
        failedRuns: 2,
        totalRuns: 80,
        averageDurationMs: 25_000,
        p95DurationMs: 45_000,
        nextExecutionAt: job.nextExecutionAt,
        trend: [99, 98, 97.5],
        lastFailureType: 'TIMEOUT',
        lastError: failureRow.lastError,
        ownerTeam: failureRow.ownerTeam,
        retryState: 'QUEUED',
        timeoutMs: 60_000,
        cost: 12.5,
        costPerSuccessfulRun: 0.16,
    }],
};

beforeAll(() => {
    class ResizeObserverMock {
        observe() {}
        unobserve() {}
        disconnect() {}
    }
    global.ResizeObserver = ResizeObserverMock as typeof ResizeObserver;
});

afterEach(cleanup);

describe('schedule table layout contract', () => {
    it('keeps list description in a dedicated column and removes the result counter', () => {
        const { container } = render(
            <ScheduleListView
                jobs={[job]}
                selectedJob={undefined}
                selectedJobId={null}
                executions={[]}
                searchTerm=""
                statusFilter={null}
                triggerTypeFilter={null}
                onSearchChange={vi.fn()}
                onStatusChange={vi.fn()}
                onTriggerTypeChange={vi.fn()}
                onResetFilters={vi.fn()}
                onSelectJob={vi.fn()}
                onExecute={vi.fn()}
                onDelete={vi.fn()}
                onCreate={vi.fn()}
            />,
        );

        expect(container.querySelector('[data-schedule-filter="list"]')).toBeTruthy();
        expect(container.querySelector('[data-schedule-table="list"]')).toBeTruthy();
        expect(screen.getByRole('columnheader', { name: 'Описание' })).toBeTruthy();
        expect(screen.queryByText('1 задач')).toBeNull();
    });

    it('splits failure diagnostics into individual columns and removes counters', () => {
        const { container } = render(
            <ScheduleFailuresView
                dashboard={failureDashboard}
                selectedFailure={null}
                isLoading={false}
                isError={false}
                window="24h"
                query=""
                status=""
                failureType=""
                selectedFailureId={null}
                actionPending={false}
                onWindowChange={vi.fn()}
                onQueryChange={vi.fn()}
                onStatusChange={vi.fn()}
                onFailureTypeChange={vi.fn()}
                onSelectFailure={vi.fn()}
                onAction={vi.fn()}
            />,
        );

        expect(container.querySelector('[data-schedule-table="failures"]')).toBeTruthy();
        expect(screen.getByRole('heading', { name: 'Сбойные задачи' })).toBeTruthy();
        expect(screen.getByRole('columnheader', { name: 'Кластер' })).toBeTruthy();
        expect(screen.getByRole('columnheader', { name: 'Последняя ошибка' })).toBeTruthy();
        expect(screen.getByRole('columnheader', { name: 'Макс. попыток' })).toBeTruthy();
        expect(screen.getByRole('columnheader', { name: 'Следующий повтор' })).toBeTruthy();
        expect(screen.queryByText('1 сбоев')).toBeNull();
        expect(screen.queryByText('Сбойные задачи (1)')).toBeNull();
    });

    it('splits reliability metrics into individual columns and removes the row count', () => {
        const { container } = render(
            <ScheduleReliabilityView
                dashboard={reliabilityDashboard}
                isLoading={false}
                isError={false}
                window="24h"
                actionPending={false}
                onWindowChange={vi.fn()}
                onOpenDetails={vi.fn()}
                onOpenFailures={vi.fn()}
                onOpenTimeline={vi.fn()}
                onRunJob={vi.fn()}
                onCancelJob={vi.fn()}
            />,
        );

        expect(container.querySelector('[data-schedule-table="reliability"]')).toBeTruthy();
        expect(screen.getByRole('columnheader', { name: 'Последний тип сбоя' })).toBeTruthy();
        expect(screen.getByRole('columnheader', { name: 'Средняя длительность' })).toBeTruthy();
        expect(screen.getByRole('columnheader', { name: 'Длительность p95' })).toBeTruthy();
        expect(screen.getByRole('columnheader', { name: 'Стоимость успешного запуска' })).toBeTruthy();
        expect(screen.queryByText('1 строк')).toBeNull();
    });
});
