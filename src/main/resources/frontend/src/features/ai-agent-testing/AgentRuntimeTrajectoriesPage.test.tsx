import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { AgentRuntimeTrajectoriesPage } from './AgentRuntimeTrajectoriesPage';
import { api } from '../../api';
import { AgentRuntimeReplayEvaluation, AgentRuntimeTrajectory } from '../../types';

const navigateMock = vi.hoisted(() => vi.fn());
const routerState = vi.hoisted(() => ({
  search: '?sessionId=session-1',
}));

vi.mock('../../hooks/useRouter', () => ({
  useRouter: () => ({
    pathname: '/ai-agent-testing/trajectories',
    search: routerState.search,
    sessionId: null,
    navigate: navigateMock,
  }),
}));

vi.mock('../../components/toast', () => ({
  platformToast: {
    success: vi.fn(),
    error: vi.fn(),
  },
}));

vi.mock('../../api', () => ({
  api: {
    listAgentRuntimeTrajectories: vi.fn(),
    getAgentRuntimeTrajectoryByMessage: vi.fn(),
    replayEvalAgentRuntimeTrajectory: vi.fn(),
  },
}));

const trajectory: AgentRuntimeTrajectory = {
  id: 'trajectory-1',
  sessionId: 'session-1',
  userMessageId: 'user-message-1',
  assistantMessageId: 'assistant-message-1',
  taskId: 'task-1',
  interactionMode: 'AGENT',
  status: 'COMPLETED',
  eventCount: 2,
  finalEvent: 'agent_runtime_final_answer',
  containsError: false,
  userContentHash: '1234567890abcdef1234567890abcdef1234567890abcdef1234567890abcdef',
  assistantContentHash: 'abcdef1234567890abcdef1234567890abcdef1234567890abcdef1234567890',
  trace: [
    { event: 'agent_runtime_decision', details: { capabilityName: 'SESSION_SEARCH' } },
    { event: 'agent_runtime_final_answer', details: { answer: '[скрыто]' } },
  ],
  replayFixture: {
    schema: 'agent-runtime-trajectory-v1',
    status: 'COMPLETED',
    finalEvent: 'agent_runtime_final_answer',
    eventNames: ['agent_runtime_decision', 'agent_runtime_final_answer'],
    contentStored: false,
  },
  evalSummary: {
    schema: 'agent-runtime-eval-summary-v1',
    status: 'COMPLETED',
    eventCount: 2,
    finalEvent: 'agent_runtime_final_answer',
    contextReferenceSetHash: 'reference-hash-1234567890abcdef',
    evidenceFreshnessStatus: 'STALE',
    evidenceStaleReason: 'context-reference-set-changed',
    agentVerificationEvidence: {
      status: 'STALE',
      staleReason: 'context-reference-set-changed',
      referenceSetHash: 'reference-hash-1234567890abcdef',
      rawEvidenceIncluded: false,
    },
    redacted: true,
  },
  createdAt: '2026-06-28T10:00:00Z',
};

const replayResult: AgentRuntimeReplayEvaluation = {
  trajectoryId: 'trajectory-1',
  sessionId: 'session-1',
  assistantMessageId: 'assistant-message-1',
  trajectoryStatus: 'COMPLETED',
  replayReady: true,
  evalPassed: true,
  checks: [
    'trace event count matches trajectory',
    'stored artifacts contain no obvious secrets',
  ],
  failures: [],
  summary: {
    trajectoryStatus: 'COMPLETED',
    eventCount: 2,
  },
  checkedAt: '2026-06-28T10:00:01Z',
};

const parentTrajectory: AgentRuntimeTrajectory = {
  ...trajectory,
  id: 'parent-trajectory',
  assistantMessageId: 'parent-assistant-message',
  taskId: 'parent-exec-1',
  trace: [
    {
      event: 'agent_runtime_observation',
      details: {
        capabilityName: 'DELEGATE_TASK',
        parentExecutionId: 'parent-exec-1',
        childExecutionId: 'child-exec-1',
        target: 'test-designer',
      },
    },
    { event: 'agent_runtime_final_answer', details: { answer: '[скрыто]' } },
  ],
};

const childTrajectory: AgentRuntimeTrajectory = {
  ...trajectory,
  id: 'child-trajectory',
  userMessageId: null,
  assistantMessageId: 'child-exec-1',
  taskId: 'child-exec-1',
  finalEvent: 'agent_child_runtime_result',
  trace: [
    {
      event: 'agent_child_runtime_started',
      details: {
        parentExecutionId: 'parent-exec-1',
        childExecutionId: 'child-exec-1',
        target: 'test-designer',
        syntheticChildTrajectory: true,
      },
    },
    {
      event: 'agent_child_runtime_result',
      details: {
        parentExecutionId: 'parent-exec-1',
        childExecutionId: 'child-exec-1',
        status: 'SUCCESS',
        syntheticChildTrajectory: true,
      },
    },
  ],
};

function renderPage() {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false }, mutations: { retry: false } },
  });
  return render(
    <QueryClientProvider client={queryClient}>
      <AgentRuntimeTrajectoriesPage />
    </QueryClientProvider>
  );
}

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
  routerState.search = '?sessionId=session-1';
});

describe('AgentRuntimeTrajectoriesPage', () => {
  it('renders execution records and runs local replay eval', async () => {
    vi.mocked(api.listAgentRuntimeTrajectories).mockResolvedValue([trajectory]);
    vi.mocked(api.replayEvalAgentRuntimeTrajectory).mockResolvedValue(replayResult);

    renderPage();

    expect(await screen.findByText('Записи выполнения агента')).toBeTruthy();
    fireEvent.click(await screen.findByRole('button', { name: /Открыть запись выполнения/i }));
    expect((await screen.findAllByText('agent_runtime_final_answer')).length).toBeGreaterThan(0);
    expect(await screen.findByText('Свежесть доказательств')).toBeTruthy();
    expect(await screen.findByText('Устарели')).toBeTruthy();
    expect(await screen.findByText('Набор ссылок контекста изменился')).toBeTruthy();
    expect(await screen.findByText('Агентский режим')).toBeTruthy();
    expect((await screen.findAllByText('Завершена')).length).toBeGreaterThan(0);

    fireEvent.click(await screen.findByRole('tab', { name: /Заготовка повтора/i }));
    expect(await screen.findByText(/contentStored/)).toBeTruthy();

    fireEvent.click(await screen.findByRole('button', { name: /Локальная проверка/i }));
    await waitFor(() => expect(api.replayEvalAgentRuntimeTrajectory).toHaveBeenCalledWith('trajectory-1'));
    expect(await screen.findByText('Локальная проверка пройдена')).toBeTruthy();
    expect(await screen.findByText('Количество событий трассы совпадает с траекторией')).toBeTruthy();
    expect(await screen.findByText('Сохраненные артефакты не содержат очевидных секретов')).toBeTruthy();
    expect(screen.queryByText(/stored artifacts contain no obvious secrets/)).toBeNull();
  });

  it('shows failed replay evaluation reasons in Russian', async () => {
    vi.mocked(api.listAgentRuntimeTrajectories).mockResolvedValue([
      {
        ...trajectory,
        id: 'trajectory-failed',
        status: 'FAILED',
        containsError: true,
        finalEvent: 'agent_runtime_failed',
      },
    ]);
    vi.mocked(api.replayEvalAgentRuntimeTrajectory).mockResolvedValue({
      ...replayResult,
      trajectoryId: 'trajectory-failed',
      trajectoryStatus: 'FAILED',
      replayReady: false,
      evalPassed: false,
      checks: [],
      failures: [
        'replay event names are missing',
        'stored artifacts contain no obvious secrets',
      ],
      summary: {
        trajectoryStatus: 'FAILED',
        fixtureType: 'failed-turn',
      },
    });

    renderPage();

    fireEvent.click(await screen.findByRole('button', { name: /Открыть запись выполнения/i }));
    fireEvent.click(await screen.findByRole('button', { name: /Локальная проверка/i }));

    expect(await screen.findByText('Локальная проверка не пройдена')).toBeTruthy();
    expect(await screen.findByText('Причины отказа')).toBeTruthy();
    expect(await screen.findByText('Список событий повтора отсутствует')).toBeTruthy();
    expect((await screen.findAllByText('Ошибка')).length).toBeGreaterThan(0);
    expect(screen.queryByText(/replay event names are missing/)).toBeNull();
  });

  it('loads an execution record by assistant message deep link', async () => {
    routerState.search = '?assistantMessageId=assistant-message-1';
    vi.mocked(api.getAgentRuntimeTrajectoryByMessage).mockResolvedValue(trajectory);

    renderPage();

    expect(await screen.findByText('Записи выполнения агента')).toBeTruthy();
    await waitFor(() => expect(api.getAgentRuntimeTrajectoryByMessage).toHaveBeenCalledWith('assistant-message-1'));
    expect(await screen.findByText('trajectory-1')).toBeTruthy();
    expect(api.listAgentRuntimeTrajectories).not.toHaveBeenCalled();
  });

  it('renders parent-child execution links and opens the related trajectory', async () => {
    vi.mocked(api.listAgentRuntimeTrajectories).mockResolvedValue([parentTrajectory, childTrajectory]);

    renderPage();

    fireEvent.click(await screen.findAllByRole('button', { name: /Открыть запись выполнения/i }).then((items) => items[0]));
    expect(await screen.findByText('Связи запусков')).toBeTruthy();
    expect((await screen.findAllByText('child-exec-1')).length).toBeGreaterThan(0);

    fireEvent.click(await screen.findByRole('button', { name: /child-exec-1/i }));

    expect((await screen.findAllByText('agent_child_runtime_result')).length).toBeGreaterThan(0);
    expect(await screen.findByRole('button', { name: /parent-exec-1/i })).toBeTruthy();
  });

  it('selects a child trajectory from execution id deep link', async () => {
    routerState.search = '?sessionId=session-1&executionId=child-exec-1&limit=50';
    vi.mocked(api.listAgentRuntimeTrajectories).mockResolvedValue([parentTrajectory, childTrajectory]);

    renderPage();

    expect(await screen.findByText('Записи выполнения агента')).toBeTruthy();
    await waitFor(() => expect(api.listAgentRuntimeTrajectories).toHaveBeenCalledWith({ sessionId: 'session-1', limit: 50 }));
    expect((await screen.findAllByText(/agent_child_runtime_started/)).length).toBeGreaterThan(0);
    expect((await screen.findAllByText(/agent_child_runtime_result/)).length).toBeGreaterThan(0);
  });
});
