export type PushQualityRowRouteMatch = {
  runId: string;
  rowId: string;
  rowEvaluationId?: string;
};

const LEGACY_ROW_PATH = /^\/ai-agent-testing\/push-quality\/([^/]+)\/rows\/([^/]+)(?:\/evaluations\/([^/]+))?$/;

const toRouteMatch = (
  match: RegExpMatchArray,
): PushQualityRowRouteMatch => ({
  runId: decodeURIComponent(match[1]),
  rowId: decodeURIComponent(match[2]),
  rowEvaluationId: match[3] ? decodeURIComponent(match[3]) : undefined,
});

export const matchPushQualityRowRoute = (
  pathname: string,
): PushQualityRowRouteMatch | null => {
  const legacyMatch = pathname.match(LEGACY_ROW_PATH);
  return legacyMatch ? toRouteMatch(legacyMatch) : null;
};
