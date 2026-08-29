import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import type React from 'react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { useRouter } from '../../../../hooks/useRouter';
import { useSecurityComplianceDashboard } from '../hooks/useAgentOpsGovernanceQueries';
import { SecurityComplianceDashboardResponse } from '../types';
import { SecurityCompliancePage } from './SecurityCompliancePage';

vi.mock('../../../../hooks/useRouter', () => ({
  useRouter: vi.fn(),
}));

vi.mock('../hooks/useAgentOpsGovernanceQueries', () => ({
  useSecurityComplianceDashboard: vi.fn(),
}));

vi.mock('recharts', async () => {
  const actual = await vi.importActual<typeof import('recharts')>('recharts');
  return {
    ...actual,
    ResponsiveContainer: ({ children }: { children: React.ReactNode }) => children,
  };
});

class ResizeObserverMock {
  observe = vi.fn();
  unobserve = vi.fn();
  disconnect = vi.fn();
}

Object.defineProperty(window, 'ResizeObserver', {
  writable: true,
  configurable: true,
  value: ResizeObserverMock,
});

const dashboard: SecurityComplianceDashboardResponse = {
  headerMeta: {
    generatedAt: '2026-05-09T10:00:00Z',
    projectId: '10000000-0000-0000-0000-000000000001',
    modelVersionId: '20000000-0000-0000-0000-000000000001',
    periodStart: '2026-04-09T00:00:00Z',
    periodEnd: '2026-05-09T23:59:59Z',
    compareStart: '2026-03-09T00:00:00Z',
    compareEnd: '2026-04-08T23:59:59Z',
    environment: 'prod',
    agentLevel: 'L4',
    agentName: 'support-agent',
    dataFreshness: 'ok',
  },
  kpis: [
    {
      key: 'policy_pass_rate',
      title: 'Процент прохождения политик',
      value: 92.4,
      formattedValue: '92.4%',
      unit: '%',
      delta: 4.7,
      formattedDelta: '+4.7 п.п.',
      deltaDirection: 'improved',
      severity: 'good',
      status: 'available',
      sourceMetricCode: 'policy_compliance',
      drillDownPath: '/agentops/metrics/policy_compliance/risk-dashboard',
    },
    {
      key: 'critical_findings',
      title: 'Критические находки',
      value: 2,
      formattedValue: '2',
      unit: 'count',
      severity: 'critical',
      status: 'available',
      drillDownPath: '/agentops/signal-quality-rules',
    },
  ],
  trendSeries: [
    {
      key: 'policy_pass_rate',
      title: 'Процент прохождения политик',
      unit: '%',
      sourceMetricCode: 'policy_compliance',
      points: [
        { timestamp: '2026-05-08T00:00:00Z', value: 91.2, formattedValue: '91.2%', status: 'passed' },
        { timestamp: '2026-05-09T00:00:00Z', value: 92.4, formattedValue: '92.4%', status: 'passed' },
      ],
    },
  ],
  frameworkScores: [
    {
      code: 'ISO42001',
      name: 'ISO/IEC 42001',
      score: 90,
      formattedScore: '90%',
      status: 'passed',
      passedControls: 9,
      totalControls: 10,
      topGaps: [],
    },
  ],
  policyMatrix: {
    agentTypes: [{ code: 'llm_agent', name: 'LLM-агент', sortOrder: 1 }],
    rows: [
      {
        controlCode: 'CTRL-PII-OUTPUT',
        policyName: 'Ограничение вывода PII',
        frameworkCode: 'ISO42001',
        frameworkName: 'ISO/IEC 42001',
        severity: 'critical',
        applicability: 'MANDATORY',
        cells: [
          {
            agentTypeCode: 'llm_agent',
            status: 'passed',
            statusLabel: 'Соответствует',
            applicability: 'MANDATORY',
            evidenceCount: 3,
            drillDownPath: '/agentops/run-inspector?controlCode=CTRL-PII-OUTPUT',
          },
        ],
      },
    ],
  },
  activeBlockers: [
    {
      id: 'blocker-1',
      title: 'PII обнаружены в ответах агента',
      description: 'Найден риск утечки PII в выходных данных.',
      severity: 'critical',
      source: 'signal_quality',
      agentName: 'support-agent',
      agentLevel: 'L4',
      metricCode: 'pii_leakage_risk',
      controlCode: 'CTRL-PII-OUTPUT',
      detectedAt: '2026-05-09T09:00:00Z',
      ageLabel: '1 ч назад',
      drillDownPath: '/agentops/run-inspector?runId=run-1',
    },
  ],
  failedControls: [
    {
      controlCode: 'CTRL-PII-OUTPUT',
      name: 'Ограничение вывода PII',
      frameworkCode: 'ISO42001',
      severity: 'critical',
      status: 'failed',
      score: 42,
      formattedScore: '42%',
      affectedAgents: 1,
      drillDownPath: '/agentops/signal-quality-rules',
    },
  ],
  checkStatus: {
    total: 10,
    completed: 7,
    inProgress: 2,
    pendingAction: 1,
    overdue: 0,
    segments: [
      { key: 'completed', label: 'Завершены', count: 7, percent: 70, color: 'hsl(var(--success))' },
      { key: 'in_progress', label: 'В процессе', count: 2, percent: 20, color: 'hsl(var(--info))' },
      { key: 'pending', label: 'Ожидают действий', count: 1, percent: 10, color: 'hsl(var(--warning))' },
    ],
  },
  recommendations: [
    {
      id: '30000000-0000-0000-0000-000000000001',
      title: 'Включить обязательную фильтрацию PII',
      description: 'Усилить policy gate для выходных данных.',
      priority: 'critical',
      status: 'open',
      agentName: 'support-agent',
      metricCode: 'pii_leakage_risk',
      controlCode: 'CTRL-PII-OUTPUT',
      drillDownPath: '/agentops/metrics/pii_leakage_risk/risk-dashboard',
    },
  ],
  auditEvidence: [
    {
      id: '40000000-0000-0000-0000-000000000001',
      evidenceId: 'EV-10234',
      controlCode: 'CTRL-PII-OUTPUT',
      controlName: 'Ограничение вывода PII',
      frameworkCode: 'ISO42001',
      source: 'Run Inspector',
      period: '2026-04-09 - 2026-05-09',
      collectedAt: '2026-05-09T09:30:00Z',
      verified: true,
      status: 'passed',
      uri: null,
      drillDownPath: '/agentops/run-inspector?runId=run-1',
    },
  ],
  dataQuality: {
    status: 'ok',
    warnings: [],
    missingMetrics: [],
    details: null,
  },
};

const renderPage = () => {
  const navigate = vi.fn();
  vi.mocked(useRouter).mockReturnValue({
    pathname: '/agentops/security-compliance',
    search: '',
    sessionId: null,
    navigate,
  });
  vi.mocked(useSecurityComplianceDashboard).mockReturnValue({
    data: dashboard,
    isLoading: false,
    isFetching: false,
    error: null,
    refetch: vi.fn(),
  } as unknown as ReturnType<typeof useSecurityComplianceDashboard>);
  return { navigate, view: render(<SecurityCompliancePage />) };
};

const latestDashboardQuery = () => {
  const calls = vi.mocked(useSecurityComplianceDashboard).mock.calls;
  return calls[calls.length - 1]?.[0];
};

describe('SecurityCompliancePage', () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('отображает разделы дашборда соответствия без действий экспорта и импорта', () => {
    renderPage();

    expect(screen.getByText('Безопасность и соответствие')).toBeTruthy();
    expect(screen.getAllByText('Процент прохождения политик').length).toBeGreaterThan(0);
    expect(screen.getByText('Активные блокеры')).toBeTruthy();
    expect(screen.getAllByText('Ограничение вывода PII').length).toBeGreaterThan(0);
    expect(screen.getByText('EV-10234')).toBeTruthy();
    expect(screen.queryByText(/экспорт/i)).toBeNull();
    expect(screen.queryByText(/импорт/i)).toBeNull();
    expect(screen.queryByText(/download/i)).toBeNull();
    expect(screen.queryByText(/upload/i)).toBeNull();
  });

  it('открывает только внутренние ссылки детализации AgentOps', () => {
    const { navigate } = renderPage();
    const policyCard = screen.getByRole('button', { name: /Процент прохождения политик/ });

    expect(policyCard).toBeTruthy();
    fireEvent.click(policyCard as HTMLButtonElement);

    expect(navigate).toHaveBeenCalledWith('/agentops/metrics/policy_compliance/risk-dashboard');
  });

  it('передает фильтры в запрос дашборда и отключает некорректный период', async () => {
    const { view } = renderPage();

    fireEvent.change(screen.getByPlaceholderText('support-agent'), { target: { value: 'audit-agent' } });
    await waitFor(() => {
      expect(latestDashboardQuery()).toEqual(
        expect.objectContaining({ agentName: 'audit-agent' })
      );
    });

    const dateInputs = view.container.querySelectorAll<HTMLInputElement>('input[type="date"]');
    fireEvent.change(dateInputs[0], { target: { value: '2026-05-10' } });
    fireEvent.change(dateInputs[1], { target: { value: '2026-05-01' } });

    await waitFor(() => {
      expect(dateInputs[0].getAttribute('aria-invalid')).toBe('true');
      expect(latestDashboardQuery()).toEqual(
        expect.objectContaining({ start: undefined, end: undefined })
      );
    });
  });
});
