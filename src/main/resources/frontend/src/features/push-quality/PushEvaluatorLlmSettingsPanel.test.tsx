import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import React from 'react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { PushEvaluatorLlmSettingsPanel } from './PushEvaluatorLlmSettingsPanel';
import { PushLlmSettingsApiError } from './pushEvaluatorLlmSettingsApi';

const projectId = '92a32e7d-7dee-4da3-8607-db7f4279a28a';
const evaluatorCode = 'CHECK_A';
const settingsVersion = 'push-evaluator-llm-settings-v1' as const;
const values = { provider: 'OLLAMA' as const, modelName: 'model-a:14b', temperature: 0.2 };
const changedAt = '2026-09-11T06:00:00Z';
const project = { schemaVersion: settingsVersion, projectId, expectedRevision: 2,
  configured: { revision: 2, active: true, values, changedAt }, effective: values, source: 'PROJECT_DEFAULT' as const };
const inherited = { schemaVersion: settingsVersion, projectId, evaluatorCode, expectedRevision: 0, override: null,
  resolved: { settingsVersion, projectId, evaluatorCode, source: 'PROJECT_DEFAULT' as const,
    projectRevision: 2, evaluatorRevision: 0, values, fingerprint: 'a'.repeat(64) } };
const models = { schemaVersion: settingsVersion, projectId, minimumTemperature: 0, maximumTemperature: 2,
  maximumFractionDigits: 4, models: [
    { provider: 'OLLAMA' as const, modelName: 'model-a:14b', digest: null, family: 'a', parameterSize: '14B', quantization: 'Q4' },
    { provider: 'OLLAMA' as const, modelName: 'model-b:20b', digest: null, family: 'b', parameterSize: '20B', quantization: 'Q4' },
  ] };
const api = vi.hoisted(() => ({ readProject: vi.fn(), readEvaluator: vi.fn(), models: vi.fn(),
  updateProject: vi.fn(), updateEvaluator: vi.fn(), inherit: vi.fn() }));
vi.mock('./pushEvaluatorLlmSettingsApi', async importOriginal => {
  const original = await importOriginal<typeof import('./pushEvaluatorLlmSettingsApi')>();
  return { ...original, readPushProjectLlmSettings: api.readProject, readPushEvaluatorLlmSettings: api.readEvaluator,
    listPushAvailableLlmModels: api.models, updatePushProjectLlmSettings: api.updateProject,
    updatePushEvaluatorLlmSettings: api.updateEvaluator, inheritPushProjectLlmSettings: api.inherit };
});

const renderPanel = (canEdit = true, onDirtyChange = vi.fn()) => render(
  <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false }, mutations: { retry: false } } })}>
    <PushEvaluatorLlmSettingsPanel projectId={projectId} evaluatorCode={evaluatorCode} active canEdit={canEdit}
      onDirtyChange={onDirtyChange} />
  </QueryClientProvider>,
);

describe('model and temperature settings panel', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    api.readProject.mockResolvedValue(project); api.readEvaluator.mockResolvedValue(inherited); api.models.mockResolvedValue(models);
    api.updateProject.mockResolvedValue({ ...project, expectedRevision: 3,
      configured: { revision: 3, active: true, values: { ...values, modelName: 'model-b:20b', temperature: 0.35 }, changedAt },
      effective: { ...values, modelName: 'model-b:20b', temperature: 0.35 } });
    api.updateEvaluator.mockResolvedValue({ ...inherited, expectedRevision: 1,
      override: { revision: 1, active: true, values: { ...values, temperature: 0 }, changedAt },
      resolved: { ...inherited.resolved, source: 'EVALUATOR_OVERRIDE', evaluatorRevision: 1,
        values: { ...values, temperature: 0 } } });
  });
  afterEach(cleanup);

  it('saves one project revision and one evaluator override with Russian decimal input', async () => {
    const dirty = vi.fn(); renderPanel(true, dirty);
    expect(await screen.findByText('Общие настройки проекта')).toBeTruthy();
    expect(screen.getByText('Источник настройки').parentElement?.textContent).toContain('Настройки проекта');
    expect(screen.getByText(/Golden-конвейер использует отдельные зарегистрированные роли/)).toBeTruthy();
    expect(screen.getByText(/не подтверждают новую конфигурацию/)).toBeTruthy();
    const projectModel = document.getElementById('push-project-llm-model') as HTMLSelectElement;
    const projectTemperature = document.getElementById('push-project-llm-temperature') as HTMLInputElement;
    fireEvent.change(projectModel, { target: { value: 'model-b:20b' } });
    fireEvent.change(projectTemperature, { target: { value: '0,35' } });
    fireEvent.click(screen.getByRole('button', { name: 'Сохранить для проекта' }));
    await waitFor(() => expect(api.updateProject).toHaveBeenCalledWith(projectId,
      { expectedRevision: 2, modelName: 'model-b:20b', temperature: 0.35 }));

    const evaluatorTemperature = document.getElementById('push-evaluator-llm-temperature') as HTMLInputElement;
    fireEvent.change(evaluatorTemperature, { target: { value: '0' } });
    fireEvent.click(screen.getByRole('button', { name: 'Сохранить для проверки' }));
    await waitFor(() => expect(api.updateEvaluator).toHaveBeenCalledWith(projectId, evaluatorCode,
      { expectedRevision: 0, modelName: 'model-a:14b', temperature: 0 }));
    expect(dirty).toHaveBeenCalledWith(true);
  });

  it('returns an override to project inheritance without copying values', async () => {
    const overridden = { ...inherited, expectedRevision: 4,
      override: { revision: 4, active: true, values: { ...values, temperature: 0.7 }, changedAt },
      resolved: { ...inherited.resolved, source: 'EVALUATOR_OVERRIDE' as const, evaluatorRevision: 4,
        values: { ...values, temperature: 0.7 } } };
    const tombstone = { ...inherited, expectedRevision: 5,
      override: { revision: 5, active: false, values: null, changedAt },
      resolved: { ...inherited.resolved, evaluatorRevision: 5 } };
    api.readEvaluator.mockResolvedValue(overridden); api.inherit.mockResolvedValue(tombstone);
    renderPanel();
    fireEvent.click(await screen.findByRole('button', { name: 'Использовать настройки проекта' }));
    await waitFor(() => expect(api.inherit).toHaveBeenCalledWith(projectId, evaluatorCode, 4));
    expect(await screen.findByText(/снова использует настройки проекта/)).toBeTruthy();
  });

  it('keeps a saved unavailable model visible without triggering an update', async () => {
    api.models.mockResolvedValue({ ...models, models: [models.models[1]] });
    renderPanel();
    await screen.findByText('Общие настройки проекта');

    const projectModel = document.getElementById('push-project-llm-model') as HTMLSelectElement;
    const saved = Array.from(projectModel.options).find(option => option.value === values.modelName);
    expect(projectModel.value).toBe(values.modelName);
    expect(saved?.disabled).toBe(true);
    expect(saved?.text).toContain('недоступна');
    expect(api.updateProject).not.toHaveBeenCalled();
    expect(api.updateEvaluator).not.toHaveBeenCalled();
  });

  it('keeps a failed draft in place and exposes a read-only mode', async () => {
    api.updateEvaluator.mockRejectedValue(new Error('network'));
    const view = renderPanel();
    await screen.findByText('Общие настройки проекта');
    const input = document.getElementById('push-evaluator-llm-temperature') as HTMLInputElement;
    fireEvent.change(input, { target: { value: '0,55' } });
    fireEvent.click(screen.getByRole('button', { name: 'Сохранить для проверки' }));
    await screen.findByText('Не удалось сохранить');
    expect(input.value).toBe('0,55');
    view.unmount();

    renderPanel(false);
    expect(await screen.findByText('Только просмотр')).toBeTruthy();
    expect(screen.queryByRole('button', { name: 'Сохранить для проекта' })).toBeNull();
    expect(Array.from(document.querySelectorAll('select')).every(field => field.hasAttribute('disabled'))).toBe(true);
  });

  it('shows the field validation error and discards only the cancelled evaluator draft', async () => {
    renderPanel();
    await screen.findByText('Общие настройки проекта');
    const input = document.getElementById('push-evaluator-llm-temperature') as HTMLInputElement;
    const save = screen.getByRole('button', { name: 'Сохранить для проверки' });
    fireEvent.change(input, { target: { value: '2,5' } });
    expect(await screen.findByText('Допустимое значение: от 0 до 2.')).toBeTruthy();
    expect(save).toHaveProperty('disabled', true);

    fireEvent.change(input, { target: { value: '0,55' } });
    expect(save).toHaveProperty('disabled', false);
    fireEvent.click(screen.getAllByRole('button', { name: 'Отменить изменения' })[1]);
    expect(input.value).toBe('0,2');
    expect(save).toHaveProperty('disabled', true);
  });

  it('keeps temperature unchanged when a model becomes incompatible and explains the recovery', async () => {
    api.updateProject.mockRejectedValue(new PushLlmSettingsApiError(422, 'PUSH_LLM_MODEL_INCOMPATIBLE'));
    renderPanel();
    await screen.findByText('Общие настройки проекта');
    const model = document.getElementById('push-project-llm-model') as HTMLSelectElement;
    const temperature = document.getElementById('push-project-llm-temperature') as HTMLInputElement;
    fireEvent.change(temperature, { target: { value: '0,55' } });
    fireEvent.change(model, { target: { value: 'model-b:20b' } });
    expect(temperature.value).toBe('0,55');
    fireEvent.click(screen.getByRole('button', { name: 'Сохранить для проекта' }));
    expect(await screen.findByText('Выбранная модель не поддерживает обязательный формат или размер контекста. Выберите другую доступную модель и повторите сохранение.')).toBeTruthy();
  });

  it('keeps the evaluator draft through a revision conflict and retries on the refreshed revision', async () => {
    const changedElsewhere = { ...inherited, expectedRevision: 3,
      override: { revision: 3, active: true, values: { ...values, temperature: 0.7 }, changedAt },
      resolved: { ...inherited.resolved, source: 'EVALUATOR_OVERRIDE' as const, evaluatorRevision: 3,
        values: { ...values, temperature: 0.7 } } };
    const saved = { ...changedElsewhere, expectedRevision: 4,
      override: { revision: 4, active: true, values: { ...values, temperature: 0.55 }, changedAt },
      resolved: { ...changedElsewhere.resolved, evaluatorRevision: 4, values: { ...values, temperature: 0.55 } } };
    api.readEvaluator.mockResolvedValueOnce(inherited).mockResolvedValueOnce(changedElsewhere);
    api.updateEvaluator.mockRejectedValueOnce(new PushLlmSettingsApiError(409, 'PUSH_LLM_EVALUATOR_SETTINGS_REVISION_CONFLICT'))
      .mockResolvedValueOnce(saved);
    renderPanel();
    await screen.findByText('Общие настройки проекта');
    const input = document.getElementById('push-evaluator-llm-temperature') as HTMLInputElement;
    fireEvent.change(input, { target: { value: '0,55' } });
    fireEvent.click(screen.getByRole('button', { name: 'Сохранить для проверки' }));
    await screen.findByText('Настройки изменены в другой сессии');
    expect(input.value).toBe('0,55');

    fireEvent.click(screen.getByRole('button', { name: 'Загрузить актуальные настройки' }));
    await waitFor(() => expect(api.readEvaluator).toHaveBeenCalledTimes(2));
    expect(input.value).toBe('0,55');

    fireEvent.click(screen.getByRole('button', { name: 'Сохранить для проверки' }));
    await waitFor(() => expect(api.updateEvaluator).toHaveBeenLastCalledWith(projectId, evaluatorCode,
      { expectedRevision: 3, modelName: 'model-a:14b', temperature: 0.55 }));
  });
});
