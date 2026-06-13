export interface KnowledgePage {
    id?: string;
    title: string;
    content: string;
    status?: 'PENDING' | 'INDEXING' | 'SUCCESS' | 'FAILED';
    errorMessage?: string;
    sourceFileId?: string;
    sourcePageId?: string;
    decompositionCategoryId?: string | null;
    decompositionCategoryKey?: string | null;
    artifactPayload?: Record<string, any>;
    sourceFragmentId?: string;
    sourceFragmentType?: string;
    sourcePath?: string;
    sourceOrder?: number;
    sourceContentHash?: string;
    decompositionRunId?: string;
    testModelSource?: boolean;
    requirementType?: string;
    requirementPriority?: string;
    classificationConfidence?: number;
    classificationReason?: string;
    spaceId?: string;
    createdAt?: string;
    updatedAt?: string;
}

export type KnowledgePageTreeItemType = 'PAGE' | 'FILE' | 'FOLDER';

export interface KnowledgePageTreeNode {
    id: string;
    spaceId: string;
    parentId?: string | null;
    itemType: KnowledgePageTreeItemType;
    itemId?: string | null;
    title: string;
    status?: 'PENDING' | 'INDEXING' | 'SUCCESS' | 'FAILED';
    errorMessage?: string;
    sortOrder: number;
    size?: number;
    sourceFileId?: string;
    sourcePageId?: string;
    sourceFragmentType?: string;
    testModelSource?: boolean;
    requirementType?: string;
    requirementPriority?: string;
    classificationConfidence?: number;
    createdAt?: string;
    updatedAt?: string;
    children: KnowledgePageTreeNode[];
}

export interface CreatePageTreeNodeRequest {
    spaceId?: string | null;
    parentId?: string | null;
    itemType?: KnowledgePageTreeItemType;
    itemId?: string | null;
    title?: string;
    sortOrder?: number;
}

export interface MovePageTreeNodeRequest {
    parentId?: string | null;
    sortOrder?: number;
}

export interface UpdateKnowledgePageTitleRequest {
    title: string;
}

export type KnowledgeDecompositionCategoryScope = 'GLOBAL' | 'SPACE' | 'PROJECT';

export interface KnowledgeDecompositionCategory {
    id: string;
    key: string;
    name: string;
    description: string;
    formationRules?: string | null;
    outputTemplate?: Record<string, any>;
    validationRules?: Record<string, any>;
    matchingHints?: Record<string, any>;
    examples?: any;
    defaultFragmentType: string;
    defaultRequirementType?: string | null;
    defaultPriority?: string | null;
    enabled: boolean;
    sortOrder: number;
    scopeType: KnowledgeDecompositionCategoryScope;
    spaceId?: string | null;
    projectId?: string | null;
    createdAt?: string | null;
    updatedAt?: string | null;
}

export interface KnowledgeDecompositionCategoryConflict {
    categoryKey?: string | null;
    categoryName?: string | null;
    conflictType: string;
    field: string;
    value: string;
    message: string;
}

export interface UpsertKnowledgeDecompositionCategoryRequest {
    key: string;
    name: string;
    description: string;
    formationRules?: string | null;
    outputTemplate?: Record<string, any>;
    validationRules?: Record<string, any>;
    matchingHints?: Record<string, any>;
    examples?: any;
    defaultFragmentType: string;
    defaultRequirementType?: string | null;
    defaultPriority?: string | null;
    enabled?: boolean;
    sortOrder?: number | null;
    scopeType?: KnowledgeDecompositionCategoryScope;
    spaceId?: string | null;
    projectId?: string | null;
}

export interface UpdateKnowledgeDecompositionCategoryEnabledRequest {
    enabled: boolean;
}

export interface ReorderKnowledgeDecompositionCategoriesRequest {
    categoryIds: string[];
}

export interface KnowledgeDecompositionCategoryValidationResult {
    valid: boolean;
    errors: string[];
    warnings: string[];
    fieldErrors?: Record<string, string[]>;
    conflicts?: KnowledgeDecompositionCategoryConflict[];
}

export interface KnowledgeDecompositionCategorySimulationRequest {
    text: string;
    spaceId?: string | null;
    projectId?: string | null;
    payload?: Record<string, any>;
}

export interface KnowledgeDecompositionCategorySimulationResponse {
    categoryKey?: string | null;
    categoryName?: string | null;
    score: number;
    reason: string;
    matchedKeywords: string[];
    matchedPatterns: string[];
    extractedPayload: Record<string, any>;
    requiredFields: string[];
    missingRequiredFields: string[];
    warnings: string[];
    conflicts: KnowledgeDecompositionCategoryConflict[];
}

export interface KnowledgeDecompositionCategoryDiff {
    field: string;
    currentValue?: any;
    snapshotValue?: any;
    changeType: 'ADDED' | 'REMOVED' | 'CHANGED' | string;
}

export interface KnowledgeDecompositionCategoryVersion {
    versionId: string;
    runId?: string | null;
    source: 'CURRENT' | 'RUN_SNAPSHOT' | string;
    label: string;
    specVersion?: string | null;
    specHash: string;
    capturedAt?: string | null;
    spec: Record<string, any>;
    diffFromCurrent: KnowledgeDecompositionCategoryDiff[];
}

export interface KnowledgeDecompositionCategoryVersionHistory {
    categoryId: string;
    categoryKey: string;
    currentSpecHash: string;
    versions: KnowledgeDecompositionCategoryVersion[];
}

export interface RollbackKnowledgeDecompositionCategoryRequest {
    runId: string;
    specHash: string;
}

export interface SuggestKnowledgeDecompositionCategoryRequest {
    categoryId?: string | null;
    spaceId?: string | null;
    seedText?: string | null;
    goal?: string | null;
}

export interface KnowledgeDecompositionCategorySuggestionResponse {
    suggestion: UpsertKnowledgeDecompositionCategoryRequest;
    rationale: string[];
    warnings: string[];
    conflicts: KnowledgeDecompositionCategoryConflict[];
}

export interface KnowledgeDecompositionCategoryMetadata {
    fragmentTypes: string[];
    requirementTypes: string[];
    priorities: string[];
    scopeTypes: KnowledgeDecompositionCategoryScope[];
}

export type KnowledgeDecompositionProfileStatus = 'DRAFT' | 'ACTIVE' | 'ARCHIVED';

export interface KnowledgeDecompositionProfileVersion {
    id: string;
    profileId: string;
    version: number;
    status: KnowledgeDecompositionProfileStatus;
    config: Record<string, any>;
    createdBy?: string | null;
    createdAt?: string | null;
}

export interface KnowledgeDecompositionProfile {
    id: string;
    name: string;
    description?: string | null;
    domain?: string | null;
    status: KnowledgeDecompositionProfileStatus;
    publishedVersionId?: string | null;
    publishedVersion?: KnowledgeDecompositionProfileVersion | null;
    createdBy?: string | null;
    createdAt?: string | null;
    updatedAt?: string | null;
}

export interface CreateKnowledgeDecompositionProfileRequest {
    name: string;
    description?: string | null;
    domain?: string | null;
    config?: Record<string, any>;
    publish?: boolean;
}

export interface UpdateKnowledgeDecompositionProfileRequest {
    name: string;
    description?: string | null;
    domain?: string | null;
    status: KnowledgeDecompositionProfileStatus;
}

export interface CreateKnowledgeDecompositionProfileVersionRequest {
    config: Record<string, any>;
    publish?: boolean;
}

export interface CloneKnowledgeDecompositionProfileRequest {
    name?: string | null;
    publish?: boolean;
}

export type KnowledgeDecompositionSourceType = 'FILE' | 'PAGE';
export type KnowledgeDecompositionRunStatus = 'QUEUED' | 'RUNNING' | 'COMPLETED' | 'FAILED' | 'CANCELLED';
export type KnowledgeDecompositionRunMode = 'PREVIEW' | 'PERSIST' | 'REGENERATE' | 'GENERATE_DRAFTS' | 'REVIEW_ONLY';
export type KnowledgeDecompositionQualityStatus = 'PASS' | 'PASS_WITH_WARNINGS' | 'REQUIRES_REVIEW' | 'FAIL';
export type KnowledgeAgentLevel = 'L4_ORCHESTRATOR' | 'L3_SPECIALIST' | 'L2_TOOL';

export interface KnowledgeAgentDefinition {
    id: string;
    configKey: string;
    level: KnowledgeAgentLevel;
    category: string;
    name: string;
    purpose: string;
    output: string;
    instruction: string;
    enabledByDefault: boolean;
}

export interface KnowledgeDecompositionRun {
    id: string;
    fileId?: string | null;
    sourceType: KnowledgeDecompositionSourceType;
    sourceId: string;
    spaceId?: string | null;
    profileId?: string | null;
    profileVersionId?: string | null;
    runMode?: KnowledgeDecompositionRunMode;
    previewOnly?: boolean;
    generateDrafts?: boolean;
    status: KnowledgeDecompositionRunStatus;
    requestedBy?: string | null;
    totalFragments: number;
    createdCount: number;
    updatedCount: number;
    skippedCount: number;
    errorCount: number;
    errorMessage?: string | null;
    qualityStatus?: KnowledgeDecompositionQualityStatus | null;
    qualityScore?: number | null;
    tokenInput?: number;
    tokenOutput?: number;
    llmCostEstimate?: number | null;
    categorySnapshotCount?: number;
    categorySnapshotHash?: string | null;
    categorySnapshot?: KnowledgeDecompositionRunCategorySnapshot[];
    startedAt?: string | null;
    completedAt?: string | null;
    cancelledAt?: string | null;
    approvedBy?: string | null;
    approvedAt?: string | null;
    createdAt?: string | null;
    updatedAt?: string | null;
}

export interface KnowledgeDecompositionRunCategorySnapshot {
    key: string;
    name?: string | null;
    defaultFragmentType?: string | null;
    specVersion?: string | null;
    specHash?: string | null;
}

export interface StartKnowledgeDecompositionRunRequest {
    spaceId?: string | null;
    previewOnly?: boolean;
    generateDrafts?: boolean;
    runMode?: KnowledgeDecompositionRunMode;
    overrideConfig?: Record<string, any>;
    profileId?: string | null;
    profileVersionId?: string | null;
}

export interface KnowledgeAnalysisFragment {
    id: string;
    runId: string;
    knowledgePageId?: string | null;
    sourcePageId?: string | null;
    sourceFileId?: string | null;
    categoryId?: string | null;
    categoryKey?: string | null;
    fragmentId: string;
    fragmentType: string;
    title: string;
    content: string;
    sourcePath?: string | null;
    sourceOrder?: number | null;
    sourceSnippet?: string | null;
    contentHash?: string | null;
    testModelSource?: boolean;
    priority?: string | null;
    confidence?: number | null;
    testabilityScore?: number | null;
    riskScore?: number | null;
    reviewStatus?: 'PENDING' | 'ACCEPTED' | 'REJECTED' | 'NEEDS_CHANGES';
    metadata?: Record<string, any>;
    artifactPayload?: Record<string, any>;
    createdAt?: string | null;
    updatedAt?: string | null;
}

export interface UpdateKnowledgeAnalysisFragmentReviewRequest {
    reviewStatus?: 'PENDING' | 'ACCEPTED' | 'REJECTED' | 'NEEDS_CHANGES';
    title?: string;
    content?: string;
    sourceSnippet?: string | null;
    sourcePath?: string | null;
    categoryId?: string | null;
    categoryKey?: string | null;
    fragmentType?: string;
    priority?: string | null;
    artifactPayload?: Record<string, any>;
    testModelSource?: boolean;
    confidence?: number | null;
    testabilityScore?: number | null;
    riskScore?: number | null;
    reviewComment?: string | null;
}

export interface BulkReviewKnowledgeAnalysisFragmentsRequest {
    fragmentIds?: string[];
    reviewStatus: 'PENDING' | 'ACCEPTED' | 'REJECTED' | 'NEEDS_CHANGES';
    reviewComment?: string | null;
    categoryId?: string | null;
    categoryKey?: string | null;
    fragmentType?: string | null;
    priority?: string | null;
    testModelSource?: boolean | null;
}

export interface MergeKnowledgeAnalysisFragmentsRequest {
    fragmentIds: string[];
    title?: string | null;
    content?: string | null;
    categoryId?: string | null;
    categoryKey?: string | null;
    artifactPayload?: Record<string, any>;
    reviewStatus?: 'PENDING' | 'ACCEPTED' | 'REJECTED' | 'NEEDS_CHANGES';
    reviewComment?: string | null;
}

export interface SplitKnowledgeAnalysisFragmentPart {
    title?: string | null;
    content?: string | null;
    sourceSnippet?: string | null;
    sourcePath?: string | null;
    categoryId?: string | null;
    categoryKey?: string | null;
    fragmentType?: string | null;
    priority?: string | null;
    artifactPayload?: Record<string, any>;
}

export interface SplitKnowledgeAnalysisFragmentRequest {
    parts: SplitKnowledgeAnalysisFragmentPart[];
    reviewStatus?: 'PENDING' | 'ACCEPTED' | 'REJECTED' | 'NEEDS_CHANGES';
    reviewComment?: string | null;
}

export interface KnowledgeAnalysisFragmentRelation {
    id: string;
    runId: string;
    sourceFragmentId: string;
    targetFragmentId: string;
    relationType: string;
    confidence?: number | null;
    reason?: string | null;
    createdAt?: string | null;
}

export interface KnowledgeDecompositionRunEvent {
    id: string;
    runId: string;
    stage: string;
    status: string;
    message?: string | null;
    payload?: Record<string, any>;
    createdAt?: string | null;
}

export interface KnowledgeDecompositionQualitySummary {
    qualityStatus: KnowledgeDecompositionQualityStatus;
    qualityScore: number;
    totalFragments: number;
    testModelSourceCount: number;
    averageConfidence: number;
    averageTestability: number;
    averageRisk: number;
    countsByType: Record<string, number>;
    countsByCategory?: Record<string, number>;
    missingCategoryCount?: number;
    categoryValidationIssueCount?: number;
    categoryQuality?: KnowledgeDecompositionCategoryQuality[];
    reviewPendingCount?: number;
    reviewAcceptedCount?: number;
    reviewRejectedCount?: number;
    needsChangesCount?: number;
    highRiskCount?: number;
    lowTestabilityCount?: number;
    missingCitationCount?: number;
    duplicateCount?: number;
    duplicateRate?: number;
    citationIntegrity?: number;
    estimatedLlmCost?: number;
    extractionMode?: string;
    fallbackUsed?: boolean;
    blockingIssues?: string[];
    warnings: string[];
    recommendations?: string[];
}

export interface KnowledgeDecompositionCategoryQuality {
    categoryKey: string;
    categoryName: string;
    fragmentCount: number;
    coverage: number;
    averageConfidence: number;
    averageTestability: number;
    averageRisk: number;
    weakConfidenceCount: number;
    missingRequiredFieldCount: number;
    issues: string[];
    recommendations: string[];
}

export interface KnowledgeDecompositionQualityVerdict {
    readinessStatus: 'READY_FOR_TEST_DESIGN' | 'READY_WITH_WARNINGS' | 'NEEDS_HUMAN_REVIEW' | 'BLOCKED' | string;
    message: string;
    readyForDraftGeneration: boolean;
    readyForPersist: boolean;
    recommendedActions: string[];
}

export interface KnowledgeDecompositionPerformanceGuardrails {
    sourceCharacters: number;
    actualFragments: number;
    maxRecommendedFragments: number;
    recommendedMaxSectionChars: number;
    largeDocument: boolean;
    exceedsFragmentLimit: boolean;
    resumeRecommended: boolean;
    warnings: string[];
}

export interface KnowledgeDecompositionAgentEvaluationRow {
    agentKey: string;
    agentName: string;
    signalCount: number;
    averageConfidence: number;
    lowConfidenceCount: number;
    warningCount: number;
    verdict: string;
}

export interface KnowledgeDecompositionAgentEvaluationSummary {
    agents: KnowledgeDecompositionAgentEvaluationRow[];
    recommendations: string[];
}

export interface KnowledgeDecompositionGoldenDatasetEvaluation {
    matchedDatasetId?: string | null;
    matchedDatasetName?: string | null;
    expectedTypeCoverage: number;
    missingExpectedTypes: string[];
    expectedCategoryCoverage?: number;
    missingExpectedCategories?: string[];
    duplicateRatePassed: boolean;
    traceabilityPassed: boolean;
    recommendations: string[];
}

export interface KnowledgeDecompositionPreviewRequest {
    spaceId?: string | null;
    overrideConfig?: Record<string, any>;
    generateDrafts?: boolean;
    profileId?: string | null;
    profileVersionId?: string | null;
}

export interface KnowledgeDecompositionPreviewResponse {
    run: KnowledgeDecompositionRun;
    quality: KnowledgeDecompositionQualitySummary;
    verdict?: KnowledgeDecompositionQualityVerdict | null;
    performanceGuardrails?: KnowledgeDecompositionPerformanceGuardrails | null;
    agentEvaluation?: KnowledgeDecompositionAgentEvaluationSummary | null;
    goldenDatasetEvaluation?: KnowledgeDecompositionGoldenDatasetEvaluation | null;
    fragments: KnowledgeAnalysisFragment[];
    events: KnowledgeDecompositionRunEvent[];
}

export interface ArtifactAgentTemplate {
    id: string;
    key: string;
    name: string;
    description?: string | null;
    artifactType: string;
    inputPolicy?: Record<string, any>;
    artifactContractId?: string | null;
    reviewPolicy?: Record<string, any>;
    publishPolicy?: Record<string, any>;
    skillKeys?: string[];
    validatorKeys?: string[];
    enabled?: boolean;
    scopeType?: string | null;
    spaceId?: string | null;
    projectId?: string | null;
    createdBy?: string | null;
    createdAt?: string | null;
    updatedAt?: string | null;
}

export interface UpsertArtifactAgentTemplateRequest {
    key?: string;
    name?: string;
    description?: string | null;
    artifactType?: string;
    artifactContractId?: string | null;
    inputPolicy?: Record<string, any>;
    reviewPolicy?: Record<string, any>;
    publishPolicy?: Record<string, any>;
    skillKeys?: string[];
    validatorKeys?: string[];
    enabled?: boolean;
    scopeType?: string | null;
    spaceId?: string | null;
    projectId?: string | null;
}

export interface ArtifactAgentFeatureFlag {
    key: string;
    enabled: boolean;
    description?: string | null;
    metadata?: Record<string, any>;
    updatedAt?: string | null;
}

export interface UpdateArtifactAgentFeatureFlagRequest {
    enabled?: boolean;
    metadata?: Record<string, any>;
}

export interface ArtifactAgentSkill {
    id: string;
    key: string;
    name: string;
    description?: string | null;
    skillType: string;
    inputContract?: Record<string, any>;
    outputContract?: Record<string, any>;
    status: string;
    scopeType?: string | null;
    spaceId?: string | null;
    projectId?: string | null;
    latestVersion?: ArtifactAgentSkillVersion | null;
    createdAt?: string | null;
    updatedAt?: string | null;
}

export interface ArtifactAgentSkillVersion {
    id: string;
    skillId: string;
    version: string;
    instruction: string;
    examples?: any;
    tests?: any;
    changelog?: string | null;
    status: string;
    createdAt?: string | null;
    updatedAt?: string | null;
}

export interface ArtifactAgentSkillVersionChangeReport {
    skillId: string;
    fromVersionId: string;
    toVersionId: string;
    fromVersion: string;
    toVersion: string;
    instructionChanged?: boolean;
    examplesChanged?: boolean;
    testsChanged?: boolean;
    statusChanged?: boolean;
    changelogChanged?: boolean;
    changeCategories?: string[];
    summary?: Record<string, any>;
}

export interface UpsertArtifactAgentSkillRequest {
    key?: string;
    name?: string;
    description?: string | null;
    skillType?: string;
    inputContract?: Record<string, any>;
    outputContract?: Record<string, any>;
    status?: string;
    scopeType?: string | null;
    spaceId?: string | null;
    projectId?: string | null;
    version?: string;
    instruction?: string | null;
    examples?: any[];
    tests?: any[];
    changelog?: string | null;
}

export interface ArtifactAgentValidator {
    id: string;
    key: string;
    name: string;
    description?: string | null;
    validatorType: string;
    severity: string;
    blocking?: boolean;
    gateProfile?: ArtifactValidatorGateProfile | null;
    ruleConfig?: Record<string, any>;
    inputContract?: Record<string, any>;
    status: string;
    scopeType?: string | null;
    spaceId?: string | null;
    projectId?: string | null;
    createdAt?: string | null;
    updatedAt?: string | null;
}

export interface ArtifactValidatorGateProfile {
    validationMode: string;
    gateMode: string;
    draftQuality?: boolean | null;
    reviewGate?: boolean | null;
    publishGate?: boolean | null;
    publishOnly?: boolean | null;
    blocksPreview?: boolean | null;
    blocksReview?: boolean | null;
    blocksPublish?: boolean | null;
}

export interface ArtifactAgentReadinessSummary {
    totalTemplates: number;
    readyTemplates: number;
    warningTemplates: number;
    blockedTemplates: number;
    missingContractSchemas: number;
    missingSkillOutputContracts: number;
    missingBlockingValidators: number;
    missingDraftGates: number;
    missingReviewGates: number;
    missingPublishGates: number;
    strictSchemaTemplates: number;
}

export interface ArtifactAgentTemplateReadiness {
    templateId: string;
    templateKey: string;
    templateName: string;
    artifactType: string;
    status: string;
    score: number;
    strictSchemaReady: boolean;
    responseFormat: string;
    contractFieldCount: number;
    selectedSkillCount: number;
    skillsWithOutputContract: number;
    selectedValidatorCount: number;
    blockingValidatorCount: number;
    draftGateCount: number;
    reviewGateCount: number;
    publishGateCount: number;
    issues: string[];
    warnings: string[];
}

export interface ArtifactAgentReadinessReport {
    generatedAt: string;
    summary: ArtifactAgentReadinessSummary;
    templates: ArtifactAgentTemplateReadiness[];
}

export interface UpsertArtifactAgentValidatorRequest {
    key?: string;
    name?: string;
    description?: string | null;
    validatorType?: string;
    severity?: string;
    blocking?: boolean;
    ruleConfig?: Record<string, any>;
    inputContract?: Record<string, any>;
    status?: string;
    scopeType?: string | null;
    spaceId?: string | null;
    projectId?: string | null;
}

export interface ArtifactAgentContract {
    id: string;
    artifactType: string;
    schemaVersion: string;
    jsonSchema?: Record<string, any>;
    renderTemplate?: string | null;
    examples?: any;
    status: string;
    createdAt?: string | null;
    updatedAt?: string | null;
}

export interface ArtifactAgentRun {
    id: string;
    templateId: string;
    artifactType: string;
    idempotencyKey?: string | null;
    sourceRefs?: any;
    decompositionRunIds?: any;
    selectedFragmentIds?: any;
    skillSnapshot?: any;
    validatorSnapshot?: any;
    contractSnapshot?: Record<string, any>;
    requestOptions?: Record<string, any>;
    status: string;
    qualityStatus?: string | null;
    qualityScore?: number | null;
    tokenInput?: number | null;
    tokenOutput?: number | null;
    costEstimate?: number | null;
    errorMessage?: string | null;
    startedAt?: string | null;
    completedAt?: string | null;
    requestedBy?: string | null;
    createdAt?: string | null;
    updatedAt?: string | null;
}

export interface StartArtifactDecompositionBatchRequest {
    sourcePageId: string;
    templateIds?: string[];
    options?: Record<string, any>;
}

export interface ArtifactDecompositionBatchRun {
    id: string;
    batchId: string;
    templateId: string;
    templateKey?: string | null;
    templateName?: string | null;
    artifactType?: string | null;
    ordinal: number;
    runId?: string | null;
    status: string;
    errorMessage?: string | null;
    createdAt?: string | null;
    updatedAt?: string | null;
}

export interface ArtifactBatchStageTiming {
    stage: string;
    label: string;
    startedAt?: string | null;
    completedAt?: string | null;
    durationSeconds?: number | null;
    running?: boolean | null;
}

export interface ArtifactBatchTemplateTiming {
    runId?: string | null;
    templateKey?: string | null;
    templateName?: string | null;
    artifactType?: string | null;
    status?: string | null;
    queuedAt?: string | null;
    startedAt?: string | null;
    completedAt?: string | null;
    queuedSeconds?: number | null;
    durationSeconds?: number | null;
    running?: boolean | null;
}

export interface ArtifactDecompositionBatch {
    id: string;
    sourcePageId: string;
    sourcePageTitle?: string | null;
    sourceContentHash?: string | null;
    decompositionRunId?: string | null;
    idempotencyKey?: string | null;
    status: string;
    stage?: string | null;
    totalRuns: number;
    queuedRuns: number;
    runningRuns: number;
    previewReadyRuns: number;
    needsReviewRuns: number;
    failedRuns: number;
    cancelledRuns: number;
    completedRuns?: number | null;
    progressPercent?: number | null;
    activeRunId?: string | null;
    activeTemplateKey?: string | null;
    activeTemplateName?: string | null;
    activeArtifactType?: string | null;
    lastActivityAt?: string | null;
    elapsedSeconds?: number | null;
    stale?: boolean | null;
    staleSeconds?: number | null;
    staleThresholdSeconds?: number | null;
    activityLabel?: string | null;
    stageTimings?: ArtifactBatchStageTiming[];
    templateTimings?: ArtifactBatchTemplateTiming[];
    averageRunSeconds?: number | null;
    maxRunSeconds?: number | null;
    runIds: string[];
    items?: ArtifactDecompositionBatchRun[];
    runs: ArtifactAgentRun[];
    options?: Record<string, any>;
    requestedBy?: string | null;
    startedAt?: string | null;
    completedAt?: string | null;
    createdAt?: string | null;
    updatedAt?: string | null;
}

export interface ArtifactWorkerSettings {
    enabled?: boolean | null;
    legacyBatchSize?: number | null;
    configuredStageDispatchSize?: number | null;
    effectiveStageDispatchSize?: number | null;
    configuredRunFetchSize?: number | null;
    effectiveRunFetchSize?: number | null;
    configuredRunConcurrency?: number | null;
    effectiveRunConcurrency?: number | null;
    dispatchInProgress?: boolean | null;
    pollDelayMs?: number | null;
    staleRecoveryEnabled?: boolean | null;
    staleRecoveryTimeoutMs?: number | null;
    staleRecoveryTimeoutSeconds?: number | null;
    staleRecoveryDelayMs?: number | null;
    staleRecoveryBatchSize?: number | null;
    recoveryInProgress?: boolean | null;
}

export interface ArtifactBatchQualityReportStatusCount {
    status: string;
    count: number;
}

export interface ArtifactBatchQualityReportValidatorIssue {
    validatorKey: string;
    status: string;
    severity: string;
    count: number;
}

export interface ArtifactBatchQualityReportTemplateIssue {
    templateKey: string;
    artifactType: string;
    status: string;
    blockingIssues: number;
    warnings: number;
}

export interface ArtifactBatchQualityReportReviewReason {
    reasonKey: string;
    label: string;
    severity: string;
    count: number;
    validatorKeys: string[];
}

export interface ArtifactBatchQualityReportRunReason {
    runId: string;
    templateKey: string;
    artifactType: string;
    reasonKeys: string[];
}

export interface ArtifactBatchQualityReportRecoveryIssue {
    runId: string;
    templateKey: string;
    artifactType: string;
    status: string;
    errorMessage: string;
}

export interface ArtifactBatchQualityReportComparison {
    previousBatchId: string;
    previousCreatedAt?: string | null;
    previousStatus: string;
    previousStage?: string | null;
    previousTotalRuns: number;
    previousPreviewReadyRuns: number;
    previousNeedsReviewRuns: number;
    previousFailedRuns: number;
    previousAverageQualityScore: number;
    previewReadyDelta: number;
    needsReviewDelta: number;
    failedDelta: number;
    averageQualityScoreDelta: number;
    newTopValidators: string[];
    resolvedTopValidators: string[];
}

export interface ArtifactBatchQualityReport {
    batchId: string;
    sourcePageId: string;
    sourcePageTitle?: string | null;
    status: string;
    stage?: string | null;
    totalRuns: number;
    previewReadyRuns: number;
    needsReviewRuns: number;
    failedRuns: number;
    averageQualityScore: number;
    statusCounts: ArtifactBatchQualityReportStatusCount[];
    topValidators: ArtifactBatchQualityReportValidatorIssue[];
    topTemplates: ArtifactBatchQualityReportTemplateIssue[];
    reviewReasons: ArtifactBatchQualityReportReviewReason[];
    runReasons: ArtifactBatchQualityReportRunReason[];
    recoveryIssues: ArtifactBatchQualityReportRecoveryIssue[];
    sourcePrepWarnings: string[];
    comparison?: ArtifactBatchQualityReportComparison | null;
    markdown: string;
}

export interface ArtifactAgentArtifact {
    id: string;
    runId: string;
    templateId: string;
    artifactType: string;
    title: string;
    status: string;
    payload?: Record<string, any>;
    renderedMarkdown?: string | null;
    targetKnowledgePageId?: string | null;
    createdBy?: string | null;
    createdAt?: string | null;
    updatedAt?: string | null;
}

export interface ArtifactAgentCitation {
    id: string;
    artifactId: string;
    artifactFieldPath: string;
    sourceType: string;
    sourcePageId?: string | null;
    sourceFileId?: string | null;
    analysisFragmentId?: string | null;
    sourceFragmentKey?: string | null;
    sourcePath?: string | null;
    sourceSnippet?: string | null;
    confidence?: number | null;
    createdAt?: string | null;
}

export interface ArtifactAgentValidationResult {
    id: string;
    runId: string;
    artifactId: string;
    validatorKey: string;
    status: 'PASS' | 'WARN' | 'FAIL' | 'SKIPPED' | 'ERROR' | string;
    severity: 'LOW' | 'MEDIUM' | 'HIGH' | 'CRITICAL' | string;
    blocking?: boolean;
    fieldPath?: string | null;
    message?: string | null;
    suggestedFix?: string | null;
    evidence?: Record<string, any>;
    metadata?: Record<string, any>;
    createdAt?: string | null;
}

export interface ArtifactAgentRunEvent {
    id: string;
    runId: string;
    stage: string;
    status: string;
    message?: string | null;
    payload?: Record<string, any>;
    createdAt?: string | null;
}

export interface ArtifactRunStageTrace {
    stage: string;
    status: string;
    message?: string | null;
    createdAt?: string | null;
    durationFromPreviousMs?: number | null;
    durationToNextMs?: number | null;
    payload?: Record<string, any>;
}

export interface ArtifactRunTraceSummary {
    responseFormat: string;
    contractFieldCount: number;
    skillCount: number;
    skillOutputContractCount: number;
    validatorCount: number;
    blockingValidatorCount: number;
    eventCount: number;
    lastStage?: string | null;
    goldenVerdict?: string | null;
    goldenScore?: number | null;
    totalDurationMs?: number | null;
}

export interface ArtifactRunInspector {
    run: ArtifactAgentRun;
    artifact?: ArtifactAgentArtifact | null;
    validationResults: ArtifactAgentValidationResult[];
    citations: ArtifactAgentCitation[];
    events: ArtifactAgentRunEvent[];
    traceSummary: ArtifactRunTraceSummary;
    stageTimeline: ArtifactRunStageTrace[];
}

export interface ArtifactGoldenValidationExpectation {
    validatorKey: string;
    status: string;
    severity?: string | null;
    blocking?: boolean | null;
    fieldPath?: string | null;
}

export interface ArtifactGoldenDataset {
    id: string;
    name: string;
    artifactType: string;
    sourcePage?: Record<string, any>;
    expectedPayload?: Record<string, any>;
    expectedMarkdownContains?: string[];
    expectedValidationResults?: ArtifactGoldenValidationExpectation[];
    expectedRun?: Record<string, any>;
}

export interface ArtifactGoldenEvaluation {
    runId: string;
    artifactId: string;
    datasetId: string;
    datasetName: string;
    artifactType: string;
    verdict: string;
    score: number;
    payloadMatchScore: number;
    missingPayloadKeys: string[];
    changedPayloadKeys: string[];
    markdownCoverage: number;
    missingMarkdownFragments: string[];
    validationCoverage: number;
    missingValidationResults: string[];
    changedValidationResults: string[];
    runStatusMatched?: boolean | null;
    qualityStatusMatched?: boolean | null;
    qualityScorePassed?: boolean | null;
    recommendations: string[];
    summary?: Record<string, any>;
}

export interface ArtifactAgentReview {
    id: string;
    artifactId: string;
    runId?: string | null;
    reviewStatus: 'PENDING' | 'APPROVED' | 'REJECTED' | 'NEEDS_CHANGES' | string;
    reviewer?: string | null;
    comment?: string | null;
    metadata?: Record<string, any>;
    createdAt?: string | null;
}

export interface ArtifactAgentReviewRequest {
    comment?: string | null;
    metadata?: Record<string, any>;
}

export interface UpdateArtifactDraftRequest {
    title?: string | null;
    payload?: Record<string, any> | null;
    renderedMarkdown?: string | null;
    changeDescription?: string | null;
}

export interface ArtifactAgentRevision {
    id: string;
    artifactId: string;
    runId?: string | null;
    revisionNumber: number;
    changeType: string;
    title: string;
    payload?: Record<string, any>;
    renderedMarkdown?: string | null;
    diffSummary?: Record<string, any>;
    createdBy?: string | null;
    createdAt?: string | null;
}

export interface ArtifactAgentDiff {
    artifactId: string;
    fromRevision: number;
    toRevision: number;
    titleChanged?: boolean;
    markdownChanged?: boolean;
    payloadAddedKeys?: string[];
    payloadRemovedKeys?: string[];
    payloadChangedKeys?: string[];
    summary?: Record<string, any>;
}

export interface ArtifactAgentPublishedPageDiff {
    artifactId: string;
    knowledgePageId: string;
    titleChanged?: boolean;
    markdownChanged?: boolean;
    payloadChanged?: boolean;
    payloadAddedKeys?: string[];
    payloadRemovedKeys?: string[];
    payloadChangedKeys?: string[];
    summary?: Record<string, any>;
}

export interface ArtifactAgentRunComparison {
    fromRunId: string;
    toRunId: string;
    fromArtifactId: string;
    toArtifactId: string;
    titleChanged?: boolean;
    markdownChanged?: boolean;
    payloadAddedKeys?: string[];
    payloadRemovedKeys?: string[];
    payloadChangedKeys?: string[];
    validationChangedKeys?: string[];
    newValidationIssueKeys?: string[];
    resolvedValidationIssueKeys?: string[];
    skillSnapshotChangedKeys?: string[];
    validatorSnapshotChangedKeys?: string[];
    summary?: Record<string, any>;
}

export interface PublishArtifactRequest {
    targetKnowledgePageId?: string | null;
    title?: string | null;
    approveIfNeeded?: boolean;
    metadata?: Record<string, any>;
}

export interface ArtifactAgentPreviewRequest {
    sourcePageIds: string[];
    sourceFileIds?: string[];
    sourceMode?: string;
    options?: Record<string, any>;
}

export interface ArtifactAgentPreviewResponse {
    run: ArtifactAgentRun;
    artifact: ArtifactAgentArtifact;
    validationResults: ArtifactAgentValidationResult[];
    citations: ArtifactAgentCitation[];
    events: ArtifactAgentRunEvent[];
}

export interface GenerateKnowledgeDecompositionDraftsRequest {
    projectId?: string | null;
    fragmentIds?: string[];
    maxDraftsPerFragment?: number;
    includePending?: boolean;
    includeRejected?: boolean;
    createTestCases?: boolean;
}

export interface KnowledgeDecompositionDraftItem {
    id: string;
    sourceFragmentId: string;
    sourceFragmentKey?: string | null;
    fragmentType: string;
    sourcePath?: string | null;
    title: string;
    description: string;
    priority: string;
}

export interface KnowledgeDecompositionTestStep {
    order: number;
    action: string;
    testData?: string | null;
    expectedResult?: string | null;
}

export interface KnowledgeDecompositionDraftReviewSummary {
    verdict: 'PASS' | 'WARN' | 'NEEDS_REVIEW' | string;
    score: number;
    issues: string[];
    recommendations: string[];
}

export interface KnowledgeDecompositionFullTestCaseDraft {
    id: string;
    sourceFragmentId: string;
    sourceFragmentKey?: string | null;
    fragmentType: string;
    sourcePath?: string | null;
    title: string;
    description: string;
    type: string;
    priority: string;
    preconditions: string;
    steps: KnowledgeDecompositionTestStep[];
    expectedResult: string;
    testData: Record<string, any>;
    review?: KnowledgeDecompositionDraftReviewSummary | null;
    duplicateGroupId?: string | null;
}

export interface KnowledgeDecompositionDuplicateGroup {
    id: string;
    reason: string;
    similarity: number;
    testCaseIds: string[];
}

export interface KnowledgeDecompositionCoverageRow {
    sourceFragmentId: string;
    sourceFragmentKey?: string | null;
    fragmentType: string;
    sourcePath?: string | null;
    reviewStatus?: string | null;
    highRisk: boolean;
    covered: boolean;
    testCaseIds: string[];
    gaps: string[];
}

export interface KnowledgeDecompositionCoverageMatrix {
    sourceFragmentCount: number;
    coveredFragmentCount: number;
    uncoveredFragmentCount: number;
    coveragePercentage: number;
    rows: KnowledgeDecompositionCoverageRow[];
}

export interface KnowledgeDecompositionDraftGenerationResponse {
    runId: string;
    draftId?: string | null;
    projectId?: string | null;
    sourceFragmentCount: number;
    draftItemCount: number;
    fullTestCaseCount: number;
    countsByFragmentType: Record<string, number>;
    draftItems: KnowledgeDecompositionDraftItem[];
    testCases: KnowledgeDecompositionFullTestCaseDraft[];
    duplicateGroups: KnowledgeDecompositionDuplicateGroup[];
    coverageMatrix: KnowledgeDecompositionCoverageMatrix;
    createdTestCaseIds: string[];
    warnings: string[];
}

export interface KnowledgeDecompositionRunExportResponse {
    run: KnowledgeDecompositionRun;
    quality: KnowledgeDecompositionQualitySummary;
    fragments: KnowledgeAnalysisFragment[];
    relations: KnowledgeAnalysisFragmentRelation[];
    events: KnowledgeDecompositionRunEvent[];
    exportMetadata: Record<string, any>;
}

export interface KnowledgeDecompositionRunFragmentChange {
    fragmentId?: string | null;
    title?: string | null;
    fragmentType?: string | null;
    sourcePath?: string | null;
    changeReason: string;
}

export interface KnowledgeDecompositionRunComparisonResponse {
    currentRunId: string;
    baselineRunId: string;
    currentFragmentCount: number;
    baselineFragmentCount: number;
    currentQualityScore: number;
    baselineQualityScore: number;
    qualityDelta: number;
    addedCount: number;
    removedCount: number;
    changedCount: number;
    unchangedCount: number;
    added: KnowledgeDecompositionRunFragmentChange[];
    removed: KnowledgeDecompositionRunFragmentChange[];
    changed: KnowledgeDecompositionRunFragmentChange[];
    currentCountsByType: Record<string, number>;
    baselineCountsByType: Record<string, number>;
}

export interface Attachment {
    id: string;
    name: string;
    type: 'FILE' | 'KNOWLEDGE';
}

export interface PromptUsage {
  promptId: string;
  promptName?: string;
  variables?: Record<string, unknown>;
  renderedContentHash?: string;
  insertMode?: 'insert' | 'replace' | 'send';
}

export interface AiEmotionState {
    personalityId: string;
    confidence: number;
    curiosity: number;
    fatigue: number;
    satisfaction: number;
    boredom: number;
    growth: number;
    updatedAt: string;
}

export interface AiConsciousnessLogDto {
    id: string;
    logEntry: string;
    triggeringEvent: string;
    createdAt: string;
}

export type ExecutionStatus = 'RUNNING' | 'PENDING_APPROVAL' | 'COMPLETED' | 'FAILED';

export interface AutonomousGoalDto {
    executionId: string;
    goal: string;
    status: ExecutionStatus;
    createdAt: string;
    updatedAt: string;
}

export interface EmotionStateHistoryDto {
    confidence: number;
    curiosity: number;
    fatigue: number;
    satisfaction: number;
    boredom: number;
    growth: number;
    timestamp: string;
}

export interface SimulationResult {
  bestCase: Scenario;
  worstCase: Scenario;
}

export interface Scenario {
  outcome: string;
  emotionDelta: Record<string, number>;
}

export interface WorkflowNode {
    id: string;
    agentName: string;
    arguments: Record<string, any>;
    dependencies: string[];
}

export type SystemStateEvent =
  | { eventType: 'EMOTION_STATE_UPDATED'; state: AiEmotionState }
  | { eventType: 'GOAL_INTENTION_FORMED'; executionId: string; goal: string; justification: string }
  | { eventType: 'WORKFLOW_EXECUTION_UPDATE'; executionId: string; status: ExecutionStatus; plan: WorkflowNode[]; activeNodeId: string | null };

export interface TrustScoreReport {
  finalScore: number;
  confidenceScore: number;
  recencyScore: number;
  authorityScore: number;
  justification: string;
}

export interface ValidationReport {
    isValid: boolean;
    findings: Array<{ type: string; description: string }>;
    wasRefined?: boolean;
}

export interface QueryFormationStep {
  stepName: string;
  description: string;
  result: string | string[];
}

export interface SourceCitation {
  sourceName: string;
  textSnippet: string;
  chunkId: string;
  similarityScore?: number;
  metadata: Record<string, any>;
}

export interface ThinkingStep {
    name: string;
    status: 'RUNNING' | 'COMPLETED';
}

export interface GenerationStats {
    model: string;
    totalTokens: number;
    durationMs: number;
    tokensPerSecond: number;
}

export interface ServerMessageDto {
  id: string;
  parentId: string | null;
  role: 'USER' | 'ASSISTANT';
  content: string;
  createdAt: string;
  taskId?: string;
  requestId?: string;
  sourceCitations?: SourceCitation[];
  queryFormationHistory?: QueryFormationStep[];
  finalPrompt?: string;
  trustScoreReport?: TrustScoreReport;
  validationReport?: ValidationReport;
  generationStats?: GenerationStats;
  attachments?: Attachment[];
  promptUsages?: PromptUsage[];
}

export type ChatInteractionMode = 'CHAT' | 'AGENT';

export interface Message {
  id: string;
  taskId?: string;
  requestId?: string;
  type: 'user' | 'assistant';
  text: string;
  createdAt: string;
  parentId?: string;
  sources?: SourceCitation[];
  queryFormationHistory?: QueryFormationStep[];
  thinkingProcess?: ThinkingStep[];
  finalPrompt?: string;
  trustScoreReport?: TrustScoreReport;
  validationReport?: ValidationReport;
  generationStats?: GenerationStats;
  attachments?: Attachment[];
  promptUsages?: PromptUsage[];
  error?: string;
  isStreaming?: boolean;
  fileIds?: string[];
  modelName?: string;
  interactionMode?: ChatInteractionMode;
}

export type UniversalStreamResponse =
  | { type: 'task_started'; taskId: string }
  | { type: 'status_update'; text: string }
  | { type: 'thinking_thought'; stepName: string; status: 'RUNNING' | 'COMPLETED' }
  | { type: 'content'; text: string }
  | { type: 'sources'; sources: SourceCitation[], queryFormationHistory?: QueryFormationStep[], finalPrompt?: string, trustScoreReport?: TrustScoreReport, validationReport?: ValidationReport }
  | { type: 'code', generatedCode: string, language: string, finalPrompt?: string }
  | { type: 'bugAnalysis', analysis: any }
  | { type: 'stats', model: string, totalTokens: number, durationMs: number, tokensPerSecond: number }
  | { type: 'done'; message: string }
  | { type: 'error'; message: string };


export interface ChatSession {
  sessionId: string;
  chatName: string;
  lastMessageContent?: string;
  lastMessageTimestamp?: string;
  activeBranches?: Record<string, string>;
}

export interface FileDto {
  id: string;
  fileName: string;
  filePath: string;
  mimeType: string;
  fileSize: number;
  createdAt: string;
  updatedAt: string;
  userName: string;
  projectId?: string;
  spaceId?: string;
}

export type UploadStatus = 'pending' | 'uploading' | 'success' | 'error';

export interface UploadProgress {
  id: string;
  file: File;
  status: UploadStatus;
  progress: number;
  error?: string;
}

export interface Page<T> {
  content: T[];
  totalPages: number;
  totalElements: number;
  number: number;
  size: number;
}

export type AgentLevel = 'L2' | 'L3' | 'L4' | 'L5' | 'L6';

export type AgentCategory = 
  | 'SECURITY' 
  | 'TESTING' 
  | 'CODE_GENERATION' 
  | 'ANALYTICS' 
  | 'ARCHITECTURE' 
  | 'COMPLIANCE' 
  | 'DATA' 
  | 'KNOWLEDGE' 
  | 'PERFORMANCE' 
  | 'UX_UI' 
  | 'INFRASTRUCTURE' 
  | 'INTEGRATIONS' 
  | 'INCIDENT_RESPONSE' 
  | 'STRATEGY';

export interface CategoryInfo {
  name: AgentCategory;
  displayName: string;
  description: string;
  color: string;
  icon: string;
  agentCount: number;
}

export interface AgentStats {
  totalAgents: number;
  byCategory: Record<AgentCategory, number>;
  byLevel: Record<string, number>;
  requiresApprovalCount: number;
}

export interface AgentDefinition {
  name: string;
  description: string;
  implementationClass: string;
  level: AgentLevel;
  category?: AgentCategory;
  tags?: string[];
  promptTemplateName?: string;
  requiresApproval?: boolean;
  lastRunAt?: string;
  createdAt?: string;
  updatedAt?: string;
}

export interface AgentResult {
    agentName: string;
    status: 'SUCCESS' | 'FAILURE';
    summary: string;
    details: Record<string, any>;
}

export interface PromptSummary {
    name: string;
    content: string;
}

export interface OllamaModel {
    name: string;
    model: string;
    modified_at: string | number;
    size: number;
    digest: string;
    details: {
        parent_model: string;
        format: string;
        family: string;
        families: string[];
        parameter_size: string;
        quantization_level: string;
    };
}

export interface OllamaModelDetails {
    license: string;
    modelfile: string;
    parameters: string;
    template: string;
}

// Agent Execution History types
export interface AgentExecutionHistoryDto {
    id: string;
    agentName: string;
    pipelineName: string | null;
    executionId: string | null;
    status: 'RUNNING' | 'SUCCESS' | 'FAILURE';
    inputPayload: Record<string, any>;
    outputResult: Record<string, any>;
    summary: string | null;
    errorMessage: string | null;
    durationMs: number | null;
    startedAt: string;
    completedAt: string | null;
    createdAt: string;
}

export interface AgentExecutionStats {
    agentName: string;
    totalRuns: number;
    successCount: number;
    failureCount: number;
    successRate: number;
    averageDurationMs: number;
}

// File Test Generation types
export interface GenerateTestsFromFileRequest {
    fileId: string;
    projectId?: string;
    testTypes?: string[];
    count?: number;
    assignedTo?: string;
    additionalContext?: string;
}

export interface GeneratedTestCaseResponse {
    sourceId: string;
    draftId?: string;
    fileName: string;
    testCases: GeneratedTestCase[];
    totalCount: number;
    positiveCount: number;
    negativeCount: number;
    boundaryCount: number;
}

export interface GeneratedTestCase {
    id: string;
    title: string;
    description?: string;
    type: 'POSITIVE' | 'NEGATIVE' | 'BOUNDARY';
    priority: 'LOW' | 'MEDIUM' | 'HIGH' | 'CRITICAL';
    preconditions?: string;
    steps: TestCaseStep[];
    expectedResult: string;
    tags?: string[];
}

export interface TestCaseStep {
    stepNumber: number;
    action: string;
    expectedResult?: string;
}

// Pipeline types
export interface PipelineDefinition {
    name: string;
    description: string;
    stages: PipelineStage[];
    createdAt?: string;
    updatedAt?: string;
}

export interface PipelineStage {
    agents: string[];
    parallel?: boolean;
}

export type PipelineStatus = 'RUNNING' | 'COMPLETED' | 'FAILED' | 'CANCELLED' | 'PENDING_APPROVAL';

export interface PipelineExecution {
    id: string;
    pipelineName: string;
    status: PipelineStatus;
    triggeredBy?: string;
    inputArguments?: Record<string, any>;
    outputResult?: Record<string, any>;
    errorMessage?: string;
    startedAt: string;
    completedAt?: string;
    durationMs?: number;
    stageResults?: StageResult[];
}

export interface StageResult {
    stageIndex: number;
    stageName?: string;
    agentResults?: AgentStageResult[];
    startedAt?: string;
    completedAt?: string;
    durationMs?: number;
    status?: PipelineStatus;
}

export interface AgentStageResult {
    agentName: string;
    status?: PipelineStatus;
    summary?: string;
    output?: Record<string, any>;
}

export interface PipelineStats {
    total: number;
    completed: number;
    failed: number;
    avgDuration: number | null;
}

// Custom Pipeline types for Builder
export interface CustomPipeline {
    id: string;
    name: string;
    description?: string;
    stages: PipelineStageConfig[];
    createdBy?: string;
    isTemplate: boolean;
    tags?: string[];
    createdAt: string;
    updatedAt: string;
}

export interface PipelineStageConfig {
    order: number;
    agents: AgentConfig[];
    parallel: boolean;
}

export interface AgentConfig {
    agentName: string;
    description?: string;
    required: boolean;
}

// Pipeline Run Template types
export interface PipelineRunTemplate {
    id: string;
    pipelineName: string;
    templateName: string;
    description?: string;
    arguments: Record<string, any>;
    createdBy?: string;
    isDefault: boolean;
    createdAt: string;
    updatedAt: string;
}

// Execution Comparison types
export interface ExecutionComparison {
    execution1: PipelineExecution;
    execution2: PipelineExecution;
    stageDiffs: StageDiff[];
    outputDiff: Record<string, any>;
    durationDiffMs: number;
}

export interface StageDiff {
    stageIndex: number;
    status1?: PipelineStatus;
    status2?: PipelineStatus;
    durationMs1?: number;
    durationMs2?: number;
}

// Traceability Matrix types
export interface TraceabilityMatrixDto {
    knowledgePages: KnowledgePageRow[];
    testCases: TestCaseColumn[];
    links: Record<string, Record<string, LinkInfo>>;
    statistics: MatrixStatistics;
}

export interface KnowledgePageRow {
    id: string;
    title: string;
    requirementType?: string;
    requirementPriority?: string;
    classificationConfidence?: number;
    linkedTestCasesCount: number;
    coveragePercentage: number;
    lastModified?: string;
}

export interface TestCaseColumn {
    id: string;
    title: string;
    status: string;
    priority: string;
    linkedDocumentsCount: number;
}

export interface LinkInfo {
    id: string;
    relationType: 'COVERS' | 'VALIDATES' | 'REFERENCES' | 'DEPENDS_ON';
    confidenceScore?: number;
    createdByAi: boolean;
    createdAt: string;
}

export interface MatrixStatistics {
    totalKnowledgePages: number;
    totalTestCases: number;
    totalLinks: number;
    coveragePercentage: number;
    pagesWithoutTests: number;
    orphanTests: number;
    aiGeneratedLinks: number;
    manualLinks: number;
}

// System Metrics types
export interface SystemMetricsResponse {
    cpuUsage: number;
    memory: MemoryInfo;
    gpu: GpuInfo | null;
}

export interface MemoryInfo {
    usedMb: number;
    totalMb: number;
    usagePercent: number;
}

export interface GpuInfo {
    name: string;
    usagePercent: number;
    usedMb: number;
    totalMb: number;
    temperature: number;
}
