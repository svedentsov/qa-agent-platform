import type {
    AgentSkillCandidate,
    AgentSkillCurationResult,
    AgentSkillCuratorDiagnostics,
    AgentSkillCuratorRunReport,
    AgentSkillProposal,
    CandidateStatus,
    ProposalAction,
    ProposalStatus,
    SkillCuratorReviewRequest,
} from '../skillCuratorApiTypes';

type ApiClient = <T>(endpoint: string, options?: RequestInit) => Promise<T>;
type HandleApi = <T>(apiCall: () => Promise<T>) => Promise<T>;

interface SkillCuratorApiDependencies {
    apiClient: ApiClient;
    handleApi: HandleApi;
}

export const createSkillCuratorApi = ({ apiClient, handleApi }: SkillCuratorApiDependencies) => ({
    getAgentSkillCuratorDiagnostics: () =>
        handleApi(() => apiClient<AgentSkillCuratorDiagnostics>('/agent-skill-curator/diagnostics')),

    extractSkillCandidateFromTrajectory: (trajectoryId: string) =>
        handleApi(() => apiClient<AgentSkillCurationResult>(`/agent-skill-curator/extract/trajectory/${encodeURIComponent(trajectoryId)}`, {
            method: 'POST',
        })),

    listAgentSkillCandidates: (params?: { status?: CandidateStatus | ''; limit?: number }) => {
        const query = new URLSearchParams();
        if (params?.status) query.set('status', params.status);
        query.set('limit', String(params?.limit ?? 100));
        return handleApi(() => apiClient<AgentSkillCandidate[]>(`/agent-skill-curator/candidates?${query.toString()}`));
    },

    listAgentSkillProposals: (params?: { status?: ProposalStatus | ''; action?: ProposalAction | ''; limit?: number }) => {
        const query = new URLSearchParams();
        if (params?.status) query.set('status', params.status);
        if (params?.action) query.set('action', params.action);
        query.set('limit', String(params?.limit ?? 100));
        return handleApi(() => apiClient<AgentSkillProposal[]>(`/agent-skill-curator/proposals?${query.toString()}`));
    },

    getAgentSkillProposal: (proposalId: string) =>
        handleApi(() => apiClient<AgentSkillProposal>(`/agent-skill-curator/proposals/${encodeURIComponent(proposalId)}`)),

    approveAgentSkillProposal: (proposalId: string, request?: SkillCuratorReviewRequest) =>
        handleApi(() => apiClient<AgentSkillProposal>(`/agent-skill-curator/proposals/${encodeURIComponent(proposalId)}/approve`, {
            method: 'POST',
            body: JSON.stringify(request ?? {}),
        })),

    rejectAgentSkillProposal: (proposalId: string, request?: SkillCuratorReviewRequest) =>
        handleApi(() => apiClient<AgentSkillProposal>(`/agent-skill-curator/proposals/${encodeURIComponent(proposalId)}/reject`, {
            method: 'POST',
            body: JSON.stringify(request ?? {}),
        })),

    requestAgentSkillProposalChanges: (proposalId: string, request?: SkillCuratorReviewRequest) =>
        handleApi(() => apiClient<AgentSkillProposal>(`/agent-skill-curator/proposals/${encodeURIComponent(proposalId)}/request-changes`, {
            method: 'POST',
            body: JSON.stringify(request ?? {}),
        })),

    applyAgentSkillProposal: (proposalId: string, params?: { dryRun?: boolean; actor?: string }) => {
        const query = new URLSearchParams();
        query.set('dryRun', String(params?.dryRun ?? false));
        return handleApi(() => apiClient<AgentSkillProposal>(`/agent-skill-curator/proposals/${encodeURIComponent(proposalId)}/apply?${query.toString()}`, {
            method: 'POST',
            body: JSON.stringify({ actor: params?.actor ?? 'ui-reviewer' }),
        }));
    },

    runAgentSkillCuratorBackground: () =>
        handleApi(() => apiClient<AgentSkillCuratorRunReport>('/agent-skill-curator/background/run', {
            method: 'POST',
        })),
});
