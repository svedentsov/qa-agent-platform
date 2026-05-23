import { cleanup, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { RouterProvider } from '../../../../hooks/useRouter';
import { useEvaluationModels, useMetricsHub } from '../hooks/useAgentOpsGovernanceQueries';
import { MetricsHubPage } from './MetricsHubPage';

vi.mock('../hooks/useAgentOpsGovernanceQueries', () => ({
  useEvaluationModels: vi.fn(),
  useMetricsHub: vi.fn(),
}));

describe('MetricsHubPage', () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('marks invalid date range and does not send it to the dashboard query', async () => {
    const user = userEvent.setup();
    vi.mocked(useEvaluationModels).mockReturnValue({ data: [] } as ReturnType<typeof useEvaluationModels>);
    vi.mocked(useMetricsHub).mockReturnValue({
      data: undefined,
      isLoading: false,
      isFetching: false,
      error: null,
      refetch: vi.fn(),
    } as unknown as ReturnType<typeof useMetricsHub>);

    const { container } = render(
      <RouterProvider>
        <MetricsHubPage />
      </RouterProvider>
    );
    const dateInputs = Array.from(container.querySelectorAll<HTMLInputElement>('input[type="date"]'));

    await user.clear(dateInputs[0]);
    await user.type(dateInputs[0], '2026-04-25');
    await user.clear(dateInputs[1]);
    await user.type(dateInputs[1], '2026-04-01');

    expect(dateInputs[0].getAttribute('aria-invalid')).toBe('true');
    expect(dateInputs[1].getAttribute('aria-invalid')).toBe('true');
    expect(screen.getAllByText('Дата окончания должна быть не раньше даты начала').length).toBeGreaterThan(0);

    await waitFor(() => {
      expect(vi.mocked(useMetricsHub).mock.calls.at(-1)?.[0]).toEqual(
        expect.objectContaining({
          start: undefined,
          end: undefined,
          compareStart: undefined,
          compareEnd: undefined,
        })
      );
    });
  });
});
