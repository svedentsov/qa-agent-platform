import {
  matchPushQualityFeatureRoute,
  PUSH_QUALITY_FEATURE_ROOT,
  type PushQualityFeatureRouteId,
} from './pushQualityRouteManifest';

export type PushQualityPreparedRoute = {
  kind:
    | 'audits'
    | 'datasets'
    | 'dictionaries'
    | 'control-room'
    | 'investigation'
    | 'calendar'
    | 'dynamics'
    | 'regressions'
    | 'efficiency'
    | 'stability'
    | 'transitions'
    | 'coverage'
    | 'matrix'
    | 'related-issues'
    | 'health'
    | 'evaluator-detail'
    | 'evaluator-comparison'
    | 'annotation-batch'
    | 'evaluators'
    | 'operations'
    | 'overview'
    | 'personalization'
    | 'profiles'
    | 'references'
    | 'row-next'
    | 'triage'
    | 'run';
  pathname: string;
  search: string;
  evaluatorCode?: string;
  comparisonId?: string;
  batchId?: string;
  familyId?: string;
  profileDraftId?: string;
  profileVersion?: number;
  rowEvaluationId?: string;
  rowId?: string;
  runId?: string;
};

export const parsePushQualityTarget = (target: string): URL => (
  new URL(target, globalThis.location?.origin ?? 'http://localhost')
);

const isString = (value: unknown): value is string => typeof value === 'string';

const featureKinds: Partial<Record<PushQualityFeatureRouteId, PushQualityPreparedRoute['kind']>> = {
  profiles: 'profiles',
  evaluators: 'evaluators',
  templates: 'evaluators',
  operations: 'operations',
  overview: 'overview',
  'control-room': 'control-room',
  investigation: 'investigation',
  calendar: 'calendar',
  regressions: 'regressions',
  coverage: 'coverage',
  'check-matrix': 'matrix',
  'related-issues': 'related-issues',
  audits: 'audits',
  personalization: 'personalization',
  references: 'references',
  dictionaries: 'dictionaries',
  root: 'overview',
};

const matchProfileRoute = (url: URL): PushQualityPreparedRoute | null => {
  const { pathname, search } = url;
  const profileFamily = pathname.match(
    /^\/ai-agent-testing\/push-quality\/profiles\/([^/]+)\/?$/,
  );
  if (profileFamily && profileFamily[1] !== 'new') {
    const projectIds = url.searchParams.getAll('projectId');
    const draftIds = url.searchParams.getAll('draftId');
    const versions = url.searchParams.getAll('version');
    const projectId = projectIds[0]?.trim() ?? '';
    const draftId = draftIds[0]?.trim() ?? '';
    const versionText = versions[0] ?? '';
    if (projectIds.length !== 1
      || !projectId
      || draftIds.length > 1
      || versions.length > 1
      || (draftIds.length === 1 && !draftId)
      || (versions.length === 1 && !/^[1-9][0-9]*$/.test(versionText))
      || (draftIds.length === 1 && versions.length === 1)
      || [...url.searchParams.keys()].some(key => (
        key !== 'projectId' && key !== 'draftId' && key !== 'version'
      ))) return null;
    try {
      const familyId = decodeURIComponent(profileFamily[1]);
      if (!familyId || familyId.includes('/')) return null;
      return {
        kind: 'profiles',
        pathname,
        search,
        familyId,
        profileDraftId: draftIds.length === 1 ? draftId : undefined,
        profileVersion: versions.length === 1 ? Number(versionText) : undefined,
      };
    } catch {
      return null;
    }
  }
  if (pathname === `${PUSH_QUALITY_FEATURE_ROOT}/profiles`
    || pathname === `${PUSH_QUALITY_FEATURE_ROOT}/profiles/`
    || pathname === `${PUSH_QUALITY_FEATURE_ROOT}/profiles/new`
    || pathname === `${PUSH_QUALITY_FEATURE_ROOT}/profiles/new/`) {
    return { kind: 'profiles', pathname, search };
  }
  return null;
};

const matchHostOwnedPreparationRoute = (
  pathname: string,
  search: string,
): PushQualityPreparedRoute | null => {
  const base = { pathname, search };
  if (pathname === `${PUSH_QUALITY_FEATURE_ROOT}/datasets`
    || pathname.startsWith(`${PUSH_QUALITY_FEATURE_ROOT}/datasets/`)) {
    return { kind: 'datasets', ...base };
  }
  const excludedStaticRoutes = [
    ['health', 'health'],
    ['dynamics', 'dynamics'],
    ['efficiency', 'efficiency'],
    ['stability', 'stability'],
    ['transitions', 'transitions'],
  ] as const;
  for (const [path, kind] of excludedStaticRoutes) {
    if (pathname === `${PUSH_QUALITY_FEATURE_ROOT}/${path}`) {
      return { kind, ...base };
    }
  }
  const evaluatorComparison = pathname.match(
    /^\/ai-agent-testing\/push-quality\/evaluators\/([^/]+)\/quality-comparisons\/([^/]+)\/?$/,
  );
  if (evaluatorComparison) {
    return {
      kind: 'evaluator-comparison',
      ...base,
      evaluatorCode: decodeURIComponent(evaluatorComparison[1]),
      comparisonId: decodeURIComponent(evaluatorComparison[2]),
    };
  }
  const annotationBatch = pathname.match(
    /^\/ai-agent-testing\/push-quality\/annotation-batches\/([^/]+)\/?$/,
  );
  if (annotationBatch) {
    return {
      kind: 'annotation-batch',
      ...base,
      batchId: decodeURIComponent(annotationBatch[1]),
    };
  }
  return null;
};

/** Resolves preparation descriptors from the feature manifest plus only its host-owned exclusions. */
export const matchPushQualityPreparedRoute = (
  target: string | URL,
): PushQualityPreparedRoute | null => {
  const url = typeof target === 'string'
    ? parsePushQualityTarget(target)
    : target;
  const { pathname, search } = url;
  const hostOwnedRoute = matchHostOwnedPreparationRoute(pathname, search);
  if (hostOwnedRoute) return hostOwnedRoute;

  const featureRoute = matchPushQualityFeatureRoute(pathname);
  if (!featureRoute) return null;
  if (featureRoute.id === 'profiles') return matchProfileRoute(url);

  const dynamicRouteIds: readonly PushQualityFeatureRouteId[] = [
    'triage',
    'row-next',
    'run',
    'evaluator-detail',
  ];
  if (!dynamicRouteIds.includes(featureRoute.id)) {
    const expectedPath = featureRoute.id === 'root'
      ? PUSH_QUALITY_FEATURE_ROOT
      : `${PUSH_QUALITY_FEATURE_ROOT}/${featureRoute.id}`;
    if (pathname !== expectedPath && pathname !== `${expectedPath}/`) return null;
  }

  const base = { pathname, search };
  if (featureRoute.id === 'triage') {
    const runId = featureRoute.props.runId;
    return isString(runId) ? { kind: 'triage', ...base, runId } : null;
  }
  if (featureRoute.id === 'row-next') {
    const { runId, rowId, rowEvaluationId } = featureRoute.props;
    return isString(runId) && isString(rowId)
      ? {
          kind: 'row-next',
          ...base,
          runId,
          rowId,
          rowEvaluationId: isString(rowEvaluationId) ? rowEvaluationId : undefined,
        }
      : null;
  }
  if (featureRoute.id === 'run') {
    const runId = featureRoute.props.initialRunId;
    return isString(runId) ? { kind: 'run', ...base, runId } : null;
  }
  if (featureRoute.id === 'evaluator-detail') {
    const evaluatorCode = featureRoute.props.evaluatorCode;
    return isString(evaluatorCode)
      ? { kind: 'evaluator-detail', ...base, evaluatorCode }
      : null;
  }

  const kind = featureKinds[featureRoute.id];
  return kind ? { kind, ...base } : null;
};
