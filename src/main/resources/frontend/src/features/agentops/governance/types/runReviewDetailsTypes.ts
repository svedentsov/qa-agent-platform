import type {
  RunInspectorEvidence,
  RunInspectorQuery,
  RunInspectorTabSummary,
  RunInspectorToolCall,
  RunInspectorTraceEvent,
} from '../types';

export interface RunReviewDetailsQuery extends RunInspectorQuery {
  selectedMetricCode?: string;
  selectedSignalCode?: string;
}

export interface RunReviewDetailsResponse {
  header: {
    runId: string;
    displayRunId?: string | null;
    scorecardId?: string | null;
    modelVersionId?: string | null;
    projectId?: string | null;
    agentName?: string | null;
    agentLevel?: string | null;
    scenario?: string | null;
    modelName?: string | null;
    environment?: string | null;
    startedAt?: string | null;
    durationMs?: number | null;
    costUsd?: number | null;
    inputTokens?: number | null;
    outputTokens?: number | null;
    totalTokens?: number | null;
    status?: string | null;
    operationalStatus?: string | null;
    verdict?: string | null;
    score?: number | null;
    confidence?: number | null;
  };
  tabs: RunInspectorTabSummary[];
  metrics: Array<{
    metricResultId?: string | null;
    metricCode?: string | null;
    metricName?: string | null;
    description?: string | null;
    groupCode?: string | null;
    groupName?: string | null;
    rawValue?: number | null;
    normalizedScore?: number | null;
    normalizedScorePercent?: number | null;
    weightPercent?: number | null;
    contribution?: number | null;
    contributionLabel?: string | null;
    thresholdLabel?: string | null;
    thresholdPassed?: boolean | null;
    status?: string | null;
    hardGate: boolean;
    hardGatePassed?: boolean | null;
    evidenceCount: number;
    evidenceIds: string[];
    traceEventIds: string[];
    signalCodes: string[];
    reason?: string | null;
    provenanceSummary?: string | null;
  }>;
  scorePanel: {
    score?: number | null;
    maxScore?: number | null;
    scorePercent?: number | null;
    passThreshold?: number | null;
    verdict?: string | null;
    confidence?: number | null;
    hardGatesPassed: number;
    hardGatesTotal: number;
    hardGateViolations: number;
    hardGateViolationDetails: Array<{
      metricCode?: string | null;
      metricName?: string | null;
      thresholdLabel?: string | null;
      actualValue?: number | null;
      status?: string | null;
      reason?: string | null;
    }>;
    reviewerDecision?: string | null;
    reviewerId?: string | null;
    reviewedAt?: string | null;
    reviewerComment?: string | null;
    reviewerScore?: number | null;
    decisionExplanation?: string | null;
  };
  trace: Array<RunInspectorTraceEvent & {
    rawEventType?: string | null;
    inputSummary?: string | null;
    outputSummary?: string | null;
    errorMessage?: string | null;
    payloadPreview?: string | null;
  }>;
  toolCalls: Array<RunInspectorToolCall & {
    payloadPreview?: string | null;
  }>;
  output: {
    inputPreview?: string | null;
    finalAnswer?: string | null;
    rawInput?: Record<string, unknown> | null;
    rawOutput?: Record<string, unknown> | null;
    dialogMessages: Array<Record<string, unknown>>;
    modelUsage?: Record<string, unknown> | null;
  };
  evidence: Array<RunInspectorEvidence & {
    metricCodes: string[];
    signalCodes: string[];
    metadataPreview?: string | null;
  }>;
  reviewerNotes: {
    decision?: string | null;
    score?: number | null;
    comment?: string | null;
    flags: string[];
    reviewerId?: string | null;
    reviewedAt?: string | null;
    qualityStatus?: string | null;
    usedMetricCodes: string[];
    provenance?: Record<string, unknown> | null;
  };
  linkedContext: {
    runId: string;
    scorecardId?: string | null;
    modelVersionId?: string | null;
    projectId?: string | null;
    selectedMetricCode?: string | null;
    selectedSignalCode?: string | null;
    inspectorPath?: string | null;
    lineagePath?: string | null;
    evaluationPanelPath?: string | null;
  };
  pageMeta: {
    generatedAt?: string | null;
    includeTracePayload: boolean;
    metricCount: number;
    traceEventCount: number;
    toolCallCount: number;
    evidenceCount: number;
    reviewerInputAvailable: boolean;
  };
}
