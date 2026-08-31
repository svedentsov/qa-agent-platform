import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { DEFAULT_USER_PROFILE, useUserStore } from '../../state/useUserStore';
import { AgentSkillCuratorPage } from './AgentSkillCuratorPage';
import type { AgentSkillCuratorDiagnostics, AgentSkillCuratorRunReport, AgentSkillProposal } from './skillCuratorApiTypes';

const apiMock = vi.hoisted(() => ({
  getAgentSkillCuratorDiagnostics: vi.fn(),
  listAgentSkillProposals: vi.fn(),
  approveAgentSkillProposal: vi.fn(),
  rejectAgentSkillProposal: vi.fn(),
  requestAgentSkillProposalChanges: vi.fn(),
  applyAgentSkillProposal: vi.fn(),
  extractSkillCandidateFromTrajectory: vi.fn(),
  runAgentSkillCuratorBackground: vi.fn(),
}));

vi.mock('../../api', () => ({
  api: apiMock,
}));

const diagnostics: AgentSkillCuratorDiagnostics = {
  enabled: true,
  backgroundEnabled: true,
  autoProposalEnabled: true,
  writerEnabled: false,
  globalScopeApprovalRequired: true,
  candidatesByStatus: { BLOCKED_BY_SAFETY: 1 },
  proposalsByStatus: { READY_FOR_REVIEW: 1, APPROVED: 0, APPLIED: 0 },
  safetyBlockedTotal: 1,
  duplicateRiskTotal: 1,
  appliedTotal: 0,
  checkedAt: '2026-07-03T00:00:00Z',
};

const proposal: AgentSkillProposal = {
  proposalId: 'proposal-1',
  candidateId: 'candidate-1',
  action: 'MERGE',
  targetSkillId: 'skill-1',
  targetSkillVersionId: 'version-1',
  targetSkillSlug: 'test-design-existing',
  title: 'Reusable test design skill',
  summary: 'Evidence-backed checklist extracted from a successful runtime trajectory.',
  proposedSkillMd: '# Reusable test design skill\n\n## When to use\nUse for similar test design work.',
  diff: 'MERGE into test-design-existing\n--- candidate addition',
  status: 'READY_FOR_REVIEW',
  score: {
    usefulness: 0.84,
    safety: 0.95,
    freshness: 0.7,
    reusePotential: 0.81,
    duplicateRisk: 0.28,
    evidenceStrength: 0.74,
    overall: 0.82,
    reasons: ['candidate_has_reusable_procedure'],
  },
  review: {
    decisionStatus: 'READY_FOR_REVIEW',
    actor: '',
    reason: '',
    decidedAt: '1970-01-01T00:00:00Z',
  },
  provenance: {
    createdBy: 'agent-skill-curator',
    createdByAgent: 'agent-skill-curator',
    sourceTraceId: 'trace-1',
    sourceTaskId: 'task-1',
    evidenceArtifactIds: ['trajectory:trace-1', 'task:task-1'],
    modelProvider: '',
    modelName: '',
    runtimeModeId: 'AGENT',
    runtimeModeFingerprint: '',
    createdAt: '2026-07-03T00:00:00Z',
  },
  safety: {
    safeToPropose: true,
    containsSecrets: false,
    containsPii: false,
    promptInjectionRisk: false,
    unsafeShellRisk: false,
    externalIntegrationRisk: false,
    hiddenInstructionRisk: false,
    verdict: 'SAFE_TO_PROPOSE',
    warnings: ['external integration reviewed'],
    blockers: [],
    checkedAt: '2026-07-03T00:00:00Z',
  },
  duplicates: {
    level: 'NEAR',
    targetSkillId: 'skill-1',
    targetSkillSlug: 'test-design-existing',
    similarity: 0.67,
    recommendation: 'merge_with_existing_skill',
    evidence: ["matched skill 'test-design-existing' with similarity 0.67"],
  },
  metadata: {},
  createdAt: '2026-07-03T07:30:00Z',
  updatedAt: '2026-07-03T07:30:00Z',
};

const approvedProposal: AgentSkillProposal = {
  ...proposal,
  status: 'APPROVED',
  review: {
    decisionStatus: 'APPROVED',
    actor: 'ui-reviewer',
    reason: 'approved after evidence review',
    decidedAt: '2026-07-03T08:00:00Z',
  },
  updatedAt: '2026-07-03T08:00:00Z',
};

const unsafeApprovedProposal: AgentSkillProposal = {
  ...approvedProposal,
  safety: {
    safeToPropose: false,
    containsSecrets: true,
    containsPii: false,
    promptInjectionRisk: false,
    unsafeShellRisk: false,
    externalIntegrationRisk: false,
    hiddenInstructionRisk: false,
    verdict: 'BLOCKED_BY_SAFETY',
    warnings: [],
    blockers: ['candidate_contains_secret_like_value'],
    checkedAt: '2026-07-03T08:00:00Z',
  },
};

function renderPage() {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false }, mutations: { retry: false } },
  });
  return render(
    <QueryClientProvider client={queryClient}>
      <AgentSkillCuratorPage />
    </QueryClientProvider>
  );
}

function mockHappyPath() {
  apiMock.getAgentSkillCuratorDiagnostics.mockResolvedValue(diagnostics);
  apiMock.listAgentSkillProposals.mockResolvedValue([proposal]);
  apiMock.approveAgentSkillProposal.mockResolvedValue(approvedProposal);
  apiMock.rejectAgentSkillProposal.mockResolvedValue({ ...proposal, status: 'REJECTED' });
  apiMock.requestAgentSkillProposalChanges.mockResolvedValue({ ...proposal, status: 'CHANGES_REQUESTED' });
  apiMock.runAgentSkillCuratorBackground.mockResolvedValue({
    scanned: 2,
    candidatesCreated: 2,
    proposalsCreated: 1,
    notes: ['stale_skill_scan'],
    startedAt: '2026-07-03T08:00:00Z',
    finishedAt: '2026-07-03T08:00:03Z',
  });
}

beforeEach(() => {
  useUserStore.setState({ user: DEFAULT_USER_PROFILE, isAuthenticated: true });
});

afterEach(() => {
  cleanup();
  useUserStore.setState({ user: DEFAULT_USER_PROFILE, isAuthenticated: true });
  vi.restoreAllMocks();
  vi.clearAllMocks();
});

describe('AgentSkillCuratorPage', () => {
  it('renders proposal inbox, evidence, duplicate and safety panels', async () => {
    mockHappyPath();

    const { container } = renderPage();

    expect(await screen.findByText('Входящие предложения')).toBeTruthy();
    expect(await screen.findAllByText('Reusable test design skill')).not.toHaveLength(0);
    expect(screen.getAllByText('Слияние')).not.toHaveLength(0);
    expect(screen.getAllByText('Близкий дубль')).not.toHaveLength(0);
    expect(screen.getByText('Безопасно для предложения')).toBeTruthy();
    expect(screen.getByRole('heading', { name: 'Доказательства' })).toBeTruthy();
    expect(screen.getByText('trace-1')).toBeTruthy();
    expect(screen.getByText('task-1')).toBeTruthy();
    expect(screen.getByText('Агент-источник')).toBeTruthy();
    expect(screen.getAllByText('agent-skill-curator').length).toBeGreaterThan(0);
    expect(screen.getByText('Режим выполнения')).toBeTruthy();
    expect(screen.getAllByText('AGENT').length).toBeGreaterThan(0);
    expect(screen.getByText('Отпечаток')).toBeTruthy();
    expect(screen.getByText('trajectory:trace-1')).toBeTruthy();
    expect(screen.getByText('Объединить с существующим скилом')).toBeTruthy();
    expect((screen.getByRole('button', { name: /Применить/i }) as HTMLButtonElement).disabled).toBe(true);
    expect((screen.getByRole('progressbar', { name: 'Итог: 82%' }) as HTMLProgressElement).value).toBe(82);
    expect(container.querySelector('[style]')).toBeNull();
  });

  it('announces the initial loading state', async () => {
    apiMock.getAgentSkillCuratorDiagnostics.mockReturnValue(new Promise(() => undefined));
    apiMock.listAgentSkillProposals.mockReturnValue(new Promise(() => undefined));

    renderPage();

    const loading = await screen.findByRole('status', { name: 'Загружаем предложения' });
    expect(loading.getAttribute('aria-busy')).toBe('true');
    expect(screen.queryByRole('group', { name: 'Предложения навыков' })).toBeNull();
  });

  it('renders an accessible empty queue without losing the status filter', async () => {
    apiMock.getAgentSkillCuratorDiagnostics.mockResolvedValue({
      ...diagnostics,
      proposalsByStatus: {},
    });
    apiMock.listAgentSkillProposals.mockResolvedValue([]);

    renderPage();

    expect(await screen.findByRole('status', { name: 'Нет предложений' })).toBeTruthy();
    expect(screen.getByRole('status', { name: 'Нет выбранного предложения' })).toBeTruthy();
    expect(screen.getByRole('combobox', { name: 'Статус предложения' })).toBeTruthy();
  });

  it('shows a load error and retries both page queries', async () => {
    apiMock.getAgentSkillCuratorDiagnostics
      .mockRejectedValueOnce(new Error('curator service unavailable'))
      .mockResolvedValue(diagnostics);
    apiMock.listAgentSkillProposals.mockResolvedValue([proposal]);

    renderPage();

    const errorState = await screen.findByRole('alert', { name: 'Не удалось загрузить предложения' });
    expect(errorState.textContent).toContain('curator service unavailable');
    fireEvent.click(screen.getByRole('button', { name: 'Повторить загрузку' }));

    await waitFor(() => {
      expect(apiMock.getAgentSkillCuratorDiagnostics).toHaveBeenCalledTimes(2);
      expect(apiMock.listAgentSkillProposals).toHaveBeenCalledTimes(2);
    });
    expect(await screen.findAllByText('Reusable test design skill')).not.toHaveLength(0);
  });

  it('requires a reviewer reason before reject action is submitted', async () => {
    mockHappyPath();

    renderPage();

    const rejectButton = await screen.findByRole('button', { name: /Отклонить/i }) as HTMLButtonElement;
    await waitFor(() => expect(rejectButton.disabled).toBe(false));
    fireEvent.click(rejectButton);
    await waitFor(() => expect(rejectButton.getAttribute('aria-expanded')).toBe('true'));
    fireEvent.change(await screen.findByLabelText(/Причина решения/), {
      target: { value: 'needs stronger evidence' },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Сохранить решение' }));

    await waitFor(() => {
      expect(apiMock.rejectAgentSkillProposal).toHaveBeenCalledWith('proposal-1', {
        actor: DEFAULT_USER_PROFILE.username,
        reason: 'needs stronger evidence',
      });
    });
  });

  it('requires a reviewer reason before approve action is submitted', async () => {
    mockHappyPath();

    renderPage();

    const approveButton = await screen.findByRole('button', { name: /Одобрить/i }) as HTMLButtonElement;
    await waitFor(() => expect(approveButton.disabled).toBe(false));
    fireEvent.click(approveButton);
    await waitFor(() => expect(approveButton.getAttribute('aria-expanded')).toBe('true'));
    fireEvent.change(await screen.findByLabelText(/Причина решения/), {
      target: { value: 'approved after evidence review' },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Сохранить решение' }));

    await waitFor(() => {
      expect(apiMock.approveAgentSkillProposal).toHaveBeenCalledWith('proposal-1', {
        actor: DEFAULT_USER_PROFILE.username,
        reason: 'approved after evidence review',
      });
    });
  });

  it('does not submit approve when reviewer leaves reason blank', async () => {
    mockHappyPath();

    renderPage();

    const approveButton = await screen.findByRole('button', { name: /Одобрить/i }) as HTMLButtonElement;
    await waitFor(() => expect(approveButton.disabled).toBe(false));
    fireEvent.click(approveButton);
    const reason = await screen.findByLabelText(/Причина решения/) as HTMLTextAreaElement;
    fireEvent.click(await screen.findByRole('button', { name: 'Сохранить решение' }));

    expect(apiMock.approveAgentSkillProposal).not.toHaveBeenCalled();
    const validationMessage = await screen.findByText('Укажите причину решения');
    expect(validationMessage.getAttribute('role')).toBe('alert');
    expect(reason.getAttribute('aria-invalid')).toBe('true');
    expect(reason.getAttribute('aria-errormessage')).toBeTruthy();
  });

  it('does not submit reject when reviewer cancels reason form', async () => {
    mockHappyPath();

    renderPage();

    const rejectButton = await screen.findByRole('button', { name: /Отклонить/i }) as HTMLButtonElement;
    await waitFor(() => expect(rejectButton.disabled).toBe(false));
    fireEvent.click(rejectButton);
    await screen.findByLabelText(/Причина решения/);
    fireEvent.click(await screen.findByRole('button', { name: 'Отмена' }));

    expect(apiMock.rejectAgentSkillProposal).not.toHaveBeenCalled();
    expect(screen.queryByLabelText(/Причина решения/)).toBeNull();
    expect(rejectButton.getAttribute('aria-expanded')).toBe('false');
  });

  it('submits trajectory extraction from the keyboard and trims the identifier', async () => {
    mockHappyPath();
    apiMock.extractSkillCandidateFromTrajectory.mockResolvedValue({ proposal: null });
    const user = userEvent.setup();

    renderPage();

    const input = await screen.findByLabelText(/UUID траектории/);
    await user.type(input, '  trace-2  ');
    await user.keyboard('{Enter}');

    await waitFor(() => {
      expect(apiMock.extractSkillCandidateFromTrajectory).toHaveBeenCalledWith('trace-2');
    });
  });

  it('links an empty trajectory validation message to the input', async () => {
    mockHappyPath();

    renderPage();

    const form = await screen.findByRole('form', { name: 'Извлечение предложения из траектории' });
    const input = screen.getByLabelText(/UUID траектории/);
    fireEvent.submit(form);

    const validationMessage = await screen.findByText('Укажите UUID траектории');
    expect(validationMessage.getAttribute('role')).toBe('alert');
    expect(input.getAttribute('aria-invalid')).toBe('true');
    expect(input.getAttribute('aria-errormessage')).toBe(validationMessage.id);
    expect(apiMock.extractSkillCandidateFromTrajectory).not.toHaveBeenCalled();
  });

  it.each([
    ['Пробный запуск', true],
    ['Применить', false],
  ] as const)('submits the %s action with its dry-run contract', async (actionName, dryRun) => {
    apiMock.getAgentSkillCuratorDiagnostics.mockResolvedValue({
      ...diagnostics,
      writerEnabled: true,
      proposalsByStatus: { APPROVED: 1 },
    });
    apiMock.listAgentSkillProposals.mockResolvedValue([approvedProposal]);
    apiMock.applyAgentSkillProposal.mockResolvedValue({ ...approvedProposal, status: 'APPLIED' });

    renderPage();

    const action = await screen.findByRole('button', { name: new RegExp(actionName, 'i') }) as HTMLButtonElement;
    await waitFor(() => expect(action.disabled).toBe(false));
    fireEvent.click(action);

    await waitFor(() => {
      expect(apiMock.applyAgentSkillProposal).toHaveBeenCalledWith('proposal-1', {
        dryRun,
        actor: DEFAULT_USER_PROFILE.username,
      });
    });
  });

  it('keeps proposal selection operable from the keyboard', async () => {
    mockHappyPath();
    const secondProposal: AgentSkillProposal = {
      ...proposal,
      proposalId: 'proposal-2',
      title: 'Second reusable skill',
      createdAt: '2026-07-03T08:30:00Z',
    };
    apiMock.listAgentSkillProposals.mockResolvedValue([proposal, secondProposal]);
    const user = userEvent.setup();

    renderPage();

    const first = await screen.findByRole('button', { name: /Reusable test design skill/ });
    const second = screen.getByRole('button', { name: /Second reusable skill/ });
    expect(first.getAttribute('aria-pressed')).toBe('true');
    expect(second.getAttribute('aria-pressed')).toBe('false');

    second.focus();
    await user.keyboard('{Enter}');

    expect(second.getAttribute('aria-pressed')).toBe('true');
    expect(first.getAttribute('aria-pressed')).toBe('false');
    expect(document.activeElement).toBe(second);
  });

  it('renders reviewer metadata when a review decision is present', async () => {
    apiMock.getAgentSkillCuratorDiagnostics.mockResolvedValue({
      ...diagnostics,
      proposalsByStatus: { READY_FOR_REVIEW: 0, APPROVED: 1, APPLIED: 0 },
    });
    apiMock.listAgentSkillProposals.mockResolvedValue([approvedProposal]);

    renderPage();

    expect(await screen.findByRole('heading', { name: 'Решение проверки' })).toBeTruthy();
    expect(screen.getByText('ui-reviewer')).toBeTruthy();
    expect(screen.getByText('approved after evidence review')).toBeTruthy();
  });

  it('disables apply controls for unsafe proposals', async () => {
    apiMock.getAgentSkillCuratorDiagnostics.mockResolvedValue({
      ...diagnostics,
      writerEnabled: true,
      proposalsByStatus: { READY_FOR_REVIEW: 0, APPROVED: 1, APPLIED: 0 },
    });
    apiMock.listAgentSkillProposals.mockResolvedValue([unsafeApprovedProposal]);

    renderPage();

    expect(await screen.findByText('Небезопасное предложение нельзя одобрить или применить.')).toBeTruthy();
    expect(screen.getByText('Заблокировано безопасностью')).toBeTruthy();
    expect(screen.getByText('candidate_contains_secret_like_value')).toBeTruthy();
    expect((screen.getByRole('button', { name: /Пробный запуск/i }) as HTMLButtonElement).disabled).toBe(true);
    expect((screen.getByRole('button', { name: /Применить/i }) as HTMLButtonElement).disabled).toBe(true);
  });

  it('renders background run report after scan completes', async () => {
    mockHappyPath();

    renderPage();

    fireEvent.click(await screen.findByRole('button', { name: /Сканировать/i }));

    expect(await screen.findByText('Фоновый запуск')).toBeTruthy();
    expect(screen.getByText('Просканировано')).toBeTruthy();
    expect(screen.getByText('Кандидаты')).toBeTruthy();
    expect(screen.getAllByText('Предложения').length).toBeGreaterThan(0);
    expect(screen.getByText('stale_skill_scan')).toBeTruthy();
    expect(apiMock.runAgentSkillCuratorBackground).toHaveBeenCalledTimes(1);
  });

  it('locks background scan feedback and ignores duplicate clicks while pending', async () => {
    mockHappyPath();
    let resolveScan!: (report: AgentSkillCuratorRunReport) => void;
    apiMock.runAgentSkillCuratorBackground.mockReturnValue(new Promise((resolve) => {
      resolveScan = resolve;
    }));

    renderPage();

    const scanButton = await screen.findByRole('button', { name: /Сканировать/i }) as HTMLButtonElement;
    await waitFor(() => expect(scanButton.disabled).toBe(false));
    fireEvent.click(scanButton);

    expect(scanButton.disabled).toBe(true);
    await waitFor(() => expect(apiMock.runAgentSkillCuratorBackground).toHaveBeenCalledTimes(1));
    fireEvent.click(scanButton);
    expect(apiMock.runAgentSkillCuratorBackground).toHaveBeenCalledTimes(1);

    resolveScan({
      scanned: 1,
      candidatesCreated: 0,
      proposalsCreated: 0,
      notes: ['stale_skill_scan'],
      startedAt: '2026-07-03T08:00:00Z',
      finishedAt: '2026-07-03T08:00:01Z',
    });

    expect(await screen.findByText('Фоновый запуск')).toBeTruthy();
  });

  it('disables review controls when current user lacks edit permission', async () => {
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

    await screen.findAllByText('Reusable test design skill');
    expect((screen.getByRole('button', { name: /Одобрить/i }) as HTMLButtonElement).disabled).toBe(true);
    expect((screen.getByRole('button', { name: /Правки/i }) as HTMLButtonElement).disabled).toBe(true);
    expect((screen.getByRole('button', { name: /Отклонить/i }) as HTMLButtonElement).disabled).toBe(true);
    expect((screen.getByRole('button', { name: /Извлечь/i }) as HTMLButtonElement).disabled).toBe(true);
    expect((screen.getByRole('button', { name: /Сканировать/i }) as HTMLButtonElement).disabled).toBe(true);
  });
});
