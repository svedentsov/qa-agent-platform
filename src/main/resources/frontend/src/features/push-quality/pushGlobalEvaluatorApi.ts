import { ApiError, buildIdentityHeaders } from '../../api';
import type {
  ActivatePushGlobalEvaluatorRequestV1,
  CreatePushGlobalEvaluatorRequestV1,
  CreatePushGlobalEvaluatorVersionRequestV1,
  MovePushGlobalEvaluatorLabelRequestV1,
  PushGlobalEvaluatorVersionLabelV1,
  PushGlobalEvaluatorCatalogV1,
  PushGlobalEvaluatorDetailV1,
  PushGlobalEvaluatorVersionV1,
  UpdatePushGlobalEvaluatorRequestV1,
} from './pushQualityAuditApiContract.generated';

export type {
  CreatePushGlobalEvaluatorRequestV1,
  CreatePushGlobalEvaluatorVersionRequestV1,
  PushGlobalEvaluatorCatalogV1,
  PushGlobalEvaluatorContentV1,
  PushGlobalEvaluatorDefinitionSummaryV1,
  PushGlobalEvaluatorDetailV1,
  PushGlobalEvaluatorExampleV1,
  PushEvaluatorNumericRubricV1,
  PushGlobalEvaluatorRendererConfigurationV1,
  PushGlobalEvaluatorVersionSummaryV1,
  PushGlobalEvaluatorVersionV1,
  UpdatePushGlobalEvaluatorRequestV1,
} from './pushQualityAuditApiContract.generated';

export type PushGlobalEvaluatorEnvelope<T> = {
  resource: T;
  etag: string;
};

export type DeletePushGlobalEvaluatorResponseV1 = {
  evaluatorCode: string;
  deleted: boolean;
};

const BASE = '/api/v1/push-evaluators';

const readErrorPayload = async (response: Response): Promise<unknown> => {
  const text = await response.text();
  if (!text) return { message: `HTTP ${response.status}` };
  try {
    return JSON.parse(text) as unknown;
  } catch {
    return { message: text };
  }
};

const errorMessage = (payload: unknown, status: number): string => {
  if (payload && typeof payload === 'object') {
    const value = payload as Record<string, unknown>;
    for (const key of ['detail', 'message', 'error', 'title']) {
      const candidate = value[key];
      if (typeof candidate === 'string' && candidate) return candidate;
    }
  }
  return `Не удалось выполнить операцию с глобальной проверкой: HTTP ${status}`;
};

const request = async <T>(
  path: string,
  init: RequestInit = {},
): Promise<{ data: T; etag: string | null }> => {
  const response = await fetch(path, {
    ...init,
    headers: {
      Accept: 'application/json',
      ...(init.body === undefined ? {} : { 'Content-Type': 'application/json' }),
      ...buildIdentityHeaders(path),
      ...init.headers,
    },
  });
  if (!response.ok) {
    const payload = await readErrorPayload(response);
    throw new ApiError(
      response.status,
      payload,
      errorMessage(payload, response.status),
    );
  }
  return {
    data: await response.json() as T,
    etag: response.headers.get('etag'),
  };
};

const get = async <T>(path: string): Promise<T> => (
  await request<T>(path)
).data;

const codePath = (evaluatorCode: string): string => (
  `${BASE}/${encodeURIComponent(evaluatorCode)}`
);

const fallbackEtag = (
  evaluatorCode: string,
  definitionRevision: number,
): string => `"push-global-evaluator-${evaluatorCode}-${definitionRevision}"`;

export const createGlobalPushEvaluatorIdempotencyKey = (
  operation: string,
): string => {
  const suffix = globalThis.crypto?.randomUUID?.()
    ?? `${Date.now()}-${Math.random().toString(16).slice(2)}`;
  return `push-global-evaluator-${operation}-${suffix}`;
};

export const listGlobalPushEvaluators = (): Promise<PushGlobalEvaluatorCatalogV1> => (
  get(BASE)
);

export const getGlobalPushEvaluator = async (
  evaluatorCode: string,
): Promise<PushGlobalEvaluatorEnvelope<PushGlobalEvaluatorDetailV1>> => {
  const response = await request<PushGlobalEvaluatorDetailV1>(codePath(evaluatorCode));
  return {
    resource: response.data,
    etag: response.etag ?? fallbackEtag(
      evaluatorCode,
      response.data.definition.definitionRevision,
    ),
  };
};

export const updateGlobalPushEvaluator = async (
  evaluatorCode: string,
  etag: string,
  body: UpdatePushGlobalEvaluatorRequestV1,
): Promise<PushGlobalEvaluatorEnvelope<PushGlobalEvaluatorDetailV1>> => {
  const response = await request<PushGlobalEvaluatorDetailV1>(
    codePath(evaluatorCode),
    {
      method: 'PUT',
      headers: { 'If-Match': etag },
      body: JSON.stringify(body),
    },
  );
  return {
    resource: response.data,
    etag: response.etag ?? fallbackEtag(
      evaluatorCode,
      response.data.definition.definitionRevision,
    ),
  };
};

export const getGlobalPushEvaluatorVersion = async (
  evaluatorCode: string,
  versionId: string,
): Promise<PushGlobalEvaluatorEnvelope<PushGlobalEvaluatorVersionV1>> => {
  const response = await request<PushGlobalEvaluatorVersionV1>(
    `${codePath(evaluatorCode)}/versions/${encodeURIComponent(versionId)}`,
  );
  return {
    resource: response.data,
    etag: response.etag ?? fallbackEtag(
      evaluatorCode,
      response.data.definitionRevision,
    ),
  };
};

export const createGlobalPushEvaluator = async (
  body: CreatePushGlobalEvaluatorRequestV1,
  idempotencyKey: string,
): Promise<PushGlobalEvaluatorEnvelope<PushGlobalEvaluatorDetailV1>> => {
  const response = await request<PushGlobalEvaluatorDetailV1>(BASE, {
    method: 'POST',
    headers: { 'Idempotency-Key': idempotencyKey },
    body: JSON.stringify(body),
  });
  return {
    resource: response.data,
    etag: response.etag ?? fallbackEtag(
      body.evaluatorCode,
      response.data.definition.definitionRevision,
    ),
  };
};

export const deleteGlobalPushEvaluator = async (
  evaluatorCode: string,
  etag: string,
): Promise<DeletePushGlobalEvaluatorResponseV1> => (
  await request<DeletePushGlobalEvaluatorResponseV1>(
    codePath(evaluatorCode),
    {
      method: 'DELETE',
      headers: { 'If-Match': etag },
    },
  )
).data;

export const createGlobalPushEvaluatorVersion = async (
  evaluatorCode: string,
  etag: string,
  idempotencyKey: string,
  body: CreatePushGlobalEvaluatorVersionRequestV1,
): Promise<PushGlobalEvaluatorEnvelope<PushGlobalEvaluatorVersionV1>> => {
  const response = await request<PushGlobalEvaluatorVersionV1>(
    `${codePath(evaluatorCode)}/versions`,
    {
      method: 'POST',
      headers: {
        'If-Match': etag,
        'Idempotency-Key': idempotencyKey,
      },
      body: JSON.stringify(body),
    },
  );
  return {
    resource: response.data,
    etag: response.etag ?? fallbackEtag(
      evaluatorCode,
      response.data.definitionRevision,
    ),
  };
};

export const moveGlobalPushEvaluatorLabel = async (
  evaluatorCode: string,
  label: PushGlobalEvaluatorVersionLabelV1,
  etag: string,
  body: MovePushGlobalEvaluatorLabelRequestV1,
): Promise<PushGlobalEvaluatorEnvelope<PushGlobalEvaluatorDetailV1>> => {
  const response = await request<PushGlobalEvaluatorDetailV1>(
    `${codePath(evaluatorCode)}/labels/${encodeURIComponent(label)}`,
    {
      method: 'PUT',
      headers: { 'If-Match': etag },
      body: JSON.stringify(body),
    },
  );
  return {
    resource: response.data,
    etag: response.etag ?? fallbackEtag(
      evaluatorCode,
      response.data.definition.definitionRevision,
    ),
  };
};

export const activateGlobalPushEvaluator = async (
  evaluatorCode: string,
  etag: string,
  body: ActivatePushGlobalEvaluatorRequestV1,
): Promise<PushGlobalEvaluatorEnvelope<PushGlobalEvaluatorDetailV1>> => {
  const response = await request<PushGlobalEvaluatorDetailV1>(
    `${codePath(evaluatorCode)}/activate`,
    {
      method: 'POST',
      headers: { 'If-Match': etag },
      body: JSON.stringify(body),
    },
  );
  return {
    resource: response.data,
    etag: response.etag ?? fallbackEtag(
      evaluatorCode,
      response.data.definition.definitionRevision,
    ),
  };
};
