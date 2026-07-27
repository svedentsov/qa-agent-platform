import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { AIAgentTestingScenariosPage } from './AIAgentTestingScenariosPage';
import * as api from './api';
import { AIAgentTestingScenarioCatalog } from './types';

const routerState = vi.hoisted(() => ({
  navigate: vi.fn(),
  search: '?agentName=support-agent',
}));

vi.mock('../../hooks/useRouter', () => ({
  useRouter: () => ({
    pathname: '/ai-agent-testing/scenarios',
    search: routerState.search,
    sessionId: null,
    navigate: routerState.navigate,
  }),
}));

vi.mock('./api', () => ({
  getAIAgentTestingScenarios: vi.fn(),
  launchAIAgentTestingScenario: vi.fn(),
}));

const catalog: AIAgentTestingScenarioCatalog = {
  packages: [
    {
      id: 'package-1',
      code: 'support-quality',
      title: 'Качество поддержки',
      version: '1.0.0',
      description: 'Сценарии поддержки клиентов',
      status: 'ACTIVE',
      scenarios: [
        {
          id: 'scenario-1',
          code: 'refund-valid-order',
          title: 'Проверка политики возврата',
          agentName: 'support-agent',
          activeVersionId: 'version-1',
          activeVersion: '1.0.0',
          lastRunId: 'run-1',
          lastVerdict: 'PASS',
          lastRiskLevel: 'LOW',
          baselineRunId: 'baseline-run',
          runCount: 4,
          successRate: 100,
          hasOracle: true,
        },
      ],
    },
  ],
  generatedAt: '2026-05-17T10:00:00Z',
};

function renderPage() {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  return render(
    <QueryClientProvider client={queryClient}>
      <AIAgentTestingScenariosPage />
    </QueryClientProvider>
  );
}

afterEach(() => {
  cleanup();
  routerState.search = '?agentName=support-agent';
  vi.clearAllMocks();
});

describe('AIAgentTestingScenariosPage', () => {
  it('renders scenario catalog, filters locally, and opens the latest run', async () => {
    vi.mocked(api.getAIAgentTestingScenarios).mockResolvedValue(catalog);

    renderPage();

    await waitFor(() => {
      expect(api.getAIAgentTestingScenarios).toHaveBeenCalledWith('support-agent');
    });
    expect(await screen.findByText('Качество поддержки')).toBeTruthy();
    expect(await screen.findByText('Проверка политики возврата')).toBeTruthy();
    expect(await screen.findByText(/refund-valid-order/)).toBeTruthy();
    expect(screen.getByRole('tab', { name: /Готовы 1/i })).toBeTruthy();
    expect(screen.getByRole('tab', { name: /Без эталона 0/i })).toBeTruthy();
    expect(screen.queryByText(/Импорт|Экспорт|Export|Import|Download|Upload/i)).toBeNull();

    fireEvent.click(screen.getByRole('button', { name: /Открыть сценарий/i }));
    expect(routerState.navigate).toHaveBeenCalledWith('/ai-agent-testing/scenarios/scenario-1');

    fireEvent.click(screen.getByRole('button', { name: /Посмотреть результат/i }));
    expect(routerState.navigate).toHaveBeenCalledWith('/ai-agent-testing/runs/run-1');

    fireEvent.click(screen.getByRole('tab', { name: /Доработать 0/i }));
    expect(await screen.findByText(/не найдены/i)).toBeTruthy();

    fireEvent.click(screen.getByRole('tab', { name: /Все 1/i }));
    expect(await screen.findByText('Проверка политики возврата')).toBeTruthy();

    const searchBox = screen.getByRole('searchbox', { name: 'Поиск' });
    expect(searchBox.closest('.fui-SearchBox')?.querySelector('.fui-SearchBox__contentBefore')).toBeNull();

    fireEvent.change(searchBox, { target: { value: 'not-present' } });
    expect(await screen.findByText(/не найдены/i)).toBeTruthy();
  });
});
