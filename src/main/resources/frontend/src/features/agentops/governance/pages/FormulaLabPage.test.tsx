import { cleanup, render, screen, waitFor } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { useRouter } from '../../../../hooks/useRouter';
import {
  useEvaluationModelConfiguration,
  useEvaluationModels,
  useEvaluationModelVersions,
  useRunScoringSimulation,
  useSaveWhatIfScenario,
  useWhatIfScenario,
  useWhatIfScenarios,
} from '../hooks/useAgentOpsGovernanceQueries';
import { FormulaLabPage } from './FormulaLabPage';

vi.mock('../../../../hooks/useRouter', () => ({
  useRouter: vi.fn(),
}));

vi.mock('../hooks/useAgentOpsGovernanceQueries', () => ({
  useEvaluationModels: vi.fn(),
  useEvaluationModelVersions: vi.fn(),
  useEvaluationModelConfiguration: vi.fn(),
  useRunScoringSimulation: vi.fn(),
  useSaveWhatIfScenario: vi.fn(),
  useWhatIfScenario: vi.fn(),
  useWhatIfScenarios: vi.fn(),
}));

const model = {
  id: 'model-1',
  name: 'Q2 Production Baseline',
  status: 'active',
  createdAt: '2026-05-11T10:00:00Z',
  updatedAt: '2026-05-11T10:00:00Z',
};

const version = {
  id: 'version-1',
  modelId: 'model-1',
  version: '1.0.0',
  status: 'DRAFT',
  createdAt: '2026-05-11T10:00:00Z',
  updatedAt: '2026-05-11T10:00:00Z',
};

const configuration = {
  rules: [
    {
      id: 'rule-1',
      metricId: 'metric-1',
      metricCode: 'accuracy',
      metricName: 'Accuracy',
      metricDescription: 'Correct answers share',
      metricDirection: 'higher_is_better',
      groupId: 'group-1',
      groupCode: 'quality',
      groupName: 'Quality',
      weightPercent: 100,
      minValue: 0,
      targetValue: 1,
      warnThreshold: 0.8,
      failThreshold: 0.6,
      aggregation: 'average',
      hardGate: false,
      included: true,
      sortOrder: 1,
    },
  ],
  formulaPreview: {
    expression: 'Итоговый балл = Σ(вес × нормализованное значение)',
    scoreScale: 'percent_and_ratio',
  },
};

const mockReadyHooks = () => {
  vi.mocked(useRouter).mockReturnValue({ search: '', pathname: '/agentops/formula-lab', sessionId: null, navigate: vi.fn() });
  vi.mocked(useEvaluationModels).mockReturnValue({ data: [model], isLoading: false, error: null } as ReturnType<typeof useEvaluationModels>);
  vi.mocked(useEvaluationModelVersions).mockReturnValue({ data: [version], isLoading: false, error: null } as ReturnType<typeof useEvaluationModelVersions>);
  vi.mocked(useEvaluationModelConfiguration).mockReturnValue({ data: configuration, isLoading: false, error: null } as ReturnType<typeof useEvaluationModelConfiguration>);
  vi.mocked(useWhatIfScenario).mockReturnValue({ data: null, isLoading: false, error: null } as ReturnType<typeof useWhatIfScenario>);
  vi.mocked(useWhatIfScenarios).mockReturnValue({ data: [], isLoading: false, error: null, refetch: vi.fn() } as unknown as ReturnType<typeof useWhatIfScenarios>);
  vi.mocked(useRunScoringSimulation).mockReturnValue({ mutate: vi.fn(), isPending: false } as unknown as ReturnType<typeof useRunScoringSimulation>);
  vi.mocked(useSaveWhatIfScenario).mockReturnValue({ mutate: vi.fn(), isPending: false } as unknown as ReturnType<typeof useSaveWhatIfScenario>);
};

describe('FormulaLabPage', () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('preserves raw metric scale in seeded simulation values', async () => {
    const mutate = vi.fn();
    mockReadyHooks();
    vi.mocked(useEvaluationModelConfiguration).mockReturnValue({
      data: {
        ...configuration,
        rules: [
          {
            ...configuration.rules[0],
            id: 'rule-latency',
            metricId: 'metric-latency',
            metricCode: 'p95_latency',
            metricName: 'p95 Latency',
            metricUnit: 'ms',
            metricDirection: 'lower_is_better',
            targetValue: 700,
            warnThreshold: 900,
            failThreshold: 1000,
          },
        ],
      },
      isLoading: false,
      error: null,
    } as unknown as ReturnType<typeof useEvaluationModelConfiguration>);
    vi.mocked(useRunScoringSimulation).mockReturnValue({
      mutate,
      isPending: false,
    } as unknown as ReturnType<typeof useRunScoringSimulation>);

    render(<FormulaLabPage />);

    await waitFor(() => expect(mutate).toHaveBeenCalled(), { timeout: 1200 });
    expect((screen.getByRole('spinbutton') as HTMLInputElement).value).toBe('700');
    expect(mutate).toHaveBeenCalledWith(
      expect.objectContaining({
        payload: expect.objectContaining({
          metricValues: { p95_latency: 700 },
        }),
      }),
      expect.any(Object)
    );
  });

  it('показывает состояние загрузки, пока модели загружаются', () => {
    vi.mocked(useRouter).mockReturnValue({ search: '', pathname: '/agentops/formula-lab', sessionId: null, navigate: vi.fn() });
    vi.mocked(useEvaluationModels).mockReturnValue({ data: undefined, isLoading: true, error: null } as ReturnType<typeof useEvaluationModels>);
    vi.mocked(useEvaluationModelVersions).mockReturnValue({ data: [], isLoading: false, error: null } as ReturnType<typeof useEvaluationModelVersions>);
    vi.mocked(useEvaluationModelConfiguration).mockReturnValue({ data: null, isLoading: false, error: null } as ReturnType<typeof useEvaluationModelConfiguration>);
    vi.mocked(useWhatIfScenario).mockReturnValue({ data: null, isLoading: false, error: null } as ReturnType<typeof useWhatIfScenario>);
    vi.mocked(useWhatIfScenarios).mockReturnValue({ data: [], isLoading: false, error: null, refetch: vi.fn() } as unknown as ReturnType<typeof useWhatIfScenarios>);
    vi.mocked(useRunScoringSimulation).mockReturnValue({ mutate: vi.fn(), isPending: false } as unknown as ReturnType<typeof useRunScoringSimulation>);
    vi.mocked(useSaveWhatIfScenario).mockReturnValue({ mutate: vi.fn(), isPending: false } as unknown as ReturnType<typeof useSaveWhatIfScenario>);

    render(<FormulaLabPage />);

    expect(screen.getByText(/Загружаем модели/i)).toBeTruthy();
  });

  it('загружает модели и показывает строки метрик из выбранной конфигурации', async () => {
    mockReadyHooks();

    render(<FormulaLabPage />);

    await waitFor(() => expect(screen.getAllByText('Accuracy').length).toBeGreaterThan(0));
    expect(screen.getByDisplayValue('Q2 Production Baseline')).toBeTruthy();
    expect(screen.getByDisplayValue('1.0.0 · DRAFT')).toBeTruthy();
  });
  it('запускает симуляцию по реальному runId без сидовых значений из правил', async () => {
    const mutate = vi.fn();
    mockReadyHooks();
    vi.mocked(useRouter).mockReturnValue({
      search: '?modelId=model-1&modelVersionId=version-1&runId=run-1',
      pathname: '/agentops/formula-lab',
      sessionId: null,
      navigate: vi.fn(),
    });
    vi.mocked(useRunScoringSimulation).mockReturnValue({ mutate, isPending: false } as unknown as ReturnType<typeof useRunScoringSimulation>);

    render(<FormulaLabPage />);

    await waitFor(() => expect(mutate).toHaveBeenCalled(), { timeout: 1200 });
    expect(mutate).toHaveBeenCalledWith(
      expect.objectContaining({
        modelVersionId: 'version-1',
        payload: expect.objectContaining({
          runId: 'run-1',
          collectMissingValues: true,
          metricValues: undefined,
        }),
      }),
      expect.any(Object)
    );
  });
});
