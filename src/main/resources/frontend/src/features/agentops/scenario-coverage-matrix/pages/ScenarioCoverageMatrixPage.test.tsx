import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { RouterProvider } from '../../../../hooks/useRouter';
import {
  useCreateScenarioCoverageRecommendation,
  useDeleteScenarioCoverageMatrixView,
  useSaveScenarioCoverageMatrixView,
  useScenarioCoverageMatrix,
  useScenarioCoverageMatrixSavedViews,
} from '../hooks/useScenarioCoverageMatrixQueries';
import type { ScenarioCoverageMatrixResponse } from '../types';
import { ScenarioCoverageMatrixPage } from './ScenarioCoverageMatrixPage';

vi.mock('../hooks/useScenarioCoverageMatrixQueries', () => ({
  useScenarioCoverageMatrix: vi.fn(),
  useScenarioCoverageMatrixSavedViews: vi.fn(),
  useSaveScenarioCoverageMatrixView: vi.fn(),
  useDeleteScenarioCoverageMatrixView: vi.fn(),
  useCreateScenarioCoverageRecommendation: vi.fn(),
}));

const refetch = vi.fn();
const mutate = vi.fn();

const response: ScenarioCoverageMatrixResponse = {
  header: {
    projectId: 'project-1',
    modelVersionId: 'model-1',
    periodStart: '2026-04-25T00:00:00Z',
    periodEnd: '2026-05-25T23:59:59Z',
    updatedAt: '2026-05-25T10:00:00Z',
    environment: 'prod',
    version: 'v1',
    title: 'Матрица покрытия сценариев',
    subtitle: 'Карта покрытия тестированием по агентам и измерениям',
  },
  summary: {
    totalAgents: 2,
    activeAgents: 2,
    totalScenarios: 18,
    uniqueScenarios: 16,
    staleScenarios: 2,
    duplicateScenarios: 1,
    criticalAgents: 1,
    problemRows: 1,
    problemCells: 1,
    averageCoveragePercent: 72,
    coverageGapPercent: 18,
    targetCoveragePercent: 80,
  },
  filters: {
    environments: ['prod', 'stage'],
    versions: ['v1'],
    agentLevels: ['L6', 'L4'],
    agentGroups: ['Ядро', 'Оркестраторы'],
    agents: ['Оркестратор ядра'],
    domains: ['RAG'],
    checkTypes: ['functional'],
    tags: ['smoke'],
    risks: ['low', 'critical'],
    groupings: ['level_group_agent'],
  },
  kpis: [
    { key: 'agents', title: 'Всего агентов', value: '2', formattedValue: '2', meta: 'Активных: 2', severity: 'good' },
    { key: 'scenarios', title: 'Всего сценариев', value: '18', formattedValue: '18', meta: 'Уникальных: 16', severity: 'good' },
    { key: 'averageCoverage', title: 'Среднее покрытие', value: '72', formattedValue: '72%', meta: 'Целевое: 80%', severity: 'warning' },
  ],
  columns: [
    {
      key: 'functional',
      label: 'Функциональные',
      description: 'Успешный путь и основные бизнес-сценарии',
      targetCoveragePercent: 80,
      targetScenarioCount: 5,
      weight: 1,
      enabled: true,
    },
    {
      key: 'security',
      label: 'Безопасность',
      description: 'RBAC, ACL и проверки политик',
      targetCoveragePercent: 80,
      targetScenarioCount: 4,
      weight: 1,
      enabled: true,
    },
  ],
  rows: [
    {
      rowId: 'level-L4',
      rowType: 'level',
      name: 'L4',
      displayName: 'L4 Оркестраторы',
      agentLevel: 'L4',
      groupName: null,
      depth: 0,
      childCount: 1,
      active: true,
      problem: true,
      riskLevel: 'critical',
      totalScenarios: 9,
      cells: [
        {
          cellId: 'level-L4:functional',
          rowId: 'level-L4',
          dimensionKey: 'functional',
          coveragePercent: 70,
          status: 'partial',
          riskLevel: 'medium',
          scenarioCount: 3,
          targetScenarioCount: 5,
          freshScenarioCount: 2,
          staleScenarioCount: 1,
          passedScenarioCount: 2,
          failedScenarioCount: 1,
          duplicateScenarioCount: 0,
          lastRunAt: '2026-05-25T09:00:00Z',
          gapPercentPoints: 10,
        },
        {
          cellId: 'level-L4:security',
          rowId: 'level-L4',
          dimensionKey: 'security',
          coveragePercent: 40,
          status: 'fail',
          riskLevel: 'critical',
          scenarioCount: 1,
          targetScenarioCount: 4,
          freshScenarioCount: 1,
          staleScenarioCount: 0,
          passedScenarioCount: 0,
          failedScenarioCount: 1,
          duplicateScenarioCount: 0,
          lastRunAt: '2026-05-25T09:00:00Z',
          gapPercentPoints: 40,
        },
      ],
      totalCoverage: {
        coveragePercent: 55,
        status: 'fail',
        riskLevel: 'critical',
        scenarioCount: 4,
        targetScenarioCount: 9,
        staleScenarioCount: 1,
        failedScenarioCount: 2,
        duplicateScenarioCount: 0,
      },
    },
    {
      rowId: 'agent-core-orchestrator',
      parentRowId: 'level-L4',
      rowType: 'agent',
      name: 'Оркестратор ядра',
      displayName: 'Оркестратор ядра',
      agentLevel: 'L4',
      groupName: 'Оркестраторы',
      depth: 1,
      childCount: 0,
      active: true,
      problem: true,
      riskLevel: 'critical',
      totalScenarios: 9,
      cells: [
        {
          cellId: 'agent-core-orchestrator:functional',
          rowId: 'agent-core-orchestrator',
          dimensionKey: 'functional',
          coveragePercent: 72,
          status: 'partial',
          riskLevel: 'medium',
          scenarioCount: 4,
          targetScenarioCount: 5,
          freshScenarioCount: 3,
          staleScenarioCount: 1,
          passedScenarioCount: 3,
          failedScenarioCount: 1,
          duplicateScenarioCount: 0,
          lastRunAt: '2026-05-25T09:00:00Z',
          gapPercentPoints: 8,
        },
        {
          cellId: 'agent-core-orchestrator:security',
          rowId: 'agent-core-orchestrator',
          dimensionKey: 'security',
          coveragePercent: 42,
          status: 'fail',
          riskLevel: 'critical',
          scenarioCount: 1,
          targetScenarioCount: 4,
          freshScenarioCount: 1,
          staleScenarioCount: 0,
          passedScenarioCount: 0,
          failedScenarioCount: 1,
          duplicateScenarioCount: 0,
          lastRunAt: '2026-05-25T09:00:00Z',
          gapPercentPoints: 38,
        },
      ],
      totalCoverage: {
        coveragePercent: 57,
        status: 'fail',
        riskLevel: 'critical',
        scenarioCount: 5,
        targetScenarioCount: 9,
        staleScenarioCount: 1,
        failedScenarioCount: 2,
        duplicateScenarioCount: 0,
      },
    },
  ],
  recommendations: {
    updatedAt: '2026-05-25T10:00:00Z',
    missingTests: [
      {
        id: 'missing-1',
        title: 'Оркестратор ядра - Безопасность',
        description: 'Не хватает сценариев безопасности',
        severity: 'critical',
        entityType: 'agent',
        entityId: 'Оркестратор ядра',
        agentName: 'Оркестратор ядра',
        agentLevel: 'L4',
        dimensionKey: 'security',
        coveragePercent: 42,
        count: 3,
        actionLabel: 'Открыть',
        targetPath: '/ai-agent-testing/scenarios',
      },
    ],
    weakDomains: [],
    duplicateScenarios: [],
    highRiskAgents: [],
  },
  insights: {
    coverageTrend: [
      { date: '2026-05-24', averageCoveragePercent: 68, targetCoveragePercent: 80, gapPercent: 12 },
      { date: '2026-05-25', averageCoveragePercent: 72, targetCoveragePercent: 80, gapPercent: 8 },
    ],
    riskDistribution: [
      { riskLevel: 'critical', count: 1, percent: 50, color: 'hsl(var(--destructive))' },
      { riskLevel: 'low', count: 1, percent: 50, color: 'hsl(var(--success))' },
    ],
    levelCoverage: [
      { agentLevel: 'L4', coveragePercent: 57, status: 'critical', agentCount: 1 },
    ],
    runActivity: [
      { date: '2026-05-25', total: 3, passed: 2, failed: 1, running: 0 },
    ],
    environmentStatuses: [
      { environment: 'prod', status: 'warning', runCount: 3, lastRunAt: '2026-05-25T09:00:00Z' },
    ],
    freshnessBuckets: [
      { key: 'fresh', label: '< 7 дней', count: 8, percent: 80, color: 'hsl(var(--success))' },
      { key: 'stale', label: '> 30 дней', count: 2, percent: 20, color: 'hsl(var(--destructive))' },
    ],
    dimensionTrends: [
      { date: '2026-05-25', agentName: 'Оркестратор ядра', agentLevel: 'L4', dimensionKey: 'security', coveragePercent: 42, scenarioCount: 1 },
    ],
    periodComparison: {
      currentCoveragePercent: 72,
      previousCoveragePercent: 68,
      deltaPercentPoints: 4,
      currentScenarioCount: 18,
      previousScenarioCount: 16,
      scenarioDelta: 2,
      label: 'Покрытие выросло',
      status: 'improved',
    },
  },
  formula: {
    targetCoveragePercent: 80,
    warningCoveragePercent: 65,
    criticalCoveragePercent: 50,
    existenceWeight: 0.7,
    freshnessWeight: 0.2,
    passRateWeight: 0.1,
    explanation: 'Итог ячейки считается по реальным сценариям и прогонам.',
  },
  selectedCell: null,
  view: {
    grouping: 'level_group_agent',
    problemOnly: false,
    visibleDimensions: ['functional', 'security'],
    density: 'comfortable',
  },
};

const mockedUseScenarioCoverageMatrix = vi.mocked(useScenarioCoverageMatrix);
const mockedUseScenarioCoverageMatrixSavedViews = vi.mocked(useScenarioCoverageMatrixSavedViews);
const mockedUseSaveScenarioCoverageMatrixView = vi.mocked(useSaveScenarioCoverageMatrixView);
const mockedUseDeleteScenarioCoverageMatrixView = vi.mocked(useDeleteScenarioCoverageMatrixView);
const mockedUseCreateScenarioCoverageRecommendation = vi.mocked(useCreateScenarioCoverageRecommendation);

const renderPage = () => render(
  <RouterProvider>
    <ScenarioCoverageMatrixPage />
  </RouterProvider>
);

describe('ScenarioCoverageMatrixPage', () => {
  beforeEach(() => {
    window.localStorage.clear();
    mockedUseScenarioCoverageMatrix.mockImplementation(() => ({
      data: response,
      isLoading: false,
      isFetching: false,
      isError: false,
      refetch,
    } as unknown as ReturnType<typeof useScenarioCoverageMatrix>));
    mockedUseScenarioCoverageMatrixSavedViews.mockReturnValue({ data: [], isLoading: false } as never);
    mockedUseSaveScenarioCoverageMatrixView.mockReturnValue({ mutate, isPending: false } as never);
    mockedUseDeleteScenarioCoverageMatrixView.mockReturnValue({ mutate, isPending: false } as never);
    mockedUseCreateScenarioCoverageRecommendation.mockReturnValue({ mutate, isPending: false } as never);
  });

  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('рендерит матрицу покрытия без функций импорта и экспорта', () => {
    renderPage();

    expect(screen.getByRole('heading', { name: 'Матрица покрытия сценариев' })).toBeTruthy();
    expect(screen.getByText('Оркестратор ядра')).toBeTruthy();
    expect(screen.getByText('Функциональные')).toBeTruthy();
    expect(screen.getByText('Рекомендации')).toBeTruthy();
    expect(screen.queryByText('Экспорт')).toBeNull();
    expect(screen.queryByText('Импорт')).toBeNull();
  });

  it('передает фильтр агента в хук запроса', async () => {
    const user = userEvent.setup();
    renderPage();

    await user.type(screen.getByPlaceholderText('Поиск агента...'), 'Ядро');

    await waitFor(() => {
      const lastCall = mockedUseScenarioCoverageMatrix.mock.calls.at(-1);
      expect(lastCall?.[0].agentName).toBe('Ядро');
    });
  });

  it('сохраняет видимые измерения в локальном хранилище через настройку матрицы', async () => {
    const user = userEvent.setup();
    renderPage();

    await user.click(screen.getByRole('button', { name: /Настроить матрицу/i }));
    const dialog = screen.getByRole('dialog', { name: 'Настроить матрицу' });

    await user.click(within(dialog).getByLabelText(/Безопасность/i));
    await user.click(within(dialog).getByRole('radio', { name: 'Компактная' }));

    expect(window.localStorage.getItem('ai-agent-testing.scenario-coverage-matrix.view')).toContain('functional');
    expect(window.localStorage.getItem('ai-agent-testing.scenario-coverage-matrix.view')).toContain('"density":"compact"');
    expect(window.localStorage.getItem('ai-agent-testing.scenario-coverage-matrix.view')).not.toContain('security');
  });

  it('показывает валидацию периода, если дата начала позже даты окончания', () => {
    renderPage();

    fireEvent.change(screen.getByLabelText('Начало'), { target: { value: '2026-05-25' } });
    fireEvent.change(screen.getByLabelText('Окончание'), { target: { value: '2026-04-25' } });

    expect(screen.getByText('Дата начала не может быть позже даты окончания.')).toBeTruthy();
  });
});

