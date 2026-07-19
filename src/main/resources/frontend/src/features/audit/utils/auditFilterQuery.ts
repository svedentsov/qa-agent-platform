import type { AuditListFilters } from '../api/auditApiTypes';

export const AUDIT_VIEWS = ['all', 'users', 'agents', 'system', 'security'] as const;
export type AuditView = typeof AUDIT_VIEWS[number];

const CATEGORIES = new Set([
  'SECURITY_ACCESS', 'CONTROL_PLANE', 'USER_ACTIVITY',
  'AGENT_LIFECYCLE', 'SYSTEM_OPERATION', 'INTEGRATION',
]);
const OUTCOMES = new Set(['SUCCESS', 'DENIED', 'FAILURE', 'CANCELLED', 'TIMEOUT', 'PARTIAL', 'UNKNOWN']);
const SEVERITIES = new Set(['INFO', 'WARNING', 'ERROR', 'CRITICAL']);
const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;
const REQUEST_PATTERN = /^[A-Za-z0-9][A-Za-z0-9._:-]{0,99}$/;
const TRACE_PATTERN = /^[0-9a-f]{32}$/i;
const EVENT_TYPE_PATTERN = /^[a-z][a-z0-9_.:-]{1,159}$/;

export interface AuditUrlState {
  view: AuditView;
  from?: string;
  to?: string;
  categories: string[];
  eventTypes: string[];
  outcomes: string[];
  severities: string[];
  projectId?: string;
  requestId?: string;
  correlationId?: string;
  traceId?: string;
  sessionId?: string;
  taskId?: string;
  runId?: string;
  executionId?: string;
  eventId?: string;
}

export interface ParsedAuditUrl {
  state: AuditUrlState;
  ignoredUnsafeParameters: boolean;
}

export const EMPTY_AUDIT_URL_STATE: AuditUrlState = {
  view: 'all',
  categories: [],
  eventTypes: [],
  outcomes: [],
  severities: [],
};

const SAFE_KEYS = new Set([
  'view', 'from', 'to', 'category', 'eventType', 'outcome', 'severity',
  'projectId', 'requestId', 'correlationId', 'traceId', 'sessionId',
  'taskId', 'runId', 'executionId', 'event',
]);

const splitValues = (params: URLSearchParams, name: string): string[] => (
  params.getAll(name)
    .flatMap((value) => value.split(','))
    .map((value) => value.trim())
    .filter(Boolean)
);

const enumValues = (params: URLSearchParams, name: string, allowed: Set<string>) => (
  Array.from(new Set(splitValues(params, name).map((value) => value.toUpperCase())))
    .filter((value) => allowed.has(value))
    .sort()
);

const utc = (value: string | null): string | undefined => {
  if (!value || !value.endsWith('Z')) return undefined;
  const parsed = Date.parse(value);
  return Number.isFinite(parsed) ? new Date(parsed).toISOString() : undefined;
};

const exact = (value: string | null, pattern: RegExp): string | undefined => {
  const normalized = value?.trim();
  return normalized && pattern.test(normalized) ? normalized : undefined;
};

export const parseAuditUrl = (search: string): ParsedAuditUrl => {
  const params = new URLSearchParams(search);
  const rawView = params.get('view')?.trim().toLowerCase();
  const view = AUDIT_VIEWS.includes(rawView as AuditView) ? rawView as AuditView : 'all';
  const categories = enumValues(params, 'category', CATEGORIES);
  const outcomes = enumValues(params, 'outcome', OUTCOMES);
  const severities = enumValues(params, 'severity', SEVERITIES);
  const eventTypes = Array.from(new Set(splitValues(params, 'eventType')))
    .filter((value) => EVENT_TYPE_PATTERN.test(value))
    .sort();
  const state: AuditUrlState = {
    view,
    categories,
    eventTypes,
    outcomes,
    severities,
  };
  const assignments: Array<[keyof AuditUrlState, string | undefined]> = [
    ['from', utc(params.get('from'))],
    ['to', utc(params.get('to'))],
    ['projectId', exact(params.get('projectId'), UUID_PATTERN)],
    ['requestId', exact(params.get('requestId'), REQUEST_PATTERN)],
    ['correlationId', exact(params.get('correlationId'), REQUEST_PATTERN)],
    ['traceId', exact(params.get('traceId'), TRACE_PATTERN)],
    ['sessionId', exact(params.get('sessionId'), UUID_PATTERN)],
    ['taskId', exact(params.get('taskId'), UUID_PATTERN)],
    ['runId', exact(params.get('runId'), UUID_PATTERN)],
    ['executionId', exact(params.get('executionId'), UUID_PATTERN)],
    ['eventId', exact(params.get('event'), UUID_PATTERN)],
  ];
  assignments.forEach(([key, value]) => {
    if (value) Object.assign(state, { [key]: value });
  });

  const hasInvalidKnownValue = (
    (params.has('view') && view !== rawView)
    || (params.has('from') && !state.from)
    || (params.has('to') && !state.to)
    || splitValues(params, 'category').length !== categories.length
    || splitValues(params, 'outcome').length !== outcomes.length
    || splitValues(params, 'severity').length !== severities.length
    || splitValues(params, 'eventType').length !== eventTypes.length
    || assignments.slice(2).some(([key]) => params.has(key === 'eventId' ? 'event' : key) && !state[key])
  );
  return {
    state,
    ignoredUnsafeParameters: hasInvalidKnownValue || Array.from(params.keys()).some((key) => !SAFE_KEYS.has(key)),
  };
};

const appendAll = (params: URLSearchParams, key: string, values: string[]) => {
  values.forEach((value) => params.append(key, value));
};

export const serializeAuditUrl = (state: AuditUrlState): string => {
  const params = new URLSearchParams();
  if (state.view !== 'all' && AUDIT_VIEWS.includes(state.view)) params.set('view', state.view);
  const safeFrom = utc(state.from || null);
  const safeTo = utc(state.to || null);
  if (safeFrom) params.set('from', safeFrom);
  if (safeTo) params.set('to', safeTo);
  appendAll(params, 'category', state.categories.filter((value) => CATEGORIES.has(value)));
  appendAll(params, 'eventType', state.eventTypes.filter((value) => EVENT_TYPE_PATTERN.test(value)));
  appendAll(params, 'outcome', state.outcomes.filter((value) => OUTCOMES.has(value)));
  appendAll(params, 'severity', state.severities.filter((value) => SEVERITIES.has(value)));
  const scalars: Array<[keyof AuditUrlState, string, RegExp]> = [
    ['projectId', 'projectId', UUID_PATTERN],
    ['requestId', 'requestId', REQUEST_PATTERN],
    ['correlationId', 'correlationId', REQUEST_PATTERN],
    ['traceId', 'traceId', TRACE_PATTERN],
    ['sessionId', 'sessionId', UUID_PATTERN],
    ['taskId', 'taskId', UUID_PATTERN],
    ['runId', 'runId', UUID_PATTERN],
    ['executionId', 'executionId', UUID_PATTERN],
    ['eventId', 'event', UUID_PATTERN],
  ];
  scalars.forEach(([key, name, pattern]) => {
    const value = state[key];
    if (typeof value === 'string' && pattern.test(value)) params.set(name, value);
  });
  const query = params.toString();
  return query ? `/audit?${query}` : '/audit';
};

const VIEW_CATEGORIES: Record<AuditView, string[]> = {
  all: [],
  users: [],
  agents: ['AGENT_LIFECYCLE'],
  system: ['INTEGRATION', 'SYSTEM_OPERATION'],
  security: ['SECURITY_ACCESS'],
};

const USER_EVENT_TYPES = [
  'access.bootstrap.completed',
  'access.recovery.completed',
  'access.role.permissions_replaced',
  'access.user.created',
  'access.user.password_changed',
  'access.user.permissions_replaced',
  'access.user.profile_updated',
  'access.user.sessions_revoked',
  'access.user.status_changed',
  'access.user.temporary_password_reset',
];

const VIEW_EVENT_TYPES: Record<AuditView, string[]> = {
  all: [],
  users: USER_EVENT_TYPES,
  agents: [],
  system: [],
  security: [],
};

export const toAuditListFilters = (state: AuditUrlState): AuditListFilters => ({
  from: state.from,
  to: state.to,
  categories: state.categories.length ? state.categories : VIEW_CATEGORIES[state.view],
  eventTypes: state.eventTypes.length ? state.eventTypes : VIEW_EVENT_TYPES[state.view],
  outcomes: state.outcomes.length
    ? state.outcomes
    : state.view === 'security' ? ['DENIED', 'FAILURE'] : [],
  severities: state.severities,
  projectId: state.projectId,
  requestId: state.requestId,
  correlationId: state.correlationId,
  traceId: state.traceId,
  sessionId: state.sessionId,
  taskId: state.taskId,
  runId: state.runId,
  executionId: state.executionId,
});

export const hasAuditFilters = (state: AuditUrlState): boolean => (
  state.view !== 'all'
  || Boolean(state.from || state.to || state.projectId || state.requestId || state.correlationId
    || state.traceId || state.sessionId || state.taskId || state.runId || state.executionId)
  || state.categories.length + state.eventTypes.length + state.outcomes.length + state.severities.length > 0
);

export const auditFilterFingerprint = (filters: AuditListFilters): string => JSON.stringify(filters);

export const auditFilterValidators = {
  uuid: UUID_PATTERN,
  requestId: REQUEST_PATTERN,
  traceId: TRACE_PATTERN,
};
