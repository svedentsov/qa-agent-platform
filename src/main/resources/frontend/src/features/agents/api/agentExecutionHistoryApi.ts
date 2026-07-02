import type { AgentExecutionHistoryDto, AgentExecutionStats } from '../types';

type ApiClient = <T>(endpoint: string, options?: RequestInit) => Promise<T>;
type HandleApi = <T>(apiCall: () => Promise<T>) => Promise<T>;

interface AgentExecutionHistoryApiDependencies {
    apiClient: ApiClient;
    handleApi: HandleApi;
}

export const createAgentExecutionHistoryApi = ({apiClient, handleApi}: AgentExecutionHistoryApiDependencies) => ({
    getAgentExecutions: (params: { page?: number; size?: number } = {}) => {
        const queryParams = new URLSearchParams();
        queryParams.append('page', (params.page ?? 0).toString());
        queryParams.append('size', (params.size ?? 20).toString());
        return handleApi(() => apiClient<AgentExecutionHistoryDto[]>(`/agent-executions?${queryParams.toString()}`));
    },
    getAgentExecutionById: (id: string) =>
        handleApi(() => apiClient<AgentExecutionHistoryDto>(`/agent-executions/${id}`)),
    getAgentExecutionHistory: (agentName: string, limit: number = 50) =>
        handleApi(() => apiClient<AgentExecutionHistoryDto[]>(`/agent-executions/agent/${agentName}?limit=${limit}`)),
    getAgentExecutionStats: (agentName: string) =>
        handleApi(() => apiClient<AgentExecutionStats>(`/agent-executions/agent/${agentName}/stats`)),
    searchAgentExecutions: (query: string, limit: number = 20) =>
        handleApi(() => apiClient<AgentExecutionHistoryDto[]>(`/agent-executions/search?query=${encodeURIComponent(query)}&limit=${limit}`)),
    getPipelineExecutionSteps: (executionId: string) =>
        handleApi(() => apiClient<AgentExecutionHistoryDto[]>(`/agent-executions/pipeline/${executionId}`)),
    getExecutionsBetween: (start: string, end: string, limit: number = 100) =>
        handleApi(() => apiClient<AgentExecutionHistoryDto[]>(`/agent-executions/between?start=${encodeURIComponent(start)}&end=${encodeURIComponent(end)}&limit=${limit}`)),
    getAgentExecutionsByTestCase: (testCaseId: string, params: { page?: number; size?: number } = {}) => {
        const queryParams = new URLSearchParams();
        queryParams.append('page', (params.page ?? 0).toString());
        queryParams.append('size', (params.size ?? 20).toString());
        return handleApi(() => apiClient<AgentExecutionHistoryDto[]>(`/agent-executions/test-case/${testCaseId}?${queryParams.toString()}`));
    },
});
