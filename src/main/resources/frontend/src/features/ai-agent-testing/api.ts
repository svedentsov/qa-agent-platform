import { api } from '../../api';
import {
  AIAgentTestingOverview,
  AIAgentTestingRunCompare,
  AIAgentTestingRunDetail,
  AIAgentTestingScenarioCatalog,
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

export async function compareAIAgentTestingRuns(
  leftRunId: string,
  rightRunId: string
): Promise<AIAgentTestingRunCompare> {
  const response = await api.get<AIAgentTestingRunCompare>('/ai-agent-testing/runs/compare', {
    params: { leftRunId, rightRunId },
  });
  return response.data;
}

export async function getAIAgentTestingScenarios(agentName?: string | null): Promise<AIAgentTestingScenarioCatalog> {
  const response = await api.get<AIAgentTestingScenarioCatalog>('/ai-agent-testing/scenarios', {
    params: { agentName: agentName || undefined },
  });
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
