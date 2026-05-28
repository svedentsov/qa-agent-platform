type QueryValue = string | number | boolean | null | undefined;

export const AI_TESTING_AGENT_PARAM = 'agent';

export function buildPath(path: string, params: Record<string, QueryValue> = {}): string {
  const search = new URLSearchParams();
  Object.entries(params).forEach(([key, value]) => {
    if (value === null || value === undefined || value === '') {
      return;
    }
    search.set(key, String(value));
  });
  const serialized = search.toString();
  return serialized ? `${path}?${serialized}` : path;
}

export function getScenariosPath(agentName?: string | null): string {
  return buildPath('/ai-agent-testing/scenarios', { [AI_TESTING_AGENT_PARAM]: agentName });
}

export function getScenarioBuilderPath(agentName?: string | null, draftId?: string | null): string {
  return buildPath('/ai-agent-testing/scenarios/new', {
    [AI_TESTING_AGENT_PARAM]: agentName,
    draftId,
  });
}

export function getScenarioDetailPath(scenarioId: string): string {
  return `/ai-agent-testing/scenarios/${encodeURIComponent(scenarioId)}`;
}

export function getRunDetailPath(runId: string): string {
  return `/ai-agent-testing/runs/${encodeURIComponent(runId)}`;
}

export function getRunDiagnosticsPath(runId: string): string {
  return `/ai-agent-testing/runs/${encodeURIComponent(runId)}/diagnostics`;
}

export function getComparePath(baselineRunId?: string | null, candidateRunId?: string | null): string {
  if (!baselineRunId || !candidateRunId || baselineRunId === candidateRunId) {
    return '';
  }
  return buildPath('/ai-agent-testing/compare', {
    leftRunId: baselineRunId,
    rightRunId: candidateRunId,
  });
}

export function getRunInspectorPath(runId: string): string {
  return buildPath('/agentops/run-inspector', { runId });
}

export function getRunEvidencePath(runId: string): string {
  return buildPath('/agentops/evidence-trace', { runId });
}

export function getRunLineagePath(runId: string): string {
  return buildPath('/agentops/run-lineage', { runId });
}

export function getFailureDiagnosticsPath(runId: string): string {
  return `/agentops/runs/${encodeURIComponent(runId)}/failure-diagnostics`;
}

export function getRunMonitoringPath(runId: string): string {
  return `/agentops/runs/${encodeURIComponent(runId)}/monitoring`;
}
