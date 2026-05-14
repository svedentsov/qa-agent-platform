import React from 'react';
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import {
  NormalizationWorkbenchResponse,
  NormalizationWorkbenchSimulationResponse,
} from '../../types';
import { NormalizationWorkbench } from './NormalizationWorkbench';

const workbench: NormalizationWorkbenchResponse = {
  modelId: 'model-1',
  modelName: 'Оценка AgentOps',
  modelVersionId: 'version-1',
  modelVersion: '1.0.0',
  versionStatus: 'draft',
  formula: 'weighted_sum',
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
      metricId: 'metric-accuracy',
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
      metricId: 'metric-latency',
      metricCode: 'p95_latency_ms',
      metricName: 'P95 задержка',
      rawSignalCode: 'latency_ms',
      rawSignalName: 'Задержка',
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
      gateMode: 'blocking',
      hardGateAction: 'block',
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
  distributions: [
    {
      metricCode: 'accuracy',
      metricName: 'Точность',
      unit: 'ratio',
      empty: false,
      sampleCount: 3,
      min: 0.4,
      max: 0.9,
      p50: 0.7,
      p95: 0.9,
      bins: [
        { start: 0.4, end: 0.6, count: 1 },
        { start: 0.6, end: 0.8, count: 2 },
      ],
    },
    {
      metricCode: 'p95_latency_ms',
      metricName: 'P95 задержка',
      unit: 'ms',
      empty: true,
      sampleCount: 0,
      bins: [],
    },
  ],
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
    hasDistributionData: true,
  },
};

const simulation: NormalizationWorkbenchSimulationResponse = {
  modelVersionId: 'version-1',
  totalScore: 84.4,
  totalScoreRatio: 0.844,
  verdict: 'pass',
  title: 'Обновленная оценка',
  message: 'Симуляция пересчитана.',
  metrics: {
    accuracy: {
      metricCode: 'accuracy',
      metricName: 'Точность',
      rawValue: 0.91,
      normalizedScore: 91,
      normalizedScoreRatio: 0.91,
      weightPercent: 60,
      effectiveWeightPercent: 60,
      contribution: 54.6,
      status: 'pass',
      hardGate: false,
    },
    p95_latency_ms: {
      metricCode: 'p95_latency_ms',
      metricName: 'P95 задержка',
      rawValue: 1500,
      normalizedScore: 88,
      normalizedScoreRatio: 0.88,
      weightPercent: 40,
      effectiveWeightPercent: 40,
      contribution: 35.2,
      status: 'pass',
      hardGate: true,
    },
  },
  hardGateResults: [
    {
      metricCode: 'p95_latency_ms',
      metricName: 'P95 задержка',
      passed: true,
    },
  ],
  summary: {
    hardGatesPassed: 1,
    hardGatesTotal: 1,
    metricsBelowWarn: 0,
    metricsBelowFail: 0,
    observabilityOnlyMetrics: 0,
    partialImpactMetrics: 0,
    topNegativeContributors: [],
    topPositiveContributors: [],
    groupBreakdown: [],
  },
};

const renderWorkbench = (overrides: Partial<React.ComponentProps<typeof NormalizationWorkbench>> = {}) => {
  const props: React.ComponentProps<typeof NormalizationWorkbench> = {
    workbench,
    simulation,
    metricInputs: {
      accuracy: '0.91',
      p95_latency_ms: '1500',
    },
    ruleInputs: {
      'rule-accuracy': {
        minValue: '0',
        targetValue: '1',
        warnThreshold: '',
        failThreshold: '0.5',
        weightPercent: '60',
        normalizationOverride: 'min_max',
      },
      'rule-latency': {
        minValue: '0',
        targetValue: '1000',
        warnThreshold: '1800',
        failThreshold: '3000',
        weightPercent: '40',
        normalizationOverride: 'log_inverse',
      },
    },
    isLoading: false,
    isRecalculating: false,
    isSaving: false,
    isDirty: false,
    isConfigDirty: false,
    errorMessage: null,
    onVersionChange: vi.fn(),
    onMetricInputChange: vi.fn(),
    onRuleInputChange: vi.fn(),
    onReset: vi.fn(),
    onRecalculate: vi.fn(),
    onSave: vi.fn(),
    ...overrides,
  };
  return { props, ...render(<NormalizationWorkbench {...props} />) };
};

describe('NormalizationWorkbench', () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('показывает заголовок, управление, таблицу, правую панель и не добавляет экспорт/импорт', () => {
    renderWorkbench();

    expect(screen.getByDisplayValue('1.0.0 (черновик)')).toBeTruthy();
    expect(screen.getByText('Сырой сигнал / Метрика')).toBeTruthy();
    expect(screen.getByText('Оценка')).toBeTruthy();
    expect(screen.getByText('Жесткие пороги')).toBeTruthy();
    expect(screen.getAllByText('Точность').length).toBeGreaterThan(0);
    expect(screen.getAllByText('P95 задержка').length).toBeGreaterThan(0);
    expect(screen.getByText('Обновленная оценка')).toBeTruthy();
    expect(screen.queryByText('Hard gates')).toBeNull();
    expect(screen.getByText('84,4')).toBeTruthy();
    expect(screen.queryByText('Экспорт')).toBeNull();
    expect(screen.queryByText('Импорт')).toBeNull();
  });

  it('оставляет диапазон задержки больше 1 и передает изменения слайдера и числового поля', () => {
    const onMetricInputChange = vi.fn();
    renderWorkbench({ onMetricInputChange });

    const sliders = screen.getAllByRole('slider') as HTMLInputElement[];
    const latencySlider = sliders[1];
    const latencyInput = screen.getAllByDisplayValue('1500')
      .find((element) => (element as HTMLInputElement).type === 'number') as HTMLInputElement;

    expect(latencySlider.max).toBe('3000');
    expect(latencySlider.step).toBe('10');
    expect(latencyInput.max).toBe('3000');

    fireEvent.change(latencySlider, { target: { value: '2200' } });
    expect(onMetricInputChange).toHaveBeenLastCalledWith('p95_latency_ms', '2200');

    fireEvent.change(latencyInput, { target: { value: '1800' } });
    expect(onMetricInputChange).toHaveBeenLastCalledWith('p95_latency_ms', '1800');
  });

  it('показывает пустое распределение и сообщение об ошибке', () => {
    renderWorkbench({ errorMessage: 'Симуляция не выполнена' });

    expect(screen.getByText('Симуляция не выполнена')).toBeTruthy();
    expect(screen.getAllByText(/P50/).length).toBeGreaterThan(0);
    expect(screen.getAllByText(/P95/).length).toBeGreaterThan(0);
  });

  it('дает редактировать и сохранять настройки нормализации', () => {
    const onRuleInputChange = vi.fn();
    const onSave = vi.fn();
    renderWorkbench({ isConfigDirty: true, onRuleInputChange, onSave });

    fireEvent.change(screen.getByLabelText('Цель Точность'), { target: { value: '0.95' } });
    expect(onRuleInputChange).toHaveBeenCalledWith('rule-accuracy', 'targetValue', '0.95');

    fireEvent.click(screen.getByText('Сохранить'));
    expect(onSave).toHaveBeenCalledTimes(1);
  });
});
