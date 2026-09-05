import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { AgentTaskWorkspacesPage } from './AgentTaskWorkspacesPage';
import { api } from '../../api';
import { platformToast as toast } from '../../components/toast';
import type { AgentTaskWorkspace, AgentTaskWorkspaceDetail, AgentTaskWorkspaceDiff } from '../chat/types/agentRuntimeTypes';

vi.mock('../../components/toast', () => ({
  platformToast: {
    success: vi.fn(),
    error: vi.fn(),
  },
}));

vi.mock('../../api', () => ({
  api: {
    listAgentTaskWorkspaces: vi.fn(),
    createAgentTaskWorkspace: vi.fn(),
    getAgentTaskWorkspaceDetail: vi.fn(),
    getAgentTaskWorkspaceDiff: vi.fn(),
    startAgentTaskWorkspaceRun: vi.fn(),
    recordAgentTaskWorkspaceCheck: vi.fn(),
    recordAgentTaskWorkspaceDefect: vi.fn(),
    retestAgentTaskWorkspaceDefect: vi.fn(),
    runAgentTaskWorkspaceMergeGate: vi.fn(),
    abandonAgentTaskWorkspace: vi.fn(),
    cleanupAgentTaskWorkspace: vi.fn(),
  },
}));

const workspace: AgentTaskWorkspace = {
  id: 'workspace-1',
  taskBoardId: null,
  taskId: null,
  taskTitle: 'WT UI smoke',
  status: 'READY',
  repoRoot: 'C:/repo',
  worktreePath: 'C:/repo/.agent-worktrees/wt-ui-smoke',
  baseRef: 'HEAD',
  branchName: 'agent/wt-123',
  runtimeModeId: 'ARCHITECT_PLAN',
  runtimeModeFingerprint: 'mode_123',
  runtimeProfileStatus: 'FROZEN',
  runtimeProfile: {
    runtimeModeId: 'ARCHITECT_PLAN',
    testing: { uiBrowserRequired: true },
  },
  createdBy: 'development-operator',
  lastRunId: null,
  agentRouteId: 'route-1',
  routeStatus: 'RECOMMENDED',
  agentRoute: {
    routeId: 'route-1',
    workspaceId: 'workspace-1',
    runId: null,
    status: 'RECOMMENDED',
    title: 'Маршрут написания unit-тестов',
    summary: 'Система выбрала короткий путь: планирование, анализ покрытия, генерация тестов, негативные сценарии, ревью и quality gate.',
    recommendationReason: 'По тексту задачи найдено намерение написать unit-тесты.',
    confidence: 0.94,
    primaryAgentId: 'autonomous-developer',
    steps: [
      {
        stepId: 'orchestrator-plan',
        parentStepId: null,
        agentId: 'autonomous-developer',
        role: 'ORCHESTRATOR',
        status: 'PENDING',
        displayName: 'Планировщик реализации',
        reason: 'Разбивает задачу на шаги.',
        workingDirectory: 'C:/repo/.agent-worktrees/wt-ui-smoke',
        runtimeModeId: 'ARCHITECT_PLAN',
        runtimeModeFingerprint: 'mode_123',
        capabilitySnapshot: {},
        workerScope: { routeStepId: 'orchestrator-plan' },
        expectedArtifacts: ['route-plan.md'],
        requiredChecks: ['BUILD'],
        evidence: {},
      },
      {
        stepId: 'quality-gate',
        parentStepId: 'orchestrator-plan',
        agentId: 'test-quality-gate',
        role: 'GATE',
        status: 'PENDING',
        displayName: 'Quality gate',
        reason: 'Сводит артефакты и проверки.',
        workingDirectory: 'C:/repo/.agent-worktrees/wt-ui-smoke',
        runtimeModeId: 'ARCHITECT_PLAN',
        runtimeModeFingerprint: 'mode_123',
        capabilitySnapshot: {},
        workerScope: { routeStepId: 'quality-gate' },
        expectedArtifacts: ['quality-gate-verdict.json'],
        requiredChecks: ['UI_BROWSER'],
        evidence: {},
      },
    ],
    alternatives: [],
    completionGate: { requiresChecks: true },
    environment: {},
    frozenAt: '2026-07-04T19:01:00Z',
    startedAt: null,
    finishedAt: null,
  },
  worktreeLifecycle: {
    baseSync: { baseRef: 'HEAD', verified: true },
    lock: { status: 'LOCKED_WITH_REASON' },
    includeList: ['src/test', 'docs'],
  },
  cleanupRequired: false,
  failureType: null,
  failureMessage: null,
  warnings: [],
  createdAt: '2026-07-04T19:00:00Z',
  updatedAt: '2026-07-04T19:10:00Z',
};

const detail: AgentTaskWorkspaceDetail = {
  workspace,
  checks: [
    {
      id: 'check-1',
      workspaceId: workspace.id,
      checkType: 'UI_BROWSER',
      command: 'Встроенный браузер',
      status: 'PASSED',
      exitCode: 0,
      startedAt: '2026-07-04T19:05:00Z',
      finishedAt: '2026-07-04T19:06:00Z',
      summary: 'UI-проверка пройдена',
      logRef: null,
      evidence: { source: 'ui' },
      createdAt: '2026-07-04T19:06:00Z',
      updatedAt: '2026-07-04T19:06:00Z',
    },
  ],
  defects: [],
  events: [
    {
      id: 'event-1',
      workspaceId: workspace.id,
      eventType: 'WORKSPACE_CREATED',
      actor: 'development-operator',
      reason: 'Изолировать задачу',
      statusBefore: 'PREPARING',
      statusAfter: 'READY',
      details: {},
      evidenceRefs: [],
      createdAt: '2026-07-04T19:02:00Z',
    },
  ],
};

const diff: AgentTaskWorkspaceDiff = {
  summary: '1 file changed',
  unifiedDiff: '+++ new\n+ русская проверка',
  changedFiles: ['src/main/resources/frontend/src/features/ai-agent-testing/AgentTaskWorkspacesPage.tsx'],
  warnings: ['Изменен UI, нужен UI evidence.'],
};

const renderPage = () => {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false }, mutations: { retry: false } },
  });
  return render(
    <QueryClientProvider client={queryClient}>
      <AgentTaskWorkspacesPage />
    </QueryClientProvider>
  );
};

describe('AgentTaskWorkspacesPage', () => {
  beforeEach(() => {
    vi.mocked(api.listAgentTaskWorkspaces).mockResolvedValue([workspace]);
    vi.mocked(api.getAgentTaskWorkspaceDetail).mockResolvedValue(detail);
    vi.mocked(api.getAgentTaskWorkspaceDiff).mockResolvedValue(diff);
    vi.mocked(api.createAgentTaskWorkspace).mockResolvedValue(workspace);
    vi.mocked(api.recordAgentTaskWorkspaceCheck).mockResolvedValue(detail.checks[0]);
    vi.mocked(api.runAgentTaskWorkspaceMergeGate).mockResolvedValue({
      workspaceId: workspace.id,
      allowed: false,
      nextStatus: 'MERGE_BLOCKED',
      passed: ['Проверка интерфейса через браузер есть.'],
      blockedReasons: ['Автоматический merge отключен feature flag; доступна только подготовка к ревью.'],
      evidence: { uiEvidence: true, evaluationStatus: 'NOT_EVALUATED', verifiedExecution: false },
    });
  });

  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('renders Russian workspace UI with details, tooltips anchors and safe diff', async () => {
    renderPage();

    expect(await screen.findByRole('heading', { name: 'Рабочие окружения задач' })).toBeTruthy();
    expect(screen.getByText('Активные')).toBeTruthy();
    expect(screen.getByText('Только открытые дефекты')).toBeTruthy();
    expect((await screen.findAllByText('WT UI smoke')).length).toBeGreaterThan(1);
    expect(await screen.findByText('Frozen profile')).toBeTruthy();
    expect(await screen.findByText('Fingerprint')).toBeTruthy();
    expect(await screen.findByText('Безопасный diff')).toBeTruthy();
    expect(await screen.findByText('Рекомендованный маршрут')).toBeTruthy();
    expect((await screen.findAllByText('autonomous-developer')).length).toBeGreaterThan(1);
    expect(await screen.findByText('Quality gate')).toBeTruthy();
    expect(await screen.findByText('LOCKED_WITH_REASON')).toBeTruthy();
    expect(await screen.findByText(/\+\+\+ new/)).toBeTruthy();
    expect(screen.getByText('UI_BROWSER')).toBeTruthy();
    expect(screen.queryByRole('link', { name: /QA-помощник/i })).toBeNull();
    expect(screen.queryByRole('button', { name: /QA-помощник/i })).toBeNull();
  });

  it('does not guess assistant readiness from board and task identifiers', async () => {
    const linkedWorkspace: AgentTaskWorkspace = {
      ...workspace,
      taskBoardId: 'board-1',
      taskId: 'task-1',
    };
    vi.mocked(api.listAgentTaskWorkspaces).mockResolvedValue([linkedWorkspace]);
    vi.mocked(api.getAgentTaskWorkspaceDetail).mockResolvedValue({
      ...detail,
      workspace: linkedWorkspace,
    });

    renderPage();

    await screen.findByText('LOCKED_WITH_REASON');
    expect(screen.queryByRole('link', { name: /QA-помощник/i })).toBeNull();
    expect(screen.queryByRole('button', { name: /QA-помощник/i })).toBeNull();
  });

  it('validates create modal and sends Russian workspace creation request', async () => {
    renderPage();

    fireEvent.click(await screen.findByRole('button', { name: /Создать окружение/i }));
    const dialog = await screen.findByRole('dialog', { name: 'Создать окружение' });
    expect(dialog.getAttribute('aria-modal')).toBe('true');

    fireEvent.change(screen.getByLabelText('Задача'), { target: { value: '' } });
    fireEvent.click(screen.getByRole('button', { name: 'Создать' }));
    expect(screen.getByText('Укажите задачу')).toBeTruthy();

    fireEvent.change(screen.getByLabelText('Задача'), { target: { value: 'WT новая задача' } });
    fireEvent.click(screen.getByRole('button', { name: 'Создать' }));

    await waitFor(() => expect(api.createAgentTaskWorkspace).toHaveBeenCalledWith(expect.objectContaining({
      taskTitle: 'WT новая задача',
      runtimeModeId: 'ARCHITECT_PLAN',
      reason: expect.stringContaining('Изолировать'),
    })));
    expect(toast.success).toHaveBeenCalledWith('Окружение создано');
  });

  it('records manual observation as unknown and shows merge gate result', async () => {
    renderPage();

    fireEvent.click(await screen.findByRole('button', { name: /Проверка/i }));
    expect((await screen.findByRole('dialog', { name: 'Добавить ручное наблюдение' })).getAttribute('aria-modal')).toBe('true');
    fireEvent.change(screen.getByLabelText('Итог'), { target: { value: 'Проверено вручную, нужна квитанция запуска' } });
    fireEvent.click(screen.getByRole('button', { name: 'Сохранить наблюдение' }));

    await waitFor(() => expect(api.recordAgentTaskWorkspaceCheck).toHaveBeenCalledWith(workspace.id, expect.objectContaining({
      checkType: 'UI_BROWSER',
      status: 'UNKNOWN',
      evidence: expect.objectContaining({ manualObservation: true }),
    })));

    fireEvent.click(await screen.findByRole('button', { name: /Готовность/i }));
    fireEvent.click(screen.getByRole('button', { name: 'Проверить' }));

    expect(await screen.findByText('Объединение заблокировано')).toBeTruthy();
    expect(screen.getByText('Проверка интерфейса через браузер есть.')).toBeTruthy();
  });

  it('does not create a defect without a confirmed finding id', async () => {
    renderPage();

    fireEvent.click(await screen.findByRole('button', { name: 'Дефект' }));
    expect((await screen.findByRole('dialog', { name: 'Зафиксировать дефект' })).getAttribute('aria-modal')).toBe('true');
    fireEvent.change(screen.getByLabelText('Фактически'), { target: { value: 'Кнопка не отвечает' } });
    fireEvent.change(screen.getByLabelText('Ожидалось'), { target: { value: 'Форма отправляется' } });
    fireEvent.click(screen.getByRole('button', { name: 'Сохранить дефект' }));

    expect(screen.getByText('Укажите UUID подтверждённой находки')).toBeTruthy();
    expect(api.recordAgentTaskWorkspaceDefect).not.toHaveBeenCalled();

    const findingId = '11111111-1111-4111-8111-111111111111';
    fireEvent.change(screen.getByLabelText('UUID подтверждённой находки'), { target: { value: findingId } });
    fireEvent.click(screen.getByRole('button', { name: 'Сохранить дефект' }));

    await waitFor(() => expect(api.recordAgentTaskWorkspaceDefect).toHaveBeenCalledWith(
      workspace.id,
      expect.objectContaining({ evidence: expect.objectContaining({ confirmedFindingId: findingId }) }),
    ));
  });
});
