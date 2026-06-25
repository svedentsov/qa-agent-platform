import {
    ChatSession,
    ServerMessageDto,
    UniversalStreamResponse,
    Message,
    ChatAgentMention,
    ChatInteractionMode,
    FileDto,
    Page,
    AgentDefinition,
    AgentResult,
    AiConsciousnessLogDto,
    AutonomousGoalDto,
    AiEmotionState,
    EmotionStateHistoryDto,
    PromptSummary,
    OllamaModel,
    OllamaModelDetails,
    KnowledgePage,
    KnowledgePageTreeNode,
    CreatePageTreeNodeRequest,
    MovePageTreeNodeRequest,
    UpdateFileMimeTypeRequest,
    UpdateFileSpaceRequest,
    UpdateKnowledgePageSpaceRequest,
    UpdateKnowledgePageTitleRequest,
    AgentExecutionHistoryDto,
    AgentExecutionStats,
    PipelineDefinition,
    PipelineExecution,
    PipelineStats,
    CustomPipeline,
    PipelineRunTemplate,
    ExecutionComparison,
    CategoryInfo,
    AgentStats,
    GenerateTestsFromFileRequest,
    GeneratedTestCaseResponse,
    SystemMetricsResponse,
    PromptUsage,
    ChatSkillMention,
    SkillSummary,
    SkillDetail,
    SkillFile,
    SkillImportPreview,
    SkillBinding,
    SkillRunSnapshot
} from './types';
import { useUserStore } from './state/useUserStore';

const API_BASE_URL = '/api/v1';
const AGENTOPS_PERMISSIONS_STORAGE_KEY = 'agentops.permissions';
const USER_PERMISSIONS_STORAGE_KEY = 'user.permissions';
const USER_ROLES_STORAGE_KEY = 'user.roles';
const PROJECT_SCOPE_STORAGE_KEY = 'identity.projectIds';
const TENANT_SCOPE_STORAGE_KEY = 'identity.tenantIds';

export type SystemSettingsMap = Record<string, string>;

type ApiRequestOptions = {
    params?: object;
    signal?: AbortSignal;
    headers?: HeadersInit;
    responseType?: 'json' | 'text' | 'blob' | string;
};

export interface IntegrationDto {
    id?: string;
    name: string;
    type: string;
    baseUrl: string;
    description: string;
    authMethod: string;
    username: string;
    token: string;
    syncFrequency: string;
    maxArtifacts: number;
    syncStartDate: string;
    customParams: string;
    accessRoles: string;
    isActive?: boolean;
}

export interface CustomAgentRuntimeTestMessage {
    role: 'user' | 'agent';
    text: string;
}

export interface CustomAgentRuntimeTestRequest {
    agentId?: string;
    name: string;
    description: string;
    prompt: string;
    guide: string;
    task: string;
    history: CustomAgentRuntimeTestMessage[];
    skills?: ChatSkillMention[];
    skillIds?: string[];
    modelName?: string;
}

export interface CustomAgentRuntimeTestResponse {
    answer: string;
    renderedPrompt: string;
    promptTokens: number;
    completionTokens: number;
    totalTokens: number;
    durationMs: number;
    modelName?: string | null;
    createdAt: string;
    skillsUsed?: ChatSkillMention[];
    runId?: string;
    skillRunSnapshots?: SkillRunSnapshot[];
}

export interface CreateSkillRequest {
    slug?: string;
    name: string;
    description?: string;
    skillMd: string;
    files?: Array<Pick<SkillFile, 'path' | 'mimeType' | 'contentText'> & { executable?: boolean }>;
}

export interface UpdateSkillRequest {
    name?: string;
    description?: string;
    status?: string;
    visibility?: string;
}

export interface CreateSkillVersionRequest {
    skillMd: string;
    files?: Array<Pick<SkillFile, 'path' | 'mimeType' | 'contentText'> & { executable?: boolean }>;
    summary?: string;
}

export interface UpdateAgentSkillBindingsRequest {
    skills: Array<{
        skillId: string;
        enabled?: boolean;
        pinnedVersionId?: string | null;
    }>;
}

class ApiError extends Error {
    constructor(public status: number, public responseBody: any, message?: string) {
        super(message || `Ошибка API: ${status}`);
        this.name = 'ApiError';
    }
}

function apiErrorMessage(responseBody: any, fallback: string): string {
    const candidates = [
        responseBody?.detail,
        responseBody?.message,
        responseBody?.error,
        responseBody?.title,
    ];
    for (const candidate of candidates) {
        if (typeof candidate === 'string' && candidate.trim()) {
            return candidate.trim();
        }
    }
    return fallback;
}

function splitIdentityValues(value?: string | string[] | null): string[] {
    if (Array.isArray(value)) {
        return value.flatMap((item) => splitIdentityValues(item));
    }
    if (!value) {
        return [];
    }
    return value
        .split(/[,;\s]+/)
        .map((item) => item.trim())
        .filter(Boolean);
}

function readStoredList(key: string): string[] {
    if (typeof window === 'undefined') {
        return [];
    }
    return splitIdentityValues(window.localStorage.getItem(key));
}

export function buildIdentityHeaders(endpoint: string): Record<string, string> {
    const user = useUserStore.getState().user;
    const headers: Record<string, string> = {};
    if (user) {
        headers['X-User-Id'] = user.id;
        headers['X-User-Name'] = user.email || user.name || user.id;
    }

    const roles = splitIdentityValues(user?.roles).concat(readStoredList(USER_ROLES_STORAGE_KEY));
    if (roles.length > 0) {
        headers['X-User-Roles'] = Array.from(new Set(roles)).join(',');
    }

    const permissions = splitIdentityValues(user?.permissions).concat(readStoredList(USER_PERMISSIONS_STORAGE_KEY));
    if (permissions.length > 0) {
        headers['X-User-Permissions'] = Array.from(new Set(permissions)).join(',');
    }

    const agentOpsPermissions = endpoint.startsWith('/agentops')
        ? readStoredList(AGENTOPS_PERMISSIONS_STORAGE_KEY)
        : [];
    if (agentOpsPermissions.length > 0) {
        headers['X-AgentOps-Permissions'] = Array.from(new Set(agentOpsPermissions)).join(',');
    }

    const projectIds = readStoredList(PROJECT_SCOPE_STORAGE_KEY);
    if (projectIds.length > 0) {
        headers['X-Project-Ids'] = Array.from(new Set(projectIds)).join(',');
    }

    const tenantIds = readStoredList(TENANT_SCOPE_STORAGE_KEY);
    if (tenantIds.length > 0) {
        headers['X-Tenant-Ids'] = Array.from(new Set(tenantIds)).join(',');
    }

    return headers;
}

async function baseApiClient(endpoint: string, options?: RequestInit): Promise<Response> {
    const response = await fetch(`${API_BASE_URL}${endpoint}`, {
        ...options,
        headers: {
            'Content-Type': 'application/json',
            'Accept': 'application/json',
            ...buildIdentityHeaders(endpoint),
            ...options?.headers,
        },
    });

    if (!response.ok) {
        const errorBody = await response.text();
        let errorJson: any;
        try {
            errorJson = JSON.parse(errorBody);
        } catch {
            errorJson = {message: errorBody};
        }
        throw new ApiError(response.status, errorJson, apiErrorMessage(errorJson, `Ошибка HTTP при запросе ${endpoint}`));
    }
    return response;
}

async function apiClient<T>(endpoint: string, options?: RequestInit): Promise<T> {
    const response = await baseApiClient(endpoint, options);
    if (response.status === 204) return undefined as T;
    return response.json();
}

async function apiClientVoid(endpoint: string, options?: RequestInit): Promise<void> {
    await baseApiClient(endpoint, options);
}

async function apiClientText(endpoint: string, options?: RequestInit): Promise<string> {
    const response = await fetch(`${API_BASE_URL}${endpoint}`, {
        ...options,
        headers: {
            'Accept': 'text/plain',
            ...buildIdentityHeaders(endpoint),
            ...options?.headers,
        },
    });
    if (!response.ok) {
        const errorBody = await response.text();
        throw new ApiError(response.status, {message: errorBody}, `Ошибка HTTP при запросе ${endpoint}`);
    }
    return response.text();
}

async function apiClientMultipart<T>(endpoint: string, formData: FormData): Promise<T> {
    const response = await fetch(`${API_BASE_URL}${endpoint}`, {
        method: 'POST',
        headers: {
            'Accept': 'application/json',
            ...buildIdentityHeaders(endpoint),
        },
        body: formData,
    });
    if (!response.ok) {
        const errorBody = await response.json();
        throw new ApiError(response.status, errorBody, `Ошибка HTTP при запросе ${endpoint}`);
    }
    return response.json();
}

async function handleApi<T>(apiCall: () => Promise<T>): Promise<T> {
    try {
        return await apiCall();
    } catch (error) {
        if (error instanceof ApiError) throw error;
        // Пробрасываем AbortError без изменений
        if (error instanceof DOMException && error.name === 'AbortError') {
            throw error;
        }
        throw new ApiError(503, {message: (error as Error).message}, 'Ошибка сети или запроса');
    }
}

export function parseSSEEvent(eventText: string): UniversalStreamResponse | null {
    const dataLines: string[] = [];

    for (const line of eventText.split(/\r?\n/)) {
        if (!line || line.startsWith(':')) continue;

        const separatorIndex = line.indexOf(':');
        const field = separatorIndex === -1 ? line : line.slice(0, separatorIndex);
        let value = separatorIndex === -1 ? '' : line.slice(separatorIndex + 1);
        if (value.startsWith(' ')) {
            value = value.slice(1);
        }

        if (field === 'data') {
            dataLines.push(value);
        }
    }

    if (dataLines.length === 0) return null;

    const jsonData = dataLines.join('\n').trim();
    if (!jsonData || jsonData === '[DONE]') return null;

    return JSON.parse(jsonData) as UniversalStreamResponse;
}

// Надежный парсер для SSE (Server-Sent Events)
async function* processSSEResponse(response: Response): AsyncGenerator<UniversalStreamResponse, void, undefined> {
    if (!response.ok) {
        const errorBody = await response.text();
        let errorJson: any;
        try {
            errorJson = JSON.parse(errorBody);
        } catch {
            errorJson = { message: errorBody };
        }
        const message = apiErrorMessage(errorJson, `Ошибка SSE-потока: HTTP ${response.status}`);
        throw new ApiError(response.status, errorJson, message);
    }

    const contentType = response.headers.get('content-type') || '';
    if (!contentType.toLowerCase().includes('text/event-stream')) {
        const body = await response.text();
        throw new ApiError(
            response.status || 502,
            { message: body },
            `Ожидался SSE-поток, но сервер вернул ${contentType || 'ответ без Content-Type'}`
        );
    }

    if (!response.body) throw new Error('Отсутствует тело потока');

    const reader = response.body.getReader();
    const decoder = new TextDecoder();
    let buffer = '';

    try {
        while (true) {
            const {value, done} = await reader.read();
            if (done) break;

            buffer += decoder.decode(value, {stream: true});

            const events = buffer.split(/\r?\n\r?\n/);
            buffer = events.pop() || '';

            for (const eventText of events) {
                try {
                    const event = parseSSEEvent(eventText);
                    if (event) yield event;
                } catch (e) {
                    console.error('Не удалось разобрать событие SSE:', eventText, e);
                }
            }
        }

        const trailingText = decoder.decode();
        if (trailingText) {
            buffer += trailingText;
        }
        if (buffer.trim()) {
            try {
                const event = parseSSEEvent(buffer);
                if (event) yield event;
            } catch (e) {
                console.error('Не удалось разобрать финальное событие SSE:', buffer, e);
            }
        }
    } finally {
        reader.releaseLock();
    }
}

export const api = {
    // Generic HTTP methods for use by other modules
    get: async <T = any>(endpoint: string, options?: ApiRequestOptions): Promise<{ data: T }> => {
        let url = endpoint;
        if (options?.params) {
            const queryParams = new URLSearchParams();
            Object.entries(options.params).forEach(([key, value]) => {
                if (value !== undefined && value !== null) {
                    queryParams.append(key, String(value));
                }
            });
            const queryString = queryParams.toString();
            if (queryString) {
                url = `${endpoint}?${queryString}`;
            }
        }
        const response = await handleApi(() => apiClient<T>(url, { signal: options?.signal }));
        return { data: response };
    },
    post: async <T = any>(endpoint: string, data?: any, options?: ApiRequestOptions): Promise<{ data: T }> => {
        const response = await handleApi(() => apiClient<T>(endpoint, {
            method: 'POST',
            body: data !== undefined ? JSON.stringify(data) : undefined,
            signal: options?.signal,
            headers: options?.headers
        }));
        return { data: response };
    },
    put: async <T = any>(endpoint: string, data?: any, options?: ApiRequestOptions): Promise<{ data: T }> => {
        const response = await handleApi(() => apiClient<T>(endpoint, {
            method: 'PUT',
            body: data !== undefined ? JSON.stringify(data) : undefined,
            signal: options?.signal,
            headers: options?.headers
        }));
        return { data: response };
    },
    delete: async <T = any>(endpoint: string, options?: ApiRequestOptions): Promise<{ data: T }> => {
        const response = await handleApi(() => apiClient<T>(endpoint, {
            method: 'DELETE',
            signal: options?.signal,
            headers: options?.headers
        }));
        return { data: response };
    },
    patch: async <T = any>(endpoint: string, data?: any, options?: ApiRequestOptions): Promise<{ data: T }> => {
        const response = await handleApi(() => apiClient<T>(endpoint, {
            method: 'PATCH',
            body: data !== undefined ? JSON.stringify(data) : undefined,
            signal: options?.signal,
            headers: options?.headers
        }));
        return { data: response };
    },

    getChatSessions: (query?: string) => {
        const endpoint = query ? `/chats?query=${encodeURIComponent(query)}` : '/chats';
        return handleApi(() => apiClient<ChatSession[]>(endpoint));
    },
    createNewChat: () => handleApi(() => apiClient<ChatSession>('/chats', {method: 'POST'})),
    updateChatName: (params: { sessionId: string; newName: string }) => handleApi(() => apiClientVoid(`/chats/${params.sessionId}`, {
        method: 'PUT',
        body: JSON.stringify({newName: params.newName})
    })),
    fetchMessages: (sessionId: string): Promise<ServerMessageDto[]> => handleApi(() => apiClient<ServerMessageDto[]>(`/chats/${sessionId}/messages`)),
    deleteChatSession: (sessionId: string) => handleApi(() => apiClientVoid(`/chats/${sessionId}`, {method: 'DELETE'})),
    updateMessage: (params: { messageId: string; newContent: string }) => handleApi(() => apiClientVoid(`/messages/${params.messageId}`, {
        method: 'PUT',
        body: JSON.stringify({newContent: params.newContent})
    })),
    deleteMessage: (messageId: string) => handleApi(() => apiClientVoid(`/messages/${messageId}`, {method: 'DELETE'})),
    sendFeedback: (params: { requestId: string; isHelpful: boolean }) => handleApi(() => apiClientVoid('/feedback', {
        method: 'POST',
        body: JSON.stringify({requestId: params.requestId, isHelpful: params.isHelpful})
    })),
    setActiveBranch: (params: { sessionId: string; parentId: string; childId: string }) => handleApi(() => apiClientVoid(`/chats/${params.sessionId}/active-branch`, {
        method: 'PUT',
        body: JSON.stringify({parentMessageId: params.parentId, activeChildId: params.childId})
    })),
    reorderChats: (sessionIds: string[]) => handleApi(() => apiClientVoid('/chats/reorder', {
        method: 'PUT',
        body: JSON.stringify(sessionIds)
    })),

    getFiles: (params: { page: number; size: number; sort: string; direction: string; query: string }) => {
        const queryParams = new URLSearchParams({
            page: params.page.toString(),
            size: params.size.toString(),
            sort: params.sort,
            direction: params.direction,
            query: params.query
        });
        return handleApi(() => apiClient<Page<FileDto>>(`/files?${queryParams.toString()}`));
    },
    uploadFile: (file: File, spaceId?: string | null) => {
        const formData = new FormData();
        formData.append('file', file);
        const query = spaceId ? `?spaceId=${encodeURIComponent(spaceId)}` : '';
        return handleApi(() => apiClientMultipart<FileDto>(`/files${query}`, formData));
    },
    deleteFiles: (fileIds: string[]) => handleApi(() => apiClientVoid(`/files`, {
        method: 'DELETE',
        body: JSON.stringify(fileIds)
    })),
    getFileContent: (fileId: string) => handleApi(() => apiClientText(`/files/${fileId}/content`)),
    updateFileContent: (fileId: string, content: string) => handleApi(() => apiClient<FileDto>(`/files/${fileId}/content`, {
        method: 'PUT',
        body: content,
        headers: { 'Content-Type': 'text/plain' }
    })),
    updateFileSpace: (fileId: string, data: UpdateFileSpaceRequest) => handleApi(() => apiClient<FileDto>(`/files/${fileId}/space`, {
        method: 'PATCH',
        body: JSON.stringify(data)
    })),
    updateFileMimeType: (fileId: string, data: UpdateFileMimeTypeRequest) => handleApi(() => apiClient<FileDto>(`/files/${fileId}/mime-type`, {
        method: 'PATCH',
        body: JSON.stringify(data)
    })),
    reindexFile: (fileId: string) => handleApi(() => apiClientVoid(`/files/${fileId}/reindex`, { method: 'POST' })),
        generateTestsFromFile: (fileId: string, request: GenerateTestsFromFileRequest) => handleApi(() =>
        apiClient<GeneratedTestCaseResponse>(`/files/${fileId}/generate-tests`, {
            method: 'POST',
            body: JSON.stringify(request)
        })
    ),
    linkFileToProject: (fileId: string, projectId: string | null) => handleApi(() =>
        apiClient<FileDto>(`/files/${fileId}/project`, {
            method: 'PUT',
            body: projectId ? JSON.stringify(projectId) : null
        })
    ),
    unlinkFileFromProject: (fileId: string) => handleApi(() =>
        apiClient<FileDto>(`/files/${fileId}/project`, {
            method: 'PUT',
            body: JSON.stringify(null)
        })
    ),
    getFilesByProject: (projectId: string) => handleApi(() =>
        apiClient<FileDto[]>(`/files/by-project/${projectId}`)
    ),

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
    testAgent: (agentName: string, args: Record<string, any>) => handleApi(() => apiClient<AgentResult>(`/registry/agents/${agentName}/test`, {
        method: 'POST',
        body: JSON.stringify({ arguments: args })
    })),
    testCustomAgent: (request: CustomAgentRuntimeTestRequest) => handleApi(() => apiClient<CustomAgentRuntimeTestResponse>('/custom-agents/test', {
        method: 'POST',
        body: JSON.stringify(request)
    })),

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
        handleApi(() => apiClientVoid(`/skills/${skillId}/archive`, { method: 'POST' })),
    previewSkillImport: (url: string) =>
        handleApi(() => apiClient<SkillImportPreview>('/skills/import/preview', {
            method: 'POST',
            body: JSON.stringify({ url })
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

    getEmotionState: () => handleApi(() => apiClient<AiEmotionState>('/monitor/emotion-state')),
    getEmotionStateHistory: () => handleApi(() => apiClient<EmotionStateHistoryDto[]>('/monitor/emotion-state-history')),
    getConsciousnessLog: () => handleApi(() => apiClient<AiConsciousnessLogDto[]>('/monitor/consciousness-log')),
    getAutonomousGoals: () => handleApi(() => apiClient<AutonomousGoalDto[]>('/monitor/autonomous-goals')),
    seedMonitorData: () => handleApi(() => apiClientVoid('/debug/seed-monitor-data', {method: 'POST'})),
    runSimulation: (hypotheticalGoal: string) => handleApi(() => apiClient<AgentResult>(`/cognitive-engine/simulate`, {
        method: 'POST',
        body: JSON.stringify({hypotheticalGoal})
    })),

    // System Prompts API (шаблоны из .ftl файлов)
    getPromptsList: () => handleApi(() => apiClient<PromptSummary[]>('/system-prompts')),
    getPromptContent: (name: string) => handleApi(() => apiClientText(`/system-prompts/${name}`)),
    savePrompt: (name: string, content: string) => handleApi(() => apiClientVoid(`/system-prompts/${name}`, {
        method: 'PUT',
        body: JSON.stringify({content})
    })),
    resetPrompt: (name: string) => handleApi(() => apiClientVoid(`/system-prompts/${name}`, {method: 'DELETE'})),

    getModels: () => handleApi(() => apiClient<OllamaModel[]>('/models')),
    getModelDetails: (name: string) => handleApi(() => apiClient<OllamaModelDetails>(`/models/${name}`)),
    deleteModel: (name: string) => handleApi(() => apiClientVoid(`/models/${name}`, {method: 'DELETE'})),
    pullModel: (name: string) => handleApi(() => apiClient<{ taskId: string }>('/models/pull', {
        method: 'POST',
        body: JSON.stringify({name})
    })),
    cancelPullTask: (taskId: string) => handleApi(() => apiClientVoid(`/models/tasks/${taskId}`, {method: 'DELETE'})),

    getSystemSettings: () => handleApi(() => apiClient<SystemSettingsMap>('/settings')),
    updateSystemSetting: (key: string, value: string) => handleApi(() => apiClientVoid('/settings', {
        method: 'PUT',
        body: JSON.stringify({key, value})
    })),
    clearSemanticCache: () => handleApi(() => apiClientVoid('/rag/cache', {method: 'DELETE'})),
    triggerIndexOptimization: () => handleApi(() => apiClientVoid('/optimizers/index/run', {method: 'POST'})),
    factoryResetSettings: () => handleApi(() => apiClientVoid('/settings/reset', {method: 'POST'})),
    checkLlmHealth: () => handleApi(() => apiClientVoid('/settings/test-llm', {method: 'POST'})),
    checkDatabaseHealth: async () => {
        const response = await fetch('/actuator/health');
        if (!response.ok) throw new Error('Health check failed endpoint unreachable');
        const data = await response.json();
        if (data.status !== 'UP') throw new Error(`System status is ${data.status}`);
        return {status: 'UP', details: data.components};
    },

    getIntegrations: () => handleApi(() => apiClient<IntegrationDto[]>('/integrations-config')),
    getIntegrationById: (id: string) => handleApi(() => apiClient<IntegrationDto>(`/integrations-config/${id}`)),
    saveIntegration: (data: IntegrationDto) => handleApi(() => apiClient<IntegrationDto>('/integrations-config', {
        method: 'POST',
        body: JSON.stringify(data)
    })),
    deleteIntegration: (id: string) => handleApi(() => apiClientVoid(`/integrations-config/${id}`, {method: 'DELETE'})),
    checkIntegrationConnection: (data: IntegrationDto) => handleApi(() => apiClientVoid('/integrations-config/check', {
        method: 'POST',
        body: JSON.stringify(data)
    })),

    triggerConfluenceSync: (spaceKey: string, integrationId?: string) =>
        handleApi(() => apiClientVoid(`/crawlers/confluence/spaces/${spaceKey}/index${integrationId ? `?integrationId=${integrationId}` : ''}`, {method: 'POST'})),

    getKnowledgePages: () => handleApi(() => apiClient<KnowledgePage[]>('/knowledge-base')),
    getKnowledgePageById: (id: string) => handleApi(() => apiClient<KnowledgePage>(`/knowledge-base/${id}`)),
    saveKnowledgePage: (data: KnowledgePage) => handleApi(() => apiClient<KnowledgePage>('/knowledge-base', {
        method: 'POST',
        body: JSON.stringify(data)
    })),
    updateKnowledgePage: (id: string, data: KnowledgePage) => handleApi(() => apiClient<KnowledgePage>(`/knowledge-base/${id}`, {
        method: 'PUT',
        body: JSON.stringify(data)
    })),
    updateKnowledgePageTitle: (id: string, data: UpdateKnowledgePageTitleRequest) => handleApi(() => apiClient<KnowledgePage>(`/knowledge-base/${id}/title`, {
        method: 'PATCH',
        body: JSON.stringify(data)
    })),
    updateKnowledgePageSpace: (id: string, data: UpdateKnowledgePageSpaceRequest) => handleApi(() => apiClient<KnowledgePage>(`/knowledge-base/${id}/space`, {
        method: 'PATCH',
        body: JSON.stringify(data)
    })),
    deleteKnowledgePage: (id: string) => handleApi(() => apiClientVoid(`/knowledge-base/${id}`, {method: 'DELETE'})),
    reindexKnowledgePages: (ids: string[]) => handleApi(() => apiClient<KnowledgePage[]>('/knowledge-base/reindex', {
        method: 'POST',
        body: JSON.stringify(ids)
    })),
    getKnowledgePageTree: (spaceId?: string | null) => {
        const query = spaceId ? `?spaceId=${encodeURIComponent(spaceId)}` : '';
        return handleApi(() => apiClient<KnowledgePageTreeNode[]>(`/knowledge/page-tree${query}`));
    },
    createKnowledgePageTreeNode: (data: CreatePageTreeNodeRequest) => handleApi(() => apiClient<KnowledgePageTreeNode>('/knowledge/page-tree', {
        method: 'POST',
        body: JSON.stringify(data)
    })),
    moveKnowledgePageTreeNode: (id: string, data: MovePageTreeNodeRequest) => handleApi(() => apiClientVoid(`/knowledge/page-tree/${id}/move`, {
        method: 'PUT',
        body: JSON.stringify(data)
    })),
    reorderKnowledgePageTree: (nodeIds: string[]) => handleApi(() => apiClientVoid('/knowledge/page-tree/reorder', {
        method: 'PUT',
        body: JSON.stringify({nodeIds})
    })),

    trackTaskStream: async function* (taskId: string): AsyncGenerator<UniversalStreamResponse, void, undefined> {
        const endpoint = `/models/tasks/${taskId}/stream`;
        const response = await fetch(`${API_BASE_URL}/models/tasks/${taskId}/stream`, {
            headers: {
                'Accept': 'text/event-stream',
                ...buildIdentityHeaders(endpoint),
            },
        });
        yield* processSSEResponse(response);
    },

    // Agent Execution History API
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

    // Pipelines API
    getPipelines: () =>
        handleApi(() => apiClient<PipelineDefinition[]>('/pipelines')),
    getPipelineByName: (name: string) =>
        handleApi(() => apiClient<PipelineDefinition>(`/pipelines/${name}`)),
    runPipeline: (name: string, args: Record<string, any>) =>
        handleApi(() => apiClient<AgentResult>(`/pipelines/${name}/run`, {
            method: 'POST',
            body: JSON.stringify(args)
        })),
    getPipelineExecutions: (pipelineName: string, page: number = 0, size: number = 20) =>
        handleApi(() => apiClient<PipelineExecution[]>(`/pipelines/${pipelineName}/executions?page=${page}&size=${size}`)),
    getPipelineStats: (pipelineName: string) =>
        handleApi(() => apiClient<PipelineStats>(`/pipelines/${pipelineName}/stats`)),
    getRecentPipelineExecutions: (limit: number = 50) =>
        handleApi(() => apiClient<PipelineExecution[]>(`/pipelines/executions/recent?limit=${limit}`)),
    getPipelineExecutionById: (executionId: string) =>
        handleApi(() => apiClient<PipelineExecution>(`/pipelines/executions/${executionId}`)),
    getPipelineExecutionsByStatus: (status: string, limit: number = 50) =>
        handleApi(() => apiClient<PipelineExecution[]>(`/pipelines/executions/by-status/${status}?limit=${limit}`)),

    // Custom Pipelines API (Builder)
    getCustomPipelines: (page: number = 0, size: number = 20) =>
        handleApi(() => apiClient<CustomPipeline[]>(`/pipelines/custom?page=${page}&size=${size}`)),
    getPipelineTemplates: () =>
        handleApi(() => apiClient<CustomPipeline[]>('/pipelines/custom/templates')),
    getCustomPipelineById: (id: string) =>
        handleApi(() => apiClient<CustomPipeline>(`/pipelines/custom/${id}`)),
    getCustomPipelineByName: (name: string) =>
        handleApi(() => apiClient<CustomPipeline>(`/pipelines/custom/by-name/${name}`)),
    createCustomPipeline: (pipeline: Partial<CustomPipeline>) =>
        handleApi(() => apiClient<CustomPipeline>('/pipelines/custom', {
            method: 'POST',
            body: JSON.stringify(pipeline)
        })),
    updateCustomPipeline: (id: string, pipeline: Partial<CustomPipeline>) =>
        handleApi(() => apiClient<CustomPipeline>(`/pipelines/custom/${id}`, {
            method: 'PUT',
            body: JSON.stringify(pipeline)
        })),
    deleteCustomPipeline: (id: string) =>
        handleApi(() => apiClientVoid(`/pipelines/custom/${id}`, { method: 'DELETE' })),
    createFromTemplate: (templateId: string, name: string, createdBy?: string) =>
        handleApi(() => apiClient<CustomPipeline>(`/pipelines/custom/from-template/${templateId}`, {
            method: 'POST',
            body: JSON.stringify({ name, createdBy })
        })),

    // Pipeline Run Templates API
    getPipelineRunTemplates: (pipelineName: string) =>
        handleApi(() => apiClient<PipelineRunTemplate[]>(`/pipelines/${pipelineName}/templates`)),
    getDefaultRunTemplate: (pipelineName: string) =>
        handleApi(() => apiClient<PipelineRunTemplate>(`/pipelines/${pipelineName}/templates/default`)),
    getRunTemplateByName: (pipelineName: string, templateName: string) =>
        handleApi(() => apiClient<PipelineRunTemplate>(`/pipelines/${pipelineName}/templates/${templateName}`)),
    getRunTemplateById: (id: string) =>
        handleApi(() => apiClient<PipelineRunTemplate>(`/pipelines/templates/${id}`)),
    createRunTemplate: (pipelineName: string, template: Partial<PipelineRunTemplate>) =>
        handleApi(() => apiClient<PipelineRunTemplate>(`/pipelines/${pipelineName}/templates`, {
            method: 'POST',
            body: JSON.stringify(template)
        })),
    updateRunTemplate: (id: string, template: Partial<PipelineRunTemplate>) =>
        handleApi(() => apiClient<PipelineRunTemplate>(`/pipelines/templates/${id}`, {
            method: 'PUT',
            body: JSON.stringify(template)
        })),
    deleteRunTemplate: (id: string) =>
        handleApi(() => apiClientVoid(`/pipelines/templates/${id}`, { method: 'DELETE' })),
    compareExecutions: (execution1Id: string, execution2Id: string) =>
        handleApi(() => apiClient<ExecutionComparison>(`/pipelines/executions/compare?execution1Id=${execution1Id}&execution2Id=${execution2Id}`)),

    // System Metrics API
    getSystemMetrics: () =>
        handleApi(() => apiClient<SystemMetricsResponse>('/system/metrics'))
};

// Named export for generateTestsFromFile (used by GenerateTestsModal)
export const generateTestsFromFile = api.generateTestsFromFile;

export async function* streamChatResponse(
    query: string,
    sessionId: string,
    signal: AbortSignal,
    history: Message[],
    fileIds?: string[],
    knowledgePageIds?: string[],
    parentMessageId?: string,
    promptUsages?: PromptUsage[],
    modelName?: string,
    mode?: ChatInteractionMode,
    agentMentions?: ChatAgentMention[]
): AsyncGenerator<UniversalStreamResponse, void, undefined> {
    const historyDto = history
        .filter(m => m.text && m.text.trim().length > 0)
        .map(m => ({type: m.type.toUpperCase(), content: m.text}));

    const identityHeaders = buildIdentityHeaders('/orchestrator/ask-stream');
    const body = {
        query,
        sessionId,
        history: historyDto,
        fileIds,
        knowledgePageIds,
        parentMessageId,
        promptUsages,
        modelName: modelName || undefined,
        mode: mode || undefined,
        agentMentions: agentMentions && agentMentions.length > 0 ? agentMentions : undefined
    };

    const response = await fetch('/api/v1/orchestrator/ask-stream', {
        method: 'POST',
        headers: {
            'Content-Type': 'application/json',
            'Accept': 'text/event-stream',
            ...identityHeaders,
        },
        body: JSON.stringify(body),
        signal,
    });
    yield* processSSEResponse(response);
}


