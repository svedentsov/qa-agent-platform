import { ApiError } from '../../api';
import {createPushQualityRawRequest, pushQualityPlatformTransport} from './platform/pushQualityPlatformTransport';
import type { PushEvaluatorMetadataHistoryV1 } from './pushQualityAuditApiContract.generated';
import type { PushQualityTransport } from './platform/PushQualityHost';

export const createPushEvaluatorMetadataHistoryApi = (transport: PushQualityTransport) => {
  const rawRequest = createPushQualityRawRequest(transport);

  async function getEvaluatorMetadataHistory(projectId: string, evaluatorCode: string,
    beforeRevision: number | null, signal?: AbortSignal, expectedDefinitionCreatedAt?: string): Promise<PushEvaluatorMetadataHistoryV1> {
    if (beforeRevision !== null && !expectedDefinitionCreatedAt) throw new Error('Загрузите историю с начала: для следующей страницы нужна identity проверки.');
    const query = new URLSearchParams({ limit: '25' });
    if (beforeRevision !== null) query.set('beforeRevision', String(beforeRevision));
    if (expectedDefinitionCreatedAt) query.set('expectedDefinitionCreatedAt', expectedDefinitionCreatedAt);
    const path = `/api/v1/projects/${encodeURIComponent(projectId)}/push-evaluators/${encodeURIComponent(evaluatorCode)}/metadata-history?${query}`;
    const response = await rawRequest(path, {
      signal, cache: 'no-store', credentials: 'same-origin',
      headers: { Accept: 'application/json' }
    });
    if (!response.ok) throw new ApiError(response.status, null, response.status === 409
      ? 'Проверка была создана заново. Загрузите историю с начала.'
      : 'Не удалось загрузить историю названия и описания. Повторите запрос.');
    const value: PushEvaluatorMetadataHistoryV1 = await response.json();
    if (value.contractVersion !== 'push-evaluator-metadata-history-v1'
      || value.projectId !== projectId || value.evaluatorCode !== evaluatorCode
      || !Number.isFinite(Date.parse(value.definitionCreatedAt))
      || expectedDefinitionCreatedAt !== undefined && value.definitionCreatedAt !== expectedDefinitionCreatedAt
      || !Number.isFinite(Date.parse(value.recordingStartedAt)) || !Array.isArray(value.items)
      || value.items.length > 25 || value.items.some(item => !Number.isSafeInteger(item.definitionRevision)
        || item.definitionRevision < 1 || !Number.isFinite(Date.parse(item.changedAt))
        || [item.previousLabel, item.previousDescription, item.label, item.description, item.changedBy]
          .some(text => typeof text !== 'string'))
      || value.nextBeforeRevision !== null && (!Number.isSafeInteger(value.nextBeforeRevision) || value.nextBeforeRevision < 1)) {
      throw new Error('Сервер вернул несовместимую историю названия и описания. Обновите данные.');
    }
    return value;
  }

  return Object.freeze({
    getEvaluatorMetadataHistory,
  });
};

const defaultPushEvaluatorMetadataHistoryApi = createPushEvaluatorMetadataHistoryApi(pushQualityPlatformTransport);
export const {
  getEvaluatorMetadataHistory,
} = defaultPushEvaluatorMetadataHistoryApi;
