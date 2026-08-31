import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { DEFAULT_USER_PROFILE, useUserStore } from '../../state/useUserStore';
import { LearningJourneyPage } from './LearningJourneyPage';
import type {
  LearningJourneyArtifactDetails,
  LearningJourneyItem,
} from './agentLearningApiTypes';

const apiMock = vi.hoisted(() => ({
  listLearningJourneyEvents: vi.fn(),
  getLearningJourneyDiagnostics: vi.fn(),
  getLearningJourneyArtifactDetails: vi.fn(),
  getLearningJourneyArtifactDiff: vi.fn(),
  archiveLearningJourneyArtifact: vi.fn(),
  rollbackLearningJourneyArtifact: vi.fn(),
  createLearningJourneyFollowUp: vi.fn(),
}));

const navigateMock = vi.hoisted(() => vi.fn());

vi.mock('../../api', () => ({
  api: apiMock,
}));

vi.mock('../../hooks/useRouter', () => ({
  useRouter: () => ({ navigate: navigateMock, search: '' }),
}));

const journeyItem: LearningJourneyItem = {
  id: 'journey:event-1',
  eventType: 'ARTIFACT_PROMOTED',
  eventTime: '2026-07-04T09:30:00Z',
  runtimeModeId: 'AGENT_DEFAULT',
  runtimeModeFingerprint: 'fp-safe',
  tenantId: 'tenant-1',
  projectId: '11111111-1111-1111-1111-111111111111',
  workspaceId: 'workspace',
  sourceAgent: 'agent-learning',
  sourceTrajectoryId: '22222222-2222-2222-2222-222222222222',
  candidateId: '33333333-3333-3333-3333-333333333333',
  evaluationRunId: '44444444-4444-4444-4444-444444444444',
  artifactType: 'SKILL_VERSION',
  artifactRef: 'skillVersion:55555555-5555-5555-5555-555555555555',
  artifactStatus: 'ACTIVE',
  targetRef: 'skill-1',
  gateVerdict: 'PASSED',
  actor: 'demo-admin',
  reason: 'Replay passed',
  summary: 'Патч навыка продвинут после успешного replay',
  evidenceRefs: ['trajectory:22222222-2222-2222-2222-222222222222'],
  warnings: ['rollback_history'],
  actions: ['OPEN_EVIDENCE', 'VIEW_DIFF', 'ROLLBACK', 'CREATE_FOLLOW_UP', 'ARCHIVE'],
};

const secondJourneyItem: LearningJourneyItem = {
  ...journeyItem,
  id: 'journey:event-2',
  eventType: 'SKILL_LOADED',
  eventTime: '2026-07-04T09:45:00Z',
  artifactRef: 'skillVersion:66666666-6666-6666-6666-666666666666',
  summary: 'Версия скилла загружена в безопасном режиме',
};

const details: LearningJourneyArtifactDetails = {
  artifactRef: journeyItem.artifactRef,
  artifactType: 'SKILL_VERSION',
  status: 'ACTIVE',
  runtimeModeId: 'AGENT_DEFAULT',
  allowedRuntimeModes: ['AGENT_DEFAULT'],
  scope: {
    tenantId: 'tenant-1',
    workspaceId: 'workspace',
  },
  source: {
    trajectoryId: journeyItem.sourceTrajectoryId,
    candidateId: journeyItem.candidateId,
    evaluationRunId: journeyItem.evaluationRunId,
  },
  preview: {
    redacted: true,
    content: 'Безопасное preview без raw tool output',
    metadata: {
      validationStatus: 'valid',
    },
  },
  diff: {
    available: true,
    redacted: true,
    format: 'UNIFIED',
  },
  usage: {
    totalUses: 3,
    lastUsedAt: '2026-07-04T09:40:00Z',
  },
  rollback: {
    available: true,
    rollbackRef: 'skillVersion:old',
  },
  warnings: ['rollback_history'],
  explanation: [
    'Знание активно, потому что candidate имеет статус PROMOTED.',
    'Artifact уже использовался в runtime: 3 раз.',
  ],
  events: [journeyItem],
};

function renderPage() {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false }, mutations: { retry: false } },
  });
  return render(
    <QueryClientProvider client={queryClient}>
      <LearningJourneyPage />
    </QueryClientProvider>
  );
}

beforeEach(() => {
  apiMock.listLearningJourneyEvents.mockResolvedValue({ items: [journeyItem], nextCursor: null });
  apiMock.getLearningJourneyDiagnostics.mockResolvedValue({
    totalEvents: 1,
    activeArtifacts: 1,
    runtimeUsageEvents: 1,
    warningEvents: 1,
    generatedAt: '2026-07-04T10:10:00Z',
    eventsByType: { ARTIFACT_PROMOTED: 1 },
    artifactsByType: { SKILL_VERSION: 1 },
    alerts: ['Есть события с предупреждениями: 1.'],
  });
  apiMock.getLearningJourneyArtifactDetails.mockResolvedValue(details);
  apiMock.getLearningJourneyArtifactDiff.mockResolvedValue({
    artifactRef: journeyItem.artifactRef,
    format: 'UNIFIED',
    redacted: true,
    diff: '--- old\n+++ new\n@@ -1 +1 @@\n-old\n+new',
    warnings: [],
  });
  apiMock.createLearningJourneyFollowUp.mockResolvedValue({
    artifactRef: journeyItem.artifactRef,
    action: 'CREATE_FOLLOW_UP',
    status: 'QUEUED',
    message: 'Follow-up задача создана в доске задач агентского режима.',
    followUpRef: 'task-board:1/task:2',
    auditEventId: 'event-2',
    createdAt: '2026-07-04T10:00:00Z',
  });
  apiMock.archiveLearningJourneyArtifact.mockResolvedValue({
    artifactRef: journeyItem.artifactRef,
    action: 'ARCHIVE',
    status: 'ARCHIVED',
    message: 'Запись памяти архивирована.',
    followUpRef: null,
    auditEventId: 'event-archive',
    createdAt: '2026-07-04T10:01:00Z',
  });
  apiMock.rollbackLearningJourneyArtifact.mockResolvedValue({
    artifactRef: journeyItem.artifactRef,
    action: 'ROLLBACK',
    status: 'ROLLED_BACK',
    message: 'Откат выполнен через существующий learning rollback path.',
    followUpRef: null,
    auditEventId: 'event-rollback',
    createdAt: '2026-07-04T10:02:00Z',
  });
});

afterEach(() => {
  cleanup();
  useUserStore.setState({ user: DEFAULT_USER_PROFILE, isAuthenticated: true });
  navigateMock.mockClear();
  vi.clearAllMocks();
});

describe('LearningJourneyPage', () => {
  it('announces loading while the journey request is pending', async () => {
    apiMock.listLearningJourneyEvents.mockImplementation(() => new Promise(() => undefined));

    renderPage();

    const loading = await screen.findByRole('status', { name: 'Загружаем путь обучения…' });
    expect(loading.getAttribute('aria-busy')).toBe('true');
  });

  it('renders an empty state with a filter recovery action', async () => {
    apiMock.listLearningJourneyEvents.mockResolvedValue({ items: [], nextCursor: null });
    apiMock.getLearningJourneyDiagnostics.mockResolvedValue({
      totalEvents: 0,
      activeArtifacts: 0,
      runtimeUsageEvents: 0,
      warningEvents: 0,
      generatedAt: '2026-07-04T10:10:00Z',
      eventsByType: {},
      artifactsByType: {},
      alerts: [],
    });

    renderPage();

    const empty = await screen.findByRole('status', { name: 'Событий обучения не найдено' });
    expect(within(empty).getByRole('button', { name: 'Сбросить фильтры' })).toBeTruthy();
  });

  it('shows a journey error and retries without dropping filters', async () => {
    apiMock.listLearningJourneyEvents.mockRejectedValue(new Error('journey unavailable'));

    renderPage();

    const error = await screen.findByRole('alert', { name: 'Не удалось загрузить путь обучения' });
    fireEvent.click(within(error).getByRole('button', { name: 'Повторить' }));

    await waitFor(() => {
      expect(apiMock.listLearningJourneyEvents.mock.calls.length).toBeGreaterThanOrEqual(2);
    });
  });

  it('moves timeline selection with Arrow keys and exposes the controlled details region', async () => {
    apiMock.listLearningJourneyEvents.mockResolvedValue({
      items: [journeyItem, secondJourneyItem],
      nextCursor: null,
    });

    renderPage();

    const first = await screen.findByRole('button', { name: 'Открыть событие Знание продвинуто' });
    const second = screen.getByRole('button', { name: 'Открыть событие Скилл загружен' });
    expect(first.getAttribute('aria-controls')).toBe('learning-journey-details');
    expect(first.getAttribute('aria-current')).toBe('true');

    first.focus();
    fireEvent.keyDown(first, { key: 'ArrowDown' });

    await waitFor(() => {
      expect(document.activeElement).toBe(second);
      expect(second.getAttribute('aria-current')).toBe('true');
    });
    expect(apiMock.getLearningJourneyArtifactDetails).toHaveBeenCalledWith(secondJourneyItem.artifactRef);
  });

  it('renders Russian journey timeline, details and usage proof', async () => {
    renderPage();

    expect(await screen.findByText('Путь обучения')).toBeTruthy();
    expect(await screen.findByText('Патч навыка продвинут после успешного replay')).toBeTruthy();
    expect(screen.getAllByText('Версия скилла').length).toBeGreaterThan(0);
    expect(await screen.findByText('Почему это знание активно')).toBeTruthy();
    expect(screen.getByText('Artifact уже использовался в runtime: 3 раз.')).toBeTruthy();
    expect(screen.getByText('Безопасное preview без raw tool output')).toBeTruthy();
    expect(screen.getByText('Есть история отката')).toBeTruthy();
  });

  it('opens safe diff without exposing raw action flow', async () => {
    renderPage();

    const diffButton = await screen.findByRole('button', { name: /Показать изменения/i });
    fireEvent.click(diffButton);

    expect(await screen.findByRole('dialog', { name: 'Безопасные изменения' })).toBeTruthy();
    expect(await screen.findByText('Безопасные изменения')).toBeTruthy();
    expect(await screen.findByText(/\+new/)).toBeTruthy();
    expect(apiMock.getLearningJourneyArtifactDiff).toHaveBeenCalledWith(journeyItem.artifactRef);
  });

  it('requires title and reason before creating follow-up task', async () => {
    renderPage();

    const followUpButton = await screen.findByRole('button', { name: /Создать задачу/i });
    fireEvent.click(followUpButton);

    const dialog = await screen.findByRole('dialog', { name: 'Создать связанную задачу' });
    expect(dialog).toBeTruthy();
    fireEvent.click(within(dialog).getByRole('button', { name: 'Создать связанную задачу' }));
    expect(await screen.findByText('Укажите заголовок задачи')).toBeTruthy();

    fireEvent.change(within(dialog).getByLabelText(/Заголовок задачи/), {
      target: { value: 'Уточнить область скилла' },
    });
    fireEvent.click(within(dialog).getByRole('button', { name: 'Создать связанную задачу' }));
    expect(await screen.findByText('Укажите причину действия')).toBeTruthy();

    fireEvent.change(within(dialog).getByLabelText(/Причина/), {
      target: { value: 'Нужно уточнить разрешенные режимы выполнения' },
    });
    fireEvent.click(within(dialog).getByRole('button', { name: 'Создать связанную задачу' }));

    await waitFor(() => expect(apiMock.createLearningJourneyFollowUp).toHaveBeenCalledWith(
      journeyItem.artifactRef,
      expect.objectContaining({
        actor: DEFAULT_USER_PROFILE.username,
        title: 'Уточнить область скилла',
        reason: 'Нужно уточнить разрешенные режимы выполнения',
      })
    ));
  });

  it('syncs expanded filters to URL query and API request', async () => {
    renderPage();

    expect(await screen.findByText('Путь обучения')).toBeTruthy();

    fireEvent.change(screen.getByLabelText('Поиск'), {
      target: { value: 'trajectory:22222222' },
    });
    fireEvent.change(screen.getByLabelText('Агент'), {
      target: { value: 'agent-learning' },
    });
    fireEvent.change(screen.getByLabelText('Автор'), {
      target: { value: 'svedentsov' },
    });
    fireEvent.change(screen.getByLabelText('Проект'), {
      target: { value: journeyItem.projectId ?? '' },
    });
    fireEvent.change(screen.getByLabelText('Рабочая область'), {
      target: { value: journeyItem.workspaceId ?? '' },
    });
    fireEvent.click(screen.getByLabelText('С откатом'));
    fireEvent.click(screen.getByLabelText('Только риски'));

    await waitFor(() => expect(navigateMock).toHaveBeenCalledWith(expect.stringContaining('q=trajectory%3A22222222')));
    await waitFor(() => expect(apiMock.listLearningJourneyEvents).toHaveBeenLastCalledWith(expect.objectContaining({
      q: 'trajectory:22222222',
      sourceAgent: 'agent-learning',
      actor: 'svedentsov',
      projectId: journeyItem.projectId,
      workspaceId: journeyItem.workspaceId,
      hasRollback: true,
      hasWarnings: true,
    })));
    expect(screen.getByText('Патч навыка продвинут после успешного replay')).toBeTruthy();
  });

  it('requires reason before archive and sends actor audit payload', async () => {
    renderPage();

    expect(await screen.findByText('Почему это знание активно')).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: 'Архивировать' }));
    const dialog = await screen.findByRole('dialog', { name: 'Архивировать знание?' });
    fireEvent.click(within(dialog).getByRole('button', { name: 'Архивировать' }));
    expect(await screen.findByText('Укажите причину действия')).toBeTruthy();

    fireEvent.change(within(dialog).getByLabelText(/Причина архивирования/), {
      target: { value: 'Знание устарело после изменения workflow' },
    });
    fireEvent.click(within(dialog).getByRole('button', { name: 'Архивировать' }));

    await waitFor(() => expect(apiMock.archiveLearningJourneyArtifact).toHaveBeenCalledWith(
      journeyItem.artifactRef,
      expect.objectContaining({
        actor: DEFAULT_USER_PROFILE.username,
        reason: 'Знание устарело после изменения workflow',
      })
    ));
  });

  it('requires reason before rollback and delegates to rollback endpoint', async () => {
    renderPage();

    expect(await screen.findByText('Почему это знание активно')).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: 'Откатить' }));
    const dialog = await screen.findByRole('dialog', { name: 'Откатить знание?' });
    fireEvent.click(within(dialog).getByRole('button', { name: 'Откатить' }));
    expect(await screen.findByText('Укажите причину действия')).toBeTruthy();

    fireEvent.change(within(dialog).getByLabelText(/Причина отката/), {
      target: { value: 'После promotion выросли regression failures' },
    });
    fireEvent.click(within(dialog).getByRole('button', { name: 'Откатить' }));

    await waitFor(() => expect(apiMock.rollbackLearningJourneyArtifact).toHaveBeenCalledWith(
      journeyItem.artifactRef,
      expect.objectContaining({
        actor: DEFAULT_USER_PROFILE.username,
        reason: 'После promotion выросли regression failures',
      })
    ));
  });
});
