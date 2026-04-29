import { cleanup, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { useAgentMetricsDashboard, useEvaluationModels } from '../hooks/useAgentOpsGovernanceQueries';
import { AgentEvaluationPage } from './AgentEvaluationPage';

vi.mock('../hooks/useAgentOpsGovernanceQueries', () => ({
  useAgentMetricsDashboard: vi.fn(),
  useEvaluationModels: vi.fn(),
}));

const dashboard = {
  headerMeta: {
    generatedAt: '2026-04-24T10:00:00.000Z',
    baselineFound: true,
    dataFreshness: 'scorecard_runtime',
  },
  kpis: [
    {
      key: 'overall_score',
      title: 'Итоговый балл',
      value: 82.4,
      formattedValue: '82.4',
      delta: -3.1,
      deltaDirection: 'degraded',
      severity: 'warning',
    },
  ],
  levelSummaries: [
    {
      agentLevel: 'L3',
      score: 76,
      status: 'warning',
      successRate: 86,
      reliability: 90,
      safety: 97,
      p95LatencySec: 1.8,
      failures: 2,
      hardGateViolations: 0,
      agentCount: 3,
    },
  ],
  agents: [
    {
      scorecardId: 'score-1',
      projectId: 'project-1',
      agentName: 'support-agent',
      agentLevel: 'L3',
      score: 91.2,
      verdict: 'PASS',
      scoreTrend: [{ timestamp: '2026-04-24T10:00:00.000Z', value: 91.2 }],
      costUsd: 12.5,
      p95LatencySec: 2.3,
      failures: 0,
      hardGateViolation: false,
      lastRunId: 'run-1',
      lastRunAt: '2026-04-24T10:00:00.000Z',
      lastCalculatedAt: '2026-04-24T10:00:00.000Z',
    },
  ],
  topRisks: [],
  degradingMetrics: [],
  recommendedActions: [],
  hardGateSummary: {
    totalViolations: 0,
    delta: 0,
    violatingAgents: [],
    violatingMetrics: [],
    highestSeverity: 'none',
    items: [],
  },
  pageMeta: {
    offset: 0,
    limit: 50,
    returned: 1,
    total: 1,
    hasMore: false,
  },
};

const setupHooks = () => {
  vi.mocked(useEvaluationModels).mockReturnValue({
    data: [
      {
        id: 'model-1',
        name: 'Enterprise Default',
        status: 'PUBLISHED',
        publishedVersionId: 'version-1',
        createdAt: '2026-04-24T10:00:00.000Z',
        updatedAt: '2026-04-24T10:00:00.000Z',
      },
    ],
  } as ReturnType<typeof useEvaluationModels>);
  vi.mocked(useAgentMetricsDashboard).mockReturnValue({
    data: dashboard,
    isLoading: false,
    isFetching: false,
    error: null,
    refetch: vi.fn(),
  } as unknown as ReturnType<typeof useAgentMetricsDashboard>);
};

describe('AgentEvaluationPage user stories', () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('renders the agent metrics dashboard from the read endpoint', () => {
    setupHooks();

    render(<AgentEvaluationPage />);

    expect(screen.getByRole('heading', { name: 'Метрики агентов' })).toBeTruthy();
    expect(screen.getByText('Итоговый балл')).toBeTruthy();
    expect(screen.getByText('support-agent')).toBeTruthy();
    expect(vi.mocked(useAgentMetricsDashboard).mock.calls[0][0]).toEqual(
      expect.objectContaining({
        offset: 0,
        limit: 50,
      })
    );
  });

  it('sends filter changes to the dashboard query and resets pagination', async () => {
    setupHooks();
    const user = userEvent.setup();

    render(<AgentEvaluationPage />);

    await user.type(screen.getByLabelText('Агент'), 'support-agent');
    await user.selectOptions(screen.getByLabelText('Уровень'), 'L3');
    await user.selectOptions(screen.getByLabelText('Вердикт'), 'warn');
    await user.selectOptions(screen.getByLabelText('Модель'), 'version-1');

    await waitFor(() => {
      expect(vi.mocked(useAgentMetricsDashboard).mock.calls.at(-1)?.[0]).toEqual(
        expect.objectContaining({
          agentName: 'support-agent',
          agentLevel: 'L3',
          verdict: 'warn',
          modelVersionId: 'version-1',
          offset: 0,
        })
      );
    });
  });

  it('marks invalid date range and does not send period params', async () => {
    setupHooks();
    const user = userEvent.setup();

    const { container } = render(<AgentEvaluationPage />);
    const dateInputs = Array.from(container.querySelectorAll<HTMLInputElement>('input[type="date"]'));

    await user.clear(dateInputs[0]);
    await user.type(dateInputs[0], '2026-04-25');
    await user.clear(dateInputs[1]);
    await user.type(dateInputs[1], '2026-04-01');

    expect(dateInputs[0].getAttribute('aria-invalid')).toBe('true');
    expect(dateInputs[1].getAttribute('aria-invalid')).toBe('true');
    expect(screen.getAllByText('Дата окончания должна быть не раньше даты начала').length).toBeGreaterThan(0);

    await waitFor(() => {
      expect(vi.mocked(useAgentMetricsDashboard).mock.calls.at(-1)?.[0]).toEqual(
        expect.objectContaining({
          start: undefined,
          end: undefined,
          compareStart: undefined,
          compareEnd: undefined,
        })
      );
    });
  });
});
