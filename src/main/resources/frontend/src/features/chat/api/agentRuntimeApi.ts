import {
    AgentAsyncDelegationDecisionRequest,
    AgentAsyncDelegationEntry,
    AgentPostRunDiagnosticsSnapshot,
    AgentPostRunReview,
    AgentPostRunReviewReplayRequest,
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
    AgentTaskWorkspace,
    AgentTaskWorkspaceCheck,
    AgentTaskWorkspaceCommand,
    AgentTaskWorkspaceDefect,
    AgentTaskWorkspaceDetail,
    AgentTaskWorkspaceDiff,
    AgentTaskWorkspaceEvent,
    AgentTaskWorkspaceMergeGate,
    AgentRuntimeTrajectory,
    AgentRuntimeUpdateProposalDecisionRequest,
    AgentRuntimeUpdateProposalResponse,
    AgentTaskBoard,
    CapabilityProfile,
    CreateAgentRuntimeTaskRequest,
    CreateAgentTaskBoardRequest,
    CreateAgentTaskWorkspaceRequest,
    RecordAgentTaskWorkspaceCheckRequest,
    RecordAgentTaskWorkspaceDefectRequest,
    RecordAgentTaskWorkspaceRouteArtifactRequest,
    RetestAgentTaskWorkspaceDefectRequest
} from '../types/agentRuntimeTypes';

type ApiClient = <T>(endpoint: string, options?: RequestInit) => Promise<T>;
type HandleApi = <T>(apiCall: () => Promise<T>) => Promise<T>;

interface AgentRuntimeApiDependencies {
    apiClient: ApiClient;
    handleApi: HandleApi;
}

export const createAgentRuntimeApi = ({ apiClient, handleApi }: AgentRuntimeApiDependencies) => ({
    getAgentRuntimeDiagnostics: (params?: { profile?: CapabilityProfile; sessionId?: string; runtimeModeId?: string }) => {
        const queryParams = new URLSearchParams();
        if (params?.profile) queryParams.append('profile', params.profile);
        if (params?.sessionId) queryParams.append('sessionId', params.sessionId);
        if (params?.runtimeModeId) queryParams.append('runtimeModeId', params.runtimeModeId);
        const queryString = queryParams.toString();
        return handleApi(() => apiClient<AgentRuntimeDiagnosticsResponse>(
            `/orchestrator/agent-runtime/diagnostics${queryString ? `?${queryString}` : ''}`
        ));
    },
    invalidateAgentRuntimeCatalog: () => handleApi(() => apiClient<{ generation: number }>('/orchestrator/agent-runtime/catalog/invalidate', {
        method: 'POST'
    })),
    cancelAssistantStream: (request: { clientTurnId: string; sessionId: string }) => handleApi(() =>
        apiClient<void>('/orchestrator/ask-stream/cancel', {
            method: 'POST',
            body: JSON.stringify(request)
        })
    ),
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
    listAgentPostRunReviews: (params?: { status?: string; outcome?: string; source?: string; runtimeModeId?: string; limit?: number }) => {
        const queryParams = new URLSearchParams();
        if (params?.status) queryParams.append('status', params.status);
        if (params?.outcome) queryParams.append('outcome', params.outcome);
        if (params?.source) queryParams.append('source', params.source);
        if (params?.runtimeModeId) queryParams.append('runtimeModeId', params.runtimeModeId);
        if (params?.limit) queryParams.append('limit', String(params.limit));
        const queryString = queryParams.toString();
        return handleApi(() => apiClient<AgentPostRunReview[]>(
            `/orchestrator/agent-runtime/post-run-reviews${queryString ? `?${queryString}` : ''}`
        ));
    },
    getAgentPostRunReview: (reviewId: string) => handleApi(() =>
        apiClient<AgentPostRunReview>(
            `/orchestrator/agent-runtime/post-run-reviews/${encodeURIComponent(reviewId)}`
        )
    ),
    getAgentPostRunDiagnostics: () => handleApi(() =>
        apiClient<AgentPostRunDiagnosticsSnapshot>(
            '/orchestrator/agent-runtime/post-run-reviews/diagnostics'
        )
    ),
    retryAgentPostRunReview: (reviewId: string) => handleApi(() =>
        apiClient<AgentPostRunReview>(
            `/orchestrator/agent-runtime/post-run-reviews/${encodeURIComponent(reviewId)}/retry`,
            { method: 'POST' }
        )
    ),
    replayAgentPostRunReview: (request: AgentPostRunReviewReplayRequest) => handleApi(() =>
        apiClient<AgentPostRunReview>(
            '/orchestrator/agent-runtime/post-run-reviews/replay',
            {
                method: 'POST',
                body: JSON.stringify(request)
            }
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
    listAgentTaskWorkspaces: (params?: {
        status?: string;
        runtimeModeId?: string;
        taskBoardId?: string;
        taskId?: string;
        hasOpenDefects?: boolean;
        cleanupRequired?: boolean;
        q?: string;
        limit?: number;
    }) => {
        const queryParams = new URLSearchParams();
        if (params?.status) queryParams.append('status', params.status);
        if (params?.runtimeModeId) queryParams.append('runtimeModeId', params.runtimeModeId);
        if (params?.taskBoardId) queryParams.append('taskBoardId', params.taskBoardId);
        if (params?.taskId) queryParams.append('taskId', params.taskId);
        if (typeof params?.hasOpenDefects === 'boolean') queryParams.append('hasOpenDefects', String(params.hasOpenDefects));
        if (typeof params?.cleanupRequired === 'boolean') queryParams.append('cleanupRequired', String(params.cleanupRequired));
        if (params?.q) queryParams.append('q', params.q);
        if (params?.limit) queryParams.append('limit', String(params.limit));
        const queryString = queryParams.toString();
        return handleApi(() => apiClient<AgentTaskWorkspace[]>(
            `/orchestrator/agent-runtime/task-workspaces${queryString ? `?${queryString}` : ''}`
        ));
    },
    createAgentTaskWorkspace: (request: CreateAgentTaskWorkspaceRequest) => handleApi(() =>
        apiClient<AgentTaskWorkspace>('/orchestrator/agent-runtime/task-workspaces', {
            method: 'POST',
            body: JSON.stringify(request)
        })
    ),
    getAgentTaskWorkspaceDetail: (workspaceId: string) => handleApi(() =>
        apiClient<AgentTaskWorkspaceDetail>(
            `/orchestrator/agent-runtime/task-workspaces/${encodeURIComponent(workspaceId)}`
        )
    ),
    getAgentTaskWorkspaceDiff: (workspaceId: string) => handleApi(() =>
        apiClient<AgentTaskWorkspaceDiff>(
            `/orchestrator/agent-runtime/task-workspaces/${encodeURIComponent(workspaceId)}/diff`
        )
    ),
    startAgentTaskWorkspaceRun: (workspaceId: string, command?: AgentTaskWorkspaceCommand) => handleApi(() =>
        apiClient<AgentTaskWorkspace>(
            `/orchestrator/agent-runtime/task-workspaces/${encodeURIComponent(workspaceId)}/runs`,
            {
                method: 'POST',
                body: JSON.stringify(command ?? {})
            }
        )
    ),
    recordAgentTaskWorkspaceCheck: (workspaceId: string, request: RecordAgentTaskWorkspaceCheckRequest) => handleApi(() =>
        apiClient<AgentTaskWorkspaceCheck>(
            `/orchestrator/agent-runtime/task-workspaces/${encodeURIComponent(workspaceId)}/checks`,
            {
                method: 'POST',
                body: JSON.stringify(request)
            }
        )
    ),
    recordAgentTaskWorkspaceDefect: (workspaceId: string, request: RecordAgentTaskWorkspaceDefectRequest) => handleApi(() =>
        apiClient<AgentTaskWorkspaceDefect>(
            `/orchestrator/agent-runtime/task-workspaces/${encodeURIComponent(workspaceId)}/defects`,
            {
                method: 'POST',
                body: JSON.stringify(request)
            }
        )
    ),
    recordAgentTaskWorkspaceRouteArtifact: (workspaceId: string, request: RecordAgentTaskWorkspaceRouteArtifactRequest) => handleApi(() =>
        apiClient<AgentTaskWorkspaceEvent>(
            `/orchestrator/agent-runtime/task-workspaces/${encodeURIComponent(workspaceId)}/route-artifacts`,
            {
                method: 'POST',
                body: JSON.stringify(request)
            }
        )
    ),
    retestAgentTaskWorkspaceDefect: (workspaceId: string, defectId: string, request: RetestAgentTaskWorkspaceDefectRequest) => handleApi(() =>
        apiClient<AgentTaskWorkspaceDefect>(
            `/orchestrator/agent-runtime/task-workspaces/${encodeURIComponent(workspaceId)}/defects/${encodeURIComponent(defectId)}/retest`,
            {
                method: 'POST',
                body: JSON.stringify(request)
            }
        )
    ),
    runAgentTaskWorkspaceMergeGate: (workspaceId: string, command?: AgentTaskWorkspaceCommand) => handleApi(() =>
        apiClient<AgentTaskWorkspaceMergeGate>(
            `/orchestrator/agent-runtime/task-workspaces/${encodeURIComponent(workspaceId)}/merge-gate`,
            {
                method: 'POST',
                body: JSON.stringify(command ?? {})
            }
        )
    ),
    abandonAgentTaskWorkspace: (workspaceId: string, command?: AgentTaskWorkspaceCommand) => handleApi(() =>
        apiClient<AgentTaskWorkspace>(
            `/orchestrator/agent-runtime/task-workspaces/${encodeURIComponent(workspaceId)}/abandon`,
            {
                method: 'POST',
                body: JSON.stringify(command ?? {})
            }
        )
    ),
    cleanupAgentTaskWorkspace: (workspaceId: string, command?: AgentTaskWorkspaceCommand) => handleApi(() =>
        apiClient<AgentTaskWorkspace>(
            `/orchestrator/agent-runtime/task-workspaces/${encodeURIComponent(workspaceId)}/cleanup`,
            {
                method: 'POST',
                body: JSON.stringify(command ?? {})
            }
        )
    ),
});
