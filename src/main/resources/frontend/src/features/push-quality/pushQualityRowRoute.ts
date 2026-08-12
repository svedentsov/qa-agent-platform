export type PushQualityRowPageVersion = 'legacy' | 'v2';

export type PushQualityRowRouteMatch = {
  version: PushQualityRowPageVersion;
  runId: string;
  rowId: string;
  rowEvaluationId?: string;
};

const V2_ROW_PATH = /^\/ai-agent-testing\/push-quality\/([^/]+)\/rows\/([^/]+)\/v2(?:\/evaluations\/([^/]+))?$/;
const LEGACY_ROW_PATH = /^\/ai-agent-testing\/push-quality\/([^/]+)\/rows\/([^/]+)(?:\/evaluations\/([^/]+))?$/;

export const buildPushQualityRowRoute = ({
  version,
  runId,
  rowId,
  rowEvaluationId,
}: PushQualityRowRouteMatch): string => {
  const rowPath = `/ai-agent-testing/push-quality/${encodeURIComponent(runId)}`
    + `/rows/${encodeURIComponent(rowId)}`;
  const versionedPath = version === 'v2' ? `${rowPath}/v2` : rowPath;

  return rowEvaluationId === undefined
    ? versionedPath
    : `${versionedPath}/evaluations/${encodeURIComponent(rowEvaluationId)}`;
};

const toRouteMatch = (
  match: RegExpMatchArray,
  version: PushQualityRowPageVersion,
): PushQualityRowRouteMatch => ({
  version,
  runId: decodeURIComponent(match[1]),
  rowId: decodeURIComponent(match[2]),
  rowEvaluationId: match[3] ? decodeURIComponent(match[3]) : undefined,
});

export const matchPushQualityRowRoute = (
  pathname: string,
): PushQualityRowRouteMatch | null => {
  const v2Match = pathname.match(V2_ROW_PATH);
  if (v2Match) {
    return toRouteMatch(v2Match, 'v2');
  }

  const legacyMatch = pathname.match(LEGACY_ROW_PATH);
  return legacyMatch ? toRouteMatch(legacyMatch, 'legacy') : null;
};
