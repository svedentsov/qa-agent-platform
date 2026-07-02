import { api } from '../../../api';
import { AgentExecution } from '../types';

const AGENTS_URL = '/tms/agents';

export const runAgentReview = async (testCaseId: string): Promise<AgentExecution> => {
  const response = await api.post<AgentExecution>(`${AGENTS_URL}/test-cases/${testCaseId}/review`);
  return response.data;
};

export const runAgentSimilar = async (
  testCaseId: string,
  minSimilarity = 0.7,
  maxResults = 10
): Promise<AgentExecution> => {
  const response = await api.post<AgentExecution>(
    `${AGENTS_URL}/test-cases/${testCaseId}/similar?minSimilarity=${minSimilarity}&maxResults=${maxResults}`
  );
  return response.data;
};

export const runAgentPriority = async (testCaseId: string): Promise<AgentExecution> => {
  const response = await api.post<AgentExecution>(`${AGENTS_URL}/test-cases/${testCaseId}/priority`);
  return response.data;
};

export const runAgentDependencies = async (
  testCaseId: string,
  relatedTestCaseIds: string[]
): Promise<AgentExecution> => {
  const response = await api.post<AgentExecution>(`${AGENTS_URL}/test-cases/${testCaseId}/dependencies`, relatedTestCaseIds);
  return response.data;
};

export const runAgentDuplicates = async (
  projectId: string,
  threshold = 0.85
): Promise<AgentExecution> => {
  const response = await api.post<AgentExecution>(
    `${AGENTS_URL}/projects/${projectId}/duplicates?threshold=${threshold}`
  );
  return response.data;
};

export const getAgentHistory = async (testCaseId: string): Promise<AgentExecution[]> => {
  const response = await api.get<AgentExecution[]>(`${AGENTS_URL}/test-cases/${testCaseId}/history`);
  return response.data;
};

export const enrichTestCases = async (testCaseIds: string[], projectId?: string): Promise<AgentExecution> => {
  const response = await api.post<AgentExecution>(`${AGENTS_URL}/test-cases/enrich`, {
    testCaseIds,
    projectId
  });
  return response.data;
};
