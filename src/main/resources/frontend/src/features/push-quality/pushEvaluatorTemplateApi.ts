import { ApiError, buildIdentityHeaders } from '../../api';
import type {
  ActivatePushEvaluatorTemplateRequestV1,
  CreatePushEvaluatorTemplateRequestV1,
  CreatePushEvaluatorTemplateVersionRequestV1,
  MovePushEvaluatorTemplateLabelRequestV1,
  PreviewPushEvaluatorTemplateRequestV1,
  PushEvaluatorPromptVersionLabelV1,
  PushEvaluatorTemplateCatalogV1,
  PushEvaluatorTemplateDetailV1,
  PushEvaluatorTemplatePreviewV1,
  PushEvaluatorTemplateVersionV1,
} from './pushQualityAuditApiContract.generated';

export type {
  CreatePushEvaluatorTemplateRequestV1,
  CreatePushEvaluatorTemplateVersionRequestV1,
  PushEvaluatorTemplateCatalogV1,
  PushEvaluatorTemplateContentV1,
  PushEvaluatorTemplateDefinitionSummaryV1,
  PushEvaluatorTemplateDetailV1,
  PushEvaluatorTemplateExampleV1,
  PushEvaluatorNumericRubricV1,
  PushEvaluatorTemplatePreviewV1,
  PushEvaluatorTemplateRendererConfigurationV1,
  PushEvaluatorTemplateVersionSummaryV1,
  PushEvaluatorTemplateVersionV1,
} from './pushQualityAuditApiContract.generated';

export type PushEvaluatorTemplateEnvelope<T> = {
  resource: T;
  etag: string;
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
): string => `"push-evaluator-template-${evaluatorCode}-${definitionRevision}"`;

export const createPushEvaluatorTemplateIdempotencyKey = (
  operation: string,
): string => {
  const suffix = globalThis.crypto?.randomUUID?.()
    ?? `${Date.now()}-${Math.random().toString(16).slice(2)}`;
  return `push-evaluator-template-${operation}-${suffix}`;
};

export const listPushEvaluatorTemplates = (): Promise<PushEvaluatorTemplateCatalogV1> => (
  get(BASE)
);

export const getPushEvaluatorTemplate = async (
  evaluatorCode: string,
): Promise<PushEvaluatorTemplateEnvelope<PushEvaluatorTemplateDetailV1>> => {
  const response = await request<PushEvaluatorTemplateDetailV1>(codePath(evaluatorCode));
  return {
    resource: response.data,
    etag: response.etag ?? fallbackEtag(
      evaluatorCode,
      response.data.definition.definitionRevision,
    ),
  };
};

export const getPushEvaluatorTemplateVersion = async (
  evaluatorCode: string,
  versionId: string,
): Promise<PushEvaluatorTemplateEnvelope<PushEvaluatorTemplateVersionV1>> => {
  const response = await request<PushEvaluatorTemplateVersionV1>(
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

export const previewPushEvaluatorTemplate = (
  evaluatorCode: string,
  body: PreviewPushEvaluatorTemplateRequestV1,
): Promise<PushEvaluatorTemplatePreviewV1> => getPreview(
  `${codePath(evaluatorCode)}/preview`,
  body,
);

const getPreview = async (
  path: string,
  body: PreviewPushEvaluatorTemplateRequestV1,
): Promise<PushEvaluatorTemplatePreviewV1> => (
  await request<PushEvaluatorTemplatePreviewV1>(path, {
    method: 'POST',
    body: JSON.stringify(body),
  })
).data;

export const createPushEvaluatorTemplate = async (
  body: CreatePushEvaluatorTemplateRequestV1,
  idempotencyKey: string,
): Promise<PushEvaluatorTemplateEnvelope<PushEvaluatorTemplateDetailV1>> => {
  const response = await request<PushEvaluatorTemplateDetailV1>(BASE, {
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

export const createPushEvaluatorTemplateVersion = async (
  evaluatorCode: string,
  etag: string,
  idempotencyKey: string,
  body: CreatePushEvaluatorTemplateVersionRequestV1,
): Promise<PushEvaluatorTemplateEnvelope<PushEvaluatorTemplateVersionV1>> => {
  const response = await request<PushEvaluatorTemplateVersionV1>(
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

export const movePushEvaluatorTemplateLabel = async (
  evaluatorCode: string,
  label: PushEvaluatorPromptVersionLabelV1,
  etag: string,
  body: MovePushEvaluatorTemplateLabelRequestV1,
): Promise<PushEvaluatorTemplateEnvelope<PushEvaluatorTemplateDetailV1>> => {
  const response = await request<PushEvaluatorTemplateDetailV1>(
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

export const activatePushEvaluatorTemplate = async (
  evaluatorCode: string,
  etag: string,
  body: ActivatePushEvaluatorTemplateRequestV1,
): Promise<PushEvaluatorTemplateEnvelope<PushEvaluatorTemplateDetailV1>> => {
  const response = await request<PushEvaluatorTemplateDetailV1>(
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
