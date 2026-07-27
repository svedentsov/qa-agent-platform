import React from 'react';
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import {
  EvaluationModelConfigurationResponse,
  EvaluationModelSummaryResponse,
  EvaluationModelVersionResponse,
  ScoringSimulationResponse,
  WhatIfScenarioResponse,
} from '../../types';
import { FormulaLabWorkspace } from './FormulaLabWorkspace';

const model: EvaluationModelSummaryResponse = {
  id: 'model-1',
  name: 'Q2 Production Baseline',
  status: 'active',
  createdAt: '2026-05-11T10:00:00Z',
  updatedAt: '2026-05-11T10:00:00Z',
};

const version: EvaluationModelVersionResponse = {
  id: 'version-1',
  modelId: 'model-1',
  version: '1.0.0',
  status: 'draft',
  createdAt: '2026-05-11T10:00:00Z',
  updatedAt: '2026-05-11T10:00:00Z',
};

const configuration = {
  rules: [
    {
      id: 'rule-accuracy',
      metricId: 'metric-accuracy',
      metricCode: 'accuracy',
      metricName: 'Accuracy',
      metricDescription: 'Correct answers share',
      metricDirection: 'higher_is_better',
      metricUnit: 'ratio',
      groupId: 'group-quality',
      groupCode: 'quality',
      groupName: 'Quality',
      weightPercent: 70,
      minValue: 0,
      targetValue: 1,
      warnThreshold: 0.8,
      failThreshold: 0.6,
      aggregation: 'average',
      normalization: 'min_max',
      hardGate: false,
      included: true,
      sortOrder: 1,
    },
    {
      id: 'rule-latency',
      metricId: 'metric-latency',
      metricCode: 'p95_latency',
      metricName: 'p95 Latency',
      metricDescription: '95 percentile latency',
      metricDirection: 'lower_is_better',
      metricUnit: 'ms',
      groupId: 'group-performance',
      groupCode: 'performance',
      groupName: 'Performance',
      weightPercent: 30,
      minValue: 0,
      targetValue: 700,
      warnThreshold: 900,
      failThreshold: 1000,
      aggregation: 'p95',
      normalization: 'min_max_inverse',
      hardGate: true,
      gateMode: 'blocking',
      hardGateAction: 'block',
      included: true,
      sortOrder: 2,
    },
    {
      id: 'rule-budget',
      metricId: 'metric-budget',
      metricCode: 'budget_usage_percent',
      metricName: 'Budget usage',
      metricDescription: 'Budget share consumed by the run',
      metricDirection: 'lower_is_better',
      metricUnit: 'percent',
      groupId: 'group-performance',
      groupCode: 'performance',
      groupName: 'Performance',
      weightPercent: 0,
      minValue: 0,
      targetValue: 0.7,
      warnThreshold: 0.9,
      failThreshold: 1,
      aggregation: 'average',
      normalization: 'min_max_inverse',
      hardGate: false,
      included: true,
      sortOrder: 3,
    },
  ],
  formulaPreview: {
    expression: 'Итоговый балл = Σ(вес × нормализованное значение)',
    scoreScale: 'percent_and_ratio',
  },
} as unknown as EvaluationModelConfigurationResponse;

const simulation: ScoringSimulationResponse = {
  modelVersionId: 'version-1',
  modelVersion: '1.0.0',
  sourceRunId: 'run-42',
  totalScore: 82,
  totalScoreRatio: 0.82,
  verdict: 'blocked',
  metricScores: [],
  hardGateResults: [
    {
      metricCode: 'p95_latency',
      metricName: 'p95 Latency',
      rawValue: 1250,
      actualValue: 1250,
      failThreshold: 1000,
      passed: false,
      gateMode: 'blocking',
      hardGateAction: 'block',
      statusLabel: 'Нарушено',
    },
  ],
  summary: {
    hardGatesPassed: 0,
    hardGatesTotal: 1,
    metricsBelowWarn: 1,
    metricsBelowFail: 1,
    topNegativeContributors: [],
    topPositiveContributors: [],
    groupBreakdown: [
      {
        groupCode: 'quality',
        groupName: 'Quality',
        weightPercent: 70,
        contribution: 60,
        normalizedScore: 0.86,
        status: 'pass',
      },
    ],
  },
  decisionSummary: {
    status: 'blocked',
    title: 'Заблокировано',
    message: 'Жесткое ограничение задержки нарушено.',
    failedGateCodes: ['p95_latency'],
  },
  metricSensitivity: [
    {
      metricCode: 'accuracy',
      metricName: 'Accuracy',
      baseValue: 0.86,
      minusScoreDelta: -5,
      plusScoreDelta: 6,
      maxAbsImpact: 6,
      direction: 'higher_improves',
    },
    {
      metricCode: 'p95_latency',
      metricName: 'p95 Latency',
      baseValue: 1250,
      minusScoreDelta: 3,
      plusScoreDelta: -4,
      maxAbsImpact: 4,
      direction: 'higher_degrades',
    },
  ],
  formulaExplanation: {
    finalFormula: 'Итоговый балл = min(100, Σ(нормализованная_метрика × вес))',
    scoreScale: 'percent_and_ratio',
    normalizationRules: [
      {
        metricCode: 'accuracy',
        metricName: 'Accuracy',
        groupCode: 'quality',
        groupName: 'Quality',
        type: 'min_max',
        direction: 'higher_is_better',
        formula: '(x - min) / (target - min)',
        normalizationApplied: true,
      },
    ],
    weights: [],
  },
};

const scenario: WhatIfScenarioResponse = {
  id: 'scenario-1',
  modelVersionId: 'version-1',
  name: 'Сохраненный базовый сценарий',
  totalScore: 77,
  verdict: 'warn',
};

const renderWorkspace = (overrides: Partial<React.ComponentProps<typeof FormulaLabWorkspace>> = {}) => {
  const props: React.ComponentProps<typeof FormulaLabWorkspace> = {
    models: [model],
    versions: [version],
    selectedModel: model,
    selectedVersion: version,
    configuration,
    scenarios: [scenario],
    openedScenario: null,
    metricInputs: { accuracy: '0.86', p95_latency: '1250', budget_usage_percent: '0.7' },
    simulation,
    scenarioName: 'Базовый сценарий Q2',
    isLoading: false,
    isRecalculating: false,
    isSavingScenario: false,
    errorMessage: null,
    onSelectModel: vi.fn(),
    onSelectVersion: vi.fn(),
    onMetricInputChange: vi.fn(),
    onScenarioNameChange: vi.fn(),
    onReset: vi.fn(),
    onRecalculate: vi.fn(),
    onSaveScenario: vi.fn(),
    onOpenRunInspector: vi.fn(),
    onOpenRunLineage: vi.fn(),
    ...overrides,
  };
  return { props, ...render(<FormulaLabWorkspace {...props} />) };
};

describe('FormulaLabWorkspace', () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('показывает три области лаборатории и входы метрик из модели', () => {
    renderWorkspace();

    expect(screen.getByRole('heading', { name: /1\./ })).toBeTruthy();
    expect(screen.getByRole('heading', { name: /2\./ })).toBeTruthy();
    expect(screen.getByRole('heading', { name: /3\./ })).toBeTruthy();
    expect(screen.getAllByText('Accuracy').length).toBeGreaterThan(0);
    expect(screen.getAllByText('p95 Latency').length).toBeGreaterThan(0);
    expect(screen.getByText('Жесткое ограничение задержки нарушено.')).toBeTruthy();
    expect(screen.getByText('Сохраненный базовый сценарий')).toBeTruthy();
  });

  it('изменяет значения метрик и открывает ссылки детализации запуска', async () => {
    const user = userEvent.setup();
    const onMetricInputChange = vi.fn();
    const onOpenRunInspector = vi.fn();
    const onOpenRunLineage = vi.fn();
    renderWorkspace({ onMetricInputChange, onOpenRunInspector, onOpenRunLineage });

    const accuracyInput = screen.getAllByRole('spinbutton')[0];
    fireEvent.change(accuracyInput, { target: { value: '0.91' } });
    await user.click(screen.getByRole('button', { name: /Инспектор запуска/ }));
    await user.click(screen.getByRole('button', { name: /Связи запуска/ }));

    expect(onMetricInputChange).toHaveBeenLastCalledWith('accuracy', '0.91');
    expect(onOpenRunInspector).toHaveBeenCalledWith('run-42');
    expect(onOpenRunLineage).toHaveBeenCalledWith('run-42');
  });

  it('keeps slider bounds stable when current value is above configured range', () => {
    renderWorkspace();

    const accuracySlider = screen.getAllByRole('slider')[0] as HTMLInputElement;
    const latencySlider = screen.getAllByRole('slider')[1] as HTMLInputElement;
    const budgetSlider = screen.getAllByRole('slider')[2] as HTMLInputElement;
    const latencyInput = screen.getAllByRole('spinbutton')[1] as HTMLInputElement;
    const budgetInput = screen.getAllByRole('spinbutton')[2] as HTMLInputElement;

    expect(accuracySlider.max).toBe('1');
    expect(latencySlider.max).toBe('1000');
    expect(latencySlider.value).toBe('1000');
    expect(latencyInput.value).toBe('1250');
    expect(budgetSlider.max).toBe('1');
    expect(budgetSlider.value).toBe('0.7');
    expect(budgetInput.value).toBe('0.7');
  });
});
