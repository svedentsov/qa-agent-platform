import { ApiError } from '../../api';
import {
  createPushQualityRawRequest,
  pushQualityPlatformTransport,
} from './platform/pushQualityPlatformTransport';
import {
  pushEvaluatorProfileV1OperationPath,
  type PublishPushEvaluatorProfileV1Request,
  type SelectPushEvaluatorProfileV1DefaultRequest,
  type PushEvaluatorProfileV1DefaultSelection,
  type PushEvaluatorProfileV1StoredPublication,
} from './pushEvaluatorProfileV1ApiContract.generated';
import type { PushQualityTransport } from './platform/PushQualityHost';

export type {
  PublishPushEvaluatorProfileV1Request,
  PushEvaluatorProfileV1EvaluatorBinding,
  PushEvaluatorProfileV1Publication,
  PushEvaluatorProfileV1StoredPublication,
  SelectPushEvaluatorProfileV1DefaultRequest,
  PushEvaluatorProfileV1DefaultSelection,
} from './pushEvaluatorProfileV1ApiContract.generated';

const path = (
  operationId: 'getPushEvaluatorProfileV1Publication'
    | 'publishPushEvaluatorProfileV1',
  projectId: string,
  profileId: string,
  profileVersion: number,
): string => pushEvaluatorProfileV1OperationPath(operationId, {
  projectId,
  profileId,
  profileVersion,
});

const defaultPath = (
  operationId: 'getPushEvaluatorProfileV1Default'
    | 'selectPushEvaluatorProfileV1Default',
  projectId: string,
): string => pushEvaluatorProfileV1OperationPath(operationId, { projectId });

export const createPushEvaluatorProfileV1Api = (transport: PushQualityTransport) => {
  const rawRequest = createPushQualityRawRequest(transport);

  const readError = async (response: Response): Promise<unknown> => {
    const text = await response.text();
    if (!text) return { message: `HTTP ${response.status}` };
    try {
      const parsed = JSON.parse(text) as unknown;
      if (parsed && typeof parsed === 'object') {
        const problem = parsed as Record<string, unknown>;
        if (typeof problem.message !== 'string'
          && typeof problem.detail === 'string') {
          return { ...problem, message: problem.detail };
        }
      }
      return parsed;
    } catch {
      return { message: text };
    }
  };

  const errorMessage = (payload: unknown, fallback: string): string => {
    if (!payload || typeof payload !== 'object') return fallback;
    const value = payload as Record<string, unknown>;
    for (const candidate of [value.message, value.detail, value.title]) {
      if (typeof candidate === 'string' && candidate.trim()) {
        return candidate.trim();
      }
    }
    return fallback;
  };

  const request = async <T>(
    url: string,
    init: RequestInit = {},
  ): Promise<T> => {
    const response = await rawRequest(url, {
      ...init,
      headers: {
        Accept: 'application/json',
        ...(init.body === undefined ? {} : { 'Content-Type': 'application/json' }),
        ...init.headers,
      },
    });
    if (!response.ok) {
      const payload = await readError(response);
      throw new ApiError(
        response.status,
        payload,
        errorMessage(payload, `HTTP ${response.status}`),
      );
    }
    const text = await response.text();
    if (!text) {
      // Older application nodes may represent an absent optional publication
      // as an empty successful response. Normalize it to the public V1
      // not-found contract so the UI can render the first-publication state.
      throw new ApiError(
        404,
        { message: 'РљРѕРЅС„РёРіСѓСЂР°С†РёСЏ РµС‰С‘ РЅРµ РѕРїСѓР±Р»РёРєРѕРІР°РЅР°' },
        'HTTP 404',
      );
    }
    return JSON.parse(text) as T;
  };

  const getPushEvaluatorProfileV1Publication = (
    projectId: string,
    profileId: string,
    profileVersion: number,
  ): Promise<PushEvaluatorProfileV1StoredPublication> => request(path(
    'getPushEvaluatorProfileV1Publication', projectId, profileId, profileVersion,
  ));

  const publishPushEvaluatorProfileV1 = (
    projectId: string,
    profileId: string,
    profileVersion: number,
    requestBody: PublishPushEvaluatorProfileV1Request,
  ): Promise<PushEvaluatorProfileV1StoredPublication> => request(path(
    'publishPushEvaluatorProfileV1', projectId, profileId, profileVersion,
  ), {
    method: 'POST',
    body: JSON.stringify(requestBody),
  });

  const getPushEvaluatorProfileV1Default = (
    projectId: string,
  ): Promise<PushEvaluatorProfileV1DefaultSelection> => request(defaultPath(
    'getPushEvaluatorProfileV1Default', projectId,
  ));

  const selectPushEvaluatorProfileV1Default = (
    projectId: string,
    requestBody: SelectPushEvaluatorProfileV1DefaultRequest,
  ): Promise<PushEvaluatorProfileV1DefaultSelection> => request(defaultPath(
    'selectPushEvaluatorProfileV1Default', projectId,
  ), {
    method: 'POST',
    body: JSON.stringify(requestBody),
  });

  return Object.freeze({
    getPushEvaluatorProfileV1Publication,
    publishPushEvaluatorProfileV1,
    getPushEvaluatorProfileV1Default,
    selectPushEvaluatorProfileV1Default,
  });
};

const defaultPushEvaluatorProfileV1Api = createPushEvaluatorProfileV1Api(pushQualityPlatformTransport);
export const {
  getPushEvaluatorProfileV1Publication,
  publishPushEvaluatorProfileV1,
  getPushEvaluatorProfileV1Default,
  selectPushEvaluatorProfileV1Default,
} = defaultPushEvaluatorProfileV1Api;
