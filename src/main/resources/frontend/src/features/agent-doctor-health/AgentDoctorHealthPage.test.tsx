import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { DEFAULT_USER_PROFILE, useUserStore } from '../../state/useUserStore';
import { AgentDoctorHealthPage } from './AgentDoctorHealthPage';
import type {
  AgentDiagnosis,
  AgentDoctorDiagnostics,
  AgentHealthScan,
  AgentHealthScanDetail,
  AgentRepairProposal,
} from './agentDoctorApiTypes';

const apiMock = vi.hoisted(() => ({
  getAgentDoctorDiagnostics: vi.fn(),
  runAgentDoctorScan: vi.fn(),
  listAgentDoctorScans: vi.fn(),
  getAgentDoctorScan: vi.fn(),
  listAgentDoctorDiagnoses: vi.fn(),
  getAgentDoctorDiagnosis: vi.fn(),
  dismissAgentDoctorDiagnosis: vi.fn(),
  reviewAgentDoctorRepair: vi.fn(),
  applyAgentDoctorRepair: vi.fn(),
  verifyAgentDoctorDiagnosis: vi.fn(),
}));

vi.mock('../../api', () => ({
  api: apiMock,
}));

const scan: AgentHealthScan = {
  id: 'scan-1',
  agentId: 'test-case-generator',
  runtimeMode: 'agent-default',
  projectId: 'qa-agent-platform',
  windowStart: '2026-07-03T05:00:00Z',
  windowEnd: '2026-07-03T06:00:00Z',
  score: {
    reliability: 0.66,
    efficiency: 0.58,
    policyCompliance: 0.91,
    toolEffectiveness: 0.72,
    memoryQuality: 0.64,
    skillQuality: 0.8,
    evidenceQuality: 0.52,
    recoveryAbility: 0.61,
    overall: 0.68,
    reasons: ['tool loop threshold exceeded'],
  },
  signalCount: 2,
  symptomCount: 2,
  diagnosisCount: 1,
  criticalCount: 1,
  createdAt: '2026-07-03T06:01:00Z',
};

const repair: AgentRepairProposal = {
  id: 'repair-1',
  diagnosisId: 'diagnosis-1',
  status: 'PROPOSED',
  actionType: 'PROMPT_PATCH',
  riskLevel: 'LOW',
  title: 'Limit retry loop',
  description: 'Add loop guard and force evidence citation before another tool call.',
  parameters: { maxRepeats: 2 },
  expectedEffects: ['lower tool loop count'],
  verificationSteps: ['run another health scan'],
  requiresApproval: true,
  reviewedBy: null,
  reviewReason: null,
  reviewedAt: null,
  appliedAt: null,
  createdAt: '2026-07-03T06:02:00Z',
};

const diagnosis: AgentDiagnosis = {
  id: 'diagnosis-1',
  scanId: 'scan-1',
  status: 'OPEN',
  category: 'TOOL_ORCHESTRATION',
  severity: 'CRITICAL',
  title: 'Tool loop diagnosis',
  explanation: 'Agent repeated the same tool without enough new evidence.',
  symptoms: [{ type: 'TOOL_LOOP', count: 5 }],
  probableCauses: ['planner retry budget is too loose'],
  evidence: [{ trajectoryId: 'trajectory-1', tool: 'search' }],
  repairProposals: [repair],
  confidence: 0.83,
  createdAt: '2026-07-03T06:03:00Z',
  updatedAt: '2026-07-03T06:04:00Z',
};

const diagnostics: AgentDoctorDiagnostics = {
  enabled: true,
  scheduledScansEnabled: false,
  repairProposalsEnabled: true,
  autoVerifyEnabled: false,
  totalScans: 1,
  totalDiagnoses: 1,
  diagnosesByStatus: { OPEN: 1 },
  diagnosesBySeverity: { CRITICAL: 1 },
  repairsByStatus: { PROPOSED: 1 },
  lastScan: scan,
  checkedAt: '2026-07-03T06:05:00Z',
};

const scanDetail: AgentHealthScanDetail = {
  scan,
  signals: [{
    id: 'signal-1',
    scanId: 'scan-1',
    agentId: 'test-case-generator',
    runtimeMode: 'agent-default',
    type: 'TOOL_LOOP',
    severity: 'CRITICAL',
    title: 'Repeated search tool',
    summary: 'The same search action repeated five times.',
    measurements: { repeats: 5 },
    evidence: [{ trajectoryId: 'trajectory-1' }],
    observedAt: '2026-07-03T06:00:00Z',
  }],
  diagnoses: [diagnosis],
};

function renderPage() {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false }, mutations: { retry: false } },
  });
  return render(
    <QueryClientProvider client={queryClient}>
      <AgentDoctorHealthPage />
    </QueryClientProvider>
  );
}

function mockHappyPath(currentDiagnosis: AgentDiagnosis = diagnosis) {
  apiMock.getAgentDoctorDiagnostics.mockResolvedValue(diagnostics);
  apiMock.listAgentDoctorScans.mockResolvedValue([scan]);
  apiMock.listAgentDoctorDiagnoses.mockResolvedValue([currentDiagnosis]);
  apiMock.getAgentDoctorScan.mockResolvedValue({ ...scanDetail, diagnoses: [currentDiagnosis] });
  apiMock.getAgentDoctorDiagnosis.mockResolvedValue(currentDiagnosis);
  apiMock.runAgentDoctorScan.mockResolvedValue(scan);
  apiMock.reviewAgentDoctorRepair.mockResolvedValue({ ...repair, status: 'APPROVED', reviewedBy: DEFAULT_USER_PROFILE.email });
  apiMock.applyAgentDoctorRepair.mockResolvedValue({ ...repair, status: 'APPLIED', reviewedBy: DEFAULT_USER_PROFILE.email });
  apiMock.dismissAgentDoctorDiagnosis.mockResolvedValue({ ...currentDiagnosis, status: 'DISMISSED' });
  apiMock.verifyAgentDoctorDiagnosis.mockResolvedValue({
    diagnosisId: currentDiagnosis.id,
    status: 'RESOLVED',
    scoreOverall: 0.9,
    baselineScanId: 'scan-1',
    verificationScanId: 'scan-verified-1',
    baselineScoreOverall: 0.68,
    verificationScoreOverall: 0.9,
    baselineSymptomCount: 2,
    verificationSymptomCount: 0,
    verifiedAt: '2026-07-03T06:10:00Z',
  });
}

function mockEmptyPath() {
  apiMock.getAgentDoctorDiagnostics.mockResolvedValue({
    ...diagnostics,
    totalScans: 0,
    totalDiagnoses: 0,
    diagnosesByStatus: {},
    diagnosesBySeverity: {},
    repairsByStatus: {},
    lastScan: null,
  });
  apiMock.listAgentDoctorScans.mockResolvedValue([]);
  apiMock.listAgentDoctorDiagnoses.mockResolvedValue([]);
}

afterEach(() => {
  cleanup();
  useUserStore.setState({ user: DEFAULT_USER_PROFILE, isAuthenticated: true });
  vi.restoreAllMocks();
  vi.clearAllMocks();
});

describe('AgentDoctorHealthPage', () => {
  it('renders health scan evidence, diagnosis detail and repair proposal', async () => {
    mockHappyPath();

    renderPage();

    expect(await screen.findByRole('heading', { name: 'Здоровье агентов' })).toBeTruthy();
    expect(await screen.findAllByText('Tool loop diagnosis')).not.toHaveLength(0);
    expect(screen.getByText('Repeated search tool')).toBeTruthy();
    expect(screen.getByText('Limit retry loop')).toBeTruthy();
    expect(screen.getByText('planner retry budget is too loose')).toBeTruthy();
    expect(screen.getByRole('button', { name: 'Открыть скан test-case-generator' }).getAttribute('aria-pressed')).toBe('true');
    expect(screen.getByRole('button', { name: 'Открыть диагноз Tool loop diagnosis' }).getAttribute('aria-pressed')).toBe('true');
    expect(screen.getByRole('checkbox', { name: 'Предлагать ремонт' })).toBeTruthy();
    expect(screen.getByRole('combobox', { name: 'Статус диагноза' })).toBeTruthy();
  });

  it('announces the initial loading state without presenting false empty results', () => {
    const pending = new Promise<never>(() => undefined);
    apiMock.getAgentDoctorDiagnostics.mockReturnValue(pending);
    apiMock.listAgentDoctorScans.mockReturnValue(pending);
    apiMock.listAgentDoctorDiagnoses.mockReturnValue(pending);

    renderPage();

    expect(screen.getByRole('status', { name: 'Загружаем состояние агентов' })).toBeTruthy();
    expect(screen.queryByText('Нет сканов здоровья')).toBeNull();
    expect(screen.queryByText('Нет диагнозов')).toBeNull();
  });

  it('shows recoverable error state when the initial health data cannot be loaded', async () => {
    apiMock.getAgentDoctorDiagnostics.mockRejectedValue(new Error('Сервис здоровья временно недоступен'));
    apiMock.listAgentDoctorScans.mockResolvedValue([]);
    apiMock.listAgentDoctorDiagnoses.mockResolvedValue([]);

    renderPage();

    expect(await screen.findByRole('alert', { name: 'Не удалось загрузить часть данных о здоровье агентов' })).toBeTruthy();
    expect(screen.getByText('Сервис здоровья временно недоступен')).toBeTruthy();

    fireEvent.click(screen.getByRole('button', { name: 'Повторить' }));
    await waitFor(() => expect(apiMock.getAgentDoctorDiagnostics.mock.calls.length).toBeGreaterThan(1));
  });

  it('renders explicit empty states when no scans or diagnoses exist', async () => {
    mockEmptyPath();

    renderPage();

    expect(await screen.findByText('Нет сканов здоровья')).toBeTruthy();
    expect(screen.getByText('Нет диагнозов')).toBeTruthy();
    expect(screen.getByText('Нет выбранного скана')).toBeTruthy();
    expect(screen.getByText('Нет выбранного диагноза')).toBeTruthy();
  });

  it('runs a health scan with scoped request', async () => {
    mockHappyPath();

    renderPage();

    await screen.findAllByText('Tool loop diagnosis');
    const runScanButton = await screen.findByRole('button', { name: /Запустить скан/i }) as HTMLButtonElement;
    await waitFor(() => {
      expect(runScanButton.disabled).toBe(false);
    });
    fireEvent.click(runScanButton);

    await waitFor(() => {
      expect(apiMock.runAgentDoctorScan).toHaveBeenCalledWith({
        agentId: 'test-case-generator',
        runtimeMode: 'agent-default',
        projectId: 'qa-agent-platform',
        includeRepairProposals: true,
      });
    });
  });

  it('blocks duplicate scan clicks while scan is being saved', async () => {
    mockHappyPath();
    apiMock.runAgentDoctorScan.mockImplementation(() => new Promise(() => undefined));

    renderPage();

    await screen.findAllByText('Tool loop diagnosis');
    const runScanButton = await screen.findByRole('button', { name: 'Запустить скан' }) as HTMLButtonElement;
    await waitFor(() => {
      expect(runScanButton.disabled).toBe(false);
    });
    fireEvent.click(runScanButton);
    fireEvent.click(runScanButton);

    await waitFor(() => {
      expect(apiMock.runAgentDoctorScan).toHaveBeenCalledTimes(1);
    });
    expect(runScanButton.disabled).toBe(true);
  });

  it('requires an agent id before running scan', async () => {
    mockHappyPath();

    renderPage();

    const agentInput = await screen.findByLabelText('Агент');
    fireEvent.change(agentInput, { target: { value: '' } });
    const error = await screen.findByText('Укажите агента');
    const invalidAgentInput = screen.getByLabelText('Агент');
    expect(error).toBeTruthy();
    expect(invalidAgentInput.getAttribute('aria-invalid')).toBe('true');
    expect(invalidAgentInput.getAttribute('aria-errormessage')).toBe(error.id);
    expect(invalidAgentInput.getAttribute('aria-describedby')?.split(' ')).toContain(error.id);
    expect((screen.getByRole('button', { name: 'Запустить скан' }) as HTMLButtonElement).disabled).toBe(true);
    expect(apiMock.runAgentDoctorScan).not.toHaveBeenCalled();
  });

  it('approves repair proposal with reviewer reason', async () => {
    mockHappyPath();

    renderPage();

    fireEvent.click(await screen.findByRole('button', { name: /Одобрить/i }));
    fireEvent.change(await screen.findByLabelText('Причина: одобрения ремонта'), {
      target: { value: 'reviewed in doctor UI' },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Одобрить ремонт' }));

    await waitFor(() => {
      expect(apiMock.reviewAgentDoctorRepair).toHaveBeenCalledWith('repair-1', {
        reviewer: DEFAULT_USER_PROFILE.username,
        decision: 'APPROVE',
        reason: 'reviewed in doctor UI',
      });
    });
  });

  it('requires in-page repair reason before approval', async () => {
    mockHappyPath();

    renderPage();

    fireEvent.click(await screen.findByRole('button', { name: /Одобрить/i }));
    fireEvent.click(screen.getByRole('button', { name: 'Одобрить ремонт' }));

    expect(await screen.findByText('Укажите причину')).toBeTruthy();
    expect(apiMock.reviewAgentDoctorRepair).not.toHaveBeenCalled();
  });

  it('applies approved repair and verifies diagnosis', async () => {
    mockHappyPath({
      ...diagnosis,
      status: 'REPAIR_APPROVED',
      repairProposals: [{ ...repair, status: 'APPROVED', reviewedBy: DEFAULT_USER_PROFILE.email }],
    });

    renderPage();

    fireEvent.click(await screen.findByRole('button', { name: /Применить/i }));
    fireEvent.change(await screen.findByLabelText('Причина: применения ремонта'), {
      target: { value: 'safe to record apply' },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Применить ремонт' }));

    await waitFor(() => {
      expect(apiMock.applyAgentDoctorRepair).toHaveBeenCalledWith('repair-1', {
        reviewer: DEFAULT_USER_PROFILE.username,
        reason: 'safe to record apply',
      });
    });

    fireEvent.click(await screen.findByRole('button', { name: /Проверить/i }));
    fireEvent.change(await screen.findByLabelText('Причина: проверки диагноза'), {
      target: { value: 'safe to record verify' },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Проверить диагноз' }));

    await waitFor(() => {
      expect(apiMock.verifyAgentDoctorDiagnosis).toHaveBeenCalledWith('diagnosis-1', {
        reviewer: DEFAULT_USER_PROFILE.username,
        reason: 'safe to record verify',
      });
    });
    expect(await screen.findByText('Результат проверки')).toBeTruthy();
    expect(screen.getByText('Проверочный скан scan-verified-1')).toBeTruthy();
    expect(screen.getByText('Базовый скан scan-1')).toBeTruthy();
  });

  it('disables repair actions when current user lacks edit permission', async () => {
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

    await screen.findAllByText('Tool loop diagnosis');
    expect((screen.getByRole('button', { name: /Запустить скан/i }) as HTMLButtonElement).disabled).toBe(true);
    expect((screen.getByRole('button', { name: /Одобрить/i }) as HTMLButtonElement).disabled).toBe(true);
    expect((screen.getByRole('button', { name: /Отклонить/i }) as HTMLButtonElement).disabled).toBe(true);
  });
});
