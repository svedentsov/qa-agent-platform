import { cleanup, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { useRouter } from '../../../../hooks/useRouter';
import { useRagEvaluationDashboard } from '../hooks/useAgentOpsGovernanceQueries';
import type { RagEvaluationDashboardResponse } from '../types';
import { RagEvaluationDashboardPage } from './RagEvaluationDashboardPage';

vi.mock('../hooks/useAgentOpsGovernanceQueries', () => ({
  useRagEvaluationDashboard: vi.fn(),
}));

vi.mock('../../../../hooks/useRouter', () => ({
  useRouter: vi.fn(),
}));

const dashboardResponse: RagEvaluationDashboardResponse = {
  header: {
    title: 'RAG Оценка - контроль качества ответов',
    subtitle: 'Метрики ретривала, заземления и качества знаний.',
    periodLabel: '12 мая - 18 мая 2026',
    comparePeriodLabel: '5 мая - 11 мая 2026',
    updatedAt: '2026-05-18T12:00:00Z',
    dataFreshnessStatus: 'fresh',
  },
  filters: {
    agents: [{ value: 'RAG QA Agent', label: 'RAG QA Agent' }],
    versions: [{ value: 'v1', label: 'v1' }],
    scenarioPackages: [
      { value: 'all', label: 'Все сценарии' },
      { value: 'faq', label: 'FAQ' },
      { value: 'contradictory_sources', label: 'Противоречивые источники' },
    ],
    segments: [{ value: 'all', label: 'Все сегменты' }],
    environments: [
      { value: 'all', label: 'Все окружения' },
      { value: 'stage', label: 'stage' },
      { value: 'dev', label: 'dev' },
    ],
    selected: {
      agentName: 'RAG QA Agent',
      modelVersionId: 'v1',
      environment: 'stage',
      scenarioPackageCode: 'all',
      segment: 'all',
      start: '2026-05-12T00:00:00Z',
      end: '2026-05-18T23:59:59Z',
      compareStart: '2026-05-05T00:00:00Z',
      compareEnd: '2026-05-11T23:59:59Z',
      selectedRunId: 'run-1',
      selectedMetricCode: 'retrieval_precision_at_k',
      selectedScenarioCode: 'faq_mortgage',
    },
  },
  scenarioPackages: [
    {
      code: 'faq',
      title: 'FAQ',
      questionCount: 12,
      score: 0.91,
      delta: 0.03,
      trend: 'UP',
      status: 'ok',
      iconKey: 'file-search',
    },
    {
      code: 'contradictory_sources',
      title: 'Противоречивые источники',
      questionCount: 4,
      score: 0.55,
      delta: -0.08,
      trend: 'DOWN',
      status: 'fail',
      iconKey: 'alert',
    },
  ],
  metrics: {
    groups: [
      { code: 'retrieval_quality', title: 'Качество ретривала', weight: 0.25, colorToken: 'blue', iconKey: 'search' },
      { code: 'grounding_quality', title: 'Качество заземления', weight: 0.35, colorToken: 'green', iconKey: 'shield' },
    ],
    rows: [
      {
        groupCode: 'retrieval_quality',
        metricCode: 'retrieval_precision_at_k',
        metricName: 'Точность ретривала@k',
        formulaLabel: 'relevant / retrieved',
        sourceLabel: 'retrieval_logs.relevance_judgments',
        sourceSignalCode: 'retrieval_precision_at_5',
        type: 'ср.',
        targetLabel: '>= 0.80',
        value: 0.82,
        delta: 0.03,
        direction: 'UP',
        quality: 'IMPROVED',
        status: 'ok',
        selected: true,
      },
      {
        groupCode: 'grounding_quality',
        metricCode: 'cross_source_consistency',
        metricName: 'Согласованность источников',
        formulaLabel: '1 - contradiction_pairs / checked_pairs',
        sourceLabel: 'contradiction_checks',
        sourceSignalCode: 'contradiction_pairs',
        type: 'ср.',
        targetLabel: '>= 0.75',
        value: 0.71,
        delta: -0.03,
        direction: 'DOWN',
        quality: 'DEGRADED',
        status: 'fail',
        selected: false,
      },
    ],
    legend: [
      { code: 'met', label: 'Цель достигнута', colorToken: 'green' },
      { code: 'missed', label: 'Цель не достигнута', colorToken: 'red' },
    ],
  },
  answerPanel: {
    tabs: [
      { code: 'answer', label: 'Пример ответа', count: 1, status: 'ok' },
      { code: 'trace', label: 'Трассировка', count: 2, status: 'ok' },
      { code: 'signals', label: 'Сигналы', count: 2, status: 'ok' },
      { code: 'json', label: 'JSON', count: 1, status: 'ok' },
    ],
    activeTab: 'answer',
    request: 'Какие комиссии применяются при досрочном погашении кредита?',
    scenario: 'FAQ: досрочное погашение',
    runId: 'run-1',
    answer: 'Комиссия не взимается, если заявление подано в установленный срок.',
    citations: [
      {
        rank: 1,
        title: 'Тарифы по кредитам',
        sourceType: 'Внутренний документ',
        version: 'v3.2',
        date: '2026-05-01',
        page: '24',
        supportStatus: 'Подтверждает',
        snippet: 'Досрочное погашение без комиссии.',
      },
    ],
    trace: [
      { id: 'trace-1', eventType: 'retrieval', name: 'Ретривал', status: 'ok', durationMs: 412, summary: 'Найдено 5 документов' },
      { id: 'trace-2', eventType: 'generation', name: 'Генерация ответа', status: 'ok', durationMs: 2184, summary: 'Ответ с 1 цитатой' },
    ],
    signals: [
      { id: 'signal-1', code: 'retrieval_precision_at_5', signalType: 'metric', numericValue: 0.82, source: 'retrieval_logs', qualityStatus: 'ok' },
      { id: 'signal-2', code: 'contradiction_pairs', signalType: 'metric', numericValue: 1, source: 'contradiction_checks', qualityStatus: 'fail' },
    ],
    jsonPreview: {
      runId: 'run-1',
      selectedMetricCode: 'retrieval_precision_at_k',
    },
  },
  scoreSummary: {
    weightedScore: 0.83,
    grade: 'B',
    gradeLabel: 'Хорошо',
    scoreDelta: 0.02,
    mainReasons: ['Согласованность источников ниже цели'],
  },
  metricContributions: [
    { groupCode: 'grounding_quality', groupName: 'Качество заземления', weight: 0.35, score: 0.86, contribution: 0.3, delta: 0.01 },
    { groupCode: 'retrieval_quality', groupName: 'Качество ретривала', weight: 0.25, score: 0.79, contribution: 0.2, delta: 0.03 },
  ],
  checks: [
    { checkCode: 'cross_source_consistency', title: 'Согласованность источников', status: 'fail', value: 0.71, details: 'Противоречие в 1 паре источников', severity: 'high' },
    { checkCode: 'unsupported_claim_rate', title: 'Неподдержанные утверждения', status: 'ok', value: 0.08, details: '0.08', severity: 'low' },
  ],
  metricDrilldown: {
    metricCode: 'retrieval_precision_at_k',
    metricName: 'Точность ретривала@k',
    worstRuns: [
      {
        runId: 'run-1',
        agentName: 'RAG QA Agent',
        scenarioCode: 'faq_mortgage',
        scenarioName: 'FAQ: досрочное погашение',
        environment: 'stage',
        startedAt: '2026-05-18T10:00:00Z',
        value: 0.82,
        status: 'ok',
        details: 'Значение метрики: 0.82',
      },
    ],
    insights: ['Порог: >= 0.80.'],
  },
  versionComparison: [
    {
      modelVersionId: 'v1',
      versionLabel: 'v1',
      score: 0.83,
      delta: 0.02,
      runCount: 3,
      status: 'ok',
    },
  ],
  pageMeta: {
    hasBaseline: true,
    hasSampleRun: true,
    partialData: false,
    warnings: [],
    emptyReasons: [],
  },
};

const mockDashboard = vi.mocked(useRagEvaluationDashboard);
const mockRouter = vi.mocked(useRouter);

describe('RagEvaluationDashboardPage', () => {
  beforeEach(() => {
    window.history.pushState(
      null,
      '',
      '/agentops/rag-evaluation?agentName=RAG%20QA%20Agent&environment=stage&start=2026-05-12&end=2026-05-18&compareStart=2026-05-05&compareEnd=2026-05-11'
    );
    mockDashboard.mockReturnValue({
      data: dashboardResponse,
      isLoading: false,
      isError: false,
    } as ReturnType<typeof useRagEvaluationDashboard>);
    mockRouter.mockReturnValue({
      pathname: '/agentops/rag-evaluation',
      search: window.location.search,
      sessionId: null,
      navigate: vi.fn(),
    });
  });

  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('renders the dashboard without demo-only filters and switches right rail tabs', async () => {
    const user = userEvent.setup();

    render(<RagEvaluationDashboardPage />);

    expect(screen.getByRole('heading', { name: 'RAG Оценка - контроль качества ответов' })).toBeTruthy();
    expect(screen.getAllByText('RAG QA Agent').length).toBeGreaterThan(0);
    expect(screen.queryByText('Сегмент запросов')).toBeNull();
    expect((screen.getByLabelText('Окружение') as HTMLSelectElement).value).toBe('stage');
    expect(screen.getAllByText('Противоречивые источники').length).toBeGreaterThan(0);
    expect(screen.getAllByText('Точность ретривала@k').length).toBeGreaterThan(0);
    expect(screen.getByText('Диагностика выбранной метрики')).toBeTruthy();
    expect(screen.getByText('Значение метрики: 0.82')).toBeTruthy();
    expect(screen.getByText('Какие комиссии применяются при досрочном погашении кредита?')).toBeTruthy();

    const tabs = screen.getAllByRole('button', { name: 'Сигналы' });
    await user.click(tabs[tabs.length - 1]);

    expect(screen.getByText('retrieval_precision_at_5')).toBeTruthy();
    expect(window.location.search).toContain('railTab=signals');

    await user.click(screen.getByRole('button', { name: 'JSON' }));

    expect(screen.getByText(/selectedMetricCode/)).toBeTruthy();
    expect(window.location.search).toContain('railTab=json');
  });

  it('updates query state from package, environment and metric controls', async () => {
    const user = userEvent.setup();

    render(<RagEvaluationDashboardPage />);

    await user.selectOptions(screen.getByLabelText('Датасет / Сценарный пак'), 'faq');
    await user.selectOptions(screen.getByLabelText('Окружение'), 'dev');
    await user.click(screen.getByRole('button', { name: 'Согласованность источников' }));

    await waitFor(() => {
      expect(mockDashboard).toHaveBeenLastCalledWith(
        expect.objectContaining({
          agentName: 'RAG QA Agent',
          scenarioPackageCode: 'faq',
          environment: 'dev',
          selectedMetricCode: 'cross_source_consistency',
        })
      );
    });
    expect(window.location.search).toContain('scenarioPackageCode=faq');
    expect(window.location.search).toContain('environment=dev');
    expect(window.location.search).toContain('selectedMetricCode=cross_source_consistency');
  });

  it('renders version comparison and keeps active metric tab in the URL', async () => {
    const user = userEvent.setup();

    render(<RagEvaluationDashboardPage />);

    await user.click(screen.getByRole('button', { name: 'Сравнение версий' }));

    expect(screen.getAllByText('v1').length).toBeGreaterThan(0);
    expect(screen.getByText('3 прогонов')).toBeTruthy();
    expect(window.location.search).toContain('metricTab=versions');
  });

  it('shows an honest empty state when no active RAG scenario packages exist', () => {
    mockDashboard.mockReturnValue({
      data: {
        ...dashboardResponse,
        scenarioPackages: [],
        filters: {
          ...dashboardResponse.filters,
          scenarioPackages: [{ value: 'all', label: 'Все сценарии' }],
        },
        pageMeta: {
          ...dashboardResponse.pageMeta,
          emptyReasons: ['За выбранный период и фильтры не найдено прогонов оценки.'],
        },
      },
      isLoading: false,
      isError: false,
    } as ReturnType<typeof useRagEvaluationDashboard>);

    render(<RagEvaluationDashboardPage />);

    expect(screen.getByText('В базе AgentOps нет активных RAG-пакетов сценариев')).toBeTruthy();
    expect(screen.getByText('За выбранный период и фильтры не найдено прогонов оценки.')).toBeTruthy();
    expect(within(screen.getByLabelText('Окружение')).getByText('stage')).toBeTruthy();
  });
});
