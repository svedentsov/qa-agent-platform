import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import {
  EvaluationModelSummaryResponse,
  EvaluationModelVersionResponse,
  MetricDefinitionResponse,
  MetricRuleRequest,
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
    formula: 'Final Score = sum(weight * score)',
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
      />
    );

    expect(screen.getAllByText('Enterprise Model')[0]).toBeTruthy();
    expect(screen.getByText('Accuracy')).toBeTruthy();
    expect(screen.getAllByText('Final Score = sum(weight * score)')[0]).toBeTruthy();

    await user.click(screen.getByRole('button', { name: /Сохранить/ }));
    await user.click(screen.getByRole('button', { name: /Валидировать/ }));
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
      />
    );

    const weightInput = screen.getByDisplayValue('100');
    fireEvent.change(weightInput, { target: { value: '80' } });

    expect(onRuleChange).toHaveBeenCalledWith(0, { weightPercent: 80 });
  });
});
