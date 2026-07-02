import {
    AgentAsyncDelegationDecisionRequest,
    AgentAsyncDelegationEntry,
    AgentRuntimeApprovalDecisionRequest,
    AgentRuntimeApprovalResponse,
    AgentRuntimeCheckpointResumeRequest,
    AgentRuntimeCheckpointResumeResponse,
    AgentRuntimeControlCommand,
    AgentRuntimeControlResponse,
    AgentRuntimeDiagnosticsResponse,
    AgentRuntimeProcessEntry,
    AgentRuntimeReplayEvaluation,
    AgentRuntimeTask,
    AgentRuntimeTaskBoardSnapshot,
    AgentRuntimeTaskClaim,
    AgentRuntimeTaskLease,
    AgentRuntimeTaskWorkerCommand,
    AgentRuntimeTrajectory,
    AgentRuntimeUpdateProposalDecisionRequest,
    AgentRuntimeUpdateProposalResponse,
    AgentTaskBoard,
    CapabilityProfile,
    CreateAgentRuntimeTaskRequest,
    CreateAgentTaskBoardRequest
} from '../types/agentRuntimeTypes';

type ApiClient = <T>(endpoint: string, options?: RequestInit) => Promise<T>;
type HandleApi = <T>(apiCall: () => Promise<T>) => Promise<T>;

interface AgentRuntimeApiDependencies {
    apiClient: ApiClient;
    handleApi: HandleApi;
}

export const createAgentRuntimeApi = ({ apiClient, handleApi }: AgentRuntimeApiDependencies) => ({
    getAgentRuntimeDiagnostics: (params?: { profile?: CapabilityProfile; sessionId?: string }) => {
        const queryParams = new URLSearchParams();
        if (params?.profile) queryParams.append('profile', params.profile);
        if (params?.sessionId) queryParams.append('sessionId', params.sessionId);
        const queryString = queryParams.toString();
        return handleApi(() => apiClient<AgentRuntimeDiagnosticsResponse>(
            `/orchestrator/agent-runtime/diagnostics${queryString ? `?${queryString}` : ''}`
        ));
    },
    invalidateAgentRuntimeCatalog: () => handleApi(() => apiClient<{ generation: number }>('/orchestrator/agent-runtime/catalog/invalidate', {
        method: 'POST'
    })),
    sendAgentRuntimeControlCommand: (command: AgentRuntimeControlCommand) => handleApi(() =>
        apiClient<AgentRuntimeControlResponse>('/orchestrator/agent-runtime/control', {
            method: 'POST',
            body: JSON.stringify(command)
        })
    ),
    listAgentAsyncDelegations: (params?: { parentExecutionId?: string; sessionId?: string }) => {
        const queryParams = new URLSearchParams();
        if (params?.parentExecutionId) queryParams.append('parentExecutionId', params.parentExecutionId);
        if (params?.sessionId) queryParams.append('sessionId', params.sessionId);
        const queryString = queryParams.toString();
        return handleApi(() => apiClient<AgentAsyncDelegationEntry[]>(
            `/orchestrator/agent-runtime/async-delegations${queryString ? `?${queryString}` : ''}`
        ));
    },
    listAgentRuntimeProcesses: (params?: { parentExecutionId?: string; sessionId?: string }) => {
        const queryParams = new URLSearchParams();
        if (params?.parentExecutionId) queryParams.append('parentExecutionId', params.parentExecutionId);
        if (params?.sessionId) queryParams.append('sessionId', params.sessionId);
        const queryString = queryParams.toString();
        return handleApi(() => apiClient<AgentRuntimeProcessEntry[]>(
            `/orchestrator/agent-runtime/processes${queryString ? `?${queryString}` : ''}`
        ));
    },
    getAgentAsyncDelegation: (handleId: string) => handleApi(() =>
        apiClient<AgentAsyncDelegationEntry>(
            `/orchestrator/agent-runtime/async-delegations/${encodeURIComponent(handleId)}`
        )
    ),
    cancelAgentAsyncDelegation: (handleId: string, request?: AgentAsyncDelegationDecisionRequest) => handleApi(() =>
        apiClient<AgentAsyncDelegationEntry>(
            `/orchestrator/agent-runtime/async-delegations/${encodeURIComponent(handleId)}/cancel`,
            {
                method: 'POST',
                body: JSON.stringify(request ?? {})
            }
        )
    ),
    interruptAgentAsyncDelegation: (handleId: string, request?: AgentAsyncDelegationDecisionRequest) => handleApi(() =>
        apiClient<AgentAsyncDelegationEntry>(
            `/orchestrator/agent-runtime/async-delegations/${encodeURIComponent(handleId)}/interrupt`,
            {
                method: 'POST',
                body: JSON.stringify(request ?? {})
            }
        )
    ),
    interruptAllAgentAsyncDelegations: (params?: { parentExecutionId?: string; sessionId?: string }, request?: AgentAsyncDelegationDecisionRequest) => {
        const queryParams = new URLSearchParams();
        if (params?.parentExecutionId) queryParams.append('parentExecutionId', params.parentExecutionId);
        if (params?.sessionId) queryParams.append('sessionId', params.sessionId);
        const queryString = queryParams.toString();
        return handleApi(() => apiClient<AgentAsyncDelegationEntry[]>(
            `/orchestrator/agent-runtime/async-delegations/interrupt-all${queryString ? `?${queryString}` : ''}`,
            {
                method: 'POST',
                body: JSON.stringify(request ?? {})
            }
        ));
    },
    getAgentRuntimeApproval: (approvalId: string) => handleApi(() =>
        apiClient<AgentRuntimeApprovalResponse>(
            `/orchestrator/agent-runtime/approvals/${encodeURIComponent(approvalId)}`
        )
    ),
    approveAgentRuntimeApproval: (approvalId: string, request?: AgentRuntimeApprovalDecisionRequest) => handleApi(() =>
        apiClient<AgentRuntimeApprovalResponse>(
            `/orchestrator/agent-runtime/approvals/${encodeURIComponent(approvalId)}/approve`,
            {
                method: 'POST',
                body: JSON.stringify(request ?? {})
            }
        )
    ),
    rejectAgentRuntimeApproval: (approvalId: string, request?: AgentRuntimeApprovalDecisionRequest) => handleApi(() =>
        apiClient<AgentRuntimeApprovalResponse>(
            `/orchestrator/agent-runtime/approvals/${encodeURIComponent(approvalId)}/reject`,
            {
                method: 'POST',
                body: JSON.stringify(request ?? {})
            }
        )
    ),
    listAgentRuntimeUpdateProposals: (params?: { sessionId?: string; status?: string; limit?: number }) => {
        const queryParams = new URLSearchParams();
        if (params?.sessionId) queryParams.append('sessionId', params.sessionId);
        if (params?.status) queryParams.append('status', params.status);
        if (params?.limit) queryParams.append('limit', String(params.limit));
        const queryString = queryParams.toString();
        return handleApi(() => apiClient<AgentRuntimeUpdateProposalResponse[]>(
            `/orchestrator/agent-runtime/update-proposals${queryString ? `?${queryString}` : ''}`
        ));
    },
    getAgentRuntimeUpdateProposal: (proposalId: string) => handleApi(() =>
        apiClient<AgentRuntimeUpdateProposalResponse>(
            `/orchestrator/agent-runtime/update-proposals/${encodeURIComponent(proposalId)}`
        )
    ),
    approveAgentRuntimeUpdateProposal: (proposalId: string, request?: AgentRuntimeUpdateProposalDecisionRequest) => handleApi(() =>
        apiClient<AgentRuntimeUpdateProposalResponse>(
            `/orchestrator/agent-runtime/update-proposals/${encodeURIComponent(proposalId)}/approve`,
            {
                method: 'POST',
                body: JSON.stringify(request ?? {})
            }
        )
    ),
    rejectAgentRuntimeUpdateProposal: (proposalId: string, request?: AgentRuntimeUpdateProposalDecisionRequest) => handleApi(() =>
        apiClient<AgentRuntimeUpdateProposalResponse>(
            `/orchestrator/agent-runtime/update-proposals/${encodeURIComponent(proposalId)}/reject`,
            {
                method: 'POST',
                body: JSON.stringify(request ?? {})
            }
        )
    ),
    resumeAgentRuntimeCheckpoint: (taskId: string, request?: AgentRuntimeCheckpointResumeRequest) => handleApi(() =>
        apiClient<AgentRuntimeCheckpointResumeResponse>(
            `/orchestrator/agent-runtime/checkpoints/${encodeURIComponent(taskId)}/resume`,
            {
                method: 'POST',
                body: JSON.stringify(request ?? {})
            }
        )
    ),
    listAgentRuntimeTrajectories: (params: { sessionId: string; limit?: number }) => {
        const queryParams = new URLSearchParams();
        queryParams.append('sessionId', params.sessionId);
        if (params.limit) queryParams.append('limit', String(params.limit));
        const queryString = queryParams.toString();
        return handleApi(() => apiClient<AgentRuntimeTrajectory[]>(
            `/orchestrator/agent-runtime/trajectories?${queryString}`
        ));
    },
    getAgentRuntimeTrajectoryByMessage: (assistantMessageId: string) => handleApi(() =>
        apiClient<AgentRuntimeTrajectory>(
            `/orchestrator/agent-runtime/trajectories/by-message/${encodeURIComponent(assistantMessageId)}`
        )
    ),
    replayEvalAgentRuntimeTrajectory: (trajectoryId: string) => handleApi(() =>
        apiClient<AgentRuntimeReplayEvaluation>(
            `/orchestrator/agent-runtime/trajectories/${encodeURIComponent(trajectoryId)}/replay-eval`,
            { method: 'POST' }
        )
    ),
    listAgentRuntimeTaskBoards: (params?: { tenantId?: string; projectId?: string; sessionId?: string; limit?: number }) => {
        const queryParams = new URLSearchParams();
        if (params?.tenantId) queryParams.append('tenantId', params.tenantId);
        if (params?.projectId) queryParams.append('projectId', params.projectId);
        if (params?.sessionId) queryParams.append('sessionId', params.sessionId);
        if (params?.limit) queryParams.append('limit', String(params.limit));
        const queryString = queryParams.toString();
        return handleApi(() => apiClient<AgentTaskBoard[]>(
            `/orchestrator/agent-runtime/task-boards${queryString ? `?${queryString}` : ''}`
        ));
    },
    createAgentRuntimeTaskBoard: (request: CreateAgentTaskBoardRequest) => handleApi(() =>
        apiClient<AgentTaskBoard>('/orchestrator/agent-runtime/task-boards', {
            method: 'POST',
            body: JSON.stringify(request)
        })
    ),
    getAgentRuntimeTaskBoardSnapshot: (boardId: string, params?: { sessionId?: string }) => {
        const queryParams = new URLSearchParams();
        if (params?.sessionId) queryParams.append('sessionId', params.sessionId);
        const queryString = queryParams.toString();
        return handleApi(() => apiClient<AgentRuntimeTaskBoardSnapshot>(
            `/orchestrator/agent-runtime/task-boards/${encodeURIComponent(boardId)}${queryString ? `?${queryString}` : ''}`
        ));
    },
    enqueueAgentRuntimeTask: (boardId: string, request: CreateAgentRuntimeTaskRequest, params?: { sessionId?: string }) => {
        const queryParams = new URLSearchParams();
        if (params?.sessionId) queryParams.append('sessionId', params.sessionId);
        const queryString = queryParams.toString();
        return handleApi(() => apiClient<AgentRuntimeTask>(
            `/orchestrator/agent-runtime/task-boards/${encodeURIComponent(boardId)}/tasks${queryString ? `?${queryString}` : ''}`,
            {
                method: 'POST',
                body: JSON.stringify({ ...request, boardId })
            }
        ));
    },
    claimNextAgentRuntimeTask: (boardId: string, command: AgentRuntimeTaskWorkerCommand, params?: { sessionId?: string }) => {
        const queryParams = new URLSearchParams();
        if (params?.sessionId) queryParams.append('sessionId', params.sessionId);
        const queryString = queryParams.toString();
        return handleApi(() => apiClient<AgentRuntimeTaskClaim>(
            `/orchestrator/agent-runtime/task-boards/${encodeURIComponent(boardId)}/claim${queryString ? `?${queryString}` : ''}`,
            {
                method: 'POST',
                body: JSON.stringify(command)
            }
        ));
    },
    runNextAgentRuntimeTask: (boardId: string, command: AgentRuntimeTaskWorkerCommand, params?: { sessionId?: string }) => {
        const queryParams = new URLSearchParams();
        if (params?.sessionId) queryParams.append('sessionId', params.sessionId);
        const queryString = queryParams.toString();
        return handleApi(() => apiClient<AgentRuntimeTask>(
            `/orchestrator/agent-runtime/task-boards/${encodeURIComponent(boardId)}/dispatch/run-next${queryString ? `?${queryString}` : ''}`,
            {
                method: 'POST',
                body: JSON.stringify(command)
            }
        ));
    },
    reclaimAgentRuntimeTaskLeases: (boardId: string, params?: { sessionId?: string }) => {
        const queryParams = new URLSearchParams();
        if (params?.sessionId) queryParams.append('sessionId', params.sessionId);
        const queryString = queryParams.toString();
        return handleApi(() => apiClient<AgentRuntimeTaskBoardSnapshot>(
            `/orchestrator/agent-runtime/task-boards/${encodeURIComponent(boardId)}/reclaim${queryString ? `?${queryString}` : ''}`,
            { method: 'POST' }
        ));
    },
    heartbeatAgentRuntimeTask: (taskId: string, command: AgentRuntimeTaskWorkerCommand, params?: { sessionId?: string }) => {
        const queryParams = new URLSearchParams();
        if (params?.sessionId) queryParams.append('sessionId', params.sessionId);
        const queryString = queryParams.toString();
        return handleApi(() => apiClient<AgentRuntimeTaskLease>(
            `/orchestrator/agent-runtime/task-boards/tasks/${encodeURIComponent(taskId)}/heartbeat${queryString ? `?${queryString}` : ''}`,
            {
                method: 'POST',
                body: JSON.stringify(command)
            }
        ));
    },
    markAgentRuntimeTaskRunning: (taskId: string, command: AgentRuntimeTaskWorkerCommand, params?: { sessionId?: string }) => {
        const queryParams = new URLSearchParams();
        if (params?.sessionId) queryParams.append('sessionId', params.sessionId);
        const queryString = queryParams.toString();
        return handleApi(() => apiClient<AgentRuntimeTask>(
            `/orchestrator/agent-runtime/task-boards/tasks/${encodeURIComponent(taskId)}/running${queryString ? `?${queryString}` : ''}`,
            {
                method: 'POST',
                body: JSON.stringify(command)
            }
        ));
    },
    completeAgentRuntimeTask: (taskId: string, command: AgentRuntimeTaskWorkerCommand, params?: { sessionId?: string }) => {
        const queryParams = new URLSearchParams();
        if (params?.sessionId) queryParams.append('sessionId', params.sessionId);
        const queryString = queryParams.toString();
        return handleApi(() => apiClient<AgentRuntimeTask>(
            `/orchestrator/agent-runtime/task-boards/tasks/${encodeURIComponent(taskId)}/complete${queryString ? `?${queryString}` : ''}`,
            {
                method: 'POST',
                body: JSON.stringify(command)
            }
        ));
    },
    failAgentRuntimeTask: (taskId: string, command: AgentRuntimeTaskWorkerCommand, params?: { sessionId?: string }) => {
        const queryParams = new URLSearchParams();
        if (params?.sessionId) queryParams.append('sessionId', params.sessionId);
        const queryString = queryParams.toString();
        return handleApi(() => apiClient<AgentRuntimeTask>(
            `/orchestrator/agent-runtime/task-boards/tasks/${encodeURIComponent(taskId)}/fail${queryString ? `?${queryString}` : ''}`,
            {
                method: 'POST',
                body: JSON.stringify(command)
            }
        ));
    },
});
