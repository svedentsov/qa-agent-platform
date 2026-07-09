export type JobTriggerType = 'CRON' | 'INTERVAL' | 'ONE_TIME' | 'EVENT';

export type JobStatus = 'PENDING' | 'RUNNING' | 'COMPLETED' | 'WARNING' | 'FAILED' | 'CANCELLED';

export type RetryState = 'NONE' | 'QUEUED' | 'RUNNING_RETRY' | 'EXHAUSTED';

export type RetryStrategy = 'EXPONENTIAL' | 'FIXED' | 'CUSTOM';

export type ScheduleTargetType = 'AGENT' | 'PIPELINE' | 'TMS' | 'KNOWLEDGE' | 'MAINTENANCE' | 'INTEGRATION';

export type ScheduleMappingLevel = 'INFO' | 'WARN' | 'ERROR';

export type ScheduleValidationStatus = 'UNKNOWN' | 'SUCCESS' | 'WARNING' | 'ERROR';

export type ScheduledExecutionMode = 'AGENT' | 'NO_AGENT' | 'GATED_AGENT';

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
    executionMode?: ScheduledExecutionMode | null;
    deterministicHandlerClass?: string | null;
    deterministicParameters?: string | null;
    gateHandlerClass?: string | null;
    gateParameters?: string | null;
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
    targetType?: ScheduleTargetType | null;
    targetName?: string | null;
    mappingLevel?: ScheduleMappingLevel | null;
    owner?: string | null;
    parameterSchemaId?: string | null;
    lastValidationAt?: string | null;
    lastValidationStatus?: ScheduleValidationStatus | null;
    lastValidationMessage?: string | null;
    retryStrategy?: RetryStrategy | null;
    retryInitialDelayMs?: number | null;
    retryMultiplier?: number | null;
    retryMaxDelayMs?: number | null;
    retryDelaySequence?: string | null;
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
    stackTrace?: string | null;
    failureSignature?: string | null;
    failureClusterId?: string | null;
    ownerTeam?: string | null;
    externalService?: string | null;
    externalEndpoint?: string | null;
    nextRetryAt?: string | null;
    retryState?: RetryState | null;
    retryExhaustedAt?: string | null;
    environment?: string | null;
    codeVersion?: string | null;
    gitSha?: string | null;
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
    executionMode?: ScheduledExecutionMode | null;
    deterministicHandlerClass?: string | null;
    deterministicParameters?: string | null;
    gateHandlerClass?: string | null;
    gateParameters?: string | null;
    maxRetries: number | null;
    timeoutMs: number | null;
    enabled: boolean;
    projectId?: string | null;
    pipelineName?: string | null;
    targetType?: ScheduleTargetType | null;
    targetName?: string | null;
    mappingLevel?: ScheduleMappingLevel | null;
    owner?: string | null;
    parameterSchemaId?: string | null;
    retryStrategy?: RetryStrategy | null;
    retryInitialDelayMs?: number | null;
    retryMultiplier?: number | null;
    retryMaxDelayMs?: number | null;
    retryDelaySequence?: string | null;
}

export type UpdateScheduledJobRequest = Partial<Omit<CreateScheduledJobRequest, 'enabled'>> & {
    enabled?: boolean | null;
};

export interface RescheduleJobRequest {
    triggerType?: JobTriggerType | null;
    cronExpression?: string | null;
    intervalMs?: number | null;
    executeAt?: string | null;
    timeZone?: string | null;
    enabled?: boolean | null;
}

export interface ScheduleResourcePoolResponse {
    id: number | null;
    code: string;
    name: string;
    type: string;
    capacityUnits: number;
    warningThresholdPercent: number | null;
    criticalThresholdPercent: number | null;
    enabled: boolean;
    createdAt: string | null;
    updatedAt: string | null;
}

export interface ScheduleResourceRequirementRequest {
    resourceCode: string;
    requiredUnits?: number | null;
    usageMode?: 'SHARED' | 'EXCLUSIVE' | string | null;
    notes?: string | null;
}

export interface ScheduleResourceRequirementResponse {
    id: number | null;
    scheduledJobId: number | null;
    resourceCode: string;
    resourceName: string;
    resourceType: string;
    requiredUnits: number;
    usageMode: 'SHARED' | 'EXCLUSIVE' | string;
    notes: string | null;
}

export interface PageMeta {
    total: number;
    page: number;
    size: number;
    offset: number;
}

export interface RetryPolicyView {
    maxRetries: number | null;
    maxAttempts: number | null;
    strategy: RetryStrategy | null;
    initialDelayMs: number | null;
    multiplier: number | null;
    maxDelayMs: number | null;
    delaySequenceMs: number[];
    humanDescription: string | null;
}

export interface JobActionAvailability {
    canRunNow: boolean;
    canStop: boolean;
    canToggleEnabled: boolean;
    canCopyParameters: boolean;
}

export interface JobScheduleOverview {
    id: number;
    name: string;
    description: string | null;
    triggerType: JobTriggerType;
    cronExpression: string | null;
    cronDescription: string | null;
    intervalMs: number | null;
    executeAt: string | null;
    timeZone: string | null;
    handlerClass: string;
    parameters: string | null;
    executionMode?: ScheduledExecutionMode | null;
    deterministicHandlerClass?: string | null;
    deterministicParameters?: string | null;
    gateHandlerClass?: string | null;
    gateParameters?: string | null;
    status: JobStatus;
    enabled: boolean;
    createdAt: string | null;
    updatedAt: string | null;
    lastExecutionAt: string | null;
    nextExecutionAt: string | null;
    timeoutMs: number | null;
    projectId?: string | null;
    pipelineName?: string | null;
}

export interface LastExecutionView {
    executionId: number;
    status: JobStatus;
    startedAt: string | null;
    finishedAt: string | null;
    durationMs: number | null;
    retryAttempts: number | null;
    retryState: RetryState | null;
    triggerSource: string | null;
    failureType: string | null;
    errorMessage: string | null;
    resultData: string | null;
    environment: string | null;
    codeVersion: string | null;
    gitSha: string | null;
    artifactCount: number | null;
}

export interface NextExecutionView {
    scheduledAt: string;
    localDateTime: string;
    timeZone: string;
    dueInMs: number;
}

export interface ScheduledJobSummaryResponse {
    job: JobScheduleOverview;
    retryPolicy: RetryPolicyView;
    lastExecution: LastExecutionView | null;
    nextExecution: NextExecutionView | null;
    actions: JobActionAvailability;
    generatedAt: string;
}

export interface JobExecutionHistoryRow {
    executionId: number;
    scheduledJobId: number;
    status: JobStatus;
    startedAt: string | null;
    finishedAt: string | null;
    durationMs: number | null;
    retryAttempts: number | null;
    retryState: RetryState | null;
    triggerSource: string | null;
    resultData: string | null;
    errorMessage: string | null;
    failureType: string | null;
    timedOut: boolean | null;
    artifactCount: number | null;
}

export interface JobExecutionHistoryResponse {
    scheduledJobId: number;
    from: string | null;
    to: string | null;
    status: string | null;
    items: JobExecutionHistoryRow[];
    page: PageMeta;
}

export interface ExecutionAttemptTimelineItem {
    attemptNumber: number | null;
    primaryAttempt: boolean;
    status: JobStatus;
    startedAt: string | null;
    finishedAt: string | null;
    durationMs: number | null;
    errorMessage: string | null;
    failureType: string | null;
    timedOut: boolean | null;
}

export interface JobExecutionArtifactResponse {
    id: number;
    jobExecutionId: number;
    fileName: string;
    contentType: string | null;
    sizeBytes: number | null;
    storageUri: string | null;
    checksum: string | null;
    createdAt: string;
}

export interface JobExecutionDetailResponse {
    executionId: number;
    scheduledJobId: number;
    jobName: string | null;
    handlerClass: string | null;
    status: JobStatus;
    scheduledAt: string | null;
    startedAt: string | null;
    finishedAt: string | null;
    durationMs: number | null;
    queueDelayMs: number | null;
    retryAttempts: number | null;
    retryState: RetryState | null;
    timedOut: boolean | null;
    triggerSource: string | null;
    failureType: string | null;
    errorMessage: string | null;
    resultData: string | null;
    stackTrace: string | null;
    failureSignature: string | null;
    failureClusterId: string | null;
    ownerTeam: string | null;
    externalService: string | null;
    externalEndpoint: string | null;
    nextRetryAt: string | null;
    retryExhaustedAt: string | null;
    environment: string | null;
    codeVersion: string | null;
    gitSha: string | null;
    attempts: ExecutionAttemptTimelineItem[];
    artifacts: JobExecutionArtifactResponse[];
}

export interface JobExecutionLogEntryResponse {
    id: number;
    jobExecutionId: number;
    timestamp: string;
    level: string;
    message: string;
    source: string | null;
    sequenceNumber: number;
}

export interface JobExecutionLogResponse {
    jobExecutionId: number;
    items: JobExecutionLogEntryResponse[];
    page: PageMeta;
}

export interface ScheduleAuditEventResponse {
    id: number;
    scheduledJobId: number;
    jobExecutionId: number | null;
    action: string;
    actor: string | null;
    source: string | null;
    message: string | null;
    metadata: string | null;
    createdAt: string;
}

export interface ScheduleAuditResponse {
    scheduledJobId: number;
    items: ScheduleAuditEventResponse[];
    page: PageMeta;
}

export interface ScheduleParameterCopyResponse {
    scheduledJobId: number;
    parameters: string | null;
    copiedAt: string;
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
    hint?: string | null;
    thresholdWarning?: number | null;
    thresholdCritical?: number | null;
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
    status: JobStatus | string | null;
    enabled: boolean;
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
    handlerClass: string | null;
    scheduledJobIds: number[];
    scheduleNames: string[];
    reason: string;
    estimatedLoad: number | null;
    resourceCodes: string[];
    conflictType: string | null;
    recommendation: string | null;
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
    impact: string | null;
    effort: string | null;
    relatedScheduleIds: number[];
}

export interface ScheduleDashboardRow {
    scheduledJobId: number;
    name: string;
    handlerClass: string;
    status: JobStatus | string | null;
    enabled: boolean;
    reliability: number | null;
    failedRuns: number;
    totalRuns: number;
    averageDurationMs: number | null;
    p95DurationMs: number | null;
    nextExecutionAt: string | null;
    trend: number[];
    lastFailureType: string | null;
    lastError: string | null;
    ownerTeam: string | null;
    retryState: RetryState | string | null;
    timeoutMs: number | null;
    cost: number | null;
    costPerSuccessfulRun: number | null;
}

export interface ScheduleTimelineResponse {
    windowStart: string;
    windowEnd: string;
    generatedAt: string;
    now: string;
    timeZone: string;
    bucketMinutes: number;
    groups: ScheduleTimelineGroup[];
    intervals: ScheduleTimelineInterval[];
    conflicts: ScheduleTimelineConflict[];
    resourceUtilization: ScheduleTimelineResourceUtilization[];
    filters: ScheduleTimelineFilterOptions;
    summary: ScheduleTimelineSummary;
}

export interface ScheduleTimelineGroup {
    id: string;
    label: string;
    targetType: string;
    totalJobs: number;
    totalItems: number;
    items: ScheduleTimelineItem[];
}

export interface ScheduleTimelineItem {
    itemId: string;
    scheduledJobId: number;
    executionId: number | null;
    name: string;
    description: string | null;
    groupId: string;
    targetType: ScheduleTargetType | null;
    targetName: string | null;
    handlerClass: string | null;
    executionMode?: ScheduledExecutionMode | null;
    triggerType: JobTriggerType;
    triggerLabel: string;
    scheduledAt: string;
    estimatedEndAt: string;
    localStart: string;
    localEnd: string;
    estimatedDurationMs: number;
    durationEstimated: boolean;
    status: JobStatus;
    enabled: boolean;
    severity: 'success' | 'warning' | 'critical' | 'info' | 'neutral' | string;
    warnings: ScheduleWarning[];
    actions: ScheduleTimelineItemAction[];
    resourceRequirements?: ScheduleResourceRequirementResponse[];
    laneIndex?: number;
    laneCount?: number;
    blockingConflictCount?: number;
    actionAvailabilityReason?: string | null;
}

export interface ScheduleTimelineItemAction {
    id: 'run_now' | 'cancel' | 'toggle' | 'details' | string;
    label: string;
    enabled: boolean;
    reason: string | null;
}

export interface ScheduleTimelineInterval {
    intervalStart: string;
    intervalEnd: string;
    localStart: string;
    localEnd: string;
    totalItems: number;
    conflictCount: number;
    severity: 'success' | 'warning' | 'critical' | 'info' | 'neutral' | string;
    itemIds: string[];
}

export interface ScheduleTimelineConflict {
    id: string;
    conflictAt: string;
    startAt: string;
    endAt: string;
    reason: string;
    severity: 'warning' | 'critical' | string;
    handlerClass: string | null;
    targetKey: string | null;
    scheduledJobIds: number[];
    scheduleNames: string[];
    estimatedLoad: number | null;
    recommendation: string | null;
    conflictType?: string | null;
    resourceCodes?: string[];
    affectedResourceCount?: number;
    overlapDurationMs?: number | null;
    primaryAction?: string | null;
    humanRecommendation?: string | null;
}

export interface ScheduleTimelineResourceUtilization {
    id: string;
    resourceCode?: string;
    name: string;
    type: string;
    bucketStart: string;
    bucketEnd: string;
    utilizationPercent: number | null;
    usedUnits?: number;
    availableUnits?: number;
    activeItems: number;
    capacity: number;
    thresholdPercent?: number | null;
    estimated: boolean;
    severity: 'success' | 'warning' | 'critical' | 'neutral' | string;
    contributingItemIds?: string[];
}

export interface ScheduleTimelineFilterOptions {
    statuses: string[];
    handlers: string[];
    triggerTypes: string[];
    targetTypes: string[];
    projects: string[];
}

export interface ScheduleTimelineSummary {
    totalJobs: number;
    enabledJobs: number;
    totalItems: number;
    conflictCount: number;
    warningCount: number;
    criticalCount: number;
}

export interface ScheduleFailureDashboardResponse {
    windowStart: string;
    windowEnd: string;
    generatedAt: string;
    kpis: FailureKpi[];
    rows: FailedScheduledJobRow[];
    selectedFailure: ScheduledJobFailureDetail | null;
    page: FailurePageMeta;
}

export interface FailureKpi {
    id: string;
    title: string;
    value: number | null;
    unit: string;
    delta: number | null;
    direction: 'improved' | 'degraded' | 'flat' | string;
    severity: 'success' | 'warning' | 'critical' | 'neutral' | string;
    dataQuality: 'ok' | 'no_data' | string;
    hint: string | null;
}

export interface FailedScheduledJobRow {
    executionId: number;
    scheduledJobId: number;
    jobName: string;
    handlerClass: string;
    status: JobStatus;
    failureType: string | null;
    lastError: string | null;
    retryAttempts: number | null;
    maxRetries: number | null;
    retryExhausted: boolean;
    retryState: RetryState | null;
    nextRetryAt: string | null;
    timeoutMs: number | null;
    nextExecutionAt: string | null;
    ownerTeam: string | null;
    failureClusterId: string | null;
    severity: 'success' | 'warning' | 'critical' | 'neutral' | string;
    availableActions: FailureAction[];
}

export interface ScheduledJobFailureDetail {
    executionId: number;
    scheduledJobId: number;
    jobName: string;
    handlerClass: string;
    status: JobStatus;
    failureType: string | null;
    lastError: string | null;
    errorMessage: string | null;
    stackTrace: string | null;
    resultData: string | null;
    failureClusterId: string | null;
    failureSignature: string | null;
    externalService: string | null;
    externalEndpoint: string | null;
    ownerTeam: string | null;
    firstSeenAt: string | null;
    lastSeenAt: string | null;
    frequency: number;
    similarFailuresCount: number;
    retryAttempts: number | null;
    maxRetries: number | null;
    retryExhausted: boolean;
    retryState: RetryState | null;
    timeoutMs: number | null;
    nextRetryAt: string | null;
    retryExhaustedAt: string | null;
    retryHistory: RetryHistoryItem[];
    relatedExecutions: RelatedExecution[];
    availableActions: FailureAction[];
}

export interface RetryHistoryItem {
    attemptNumber: number | null;
    status: JobStatus;
    startedAt: string | null;
    finishedAt: string | null;
    durationMs: number | null;
    errorMessage: string | null;
    failureType: string | null;
    timedOut: boolean | null;
}

export interface RelatedExecution {
    executionId: number;
    scheduledJobId: number;
    jobName: string;
    status: JobStatus;
    startedAt: string | null;
    failureType: string | null;
    errorMessage: string | null;
}

export interface FailureAction {
    id: 'retry_now' | 'cancel' | 'increase_timeout' | 'escalate' | 'create_issue' | string;
    label: string;
    enabled: boolean;
    reason: string | null;
}

export interface FailurePageMeta {
    totalRows: number;
    limit: number;
    offset: number;
}

export interface ScheduleFailureActionResponse {
    action: string;
    status: string;
    message: string;
    executionId: number | null;
    scheduledJobId: number | null;
    updatedAt: string;
}

export interface ParameterSchemaField {
    name: string;
    type: string;
    required: boolean;
    description: string | null;
    defaultValue: unknown;
    allowedValues: string[];
    min: number | null;
    max: number | null;
}

export interface ScheduledJobHandlerDescriptor {
    id: string;
    className: string;
    displayName: string;
    description: string;
    category: string;
    enabled: boolean;
    allowAdditionalParameters: boolean;
    parameterSchema: ParameterSchemaField[];
    targetType: ScheduleTargetType | null;
    targetName: string | null;
    level: ScheduleMappingLevel | null;
    owner: string | null;
    schemaId: string | null;
    schemaVersion: string | null;
    jsonSchema: string | null;
    samplePayload: string | null;
    requiredInputs: string[];
}

export interface ScheduleMappingRow {
    jobId: number;
    jobName: string;
    description: string | null;
    handlerClass: string;
    targetType: ScheduleTargetType | null;
    targetName: string | null;
    targetDisplayName: string | null;
    level: ScheduleMappingLevel | null;
    parameterSchemaId: string | null;
    requiredInputsCount: number;
    lastValidationAt: string | null;
    lastValidationStatus: ScheduleValidationStatus | null;
    lastValidationMessage: string | null;
    owner: string | null;
    enabled: boolean;
    status: JobStatus;
}

export interface ScheduleMappingExecution {
    executionId: number;
    status: JobStatus;
    startedAt: string | null;
    finishedAt: string | null;
    durationMs: number | null;
    triggerSource: string | null;
    errorMessage: string | null;
}

export interface RelatedScheduleMapping {
    jobId: number;
    jobName: string;
    cronExpression: string | null;
    timeZone: string | null;
    enabled: boolean;
    status: JobStatus;
}

export interface ScheduleMappingDetail {
    mapping: ScheduleMappingRow;
    handlerContract: ScheduledJobHandlerDescriptor | null;
    jsonSchema: string | null;
    samplePayload: string | null;
    requiredInputs: string[];
    missingInputs: string[];
    relatedSchedules: RelatedScheduleMapping[];
    recentExecutions: ScheduleMappingExecution[];
}

export interface ScheduleMappingValidationResponse {
    jobId: number;
    status: ScheduleValidationStatus;
    message: string;
    validatedAt: string;
    missingInputs: string[];
}
