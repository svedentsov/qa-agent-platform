import { ApiError } from '../../api';
import {
  createPushQualityRawRequest,
  pushQualityPlatformTransport,
} from './platform/pushQualityPlatformTransport';
import type {
  CreatePushEvaluatorReviewFeedbackRequestV1,
  PushEvaluatorReviewFeedbackPageV1,
  PushEvaluatorReviewFeedbackV1,
  PushEvaluatorReviewerSentimentV1,
} from './pushQualityAuditApiContract.generated';
import type { PushQualityTransport } from './platform/PushQualityHost';

export type {
  CreatePushEvaluatorReviewFeedbackRequestV1,
  PushEvaluatorReviewFeedbackLinkV1,
  PushEvaluatorReviewFeedbackPageV1,
  PushEvaluatorReviewFeedbackV1,
  PushEvaluatorReviewerSentimentV1,
} from './pushQualityAuditApiContract.generated';

export const createPushEvaluatorReviewFeedbackApi = (transport: PushQualityTransport) => {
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
        if (typeof candidate === 'string' && candidate.trim()) return candidate;
      }
    }
    return `Не удалось выполнить операцию с комментарием: HTTP ${status}`;
  };

  const request = async <T>(path: string, init: RequestInit = {}): Promise<T> => {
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
    return response.json() as Promise<T>;
  };

  const feedbackPath = (
    projectId: string,
    evaluatorCode: string,
  ): string => [
    '/api/v1/projects',
    encodeURIComponent(projectId),
    'push-evaluators',
    encodeURIComponent(evaluatorCode),
    'review-feedback',
  ].join('/');

  const createPushEvaluatorReviewFeedbackIdempotencyKey = (
    operation: string,
  ): string => {
    const suffix = globalThis.crypto?.randomUUID?.()
      ?? `${Date.now()}-${Math.random().toString(16).slice(2)}`;
    return `push-evaluator-feedback-${operation}-${suffix}`;
  };

  const listPushEvaluatorReviewFeedback = (
    projectId: string,
    evaluatorCode: string,
    cursor?: string,
    limit = 20,
  ): Promise<PushEvaluatorReviewFeedbackPageV1> => {
    const parameters = new URLSearchParams({ limit: String(limit) });
    if (cursor) parameters.set('cursor', cursor);
    return request(`${feedbackPath(projectId, evaluatorCode)}?${parameters}`);
  };

  const createPushEvaluatorReviewFeedback = (
    projectId: string,
    evaluatorCode: string,
    body: CreatePushEvaluatorReviewFeedbackRequestV1,
    idempotencyKey: string,
  ): Promise<PushEvaluatorReviewFeedbackV1> => request(
    feedbackPath(projectId, evaluatorCode),
    {
      method: 'POST',
      headers: { 'Idempotency-Key': idempotencyKey },
      body: JSON.stringify(body),
    },
  );

  const supersedePushEvaluatorReviewFeedback = (
    projectId: string,
    evaluatorCode: string,
    feedbackId: string,
    body: CreatePushEvaluatorReviewFeedbackRequestV1,
    idempotencyKey: string,
  ): Promise<PushEvaluatorReviewFeedbackV1> => request(
    `${feedbackPath(projectId, evaluatorCode)}/${encodeURIComponent(feedbackId)}/supersede`,
    {
      method: 'POST',
      headers: { 'Idempotency-Key': idempotencyKey },
      body: JSON.stringify(body),
    },
  );

  const reviewerSentimentLabel = (
    sentiment: PushEvaluatorReviewerSentimentV1,
  ): string => {
    if (sentiment === 'LIKE') return 'Нравится';
    if (sentiment === 'DISLIKE') return 'Не нравится';
    return `Неизвестное решение (${sentiment})`;
  };

  return Object.freeze({
    createPushEvaluatorReviewFeedbackIdempotencyKey,
    listPushEvaluatorReviewFeedback,
    createPushEvaluatorReviewFeedback,
    supersedePushEvaluatorReviewFeedback,
    reviewerSentimentLabel,
  });
};

const defaultPushEvaluatorReviewFeedbackApi = createPushEvaluatorReviewFeedbackApi(pushQualityPlatformTransport);
export const {
  createPushEvaluatorReviewFeedbackIdempotencyKey,
  listPushEvaluatorReviewFeedback,
  createPushEvaluatorReviewFeedback,
  supersedePushEvaluatorReviewFeedback,
  reviewerSentimentLabel,
} = defaultPushEvaluatorReviewFeedbackApi;
