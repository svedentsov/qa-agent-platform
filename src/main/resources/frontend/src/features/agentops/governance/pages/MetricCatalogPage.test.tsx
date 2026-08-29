import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { cleanup, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { agentOpsGovernanceApi } from '../api/agentOpsGovernanceApi';
import { MetricCatalogPage } from './MetricCatalogPage';
import { RouterProvider } from '../../../../hooks/useRouter';
import { DEFAULT_USER_PROFILE, useUserStore } from '../../../../state/useUserStore';

vi.mock('../api/agentOpsGovernanceApi', () => ({
  agentOpsGovernanceApi: {
    searchMetricCatalog: vi.fn(),
    getMetricDetail: vi.fn(),
    createMetricDefinition: vi.fn(),
    updateMetricDetail: vi.fn(),
    updateMetricDefinition: vi.fn(),
    updateMetricStatus: vi.fn(),
    getMetricDomainsOverview: vi.fn(),
  },
}));

const metric = {
  id: 'metric-1',
  code: 'accuracy',
  name: 'Accuracy',
  shortName: 'Accuracy',
  description: 'Accuracy metric',
  whatMeasures: 'Correct facts',
  groupId: 'group-1',
  groupCode: 'quality',
  groupName: 'Quality',
  unit: 'ratio',
  direction: 'higher_is_better',
  defaultAggregation: 'average',
  sourceType: 'evaluation',
  signalSource: 'manual',
  formula: 'correct / total',
  normalization: 'min_max',
  passThreshold: 0.8,
  warnThreshold: 0.6,
  failThreshold: 0.4,
  defaultHardGate: false,
  status: 'active',
  owner: 'agentops',
  tags: ['accuracy'],
  domains: [],
  profiles: [],
  examples: [],
  active: true,
};

const catalog = {
  items: [metric],
  groups: [
    {
      id: 'group-1',
      code: 'quality',
      name: 'Quality',
      displayNameRu: 'Качество ответов',
      sortOrder: 10,
      active: true,
      metricCount: 1,
    },
  ],
  facets: {
    statuses: [{ value: 'active', count: 1 }],
    hardGate: [{ value: 'false', count: 1 }],
    domains: [],
    profiles: [],
  },
  pageMeta: {
    offset: 0,
    limit: 200,
    returned: 1,
    total: 1,
    hasMore: false,
  },
};

const metricDomainsOverview = {
  domains: [
    {
      domainId: 'domain-support',
      domainCode: 'customer-support',
      domainName: 'Клиентская поддержка',
      description: 'Домен качества поддержки',
      domainType: 'business',
      domainTypeLabel: 'Бизнес',
      parentDomainCode: null,
      parentDomainName: null,
      activeMetricCount: 1,
      scoringModelLabel: 'Support Quality',
      selectedProfileId: 'profile-support',
      selectedVersionId: 'version-support',
      thresholds: {
        pass: 85,
        warn: 70,
        fail: 50,
      },
      verdictPolicyLabel: 'Взвешенное большинство',
      inheritance: {
        enabled: false,
        inheritedCount: 0,
        localCount: 1,
        overriddenCount: 0,
        inheritedPercent: 0,
      },
      overrideCount: 0,
      conflictCount: 0,
      lastChangedAt: '2026-05-14T08:00:00Z',
      status: 'active',
    },
  ],
  selectedDomainCode: 'customer-support',
  inspector: null,
  summary: {
    totalDomains: 1,
    activeDomains: 1,
    draftDomains: 0,
    businessDomains: 1,
    technicalDomains: 0,
    internalDomains: 0,
    totalActiveMetrics: 1,
    totalConflicts: 0,
  },
  filters: {
    domainTypes: ['business'],
    statuses: ['active'],
    environments: [],
    profileKinds: [],
  },
};

const metricDomainInspector = {
  domain: metricDomainsOverview.domains[0],
  relatedProfiles: [
    {
      id: 'profile-support',
      projectId: null,
      name: 'Support Quality',
      profileCode: 'support-quality',
      profileKind: 'business',
      status: 'active',
      baseProfile: true,
      starred: true,
      overrideCount: 0,
      conflictCount: 0,
      draftVersionId: 'version-support',
      publishedVersionId: null,
      selectedVersionId: 'version-support',
      selectedVersionStatus: 'draft',
      supportedAgentTypes: ['support-agent'],
      updatedAt: '2026-05-14T08:00:00Z',
    },
  ],
  supportedAgentTypes: [
    {
      name: 'Support Agent',
      description: 'Агент поддержки',
      level: 'L3',
      category: 'Support',
      tags: ['support'],
      supported: true,
    },
  ],
  metricGroups: [
    {
      groupId: 'group-quality',
      groupCode: 'quality',
      groupName: 'Quality',
      groupColor: 'hsl(var(--info))',
      weightPercent: 100,
      metricCount: 1,
      metrics: [
        {
          metricId: 'metric-1',
          metricCode: 'accuracy',
          metricName: 'Accuracy',
          weightPercent: 100,
          targetValue: 0.9,
          warnThreshold: 0.7,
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
    scoreScale: 'percent',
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
      label: 'Домен обновлен',
      createdAt: '2026-05-14T08:00:00Z',
    },
  ],
  editable: true,
};

const metricDomainsOverviewWithInspector = {
  ...metricDomainsOverview,
  inspector: metricDomainInspector,
};

const renderPage = () => {
  window.history.pushState({}, '', '/agentops/metric-catalog');
  const queryClient = new QueryClient({
    defaultOptions: {
      queries: { retry: false },
      mutations: { retry: false },
    },
  });
  return render(
    <QueryClientProvider client={queryClient}>
      <RouterProvider>
        <MetricCatalogPage />
      </RouterProvider>
    </QueryClientProvider>
  );
};

describe('MetricCatalogPage', () => {
  beforeEach(() => {
    useUserStore.setState({
      user: DEFAULT_USER_PROFILE,
      status: 'authenticated',
      isAuthenticated: true,
    });
    vi.mocked(agentOpsGovernanceApi.getMetricDomainsOverview).mockImplementation(async (query = {}) =>
      query.domainCode ? metricDomainsOverviewWithInspector : metricDomainsOverview
    );
  });

  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('opens create metric modal and submits payload', async () => {
    const user = userEvent.setup();
    vi.mocked(agentOpsGovernanceApi.searchMetricCatalog).mockResolvedValue(catalog);
    vi.mocked(agentOpsGovernanceApi.getMetricDetail).mockResolvedValue({
      metric,
      group: catalog.groups[0],
      scenarios: [],
      latestResult: null,
      trend: [],
      auditHistory: [],
    });
    vi.mocked(agentOpsGovernanceApi.createMetricDefinition).mockResolvedValue({
      ...metric,
      id: 'metric-2',
      code: 'clarity',
      name: 'Clarity',
    });

    renderPage();

    expect((await screen.findAllByText('Accuracy')).length).toBeGreaterThan(0);
    expect(agentOpsGovernanceApi.searchMetricCatalog).toHaveBeenCalledWith(
      expect.objectContaining({
        groupCode: undefined,
        hardGate: undefined,
        profile: undefined,
        status: 'active',
      })
    );
    await user.click(screen.getByRole('button', { name: /Новая метрика/ }));
    const createDialog = await screen.findByRole('dialog', { name: 'Новая метрика' });
    await user.type(within(createDialog).getByRole('textbox', { name: /^Код$/ }), 'clarity');
    await user.type(within(createDialog).getByRole('textbox', { name: /^Название/ }), 'Clarity');
    await user.click(within(createDialog).getByRole('button', { name: 'Сохранить' }));

    await waitFor(() => {
      expect(agentOpsGovernanceApi.createMetricDefinition).toHaveBeenCalledWith(
        expect.objectContaining({
          code: 'clarity',
          name: 'Clarity',
          groupCode: 'quality',
          status: 'active',
        })
      );
    });
  });

  it('keeps all metrics count stable when switching groups', async () => {
    const user = userEvent.setup();
    const reliabilityMetric = {
      ...metric,
      id: 'metric-2',
      code: 'stability',
      name: 'Stability',
      shortName: 'Stability',
      groupId: 'group-2',
      groupCode: 'reliability',
      groupName: 'Reliability',
    };
    const fullCatalog = {
      ...catalog,
      items: [metric, reliabilityMetric],
      groups: [
        {
          ...catalog.groups[0],
          metricCount: 1,
        },
        {
          id: 'group-2',
          code: 'reliability',
          name: 'Reliability',
          displayNameRu: 'Надежность',
          sortOrder: 20,
          active: true,
          metricCount: 2,
        },
      ],
      pageMeta: {
        ...catalog.pageMeta,
        returned: 2,
        total: 3,
      },
    };
    const qualityCatalog = {
      ...fullCatalog,
      items: [metric],
      pageMeta: {
        ...fullCatalog.pageMeta,
        returned: 1,
        total: 1,
      },
    };
    vi.mocked(agentOpsGovernanceApi.searchMetricCatalog).mockImplementation(async (query = {}) =>
      query.groupCode === 'quality' ? qualityCatalog : fullCatalog
    );
    vi.mocked(agentOpsGovernanceApi.getMetricDetail).mockResolvedValue({
      metric,
      group: catalog.groups[0],
      scenarios: [],
      latestResult: null,
      trend: [],
      auditHistory: [],
    });

    renderPage();

    const groupSelect = await screen.findByRole('combobox', { name: 'Группа' });
    expect(within(groupSelect).getByRole('option', { name: 'Все метрики (3)' })).toBeTruthy();
    await user.selectOptions(groupSelect, 'quality');

    await waitFor(() => {
      expect(agentOpsGovernanceApi.searchMetricCatalog).toHaveBeenCalledWith(
        expect.objectContaining({ groupCode: 'quality' })
      );
    });
    expect(within(groupSelect).getByRole('option', { name: 'Все метрики (3)' })).toBeTruthy();
  });
  it('renders operational detail tabs from extended metric detail', async () => {
    const user = userEvent.setup();
    vi.mocked(agentOpsGovernanceApi.searchMetricCatalog).mockResolvedValue(catalog);
    vi.mocked(agentOpsGovernanceApi.getMetricDetail).mockResolvedValue({
      metric,
      group: catalog.groups[0],
      scenarios: [
        {
          id: 'scenario-1',
          code: 'happy_path',
          name: 'Happy path',
          inputExample: { request: 'What is Paris?' },
          expectedOutput: { answer: 'Paris' },
          sampleScore: 0.97,
          source: 'curated',
          sortOrder: 1,
        },
      ],
      examples: [
        {
          id: 'example-1',
          name: 'Capital example',
          request: 'Capital of France?',
          expectedAnswer: 'Paris',
          score: 1,
          source: 'curated',
        },
      ],
      effectiveThresholds: [
        {
          profileCode: 'default',
          passThreshold: 0.8,
          warnThreshold: 0.6,
          failThreshold: 0.4,
          hardGate: false,
          source: 'metric_default',
        },
      ],
      relatedRuns: [
        {
          runId: 'run-1',
          metricResultId: 'result-1',
          agentName: 'Support Agent',
          normalizedScore: 0.93,
          status: 'PASS',
        },
      ],
      usage: {
        evaluationModelCount: 1,
        modelVersionCount: 2,
        publishedModelVersionCount: 1,
        scorecardCount: 3,
        metricResultCount: 4,
        sourceCount: 1,
        domainCount: 1,
        profileCount: 1,
        thresholdProfileCount: 1,
        scenarioCount: 1,
        usedInPublishedModel: true,
        hasHardGate: false,
        hasRecentFailures: false,
      },
      changeHistory: [
        {
          id: 'event-1',
          action: 'detail_update',
          actor: 'frontend',
          changedFields: ['formula'],
          details: {},
          createdAt: '2026-04-30T09:00:00Z',
        },
      ],
      latestResult: null,
      trend: [],
      auditHistory: [],
    });

    renderPage();

    expect((await screen.findAllByText('Accuracy')).length).toBeGreaterThan(0);
    await user.click(screen.getByRole('row', { name: /Accuracy, active/ }));
    await user.click(await screen.findByRole('tab', { name: 'Примеры' }));
    expect(await screen.findByText('Capital example')).toBeTruthy();

    await user.click(screen.getByRole('tab', { name: 'Пороги' }));
    expect(await screen.findByText('default')).toBeTruthy();

    await user.click(screen.getByRole('tab', { name: 'Использование' }));
    expect(await screen.findByText('Support Agent')).toBeTruthy();

    expect(screen.queryByText(/Import/i)).toBeNull();
    expect(screen.queryByText(/Export/i)).toBeNull();
  });

  it('opens metric risk dashboard from catalog actions', async () => {
    const user = userEvent.setup();
    vi.mocked(agentOpsGovernanceApi.searchMetricCatalog).mockResolvedValue(catalog);
    vi.mocked(agentOpsGovernanceApi.getMetricDetail).mockResolvedValue({
      metric,
      group: catalog.groups[0],
      scenarios: [],
      latestResult: null,
      trend: [],
      auditHistory: [],
    });

    renderPage();

    expect((await screen.findAllByText('Accuracy')).length).toBeGreaterThan(0);
    await user.click(screen.getByRole('button', { name: /Открыть дашборд риска для Accuracy/ }));

    expect(window.location.pathname).toBe('/agentops/metrics/accuracy/risk-dashboard');
  });

  it('filters by metric domain and opens domain info from metric chips', async () => {
    const user = userEvent.setup();
    const metricWithDomain = {
      ...metric,
      domains: ['customer-support'],
    };
    vi.mocked(agentOpsGovernanceApi.searchMetricCatalog).mockResolvedValue({
      ...catalog,
      items: [metricWithDomain],
      facets: {
        ...catalog.facets,
        domains: [{ value: 'customer-support', count: 1 }],
      },
    });
    vi.mocked(agentOpsGovernanceApi.getMetricDetail).mockResolvedValue({
      metric: metricWithDomain,
      group: catalog.groups[0],
      domains: [{ code: 'customer-support', name: 'Клиентская поддержка' }],
      scenarios: [],
      latestResult: null,
      trend: [],
      auditHistory: [],
    });

    renderPage();

    expect((await screen.findAllByRole('button', { name: /Клиентская поддержка/ })).length).toBeGreaterThan(0);
    await user.selectOptions(screen.getByLabelText('Домен'), 'customer-support');

    await waitFor(() => {
      expect(agentOpsGovernanceApi.searchMetricCatalog).toHaveBeenCalledWith(
        expect.objectContaining({ domain: 'customer-support' })
      );
    });

    await user.click(screen.getAllByRole('button', { name: /Клиентская поддержка/ })[0]);
    expect(window.location.pathname).toBe('/agentops/metric-catalog');
    await waitFor(() => {
      expect(agentOpsGovernanceApi.getMetricDomainsOverview).toHaveBeenCalledWith(
        expect.objectContaining({ domainCode: 'customer-support' })
      );
    });
    expect(await screen.findByText(/Информация о домене/)).toBeTruthy();
    expect(screen.getAllByText('Support Quality').length).toBeGreaterThan(0);
    expect(screen.getByText('Назначенные группы метрик')).toBeTruthy();

    await user.click(screen.getByRole('button', { name: /Открыть раздел домена/ }));
    expect(window.location.pathname).toBe('/agentops/metric-domains');
    expect(window.location.search).toContain('domainCode=customer-support');
  });

  it('edits existing metric through full detail endpoint', async () => {
    const user = userEvent.setup();
    vi.mocked(agentOpsGovernanceApi.searchMetricCatalog).mockResolvedValue(catalog);
    vi.mocked(agentOpsGovernanceApi.getMetricDetail).mockResolvedValue({
      metric,
      group: catalog.groups[0],
      scenarios: [],
      examples: [],
      effectiveThresholds: [],
      relatedRuns: [],
      usage: null,
      changeHistory: [],
      latestResult: null,
      trend: [],
      auditHistory: [],
    });
    vi.mocked(agentOpsGovernanceApi.updateMetricDetail).mockResolvedValue({
      metric: {
        ...metric,
        name: 'Accuracy Updated',
      },
      group: catalog.groups[0],
      scenarios: [],
      examples: [],
      effectiveThresholds: [],
      relatedRuns: [],
      usage: null,
      changeHistory: [],
      latestResult: null,
      trend: [],
      auditHistory: [],
    });

    renderPage();

    expect((await screen.findAllByText('Accuracy')).length).toBeGreaterThan(0);
    await user.click(screen.getByRole('row', { name: /Accuracy, active/ }));
    await user.click(screen.getByRole('button', { name: 'Редактировать метрику' }));
    const editDialog = await screen.findByRole('dialog', { name: 'Редактировать метрику' }, { timeout: 3_000 });
    await waitFor(() => expect(editDialog.getAttribute('aria-hidden')).not.toBe('true'));
    const nameInput = within(editDialog).getByRole('textbox', { name: /^Название/ });
    await user.clear(nameInput);
    await user.type(nameInput, 'Accuracy Updated');
    await user.click(within(editDialog).getByRole('button', { name: 'Сохранить' }));

    await waitFor(() => {
      expect(agentOpsGovernanceApi.updateMetricDetail).toHaveBeenCalledWith(
        'metric-1',
        expect.objectContaining({
          metric: expect.objectContaining({
            name: 'Accuracy Updated',
            code: 'accuracy',
            groupCode: 'quality',
          }),
          domains: [],
          profiles: [],
        })
      );
      expect(vi.mocked(agentOpsGovernanceApi.updateMetricDetail).mock.calls[0][1]).toHaveProperty('changedBy', expect.any(String));
    });
    expect(agentOpsGovernanceApi.updateMetricDefinition).not.toHaveBeenCalled();
  });
});
