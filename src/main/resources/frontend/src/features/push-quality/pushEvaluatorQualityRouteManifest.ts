export const PUSH_EVALUATOR_QUALITY_ROUTE_MANIFEST_VERSION =
  'push-evaluator-quality-route-manifest-v2' as const;

export type PushEvaluatorQualityLegacyRouteId =
  | 'health'
  | 'dynamics'
  | 'stability'
  | 'efficiency'
  | 'transitions';

export type PushEvaluatorQualityRouteParity =
  | 'PARITY_READY'
  | 'DEPRECATED_ONLY'
  | 'HIDDEN_UNTIL_PARITY';

export interface PushEvaluatorQualityRouteMigration {
  schemaVersion: typeof PUSH_EVALUATOR_QUALITY_ROUTE_MANIFEST_VERSION;
  routeId: PushEvaluatorQualityLegacyRouteId;
  sourcePath: string;
  parity: PushEvaluatorQualityRouteParity;
  targetUrl: string | null;
  preservedParams: string[];
  droppedParams: string[];
  noticeCode: 'LEGACY_ROUTE_MIGRATED' | 'UNSUPPORTED_PARAMETERS_DROPPED' | 'PARITY_NOT_READY';
}

const ROOT = '/ai-agent-testing/push-quality';
const PATHS: Record<PushEvaluatorQualityLegacyRouteId, string> = {
  health: `${ROOT}/health`,
  dynamics: `${ROOT}/dynamics`,
  stability: `${ROOT}/stability`,
  efficiency: `${ROOT}/efficiency`,
  transitions: `${ROOT}/transitions`,
};

const LEGACY_TRANSITION_VALUES: Record<string, string> = {
  TP: 'TRUE_POSITIVE',
  FP: 'FALSE_POSITIVE',
  TN: 'TRUE_NEGATIVE',
  FN: 'FALSE_NEGATIVE',
  TRUE_POSITIVE: 'TRUE_POSITIVE',
  FALSE_POSITIVE: 'FALSE_POSITIVE',
  TRUE_NEGATIVE: 'TRUE_NEGATIVE',
  FALSE_NEGATIVE: 'FALSE_NEGATIVE',
  ABSTAIN: 'ABSTAINED',
  ABSTAINED: 'ABSTAINED',
  REGRESSION: 'REGRESSION',
  IMPROVEMENT: 'IMPROVEMENT',
  UNCHANGED_CORRECT: 'UNCHANGED_CORRECT',
  UNCHANGED_INCORRECT: 'UNCHANGED_INCORRECT',
  MISSING: 'MISSING',
  ERROR: 'ERROR',
};

const first = (parameters: URLSearchParams, names: string[]): string | null => {
  for (const name of names) {
    const value = parameters.get(name)?.trim();
    if (value) return value;
  }
  return null;
};

const add = (
  target: URLSearchParams,
  preserved: Set<string>,
  source: URLSearchParams,
  sourceNames: string[],
  targetName: string,
) => {
  const value = first(source, sourceNames);
  if (!value) return;
  target.set(targetName, value);
  sourceNames.forEach(name => {
    if (source.has(name)) preserved.add(name);
  });
};

const targetUrl = (pathname: string, parameters: URLSearchParams): string => {
  const query = parameters.toString();
  return query ? `${pathname}?${query}` : pathname;
};

const routeId = (pathname: string): PushEvaluatorQualityLegacyRouteId | null => (
  (Object.entries(PATHS).find(([, path]) => path === pathname)?.[0]
    ?? null) as PushEvaluatorQualityLegacyRouteId | null
);

/**
 * Versioned, allow-list-only migration. Query values are never copied by
 * default; demo/SPC preferences and unknown parameters are intentionally lost.
 */
export const migratePushEvaluatorQualityLegacyRoute = (
  pathname: string,
  search: string,
): PushEvaluatorQualityRouteMigration | null => {
  const id = routeId(pathname);
  if (!id) return null;

  const source = new URLSearchParams(search);
  const target = new URLSearchParams();
  const preserved = new Set<string>();
  add(target, preserved, source, ['projectId', 'project'], 'projectId');
  add(target, preserved, source, ['windowDays', 'window', 'days'], 'windowDays');
  add(target, preserved, source, ['metric'], 'metric');
  const evaluator = first(source, ['evaluatorCode', 'evaluator']);
  const comparison = first(source, ['comparisonId', 'comparison']);
  let parity: PushEvaluatorQualityRouteParity = 'PARITY_READY';
  let targetPath: string | null;

  switch (id) {
    case 'health':
      if (evaluator) {
        preserved.add(source.has('evaluatorCode') ? 'evaluatorCode' : 'evaluator');
        targetPath = `${ROOT}/evaluators/${encodeURIComponent(evaluator)}`;
      } else {
        parity = 'DEPRECATED_ONLY';
        targetPath = null;
      }
      add(target, preserved, source, ['runScope'], 'runScope');
      add(target, preserved, source, ['operationalRunId', 'run'], 'operationalRunId');
      break;
    case 'dynamics':
      // The canonical Matrix/detail do not yet implement Dynamics' group/family
      // lanes and delta semantics. Keep the legacy route visible and never
      // claim query parity until that target contract exists.
      parity = 'HIDDEN_UNTIL_PARITY';
      targetPath = null;
      break;
    case 'efficiency':
      if (evaluator) {
        preserved.add(source.has('evaluatorCode') ? 'evaluatorCode' : 'evaluator');
        targetPath = `${ROOT}/evaluators/${encodeURIComponent(evaluator)}`;
      } else {
        targetPath = `${ROOT}/overview`;
      }
      break;
    case 'stability':
      if (evaluator && comparison) {
        preserved.add(source.has('evaluatorCode') ? 'evaluatorCode' : 'evaluator');
        preserved.add(source.has('comparisonId') ? 'comparisonId' : 'comparison');
        targetPath = `${ROOT}/evaluators/${encodeURIComponent(evaluator)}`
          + `/quality-comparisons/${encodeURIComponent(comparison)}`;
      } else {
        parity = 'HIDDEN_UNTIL_PARITY';
        targetPath = null;
      }
      break;
    case 'transitions':
      if (evaluator && comparison) {
        preserved.add(source.has('evaluatorCode') ? 'evaluatorCode' : 'evaluator');
        preserved.add(source.has('comparisonId') ? 'comparisonId' : 'comparison');
        targetPath = `${ROOT}/evaluators/${encodeURIComponent(evaluator)}`
          + `/quality-comparisons/${encodeURIComponent(comparison)}`;
        const transition = source.get('transition')?.trim().toUpperCase();
        const transformedTransition = transition
          ? LEGACY_TRANSITION_VALUES[transition]
          : null;
        if (transformedTransition) {
          target.set('transition', transformedTransition);
          preserved.add('transition');
        }
      } else {
        parity = 'DEPRECATED_ONLY';
        targetPath = null;
      }
      break;
  }

  const dropped = [...new Set([...source.keys()])]
    .filter(name => !preserved.has(name))
    .sort();
  if (targetPath) {
    target.set('migrationSource', id);
    target.set('routeSchemaVersion', PUSH_EVALUATOR_QUALITY_ROUTE_MANIFEST_VERSION);
    target.set(
      'migrationNotice',
      dropped.length > 0 ? 'UNSUPPORTED_PARAMETERS_DROPPED' : 'LEGACY_ROUTE_MIGRATED',
    );
  }
  return {
    schemaVersion: PUSH_EVALUATOR_QUALITY_ROUTE_MANIFEST_VERSION,
    routeId: id,
    sourcePath: pathname,
    parity,
    targetUrl: targetPath ? targetUrl(targetPath, target) : null,
    preservedParams: [...preserved].sort(),
    droppedParams: dropped,
    noticeCode: !targetPath
      ? 'PARITY_NOT_READY'
      : dropped.length > 0
        ? 'UNSUPPORTED_PARAMETERS_DROPPED'
        : 'LEGACY_ROUTE_MIGRATED',
  };
};

export interface PushEvaluatorQualityPreferenceMigration {
  schemaVersion: typeof PUSH_EVALUATOR_QUALITY_ROUTE_MANIFEST_VERSION;
  values: Record<string, string | number | boolean>;
  droppedKeys: string[];
}

export const migratePushEvaluatorQualityLegacyPreferences = (
  legacy: Record<string, unknown>,
): PushEvaluatorQualityPreferenceMigration => {
  // v2 only migrates preferences consumed by the canonical screens today.
  // Dynamics group/family preferences stay legacy-owned until their lanes
  // and API filters reach parity.
  const allowed = new Set(['windowDays', 'metric', 'changesOnly']);
  const values: Record<string, string | number | boolean> = {};
  const droppedKeys: string[] = [];
  Object.entries(legacy).forEach(([key, value]) => {
    if (allowed.has(key)
      && (typeof value === 'string'
        || typeof value === 'number'
        || typeof value === 'boolean')) {
      values[key] = value;
    } else {
      droppedKeys.push(key);
    }
  });
  return {
    schemaVersion: PUSH_EVALUATOR_QUALITY_ROUTE_MANIFEST_VERSION,
    values,
    droppedKeys: droppedKeys.sort(),
  };
};

export const emitPushEvaluatorQualityRouteTelemetry = (
  event: 'legacy-view' | 'redirect' | 'parity-blocked',
  migration: PushEvaluatorQualityRouteMigration,
) => {
  if (typeof window === 'undefined' || typeof CustomEvent === 'undefined') return;
  window.dispatchEvent(new CustomEvent('push-evaluator-quality-route-migration', {
    detail: {
      event,
      schemaVersion: migration.schemaVersion,
      routeId: migration.routeId,
      parity: migration.parity,
      droppedParams: migration.droppedParams,
    },
  }));
};
