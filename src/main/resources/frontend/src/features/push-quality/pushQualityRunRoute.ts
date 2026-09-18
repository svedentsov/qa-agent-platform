export type PushQualityRunRouteMatch = {
  runId: string;
};

const LEGACY_RUN_PATH = /^\/ai-agent-testing\/push-quality\/([^/]+)$/;

const RESERVED_RUN_SEGMENTS = new Set([
  'audits',
  'annotation-batches',
  'datasets',
  'dictionaries',
  'dynamics',
  'calendar',
  'regressions',
  'efficiency',
  'stability',
  'transitions',
  'control-room',
  'investigation',
  'coverage',
  'check-matrix',
  'evaluators',
  'health',
  'operations',
  'overview',
  'personalization',
  'profiles',
  'references',
  'related-issues',
  'templates',
]);

const toRunRouteMatch = (encodedRunId: string): PushQualityRunRouteMatch | null => {
  const runId = decodeURIComponent(encodedRunId);
  return RESERVED_RUN_SEGMENTS.has(runId)
    ? null
    : {runId};
};

export const matchPushQualityRunRoute = (
  pathname: string,
): PushQualityRunRouteMatch | null => {
  const legacyMatch = pathname.match(LEGACY_RUN_PATH);
  return legacyMatch ? toRunRouteMatch(legacyMatch[1]) : null;
};
