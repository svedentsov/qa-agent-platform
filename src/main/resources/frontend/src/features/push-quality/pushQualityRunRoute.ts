export type PushQualityRunPageVersion = 'legacy' | 'v2';

export type PushQualityRunRouteMatch = {
  version: PushQualityRunPageVersion;
  runId: string;
};

const PUSH_QUALITY_BASE_PATH = '/ai-agent-testing/push-quality';
const V2_RUN_PATH = /^\/ai-agent-testing\/push-quality\/([^/]+)\/v2$/;
const LEGACY_RUN_PATH = /^\/ai-agent-testing\/push-quality\/([^/]+)$/;

const RESERVED_RUN_SEGMENTS = new Set([
  'audits',
  'dictionaries',
  'evaluators',
  'operations',
  'overview',
  'personalization',
  'profiles',
  'references',
  'templates',
]);

export const buildPushQualityRunRoute = ({
  version,
  runId,
}: PushQualityRunRouteMatch): string => {
  const runPath = `${PUSH_QUALITY_BASE_PATH}/${encodeURIComponent(runId)}`;
  return version === 'v2' ? `${runPath}/v2` : runPath;
};

const toRunRouteMatch = (
  encodedRunId: string,
  version: PushQualityRunPageVersion,
): PushQualityRunRouteMatch | null => {
  const runId = decodeURIComponent(encodedRunId);
  return RESERVED_RUN_SEGMENTS.has(runId)
    ? null
    : {version, runId};
};

export const matchPushQualityRunRoute = (
  pathname: string,
): PushQualityRunRouteMatch | null => {
  const v2Match = pathname.match(V2_RUN_PATH);
  if (v2Match) {
    return toRunRouteMatch(v2Match[1], 'v2');
  }

  const legacyMatch = pathname.match(LEGACY_RUN_PATH);
  return legacyMatch ? toRunRouteMatch(legacyMatch[1], 'legacy') : null;
};
