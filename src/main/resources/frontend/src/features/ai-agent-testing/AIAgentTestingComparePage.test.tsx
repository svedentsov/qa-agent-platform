import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { cleanup, render, screen, waitFor } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { AIAgentTestingComparePage } from './AIAgentTestingComparePage';
import * as api from './api';
import { AIAgentTestingBaselineComparison } from './types';

const routerState = vi.hoisted(() => ({
  navigate: vi.fn(),
  search: '?leftRunId=baseline-run&rightRunId=current-run',
}));

vi.mock('../../hooks/useRouter', () => ({
  useRouter: () => ({
    pathname: '/ai-agent-testing/compare',
    search: routerState.search,
    sessionId: null,
    navigate: routerState.navigate,
  }),
}));

vi.mock('./api', () => ({
  getAIAgentTestingBaselineComparison: vi.fn(),
  promoteAIAgentTestingCandidateBaseline: vi.fn(),
  rerunAIAgentTestingRun: vi.fn(),
}));

const comparison: AIAgentTestingBaselineComparison = {
  breadcrumbs: [
    { label: 'Тестирование ИИ-агентов', path: '/ai-agent-testing', current: false },
    { label: 'Сценарии', path: '/ai-agent-testing/scenarios', current: false },
    { label: 'Возврат товара', current: false },
    { label: 'Сравнение с эталоном', current: true },
  ],
  tabs: [
    { key: 'overview', label: 'Обзор', active: true, enabled: true },
    { key: 'metrics', label: 'Метрики', active: false, enabled: true },
  ],
  context: {
    scenarioName: 'Возврат товара',
    scenarioId: 'scenario-1',
    scenarioCode: 'returns',
    agentName: 'support-agent',
    agentTitle: 'Агент поддержки',
    modelName: 'gpt-4o',
    promptVersion: 'v3.2.1',
    datasetName: 'Набор вопросов по возвратам',
    environment: 'prod',
    ownerName: 'Екатерина Смирнова',
    teamName: 'Поддержка клиентов',
  },
  runs: {
    candidate: {
      runId: 'current-run',
      role: 'candidate',
      title: 'Кандидат',
      status: 'COMPLETED',
      verdict: 'PASS',
      startedAt: '2026-05-17T10:00:00Z',
      completedAt: '2026-05-17T10:01:00Z',
      environment: 'prod',
      ownerName: 'Екатерина Смирнова',
      totalScore: 94,
      passRate: 93.6,
      latencySeconds: 2.42,
      estimatedCostUsd: 0.186,
      totalTokens: 2100,
      baseline: false,
    },
    baseline: {
      runId: 'baseline-run',
      role: 'baseline',
      title: 'Эталон',
      status: 'COMPLETED',
      verdict: 'PASS',
      startedAt: '2026-05-10T09:00:00Z',
      completedAt: '2026-05-10T09:01:00Z',
      environment: 'prod',
      ownerName: 'Алексей Иванов',
      totalScore: 88,
      passRate: 88.7,
      latencySeconds: 2.15,
      estimatedCostUsd: 0.173,
      totalTokens: 2300,
      baseline: true,
    },
  },
  metrics: [
    {
      key: 'overall_score',
      label: 'Итоговый балл',
      unit: 'баллы',
      candidate: { numeric: 94, display: '94.00' },
      baseline: { numeric: 88, display: '88.00' },
      absoluteDelta: 6,
      absoluteDeltaDisplay: '+6.00',
      percentDelta: 6.82,
      percentDeltaDisplay: '+6.82%',
      confidenceInterval: 'недоступен',
      pValue: null,
      significanceLabel: 'нет paired sample',
      direction: 'improved',
      trend: 'up',
      severity: 'success',
      lowerIsBetter: false,
    },
    {
      key: 'duration_seconds',
      label: 'Длительность выполнения',
      unit: 'сек',
      candidate: { numeric: 2.42, display: '2.42с' },
      baseline: { numeric: 2.15, display: '2.15с' },
      absoluteDelta: 0.27,
      absoluteDeltaDisplay: '+0.270с',
      percentDelta: 12.56,
      percentDeltaDisplay: '+12.56%',
      confidenceInterval: 'недоступен',
      pValue: null,
      significanceLabel: 'нет paired sample',
      direction: 'degraded',
      trend: 'down',
      severity: 'danger',
      lowerIsBetter: true,
    },
  ],
  recommendation: {
    decision: 'promote',
    tone: 'success',
    title: 'Сделать кандидата новым эталоном',
    message: 'Кандидат улучшает ключевые показатели.',
    primaryActionLabel: 'Сделать кандидата эталоном',
    primaryActionEnabled: true,
    confidenceLevel: 'высокая',
    confidenceScore: 0.91,
    reasons: ['Блокирующих регрессий не найдено'],
  },
  details: {
    candidateSampleSize: 1200,
    baselineSampleSize: 1182,
    matchedCount: 1182,
    unmatchedCount: 18,
    method: 'Сравнение сохраненных метрик запусков',
    multiplicityCorrection: 'Не применялась: paired sample не сохранен',
    unitOfAnalysis: 'Сохраненная метрика или проверка качества',
    stratification: 'По сценарию и агенту',
  },
  responsePreview: {
    requestId: 'run:current',
    promptSnippet: 'промпт',
    candidateAnswer: 'Вы можете вернуть товар в течение 30 дней.',
    baselineAnswer: 'Вы можете вернуть товар в течение 30 дней с момента заказа.',
    differenceCount: 1,
    selectedExampleLabel: 'Пример',
    diffSegments: [
      {
        type: 'changed',
        candidateText: 'Вы можете вернуть товар в течение 30 дней.',
        baselineText: 'Вы можете вернуть товар в течение 30 дней с момента заказа.',
      },
    ],
  },
  assertions: [
    {
      code: 'RETURN_RULE',
      title: 'Правило возврата 30 дней',
      baselineStatus: 'FAIL',
      candidateStatus: 'PASS',
      transition: 'НЕ ПРОЙДЕНА -> ПРОЙДЕНА',
      tone: 'success',
      changed: true,
      blocking: true,
      summary: 'Проверка исправлена',
    },
  ],
  failedMetrics: [
    {
      key: 'duration_seconds',
      label: 'Длительность выполнения',
      candidateValue: '2.42с',
      baselineValue: '2.15с',
      delta: '+0.270с',
      severity: 'danger',
    },
  ],
  metricDrillDown: [
    {
      metricKey: 'overall_score',
      title: 'Итоговый балл',
      severity: 'success',
      reasons: ['Кандидат: 94.00, эталон: 88.00', 'Статистика: paired sample n=3'],
      cases: [
        {
          caseKey: 'TC-1',
          title: 'Проверка срока возврата',
          candidateStatus: 'ПРОЙДЕНА',
          baselineStatus: 'ПРОЙДЕНА',
          candidateScore: 0.96,
          baselineScore: 0.88,
          deltaDisplay: '+0.080',
          severity: 'success',
        },
      ],
      relatedAssertions: ['Правило возврата 30 дней'],
      artifactRefs: ['кандидат:parsed-output'],
    },
  ],
  caseComparisons: [
    {
      caseKey: 'TC-1',
      title: 'Проверка срока возврата',
      candidateStatus: 'ПРОЙДЕНА',
      baselineStatus: 'ПРОЙДЕНА',
      candidateScore: 0.96,
      baselineScore: 0.88,
      deltaDisplay: '+0.080',
      matched: true,
      changed: true,
      severity: 'success',
    },
    {
      caseKey: 'TC-2',
      title: 'Проверка задержки ответа',
      candidateStatus: 'НЕ ПРОЙДЕНА',
      baselineStatus: 'ПРОЙДЕНА',
      candidateScore: 0.78,
      baselineScore: 0.83,
      deltaDisplay: '-0.050',
      matched: true,
      changed: true,
      severity: 'danger',
    },
  ],
  scoreDistribution: {
    candidate: [{ label: '90', value: 0.9 }],
    baseline: [{ label: '80', value: 0.7 }],
  },
  scoreHistory: [
    { runId: 'baseline-run', startedAt: '2026-05-10T09:00:00Z', score: 88, verdict: 'PASS', candidate: false, baseline: true },
    { runId: 'current-run', startedAt: '2026-05-17T10:00:00Z', score: 94, verdict: 'PASS', candidate: true, baseline: false },
  ],
  baselineFreshness: {
    status: 'fresh',
    label: 'Актуален',
    message: 'Возраст эталона: 7 дн.; сценарий: Возврат товара',
    ageDays: 7,
    promptChanged: false,
    modelChanged: false,
    datasetChanged: false,
    reasons: ['Эталон соответствует текущему сценарию'],
  },
  auditTrail: [
    {
      action: 'baseline_promoted',
      actor: 'qa',
      createdAt: '2026-05-10T09:02:00Z',
      summary: 'Эталон принят для сценария',
      details: { baselineRunId: 'baseline-run' },
    },
  ],
  actions: [
    { code: 'promote', label: 'Сделать кандидата эталоном', tone: 'primary', enabled: true },
    { code: 'reject', label: 'Отклонить', tone: 'danger', enabled: true },
    { code: 'rerun', label: 'Запустить повторно', tone: 'secondary', enabled: true },
    { code: 'open_inspector', label: 'Открыть инспектор', tone: 'secondary', enabled: true, path: '/agentops/run-inspector?runId=current-run' },
    { code: 'open_diagnostics', label: 'Открыть диагностику', tone: 'secondary', enabled: true, path: '/ai-agent-testing/runs/current-run/diagnostics' },
  ],
  pageState: {
    status: 'ready',
    baselineFound: true,
    candidateFound: true,
    terminal: true,
    warnings: [],
    metadata: {},
  },
  generatedAt: '2026-05-17T10:00:00Z',
};

function renderPage() {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  return render(
    <QueryClientProvider client={queryClient}>
      <AIAgentTestingComparePage />
    </QueryClientProvider>
  );
}

afterEach(() => {
  cleanup();
  routerState.search = '?leftRunId=baseline-run&rightRunId=current-run';
  vi.clearAllMocks();
});

describe('AIAgentTestingComparePage', () => {
  it('renders rich baseline comparison without import/export actions', async () => {
    vi.mocked(api.getAIAgentTestingBaselineComparison).mockResolvedValue(comparison);

    renderPage();

    await waitFor(() => {
      expect(api.getAIAgentTestingBaselineComparison).toHaveBeenCalledWith('current-run', expect.objectContaining({
        baselineRunId: 'baseline-run',
      }));
    });
    await screen.findByRole('heading', { name: 'Сравнение с эталоном' });
    expect(await screen.findByText('Сделать кандидата новым эталоном')).toBeTruthy();
    expect(await screen.findAllByText('Итоговый балл')).toHaveLength(2);
    expect(await screen.findAllByText('Длительность выполнения')).toHaveLength(2);
    expect(await screen.findAllByText('Правило возврата 30 дней')).toHaveLength(2);
    expect(await screen.findByText('Разбор выбранной метрики')).toBeTruthy();
    expect(await screen.findByText('Свежесть эталона')).toBeTruthy();
    expect(await screen.findByText('История эталона')).toBeTruthy();
    expect(screen.queryByText(/Импорт|Экспорт|Export|Import|Download|Upload/i)).toBeNull();
  });

  it('shows a recoverable empty-parameters state', () => {
    routerState.search = '';

    renderPage();

    expect(api.getAIAgentTestingBaselineComparison).not.toHaveBeenCalled();
    expect(screen.getByRole('button', { name: 'Открыть обзор' })).toBeTruthy();
  });
});
