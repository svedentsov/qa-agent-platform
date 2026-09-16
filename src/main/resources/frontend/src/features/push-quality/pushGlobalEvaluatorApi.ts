import { ApiError } from '../../api';
import {
  createPushQualityRawRequest,
  pushQualityPlatformTransport,
} from './platform/pushQualityPlatformTransport';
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
import type { PushQualityTransport } from './platform/PushQualityHost';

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
export interface PushEvaluatorCloneSource {
  evaluatorCode: string;
  versionId: string;
  sourceEvaluatorCode: string;
  sourceVersionId: string;
  sourceVersion: number;
  sourceContentDigest: string;
  sourcePromptDigest: string;
  createdBy: string;
  createdAt: string;
}

export interface ClonePushEvaluatorRequest {
  evaluatorCode: string;
  label: string;
  description: string;
}

export const createPushGlobalEvaluatorApi = (transport: PushQualityTransport) => {
  const rawRequest = createPushQualityRawRequest(transport);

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
    const response = await rawRequest(path, {
      ...init,
      headers: {
        Accept: 'application/json',
        ...(init.body === undefined ? {} : { 'Content-Type': 'application/json' }),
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

  const createGlobalPushEvaluatorIdempotencyKey = (
    operation: string,
  ): string => {
    const suffix = globalThis.crypto?.randomUUID?.()
      ?? `${Date.now()}-${Math.random().toString(16).slice(2)}`;
    return `push-global-evaluator-${operation}-${suffix}`;
  };

  const cloneGlobalPushEvaluatorVersion = async (
    sourceCode: string, sourceVersionId: string,
    body: ClonePushEvaluatorRequest, idempotencyKey: string,
  ): Promise<PushEvaluatorCloneSource> => (await request<PushEvaluatorCloneSource>(
    `${codePath(sourceCode)}/versions/${encodeURIComponent(sourceVersionId)}/clone`,
    { method: 'POST', headers: { 'Idempotency-Key': idempotencyKey }, body: JSON.stringify(body) },
  )).data;

  const getPushEvaluatorCloneSource = (
    projectId: string, evaluatorCode: string,
  ): Promise<{ source: PushEvaluatorCloneSource | null }> => get(
    `/api/v1/projects/${encodeURIComponent(projectId)}/push-evaluators/${encodeURIComponent(evaluatorCode)}/clone-source`,
  );

  const listGlobalPushEvaluators = (): Promise<PushGlobalEvaluatorCatalogV1> => (
    get(BASE)
  );

  /** Shared definition summaries, authorized in the selected project read scope. */
  const listProjectPushEvaluatorDefinitions = (
    projectId: string,
  ): Promise<PushGlobalEvaluatorCatalogV1> => (
    get(`/api/v1/projects/${encodeURIComponent(projectId)}/push-evaluator-definitions`)
  );

  const getGlobalPushEvaluator = async (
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

  /** Project-scoped read projection; this never grants global catalog write access. */
  const getProjectPushEvaluatorDefinition = async (
    projectId: string,
    evaluatorCode: string,
  ): Promise<PushGlobalEvaluatorEnvelope<PushGlobalEvaluatorDetailV1>> => {
    const response = await request<PushGlobalEvaluatorDetailV1>(
      `/api/v1/projects/${encodeURIComponent(projectId)}/push-evaluators/${encodeURIComponent(evaluatorCode)}/definition`,
    );
    return {
      resource: response.data,
      etag: response.etag ?? fallbackEtag(evaluatorCode, response.data.definition.definitionRevision),
    };
  };

  const getProjectPushEvaluatorDefinitionVersion = async (
    projectId: string,
    evaluatorCode: string,
    versionId: string,
  ): Promise<PushGlobalEvaluatorEnvelope<PushGlobalEvaluatorVersionV1>> => {
    const response = await request<PushGlobalEvaluatorVersionV1>(
      `/api/v1/projects/${encodeURIComponent(projectId)}/push-evaluators/${encodeURIComponent(evaluatorCode)}/definition/versions/${encodeURIComponent(versionId)}`,
    );
    return {
      resource: response.data,
      etag: response.etag ?? fallbackEtag(evaluatorCode, response.data.definitionRevision),
    };
  };

  const updateGlobalPushEvaluator = async (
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

  const getGlobalPushEvaluatorVersion = async (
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

  const createGlobalPushEvaluator = async (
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

  const deleteGlobalPushEvaluator = async (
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

  const archiveGlobalPushEvaluator = async (
    evaluatorCode: string,
    etag: string,
  ): Promise<PushGlobalEvaluatorEnvelope<PushGlobalEvaluatorDetailV1>> => {
    const response = await request<PushGlobalEvaluatorDetailV1>(
      `${codePath(evaluatorCode)}/archive`,
      { method: 'POST', headers: { 'If-Match': etag } },
    );
    return {
      resource: response.data,
      etag: response.etag ?? fallbackEtag(
        evaluatorCode,
        response.data.definition.definitionRevision,
      ),
    };
  };

  const createGlobalPushEvaluatorVersion = async (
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

  const moveGlobalPushEvaluatorLabel = async (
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

  const activateGlobalPushEvaluator = async (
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

  return Object.freeze({
    createGlobalPushEvaluatorIdempotencyKey,
    cloneGlobalPushEvaluatorVersion,
    getPushEvaluatorCloneSource,
    listGlobalPushEvaluators,
    listProjectPushEvaluatorDefinitions,
    getGlobalPushEvaluator,
    getProjectPushEvaluatorDefinition,
    getProjectPushEvaluatorDefinitionVersion,
    updateGlobalPushEvaluator,
    getGlobalPushEvaluatorVersion,
    createGlobalPushEvaluator,
    deleteGlobalPushEvaluator,
    archiveGlobalPushEvaluator,
    createGlobalPushEvaluatorVersion,
    moveGlobalPushEvaluatorLabel,
    activateGlobalPushEvaluator,
  });
};

const defaultPushGlobalEvaluatorApi = createPushGlobalEvaluatorApi(pushQualityPlatformTransport);
export const {
  createGlobalPushEvaluatorIdempotencyKey,
  cloneGlobalPushEvaluatorVersion,
  getPushEvaluatorCloneSource,
  listGlobalPushEvaluators,
  listProjectPushEvaluatorDefinitions,
  getGlobalPushEvaluator,
  getProjectPushEvaluatorDefinition,
  getProjectPushEvaluatorDefinitionVersion,
  updateGlobalPushEvaluator,
  getGlobalPushEvaluatorVersion,
  createGlobalPushEvaluator,
  deleteGlobalPushEvaluator,
  archiveGlobalPushEvaluator,
  createGlobalPushEvaluatorVersion,
  moveGlobalPushEvaluatorLabel,
  activateGlobalPushEvaluator,
} = defaultPushGlobalEvaluatorApi;
