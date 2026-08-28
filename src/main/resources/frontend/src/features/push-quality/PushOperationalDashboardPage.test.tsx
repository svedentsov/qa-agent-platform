import {
  cleanup,
  fireEvent,
  screen,
  waitFor,
  within,
} from '@testing-library/react';
import type React from 'react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { agentOpsGovernanceMetricRiskDashboardApi } from '../agentops/governance/api/agentOpsGovernanceMetricRiskDashboardApi';
import type { MetricRiskDashboardResponse } from '../agentops/governance/types';
import { useTestCasesStore } from '../tms/useTestCasesStore';
import * as pushApi from './api';
import { PushOperationalDashboardPage } from './PushOperationalDashboardPage';
import { renderPushQualityTest } from './pushQualityTestHarness';
import type {
  PushOperationalDashboardResponse,
  PushOperationalGroup,
} from './types';

vi.mock('./api', () => ({
  getPushOperationalDashboard: vi.fn(),
  listPushEvaluationProjects: vi.fn(),
}));

vi.mock('../agentops/governance/api/agentOpsGovernanceMetricRiskDashboardApi', () => ({
  agentOpsGovernanceMetricRiskDashboardApi: {
    getMetricRiskDashboard: vi.fn(),
  },
}));

vi.mock('recharts', async () => {
  const actual = await vi.importActual<typeof import('recharts')>('recharts');
  return {
    ...actual,
    ResponsiveContainer: ({ children }: { children: React.ReactNode }) => children,
  };
});

const projectId = '10000000-0000-0000-0000-000000000001';

const groups = (): PushOperationalGroup[] => {
  const populated: PushOperationalGroup = {
    groupKey: 'THROUGHPUT',
    label: 'Throughput',
    status: 'PARTIAL',
    observations: [
      {
        groupKey: 'THROUGHPUT',
        metricKey: 'runs_per_day',
        label: 'Runs per day',
        kind: 'TIME_SERIES',
        status: 'AVAILABLE',
        unit: 'runs',
        value: 2,
        numerator: null,
        denominator: null,
        bucketStart: '2026-07-28T12:00:00Z',
        category: null,
        reasonCode: null,
      },
      {
        groupKey: 'THROUGHPUT',
        metricKey: 'runs_per_day',
        label: 'Runs per day',
        kind: 'TIME_SERIES',
        status: 'AVAILABLE',
        unit: 'runs',
        value: 4,
        numerator: null,
        denominator: null,
        bucketStart: '2026-07-29T12:00:00Z',
        category: null,
        reasonCode: null,
      },
      {
        groupKey: 'THROUGHPUT',
        metricKey: 'runs_per_day',
        label: 'Runs per day',
        kind: 'TIME_SERIES',
        status: 'NOT_AVAILABLE',
        unit: 'runs',
        value: null,
        numerator: null,
        denominator: null,
        bucketStart: '2026-07-30T12:00:00Z',
        category: null,
        reasonCode: 'NO_SAMPLES',
      },
    ],
  };
  return [
    populated,
    ...Array.from({ length: 10 }, (_, index): PushOperationalGroup => ({
      groupKey: `group-${index + 2}`,
      label: `Group ${index + 2}`,
      status: 'EMPTY',
      observations: [],
    })),
  ];
};

const dashboardResponse = (
  overrides: Partial<PushOperationalDashboardResponse> = {},
): PushOperationalDashboardResponse => ({
  schemaVersion: 'push-project-operational-dashboard-v2',
  operationalCatalogVersion: 'push-ops-metrics-v1',
  rollupVersion: 'push-project-operational-rollup-v2',
  readModelVersion: 'push-project-operational-snapshot-v2',
  projectId,
  from: '2026-07-23T12:00:00Z',
  to: '2026-07-30T12:00:00Z',
  asOf: '2026-07-30T12:00:01Z',
  generatedAt: '2026-07-30T12:00:01Z',
  registeredGroupCount: 11,
  presentedGroupCount: 11,
  groups: groups(),
  ...overrides,
});

const metricRiskResponse = (
  overrides: Partial<MetricRiskDashboardResponse> = {},
): MetricRiskDashboardResponse => ({
  headerMeta: {
    generatedAt: '2026-07-30T12:00:01Z',
    metricCode: 'push_content_canonical_score',
    projectId,
    periodStart: '2026-07-23T12:00:00Z',
    periodEnd: '2026-07-30T12:00:00Z',
    compareStart: '2026-07-16T12:00:00Z',
    compareEnd: '2026-07-23T12:00:00Z',
    granularity: '1d',
  },
  summary: {
    metricCode: 'push_content_canonical_score',
    metricName: 'Канонический балл push-контента',
    currentValue: 72.4,
    formattedValue: '72,4',
    baselineValue: 70.1,
    delta: 2.3,
    formattedDelta: '+2,3',
    status: 'warning',
  },
  thresholds: {
    target: 80,
    warning: 60,
    critical: 40,
    unit: 'score',
    direction: 'higher_is_better',
  },
  trend: [
    {
      timestamp: '2026-07-23T00:00:00Z',
      value: 68.2,
      formattedValue: '68,2',
      movingAverageValue: 68.2,
      formattedMovingAverageValue: '68,2',
      sampleCount: 4,
    },
    {
      timestamp: '2026-07-30T00:00:00Z',
      value: 72.4,
      formattedValue: '72,4',
      movingAverageValue: 70.3,
      formattedMovingAverageValue: '70,3',
      sampleCount: 6,
    },
  ],
  agentBreakdown: [],
  scenarioPackageBreakdown: [],
  baselineComparison: [],
  latestRuns: [],
  sourceSignals: [],
  affectedProfiles: [],
  relatedMetrics: [],
  anomalies: [],
  recommendedActions: [],
  status: 'warning',
  ...overrides,
});

const llmGroup = (): PushOperationalGroup => ({
  groupKey: 'LLM',
  label: 'LLM calls и cost',
  status: 'AVAILABLE',
  observations: [
    {
      groupKey: 'LLM',
      metricKey: 'llm_calls_per_day',
      label: 'LLM calls per day',
      kind: 'TIME_SERIES',
      status: 'AVAILABLE',
      unit: 'calls',
      value: 4,
      numerator: null,
      denominator: null,
      bucketStart: '2026-07-23T00:00:00Z',
      category: null,
      reasonCode: null,
    },
    {
      groupKey: 'LLM',
      metricKey: 'llm_tokens_per_day',
      label: 'LLM tokens per day',
      kind: 'TIME_SERIES',
      status: 'AVAILABLE',
      unit: 'tokens',
      value: 4000,
      numerator: null,
      denominator: null,
      bucketStart: '2026-07-23T00:00:00Z',
      category: null,
      reasonCode: null,
    },
    {
      groupKey: 'LLM',
      metricKey: 'llm_calls_per_day',
      label: 'LLM calls per day',
      kind: 'TIME_SERIES',
      status: 'AVAILABLE',
      unit: 'calls',
      value: 6,
      numerator: null,
      denominator: null,
      bucketStart: '2026-07-30T00:00:00Z',
      category: null,
      reasonCode: null,
    },
    {
      groupKey: 'LLM',
      metricKey: 'llm_tokens_per_day',
      label: 'LLM tokens per day',
      kind: 'TIME_SERIES',
      status: 'AVAILABLE',
      unit: 'tokens',
      value: 6200,
      numerator: null,
      denominator: null,
      bucketStart: '2026-07-30T00:00:00Z',
      category: null,
      reasonCode: null,
    },
  ],
});

const renderPage = () => renderPushQualityTest(
  <PushOperationalDashboardPage />,
);

beforeEach(() => {
  vi.useFakeTimers({ toFake: ['Date'] });
  vi.setSystemTime(new Date('2026-07-30T12:00:00.000Z'));
  window.history.replaceState(
    {},
    '',
    `/ai-agent-testing/push-quality/operations?projectId=${
      encodeURIComponent(projectId)
    }&windowDays=7`,
  );
  useTestCasesStore.getState().setSelectedProjectId(projectId);
  vi.mocked(pushApi.listPushEvaluationProjects).mockResolvedValue([{
    id: projectId,
    name: 'Push project',
    status: 'ACTIVE',
    createdBy: 'test',
    createdAt: '2026-01-01T00:00:00Z',
    updatedAt: '2026-01-01T00:00:00Z',
    totalTestCases: 0,
    activeTestCases: 0,
    draftTestCases: 0,
  }]);
  vi.mocked(pushApi.getPushOperationalDashboard)
    .mockResolvedValue(dashboardResponse());
  vi.mocked(
    agentOpsGovernanceMetricRiskDashboardApi.getMetricRiskDashboard,
  ).mockResolvedValue(metricRiskResponse());
});

afterEach(() => {
  cleanup();
  vi.useRealTimers();
  vi.clearAllMocks();
});

describe('PushOperationalDashboardPage', () => {
  it('renders project-scoped AgentOps charts for both push agents', async () => {
    vi.mocked(pushApi.getPushOperationalDashboard).mockResolvedValue(
      dashboardResponse({
        registeredGroupCount: 12,
        presentedGroupCount: 12,
        groups: [...groups(), llmGroup()],
      }),
    );

    renderPage();

    expect(await screen.findByRole('heading', {
      name: 'Сигналы агентов push-аудита',
    })).toBeTruthy();
    expect(screen.getAllByText('push-content-quality-gate').length).toBeGreaterThan(0);
    expect(screen.getAllByText('push-message-semantic-evaluator').length).toBeGreaterThan(0);
    expect(screen.getByText('Требует внимания')).toBeTruthy();
    expect(screen.getByText('Целевой уровень')).toBeTruthy();
    expect(screen.getByRole('img', {
      name: /Канонический балл 72,4.*2 точки/,
    })).toBeTruthy();
    expect(screen.getByRole('img', {
      name: /10 обращений и 10\.20K токенов.*2 дневных среза/,
    })).toBeTruthy();
    expect(screen.getAllByText('10.20K').length).toBeGreaterThan(0);
    expect(screen.getAllByTitle(/Токены: 10\.20K/).length)
      .toBeGreaterThan(0);
    expect(screen.getAllByText('4.000K').length).toBeGreaterThan(0);
    expect(screen.getAllByText('6.200K').length).toBeGreaterThan(0);
    expect(screen.getByRole('table', {
      name: 'Данные графика канонического балла',
    })).toBeTruthy();
    expect(screen.getByRole('table', {
      name: 'Данные графика нагрузки семантической проверки',
    })).toBeTruthy();

    await waitFor(() => expect(
      agentOpsGovernanceMetricRiskDashboardApi.getMetricRiskDashboard,
    ).toHaveBeenCalledWith(
      'push_content_canonical_score',
      expect.objectContaining({
        projectId,
        agentName: 'push-content-quality-gate',
        start: '2026-07-23T12:00:00.000Z',
        end: '2026-07-30T12:00:00.000Z',
        compareStart: '2026-07-16T12:00:00.000Z',
        compareEnd: '2026-07-23T12:00:00.000Z',
        granularity: '1d',
      }),
    ));
  });

  it('keeps both chart empty states explicit instead of substituting zero', async () => {
    vi.mocked(
      agentOpsGovernanceMetricRiskDashboardApi.getMetricRiskDashboard,
    ).mockResolvedValue(metricRiskResponse({
      summary: null,
      trend: [],
      status: null,
    }));

    renderPage();

    expect(await screen.findByText(
      'Нет проектных измерений канонического балла за выбранный период.',
    )).toBeTruthy();
    expect(screen.getByText(
      'Нет проектной дневной телеметрии LLM за выбранный период.',
    )).toBeTruthy();
  });

  it('isolates a risk API failure and offers a local retry', async () => {
    vi.mocked(
      agentOpsGovernanceMetricRiskDashboardApi.getMetricRiskDashboard,
    ).mockRejectedValue(new TypeError('Failed to fetch'));

    renderPage();

    expect(await screen.findByText(
      /Не удалось загрузить канонический балл/,
    )).toBeTruthy();
    expect(screen.getByRole('button', { name: 'Повторить' })).toBeTruthy();
    expect(screen.getByText(
      'Нет проектной дневной телеметрии LLM за выбранный период.',
    )).toBeTruthy();
    expect(screen.getByText('11 из 11')).toBeTruthy();
  });

  it('shows a local loading state while the project dashboard stays usable', async () => {
    vi.mocked(
      agentOpsGovernanceMetricRiskDashboardApi.getMetricRiskDashboard,
    ).mockReturnValue(new Promise<MetricRiskDashboardResponse>(() => undefined));

    renderPage();

    expect(await screen.findByText(
      'Загружаем канонический балл…',
    )).toBeTruthy();
    expect(screen.getByText(
      'Нет проектной дневной телеметрии LLM за выбранный период.',
    )).toBeTruthy();
    expect(screen.getByText('11 из 11')).toBeTruthy();
  });

  it('renders complete group coverage and explicit N/A table fallback', async () => {
    renderPage();

    expect(screen.queryByRole('combobox', { name: 'Проект' })).toBeNull();
    expect(await screen.findByText('11 из 11')).toBeTruthy();
    expect(screen.getByText(/2 → 4 · рост: \+2/)).toBeTruthy();
    fireEvent.click(screen.getByText('1 тренд'));
    const trendTable = screen.getByRole('table', {
      name: 'Пропускная способность: временной ряд runs_per_day',
    });
    expect(trendTable).toBeTruthy();
    const availableStatus = within(trendTable).getAllByText('Доступно')[0].closest(
      '[data-table-status-badge="true"]',
    ) as HTMLElement;
    expect(availableStatus.getAttribute('data-tone')).toBe('success');
    expect(screen.getAllByText('За выбранный период наблюдений нет.').length).toBeGreaterThan(0);
    const reasonCode = screen.getByText('NO_SAMPLES');
    expect(reasonCode.closest('details')?.open).toBe(false);
    expect(screen.getAllByText(
      'За выбранный период наблюдений нет.',
    )).toHaveLength(10);
  });

  it('binds a validated window to the URL and advances time on refresh', async () => {
    renderPage();

    await waitFor(() => expect(
      pushApi.getPushOperationalDashboard,
    ).toHaveBeenCalledWith(
      projectId,
      '2026-07-23T12:00:00.000Z',
      '2026-07-30T12:00:00.000Z',
    ));

    vi.setSystemTime(new Date('2026-07-30T13:00:00.000Z'));
    fireEvent.click(screen.getByRole('button', {
      name: 'Обновить сводку',
    }));

    await waitFor(() => expect(
      pushApi.getPushOperationalDashboard,
    ).toHaveBeenLastCalledWith(
      projectId,
      '2026-07-23T13:00:00.000Z',
      '2026-07-30T13:00:00.000Z',
    ));

    fireEvent.change(screen.getByRole('combobox', {
      name: 'Период',
    }), {
      target: { value: '90' },
    });

    await waitFor(() => expect(window.location.search).toContain(
      'windowDays=90',
    ));
    await waitFor(() => expect(
      pushApi.getPushOperationalDashboard,
    ).toHaveBeenLastCalledWith(
      projectId,
      '2026-05-01T13:00:00.000Z',
      '2026-07-30T13:00:00.000Z',
    ));
  });

  it('keeps exact-window data when an in-place refresh loses connection', async () => {
    renderPage();

    expect(await screen.findByText('11 из 11')).toBeTruthy();
    expect(screen.getAllByText('За выбранный период наблюдений нет.').length).toBeGreaterThan(0);

    vi.mocked(pushApi.getPushOperationalDashboard).mockRejectedValueOnce(
      new TypeError('Failed to fetch'),
    );
    fireEvent.click(screen.getByRole('button', {
      name: 'Обновить сводку',
    }));

    expect(await screen.findByText(
      /Связь с сервером прервана/,
    )).toBeTruthy();
    expect(screen.getByText('11 из 11')).toBeTruthy();
    expect(screen.getAllByText('За выбранный период наблюдений нет.').length).toBeGreaterThan(0);
  });

  it('does not present a 7-day dashboard under a pending 90-day window', async () => {
    let resolveNinety!: (value: PushOperationalDashboardResponse) => void;
    const ninety = new Promise<PushOperationalDashboardResponse>((resolve) => {
      resolveNinety = resolve;
    });
    vi.mocked(pushApi.getPushOperationalDashboard)
      .mockResolvedValueOnce(dashboardResponse())
      .mockReturnValueOnce(ninety);

    renderPage();
    expect(await screen.findByText('11 из 11')).toBeTruthy();

    fireEvent.change(screen.getByRole('combobox', {
      name: 'Период',
    }), {
      target: { value: '90' },
    });

    await waitFor(() => expect(
      pushApi.getPushOperationalDashboard,
    ).toHaveBeenLastCalledWith(
      projectId,
      '2026-05-01T12:00:00.000Z',
      '2026-07-30T12:00:00.000Z',
    ));
    expect(screen.queryByText('11 из 11')).toBeNull();
    expect(screen.getByText('Загружаем метрики…')).toBeTruthy();

    resolveNinety(dashboardResponse({
      from: '2026-05-01T12:00:00Z',
    }));
    expect(await screen.findByText('11 из 11')).toBeTruthy();
  });

  it('shows a retryable error without old data for a failed new window', async () => {
    vi.mocked(pushApi.getPushOperationalDashboard)
      .mockResolvedValueOnce(dashboardResponse())
      .mockRejectedValueOnce(new TypeError('Failed to fetch'));

    renderPage();
    expect(await screen.findByText('11 из 11')).toBeTruthy();

    fireEvent.change(screen.getByRole('combobox', {
      name: 'Период',
    }), {
      target: { value: '90' },
    });

    expect(await screen.findByText(/Запрошенный период:/)).toBeTruthy();
    expect(screen.queryByText('11 из 11')).toBeNull();
    expect(screen.getByRole('button', {
      name: 'Повторить загрузку',
    })).toBeTruthy();
  });

  it('leads with confirmed exceptions and keeps diagnostics behind disclosure', async () => {
    renderPage();

    expect(await screen.findByRole('heading', {
      name: 'Часть метрик доступна не полностью',
    })).toBeTruthy();
    expect(screen.getByRole('heading', {
      name: 'Требуют внимания',
    })).toBeTruthy();
    expect(screen.getByRole('button', {
      name: /Пропускная способность.*За выбранный период нет наблюдений/,
    })).toBeTruthy();
    expect((screen.getByRole('combobox', {
      name: 'Разделы аудита push-контента',
    }) as HTMLSelectElement).value).toBe('operations');

    const technicalDetails = screen.getByText(
      'Версии и период сводки',
    ).closest('details');
    expect(technicalDetails?.open).toBe(false);
    expect(technicalDetails?.textContent).toContain(
      'push-project-operational-rollup-v2',
    );
  });

  it('exposes the full mobile catalog through one explicit disclosure action', async () => {
    renderPage();
    await screen.findByText('11 из 11');

    const toggle = screen.getByRole('button', {
      name: 'Показать все группы метрик',
    });
    expect(toggle.getAttribute('aria-expanded')).toBe('false');
    fireEvent.click(toggle);
    expect(screen.getByRole('button', {
      name: 'Скрыть группы метрик',
    }).getAttribute('aria-expanded')).toBe('true');
  });

  it('reveals a group addressed by a drill-down hash', async () => {
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/operations?projectId=${projectId}`
        + '&windowDays=7#push-ops-THROUGHPUT',
    );

    renderPage();
    await screen.findByText('11 из 11');

    await waitFor(() => expect(screen.getByRole('button', {
      name: 'Скрыть группы метрик',
    }).getAttribute('aria-expanded')).toBe('true'));
    expect(document.getElementById('push-operational-groups')
      ?.getAttribute('data-mobile-expanded')).toBe('true');
  });

  it('shows a useful empty state when no push projects exist', async () => {
    window.history.replaceState(
      {},
      '',
      '/ai-agent-testing/push-quality/operations?windowDays=7',
    );
    useTestCasesStore.getState().setSelectedProjectId(null);
    vi.mocked(pushApi.listPushEvaluationProjects).mockResolvedValue([]);

    renderPage();

    expect(await screen.findByText(/Проектов для push-аудита пока нет/)).toBeTruthy();
    expect(screen.getByRole('link', { name: 'Открыть проекты' })
      .getAttribute('href')).toBe('/projects');
    expect(pushApi.getPushOperationalDashboard).not.toHaveBeenCalled();
  });

  it('offers a retry when the project catalog fails before selection', async () => {
    window.history.replaceState(
      {},
      '',
      '/ai-agent-testing/push-quality/operations?windowDays=7',
    );
    useTestCasesStore.getState().setSelectedProjectId(null);
    vi.mocked(pushApi.listPushEvaluationProjects).mockRejectedValue(
      new TypeError('Failed to fetch'),
    );

    renderPage();

    expect(await screen.findByText(/Не удалось загрузить список проектов/)).toBeTruthy();
    expect(screen.getAllByRole('button', {
      name: 'Повторить загрузку',
    }).length).toBeGreaterThan(0);
    expect(pushApi.getPushOperationalDashboard).not.toHaveBeenCalled();
  });

  it('renders a configuration state when the operational catalog is empty', async () => {
    vi.mocked(pushApi.getPushOperationalDashboard).mockResolvedValue(
      dashboardResponse({
        registeredGroupCount: 0,
        presentedGroupCount: 0,
        groups: [],
      }),
    );

    renderPage();

    expect(await screen.findByRole('heading', {
      name: 'Метрики для проекта не настроены',
    })).toBeTruthy();
    expect(screen.queryByRole('button', {
      name: 'Показать все группы метрик',
    })).toBeNull();
    expect(screen.getByText('0 из 0')).toBeTruthy();
  });
});
