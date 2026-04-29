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
    timeZone: string | null;
    nextExecutionAt: string | null;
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
    timeZone: string | null;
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

export interface FieldValidationError {
    field: string;
    code: string;
    message: string;
}

export interface ScheduleWarning {
    code: string;
    severity: string;
    message: string;
}

export interface ScheduledRunPreview {
    ordinal: number;
    scheduledAt: string;
    localDateTime: string;
}

export interface ExecutionEstimate {
    estimatedDurationMs: number | null;
    maxDurationMs: number | null;
}

export interface ReliabilityPreview {
    maxRetries: number | null;
    timeoutMs: number | null;
    enabled: boolean;
}

export interface SchedulePreviewResponse {
    valid: boolean;
    timeZone: string;
    errors: FieldValidationError[];
    warnings: ScheduleWarning[];
    nextRuns: ScheduledRunPreview[];
    executionEstimate: ExecutionEstimate;
    reliability: ReliabilityPreview;
}
