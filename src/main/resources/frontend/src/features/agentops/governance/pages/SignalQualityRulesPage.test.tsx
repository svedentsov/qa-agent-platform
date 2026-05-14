import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { cleanup, fireEvent, render, screen, within } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import {
  useMetricDomainsOverview,
  useSignalQualityHistory,
  useSignalQualityReferences,
  useSignalQualityRules,
} from '../hooks/useAgentOpsGovernanceQueries';
import { SignalQualityRulesPage } from './SignalQualityRulesPage';

vi.mock('../hooks/useAgentOpsGovernanceQueries', () => ({
  useMetricDomainsOverview: vi.fn(),
  useSignalQualityHistory: vi.fn(),
  useSignalQualityReferences: vi.fn(),
  useSignalQualityRules: vi.fn(),
}));

const renderPage = () => {
  const queryClient = new QueryClient({
    defaultOptions: {
      queries: { retry: false },
      mutations: { retry: false },
    },
  });
  return render(
    <QueryClientProvider client={queryClient}>
      <SignalQualityRulesPage />
    </QueryClientProvider>
  );
};

describe('SignalQualityRulesPage', () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('renders rule rows with domain labels without crashing', () => {
    vi.mocked(useSignalQualityRules).mockReturnValue({
      data: {
        items: [
          {
            id: 'rule-1',
            code: 'required-signal',
            name: 'Обязательный сигнал',
            description: 'Проверяет наличие сигнала',
            signalCode: 'accuracy',
            conditionType: 'must_be_present',
            conditionConfig: {},
            severity: 'critical',
            action: 'block_metric_calculation',
            domain: 'customer-support',
            groupId: null,
            groupCode: null,
            groupName: null,
            metricCodes: ['accuracy'],
            enabled: true,
            lastTriggeredAt: null,
            createdAt: null,
            updatedAt: null,
            changedBy: null,
          },
        ],
        facets: {
          domains: [
            { value: 'customer-support', count: 1 },
            { value: 'legacy-scope', count: 2 },
          ],
          severities: [{ value: 'critical', count: 1 }],
          actions: [{ value: 'block_metric_calculation', count: 1 }],
          enabled: [{ value: 'true', count: 1 }],
        },
        pageMeta: {
          offset: 0,
          limit: 200,
          returned: 1,
          total: 1,
          hasMore: false,
        },
      },
      isLoading: false,
      isError: false,
    } as unknown as ReturnType<typeof useSignalQualityRules>);
    vi.mocked(useSignalQualityReferences).mockReturnValue({
      data: { groups: [], profiles: [] },
      isLoading: false,
    } as unknown as ReturnType<typeof useSignalQualityReferences>);
    vi.mocked(useSignalQualityHistory).mockReturnValue({
      data: [],
      isLoading: false,
    } as unknown as ReturnType<typeof useSignalQualityHistory>);
    vi.mocked(useMetricDomainsOverview).mockReturnValue({
      data: {
        domains: [
          {
            domainId: 'domain-1',
            domainCode: 'customer-support',
            domainName: 'Клиентская поддержка',
            domainType: 'business',
            activeMetricCount: 1,
            overrideCount: 0,
            conflictCount: 0,
            status: 'active',
          },
          {
            domainId: 'domain-2',
            domainCode: 'compliance',
            domainName: 'Compliance',
            domainType: 'business',
            activeMetricCount: 3,
            overrideCount: 0,
            conflictCount: 0,
            status: 'active',
          },
        ],
        selectedDomainCode: null,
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
      },
      isLoading: false,
    } as unknown as ReturnType<typeof useMetricDomainsOverview>);

    renderPage();

    expect(screen.getByRole('option', { name: 'Compliance' })).toBeTruthy();
    expect(screen.queryByRole('option', { name: 'legacy-scope (2)' })).toBeNull();

    fireEvent.click(screen.getByRole('button', { name: 'Создать правило' }));
    const dialog = screen.getByRole('dialog', { name: 'Правило качества сигнала' });
    expect(within(dialog).getByRole('option', { name: 'Compliance' })).toBeTruthy();

    expect(screen.getByText('Обязательный сигнал')).toBeTruthy();
    expect(screen.getAllByText('Клиентская поддержка').length).toBeGreaterThan(0);
  });
});
