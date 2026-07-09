import { act, cleanup, fireEvent, render, screen } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { useRouter } from '../../../../hooks/useRouter';
import {
  useNormalizationWorkbench,
  useRunNormalizationWorkbenchSimulation,
  useSaveNormalizationWorkbench,
} from '../hooks/useAgentOpsGovernanceQueries';
import { NormalizationWorkbenchResponse, NormalizationWorkbenchSimulationResponse } from '../types';
import { NormalizationWorkbenchPage } from './NormalizationWorkbenchPage';

vi.mock('../../../../hooks/useRouter', () => ({
  useRouter: vi.fn(),
}));

vi.mock('../hooks/useAgentOpsGovernanceQueries', () => ({
  useNormalizationWorkbench: vi.fn(),
  useRunNormalizationWorkbenchSimulation: vi.fn(),
  useSaveNormalizationWorkbench: vi.fn(),
}));

const workbench: NormalizationWorkbenchResponse = {
  modelId: 'model-1',
  modelName: 'Оценка AgentOps',
  modelVersionId: 'version-1',
  modelVersion: '1.0.0',
  versionStatus: 'draft',
  versions: [
    {
      id: 'version-1',
      version: '1.0.0',
      status: 'draft',
      selected: true,
    },
  ],
  rows: [
    {
      index: 1,
      ruleId: 'rule-accuracy',
      metricCode: 'accuracy',
      metricName: 'Точность',
      unit: 'ratio',
      direction: 'higher_is_better',
      directionLabel: 'Выше - лучше',
      normalization: 'min_max',
      normalizationLabel: 'Линейная',
      displayFormula: '(x - нижняя_граница) / (цель - нижняя_граница) * 100',
      minBound: 0,
      targetValue: 1,
      failThreshold: 0.5,
      maxBound: 1,
      clampEnabled: true,
      invertEnabled: false,
      weightPercent: 60,
      exampleRawValue: 0.75,
      normalizedScoreExample: 75,
      contributionExample: 45,
      status: 'warn',
      hardGate: false,
      included: true,
      sortOrder: 1,
      controlRange: {
        min: 0,
        max: 1,
        step: 0.01,
        defaultValue: 0.75,
      },
    },
    {
      index: 2,
      ruleId: 'rule-latency',
      metricCode: 'p95_latency_ms',
      metricName: 'P95 задержка',
      unit: 'ms',
      direction: 'lower_is_better',
      directionLabel: 'Ниже - лучше',
      normalization: 'log_inverse',
      normalizationLabel: 'Логарифмическая (обратная)',
      displayFormula: 'log1p(провал - x) / log1p(провал - цель) * 100',
      minBound: 0,
      targetValue: 1000,
      warnThreshold: 1800,
      failThreshold: 3000,
      maxBound: 3000,
      clampEnabled: true,
      invertEnabled: true,
      weightPercent: 40,
      exampleRawValue: 1500,
      normalizedScoreExample: 88,
      contributionExample: 35.2,
      status: 'pass',
      hardGate: true,
      included: true,
      sortOrder: 2,
      controlRange: {
        min: 0,
        max: 3000,
        step: 10,
        defaultValue: 1500,
      },
    },
  ],
  distributions: [],
  scoreSummary: {
    totalScore: 80.2,
    totalScoreRatio: 0.802,
    verdict: 'pass',
    title: 'Нормализация проходит',
    message: 'Текущий пример находится в допустимом диапазоне.',
    hardGatesPassed: 1,
    hardGatesTotal: 1,
    topNegativeContributors: [],
  },
  formulaGuide: {
    lowerIsBetterFormula: '100 - ((x - мин.) / (макс. - мин.)) * 100',
    higherIsBetterFormula: '((x - мин.) / (макс. - мин.)) * 100',
    clampRule: 'После расчета значение обрезается к диапазону 0..100.',
    finalFormula: 'взвешенная сумма',
  },
  summary: {
    metricCount: 2,
    normalizedMetricCount: 2,
    hardGateCount: 1,
    totalWeightPercent: 100,
    hasDistributionData: false,
  },
};

describe('NormalizationWorkbenchPage', () => {
  beforeEach(() => {
    vi.mocked(useRouter).mockReturnValue({
      search: '?modelVersionId=version-1',
      pathname: '/agentops/normalization',
      sessionId: null,
      navigate: vi.fn(),
    });
    vi.mocked(useNormalizationWorkbench).mockReturnValue({
      data: workbench,
      isLoading: false,
      error: null,
    } as ReturnType<typeof useNormalizationWorkbench>);
    vi.mocked(useSaveNormalizationWorkbench).mockReturnValue({
      mutateAsync: vi.fn().mockResolvedValue(workbench),
      isPending: false,
    } as unknown as ReturnType<typeof useSaveNormalizationWorkbench>);
  });

  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('запускает пересчет через рабочую кнопку без таймерной заглушки', async () => {
    const mutate = vi.fn();
    vi.mocked(useRunNormalizationWorkbenchSimulation).mockReturnValue({
      data: null,
      mutate,
      reset: vi.fn(),
      isPending: false,
    } as unknown as ReturnType<typeof useRunNormalizationWorkbenchSimulation>);

    render(<NormalizationWorkbenchPage />);

    await act(async () => {
      await Promise.resolve();
    });
    fireEvent.click(screen.getByText('Пересчитать'));

    expect(mutate).toHaveBeenCalled();
    expect(mutate).toHaveBeenLastCalledWith(
      expect.objectContaining({
        modelVersionId: 'version-1',
        metricValues: {
          accuracy: 0.75,
          p95_latency_ms: 1500,
        },
      }),
      expect.any(Object)
    );
  });

  it('сохраняет измененные настройки нормализации через mutation', async () => {
    const mutate = vi.fn();
    const mutateAsync = vi.fn().mockResolvedValue(workbench);
    vi.mocked(useRunNormalizationWorkbenchSimulation).mockReturnValue({
      data: null,
      mutate,
      reset: vi.fn(),
      isPending: false,
    } as unknown as ReturnType<typeof useRunNormalizationWorkbenchSimulation>);
    vi.mocked(useSaveNormalizationWorkbench).mockReturnValue({
      mutateAsync,
      isPending: false,
    } as unknown as ReturnType<typeof useSaveNormalizationWorkbench>);

    render(<NormalizationWorkbenchPage />);
    await act(async () => {
      await Promise.resolve();
    });

    fireEvent.change(screen.getByLabelText('Цель Точность'), { target: { value: '0.95' } });
    fireEvent.click(screen.getByText('Сохранить'));

    await act(async () => {
      await Promise.resolve();
    });

    expect(mutateAsync).toHaveBeenCalledWith(
      expect.objectContaining({
        modelVersionId: 'version-1',
        rules: expect.arrayContaining([
          expect.objectContaining({
            ruleId: 'rule-accuracy',
            targetValue: 0.95,
          }),
        ]),
      })
    );
  });

  it('сбрасывает устаревший результат пересчета вместе с полями', async () => {
    const reset = vi.fn();
    const failedSimulation: NormalizationWorkbenchSimulationResponse = {
      modelVersionId: 'version-1',
      projectId: null,
      runId: null,
      title: 'Блокирующий порог нарушен',
      message: 'Один из жестких порогов блокирует положительный результат.',
      totalScore: 62.8,
      verdict: 'fail',
      metrics: {
        accuracy: {
          metricCode: 'accuracy',
          rawValue: 0.72,
          normalizedScore: 10,
          contribution: 6,
          status: 'fail',
        },
      },
      summary: {
        topNegativeContributors: [],
      },
      hardGateResults: [],
    };
    vi.mocked(useRunNormalizationWorkbenchSimulation).mockReturnValue({
      data: failedSimulation,
      mutate: vi.fn(),
      reset,
      isPending: false,
    } as unknown as ReturnType<typeof useRunNormalizationWorkbenchSimulation>);

    render(<NormalizationWorkbenchPage />);
    await act(async () => {
      await Promise.resolve();
    });

    fireEvent.change(screen.getAllByDisplayValue('0.75')[0], { target: { value: '0.72' } });
    fireEvent.click(screen.getByText('Сбросить'));

    expect(reset).toHaveBeenCalled();
  });
});
