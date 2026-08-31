import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { DEFAULT_USER_PROFILE, useUserStore } from '../../state/useUserStore';
import { AgentLearningPage } from './AgentLearningPage';
import type {
  AgentLearningCandidate,
  AgentLearningDiagnostics,
  AgentLearningEvaluationRun,
  AgentLearningEvent,
} from './agentLearningApiTypes';

const apiMock = vi.hoisted(() => ({
  listAgentLearningCandidates: vi.fn(),
  getAgentLearningDiagnostics: vi.fn(),
  getAgentLearningCandidateDetails: vi.fn(),
  listAgentLearningEvaluations: vi.fn(),
  listAgentLearningEvents: vi.fn(),
  evaluateAgentLearningCandidate: vi.fn(),
  promoteAgentLearningCandidate: vi.fn(),
  rollbackAgentLearningCandidate: vi.fn(),
  rejectAgentLearningCandidate: vi.fn(),
}));
const navigateMock = vi.hoisted(() => vi.fn());

vi.mock('../../api', () => ({
  api: apiMock,
}));

vi.mock('../../hooks/useRouter', () => ({
  useRouter: () => ({ navigate: navigateMock, search: '' }),
}));

const candidate: AgentLearningCandidate = {
  id: 'candidate-1',
  candidateType: 'SKILL_PATCH',
  status: 'EVALUATED',
  gateVerdict: 'PASSED',
  tenantId: 'tenant-1',
  projectId: '11111111-1111-1111-1111-111111111111',
  workspaceId: 'workspace',
  sessionId: '22222222-2222-2222-2222-222222222222',
  sourceProposalId: 'proposal-1',
  sourceTrajectoryId: 'trajectory-1',
  sourceExecutionId: '33333333-3333-3333-3333-333333333333',
  sourceAgent: 'agent-skill-curator',
  targetRef: 'skill-1',
  runtimeModeId: 'AGENT_DEFAULT',
  summary: 'Improve reusable test design skill',
  rationale: 'Replay shows stronger evidence handling.',
  patchRedacted: true,
  riskRedacted: true,
  promotedRef: null,
  rollbackRef: null,
  createdAt: '2026-07-03T07:30:00Z',
  updatedAt: '2026-07-03T07:35:00Z',
  decidedAt: null,
  decidedBy: null,
  decisionReason: null,
};

const evaluation: AgentLearningEvaluationRun = {
  id: 'evaluation-1',
  candidateId: 'candidate-1',
  status: 'PASSED',
  gateVerdict: 'PASSED',
  trajectorySetId: 'source:trajectory-1',
  baselineVersionRef: 'skillVersion:old',
  candidateVersionRef: 'candidate:candidate-1',
  scoreBefore: 0.72,
  scoreAfter: 0.81,
  scoreDelta: 0.09,
  hardFailures: [],
  softFindings: ['small_evidence_set:1'],
  summaryRedacted: true,
  createdAt: '2026-07-03T07:36:00Z',
  finishedAt: '2026-07-03T07:36:02Z',
};

const event: AgentLearningEvent = {
  id: 'event-1',
  candidateId: 'candidate-1',
  evaluationRunId: 'evaluation-1',
  eventType: 'evaluation_completed',
  actor: 'agent-learning',
  detailsRedacted: true,
  createdAt: '2026-07-03T07:36:03Z',
};

const diagnostics: AgentLearningDiagnostics = {
  enabled: true,
  candidatesEnabled: true,
  evaluationRequiredForPromotion: true,
  canaryEnabled: false,
  autoPromotionEnabled: false,
  rolloutStage: 'MANUAL_PROMOTION',
  maxEvaluationTrajectories: 12,
  minimumEvidenceTrajectories: 3,
  minimumScoreDelta: 0.04,
  candidatesByStatus: {
    EVALUATED: 1,
    BLOCKED: 1,
  },
  candidatesByType: {
    SKILL_PATCH: 1,
  },
  gateVerdicts: {
    PASSED: 1,
    BLOCKED: 1,
  },
  eventsByType: {
    EVALUATION_COMPLETED: 1,
    CANDIDATE_ROLLED_BACK: 1,
  },
  killSwitches: [
    'app.agent-learning.canary-enabled=false',
    'app.agent-learning.auto-promotion-enabled=false',
  ],
  alerts: [
    {
      code: 'blocked_candidates_present',
      severity: 'warning',
      message: 'Blocked candidates are present.',
    },
    {
      code: 'rollback_events_present',
      severity: 'critical',
      message: 'Rollback events are present.',
    },
  ],
  generatedAt: '2026-07-03T07:37:00Z',
};

const candidateDetails = {
  candidate,
  patchPreview: {
    content: '[скрыто]',
    evidenceRefs: ['trajectory:1', 'trace:0'],
  },
  riskPreview: {
    scopeExpansion: true,
    runtimeModeFingerprint: '',
  },
  evaluationSummary: {
    scoreDelta: 0.09,
  },
  evidenceRefs: ['trajectory:1', 'trace:0'],
  warnings: ['missing_runtime_mode_fingerprint', 'scope_expansion_requires_review'],
};

function renderPage() {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false }, mutations: { retry: false } },
  });
  return render(
    <QueryClientProvider client={queryClient}>
      <AgentLearningPage />
    </QueryClientProvider>
  );
}

function mockHappyPath() {
  apiMock.listAgentLearningCandidates.mockResolvedValue([candidate]);
  apiMock.getAgentLearningDiagnostics.mockResolvedValue(diagnostics);
  apiMock.getAgentLearningCandidateDetails.mockResolvedValue(candidateDetails);
  apiMock.listAgentLearningEvaluations.mockResolvedValue([evaluation]);
  apiMock.listAgentLearningEvents.mockResolvedValue([event]);
  apiMock.evaluateAgentLearningCandidate.mockResolvedValue(evaluation);
  apiMock.promoteAgentLearningCandidate.mockResolvedValue({
    candidateId: 'candidate-1',
    status: 'PROMOTED',
    promotedRef: 'skillVersion:new',
    rollbackRef: 'skillVersion:old',
    auditEventId: 'event-2',
    createdAt: '2026-07-03T07:40:00Z',
  });
  apiMock.rejectAgentLearningCandidate.mockResolvedValue({
    ...candidate,
    status: 'REJECTED',
    decidedBy: DEFAULT_USER_PROFILE.email,
    decisionReason: 'reject after review',
  });
}

beforeEach(() => {
  useUserStore.setState({ user: DEFAULT_USER_PROFILE, isAuthenticated: true });
  apiMock.getAgentLearningDiagnostics.mockResolvedValue(diagnostics);
});

afterEach(() => {
  cleanup();
  useUserStore.setState({ user: DEFAULT_USER_PROFILE, isAuthenticated: true });
  navigateMock.mockClear();
  vi.restoreAllMocks();
  vi.clearAllMocks();
});

describe('AgentLearningPage', () => {
  it('announces the candidate loading state', async () => {
    apiMock.listAgentLearningCandidates.mockImplementation(() => new Promise(() => undefined));

    renderPage();

    const loading = await screen.findByRole('status', { name: 'Загружаем кандидатов…' });
    expect(loading.getAttribute('aria-busy')).toBe('true');
  });

  it('shows an actionable error and retries the candidate request', async () => {
    apiMock.listAgentLearningCandidates.mockRejectedValue(new Error('candidate queue unavailable'));

    renderPage();

    const error = await screen.findByRole('alert', { name: 'Не удалось загрузить кандидатов' });
    fireEvent.click(within(error).getByRole('button', { name: 'Повторить' }));

    await waitFor(() => {
      expect(apiMock.listAgentLearningCandidates.mock.calls.length).toBeGreaterThanOrEqual(3);
    });
  });

  it('renders the filtered empty state without masking the page controls', async () => {
    apiMock.listAgentLearningCandidates.mockResolvedValue([]);

    renderPage();

    expect(await screen.findByRole('status', { name: 'Кандидаты не найдены' })).toBeTruthy();
    expect(screen.getByRole('button', { name: 'Сбросить все фильтры' })).toBeTruthy();
  });

  it('renders candidates, latest evaluation and gate findings', async () => {
    mockHappyPath();

    renderPage();

    expect(await screen.findByText('Контур оценки')).toBeTruthy();
    expect(await screen.findAllByText('Improve reusable test design skill')).not.toHaveLength(0);
    expect(screen.getAllByText('Патч навыка')).not.toHaveLength(0);
    expect(screen.getByText('source:trajectory-1')).toBeTruthy();
    expect(screen.getByText('small_evidence_set:1')).toBeTruthy();
    expect(screen.getAllByText('Оценка завершена').length).toBeGreaterThan(0);
    expect(screen.getByText('agent-learning')).toBeTruthy();
    expect(screen.getByText('Безопасный предпросмотр')).toBeTruthy();
    expect(screen.getByText(/\[скрыто\]/)).toBeTruthy();
    expect(screen.getByText('Есть расширение области действия. Перед продвижением требуется ручная проверка.')).toBeTruthy();
    expect(screen.getByRole('region', { name: 'Контур эксплуатации' })).toBeTruthy();
    expect(screen.getByText('Ручное продвижение')).toBeTruthy();
    expect(screen.getByText('app.agent-learning.canary-enabled=false')).toBeTruthy();
    expect(screen.getByText('Есть заблокированные кандидаты или вердикты проверки. Нужен разбор перед расширением развертывания.')).toBeTruthy();
    expect(screen.getByText('Зафиксированы откаты. Проверьте заметки об инцидентах и регрессионное покрытие.')).toBeTruthy();
  });

  it('shows learning decision actor and reason in the selected candidate details', async () => {
    const decidedCandidate: AgentLearningCandidate = {
      ...candidate,
      status: 'CANARY',
      decidedBy: DEFAULT_USER_PROFILE.email,
      decisionReason: 'запуск канарейки после успешной оценки',
    };
    apiMock.listAgentLearningCandidates.mockResolvedValue([decidedCandidate]);
    apiMock.getAgentLearningCandidateDetails.mockResolvedValue({ ...candidateDetails, candidate: decidedCandidate });
    apiMock.listAgentLearningEvaluations.mockResolvedValue([evaluation]);
    apiMock.listAgentLearningEvents.mockResolvedValue([{
      ...event,
      id: 'event-2',
      eventType: 'canary_started',
      actor: DEFAULT_USER_PROFILE.email,
    }]);

    renderPage();

    expect(await screen.findByText('Решение принял')).toBeTruthy();
    expect(screen.getAllByText(DEFAULT_USER_PROFILE.email).length).toBeGreaterThan(0);
    expect(screen.getByText('Причина решения')).toBeTruthy();
    expect(screen.getByText('запуск канарейки после успешной оценки')).toBeTruthy();
    expect(screen.getByText('Канарейка запущена')).toBeTruthy();
  });

  it('sends server-side filters from the review queue controls', async () => {
    mockHappyPath();

    renderPage();

    await screen.findAllByText('Improve reusable test design skill');
    fireEvent.change(screen.getByLabelText('Тип'), { target: { value: 'MEMORY_ENTRY' } });
    fireEvent.change(screen.getByLabelText('Вердикт'), { target: { value: 'PASSED' } });
    fireEvent.change(screen.getByLabelText('Режим'), { target: { value: 'TMS_WORKER' } });
    fireEvent.change(screen.getByLabelText('Цель'), { target: { value: 'memory:stable-pattern' } });

    await waitFor(() => {
      expect(apiMock.listAgentLearningCandidates).toHaveBeenCalledWith(expect.objectContaining({
        candidateType: 'MEMORY_ENTRY',
        gateVerdict: 'PASSED',
        runtimeModeId: 'TMS_WORKER',
        targetRef: 'memory:stable-pattern',
        limit: 100,
      }));
    });
  });

  it('selects a learning candidate with keyboard activation', async () => {
    const draftCandidate: AgentLearningCandidate = {
      ...candidate,
      id: 'candidate-draft',
      status: 'DRAFT',
      gateVerdict: null,
      targetRef: 'memory:draft-keyboard',
      summary: 'Черновик обучения без оценки',
    };
    apiMock.listAgentLearningCandidates.mockResolvedValue([candidate, draftCandidate]);
    apiMock.getAgentLearningCandidateDetails.mockResolvedValue({ ...candidateDetails, candidate });
    apiMock.listAgentLearningEvaluations.mockResolvedValue([]);
    apiMock.listAgentLearningEvents.mockResolvedValue([]);

    renderPage();

    const draftButton = await screen.findByRole('button', { name: 'Открыть кандидата Черновик обучения без оценки' });
    fireEvent.keyDown(draftButton, { key: 'Enter' });

    expect(screen.getByText('memory:draft-keyboard')).toBeTruthy();
    expect(screen.getByText('Продвижение недоступно: перед продвижением кандидат должен пройти оценку.')).toBeTruthy();
  });

  it('runs evaluation for the selected candidate', async () => {
    mockHappyPath();

    renderPage();

    fireEvent.click(await screen.findByRole('button', { name: 'Оценить' }));

    await waitFor(() => {
      expect(apiMock.evaluateAgentLearningCandidate).toHaveBeenCalledWith('candidate-1', {
        blockOnSafetyFailure: true,
      });
    });
  });

  it('blocks duplicate evaluation clicks while the request is in progress', async () => {
    mockHappyPath();
    apiMock.evaluateAgentLearningCandidate.mockImplementation(() => new Promise(() => undefined));

    renderPage();

    await screen.findAllByText('Improve reusable test design skill');
    const evaluateButton = await screen.findByRole('button', { name: 'Оценить' });
    await waitFor(() => {
      expect((evaluateButton as HTMLButtonElement).disabled).toBe(false);
    });
    fireEvent.click(evaluateButton);
    fireEvent.click(evaluateButton);

    await waitFor(() => {
      expect(apiMock.evaluateAgentLearningCandidate).toHaveBeenCalledTimes(1);
    });
    expect((evaluateButton as HTMLButtonElement).disabled).toBe(true);
  });

  it('submits promotion with reviewer reason', async () => {
    mockHappyPath();

    renderPage();

    fireEvent.click(await screen.findByRole('button', { name: 'Продвинуть' }));
    const actionScope = await screen.findByLabelText('Область действия');
    expect(actionScope.textContent).toContain('Агент');
    expect(actionScope.textContent).toContain('agent-skill-curator');
    expect(actionScope.textContent).toContain('Проект');
    expect(actionScope.textContent).toContain('11111111-1111-1111-1111-111111111111');
    expect(actionScope.textContent).toContain('Режим');
    expect(actionScope.textContent).toContain('AGENT_DEFAULT');
    fireEvent.change(await screen.findByLabelText(/Причина продвижения/), {
      target: { value: 'promote after replay pass' },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Продвинуть кандидата' }));

    await waitFor(() => {
      expect(apiMock.promoteAgentLearningCandidate).toHaveBeenCalledWith('candidate-1', {
        actor: DEFAULT_USER_PROFILE.username,
        reason: 'promote after replay pass',
        promotionMode: 'PROMOTE',
      });
    });
  });

  it('requires an in-page reason before promotion', async () => {
    mockHappyPath();

    renderPage();

    fireEvent.click(await screen.findByRole('button', { name: 'Продвинуть' }));
    fireEvent.click(screen.getByRole('button', { name: 'Продвинуть кандидата' }));

    expect(await screen.findByText('Укажите причину действия')).toBeTruthy();
    expect(apiMock.promoteAgentLearningCandidate).not.toHaveBeenCalled();
  });

  it('submits rejection with reviewer reason', async () => {
    mockHappyPath();

    renderPage();

    fireEvent.click(await screen.findByRole('button', { name: 'Отклонить' }));
    fireEvent.change(await screen.findByLabelText(/Причина отклонения/), {
      target: { value: 'reject after review' },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Отклонить кандидата' }));

    await waitFor(() => {
      expect(apiMock.rejectAgentLearningCandidate).toHaveBeenCalledWith('candidate-1', {
        actor: DEFAULT_USER_PROFILE.username,
        reason: 'reject after review',
      });
    });
  });

  it('shows readable reasons when promotion and rollback are unavailable', async () => {
    const draftCandidate: AgentLearningCandidate = {
      ...candidate,
      id: 'candidate-draft',
      status: 'DRAFT',
      gateVerdict: null,
      summary: 'Draft learning candidate',
    };
    apiMock.listAgentLearningCandidates.mockResolvedValue([draftCandidate]);
    apiMock.getAgentLearningCandidateDetails.mockResolvedValue({ ...candidateDetails, candidate: draftCandidate });
    apiMock.listAgentLearningEvaluations.mockResolvedValue([]);
    apiMock.listAgentLearningEvents.mockResolvedValue([]);

    renderPage();

    expect(await screen.findAllByText('Draft learning candidate')).not.toHaveLength(0);
    expect(screen.getByText('Продвижение недоступно: перед продвижением кандидат должен пройти оценку.')).toBeTruthy();
    expect(screen.getByText('Откат недоступен: откатывать можно только продвинутых кандидатов или канарейку.')).toBeTruthy();
    expect((screen.getByRole('button', { name: 'Продвинуть' }) as HTMLButtonElement).disabled).toBe(true);
    expect((screen.getByRole('button', { name: 'Откатить' }) as HTMLButtonElement).disabled).toBe(true);
  });

  it('disables learning actions when current user lacks edit permission', async () => {
    mockHappyPath();
    useUserStore.setState({
      user: {
        id: 'viewer',
        name: 'Viewer',
        email: 'viewer@example.test',
        initials: 'V',
        roles: ['USER'],
        permissions: ['AGENTOPS_VIEW'],
      },
      isAuthenticated: true,
    });

    renderPage();

    await screen.findAllByText('Improve reusable test design skill');
    expect((screen.getByRole('button', { name: 'Оценить' }) as HTMLButtonElement).disabled).toBe(true);
    expect((screen.getByRole('button', { name: 'Канарейка' }) as HTMLButtonElement).disabled).toBe(true);
    expect((screen.getByRole('button', { name: 'Продвинуть' }) as HTMLButtonElement).disabled).toBe(true);
    expect((screen.getByRole('button', { name: 'Откатить' }) as HTMLButtonElement).disabled).toBe(true);
  });
});
