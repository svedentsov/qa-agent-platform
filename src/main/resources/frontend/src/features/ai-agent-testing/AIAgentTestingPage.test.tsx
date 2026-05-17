import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { AIAgentTestingPage } from './AIAgentTestingPage';
import * as api from './api';
import { AIAgentTestingOverview } from './types';

const navigateMock = vi.hoisted(() => vi.fn());

vi.mock('../../hooks/useRouter', () => ({
  useRouter: () => ({
    pathname: '/ai-agent-testing',
    search: '',
    sessionId: null,
    navigate: navigateMock,
  }),
}));

vi.mock('./api', () => ({
  getAIAgentTestingOverview: vi.fn(),
}));

const overview: AIAgentTestingOverview = {
  agents: [
    {
      name: 'support-agent',
      title: 'Агент поддержки',
      description: 'Автоматизация поддержки клиентов',
      level: 'L3',
      category: 'TESTING',
      categoryLabel: 'Тестирование',
      status: 'READY',
      latestRunAt: null,
      runCount: 0,
      successRate: null,
    },
    {
      name: 'research-agent',
      title: 'Исследовательский агент',
      description: 'Сбор информации',
      level: 'L2',
      category: 'ANALYTICS',
      categoryLabel: 'Аналитика',
      status: 'PASSED',
      latestRunAt: '2026-05-17T09:50:00Z',
      runCount: 3,
      successRate: 100,
    },
  ],
  recentRuns: [
    {
      id: 'run-1',
      agentName: 'research-agent',
      title: 'Сценарий возврата',
      status: 'PASSED',
      verdict: 'PASS',
      durationMs: 1420,
      startedAt: '2026-05-17T09:55:00Z',
      completedAt: '2026-05-17T09:55:02Z',
      source: 'testbench',
    },
  ],
  analytics: {
    agentsCount: 2,
    totalRuns: 4,
    passedRuns: 3,
    failedRuns: 1,
    runningRuns: 0,
    testbenchRuns: 1,
    successRate: 75,
    successRateDelta: 2.4,
    avgResponseTimeSeconds: 1.42,
    avgResponseTimeDeltaSeconds: -0.3,
  },
  successTrend: [
    { label: '17.05', value: 70 },
    { label: '17.05', value: 100 },
  ],
  generatedAt: '2026-05-17T10:00:00Z',
};

function renderPage() {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  return render(
    <QueryClientProvider client={queryClient}>
      <AIAgentTestingPage />
    </QueryClientProvider>
  );
}

afterEach(() => {
  cleanup();
  window.localStorage.clear();
  vi.clearAllMocks();
});

describe('AIAgentTestingPage', () => {
  it('renders testing workspace, selects an agent, and opens its testbench', async () => {
    vi.mocked(api.getAIAgentTestingOverview).mockResolvedValue(overview);

    renderPage();

    expect(await screen.findByText('Тестируйте AI-агентов уверенно')).toBeTruthy();
    expect(await screen.findByRole('heading', { name: 'Каталог агентов' })).toBeTruthy();
    expect(await screen.findByRole('heading', { name: 'Запуск тестов' })).toBeTruthy();
    expect(await screen.findByRole('heading', { name: 'История запусков' })).toBeTruthy();
    expect(await screen.findByRole('heading', { name: 'Аналитика' })).toBeTruthy();
    expect(await screen.findByText('Инспектор запусков')).toBeTruthy();
    expect(await screen.findByText('Трассируемость запусков')).toBeTruthy();
    expect(screen.queryByText(/Импорт|Экспорт|Export|Import|Download|Upload/i)).toBeNull();

    fireEvent.click(screen.getByRole('button', { name: /Агент поддержки/i }));

    expect(await screen.findByText('support-agent')).toBeTruthy();
    const runButton = screen.getByRole('button', { name: /Запустить тест/i });
    fireEvent.click(runButton);

    await waitFor(() => {
      expect(navigateMock).toHaveBeenCalledWith('/agents/support-agent/testbench');
    });
  });
});
