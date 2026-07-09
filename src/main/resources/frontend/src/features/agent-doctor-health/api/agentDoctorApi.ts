import type {
  AgentDiagnosis,
  AgentDoctorDiagnostics,
  AgentDoctorReasonRequest,
  AgentDoctorVerificationResponse,
  AgentHealthScan,
  AgentHealthScanDetail,
  AgentRepairProposal,
  DiagnosisStatus,
  ReviewAgentDoctorRepairRequest,
  RunAgentDoctorScanRequest,
} from '../agentDoctorApiTypes';

type ApiClient = <T>(endpoint: string, options?: RequestInit) => Promise<T>;
type HandleApi = <T>(apiCall: () => Promise<T>) => Promise<T>;

interface AgentDoctorApiDependencies {
  apiClient: ApiClient;
  handleApi: HandleApi;
}

const BASE_PATH = '/agent-doctor';

export const createAgentDoctorApi = ({ apiClient, handleApi }: AgentDoctorApiDependencies) => ({
  getAgentDoctorDiagnostics: () =>
    handleApi(() => apiClient<AgentDoctorDiagnostics>(`${BASE_PATH}/diagnostics`)),

  runAgentDoctorScan: (request?: RunAgentDoctorScanRequest) =>
    handleApi(() => apiClient<AgentHealthScan>(`${BASE_PATH}/scans/run`, {
      method: 'POST',
      body: JSON.stringify(request ?? {}),
    })),

  listAgentDoctorScans: (params?: { agentId?: string; projectId?: string; limit?: number }) => {
    const query = new URLSearchParams();
    if (params?.agentId) query.set('agentId', params.agentId);
    if (params?.projectId) query.set('projectId', params.projectId);
    query.set('limit', String(params?.limit ?? 100));
    return handleApi(() => apiClient<AgentHealthScan[]>(`${BASE_PATH}/scans?${query.toString()}`));
  },

  getAgentDoctorScan: (scanId: string) =>
    handleApi(() => apiClient<AgentHealthScanDetail>(`${BASE_PATH}/scans/${encodeURIComponent(scanId)}`)),

  listAgentDoctorDiagnoses: (params?: { status?: DiagnosisStatus | ''; limit?: number }) => {
    const query = new URLSearchParams();
    if (params?.status) query.set('status', params.status);
    query.set('limit', String(params?.limit ?? 100));
    return handleApi(() => apiClient<AgentDiagnosis[]>(`${BASE_PATH}/diagnoses?${query.toString()}`));
  },

  getAgentDoctorDiagnosis: (diagnosisId: string) =>
    handleApi(() => apiClient<AgentDiagnosis>(`${BASE_PATH}/diagnoses/${encodeURIComponent(diagnosisId)}`)),

  dismissAgentDoctorDiagnosis: (diagnosisId: string, request?: AgentDoctorReasonRequest) =>
    handleApi(() => apiClient<AgentDiagnosis>(`${BASE_PATH}/diagnoses/${encodeURIComponent(diagnosisId)}/dismiss`, {
      method: 'POST',
      body: JSON.stringify(request ?? {}),
    })),

  reviewAgentDoctorRepair: (repairId: string, request: ReviewAgentDoctorRepairRequest) =>
    handleApi(() => apiClient<AgentRepairProposal>(`${BASE_PATH}/repairs/${encodeURIComponent(repairId)}/review`, {
      method: 'POST',
      body: JSON.stringify(request),
    })),

  applyAgentDoctorRepair: (repairId: string, request?: AgentDoctorReasonRequest) =>
    handleApi(() => apiClient<AgentRepairProposal>(`${BASE_PATH}/repairs/${encodeURIComponent(repairId)}/apply`, {
      method: 'POST',
      body: JSON.stringify(request ?? {}),
    })),

  verifyAgentDoctorDiagnosis: (diagnosisId: string, request?: AgentDoctorReasonRequest) =>
    handleApi(() => apiClient<AgentDoctorVerificationResponse>(`${BASE_PATH}/diagnoses/${encodeURIComponent(diagnosisId)}/verify`, {
      method: 'POST',
      body: JSON.stringify(request ?? {}),
    })),
});
