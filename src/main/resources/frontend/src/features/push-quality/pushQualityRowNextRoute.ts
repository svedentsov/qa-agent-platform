export type PushQualityRowNextRouteMatch = {
  runId: string;
  rowId: string;
  rowEvaluationId?: string;
};

const NEXT_ROW_PATH = /^\/ai-agent-testing\/push-quality\/([^/]+)\/rows\/([^/]+)\/next(?:\/evaluations\/([^/]+))?$/;

export const buildPushQualityRowNextRoute = ({
  runId,
  rowId,
  rowEvaluationId,
}: PushQualityRowNextRouteMatch): string => {
  const base = `/ai-agent-testing/push-quality/${encodeURIComponent(runId)}`
    + `/rows/${encodeURIComponent(rowId)}/next`;
  return rowEvaluationId
    ? `${base}/evaluations/${encodeURIComponent(rowEvaluationId)}`
    : base;
};

export const buildPushQualityEvaluatorAnalysisRoute = (
  rowHref: string,
  evaluatorCode: string,
): string => {
  const url = new URL(rowHref, 'http://localhost');
  url.searchParams.set('evaluatorCode', evaluatorCode);
  url.hash = 'push-row-next-evidence';
  return `${url.pathname}${url.search}${url.hash}`;
};

export const matchPushQualityRowNextRoute = (
  pathname: string,
): PushQualityRowNextRouteMatch | null => {
  const match = pathname.match(NEXT_ROW_PATH);
  if (!match) return null;
  return {
    runId: decodeURIComponent(match[1]),
    rowId: decodeURIComponent(match[2]),
    rowEvaluationId: match[3] ? decodeURIComponent(match[3]) : undefined,
  };
};
