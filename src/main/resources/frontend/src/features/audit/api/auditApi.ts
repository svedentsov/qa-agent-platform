import type {
  AuditCapabilities,
  AuditEventDetail,
  AuditEventPage,
  AuditEventType,
  AuditExportCreated,
  AuditExportDownload,
  AuditExportFormat,
  AuditExportJobStatus,
  AuditListFilters,
  AuditNewEventsProbe,
  AuditRelatedEvents,
} from './auditApiTypes';

const AUDIT_BASE = '/api/v1/audit';

type ErrorPayload = {
  code?: string;
  message?: string;
  diagnosticReference?: string;
};

export class AuditApiError extends Error {
  constructor(
    public readonly status: number,
    public readonly code: string,
    message: string,
    public readonly diagnosticReference?: string,
    public readonly payload?: unknown,
  ) {
    super(message);
    this.name = 'AuditApiError';
  }
}

const parseBody = async (response: Response): Promise<unknown> => {
  const text = await response.text();
  if (!text.trim()) return undefined;
  try {
    return JSON.parse(text) as unknown;
  } catch {
    return { message: text.trim() };
  }
};

const request = async <T>(path: string, init: RequestInit = {}): Promise<T> => {
  let response: Response;
  try {
    response = await fetch(`${AUDIT_BASE}${path}`, {
      method: init.method || 'GET',
      credentials: 'same-origin',
      cache: 'no-store',
      ...init,
      headers: { Accept: 'application/json', ...init.headers },
    });
  } catch (error) {
    if (error instanceof DOMException && error.name === 'AbortError') throw error;
    throw new AuditApiError(
      0,
      'NETWORK_ERROR',
      error instanceof Error ? error.message : 'Сервер аудита недоступен',
    );
  }

  const payload = await parseBody(response);
  if (!response.ok) {
    const error = (payload && typeof payload === 'object' ? payload : {}) as ErrorPayload;
    throw new AuditApiError(
      response.status,
      error.code?.trim() || `HTTP_${response.status}`,
      error.message?.trim() || 'Не удалось получить данные аудита',
      error.diagnosticReference?.trim() || undefined,
      payload,
    );
  }
  return payload as T;
};

const appendAll = (params: URLSearchParams, name: string, values?: string[]) => {
  values?.filter(Boolean).forEach((value) => params.append(name, value));
};

const auditFilterParams = (filters: AuditListFilters): URLSearchParams => {
  const params = new URLSearchParams();
  if (filters.from) params.set('from', filters.from);
  if (filters.to) params.set('to', filters.to);
  appendAll(params, 'category', filters.categories);
  appendAll(params, 'eventType', filters.eventTypes);
  appendAll(params, 'outcome', filters.outcomes);
  appendAll(params, 'severity', filters.severities);
  const scalarFilters: Array<[keyof AuditListFilters, string]> = [
    ['projectId', 'projectId'],
    ['requestId', 'requestId'],
    ['correlationId', 'correlationId'],
    ['traceId', 'traceId'],
    ['sessionId', 'sessionId'],
    ['taskId', 'taskId'],
    ['runId', 'runId'],
    ['executionId', 'executionId'],
  ];
  scalarFilters.forEach(([key, name]) => {
    const value = filters[key];
    if (typeof value === 'string' && value) params.set(name, value);
  });
  return params;
};

export const auditListSearch = (
  filters: AuditListFilters,
  cursor?: string,
  limit = 50,
): string => {
  const params = auditFilterParams(filters);
  if (cursor) params.set('cursor', cursor);
  params.set('limit', String(limit));
  return `?${params.toString()}`;
};

const downloadAuditExport = async (jobId: string, downloadToken: string): Promise<AuditExportDownload> => {
  let response: Response;
  try {
    response = await fetch(`${AUDIT_BASE}/exports/${encodeURIComponent(jobId)}/download`, {
      method: 'GET',
      credentials: 'same-origin',
      cache: 'no-store',
      headers: {
        Accept: 'text/csv, application/json, application/octet-stream',
        'X-Audit-Download-Token': downloadToken,
      },
    });
  } catch (error) {
    throw new AuditApiError(0, 'NETWORK_ERROR', error instanceof Error ? error.message : 'Audit export is unavailable');
  }
  if (!response.ok) {
    const payload = await parseBody(response);
    const error = (payload && typeof payload === 'object' ? payload : {}) as ErrorPayload;
    throw new AuditApiError(
      response.status,
      error.code?.trim() || `HTTP_${response.status}`,
      error.message?.trim() || 'Audit export download failed',
      error.diagnosticReference?.trim() || undefined,
      payload,
    );
  }
  const disposition = response.headers.get('Content-Disposition') || '';
  const rawFilename = disposition.match(/filename="?([^";]+)"?/i)?.[1] || `audit-${jobId}`;
  return {
    blob: await response.blob(),
    filename: rawFilename.replace(/[^A-Za-z0-9._-]/g, '_'),
  };
};

export const auditApi = {
  capabilities: (signal?: AbortSignal) => request<AuditCapabilities>('/capabilities', { signal }),
  eventTypes: (signal?: AbortSignal) => request<AuditEventType[]>('/event-types', { signal }),
  listEvents: (filters: AuditListFilters, cursor?: string, limit?: number, signal?: AbortSignal) =>
    request<AuditEventPage>(`/events${auditListSearch(filters, cursor, limit)}`, { signal }),
  eventDetail: (eventId: string, signal?: AbortSignal) =>
    request<AuditEventDetail>(`/events/${encodeURIComponent(eventId)}`, { signal }),
  relatedEvents: (eventId: string, signal?: AbortSignal) =>
    request<AuditRelatedEvents>(`/events/${encodeURIComponent(eventId)}/related?limit=100`, { signal }),
  newEvents: (filters: AuditListFilters, sinceSnapshot: string, signal?: AbortSignal) => {
    const params = auditFilterParams(filters);
    params.set('sinceSnapshot', sinceSnapshot);
    return request<AuditNewEventsProbe>(`/events/new?${params.toString()}`, { signal });
  },
  sensitiveView: (eventId: string, signal?: AbortSignal) => request<AuditEventDetail>(
    `/events/${encodeURIComponent(eventId)}/sensitive-view`,
    { method: 'POST', signal },
  ),
  createExport: (format: AuditExportFormat, timezone: string, filters: AuditListFilters) =>
    request<AuditExportCreated>('/exports', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ format, timezone, filters }),
    }),
  exportStatus: (jobId: string, signal?: AbortSignal) =>
    request<AuditExportJobStatus>(`/exports/${encodeURIComponent(jobId)}`, { signal }),
  downloadExport: downloadAuditExport,
};
