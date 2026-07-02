import type {
    SkillBinding,
    SkillDetail,
    SkillImportPreview,
    SkillRunSnapshot,
    SkillSummary,
} from '../skillApiTypes';
import type {
    CreateSkillRequest,
    CreateSkillVersionRequest,
    UpdateAgentSkillBindingsRequest,
    UpdateSkillRequest,
} from '../skillApiTypes';

type ApiClient = <T>(endpoint: string, options?: RequestInit) => Promise<T>;
type ApiClientVoid = (endpoint: string, options?: RequestInit) => Promise<void>;
type HandleApi = <T>(apiCall: () => Promise<T>) => Promise<T>;

interface SkillApiDependencies {
    apiClient: ApiClient;
    apiClientVoid: ApiClientVoid;
    handleApi: HandleApi;
}

export const createSkillApi = ({apiClient, apiClientVoid, handleApi}: SkillApiDependencies) => ({
    getSkills: (params?: { status?: string; sourceType?: string; query?: string; limit?: number; offset?: number }) => {
        const queryParams = new URLSearchParams();
        if (params?.status) queryParams.append('status', params.status);
        if (params?.sourceType) queryParams.append('sourceType', params.sourceType);
        if (params?.query) queryParams.append('query', params.query);
        queryParams.append('limit', String(params?.limit ?? 100));
        queryParams.append('offset', String(params?.offset ?? 0));
        const query = queryParams.toString();
        return handleApi(() => apiClient<SkillSummary[]>(`/skills${query ? `?${query}` : ''}`));
    },
    getSkill: (skillId: string) =>
        handleApi(() => apiClient<SkillDetail>(`/skills/${skillId}`)),
    createSkill: (request: CreateSkillRequest) =>
        handleApi(() => apiClient<SkillDetail>('/skills', {
            method: 'POST',
            body: JSON.stringify(request)
        })),
    updateSkill: (skillId: string, request: UpdateSkillRequest) =>
        handleApi(() => apiClient<SkillDetail>(`/skills/${skillId}`, {
            method: 'PATCH',
            body: JSON.stringify(request)
        })),
    createSkillVersion: (skillId: string, request: CreateSkillVersionRequest) =>
        handleApi(() => apiClient<SkillDetail>(`/skills/${skillId}/versions`, {
            method: 'POST',
            body: JSON.stringify(request)
        })),
    archiveSkill: (skillId: string) =>
        handleApi(() => apiClientVoid(`/skills/${skillId}/archive`, {method: 'POST'})),
    previewSkillImport: (url: string) =>
        handleApi(() => apiClient<SkillImportPreview>('/skills/import/preview', {
            method: 'POST',
            body: JSON.stringify({url})
        })),
    commitSkillImport: (request: { previewToken: string; slug?: string; name?: string; description?: string }) =>
        handleApi(() => apiClient<SkillDetail>('/skills/import/commit', {
            method: 'POST',
            body: JSON.stringify(request)
        })),
    getCustomAgentSkillBindings: (agentId: string) =>
        handleApi(() => apiClient<SkillBinding[]>(`/custom-agents/${encodeURIComponent(agentId)}/skills`)),
    updateCustomAgentSkillBindings: (agentId: string, request: UpdateAgentSkillBindingsRequest) =>
        handleApi(() => apiClient<SkillBinding[]>(`/custom-agents/${encodeURIComponent(agentId)}/skills`, {
            method: 'PUT',
            body: JSON.stringify(request)
        })),
    getSkillRunSnapshots: (runId: string) =>
        handleApi(() => apiClient<SkillRunSnapshot[]>(`/skills/runs/${runId}/snapshots`)),
});
