import { afterEach, describe, expect, it, vi } from 'vitest';
import {
  inheritPushProjectLlmSettings,
  parsePushAvailableLlmModels,
  parsePushEvaluatorLlmSettings,
  parsePushProjectLlmSettings,
  PushLlmSettingsApiError,
  updatePushEvaluatorLlmSettings,
} from './pushEvaluatorLlmSettingsApi';

const projectId = '92a32e7d-7dee-4da3-8607-db7f4279a28a';
const evaluatorCode = 'CHECK_A';
const values = { provider: 'OLLAMA', modelName: 'gpt-oss:20b', temperature: 0.25 };
const changedAt = '2026-09-11T06:00:00Z';

const project = {
  schemaVersion: 'push-evaluator-llm-settings-v1', projectId, expectedRevision: 3,
  configured: { revision: 3, active: true, values, changedAt }, effective: values, source: 'PROJECT_DEFAULT',
};
const evaluator = {
  schemaVersion: 'push-evaluator-llm-settings-v1', projectId, evaluatorCode, expectedRevision: 0, override: null,
  resolved: { settingsVersion: 'push-evaluator-llm-settings-v1', projectId, evaluatorCode, source: 'PROJECT_DEFAULT',
    projectRevision: 3, evaluatorRevision: 0, values, fingerprint: 'a'.repeat(64) },
};

afterEach(() => vi.unstubAllGlobals());

describe('evaluator LLM settings API', () => {
  it('projects the versioned project, evaluator and available-model contracts', () => {
    expect(parsePushProjectLlmSettings({ ...project, privateActor: 'discarded' }, projectId)).toEqual(project);
    expect(parsePushEvaluatorLlmSettings({ ...evaluator, privateRuntime: 'discarded' }, projectId, evaluatorCode)).toEqual(evaluator);
    expect(parsePushAvailableLlmModels({
      schemaVersion: 'push-evaluator-llm-settings-v1', projectId,
      models: [{ provider: 'OLLAMA', modelName: 'gpt-oss:20b', digest: 'sha256:runtime', family: 'gptoss',
        parameterSize: '20B', quantization: 'MXFP4', privatePath: 'discarded' }],
      minimumTemperature: 0, maximumTemperature: 2, maximumFractionDigits: 4,
    }, projectId)).toMatchObject({ projectId, maximumTemperature: 2,
      models: [{ modelName: 'gpt-oss:20b', parameterSize: '20B' }] });
  });

  it('accepts an inheritance tombstone but rejects scope and revision drift', () => {
    const tombstone = {
      ...evaluator, expectedRevision: 4,
      override: { revision: 4, active: false, values: null, changedAt },
      resolved: { ...evaluator.resolved, evaluatorRevision: 4 },
    };
    expect(parsePushEvaluatorLlmSettings(tombstone, projectId, evaluatorCode).override?.active).toBe(false);
    expect(() => parsePushEvaluatorLlmSettings({ ...tombstone, projectId: 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa' }, projectId, evaluatorCode)).toThrow();
    expect(() => parsePushEvaluatorLlmSettings({ ...tombstone, expectedRevision: 5 }, projectId, evaluatorCode)).toThrow();
  });

  it('sends model and temperature atomically and deletes an override with its exact revision', async () => {
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(new Response(JSON.stringify({
        ...evaluator, expectedRevision: 1,
        override: { revision: 1, active: true, values: { ...values, temperature: 0.35 }, changedAt },
        resolved: { ...evaluator.resolved, source: 'EVALUATOR_OVERRIDE', evaluatorRevision: 1,
          values: { ...values, temperature: 0.35 } },
      }), { status: 200 }))
      .mockResolvedValueOnce(new Response(JSON.stringify({
        ...evaluator, expectedRevision: 2,
        override: { revision: 2, active: false, values: null, changedAt },
        resolved: { ...evaluator.resolved, evaluatorRevision: 2 },
      }), { status: 200 }));
    vi.stubGlobal('fetch', fetchMock);

    await updatePushEvaluatorLlmSettings(projectId, evaluatorCode,
      { expectedRevision: 0, modelName: 'gpt-oss:20b', temperature: 0.35 });
    await inheritPushProjectLlmSettings(projectId, evaluatorCode, 1);

    expect(fetchMock).toHaveBeenNthCalledWith(1,
      `/api/v1/projects/${projectId}/push-quality/llm-settings/evaluators/${evaluatorCode}`,
      expect.objectContaining({ method: 'PUT', body: JSON.stringify({ expectedRevision: 0, modelName: 'gpt-oss:20b', temperature: 0.35 }) }));
    expect(fetchMock).toHaveBeenNthCalledWith(2,
      `/api/v1/projects/${projectId}/push-quality/llm-settings/evaluators/${evaluatorCode}?expectedRevision=1`,
      expect.objectContaining({ method: 'DELETE' }));
  });

  it('gives an actionable recovery message for an incompatible model', () => {
    expect(new PushLlmSettingsApiError(422, 'PUSH_LLM_MODEL_INCOMPATIBLE').message)
      .toBe('Выбранная модель не поддерживает обязательный формат или размер контекста. Выберите другую доступную модель и повторите сохранение.');
  });
});
