import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { cleanup, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { agentOpsGovernanceApi } from '../api/agentOpsGovernanceApi';
import { useDomainProfilesWorkspace, useSourceHealth } from '../hooks/useAgentOpsGovernanceQueries';
import { SourceHealthPage } from './SourceHealthPage';

vi.mock('../hooks/useAgentOpsGovernanceQueries', () => ({
  useDomainProfilesWorkspace: vi.fn(),
  useSourceHealth: vi.fn(),
}));

vi.mock('../api/agentOpsGovernanceApi', () => ({
  agentOpsGovernanceApi: {
    recalculateSourceHealth: vi.fn(),
  },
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
      <SourceHealthPage />
    </QueryClientProvider>
  );
};

describe('SourceHealthPage', () => {
  afterEach(() => {
    cleanup();
    vi.restoreAllMocks();
    vi.clearAllMocks();
  });

  it('sends dashboard filters from source, domain, risk and problem controls', async () => {
    const user = userEvent.setup();
    vi.mocked(useDomainProfilesWorkspace).mockReturnValue({
      data: {
        domains: [
          {
            id: 'domain-security',
            code: 'security',
            name: 'Security Label',
            description: null,
            parentCode: null,
            sortOrder: 1,
            profileCount: 1,
            conflictCount: 0,
          },
          {
            id: 'domain-customer-support',
            code: 'customer-support',
            name: 'Customer Support Label',
            description: null,
            parentCode: null,
            sortOrder: 2,
            profileCount: 1,
            conflictCount: 0,
          },
        ],
      },
    } as unknown as ReturnType<typeof useDomainProfilesWorkspace>);
    vi.mocked(useSourceHealth).mockReturnValue({
      data: {
        filters: {
          environments: ['all', 'prod', 'unknown'],
          domains: ['Security', 'Raw Only'],
          riskLevels: ['all', 'high'],
          sources: [{ sourceId: '50000000-0000-0000-0000-000000000001', code: 'security_events', name: 'Security Events' }],
        },
        sources: [
          {
            sourceId: '50000000-0000-0000-0000-000000000001',
            code: 'security_events',
            name: 'Security Events',
            sourceType: 'event_stream',
            healthScore: 91,
            riskLevel: 'low',
            signalsCount: 12,
            metricsUsedCount: 3,
            completenessPercent: 99,
            freshnessP95Seconds: 120,
            errorRatePercent: 0.1,
            domains: ['security', 'Raw Only'],
          },
        ],
        events: [],
      },
      isLoading: false,
      isFetching: false,
      error: null,
      refetch: vi.fn(),
    } as unknown as ReturnType<typeof useSourceHealth>);

    renderPage();

    expect(screen.getAllByText('Security Label').length).toBeGreaterThan(0);
    expect(screen.getByRole('option', { name: 'Customer Support Label' })).toBeTruthy();
    expect(screen.getByRole('option', { name: 'Не задано' })).toBeTruthy();
    expect(screen.queryByRole('option', { name: 'Raw Only' })).toBeNull();
    expect(screen.queryByText('Raw Only')).toBeNull();

    await user.selectOptions(screen.getByLabelText('Окружение'), 'prod');
    await user.selectOptions(screen.getByLabelText('Источник'), '50000000-0000-0000-0000-000000000001');
    await user.selectOptions(screen.getByLabelText('Домен'), 'security');
    await user.selectOptions(screen.getByLabelText('Риск'), 'high');
    await user.click(screen.getByLabelText('Только с проблемами'));

    await waitFor(() => {
      const calls = vi.mocked(useSourceHealth).mock.calls;
      expect(calls[calls.length - 1]?.[0]).toEqual(
        expect.objectContaining({
          sourceId: '50000000-0000-0000-0000-000000000001',
          environment: 'prod',
          domain: 'security',
          riskLevel: 'high',
          problemOnly: true,
          openOnly: true,
          limit: 25,
        })
      );
    });
  });

  it('clamps event limit before sending query parameters', async () => {
    const user = userEvent.setup();
    vi.mocked(useDomainProfilesWorkspace).mockReturnValue({
      data: { domains: [] },
    } as unknown as ReturnType<typeof useDomainProfilesWorkspace>);
    vi.mocked(useSourceHealth).mockReturnValue({
      data: { sources: [], events: [] },
      isLoading: false,
      isFetching: false,
      error: null,
      refetch: vi.fn(),
    } as unknown as ReturnType<typeof useSourceHealth>);
    vi.mocked(agentOpsGovernanceApi.recalculateSourceHealth).mockResolvedValue(0);

    renderPage();

    const limitInput = screen.getByLabelText('Лимит');
    await user.clear(limitInput);
    await user.type(limitInput, '500');

    await waitFor(() => {
      const calls = vi.mocked(useSourceHealth).mock.calls;
      expect(calls[calls.length - 1]?.[0]).toEqual(
        expect.objectContaining({
          limit: 100,
        })
      );
    });
  });
});
