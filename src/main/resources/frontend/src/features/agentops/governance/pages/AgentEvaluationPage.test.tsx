import { cleanup, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { DEFAULT_USER_PROFILE, useUserStore } from '../../../../state/useUserStore';
import { useAgentMetricsDashboard, useEvaluationModels, useSupportQuality, useStartAgentMetricsEvaluationRuns } from '../hooks/useAgentOpsGovernanceQueries';
import styles from '../styles/AgentOpsGovernance.module.css';
import { AgentEvaluationPage } from './AgentEvaluationPage';

vi.mock('../hooks/useAgentOpsGovernanceQueries', () => ({
  useAgentMetricsDashboard: vi.fn(),
  useEvaluationModels: vi.fn(),
  useSupportQuality: vi.fn(),
  useStartAgentMetricsEvaluationRuns: vi.fn(),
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
      modelName: 'gpt-4.1',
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
  const mutateAsync = vi.fn().mockResolvedValue({
    requestedAgents: 1,
    createdRuns: 1,
    skippedAgents: 0,
    failedAgents: 0,
    items: [{ agentName: 'support-agent', agentLevel: 'L3', status: 'created' }],
  });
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
  vi.mocked(useSupportQuality).mockReturnValue({
    data: {
      headerMeta: {
        generatedAt: '2026-04-24T10:00:00.000Z',
        environment: 'stage',
      },
      scenarioPackages: [
        {
          id: 'package-1',
          code: 'billing_error',
          name: 'Ошибка оплаты',
          scenarioCount: 3,
          active: true,
        },
      ],
      activePackageCode: 'billing_error',
      metrics: [],
      recommendations: [],
      contributionBreakdown: {
        total: 0,
        positive: [],
        negative: [],
        all: [],
      },
    },
    isLoading: false,
    isFetching: false,
    error: null,
  } as unknown as ReturnType<typeof useSupportQuality>);
  vi.mocked(useStartAgentMetricsEvaluationRuns).mockReturnValue({
    mutateAsync,
    isPending: false,
  } as unknown as ReturnType<typeof useStartAgentMetricsEvaluationRuns>);
  return { mutateAsync };
};

describe('Пользовательские сценарии страницы метрик агентов', () => {
  beforeEach(() => useUserStore.setState({
    user: DEFAULT_USER_PROFILE,
    status: 'authenticated',
    isAuthenticated: true,
  }));

  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('отображает dashboard метрик агентов из конечной точки чтения', () => {
    setupHooks();

    render(<AgentEvaluationPage />);

    expect(screen.getByRole('heading', { name: 'Метрики агентов' })).toBeTruthy();
    expect(screen.getAllByText('Итоговый балл').length).toBeGreaterThan(0);
    expect(screen.getByText('support-agent')).toBeTruthy();
    expect(vi.mocked(useAgentMetricsDashboard).mock.calls[0][0]).toEqual(
      expect.objectContaining({
        offset: 0,
        limit: 50,
      })
    );
  });

  it('не накладывает legacy-рамку поверх Fluent Select', () => {
    setupHooks();

    render(<AgentEvaluationPage />);

    for (const name of ['Модель', 'Пакет сценариев', 'Вердикт', 'Уровень', 'Сортировка', 'Направление']) {
      const select = screen.getByLabelText(name);
      const fluentRoot = select.closest('.fui-Select');

      expect(select.classList.contains('fui-Select__select')).toBe(true);
      expect(fluentRoot).not.toBeNull();
      expect(fluentRoot?.classList.contains(styles.select)).toBe(false);
    }
  });

  it('передает изменения фильтров в запрос dashboard и сбрасывает пагинацию', async () => {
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

  it('помечает некорректный период и не передает параметры периода', async () => {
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
    expect(screen.getAllByText('Дата окончания не может быть раньше начала').length).toBeGreaterThan(0);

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

  it('запускает оценку с фильтрами dashboard, когда выбран агент', async () => {
    const { mutateAsync } = setupHooks();
    const user = userEvent.setup();

    render(<AgentEvaluationPage />);

    await user.type(screen.getByLabelText('Агент'), 'support-agent');
    await user.selectOptions(screen.getByLabelText('Уровень'), 'L3');
    await user.click(screen.getByRole('button', { name: 'Запустить оценку' }));

    await waitFor(() => {
      expect(mutateAsync).toHaveBeenCalledWith(
        expect.objectContaining({
          packageCode: 'billing_error',
          environment: 'stage',
          agentName: 'support-agent',
          agentLevel: 'L3',
          start: expect.any(String),
          end: expect.any(String),
          sortBy: 'lastRunAt',
          sortDirection: 'desc',
          limit: 50,
        })
      );
      expect(mutateAsync.mock.calls[0][0]).not.toHaveProperty('periodStart');
      expect(mutateAsync.mock.calls[0][0]).not.toHaveProperty('periodEnd');
      expect(mutateAsync.mock.calls[0][0]).not.toHaveProperty('language');
      expect(mutateAsync.mock.calls[0][0]).not.toHaveProperty('modelName');
      expect(mutateAsync.mock.calls[0][0]).not.toHaveProperty('temperature');
      expect(mutateAsync.mock.calls[0][0]).toEqual(expect.objectContaining({ createdBy: expect.any(String) }));
    });
  });

  it('передает явное имя модели запуска вместо подстановки имени агента', async () => {
    const { mutateAsync } = setupHooks();
    const user = userEvent.setup();

    render(<AgentEvaluationPage />);

    await user.type(screen.getByLabelText('Агент'), 'support-agent');
    await user.type(screen.getByLabelText('Модель агента'), 'gpt-4.1');
    await user.click(screen.getByRole('button', { name: 'Запустить оценку' }));

    await waitFor(() => {
      expect(mutateAsync).toHaveBeenCalledWith(
        expect.objectContaining({
          agentName: 'support-agent',
          modelName: 'gpt-4.1',
        })
      );
    });
  });

  it('запускает массовую оценку из контекста dashboard без обязательного выбора агента', async () => {
    const { mutateAsync } = setupHooks();
    const user = userEvent.setup();

    render(<AgentEvaluationPage />);

    await user.selectOptions(screen.getByLabelText('Уровень'), 'L3');
    await user.click(screen.getByRole('button', { name: 'Запустить оценку' }));

    await waitFor(() => {
      expect(mutateAsync).toHaveBeenCalledWith(
        expect.objectContaining({
          packageCode: 'billing_error',
          environment: 'stage',
          agentLevel: 'L3',
          start: expect.any(String),
          end: expect.any(String),
        })
      );
      expect(mutateAsync.mock.calls[0][0]).not.toHaveProperty('agentName');
      expect(mutateAsync.mock.calls[0][0]).not.toHaveProperty('modelName');
      expect(mutateAsync.mock.calls[0][0]).toEqual(expect.objectContaining({ createdBy: expect.any(String) }));
    });
  });
});
