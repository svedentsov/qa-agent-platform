import React from 'react';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { act, cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { useUserStore } from '../../state/useUserStore';
import { RouterProvider, useRouter } from '../../hooks/useRouter';
import { PushEvaluatorForecastPanel } from './PushEvaluatorForecastPanel';

const projectId = '10000000-0000-4000-8000-000000000001';
const evaluatorVersionId = '20000000-0000-4000-8000-000000000002';
const forecastDraftId = '30000000-0000-4000-8000-000000000003';
const mocks = vi.hoisted(() => ({ families: vi.fn(), draft: vi.fn(), forecast: vi.fn() }));
vi.mock('./pushEvaluatorForecastApi', async importOriginal => ({
  ...await importOriginal<typeof import('./pushEvaluatorForecastApi')>(),
  forecastFamilies: mocks.families,
  forecastDraft: mocks.draft,
  readEvaluatorForecast: mocks.forecast,
}));

const localDate = (daysAgo: number) => {
  const value = new Date();
  value.setDate(value.getDate() - daysAgo);
  return `${value.getFullYear()}-${String(value.getMonth() + 1).padStart(2, '0')}-${String(value.getDate()).padStart(2, '0')}`;
};

describe('evaluator forecast period', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    useUserStore.setState({ user: { id: 'forecast-reader', name: 'Reader', email: '', initials: 'R', roles: [],
      permissions: ['PUSH_QUALITY_PROFILE_READ'] } });
    mocks.families.mockResolvedValue([]);
    mocks.draft.mockResolvedValue({ id: forecastDraftId, projectId, revision: 2, status: 'DRAFT',
      form: { name: 'Профиль прогноза', evaluatorBindings: [{ evaluatorCode: 'CHECK_A', evaluatorVersionId }] } });
    mocks.forecast.mockImplementation(async selection => ({
      selection: { ...selection, evaluatorVersion: 1, references: [] },
      from: selection.from, to: selection.to,
      observedAt: new Date().toISOString(), expiresAt: new Date(Date.now() + 300_000).toISOString(),
      coverage: { state: 'NO_DATA', applicableRows: 0, scannedRows: 0, totalRows: 0 },
      calls: { mechanism: 'DETERMINISTIC' }, tokens: {}, cost: {}, reasons: [],
    }));
  });
  afterEach(cleanup);

  it('retains both dates through delayed and stale route commits, then accepts external history changes', async () => {
    const initialFrom = localDate(6), initialThrough = localDate(0), oldDay = localDate(8);
    const onContextChange = vi.fn();
    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    const view = (forecastFrom: string, forecastTo: string) => <QueryClientProvider client={queryClient}><RouterProvider>
      <PushEvaluatorForecastPanel projectId={projectId} evaluatorCode="CHECK_A" evaluatorVersionId={evaluatorVersionId}
        forecastDraftId={forecastDraftId} forecastFrom={forecastFrom} forecastTo={forecastTo}
        active dirty onContextChange={onContextChange} onClose={() => {}} />
    </RouterProvider></QueryClientProvider>;
    const { rerender } = render(view(initialFrom, initialThrough));
    const from = screen.getByLabelText('С даты', { exact: true });
    const through = screen.getByLabelText('По дату включительно', { exact: true });
    await waitFor(() => expect(screen.getByRole('button', { name: 'Рассчитать прогноз', exact: true })).toHaveProperty('disabled', false));

    // Hold both URL commits: controlled native inputs must still update immediately.
    fireEvent.change(from, { target: { value: oldDay } });
    expect(from).toHaveProperty('value', oldDay);
    fireEvent.change(through, { target: { value: oldDay } });
    expect(through).toHaveProperty('value', oldDay);
    expect(onContextChange).toHaveBeenLastCalledWith({ forecastFrom: oldDay, forecastTo: oldDay });

    // The first navigation arrives after the second edit. It must not erase it.
    rerender(view(oldDay, initialThrough));
    expect(from).toHaveProperty('value', oldDay);
    expect(through).toHaveProperty('value', oldDay);
    expect(onContextChange).toHaveBeenCalledTimes(3);
    expect(onContextChange).toHaveBeenLastCalledWith({ forecastFrom: oldDay, forecastTo: oldDay });
    fireEvent.click(screen.getByRole('button', { name: 'Рассчитать прогноз', exact: true }));
    await screen.findByRole('heading', { name: 'Нет данных', exact: true });
    const start = new Date(`${oldDay}T00:00:00`), end = new Date(start);
    end.setDate(end.getDate() + 1);
    expect(mocks.forecast).toHaveBeenLastCalledWith(expect.objectContaining({
      from: start.toISOString(), to: end.toISOString(), draftRevision: 2,
    }), expect.any(AbortSignal));

    // The current pair is acknowledged; subsequent history is authoritative again.
    rerender(view(oldDay, oldDay));
    expect(onContextChange).toHaveBeenCalledTimes(3);
    rerender(view(initialFrom, initialThrough));
    expect(from).toHaveProperty('value', initialFrom);
    expect(through).toHaveProperty('value', initialThrough);
    expect(screen.queryByRole('heading', { name: 'Нет данных', exact: true })).toBeNull();
    rerender(view(oldDay, oldDay));
    expect(from).toHaveProperty('value', oldDay);
    expect(through).toHaveProperty('value', oldDay);
    expect(onContextChange).toHaveBeenCalledTimes(3);
  });

  it('keeps an incomplete date editable and prevents calculation until it is completed', async () => {
    const onContextChange = vi.fn();
    render(<QueryClientProvider client={new QueryClient()}><RouterProvider>
      <PushEvaluatorForecastPanel projectId={projectId} evaluatorCode="CHECK_A" evaluatorVersionId={evaluatorVersionId}
        forecastDraftId={forecastDraftId} forecastFrom={localDate(6)} forecastTo={localDate(0)}
        active dirty={false} onContextChange={onContextChange} onClose={() => {}} />
    </RouterProvider></QueryClientProvider>);
    await waitFor(() => expect(screen.getByRole('button', { name: 'Рассчитать прогноз', exact: true })).toHaveProperty('disabled', false));
    const from = screen.getByLabelText('С даты', { exact: true });
    fireEvent.change(from, { target: { value: '' } });
    expect(from).toHaveProperty('value', '');
    expect(screen.getByRole('button', { name: 'Рассчитать прогноз', exact: true })).toHaveProperty('disabled', true);
    expect(onContextChange).not.toHaveBeenCalled();
    expect(mocks.forecast).not.toHaveBeenCalled();
  });

  it('synchronizes both fields on real router navigation and browser Back/Forward', async () => {
    const initialFrom = localDate(6), initialThrough = localDate(0), oldDay = localDate(8);
    const path = `/ai-agent-testing/push-quality/evaluators/CHECK_A?projectId=${projectId}&evaluatorVersionId=${evaluatorVersionId}`;
    window.history.replaceState({}, '', `${path}&forecastFrom=${initialFrom}&forecastTo=${initialThrough}`);
    const RoutedForecast = () => {
      const { search, navigate, replace } = useRouter();
      const query = new URLSearchParams(search);
      return <>
        <button onClick={() => navigate(`${path}&forecastFrom=${oldDay}&forecastTo=${oldDay}`)}>Открыть другой период</button>
        <PushEvaluatorForecastPanel projectId={projectId} evaluatorCode="CHECK_A" evaluatorVersionId={evaluatorVersionId}
          forecastDraftId={forecastDraftId} forecastFrom={query.get('forecastFrom') ?? ''} forecastTo={query.get('forecastTo') ?? ''}
          active dirty={false} onClose={() => {}} onContextChange={updates => replace(
            `${path}&${new URLSearchParams(updates as Record<string, string>)}`,
          )} />
      </>;
    };
    render(<QueryClientProvider client={new QueryClient()}><RouterProvider prepareNavigation={() => Promise.resolve()}>
      <RoutedForecast />
    </RouterProvider></QueryClientProvider>);
    const from = screen.getByLabelText('С даты', { exact: true });
    const through = screen.getByLabelText('По дату включительно', { exact: true });
    expect(from).toHaveProperty('value', initialFrom);
    expect(through).toHaveProperty('value', initialThrough);
    fireEvent.click(screen.getByRole('button', { name: 'Открыть другой период' }));
    await waitFor(() => expect(through).toHaveProperty('value', oldDay));
    expect(from).toHaveProperty('value', oldDay);
    act(() => window.history.back());
    await waitFor(() => expect(through).toHaveProperty('value', initialThrough));
    expect(from).toHaveProperty('value', initialFrom);
    act(() => window.history.forward());
    await waitFor(() => expect(through).toHaveProperty('value', oldDay));
    expect(from).toHaveProperty('value', oldDay);
    expect(mocks.forecast).not.toHaveBeenCalled();
  });
});
