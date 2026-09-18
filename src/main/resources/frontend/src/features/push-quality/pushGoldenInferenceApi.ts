import { api, ApiError } from '../../api';

/** Read-only normalized history. No dispatch, replay, file store or inferred settings. */
export type PushGoldenInference = {
  id: string;
  goldenDatasetId: string;
  evaluatorCode: string;
  evaluatorVersionId: string | null;
  stage: string;
  role: string | null;
  attempt: number;
  settings: {
    provider: string;
    model: string;
    contextTokens: number;
    maximumOutputTokens: number;
    temperature: number;
    timeoutSeconds: number;
  } | null;
  state: 'PREPARED' | 'IN_FLIGHT' | 'SUCCEEDED' | 'RECORDED' | 'REJECTED' | 'UNKNOWN';
  failureCode: string | null;
  fingerprint: string;
  revision: number;
  createdAt: string;
  updatedAt: string;
  origin: 'PLATFORM_EXECUTION' | 'RECORDED_CALL';
  requestAvailable: boolean;
  responseAvailable: boolean | null;
  requestMissingReason: string | null;
};

export const GOLDEN_INFERENCE_PAGE_SIZE = 50;

const historyPath = (projectId: string) =>
  `/projects/${encodeURIComponent(projectId)}/push-quality/golden-inferences`;

export const listPushGoldenInferences = async (
  projectId: string,
  goldenDatasetId: string,
  before: string | undefined,
  signal?: AbortSignal,
): Promise<PushGoldenInference[]> => (await api.get<PushGoldenInference[]>(historyPath(projectId), {
  params: { goldenDatasetId, limit: GOLDEN_INFERENCE_PAGE_SIZE, ...(before ? { before } : {}) },
  signal,
})).data;

export const readPushGoldenInferencePayload = async (
  projectId: string,
  operationId: string,
  kind: 'request' | 'response',
  signal?: AbortSignal,
): Promise<string> => {
  const response = await fetch(`/api/v1${historyPath(projectId)}/${encodeURIComponent(operationId)}/${kind}`, {
    signal, cache: 'no-store', credentials: 'same-origin',
    headers: { Accept: 'text/plain, application/json' },
  });
  if (!response.ok) throw new ApiError(response.status, null, 'Содержимое вызова недоступно.');
  return response.text();
};
