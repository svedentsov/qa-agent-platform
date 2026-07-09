import type {
    UniversalStreamResponse,
} from './features/chat/types/chatTypes';
import { useUserStore } from './state/useUserStore';
import { createAgentCognitiveMonitorApi } from './features/agents/api/agentCognitiveMonitorApi';
import { createAgentExecutionHistoryApi } from './features/agents/api/agentExecutionHistoryApi';
import { createAgentRegistryApi } from './features/agents/api/agentRegistryApi';
import { createAgentRuntimeApi } from './features/chat/api/agentRuntimeApi';
import { createChatApi } from './features/chat/api/chatCoreApi';
import { createChatStreamResponse } from './features/chat/api/chatStreamApi';
import { createIntegrationApi } from './features/integrations/api/integrationCoreApi';
import { createFileApi } from './features/knowledge/api/fileCoreApi';
import { createKnowledgeApi } from './features/knowledge/api/knowledgeCoreApi';
import { createAgentDoctorApi } from './features/agent-doctor-health/api/agentDoctorApi';
import { createAgentExperienceMemoryApi } from './features/agent-experience-memory/api/agentExperienceMemoryApi';
import { createAgentLearningApi } from './features/agent-learning/api/agentLearningApi';
import { createModelApi } from './features/models/api/modelCoreApi';
import { createPipelineApi } from './features/pipelines/api/pipelineCoreApi';
import { createSystemPromptApi } from './features/prompts/api/systemPromptCoreApi';
import { createSettingsApi } from './features/settings/api/settingsCoreApi';
import { createSkillApi } from './features/skills/api/skillCoreApi';
import { createSkillCuratorApi } from './features/skill-curator/api/skillCuratorApi';
export type {
    CustomAgentRuntimeTestMessage,
    CustomAgentRuntimeTestRequest,
    CustomAgentRuntimeTestResponse,
} from './features/agents/types/customAgentRuntimeTestTypes';
export type {
    CreateSkillRequest,
    CreateSkillVersionRequest,
    UpdateAgentSkillBindingsRequest,
    UpdateSkillRequest,
} from './features/skills/skillApiTypes';
export type {
    AgentSkillCandidate,
    AgentSkillCuratorDiagnostics,
    AgentSkillProposal,
} from './features/skill-curator/skillCuratorApiTypes';
export type {
    AgentDiagnosis,
    AgentDoctorDiagnostics,
    AgentHealthScan,
    AgentHealthScanDetail,
    AgentRepairProposal,
} from './features/agent-doctor-health/agentDoctorApiTypes';
export type {
    AgentExperienceMemoryDiagnostics,
    AgentExperienceRecord,
    AgentExperienceRetrieveResponse,
} from './features/agent-experience-memory/agentExperienceMemoryApiTypes';
export type {
    AgentLearningCandidate,
    AgentLearningCandidateDetails,
    AgentLearningCandidateQuery,
    AgentLearningDiagnostics,
    AgentLearningEvaluationRun,
    AgentLearningEvent,
    AgentLearningPromotionResponse,
} from './features/agent-learning/agentLearningApiTypes';
export type { SystemSettingsMap } from './features/settings/settingsApiTypes';
export type { IntegrationDto } from './features/integrations/integrationApiTypes';

const API_BASE_URL = '/api/v1';
const AGENTOPS_PERMISSIONS_STORAGE_KEY = 'agentops.permissions';
const USER_PERMISSIONS_STORAGE_KEY = 'user.permissions';
const USER_ROLES_STORAGE_KEY = 'user.roles';
const PROJECT_SCOPE_STORAGE_KEY = 'identity.projectIds';
const TENANT_SCOPE_STORAGE_KEY = 'identity.tenantIds';

type ApiRequestOptions = {
    params?: object;
    signal?: AbortSignal;
    headers?: HeadersInit;
    responseType?: 'json' | 'text' | 'blob' | string;
};

class ApiError extends Error {
    constructor(public status: number, public responseBody: unknown, message?: string) {
        super(message || `Ошибка API: ${status}`);
        this.name = 'ApiError';
    }
}

function isApiErrorRecord(value: unknown): value is Record<string, unknown> {
    return typeof value === 'object' && value !== null;
}

function apiErrorMessage(responseBody: unknown, fallback: string): string {
    const errorRecord = isApiErrorRecord(responseBody) ? responseBody : {};
    const candidates = [
        errorRecord.detail,
        errorRecord.message,
        errorRecord.error,
        errorRecord.title,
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
        || endpoint.startsWith('/agent-skill-curator')
        || endpoint.startsWith('/agent-doctor')
        || endpoint.startsWith('/agent-experience-memory')
        || endpoint.startsWith('/orchestrator/agent-runtime/learning')
        || endpoint.startsWith('/orchestrator/agent-runtime/post-run-reviews')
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
        let errorJson: unknown;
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
        const errorBody = await response.json() as unknown;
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
        const message = error instanceof Error ? error.message : String(error);
        throw new ApiError(503, {message}, 'Ошибка сети или запроса');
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
        let errorJson: unknown;
        try {
            errorJson = JSON.parse(errorBody);
        } catch {
            errorJson = { message: errorBody };
        }
        const message = apiErrorMessage(errorJson, `Ошибка потока событий: HTTP ${response.status}`);
        throw new ApiError(response.status, errorJson, message);
    }

    const contentType = response.headers.get('content-type') || '';
    if (!contentType.toLowerCase().includes('text/event-stream')) {
        const body = await response.text();
        throw new ApiError(
            response.status || 502,
            { message: body },
            `Ожидался поток событий, но сервер вернул ${contentType || 'ответ без Content-Type'}`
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
                    console.error('Не удалось разобрать событие потока:', eventText, e);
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
                console.error('Не удалось разобрать финальное событие потока:', buffer, e);
            }
        }
    } finally {
        reader.releaseLock();
    }
}

export const streamChatResponse = createChatStreamResponse({
    apiBaseUrl: API_BASE_URL,
    buildIdentityHeaders,
    processSSEResponse,
});

export const api = {
    // Generic HTTP methods for use by other modules
    get: async <T = unknown>(endpoint: string, options?: ApiRequestOptions): Promise<{ data: T }> => {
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
    post: async <T = unknown>(endpoint: string, data?: unknown, options?: ApiRequestOptions): Promise<{ data: T }> => {
        const response = await handleApi(() => apiClient<T>(endpoint, {
            method: 'POST',
            body: data !== undefined ? JSON.stringify(data) : undefined,
            signal: options?.signal,
            headers: options?.headers
        }));
        return { data: response };
    },
    put: async <T = unknown>(endpoint: string, data?: unknown, options?: ApiRequestOptions): Promise<{ data: T }> => {
        const response = await handleApi(() => apiClient<T>(endpoint, {
            method: 'PUT',
            body: data !== undefined ? JSON.stringify(data) : undefined,
            signal: options?.signal,
            headers: options?.headers
        }));
        return { data: response };
    },
    delete: async <T = unknown>(endpoint: string, options?: ApiRequestOptions): Promise<{ data: T }> => {
        const response = await handleApi(() => apiClient<T>(endpoint, {
            method: 'DELETE',
            signal: options?.signal,
            headers: options?.headers
        }));
        return { data: response };
    },
    patch: async <T = unknown>(endpoint: string, data?: unknown, options?: ApiRequestOptions): Promise<{ data: T }> => {
        const response = await handleApi(() => apiClient<T>(endpoint, {
            method: 'PATCH',
            body: data !== undefined ? JSON.stringify(data) : undefined,
            signal: options?.signal,
            headers: options?.headers
        }));
        return { data: response };
    },

    ...createChatApi({apiClient, apiClientVoid, handleApi}),

    ...createFileApi({apiClient, apiClientVoid, apiClientText, apiClientMultipart, handleApi}),

    ...createAgentRegistryApi({apiClient, handleApi}),
    ...createAgentRuntimeApi({ apiClient, handleApi }),
    ...createAgentDoctorApi({ apiClient, handleApi }),
    ...createAgentExperienceMemoryApi({ apiClient, handleApi }),
    ...createAgentLearningApi({ apiClient, handleApi }),
    ...createSkillApi({apiClient, apiClientVoid, handleApi}),
    ...createSkillCuratorApi({apiClient, handleApi}),
    ...createAgentCognitiveMonitorApi({apiClient, apiClientVoid, handleApi}),

    ...createSystemPromptApi({apiClient, apiClientVoid, apiClientText, handleApi}),
    ...createModelApi({
        apiClient,
        apiClientVoid,
        handleApi,
        apiBaseUrl: API_BASE_URL,
        buildIdentityHeaders,
        processSSEResponse,
    }),

    ...createSettingsApi({apiClient, apiClientVoid, handleApi}),

    ...createIntegrationApi({apiClient, apiClientVoid, handleApi}),

    ...createKnowledgeApi({apiClient, apiClientVoid, handleApi}),

    ...createAgentExecutionHistoryApi({apiClient, handleApi}),

    ...createPipelineApi({apiClient, apiClientVoid, handleApi}),

};

