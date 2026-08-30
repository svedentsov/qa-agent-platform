import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { platformToast as toast } from '../../components/toast';
import { AgentPostRunReviewsPage } from './AgentPostRunReviewsPage';
import { api } from '../../api';
import type { AgentPostRunDiagnosticsSnapshot, AgentPostRunReview } from '../../types';

const navigateMock = vi.hoisted(() => vi.fn());
const routerState = vi.hoisted(() => ({
  search: '?limit=100',
}));

vi.mock('../../hooks/useRouter', () => ({
  useRouter: () => ({
    pathname: '/ai-agent-testing/post-run-reviews',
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
    listAgentPostRunReviews: vi.fn(),
    getAgentPostRunReview: vi.fn(),
    getAgentPostRunDiagnostics: vi.fn(),
    retryAgentPostRunReview: vi.fn(),
  },
}));

const review: AgentPostRunReview = {
  id: 'review-1',
  trajectoryId: 'trajectory-1',
  sourceTaskId: 'task-1',
  tenantId: 'tenant-1',
  projectId: 'project-1',
  workspaceId: 'workspace-1',
  sessionId: 'session-1',
  runtimeModeId: 'AGENT_DEFAULT',
  runtimeModeFingerprint: 'mode_test123456',
  reviewerVersion: 'post-run-reviewer-v1',
  source: 'agent_task_board',
  status: 'COMPLETED',
  outcome: 'CANDIDATES_CREATED',
  failureType: null,
  failureMessage: null,
  evidenceSummary: 'Есть сигнал TASK_BLOCKED, создан learning candidate.',
  candidateRefs: [
    {
      refType: 'agent_learning_candidate',
      refId: 'candidate-1',
      decisionType: 'TEST_GAP',
      targetRef: 'test-gap:runtime',
      status: 'CREATED',
      message: 'Candidate created',
    },
  ],
  retryCount: 0,
  nextRetryAt: null,
  createdAt: '2026-07-04T01:00:00Z',
  startedAt: '2026-07-04T01:00:01Z',
  completedAt: '2026-07-04T01:00:02Z',
  updatedAt: '2026-07-04T01:00:02Z',
  retryable: false,
};

const retryableReview: AgentPostRunReview = {
  ...review,
  id: 'review-retryable',
  status: 'FAILED_RETRYABLE',
  outcome: 'FAILED',
  failureType: 'REVIEWER_UNAVAILABLE',
  failureMessage: 'Reviewer timeout',
  candidateRefs: [],
  retryCount: 1,
  retryable: true,
};

const diagnostics: AgentPostRunDiagnosticsSnapshot = {
  generatedAt: '2026-07-04T01:20:00Z',
  operationalState: {
    code: 'OK',
    label: 'Работает штатно',
    summary: 'Очередь под контролем, автоматическое применение отключено.',
  },
  queue: {
    total: 1,
    queued: 0,
    running: 0,
    completed: 1,
    skipped: 0,
    failedRetryable: 0,
    failedFinal: 0,
    overdueRetryable: 0,
    maxQueuedReviews: 500,
    maxFailedRetryableReviews: 100,
  },
  outcomes: {
    noOp: 0,
    candidatesCreated: 1,
    blockedBySafety: 0,
    skippedByPolicy: 0,
    failed: 0,
  },
  runtimePolicy: {
    enabled: false,
    asyncEnabled: true,
    shadowMode: false,
    createCandidatesInShadow: false,
    autoPromote: false,
    aiReviewerEnabled: false,
    retryLimit: 3,
    reviewerVersion: 'post-run-reviewer-v1',
  },
  qualityGates: {
    promotionPolicy: 'Кандидаты не применяются напрямую и проходят Learning Gate.',
    memoryActivation: 'Memory candidate остается draft до отдельной активации.',
    skillPromotion: 'Skill proposal требует approval, dry-run, canary и rollback-контур.',
    policyRecommendation: 'Policy recommendation требует отдельного admin approval.',
    duplicateSuppression: 'Повторный review переиспользует существующий candidate по trajectory/type/targetRef.',
    shadowMode: 'Shadow mode выключен.',
    autoApply: 'Auto-apply выключен по умолчанию.',
  },
  diagnostics: [
    {
      code: 'no_findings',
      label: 'Критичных сигналов нет',
      severity: 'info',
      help: 'Диагностика не видит backpressure.',
    },
  ],
  traceEvents: ['post_run_review_queued'],
  auditEvents: ['QUEUED'],
  metricNames: ['agent_post_run_review_events_total'],
};

function renderPage() {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false }, mutations: { retry: false } },
  });
  return render(
    <QueryClientProvider client={queryClient}>
      <AgentPostRunReviewsPage />
    </QueryClientProvider>
  );
}

beforeEach(() => {
  vi.mocked(api.getAgentPostRunReview).mockResolvedValue(review);
  vi.mocked(api.getAgentPostRunDiagnostics).mockResolvedValue(diagnostics);
});

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
  vi.restoreAllMocks();
  routerState.search = '?limit=100';
});

describe('AgentPostRunReviewsPage', () => {
  it('renders review queue details and opens the learning candidate link', async () => {
    vi.mocked(api.listAgentPostRunReviews).mockResolvedValue([review]);
    vi.mocked(api.getAgentPostRunReview).mockResolvedValue(review);

    renderPage();

    expect((await screen.findAllByText('Ревью после прогона')).length).toBeGreaterThan(0);
    expect((await screen.findAllByText('review-1')).length).toBeGreaterThan(0);
    fireEvent.click(await screen.findByRole('button', { name: 'review-1' }));
    expect(await screen.findByText('Есть сигнал TASK_BLOCKED, создан learning candidate.')).toBeTruthy();
    expect(await screen.findByText('Контур качества и диагностика')).toBeTruthy();
    expect(await screen.findByText('Auto-apply выключен')).toBeTruthy();
    expect(await screen.findByText('Пробел в тестах')).toBeTruthy();
    expect(await screen.findByText('mode_test123456')).toBeTruthy();

    fireEvent.change(screen.getByLabelText('Поиск по очереди ревью'), { target: { value: 'нет совпадений' } });
    expect(await screen.findByText('Записей ревью для выбранных фильтров нет')).toBeTruthy();
    fireEvent.change(screen.getByLabelText('Поиск по очереди ревью'), { target: { value: 'Пробел' } });
    expect(await screen.findByText('Пробел в тестах')).toBeTruthy();

    fireEvent.click(await screen.findByRole('button', { name: /Открыть кандидата на улучшение/i }));

    expect(navigateMock).toHaveBeenCalledWith('/agent-learning?candidateId=candidate-1');
  });

  it('applies filters through the route query string', async () => {
    vi.mocked(api.listAgentPostRunReviews).mockResolvedValue([review]);

    renderPage();

    fireEvent.change(await screen.findByLabelText('Фильтр по статусу ревью'), { target: { value: 'COMPLETED' } });
    fireEvent.change(screen.getByLabelText('Фильтр по итогу ревью'), { target: { value: 'CANDIDATES_CREATED' } });
    fireEvent.change(screen.getByLabelText('Фильтр по источнику ревью'), { target: { value: 'agent_task_board' } });
    fireEvent.change(screen.getByPlaceholderText('Например TMS_WORKER'), { target: { value: 'AGENT_DEFAULT' } });
    fireEvent.change(screen.getByDisplayValue('100'), { target: { value: '25' } });

    fireEvent.click(screen.getByRole('button', { name: /Найти/i }));

    expect(navigateMock).toHaveBeenCalledWith(expect.stringContaining('/ai-agent-testing/post-run-reviews?'));
    expect(navigateMock).toHaveBeenCalledWith(expect.stringContaining('status=COMPLETED'));
    expect(navigateMock).toHaveBeenCalledWith(expect.stringContaining('outcome=CANDIDATES_CREATED'));
    expect(navigateMock).toHaveBeenCalledWith(expect.stringContaining('source=agent_task_board'));
    expect(navigateMock).toHaveBeenCalledWith(expect.stringContaining('runtimeModeId=AGENT_DEFAULT'));
    expect(navigateMock).toHaveBeenCalledWith(expect.stringContaining('limit=50'));
  });

  it('retries retryable reviews and refreshes the queue', async () => {
    vi.mocked(api.listAgentPostRunReviews).mockResolvedValue([retryableReview]);
    vi.mocked(api.getAgentPostRunReview).mockResolvedValue(retryableReview);
    vi.mocked(api.retryAgentPostRunReview).mockResolvedValue({ ...retryableReview, retryCount: 2 });
    renderPage();

    fireEvent.click(await screen.findByRole('row', { name: 'Ревью review-retryable' }));
    fireEvent.click(await screen.findByRole('button', { name: 'Повторить' }));
    fireEvent.click(await screen.findByRole('button', { name: 'Повторить ревью' }));

    await waitFor(() => expect(api.retryAgentPostRunReview).toHaveBeenCalledWith('review-retryable'));
    expect(toast.success).toHaveBeenCalledWith('Ревью повторено');
  });
});
