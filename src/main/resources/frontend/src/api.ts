import {
    ChatSession,
    ServerMessageDto,
    UniversalStreamResponse,
    Message,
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
    KnowledgeAnalysisFragment,
    KnowledgeAnalysisFragmentRelation,
    KnowledgeDecompositionRunComparisonResponse,
    KnowledgeDecompositionRunExportResponse,
    KnowledgeAgentDefinition,
    KnowledgeAgentLevel,
    KnowledgeDecompositionCategory,
    KnowledgeDecompositionCategoryMetadata,
    KnowledgeDecompositionCategorySimulationRequest,
    KnowledgeDecompositionCategorySimulationResponse,
    KnowledgeDecompositionCategorySuggestionResponse,
    KnowledgeDecompositionCategoryValidationResult,
    KnowledgeDecompositionCategoryVersionHistory,
    CloneKnowledgeDecompositionProfileRequest,
    CreateKnowledgeDecompositionProfileRequest,
    CreateKnowledgeDecompositionProfileVersionRequest,
    KnowledgeDecompositionProfile,
    KnowledgeDecompositionProfileVersion,
    UpdateKnowledgeDecompositionProfileRequest,
    ArtifactAgentContract,
    ArtifactBatchQualityReport,
    ArtifactDecompositionBatch,
    ArtifactWorkerSettings,
    ArtifactAgentPreviewRequest,
    ArtifactAgentPreviewResponse,
    ArtifactAgentReview,
    ArtifactAgentReviewRequest,
    ArtifactAgentRun,
    ArtifactAgentRunComparison,
    ArtifactAgentRunEvent,
    ArtifactAgentRevision,
    ArtifactAgentDiff,
    ArtifactAgentPublishedPageDiff,
    ArtifactAgentFeatureFlag,
    ArtifactAgentSkill,
    ArtifactAgentSkillVersion,
    ArtifactAgentSkillVersionChangeReport,
    ArtifactAgentTemplate,
    ArtifactAgentValidator,
    PublishArtifactRequest,
    StartArtifactDecompositionBatchRequest,
    UpdateArtifactDraftRequest,
    UpdateArtifactAgentFeatureFlagRequest,
    UpsertArtifactAgentTemplateRequest,
    UpsertArtifactAgentSkillRequest,
    UpsertArtifactAgentValidatorRequest,
    GenerateKnowledgeDecompositionDraftsRequest,
    KnowledgeDecompositionDraftGenerationResponse,
    KnowledgeDecompositionPreviewRequest,
    KnowledgeDecompositionPreviewResponse,
    KnowledgeDecompositionRun,
    KnowledgeDecompositionRunEvent,
    KnowledgePageTreeNode,
    CreatePageTreeNodeRequest,
    MovePageTreeNodeRequest,
    BulkReviewKnowledgeAnalysisFragmentsRequest,
    MergeKnowledgeAnalysisFragmentsRequest,
    SplitKnowledgeAnalysisFragmentRequest,
    UpdateKnowledgeAnalysisFragmentReviewRequest,
    UpdateKnowledgePageTitleRequest,
    ReorderKnowledgeDecompositionCategoriesRequest,
    RollbackKnowledgeDecompositionCategoryRequest,
    SuggestKnowledgeDecompositionCategoryRequest,
    StartKnowledgeDecompositionRunRequest,
    UpdateKnowledgeDecompositionCategoryEnabledRequest,
    UpsertKnowledgeDecompositionCategoryRequest,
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
    PromptUsage
} from './types';
import { useUserStore } from './state/useUserStore';

const API_BASE_URL = '/api/v1';
const AGENTOPS_PERMISSIONS_STORAGE_KEY = 'agentops.permissions';
const USER_PERMISSIONS_STORAGE_KEY = 'user.permissions';
const USER_ROLES_STORAGE_KEY = 'user.roles';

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

class ApiError extends Error {
    constructor(public status: number, public responseBody: any, message?: string) {
        super(message || `Ошибка API: ${status}`);
        this.name = 'ApiError';
    }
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
        throw new ApiError(response.status, errorJson, `Ошибка HTTP при запросе ${endpoint}`);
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

// Надежный парсер для SSE (Server-Sent Events)
async function* processSSEResponse(response: Response): AsyncGenerator<UniversalStreamResponse, void, undefined> {
    if (!response.body) throw new Error('Отсутствует тело потока');

    const reader = response.body.getReader();
    const decoder = new TextDecoder();
    let buffer = '';

    try {
        while (true) {
            const {value, done} = await reader.read();
            if (done) break;

            buffer += decoder.decode(value, {stream: true});

            // Разбиваем буфер на строки
            const lines = buffer.split(/\r?\n/);

            // Последняя строка может быть неполной, сохраняем её обратно в буфер
            buffer = lines.pop() || '';

            for (const line of lines) {
                const trimmedLine = line.trim();

                // Игнорируем пустые строки и комментарии SSE (начинающиеся с :)
                if (!trimmedLine || trimmedLine.startsWith(':')) continue;

                if (trimmedLine.startsWith('data:')) {
                    const jsonData = trimmedLine.substring(5).trim();
                    if (!jsonData) continue;

                    try {
                        yield JSON.parse(jsonData) as UniversalStreamResponse;
                    } catch (e) {
                        console.error('Не удалось разобрать фрагмент SSE:', jsonData, e);
                    }
                }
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
    reindexFile: (fileId: string) => handleApi(() => apiClientVoid(`/files/${fileId}/reindex`, { method: 'POST' })),
    startFileDecompositionRun: (fileId: string, request?: StartKnowledgeDecompositionRunRequest) => handleApi(() =>
        apiClient<KnowledgeDecompositionRun>(`/files/${fileId}/decomposition-runs`, {
            method: 'POST',
            body: JSON.stringify(request ?? {})
        })
    ),
    startPageDecompositionRun: (pageId: string, request?: StartKnowledgeDecompositionRunRequest) => handleApi(() =>
        apiClient<KnowledgeDecompositionRun>(`/knowledge-base/${pageId}/decomposition-runs`, {
            method: 'POST',
            body: JSON.stringify(request ?? {})
        })
    ),
    getKnowledgeDecompositionRun: (runId: string) => handleApi(() =>
        apiClient<KnowledgeDecompositionRun>(`/knowledge/decomposition-runs/${runId}`)
    ),
    getKnowledgeDecompositionRuns: (limit = 50) => handleApi(() =>
        apiClient<KnowledgeDecompositionRun[]>(`/knowledge/decomposition-runs?limit=${encodeURIComponent(String(limit))}`)
    ),
    getKnowledgeAgentCatalog: (level?: KnowledgeAgentLevel) => handleApi(() => {
        const suffix = level ? `?level=${encodeURIComponent(level)}` : '';
        return apiClient<KnowledgeAgentDefinition[]>(`/knowledge/agents/catalog${suffix}`);
    }),
    getArtifactAgentTemplates: () => handleApi(() =>
        apiClient<ArtifactAgentTemplate[]>('/knowledge/artifact-agent/templates')
    ),
    createArtifactAgentTemplate: (request: UpsertArtifactAgentTemplateRequest) => handleApi(() =>
        apiClient<ArtifactAgentTemplate>('/knowledge/artifact-agent/templates', {
            method: 'POST',
            body: JSON.stringify(request)
        })
    ),
    updateArtifactAgentTemplate: (templateId: string, request: UpsertArtifactAgentTemplateRequest) => handleApi(() =>
        apiClient<ArtifactAgentTemplate>(`/knowledge/artifact-agent/templates/${templateId}`, {
            method: 'PUT',
            body: JSON.stringify(request)
        })
    ),
    getArtifactAgentSkills: () => handleApi(() =>
        apiClient<ArtifactAgentSkill[]>('/knowledge/artifact-agent/skills')
    ),
    getArtifactAgentSkillVersions: (skillId: string) => handleApi(() =>
        apiClient<ArtifactAgentSkillVersion[]>(`/knowledge/artifact-agent/skills/${skillId}/versions`)
    ),
    getArtifactAgentSkillVersionReport: (skillId: string, fromVersion?: string | null, toVersion?: string | null) => handleApi(() => {
        const params = new URLSearchParams();
        if (fromVersion) {
            params.set('fromVersion', fromVersion);
        }
        if (toVersion) {
            params.set('toVersion', toVersion);
        }
        const query = params.toString();
        return apiClient<ArtifactAgentSkillVersionChangeReport>(
            `/knowledge/artifact-agent/skills/${skillId}/versions/report${query ? `?${query}` : ''}`
        );
    }),
    createArtifactAgentSkill: (request: UpsertArtifactAgentSkillRequest) => handleApi(() =>
        apiClient<ArtifactAgentSkill>('/knowledge/artifact-agent/skills', {
            method: 'POST',
            body: JSON.stringify(request)
        })
    ),
    updateArtifactAgentSkill: (skillId: string, request: UpsertArtifactAgentSkillRequest) => handleApi(() =>
        apiClient<ArtifactAgentSkill>(`/knowledge/artifact-agent/skills/${skillId}`, {
            method: 'PUT',
            body: JSON.stringify(request)
        })
    ),
    disableArtifactAgentSkill: (skillId: string) => handleApi(() =>
        apiClientVoid(`/knowledge/artifact-agent/skills/${skillId}`, { method: 'DELETE' })
    ),
    getArtifactAgentValidators: () => handleApi(() =>
        apiClient<ArtifactAgentValidator[]>('/knowledge/artifact-agent/validators')
    ),
    createArtifactAgentValidator: (request: UpsertArtifactAgentValidatorRequest) => handleApi(() =>
        apiClient<ArtifactAgentValidator>('/knowledge/artifact-agent/validators', {
            method: 'POST',
            body: JSON.stringify(request)
        })
    ),
    updateArtifactAgentValidator: (validatorId: string, request: UpsertArtifactAgentValidatorRequest) => handleApi(() =>
        apiClient<ArtifactAgentValidator>(`/knowledge/artifact-agent/validators/${validatorId}`, {
            method: 'PUT',
            body: JSON.stringify(request)
        })
    ),
    disableArtifactAgentValidator: (validatorId: string) => handleApi(() =>
        apiClientVoid(`/knowledge/artifact-agent/validators/${validatorId}`, { method: 'DELETE' })
    ),
    getArtifactAgentContracts: () => handleApi(() =>
        apiClient<ArtifactAgentContract[]>('/knowledge/artifact-agent/contracts')
    ),
    getArtifactAgentFeatureFlags: () => handleApi(() =>
        apiClient<ArtifactAgentFeatureFlag[]>('/knowledge/artifact-agent/feature-flags')
    ),
    updateArtifactAgentFeatureFlag: (key: string, request: UpdateArtifactAgentFeatureFlagRequest) => handleApi(() =>
        apiClient<ArtifactAgentFeatureFlag>(`/knowledge/artifact-agent/feature-flags/${encodeURIComponent(key)}`, {
            method: 'PUT',
            body: JSON.stringify(request)
        })
    ),
    previewArtifactAgentRun: (templateId: string, request: ArtifactAgentPreviewRequest) => handleApi(() =>
        apiClient<ArtifactAgentPreviewResponse>(`/knowledge/artifact-agent/templates/${templateId}/runs/preview`, {
            method: 'POST',
            body: JSON.stringify(request)
        })
    ),
    enqueueArtifactAgentRun: (templateId: string, request: ArtifactAgentPreviewRequest) => handleApi(() =>
        apiClient<ArtifactAgentRun>(`/knowledge/artifact-agent/templates/${templateId}/runs/queue`, {
            method: 'POST',
            body: JSON.stringify(request)
        })
    ),
    startArtifactDecompositionBatch: (request: StartArtifactDecompositionBatchRequest) => handleApi(() =>
        apiClient<ArtifactDecompositionBatch>('/knowledge/artifact-agent/decomposition-batches', {
            method: 'POST',
            body: JSON.stringify(request)
        })
    ),
    getArtifactDecompositionBatches: (sourcePageId?: string, limit: number = 10) => handleApi(() => {
        const params = new URLSearchParams({ limit: String(limit) });
        if (sourcePageId) {
            params.set('sourcePageId', sourcePageId);
        }
        return apiClient<ArtifactDecompositionBatch[]>(`/knowledge/artifact-agent/decomposition-batches?${params.toString()}`);
    }),
    getArtifactDecompositionBatch: (batchId: string) => handleApi(() =>
        apiClient<ArtifactDecompositionBatch>(`/knowledge/artifact-agent/decomposition-batches/${batchId}`)
    ),
    getArtifactDecompositionBatchQualityReport: (batchId: string) => handleApi(() =>
        apiClient<ArtifactBatchQualityReport>(`/knowledge/artifact-agent/decomposition-batches/${batchId}/quality-report`)
    ),
    getArtifactAgentWorkerSettings: () => handleApi(() =>
        apiClient<ArtifactWorkerSettings>('/knowledge/artifact-agent/worker-settings')
    ),
    cancelArtifactDecompositionBatch: (batchId: string) => handleApi(() =>
        apiClient<ArtifactDecompositionBatch>(`/knowledge/artifact-agent/decomposition-batches/${batchId}/cancel`, {
            method: 'POST'
        })
    ),
    resumeArtifactDecompositionBatch: (batchId: string) => handleApi(() =>
        apiClient<ArtifactDecompositionBatch>(`/knowledge/artifact-agent/decomposition-batches/${batchId}/resume`, {
            method: 'POST'
        })
    ),
    retryFailedArtifactDecompositionBatch: (batchId: string) => handleApi(() =>
        apiClient<ArtifactDecompositionBatch>(`/knowledge/artifact-agent/decomposition-batches/${batchId}/retry-failed`, {
            method: 'POST'
        })
    ),
    getArtifactAgentRunPreview: (runId: string) => handleApi(() =>
        apiClient<ArtifactAgentPreviewResponse>(`/knowledge/artifact-agent/runs/${runId}/preview`)
    ),
    getArtifactAgentRuns: (templateId?: string, limit: number = 30) => handleApi(() => {
        const params = new URLSearchParams({ limit: String(limit) });
        if (templateId) {
            params.set('templateId', templateId);
        }
        return apiClient<ArtifactAgentRun[]>(`/knowledge/artifact-agent/runs?${params.toString()}`);
    }),
    getArtifactAgentRun: (runId: string) => handleApi(() =>
        apiClient<ArtifactAgentRun>(`/knowledge/artifact-agent/runs/${runId}`)
    ),
    getArtifactAgentRunEvents: (runId: string) => handleApi(() =>
        apiClient<ArtifactAgentRunEvent[]>(`/knowledge/artifact-agent/runs/${runId}/events`)
    ),
    compareArtifactAgentRuns: (fromRunId: string, toRunId: string) => handleApi(() =>
        apiClient<ArtifactAgentRunComparison>(
            `/knowledge/artifact-agent/runs/compare?fromRunId=${encodeURIComponent(fromRunId)}&toRunId=${encodeURIComponent(toRunId)}`
        )
    ),
    validateArtifactAgentRun: (runId: string) => handleApi(() =>
        apiClient<ArtifactAgentPreviewResponse>(`/knowledge/artifact-agent/runs/${runId}/validate`, {
            method: 'POST'
        })
    ),
    retryArtifactAgentRun: (runId: string) => handleApi(() =>
        apiClient<ArtifactAgentPreviewResponse>(`/knowledge/artifact-agent/runs/${runId}/retry`, {
            method: 'POST'
        })
    ),
    resumeArtifactAgentRun: (runId: string) => handleApi(() =>
        apiClient<ArtifactAgentRun>(`/knowledge/artifact-agent/runs/${runId}/resume`, {
            method: 'POST'
        })
    ),
    cancelArtifactAgentRunState: (runId: string) => handleApi(() =>
        apiClient<ArtifactAgentRun>(`/knowledge/artifact-agent/runs/${runId}/cancel-run`, {
            method: 'POST'
        })
    ),
    cancelArtifactAgentRun: (runId: string) => handleApi(() =>
        apiClient<ArtifactAgentPreviewResponse>(`/knowledge/artifact-agent/runs/${runId}/cancel`, {
            method: 'POST'
        })
    ),
    updateArtifactAgentDraft: (runId: string, request: UpdateArtifactDraftRequest) => handleApi(() =>
        apiClient<ArtifactAgentPreviewResponse>(`/knowledge/artifact-agent/runs/${runId}/artifact`, {
            method: 'PUT',
            body: JSON.stringify(request)
        })
    ),
    getArtifactAgentRevisions: (artifactId: string) => handleApi(() =>
        apiClient<ArtifactAgentRevision[]>(`/knowledge/artifact-agent/artifacts/${artifactId}/revisions`)
    ),
    getArtifactAgentRevisionDiff: (artifactId: string, fromRevision: number, toRevision: number) => handleApi(() =>
        apiClient<ArtifactAgentDiff>(
            `/knowledge/artifact-agent/artifacts/${artifactId}/diff?fromRevision=${encodeURIComponent(String(fromRevision))}&toRevision=${encodeURIComponent(String(toRevision))}`
        )
    ),
    getArtifactAgentPublishedPageDiff: (artifactId: string) => handleApi(() =>
        apiClient<ArtifactAgentPublishedPageDiff>(`/knowledge/artifact-agent/artifacts/${artifactId}/published-page-diff`)
    ),
    getArtifactAgentRunReviews: (runId: string) => handleApi(() =>
        apiClient<ArtifactAgentReview[]>(`/knowledge/artifact-agent/runs/${runId}/reviews`)
    ),
    approveArtifactAgentRun: (runId: string, request?: ArtifactAgentReviewRequest) => handleApi(() =>
        apiClient<ArtifactAgentPreviewResponse>(`/knowledge/artifact-agent/runs/${runId}/approve`, {
            method: 'POST',
            body: JSON.stringify(request ?? {})
        })
    ),
    requestArtifactAgentRunChanges: (runId: string, request?: ArtifactAgentReviewRequest) => handleApi(() =>
        apiClient<ArtifactAgentPreviewResponse>(`/knowledge/artifact-agent/runs/${runId}/request-changes`, {
            method: 'POST',
            body: JSON.stringify(request ?? {})
        })
    ),
    rejectArtifactAgentRun: (runId: string, request?: ArtifactAgentReviewRequest) => handleApi(() =>
        apiClient<ArtifactAgentPreviewResponse>(`/knowledge/artifact-agent/runs/${runId}/reject`, {
            method: 'POST',
            body: JSON.stringify(request ?? {})
        })
    ),
    publishArtifactAgentRun: (runId: string, request?: PublishArtifactRequest) => handleApi(() =>
        apiClient<ArtifactAgentPreviewResponse>(`/knowledge/artifact-agent/runs/${runId}/publish`, {
            method: 'POST',
            body: JSON.stringify(request ?? {})
        })
    ),
    getKnowledgeDecompositionCategories: (params?: {
        spaceId?: string | null;
        projectId?: string | null;
        includeDisabled?: boolean;
    }) => handleApi(() => {
        const queryParams = new URLSearchParams();
        if (params?.spaceId) {
            queryParams.set('spaceId', params.spaceId);
        }
        if (params?.projectId) {
            queryParams.set('projectId', params.projectId);
        }
        if (params?.includeDisabled !== undefined) {
            queryParams.set('includeDisabled', String(params.includeDisabled));
        }
        const query = queryParams.toString();
        return apiClient<KnowledgeDecompositionCategory[]>(
            `/knowledge/decomposition-categories${query ? `?${query}` : ''}`
        );
    }),
    getKnowledgeDecompositionCategory: (id: string) => handleApi(() =>
        apiClient<KnowledgeDecompositionCategory>(`/knowledge/decomposition-categories/${id}`)
    ),
    getKnowledgeDecompositionCategoryMetadata: () => handleApi(() =>
        apiClient<KnowledgeDecompositionCategoryMetadata>('/knowledge/decomposition-categories/metadata')
    ),
    suggestKnowledgeDecompositionCategory: (request: SuggestKnowledgeDecompositionCategoryRequest) => handleApi(() =>
        apiClient<KnowledgeDecompositionCategorySuggestionResponse>('/knowledge/decomposition-categories/suggest', {
            method: 'POST',
            body: JSON.stringify(request)
        })
    ),
    createKnowledgeDecompositionCategory: (request: UpsertKnowledgeDecompositionCategoryRequest) => handleApi(() =>
        apiClient<KnowledgeDecompositionCategory>('/knowledge/decomposition-categories', {
            method: 'POST',
            body: JSON.stringify(request)
        })
    ),
    updateKnowledgeDecompositionCategory: (
        id: string,
        request: UpsertKnowledgeDecompositionCategoryRequest
    ) => handleApi(() =>
        apiClient<KnowledgeDecompositionCategory>(`/knowledge/decomposition-categories/${id}`, {
            method: 'PUT',
            body: JSON.stringify(request)
        })
    ),
    updateKnowledgeDecompositionCategoryEnabled: (
        id: string,
        request: UpdateKnowledgeDecompositionCategoryEnabledRequest
    ) => handleApi(() =>
        apiClient<KnowledgeDecompositionCategory>(`/knowledge/decomposition-categories/${id}/enabled`, {
            method: 'PATCH',
            body: JSON.stringify(request)
        })
    ),
    getKnowledgeDecompositionCategoryVersions: (id: string, limit = 80) => handleApi(() =>
        apiClient<KnowledgeDecompositionCategoryVersionHistory>(
            `/knowledge/decomposition-categories/${id}/versions?limit=${encodeURIComponent(String(limit))}`
        )
    ),
    rollbackKnowledgeDecompositionCategory: (
        id: string,
        request: RollbackKnowledgeDecompositionCategoryRequest
    ) => handleApi(() =>
        apiClient<KnowledgeDecompositionCategory>(`/knowledge/decomposition-categories/${id}/rollback`, {
            method: 'POST',
            body: JSON.stringify(request)
        })
    ),
    deleteKnowledgeDecompositionCategory: (id: string) => handleApi(() =>
        apiClientVoid(`/knowledge/decomposition-categories/${id}`, { method: 'DELETE' })
    ),
    reorderKnowledgeDecompositionCategories: (request: ReorderKnowledgeDecompositionCategoriesRequest) => handleApi(() =>
        apiClient<KnowledgeDecompositionCategory[]>('/knowledge/decomposition-categories/reorder', {
            method: 'POST',
            body: JSON.stringify(request)
        })
    ),
    validateKnowledgeDecompositionCategory: (request: UpsertKnowledgeDecompositionCategoryRequest) => handleApi(() =>
        apiClient<KnowledgeDecompositionCategoryValidationResult>('/knowledge/decomposition-categories/validate', {
            method: 'POST',
            body: JSON.stringify(request)
        })
    ),
    simulateKnowledgeDecompositionCategory: (request: KnowledgeDecompositionCategorySimulationRequest) => handleApi(() =>
        apiClient<KnowledgeDecompositionCategorySimulationResponse>('/knowledge/decomposition-categories/simulate', {
            method: 'POST',
            body: JSON.stringify(request)
        })
    ),
    getKnowledgeDecompositionProfiles: () => handleApi(() =>
        apiClient<KnowledgeDecompositionProfile[]>('/knowledge/decomposition-profiles')
    ),
    getKnowledgeDecompositionProfileVersions: (profileId: string) => handleApi(() =>
        apiClient<KnowledgeDecompositionProfileVersion[]>(`/knowledge/decomposition-profiles/${profileId}/versions`)
    ),
    deleteKnowledgeDecompositionProfile: (profileId: string) => handleApi(() =>
        apiClientVoid(`/knowledge/decomposition-profiles/${profileId}`, { method: 'DELETE' })
    ),
    createKnowledgeDecompositionProfile: (request: CreateKnowledgeDecompositionProfileRequest) => handleApi(() =>
        apiClient<KnowledgeDecompositionProfile>('/knowledge/decomposition-profiles', {
            method: 'POST',
            body: JSON.stringify(request)
        })
    ),
    updateKnowledgeDecompositionProfile: (
        profileId: string,
        request: UpdateKnowledgeDecompositionProfileRequest
    ) => handleApi(() =>
        apiClient<KnowledgeDecompositionProfile>(`/knowledge/decomposition-profiles/${profileId}`, {
            method: 'PUT',
            body: JSON.stringify(request)
        })
    ),
    createKnowledgeDecompositionProfileVersion: (
        profileId: string,
        request: CreateKnowledgeDecompositionProfileVersionRequest
    ) => handleApi(() =>
        apiClient<KnowledgeDecompositionProfile>(`/knowledge/decomposition-profiles/${profileId}/versions`, {
            method: 'POST',
            body: JSON.stringify(request)
        })
    ),
    publishKnowledgeDecompositionProfileVersion: (profileId: string, versionId: string) => handleApi(() =>
        apiClient<KnowledgeDecompositionProfile>(
            `/knowledge/decomposition-profiles/${profileId}/versions/${versionId}/publish`,
            { method: 'POST' }
        )
    ),
    cloneKnowledgeDecompositionProfile: (
        profileId: string,
        request?: CloneKnowledgeDecompositionProfileRequest
    ) => handleApi(() =>
        apiClient<KnowledgeDecompositionProfile>(`/knowledge/decomposition-profiles/${profileId}/clone`, {
            method: 'POST',
            body: JSON.stringify(request ?? {})
        })
    ),
    exportKnowledgeDecompositionRun: (runId: string) => handleApi(() =>
        apiClient<KnowledgeDecompositionRunExportResponse>(`/knowledge/decomposition-runs/${runId}/export`)
    ),
    compareKnowledgeDecompositionRuns: (runId: string, baselineRunId: string) => handleApi(() =>
        apiClient<KnowledgeDecompositionRunComparisonResponse>(`/knowledge/decomposition-runs/${runId}/compare/${baselineRunId}`)
    ),
    getFileDecompositionRuns: (fileId: string) => handleApi(() =>
        apiClient<KnowledgeDecompositionRun[]>(`/files/${fileId}/decomposition-runs`)
    ),
    getPageDecompositionRuns: (pageId: string) => handleApi(() =>
        apiClient<KnowledgeDecompositionRun[]>(`/knowledge-base/${pageId}/decomposition-runs`)
    ),
    getLatestFileDecompositionRun: (fileId: string) => handleApi(() =>
        apiClient<KnowledgeDecompositionRun>(`/files/${fileId}/decomposition-runs/latest`)
    ),
    getLatestPageDecompositionRun: (pageId: string) => handleApi(() =>
        apiClient<KnowledgeDecompositionRun>(`/knowledge-base/${pageId}/decomposition-runs/latest`)
    ),
    previewPageDecompositionRun: (pageId: string, request?: KnowledgeDecompositionPreviewRequest) => handleApi(() =>
        apiClient<KnowledgeDecompositionPreviewResponse>(`/knowledge-base/${pageId}/decomposition-runs/preview`, {
            method: 'POST',
            body: JSON.stringify(request ?? {})
        })
    ),
    getKnowledgeDecompositionRunFragments: (runId: string) => handleApi(() =>
        apiClient<KnowledgeAnalysisFragment[]>(`/knowledge/decomposition-runs/${runId}/fragments`)
    ),
    getKnowledgeDecompositionRunEvents: (runId: string) => handleApi(() =>
        apiClient<KnowledgeDecompositionRunEvent[]>(`/knowledge/decomposition-runs/${runId}/events`)
    ),
    updateKnowledgeDecompositionFragmentReview: (
        runId: string,
        fragmentId: string,
        request: UpdateKnowledgeAnalysisFragmentReviewRequest
    ) => handleApi(() =>
        apiClient<KnowledgeDecompositionPreviewResponse>(`/knowledge/decomposition-runs/${runId}/fragments/${fragmentId}`, {
            method: 'PATCH',
            body: JSON.stringify(request)
        })
    ),
    bulkReviewKnowledgeDecompositionFragments: (
        runId: string,
        request: BulkReviewKnowledgeAnalysisFragmentsRequest
    ) => handleApi(() =>
        apiClient<KnowledgeDecompositionPreviewResponse>(`/knowledge/decomposition-runs/${runId}/fragments/bulk-review`, {
            method: 'POST',
            body: JSON.stringify(request)
        })
    ),
    mergeKnowledgeDecompositionFragments: (
        runId: string,
        request: MergeKnowledgeAnalysisFragmentsRequest
    ) => handleApi(() =>
        apiClient<KnowledgeDecompositionPreviewResponse>(`/knowledge/decomposition-runs/${runId}/fragments/merge`, {
            method: 'POST',
            body: JSON.stringify(request)
        })
    ),
    splitKnowledgeDecompositionFragment: (
        runId: string,
        fragmentId: string,
        request: SplitKnowledgeAnalysisFragmentRequest
    ) => handleApi(() =>
        apiClient<KnowledgeDecompositionPreviewResponse>(`/knowledge/decomposition-runs/${runId}/fragments/${fragmentId}/split`, {
            method: 'POST',
            body: JSON.stringify(request)
        })
    ),
    getKnowledgeDecompositionRunRelations: (runId: string) => handleApi(() =>
        apiClient<KnowledgeAnalysisFragmentRelation[]>(`/knowledge/decomposition-runs/${runId}/relations`)
    ),
    rebuildKnowledgeDecompositionRunRelations: (runId: string) => handleApi(() =>
        apiClient<KnowledgeAnalysisFragmentRelation[]>(`/knowledge/decomposition-runs/${runId}/relations/rebuild`, {
            method: 'POST'
        })
    ),
    generateKnowledgeDecompositionDrafts: (
        runId: string,
        request?: GenerateKnowledgeDecompositionDraftsRequest
    ) => handleApi(() =>
        apiClient<KnowledgeDecompositionDraftGenerationResponse>(`/knowledge/decomposition-runs/${runId}/generate-drafts`, {
            method: 'POST',
            body: JSON.stringify(request ?? {})
        })
    ),
    retryKnowledgeDecompositionRun: (runId: string) => handleApi(() =>
        apiClient<KnowledgeDecompositionPreviewResponse>(`/knowledge/decomposition-runs/${runId}/retry`, {
            method: 'POST'
        })
    ),
    approveKnowledgeDecompositionRun: (runId: string) => handleApi(() =>
        apiClient<KnowledgeDecompositionRun>(`/knowledge/decomposition-runs/${runId}/approve`, {
            method: 'POST'
        })
    ),
    cancelKnowledgeDecompositionRun: (runId: string) => handleApi(() =>
        apiClient<KnowledgeDecompositionRun>(`/knowledge/decomposition-runs/${runId}/cancel`, {
            method: 'POST'
        })
    ),
    persistPreviewDecompositionRun: (runId: string) => handleApi(() =>
        apiClient<KnowledgeDecompositionRun>(`/knowledge/decomposition-runs/${runId}/persist-preview`, {
            method: 'POST'
        })
    ),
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
        body: JSON.stringify(args)
    })),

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
    modelName?: string
): AsyncGenerator<UniversalStreamResponse, void, undefined> {
    const historyDto = history
        .filter(m => m.text && m.text.trim().length > 0)
        .map(m => ({type: m.type.toUpperCase(), content: m.text}));

    const response = await fetch('/api/v1/orchestrator/ask-stream', {
        method: 'POST',
        headers: {
            'Content-Type': 'application/json',
            'Accept': 'text/event-stream',
            ...buildIdentityHeaders('/orchestrator/ask-stream'),
        },
        body: JSON.stringify({
            query,
            sessionId,
            history: historyDto,
            fileIds,
            knowledgePageIds,
            parentMessageId,
            promptUsages,
            modelName: modelName || undefined
        }),
        signal,
    });
    yield* processSSEResponse(response);
}
