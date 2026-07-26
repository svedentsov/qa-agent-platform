import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { useScheduleTimeline } from '../../hooks/useScheduleJobs';
import { ScheduleTimelineResponse } from '../../types/schedule.types';
import { ScheduleTimelineView } from './ScheduleTimelineView';

vi.mock('../../hooks/useScheduleJobs', () => ({
    useScheduleTimeline: vi.fn(),
}));

const timeline: ScheduleTimelineResponse = {
    windowStart: '2026-05-13T00:00:00Z',
    windowEnd: '2026-05-14T00:00:00Z',
    generatedAt: '2026-05-13T07:30:00Z',
    now: '2026-05-13T07:24:00Z',
    timeZone: 'Europe/Moscow',
    bucketMinutes: 60,
    filters: {
        statuses: ['PENDING', 'WARNING'],
        handlers: ['com.company.SupplierRiskHandler'],
        triggerTypes: ['CRON'],
        targetTypes: ['AGENT'],
        projects: [],
    },
    summary: {
        totalJobs: 2,
        enabledJobs: 2,
        totalItems: 2,
        conflictCount: 1,
        warningCount: 1,
        criticalCount: 1,
    },
    intervals: [
        {
            intervalStart: '2026-05-13T07:00:00Z',
            intervalEnd: '2026-05-13T08:00:00Z',
            localStart: '2026-05-13 10:00',
            localEnd: '2026-05-13 11:00',
            totalItems: 2,
            conflictCount: 1,
            severity: 'critical',
            itemIds: ['job-1-1', 'job-2-1'],
        },
        {
            intervalStart: '2026-05-13T08:00:00Z',
            intervalEnd: '2026-05-13T09:00:00Z',
            localStart: '2026-05-13 11:00',
            localEnd: '2026-05-13 12:00',
            totalItems: 0,
            conflictCount: 0,
            severity: 'neutral',
            itemIds: [],
        },
    ],
    groups: [
        {
            id: 'AGENT',
            label: 'Агенты',
            targetType: 'AGENT',
            totalJobs: 2,
            totalItems: 2,
            items: [
                {
                    itemId: 'job-1-1',
                    scheduledJobId: 1,
                    executionId: null,
                    name: 'Агент: Риск поставщика',
                    description: null,
                    groupId: 'AGENT',
                    targetType: 'AGENT',
                    targetName: 'supplier-risk',
                    handlerClass: 'com.company.SupplierRiskHandler',
                    executionMode: 'GATED_AGENT',
                    triggerType: 'CRON',
                    triggerLabel: 'Расписание каждые 2 ч.',
                    scheduledAt: '2026-05-13T07:00:00Z',
                    estimatedEndAt: '2026-05-13T07:35:00Z',
                    localStart: '2026-05-13 10:00',
                    localEnd: '2026-05-13 10:35',
                    estimatedDurationMs: 2_100_000,
                    durationEstimated: false,
                    status: 'WARNING',
                    enabled: true,
                    severity: 'critical',
                    warnings: [],
                    actions: [
                        { id: 'run_now', label: 'Запустить', enabled: true, reason: null },
                        { id: 'cancel', label: 'Отменить', enabled: false, reason: 'Нет running execution' },
                        { id: 'toggle', label: 'Выключить', enabled: true, reason: null },
                        { id: 'details', label: 'Детали', enabled: true, reason: null },
                    ],
                },
                {
                    itemId: 'job-2-1',
                    scheduledJobId: 2,
                    executionId: null,
                    name: 'ИНТ: Экспорт S3',
                    description: null,
                    groupId: 'AGENT',
                    targetType: 'AGENT',
                    targetName: 's3-export',
                    handlerClass: 'com.company.SupplierRiskHandler',
                    executionMode: 'AGENT',
                    triggerType: 'CRON',
                    triggerLabel: 'Расписание ежедневно',
                    scheduledAt: '2026-05-13T07:15:00Z',
                    estimatedEndAt: '2026-05-13T07:50:00Z',
                    localStart: '2026-05-13 10:15',
                    localEnd: '2026-05-13 10:50',
                    estimatedDurationMs: 2_100_000,
                    durationEstimated: true,
                    status: 'PENDING',
                    enabled: true,
                    severity: 'warning',
                    warnings: [],
                    actions: [],
                },
            ],
        },
    ],
    conflicts: [
        {
            id: 'conflict-1',
            conflictAt: '2026-05-13T07:15:00Z',
            startAt: '2026-05-13T07:00:00Z',
            endAt: '2026-05-13T07:50:00Z',
            reason: 'Пересекаются обработчики',
            severity: 'critical',
            handlerClass: 'com.company.SupplierRiskHandler',
            targetKey: 'supplier-risk',
            scheduledJobIds: [1, 2],
            scheduleNames: ['Агент: Риск поставщика', 'ИНТ: Экспорт S3'],
            estimatedLoad: 2,
            recommendation: 'stagger_start_time',
        },
    ],
    resourceUtilization: [
        {
            id: 'worker-2026-05-13T07:00:00Z',
            name: 'Пул обработчиков',
            type: 'ESTIMATED_HANDLER',
            bucketStart: '2026-05-13T07:00:00Z',
            bucketEnd: '2026-05-13T08:00:00Z',
            utilizationPercent: 100,
            activeItems: 2,
            capacity: 2,
            estimated: true,
            severity: 'critical',
        },
    ],
};

const renderTimeline = () => {
    const onRunJob = vi.fn();
    const onCancelJob = vi.fn();
    const onToggleJob = vi.fn();
    const onOpenDetails = vi.fn();

    const { container } = render(
        <ScheduleTimelineView
            onRunJob={onRunJob}
            onCancelJob={onCancelJob}
            onToggleJob={onToggleJob}
            onOpenDetails={onOpenDetails}
        />
    );

    return { container, onRunJob, onCancelJob, onToggleJob, onOpenDetails };
};

describe('Лента расписания', () => {
    beforeEach(() => {
        window.localStorage.clear();
        vi.mocked(useScheduleTimeline).mockReturnValue({
            data: timeline,
            isLoading: false,
            isError: false,
            refetch: vi.fn(),
        } as unknown as ReturnType<typeof useScheduleTimeline>);
    });

    afterEach(() => {
        cleanup();
        vi.clearAllMocks();
    });

    it('renders grouped timeline cards, interval details, conflicts and resources', () => {
        renderTimeline();

        expect(screen.getByText('GATED_AGENT')).toBeTruthy();
        expect(screen.getAllByText('Mode: GATED_AGENT').length).toBeGreaterThan(0);

        expect(screen.getAllByText('Агенты').length).toBeGreaterThan(0);
        expect(screen.getAllByText('Агент: Риск поставщика').length).toBeGreaterThan(0);
        expect(screen.getAllByText('ИНТ: Экспорт S3').length).toBeGreaterThan(0);
        expect(screen.getAllByText('Пересекаются обработчики').length).toBeGreaterThan(0);
        expect(screen.getAllByText('Пул обработчиков').length).toBeGreaterThan(0);
    });

    it('passes visible filters to the timeline hook without reset or saved-view actions', () => {
        const { container } = renderTimeline();

        const search = screen.getByPlaceholderText('Задача или обработчик');
        const enabledFilter = screen.getByRole('combobox', { name: 'Активность' });
        fireEvent.change(search, {
            target: { value: 'supplier' },
        });
        fireEvent.change(enabledFilter, {
            target: { value: 'true' },
        });
        fireEvent.blur(search);

        expect(container.querySelector('[data-schedule-view="timeline"]')).toBeTruthy();
        expect(search.closest('[data-schedule-filter="timeline"]')).toBeTruthy();
        expect(screen.queryByRole('button', { name: 'Дополнительные фильтры' })).toBeNull();
        expect(screen.queryByRole('button', { name: 'Сбросить' })).toBeNull();
        expect(screen.queryByRole('button', { name: 'Представления' })).toBeNull();
        expect(screen.queryByRole('menuitem', { name: 'Сохранить текущий вид' })).toBeNull();
        expect(screen.queryByText('Часовой пояс: Europe/Moscow')).toBeNull();
        expect(screen.getByRole('combobox', { name: 'Тип цели' })).toBeTruthy();
        expect(screen.getByRole('combobox', { name: 'Обработчик' })).toBeTruthy();
        expect(container.querySelector('[data-app-filter-result-count]')).toBeNull();
        expect(container.querySelector('.fui-SearchBox__contentAfter')).toBeTruthy();
        expect(vi.mocked(useScheduleTimeline)).toHaveBeenLastCalledWith(expect.objectContaining({
            query: 'supplier',
            enabled: true,
            timeZone: 'Europe/Moscow',
            bucketMinutes: 60,
        }));
        expect(window.localStorage.getItem('schedule.timeline.view.v1')).toBeNull();
    });

    it('requests daily buckets for week mode', () => {
        renderTimeline();

        const dateInput = screen.getByRole('combobox', { name: 'Дата периода' });
        fireEvent.change(dateInput, { target: { value: '13.05.2026' } });
        fireEvent.blur(dateInput);
        fireEvent.click(screen.getByRole('tab', { name: 'Неделя' }));

        expect(vi.mocked(useScheduleTimeline)).toHaveBeenLastCalledWith(expect.objectContaining({
            bucketMinutes: 1_440,
        }));
    });

    it('renders a calendar grid for month mode', () => {
        renderTimeline();

        const dateInput = screen.getByRole('combobox', { name: 'Дата периода' });
        fireEvent.change(dateInput, { target: { value: '13.05.2026' } });
        fireEvent.blur(dateInput);
        fireEvent.click(screen.getByRole('tab', { name: 'Месяц' }));

        expect(vi.mocked(useScheduleTimeline)).toHaveBeenLastCalledWith(expect.objectContaining({
            bucketMinutes: 1_440,
        }));
        expect(screen.getByText('Календарь')).toBeTruthy();
        expect(screen.getByText('Май 2026')).toBeTruthy();
        expect(screen.getAllByText('Ср').length).toBeGreaterThan(0);
        expect(screen.getAllByText('Агент: Риск поставщика').length).toBeGreaterThan(0);
    });

    it('routes selected item actions to page handlers', () => {
        const handlers = renderTimeline();

        fireEvent.click(screen.getAllByText('Запустить')[0]);
        fireEvent.click(screen.getAllByText('Выключить')[0]);
        fireEvent.click(screen.getAllByText('Детали')[0]);

        expect(handlers.onRunJob).toHaveBeenCalledWith(1);
        expect(handlers.onToggleJob).toHaveBeenCalledWith(1, true);
        expect(handlers.onOpenDetails).toHaveBeenCalledWith(1);
    });
});
