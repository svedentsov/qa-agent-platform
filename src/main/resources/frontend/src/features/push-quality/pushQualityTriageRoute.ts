export type PushQualityTriageRouteMatch = {
  runId: string;
};

const TRIAGE_PATH =
  /^\/ai-agent-testing\/push-quality\/([^/]+)\/triage\/?$/;

export const buildPushQualityTriageRoute = (runId: string): string => (
  `/ai-agent-testing/push-quality/${encodeURIComponent(runId)}/triage`
);

export const matchPushQualityTriageRoute = (
  pathname: string,
): PushQualityTriageRouteMatch | null => {
  const match = pathname.match(TRIAGE_PATH);
  return match ? { runId: decodeURIComponent(match[1]) } : null;
};
