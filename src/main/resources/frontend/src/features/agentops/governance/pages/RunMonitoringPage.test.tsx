import { cleanup, render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { useRouter } from '../../../../hooks/useRouter';
import {
  useRetryFailureDiagnosticsRun,
  useCreateRunScenarioDraft,
  useRecentRunMonitoringRuns,
  useRunMonitoring,
  useRunMonitoringAction,
  useRunMonitoringDecision,
  useRunMonitoringStream,
} from '../hooks/useAgentOpsGovernanceQueries';
import type { RunMonitoringResponse } from '../types';
import { RunMonitoringPage } from './RunMonitoringPage';

vi.mock('react-hot-toast', () => ({
  default: {
    success: vi.fn(),
    error: vi.fn(),
  },
}));

vi.mock('../../../../hooks/useRouter', () => ({
  useRouter: vi.fn(),
}));

vi.mock('../hooks/useAgentOpsGovernanceQueries', () => ({
  useRunMonitoring: vi.fn(),
  useRecentRunMonitoringRuns: vi.fn(),
  useRunMonitoringStream: vi.fn(),
  useRunMonitoringAction: vi.fn(),
  useRetryFailureDiagnosticsRun: vi.fn(),
  useRunMonitoringDecision: vi.fn(),
  useCreateRunScenarioDraft: vi.fn(),
}));

const monitoringResponse: RunMonitoringResponse = {
  header: {
    runId: 'run-1',
    title: 'Мониторинг тестового прогона',
    status: 'running',
    statusLabel: 'Прогон выполняется',
    tone: 'info',
    active: true,
    startedAt: '2026-05-21T10:13:02Z',
    updatedAt: '2026-05-21T10:14:18Z',
    refreshIntervalSeconds: 2,
    stale: false,
  },
  metadata: [
    { key: 'scenario', label: 'Сценарий', value: 'Сценарий_сопоставление_требований', tone: 'neutral' },
    { key: 'agent', label: 'Агент', value: 'Аналитик требований', secondary: 'L3', tone: 'neutral' },
    { key: 'model', label: 'Модель', value: 'gpt-4o', tone: 'neutral' },
    { key: 'dataset', label: 'Датасет', value: 'Данные прогона', secondary: '1 024 записей', tone: 'neutral' },
    { key: 'status', label: 'Статус', value: 'Прогон выполняется', tone: 'info' },
  ],
  eventLog: [
    {
      id: 'event-1',
      timestamp: '2026-05-21T10:13:02Z',
      timeLabel: '10:13:02',
      severity: 'success',
      title: 'Начат тестовый прогон',
      details: ['Источник: req_dataset_2025_05'],
      icon: 'CheckCircle2',
      tone: 'success',
      category: 'runtime',
    },
    {
      id: 'event-2',
      timestamp: '2026-05-21T10:14:18Z',
      timeLabel: '10:14:18',
      severity: 'warning',
      title: 'Найдена потенциальная регрессия',
      details: ['Метрика: качество сопоставления'],
      icon: 'TriangleAlert',
      tone: 'warning',
      category: 'quality',
    },
  ],
  timeline: {
    activeView: 'timeline',
    cursorTime: '2026-05-21T10:14:18Z',
    overallProgressPercent: 65,
    ticks: [
      { timestamp: '2026-05-21T10:13:00Z', label: '10:13:00' },
      { timestamp: '2026-05-21T10:14:00Z', label: '10:14:00' },
    ],
    segments: [
      {
        id: 'segment-agent',
        stepId: 'agent',
        startedAt: '2026-05-21T10:13:31Z',
        tone: 'info',
        progressPercent: 65,
      },
    ],
    edges: [{ id: 'init-agent', sourceStepId: 'init', targetStepId: 'agent', tone: 'neutral' }],
    steps: [
      {
        id: 'init',
        order: 1,
        title: '1. Инициализация',
        status: 'completed',
        statusLabel: 'Завершено',
        tone: 'success',
        progressPercent: 100,
        startedAt: '2026-05-21T10:13:02Z',
        durationMs: 3000,
        counters: [],
        details: [
          { label: 'Источник', value: 'run_inspector', tone: 'neutral' },
          { label: 'Длительность', value: '00:00:03', tone: 'success' },
        ],
        active: false,
        blocked: false,
      },
      {
        id: 'agent',
        order: 2,
        title: '2. Вызов агента',
        status: 'running',
        statusLabel: 'Выполняется',
        tone: 'info',
        progressPercent: 65,
        startedAt: '2026-05-21T10:13:31Z',
        durationMs: 151000,
        counters: [{ key: 'items', label: 'Пакет', value: '665 / 1024', tone: 'info' }],
        details: [
          { label: 'Пакет', value: '665 / 1024', tone: 'info' },
          { label: 'Осталось', value: '~ 00:04:52', tone: 'neutral' },
        ],
        active: true,
        blocked: false,
      },
    ],
  },
  currentTask: {
    stepId: 'agent',
    title: 'Вызов агента',
    description: 'Обработка пакета 665 из 1024',
    progressPercent: 65,
    processedItems: 665,
    totalItems: 1024,
    estimatedRemainingMs: 292000,
    visible: true,
  },
  metricRail: {
    blockers: [],
    tiles: [
      {
        key: 'confidence',
        title: 'Уверенность',
        value: '0.842',
        delta: '+0.031',
        deltaLabel: 'к базовой линии',
        tone: 'success',
        sparkline: [0.81, 0.84],
        description: 'Доля требований, сопоставленных агентом без ручной корректировки.',
        sourceLabel: 'run_inspector',
        sourceObservedAt: '2026-05-21T10:14:18Z',
        directionLabel: 'Выше лучше',
      },
      {
        key: 'latency',
        title: 'Задержка p95',
        value: '2.34с',
        delta: '+0.41с',
        deltaLabel: 'к базовой линии',
        tone: 'danger',
        sparkline: [1.93, 2.34],
        description: 'p95 задержки обработки событий прогона.',
        sourceLabel: 'runtime_metric',
        sourceObservedAt: '2026-05-21T10:14:18Z',
        directionLabel: 'Ниже лучше',
      },
    ],
    baselineComparison: {
      title: 'Сравнение с базовой линией',
      value: '-7.3%',
      label: 'Качество сопоставления',
      delta: '-7.3%',
      tone: 'danger',
      sparkline: [0.91, 0.84],
      footer: 'базовая линия: -7.3%',
      explanation: 'Текущее качество ниже базовой линии, поэтому требуется ручная проверка.',
    },
  },
  actions: {
    pause: {
      key: 'pause',
      label: 'Пауза',
      icon: 'Pause',
      visible: true,
      enabled: false,
      disabledReason: 'Пауза недоступна',
      tone: 'info',
    },
    retry: {
      key: 'retry',
      label: 'Повторить',
      icon: 'RotateCcw',
      visible: true,
      enabled: false,
      disabledReason: 'Повтор доступен только для ошибочного прогона.',
      tone: 'neutral',
    },
    approve: {
      key: 'approve',
      label: 'Утвердить',
      icon: 'Check',
      visible: true,
      enabled: true,
      tone: 'success',
    },
    reject: {
      key: 'reject',
      label: 'Отклонить',
      icon: 'X',
      visible: true,
      enabled: true,
      tone: 'danger',
    },
    scenarioDraft: {
      key: 'scenarioDraft',
      label: 'Создать сценарий',
      icon: 'FilePlus2',
      visible: true,
      enabled: true,
      tone: 'info',
    },
    artifacts: {
      key: 'artifacts',
      label: 'Открыть артефакты',
      icon: 'FolderOpen',
      visible: true,
      enabled: true,
      tone: 'neutral',
    },
  },
  decisionHistory: [
    {
      decision: 'accepted',
      decisionLabel: 'Утверждено',
      reviewerId: 'qa-lead',
      reviewedAt: '2026-05-21T10:18:00Z',
      comment: 'Проверено после регрессии.',
      score: 0.84,
      tone: 'success',
    },
  ],
  runComparison: [
    {
      key: 'matching_quality',
      label: 'Качество сопоставления',
      currentValue: '0.842',
      baselineValue: '0.915',
      delta: '-7.3%',
      tone: 'danger',
      sourceLabel: 'run_inspector',
    },
  ],
  diagnostics: {
    status: 'attention',
    title: 'Диагностика сбоя',
    summary: 'Есть предупреждение по качеству сопоставления.',
    tone: 'danger',
    findings: [
      { key: 'failed_events', label: 'События с ошибкой', value: '0', tone: 'success', sourceLabel: 'runtime' },
      { key: 'warning_events', label: 'Предупреждения', value: '1', tone: 'warning', sourceLabel: 'runtime' },
    ],
    recommendedActions: ['Просмотрите предупреждения в журнале событий перед утверждением результата.'],
  },
  pipelineComparison: {
    plannedSteps: 2,
    observedSteps: 2,
    completedSteps: 1,
    activeSteps: 1,
    blockedSteps: 0,
    missingSteps: 0,
    unexpectedSteps: 0,
    completenessPercent: 50,
    tone: 'info',
    items: [
      {
        key: 'agent',
        label: '2. Вызов агента',
        plannedStatus: 'Запланирован',
        actualStatus: 'Выполняется',
        deltaLabel: 'Выполняется',
        tone: 'info',
      },
    ],
  },
  artifacts: [
    {
      id: 'artifact-1',
      name: 'trace.json',
      artifactType: 'trace',
      uri: 'artifact://trace',
      source: 'inspector',
      createdAt: '2026-05-21T10:14:00Z',
    },
  ],
  pageState: {
    generatedAt: '2026-05-21T10:14:18Z',
    terminal: false,
    streamRecommended: true,
    freshnessSeconds: 2,
    streamMode: 'sse',
    warnings: [],
  },
};

const mockPage = () => {
  const navigate = vi.fn();
  const refetch = vi.fn();
  const retryMutate = vi.fn().mockResolvedValue({ runId: 'retry-run-1' });
  const actionMutate = vi.fn().mockResolvedValue({ runId: 'run-1', action: 'pause', status: 'paused', message: 'Прогон поставлен на паузу.' });
  const decisionMutate = vi.fn().mockResolvedValue({ runId: 'run-1', decision: 'accepted' });
  const scenarioDraftMutate = vi.fn().mockResolvedValue({
    sourceRunId: 'run-1',
    draft: { draftId: 'draft-1' },
    failedMetrics: [],
    traceEventCount: 2,
    promotionContext: { scenarioBuilderPath: '/ai-agent-testing/scenarios/new?draftId=draft-1&sourceRunId=run-1' },
  });

  vi.mocked(useRouter).mockReturnValue({
    pathname: '/agentops/run-monitoring',
    search: '?runId=run-1&projectId=project-1',
    sessionId: null,
    navigate,
  });
  vi.mocked(useRecentRunMonitoringRuns).mockReturnValue({
    data: { runs: [], generatedAt: '2026-05-21T10:14:18Z', emptyReason: null },
    isLoading: false,
    isFetching: false,
    isError: false,
    error: null,
    refetch: vi.fn(),
  } as unknown as ReturnType<typeof useRecentRunMonitoringRuns>);
  vi.mocked(useRunMonitoring).mockReturnValue({
    data: monitoringResponse,
    isLoading: false,
    isFetching: false,
    isError: false,
    error: null,
    refetch,
  } as unknown as ReturnType<typeof useRunMonitoring>);
  vi.mocked(useRunMonitoringStream).mockReturnValue({
    connected: true,
    status: 'live',
    lastUpdatedAt: '2026-05-21T10:14:18Z',
  } as unknown as ReturnType<typeof useRunMonitoringStream>);
  vi.mocked(useRetryFailureDiagnosticsRun).mockReturnValue({
    mutateAsync: retryMutate,
    isPending: false,
  } as unknown as ReturnType<typeof useRetryFailureDiagnosticsRun>);
  vi.mocked(useRunMonitoringAction).mockReturnValue({
    mutateAsync: actionMutate,
    isPending: false,
  } as unknown as ReturnType<typeof useRunMonitoringAction>);
  vi.mocked(useRunMonitoringDecision).mockReturnValue({
    mutateAsync: decisionMutate,
    isPending: false,
  } as unknown as ReturnType<typeof useRunMonitoringDecision>);
  vi.mocked(useCreateRunScenarioDraft).mockReturnValue({
    mutateAsync: scenarioDraftMutate,
    isPending: false,
  } as unknown as ReturnType<typeof useCreateRunScenarioDraft>);

  return { navigate, refetch, retryMutate, actionMutate, decisionMutate, scenarioDraftMutate };
};

describe('RunMonitoringPage', () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('показывает последние прогоны, если runId не указан', async () => {
    const user = userEvent.setup();
    const navigate = vi.fn();
    const refetch = vi.fn();
    vi.mocked(useRouter).mockReturnValue({
      pathname: '/agentops/run-monitoring',
      search: '',
      sessionId: null,
      navigate,
    });
    vi.mocked(useRecentRunMonitoringRuns).mockReturnValue({
      data: {
        generatedAt: '2026-05-21T10:14:18Z',
        runs: [
          {
            runId: 'run-1',
            title: 'Аналитик требований',
            agentName: 'Аналитик требований',
            modelName: 'gpt-4o',
            status: 'running',
            statusLabel: 'Прогон выполняется',
            tone: 'info',
            active: true,
            startedAt: '2026-05-21T10:13:02Z',
            durationMs: 120000,
            totalTokens: 1240000,
            costUsd: 0.0842,
            monitoringPath: '/agentops/runs/run-1/monitoring',
          },
        ],
      },
      isLoading: false,
      isFetching: false,
      isError: false,
      error: null,
      refetch,
    } as unknown as ReturnType<typeof useRecentRunMonitoringRuns>);
    vi.mocked(useRunMonitoring).mockReturnValue({
      data: undefined,
      isLoading: false,
      isFetching: false,
      isError: false,
      error: null,
      refetch: vi.fn(),
    } as unknown as ReturnType<typeof useRunMonitoring>);
    vi.mocked(useRunMonitoringStream).mockReturnValue({
      connected: false,
      status: 'idle',
      lastUpdatedAt: null,
    } as unknown as ReturnType<typeof useRunMonitoringStream>);

    render(<RunMonitoringPage />);

    expect(screen.getByText('Выберите один из последних AgentOps-прогонов')).toBeTruthy();
    expect(screen.getAllByText('Аналитик требований').length).toBeGreaterThanOrEqual(1);

    await user.click(screen.getByRole('button', { name: 'Открыть мониторинг' }));

    expect(navigate).toHaveBeenCalledWith('/agentops/runs/run-1/monitoring');
  });

  it('отображает секции живого мониторинга без экспорта и импорта', () => {
    mockPage();

    render(<RunMonitoringPage />);

    expect(screen.getByText('Мониторинг тестового прогона')).toBeTruthy();
    expect(screen.getByText('Аналитик требований')).toBeTruthy();
    expect(screen.getByText('Начат тестовый прогон')).toBeTruthy();
    expect(screen.getAllByText('2. Вызов агента').length).toBeGreaterThanOrEqual(1);
    expect(screen.getByText('Обработка пакета 665 из 1024')).toBeTruthy();
    expect(screen.getAllByText('Уверенность').length).toBeGreaterThanOrEqual(1);
    expect(screen.getAllByText('Сравнение с базовой линией').length).toBeGreaterThanOrEqual(2);
    expect(screen.getByText('Пауза недоступна')).toBeTruthy();
    expect(screen.getByText('Доля требований, сопоставленных агентом без ручной корректировки.')).toBeTruthy();
    expect(screen.getByText('Диагностика сбоя')).toBeTruthy();
    expect(screen.getByText('План / факт пайплайна')).toBeTruthy();
    expect(screen.getByText('История решений')).toBeTruthy();
    expect(screen.getByText('Проверено после регрессии.')).toBeTruthy();
    expect(screen.getAllByText('Сравнение с базовой линией').length).toBeGreaterThanOrEqual(2);
    expect(screen.getByRole('button', { name: 'Создать сценарий' })).toBeTruthy();
    expect(screen.queryByText(/Export|Import|Download|Upload|Экспорт|Импорт|Скачать|Загрузить/i)).toBeNull();
  });

  it('фильтрует лог событий и ищет по деталям события', async () => {
    const user = userEvent.setup();
    mockPage();

    render(<RunMonitoringPage />);

    await user.click(screen.getByRole('button', { name: 'Предупреждения' }));

    expect(screen.getByText('Найдена потенциальная регрессия')).toBeTruthy();
    expect(screen.queryByText('Начат тестовый прогон')).toBeNull();

    await user.click(screen.getByRole('button', { name: 'Все' }));
    await user.type(screen.getByLabelText('Поиск по событиям'), 'req_dataset');

    expect(screen.getByText('Начат тестовый прогон')).toBeTruthy();
    expect(screen.queryByText('Найдена потенциальная регрессия')).toBeNull();
  });

  it('сворачивает и разворачивает текущую задачу', async () => {
    const user = userEvent.setup();
    mockPage();

    render(<RunMonitoringPage />);

    expect(screen.getByText('Обработка пакета 665 из 1024')).toBeTruthy();

    const collapseButton = screen.getByRole('button', { name: 'Свернуть текущую задачу' });
    expect(collapseButton.getAttribute('aria-expanded')).toBe('true');

    await user.click(collapseButton);

    expect(screen.queryByText('Обработка пакета 665 из 1024')).toBeNull();

    const expandButton = screen.getByRole('button', { name: 'Развернуть текущую задачу' });
    expect(expandButton.getAttribute('aria-expanded')).toBe('false');

    await user.click(expandButton);

    expect(screen.getByText('Обработка пакета 665 из 1024')).toBeTruthy();
  });

  it('открывает детали выбранного шага и пояснение выбранной метрики', async () => {
    const user = userEvent.setup();
    mockPage();

    render(<RunMonitoringPage />);

    await user.click(screen.getByRole('button', { name: /Открыть детали шага 1\. Инициализация/ }));

    const details = within(screen.getByLabelText('Детали шага'));
    expect(details.getByText('1. Инициализация')).toBeTruthy();
    expect(details.getByText('инспектор прогона')).toBeTruthy();

    await user.click(screen.getByRole('button', { name: 'Описание метрики Задержка p95' }));

    expect(screen.getByText('p95 задержки обработки событий прогона.')).toBeTruthy();
    expect(screen.getByText('метрика выполнения')).toBeTruthy();
    expect(screen.getByText('Ниже лучше')).toBeTruthy();
  });

  it('отправляет решение об утверждении из диалога мониторинга', async () => {
    const user = userEvent.setup();
    const { decisionMutate } = mockPage();

    render(<RunMonitoringPage />);

    await user.click(screen.getByRole('button', { name: 'Утвердить' }));
    await user.type(screen.getByPlaceholderText('Комментарий к решению'), 'Утверждено из теста');
    await user.click(screen.getByRole('button', { name: 'Сохранить' }));

    expect(decisionMutate).toHaveBeenCalledWith({
      runId: 'run-1',
      payload: expect.objectContaining({
        projectId: 'project-1',
        decision: 'accepted',
        comment: 'Утверждено из теста',
        provenance: { source: 'run_monitoring_page' },
      }),
    });
  });

  it('открывает артефакты через существующий маршрут evidence trace', async () => {
    const user = userEvent.setup();
    const { navigate } = mockPage();

    render(<RunMonitoringPage />);

    await user.click(screen.getByRole('button', { name: 'Открыть артефакты' }));

    expect(navigate).toHaveBeenCalledWith('/agentops/evidence-trace?runId=run-1&projectId=project-1');
  });

  it('запрашивает паузу через endpoint мониторинга', async () => {
    const user = userEvent.setup();
    const { actionMutate } = mockPage();
    const responseWithPause = {
      ...monitoringResponse,
      actions: {
        ...monitoringResponse.actions,
        pause: {
          ...monitoringResponse.actions.pause,
          enabled: true,
          disabledReason: null,
        },
      },
    };
    vi.mocked(useRunMonitoring).mockReturnValue({
      data: responseWithPause,
      isLoading: false,
      isFetching: false,
      isError: false,
      error: null,
      refetch: vi.fn(),
    } as unknown as ReturnType<typeof useRunMonitoring>);

    render(<RunMonitoringPage />);

    await user.click(screen.getByRole('button', { name: 'Пауза' }));

    expect(actionMutate).toHaveBeenCalledWith({
      runId: 'run-1',
      payload: expect.objectContaining({
        projectId: 'project-1',
        action: 'pause',
        provenance: { source: 'run_monitoring_page' },
      }),
    });
  });

  it('создает черновик сценария из фактического прогона', async () => {
    const user = userEvent.setup();
    const { navigate, scenarioDraftMutate } = mockPage();

    render(<RunMonitoringPage />);

    await user.click(screen.getByRole('button', { name: 'Создать сценарий' }));

    expect(scenarioDraftMutate).toHaveBeenCalledWith({
      runId: 'run-1',
      payload: expect.objectContaining({
        projectId: 'project-1',
        checkType: 'regression',
        requireHumanApproval: true,
        compareWithBaseline: false,
        labels: { source: 'run_monitoring_page' },
      }),
    });
    expect(navigate).toHaveBeenCalledWith('/ai-agent-testing/scenarios/new?draftId=draft-1&sourceRunId=run-1');
  });
});
