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

  it('marks invalid source UUID and does not send it to the dashboard query', async () => {
    const user = userEvent.setup();
    vi.mocked(useSourceHealth).mockReturnValue({
      data: { sources: [], events: [] },
      isLoading: false,
      isFetching: false,
      error: null,
      refetch: vi.fn(),
    } as unknown as ReturnType<typeof useSourceHealth>);

    renderPage();

    const sourceInput = screen.getByLabelText('UUID источника');
    await user.type(sourceInput, 'not-a-uuid');

    expect(sourceInput.getAttribute('aria-invalid')).toBe('true');
    expect(screen.getAllByText('UUID источника должен быть в формате 00000000-0000-0000-0000-000000000000').length).toBeGreaterThan(0);

    await waitFor(() => {
      expect(vi.mocked(useSourceHealth).mock.calls.at(-1)?.[0]).toEqual(
        expect.objectContaining({
          sourceId: undefined,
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
