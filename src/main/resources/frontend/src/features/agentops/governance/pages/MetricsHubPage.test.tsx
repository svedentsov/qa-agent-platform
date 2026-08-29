import { cleanup, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { RouterProvider } from '../../../../hooks/useRouter';
import {
  useEvaluationModels,
  useMetricsHub,
  usePushQualityMetricsHub,
} from '../hooks/useAgentOpsGovernanceQueries';
import { MetricsHubPage } from './MetricsHubPage';

vi.mock('../hooks/useAgentOpsGovernanceQueries', () => ({
  useEvaluationModels: vi.fn(),
  useMetricsHub: vi.fn(),
  usePushQualityMetricsHub: vi.fn(),
}));

describe('MetricsHubPage', () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
    window.history.replaceState({}, '', '/agentops/metrics-hub');
  });

  it('does not duplicate the selected dates as an applied period summary', () => {
    vi.mocked(useEvaluationModels).mockReturnValue({ data: [] } as ReturnType<typeof useEvaluationModels>);
    vi.mocked(useMetricsHub).mockReturnValue({
      data: undefined,
      isLoading: false,
      isFetching: false,
      error: null,
      refetch: vi.fn(),
    } as unknown as ReturnType<typeof useMetricsHub>);

    render(
      <RouterProvider>
        <MetricsHubPage />
      </RouterProvider>
    );

    expect(screen.queryByText(/Применённый период:/i)).toBeNull();
  });

  it('marks invalid draft range, disables apply and keeps the last applied query', async () => {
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
    const initialQuery = vi.mocked(useMetricsHub).mock.calls.at(-1)?.[0];
    const dateInputs = Array.from(container.querySelectorAll<HTMLInputElement>('input[type="date"]'));

    await user.clear(dateInputs[0]);
    await user.type(dateInputs[0], '2026-04-25');
    await user.clear(dateInputs[1]);
    await user.type(dateInputs[1], '2026-04-01');

    expect(dateInputs[0].getAttribute('aria-invalid')).toBe('true');
    expect(dateInputs[1].getAttribute('aria-invalid')).toBe('true');
    expect(screen.getAllByText('Дата окончания должна быть не раньше даты начала').length).toBeGreaterThan(0);
    expect((screen.getByRole('button', { name: 'Применить' }) as HTMLButtonElement).disabled).toBe(true);

    await waitFor(() => {
      expect(vi.mocked(useMetricsHub).mock.calls.at(-1)?.[0]).toEqual(initialQuery);
    });
  });

  it('applies filters to the query and URL only after confirmation', async () => {
    const user = userEvent.setup();
    vi.mocked(useEvaluationModels).mockReturnValue({ data: [] } as ReturnType<typeof useEvaluationModels>);
    vi.mocked(useMetricsHub).mockReturnValue({
      data: undefined,
      isLoading: false,
      isFetching: false,
      error: null,
      refetch: vi.fn(),
    } as unknown as ReturnType<typeof useMetricsHub>);

    render(
      <RouterProvider>
        <MetricsHubPage />
      </RouterProvider>
    );

    await user.type(screen.getByRole('searchbox', { name: 'Агент' }), 'support-agent');
    expect(vi.mocked(useMetricsHub).mock.calls.at(-1)?.[0]).toEqual(expect.objectContaining({ agentName: '' }));

    await user.click(screen.getByRole('button', { name: 'Применить' }));

    await waitFor(() => {
      expect(vi.mocked(useMetricsHub).mock.calls.at(-1)?.[0]).toEqual(expect.objectContaining({ agentName: 'support-agent' }));
      expect(window.location.search).toContain('agent=support-agent');
    });
  });

  it('uses the same Platform Select control as Users for finite model choices', async () => {
    const user = userEvent.setup();
    vi.mocked(useEvaluationModels).mockReturnValue({
      data: [{
        id: 'model-1',
        name: 'Основная модель',
        publishedVersionId: 'version-1',
        draftVersionId: null,
      }],
    } as unknown as ReturnType<typeof useEvaluationModels>);
    vi.mocked(useMetricsHub).mockReturnValue({
      data: undefined,
      isLoading: false,
      isFetching: false,
      error: null,
      refetch: vi.fn(),
    } as unknown as ReturnType<typeof useMetricsHub>);

    render(
      <RouterProvider>
        <MetricsHubPage />
      </RouterProvider>
    );

    const modelSelect = screen.getByRole('combobox', { name: 'Модель' });
    expect(modelSelect.tagName).toBe('SELECT');
    expect(screen.getByRole('option', { name: 'Основная модель' })).toBeTruthy();

    await user.selectOptions(modelSelect, 'version-1');
    expect((modelSelect as HTMLSelectElement).value).toBe('version-1');

    await user.selectOptions(screen.getByRole('combobox', { name: 'Сравнение' }), 'model');
    await user.click(screen.getByRole('button', { name: 'Дополнительные фильтры' }));
    const baselineSelect = await screen.findByRole('combobox', { name: 'Базовая версия модели' });
    expect(baselineSelect.tagName).toBe('SELECT');
  });

  it('loads an immutable project-scoped scorecard and links back to the exact evaluation run', () => {
    window.history.replaceState(
      {},
      '',
      '/agentops/metrics-hub?source=push-quality'
        + '&projectId=project-1&pushRunId=run-42',
    );
    vi.mocked(useEvaluationModels).mockReturnValue({
      data: [],
    } as ReturnType<typeof useEvaluationModels>);
    vi.mocked(useMetricsHub).mockReturnValue({
      data: undefined,
      isLoading: false,
      isFetching: false,
      error: null,
      refetch: vi.fn(),
    } as unknown as ReturnType<typeof useMetricsHub>);
    vi.mocked(usePushQualityMetricsHub).mockReturnValue({
      data: undefined,
      isLoading: false,
      isFetching: false,
      error: null,
      refetch: vi.fn(),
    } as unknown as ReturnType<typeof usePushQualityMetricsHub>);

    render(
      <RouterProvider>
        <MetricsHubPage />
      </RouterProvider>,
    );

    expect(screen.getByText(/Контекст push-аудита/)).toBeTruthy();
    expect(screen.getByRole('link', {
      name: 'Вернуться к evaluation run',
    }).getAttribute('href')).toBe(
      '/ai-agent-testing/push-quality/run-42',
    );
    expect(screen.queryByRole('searchbox', { name: 'Агент' })).toBeNull();
    expect(useEvaluationModels).toHaveBeenCalledWith(undefined, false);
    expect(useMetricsHub).toHaveBeenCalledWith(
      expect.objectContaining({ useCache: true }),
      false,
    );
    expect(usePushQualityMetricsHub).toHaveBeenCalledWith(
      'project-1',
      'run-42',
    );
  });
});
