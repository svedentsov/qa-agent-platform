import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import * as api from '../api/scheduleApi';
import { useScheduleStore } from '../store/useScheduleStore';
import { JobStatus } from '../types/schedule.types';

export const useScheduleJobs = () => {
    const queryClient = useQueryClient();
    const { searchTerm, statusFilter, setSelectedJobId } = useScheduleStore();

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
            queryClient.invalidateQueries({ queryKey: ['scheduleReliabilityLoadDashboard'] });
        },
    });

    const filteredJobs = jobs.filter((job) => {
        if (statusFilter && job.status !== statusFilter) return false;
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
        getStatusBadge,
    };
};

export const useJobExecutions = (jobId: number | null) => {
    return useQuery({
        queryKey: ['scheduleExecutions', jobId],
        queryFn: () => jobId ? api.getJobExecutions(jobId) : Promise.resolve([]),
        enabled: !!jobId,
    });
};

export const useScheduleReliabilityLoadDashboard = (window: string) => {
    return useQuery({
        queryKey: ['scheduleReliabilityLoadDashboard', window],
        queryFn: () => api.getReliabilityLoadDashboard({ window, limit: 8 }),
        refetchInterval: 30_000,
    });
};
