import type {
  PushInvestigationAffectedRowsResponse,
  PushInvestigationFilters,
  PushQualityInvestigationResponse,
} from './pushQualityInvestigationTypes';
import {
  createPushQualityRawRequest,
  pushQualityPlatformTransport,
} from './platform/pushQualityPlatformTransport';
import type { PushQualityTransport } from './platform/PushQualityHost';

export class PushQualityInvestigationApiError extends Error {
  readonly status: number;

  readonly code: string | null;

  constructor(status: number, code: string | null, message: string) {
    super(`${status}${code ? ` ${code}` : ''}: ${message || 'Request failed'}`);
    this.name = 'PushQualityInvestigationApiError';
    this.status = status;
    this.code = code;
  }
}

export const createPushQualityInvestigationApi = (transport: PushQualityTransport) => {
  const rawRequest = createPushQualityRawRequest(transport);

  const jsonErrorMessage = async (response: Response): Promise<{
    code: string | null;
    message: string;
  }> => {
    try {
      const payload = await response.json() as Record<string, unknown>;
      const code = typeof payload.code === 'string'
        ? payload.code
        : typeof payload.errorCode === 'string'
          ? payload.errorCode
          : null;
      const message = typeof payload.message === 'string'
        ? payload.message
        : typeof payload.error === 'string'
          ? payload.error
          : response.statusText;
      return { code, message };
    } catch {
      return { code: null, message: response.statusText };
    }
  };

  const fetchJson = async <T>(url: string): Promise<T> => {
    const response = await rawRequest(url, {
      headers: { Accept: 'application/json' },
    });
    if (!response.ok) {
      const error = await jsonErrorMessage(response);
      throw new PushQualityInvestigationApiError(
        response.status,
        error.code,
        error.message,
      );
    }
    return response.json() as Promise<T>;
  };

  const pushQualityInvestigationQueryKey = (
    projectId: string,
    filters: PushInvestigationFilters,
  ) => [
    'push-quality',
    'investigation',
    projectId,
    filters.windowDays,
    filters.runScope,
    filters.candidateRunId,
    filters.baselineMode,
    filters.baselineRunId,
    filters.hierarchy,
    filters.metric,
  ] as const;

  const pushQualityInvestigationRowsQueryKey = (
    projectId: string,
    selectionId: string,
    snapshotToken: string,
    page: number,
    size: number,
  ) => [
    'push-quality',
    'investigation',
    projectId,
    'selection',
    selectionId,
    snapshotToken,
    page,
    size,
  ] as const;

  const getPushQualityInvestigation = async (
    projectId: string,
    filters: PushInvestigationFilters,
  ): Promise<PushQualityInvestigationResponse> => {
    const params = new URLSearchParams({
      windowDays: String(filters.windowDays),
      runScope: filters.runScope,
      baselineMode: filters.baselineMode,
      hierarchy: filters.hierarchy,
      metric: filters.metric,
    });
    if (filters.candidateRunId) {
      params.set('candidateRunId', filters.candidateRunId);
    }
    if (filters.baselineMode === 'explicit' && filters.baselineRunId) {
      params.set('baselineRunId', filters.baselineRunId);
    }
    return fetchJson<PushQualityInvestigationResponse>(
      `/api/v1/projects/${encodeURIComponent(projectId)}/push-evaluations/investigation?${params}`,
    );
  };

  const getPushQualityInvestigationAffectedRows = async (
    projectId: string,
    selectionId: string,
    snapshotToken: string,
    page: number,
    size = 25,
  ): Promise<PushInvestigationAffectedRowsResponse> => {
    const params = new URLSearchParams({
      snapshotToken,
      page: String(page),
      size: String(size),
      sort: 'attention-first',
    });
    return fetchJson<PushInvestigationAffectedRowsResponse>(
      `/api/v1/projects/${encodeURIComponent(projectId)}`
      + `/push-evaluations/investigation/selections/${encodeURIComponent(selectionId)}`
      + `/rows?${params}`,
    );
  };

  const buildPushQualityInvestigationExportUrl = (
    projectId: string,
    snapshotToken: string,
    selectionId: string,
  ): string => {
    const params = new URLSearchParams({
      snapshotToken,
      selectionId,
      format: 'csv',
    });
    return `/api/v1/projects/${encodeURIComponent(projectId)}`
      + `/push-evaluations/investigation/export?${params}`;
  };

  return Object.freeze({
    pushQualityInvestigationQueryKey,
    pushQualityInvestigationRowsQueryKey,
    getPushQualityInvestigation,
    getPushQualityInvestigationAffectedRows,
    buildPushQualityInvestigationExportUrl,
  });
};

const defaultPushQualityInvestigationApi = createPushQualityInvestigationApi(pushQualityPlatformTransport);
export const {
  pushQualityInvestigationQueryKey,
  pushQualityInvestigationRowsQueryKey,
  getPushQualityInvestigation,
  getPushQualityInvestigationAffectedRows,
  buildPushQualityInvestigationExportUrl,
} = defaultPushQualityInvestigationApi;
