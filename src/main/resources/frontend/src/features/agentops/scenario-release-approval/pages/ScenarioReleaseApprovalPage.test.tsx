import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { useRouter } from '../../../../hooks/useRouter';
import {
  useAddReleaseComment,
  useDecideReleaseReviewer,
  usePublishScenarioPackage,
  useRunReleaseChecks,
  useRunRollbackTest,
  useScenarioReleaseApproval,
  useScheduleScenarioPackagePublication,
  useSendApprovalReminders,
} from '../hooks/useScenarioReleaseApprovalQueries';
import type { ScenarioPackageReleaseReadinessResponse } from '../types';
import { ScenarioReleaseApprovalPage } from './ScenarioReleaseApprovalPage';

vi.mock('react-hot-toast', () => ({
  default: {
    success: vi.fn(),
    error: vi.fn(),
  },
}));

vi.mock('../../../../hooks/useRouter', () => ({
  useRouter: vi.fn(),
}));

vi.mock('../hooks/useScenarioReleaseApprovalQueries', () => ({
  useScenarioReleaseApproval: vi.fn(),
  useRunReleaseChecks: vi.fn(),
  useAddReleaseComment: vi.fn(),
  useDecideReleaseReviewer: vi.fn(),
  usePublishScenarioPackage: vi.fn(),
  useScheduleScenarioPackagePublication: vi.fn(),
  useRunRollbackTest: vi.fn(),
  useSendApprovalReminders: vi.fn(),
}));

const packageId = '11111111-1111-1111-1111-111111111111';
const navigate = vi.fn();
const runChecks = vi.fn();
const addComment = vi.fn();
const decideReviewer = vi.fn();
const publish = vi.fn();
const schedule = vi.fn();
const rollback = vi.fn();
const reminders = vi.fn();

const readiness = (canPublish = false): ScenarioPackageReleaseReadinessResponse => ({
  header: {
    packageId,
    code: 'CSP-2025-05-0012',
    name: 'Пакет поддержки клиентов',
    description: 'Набор сценариев для поддержки клиентов',
    version: 'v1.4.0',
    lifecycleStatus: 'draft',
    approvalStatus: 'review',
    targetEnvironment: 'production',
    versionFingerprint: `${packageId}:v1.4.0:review`,
    published: false,
    generatedAt: '2026-05-27T08:00:00Z',
  },
  meta: {
    affectedAgents: [
      { name: 'Агент поддержки', level: 'L3', type: 'support' },
      { name: 'Агент счетов', level: 'L3', type: 'billing' },
    ],
    affectedAgentCount: 2,
    expectedRunsPerDay: 2450,
    expectedRunsDeltaPercent: 12,
    createdAt: '2026-05-20T08:00:00Z',
    createdBy: 'Екатерина К.',
    updatedAt: '2026-05-26T09:00:00Z',
    updatedBy: 'Екатерина К.',
    targetEnvironment: 'production',
    targetRegion: 'us-east-1',
    tags: ['поддержка-клиентов', 'регрессия', 'высокий_приоритет'],
  },
  tabs: [
    { code: 'overview', label: 'Обзор', count: 0 },
    { code: 'scenarios', label: 'Сценарии', count: 128 },
  ],
  changes: {
    addedScenarios: 24,
    removedScenarios: 8,
    thresholdChanges: 6,
    riskImpact: 'Среднее',
    highRiskCount: 2,
    mediumRiskCount: 3,
    costDeltaPercent: 8.7,
    costDeltaDailyUsd: -12.4,
    coverageDelta: 6,
    coverageFrom: 81,
    coverageTo: 87,
  },
  approval: {
    requiredCount: 4,
    approvedCount: canPublish ? 4 : 1,
    complete: canPublish,
    slaDueAt: '2026-05-28T18:00:00Z',
    overdue: false,
    reviewers: [
      {
        id: 'reviewer-qa',
        roleCode: 'qa_lead',
        roleLabel: 'Ведущий QA',
        reviewerId: 'anna',
        reviewerName: 'Анна Смирнова',
        status: canPublish ? 'approved' : 'pending',
        required: true,
        comment: null,
        slaDueAt: '2026-05-28T18:00:00Z',
        actedAt: canPublish ? '2026-05-27T09:00:00Z' : null,
      },
      {
        id: 'reviewer-security',
        roleCode: 'security',
        roleLabel: 'Безопасность',
        reviewerId: 'igor',
        reviewerName: 'Игорь Волков',
        status: 'approved',
        required: true,
        comment: 'Безопасность одобрила',
        slaDueAt: '2026-05-28T18:00:00Z',
        actedAt: '2026-05-27T09:10:00Z',
      },
    ],
  },
  checks: [
    {
      code: 'approval',
      label: 'Требуемые согласования',
      status: canPublish ? 'passed' : 'action_required',
      severity: 'critical',
      blocking: !canPublish,
      details: canPublish ? '4 / 4' : '1 / 4. Ожидает действий',
      artifactRefs: [],
      action: { label: 'Открыть', href: '#approval', actionCode: 'focus_approval' },
    },
    {
      code: 'schema',
      label: 'Проверка схемы',
      status: 'passed',
      severity: 'low',
      blocking: false,
      details: 'Ошибок не найдено',
      artifactRefs: [{ id: 'schema', name: 'schema-report.json', type: 'json', uri: '/artifacts/schema-report.json' }],
      action: null,
    },
  ],
  audit: {
    totalVisible: 1,
    events: [
      {
        id: 'audit-1',
        source: 'система',
        actor: 'Екатерина К.',
        action: 'создан',
        summary: 'Пакет создан',
        createdAt: '2026-05-26T09:00:00Z',
      },
    ],
  },
  comments: {
    total: 1,
    items: [
      {
        id: 'comment-1',
        authorId: 'igor',
        authorName: 'Игорь Волков',
        authorRole: 'Безопасность',
      commentType: 'question',
      body: 'Проверьте сценарии доступа к платежным данным.',
      parentCommentId: null,
      resolved: false,
      createdAt: '2026-05-26T10:00:00Z',
      replies: [],
    },
  ],
  },
  rollbackPlan: {
    targetVersion: 'v1.3.2',
    backupMode: 'Авто-снимок',
    procedure: 'Автоматический откат',
    testStatus: canPublish ? 'passed' : 'not_run',
    lastTestAt: canPublish ? '2026-05-27T09:30:00Z' : null,
    required: true,
    blocking: !canPublish,
    details: canPublish ? 'Откат проверен' : 'Тест отката не выполнялся',
  },
  readiness: {
    score: canPublish ? 100 : 72,
    blockingIssueCount: canPublish ? 0 : 1,
    criticalRiskCount: 0,
    requiredActionCount: canPublish ? 0 : 3,
    canPublish,
    disabledReasons: canPublish ? [] : ['Нет всех обязательных согласований'],
    requiredActions: canPublish ? [] : [{
      actionCode: 'send-reminders',
      reason: 'Нет всех обязательных согласований',
      remediationLabel: 'Напомнить согласующим',
      remediationActionCode: 'send-reminders',
    }],
  },
  environmentPolicy: {
    environment: 'production',
    strategy: 'canary',
    approvalRequired: true,
    rollbackRequired: true,
    scheduleAllowedBeforePublish: false,
    scheduleAllowedBeforeChecks: false,
    staleAfterDays: 14,
    requiredReviewerRoles: ['qa_lead', 'security'],
  },
  checkRun: {
    status: canPublish ? 'completed' : 'not_run',
    progressPercent: canPublish ? 100 : 0,
    message: 'Проверки рассчитаны',
    startedAt: null,
    completedAt: null,
  },
  publicationPreview: {
    targetEnvironment: 'production',
    strategy: 'canary',
    currentVersion: 'v1.4.0',
    nextVersion: 'v1.4.0',
    summary: 'Публикация обновит пакет в production.',
    effects: ['Активных сценариев: 128', 'Стратегия релиза: canary'],
    safeguards: ['Нужны согласования', 'Проверяется версия'],
  },
  policyEvaluations: [],
  scenarioDiff: [
    {
      changeType: 'added',
      scenarioCode: 'SC-1',
      scenarioName: 'Проверка обращения клиента',
      reason: 'Добавлен в версию',
      impact: 'medium',
    },
  ],
  publicationOptions: {
    targetEnvironment: 'production',
    strategy: 'gradual',
    windowStart: '2026-05-28T02:00:00Z',
    windowEnd: '2026-05-28T04:00:00Z',
    notificationsEnabled: true,
    scheduleStatus: 'not_scheduled',
  },
  artifacts: [
    {
      id: 'package-json',
      name: 'Пакет сценариев (JSON)',
      type: 'json',
      uri: '/artifacts/package.json',
      sizeLabel: '1.2 МБ',
      createdAt: '2026-05-27T08:00:00Z',
      metadata: {},
    },
  ],
  relatedItems: [
    { code: 'runs', label: 'Запуски', count: 12, href: '/ai-agent-testing/runs' },
  ],
  actions: {
    canRunChecks: true,
    canPublish,
    canSchedulePublication: canPublish,
    canRunRollbackTest: true,
    canSendReminders: !canPublish,
    published: false,
    remainingActionCount: canPublish ? 0 : 1,
    primaryActionLabel: canPublish ? 'Опубликовать пакет' : 'Завершить действия',
    idempotencyKey: `${packageId}:v1.4.0`,
    disabledReasons: canPublish ? [] : ['Нет всех обязательных согласований'],
    disabledActionItems: canPublish ? [] : [{
      actionCode: 'send-reminders',
      reason: 'Нет всех обязательных согласований',
      remediationLabel: 'Напомнить согласующим',
      remediationActionCode: 'send-reminders',
    }],
  },
});

const mutation = (mutateAsync: ReturnType<typeof vi.fn>) => ({
  mutateAsync,
  isPending: false,
});

const renderPage = (data = readiness(false)) => {
  vi.mocked(useScenarioReleaseApproval).mockReturnValue({
    data,
    isLoading: false,
    isError: false,
    refetch: vi.fn(),
  } as never);

  return render(<ScenarioReleaseApprovalPage />);
};

beforeEach(() => {
  navigate.mockReset();
  runChecks.mockReset().mockResolvedValue(readiness(false));
  addComment.mockReset().mockResolvedValue(readiness(false));
  decideReviewer.mockReset().mockResolvedValue(readiness(false));
  publish.mockReset().mockResolvedValue(readiness(true));
  schedule.mockReset().mockResolvedValue(readiness(true));
  rollback.mockReset().mockResolvedValue(readiness(false));
  reminders.mockReset().mockResolvedValue(readiness(false));

  vi.mocked(useRouter).mockReturnValue({
    pathname: `/ai-agent-testing/scenario-library/${packageId}/release-approval`,
    search: '?targetEnvironment=production',
    sessionId: null,
    navigate,
  });
  vi.mocked(useRunReleaseChecks).mockReturnValue(mutation(runChecks) as never);
  vi.mocked(useAddReleaseComment).mockReturnValue(mutation(addComment) as never);
  vi.mocked(useDecideReleaseReviewer).mockReturnValue(mutation(decideReviewer) as never);
  vi.mocked(usePublishScenarioPackage).mockReturnValue(mutation(publish) as never);
  vi.mocked(useScheduleScenarioPackagePublication).mockReturnValue(mutation(schedule) as never);
  vi.mocked(useRunRollbackTest).mockReturnValue(mutation(rollback) as never);
  vi.mocked(useSendApprovalReminders).mockReturnValue(mutation(reminders) as never);
});

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
});

describe('ScenarioReleaseApprovalPage', () => {
  it('показывает разделы дашборда согласования публикации', () => {
    renderPage();

    expect(screen.getByText('Пакет поддержки клиентов')).toBeTruthy();
    expect(screen.getByText('Тестирование AI-агентов')).toBeTruthy();
    expect(screen.getByText('Готовность к публикации')).toBeTruthy();
    expect(screen.getByText('Требуемые согласования')).toBeTruthy();
    expect(screen.getByText('Проверки и требования')).toBeTruthy();
    expect(screen.getByText('План отката')).toBeTruthy();
  });

  it('оставляет публикацию отключенной без обязательных согласований и не показывает экспорт/импорт', () => {
    renderPage(readiness(false));

    const publishButton = screen.getByRole('button', { name: /Завершить действия/i }) as HTMLButtonElement;
    const scheduleButton = screen.getByRole('button', { name: /Запланировать публикацию/i }) as HTMLButtonElement;

    expect(publishButton.disabled).toBe(true);
    expect(scheduleButton.disabled).toBe(true);
    expect(screen.getAllByText('Нет всех обязательных согласований').length).toBeGreaterThan(0);
    expect(screen.queryByText(/Экспорт/i)).toBeNull();
    expect(screen.queryByText(/Импорт/i)).toBeNull();
  });

  it('запускает мутацию публикации, когда ворота релиза позволяют публикацию', async () => {
    renderPage(readiness(true));

    const publishButton = screen.getByRole('button', { name: /Опубликовать пакет/i }) as HTMLButtonElement;
    expect(publishButton.disabled).toBe(false);

    fireEvent.click(publishButton);

    await waitFor(() => expect(publish).toHaveBeenCalledWith({
      targetEnvironment: 'production',
      strategy: 'gradual',
      comment: 'Публикация из экрана согласования',
      expectedVersion: 'v1.4.0',
      idempotencyKey: `${packageId}:v1.4.0`,
    }));
  });

  it('добавляет комментарий через поле обсуждения релиза', async () => {
    renderPage();

    fireEvent.change(screen.getByPlaceholderText('Добавить комментарий...'), {
      target: { value: 'Готово к финальному ревью' },
    });
    fireEvent.click(screen.getByRole('button', { name: /Отправить комментарий/i }));

    await waitFor(() => expect(addComment).toHaveBeenCalledWith({
      body: 'Готово к финальному ревью',
      commentType: 'info',
    }));
  });

  it('запускает все проверки из панели публикации', async () => {
    renderPage();

    fireEvent.click(screen.getByRole('button', { name: /Запустить все проверки/i }));

    await waitFor(() => expect(runChecks).toHaveBeenCalledOnce());
  });
});
