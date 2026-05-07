import { cleanup, fireEvent, render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import {
  EvaluationModelSummaryResponse,
  EvaluationModelVersionResponse,
  MetricDefinitionResponse,
  MetricGroupRuleRequest,
  MetricRuleRequest,
  EvaluationModelVersionParametersDraft,
  WhatIfSimulationResponse,
} from '../../types';
import { EvaluationModelsWorkspace } from './EvaluationModelsWorkspace';

const models: EvaluationModelSummaryResponse[] = [
  {
    id: 'model-1',
    projectId: null,
    name: 'Enterprise Model',
    description: 'Default enterprise scorecard',
    status: 'DRAFT',
    draftVersionId: 'version-1',
    publishedVersionId: null,
    createdAt: '2026-04-24T10:00:00.000Z',
    updatedAt: '2026-04-24T10:00:00.000Z',
  },
];

const versions: EvaluationModelVersionResponse[] = [
  {
    id: 'version-1',
    modelId: 'model-1',
    version: 'v1.0',
    status: 'DRAFT',
    formula: 'Итоговый балл = сумма(вес * балл)',
    createdAt: '2026-04-24T10:00:00.000Z',
    updatedAt: '2026-04-24T10:00:00.000Z',
  },
];

const metrics: MetricDefinitionResponse[] = [
  {
    id: 'metric-1',
    code: 'accuracy',
    name: 'Accuracy',
    groupId: 'group-1',
    groupCode: 'quality',
    groupName: 'Quality',
    unit: 'percent',
    valueType: 'number',
    direction: 'HIGHER_IS_BETTER',
    defaultAggregation: 'AVG',
    sourceType: 'scorecard',
    active: true,
  },
  {
    id: 'metric-2',
    code: 'relevance',
    name: 'Relevance',
    groupId: 'group-1',
    groupCode: 'quality',
    groupName: 'Quality',
    unit: 'percent',
    valueType: 'number',
    direction: 'HIGHER_IS_BETTER',
    defaultAggregation: 'average',
    sourceType: 'scorecard',
    active: true,
  },
];

const metricsWithSecondGroup: MetricDefinitionResponse[] = [
  ...metrics,
  {
    id: 'metric-3',
    code: 'policy',
    name: 'Policy',
    groupId: 'group-2',
    groupCode: 'safety',
    groupName: 'Safety',
    unit: 'ratio',
    valueType: 'number',
    direction: 'HIGHER_IS_BETTER',
    defaultAggregation: 'min',
    sourceType: 'scorecard',
    active: true,
  },
];

const groupRules: MetricGroupRuleRequest[] = [
  {
    groupId: 'group-1',
    weightPercent: 100,
    minValue: 0,
    targetValue: 1,
    warnThreshold: 0.8,
    failThreshold: 0.6,
    aggregation: 'average',
    scenarioTypes: ['functional'],
    impactMode: 'FULL',
    impactWeightFactor: 1,
    normalizationEnabled: true,
    normalizationOverride: null,
    hardGate: false,
    included: true,
    sortOrder: 1,
  },
];

const rules: MetricRuleRequest[] = [
  {
    metricId: 'metric-1',
    groupId: 'group-1',
    weightPercent: 100,
    minValue: 50,
    targetValue: 90,
    warnThreshold: 70,
    failThreshold: 50,
    aggregation: 'AVG',
    hardGate: false,
    included: true,
    sortOrder: 1,
  },
];

const rulesWithTwoMetrics: MetricRuleRequest[] = [
  rules[0],
  {
    metricId: 'metric-2',
    groupId: 'group-1',
    weightPercent: 0,
    minValue: 50,
    targetValue: 90,
    warnThreshold: 70,
    failThreshold: 50,
    aggregation: 'average',
    hardGate: false,
    included: true,
    sortOrder: 2,
  },
];

const versionParameters: EvaluationModelVersionParametersDraft = {
  formula: 'weighted_sum',
  verdictPassThreshold: '80',
  verdictWarnThreshold: '60',
  verdictFailThreshold: '40',
  normalizationEnabled: true,
  weightingEnabled: true,
  missingDataPolicy: 'zero_score',
  roundingScale: '2',
  partialImpactFactor: '0.5',
  updatedBy: 'qa-owner',
};

const whatIfSimulation: WhatIfSimulationResponse = {
  modelVersionId: 'version-1',
  modelVersion: 'v1.0',
  sourceRunId: 'run-1',
  totalScore: 64.9,
  totalScoreRatio: 0.649,
  baselineTotalScore: 72.3,
  scoreDelta: -7.4,
  scoreScale: '0..100',
  verdict: 'WARN',
  baselineVerdict: 'PASS',
  baselineStatus: 'found',
  decisionSummary: {
    status: 'warning',
    title: 'РЈСЃР»РѕРІРЅРѕ РїСЂРѕР№РґРµРЅРѕ',
    message: 'РџРѕРєСЂС‹С‚РёРµ С‚СЂРµР±РѕРІР°РЅРёР№ РЅРёР¶Рµ РїРѕСЂРѕРіР°.',
    failedGateCodes: ['requirements_coverage'],
  },
  signals: [
    {
      signalCode: 'unsupported_claim_count',
      displayName: 'Неподтвержденные утверждения',
      signalType: 'raw',
      currentValue: 0,
      simulatedValue: 1,
      delta: 1,
      unit: 'count',
      editable: true,
      source: 'manual',
      status: 'provided',
    },
    {
      signalCode: 'latency_ms',
      displayName: 'Задержка',
      signalType: 'raw',
      currentValue: 1200,
      simulatedValue: 2450,
      delta: 1250,
      unit: 'ms',
      editable: true,
      source: 'manual',
      status: 'provided',
    },
  ],
  derivedSignals: [
    {
      signalCode: 'requirements_coverage',
      displayName: 'requirements_coverage',
      value: 0.4,
      unit: 'ratio',
      formula: 'requirement_link_count / 5',
      sourceSignalCodes: ['requirement_link_count'],
      status: 'calculated',
    },
  ],
  metricMappings: [
    {
      metricCode: 'requirements_coverage',
      metricName: 'РџРѕРєСЂС‹С‚РёРµ С‚СЂРµР±РѕРІР°РЅРёР№',
      signalCode: 'requirements_coverage',
      signalValue: 0.4,
      metricValue: 0.4,
      baselineMetricValue: 0.8,
      rawDelta: -0.4,
      status: 'calculated',
    },
  ],
  groupScores: [],
  metricScores: [],
  hardGateResults: [
    {
      metricCode: 'requirements_coverage',
      metricName: 'РџРѕРєСЂС‹С‚РёРµ С‚СЂРµР±РѕРІР°РЅРёР№',
      scope: 'metric',
      rawValue: 0.4,
      failThreshold: 0.6,
      passed: false,
      reason: 'requirements_coverage < 0.6',
    },
  ],
  scoringSummary: null,
  sensitivity: [
    {
      signalCode: 'unsupported_claim_count',
      displayName: 'Неподтвержденные утверждения',
      baseValue: 1,
      minusValue: 0.9,
      plusValue: 1.1,
      minusScoreDelta: 6.21,
      plusScoreDelta: -6.21,
      maxAbsImpact: 6.21,
      direction: 'negative',
      unit: 'count',
    },
  ],
  recommendations: [
    {
      priority: 'high',
      signalCode: 'requirement_link_count',
      metricCode: 'requirements_coverage',
      currentValue: 2,
      targetValue: 3,
      expectedScoreDelta: 1.52,
      message: 'Р”РѕР±Р°РІСЊС‚Рµ СЃСЃС‹Р»РєСѓ РЅР° С‚СЂРµР±РѕРІР°РЅРёРµ.',
      reason: 'failed_hard_gate',
    },
  ],
};

describe('EvaluationModelsWorkspace', () => {
  afterEach(cleanup);

  it('renders model configuration and fires action handlers', async () => {
    const user = userEvent.setup();
    const onSaveRules = vi.fn();
    const onValidate = vi.fn();
    const onPublish = vi.fn();
    const onSimulate = vi.fn();

    render(
      <EvaluationModelsWorkspace
        models={models}
        versions={versions}
        metrics={metrics}
        rules={rules}
        selectedModel={models[0]}
        selectedVersion={versions[0]}
        onSelectModel={vi.fn()}
        onSelectVersion={vi.fn()}
        onRuleChange={vi.fn()}
        onCreateModel={vi.fn()}
        onCreateVersion={vi.fn()}
        onSaveRules={onSaveRules}
        onValidate={onValidate}
        onPublish={onPublish}
        onSimulate={onSimulate}
        simulationInputs={{ accuracy: '0.91' }}
        onSimulationValueChange={vi.fn()}
        canSimulate
      />
    );

    expect(screen.getAllByText('Enterprise Model')[0]).toBeTruthy();
    expect(screen.getAllByText('Accuracy')[0]).toBeTruthy();
    expect(screen.getAllByText('Итоговый балл = сумма(вес * балл)')[0]).toBeTruthy();

    await user.click(screen.getByRole('button', { name: /Сохранить/ }));
    await user.click(screen.getByRole('button', { name: /Валидация модели/ }));
    await user.click(screen.getByRole('button', { name: /Опубликовать/ }));
    await user.click(screen.getByRole('button', { name: /Симуляция/ }));

    expect(onSaveRules).toHaveBeenCalledTimes(1);
    expect(onValidate).toHaveBeenCalledTimes(1);
    expect(onPublish).toHaveBeenCalledTimes(1);
    expect(onSimulate).toHaveBeenCalledTimes(1);
  });

  it('отображает результат "что-если" с проваленным порогом и чувствительностью', async () => {
    const user = userEvent.setup();
    const onRunWhatIf = vi.fn();
    const onWhatIfSignalValueChange = vi.fn();

    render(
      <EvaluationModelsWorkspace
        models={models}
        versions={versions}
        metrics={metrics}
        rules={rules}
        selectedModel={models[0]}
        selectedVersion={versions[0]}
        onSelectModel={vi.fn()}
        onSelectVersion={vi.fn()}
        onRuleChange={vi.fn()}
        onCreateModel={vi.fn()}
        onCreateVersion={vi.fn()}
        onSaveRules={vi.fn()}
        onValidate={vi.fn()}
        onPublish={vi.fn()}
        onSimulate={vi.fn()}
        onRunWhatIf={onRunWhatIf}
        whatIfSimulation={whatIfSimulation}
        whatIfSignalInputs={{ unsupported_claim_count: '1', latency_ms: '2450' }}
        onWhatIfSignalValueChange={onWhatIfSignalValueChange}
        canRunWhatIf
      />
    );

    expect(screen.getByText('Что-если анализ сигналов')).toBeTruthy();
    expect(screen.getByText('64.9')).toBeTruthy();
    expect(screen.getByText('Δ: -7.40')).toBeTruthy();
    expect(screen.getAllByText('Покрытие требований').length).toBeGreaterThan(0);
    expect(screen.getByText('Не пройдено')).toBeTruthy();
    expect(screen.getAllByText('Неподтвержденные утверждения').length).toBeGreaterThan(0);
    expect(screen.getByText('Р”РѕР±Р°РІСЊС‚Рµ СЃСЃС‹Р»РєСѓ РЅР° С‚СЂРµР±РѕРІР°РЅРёРµ.')).toBeTruthy();

    await user.click(screen.getByRole('button', { name: /Пересчитать/ }));
    expect(onRunWhatIf).toHaveBeenCalledTimes(1);

    const latencyInput = screen.getByDisplayValue('2450');
    await user.clear(latencyInput);
    await user.type(latencyInput, '2500');
    expect(onWhatIfSignalValueChange).toHaveBeenCalled();
  });

  it('emits rule changes from numeric inputs', async () => {
    const user = userEvent.setup();
    const onRuleChange = vi.fn();

    render(
      <EvaluationModelsWorkspace
        models={models}
        versions={versions}
        metrics={metrics}
        rules={rules}
        selectedModel={models[0]}
        selectedVersion={versions[0]}
        onSelectModel={vi.fn()}
        onSelectVersion={vi.fn()}
        onRuleChange={onRuleChange}
        onCreateModel={vi.fn()}
        onCreateVersion={vi.fn()}
        onSaveRules={vi.fn()}
        onValidate={vi.fn()}
        onPublish={vi.fn()}
        onSimulate={vi.fn()}
        simulationInputs={{ accuracy: '0.91' }}
        onSimulationValueChange={vi.fn()}
        canSimulate
      />
    );

    const weightInput = screen.getByDisplayValue('100');
    fireEvent.change(weightInput, { target: { value: '80' } });

    expect(onRuleChange).toHaveBeenCalledWith(0, { weightPercent: 80 });
  });

  it('fires composition actions for adding, moving, dragging and removing metric rules', async () => {
    const user = userEvent.setup();
    const onAddRule = vi.fn();
    const onMoveRule = vi.fn();
    const onReorderRule = vi.fn();
    const onRemoveRule = vi.fn();

    const { rerender } = render(
      <EvaluationModelsWorkspace
        models={models}
        versions={versions}
        metrics={metrics}
        rules={rules}
        selectedModel={models[0]}
        selectedVersion={versions[0]}
        onSelectModel={vi.fn()}
        onSelectVersion={vi.fn()}
        onRuleChange={vi.fn()}
        onCreateModel={vi.fn()}
        onCreateVersion={vi.fn()}
        onAddRule={onAddRule}
        onRemoveRule={onRemoveRule}
        onMoveRule={onMoveRule}
        onReorderRule={onReorderRule}
        onSaveRules={vi.fn()}
        onValidate={vi.fn()}
        onPublish={vi.fn()}
        onSimulate={vi.fn()}
      />
    );

    await user.click(screen.getByRole('button', { name: /Добавить метрику/ }));
    expect(onAddRule).toHaveBeenCalledWith('metric-2');

    rerender(
      <EvaluationModelsWorkspace
        models={models}
        versions={versions}
        metrics={metrics}
        rules={rulesWithTwoMetrics}
        selectedModel={models[0]}
        selectedVersion={versions[0]}
        onSelectModel={vi.fn()}
        onSelectVersion={vi.fn()}
        onRuleChange={vi.fn()}
        onCreateModel={vi.fn()}
        onCreateVersion={vi.fn()}
        onAddRule={onAddRule}
        onRemoveRule={onRemoveRule}
        onMoveRule={onMoveRule}
        onReorderRule={onReorderRule}
        onSaveRules={vi.fn()}
        onValidate={vi.fn()}
        onPublish={vi.fn()}
        onSimulate={vi.fn()}
      />
    );

    await user.click(screen.getByRole('button', { name: /Переместить Accuracy ниже/ }));
    fireEvent.mouseDown(screen.getByRole('row', { name: /Accuracy/ }), { button: 0 });
    fireEvent.mouseEnter(screen.getByRole('row', { name: /Relevance/ }));
    fireEvent.mouseUp(screen.getByRole('row', { name: /Relevance/ }));
    await user.click(screen.getByRole('button', { name: /Удалить Relevance/ }));

    expect(onMoveRule).toHaveBeenCalledWith(0, 1);
    expect(onReorderRule).toHaveBeenCalledWith(0, 1);
    expect(onRemoveRule).toHaveBeenCalledWith(1);
  });

  it('edits group-level rules and expands child metrics', async () => {
    const user = userEvent.setup();
    const onGroupRuleChange = vi.fn();
    const onAddGroup = vi.fn();
    const onReorderRule = vi.fn();

    render(
      <EvaluationModelsWorkspace
        models={models}
        versions={versions}
        metrics={metricsWithSecondGroup}
        groupRules={groupRules}
        rules={rulesWithTwoMetrics}
        selectedModel={models[0]}
        selectedVersion={versions[0]}
        onSelectModel={vi.fn()}
        onSelectVersion={vi.fn()}
        onRuleChange={vi.fn()}
        onGroupRuleChange={onGroupRuleChange}
        onAddGroup={onAddGroup}
        onReorderRule={onReorderRule}
        onCreateModel={vi.fn()}
        onCreateVersion={vi.fn()}
        onSaveRules={vi.fn()}
        onValidate={vi.fn()}
        onPublish={vi.fn()}
        onSimulate={vi.fn()}
      />
    );

    expect(screen.getByText('Группы метрик')).toBeTruthy();
    const groupRow = screen.getByRole('row', { name: /Quality .* 2 метрик/ });
    fireEvent.change(within(groupRow).getAllByRole('spinbutton')[0], { target: { value: '75' } });
    expect(onGroupRuleChange).toHaveBeenCalledWith(0, { weightPercent: 75 });

    await user.click(groupRow);
    expect(screen.getByText('Вес внутри (%)')).toBeTruthy();
    expect(screen.getByRole('list', { name: /Включенные метрики группы Quality/ })).toBeTruthy();
    expect(screen.getAllByRole('columnheader', { name: 'Нормализация' }).length).toBeGreaterThan(0);
    fireEvent.mouseDown(screen.getByRole('listitem', { name: /Accuracy в группе Quality/ }), { button: 0 });
    fireEvent.mouseEnter(screen.getByRole('listitem', { name: /Relevance в группе Quality/ }));
    fireEvent.mouseUp(screen.getByRole('listitem', { name: /Relevance в группе Quality/ }));
    expect(onReorderRule).toHaveBeenCalledWith(0, 1);

    await user.click(screen.getByRole('button', { name: /Добавить группу метрик/ }));
    expect(onAddGroup).toHaveBeenCalledWith('group-2');
  });

  it('edits and saves version parameters', async () => {
    const user = userEvent.setup();
    const onVersionParameterChange = vi.fn();
    const onSaveVersionParameters = vi.fn();

    render(
      <EvaluationModelsWorkspace
        models={models}
        versions={versions}
        metrics={metrics}
        rules={rules}
        selectedModel={models[0]}
        selectedVersion={versions[0]}
        versionParameters={versionParameters}
        onVersionParameterChange={onVersionParameterChange}
        onSaveVersionParameters={onSaveVersionParameters}
        onSelectModel={vi.fn()}
        onSelectVersion={vi.fn()}
        onRuleChange={vi.fn()}
        onCreateModel={vi.fn()}
        onCreateVersion={vi.fn()}
        onSaveRules={vi.fn()}
        onValidate={vi.fn()}
        onPublish={vi.fn()}
        onSimulate={vi.fn()}
      />
    );

    await user.click(screen.getByRole('button', { name: 'Параметры модели' }));
    fireEvent.change(screen.getByLabelText('Порог прохождения'), { target: { value: '85' } });
    await user.click(screen.getByRole('button', { name: /Сохранить параметры/ }));

    expect(onVersionParameterChange).toHaveBeenCalledWith({ verdictPassThreshold: '85' });
    expect(onSaveVersionParameters).toHaveBeenCalledTimes(1);
  });
});
