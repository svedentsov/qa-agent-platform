import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { QaAssistantPage } from './QaAssistantPage';
import { QaAssistantHttpError } from './qaAssistantClient';
import type { QaAssistantClient, QaAssistantScope, QaAssistantWorkspaceOption } from './types';

const scope: QaAssistantScope = {
  tenantId: 'tenant-j8',
  projectId: '41800000-0000-4000-8000-000000000001',
  sessionId: '41800000-0000-4000-8000-000000000002',
  workspaceId: '41800000-0000-4000-8000-000000000003',
};

const workspace: QaAssistantWorkspaceOption = {
  ...scope,
  taskTitle: 'Проверить оплату заказа',
  status: 'READY',
  updatedAt: '2026-07-13T09:30:00Z',
};

const secondWorkspace: QaAssistantWorkspaceOption = {
  ...workspace,
  workspaceId: '41800000-0000-4000-8000-000000000004',
  taskTitle: 'Повторно проверить профиль',
  status: 'RUNNING',
  updatedAt: '2026-07-13T10:30:00Z',
};

const unavailableWorkspaceId = '41800000-0000-4000-8000-000000000099';

const workspaceLoader = (items: QaAssistantWorkspaceOption[] = [workspace, secondWorkspace]) => (
  vi.fn().mockResolvedValue(items)
);

const client = (): QaAssistantClient => ({
  listWorkspaceScopes: vi.fn().mockResolvedValue([workspace, secondWorkspace]),
  resolveWorkspaceScope: vi.fn().mockResolvedValue(scope),
  createChangeSetCapture: vi.fn().mockRejectedValue(new Error('not used')),
  findChangeSetCapture: vi.fn().mockRejectedValue(new Error('not used')),
  listJ1ApprovedRequirements: vi.fn().mockResolvedValue([]),
  createJ1RequirementContextCapture: vi.fn().mockRejectedValue(new Error('not used')),
  findJ1RequirementContextCapture: vi.fn().mockRejectedValue(new Error('not used')),
  listJ3OfficialRuns: vi.fn().mockResolvedValue([]),
  createJ3RunContextCapture: vi.fn().mockRejectedValue(new Error('not used')),
  findJ3RunContextCapture: vi.fn().mockRejectedValue(new Error('not used')),
  findJ3JourneyPause: vi.fn().mockRejectedValue(new Error('not used')),
  listJ3CandidateRuns: vi.fn().mockResolvedValue([]),
  approveJ3JourneyPause: vi.fn().mockRejectedValue(new Error('not used')),
  rejectJ3JourneyPause: vi.fn().mockRejectedValue(new Error('not used')),
  findJ4ExplorationPolicy: vi.fn().mockRejectedValue(new Error('not used')),
  createJ4ExplorationContextCapture: vi.fn().mockRejectedValue(new Error('not used')),
  findJ4ExplorationContextCapture: vi.fn().mockRejectedValue(new Error('not used')),
  findJ5SecurityProfiles: vi.fn().mockRejectedValue(new Error('not used')),
  findJ5SecuritySources: vi.fn().mockRejectedValue(new Error('not used')),
  createJ5SecurityContext: vi.fn().mockRejectedValue(new Error('not used')),
  findJ5SecurityContext: vi.fn().mockRejectedValue(new Error('not used')),
  findJ5DangerousApprovalByAssistantRun: vi.fn().mockRejectedValue(new Error('not used')),
  approveJ5DangerousApproval: vi.fn().mockRejectedValue(new Error('not used')),
  rejectJ5DangerousApproval: vi.fn().mockRejectedValue(new Error('not used')),
  findJ6TestDataPolicy: vi.fn().mockRejectedValue(new Error('not used')),
  createJ6TestDataContextCapture: vi.fn().mockRejectedValue(new Error('not used')),
  findJ6TestDataContextCapture: vi.fn().mockRejectedValue(new Error('not used')),
  listJ7EligibleRuns: vi.fn().mockResolvedValue([]),
  createJ7ReleaseContextCapture: vi.fn().mockRejectedValue(new Error('not used')),
  findJ7ReleaseContextCapture: vi.fn().mockRejectedValue(new Error('not used')),
  findJ7ReleaseContextByAssistantRun: vi.fn().mockRejectedValue(new Error('not used')),
  findJ7Review: vi.fn().mockRejectedValue(new Error('not used')),
  findJ7ReviewByAssistantRun: vi.fn().mockRejectedValue(new Error('not used')),
  acknowledgeJ7Review: vi.fn().mockRejectedValue(new Error('not used')),
  rejectJ7Review: vi.fn().mockRejectedValue(new Error('not used')),
  createSession: vi.fn().mockRejectedValue(new Error('not used')),
  showPlan: vi.fn().mockRejectedValue(new Error('not used')),
  answerClarifications: vi.fn().mockRejectedValue(new Error('not used')),
  startRun: vi.fn().mockRejectedValue(new Error('not used')),
  synchronizeRun: vi.fn().mockRejectedValue(new Error('not used')),
  reconnect: vi.fn().mockRejectedValue(new Error('no session yet')),
  requestApproval: vi.fn().mockRejectedValue(new Error('not used')),
  findApproval: vi.fn().mockRejectedValue(new Error('not used')),
  approveApproval: vi.fn().mockRejectedValue(new Error('not used')),
  rejectApproval: vi.fn().mockRejectedValue(new Error('not used')),
  findJ1PublishPause: vi.fn().mockRejectedValue(new Error('not used')),
  renewJ1PublishApproval: vi.fn().mockRejectedValue(new Error('not used')),
  approveJ1PublishApproval: vi.fn().mockRejectedValue(new Error('not used')),
  rejectJ1PublishApproval: vi.fn().mockRejectedValue(new Error('not used')),
  findJ2CiPause: vi.fn().mockRejectedValue(new Error('not used')),
  renewJ2CiApproval: vi.fn().mockRejectedValue(new Error('not used')),
  approveJ2CiApproval: vi.fn().mockRejectedValue(new Error('not used')),
  rejectJ2CiApproval: vi.fn().mockRejectedValue(new Error('not used')),
  findJ4FindingReview: vi.fn().mockRejectedValue(new Error('not used')),
  decideJ4Finding: vi.fn().mockRejectedValue(new Error('not used')),
  loadJ4FindingMaterial: vi.fn().mockRejectedValue(new Error('not used')),
});

describe('QaAssistantPage', () => {
  beforeEach(() => {
    window.localStorage.clear();
    window.history.replaceState({}, '', '/qa-assistant');
  });

  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('connects the workspace from the route and keeps the exact server scope', async () => {
    const api = client();
    window.history.replaceState({}, '', `/qa-assistant?workspaceId=${scope.workspaceId}`);

    render(<QaAssistantPage client={api} listWorkspaces={workspaceLoader()} />);

    await waitFor(() => expect(api.resolveWorkspaceScope).toHaveBeenCalledWith(scope.workspaceId));
    expect(await screen.findByText(new RegExp(scope.projectId))).toBeTruthy();
    expect(screen.getByText(new RegExp(scope.sessionId))).toBeTruthy();
    expect(screen.getByRole('region', { name: 'Надёжный помощник тестировщика' })).toBeTruthy();
    expect(window.localStorage.getItem('qa-assistant.workspace-id')).toBe(scope.workspaceId);
    expect(new URLSearchParams(window.location.search).get('workspaceId')).toBe(scope.workspaceId);
    expect(screen.queryByText('UUID рабочего окружения')).toBeNull();
    expect(screen.getByText('Техническая информация')).toBeTruthy();
  });

  it('revalidates a valid deep link even when it is outside the bounded list', async () => {
    const api = client();
    window.history.replaceState({}, '', `/qa-assistant?workspaceId=${scope.workspaceId}`);

    render(<QaAssistantPage client={api} listWorkspaces={workspaceLoader([])} />);

    await waitFor(() => expect(api.resolveWorkspaceScope).toHaveBeenCalledWith(scope.workspaceId));
    expect(await screen.findByRole('region', { name: 'Надёжный помощник тестировщика' })).toBeTruthy();
    expect(screen.queryByText('Нет задач, готовых для помощника')).toBeNull();
    expect(new URLSearchParams(window.location.search).get('workspaceId')).toBe(scope.workspaceId);
  });

  it('shows task names, statuses and time instead of asking for a UUID', async () => {
    const api = client();
    render(<QaAssistantPage client={api} listWorkspaces={workspaceLoader()} />);

    const picker = await screen.findByRole('combobox', { name: 'Задача для проверки' });
    expect(picker.textContent).toContain('Проверить оплату заказа');
    expect(picker.textContent).toContain('Готово');
    expect(picker.textContent).toContain('Повторно проверить профиль');
    expect(picker.textContent).toContain('Выполняется');
    expect(screen.queryByPlaceholderText('xxxxxxxx-xxxx-xxxx-xxxx-xxxxxxxxxxxx')).toBeNull();

    fireEvent.change(picker, { target: { value: scope.workspaceId } });
    fireEvent.click(screen.getByRole('button', { name: /Открыть помощника/i }));

    await waitFor(() => expect(api.resolveWorkspaceScope).toHaveBeenCalledWith(scope.workspaceId));
    expect(await screen.findByRole('region', { name: 'Надёжный помощник тестировщика' })).toBeTruthy();
  });

  it('uses only the complete and accessible task options returned by the server', async () => {
    const api = client();
    render(<QaAssistantPage
      client={api}
      listWorkspaces={workspaceLoader([workspace])}
    />);

    const picker = await screen.findByRole('combobox', { name: 'Задача для проверки' });
    expect(picker.textContent).toContain(workspace.taskTitle);
    expect(picker.textContent).not.toContain(secondWorkspace.taskTitle);
    expect(api.resolveWorkspaceScope).not.toHaveBeenCalled();
  });

  it('does not open a workspace omitted by the protected server list', async () => {
    const api = client();
    vi.mocked(api.resolveWorkspaceScope).mockRejectedValue(
      new QaAssistantHttpError(404, 'Запрошенный ресурс не найден.', 'VALIDATION'),
    );
    window.history.replaceState({}, '', `/qa-assistant?workspaceId=${unavailableWorkspaceId}`);

    render(<QaAssistantPage
      client={api}
      listWorkspaces={workspaceLoader([])}
    />);

    expect((await screen.findByRole('alert')).textContent)
      .toContain('задача не готова для помощника или недоступна');
    expect(await screen.findByText('Нет задач, готовых для помощника')).toBeTruthy();
    expect(screen.getByText('Здесь показываются только задачи, связанные с доской, проектом и сеансом.')).toBeTruthy();
    expect(api.resolveWorkspaceScope).toHaveBeenCalledWith(unavailableWorkspaceId);
    expect(new URLSearchParams(window.location.search).has('workspaceId')).toBe(false);
    expect(window.localStorage.getItem('qa-assistant.workspace-id')).toBeNull();
  });

  it('replaces a server validation detail with a clear unavailable-task explanation', async () => {
    const api = client();
    vi.mocked(api.resolveWorkspaceScope).mockRejectedValue(
      new QaAssistantHttpError(400, 'Параметры запроса недопустимы.', 'VALIDATION'),
    );
    render(<QaAssistantPage client={api} listWorkspaces={workspaceLoader([workspace])} />);

    fireEvent.change(await screen.findByRole('combobox', { name: 'Задача для проверки' }), {
      target: { value: scope.workspaceId },
    });
    fireEvent.click(screen.getByRole('button', { name: /Открыть помощника/i }));

    const alert = await screen.findByRole('alert');
    expect(alert.textContent).toContain('задача не готова для помощника или недоступна');
    expect(alert.textContent).not.toContain('Параметры запроса недопустимы');
    expect(window.localStorage.getItem('qa-assistant.workspace-id')).toBeNull();
  });

  it.each([
    [400, 'VALIDATION'],
    [403, 'AUTHORIZATION'],
    [404, 'VALIDATION'],
  ])('clears a selection after a final %i %s response', async (status, code) => {
    const api = client();
    vi.mocked(api.resolveWorkspaceScope).mockRejectedValue(
      new QaAssistantHttpError(status, 'Задача недоступна.', code),
    );
    window.history.replaceState({}, '', `/qa-assistant?workspaceId=${scope.workspaceId}`);

    render(<QaAssistantPage client={api} listWorkspaces={workspaceLoader([workspace])} />);

    expect((await screen.findByRole('alert')).textContent)
      .toContain('задача не готова для помощника или недоступна');
    expect(new URLSearchParams(window.location.search).has('workspaceId')).toBe(false);
    expect(window.localStorage.getItem('qa-assistant.workspace-id')).toBeNull();
    expect(screen.queryByRole('button', { name: 'Повторить открытие' })).toBeNull();
  });

  it('keeps the selected task and retries after a temporary server error', async () => {
    const api = client();
    vi.mocked(api.resolveWorkspaceScope)
      .mockRejectedValueOnce(new QaAssistantHttpError(500, 'Внутренняя ошибка.', 'INTERNAL_FAILURE'))
      .mockResolvedValueOnce(scope);
    window.history.replaceState({}, '', `/qa-assistant?workspaceId=${scope.workspaceId}`);

    render(<QaAssistantPage client={api} listWorkspaces={workspaceLoader([workspace])} />);

    expect((await screen.findByRole('alert')).textContent)
      .toContain('Не удалось проверить задачу из-за временной ошибки');
    expect(new URLSearchParams(window.location.search).get('workspaceId')).toBe(scope.workspaceId);
    expect(window.localStorage.getItem('qa-assistant.workspace-id')).toBe(scope.workspaceId);

    fireEvent.click(screen.getByRole('button', { name: 'Повторить открытие' }));

    expect(await screen.findByRole('region', { name: 'Надёжный помощник тестировщика' })).toBeTruthy();
    expect(api.resolveWorkspaceScope).toHaveBeenCalledTimes(2);
  });

  it('keeps the selected task after a network failure', async () => {
    const api = client();
    vi.mocked(api.resolveWorkspaceScope).mockRejectedValue(new TypeError('Failed to fetch'));
    window.history.replaceState({}, '', `/qa-assistant?workspaceId=${scope.workspaceId}`);

    render(<QaAssistantPage client={api} listWorkspaces={workspaceLoader([workspace])} />);

    expect((await screen.findByRole('alert')).textContent)
      .toContain('Не удалось проверить задачу из-за временной ошибки');
    expect(new URLSearchParams(window.location.search).get('workspaceId')).toBe(scope.workspaceId);
    expect(window.localStorage.getItem('qa-assistant.workspace-id')).toBe(scope.workspaceId);
    expect(screen.getByRole('button', { name: 'Повторить открытие' })).toBeTruthy();
  });

  it('disconnects the old scope when another task is selected', async () => {
    const api = client();
    window.history.replaceState({}, '', `/qa-assistant?workspaceId=${scope.workspaceId}`);
    render(<QaAssistantPage client={api} listWorkspaces={workspaceLoader()} />);
    expect(await screen.findByRole('region', { name: 'Надёжный помощник тестировщика' })).toBeTruthy();

    fireEvent.change(await screen.findByRole('combobox', { name: 'Задача для проверки' }), {
      target: { value: secondWorkspace.workspaceId },
    });

    expect(screen.queryByRole('region', { name: 'Надёжный помощник тестировщика' })).toBeNull();
    expect(new URLSearchParams(window.location.search).get('workspaceId')).toBe(secondWorkspace.workspaceId);
    expect(window.localStorage.getItem('qa-assistant.workspace-id')).toBe(secondWorkspace.workspaceId);
  });

  it('rejects a scope response bound to another workspace', async () => {
    const api = client();
    vi.mocked(api.resolveWorkspaceScope).mockResolvedValue({
      ...scope,
      workspaceId: '41800000-0000-4000-8000-000000000099',
    });
    render(<QaAssistantPage client={api} listWorkspaces={workspaceLoader([workspace])} />);

    fireEvent.change(await screen.findByRole('combobox', { name: 'Задача для проверки' }), {
      target: { value: scope.workspaceId },
    });
    fireEvent.click(screen.getByRole('button', { name: /Открыть помощника/i }));

    expect((await screen.findByRole('alert')).textContent).toContain('Сервер вернул данные другой задачи');
    expect(screen.queryByRole('region', { name: 'Надёжный помощник тестировщика' })).toBeNull();
  });

  it('explains how to create the first task when the list is empty', async () => {
    render(<QaAssistantPage client={client()} listWorkspaces={workspaceLoader([])} />);

    expect(await screen.findByText('Нет задач, готовых для помощника')).toBeTruthy();
    expect(screen.getByText('Создание такой связанной задачи в этом разделе пока не настроено.')).toBeTruthy();
    expect(screen.queryByRole('link')).toBeNull();
    expect(screen.queryByRole('combobox')).toBeNull();
  });

  it('offers a retry when the workspace list cannot be loaded', async () => {
    const loader = vi.fn()
      .mockRejectedValueOnce(new Error('Сервис временно недоступен'))
      .mockResolvedValueOnce([workspace]);
    render(<QaAssistantPage client={client()} listWorkspaces={loader} />);

    expect((await screen.findByRole('alert')).textContent).toContain('Сервис временно недоступен');
    fireEvent.click(screen.getByRole('button', { name: 'Повторить' }));

    expect(await screen.findByRole('combobox', { name: 'Задача для проверки' })).toBeTruthy();
    expect(loader).toHaveBeenCalledTimes(2);
  });
});
