import { cleanup, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { afterEach, describe, expect, it, vi } from 'vitest';
import * as scheduleApi from '../api/scheduleApi';
import {
  useJobExecutionDetail,
  useJobExecutionHistory,
  useScheduleJobSummary,
} from '../hooks/useScheduleJobs';
import {
  JobExecutionDetailResponse,
  JobExecutionHistoryResponse,
  JobExecutionLogResponse,
  ScheduledJobResponse,
  ScheduledJobSummaryResponse,
  ScheduleAuditResponse,
  ScheduleResourcePoolResponse,
  ScheduleResourceRequirementResponse,
} from '../types/schedule.types';
import { JobDetailPanel } from './JobDetailPanel';

vi.mock('../api/scheduleApi', () => ({
  executeJob: vi.fn(),
  cancelJob: vi.fn(),
  enableJob: vi.fn(),
  disableJob: vi.fn(),
}));

vi.mock('../hooks/useScheduleJobs', () => ({
  useScheduleJobSummary: vi.fn(() => ({ data: summary })),
  useJobExecutionHistory: vi.fn(() => ({ data: history })),
  useJobExecutionDetail: vi.fn(() => ({ data: executionDetail })),
  useExecutionLogs: vi.fn(() => ({ data: logs })),
  useScheduleAudit: vi.fn(() => ({ data: audit })),
  useScheduleResources: vi.fn(() => ({ data: resourcePools })),
  useJobResources: vi.fn(() => ({ data: jobResourceRequirements })),
  useScheduleResourceActions: vi.fn(() => ({
    replaceRequirementsMutation: {
      mutateAsync: replaceRequirementsMutateAsync,
      isPending: false,
    },
    rescheduleMutation: {
      mutateAsync: rescheduleMutateAsync,
      isPending: false,
    },
  })),
  useScheduleSummaryActions: vi.fn(() => ({
    copyParametersMutation: {
      mutateAsync: vi.fn(),
      isPending: false,
    },
  })),
}));

const job: ScheduledJobResponse = {
  id: 10,
  name: 'DailySalesReportJob',
  description: 'Daily sales report',
  triggerType: 'CRON',
  cronExpression: '0 6 * * *',
  intervalMs: null,
  executeAt: null,
  timeZone: 'Europe/Moscow',
  nextExecutionAt: '2026-05-20T03:00:00Z',
  handlerClass: 'com.company.agents.jobs.sales.DailySalesReportJob',
  parameters: '{"department":"sales"}',
  status: 'WARNING',
  createdAt: '2026-05-01T00:00:00Z',
  updatedAt: '2026-05-02T00:00:00Z',
  lastExecutionAt: '2026-05-19T03:00:02Z',
  retryCount: 0,
  maxRetries: 3,
  timeoutMs: 600000,
  enabled: true,
  projectId: null,
  pipelineName: null,
  retryStrategy: 'CUSTOM',
  retryInitialDelayMs: 10000,
  retryMultiplier: 2,
  retryMaxDelayMs: 120000,
  retryDelaySequence: '10000,30000,120000',
};

const summary: ScheduledJobSummaryResponse = {
  job: {
    id: job.id,
    name: job.name,
    description: job.description,
    triggerType: job.triggerType,
    cronExpression: job.cronExpression,
    cronDescription: 'Каждый день в 06:00 UTC+3',
    intervalMs: null,
    executeAt: null,
    timeZone: job.timeZone,
    handlerClass: job.handlerClass,
    parameters: job.parameters,
    status: 'WARNING',
    enabled: true,
    createdAt: job.createdAt,
    updatedAt: job.updatedAt,
    lastExecutionAt: job.lastExecutionAt,
    nextExecutionAt: job.nextExecutionAt,
    timeoutMs: job.timeoutMs,
    projectId: null,
    pipelineName: null,
  },
  retryPolicy: {
    maxRetries: 3,
    maxAttempts: 4,
    strategy: 'CUSTOM',
    initialDelayMs: 10000,
    multiplier: 2,
    maxDelayMs: 120000,
    delaySequenceMs: [10000, 30000, 120000],
    humanDescription: '3 повторных попыток, стратегия: заданная вручную, задержки: 10 с, 30 с, 120 с',
  },
  lastExecution: {
    executionId: 501,
    status: 'WARNING',
    startedAt: '2026-05-19T03:00:02Z',
    finishedAt: '2026-05-19T03:00:12Z',
    durationMs: 10000,
    retryAttempts: 1,
    retryState: 'NONE',
    triggerSource: 'SCHEDULED',
    failureType: null,
    errorMessage: null,
    resultData: 'предупреждения: Некоторые данные отсутствуют',
    environment: 'prod',
    codeVersion: '1.14.3',
    gitSha: 'a1b2c3d',
    artifactCount: 1,
  },
  nextExecution: {
    scheduledAt: '2026-05-20T03:00:00Z',
    localDateTime: '2026-05-20T06:00:00',
    timeZone: 'Europe/Moscow',
    dueInMs: 86400000,
  },
  actions: {
    canRunNow: true,
    canStop: false,
    canToggleEnabled: true,
    canCopyParameters: true,
  },
  generatedAt: '2026-05-19T04:00:00Z',
};

const history: JobExecutionHistoryResponse = {
  scheduledJobId: 10,
  from: null,
  to: null,
  status: null,
  items: [
    {
      executionId: 501,
      scheduledJobId: 10,
      status: 'WARNING',
      startedAt: '2026-05-19T03:00:02Z',
      finishedAt: '2026-05-19T03:00:12Z',
      durationMs: 10000,
      retryAttempts: 1,
      retryState: 'NONE',
      triggerSource: 'SCHEDULED',
      resultData: 'предупреждения: Некоторые данные отсутствуют',
      errorMessage: null,
      failureType: null,
      timedOut: false,
      artifactCount: 1,
    },
  ],
  page: {
    total: 1,
    page: 0,
    size: 10,
    offset: 0,
  },
};

const executionDetail: JobExecutionDetailResponse = {
  executionId: 501,
  scheduledJobId: 10,
  jobName: job.name,
  handlerClass: job.handlerClass,
  status: 'WARNING',
  scheduledAt: '2026-05-19T03:00:00Z',
  startedAt: '2026-05-19T03:00:02Z',
  finishedAt: '2026-05-19T03:00:12Z',
  durationMs: 10000,
  queueDelayMs: 2000,
  retryAttempts: 1,
  retryState: 'NONE',
  timedOut: false,
  triggerSource: 'SCHEDULED',
  failureType: null,
  errorMessage: null,
  resultData: 'предупреждения: Некоторые данные отсутствуют',
  stackTrace: null,
  failureSignature: null,
  failureClusterId: null,
  ownerTeam: null,
  externalService: null,
  externalEndpoint: null,
  nextRetryAt: null,
  retryExhaustedAt: null,
  environment: 'prod',
  codeVersion: '1.14.3',
  gitSha: 'a1b2c3d',
  attempts: [
    {
      attemptNumber: 1,
      primaryAttempt: true,
      status: 'WARNING',
      startedAt: '2026-05-19T03:00:02Z',
      finishedAt: '2026-05-19T03:00:12Z',
      durationMs: 10000,
      errorMessage: null,
      failureType: null,
      timedOut: false,
    },
  ],
  artifacts: [
    {
      id: 900,
      jobExecutionId: 501,
      fileName: 'sales_report_2026-05-19.xlsx',
      contentType: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
      sizeBytes: 1240000,
      storageUri: 's3://reports/sales_report_2026-05-19.xlsx',
      checksum: 'sha256:abc',
      createdAt: '2026-05-19T03:00:12Z',
    },
  ],
};

const logs: JobExecutionLogResponse = {
  jobExecutionId: 501,
  items: [
    {
      id: 1,
      jobExecutionId: 501,
      timestamp: '2026-05-19T03:00:03Z',
      level: 'WARN',
      message: 'Некоторые данные отсутствуют',
      source: 'scheduler',
      sequenceNumber: 11,
    },
  ],
  page: {
    total: 1,
    page: 0,
    size: 100,
    offset: 0,
  },
};

const audit: ScheduleAuditResponse = {
  scheduledJobId: 10,
  items: [
    {
      id: 700,
      scheduledJobId: 10,
      jobExecutionId: 501,
      action: 'complete_with_warnings',
      actor: 'system',
      source: 'SCHEDULED',
      message: 'Запуск завершен с предупреждениями',
      metadata: 'attempt=1',
      createdAt: '2026-05-19T03:00:12Z',
    },
  ],
  page: {
    total: 1,
    page: 0,
    size: 20,
    offset: 0,
  },
};

const resourcePools: ScheduleResourcePoolResponse[] = [
  {
    id: 1,
    code: 'GPU_POOL',
    name: 'Пул GPU',
    type: 'GPU',
    capacityUnits: 2,
    warningThresholdPercent: 75,
    criticalThresholdPercent: 100,
    enabled: true,
    createdAt: '2026-05-01T00:00:00Z',
    updatedAt: '2026-05-01T00:00:00Z',
  },
  {
    id: 2,
    code: 'WORKER_POOL',
    name: 'Пул обработчиков',
    type: 'WORKER',
    capacityUnits: 6,
    warningThresholdPercent: 75,
    criticalThresholdPercent: 100,
    enabled: true,
    createdAt: '2026-05-01T00:00:00Z',
    updatedAt: '2026-05-01T00:00:00Z',
  },
];

const jobResourceRequirements: ScheduleResourceRequirementResponse[] = [
  {
    id: 33,
    scheduledJobId: 10,
    resourceCode: 'GPU_POOL',
    resourceName: 'Пул GPU',
    resourceType: 'GPU',
    requiredUnits: 1,
    usageMode: 'SHARED',
    notes: 'heavy embedding refresh',
  },
];

const replaceRequirementsMutateAsync = vi.fn().mockResolvedValue(jobResourceRequirements);
const rescheduleMutateAsync = vi.fn().mockResolvedValue(job);

const renderPanel = () => {
  const queryClient = new QueryClient({
    defaultOptions: {
      queries: { retry: false },
      mutations: { retry: false },
    },
  });

  return render(
    <QueryClientProvider client={queryClient}>
      <JobDetailPanel job={job} executions={[]} onClose={vi.fn()} onRefresh={vi.fn()} />
    </QueryClientProvider>
  );
};

describe('JobDetailPanel', () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('показывает сводку запуска без export/import/download действий', () => {
    renderPanel();

    expect(screen.getByText('DailySalesReportJob')).toBeTruthy();
    expect(screen.getAllByText('Предупреждение').length).toBeGreaterThan(0);
    expect(screen.getByRole('tab', { name: 'История запусков' })).toBeTruthy();
    expect(screen.getByRole('tab', { name: 'Аудит' })).toBeTruthy();
    expect(screen.getByText('sales_report_2026-05-19.xlsx')).toBeTruthy();
    expect(screen.getByText('1.14.3 (a1b2c3d)')).toBeTruthy();
    expect(screen.queryByText(/Export|Import|Экспорт|Импорт|Скачать|Download/i)).toBeNull();
  });

  it('shows scheduled runtime mode details from result metadata', () => {
    const resultData = '{"executionMode":"NO_AGENT","agentSkipped":true,"wakeAgent":false,"llmCalls":0}';
    vi.mocked(useScheduleJobSummary).mockReturnValue({
      data: {
        ...summary,
        job: {
          ...summary.job,
          executionMode: 'NO_AGENT',
          deterministicHandlerClass: 'com.company.NoAgentHandler',
          deterministicParameters: '{"source":"metrics"}',
        },
        lastExecution: summary.lastExecution
          ? {
              ...summary.lastExecution,
              resultData,
            }
          : null,
      },
    } as unknown as ReturnType<typeof useScheduleJobSummary>);
    vi.mocked(useJobExecutionDetail).mockReturnValue({
      data: {
        ...executionDetail,
        resultData,
      },
    } as unknown as ReturnType<typeof useJobExecutionDetail>);

    renderPanel();

    expect(screen.getByText('NO_AGENT')).toBeTruthy();
    expect(screen.getByText('com.company.NoAgentHandler')).toBeTruthy();
    expect(screen.getByText('Agent skipped')).toBeTruthy();
    expect(screen.getByText('Wake agent')).toBeTruthy();
    expect(screen.getByText('LLM calls')).toBeTruthy();
    expect(screen.getByText('0')).toBeTruthy();
  });

  it('переключает вкладки и применяет фильтр истории запусков', async () => {
    const user = userEvent.setup();
    renderPanel();

    await user.click(screen.getByRole('tab', { name: 'История запусков' }));
    expect(screen.getAllByText('Предупреждение').length).toBeGreaterThan(0);

    await user.selectOptions(screen.getByLabelText('Фильтр истории по статусу'), 'WARNING');
    expect(vi.mocked(useJobExecutionHistory)).toHaveBeenLastCalledWith(10, expect.objectContaining({
      status: 'WARNING',
      page: 0,
      size: 10,
    }));

    await user.click(screen.getByRole('tab', { name: 'Параметры' }));
    expect(screen.getByText('{"department":"sales"}')).toBeTruthy();

    await user.click(screen.getByRole('tab', { name: 'Логи' }));
    expect(screen.getByText('Некоторые данные отсутствуют')).toBeTruthy();

    await user.click(screen.getByRole('tab', { name: 'Ошибки' }));
    expect(screen.getByText('Активных ошибок нет')).toBeTruthy();
    expect(screen.getByText('Попытка 1')).toBeTruthy();

    await user.click(screen.getByRole('tab', { name: 'Аудит' }));
    expect(screen.getByText('Запуск завершен с предупреждениями')).toBeTruthy();
  });

  it('вызывает фронтовые действия запуска и отключения задачи', async () => {
    const user = userEvent.setup();
    const onRefresh = vi.fn();
    vi.mocked(scheduleApi.executeJob).mockResolvedValue({} as never);
    vi.mocked(scheduleApi.disableJob).mockResolvedValue(job);

    const queryClient = new QueryClient({
      defaultOptions: {
        queries: { retry: false },
        mutations: { retry: false },
      },
    });

    render(
      <QueryClientProvider client={queryClient}>
        <JobDetailPanel job={job} executions={[]} onClose={vi.fn()} onRefresh={onRefresh} />
      </QueryClientProvider>
    );

    await user.click(screen.getByRole('button', { name: 'Запустить задачу повторно' }));
    expect(scheduleApi.executeJob).toHaveBeenCalledWith(10);

    await user.click(screen.getByRole('button', { name: 'Отключить задачу' }));
    expect(scheduleApi.disableJob).toHaveBeenCalledWith(10);
  });

  it('сохраняет быстрый перенос расписания из detail panel', async () => {
    const user = userEvent.setup();
    renderPanel();

    await user.click(screen.getByRole('tab', { name: 'Расписание' }));
    await user.clear(screen.getByLabelText('Cron-выражение'));
    await user.type(screen.getByLabelText('Cron-выражение'), '0 7 * * *');
    await user.click(screen.getByRole('button', { name: 'Сохранить перенос' }));

    expect(rescheduleMutateAsync).toHaveBeenCalledWith({
      jobId: 10,
      request: expect.objectContaining({
        triggerType: 'CRON',
        cronExpression: '0 7 * * *',
        timeZone: 'Europe/Moscow',
        enabled: true,
      }),
    });
  });

  it('редактирует и сохраняет требования к ресурсам', async () => {
    const user = userEvent.setup();
    renderPanel();

    await user.click(screen.getByRole('tab', { name: 'Ресурсы' }));
    expect(screen.getByText('Требования к ресурсам')).toBeTruthy();

    const unitsInput = screen.getByLabelText(/^Единицы ресурса/);
    await user.clear(unitsInput);
    await user.type(unitsInput, '2');
    await user.click(screen.getByRole('button', { name: 'Сохранить ресурсы' }));

    expect(replaceRequirementsMutateAsync).toHaveBeenCalledWith({
      jobId: 10,
      requirements: [
        expect.objectContaining({
          resourceCode: 'GPU_POOL',
          requiredUnits: 2,
          usageMode: 'SHARED',
        }),
      ],
    });
  });
});
