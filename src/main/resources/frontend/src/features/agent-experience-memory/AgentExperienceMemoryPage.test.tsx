import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { DEFAULT_USER_PROFILE, useUserStore } from '../../state/useUserStore';
import { AgentExperienceMemoryPage } from './AgentExperienceMemoryPage';
import type {
  AgentExperienceAuditEvent,
  AgentExperienceMemoryDiagnostics,
  AgentExperienceRecord,
  AgentExperienceRetrieveResponse,
} from './agentExperienceMemoryApiTypes';

const apiMock = vi.hoisted(() => ({
  getAgentExperienceMemoryDiagnostics: vi.fn(),
  listAgentExperienceRecords: vi.fn(),
  listAgentExperienceEvents: vi.fn(),
  extractAgentExperienceTrajectory: vi.fn(),
  activateAgentExperienceRecord: vi.fn(),
  rejectAgentExperienceRecord: vi.fn(),
  archiveAgentExperienceRecord: vi.fn(),
  markStaleAgentExperienceRecord: vi.fn(),
  retrieveAgentExperienceMemory: vi.fn(),
  submitAgentExperienceFeedback: vi.fn(),
  runAgentExperienceCurator: vi.fn(),
}));

vi.mock('../../api', () => ({
  api: apiMock,
}));

const diagnostics: AgentExperienceMemoryDiagnostics = {
  enabled: true,
  extractionEnabled: true,
  retrievalEnabled: true,
  curatorEnabled: true,
  recordsByStatus: {
    ACTIVE: 1,
    REVIEW_REQUIRED: 1,
    STALE: 0,
  },
  totalRecords: 2,
  checkedAt: '2026-07-03T08:10:00Z',
};

const record: AgentExperienceRecord = {
  id: 'memory-1',
  type: 'FAILURE_LESSON',
  status: 'REVIEW_REQUIRED',
  title: 'Checkout retry lesson',
  summary: 'Retries need PSP outage evidence before rollout.',
  lesson: 'Verify PSP retry coverage before promoting checkout regression changes.',
  applicability: ['checkout', 'payment retry'],
  constraints: ['requires fresh PSP telemetry'],
  scope: { projectId: 'qa-agent-platform', runtimeModes: ['agent-default'] },
  evidence: { sourceTrajectoryId: 'trajectory-1', artifactRefs: ['trace:checkout'] },
  confidence: { overall: 0.78, evidenceScore: 0.7, reasons: ['reviewed checkout retry evidence'] },
  tags: ['checkout', 'retry'],
  metadata: { extracted: true },
  tenantId: 'tenant-1',
  projectId: 'qa-agent-platform',
  repository: 'qa-agent-platform',
  domain: 'payments',
  globalScope: false,
  confidenceOverall: 0.78,
  createdAt: '2026-07-03T08:00:00Z',
  updatedAt: '2026-07-03T08:05:00Z',
  expiresAt: '2026-10-01T08:00:00Z',
};

const event: AgentExperienceAuditEvent = {
  id: 'event-1',
  recordId: 'memory-1',
  eventType: 'record_created',
  actor: 'agent-experience-memory',
  reason: 'extracted from trajectory',
  createdAt: '2026-07-03T08:01:00Z',
};

const retrieval: AgentExperienceRetrieveResponse = {
  records: [{
    recordId: 'memory-1',
    title: 'Checkout retry lesson',
    summary: 'Retries need PSP outage evidence before rollout.',
    lesson: 'Verify PSP retry coverage before promoting checkout regression changes.',
    confidence: 0.78,
    relevance: 0.83,
    citations: ['trajectory:trajectory-1'],
    reasons: ['query_match:retry'],
  }],
  tokenEstimate: 64,
  omitted: [],
};

function renderPage() {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false }, mutations: { retry: false } },
  });
  return render(
    <QueryClientProvider client={queryClient}>
      <AgentExperienceMemoryPage />
    </QueryClientProvider>
  );
}

function mockHappyPath() {
  apiMock.getAgentExperienceMemoryDiagnostics.mockResolvedValue(diagnostics);
  apiMock.listAgentExperienceRecords.mockResolvedValue([record]);
  apiMock.listAgentExperienceEvents.mockResolvedValue([event]);
  apiMock.extractAgentExperienceTrajectory.mockResolvedValue({ ...record, status: 'DRAFT', id: 'memory-2' });
  apiMock.activateAgentExperienceRecord.mockResolvedValue({ ...record, status: 'ACTIVE' });
  apiMock.rejectAgentExperienceRecord.mockResolvedValue({ ...record, status: 'REJECTED' });
  apiMock.archiveAgentExperienceRecord.mockResolvedValue({ ...record, status: 'ARCHIVED' });
  apiMock.markStaleAgentExperienceRecord.mockResolvedValue({ ...record, status: 'STALE' });
  apiMock.retrieveAgentExperienceMemory.mockResolvedValue(retrieval);
  apiMock.submitAgentExperienceFeedback.mockResolvedValue({ feedbackId: 'feedback-1', rating: 'HELPFUL' });
  apiMock.runAgentExperienceCurator.mockResolvedValue({
    markedStale: 1,
    markedDuplicates: 2,
    markedContradicted: 0,
    skillPromotionCandidates: 1,
    checkedAt: '2026-07-03T08:40:00Z',
  });
}

beforeEach(() => {
  useUserStore.setState({ user: DEFAULT_USER_PROFILE, isAuthenticated: true });
});

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
  vi.clearAllMocks();
});

describe('AgentExperienceMemoryPage', () => {
  it('renders memory records with evidence and audit trail', async () => {
    mockHappyPath();

    renderPage();

    expect(await screen.findByRole('heading', { name: 'Память опыта' })).toBeTruthy();
    expect(await screen.findAllByText('Checkout retry lesson')).not.toHaveLength(0);
    expect(screen.getByText('Verify PSP retry coverage before promoting checkout regression changes.')).toBeTruthy();
    expect(screen.getByText('record_created')).toBeTruthy();
    expect(screen.getByText('agent-experience-memory')).toBeTruthy();
    expect(screen.getByText((content) => content.includes('sourceTrajectoryId') && content.includes('trajectory-1'))).toBeTruthy();
    expect(screen.getByText((content) => content.includes('reviewed checkout retry evidence'))).toBeTruthy();
    expect(screen.getByText((content) => content.includes('extracted') && content.includes('true'))).toBeTruthy();
  });

  it('activates selected memory with reviewer reason', async () => {
    mockHappyPath();

    renderPage();

    const activateButton = await screen.findByRole('button', { name: /Активировать/i });
    expect((activateButton as HTMLButtonElement).disabled).toBe(false);
    fireEvent.click(activateButton);
    fireEvent.change(await screen.findByLabelText(/Причина: Активировать/), {
      target: { value: 'review passed' },
    });
    fireEvent.click(screen.getAllByRole('button', { name: 'Активировать' })[1]);

    await waitFor(() => {
      expect(apiMock.activateAgentExperienceRecord).toHaveBeenCalledWith('memory-1', {
        actor: DEFAULT_USER_PROFILE.username,
        reason: 'review passed',
      });
    });
  });

  it('requires an in-page review reason before activation', async () => {
    mockHappyPath();

    renderPage();

    fireEvent.click(await screen.findByRole('button', { name: /Активировать/i }));
    const reasonInput = await screen.findByLabelText(/Причина: Активировать/);
    fireEvent.click(screen.getAllByRole('button', { name: 'Активировать' })[1]);

    const validationMessage = await screen.findByText('Укажите причину решения');
    expect(reasonInput.getAttribute('aria-invalid')).toBe('true');
    expect(reasonInput.getAttribute('aria-errormessage')).toBe(validationMessage.id);
    expect(apiMock.activateAgentExperienceRecord).not.toHaveBeenCalled();
  });

  it('closes the memory review form with Escape without submitting', async () => {
    mockHappyPath();

    renderPage();

    const archiveButton = await screen.findByRole('button', { name: /Архивировать/i });
    archiveButton.focus();
    fireEvent.click(archiveButton);
    const reasonInput = await screen.findByLabelText(/Причина: Архивировать/);
    expect(document.activeElement).toBe(reasonInput);
    fireEvent.change(reasonInput, { target: { value: 'закрыть форму без сохранения' } });
    fireEvent.keyDown(reasonInput, { key: 'Escape' });

    expect(screen.queryByLabelText(/Причина: Архивировать/)).toBeNull();
    expect(document.activeElement).toBe(archiveButton);
    expect(apiMock.archiveAgentExperienceRecord).not.toHaveBeenCalled();
  });

  it('announces the records loading state', async () => {
    apiMock.getAgentExperienceMemoryDiagnostics.mockResolvedValue(diagnostics);
    apiMock.listAgentExperienceRecords.mockImplementation(() => new Promise(() => undefined));

    renderPage();

    const loadingTitle = await screen.findByText('Загружаем записи памяти…');
    const loadingState = loadingTitle.closest('[role="status"]');
    expect(loadingState?.getAttribute('aria-busy')).toBe('true');
  });

  it('shows an explicit empty state for the selected status filter', async () => {
    apiMock.getAgentExperienceMemoryDiagnostics.mockResolvedValue(diagnostics);
    apiMock.listAgentExperienceRecords.mockResolvedValue([]);

    renderPage();

    expect(await screen.findByText('Нет записей памяти')).toBeTruthy();
    expect(screen.getByText('Измените фильтр или извлеките опыт из траектории.')).toBeTruthy();
  });

  it('retries the records query from the error state', async () => {
    mockHappyPath();
    apiMock.listAgentExperienceRecords
      .mockRejectedValueOnce(new Error('memory service unavailable'))
      .mockResolvedValueOnce([record]);

    renderPage();

    const errorState = await screen.findByRole('alert');
    expect(errorState.textContent).toContain('Не удалось загрузить записи памяти');
    expect(errorState.textContent).toContain('memory service unavailable');

    fireEvent.click(screen.getByRole('button', { name: 'Повторить' }));

    expect(await screen.findByRole('button', { name: `Открыть память ${record.title}` })).toBeTruthy();
    expect(apiMock.listAgentExperienceRecords).toHaveBeenCalledTimes(2);
  });

  it('exposes native labels and selection state for keyboard users', async () => {
    mockHappyPath();

    renderPage();

    const recordButton = await screen.findByRole('button', { name: `Открыть память ${record.title}` });
    expect(recordButton.getAttribute('aria-pressed')).toBe('true');
    expect(screen.getByRole('combobox', { name: 'Статус записи памяти' })).toBeTruthy();
    expect(screen.getByRole('searchbox', { name: 'Запрос' })).toBeTruthy();
    expect(screen.getByRole('checkbox', { name: 'Включать черновики' })).toBeTruthy();
    expect(screen.getByRole('textbox', { name: 'Траектория' })).toBeTruthy();
  });

  it('runs retrieval preview with scoped request', async () => {
    mockHappyPath();

    renderPage();

    fireEvent.click(await screen.findByRole('button', { name: /Найти/i }));

    await waitFor(() => {
      expect(apiMock.retrieveAgentExperienceMemory).toHaveBeenCalledWith({
        query: 'доказательства регрессии для повторных попыток checkout',
        projectId: 'qa-agent-platform',
        runtimeMode: 'agent-default',
        limit: 5,
        minConfidence: 0.5,
        includeDraft: false,
      });
    });
    expect(await screen.findByText('Релевантность 83%')).toBeTruthy();
    expect(screen.getByText('query_match:retry')).toBeTruthy();
  });

  it('extracts memory from a trajectory id', async () => {
    mockHappyPath();

    renderPage();

    fireEvent.change(await screen.findByLabelText('Траектория'), { target: { value: 'trajectory-2' } });
    fireEvent.click(screen.getByRole('button', { name: /Извлечь/i }));

    await waitFor(() => {
      expect(apiMock.extractAgentExperienceTrajectory).toHaveBeenCalledWith('trajectory-2');
    });
  });

  it('renders curator report after manual run', async () => {
    mockHappyPath();

    renderPage();

    await screen.findAllByText('Checkout retry lesson');
    fireEvent.click(await screen.findByRole('button', { name: /Куратор/i }));

    const report = await screen.findByRole('region', { name: 'Отчет куратора' });
    expect(report.textContent).toContain('устарело');
    expect(report.textContent).toContain('дубликаты');
    expect(report.textContent).toContain('противоречия');
    expect(report.textContent).toContain('кандидаты');
  });

  it('blocks duplicate feedback clicks while feedback is being saved', async () => {
    mockHappyPath();
    apiMock.submitAgentExperienceFeedback.mockImplementation(() => new Promise(() => undefined));

    renderPage();

    await screen.findAllByText('Checkout retry lesson');
    const helpfulButton = await screen.findByRole('button', { name: 'Полезно' });
    await waitFor(() => {
      expect((helpfulButton as HTMLButtonElement).disabled).toBe(false);
    });
    fireEvent.click(helpfulButton);
    fireEvent.click(helpfulButton);

    await waitFor(() => {
      expect(apiMock.submitAgentExperienceFeedback).toHaveBeenCalledTimes(1);
    });
    expect((helpfulButton as HTMLButtonElement).disabled).toBe(true);
  });

  it('disables review actions when current user lacks edit permission', async () => {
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

    await screen.findAllByText('Checkout retry lesson');
    expect((screen.getByRole('button', { name: /Активировать/i }) as HTMLButtonElement).disabled).toBe(true);
    expect((screen.getByRole('button', { name: /Отклонить/i }) as HTMLButtonElement).disabled).toBe(true);
    expect((screen.getByRole('button', { name: /Куратор/i }) as HTMLButtonElement).disabled).toBe(true);
  });
});
