import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import * as api from '../api/scheduleApi';
import { useScheduleStore } from '../store/useScheduleStore';
import { JobStatus, RescheduleJobRequest, ScheduleResourceRequirementRequest } from '../types/schedule.types';

export const useScheduleJobs = () => {
    const queryClient = useQueryClient();
    const { searchTerm, statusFilter, triggerTypeFilter, setSelectedJobId } = useScheduleStore();

    const { data: jobs = [], isLoading } = useQuery({
        queryKey: ['scheduleJobs'],
        queryFn: () => api.getJobs({ page: 0, size: 50 }),
    });

    const { data: stats } = useQuery({
        queryKey: ['scheduleStats'],
        queryFn: api.getStats,
    });

    const deleteMutation = useMutation({
        mutationFn: (id: number) => api.deleteJob(id),
        onSuccess: () => {
            queryClient.invalidateQueries({ queryKey: ['scheduleJobs'] });
            queryClient.invalidateQueries({ queryKey: ['scheduleReliabilityLoadDashboard'] });
            setSelectedJobId(null);
        },
    });

    const executeMutation = useMutation({
        mutationFn: (id: number) => api.executeJob(id),
        onSuccess: () => {
            queryClient.invalidateQueries({ queryKey: ['scheduleJobs'] });
            queryClient.invalidateQueries({ queryKey: ['scheduleStats'] });
            queryClient.invalidateQueries({ queryKey: ['scheduleTimeline'] });
            queryClient.invalidateQueries({ queryKey: ['scheduleReliabilityLoadDashboard'] });
            queryClient.invalidateQueries({ queryKey: ['scheduleFailureDashboard'] });
        },
    });

    const cancelMutation = useMutation({
        mutationFn: (id: number) => api.cancelJob(id),
        onSuccess: () => {
            queryClient.invalidateQueries({ queryKey: ['scheduleJobs'] });
            queryClient.invalidateQueries({ queryKey: ['scheduleStats'] });
            queryClient.invalidateQueries({ queryKey: ['scheduleTimeline'] });
            queryClient.invalidateQueries({ queryKey: ['scheduleReliabilityLoadDashboard'] });
            queryClient.invalidateQueries({ queryKey: ['scheduleFailureDashboard'] });
        },
    });

    const toggleMutation = useMutation({
        mutationFn: ({ id, enabled }: { id: number; enabled: boolean }) =>
            enabled ? api.disableJob(id) : api.enableJob(id),
        onSuccess: () => {
            queryClient.invalidateQueries({ queryKey: ['scheduleJobs'] });
            queryClient.invalidateQueries({ queryKey: ['scheduleStats'] });
            queryClient.invalidateQueries({ queryKey: ['scheduleTimeline'] });
            queryClient.invalidateQueries({ queryKey: ['scheduleReliabilityLoadDashboard'] });
        },
    });

    const filteredJobs = jobs.filter((job) => {
        if (statusFilter && job.status !== statusFilter) return false;
        if (triggerTypeFilter && job.triggerType !== triggerTypeFilter) return false;
        if (searchTerm && !job.name.toLowerCase().includes(searchTerm.toLowerCase())) return false;
        return true;
    });

    const getStatusBadge = (status: JobStatus) => status;

    return {
        jobs: filteredJobs,
        allJobs: jobs,
        isLoading,
        stats,
        deleteMutation,
        executeMutation,
        cancelMutation,
        toggleMutation,
        getStatusBadge,
    };
};

export const useScheduleTimeline = (params: api.ScheduleTimelineParams) => {
    return useQuery({
        queryKey: ['scheduleTimeline', params],
        queryFn: () => api.getScheduleTimeline(params),
        placeholderData: (previousData) => previousData,
        refetchInterval: 30_000,
    });
};

export const useJobExecutions = (jobId: number | null) => {
    return useQuery({
        queryKey: ['scheduleExecutions', jobId],
        queryFn: () => jobId ? api.getJobExecutions(jobId) : Promise.resolve([]),
        enabled: !!jobId,
    });
};

export const useScheduleJobSummary = (jobId: number | null) => {
    return useQuery({
        queryKey: ['scheduleJobSummary', jobId],
        queryFn: () => jobId ? api.getJobSummary(jobId) : Promise.resolve(null),
        enabled: !!jobId,
        refetchInterval: 30_000,
    });
};

export const useJobExecutionHistory = (jobId: number | null, params?: api.ExecutionHistoryParams) => {
    return useQuery({
        queryKey: ['scheduleExecutionHistory', jobId, params],
        queryFn: () => jobId ? api.getJobExecutionHistory(jobId, params) : Promise.resolve(null),
        enabled: !!jobId,
        refetchInterval: 30_000,
    });
};

export const useJobExecutionDetail = (executionId: number | null) => {
    return useQuery({
        queryKey: ['scheduleExecutionDetail', executionId],
        queryFn: () => executionId ? api.getExecutionDetail(executionId) : Promise.resolve(null),
        enabled: !!executionId,
    });
};

export const useExecutionLogs = (executionId: number | null) => {
    return useQuery({
        queryKey: ['scheduleExecutionLogs', executionId],
        queryFn: () => executionId ? api.getExecutionLogs(executionId, { page: 0, size: 100 }) : Promise.resolve(null),
        enabled: !!executionId,
    });
};

export const useScheduleAudit = (jobId: number | null) => {
    return useQuery({
        queryKey: ['scheduleAudit', jobId],
        queryFn: () => jobId ? api.getScheduleAudit(jobId, { page: 0, size: 50 }) : Promise.resolve(null),
        enabled: !!jobId,
    });
};

export const useScheduleSummaryActions = () => {
    const queryClient = useQueryClient();

    return {
        copyParametersMutation: useMutation({
            mutationFn: (jobId: number) => api.copyScheduleParameters(jobId),
            onSuccess: async () => {
                await queryClient.invalidateQueries({ queryKey: ['scheduleAudit'] });
            },
        }),
    };
};

export const useScheduleResources = () => {
    return useQuery({
        queryKey: ['scheduleResources'],
        queryFn: api.getScheduleResources,
        staleTime: 60_000,
    });
};

export const useJobResources = (jobId: number | null) => {
    return useQuery({
        queryKey: ['scheduleJobResources', jobId],
        queryFn: () => jobId ? api.getJobResources(jobId) : Promise.resolve([]),
        enabled: !!jobId,
    });
};

export const useScheduleResourceActions = () => {
    const queryClient = useQueryClient();

    return {
        replaceRequirementsMutation: useMutation({
            mutationFn: ({ jobId, requirements }: { jobId: number; requirements: ScheduleResourceRequirementRequest[] }) =>
                api.replaceJobResources(jobId, requirements),
            onSuccess: async (_, variables) => {
                await queryClient.invalidateQueries({ queryKey: ['scheduleJobResources', variables.jobId] });
                await queryClient.invalidateQueries({ queryKey: ['scheduleTimeline'] });
                await queryClient.invalidateQueries({ queryKey: ['scheduleReliabilityLoadDashboard'] });
            },
        }),
        rescheduleMutation: useMutation({
            mutationFn: ({ jobId, request }: { jobId: number; request: RescheduleJobRequest }) =>
                api.rescheduleJob(jobId, request),
            onSuccess: async (_, variables) => {
                await queryClient.invalidateQueries({ queryKey: ['scheduleJobs'] });
                await queryClient.invalidateQueries({ queryKey: ['scheduleJobSummary', variables.jobId] });
                await queryClient.invalidateQueries({ queryKey: ['scheduleTimeline'] });
                await queryClient.invalidateQueries({ queryKey: ['scheduleReliabilityLoadDashboard'] });
            },
        }),
    };
};

export const useScheduleReliabilityLoadDashboard = (window: string) => {
    return useQuery({
        queryKey: ['scheduleReliabilityLoadDashboard', window],
        queryFn: () => api.getReliabilityLoadDashboard({ window, limit: 8 }),
        placeholderData: (previousData) => previousData,
        refetchInterval: 30_000,
    });
};

export const useScheduleFailureDashboard = (params: api.FailureDashboardParams) => {
    return useQuery({
        queryKey: ['scheduleFailureDashboard', params],
        queryFn: () => api.getFailureDashboard(params),
        placeholderData: (previousData) => previousData,
        refetchInterval: 30_000,
    });
};

export const useScheduleFailureDetail = (executionId: number | null, window: string) => {
    return useQuery({
        queryKey: ['scheduleFailureDetail', executionId, window],
        queryFn: () => executionId ? api.getFailureDetail(executionId, { window }) : Promise.resolve(null),
        enabled: !!executionId,
    });
};

export const useScheduleFailureActions = () => {
    const queryClient = useQueryClient();

    const invalidate = async () => {
        await queryClient.invalidateQueries({ queryKey: ['scheduleFailureDashboard'] });
        await queryClient.invalidateQueries({ queryKey: ['scheduleFailureDetail'] });
        await queryClient.invalidateQueries({ queryKey: ['scheduleJobs'] });
        await queryClient.invalidateQueries({ queryKey: ['scheduleStats'] });
        await queryClient.invalidateQueries({ queryKey: ['scheduleTimeline'] });
        await queryClient.invalidateQueries({ queryKey: ['scheduleReliabilityLoadDashboard'] });
    };

    return {
        retryNowMutation: useMutation({
            mutationFn: (executionId: number) => api.retryFailureNow(executionId),
            onSuccess: invalidate,
        }),
        cancelMutation: useMutation({
            mutationFn: (executionId: number) => api.cancelFailure(executionId),
            onSuccess: invalidate,
        }),
        escalateMutation: useMutation({
            mutationFn: (executionId: number) => api.escalateFailure(executionId),
            onSuccess: invalidate,
        }),
        issueMutation: useMutation({
            mutationFn: (executionId: number) => api.createFailureIssue(executionId),
            onSuccess: invalidate,
        }),
        timeoutMutation: useMutation({
            mutationFn: ({ jobId, timeoutMs }: { jobId: number; timeoutMs: number }) => api.updateJobTimeout(jobId, timeoutMs),
            onSuccess: invalidate,
        }),
    };
};

export const useScheduleMappings = (params: api.ScheduleMappingsParams) => {
    return useQuery({
        queryKey: ['scheduleMappings', params],
        queryFn: () => api.getScheduleMappings(params),
        placeholderData: (previousData) => previousData,
        refetchInterval: 30_000,
    });
};

export const useScheduleMappingDetail = (jobId: number | null) => {
    return useQuery({
        queryKey: ['scheduleMappingDetail', jobId],
        queryFn: () => jobId ? api.getScheduleMapping(jobId) : Promise.resolve(null),
        enabled: !!jobId,
        refetchInterval: 30_000,
    });
};

export const useScheduleMappingActions = () => {
    const queryClient = useQueryClient();

    const invalidate = async (jobId?: number) => {
        await queryClient.invalidateQueries({ queryKey: ['scheduleMappings'] });
        await queryClient.invalidateQueries({ queryKey: ['scheduleJobs'] });
        await queryClient.invalidateQueries({ queryKey: ['scheduleStats'] });
        await queryClient.invalidateQueries({ queryKey: ['scheduleTimeline'] });
        if (jobId) {
            await queryClient.invalidateQueries({ queryKey: ['scheduleMappingDetail', jobId] });
            await queryClient.invalidateQueries({ queryKey: ['scheduleExecutions', jobId] });
        }
    };

    return {
        validateMutation: useMutation({
            mutationFn: (jobId: number) => api.validateScheduleMapping(jobId),
            onSuccess: (_, jobId) => invalidate(jobId),
        }),
        toggleMutation: useMutation({
            mutationFn: ({ jobId, enabled }: { jobId: number; enabled: boolean }) =>
                enabled ? api.disableScheduleMapping(jobId) : api.enableScheduleMapping(jobId),
            onSuccess: (_, variables) => invalidate(variables.jobId),
        }),
        executeMutation: useMutation({
            mutationFn: (jobId: number) => api.executeJob(jobId),
            onSuccess: (_, jobId) => invalidate(jobId),
        }),
    };
};
