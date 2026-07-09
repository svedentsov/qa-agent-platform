import type {
  AgentExperienceAuditEvent,
  AgentExperienceFeedbackRequest,
  AgentExperienceFeedbackResponse,
  AgentExperienceMemoryDiagnostics,
  AgentExperienceRecord,
  AgentExperienceRetrieveRequest,
  AgentExperienceRetrieveResponse,
  AgentExperienceReviewRequest,
  ExperienceStatus,
} from '../agentExperienceMemoryApiTypes';

type ApiClient = <T>(endpoint: string, options?: RequestInit) => Promise<T>;
type HandleApi = <T>(apiCall: () => Promise<T>) => Promise<T>;

interface AgentExperienceMemoryApiDependencies {
  apiClient: ApiClient;
  handleApi: HandleApi;
}

const BASE_PATH = '/agent-experience-memory';

const reviewBody = (request?: AgentExperienceReviewRequest) => JSON.stringify(request ?? {});

export const createAgentExperienceMemoryApi = ({ apiClient, handleApi }: AgentExperienceMemoryApiDependencies) => ({
  getAgentExperienceMemoryDiagnostics: () =>
    handleApi(() => apiClient<AgentExperienceMemoryDiagnostics>(`${BASE_PATH}/diagnostics`)),

  listAgentExperienceRecords: (params?: { status?: ExperienceStatus | ''; limit?: number }) => {
    const query = new URLSearchParams();
    if (params?.status) query.set('status', params.status);
    query.set('limit', String(params?.limit ?? 100));
    return handleApi(() => apiClient<AgentExperienceRecord[]>(`${BASE_PATH}/records?${query.toString()}`));
  },

  getAgentExperienceRecord: (recordId: string) =>
    handleApi(() => apiClient<AgentExperienceRecord>(`${BASE_PATH}/records/${encodeURIComponent(recordId)}`)),

  listAgentExperienceEvents: (recordId: string, limit = 100) =>
    handleApi(() => apiClient<AgentExperienceAuditEvent[]>(
      `${BASE_PATH}/records/${encodeURIComponent(recordId)}/events?limit=${limit}`
    )),

  extractAgentExperienceTrajectory: (trajectoryId: string) =>
    handleApi(() => apiClient<AgentExperienceRecord>(
      `${BASE_PATH}/extract/trajectory/${encodeURIComponent(trajectoryId)}`,
      { method: 'POST' }
    )),

  activateAgentExperienceRecord: (recordId: string, request?: AgentExperienceReviewRequest) =>
    handleApi(() => apiClient<AgentExperienceRecord>(
      `${BASE_PATH}/records/${encodeURIComponent(recordId)}/activate`,
      { method: 'POST', body: reviewBody(request) }
    )),

  rejectAgentExperienceRecord: (recordId: string, request?: AgentExperienceReviewRequest) =>
    handleApi(() => apiClient<AgentExperienceRecord>(
      `${BASE_PATH}/records/${encodeURIComponent(recordId)}/reject`,
      { method: 'POST', body: reviewBody(request) }
    )),

  archiveAgentExperienceRecord: (recordId: string, request?: AgentExperienceReviewRequest) =>
    handleApi(() => apiClient<AgentExperienceRecord>(
      `${BASE_PATH}/records/${encodeURIComponent(recordId)}/archive`,
      { method: 'POST', body: reviewBody(request) }
    )),

  markStaleAgentExperienceRecord: (recordId: string, request?: AgentExperienceReviewRequest) =>
    handleApi(() => apiClient<AgentExperienceRecord>(
      `${BASE_PATH}/records/${encodeURIComponent(recordId)}/mark-stale`,
      { method: 'POST', body: reviewBody(request) }
    )),

  retrieveAgentExperienceMemory: (request: AgentExperienceRetrieveRequest) =>
    handleApi(() => apiClient<AgentExperienceRetrieveResponse>(`${BASE_PATH}/retrieve`, {
      method: 'POST',
      body: JSON.stringify(request),
    })),

  submitAgentExperienceFeedback: (recordId: string, request: AgentExperienceFeedbackRequest) =>
    handleApi(() => apiClient<AgentExperienceFeedbackResponse>(
      `${BASE_PATH}/records/${encodeURIComponent(recordId)}/feedback`,
      { method: 'POST', body: JSON.stringify(request) }
    )),

  runAgentExperienceCurator: (request?: AgentExperienceReviewRequest) =>
    handleApi(() => apiClient<Record<string, unknown>>(`${BASE_PATH}/curator/run`, {
      method: 'POST',
      body: reviewBody(request),
    })),
});
