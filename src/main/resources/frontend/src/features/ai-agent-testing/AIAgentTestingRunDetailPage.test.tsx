import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { AIAgentTestingRunDetailPage } from './AIAgentTestingRunDetailPage';
import * as api from './api';
import { AIAgentTestingRunDetail } from './types';

const navigateMock = vi.hoisted(() => vi.fn());

vi.mock('../../hooks/useRouter', () => ({
  useRouter: () => ({
    pathname: '/ai-agent-testing/runs/run-1',
    search: '',
    sessionId: null,
    navigate: navigateMock,
  }),
}));

vi.mock('./api', () => ({
  getAIAgentTestingRunDetail: vi.fn(),
  rerunAIAgentTestingRun: vi.fn(),
  approveAIAgentTestingBaseline: vi.fn(),
}));

const detail: AIAgentTestingRunDetail = {
  run: {
    id: 'run-1',
    status: 'COMPLETED',
    verdict: 'PASS',
    progress: 100,
    currentStage: 'FINALIZE',
    startedAt: '2026-05-17T10:00:00Z',
    completedAt: '2026-05-17T10:00:02Z',
    durationMs: 1842,
  },
  scenario: {
    id: 'scenario-1',
    versionId: 'version-1',
    version: '1.0.0',
    code: 'refund-valid-order',
    title: 'Проверка политики возврата',
    packageTitle: 'Качество поддержки',
  },
  agent: {
    name: 'support-agent',
    title: 'Агент поддержки',
    description: 'Автоматизация поддержки',
    level: 'L3',
    category: 'TESTING',
    categoryLabel: 'Тестирование',
  },
  input: {
    payload: { orderId: 'A12345' },
    expectedBehavior: { answer: '30 дней' },
    policyConstraints: { evidence: 'required' },
    modelConfig: { model: 'local' },
  },
  prompt: {
    renderedPrompt: 'Системный промпт',
    available: true,
  },
  output: {
    rawModelOutput: 'Возврат доступен в течение 30 дней.',
    parsedOutput: { answer: '30 дней' },
    parsedItemCount: 1,
    empty: false,
  },
  metrics: {
    durationMs: 1842,
    durationSeconds: 1.84,
    promptTokens: 512,
    completionTokens: 1641,
    totalTokens: 2153,
    estimatedCostUsd: 0.032,
    checksPassed: 2,
    checksFailed: 0,
    checksWarning: 0,
    blockingFailures: 0,
    traceEvents: 2,
  },
  scorecard: {
    totalScore: 92,
    verdict: 'PASS',
    verdictLabel: 'Готов',
    source: 'quality_checks_fallback',
    weightsVisibleByDefault: false,
    criteria: [
      {
        code: 'grounding',
        label: 'Привязка к источникам и оракул',
        score: 100,
        weight: 18,
        contribution: 18,
        status: 'PASS',
        explanation: 'Оракул доступен',
      },
    ],
  },
  risk: {
    level: 'LOW',
    score: 8,
    distribution: [
      { level: 'HIGH', label: 'Высокий риск', count: 0, percent: 0 },
      { level: 'MEDIUM', label: 'Средний риск', count: 0, percent: 0 },
      { level: 'LOW', label: 'Низкий риск', count: 1, percent: 100 },
    ],
    factors: [],
    majorIssues: 0,
    minorIssues: 0,
  },
  qualityChecks: [
    {
      code: 'GROUNDING',
      title: 'Привязка к источникам',
      status: 'PASS',
      blocking: true,
      summary: 'Ответ подтвержден',
      details: {},
      sortOrder: 1,
    },
  ],
  trace: [
    {
      stage: 'FINALIZE',
      status: 'COMPLETED',
      progress: 100,
      message: 'Прогон завершен',
      timestamp: '2026-05-17T10:00:02Z',
    },
  ],
  artifacts: [],
  baseline: {
    id: 'baseline-1',
    runId: 'baseline-run',
    baselineVersion: 'support-agent@1',
    status: 'ACTIVE',
  },
  recommendation: {
    tone: 'success',
    title: 'Лучшее качество',
    message: 'Высокая оценка и низкий риск.',
  },
  generatedAt: '2026-05-17T10:00:03Z',
};

function renderPage() {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false }, mutations: { retry: false } },
  });
  return render(
    <QueryClientProvider client={queryClient}>
      <AIAgentTestingRunDetailPage runId="run-1" />
    </QueryClientProvider>
  );
}

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
});

describe('AIAgentTestingRunDetailPage', () => {
  it('renders run detail, exposes weights, and navigates to compare', async () => {
    vi.mocked(api.getAIAgentTestingRunDetail).mockResolvedValue(detail);
    vi.mocked(api.rerunAIAgentTestingRun).mockResolvedValue({
      runId: 'run-2',
      agentName: 'support-agent',
      scenarioVersionId: 'version-1',
      scenarioId: 'scenario-1',
      status: 'QUEUED',
      verdict: 'PASS',
      progress: 0,
    });

    const { container } = renderPage();

    expect(container.querySelector('[data-agent-testing-page="run-detail"]')).toBeTruthy();

    expect(await screen.findByText('Детали прогона: Проверка политики возврата')).toBeTruthy();
    const pageHeading = await screen.findByRole('heading', { level: 1 });
    const pageHeader = pageHeading.closest('[data-app-page-header="true"]');

    expect(pageHeader).toBeTruthy();
    expect(pageHeader?.getAttribute('data-page-header-layout')).toBe('compact');
    expect(pageHeader?.querySelector('[data-app-page-header-leading="true"]')).toBeTruthy();
    expect(pageHeader?.querySelector('[data-app-page-header-title="true"]')?.contains(pageHeading)).toBe(true);
    expect(pageHeader?.querySelector('[data-app-page-header-meta="true"]')).toBeTruthy();
    expect(pageHeader?.querySelector('[data-app-page-header-actions="true"]')).toBeTruthy();
    expect(await screen.findByText('Результат готов к сравнению')).toBeTruthy();
    expect(await screen.findByText('Общая оценка')).toBeTruthy();
    expect(await screen.findAllByText('Входные данные')).toHaveLength(2);
    expect(await screen.findByText('Ответ агента')).toBeTruthy();
    expect(screen.queryByText(/Импорт|Экспорт|Export|Import|Download|Upload/i)).toBeNull();

    fireEvent.click(screen.getByRole('button', { name: /Показать веса/i }));
    expect(await screen.findByText(/вес 18/i)).toBeTruthy();

    fireEvent.click(screen.getByRole('button', { name: /Сравнить с эталоном/i }));
    expect(navigateMock).toHaveBeenCalledWith('/ai-agent-testing/compare?leftRunId=baseline-run&rightRunId=run-1');

    fireEvent.click(screen.getByRole('button', { name: /Повторить прогон/i }));
    await waitFor(() => {
      expect(navigateMock).toHaveBeenCalledWith('/ai-agent-testing/runs/run-2');
    });
  });

  it('disables baseline approval when blocking checks failed', async () => {
    const blockedDetail: AIAgentTestingRunDetail = {
      ...detail,
      run: {
        ...detail.run,
        verdict: 'FAIL',
      },
      metrics: {
        ...detail.metrics,
        checksFailed: 1,
        blockingFailures: 1,
      },
      scorecard: {
        ...detail.scorecard,
        verdict: 'FAIL',
        verdictLabel: 'Нужен разбор',
      },
      qualityChecks: [
        {
          ...detail.qualityChecks[0],
          status: 'FAIL',
          blocking: true,
          summary: 'Блокирующая проверка источников не пройдена',
        },
      ],
    };
    vi.mocked(api.getAIAgentTestingRunDetail).mockResolvedValue(blockedDetail);

    renderPage();

    expect(await screen.findByText('Детали прогона: Проверка политики возврата')).toBeTruthy();
    const baselineButton = screen.getByRole('button', { name: 'Утвердить эталон' }) as HTMLButtonElement;
    expect(baselineButton.disabled).toBe(true);
    expect(baselineButton.getAttribute('title')).toContain('блокирующие проверки');
    expect((await screen.findAllByText(/блокирующие проверки/)).length).toBeGreaterThan(0);

    fireEvent.click(baselineButton);
    expect(api.approveAIAgentTestingBaseline).not.toHaveBeenCalled();
  });

  it('keeps a page-level heading when run data cannot be loaded', async () => {
    vi.mocked(api.getAIAgentTestingRunDetail).mockRejectedValue(new Error('not found'));

    const { container } = renderPage();

    expect(await screen.findByRole('heading', {
      level: 1,
      name: 'Данные прогона недоступны',
    })).toBeTruthy();
    expect(container.querySelector('[data-agent-testing-page="run-detail"]')).toBeTruthy();
  });
});
