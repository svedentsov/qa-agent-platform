import { ApiError } from '../../api';
import {
  createPushQualityJsonRequest,
  isSuccessfulPushQualityStatus,
  pushQualityPlatformTransport,
} from './platform/pushQualityPlatformTransport';
import type { PushQualityTransport } from './platform/PushQualityHost';

const SCHEMA_VERSION = 'push-evaluator-llm-settings-v1' as const;

export type PushLlmSettingsSource =
  | 'SYSTEM_DEFAULT'
  | 'PROJECT_DEFAULT'
  | 'EVALUATOR_OVERRIDE';

export type PushLlmSettingsValues = {
  provider: 'OLLAMA';
  modelName: string;
  temperature: number;
};

export type PushLlmSettingsRevision = {
  revision: number;
  active: boolean;
  values: PushLlmSettingsValues | null;
  changedAt: string;
};

export type PushProjectLlmSettings = {
  schemaVersion: typeof SCHEMA_VERSION;
  projectId: string;
  expectedRevision: number;
  configured: PushLlmSettingsRevision | null;
  effective: PushLlmSettingsValues;
  source: Exclude<PushLlmSettingsSource, 'EVALUATOR_OVERRIDE'>;
};

export type PushResolvedEvaluatorLlmSettings = {
  settingsVersion: typeof SCHEMA_VERSION;
  projectId: string;
  evaluatorCode: string;
  source: PushLlmSettingsSource;
  projectRevision: number;
  evaluatorRevision: number;
  values: PushLlmSettingsValues;
  fingerprint: string;
};

export type PushEvaluatorLlmSettings = {
  schemaVersion: typeof SCHEMA_VERSION;
  projectId: string;
  evaluatorCode: string;
  expectedRevision: number;
  override: PushLlmSettingsRevision | null;
  resolved: PushResolvedEvaluatorLlmSettings;
};

export type PushAvailableLlmModel = {
  provider: 'OLLAMA';
  modelName: string;
  digest: string | null;
  family: string | null;
  parameterSize: string | null;
  quantization: string | null;
};

export type PushAvailableLlmModels = {
  schemaVersion: typeof SCHEMA_VERSION;
  projectId: string;
  models: PushAvailableLlmModel[];
  minimumTemperature: number;
  maximumTemperature: number;
  maximumFractionDigits: number;
};

export type PushLlmSettingsUpdate = {
  expectedRevision: number;
  modelName: string;
  temperature: number;
};

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;
const EVALUATOR = /^[A-Z][A-Z0-9_]{0,119}$/;
const DIGEST = /^[0-9a-f]{64}$/;
const SAFE_CODES = new Set([
  'PUSH_LLM_SETTINGS_REVISION_CONFLICT',
  'PUSH_LLM_PROJECT_SETTINGS_REVISION_CONFLICT',
  'PUSH_LLM_EVALUATOR_SETTINGS_REVISION_CONFLICT',
  'PUSH_LLM_MODEL_INCOMPATIBLE',
  'PUSH_LLM_MODEL_UNAVAILABLE',
  'PUSH_LLM_MODELS_UNAVAILABLE',
  'PUSH_LLM_SETTINGS_UNAVAILABLE',
  'PUSH_LLM_EVALUATOR_NOT_MODEL_BACKED',
  'PUSH_LLM_EVALUATOR_VERSION_UNAVAILABLE',
]);

export class PushLlmSettingsResponseError extends Error {
  constructor() {
    super('Сервер вернул неполные или несовместимые настройки модели. Обновите страницу.');
  }
}

export class PushLlmSettingsApiError extends ApiError {
  constructor(status: number, readonly code: string | null = null) {
    super(status, null, code?.endsWith('_SETTINGS_REVISION_CONFLICT') === true || status === 409
      ? 'Настройки уже изменены в другой сессии. Обновите данные и повторите.'
      : code === 'PUSH_LLM_MODEL_INCOMPATIBLE'
        ? 'Выбранная модель не поддерживает обязательный формат или размер контекста. Выберите другую доступную модель и повторите сохранение.'
        : code === 'PUSH_LLM_MODEL_UNAVAILABLE'
          ? 'Выбранная модель сейчас недоступна. Проверьте подключение и повторите.'
          : status === 403
            ? 'Недостаточно прав для изменения настроек модели.'
            : 'Не удалось выполнить запрос настроек модели. Повторите позже.');
  }
}

function check(value: unknown): asserts value {
  if (!value) throw new PushLlmSettingsResponseError();
}

function record(value: unknown): Record<string, unknown> {
  check(value !== null && typeof value === 'object' && !Array.isArray(value));
  return value as Record<string, unknown>;
}

function text(value: unknown, maximum = 200): string {
  check(typeof value === 'string' && value.trim().length > 0 && value.trim().length <= maximum);
  return value.trim();
}

function uuid(value: unknown): string {
  const result = text(value, 36);
  check(UUID.test(result));
  return result;
}

function evaluatorCode(value: unknown): string {
  const result = text(value, 120);
  check(EVALUATOR.test(result));
  return result;
}

function integer(value: unknown, minimum = 0, maximum = Number.MAX_SAFE_INTEGER): number {
  check(typeof value === 'number' && Number.isSafeInteger(value) && value >= minimum && value <= maximum);
  return value;
}

function decimal(value: unknown, minimum = 0, maximum = 2): number {
  check(typeof value === 'number' && Number.isFinite(value) && value >= minimum && value <= maximum);
  return value;
}

function nullableText(value: unknown, maximum: number): string | null {
  if (value === null) return null;
  return text(value, maximum);
}

function date(value: unknown): string {
  const result = text(value, 64);
  check(Number.isFinite(Date.parse(result)));
  return result;
}

function values(raw: unknown): PushLlmSettingsValues {
  const value = record(raw);
  check(value.provider === 'OLLAMA');
  return {
    provider: 'OLLAMA',
    modelName: text(value.modelName),
    temperature: decimal(value.temperature),
  };
}

function revision(raw: unknown): PushLlmSettingsRevision {
  const value = record(raw);
  check(typeof value.active === 'boolean');
  const parsedValues = value.values === null ? null : values(value.values);
  check(value.active === (parsedValues !== null));
  return {
    revision: integer(value.revision, 1),
    active: value.active,
    values: parsedValues,
    changedAt: date(value.changedAt),
  };
}

function resolved(raw: unknown, projectId: string, evaluator: string): PushResolvedEvaluatorLlmSettings {
  const value = record(raw);
  const source = value.source;
  check(value.settingsVersion === SCHEMA_VERSION && value.projectId === projectId
    && value.evaluatorCode === evaluator
    && (source === 'SYSTEM_DEFAULT' || source === 'PROJECT_DEFAULT' || source === 'EVALUATOR_OVERRIDE'));
  const fingerprint = text(value.fingerprint, 64);
  check(DIGEST.test(fingerprint));
  return {
    settingsVersion: SCHEMA_VERSION,
    projectId,
    evaluatorCode: evaluator,
    source,
    projectRevision: integer(value.projectRevision),
    evaluatorRevision: integer(value.evaluatorRevision),
    values: values(value.values),
    fingerprint,
  };
}

export function parsePushProjectLlmSettings(raw: unknown, expectedProjectId: string): PushProjectLlmSettings {
  const projectId = uuid(expectedProjectId);
  const value = record(raw);
  check(value.schemaVersion === SCHEMA_VERSION && value.projectId === projectId);
  const configured = value.configured === null ? null : revision(value.configured);
  const expectedRevision = integer(value.expectedRevision);
  const source = value.source;
  check(source === 'SYSTEM_DEFAULT' || source === 'PROJECT_DEFAULT');
  check((configured === null) === (expectedRevision === 0)
    && (configured === null || configured.active && configured.revision === expectedRevision)
    && (source === 'SYSTEM_DEFAULT') === (configured === null));
  const effective = values(value.effective);
  check(configured === null || JSON.stringify(configured.values) === JSON.stringify(effective));
  return { schemaVersion: SCHEMA_VERSION, projectId, expectedRevision, configured, effective, source };
}

export function parsePushEvaluatorLlmSettings(
  raw: unknown,
  expectedProjectId: string,
  expectedEvaluatorCode: string,
): PushEvaluatorLlmSettings {
  const projectId = uuid(expectedProjectId);
  const evaluator = evaluatorCode(expectedEvaluatorCode);
  const value = record(raw);
  check(value.schemaVersion === SCHEMA_VERSION && value.projectId === projectId && value.evaluatorCode === evaluator);
  const override = value.override === null ? null : revision(value.override);
  const expectedRevision = integer(value.expectedRevision);
  const effective = resolved(value.resolved, projectId, evaluator);
  check((override === null) === (expectedRevision === 0)
    && (override === null || override.revision === expectedRevision)
    && effective.evaluatorRevision === expectedRevision
    && (effective.source === 'EVALUATOR_OVERRIDE') === Boolean(override?.active)
    && (!override?.active || JSON.stringify(override.values) === JSON.stringify(effective.values)));
  return { schemaVersion: SCHEMA_VERSION, projectId, evaluatorCode: evaluator, expectedRevision, override, resolved: effective };
}

export function parsePushAvailableLlmModels(raw: unknown, expectedProjectId: string): PushAvailableLlmModels {
  const projectId = uuid(expectedProjectId);
  const value = record(raw);
  check(value.schemaVersion === SCHEMA_VERSION && value.projectId === projectId && Array.isArray(value.models));
  const models = value.models.map(rawModel => {
    const model = record(rawModel);
    check(model.provider === 'OLLAMA');
    return {
      provider: 'OLLAMA' as const,
      modelName: text(model.modelName),
      digest: nullableText(model.digest, 200),
      family: nullableText(model.family, 200),
      parameterSize: nullableText(model.parameterSize, 80),
      quantization: nullableText(model.quantization, 80),
    };
  });
  check(new Set(models.map(model => model.modelName)).size === models.length);
  const minimumTemperature = decimal(value.minimumTemperature);
  const maximumTemperature = decimal(value.maximumTemperature, minimumTemperature);
  return {
    schemaVersion: SCHEMA_VERSION,
    projectId,
    models,
    minimumTemperature,
    maximumTemperature,
    maximumFractionDigits: integer(value.maximumFractionDigits, 0, 8),
  };
}

const basePath = (projectId: string): string => (
  `/api/v1/projects/${encodeURIComponent(uuid(projectId))}/push-quality/llm-settings`
);

const evaluatorPath = (projectId: string, evaluator: string): string => (
  `${basePath(projectId)}/evaluators/${encodeURIComponent(evaluatorCode(evaluator))}`
);

export const createPushEvaluatorLlmSettingsApi = (transport: PushQualityTransport) => {
  const jsonRequest = createPushQualityJsonRequest(transport);

  async function request(path: string, method: 'GET' | 'PUT' | 'DELETE', body?: unknown, signal?: AbortSignal): Promise<unknown> {
    const response = await jsonRequest<unknown>(path, {
      method,
      signal,
      credentials: 'same-origin',
      cache: 'no-store',
      headers: {
        Accept: 'application/json',
        ...(body === undefined ? {} : { 'Content-Type': 'application/json' }),
      },
      ...(body === undefined ? {} : { body: JSON.stringify(body) }),
    });
    if (!isSuccessfulPushQualityStatus(response.status)) {
      let code: string | null = null;
      try {
        const raw = record(response.data);
        if (typeof raw.code === 'string' && SAFE_CODES.has(raw.code)) code = raw.code;
      } catch { /* Error bodies are untrusted and never rendered. */ }
      throw new PushLlmSettingsApiError(response.status, code);
    }
    return response.data;
  }

  function update(value: PushLlmSettingsUpdate): PushLlmSettingsUpdate {
    check(Number.isSafeInteger(value.expectedRevision) && value.expectedRevision >= 0);
    const modelName = text(value.modelName);
    const temperature = decimal(value.temperature);
    check(new RegExp(`^\\d+(?:\\.\\d{1,4})?$`).test(String(temperature)));
    return { expectedRevision: value.expectedRevision, modelName, temperature };
  }

  async function readPushProjectLlmSettings(projectId: string, signal?: AbortSignal) {
    return parsePushProjectLlmSettings(await request(basePath(projectId), 'GET', undefined, signal), projectId);
  }

  async function readPushEvaluatorLlmSettings(projectId: string, evaluator: string, signal?: AbortSignal) {
    return parsePushEvaluatorLlmSettings(await request(evaluatorPath(projectId, evaluator), 'GET', undefined, signal), projectId, evaluator);
  }

  async function listPushAvailableLlmModels(projectId: string, signal?: AbortSignal) {
    return parsePushAvailableLlmModels(await request(`${basePath(projectId)}/models`, 'GET', undefined, signal), projectId);
  }

  async function updatePushProjectLlmSettings(projectId: string, body: PushLlmSettingsUpdate) {
    return parsePushProjectLlmSettings(await request(basePath(projectId), 'PUT', update(body)), projectId);
  }

  async function updatePushEvaluatorLlmSettings(projectId: string, evaluator: string, body: PushLlmSettingsUpdate) {
    return parsePushEvaluatorLlmSettings(await request(evaluatorPath(projectId, evaluator), 'PUT', update(body)), projectId, evaluator);
  }

  async function inheritPushProjectLlmSettings(projectId: string, evaluator: string, expectedRevision: number) {
    check(Number.isSafeInteger(expectedRevision) && expectedRevision >= 0);
    const path = `${evaluatorPath(projectId, evaluator)}?expectedRevision=${encodeURIComponent(String(expectedRevision))}`;
    return parsePushEvaluatorLlmSettings(await request(path, 'DELETE'), projectId, evaluator);
  }

  return Object.freeze({
    readPushProjectLlmSettings,
    readPushEvaluatorLlmSettings,
    listPushAvailableLlmModels,
    updatePushProjectLlmSettings,
    updatePushEvaluatorLlmSettings,
    inheritPushProjectLlmSettings,
  });
};

const defaultPushEvaluatorLlmSettingsApi = createPushEvaluatorLlmSettingsApi(pushQualityPlatformTransport);
export const {
  readPushProjectLlmSettings,
  readPushEvaluatorLlmSettings,
  listPushAvailableLlmModels,
  updatePushProjectLlmSettings,
  updatePushEvaluatorLlmSettings,
  inheritPushProjectLlmSettings,
} = defaultPushEvaluatorLlmSettingsApi;
