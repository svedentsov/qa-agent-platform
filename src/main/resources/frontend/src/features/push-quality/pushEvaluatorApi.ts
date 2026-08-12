import { ApiError, buildIdentityHeaders } from '../../api';
import type {
  PushEvaluatorApplicabilityV1,
  PushEvaluatorAuthorityV1,
  PushEvaluatorCapabilitiesV1,
  PushEvaluatorCatalogV1,
  PushEvaluatorDetailV1,
  PushEvaluatorDefinitionDeletionV1,
  PushEvaluatorDefinitionV1,
  PushEvaluatorExecutionDetailV1,
  PushEvaluatorExecutionPageV1,
  PushEvaluatorMechanismV1,
  PushEvaluatorPromptVersionHistoryV1,
  PushEvaluatorPromptVersionV1,
  PushEvaluatorUsageV1,
  PushEvaluatorUsageRowV1,
  UpdatePushEvaluatorPromptVersionRequestV1,
  ImportPushEvaluatorTemplateVersionRequestV1,
  MovePushEvaluatorPromptVersionLabelRequestV1,
  CreatePushEvaluatorDefinitionRequestV1,
  UpdatePushEvaluatorDefinitionRequestV1,
} from './pushQualityAuditApiContract.generated';

export type {
  PushEvaluatorCapabilitiesV1,
  PushEvaluatorCatalogV1,
  PushEvaluatorDetailV1,
  PushEvaluatorDefinitionDeletionV1,
  PushEvaluatorDefinitionV1,
  PushEvaluatorExecutionDetailV1,
  PushEvaluatorExecutionPageV1,
  PushEvaluatorExecutionSummaryV1,
  PushEvaluatorPromptVersionHistoryV1,
  PushEvaluatorPromptVersionV1,
  PushEvaluatorSummaryV1,
  PushEvaluatorUsageV1,
  PushEvaluatorUsageRowV1,
  UpdatePushEvaluatorPromptVersionRequestV1,
  ImportPushEvaluatorTemplateVersionRequestV1,
  MovePushEvaluatorPromptVersionLabelRequestV1,
  CreatePushEvaluatorDefinitionRequestV1,
  UpdatePushEvaluatorDefinitionRequestV1,
} from './pushQualityAuditApiContract.generated';

export type PushEvaluatorEnvelope<T> = { resource: T; etag: string };

export interface PushEvaluatorFilters {
  q?: string;
  familyCode?: string;
  mechanism?: PushEvaluatorMechanismV1;
  authority?: PushEvaluatorAuthorityV1;
  applicability?: PushEvaluatorApplicabilityV1;
  referenceRequired?: boolean;
  lifecycle?: 'CURRENT' | 'ACTIVE' | 'DRAFT' | 'ARCHIVED' | 'ALL';
  sort?: 'POLICY_ORDER' | 'NAME' | 'FAMILY'
    | 'METHOD' | 'SEVERITY_AUTHORITY';
  limit?: number;
  offset?: number;
}

export interface PushEvaluatorExecutionFilters {
  version?: number;
  status?: 'VALIDATING' | 'EVALUATING' | 'AGGREGATING' | 'COMPLETED'
    | 'FAILED' | 'CANCELLED';
  profileId?: string;
  runId?: string;
  from?: string;
  to?: string;
  cursor?: string;
  limit?: number;
}

const base = (projectId: string) => (
  `/api/v1/projects/${encodeURIComponent(projectId)}`
);

const errorPayload = async (response: Response): Promise<unknown> => {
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
  return `Не удалось загрузить библиотеку проверок: HTTP ${status}`;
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
    const payload = await errorPayload(response);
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

const evaluatorPromptEtag = (
  evaluatorCode: string,
  revision: number,
): string => `"push-evaluator-${evaluatorCode}-${revision}"`;

export const createPushEvaluatorIdempotencyKey = (
  operation: string,
): string => {
  const suffix = globalThis.crypto?.randomUUID?.()
    ?? `${Date.now()}-${Math.random().toString(16).slice(2)}`;
  return `push-evaluator-${operation}-${suffix}`;
};

const queryString = (filters: PushEvaluatorFilters): string => {
  const query = new URLSearchParams();
  Object.entries(filters).forEach(([key, value]) => {
    if (value !== undefined && value !== null && value !== '') {
      query.set(key, String(value));
    }
  });
  return query.toString();
};

export const listPushEvaluators = (
  projectId: string,
  filters: PushEvaluatorFilters = {},
): Promise<PushEvaluatorCatalogV1> => get(
  `${base(projectId)}/push-evaluators?${queryString(filters)}`,
);

export const getPushEvaluator = (
  projectId: string,
  evaluatorCode: string,
): Promise<PushEvaluatorDetailV1> => get(
  `${base(projectId)}/push-evaluators/${encodeURIComponent(evaluatorCode)}`,
);

export const getPushEvaluatorVersion = (
  projectId: string,
  evaluatorCode: string,
  policyVersion: string,
): Promise<PushEvaluatorDetailV1> => get(
  `${base(projectId)}/push-evaluators/${encodeURIComponent(evaluatorCode)}`
    + `/versions/${encodeURIComponent(policyVersion)}`,
);

export const getPushEvaluatorUsages = (
  projectId: string,
  evaluatorCode: string,
): Promise<PushEvaluatorUsageV1> => get(
  `${base(projectId)}/push-evaluators/${encodeURIComponent(evaluatorCode)}/usages`,
);

export const getPushEvaluatorCapabilities = (
  projectId: string,
): Promise<PushEvaluatorCapabilitiesV1> => get(
  `${base(projectId)}/push-evaluator-capabilities`,
);

export const getPushEvaluatorDefinition = async (
  projectId: string,
  evaluatorCode: string,
): Promise<PushEvaluatorEnvelope<PushEvaluatorDefinitionV1>> => {
  const response = await request<PushEvaluatorDefinitionV1>(
    `${base(projectId)}/push-evaluators/${encodeURIComponent(evaluatorCode)}/definition`,
  );
  return { resource: response.data, etag: response.etag ?? response.data.etag };
};

export const createPushEvaluatorDefinition = async (
  projectId: string,
  idempotencyKey: string,
  definition: CreatePushEvaluatorDefinitionRequestV1,
): Promise<PushEvaluatorEnvelope<PushEvaluatorDefinitionV1>> => {
  const response = await request<PushEvaluatorDefinitionV1>(
    `${base(projectId)}/push-evaluators`,
    {
      method: 'POST',
      headers: { 'Idempotency-Key': idempotencyKey },
      body: JSON.stringify(definition),
    },
  );
  return { resource: response.data, etag: response.etag ?? response.data.etag };
};

export const updatePushEvaluatorDefinition = async (
  projectId: string,
  evaluatorCode: string,
  etag: string,
  idempotencyKey: string,
  definition: UpdatePushEvaluatorDefinitionRequestV1,
): Promise<PushEvaluatorEnvelope<PushEvaluatorDefinitionV1>> => {
  const response = await request<PushEvaluatorDefinitionV1>(
    `${base(projectId)}/push-evaluators/${encodeURIComponent(evaluatorCode)}`,
    {
      method: 'PATCH',
      headers: { 'If-Match': etag, 'Idempotency-Key': idempotencyKey },
      body: JSON.stringify(definition),
    },
  );
  return { resource: response.data, etag: response.etag ?? response.data.etag };
};

export const archivePushEvaluatorDefinition = async (
  projectId: string,
  evaluatorCode: string,
  etag: string,
  idempotencyKey: string,
  reason: string,
): Promise<PushEvaluatorEnvelope<PushEvaluatorDefinitionV1>> => {
  const response = await request<PushEvaluatorDefinitionV1>(
    `${base(projectId)}/push-evaluators/${encodeURIComponent(evaluatorCode)}/archive`,
    {
      method: 'POST',
      headers: { 'If-Match': etag, 'Idempotency-Key': idempotencyKey },
      body: JSON.stringify({ reason }),
    },
  );
  return { resource: response.data, etag: response.etag ?? response.data.etag };
};

export const restorePushEvaluatorDefinition = async (
  projectId: string,
  evaluatorCode: string,
  etag: string,
  idempotencyKey: string,
): Promise<PushEvaluatorEnvelope<PushEvaluatorDefinitionV1>> => {
  const response = await request<PushEvaluatorDefinitionV1>(
    `${base(projectId)}/push-evaluators/${encodeURIComponent(evaluatorCode)}/restore`,
    {
      method: 'POST',
      headers: { 'If-Match': etag, 'Idempotency-Key': idempotencyKey },
    },
  );
  return { resource: response.data, etag: response.etag ?? response.data.etag };
};

export const activatePushEvaluatorDefinition = async (
  projectId: string,
  evaluatorCode: string,
  etag: string,
  idempotencyKey: string,
): Promise<PushEvaluatorEnvelope<PushEvaluatorDefinitionV1>> => {
  const response = await request<PushEvaluatorDefinitionV1>(
    `${base(projectId)}/push-evaluators/${encodeURIComponent(evaluatorCode)}/activate`,
    {
      method: 'POST',
      headers: { 'If-Match': etag, 'Idempotency-Key': idempotencyKey },
    },
  );
  return { resource: response.data, etag: response.etag ?? response.data.etag };
};

export const deletePushEvaluatorDefinition = async (
  projectId: string,
  evaluatorCode: string,
  etag: string,
  idempotencyKey: string,
  reason: string,
): Promise<PushEvaluatorDefinitionDeletionV1> => (
  await request<PushEvaluatorDefinitionDeletionV1>(
    `${base(projectId)}/push-evaluators/${encodeURIComponent(evaluatorCode)}`
      + `?reason=${encodeURIComponent(reason)}`,
    {
      method: 'DELETE',
      headers: { 'If-Match': etag, 'Idempotency-Key': idempotencyKey },
    },
  )
).data;

export const listPushEvaluatorExecutions = async (
  projectId: string,
  evaluatorCode: string,
  filters: PushEvaluatorExecutionFilters = {},
): Promise<PushEvaluatorExecutionPageV1> => {
  const query = new URLSearchParams();
  Object.entries(filters).forEach(([key, value]) => {
    if (value !== undefined && value !== '') query.set(key, String(value));
  });
  const suffix = query.toString();
  return (await request<PushEvaluatorExecutionPageV1>(
    `${base(projectId)}/push-evaluators/${encodeURIComponent(evaluatorCode)}`
      + `/executions${suffix ? `?${suffix}` : ''}`,
  )).data;
};

export const getPushEvaluatorExecution = async (
  projectId: string,
  evaluatorCode: string,
  runId: string,
): Promise<PushEvaluatorExecutionDetailV1> => (
  await request<PushEvaluatorExecutionDetailV1>(
    `${base(projectId)}/push-evaluators/${encodeURIComponent(evaluatorCode)}`
      + `/executions/${encodeURIComponent(runId)}`,
  )
).data;

export const listPushEvaluatorPromptVersions = async (
  projectId: string,
  evaluatorCode: string,
): Promise<PushEvaluatorEnvelope<PushEvaluatorPromptVersionHistoryV1>> => {
  const response = await request<PushEvaluatorPromptVersionHistoryV1>(
    `${base(projectId)}/push-evaluators/${encodeURIComponent(evaluatorCode)}/versions`,
  );
  return {
    resource: response.data,
    etag: response.etag ?? evaluatorPromptEtag(
      evaluatorCode,
      response.data.definitionRevision,
    ),
  };
};

export const getPushEvaluatorPromptVersion = async (
  projectId: string,
  evaluatorCode: string,
  versionId: string,
): Promise<PushEvaluatorEnvelope<PushEvaluatorPromptVersionV1>> => {
  const response = await request<PushEvaluatorPromptVersionV1>(
    `${base(projectId)}/push-evaluators/${encodeURIComponent(evaluatorCode)}`
      + `/versions/${encodeURIComponent(versionId)}/prompt`,
  );
  return {
    resource: response.data,
    etag: response.etag ?? evaluatorPromptEtag(
      evaluatorCode,
      response.data.definitionRevision,
    ),
  };
};

export const createPushEvaluatorPromptVersion = async (
  projectId: string,
  evaluatorCode: string,
  baseVersionId: string,
  etag: string,
  idempotencyKey: string,
  update: UpdatePushEvaluatorPromptVersionRequestV1,
): Promise<PushEvaluatorEnvelope<PushEvaluatorPromptVersionV1>> => {
  const response = await request<PushEvaluatorPromptVersionV1>(
    `${base(projectId)}/push-evaluators/${encodeURIComponent(evaluatorCode)}`
      + `/versions/${encodeURIComponent(baseVersionId)}/prompt`,
    {
      method: 'PUT',
      headers: {
        'If-Match': etag,
        'Idempotency-Key': idempotencyKey,
      },
      body: JSON.stringify(update),
    },
  );
  return {
    resource: response.data,
    etag: response.etag ?? evaluatorPromptEtag(
      evaluatorCode,
      response.data.definitionRevision,
    ),
  };
};

export const createInitialPushEvaluatorPromptVersion = async (
  projectId: string,
  evaluatorCode: string,
  etag: string,
  idempotencyKey: string,
  update: UpdatePushEvaluatorPromptVersionRequestV1,
): Promise<PushEvaluatorEnvelope<PushEvaluatorPromptVersionV1>> => {
  const response = await request<PushEvaluatorPromptVersionV1>(
    `${base(projectId)}/push-evaluators/${encodeURIComponent(evaluatorCode)}/prompt`,
    {
      method: 'POST',
      headers: {
        'If-Match': etag,
        'Idempotency-Key': idempotencyKey,
      },
      body: JSON.stringify(update),
    },
  );
  return {
    resource: response.data,
    etag: response.etag ?? evaluatorPromptEtag(
      evaluatorCode,
      response.data.definitionRevision,
    ),
  };
};

export const importPushEvaluatorTemplateVersion = async (
  projectId: string,
  evaluatorCode: string,
  etag: string,
  idempotencyKey: string,
  update: ImportPushEvaluatorTemplateVersionRequestV1,
): Promise<PushEvaluatorEnvelope<PushEvaluatorPromptVersionV1>> => {
  const response = await request<PushEvaluatorPromptVersionV1>(
    `${base(projectId)}/push-evaluators/${encodeURIComponent(evaluatorCode)}`
      + '/template-imports',
    {
      method: 'POST',
      headers: {
        'If-Match': etag,
        'Idempotency-Key': idempotencyKey,
      },
      body: JSON.stringify(update),
    },
  );
  return {
    resource: response.data,
    etag: response.etag ?? evaluatorPromptEtag(
      evaluatorCode,
      response.data.definitionRevision,
    ),
  };
};

export const movePushEvaluatorPromptVersionLabel = async (
  projectId: string,
  evaluatorCode: string,
  label: 'PRODUCTION',
  etag: string,
  update: MovePushEvaluatorPromptVersionLabelRequestV1,
): Promise<PushEvaluatorEnvelope<PushEvaluatorPromptVersionHistoryV1>> => {
  const response = await request<PushEvaluatorPromptVersionHistoryV1>(
    `${base(projectId)}/push-evaluators/${encodeURIComponent(evaluatorCode)}`
      + `/labels/${encodeURIComponent(label)}`,
    {
      method: 'PUT',
      headers: { 'If-Match': etag },
      body: JSON.stringify(update),
    },
  );
  return {
    resource: response.data,
    etag: response.etag ?? evaluatorPromptEtag(
      evaluatorCode,
      response.data.definitionRevision,
    ),
  };
};
