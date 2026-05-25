import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { cleanup, render, screen, waitFor } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { AIAgentTestingComparePage } from './AIAgentTestingComparePage';
import * as api from './api';
import { AIAgentTestingRunCompare } from './types';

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
  compareAIAgentTestingRuns: vi.fn(),
}));

const comparison: AIAgentTestingRunCompare = {
  left: {
    runId: 'baseline-run',
    title: 'Эталонный ответ',
    agentName: 'support-agent',
    status: 'COMPLETED',
    verdict: 'PASS',
    totalScore: 88,
    riskLevel: 'LOW',
    durationMs: 2200,
    totalTokens: 2400,
    estimatedCostUsd: 0.04,
  },
  right: {
    runId: 'current-run',
    title: 'Текущий ответ',
    agentName: 'support-agent',
    status: 'COMPLETED',
    verdict: 'PASS',
    totalScore: 94,
    riskLevel: 'LOW',
    durationMs: 1800,
    totalTokens: 2100,
    estimatedCostUsd: 0.03,
  },
  deltas: [
    {
      group: 'score',
      label: 'Оценка',
      leftValue: '88',
      rightValue: '94',
      direction: 'improved',
      severity: 'positive',
      explanation: 'Оценка выросла на 6 пунктов',
    },
    {
      group: 'latency',
      label: 'Задержка',
      leftValue: '2.20с',
      rightValue: '1.80с',
      direction: 'improved',
      severity: 'positive',
      explanation: 'Задержка ниже',
    },
    {
      group: 'assertions',
      label: 'Проверка: traceability',
      leftValue: 'Трассировка отсутствует',
      rightValue: 'PASS',
      direction: 'improved',
      severity: 'positive',
      explanation: 'Проверка исправлена относительно baseline',
    },
  ],
  summary: {
    verdict: 'IMPROVED',
    title: 'Проверка регрессии',
    message: 'Текущий прогон лучше эталона',
    improved: 2,
    degraded: 0,
    unchanged: 0,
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
  it('renders comparison summary and deltas without import/export actions', async () => {
    vi.mocked(api.compareAIAgentTestingRuns).mockResolvedValue(comparison);

    renderPage();

    await waitFor(() => {
      expect(api.compareAIAgentTestingRuns).toHaveBeenCalledWith('baseline-run', 'current-run');
    });
    expect(await screen.findByText('Проверка регрессии')).toBeTruthy();
    expect(await screen.findByText('Эталонный ответ')).toBeTruthy();
    expect(await screen.findByText('Текущий ответ')).toBeTruthy();
    expect(await screen.findByText(/Оценка выросла на 6 пунктов/)).toBeTruthy();
    expect(await screen.findByText(/Задержка ниже/)).toBeTruthy();
    expect(await screen.findByText(/Проверка исправлена относительно baseline/)).toBeTruthy();
    expect(screen.getAllByText('Стоимость').length).toBeGreaterThan(0);
    expect(screen.queryByText(/Импорт|Экспорт|Export|Import|Download|Upload/i)).toBeNull();
  });

  it('shows a recoverable empty-parameters state', async () => {
    routerState.search = '';

    renderPage();

    expect(api.compareAIAgentTestingRuns).not.toHaveBeenCalled();
    expect(screen.getByRole('button')).toBeTruthy();
  });
});
