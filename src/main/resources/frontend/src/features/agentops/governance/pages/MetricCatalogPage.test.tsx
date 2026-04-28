import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { cleanup, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { agentOpsGovernanceApi } from '../api/agentOpsGovernanceApi';
import { MetricCatalogPage } from './MetricCatalogPage';

vi.mock('../api/agentOpsGovernanceApi', () => ({
  agentOpsGovernanceApi: {
    searchMetricCatalog: vi.fn(),
    getMetricDetail: vi.fn(),
    createMetricDefinition: vi.fn(),
    updateMetricDefinition: vi.fn(),
    updateMetricStatus: vi.fn(),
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

const renderPage = () => {
  const queryClient = new QueryClient({
    defaultOptions: {
      queries: { retry: false },
      mutations: { retry: false },
    },
  });
  return render(
    <QueryClientProvider client={queryClient}>
      <MetricCatalogPage />
    </QueryClientProvider>
  );
};

describe('MetricCatalogPage', () => {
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
    await user.type(screen.getByLabelText('Код'), 'clarity');
    await user.type(screen.getByLabelText('Название'), 'Clarity');
    await user.click(screen.getByRole('button', { name: 'Сохранить' }));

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

    expect(await screen.findByRole('button', { name: 'Все метрики 3' })).toBeTruthy();
    await user.click(screen.getByRole('button', { name: 'Качество ответов 1' }));

    await waitFor(() => {
      expect(agentOpsGovernanceApi.searchMetricCatalog).toHaveBeenCalledWith(
        expect.objectContaining({ groupCode: 'quality' })
      );
    });
    expect(screen.getByRole('button', { name: 'Все метрики 3' })).toBeTruthy();
  });
});
