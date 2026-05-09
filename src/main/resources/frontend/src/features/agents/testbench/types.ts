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
