import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { AgentRuntimeTaskBoardPage } from './AgentRuntimeTaskBoardPage';
import { api } from '../../api';
import { platformToast as toast } from '../../components/toast';
import {
  AgentAsyncDelegationEntry,
  AgentRuntimeDiagnosticsResponse,
  AgentRuntimeProcessEntry,
  AgentRuntimeTaskBoardSnapshot,
} from '../../types';

const navigateMock = vi.hoisted(() => vi.fn());
const routerState = vi.hoisted(() => ({
  search: '?boardId=board-1',
}));

vi.mock('../../hooks/useRouter', () => ({
  useRouter: () => ({
    pathname: '/ai-agent-testing/task-board',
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
    listAgentRuntimeTaskBoards: vi.fn(),
    createAgentRuntimeTaskBoard: vi.fn(),
    getAgentRuntimeTaskBoardSnapshot: vi.fn(),
    enqueueAgentRuntimeTask: vi.fn(),
    claimNextAgentRuntimeTask: vi.fn(),
    runNextAgentRuntimeTask: vi.fn(),
    reclaimAgentRuntimeTaskLeases: vi.fn(),
    heartbeatAgentRuntimeTask: vi.fn(),
    markAgentRuntimeTaskRunning: vi.fn(),
    completeAgentRuntimeTask: vi.fn(),
    failAgentRuntimeTask: vi.fn(),
    listAgentAsyncDelegations: vi.fn(),
    listAgentRuntimeProcesses: vi.fn(),
    getAgentRuntimeDiagnostics: vi.fn(),
    cancelAgentAsyncDelegation: vi.fn(),
    interruptAgentAsyncDelegation: vi.fn(),
    interruptAllAgentAsyncDelegations: vi.fn(),
  },
}));

const snapshot: AgentRuntimeTaskBoardSnapshot = {
  board: {
    id: 'board-1',
    name: 'Доска выполнения',
    tenantId: null,
    projectId: null,
    workspaceId: null,
    sessionId: null,
    createdAt: '2026-06-27T10:00:00Z',
    updatedAt: '2026-06-27T10:00:00Z',
  },
  tasks: [
    {
      id: 'task-1',
      boardId: 'board-1',
      parentTaskId: null,
      status: 'CLAIMED',
      assignedAgent: 'root-cause-analyzer',
      capabilityProfile: 'AGENT',
      inputPayload: '{"query":"Inspect task board"}',
      resultPayload: null,
      failureCount: 0,
      blockedReason: null,
      traceId: 'trace-1',
      createdAt: '2026-06-27T10:00:01Z',
      updatedAt: '2026-06-27T10:00:02Z',
    },
  ],
  leases: [
    {
      taskId: 'task-1',
      workerId: 'исполнитель-интерфейса',
      claimedAt: '2026-06-27T10:00:02Z',
      heartbeatAt: '2026-06-27T10:00:03Z',
      expiresAt: '2099-01-01T00:00:00Z',
    },
  ],
  counts: {
    CLAIMED: 1,
  },
  generatedAt: '2026-06-27T10:00:03Z',
};

const asyncDelegations: AgentAsyncDelegationEntry[] = [
  {
    handleId: 'handle-running-1',
    parentExecutionId: 'parent-1',
    childExecutionId: 'child-1',
    target: 'read-only-checklist',
    subtaskPreview: 'Проверить фоновые дочерние запуски',
    status: 'RUNNING',
    createdAt: '2026-06-27T10:01:00Z',
    updatedAt: '2026-06-27T10:01:01Z',
    metadata: {},
    resultSummaryPreview: null,
    failureReason: null,
  },
  {
    handleId: 'handle-rejected-1',
    parentExecutionId: 'parent-1',
    childExecutionId: null,
    target: 'read-only-checklist',
    subtaskPreview: 'Переполнить лимит фоновых запусков',
    status: 'REJECTED',
    createdAt: '2026-06-27T10:02:00Z',
    updatedAt: '2026-06-27T10:02:01Z',
    metadata: { rejectionReason: 'BACKGROUND_CAPACITY_EXCEEDED' },
    resultSummaryPreview: null,
    failureReason: null,
  },
];

const runtimeProcesses: AgentRuntimeProcessEntry[] = [
  {
    processId: 'process-1',
    parentExecutionId: 'parent-1',
    childExecutionId: 'child-1',
    target: 'read-only-checklist',
    status: 'SUCCEEDED',
    createdAt: '2026-06-27T10:01:00Z',
    updatedAt: '2026-06-27T10:01:02Z',
    readOnly: true,
    redacted: true,
    outputPreview: 'Готово [скрыто]',
    links: {
      parentExecutionId: 'parent-1',
      childExecutionId: 'child-1',
    },
  },
];

function renderPage() {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false }, mutations: { retry: false } },
  });
  return render(
    <QueryClientProvider client={queryClient}>
      <AgentRuntimeTaskBoardPage />
    </QueryClientProvider>
  );
}

beforeEach(() => {
  vi.mocked(api.listAgentAsyncDelegations).mockResolvedValue([]);
  vi.mocked(api.listAgentRuntimeProcesses).mockResolvedValue([]);
  vi.mocked(api.getAgentRuntimeDiagnostics).mockResolvedValue({
    flags: {} as never,
    limits: {} as never,
    isolation: {
      roles: [],
      permissions: [],
      authorizedTenantIds: [],
      authorizedProjectIds: [],
      capabilityProfile: 'AGENT',
      requestSource: 'universal',
      runtimeModeId: 'AGENT_DEFAULT',
      runtimeModeFingerprint: 'mode_test123456',
      runtimeModeSelectedBy: 'CAPABILITY_PROFILE',
    },
    catalog: {
      generation: 1,
      profile: 'AGENT',
      builtAt: '2026-06-27T10:00:00Z',
      visible: [],
      deferrable: [],
    },
    runtimeMode: {
      requestedModeId: '',
      runtimeModeId: 'AGENT_DEFAULT',
      displayName: 'Agent Default',
      capabilityProfile: 'AGENT',
      selectedBy: 'CAPABILITY_PROFILE',
      fingerprint: 'mode_test123456',
      fallbackFrom: '',
      fallbackReason: '',
      strictEnforcement: false,
      policy: {},
    },
  });
});

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
  routerState.search = '?boardId=board-1';
});

describe('AgentRuntimeTaskBoardPage', () => {
  it('renders durable task board operations and sends worker commands', async () => {
    vi.mocked(api.listAgentRuntimeTaskBoards).mockResolvedValue([snapshot.board]);
    vi.mocked(api.getAgentRuntimeTaskBoardSnapshot).mockResolvedValue(snapshot);
    vi.mocked(api.enqueueAgentRuntimeTask).mockResolvedValue({ ...snapshot.tasks[0], status: 'QUEUED' });
    vi.mocked(api.claimNextAgentRuntimeTask).mockResolvedValue({ task: snapshot.tasks[0], lease: snapshot.leases[0] });
    vi.mocked(api.heartbeatAgentRuntimeTask).mockResolvedValue(snapshot.leases[0]);
    vi.mocked(api.failAgentRuntimeTask).mockResolvedValue({ ...snapshot.tasks[0], status: 'QUEUED', failureCount: 1 });
    vi.mocked(api.reclaimAgentRuntimeTaskLeases).mockResolvedValue(snapshot);

    renderPage();

    expect(await screen.findByText('Сохраняемая доска задач')).toBeTruthy();
    expect(await screen.findByText('AGENT_DEFAULT')).toBeTruthy();
    expect(await screen.findByText('mode_test123456')).toBeTruthy();
    expect(await screen.findByText('Доска выполнения - board-1')).toBeTruthy();
    expect(await screen.findByText('root-cause-analyzer')).toBeTruthy();
    expect((await screen.findAllByText('Зарезервирована')).length).toBeGreaterThan(0);

    fireEvent.click(await screen.findByRole('button', { name: /Поставить задачу/i }));
    await waitFor(() => expect(api.enqueueAgentRuntimeTask).toHaveBeenCalledWith(
      'board-1',
      expect.objectContaining({
        assignedAgent: 'root-cause-analyzer',
        capabilityProfile: 'AGENT',
      }),
      undefined
    ));

    fireEvent.click(await screen.findByRole('button', { name: /Забрать следующую/i }));
    await waitFor(() => expect(api.claimNextAgentRuntimeTask).toHaveBeenCalledWith('board-1', {
      workerId: 'исполнитель-интерфейса',
      leaseTtlSeconds: 60,
    }, undefined));

    fireEvent.click(screen.getByTitle('Пульс'));
    await waitFor(() => expect(api.heartbeatAgentRuntimeTask).toHaveBeenCalledWith('task-1', {
      workerId: 'исполнитель-интерфейса',
      leaseTtlSeconds: 60,
    }, undefined));

    fireEvent.click(screen.getByTitle('Отметить ошибку'));
    await waitFor(() => expect(api.failAgentRuntimeTask).toHaveBeenCalledWith('task-1', expect.objectContaining({
      workerId: 'исполнитель-интерфейса',
      leaseTtlSeconds: 60,
      reason: 'Ошибка отмечена через UI доски задач',
    }), undefined));

    fireEvent.click(await screen.findByRole('button', { name: /Вернуть просроченные/i }));
    await waitFor(() => expect(api.reclaimAgentRuntimeTaskLeases).toHaveBeenCalledWith('board-1', undefined));
  });

  it('copies runtime mode diagnostics from the fingerprint panel', async () => {
    const writeText = vi.fn().mockResolvedValue(undefined);
    Object.defineProperty(navigator, 'clipboard', {
      configurable: true,
      value: { writeText },
    });
    vi.mocked(api.listAgentRuntimeTaskBoards).mockResolvedValue([snapshot.board]);
    vi.mocked(api.getAgentRuntimeTaskBoardSnapshot).mockResolvedValue(snapshot);

    renderPage();

    fireEvent.click(await screen.findByRole('button', { name: /Скопировать диагностику режима/i }));

    await waitFor(() => expect(writeText).toHaveBeenCalledWith(expect.stringContaining('Режим выполнения: AGENT_DEFAULT')));
    expect(writeText.mock.calls[0][0]).toContain('Отпечаток: mode_test123456');
    expect(writeText.mock.calls[0][0]).toContain('Выбран через: CAPABILITY_PROFILE');
    expect(writeText.mock.calls[0][0]).toContain('Профиль: AGENT');
    await waitFor(() => expect(toast.success).toHaveBeenCalledWith('Диагностика режима скопирована'));
  });

  it('previews requested runtime mode policy and approval gates', async () => {
    const diagnosticsFor = (runtimeModeId = 'AGENT_DEFAULT'): AgentRuntimeDiagnosticsResponse => ({
      flags: {} as never,
      limits: {} as never,
      isolation: {
        roles: [],
        permissions: [],
        authorizedTenantIds: [],
        authorizedProjectIds: [],
        capabilityProfile: 'AGENT',
        requestSource: 'universal',
        runtimeModeId,
        runtimeModeFingerprint: runtimeModeId === 'ARCHITECT_PLAN' ? 'mode_architect123' : 'mode_test123456',
        runtimeModeSelectedBy: runtimeModeId === 'ARCHITECT_PLAN' ? 'USER_REQUEST' : 'CAPABILITY_PROFILE',
      },
      catalog: {
        generation: 1,
        profile: 'AGENT',
        builtAt: '2026-06-27T10:00:00Z',
        visible: [],
        deferrable: [],
        runtimeMode: {
          id: runtimeModeId,
          displayName: runtimeModeId === 'ARCHITECT_PLAN' ? 'Architect Plan' : 'Agent Default',
          persona: { readOnlyByDefault: runtimeModeId === 'ARCHITECT_PLAN' },
          decisions: { allowedDecisionTypes: [], deniedDecisionTypes: [] },
          capabilities: {
            allowedTypes: runtimeModeId === 'ARCHITECT_PLAN' ? ['RUNTIME_ACTION', 'SYSTEM_AGENT', 'RAG'] : ['RUNTIME_ACTION', 'SYSTEM_AGENT'],
            deniedNames: [],
            deniedTags: [],
            allowCustomAgents: runtimeModeId !== 'ARCHITECT_PLAN',
            allowPipelines: runtimeModeId !== 'ARCHITECT_PLAN',
            allowExternalIntegrations: runtimeModeId !== 'ARCHITECT_PLAN',
            allowWriteScopes: runtimeModeId !== 'ARCHITECT_PLAN',
          },
          approval: {
            requireApprovalForAnySideEffect: runtimeModeId === 'ARCHITECT_PLAN',
            requireApprovalForExternalIntegration: true,
            requireApprovalForWriteScope: true,
            requireApprovalForHighRisk: true,
          },
          mutations: {
            allowMemoryProposals: runtimeModeId === 'ARCHITECT_PLAN',
            allowSkillUpdateProposals: runtimeModeId === 'ARCHITECT_PLAN',
            allowDirectMemoryMutation: false,
            allowDirectSkillMutation: false,
          },
        },
      },
      runtimeMode: {
        requestedModeId: runtimeModeId === 'AGENT_DEFAULT' ? '' : runtimeModeId,
        runtimeModeId,
        displayName: runtimeModeId === 'ARCHITECT_PLAN' ? 'Architect Plan' : 'Agent Default',
        capabilityProfile: 'AGENT',
        selectedBy: runtimeModeId === 'ARCHITECT_PLAN' ? 'USER_REQUEST' : 'CAPABILITY_PROFILE',
        fingerprint: runtimeModeId === 'ARCHITECT_PLAN' ? 'mode_architect123' : 'mode_test123456',
        fallbackFrom: '',
        fallbackReason: '',
        strictEnforcement: true,
        policy: {},
      },
    });

    vi.mocked(api.listAgentRuntimeTaskBoards).mockResolvedValue([snapshot.board]);
    vi.mocked(api.getAgentRuntimeTaskBoardSnapshot).mockResolvedValue(snapshot);
    vi.mocked(api.getAgentRuntimeDiagnostics).mockImplementation((params) => (
      Promise.resolve(diagnosticsFor(params?.runtimeModeId || 'AGENT_DEFAULT'))
    ));

    renderPage();

    expect((await screen.findAllByText('Agent Default')).length).toBeGreaterThan(0);
    fireEvent.change(await screen.findByLabelText('Выбор режима диагностики'), {
      target: { value: 'ARCHITECT_PLAN' },
    });

    expect((await screen.findAllByText('Architect Plan')).length).toBeGreaterThan(0);
    expect(await screen.findByText('mode_architect123')).toBeTruthy();
    expect(await screen.findByText(/Прямые записи отключены режимом/i)).toBeTruthy();
    expect(await screen.findByText(/Требуется подтверждение: любой побочный эффект, внешнюю интеграцию, область записи, высокий риск/i)).toBeTruthy();
    await waitFor(() => expect(api.getAgentRuntimeDiagnostics).toHaveBeenLastCalledWith(expect.objectContaining({
      profile: 'AGENT',
      runtimeModeId: 'ARCHITECT_PLAN',
    })));
  });

  it('shows async delegation handles and sends cancel/interrupt commands through the UI', async () => {
    vi.mocked(api.listAgentRuntimeTaskBoards).mockResolvedValue([snapshot.board]);
    vi.mocked(api.getAgentRuntimeTaskBoardSnapshot).mockResolvedValue(snapshot);
    vi.mocked(api.listAgentAsyncDelegations).mockResolvedValue(asyncDelegations);
    vi.mocked(api.cancelAgentAsyncDelegation).mockResolvedValue({ ...asyncDelegations[0], status: 'CANCELLED' });
    vi.mocked(api.interruptAgentAsyncDelegation).mockResolvedValue({ ...asyncDelegations[0], status: 'CANCELLED' });
    vi.mocked(api.interruptAllAgentAsyncDelegations).mockResolvedValue([{ ...asyncDelegations[0], status: 'CANCELLED' }]);

    renderPage();

    expect(await screen.findByText('Фоновые дочерние запуски')).toBeTruthy();
    expect((await screen.findAllByText('read-only-checklist')).length).toBeGreaterThan(0);
    expect(await screen.findByText('Проверить фоновые дочерние запуски')).toBeTruthy();
    expect(await screen.findByText('BACKGROUND_CAPACITY_EXCEEDED')).toBeTruthy();
    expect((await screen.findAllByText('Отклонена')).length).toBeGreaterThan(0);

    fireEvent.click(screen.getByRole('button', { name: /Отменить фоновый запуск handle-running-1/i }));
    await waitFor(() => expect(api.cancelAgentAsyncDelegation).toHaveBeenCalledWith('handle-running-1', expect.objectContaining({
      actor: 'ui',
      reason: 'Фоновый дочерний запуск отменен через UI доски задач.',
    })));

    fireEvent.click(screen.getByRole('button', { name: /Прервать дочерний запуск handle-running-1/i }));
    await waitFor(() => expect(api.interruptAgentAsyncDelegation).toHaveBeenCalledWith('handle-running-1', expect.objectContaining({
      actor: 'ui',
      reason: 'Фоновый дочерний запуск прерван через UI доски задач.',
    })));

    fireEvent.click(await screen.findByRole('button', { name: /Прервать активные/i }));
    await waitFor(() => expect(api.interruptAllAgentAsyncDelegations).toHaveBeenCalledWith(undefined, expect.objectContaining({
      actor: 'ui',
      reason: 'Активные фоновые дочерние запуски прерваны через UI доски задач.',
    })));
  });

  it('shows read-only runtime process observability with redacted output preview', async () => {
    vi.mocked(api.listAgentRuntimeTaskBoards).mockResolvedValue([snapshot.board]);
    vi.mocked(api.getAgentRuntimeTaskBoardSnapshot).mockResolvedValue(snapshot);
    vi.mocked(api.listAgentRuntimeProcesses).mockResolvedValue(runtimeProcesses);

    renderPage();

    expect(await screen.findByText('Живые процессы среды выполнения')).toBeTruthy();
    expect(await screen.findByText('process-1')).toBeTruthy();
    expect((await screen.findAllByText('read-only-checklist')).length).toBeGreaterThan(0);
    expect(await screen.findByText('Готово [скрыто]')).toBeTruthy();
    expect(await screen.findByText('Секреты скрыты')).toBeTruthy();
    expect(await screen.findByText('parent-1')).toBeTruthy();
    expect(await screen.findByText('child-1')).toBeTruthy();
  });

  it('shows access denied state for scoped task board deep links outside the runtime session', async () => {
    routerState.search = '?boardId=secret-board&sessionId=session-b';
    const denied = Object.assign(new Error('Доска задач находится вне текущего изоляционного контура агентского режима.'), {
      name: 'ApiError',
      status: 403,
    });
    vi.mocked(api.listAgentRuntimeTaskBoards).mockResolvedValue([]);
    vi.mocked(api.getAgentRuntimeTaskBoardSnapshot).mockRejectedValue(denied);

    renderPage();

    expect(await screen.findByText('Доступ к доске задач запрещен')).toBeTruthy();
    expect(await screen.findByText('Доска задач находится вне текущего изоляционного контура агентского режима.')).toBeTruthy();
    expect(screen.queryByText('root-cause-analyzer')).toBeFalsy();
    await waitFor(() => expect(api.getAgentRuntimeTaskBoardSnapshot).toHaveBeenCalledWith('secret-board', {
      sessionId: 'session-b',
    }));
  });

  it('disables row worker actions when the task lease expired', async () => {
    vi.mocked(api.listAgentRuntimeTaskBoards).mockResolvedValue([snapshot.board]);
    vi.mocked(api.getAgentRuntimeTaskBoardSnapshot).mockResolvedValue({
      ...snapshot,
      leases: [{
        ...snapshot.leases[0],
        expiresAt: '2020-01-01T00:00:00Z',
      }],
    });

    renderPage();

    expect(await screen.findByText('истекла')).toBeTruthy();
    expect((screen.getByTitle('Пульс') as HTMLButtonElement).disabled).toBe(true);
    expect((screen.getByTitle('Отметить выполнение') as HTMLButtonElement).disabled).toBe(true);
    expect((screen.getByTitle('Завершить') as HTMLButtonElement).disabled).toBe(true);
    expect((screen.getByTitle('Отметить ошибку') as HTMLButtonElement).disabled).toBe(true);

    fireEvent.click(screen.getByTitle('Отметить ошибку'));
    expect(api.failAgentRuntimeTask).not.toHaveBeenCalled();
  });
});
