export interface KnowledgePage {
    id?: string;
    title: string;
    content: string;
    status?: 'PENDING' | 'INDEXING' | 'SUCCESS' | 'FAILED';
    errorMessage?: string;
    sourceFileId?: string;
    sourcePageId?: string;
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

export type KnowledgeDecompositionSourceType = 'FILE' | 'PAGE';
export type KnowledgeDecompositionRunStatus = 'QUEUED' | 'RUNNING' | 'COMPLETED' | 'FAILED' | 'CANCELLED';

export interface KnowledgeDecompositionRun {
    id: string;
    fileId?: string | null;
    sourceType: KnowledgeDecompositionSourceType;
    sourceId: string;
    spaceId?: string | null;
    status: KnowledgeDecompositionRunStatus;
    requestedBy?: string | null;
    totalFragments: number;
    createdCount: number;
    updatedCount: number;
    skippedCount: number;
    errorCount: number;
    errorMessage?: string | null;
    startedAt?: string | null;
    completedAt?: string | null;
    createdAt?: string | null;
    updatedAt?: string | null;
}

export interface StartKnowledgeDecompositionRunRequest {
    spaceId?: string | null;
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
