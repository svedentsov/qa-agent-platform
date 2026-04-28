import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { cleanup, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { agentOpsGovernanceApi } from '../api/agentOpsGovernanceApi';
import { useSourceHealth } from '../hooks/useAgentOpsGovernanceQueries';
import { SourceHealthPage } from './SourceHealthPage';

vi.mock('../hooks/useAgentOpsGovernanceQueries', () => ({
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
    vi.mocked(useSourceHealth).mockReturnValue({
      data: {
        filters: {
          environments: ['all', 'prod'],
          domains: ['Security'],
          riskLevels: ['all', 'high'],
          sources: [{ sourceId: '50000000-0000-0000-0000-000000000001', code: 'security_events', name: 'Security Events' }],
        },
        sources: [],
        events: [],
      },
      isLoading: false,
      isFetching: false,
      error: null,
      refetch: vi.fn(),
    } as unknown as ReturnType<typeof useSourceHealth>);

    renderPage();

    await user.selectOptions(screen.getByLabelText('Окружение'), 'prod');
    await user.selectOptions(screen.getByLabelText('Источник'), '50000000-0000-0000-0000-000000000001');
    await user.selectOptions(screen.getByLabelText('Домен'), 'Security');
    await user.selectOptions(screen.getByLabelText('Риск'), 'high');
    await user.click(screen.getByLabelText('Только с проблемами'));

    await waitFor(() => {
      expect(vi.mocked(useSourceHealth).mock.calls.at(-1)?.[0]).toEqual(
        expect.objectContaining({
          sourceId: '50000000-0000-0000-0000-000000000001',
          environment: 'prod',
          domain: 'Security',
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
      expect(vi.mocked(useSourceHealth).mock.calls.at(-1)?.[0]).toEqual(
        expect.objectContaining({
          limit: 100,
        })
      );
    });
  });
});
