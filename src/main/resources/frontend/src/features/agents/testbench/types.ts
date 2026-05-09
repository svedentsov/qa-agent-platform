export type DraftRunStatus = 'QUEUED' | 'RUNNING' | 'COMPLETED' | 'FAILED' | 'CANCELLED';
export type DraftRunVerdict = 'PASS' | 'WARNING' | 'FAIL';
export type DraftPriority = 'AUTO' | 'HIGH' | 'MEDIUM' | 'LOW';
export type DraftTestType = 'POSITIVE' | 'NEGATIVE' | 'EDGE_CASE';

export interface DraftGenerationRunRequest {
  projectId: string;
  requirementIds: string[];
  additionalContext?: string;
  testTypes: DraftTestType[];
  maxCount: number;
  priority: DraftPriority;
}

export interface DraftItemResultDto {
  id: string;
  testCaseId?: string;
  title: string;
  description?: string;
  type: DraftTestType | string;
  priority: Exclude<DraftPriority, 'AUTO'> | string;
  sourceRequirementIds: string[];
  tags: string[];
}

export interface QualityCheckDto {
  code: string;
  title: string;
  status: 'PASS' | 'WARNING' | 'FAIL' | string;
  blocking: boolean;
  details?: string;
}

export interface MetricsDto {
  inputTokens: number;
  outputTokens: number;
  totalTokens: number;
  durationMs: number;
  estimatedCostUsd: number;
  generated: number;
  filtered: number;
}

export interface TraceabilityLinkResultDto {
  requirementId: string;
  requirementTitle?: string;
  testCaseId: string;
  testCaseTitle?: string;
  linkType: string;
  confidence?: number;
}

export interface DraftGenerationResultDto {
  rawLlmResponse?: string;
  extractedJson: Record<string, unknown>;
  draftItems: DraftItemResultDto[];
  qualityChecks: QualityCheckDto[];
  metrics: MetricsDto;
  traceabilityLinks: TraceabilityLinkResultDto[];
  testCaseIds: string[];
  summary: Record<string, unknown>;
}

export interface DraftGenerationRunResponse {
  runId: string;
  agentName: string;
  projectId: string;
  status: DraftRunStatus | string;
  verdict?: DraftRunVerdict | string;
  progress?: number;
  currentStage?: string;
  startedAt?: string;
  completedAt?: string;
  durationMs?: number;
  result?: DraftGenerationResultDto;
  errorMessage?: string;
}

export interface DraftGenerationProgressEvent {
  runId: string;
  projectId?: string;
  status: DraftRunStatus | 'CONNECTED' | string;
  stage?: string;
  progress?: number;
  message?: string;
  timestamp?: string;
}

export interface DraftGenerationCompareRequest {
  leftRunId: string;
  rightRunId: string;
}

export interface DraftGenerationCompareResponse {
  leftRunId: string;
  rightRunId: string;
  differences: Record<string, unknown>;
}

export interface AgentCatalogItemDto {
  name: string;
  title: string;
  level: string;
  category: string;
  status: string;
  active: boolean;
}

export interface AgentCatalogGroupDto {
  level: string;
  title: string;
  count: number;
  agents: AgentCatalogItemDto[];
}

export interface TestbenchScenarioPackageDto {
  id: string;
  code: string;
  title: string;
  version: string;
  description?: string;
  status: string;
}

export interface TestbenchScenarioDto {
  id: string;
  packageId: string;
  agentName: string;
  code: string;
  title: string;
  description?: string;
  status: string;
}

export interface TestbenchScenarioVersionDto {
  id: string;
  scenarioId: string;
  version: string;
  active: boolean;
  inputPayload: Record<string, unknown>;
  expectedBehavior: Record<string, unknown>;
  policyConstraints: Record<string, unknown>;
  qualityProfile: Record<string, unknown>;
  modelConfig: Record<string, unknown>;
}

export type TestbenchRunStatus = 'QUEUED' | 'RUNNING' | 'COMPLETED' | 'FAILED' | 'CANCELLED' | string;
export type TestbenchVerdict = 'PASS' | 'WARN' | 'WARNING' | 'FAIL' | string;

export interface TestbenchQualityCheckDto {
  code: string;
  title: string;
  status: 'PASS' | 'WARN' | 'WARNING' | 'FAIL' | 'RUNNING' | 'SKIPPED' | string;
  blocking: boolean;
  summary?: string;
  details: Record<string, unknown>;
  sortOrder: number;
}

export interface TestbenchTraceEventDto {
  stage: string;
  status: string;
  progress: number;
  message: string;
  timestamp: string;
}

export interface TestbenchArtifactDto {
  id: string;
  artifactType: string;
  title: string;
  internalUri: string;
  metadata: Record<string, unknown>;
  createdAt: string;
}

export interface TestbenchBaselineDto {
  id: string;
  agentName: string;
  scenarioId: string;
  scenarioVersionId: string;
  runId: string;
  baselineVersion: string;
  status: string;
  approvedBy?: string;
  approvedAt?: string;
}

export interface TestbenchRunDto {
  runId: string;
  agentName: string;
  scenarioVersionId: string;
  scenarioId: string;
  runSetId?: string;
  status: TestbenchRunStatus;
  verdict?: TestbenchVerdict;
  progress: number;
  currentStage: string;
  inputPayload: Record<string, unknown>;
  renderedPrompt?: string;
  rawModelOutput?: string;
  parsedOutput: Record<string, unknown>;
  trace: TestbenchTraceEventDto[];
  metrics: Record<string, unknown>;
  qualityChecks: TestbenchQualityCheckDto[];
  artifacts: TestbenchArtifactDto[];
  baseline?: TestbenchBaselineDto | null;
  startedAt: string;
  completedAt?: string;
  errorMessage?: string;
}

export interface TestbenchRunCreateRequest {
  agentName: string;
  scenarioVersionId: string;
  inputPayloadOverride?: Record<string, unknown> | null;
  modelConfig: Record<string, unknown>;
}

export interface TestbenchRunSetCreateRequest {
  agentName: string;
  packageId: string;
  modelConfig: Record<string, unknown>;
}

export interface TestbenchRunSetResponse {
  runSetId: string;
  totalRuns: number;
  runs: TestbenchRunDto[];
}

export interface TestbenchCompareResponse {
  leftRunId: string;
  rightRunId: string;
  differences: Record<string, unknown>;
}

export interface TestbenchProgressEventDto {
  runId: string;
  scenarioVersionId?: string;
  status: string;
  stage: string;
  progress: number;
  message: string;
  timestamp: string;
}
