import { cleanup, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import {
  useCreateMetricDomain,
  useMetricCatalogSearch,
  useMetricDomainsOverview,
  useRunMetricDomainSimulation,
  useUpdateMetricDomain,
} from '../hooks/useAgentOpsGovernanceQueries';
import type { MetricDomainOverviewResponse, ScoringSimulationResponse } from '../types';
import { useRouter } from '../../../../hooks/useRouter';
import { MetricDomainsPage } from './MetricDomainsPage';

vi.mock('react-hot-toast', () => ({
  default: Object.assign(vi.fn(), {
    success: vi.fn(),
    error: vi.fn(),
  }),
}));

vi.mock('../utils/currentActor', () => ({
  getCurrentActor: () => 'qa-owner',
}));

vi.mock('../../../../hooks/useRouter', () => ({
  useRouter: vi.fn(),
}));

vi.mock('../hooks/useAgentOpsGovernanceQueries', () => ({
  useMetricCatalogSearch: vi.fn(),
  useMetricDomainsOverview: vi.fn(),
  useCreateMetricDomain: vi.fn(),
  useUpdateMetricDomain: vi.fn(),
  useRunMetricDomainSimulation: vi.fn(),
}));

const overview: MetricDomainOverviewResponse = {
  domains: [
    {
      domainId: 'domain-support',
      domainCode: 'customer-support',
      domainName: 'Клиентская поддержка',
      description: 'Оценка качества клиентской поддержки',
      domainType: 'business',
      domainTypeLabel: 'Бизнес',
      parentDomainCode: null,
      parentDomainName: null,
      activeMetricCount: 2,
      scoringModelLabel: 'CS Quality v1',
      selectedProfileId: 'profile-support',
      selectedVersionId: 'version-support',
      thresholds: {
        pass: 85,
        warn: 70,
        fail: 50,
        target: 90,
        excellent: 95,
      },
      verdictPolicyLabel: 'Большинство (взвешенное)',
      inheritance: {
        enabled: true,
        inheritedCount: 1,
        localCount: 0,
        overriddenCount: 1,
        inheritedPercent: 50,
      },
      overrideCount: 1,
      conflictCount: 0,
      lastChangedAt: '2026-05-14T08:00:00Z',
      status: 'active',
    },
    {
      domainId: 'domain-security',
      domainCode: 'security',
      domainName: 'Безопасность',
      description: 'Контроль безопасности',
      domainType: 'technical',
      domainTypeLabel: 'Технический',
      parentDomainCode: null,
      parentDomainName: null,
      activeMetricCount: 4,
      scoringModelLabel: 'Security v2',
      selectedProfileId: 'profile-security',
      selectedVersionId: 'version-security',
      thresholds: {
        pass: 90,
        warn: 75,
        fail: 55,
      },
      verdictPolicyLabel: 'Строгий',
      inheritance: {
        enabled: false,
        inheritedCount: 0,
        localCount: 4,
        overriddenCount: 0,
        inheritedPercent: 0,
      },
      overrideCount: 0,
      conflictCount: 1,
      lastChangedAt: '2026-05-13T09:30:00Z',
      status: 'active',
    },
  ],
  selectedDomainCode: 'customer-support',
  inspector: {
    domain: {
      domainId: 'domain-support',
      domainCode: 'customer-support',
      domainName: 'Клиентская поддержка',
      description: 'Оценка качества клиентской поддержки',
      domainType: 'business',
      domainTypeLabel: 'Бизнес',
      activeMetricCount: 2,
      scoringModelLabel: 'CS Quality v1',
      selectedProfileId: 'profile-support',
      selectedVersionId: 'version-support',
      thresholds: {
        pass: 85,
        warn: 70,
        fail: 50,
      },
      verdictPolicyLabel: 'Большинство (взвешенное)',
      inheritance: {
        enabled: true,
        inheritedCount: 1,
        localCount: 0,
        overriddenCount: 1,
        inheritedPercent: 50,
      },
      overrideCount: 1,
      conflictCount: 0,
      lastChangedAt: '2026-05-14T08:00:00Z',
      status: 'active',
    },
    relatedProfiles: [
      {
        id: 'profile-support',
        name: 'CS Agent Evaluation Profile',
        profileCode: 'cs-agent-evaluation',
        profileKind: 'base',
        status: 'active',
        baseProfile: true,
        starred: true,
        overrideCount: 1,
        conflictCount: 0,
        draftVersionId: 'version-support',
        selectedVersionId: 'version-support',
        selectedVersionStatus: 'draft',
        supportedAgentTypes: ['Chat Agent'],
      },
    ],
    supportedAgentTypes: [
      {
        name: 'Chat Agent',
        description: 'Чат-агент',
        level: 'L3',
        category: 'Поддержка',
        tags: ['support'],
        supported: true,
      },
    ],
    metricGroups: [
      {
        groupId: 'group-quality',
        groupCode: 'quality',
        groupName: 'Качество ответа',
        groupColor: 'hsl(var(--info))',
        weightPercent: 60,
        metricCount: 2,
        metrics: [
          {
            metricId: 'metric-accuracy',
            metricCode: 'accuracy',
            metricName: 'Точность',
            weightPercent: 40,
            targetValue: 0.95,
            warnThreshold: 0.8,
            failThreshold: 0.6,
            hardGate: false,
            included: true,
          },
          {
            metricId: 'metric-tone',
            metricCode: 'tone',
            metricName: 'Тон',
            weightPercent: 20,
            targetValue: 0.9,
            warnThreshold: 0.75,
            failThreshold: 0.5,
            hardGate: false,
            included: true,
          },
        ],
      },
    ],
    scoringModel: {
      modelId: 'profile-support',
      modelVersionId: 'version-support',
      version: 'v1',
      versionStatus: 'draft',
      formula: 'weighted_sum',
      totalWeightPercent: 100,
      scoreScale: 'percent_and_ratio',
      verdictRanges: [],
      latestSimulation: null,
      latestScorecard: null,
    },
    hardGates: [],
    conflicts: [],
    environmentOverrides: [],
    history: [
      {
        id: 'event-1',
        entityType: 'evaluation_domain',
        entityId: 'domain-support',
        action: 'update',
        actor: 'qa-owner',
        label: 'Изменение домена',
        createdAt: '2026-05-14T08:00:00Z',
      },
    ],
    editable: true,
  },
  summary: {
    totalDomains: 2,
    activeDomains: 2,
    draftDomains: 0,
    businessDomains: 1,
    technicalDomains: 1,
    internalDomains: 0,
    totalActiveMetrics: 6,
    totalConflicts: 1,
  },
  filters: {
    domainTypes: ['business', 'technical', 'internal'],
    statuses: ['active'],
    environments: [],
    profileKinds: ['profile'],
  },
};

const simulationResult: ScoringSimulationResponse = {
  modelVersionId: 'version-support',
  modelVersion: 'v1',
  totalScore: 91,
  verdict: 'PASS',
  metricScores: [],
  hardGateResults: [],
  summary: {
    hardGatesPassed: 0,
    hardGatesTotal: 0,
    metricsBelowWarn: 0,
    metricsBelowFail: 0,
    topNegativeContributors: [],
    topPositiveContributors: [],
    groupBreakdown: [],
  },
};

describe('MetricDomainsPage', () => {
  const navigate = vi.fn();
  const createMutation = { isPending: false, mutateAsync: vi.fn() };
  const updateMutation = { isPending: false, mutateAsync: vi.fn() };
  const simulationMutation = { isPending: false, mutateAsync: vi.fn() };

  beforeEach(() => {
    vi.mocked(useRouter).mockReturnValue({
      pathname: '/agentops/metric-domains',
      search: '',
      sessionId: null,
      navigate,
    });
    vi.mocked(useMetricDomainsOverview).mockReturnValue({
      data: overview,
      isLoading: false,
      isError: false,
      isFetching: false,
      refetch: vi.fn(),
    } as ReturnType<typeof useMetricDomainsOverview>);
    vi.mocked(useMetricCatalogSearch).mockReturnValue({
      data: {
        items: [],
        groups: [],
        facets: {
          statuses: [],
          hardGate: [],
          domains: [
            { value: 'support', count: 2 },
            { value: 'security', count: 4 },
            { value: 'developer', count: 3 },
          ],
          profiles: [],
        },
        pageMeta: {
          total: 9,
          offset: 0,
          limit: 1,
          returned: 0,
          hasMore: false,
        },
      },
      isLoading: false,
      isError: false,
      isFetching: false,
      refetch: vi.fn(),
    } as ReturnType<typeof useMetricCatalogSearch>);
    vi.mocked(useCreateMetricDomain).mockReturnValue(createMutation as ReturnType<typeof useCreateMetricDomain>);
    vi.mocked(useUpdateMetricDomain).mockReturnValue(updateMutation as ReturnType<typeof useUpdateMetricDomain>);
    vi.mocked(useRunMetricDomainSimulation).mockReturnValue(simulationMutation as ReturnType<typeof useRunMetricDomainSimulation>);
    simulationMutation.mutateAsync.mockResolvedValue(simulationResult);
  });

  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('показывает русскоязычный каталог доменов и правую панель без export/import', () => {
    render(<MetricDomainsPage />);

    expect(screen.getByRole('heading', { name: 'Домены метрик' })).toBeTruthy();
    expect(screen.getAllByText('Клиентская поддержка').length).toBeGreaterThan(0);
    expect(screen.getByText('Связанные профили оценки')).toBeTruthy();
    expect(screen.getByText('Поддерживаемые типы агентов')).toBeTruthy();
    expect(screen.queryByText(/export|import|экспорт|импорт/i)).toBeNull();
  });

  it('запускает симуляцию через доменный endpoint без подстановки целевых значений', async () => {
    const user = userEvent.setup();
    render(<MetricDomainsPage />);

    await user.click(screen.getByRole('button', { name: /Запустить симуляцию/i }));

    expect(simulationMutation.mutateAsync).toHaveBeenCalledWith({
      domainCode: 'customer-support',
      payload: expect.objectContaining({
        includeDecisionSummary: true,
        includeFormulaExplanation: true,
        createdBy: 'qa-owner',
      }),
    });
    expect(simulationMutation.mutateAsync.mock.calls[0][0].payload).not.toHaveProperty('metricValues');
    await waitFor(() => expect(screen.getByText('91%')).toBeTruthy());
  });

  it('обновляет маршрут при выборе домена, поиске и фильтрах', async () => {
    const user = userEvent.setup();
    render(<MetricDomainsPage />);

    await user.click(screen.getByRole('button', { name: /Безопасность/i }));
    await user.type(screen.getByPlaceholderText('Поиск доменов и профилей...'), 'security');
    const filters = screen.getAllByRole('combobox');
    await user.selectOptions(filters[0], 'technical');
    await user.selectOptions(filters[1], 'active');

    await waitFor(() => {
      const navigations = navigate.mock.calls.map(([url]) => String(url));
      expect(navigations.some((url) => url.includes('domainCode=security'))).toBe(true);
      expect(navigations.some((url) => url.includes('query=security'))).toBe(true);
      expect(navigations.some((url) => url.includes('type=technical'))).toBe(true);
      expect(navigations.some((url) => url.includes('status=active'))).toBe(true);
    });
  });

  it('переключает вкладки правой панели', async () => {
    const user = userEvent.setup();
    render(<MetricDomainsPage />);

    await user.click(screen.getByRole('tab', { name: 'Конфигурация' }));
    expect(screen.getByText('Жесткие условия')).toBeTruthy();

    await user.click(screen.getByRole('tab', { name: 'Наследование' }));
    expect(screen.getByText('Сводка наследования')).toBeTruthy();

    await user.click(screen.getByRole('tab', { name: 'История изменений' }));
    expect(screen.getByText('Изменение домена')).toBeTruthy();
  });

  it('создает и редактирует домен через command hooks', async () => {
    const user = userEvent.setup();
    createMutation.mutateAsync.mockResolvedValueOnce(undefined);
    updateMutation.mutateAsync.mockResolvedValueOnce(undefined);
    render(<MetricDomainsPage />);

    await user.click(screen.getByRole('button', { name: 'Создать домен' }));
    await user.type(screen.getByPlaceholderText('customer-support'), 'finance');
    await user.type(screen.getByPlaceholderText('Поддержка клиентов'), 'Финансы');
    await user.click(screen.getByRole('button', { name: 'Сохранить' }));

    await waitFor(() => expect(createMutation.mutateAsync).toHaveBeenCalledWith(expect.objectContaining({
      code: 'finance',
      name: 'Финансы',
      createProfile: true,
    })));

    await user.click(await screen.findByRole('button', { name: 'Редактировать домен' }));
    const nameInput = screen.getByDisplayValue('Клиентская поддержка');
    await user.clear(nameInput);
    await user.type(nameInput, 'Поддержка клиентов');
    await user.click(screen.getByRole('button', { name: 'Сохранить' }));

    await waitFor(() => expect(updateMutation.mutateAsync).toHaveBeenCalledWith({
      domainCode: 'customer-support',
      payload: expect.objectContaining({
        name: 'Поддержка клиентов',
        updatedBy: 'qa-owner',
      }),
    }));
  });

  it('показывает индикатор обновления деталей при смене домена', async () => {
    vi.mocked(useRouter).mockReturnValue({
      pathname: '/agentops/metric-domains',
      search: '?domainCode=customer-support',
      sessionId: null,
      navigate,
    });
    vi.mocked(useMetricDomainsOverview).mockReturnValue({
      data: overview,
      isLoading: false,
      isError: false,
      isFetching: true,
      refetch: vi.fn(),
    } as ReturnType<typeof useMetricDomainsOverview>);

    render(<MetricDomainsPage />);

    expect(screen.getByText('Обновление деталей домена...')).toBeTruthy();
  });
});
