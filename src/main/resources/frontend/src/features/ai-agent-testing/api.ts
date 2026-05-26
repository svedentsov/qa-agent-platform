import { api } from '../../api';
import {
  AIAgentTestingOverview,
  AIAgentTestingBaselineComparison,
  AIAgentTestingRunCompare,
  AIAgentTestingRunDetail,
  AIAgentTestingScenarioCatalog,
  AIAgentTestingScenarioDetail,
  BaselineComparisonQuery,
  BaselinePromotionResult,
  RuntimeDiagnosticsQuery,
  RuntimeDiagnosticsResponse,
  ScenarioApprovalChecklistDto,
  ScenarioRunLaunchResponse,
  TestbenchBaselineDto,
  TestbenchRunDto,
} from './types';

export async function getAIAgentTestingOverview(limit = 12): Promise<AIAgentTestingOverview> {
  const response = await api.get<AIAgentTestingOverview>('/ai-agent-testing/overview', {
    params: { limit },
  });
  return response.data;
}

export async function getAIAgentTestingRunDetail(runId: string): Promise<AIAgentTestingRunDetail> {
  const response = await api.get<AIAgentTestingRunDetail>(`/ai-agent-testing/runs/${runId}`);
  return response.data;
}

export async function getRuntimeDiagnostics(
  runId: string,
  query: RuntimeDiagnosticsQuery = {}
): Promise<RuntimeDiagnosticsResponse> {
  const response = await api.get<RuntimeDiagnosticsResponse>(
    `/agentops/runs/${encodeURIComponent(runId)}/runtime-diagnostics`,
    {
      params: {
        modelVersionId: query.modelVersionId,
        projectId: query.projectId,
        baselineRunId: query.baselineRunId,
        includeTracePayload: query.includeTracePayload,
        eventSource: query.eventSource,
        eventType: query.eventType,
        eventStatus: query.eventStatus,
        search: query.search,
        page: query.page,
        size: query.size,
        sort: query.sort,
      },
    }
  );
  return response.data;
}

export async function compareAIAgentTestingRuns(
  leftRunId: string,
  rightRunId: string
): Promise<AIAgentTestingRunCompare> {
  const response = await api.get<AIAgentTestingRunCompare>('/ai-agent-testing/runs/compare', {
    params: { leftRunId, rightRunId },
  });
  return response.data;
}

export async function getAIAgentTestingBaselineComparison(
  candidateRunId: string,
  query: BaselineComparisonQuery = {}
): Promise<AIAgentTestingBaselineComparison> {
  const response = await api.get<AIAgentTestingBaselineComparison>(
    `/agentops/runs/${encodeURIComponent(candidateRunId)}/baseline-comparison`,
    {
      params: {
        leftRunId: query.leftRunId,
        baselineRunId: query.baselineRunId,
        scenarioId: query.scenarioId,
        packageId: query.packageId,
        selectedMetric: query.selectedMetric,
        selectedAssertion: query.selectedAssertion,
      },
    }
  );
  return response.data;
}

export async function promoteAIAgentTestingCandidateBaseline(
  candidateRunId: string
): Promise<BaselinePromotionResult> {
  const response = await api.post<BaselinePromotionResult>(
    `/agentops/runs/${encodeURIComponent(candidateRunId)}/baseline-comparison/promote`
  );
  return response.data;
}

export async function getAIAgentTestingScenarios(agentName?: string | null): Promise<AIAgentTestingScenarioCatalog> {
  const response = await api.get<AIAgentTestingScenarioCatalog>('/ai-agent-testing/scenarios', {
    params: { agentName: agentName || undefined },
  });
  return response.data;
}

export async function getAIAgentTestingScenarioDetail(scenarioId: string): Promise<AIAgentTestingScenarioDetail> {
  const response = await api.get<AIAgentTestingScenarioDetail>(`/ai-agent-testing/scenarios/${scenarioId}/detail`);
  return response.data;
}

export async function launchAIAgentTestingScenario(scenarioId: string): Promise<ScenarioRunLaunchResponse> {
  const response = await api.post<ScenarioRunLaunchResponse>(`/ai-agent-testing/scenarios/${scenarioId}/runs`);
  return response.data;
}

export async function updateAIAgentTestingScenarioChecklistItem(
  scenarioId: string,
  itemCode: string,
  checked: boolean
): Promise<ScenarioApprovalChecklistDto> {
  const response = await api.patch<ScenarioApprovalChecklistDto>(
    `/ai-agent-testing/scenarios/${scenarioId}/approval-checklist/${encodeURIComponent(itemCode)}`,
    { checked }
  );
  return response.data;
}

export async function rerunAIAgentTestingRun(runId: string): Promise<TestbenchRunDto> {
  const response = await api.post<TestbenchRunDto>(`/ai-agent-testing/runs/${runId}/rerun`);
  return response.data;
}

export async function approveAIAgentTestingBaseline(runId: string): Promise<TestbenchBaselineDto> {
  const response = await api.post<TestbenchBaselineDto>(`/ai-agent-testing/runs/${runId}/baseline`);
  return response.data;
}
