import type {
  AgentLearningCandidate,
  AgentLearningCandidateDetails,
  AgentLearningCandidateQuery,
  AgentLearningDecisionRequest,
  AgentLearningDiagnostics,
  AgentLearningEvaluationRequest,
  AgentLearningEvaluationRun,
  AgentLearningEvent,
  AgentLearningPromotionRequest,
  AgentLearningPromotionResponse,
  LearningJourneyActionRequest,
  LearningJourneyActionResponse,
  LearningJourneyArtifactDetails,
  LearningJourneyDiagnostics,
  LearningJourneyDiffResponse,
  LearningJourneyEventPage,
  LearningJourneyQuery,
} from '../agentLearningApiTypes';

type ApiClient = <T>(endpoint: string, options?: RequestInit) => Promise<T>;
type HandleApi = <T>(apiCall: () => Promise<T>) => Promise<T>;

interface AgentLearningApiDependencies {
  apiClient: ApiClient;
  handleApi: HandleApi;
}

const BASE_PATH = '/orchestrator/agent-runtime/learning';
const JOURNEY_BASE_PATH = `${BASE_PATH}/journey`;

const journeyQuery = (params?: LearningJourneyQuery) => {
  const query = new URLSearchParams();
  if (params?.from?.trim()) query.set('from', params.from.trim());
  if (params?.to?.trim()) query.set('to', params.to.trim());
  if (params?.runtimeModeId?.trim()) query.set('runtimeModeId', params.runtimeModeId.trim());
  if (params?.artifactType?.trim()) query.set('artifactType', params.artifactType.trim());
  if (params?.artifactStatus?.trim()) query.set('artifactStatus', params.artifactStatus.trim());
  if (params?.gateVerdict?.trim()) query.set('gateVerdict', params.gateVerdict.trim());
  if (params?.sourceAgent?.trim()) query.set('sourceAgent', params.sourceAgent.trim());
  if (params?.targetRef?.trim()) query.set('targetRef', params.targetRef.trim());
  if (params?.actor?.trim()) query.set('actor', params.actor.trim());
  if (params?.projectId?.trim()) query.set('projectId', params.projectId.trim());
  if (params?.workspaceId?.trim()) query.set('workspaceId', params.workspaceId.trim());
  if (typeof params?.hasRollback === 'boolean') query.set('hasRollback', String(params.hasRollback));
  if (typeof params?.hasWarnings === 'boolean') query.set('hasWarnings', String(params.hasWarnings));
  if (params?.q?.trim()) query.set('q', params.q.trim());
  if (params?.cursor?.trim()) query.set('cursor', params.cursor.trim());
  query.set('limit', String(params?.limit ?? 100));
  return query.toString();
};

export const createAgentLearningApi = ({ apiClient, handleApi }: AgentLearningApiDependencies) => ({
  listAgentLearningCandidates: (params?: AgentLearningCandidateQuery) => {
    const query = new URLSearchParams();
    if (params?.status) query.set('status', params.status);
    if (params?.candidateType) query.set('candidateType', params.candidateType);
    if (params?.runtimeModeId?.trim()) query.set('runtimeModeId', params.runtimeModeId.trim());
    if (params?.targetRef?.trim()) query.set('targetRef', params.targetRef.trim());
    if (params?.gateVerdict) query.set('gateVerdict', params.gateVerdict);
    if (params?.tenantId?.trim()) query.set('tenantId', params.tenantId.trim());
    if (params?.projectId?.trim()) query.set('projectId', params.projectId.trim());
    if (params?.workspaceId?.trim()) query.set('workspaceId', params.workspaceId.trim());
    if (params?.sourceTrajectoryId?.trim()) query.set('sourceTrajectoryId', params.sourceTrajectoryId.trim());
    query.set('limit', String(params?.limit ?? 100));
    return handleApi(() => apiClient<AgentLearningCandidate[]>(`${BASE_PATH}/candidates?${query.toString()}`));
  },

  getAgentLearningDiagnostics: () =>
    handleApi(() => apiClient<AgentLearningDiagnostics>(`${BASE_PATH}/diagnostics`)),

  getAgentLearningCandidate: (candidateId: string) =>
    handleApi(() => apiClient<AgentLearningCandidate>(`${BASE_PATH}/candidates/${encodeURIComponent(candidateId)}`)),

  getAgentLearningCandidateDetails: (candidateId: string) =>
    handleApi(() => apiClient<AgentLearningCandidateDetails>(
      `${BASE_PATH}/candidates/${encodeURIComponent(candidateId)}/details`
    )),

  listAgentLearningEvents: (candidateId: string, limit = 100) =>
    handleApi(() => apiClient<AgentLearningEvent[]>(
      `${BASE_PATH}/candidates/${encodeURIComponent(candidateId)}/events?limit=${limit}`
    )),

  listAgentLearningEvaluations: (candidateId: string, limit = 100) =>
    handleApi(() => apiClient<AgentLearningEvaluationRun[]>(
      `${BASE_PATH}/candidates/${encodeURIComponent(candidateId)}/evaluations?limit=${limit}`
    )),

  evaluateAgentLearningCandidate: (candidateId: string, request?: AgentLearningEvaluationRequest) =>
    handleApi(() => apiClient<AgentLearningEvaluationRun>(`${BASE_PATH}/candidates/${encodeURIComponent(candidateId)}/evaluate`, {
      method: 'POST',
      body: JSON.stringify(request ?? {}),
    })),

  promoteAgentLearningCandidate: (candidateId: string, request?: AgentLearningPromotionRequest) =>
    handleApi(() => apiClient<AgentLearningPromotionResponse>(`${BASE_PATH}/candidates/${encodeURIComponent(candidateId)}/promote`, {
      method: 'POST',
      body: JSON.stringify(request ?? {}),
    })),

  rollbackAgentLearningCandidate: (candidateId: string, request?: AgentLearningPromotionRequest) =>
    handleApi(() => apiClient<AgentLearningPromotionResponse>(`${BASE_PATH}/candidates/${encodeURIComponent(candidateId)}/rollback`, {
      method: 'POST',
      body: JSON.stringify(request ?? {}),
    })),

  rejectAgentLearningCandidate: (candidateId: string, request?: AgentLearningDecisionRequest) =>
    handleApi(() => apiClient<AgentLearningCandidate>(`${BASE_PATH}/candidates/${encodeURIComponent(candidateId)}/reject`, {
      method: 'POST',
      body: JSON.stringify(request ?? {}),
    })),

  listLearningJourneyEvents: (params?: LearningJourneyQuery) =>
    handleApi(() => apiClient<LearningJourneyEventPage>(`${JOURNEY_BASE_PATH}/events?${journeyQuery(params)}`)),

  getLearningJourneyDiagnostics: () =>
    handleApi(() => apiClient<LearningJourneyDiagnostics>(`${JOURNEY_BASE_PATH}/diagnostics`)),

  getLearningJourneyArtifactDetails: (artifactRef: string) =>
    handleApi(() => apiClient<LearningJourneyArtifactDetails>(
      `${JOURNEY_BASE_PATH}/artifacts/${encodeURIComponent(artifactRef)}/details`
    )),

  getLearningJourneyArtifactDiff: (artifactRef: string) =>
    handleApi(() => apiClient<LearningJourneyDiffResponse>(
      `${JOURNEY_BASE_PATH}/artifacts/${encodeURIComponent(artifactRef)}/diff`
    )),

  archiveLearningJourneyArtifact: (artifactRef: string, request?: LearningJourneyActionRequest) =>
    handleApi(() => apiClient<LearningJourneyActionResponse>(
      `${JOURNEY_BASE_PATH}/artifacts/${encodeURIComponent(artifactRef)}/archive`,
      {
        method: 'POST',
        body: JSON.stringify(request ?? {}),
      }
    )),

  rollbackLearningJourneyArtifact: (artifactRef: string, request?: LearningJourneyActionRequest) =>
    handleApi(() => apiClient<LearningJourneyActionResponse>(
      `${JOURNEY_BASE_PATH}/artifacts/${encodeURIComponent(artifactRef)}/rollback`,
      {
        method: 'POST',
        body: JSON.stringify(request ?? {}),
      }
    )),

  createLearningJourneyFollowUp: (artifactRef: string, request?: LearningJourneyActionRequest) =>
    handleApi(() => apiClient<LearningJourneyActionResponse>(
      `${JOURNEY_BASE_PATH}/artifacts/${encodeURIComponent(artifactRef)}/follow-up`,
      {
        method: 'POST',
        body: JSON.stringify(request ?? {}),
      }
    )),
});
