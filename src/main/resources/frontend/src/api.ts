import { ChatSession, ServerMessageDto, UniversalStreamResponse, Message, FileDto, Page, AgentDefinition, AgentResult, AiConsciousnessLogDto, AutonomousGoalDto, AiEmotionState, EmotionStateHistoryDto, SimulationResult, PromptSummary, OllamaModel, OllamaModelDetails } from './types';

const API_BASE_URL = '/api/v1';

export type SystemSettingsMap = Record<string, string>;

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
    super(message || `API Error: ${status}`);
    this.name = 'ApiError';
  }
}

async function baseApiClient(endpoint: string, options?: RequestInit): Promise<Response> {
  const response = await fetch(`${API_BASE_URL}${endpoint}`, {
    ...options,
    headers: {
      'Content-Type': 'application/json',
      'Accept': 'application/json',
      ...options?.headers,
    },
  });

  if (!response.ok) {
    const errorBody = await response.text();
    let errorJson: any;
    try {
      errorJson = JSON.parse(errorBody);
    } catch {
      errorJson = { message: errorBody };
    }
    throw new ApiError(response.status, errorJson, `HTTP error on ${endpoint}`);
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
        headers: { 'Accept': 'text/plain', ...options?.headers },
    });
    if (!response.ok) {
        const errorBody = await response.text();
        throw new ApiError(response.status, { message: errorBody }, `HTTP error on ${endpoint}`);
    }
    return response.text();
}

async function apiClientMultipart<T>(endpoint: string, formData: FormData): Promise<T> {
    const response = await fetch(`${API_BASE_URL}${endpoint}`, { method: 'POST', body: formData });
    if (!response.ok) {
        const errorBody = await response.json();
        throw new ApiError(response.status, errorBody, `HTTP error on ${endpoint}`);
    }
    return response.json();
}

async function handleApi<T>(apiCall: () => Promise<T>): Promise<T> {
    try { return await apiCall(); } catch (error) {
        if (error instanceof ApiError) throw error;
        throw new ApiError(503, { message: (error as Error).message }, 'Network or fetch error');
    }
}

export const api = {
  // Chat
  getChatSessions: (query?: string) => {
    const endpoint = query ? `/chats?query=${encodeURIComponent(query)}` : '/chats';
    return handleApi(() => apiClient<ChatSession[]>(endpoint));
  },
  createNewChat: () => handleApi(() => apiClient<ChatSession>('/chats', { method: 'POST' })),
  updateChatName: (params: { sessionId: string; newName: string }) => handleApi(() => apiClientVoid(`/chats/${params.sessionId}`, { method: 'PUT', body: JSON.stringify({ newName: params.newName }) })),
  fetchMessages: (sessionId: string): Promise<ServerMessageDto[]> => handleApi(() => apiClient<ServerMessageDto[]>(`/chats/${sessionId}/messages`)),
  deleteChatSession: (sessionId: string) => handleApi(() => apiClientVoid(`/chats/${sessionId}`, { method: 'DELETE' })),
  updateMessage: (params: { messageId: string; newContent: string }) => handleApi(() => apiClientVoid(`/messages/${params.messageId}`, { method: 'PUT', body: JSON.stringify({ newContent: params.newContent }) })),
  deleteMessage: (messageId: string) => handleApi(() => apiClientVoid(`/messages/${messageId}`, { method: 'DELETE' })),
  sendFeedback: (params: { taskId: string; isHelpful: boolean }) => handleApi(() => apiClientVoid('/feedback', { method: 'POST', body: JSON.stringify({ requestId: params.taskId, isHelpful: params.isHelpful }) })),
  setActiveBranch: (params: { sessionId: string; parentId: string; childId: string }) => handleApi(() => apiClientVoid(`/chats/${params.sessionId}/active-branch`, { method: 'PUT', body: JSON.stringify({ parentMessageId: params.parentId, activeChildId: params.childId }) })),

  // Files
  getFiles: (params: { page: number; size: number; sort: string; direction: string; query: string }) => {
    const queryParams = new URLSearchParams({ page: params.page.toString(), size: params.size.toString(), sort: params.sort, direction: params.direction, query: params.query });
    return handleApi(() => apiClient<Page<FileDto>>(`/files?${queryParams.toString()}`));
  },
  uploadFile: (file: File) => { const formData = new FormData(); formData.append('file', file); return handleApi(() => apiClientMultipart<FileDto>('/files', formData)); },
  deleteFiles: (fileIds: string[]) => handleApi(() => apiClientVoid(`/files`, { method: 'DELETE', body: JSON.stringify(fileIds) })),
  getFileContent: (fileId: string) => handleApi(() => apiClientText(`/files/${fileId}/content`)),

  // Agents
  getAgents: () => handleApi(() => apiClient<AgentDefinition[]>('/registry/agents')),
  testAgent: (agentName: string, args: Record<string, any>) => handleApi(() => apiClient<AgentResult>(`/registry/agents/${agentName}/test`, { method: 'POST', body: JSON.stringify(args) })),

  // Monitoring
  getEmotionState: () => handleApi(() => apiClient<AiEmotionState>('/monitor/emotion-state')),
  getEmotionStateHistory: () => handleApi(() => apiClient<EmotionStateHistoryDto[]>('/monitor/emotion-state-history')),
  getConsciousnessLog: () => handleApi(() => apiClient<AiConsciousnessLogDto[]>('/monitor/consciousness-log')),
  getAutonomousGoals: () => handleApi(() => apiClient<AutonomousGoalDto[]>('/monitor/autonomous-goals')),
  seedMonitorData: () => handleApi(() => apiClientVoid('/debug/seed-monitor-data', { method: 'POST' })),
  runSimulation: (hypotheticalGoal: string) => handleApi(() => apiClient<AgentResult>(`/cognitive-engine/simulate`, { method: 'POST', body: JSON.stringify({ hypotheticalGoal }) })),

  // Prompts
  getPromptsList: () => handleApi(() => apiClient<PromptSummary[]>('/prompts')),
  getPromptContent: (name: string) => handleApi(() => apiClientText(`/prompts/${name}`)),
  savePrompt: (name: string, content: string) => handleApi(() => apiClientVoid(`/prompts/${name}`, { method: 'PUT', body: JSON.stringify({ content }) })),
  resetPrompt: (name: string) => handleApi(() => apiClientVoid(`/prompts/${name}`, { method: 'DELETE' })),

  // Models (Ollama)
  getModels: () => handleApi(() => apiClient<OllamaModel[]>('/models')),
  getModelDetails: (name: string) => handleApi(() => apiClient<OllamaModelDetails>(`/models/${name}`)),
  deleteModel: (name: string) => handleApi(() => apiClientVoid(`/models/${name}`, { method: 'DELETE' })),
  pullModel: (name: string) => handleApi(() => apiClient<{ taskId: string }>('/models/pull', { method: 'POST', body: JSON.stringify({ name }) })),
  cancelPullTask: (taskId: string) => handleApi(() => apiClientVoid(`/models/tasks/${taskId}`, { method: 'DELETE' })),

  trackTaskStream: async function* (taskId: string): AsyncGenerator<UniversalStreamResponse, void, undefined> {
        const response = await fetch(`${API_BASE_URL}/models/tasks/${taskId}/stream`, {
            headers: { 'Accept': 'text/event-stream' },
        });
        if (!response.body) throw new Error('Stream body is missing');
        if (!response.ok) {
             const errorText = await response.text();
             throw new Error(`HTTP error! Status: ${response.status}, message: ${errorText}`);
        }

        const reader = response.body.pipeThrough(new TextDecoderStream()).getReader();
        let buffer = '';
        try {
          while (true) {
              const { value, done } = await reader.read();
              if (done) break;
              buffer += value;
              const lines = buffer.split('\n\n');
              buffer = lines.pop() || '';
              for (const line of lines) {
                  if (line.startsWith('data:')) {
                      const jsonData = line.substring(5).trim();
                      if (!jsonData) continue;
                      try { yield JSON.parse(jsonData) as UniversalStreamResponse; } catch (e) { console.error('Failed to parse SSE data chunk:', jsonData, e); }
                  }
              }
          }
      } finally { reader.releaseLock(); }
  },

  // Settings
  getSystemSettings: () => handleApi(() => apiClient<SystemSettingsMap>('/settings')),
  updateSystemSetting: (key: string, value: string) => handleApi(() => apiClientVoid('/settings', { method: 'PUT', body: JSON.stringify({ key, value }) })),
  clearSemanticCache: () => handleApi(() => apiClientVoid('/rag/cache', { method: 'DELETE' })),
  triggerIndexOptimization: () => handleApi(() => apiClientVoid('/optimizers/index/run', { method: 'POST' })),
  factoryResetSettings: () => handleApi(() => apiClientVoid('/settings/reset', { method: 'POST' })),
  checkLlmHealth: () => handleApi(() => apiClientVoid('/settings/test-llm', { method: 'POST' })),
  checkDatabaseHealth: async () => {
    const response = await fetch('/actuator/health');
    if (!response.ok) throw new Error('Health check failed endpoint unreachable');
    const data = await response.json();

    const r2dbcStatus = data.components?.r2dbc?.status;
    const dbStatus = data.components?.db?.status; // JDBC (Flyway)

    if (r2dbcStatus === 'DOWN' || dbStatus === 'DOWN') {
         throw new Error(`Database is DOWN (R2DBC: ${r2dbcStatus}, JDBC: ${dbStatus})`);
    }
    if (data.status !== 'UP') {
        throw new Error(`System status is ${data.status}`);
    }
    return { status: 'UP', details: data.components };
  },

  // Integrations Config
  getIntegrations: () => handleApi(() => apiClient<IntegrationDto[]>('/integrations-config')),
  getIntegrationById: (id: string) => handleApi(() => apiClient<IntegrationDto>(`/integrations-config/${id}`)),
  saveIntegration: (data: IntegrationDto) => handleApi(() => apiClient<IntegrationDto>('/integrations-config', { method: 'POST', body: JSON.stringify(data) })),
  deleteIntegration: (id: string) => handleApi(() => apiClientVoid(`/integrations-config/${id}`, { method: 'DELETE' })),
  checkIntegrationConnection: (data: IntegrationDto) => handleApi(() => apiClientVoid('/integrations-config/check', { method: 'POST', body: JSON.stringify(data) })),

  // Triggers for Integrations
  triggerConfluenceSync: (spaceKey: string, integrationId?: string) =>
      handleApi(() => apiClientVoid(`/crawlers/confluence/spaces/${spaceKey}/index${integrationId ? `?integrationId=${integrationId}` : ''}`, { method: 'POST' })),
};

/**
 * Асинхронный генератор для получения потокового ответа (SSE).
 * Поддерживает передачу ID родительского сообщения для корректной регенерации.
 */
export async function* streamChatResponse(
    query: string,
    sessionId: string,
    signal: AbortSignal,
    history: Message[],
    fileIds?: string[],
    parentMessageId?: string // Добавлен параметр для регенерации
): AsyncGenerator<UniversalStreamResponse, void, undefined> {
    const historyDto = history
        .filter(m => m.text && m.text.trim().length > 0)
        .map(m => ({ type: m.type.toUpperCase(), content: m.text }));

    const response = await fetch('/api/v1/orchestrator/ask-stream', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json', 'Accept': 'text/event-stream' },
        body: JSON.stringify({
            query,
            sessionId,
            history: historyDto,
            fileIds,
            parentMessageId // Передаем на сервер
        }),
        signal,
    });

    if (!response.body) throw new Error('Stream body is missing');
    if (!response.ok) {
        const errorText = await response.text();
        let errorJson;
        try { errorJson = JSON.parse(errorText); } catch { errorJson = { detail: errorText }; }
        throw new Error(`HTTP error! Status: ${response.status}, message: ${errorJson.detail || errorText}`);
    }

    const reader = response.body.pipeThrough(new TextDecoderStream()).getReader();
    let buffer = '';
    try {
      while (true) {
          const { value, done } = await reader.read();
          if (done) break;
          buffer += value;
          const lines = buffer.split('\n\n');
          buffer = lines.pop() || '';
          for (const line of lines) {
              if (line.startsWith('data:')) {
                  const jsonData = line.substring(5).trim();
                  if (!jsonData) continue;
                  try { yield JSON.parse(jsonData) as UniversalStreamResponse; } catch (e) { console.error('Failed to parse SSE data chunk:', jsonData, e); }
              }
          }
      }
    } finally { reader.releaseLock(); }
}
