import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { AIAgentTestingRuntimeDiagnosticsPage } from './AIAgentTestingRuntimeDiagnosticsPage';
import * as api from './api';
import { RuntimeDiagnosticsResponse } from './types';

const navigateMock = vi.hoisted(() => vi.fn());

vi.mock('../../hooks/useRouter', () => ({
  useRouter: () => ({
    pathname: '/ai-agent-testing/runs/run-1/diagnostics',
    search: '?baselineRunId=baseline-1',
    sessionId: null,
    navigate: navigateMock,
  }),
}));

vi.mock('./api', () => ({
  getRuntimeDiagnostics: vi.fn(),
  rerunAIAgentTestingRun: vi.fn(),
}));

const diagnostics: RuntimeDiagnosticsResponse = {
  header: {
    runId: 'run-1',
    runDisplayName: 'Запуск #run-1',
    scenarioName: 'Проверка ответа агента',
    environment: 'staging',
    agentVersion: '1.12.0',
    agentName: 'SupportAgent',
    status: 'completed',
    statusLabel: 'Завершен',
    verdict: 'pass',
    verdictLabel: 'УСПЕШНО',
    startedAt: '2026-05-24T10:24:18Z',
    finishedAt: '2026-05-24T10:26:50Z',
    durationMs: 152000,
    durationText: '02:32.000',
    triggeredBy: 'Алексей К.',
    modelName: 'gpt-4.1',
    baselineRunId: 'baseline-1',
    live: false,
  },
  breadcrumbs: [
    { label: 'Тестирование ИИ-агентов', path: '/ai-agent-testing', current: false },
    { label: 'Прогоны', path: '/ai-agent-testing', current: false },
    { label: 'Запуск #run-1', path: '/ai-agent-testing/runs/run-1', current: false },
    { label: 'Диагностика', current: true },
  ],
  tabs: [
    { key: 'overview', label: 'Обзор', targetRoute: '/ai-agent-testing/runs/run-1/diagnostics', active: true, enabled: true },
    { key: 'events', label: 'События', targetRoute: '#events', active: false, enabled: true, badgeCount: 1 },
  ],
  planFact: {
    steps: [
      {
        stepKey: 'draft_saved',
        title: 'Черновик сохранён',
        order: 1,
        plannedLabel: '10:24:18.000',
        actualLabel: '10:24:18.123',
        plannedAt: '2026-05-24T10:24:18Z',
        actualAt: '2026-05-24T10:24:18.123Z',
        plannedDurationMs: 1000,
        actualDurationMs: 123,
        deviationMs: 123,
        deviationText: '+123ms',
        status: 'SUCCESS',
        severity: 'success',
        blocking: false,
        expectedEventTypes: ['draft.saved'],
        actualEventTypes: ['draft.saved'],
        missingEventTypes: [],
      },
    ],
    legend: [],
    expandable: false,
    expanded: false,
    maxPositiveDeviationMs: 123,
    maxNegativeDeviationMs: 0,
  },
  kpis: {
    columnsDesktop: 4,
    columnsTablet: 3,
    columnsMobile: 1,
    cards: [
      {
        key: 'traceCompleteness',
        title: 'Полнота трассы',
        value: '98.31%',
        subtitle: 'Ожидалось: ≥ 95%',
        status: 'success',
        severity: 'success',
      },
      {
        key: 'errors',
        title: 'Ошибки',
        value: '1',
        subtitle: 'Критические: 0',
        status: 'warning',
        severity: 'warning',
        eventFilter: { eventStatus: 'ERROR' },
      },
    ],
  },
  events: {
    rows: [
      {
        id: 'event-1',
        occurredAt: '2026-05-24T10:24:18.123Z',
        timeText: '10:24:18.123',
        stepTitle: 'Черновик сохранён',
        source: 'orchestrator',
        eventType: 'draft.saved',
        payloadStatus: 'OK',
        payloadStatusLabel: 'OK',
        payloadSummary: 'id: draft_9baf3c',
        evidenceLinks: [{ id: 'payload', label: 'payload.json', kind: 'payload' }],
        tags: ['system'],
        severity: 'success',
        expandable: true,
        traceId: 'trace-1',
        spanId: 'span-1',
        maskedPayload: true,
        redactedFields: ['authorization'],
        payload: { id: 'draft_9baf3c', authorization: '***' },
      },
    ],
    filters: {
      sources: [{ value: 'orchestrator', label: 'orchestrator', count: 1 }],
      eventTypes: [{ value: 'draft.saved', label: 'draft.saved', count: 1 }],
      statuses: [{ value: 'OK', label: 'OK', count: 1 }],
    },
    pagination: { page: 0, size: 50, totalElements: 1, totalPages: 1, first: true, last: true },
    columns: [],
    autoRefreshEnabled: false,
    lastUpdatedAt: '2026-05-24T10:26:50Z',
  },
  qualityGate: {
    status: 'pass',
    statusLabel: 'Успешно',
    score: 92.4,
    threshold: 80,
    rulesPassed: 1,
    rulesTotal: 1,
    blockingViolations: 0,
    triggeredRules: [
      {
        code: 'QG-001',
        name: 'Полнота трассы ≥ 95%',
        severity: 'low',
        status: 'pass',
        statusLabel: 'Пройдено',
        tone: 'success',
        passed: true,
        blocking: false,
      },
    ],
  },
  verdictExplanation: {
    verdict: 'pass',
    verdictLabel: 'УСПЕШНО',
    tone: 'success',
    summary: 'Run завершен успешно.',
    factors: [],
    recommendations: [],
  },
  diagnosticsSummary: {
    items: [{ key: 'traceCompleteness', label: 'Полнота трассы', value: '98.31%', tone: 'success' }],
    warnings: [],
  },
  charts: {
    eventSources: {
      key: 'eventSources',
      title: 'Топ источников событий',
      type: 'donut',
      points: [{ label: 'orchestrator', value: 1, tone: 'success', metadata: {} }],
    },
    latencyDistribution: {
      key: 'latencyDistribution',
      title: 'Распределение задержек',
      type: 'histogram',
      points: [{ label: '0-250ms', value: 1, tone: 'success', metadata: {} }],
    },
    tokenUsage: {
      key: 'tokenUsage',
      title: 'Использование токенов',
      type: 'donut',
      points: [{ label: 'Входные', value: 100, tone: 'info', metadata: {} }],
    },
    qualityTrend: {
      key: 'qualityTrend',
      title: 'Динамика оценки качества',
      type: 'line',
      points: [{ label: 'Текущий', value: 92.4, tone: 'success', metadata: {} }],
    },
  },
  insights: {
    rootCause: {
      code: 'first-error-event',
      title: 'Первое ошибочное событие',
      summary: 'tool.error',
      tone: 'danger',
      severity: 'high',
      source: 'agent.runtime',
    },
    anomalies: [
      {
        code: 'latency-spike',
        title: 'Скачок задержки',
        summary: 'P95 выше обычного профиля.',
        tone: 'warning',
        severity: 'medium',
      },
    ],
    recommendations: [
      {
        code: 'review-warning-events',
        title: 'Проверить предупреждения выполнения',
        description: 'Откройте связанные события и проверьте источник деградации.',
        priority: 'medium',
        tone: 'warning',
        eventFilter: { eventStatus: 'WARN' },
      },
    ],
    baselineDeltas: [
      {
        key: 'qualityScore',
        label: 'Оценка качества',
        currentValue: '92.4',
        baselineValue: '88.1',
        deltaValue: 4.3,
        deltaText: '+4.3',
        tone: 'success',
        improved: true,
      },
    ],
    emptyStates: [],
  },
  rightRail: {
    finalVerdict: {
      verdict: 'pass',
      label: 'УСПЕШНО',
      tone: 'success',
      summary: 'Run завершен успешно.',
      successful: true,
    },
    qualityScore: {
      value: 92.4,
      maxValue: 100,
      threshold: 80,
      tone: 'success',
      label: '92.4 / 100',
    },
    triggeredRules: [
      {
        code: 'QG-001',
        name: 'Полнота трассы ≥ 95%',
        severity: 'low',
        status: 'pass',
        statusLabel: 'Пройдено',
        tone: 'success',
        passed: true,
        blocking: false,
      },
    ],
    diagnosticsSummary: {
      items: [{ key: 'traceCompleteness', label: 'Полнота трассы', value: '98.31%', tone: 'success' }],
      warnings: [],
    },
    rootCause: {
      code: 'first-error-event',
      title: 'Первое ошибочное событие',
      summary: 'tool.error',
      tone: 'danger',
      severity: 'high',
      source: 'agent.runtime',
    },
    anomalies: [
      {
        code: 'latency-spike',
        title: 'Скачок задержки',
        summary: 'P95 выше обычного профиля.',
        tone: 'warning',
        severity: 'medium',
      },
    ],
    recommendations: [
      {
        code: 'review-warning-events',
        title: 'Проверить предупреждения выполнения',
        description: 'Откройте связанные события и проверьте источник деградации.',
        priority: 'medium',
        tone: 'warning',
        eventFilter: { eventStatus: 'WARN' },
      },
    ],
    baselineDeltas: [
      {
        key: 'qualityScore',
        label: 'Оценка качества',
        currentValue: '92.4',
        baselineValue: '88.1',
        deltaValue: 4.3,
        deltaText: '+4.3',
        tone: 'success',
        improved: true,
      },
    ],
    primaryActions: [
      { key: 'openRunInspector', label: 'Открыть инспектор запуска', icon: 'ExternalLink', path: '/agentops/run-inspector?runId=run-1', enabled: true, tone: 'primary' },
      { key: 'compareBaseline', label: 'Сравнить с эталоном', icon: 'GitCompare', path: '/ai-agent-testing/compare?leftRunId=baseline-1&rightRunId=run-1', enabled: true, tone: 'neutral' },
      { key: 'retryRun', label: 'Повторить запуск', icon: 'RotateCcw', path: '/ai-agent-testing/runs/run-1', enabled: true, tone: 'neutral' },
    ],
  },
  actions: {
    primary: [],
    secondary: [],
  },
  pageState: {
    generatedAt: '2026-05-24T10:26:50Z',
    terminal: true,
    streamRecommended: false,
    status: 'ready',
    warnings: [],
  },
};

function renderPage() {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false }, mutations: { retry: false } },
  });
  return render(
    <QueryClientProvider client={queryClient}>
      <AIAgentTestingRuntimeDiagnosticsPage runId="run-1" />
    </QueryClientProvider>
  );
}

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
});

describe('AIAgentTestingRuntimeDiagnosticsPage', () => {
  it('renders diagnostics inside AI agent testing without data transfer controls', async () => {
    vi.mocked(api.getRuntimeDiagnostics).mockResolvedValue(diagnostics);

    renderPage();

    expect(await screen.findByText('Диагностика выполнения')).toBeTruthy();
    expect(await screen.findByText('Тестирование ИИ-агентов')).toBeTruthy();
    expect(await screen.findByText('План и факт: выполнение сценария')).toBeTruthy();
    expect((await screen.findAllByText('Полнота трассы')).length).toBeGreaterThan(0);
    expect(await screen.findByText('События выполнения')).toBeTruthy();
    expect((await screen.findAllByText('Оценка качества')).length).toBeGreaterThan(0);
    expect(await screen.findByText('Первопричина')).toBeTruthy();
    expect(await screen.findByText('Что сделать дальше')).toBeTruthy();
    expect(await screen.findByText('+4.3')).toBeTruthy();
    expect(screen.queryByText(/Импорт|Экспорт|Export|Import|Download|Upload/i)).toBeNull();
  });

  it('opens masked event details, filters by KPI and starts rerun from the right rail', async () => {
    vi.mocked(api.getRuntimeDiagnostics).mockResolvedValue(diagnostics);
    vi.mocked(api.rerunAIAgentTestingRun).mockResolvedValue({
      runId: 'run-2',
      agentName: 'SupportAgent',
      scenarioVersionId: 'version-1',
      scenarioId: 'scenario-1',
      status: 'QUEUED',
      progress: 0,
    });

    renderPage();

    const detailButton = await screen.findByRole('button', { name: 'Открыть детали события' });
    fireEvent.click(detailButton);
    expect(await screen.findByText('ID трассы')).toBeTruthy();
    expect(await screen.findByText(/Чувствительные поля скрыты/i)).toBeTruthy();
    fireEvent.click(await screen.findByRole('button', { name: 'Закрыть панель' }));
    await waitFor(() => expect(screen.queryByRole('dialog', { name: 'Детали события' })).toBeNull());
    await waitFor(() => expect(document.querySelector('body > div[aria-hidden="true"]')).toBeNull(), { timeout: 5_000 });

    fireEvent.click(await screen.findByRole('button', { name: /Ошибки/i }));
    await waitFor(() => expect(api.getRuntimeDiagnostics).toHaveBeenLastCalledWith('run-1', expect.objectContaining({
      eventStatus: 'ERROR',
    })));

    fireEvent.click(await screen.findByRole('button', { name: /Повторить запуск/i }));
    await waitFor(() => expect(api.rerunAIAgentTestingRun).toHaveBeenCalledWith('run-1'));
    await waitFor(() => expect(navigateMock).toHaveBeenCalledWith('/ai-agent-testing/runs/run-2/diagnostics'));
  });
});
