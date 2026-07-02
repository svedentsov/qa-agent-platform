import type { AgentOpsVerdict, SignalQualityCheckResponse } from '../types';

export interface RunLineageQuery {
  modelVersionId?: string;
  projectId?: string;
  selectedSignalCode?: string;
  selectedMetricCode?: string;
}

export interface RunLineageResponse {
  runHeader: {
    runId: string;
    scorecardId?: string | null;
    modelVersionId?: string | null;
    projectId?: string | null;
    status?: string | null;
    startedAt?: string | null;
    durationMs?: number | null;
    agentName?: string | null;
    agentLevel?: string | null;
    scenario?: string | null;
    modelName?: string | null;
    costUsd?: number | null;
    totalTokens?: number | null;
    totalScore?: number | null;
    totalScoreRatio?: number | null;
    verdict?: AgentOpsVerdict | null;
    calculatedAt?: string | null;
  };
  pipelineStages: Array<{
    code: string;
    label: string;
    description?: string | null;
    count?: number | null;
    score?: number | null;
    verdict?: string | null;
    tone?: string | null;
  }>;
  legend: Array<{
    code: string;
    label: string;
    color: string;
    description?: string | null;
  }>;
  eventRows: RunLineageEventRow[];
  summary: {
    runEvents: number;
    rawSignals: number;
    derivedSignals: number;
    metrics: number;
    groups: number;
    artifacts: number;
    finalScore?: number | null;
    finalScoreRatio?: number | null;
    verdict?: AgentOpsVerdict | null;
  };
  scoreExplanation: {
    totalScore?: number | null;
    totalScoreRatio?: number | null;
    scoreScale?: string | null;
    verdict?: AgentOpsVerdict | null;
    thresholds?: {
      pass?: number | null;
      warn?: number | null;
      fail?: number | null;
    } | null;
    topPositiveDrivers: RunLineageContribution[];
    topNegativeDrivers: RunLineageContribution[];
    groupBreakdown: Array<{
      groupCode?: string | null;
      groupName?: string | null;
      contribution?: number | null;
      normalizedScore?: number | null;
      status?: string | null;
    }>;
    hardGatesPassed: number;
    hardGatesTotal: number;
    explanation?: string | null;
  };
  selectedSignal: {
    selectedCode?: string | null;
    selectedType?: string | null;
    label?: string | null;
    value?: number | null;
    contribution?: number | null;
    status?: string | null;
    chain: Array<{
      type: string;
      code?: string | null;
      label?: string | null;
      value?: number | null;
      status?: string | null;
      metadata?: Record<string, unknown> | null;
    }>;
    artifacts: RunLineageArtifact[];
    details?: Record<string, unknown> | null;
  };
  relatedArtifacts: RunLineageArtifact[];
}

export interface RunLineageEventRow {
  index: number;
  eventId?: string | null;
  eventTime?: string | null;
  eventType?: string | null;
  eventStatus?: string | null;
  rawSignalCode?: string | null;
  rawValue?: unknown;
  transformationRule?: string | null;
  derivedSignalCode?: string | null;
  derivedValue?: number | null;
  metricCode?: string | null;
  metricName?: string | null;
  groupCode?: string | null;
  groupName?: string | null;
  metricImpact?: number | null;
  weightImpact?: number | null;
  verdictImpact?: number | null;
  evidenceObjectId?: string | null;
  evidenceObjectLabel?: string | null;
  payload?: Record<string, unknown> | null;
}

export interface RunLineageArtifact {
  id?: string | null;
  runId?: string | null;
  artifactType?: string | null;
  name?: string | null;
  uri?: string | null;
  contentHash?: string | null;
  metadata?: Record<string, unknown> | null;
  createdAt?: string | null;
}

export interface RunLineageContribution {
  metricCode?: string | null;
  metricName?: string | null;
  groupCode?: string | null;
  groupName?: string | null;
  contribution?: number | null;
  contributionLoss?: number | null;
  status?: string | null;
}

export interface RunInspectorQuery extends RunLineageQuery {
  includeTracePayload?: boolean;
}

export interface RunInspectorTabSummary {
  code: string;
  label: string;
  count: number;
  status?: string | null;
}

export interface RunInspectorSignalValue {
  id?: string | null;
  code: string;
  displayName?: string | null;
  signalType: 'raw' | 'derived' | string;
  value?: unknown;
  numericValue?: number | null;
  unit?: string | null;
  source?: string | null;
  observedAt?: string | null;
  qualityStatus?: string | null;
  usedMetricCodes: string[];
  formula?: string | null;
  qualityThresholds?: Record<string, unknown> | null;
  provenance?: Record<string, unknown> | null;
}

export interface RunInspectorTraceEvent {
  id?: string | null;
  parentEventId?: string | null;
  eventType?: string | null;
  name?: string | null;
  status?: string | null;
  startedAt?: string | null;
  completedAt?: string | null;
  offsetMs?: number | null;
  durationMs?: number | null;
  payload?: Record<string, unknown> | null;
}

export interface RunInspectorToolCall {
  id?: string | null;
  name?: string | null;
  status?: string | null;
  startedAt?: string | null;
  offsetMs?: number | null;
  durationMs?: number | null;
  inputSummary?: string | null;
  outputSummary?: string | null;
  errorMessage?: string | null;
  payload?: Record<string, unknown> | null;
}

export interface RunInspectorEvidence {
  id?: string | null;
  runId?: string | null;
  artifactType?: string | null;
  name?: string | null;
  uri?: string | null;
  contentHash?: string | null;
  metadata?: Record<string, unknown> | null;
  createdAt?: string | null;
}

export interface RunInspectorMetricImpact {
  metricResultId?: string | null;
  metricCode: string;
  metricName?: string | null;
  groupCode?: string | null;
  groupName?: string | null;
  rawValue?: number | null;
  normalizedScore?: number | null;
  weightPercent?: number | null;
  contribution?: number | null;
  status?: string | null;
  missingDataReason?: string | null;
  signalCodes: string[];
  provenance?: Record<string, unknown> | null;
}

export interface RunInspectorExtractedSignal {
  id?: string | null;
  signalCode: string;
  displayName?: string | null;
  rawValue?: unknown;
  rawValuePreview?: string | null;
  unit?: string | null;
  sourceEvent?: string | null;
  sourceTraceEventId?: string | null;
  extractionRule?: string | null;
  quality?: number | null;
  qualityStatus?: string | null;
  usedMetricCodes: string[];
  usedMetricLabel?: string | null;
  contribution?: number | null;
  contributionLabel?: string | null;
  payload?: Record<string, unknown> | null;
  provenance?: Record<string, unknown> | null;
}

export interface RunInspectorScoreGroup {
  code: string;
  label?: string | null;
  value?: number | null;
  maxValue?: number | null;
  normalizedScore?: number | null;
  contribution?: number | null;
}

export interface RunInspectorScoreSummary {
  totalScore?: number | null;
  adjustedScore?: number | null;
  confidence?: number | null;
  verdict?: AgentOpsVerdict | string | null;
  operationalStatus?: string | null;
  groups: RunInspectorScoreGroup[];
}

export interface RunInspectorAnomaly {
  code: string;
  title: string;
  signalCode?: string | null;
  metricCode?: string | null;
  severity?: string | null;
  actualValue?: number | null;
  thresholdValue?: number | null;
  baselineValue?: number | null;
  scoreImpact?: number | null;
  confidenceImpact?: number | null;
  explanation?: string | null;
}

export interface RunInspectorMissingSignal {
  signalCode: string;
  displayName?: string | null;
  source?: string | null;
  expectedFrequency?: string | null;
  scoreImpact?: number | null;
  confidenceImpact?: number | null;
  delayed: boolean;
  reason?: string | null;
  recommendation?: string | null;
}

export interface RunInspectorSuspiciousValue {
  signalCode: string;
  displayName?: string | null;
  value?: unknown;
  unit?: string | null;
  severity?: string | null;
  label?: string | null;
  threshold?: number | null;
  baseline?: number | null;
  reason?: string | null;
  traceEventId?: string | null;
}

export interface RunInspectorTriggeredCheck {
  code: string;
  name?: string | null;
  source?: string | null;
  severity?: string | null;
  status?: string | null;
  badgeLabel?: string | null;
  description?: string | null;
  signalCode?: string | null;
  metricCode?: string | null;
  actualValue?: unknown;
  expectedValue?: unknown;
  scoreImpact?: number | null;
  checkId?: string | null;
  ruleId?: string | null;
}

export interface RunInspectorImpactItem {
  code: string;
  label: string;
  value?: number | null;
  tone?: string | null;
}

export interface RunInspectorScoreImpact {
  baseScore?: number | null;
  anomalyPenalty?: number | null;
  missingSignalPenalty?: number | null;
  adjustedScore?: number | null;
  formula?: string | null;
  items: RunInspectorImpactItem[];
}

export interface RunInspectorConfidenceImpact {
  baseConfidence?: number | null;
  anomalyPenalty?: number | null;
  missingSignalPenalty?: number | null;
  finalConfidence?: number | null;
  formula?: string | null;
}

export interface RunInspectorRecommendation {
  code: string;
  title: string;
  description?: string | null;
  priority?: string | null;
  signalCode?: string | null;
  metricCode?: string | null;
  traceEventId?: string | null;
  expectedImpact?: number | null;
}

export interface RunInspectorSelectedContext {
  selectedSignalCode?: string | null;
  selectedMetricCode?: string | null;
  signal?: RunInspectorSignalValue | null;
  metric?: RunInspectorMetricImpact | null;
  traceEvents: RunInspectorTraceEvent[];
  evidence: RunInspectorEvidence[];
  notes: string[];
}

export interface RunInspectorResponse {
  runHeader: {
    runId: string;
    scorecardId?: string | null;
    modelVersionId?: string | null;
    projectId?: string | null;
    status?: string | null;
    startedAt?: string | null;
    durationMs?: number | null;
    agentName?: string | null;
    agentLevel?: string | null;
    scenario?: string | null;
    modelName?: string | null;
    environment?: string | null;
    scenarioBuilderDraftId?: string | null;
    scenarioBuilderUrl?: string | null;
    costUsd?: number | null;
    totalTokens?: number | null;
    inputTokens?: number | null;
    outputTokens?: number | null;
    totalScore?: number | null;
    adjustedScore?: number | null;
    confidence?: number | null;
    verdict?: AgentOpsVerdict | null;
    operationalStatus?: string | null;
    calculatedAt?: string | null;
  };
  tabs: RunInspectorTabSummary[];
  rawSignals: RunInspectorSignalValue[];
  derivedSignals: RunInspectorSignalValue[];
  traceEvents: RunInspectorTraceEvent[];
  toolCalls: RunInspectorToolCall[];
  evidence: RunInspectorEvidence[];
  metricsImpact: RunInspectorMetricImpact[];
  extractedSignals: RunInspectorExtractedSignal[];
  scoreSummary?: RunInspectorScoreSummary | null;
  anomalies: RunInspectorAnomaly[];
  suspiciousValues: RunInspectorSuspiciousValue[];
  missingSignals: RunInspectorMissingSignal[];
  triggeredChecks: RunInspectorTriggeredCheck[];
  scoreImpact?: RunInspectorScoreImpact | null;
  confidenceImpact?: RunInspectorConfidenceImpact | null;
  recommendations: RunInspectorRecommendation[];
  signalQualityCheck?: SignalQualityCheckResponse | null;
  selectedContext: RunInspectorSelectedContext;
}
