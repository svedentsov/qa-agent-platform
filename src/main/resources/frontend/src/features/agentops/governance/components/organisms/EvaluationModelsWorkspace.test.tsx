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
