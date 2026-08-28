import type {
  PushInvestigationBaselineMode,
  PushInvestigationHierarchy,
  PushInvestigationMetric,
  PushInvestigationRunScope,
  PushInvestigationWindowDays,
} from './pushQualityInvestigationTypes';

export const PUSH_QUALITY_INVESTIGATION_PATH =
  '/ai-agent-testing/push-quality/investigation';

export type PushQualityInvestigationRouteState = {
  projectId: string;
  windowDays: PushInvestigationWindowDays;
  runScope: PushInvestigationRunScope;
  candidateRunId: string | null;
  baselineMode: PushInvestigationBaselineMode;
  baselineRunId: string | null;
  metric: PushInvestigationMetric;
  hierarchy: PushInvestigationHierarchy;
  group: string | null;
  family: string | null;
  evaluatorCode: string | null;
  anomalyId: string | null;
  rowId: string | null;
  rowEvaluationId: string | null;
  evidenceOpen: boolean;
  query: string;
};

export type PushQualityInvestigationRouteUpdates = Partial<{
  projectId: string | null;
  windowDays: PushInvestigationWindowDays | null;
  runScope: PushInvestigationRunScope | null;
  candidateRunId: string | null;
  baselineMode: PushInvestigationBaselineMode | null;
  baselineRunId: string | null;
  metric: PushInvestigationMetric | null;
  hierarchy: PushInvestigationHierarchy | null;
  group: string | null;
  family: string | null;
  evaluatorCode: string | null;
  anomalyId: string | null;
  rowId: string | null;
  rowEvaluationId: string | null;
  evidenceOpen: boolean | null;
  query: string | null;
}>;

const WINDOWS = new Set([7, 30, 90]);
const RUN_SCOPES = new Set<PushInvestigationRunScope>([
  'batch',
  'all',
  'corrections',
]);
const BASELINE_MODES = new Set<PushInvestigationBaselineMode>([
  'previous-compatible',
  'explicit',
]);
const METRICS = new Set<PushInvestigationMetric>([
  'delta',
  'score',
  'coverage',
  'state',
]);
const HIERARCHIES = new Set<PushInvestigationHierarchy>([
  'macro',
  'formula',
]);

const normalizedText = (value: string | null): string | null => {
  const normalized = value?.trim() ?? '';
  return normalized ? normalized : null;
};

export const matchPushQualityInvestigationRoute = (
  pathname: string,
): boolean => /^\/ai-agent-testing\/push-quality\/investigation\/?$/.test(pathname);

export const parsePushQualityInvestigationRoute = (
  search: string,
): PushQualityInvestigationRouteState => {
  const params = new URLSearchParams(search);
  const rawWindow = Number(params.get('windowDays'));
  const rawScope = params.get('runScope') as PushInvestigationRunScope | null;
  const rawBaseline = params.get('baselineMode') as PushInvestigationBaselineMode | null;
  const rawMetric = params.get('metric') as PushInvestigationMetric | null;
  const rawHierarchy = params.get('hierarchy') as PushInvestigationHierarchy | null;
  const baselineMode = rawBaseline && BASELINE_MODES.has(rawBaseline)
    ? rawBaseline
    : 'previous-compatible';
  const rowId = normalizedText(params.get('rowId'));
  const rowEvaluationId = normalizedText(params.get('rowEvaluationId'));

  return {
    projectId: normalizedText(params.get('projectId')) ?? '',
    windowDays: WINDOWS.has(rawWindow)
      ? rawWindow as PushInvestigationWindowDays
      : 90,
    runScope: rawScope && RUN_SCOPES.has(rawScope) ? rawScope : 'batch',
    candidateRunId: normalizedText(params.get('candidateRunId')),
    baselineMode,
    baselineRunId: baselineMode === 'explicit'
      ? normalizedText(params.get('baselineRunId'))
      : null,
    metric: rawMetric && METRICS.has(rawMetric) ? rawMetric : 'delta',
    hierarchy: rawHierarchy && HIERARCHIES.has(rawHierarchy)
      ? rawHierarchy
      : 'macro',
    group: normalizedText(params.get('group')),
    family: normalizedText(params.get('family')),
    evaluatorCode: normalizedText(params.get('evaluatorCode')),
    anomalyId: normalizedText(params.get('anomaly')),
    rowId,
    rowEvaluationId,
    evidenceOpen: params.get('drawer') === 'evidence'
      && Boolean(rowId && rowEvaluationId),
    query: params.get('q')?.trim() ?? '',
  };
};

const PARAMETER_BY_KEY: Record<keyof PushQualityInvestigationRouteUpdates, string> = {
  projectId: 'projectId',
  windowDays: 'windowDays',
  runScope: 'runScope',
  candidateRunId: 'candidateRunId',
  baselineMode: 'baselineMode',
  baselineRunId: 'baselineRunId',
  metric: 'metric',
  hierarchy: 'hierarchy',
  group: 'group',
  family: 'family',
  evaluatorCode: 'evaluatorCode',
  anomalyId: 'anomaly',
  rowId: 'rowId',
  rowEvaluationId: 'rowEvaluationId',
  evidenceOpen: 'drawer',
  query: 'q',
};

const routeValue = (
  key: keyof PushQualityInvestigationRouteUpdates,
  value: PushQualityInvestigationRouteUpdates[keyof PushQualityInvestigationRouteUpdates],
): string | null => {
  if (value == null || value === '') return null;
  if (key === 'evidenceOpen') return value === true ? 'evidence' : null;
  return String(value);
};

export const updatePushQualityInvestigationLocation = (
  pathname: string,
  search: string,
  updates: PushQualityInvestigationRouteUpdates,
): string => {
  const params = new URLSearchParams(search);
  Object.entries(updates).forEach(([rawKey, value]) => {
    const key = rawKey as keyof PushQualityInvestigationRouteUpdates;
    const parameter = PARAMETER_BY_KEY[key];
    const normalized = routeValue(key, value);
    if (normalized == null) params.delete(parameter);
    else params.set(parameter, normalized);
  });

  if (updates.baselineMode === 'previous-compatible') {
    params.delete('baselineRunId');
  }
  if (updates.rowId === null || updates.rowEvaluationId === null) {
    params.delete('drawer');
  }
  const query = params.toString();
  return `${pathname}${query ? `?${query}` : ''}`;
};

export const buildPushQualityInvestigationRoute = (
  state: Partial<PushQualityInvestigationRouteState> = {},
): string => updatePushQualityInvestigationLocation(
  PUSH_QUALITY_INVESTIGATION_PATH,
  '',
  {
    projectId: state.projectId ?? null,
    windowDays: state.windowDays === 90 ? null : state.windowDays ?? null,
    runScope: state.runScope === 'batch' ? null : state.runScope ?? null,
    candidateRunId: state.candidateRunId ?? null,
    baselineMode: state.baselineMode === 'previous-compatible'
      ? null
      : state.baselineMode ?? null,
    baselineRunId: state.baselineRunId ?? null,
    metric: state.metric === 'delta' ? null : state.metric ?? null,
    hierarchy: state.hierarchy === 'macro' ? null : state.hierarchy ?? null,
    group: state.group ?? null,
    family: state.family ?? null,
    evaluatorCode: state.evaluatorCode ?? null,
    anomalyId: state.anomalyId ?? null,
    rowId: state.rowId ?? null,
    rowEvaluationId: state.rowEvaluationId ?? null,
    evidenceOpen: state.evidenceOpen ?? null,
    query: state.query ?? null,
  },
);
