import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { ScheduleMappingDetail, ScheduleMappingRow } from '../types/schedule.types';
import {
    useScheduleMappingActions,
    useScheduleMappingDetail,
    useScheduleMappings,
} from '../hooks/useScheduleJobs';
import { ScheduleMappingView } from './ScheduleMappingView';

const mutationMocks = vi.hoisted(() => ({
    validate: vi.fn(),
    toggle: vi.fn(),
    execute: vi.fn(),
}));

vi.mock('react-hot-toast', () => ({
    default: {
        success: vi.fn(),
        error: vi.fn(),
    },
}));

vi.mock('../hooks/useScheduleJobs', () => ({
    useScheduleMappings: vi.fn(),
    useScheduleMappingDetail: vi.fn(),
    useScheduleMappingActions: vi.fn(),
}));

const mapping: ScheduleMappingRow = {
    jobId: 101,
    jobName: 'test-metrics-hourly',
    description: 'Сбор метрик тестов',
    handlerClass: 'com.aiplat.handlers.metrics.TestMetricsCollectorHandler',
    targetType: 'AGENT',
    targetName: 'test-metrics-collector',
    targetDisplayName: 'Агент сбора тестовых метрик',
    level: 'INFO',
    parameterSchemaId: 'test_metrics_collector_v1',
    requiredInputsCount: 3,
    lastValidationAt: '2026-05-08T10:00:00Z',
    lastValidationStatus: 'SUCCESS',
    lastValidationMessage: 'Успешно',
    owner: 'platform-bot',
    enabled: true,
    status: 'COMPLETED',
};

const detail: ScheduleMappingDetail = {
    mapping,
    handlerContract: {
        id: 'testMetricsCollectorHandler',
        className: mapping.handlerClass,
        displayName: 'Обработчик сбора тестовых метрик',
        description: 'Собирает тестовые метрики',
        category: 'schedule-mapping',
        enabled: true,
        allowAdditionalParameters: true,
        parameterSchema: [],
        targetType: 'AGENT',
        targetName: 'test-metrics-collector',
        level: 'INFO',
        owner: 'platform-bot',
        schemaId: 'test_metrics_collector_v1',
        schemaVersion: 'v1',
        jsonSchema: '{"type":"object","properties":{"projectId":{"type":"string"}}}',
        samplePayload: '{"projectId":"prj_12345"}',
        requiredInputs: ['projectId', 'metricsSource', 'timeWindow'],
    },
    jsonSchema: '{"type":"object","properties":{"projectId":{"type":"string"}}}',
    samplePayload: '{"projectId":"prj_12345"}',
    requiredInputs: ['projectId', 'metricsSource', 'timeWindow'],
    missingInputs: [],
    relatedSchedules: [
        {
            jobId: 102,
            jobName: 'test-metrics-daily',
            cronExpression: '0 2 * * *',
            timeZone: 'Europe/Moscow',
            enabled: true,
            status: 'PENDING',
        },
    ],
    recentExecutions: [
        {
            executionId: 301,
            status: 'COMPLETED',
            startedAt: '2026-05-08T09:00:00Z',
            finishedAt: '2026-05-08T09:02:00Z',
            durationMs: 120000,
            triggerSource: 'SCHEDULE',
            errorMessage: null,
        },
    ],
};

const setupHooks = () => {
    vi.mocked(useScheduleMappings).mockReturnValue({
        data: [mapping],
        isLoading: false,
        isError: false,
    } as ReturnType<typeof useScheduleMappings>);
    vi.mocked(useScheduleMappingDetail).mockReturnValue({
        data: detail,
    } as ReturnType<typeof useScheduleMappingDetail>);
    vi.mocked(useScheduleMappingActions).mockReturnValue({
        validateMutation: {
            mutate: mutationMocks.validate,
            isPending: false,
        },
        toggleMutation: {
            mutate: mutationMocks.toggle,
            isPending: false,
        },
        executeMutation: {
            mutate: mutationMocks.execute,
            isPending: false,
        },
    } as ReturnType<typeof useScheduleMappingActions>);
};

describe('ScheduleMappingView', () => {
    beforeEach(() => {
        vi.clearAllMocks();
        setupHooks();
    });

    afterEach(() => {
        cleanup();
    });

    it('renders mapping grid and opens details in a drawer', () => {
        const { container } = render(<ScheduleMappingView />);

        expect(screen.getByRole('grid', { name: 'Сопоставления расписаний' })).toBeTruthy();
        expect(container.querySelector('[data-schedule-view="mappings"]')).toBeTruthy();
        expect(container.querySelector('[data-schedule-filter="mappings"]')).toBeTruthy();
        expect(container.querySelector('[data-schedule-table="mappings"]')).toBeTruthy();
        expect(screen.getByRole('columnheader', { name: 'Описание' })).toBeTruthy();
        expect(screen.getByRole('columnheader', { name: 'Тип цели' })).toBeTruthy();
        expect(screen.getByRole('columnheader', { name: 'Обязательные входы' })).toBeTruthy();
        expect(screen.getByRole('columnheader', { name: 'Владелец' })).toBeTruthy();
        expect(screen.queryByText('1 сопоставлений')).toBeNull();
        fireEvent.click(screen.getByRole('row', { name: /test-metrics-hourly/ }));

        expect(screen.getAllByText('test-metrics-hourly').length).toBeGreaterThan(0);
        expect(screen.getByText('TestMetricsCollectorHandler')).toBeTruthy();
        expect(screen.getByText('Агент сбора тестовых метрик')).toBeTruthy();
        expect(screen.getAllByText('test_metrics_collector_v1').length).toBeGreaterThan(0);
        expect(screen.getByText('projectId')).toBeTruthy();
        expect(screen.getByText('test-metrics-daily')).toBeTruthy();
    });

    it('runs mapping actions from Fluent menu and detail drawer', () => {
        render(<ScheduleMappingView />);

        const openMenu = () => fireEvent.click(screen.getByRole('button', { name: 'Действия для сопоставления test-metrics-hourly' }));
        openMenu();
        fireEvent.click(screen.getByRole('menuitem', { name: 'Валидировать' }));
        openMenu();
        fireEvent.click(screen.getByRole('menuitem', { name: 'Запустить' }));

        fireEvent.click(screen.getByRole('row', { name: /test-metrics-hourly/ }));
        fireEvent.click(screen.getByRole('button', { name: 'Отключить' }));

        expect(mutationMocks.validate).toHaveBeenCalledWith(101, expect.any(Object));
        expect(mutationMocks.execute).toHaveBeenCalledWith(101, expect.any(Object));
        expect(mutationMocks.toggle).toHaveBeenCalledWith({ jobId: 101, enabled: true }, expect.any(Object));
    });

    it('passes status filter to mapping query', () => {
        render(<ScheduleMappingView />);

        fireEvent.change(screen.getByLabelText('Статус сопоставления'), { target: { value: 'FAILED' } });

        expect(vi.mocked(useScheduleMappings)).toHaveBeenLastCalledWith(expect.objectContaining({
            status: 'FAILED',
        }));
    });
});
