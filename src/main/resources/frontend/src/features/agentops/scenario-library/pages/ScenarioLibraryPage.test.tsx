import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { ReactNode } from 'react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { useRouter } from '../../../../hooks/useRouter';
import {
  useApproveScenarioPackage,
  useCopyScenarioPackage,
  useDeleteScenarioLibraryView,
  useRequestScenarioPackageApproval,
  useRunScenarioPackage,
  useSaveScenarioLibraryView,
  useScenarioLibrary,
  useScenarioPackageBulkAction,
  useUpdateScenarioPackageQualityPolicy,
  useUpdateScenarioPackageStatus,
} from '../hooks/useScenarioLibraryQueries';
import type { ScenarioLibraryResponse } from '../types';
import { ScenarioLibraryPage } from './ScenarioLibraryPage';

const navigateMock = vi.hoisted(() => vi.fn());
const runMutateMock = vi.hoisted(() => vi.fn());
const mutationMock = vi.hoisted(() => ({ mutate: vi.fn(), isPending: false }));
const promptActionMock = vi.hoisted(() => vi.fn());

vi.mock('@/components/confirmation/confirmAction', () => ({
  promptAction: promptActionMock,
}));

vi.mock('react-hot-toast', () => ({
  default: Object.assign(vi.fn(), {
    success: vi.fn(),
    error: vi.fn(),
  }),
}));

vi.mock('recharts', () => ({
  ResponsiveContainer: ({ children }: { children: ReactNode }) => <div data-testid="responsive">{children}</div>,
  LineChart: ({ children }: { children: ReactNode }) => <div data-testid="line-chart">{children}</div>,
  PieChart: ({ children }: { children: ReactNode }) => <div data-testid="pie-chart">{children}</div>,
  Line: ({ dataKey }: { dataKey?: string }) => <div data-testid={`line-${String(dataKey)}`} />,
  Pie: ({ children }: { children: ReactNode }) => <div data-testid="pie">{children}</div>,
  Cell: () => null,
  Tooltip: () => null,
  XAxis: () => null,
  YAxis: () => null,
}));

vi.mock('../../../../hooks/useRouter', () => ({
  useRouter: vi.fn(),
}));

vi.mock('../hooks/useScenarioLibraryQueries', () => ({
  useScenarioLibrary: vi.fn(),
  useRunScenarioPackage: vi.fn(),
  useCopyScenarioPackage: vi.fn(),
  useUpdateScenarioPackageStatus: vi.fn(),
  useRequestScenarioPackageApproval: vi.fn(),
  useApproveScenarioPackage: vi.fn(),
  useUpdateScenarioPackageQualityPolicy: vi.fn(),
  useSaveScenarioLibraryView: vi.fn(),
  useDeleteScenarioLibraryView: vi.fn(),
  useScenarioPackageBulkAction: vi.fn(),
}));

const library: ScenarioLibraryResponse = {
  header: {
    generatedAt: '2026-05-24T08:00:00Z',
    title: 'Пакеты сценариев',
    subtitle: 'Каталог пакетов проверок ИИ-агентов с уровнями L2-L6',
    environment: 'prod',
  },
  filters: {
    sort: 'latestRunAt',
    direction: 'desc',
    page: 1,
    pageSize: 20,
  },
  levelOptions: [{ value: 'L2-L4', label: 'L2-L4', count: 1 }],
  checkTypeOptions: [{ value: 'functional', label: 'Функциональная', count: 1 }],
  domainOptions: [{ value: 'banking', label: 'Банкинг', count: 1 }],
  agentTypeOptions: [{ value: 'support-agent', label: 'Агент поддержки', count: 1 }],
  statusOptions: [{ value: 'approved', label: 'Утвержден', count: 1 }],
  ownerOptions: [{ value: 'QA', label: 'QA', count: 1 }],
  savedViews: [
    {
      id: 'view-1',
      name: 'QA review',
      filters: { attentionRequired: true },
      shared: false,
      owner: 'QA',
      updatedAt: '2026-05-24T08:00:00Z',
    },
  ],
  qualityProfiles: [
    {
      code: 'standard',
      label: 'Стандартный',
      scoreMin: 75,
      scoreCriticalMin: 60,
      coverageMin: 70,
      maxFailed30d: 2,
      failedWarningMin: 1,
      failedCriticalMin: 3,
      requireApproval: true,
    },
  ],
  kpis: {
    totalPackages: 1,
    totalScenarios: 152,
    averageCoverage: 87,
    averageScore: 82.6,
    runs30d: 14,
    failed30d: 1,
    approvedPackages: 1,
    reviewPackages: 0,
    totalPackagesDeltaPercent: 0,
    totalScenariosDeltaPercent: 4.2,
    averageCoverageDelta: 2.1,
    averageScoreDelta: 1.4,
    runs30dDeltaPercent: 12.5,
    failed30dDeltaPercent: -20,
    failed30dDeltaIsPositive: true,
  },
  packages: [
    {
      id: 'pkg-1',
      code: 'core-banking',
      name: 'Базовый банкинг',
      description: 'Базовый пакет проверок',
      domainCode: 'banking',
      checkType: 'functional',
      agentType: 'tms-chat',
      agentLevels: ['L2', 'L3', 'L4'],
      scenarioCount: 152,
      coverage: 87,
      averageScore: 82.6,
      lastScore: 84,
      lastVerdict: 'pass',
      lastRunStatus: 'completed',
      runStatus: 'completed',
      lastRunId: 'run-1',
      lastScorecardId: 'scorecard-1',
      lastRunAt: '2026-05-24T08:00:00Z',
      runs30d: 14,
      passed30d: 13,
      failed30d: 1,
      lifecycleStatus: 'approved',
      approvalStatus: 'approved',
      version: 'v2.3.1',
      owner: 'QA',
      tags: ['banking'],
      color: '#155eef',
      healthStatus: 'healthy',
      attentionRequired: false,
      stale: false,
      staleReason: null,
      attentionReasonCount: 0,
    },
  ],
  selectedPackage: {
    id: 'pkg-1',
    code: 'core-banking',
    name: 'Базовый банкинг',
    description: 'Базовый пакет проверок',
    domainCode: 'banking',
    checkType: 'functional',
    agentType: 'tms-chat',
    owner: 'QA',
    version: 'v2.3.1',
    lifecycleStatus: 'approved',
    approvalStatus: 'approved',
    runStatus: 'completed',
    healthStatus: 'healthy',
    attentionRequired: false,
    stale: false,
    staleReason: null,
    lastRunId: 'run-1',
    lastScorecardId: 'scorecard-1',
    summary: {
      scenarioCount: 152,
      coverage: 87,
      averageScore: 82.6,
      lastScore: 84,
      lastVerdict: 'pass',
      lastRunAt: '2026-05-24T08:00:00Z',
      runs30d: 14,
      passed30d: 13,
      failed30d: 1,
    },
    trend: [
      { date: '2026-05-23', averageScore: 81, passRate: 88, runCount: 2 },
      { date: '2026-05-24', averageScore: 82.6, passRate: 90, runCount: 3 },
    ],
    scoreDistribution: {
      total: 152,
      buckets: [
        { code: 'excellent', label: 'Отлично', color: '#155eef', count: 43, percent: 28 },
        { code: 'good', label: 'Хорошо', color: '#12b76a', count: 91, percent: 60 },
      ],
    },
    scenarios: [],
    datasets: [],
    baseline: {
      runId: 'run-1',
      scorecardId: 'scorecard-1',
      version: 'v2.3.1',
      score: 84,
      verdict: 'pass',
      createdAt: '2026-05-24T08:00:00Z',
      configured: true,
    },
    qualityGates: [
      { code: 'average_score', label: 'Средняя оценка', threshold: '>= 75', actual: '82.6', status: 'passed', severity: 'high' },
      { code: 'coverage', label: 'Покрытие сценариев', threshold: '>= 70%', actual: '87%', status: 'passed', severity: 'medium' },
    ],
    qualityPolicy: {
      profileCode: 'standard',
      scoreMin: 75,
      scoreCriticalMin: 60,
      coverageMin: 70,
      maxFailed30d: 2,
      failedWarningMin: 1,
      failedCriticalMin: 3,
      requireApproval: true,
      staleAfterDays: 14,
      reviewSlaHours: 72,
    },
    attentionReasons: [],
    analytics: {
      flakyScenarioCount: 0,
      recommendedScenarioCount: 0,
      baselineOutdated: false,
      stale: false,
      qualityGateProposal: 'Текущие пороги соответствуют последним метрикам',
      qualityGateProposalScoreMin: 75,
      qualityGateProposalCoverageMin: 70,
    },
    comparisons: [],
    versions: [],
    approval: {
      status: 'approved',
      lifecycleStatus: 'approved',
      reasonCode: 'qa_approved',
      overdue: false,
      events: [],
    },
    recentFailures: [],
    recommendations: [],
    quickActions: {
      canRun: true,
      canCopy: true,
      canRequestApproval: false,
      canApprove: false,
      canCompareBaseline: true,
      monitoringUrl: '/agentops/runs/run-1/monitoring',
      inspectorUrl: '/agentops/run-inspector?runId=run-1',
      failureDiagnosticsUrl: '/agentops/runs/run-1/failure-diagnostics',
      baselineUrl: '/agentops/metrics?scorecardId=scorecard-1',
    },
    tabs: [
      { code: 'overview', label: 'Обзор', count: 0 },
      { code: 'scenarios', label: 'Сценарии', count: 152 },
      { code: 'datasets', label: 'Датасеты', count: 1 },
      { code: 'baseline', label: 'Эталон', count: 1 },
      { code: 'history', label: 'История', count: 0 },
    ],
  },
  page: {
    page: 1,
    pageSize: 20,
    totalItems: 1,
    totalPages: 1,
  },
};

const renderPage = () => render(<ScenarioLibraryPage />);

describe('ScenarioLibraryPage', () => {
  beforeEach(() => {
    promptActionMock.mockReset();
    vi.mocked(useRouter).mockReturnValue({
      pathname: '/ai-agent-testing/scenario-library',
      search: '',
      sessionId: null,
      navigate: navigateMock,
    });
    vi.mocked(useScenarioLibrary).mockReturnValue({
      data: library,
      isLoading: false,
      isError: false,
      isFetching: false,
      refetch: vi.fn(),
    } as never);
    vi.mocked(useRunScenarioPackage).mockReturnValue({ mutate: runMutateMock, isPending: false } as never);
    vi.mocked(useCopyScenarioPackage).mockReturnValue(mutationMock as never);
    vi.mocked(useUpdateScenarioPackageStatus).mockReturnValue(mutationMock as never);
    vi.mocked(useRequestScenarioPackageApproval).mockReturnValue(mutationMock as never);
    vi.mocked(useApproveScenarioPackage).mockReturnValue(mutationMock as never);
    vi.mocked(useUpdateScenarioPackageQualityPolicy).mockReturnValue(mutationMock as never);
    vi.mocked(useSaveScenarioLibraryView).mockReturnValue(mutationMock as never);
    vi.mocked(useDeleteScenarioLibraryView).mockReturnValue(mutationMock as never);
    vi.mocked(useScenarioPackageBulkAction).mockReturnValue(mutationMock as never);
  });

  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('показывает каталог и не выводит действия импорта или экспорта', () => {
    renderPage();

    expect(screen.getByRole('heading', { name: 'Пакеты сценариев' })).toBeTruthy();
    expect(screen.getAllByText('Базовый банкинг').length).toBeGreaterThan(0);
    fireEvent.click(screen.getByRole('button', { name: 'Базовый банкинг' }));
    expect(screen.getByText('Запуск пакета')).toBeTruthy();
    expect(screen.getAllByText('Последний прогон').length).toBeGreaterThan(0);
    expect(screen.getAllByText('Здоровье').length).toBeGreaterThan(0);
    expect(screen.getByText('Governance-сигналы')).toBeTruthy();
    expect(screen.getByText('Свежесть прогонов')).toBeTruthy();
    expect(screen.getByText('Переутверждение')).toBeTruthy();
    expect(screen.getAllByText('Завершен').length).toBeGreaterThan(0);
    expect(screen.getAllByText('Норма').length).toBeGreaterThan(0);
    expect(screen.getByText('+12.5%')).toBeTruthy();
    expect(screen.queryByText(/^Run$/)).toBeNull();
    expect(screen.queryByText(/^Health$/)).toBeNull();
    expect(screen.queryByText(/импорт|экспорт|import|export|download|upload/i)).toBeNull();
  });

  it('сохраняет сортировку таблицы в параметрах маршрута', async () => {
    const user = userEvent.setup();
    renderPage();

    navigateMock.mockClear();

    await user.selectOptions(screen.getByLabelText('Сортировка пакетов'), 'score');

    await waitFor(() => {
      const lastPath = String(navigateMock.mock.calls.at(-1)?.[0] ?? '');
      expect(lastPath).toContain('/ai-agent-testing/scenario-library?');
      expect(lastPath).toContain('sort=score');
      expect(lastPath).toContain('direction=desc');
    });
  });

  it('сохраняет фильтр пакетов, требующих внимания, в параметрах маршрута', async () => {
    const user = userEvent.setup();
    renderPage();

    navigateMock.mockClear();

    await user.click(screen.getByRole('button', { name: /Требуют внимания/ }));

    await waitFor(() => {
      const lastPath = String(navigateMock.mock.calls.at(-1)?.[0] ?? '');
      expect(lastPath).toContain('/ai-agent-testing/scenario-library?');
      expect(lastPath).toContain('attentionRequired=true');
    });
  });

  it('запускает прогон пакета из детальной панели', async () => {
    const user = userEvent.setup();
    renderPage();

    await user.click(screen.getByRole('button', { name: 'Базовый банкинг' }));
    await user.click(screen.getByRole('button', { name: /Запустить прогон сейчас/ }));

    expect(runMutateMock).toHaveBeenCalledWith(
      expect.objectContaining({
        packageId: 'pkg-1',
        payload: expect.objectContaining({
          agentName: 'tms-chat',
          modelName: 'llama3.1',
          runMode: 'scenario-library',
        }),
      }),
      expect.any(Object)
    );
  });

  it('создает копию пакета из быстрых действий', async () => {
    const user = userEvent.setup();
    promptActionMock
      .mockResolvedValueOnce('Копия базового банкинга')
      .mockResolvedValueOnce('core-banking-copy');
    renderPage();

    await user.click(screen.getByRole('button', { name: 'Базовый банкинг' }));
    await user.click(screen.getByRole('button', { name: /Создать копию пакета/ }));

    expect(promptActionMock).toHaveBeenCalledTimes(2);
    expect(mutationMock.mutate).toHaveBeenCalledWith(
      expect.objectContaining({
        packageId: 'pkg-1',
        payload: {
          name: 'Копия базового банкинга',
          code: 'core-banking-copy',
          owner: 'QA',
        },
      }),
      expect.any(Object)
    );
  });

  it('отправляет пакет на новое утверждение из быстрых действий', async () => {
    const user = userEvent.setup();
    promptActionMock.mockResolvedValueOnce('Готово к ревью');
    renderPage();

    await user.click(screen.getByRole('button', { name: 'Базовый банкинг' }));
    await user.click(screen.getByRole('button', { name: /Запросить новое утверждение/ }));

    expect(promptActionMock).toHaveBeenCalledTimes(1);
    expect(mutationMock.mutate).toHaveBeenCalledWith(
      expect.objectContaining({
        packageId: 'pkg-1',
        payload: { reasonCode: 'qa_review_requested', comment: 'Готово к ревью' },
      }),
      expect.any(Object)
    );
  });

  it('утверждает пакет из быстрых действий', async () => {
    const user = userEvent.setup();
    vi.mocked(useScenarioLibrary).mockReturnValue({
      data: {
        ...library,
        selectedPackage: {
          ...library.selectedPackage!,
          quickActions: {
            ...library.selectedPackage!.quickActions,
            canApprove: true,
          },
        },
      },
      isLoading: false,
      isError: false,
      isFetching: false,
      refetch: vi.fn(),
    } as never);
    renderPage();

    await user.click(screen.getByRole('button', { name: 'Базовый банкинг' }));
    await user.click(screen.getByRole('button', { name: /Утвердить пакет/ }));

    expect(mutationMock.mutate).toHaveBeenCalledWith(
      expect.objectContaining({
        packageId: 'pkg-1',
        payload: { reasonCode: 'qa_approved', comment: 'Утверждено из библиотеки сценариев' },
      }),
      expect.any(Object)
    );
  });
});
