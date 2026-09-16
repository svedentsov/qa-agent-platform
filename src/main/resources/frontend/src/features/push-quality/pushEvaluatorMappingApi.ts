import { ApiError } from '../../api';
import {createPushQualityRawRequest, pushQualityPlatformTransport} from './platform/pushQualityPlatformTransport';
import type { PushDatasetRevision, PushDatasetSummary } from './pushDatasetMvpStore';
import type {
  PushEvaluatorMappingPreviewRequestV1, PushEvaluatorMappingPreviewV1,
  PushEvaluatorMappingSourceItemsV1,
} from './pushQualityAuditApiContract.generated';
import type { PushQualityTransport } from './platform/PushQualityHost';

export type MappingDataset = Pick<PushDatasetSummary, 'id' | 'projectId' | 'name' | 'purpose' | 'status'>;
const base = (projectId: string) => `/api/v1/projects/${encodeURIComponent(projectId)}`;
const datasets = (projectId: string) => `${base(projectId)}/push-quality/datasets`;
export const mappingUuid = (value: string) => /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(value);
const allowed = (purpose: string) => purpose === 'REGRESSION' || purpose === 'CALIBRATION';

// Never surface server error bodies: a failed parser or intermediary may echo private input.
export const createPushEvaluatorMappingApi = (transport: PushQualityTransport) => {
  const rawRequest = createPushQualityRawRequest(transport);
  const request = async <T>(path: string, signal: AbortSignal, body?: PushEvaluatorMappingPreviewRequestV1): Promise<T> => {
    const response = await rawRequest(path, {
      method: body ? 'POST' : 'GET', signal, cache: 'no-store', credentials: 'same-origin',
      headers: { Accept: 'application/json', ...(body ? { 'Content-Type': 'application/json' } : {}) },
      ...(body ? { body: JSON.stringify(body) } : {}),
    });
    if (!response.ok) throw new ApiError(response.status, null, `Не удалось получить подстановку: HTTP ${response.status}`);
    return response.json() as Promise<T>;
  };

  /** Header read only: deliberately does not use the mutable-item fallback in listPushDatasetsMvp. */
  const listMappingDatasets = async (projectId: string, signal: AbortSignal): Promise<MappingDataset[]> => {
    const rows = await request<MappingDataset[]>(datasets(projectId), signal);
    if (rows.some(row => row.projectId !== projectId)) throw new Error('Наборы относятся к другому проекту.');
    return rows.filter(row => row.status === 'ACTIVE' && allowed(row.purpose)).map(({ id, projectId: project, name, purpose, status }) => ({
      id, projectId: project, name, purpose, status,
    }));
  };

  const listMappingRevisions = async (projectId: string, datasetId: string, signal: AbortSignal): Promise<PushDatasetRevision[]> => {
    const rows = await request<PushDatasetRevision[]>(`${datasets(projectId)}/${encodeURIComponent(datasetId)}/test-revisions`, signal);
    if (rows.some(row => row.projectId !== projectId || row.datasetId !== datasetId)) throw new Error('Ревизии относятся к другому набору.');
    return rows.filter(row => allowed(row.purpose));
  };

  const listMappingSourceItems = async (projectId: string, datasetId: string, revisionId: string,
    afterOrdinal: number, signal: AbortSignal): Promise<PushEvaluatorMappingSourceItemsV1> => {
    const result = await request<PushEvaluatorMappingSourceItemsV1>(`${datasets(projectId)}/${encodeURIComponent(datasetId)}`
      + `/revisions/${encodeURIComponent(revisionId)}/input-items?${new URLSearchParams({ afterOrdinal: String(afterOrdinal), limit: '25' })}`, signal);
    let previous = afterOrdinal;
    const seen = new Set<string>();
    if (result.projectId !== projectId || result.dataset.datasetId !== datasetId || result.dataset.revisionId !== revisionId
      || !allowed(result.dataset.purpose) || result.afterOrdinal !== afterOrdinal || result.limit !== 25 || result.items.length > 25
      || result.items.some(row => {
        const invalid = !mappingUuid(row.itemId) || seen.has(row.itemId) || !Number.isSafeInteger(row.ordinal) || row.ordinal <= previous
          || !Number.isSafeInteger(row.itemRevision) || row.itemRevision < 1;
        seen.add(row.itemId); previous = row.ordinal; return invalid;
      }) || (result.nextAfterOrdinal !== null && (!result.items.length || result.nextAfterOrdinal !== previous))) {
      throw new Error('Сервер вернул другую ревизию или некорректную страницу строк.');
    }
    return result;
  };

  const previewEvaluatorMapping = async (projectId: string, evaluatorCode: string, versionId: string,
    body: PushEvaluatorMappingPreviewRequestV1, signal: AbortSignal): Promise<PushEvaluatorMappingPreviewV1> => {
    if (!mappingUuid(versionId) || !mappingUuid(body.profileId) || !mappingUuid(body.datasetId) || !mappingUuid(body.datasetRevisionId)
      || !Number.isSafeInteger(body.profileVersion) || body.profileVersion < 1 || body.profileVersion > 2147483647
      || body.itemIds.length < 1 || body.itemIds.length > 10 || new Set(body.itemIds).size !== body.itemIds.length
      || body.itemIds.some(id => !mappingUuid(id))) throw new Error('Выберите точную публикацию, ревизию и от 1 до 10 строк.');
    const result = await request<PushEvaluatorMappingPreviewV1>(`${base(projectId)}/push-evaluators/${encodeURIComponent(evaluatorCode)}`
      + `/versions/${encodeURIComponent(versionId)}/input-mapping-preview`, signal, body);
    if (result.schemaVersion !== 'push-evaluator-input-mapping-preview-v1' || result.projectId !== projectId
      || result.evaluatorCode !== evaluatorCode || result.evaluatorVersionId !== versionId
      || (result.context.profileId !== body.profileId && result.context.profileFamilyId !== body.profileId)
      || result.context.profileVersion !== body.profileVersion || result.dataset.datasetId !== body.datasetId
      || result.dataset.revisionId !== body.datasetRevisionId || !allowed(result.dataset.purpose)
      || result.providerCallMade !== false || result.readinessEvidenceCreated !== false
      || result.rows.length !== body.itemIds.length || result.rows.some((row, index) => row.itemId !== body.itemIds[index])) {
      throw new Error('Сервер вернул другую подстановку. Повторите выбор контекста.');
    }
    return result;
  };

  const mappingFailureText = (error: unknown) => error instanceof ApiError && error.status === 403
    ? 'Нет доступа к выбранным данным. Проверьте права проекта.'
    : error instanceof ApiError && error.status === 404
      ? 'Точная ревизия или публикация недоступна. Выберите другой источник.'
      : error instanceof ApiError && error.status === 422
        ? 'Не удалось подтвердить сохранённую привязку или данные ревизии. Проверьте выбранную публикацию.'
        : 'Не удалось прочитать данные. Повторите запрос или измените выбор.';

  return Object.freeze({
    listMappingDatasets,
    listMappingRevisions,
    listMappingSourceItems,
    previewEvaluatorMapping,
    mappingFailureText,
  });
};

const defaultPushEvaluatorMappingApi = createPushEvaluatorMappingApi(pushQualityPlatformTransport);
export const {
  listMappingDatasets,
  listMappingRevisions,
  listMappingSourceItems,
  previewEvaluatorMapping,
  mappingFailureText,
} = defaultPushEvaluatorMappingApi;
