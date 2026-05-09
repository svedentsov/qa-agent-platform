import { api } from '../../../api';
import {
  AgentCatalogGroupDto,
  DraftGenerationCompareRequest,
  DraftGenerationCompareResponse,
  DraftGenerationRunRequest,
  DraftGenerationRunResponse,
  TestbenchBaselineDto,
  TestbenchCompareResponse,
  TestbenchRunCreateRequest,
  TestbenchRunDto,
  TestbenchRunSetCreateRequest,
  TestbenchRunSetResponse,
  TestbenchScenarioDto,
  TestbenchScenarioPackageDto,
  TestbenchScenarioVersionDto,
} from './types';

const BASE_URL = '/tms/draft-generation-runs';
const TESTBENCH_BASE_URL = '/agent-testbench';

export async function createDraftGenerationRun(data: DraftGenerationRunRequest): Promise<DraftGenerationRunResponse> {
  const response = await api.post<DraftGenerationRunResponse>(BASE_URL, data);
  return response.data;
}

export async function getDraftGenerationRun(runId: string): Promise<DraftGenerationRunResponse> {
  const response = await api.get<DraftGenerationRunResponse>(`${BASE_URL}/${runId}`);
  return response.data;
}

export async function getDraftGenerationRuns(params: {
  projectId?: string | null;
  agentName?: string;
  limit?: number;
}): Promise<DraftGenerationRunResponse[]> {
  const response = await api.get<DraftGenerationRunResponse[]>(BASE_URL, {
    params: {
      projectId: params.projectId || undefined,
      agentName: params.agentName,
      limit: params.limit,
    },
  });
  return response.data;
}

export async function retryDraftGenerationRun(runId: string): Promise<DraftGenerationRunResponse> {
  const response = await api.post<DraftGenerationRunResponse>(`${BASE_URL}/${runId}/retry`);
  return response.data;
}

export async function compareDraftGenerationRuns(
  data: DraftGenerationCompareRequest
): Promise<DraftGenerationCompareResponse> {
  const response = await api.post<DraftGenerationCompareResponse>(`${BASE_URL}/compare`, data);
  return response.data;
}

export async function getAgentTestbenchCatalog(activeAgentName: string): Promise<AgentCatalogGroupDto[]> {
  const response = await api.get<AgentCatalogGroupDto[]>(`${TESTBENCH_BASE_URL}/agents/catalog`, {
    params: { activeAgentName },
  });
  return response.data;
}

export async function getTestbenchScenarioPackages(agentName: string): Promise<TestbenchScenarioPackageDto[]> {
  const response = await api.get<TestbenchScenarioPackageDto[]>(`${TESTBENCH_BASE_URL}/scenario-packages`, {
    params: { agentName },
  });
  return response.data;
}

export async function getTestbenchScenarios(packageId: string, agentName: string): Promise<TestbenchScenarioDto[]> {
  const response = await api.get<TestbenchScenarioDto[]>(`${TESTBENCH_BASE_URL}/scenario-packages/${packageId}/scenarios`, {
    params: { agentName },
  });
  return response.data;
}

export async function getTestbenchScenarioVersions(scenarioId: string): Promise<TestbenchScenarioVersionDto[]> {
  const response = await api.get<TestbenchScenarioVersionDto[]>(`${TESTBENCH_BASE_URL}/scenarios/${scenarioId}/versions`);
  return response.data;
}

export async function getTestbenchScenarioVersion(versionId: string): Promise<TestbenchScenarioVersionDto> {
  const response = await api.get<TestbenchScenarioVersionDto>(`${TESTBENCH_BASE_URL}/scenario-versions/${versionId}`);
  return response.data;
}

export async function createTestbenchRun(data: TestbenchRunCreateRequest): Promise<TestbenchRunDto> {
  const response = await api.post<TestbenchRunDto>(`${TESTBENCH_BASE_URL}/runs`, data);
  return response.data;
}

export async function createTestbenchRunSet(data: TestbenchRunSetCreateRequest): Promise<TestbenchRunSetResponse> {
  const response = await api.post<TestbenchRunSetResponse>(`${TESTBENCH_BASE_URL}/run-sets`, data);
  return response.data;
}

export async function getTestbenchRun(runId: string): Promise<TestbenchRunDto> {
  const response = await api.get<TestbenchRunDto>(`${TESTBENCH_BASE_URL}/runs/${runId}`);
  return response.data;
}

export async function getTestbenchRuns(params: {
  agentName?: string;
  scenarioId?: string | null;
  limit?: number;
}): Promise<TestbenchRunDto[]> {
  const response = await api.get<TestbenchRunDto[]>(`${TESTBENCH_BASE_URL}/runs`, {
    params: {
      agentName: params.agentName,
      scenarioId: params.scenarioId || undefined,
      limit: params.limit,
    },
  });
  return response.data;
}

export async function compareTestbenchRuns(leftRunId: string, rightRunId: string): Promise<TestbenchCompareResponse> {
  const response = await api.post<TestbenchCompareResponse>(`${TESTBENCH_BASE_URL}/runs/compare`, {
    leftRunId,
    rightRunId,
  });
  return response.data;
}

export async function approveTestbenchBaseline(runId: string): Promise<TestbenchBaselineDto> {
  const response = await api.post<TestbenchBaselineDto>(`${TESTBENCH_BASE_URL}/baselines`, { runId });
  return response.data;
}

export async function getCurrentTestbenchBaseline(agentName: string, scenarioId: string): Promise<TestbenchBaselineDto> {
  const response = await api.get<TestbenchBaselineDto>(`${TESTBENCH_BASE_URL}/baselines/current`, {
    params: { agentName, scenarioId },
  });
  return response.data;
}
