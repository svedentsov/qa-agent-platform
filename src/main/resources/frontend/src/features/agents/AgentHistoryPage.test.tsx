import { cleanup, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { RouterProvider } from '../../hooks/useRouter';
import { AgentHistoryPage } from './AgentHistoryPage';
import type { AgentExecutionHistoryDto } from './types';
import { useAgentHistoryStore } from './useAgentHistoryStore';

const initialState = useAgentHistoryStore.getState();

const execution: AgentExecutionHistoryDto = {
  id: 'execution-1',
  agentName: 'test-case-generator',
  pipelineName: 'generation-pipeline',
  executionId: 'runtime-1',
  status: 'SUCCESS',
  inputPayload: { projectId: 'qa' },
  outputResult: { generated: 3 },
  summary: 'Создано 3 тест-кейса',
  errorMessage: null,
  durationMs: 1530,
  startedAt: '2026-08-23T10:00:00.000Z',
  completedAt: '2026-08-23T10:00:01.530Z',
  createdAt: '2026-08-23T10:00:00.000Z',
};

const fetchExecutions = vi.fn().mockResolvedValue(undefined);
const fetchExecutionsByTestCase = vi.fn().mockResolvedValue(undefined);

beforeEach(() => {
  window.history.replaceState({}, '', '/agent-history');
  window.localStorage.clear();
  fetchExecutions.mockClear();
  fetchExecutionsByTestCase.mockClear();
  useAgentHistoryStore.setState({
    ...initialState,
    executions: [execution],
    isLoading: false,
    error: null,
    fetchExecutions,
    fetchExecutionsByTestCase,
    searchExecutions: vi.fn().mockResolvedValue(undefined),
    setSortState: vi.fn(),
    reset: vi.fn(),
  }, true);
});

afterEach(() => {
  cleanup();
  useAgentHistoryStore.setState(initialState, true);
  vi.clearAllMocks();
});

const renderPage = () => render(
  <RouterProvider>
    <AgentHistoryPage />
  </RouterProvider>,
);

describe('AgentHistoryPage', () => {
  it('renders the platform table and opens a focus-managed details drawer', async () => {
    const user = userEvent.setup();
    const { container } = renderPage();

    expect(await screen.findByRole('heading', { name: 'История агентов' })).toBeTruthy();
    expect(await screen.findByRole('table')).toBeTruthy();
    await user.click(await screen.findByText('test-case-generator'));

    expect(screen.getByRole('dialog', { name: /test-case-generator/ })).toBeTruthy();
    expect(screen.getByText('Создано 3 тест-кейса')).toBeTruthy();
    expect(screen.getByText(/"projectId": "qa"/)).toBeTruthy();
    expect(container.querySelector('[style]')).toBeNull();
  });

  it('shows a recoverable error state', async () => {
    const user = userEvent.setup();
    useAgentHistoryStore.setState({ error: new Error('История временно недоступна'), executions: [] });
    renderPage();

    expect(await screen.findByRole('alert', { name: 'Не удалось загрузить историю' })).toBeTruthy();
    await user.click(screen.getByRole('button', { name: 'Повторить' }));
    await waitFor(() => expect(fetchExecutions).toHaveBeenCalled());
  });
});
