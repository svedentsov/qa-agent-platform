import { ApiError } from '../../api';
import {createPushQualityRawRequest, pushQualityPlatformTransport} from './platform/pushQualityPlatformTransport';
import type { PushProfileDraft, PushProfileFamily } from './pushProfileApi';
import type { PushEvaluatorForecastV1 } from './pushQualityAuditApiContract.generated';
import { mappingUuid } from './pushEvaluatorMappingApi';
import type { PushQualityTransport } from './platform/PushQualityHost';

export type EvaluatorForecast = PushEvaluatorForecastV1;
export type ForecastSelection = {
  projectId: string; evaluatorCode: string; evaluatorVersionId: string;
  profileDraftId: string; draftRevision: number; from: string; to: string; limit: number;
};
const base = (project: string) => `/api/v1/projects/${encodeURIComponent(project)}`;
export const createPushEvaluatorForecastApi = (transport: PushQualityTransport) => {
  const rawRequest = createPushQualityRawRequest(transport);
  const request = async <T>(url: string, signal: AbortSignal): Promise<T> => {
    const response = await rawRequest(url, {
      signal, cache: 'no-store', credentials: 'same-origin',
      headers: { Accept: 'application/json' }
    });
    if (!response.ok) throw new ApiError(response.status, null, 'Не удалось прочитать данные для прогноза.');
    return response.json() as Promise<T>;
  };

  const forecastFamilies = async (project: string, offset: number, signal: AbortSignal) => {
    const rows = await request<PushProfileFamily[]>(`${base(project)}/push-evaluation-profile-families?limit=25&offset=${offset}`, signal);
    if (!Array.isArray(rows) || rows.length > 25 || rows.some(row => !mappingUuid(row.profileFamilyId)
      || (row.draftId !== null && !mappingUuid(row.draftId)))) throw new Error('Некорректный список профилей.');
    return rows;
  };

  const forecastDraft = async (project: string, draft: string, signal: AbortSignal): Promise<PushProfileDraft> => {
    const value = await request<PushProfileDraft>(`${base(project)}/push-evaluation-profile-drafts/${encodeURIComponent(draft)}`, signal);
    if (value.projectId !== project || value.id !== draft || !Number.isSafeInteger(value.revision) || value.revision < 1)
      throw new Error('Профиль не соответствует выбранному проекту.');
    return value;
  };

  const forecastBindingMatches = (draft: PushProfileDraft, code: string, version: string) => draft.status === 'DRAFT'
    && draft.form.evaluatorBindings.filter(item => item.evaluatorCode === code && item.evaluatorVersionId === version).length === 1;
  const count = (value: unknown): value is number => Number.isSafeInteger(value) && Number(value) >= 0;
  const nullableNumber = (value: unknown) => value === null || (typeof value === 'number' && Number.isFinite(value) && value >= 0);
  const instant = (value: string) => Number.isFinite(Date.parse(value));

  const readEvaluatorForecast = async (selection: ForecastSelection, signal: AbortSignal): Promise<EvaluatorForecast> => {
    const { projectId, evaluatorCode, ...query } = selection;
    const parameters = new URLSearchParams(Object.entries(query).map(([key, value]) => [key, String(value)]));
    const result = await request<EvaluatorForecast>(`${base(projectId)}/push-evaluators/${encodeURIComponent(evaluatorCode)}/forecast?${parameters}`, signal);
    const scope = result.selection, coverage = result.coverage, calls = result.calls, tokens = result.tokens, cost = result.cost;
    if (result.schemaVersion !== 'push-evaluator-forecast-v1' || !scope || !coverage || !calls || !tokens || !cost
      || scope.projectId !== projectId || scope.evaluatorCode !== evaluatorCode || scope.evaluatorVersionId !== selection.evaluatorVersionId
      || scope.profileDraftId !== selection.profileDraftId || scope.draftRevision !== selection.draftRevision
      || Date.parse(result.from) !== Date.parse(selection.from) || Date.parse(result.to) !== Date.parse(selection.to)
      || !instant(result.observedAt) || !instant(result.expiresAt) || Date.parse(result.expiresAt) <= Date.parse(result.observedAt)
      || ![coverage.totalRows, coverage.scannedRows, coverage.applicableRows, coverage.ineligibleRows, coverage.unknownRows,
      coverage.unscannedRows, calls.logicalInvocations, calls.physicalCallsUpperBound, tokens.estimatedRows, tokens.unavailableRows].every(count)
      || coverage.scannedRows > selection.limit || coverage.scannedRows !== coverage.applicableRows + coverage.ineligibleRows + coverage.unknownRows
      || coverage.totalRows !== coverage.scannedRows + coverage.unscannedRows || coverage.sampleLimited !== (coverage.unscannedRows > 0)
      || !['NO_DATA', 'PARTIAL', 'ZERO_COVERAGE', 'READY'].includes(coverage.state)
      || (coverage.state === 'NO_DATA') !== (coverage.totalRows === 0)
      || ![coverage.minimumPercent, coverage.maximumPercent, tokens.estimatedInputTokens, tokens.minimumOutputTokens,
      tokens.maximumOutputTokens, cost.estimatedMinimum, cost.estimatedMaximum].every(nullableNumber)
      || ((coverage.minimumPercent === null || coverage.maximumPercent === null) !== (coverage.totalRows === 0))
      || (coverage.minimumPercent !== null && coverage.maximumPercent !== null
        && (coverage.minimumPercent > coverage.maximumPercent || coverage.maximumPercent > 100))
      || calls.logicalInvocations !== coverage.applicableRows || !['LLM', 'DETERMINISTIC'].includes(calls.mechanism)
      || calls.physicalCallsUpperBound !== (calls.mechanism === 'LLM' ? coverage.applicableRows : 0)
      || tokens.estimatedRows + tokens.unavailableRows !== coverage.applicableRows
      || (cost.state === 'ESTIMATED' && (cost.estimatedMinimum === null || cost.estimatedMaximum === null || !cost.rateCardVersionId
        || cost.estimatedMinimum > cost.estimatedMaximum || cost.currency !== 'USD'))
      || (!['ESTIMATED', 'NO_MODEL_CALL'].includes(cost.state) && (cost.estimatedMinimum !== null || cost.estimatedMaximum !== null))
      || result.modelInvoked !== false || result.budgetReserved !== false || result.releaseEvidenceCreated !== false
      || calls.includesRetries !== false || calls.includesCacheReuse !== false) {
      throw new Error('Ответ прогноза не соответствует выбранным данным.');
    }
    return result;
  };

  const forecastFailureText = (error: unknown): string => {
    if (!(error instanceof ApiError)) return 'Не удалось получить достоверный прогноз. Повторите расчёт.';
    switch (error.status) {
      case 400: return 'Проверьте период: от 1 до 90 дней и не позднее сегодняшнего дня.';
      case 401: case 403: return 'Нет доступа к прогнозу. Проверьте вход и права проекта.';
      case 404: return 'Выбранный черновик или версия недоступны. Обновите выбор профиля.';
      case 409: case 412: return 'Настройки или исходные данные изменились во время расчёта. Рассчитайте прогноз заново.';
      case 422: return 'Не удалось подтвердить настройки или справочники. Проверьте сохранённую версию и привязки черновика профиля.';
      case 503: return 'Расчёт не завершён вовремя. Сократите период и повторите запрос.';
      default: return 'Прогноз сейчас недоступен. Повторите расчёт позже.';
    }
  };

  return Object.freeze({
    forecastFamilies,
    forecastDraft,
    forecastBindingMatches,
    readEvaluatorForecast,
    forecastFailureText,
  });
};

const defaultPushEvaluatorForecastApi = createPushEvaluatorForecastApi(pushQualityPlatformTransport);
export const {
  forecastFamilies,
  forecastDraft,
  forecastBindingMatches,
  readEvaluatorForecast,
  forecastFailureText,
} = defaultPushEvaluatorForecastApi;
