import { FluentProvider, webLightTheme } from '@fluentui/react-components';
import { fireEvent, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { AbExperimentsPage } from './AbExperimentsPage';

const navigate = vi.fn();
const refetch = vi.fn();
const useAbExperiments = vi.fn();

vi.mock('../../../../hooks/useRouter', () => ({
  useRouter: () => ({
    pathname: '/agentops/ab-experiments',
    search: '',
    navigate,
  }),
}));

vi.mock('../../../../state/useUserStore', () => ({
  useUserStore: (selector: (state: { user: null }) => unknown) => selector({ user: null }),
}));

vi.mock('../hooks/useAbExperimentQueries', () => ({
  useAbExperiments: (...args: unknown[]) => useAbExperiments(...args),
  useCreateAbExperiment: () => ({ isPending: false, mutateAsync: vi.fn() }),
  useAbExperimentDetails: () => ({ isLoading: false }),
  useCancelAbRun: () => ({ isPending: false, mutateAsync: vi.fn() }),
  useLaunchAbRun: () => ({ isPending: false, mutateAsync: vi.fn() }),
  usePromoteAbVariant: () => ({ isPending: false, mutateAsync: vi.fn() }),
}));

const renderPage = () => render(
  <FluentProvider theme={webLightTheme}>
    <AbExperimentsPage />
  </FluentProvider>,
);

describe('AbExperimentsPage', () => {
  beforeEach(() => {
    navigate.mockReset();
    refetch.mockReset();
    useAbExperiments.mockReturnValue({
      data: {
        total: 2,
        items: [
          {
            id: 'experiment-1',
            code: 'prompt-quality',
            name: 'Качество ответа',
            description: 'Сравнение двух промптов',
            experimentType: 'PROMPT',
            status: 'RUNNING',
            agentName: 'rag-agent',
            environment: 'staging',
            modelName: 'gpt-test',
            confidence: 0.81,
          },
          {
            id: 'experiment-2',
            code: 'latency',
            name: 'Задержка ответа',
            experimentType: 'PROMPT',
            status: 'DRAFT',
            environment: 'production',
          },
        ],
      },
      isLoading: false,
      isError: false,
      error: null,
      isFetching: false,
      refetch,
    });
  });

  it('uses the shared registry pattern and filters experiments locally', async () => {
    const user = userEvent.setup();
    renderPage();

    expect(screen.getByRole('heading', { name: 'A/B-эксперименты' })).toBeTruthy();
    expect(screen.getByRole('grid', { name: 'A/B-эксперименты' })).toBeTruthy();
    expect(screen.getByText('Качество ответа')).toBeTruthy();
    expect(screen.getByText('Задержка ответа')).toBeTruthy();

    await user.type(screen.getByRole('searchbox', { name: 'Поиск' }), 'rag-agent');

    expect(screen.getByText('Качество ответа')).toBeTruthy();
    expect(screen.queryByText('Задержка ответа')).toBeNull();
  });

  it('opens experiment details from the compact data grid', () => {
    renderPage();

    fireEvent.click(screen.getByText('Качество ответа'));

    expect(navigate).toHaveBeenCalledWith('/agentops/ab-experiments/experiment-1');
  });
});
