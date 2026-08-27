import { ApiError, buildIdentityHeaders } from '../../api';
import {
  pushEvaluatorQualityV1OperationPath,
  type CreatePushEvaluatorQualityComparisonRequestV1,
  type PushEvaluatorQualityComparisonAcceptedV1,
  type PushEvaluatorQualityComparisonItemPageV1,
  type PushEvaluatorQualityComparisonLifecycleAcceptedV1,
  type PushEvaluatorQualityComparisonPageV1,
  type PushEvaluatorQualityComparisonV1,
  type PushEvaluatorQualityCapabilitiesV1,
  type PushEvaluatorQualityDecisionCommittedV1,
  type PushEvaluatorQualityDecisionRequestV1,
  type PushEvaluatorQualityDetailV1,
  type PushEvaluatorQualityMatrixV1,
  type PushEvaluatorQualityPreflightRequestV1,
  type PushEvaluatorQualityPreflightV1,
  type PushQualityAnnotationAssignmentV1,
  type PushQualityAnnotationBatchPageV1,
  type PushQualityAnnotationVoteRequestV1,
} from './pushEvaluatorQualityApiContract.generated';
import type {
  PushEvaluatorQualityClient,
  PushEvaluatorQualityAnnotationMode,
  PushEvaluatorQualityAssignmentCommandContext,
  PushEvaluatorQualityCommandContext,
  PushEvaluatorQualityComparisonItemsQuery,
  PushEvaluatorQualityComparisonListQuery,
  PushEvaluatorQualityComparisonQuery,
  PushEvaluatorQualityDecisionContext,
  PushEvaluatorQualityEvaluatorQuery,
  PushEvaluatorQualityMatrixQuery,
  PushEvaluatorQualityRequestOptions,
} from './pushEvaluatorQualityClient';
import {
  normalizePushEvaluatorQualityDetail,
  type PushEvaluatorQualityDetail,
} from './pushEvaluatorQualityClient';

const readProblem = async (response: Response): Promise<unknown> => {
  const content = await response.text();
  if (!content) return { title: `HTTP ${response.status}` };
  try {
    return JSON.parse(content) as unknown;
  } catch {
    return { title: content };
  }
};

const problemMessage = (payload: unknown, status: number): string => {
  if (payload && typeof payload === 'object') {
    const record = payload as Record<string, unknown>;
    for (const key of ['detail', 'title', 'message', 'error']) {
      if (typeof record[key] === 'string' && record[key]) {
        return record[key] as string;
      }
    }
  }
  return `Запрос качества проверки завершился с HTTP ${status}.`;
};

const request = async <T>(
  path: string,
  init: RequestInit = {},
): Promise<T> => {
  const headers = new Headers(init.headers);
  headers.set('Accept', 'application/json');
  Object.entries(buildIdentityHeaders(path)).forEach(([name, value]) => {
    headers.set(name, value);
  });
  if (init.body && !headers.has('Content-Type')) {
    headers.set('Content-Type', 'application/json');
  }
  const response = await fetch(path, { ...init, headers });
  if (!response.ok) {
    const payload = await readProblem(response);
    throw new ApiError(
      response.status,
      payload,
      problemMessage(payload, response.status),
    );
  }
  const content = await response.text();
  if (!content) return undefined as T;
  return JSON.parse(content) as T;
};

const withQuery = (
  path: string,
  values: Record<string, string | number | boolean | undefined>,
): string => {
  const parameters = new URLSearchParams();
  Object.entries(values).forEach(([name, value]) => {
    if (value !== undefined && value !== '') parameters.set(name, String(value));
  });
  const query = parameters.toString();
  return query ? `${path}?${query}` : path;
};

const jsonBody = (value: unknown): string => JSON.stringify(value);

const commandHeaders = (
  context: PushEvaluatorQualityCommandContext,
): Record<string, string> => ({
  'Idempotency-Key': context.idempotencyKey,
  ...(context.correlationId
    ? { 'X-Correlation-Id': context.correlationId }
    : {}),
});

export const getPushEvaluatorQualityRuntimeCapabilities = (
  projectId: string,
  signal?: AbortSignal,
): Promise<PushEvaluatorQualityCapabilitiesV1> => {
  const path = pushEvaluatorQualityV1OperationPath(
    'getPushEvaluatorQualityCapabilitiesV1',
    { projectId },
  );
  return request(path, { signal });
};

export class HttpPushEvaluatorQualityClient
implements PushEvaluatorQualityClient {
  getMatrix(
    query: PushEvaluatorQualityMatrixQuery,
    options?: PushEvaluatorQualityRequestOptions,
  ): Promise<PushEvaluatorQualityMatrixV1> {
    const path = pushEvaluatorQualityV1OperationPath(
      'getPushEvaluatorQualityMatrixV1',
      { projectId: query.projectId },
    );
    return request(withQuery(path, {
      windowDays: query.windowDays,
      runScope: query.runScope,
      metric: query.metric,
      q: query.query,
      changesOnly: query.changesOnly,
      cursor: query.cursor,
      limit: query.limit,
      snapshotToken: query.snapshotToken,
    }), { signal: options?.signal });
  }

  getEvaluatorQuality(
    query: PushEvaluatorQualityEvaluatorQuery,
    options?: PushEvaluatorQualityRequestOptions,
  ): Promise<PushEvaluatorQualityDetail> {
    const path = pushEvaluatorQualityV1OperationPath(
      'getPushEvaluatorQualityDetailV1',
      { projectId: query.projectId, evaluatorCode: query.evaluatorCode },
    );
    return request<PushEvaluatorQualityDetailV1>(withQuery(path, {
      windowDays: query.windowDays,
      runScope: query.runScope,
      metric: query.metric,
    }), { signal: options?.signal }).then(normalizePushEvaluatorQualityDetail);
  }

  listComparisons(
    query: PushEvaluatorQualityComparisonListQuery,
    options?: PushEvaluatorQualityRequestOptions,
  ): Promise<PushEvaluatorQualityComparisonPageV1> {
    const path = pushEvaluatorQualityV1OperationPath(
      'listPushEvaluatorQualityComparisonsV1',
      { projectId: query.projectId, evaluatorCode: query.evaluatorCode },
    );
    return request(withQuery(path, {
      cursor: query.cursor,
      limit: query.limit,
    }), { signal: options?.signal });
  }

  preflightComparison(
    query: PushEvaluatorQualityEvaluatorQuery,
    body: PushEvaluatorQualityPreflightRequestV1,
    options?: PushEvaluatorQualityRequestOptions,
  ): Promise<PushEvaluatorQualityPreflightV1> {
    const path = pushEvaluatorQualityV1OperationPath(
      'preflightPushEvaluatorQualityComparisonV1',
      { projectId: query.projectId, evaluatorCode: query.evaluatorCode },
    );
    return request(path, {
      method: 'POST',
      body: jsonBody(body),
      signal: options?.signal,
    });
  }

  createComparison(
    query: PushEvaluatorQualityEvaluatorQuery,
    body: CreatePushEvaluatorQualityComparisonRequestV1,
    context: PushEvaluatorQualityCommandContext,
    options?: PushEvaluatorQualityRequestOptions,
  ): Promise<PushEvaluatorQualityComparisonAcceptedV1> {
    const path = pushEvaluatorQualityV1OperationPath(
      'createPushEvaluatorQualityComparisonV1',
      { projectId: query.projectId, evaluatorCode: query.evaluatorCode },
    );
    return request(path, {
      method: 'POST',
      headers: commandHeaders(context),
      body: jsonBody(body),
      signal: options?.signal,
    });
  }

  getComparison(
    query: PushEvaluatorQualityComparisonQuery,
    options?: PushEvaluatorQualityRequestOptions,
  ): Promise<PushEvaluatorQualityComparisonV1> {
    const path = pushEvaluatorQualityV1OperationPath(
      'getPushEvaluatorQualityComparisonV1',
      {
        projectId: query.projectId,
        evaluatorCode: query.evaluatorCode,
        comparisonId: query.comparisonId,
      },
    );
    return request(path, { signal: options?.signal });
  }

  cancelComparison(
    query: PushEvaluatorQualityComparisonQuery,
    context: PushEvaluatorQualityCommandContext,
    options?: PushEvaluatorQualityRequestOptions,
  ): Promise<PushEvaluatorQualityComparisonLifecycleAcceptedV1> {
    const path = pushEvaluatorQualityV1OperationPath(
      'cancelPushEvaluatorQualityComparisonV1',
      {
        projectId: query.projectId,
        evaluatorCode: query.evaluatorCode,
        comparisonId: query.comparisonId,
      },
    );
    return request(path, {
      method: 'POST',
      headers: commandHeaders(context),
      signal: options?.signal,
    });
  }

  retryComparison(
    query: PushEvaluatorQualityComparisonQuery,
    context: PushEvaluatorQualityCommandContext,
    options?: PushEvaluatorQualityRequestOptions,
  ): Promise<PushEvaluatorQualityComparisonLifecycleAcceptedV1> {
    const path = pushEvaluatorQualityV1OperationPath(
      'retryPushEvaluatorQualityComparisonV1',
      {
        projectId: query.projectId,
        evaluatorCode: query.evaluatorCode,
        comparisonId: query.comparisonId,
      },
    );
    return request(path, {
      method: 'POST',
      headers: commandHeaders(context),
      signal: options?.signal,
    });
  }

  listComparisonItems(
    query: PushEvaluatorQualityComparisonItemsQuery,
    options?: PushEvaluatorQualityRequestOptions,
  ): Promise<PushEvaluatorQualityComparisonItemPageV1> {
    const path = pushEvaluatorQualityV1OperationPath(
      'listPushEvaluatorQualityComparisonItemsV1',
      {
        projectId: query.projectId,
        evaluatorCode: query.evaluatorCode,
        comparisonId: query.comparisonId,
      },
    );
    return request(withQuery(path, {
      transition: query.transition,
      cursor: query.cursor,
      limit: query.limit,
    }), { signal: options?.signal });
  }

  submitDecision(
    query: PushEvaluatorQualityComparisonQuery,
    body: PushEvaluatorQualityDecisionRequestV1,
    context: PushEvaluatorQualityDecisionContext,
    options?: PushEvaluatorQualityRequestOptions,
  ): Promise<PushEvaluatorQualityDecisionCommittedV1> {
    const path = pushEvaluatorQualityV1OperationPath(
      'decidePushEvaluatorQualityComparisonV1',
      {
        projectId: query.projectId,
        evaluatorCode: query.evaluatorCode,
        comparisonId: query.comparisonId,
      },
    );
    return request(path, {
      method: 'POST',
      headers: {
        ...commandHeaders(context),
        'If-Match': context.ifMatch,
      },
      body: jsonBody(body),
      signal: options?.signal,
    });
  }

  listAnnotationBatches(
    projectId: string,
    options?: PushEvaluatorQualityRequestOptions,
  ): Promise<PushQualityAnnotationBatchPageV1> {
    const path = pushEvaluatorQualityV1OperationPath(
      'listPushQualityAnnotationBatchesV1',
      { projectId },
    );
    return request(path, { signal: options?.signal });
  }

  getMyAnnotationAssignment(
    projectId: string,
    batchId: string,
    mode: PushEvaluatorQualityAnnotationMode = 'REVIEWER',
    options?: PushEvaluatorQualityRequestOptions,
  ): Promise<PushQualityAnnotationAssignmentV1> {
    const path = pushEvaluatorQualityV1OperationPath(
      'getMyPushQualityAnnotationAssignmentV1',
      { projectId, batchId },
    );
    return request(withQuery(path, { mode }), { signal: options?.signal });
  }

  submitAnnotationVote(
    projectId: string,
    annotationUnitId: string,
    body: PushQualityAnnotationVoteRequestV1,
    context: PushEvaluatorQualityAssignmentCommandContext,
    options?: PushEvaluatorQualityRequestOptions,
  ): Promise<void> {
    const path = pushEvaluatorQualityV1OperationPath(
      'submitPushQualityAnnotationVoteV1',
      { projectId, annotationUnitId },
    );
    return request(path, {
      method: 'POST',
      headers: {
        ...commandHeaders(context),
        'If-Match': context.ifMatch,
        'X-Assignment-Lease': context.leaseToken,
      },
      body: jsonBody(body),
      signal: options?.signal,
    });
  }

  submitAnnotationAdjudication(
    projectId: string,
    annotationUnitId: string,
    body: PushQualityAnnotationVoteRequestV1,
    context: PushEvaluatorQualityAssignmentCommandContext,
    options?: PushEvaluatorQualityRequestOptions,
  ): Promise<void> {
    const path = pushEvaluatorQualityV1OperationPath(
      'adjudicatePushQualityAnnotationUnitV1',
      { projectId, annotationUnitId },
    );
    return request(path, {
      method: 'POST',
      headers: {
        ...commandHeaders(context),
        'If-Match': context.ifMatch,
        'X-Assignment-Lease': context.leaseToken,
      },
      body: jsonBody(body),
      signal: options?.signal,
    });
  }
}
