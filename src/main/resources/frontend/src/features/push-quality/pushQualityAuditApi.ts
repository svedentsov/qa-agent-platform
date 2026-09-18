import type {
  PushEvaluationResponse,
  PushEvaluationRowsResponse,
  PushCompareResponse,
  PushCorrectedExportCreated,
  PushCorrectedRunCreated,
  PushDashboardResponse,
  PushExportStatus,
  PushPreflight,
  PushReviewAction,
  PushReviewResult,
  PushRowDetail,
  PushRowEvaluationCreated,
  PushRowEvaluationRequest,
  PushRowFilters,
  PushRunCommandResponse,
  PushRescoreEvaluationRequest,
  PushTrendResponse,
  StartPushEvaluationRequest,
} from './types';
import {
  createPushQualityApiClient,
  createPushQualityRawRequest,
  pushQualityPlatformTransport,
} from './platform/pushQualityPlatformTransport';
import {
  pushQualityAuditOperationPath,
  type PushEvaluatorRerunOperationV1,
  type PushEvaluatorRerunRequestV1,
  type PushScoreExplanationV1,
  type PushSemanticExchangeV1,
  type UpdatePushEvaluationMetadataRequestV1,
} from './pushQualityAuditApiContract.generated';
import type { PushQualityTransport } from './platform/PushQualityHost';

export class PushAuditError extends Error {
  constructor(
    readonly status: number,
    readonly responseBody: unknown,
    message: string,
  ) {
    super(message);
    this.name = 'PushAuditError';
  }
}

export const isPushAuditCompatibilityAbsence = (
  error: unknown,
): boolean => error instanceof PushAuditError
  && (error.status === 404 || error.status === 501)
  && typeof error.responseBody === 'object'
  && error.responseBody !== null
  && (error.responseBody as Record<string, unknown>).code
    === 'PUSH_QUALITY_V1_API_UNAVAILABLE';

export const createPushQualityAuditApi = (transport: PushQualityTransport) => {
  const api = createPushQualityApiClient(transport);
  const rawRequest = createPushQualityRawRequest(transport);

  const readError = async (response: Response): Promise<unknown> => {
    const text = await response.text();
    if (!text) return { message: `HTTP ${response.status}` };
    try {
      return JSON.parse(text) as unknown;
    } catch {
      return { message: text };
    }
  };

  const errorText = (value: unknown, status: number): string => {
    if (typeof value === 'object' && value) {
      const body = value as Record<string, unknown>;
      for (const key of ['detail', 'message', 'title']) {
        if (typeof body[key] === 'string' && body[key]) {
          return String(body[key]);
        }
      }
    }
    return `Push Quality V1 HTTP ${status}`;
  };

  const request = async <T>(
    path: string,
    init: RequestInit = {},
  ): Promise<T> => {
    const endpoint = path.replace(/^\/api\/v1/, '');
    // Keep JSON V1 calls on the host client. Raw binary bodies must use the
    // transport's response path so file bytes and filename headers stay intact.
    if (init.body === undefined || typeof init.body === 'string') {
      const options = init.headers || init.signal
        ? { headers: init.headers, signal: init.signal }
        : undefined;
      if ((init.method ?? 'GET') === 'GET') {
        return (options
          ? await api.get<T>(endpoint, options)
          : await api.get<T>(endpoint)).data;
      }
      if (init.method === 'DELETE') {
        if (options) await api.delete(endpoint, options);
        else await api.delete(endpoint);
        return undefined as T;
      }
      if (init.method === 'POST') {
        const body = typeof init.body === 'string'
          ? JSON.parse(init.body) as unknown
          : undefined;
        if (body === undefined && options === undefined) {
          return (await api.post<T>(endpoint)).data;
        }
        return (await api.post<T>(endpoint, body, options)).data;
      }
    }
    const response = await rawRequest(path, {
      ...init,
      headers: {
        Accept: 'application/json',
        ...(init.body === undefined || typeof init.body !== 'string'
          ? {}
          : { 'Content-Type': 'application/json' }),
        ...init.headers,
      },
    });
    if (!response.ok) {
      const body = await readError(response);
      throw new PushAuditError(
        response.status,
        body,
        errorText(body, response.status),
      );
    }
    return response.status === 204
      ? undefined as T
      : await response.json() as T;
  };

  const uploadPushEvaluationCsvV1 = async (
    projectId: string,
    file: File,
  ): Promise<PushEvaluationResponse> => {
    const response = await request<PushEvaluationResponse>(
      pushQualityAuditOperationPath('uploadPushEvaluationV1', { projectId }),
      {
        method: 'POST',
        headers: {
          'Content-Type': file.type || 'application/octet-stream',
          'X-Push-Filename': encodeURIComponent(file.name),
        },
        body: file,
      },
    );
    return { ...response, apiVersion: 'v1' };
  };

  const replacePushEvaluationSourceV1 = async (
    runId: string,
    file: File,
    etag: string,
  ): Promise<PushEvaluationResponse> => {
    const response = await request<PushEvaluationResponse>(
      pushQualityAuditOperationPath('replacePushEvaluationSourceV1', { runId }),
      {
        method: 'PUT',
        headers: {
          'Content-Type': file.type || 'application/octet-stream',
          'X-Push-Filename': encodeURIComponent(file.name),
          'If-Match': etag,
        },
        body: file,
      },
    );
    return { ...response, apiVersion: 'v1' };
  };

  const updatePushEvaluationMetadataV1 = async (
    runId: string,
    metadata: UpdatePushEvaluationMetadataRequestV1,
    etag: string,
  ): Promise<PushEvaluationResponse> => {
    const response = await request<PushEvaluationResponse>(
      pushQualityAuditOperationPath('updatePushEvaluationMetadataV1', { runId }),
      {
        method: 'PATCH',
        headers: { 'If-Match': etag },
        body: JSON.stringify(metadata),
      },
    );
    return { ...response, apiVersion: 'v1' };
  };

  const startPushEvaluationV1 = async (
    draft: PushEvaluationResponse,
    body: StartPushEvaluationRequest,
    idempotencyKey: string,
  ): Promise<PushEvaluationResponse> => {
    const response = await request<PushEvaluationResponse>(
      pushQualityAuditOperationPath('startPushEvaluationV1', {
        runId: draft.runId,
      }),
      {
        method: 'POST',
        headers: {
          'If-Match': draft.etag,
          'Idempotency-Key': idempotencyKey,
        },
        body: JSON.stringify(body),
      },
    );
    return { ...response, apiVersion: 'v1' };
  };

  const getPushEvaluationStatusV1 = async (
    runId: string,
  ): Promise<PushEvaluationResponse> => {
    const response = await request<PushEvaluationResponse>(
      pushQualityAuditOperationPath('getPushEvaluationV1', { runId }),
    );
    return { ...response, apiVersion: 'v1' };
  };

  const getPushEvaluationDraftPreviewV1 = (
    runId: string,
  ): Promise<PushPreflight> => request<PushPreflight>(
    pushQualityAuditOperationPath('getPushEvaluationDraftPreviewV1', { runId }),
  );

  const getPushEvaluationRowsV1 = async (
    runId: string,
    filters: PushRowFilters,
    page: number,
    size: number,
    snapshotToken?: string,
    live = false,
  ): Promise<PushEvaluationRowsResponse> => {
    const query = new URLSearchParams({ page: String(page), size: String(size) });
    if (live) query.set('live', 'true');
    Object.entries(filters).forEach(([name, value]) => {
      if (value?.trim()) query.set(name, value.trim());
    });
    return request<PushEvaluationRowsResponse>(
      `${pushQualityAuditOperationPath(
        'listPushEvaluationRowsV1',
        { runId },
      )}?${query}`,
      snapshotToken
        ? { headers: { 'X-Push-Snapshot-Token': snapshotToken } }
        : {},
    );
  };

  const getPushRowDetailV1 = async (
    runId: string,
    rowId: string,
    rowEvaluationId?: string,
  ): Promise<PushRowDetail> => {
    const path = rowEvaluationId
      ? pushQualityAuditOperationPath('getPushRowEvaluationDetailV1', {
        runId,
        rowId,
        rowEvaluationId,
      })
      : pushQualityAuditOperationPath('getPushRowDetailV1', { runId, rowId });
    const body = await request<PushRowDetail>(path);
    return {
      ...body,
      apiVersion: 'v1',
      etag: body.etag ?? `"push-row-${body.rowVersion}"`,
    };
  };

  const getPushScoreExplanationV1 = (
    runId: string,
  ): Promise<PushScoreExplanationV1> => request<PushScoreExplanationV1>(
    pushQualityAuditOperationPath('getPushScoreExplanationV1', { runId }),
  );

  const getPushSemanticExchangeV1 = (
    runId: string,
    rowId: string,
    rowEvaluationId: string,
    stageAttemptId: string,
  ): Promise<PushSemanticExchangeV1> => request<PushSemanticExchangeV1>(
    pushQualityAuditOperationPath('getPushSemanticExchangeV1', {
      runId,
      rowId,
      rowEvaluationId,
      stageAttemptId,
    }),
  );

  const cancelPushEvaluationV1 = async (
    runId: string,
  ): Promise<PushEvaluationResponse> => {
    const body = await request<PushEvaluationResponse>(
      pushQualityAuditOperationPath('cancelPushEvaluationV1', { runId }),
      { method: 'POST' },
    );
    return { ...body, apiVersion: 'v1' };
  };

  const pausePushEvaluationV1 = async (
    runId: string,
  ): Promise<PushEvaluationResponse> => {
    const body = await request<PushEvaluationResponse>(
      pushQualityAuditOperationPath('pausePushEvaluationV1', { runId }),
      { method: 'POST' },
    );
    return { ...body, apiVersion: 'v1' };
  };

  const resumePushEvaluationV1 = async (
    runId: string,
  ): Promise<PushEvaluationResponse> => {
    const body = await request<PushEvaluationResponse>(
      pushQualityAuditOperationPath('resumePushEvaluationV1', { runId }),
      { method: 'POST' },
    );
    return { ...body, apiVersion: 'v1' };
  };

  const deletePushEvaluationV1 = (
    runId: string,
  ): Promise<void> => request<void>(
    pushQualityAuditOperationPath('deletePushEvaluationV1', { runId }),
    { method: 'DELETE' },
  );

  const retryPushEvaluationV1 = (
    runId: string,
    idempotencyKey: string,
  ): Promise<PushRunCommandResponse> => request<PushRunCommandResponse>(
    pushQualityAuditOperationPath('retryPushEvaluationV1', { runId }),
    { method: 'POST', headers: { 'Idempotency-Key': idempotencyKey } },
  );

  const rescorePushEvaluationV1 = async (
    runId: string,
    requestBody: PushRescoreEvaluationRequest,
    idempotencyKey: string,
  ): Promise<PushEvaluationResponse> => {
    const body = await request<PushEvaluationResponse>(
      pushQualityAuditOperationPath('rescorePushEvaluationV1', { runId }),
      {
        method: 'POST',
        headers: { 'Idempotency-Key': idempotencyKey },
        body: JSON.stringify(requestBody),
      },
    );
    return { ...body, apiVersion: 'v1' };
  };

  const createPushRowEvaluationV1 = (
    detail: PushRowDetail,
    body: PushRowEvaluationRequest,
    idempotencyKey: string,
  ): Promise<PushRowEvaluationCreated> => request<PushRowEvaluationCreated>(
    pushQualityAuditOperationPath('createPushRowEvaluationV1', {
      runId: detail.runId,
      rowId: detail.rowId,
    }),
    {
      method: 'POST',
      headers: {
        'If-Match': detail.etag,
        'Idempotency-Key': idempotencyKey,
      },
      body: JSON.stringify(body),
    },
  );

  const retryPushRowEvaluationV1 = (
    detail: PushRowDetail,
    idempotencyKey: string,
  ): Promise<PushRowEvaluationCreated> => request<PushRowEvaluationCreated>(
    pushQualityAuditOperationPath('retryPushRowEvaluationV1', {
      runId: detail.runId,
      rowId: detail.rowId,
      rowEvaluationId: detail.rowEvaluationId,
    }),
    { method: 'POST', headers: { 'Idempotency-Key': idempotencyKey } },
  );

  const cancelPushRowEvaluationV1 = (
    detail: PushRowDetail,
    idempotencyKey: string,
  ): Promise<PushRowEvaluationCreated> => request<PushRowEvaluationCreated>(
    pushQualityAuditOperationPath('cancelPushRowEvaluationV1', {
      runId: detail.runId,
      rowId: detail.rowId,
      rowEvaluationId: detail.rowEvaluationId,
    }),
    { method: 'POST', headers: { 'Idempotency-Key': idempotencyKey } },
  );

  const createPushEvaluatorRerunV1 = (
    runId: string,
    body: PushEvaluatorRerunRequestV1,
    idempotencyKey: string,
  ): Promise<PushEvaluatorRerunOperationV1> => request<PushEvaluatorRerunOperationV1>(
    pushQualityAuditOperationPath('createPushEvaluatorRerunV1', { runId }),
    {
      method: 'POST',
      headers: { 'Idempotency-Key': idempotencyKey },
      body: JSON.stringify(body),
    },
  );

  const getPushEvaluatorRerunV1 = (
    runId: string,
    operationId: string,
  ): Promise<PushEvaluatorRerunOperationV1> => request<PushEvaluatorRerunOperationV1>(
    pushQualityAuditOperationPath(
      'getPushEvaluatorRerunV1',
      { runId, operationId },
    ),
  );

  const createCorrectedPushRunV1 = (
    detail: PushRowDetail,
    parentDecisionVersion: number,
    reason: string,
    idempotencyKey: string,
  ): Promise<PushCorrectedRunCreated> => request<PushCorrectedRunCreated>(
    pushQualityAuditOperationPath('createCorrectedPushRunV1', {
      runId: detail.runId,
      rowId: detail.rowId,
    }),
    {
      method: 'POST',
      headers: {
        'If-Match': `"${parentDecisionVersion}"`,
        'Idempotency-Key': idempotencyKey,
      },
      body: JSON.stringify({
        rowEvaluationId: detail.rowEvaluationId,
        reason,
      }),
    },
  );

  const reviewPushRowV1 = (
    detail: PushRowDetail,
    action: PushReviewAction,
    reason: string,
    findingId: string | null,
  ): Promise<PushReviewResult> => request<PushReviewResult>(
    pushQualityAuditOperationPath('reviewPushRowEvaluationV1', {
      runId: detail.runId,
      rowId: detail.rowId,
      rowEvaluationId: detail.rowEvaluationId,
    }),
    {
      method: 'POST',
      headers: { 'If-Match': `"push-review-${detail.reviewVersion}"` },
      body: JSON.stringify({
        action,
        findingId,
        reason,
        manualDraftHash: null,
      }),
    },
  );

  const createCorrectedPushExportV1 = (
    detail: PushRowDetail,
    idempotencyKey: string,
  ): Promise<PushCorrectedExportCreated> => request<PushCorrectedExportCreated>(
    pushQualityAuditOperationPath('createPushCorrectedExportV1', {
      runId: detail.runId,
    }),
    {
      method: 'POST',
      headers: { 'Idempotency-Key': idempotencyKey },
      body: JSON.stringify({
        format: 'CORRECTED_CSV',
        selections: [{
          rowId: detail.rowId,
          rowEvaluationId: detail.rowEvaluationId,
        }],
      }),
    },
  );

  const getPushExportStatusV1 = (
    runId: string,
    exportId: string,
  ): Promise<PushExportStatus> => request<PushExportStatus>(
    pushQualityAuditOperationPath('getPushExportStatusV1', { runId, exportId }),
  );

  const getPushDashboardV1 = (
    runId: string,
    query: URLSearchParams,
    snapshotAnchorToken?: string,
  ): Promise<PushDashboardResponse> => request<PushDashboardResponse>(
    `${pushQualityAuditOperationPath(
      'getPushEvaluationDashboardV1',
      { runId },
    )}${query.size > 0 ? `?${query}` : ''}`,
    snapshotAnchorToken
      ? { headers: { 'X-Push-Snapshot-Token': snapshotAnchorToken } }
      : {},
  );

  const getPushMetricTrendsV1 = (
    projectId: string,
    query: URLSearchParams,
  ): Promise<PushTrendResponse> => request<PushTrendResponse>(
    `${pushQualityAuditOperationPath(
      'getPushEvaluationTrendsV1',
      { projectId },
    )}?${query}`,
  );

  const comparePushEvaluationRunsV1 = (
    projectId: string,
    baselineRunId: string,
    candidateRunId: string,
  ): Promise<PushCompareResponse> => {
    const query = new URLSearchParams({ baselineRunId, candidateRunId });
    return request<PushCompareResponse>(
      `${pushQualityAuditOperationPath(
        'comparePushEvaluationsV1',
        { projectId },
      )}?${query}`,
    );
  };

  return Object.freeze({
    uploadPushEvaluationCsvV1,
    replacePushEvaluationSourceV1,
    updatePushEvaluationMetadataV1,
    startPushEvaluationV1,
    getPushEvaluationStatusV1,
    getPushEvaluationDraftPreviewV1,
    getPushEvaluationRowsV1,
    getPushRowDetailV1,
    getPushScoreExplanationV1,
    getPushSemanticExchangeV1,
    cancelPushEvaluationV1,
    pausePushEvaluationV1,
    resumePushEvaluationV1,
    deletePushEvaluationV1,
    retryPushEvaluationV1,
    rescorePushEvaluationV1,
    createPushRowEvaluationV1,
    retryPushRowEvaluationV1,
    cancelPushRowEvaluationV1,
    createPushEvaluatorRerunV1,
    getPushEvaluatorRerunV1,
    createCorrectedPushRunV1,
    reviewPushRowV1,
    createCorrectedPushExportV1,
    getPushExportStatusV1,
    getPushDashboardV1,
    getPushMetricTrendsV1,
    comparePushEvaluationRunsV1,
  });
};

const defaultPushQualityAuditApi = createPushQualityAuditApi(pushQualityPlatformTransport);
export const {
  uploadPushEvaluationCsvV1,
  replacePushEvaluationSourceV1,
  updatePushEvaluationMetadataV1,
  startPushEvaluationV1,
  getPushEvaluationStatusV1,
  getPushEvaluationDraftPreviewV1,
  getPushEvaluationRowsV1,
  getPushRowDetailV1,
  getPushScoreExplanationV1,
  getPushSemanticExchangeV1,
  cancelPushEvaluationV1,
  pausePushEvaluationV1,
  resumePushEvaluationV1,
  deletePushEvaluationV1,
  retryPushEvaluationV1,
  rescorePushEvaluationV1,
  createPushRowEvaluationV1,
  retryPushRowEvaluationV1,
  cancelPushRowEvaluationV1,
  createPushEvaluatorRerunV1,
  getPushEvaluatorRerunV1,
  createCorrectedPushRunV1,
  reviewPushRowV1,
  createCorrectedPushExportV1,
  getPushExportStatusV1,
  getPushDashboardV1,
  getPushMetricTrendsV1,
  comparePushEvaluationRunsV1,
} = defaultPushQualityAuditApi;
