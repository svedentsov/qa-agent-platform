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
    projectId?: string | null;
    pipelineName?: string | null;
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
    scheduledAt?: string | null;
    queueDelayMs?: number | null;
    retryAttempts?: number | null;
    timedOut?: boolean | null;
    failureType?: string | null;
    handlerClass?: string | null;
    triggerSource?: string | null;
    cost?: number | null;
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
    projectId?: string | null;
    pipelineName?: string | null;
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

export interface ScheduleReliabilityLoadDashboardResponse {
    windowStart: string;
    windowEnd: string;
    generatedAt: string;
    kpis: DashboardKpi[];
    runsOverTime: RunsOverTimePoint[];
    durationTrend: DurationTrendPoint[];
    retryDistribution: RetryDistributionBucket[];
    loadForecast: LoadForecastPoint[];
    unstableSchedules: UnstableSchedule[];
    handlerBottlenecks: HandlerBottleneck[];
    scheduleConflicts: ScheduleConflict[];
    recommendations: OptimizationRecommendation[];
    scheduleRows: ScheduleDashboardRow[];
}

export interface DashboardKpi {
    id: string;
    title: string;
    value: number | null;
    unit: string;
    delta: number | null;
    direction: 'improved' | 'degraded' | 'flat' | string;
    severity: 'success' | 'warning' | 'critical' | 'neutral' | string;
    dataQuality: 'ok' | 'no_data' | string;
}

export interface RunsOverTimePoint {
    bucketStart: string;
    successfulRuns: number;
    failedRuns: number;
    missedRuns: number;
}

export interface DurationTrendPoint {
    bucketStart: string;
    averageDurationMs: number | null;
    p95DurationMs: number | null;
}

export interface RetryDistributionBucket {
    label: string;
    runs: number;
    percent: number | null;
}

export interface LoadForecastPoint {
    bucketStart: string;
    actualRuns: number | null;
    forecastRuns: number | null;
}

export interface UnstableSchedule {
    scheduledJobId: number;
    name: string;
    handlerClass: string;
    reliability: number | null;
    failedRuns: number;
    totalRuns: number;
    p95DurationMs: number | null;
}

export interface HandlerBottleneck {
    handlerClass: string;
    utilization: number | null;
    totalRuns: number;
    failedRuns: number;
    p95DurationMs: number | null;
    activeRuns: number;
    estimated: boolean;
}

export interface ScheduleConflict {
    conflictAt: string;
    handlerClass: string;
    scheduledJobIds: number[];
    scheduleNames: string[];
    reason: string;
    estimatedLoad: number | null;
}

export interface OptimizationRecommendation {
    id: string;
    severity: 'warning' | 'critical' | 'info' | 'success' | string;
    title: string;
    description: string;
    evidence: string;
    targetType: string;
    targetId: string;
    suggestedAction: string;
}

export interface ScheduleDashboardRow {
    scheduledJobId: number;
    name: string;
    handlerClass: string;
    reliability: number | null;
    failedRuns: number;
    totalRuns: number;
    averageDurationMs: number | null;
    p95DurationMs: number | null;
    nextExecutionAt: string | null;
    trend: number[];
}
