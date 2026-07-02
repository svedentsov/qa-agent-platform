import type {
    AgentRuntimeJsonObject,
} from '../../../types';
import type {
    AgentDefinition,
    AgentResult,
    AgentStats,
    CategoryInfo,
} from '../types';
import type {
    CustomAgentRuntimeTestRequest,
    CustomAgentRuntimeTestResponse,
} from '../types/customAgentRuntimeTestTypes';

type ApiClient = <T>(endpoint: string, options?: RequestInit) => Promise<T>;
type HandleApi = <T>(apiCall: () => Promise<T>) => Promise<T>;

interface AgentRegistryApiDependencies {
    apiClient: ApiClient;
    handleApi: HandleApi;
}

export const createAgentRegistryApi = ({apiClient, handleApi}: AgentRegistryApiDependencies) => ({
    getAgents: (params?: { category?: string; level?: string; query?: string }) => {
        const queryParams = new URLSearchParams();
        if (params?.category) queryParams.append('category', params.category);
        if (params?.level) queryParams.append('level', params.level);
        if (params?.query) queryParams.append('query', params.query);
        const queryString = queryParams.toString();
        return handleApi(() => apiClient<AgentDefinition[]>(`/registry/agents${queryString ? `?${queryString}` : ''}`));
    },
    getAgent: (agentName: string) =>
        handleApi(() => apiClient<AgentDefinition>(`/registry/agents/${agentName}`)),
    getAgentCategories: () =>
        handleApi(() => apiClient<CategoryInfo[]>('/registry/agents/categories')),
    getAgentStats: () =>
        handleApi(() => apiClient<AgentStats>('/registry/agents/stats')),
    testAgent: (agentName: string, args: AgentRuntimeJsonObject) => handleApi(() => apiClient<AgentResult>(`/registry/agents/${agentName}/test`, {
        method: 'POST',
        body: JSON.stringify({arguments: args})
    })),
    testCustomAgent: (request: CustomAgentRuntimeTestRequest) => handleApi(() => apiClient<CustomAgentRuntimeTestResponse>('/custom-agents/test', {
        method: 'POST',
        body: JSON.stringify(request)
    })),
});
