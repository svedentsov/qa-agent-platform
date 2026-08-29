import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import type React from 'react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import {
  useAcknowledgeAlert,
  useAssignAlert,
  useCommentAlert,
  useCreateEvaluationAlertIncident,
  useEvaluationAlertsDashboard,
  useResolveAlert,
  useSnoozeAlert,
} from '../hooks/useAgentOpsGovernanceQueries';
import type { EvaluationAlertsDashboardResponse } from '../types';
import { EvaluationAlertsDashboardPage } from './EvaluationAlertsDashboardPage';

vi.mock('../hooks/useAgentOpsGovernanceQueries', () => ({
  useAcknowledgeAlert: vi.fn(),
  useAssignAlert: vi.fn(),
  useCommentAlert: vi.fn(),
  useCreateEvaluationAlertIncident: vi.fn(),
  useEvaluationAlertsDashboard: vi.fn(),
  useResolveAlert: vi.fn(),
  useSnoozeAlert: vi.fn(),
}));

vi.mock('../utils/currentActor', () => ({
  getCurrentActor: () => 'qa-owner',
}));

vi.mock('recharts', async () => {
  const actual = await vi.importActual<typeof import('recharts')>('recharts');
  return {
    ...actual,
    ResponsiveContainer: ({ children }: { children: React.ReactNode }) => children,
  };
});

const mutation = () => ({
  isPending: false,
  mutateAsync: vi.fn().mockResolvedValue({}),
});

const dashboard: EvaluationAlertsDashboardResponse = {
  generatedAt: '2026-05-17T08:00:00.000Z',
  periodStart: '2026-05-17T07:45:00.000Z',
  periodEnd: '2026-05-17T08:00:00.000Z',
  periodLabel: '15m',
  live: true,
  refreshIntervalSeconds: 30,
  kpis: [
    { key: 'warning', label: 'Warnings', value: 1, deltaDirection: 'flat', deltaLabel: '0%', tone: 'warning' },
    { key: 'critical', label: 'Critical', value: 1, deltaDirection: 'up', deltaLabel: '+1', tone: 'critical' },
  ],
  activeAlerts: [
    {
      id: 'alert-runtime-1',
      alertType: 'threshold_breach',
      severity: 'warning',
      runId: 'run-runtime-1',
      metricCode: 'hallucination_risk',
      metricName: 'Runtime Hallucination Risk',
      thresholdLabel: '> 0.20',
      observedValue: 0.33,
      thresholdValue: 0.2,
      domainCode: 'customer_support',
      domainName: 'Customer Support',
      agentName: 'support-agent',
      agentLevel: 'L3',
      environment: 'staging',
      scenarioPackageCode: 'refund_flow',
      scenarioPackageName: 'Refund Runtime Pack',
      escalationStage: 'L1',
      escalationStepTitle: 'QA owner',
      responsible: 'qa-owner',
      status: 'active',
      confirmationRequired: true,
      hardGate: false,
      slaRisk: 'warning',
      repeatCount: 2,
      ageSeconds: 180,
      triggeredAt: '2026-05-17T07:57:00.000Z',
      title: 'Runtime scorecard alert',
      message: 'Observed runtime context from scorecard payload.',
      details: {
        contextComplete: true,
        contextSources: {
          environment: 'agent_execution_history',
          scenarioPackageCode: 'agent_execution_history',
          domainCode: 'agent_execution_history',
        },
        missingContextKeys: [],
      },
    },
    {
      id: 'alert-runtime-2',
      alertType: 'threshold_breach',
      severity: 'critical',
      runId: 'run-runtime-2',
      metricCode: 'latency_p95',
      metricName: 'Billing Latency',
      thresholdLabel: '> 3s',
      observedValue: 4.25,
      thresholdValue: 3,
      domainCode: 'billing',
      agentName: 'billing-agent',
      agentLevel: 'L3',
      environment: null,
      scenarioPackageCode: 'billing_flow',
      escalationStage: 'L2',
      escalationStepTitle: 'Engineering lead',
      responsible: null,
      status: 'active',
      confirmationRequired: false,
      hardGate: true,
      slaRisk: 'breached',
      repeatCount: 1,
      ageSeconds: 420,
      triggeredAt: '2026-05-17T07:53:00.000Z',
      title: 'Latency alert',
      message: 'Environment was absent in runtime payload.',
      details: {
        contextComplete: false,
        contextSources: {
          environment: 'missing',
          scenarioPackageCode: 'agent_execution_history',
          domainCode: 'agent_execution_history',
        },
        missingContextKeys: ['environment'],
      },
    },
  ],
  escalationRoute: {
    chainId: 'chain-runtime',
    chainName: 'Runtime chain',
    steps: [
      { level: 1, stage: 'L1', title: 'QA owner', targetType: 'user', target: 'qa-owner', waitMinutes: 15, queuedAlerts: 1, state: 'active' },
      { level: 2, stage: 'L2', title: 'Engineering lead', targetType: 'role', target: 'eng-lead', waitMinutes: 30, queuedAlerts: 1, state: 'assigned' },
    ],
  },
  recentIncidents: [],
  autoCloseRules: [
    { code: 'auto-close-recovered', title: 'Close recovered alerts', description: 'Close when metric returns to normal.', enabled: true },
  ],
  deduplication: {
    keyPattern: 'metric|agent|environment|package',
    window: '15m',
    similarityThresholdPercent: 80,
    action: 'group',
  },
  trend: [
    { bucketStart: '2026-05-17T07:45:00.000Z', label: '07:45', info: 0, warning: 1, critical: 1, hardGate: 1, total: 2 },
  ],
  domainDistribution: [
    { domainCode: 'customer_support', domainName: 'Customer Support', color: 'hsl(var(--info))', count: 1, percent: 50 },
    { domainCode: 'billing', domainName: 'billing', color: 'hsl(var(--destructive))', count: 1, percent: 50 },
  ],
  recentAcknowledgements: [],
  operationalMetrics: {
    mttaSeconds: 60,
    mttrSeconds: 180,
    repeatRatePercent: 25,
    autoCloseRatioPercent: 10,
    totalObservations: 2,
    topNoisyAgents: [{ code: 'support-agent', label: 'support-agent', count: 1, percent: 50 }],
    topNoisyDomains: [{ code: 'customer_support', label: 'Customer Support', count: 1, percent: 50 }],
    topNoisyMetrics: [{ code: 'hallucination_risk', label: 'Runtime Hallucination Risk', count: 1, percent: 50 }],
  },
  filters: {
    severities: [
      { value: 'warning', label: 'warning', count: 1 },
      { value: 'critical', label: 'critical', count: 1 },
    ],
    statuses: [{ value: 'active', label: 'active', count: 2 }],
    domains: [
      { value: 'customer_support', label: 'Customer Support', count: 1 },
      { value: 'billing', label: 'billing', count: 1 },
    ],
    agents: [
      { value: 'support-agent', label: 'support-agent', count: 1 },
      { value: 'billing-agent', label: 'billing-agent', count: 1 },
    ],
    environments: [{ value: 'staging', label: 'staging', count: 1 }],
    scenarioPackages: [
      { value: 'refund_flow', label: 'Refund Runtime Pack', count: 1 },
      { value: 'billing_flow', label: 'billing_flow', count: 1 },
    ],
    escalationStages: [
      { value: 'L1', label: 'L1', count: 1 },
      { value: 'L2', label: 'L2', count: 1 },
    ],
    responsibles: [{ value: 'qa-owner', label: 'qa-owner', count: 1 }],
  },
  pageMeta: {
    offset: 0,
    limit: 25,
    total: 2,
    hasMore: false,
  },
};

const setupHooks = () => {
  vi.mocked(useEvaluationAlertsDashboard).mockReturnValue({
    data: dashboard,
    isLoading: false,
    isFetching: false,
    isError: false,
    refetch: vi.fn(),
  } as unknown as ReturnType<typeof useEvaluationAlertsDashboard>);
  vi.mocked(useAcknowledgeAlert).mockReturnValue(mutation() as unknown as ReturnType<typeof useAcknowledgeAlert>);
  vi.mocked(useResolveAlert).mockReturnValue(mutation() as unknown as ReturnType<typeof useResolveAlert>);
  vi.mocked(useAssignAlert).mockReturnValue(mutation() as unknown as ReturnType<typeof useAssignAlert>);
  vi.mocked(useSnoozeAlert).mockReturnValue(mutation() as unknown as ReturnType<typeof useSnoozeAlert>);
  vi.mocked(useCommentAlert).mockReturnValue(mutation() as unknown as ReturnType<typeof useCommentAlert>);
  vi.mocked(useCreateEvaluationAlertIncident).mockReturnValue(mutation() as unknown as ReturnType<typeof useCreateEvaluationAlertIncident>);
};

describe('EvaluationAlertsDashboardPage', () => {
  afterEach(() => {
    cleanup();
    localStorage.clear();
    window.history.replaceState(null, '', '/');
    vi.clearAllMocks();
  });

  it('renders runtime alert context without defaulting absent environment to production', () => {
    setupHooks();

    render(<EvaluationAlertsDashboardPage />);

    const refundRow = screen.getByText('Runtime Hallucination Risk').closest('[role="row"]');
    expect(refundRow).not.toBeNull();
    expect(refundRow?.textContent).toContain('Customer Support');
    expect(refundRow?.textContent).not.toMatch(/· prod ·/i);
    expect(refundRow?.textContent).toContain('Refund Runtime Pack');

    const billingRow = screen.getByText('Billing Latency').closest('[role="row"]');
    expect(billingRow).not.toBeNull();
    expect(billingRow?.textContent).toContain('billing');
    expect(billingRow?.textContent).toContain('Не указано');
    expect(billingRow?.textContent).toContain('billing_flow');
  });

  it('passes environment and scenario package filters into the dashboard query', async () => {
    setupHooks();

    render(<EvaluationAlertsDashboardPage />);
    const environmentSelect = screen.getByRole('combobox', { name: 'Среда' });
    const scenarioPackageSelect = screen.getByRole('combobox', { name: 'Пак сценариев' });

    fireEvent.change(environmentSelect, { target: { value: 'staging' } });
    await waitFor(() => {
      expect(useEvaluationAlertsDashboard).toHaveBeenLastCalledWith(expect.objectContaining({
        environment: 'staging',
        offset: 0,
      }));
    });

    fireEvent.change(scenarioPackageSelect, { target: { value: 'refund_flow' } });
    await waitFor(() => {
      expect(useEvaluationAlertsDashboard).toHaveBeenLastCalledWith(expect.objectContaining({
        environment: 'staging',
        scenarioPackageCode: 'refund_flow',
        offset: 0,
      }));
    });
    expect(window.location.search).toContain('environment=staging');
    expect(window.location.search).toContain('scenarioPackageCode=refund_flow');
  });

  it('hydrates filters from URL and renders context provenance in alert details', () => {
    window.history.replaceState(null, '', '/agentops/evaluation-alerts?environment=staging&scenarioPackageCode=refund_flow');
    setupHooks();

    render(<EvaluationAlertsDashboardPage />);

    expect(useEvaluationAlertsDashboard).toHaveBeenCalledWith(expect.objectContaining({
      environment: 'staging',
      scenarioPackageCode: 'refund_flow',
    }));

    const refundRow = screen.getByText('Runtime Hallucination Risk').closest('[role="row"]');
    expect(refundRow).not.toBeNull();
    fireEvent.click(within(refundRow as HTMLElement).getByRole('button', { name: 'Открыть' }));

    expect(screen.getByText('Контекст запуска')).toBeTruthy();
    expect(screen.getByText('Полный')).toBeTruthy();
    expect(screen.getAllByText('История выполнения агента').length).toBeGreaterThanOrEqual(3);
  });

  it('opens the exact alert addressed by an AgentOps scorecard deep link', async () => {
    window.history.replaceState(
      null,
      '',
      '/agentops/evaluation-alerts?period=24h&projectId=project-42'
        + '&pushRunId=run-42&alertId=alert-runtime-2',
    );
    setupHooks();

    render(<EvaluationAlertsDashboardPage />);

    expect(useEvaluationAlertsDashboard).toHaveBeenCalledWith(
      expect.objectContaining({
        period: '24h',
        projectId: 'project-42',
      }),
    );
    const linkedRow = document.querySelector(
      '[data-event-id="alert-runtime-2"]',
    );
    expect(linkedRow).not.toBeNull();
    await waitFor(() => {
      expect(screen.getByRole('dialog', {
        name: 'Детали оповещения Billing Latency',
      })).toBeTruthy();
    });
    expect(window.location.search).toContain('alertId=alert-runtime-2');
    expect(window.location.search).toContain('projectId=project-42');
    expect(window.location.search).toContain('pushRunId=run-42');
  });
});
