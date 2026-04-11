export type JobTriggerType = 'CRON' | 'INTERVAL' | 'ONE_TIME';

export type JobStatus = 'PENDING' | 'RUNNING' | 'COMPLETED' | 'FAILED' | 'CANCELLED';

export interface ScheduledJobResponse {
    id: number;
    name: string;
    description: string;
    triggerType: JobTriggerType;
    cronExpression: string | null;
    intervalMs: number | null;
    executeAt: string | null;
    handlerClass: string;
    parameters: string | null;
    status: JobStatus;
    createdAt: string;
    updatedAt: string;
    lastExecutionAt: string | null;
    retryCount: number;
    maxRetries: number;
    timeoutMs: number;
    enabled: boolean;
}

export interface JobExecutionResponse {
    id: number;
    scheduledJobId: number;
    status: JobStatus;
    startedAt: string | null;
    finishedAt: string | null;
    durationMs: number | null;
    errorMessage: string | null;
    resultData: string | null;
}

export interface CreateScheduledJobRequest {
    name: string;
    description: string;
    triggerType: JobTriggerType;
    cronExpression: string | null;
    intervalMs: number | null;
    executeAt: string | null;
    handlerClass: string;
    parameters: string | null;
    maxRetries: number | null;
    timeoutMs: number | null;
    enabled: boolean;
}

export interface JobStatsResponse {
    totalJobs: number;
    enabledJobs: number;
    runningJobs: number;
    completedToday: number;
    failedToday: number;
}