export type RunMonitoringTone = 'neutral' | 'success' | 'info' | 'warning' | 'danger' | string;

export interface RunMonitoringQuery {
  modelVersionId?: string;
  projectId?: string;
}

export interface RunMonitoringRecentRunsQuery {
  projectId?: string;
  limit?: number;
}

export interface RunMonitoringRecentRun {
  runId: string;
  title: string;
  agentName?: string | null;
  modelName?: string | null;
  status: string;
  statusLabel: string;
  tone: RunMonitoringTone;
  active: boolean;
  startedAt?: string | null;
  durationMs?: number | null;
  verdict?: string | null;
  costUsd?: number | null;
  totalTokens?: number | null;
  monitoringPath?: string | null;
}

export interface RunMonitoringRecentRunsResponse {
  runs: RunMonitoringRecentRun[];
  generatedAt?: string | null;
  emptyReason?: string | null;
}

export interface RunMonitoringHeader {
  runId: string;
  title: string;
  status: string;
  statusLabel: string;
  tone: RunMonitoringTone;
  active: boolean;
  startedAt?: string | null;
  updatedAt?: string | null;
  refreshIntervalSeconds?: number | null;
  stale: boolean;
}

export interface RunMonitoringMetaItem {
  key: string;
  label: string;
  value: string;
  secondary?: string | null;
  tone: RunMonitoringTone;
}

export interface RunMonitoringEventItem {
  id: string;
  timestamp?: string | null;
  timeLabel: string;
  severity: string;
  category?: string | null;
  title: string;
  details: string[];
  icon: string;
  tone: RunMonitoringTone;
}

export interface RunMonitoringTimelineSegment {
  id: string;
  stepId: string;
  startedAt?: string | null;
  finishedAt?: string | null;
  tone: RunMonitoringTone;
  progressPercent?: number | null;
}

export interface RunMonitoringTimelineTick {
  timestamp?: string | null;
  label: string;
}

export interface RunMonitoringCounter {
  key: string;
  label: string;
  value: string;
  tone: RunMonitoringTone;
}

export interface RunMonitoringStepDetail {
  label: string;
  value: string;
  tone: RunMonitoringTone;
}

export interface RunMonitoringPipelineStep {
  id: string;
  order: number;
  title: string;
  description?: string | null;
  status: string;
  statusLabel: string;
  tone: RunMonitoringTone;
  details?: RunMonitoringStepDetail[];
  progressPercent?: number | null;
  startedAt?: string | null;
  finishedAt?: string | null;
  durationMs?: number | null;
  counters: RunMonitoringCounter[];
  active: boolean;
  blocked: boolean;
}

export interface RunMonitoringPipelineEdge {
  id: string;
  sourceStepId: string;
  targetStepId: string;
  tone: RunMonitoringTone;
}

export interface RunMonitoringTimeline {
  segments: RunMonitoringTimelineSegment[];
  ticks: RunMonitoringTimelineTick[];
  cursorTime?: string | null;
  steps: RunMonitoringPipelineStep[];
  edges: RunMonitoringPipelineEdge[];
  activeView: 'timeline' | 'dag' | string;
  overallProgressPercent?: number | null;
}

export interface RunMonitoringCurrentTask {
  stepId?: string | null;
  title?: string | null;
  description?: string | null;
  progressPercent?: number | null;
  processedItems?: number | null;
  totalItems?: number | null;
  estimatedRemainingMs?: number | null;
  visible: boolean;
}

export interface RunMonitoringMetricTile {
  key: string;
  title: string;
  value: string;
  unit?: string | null;
  delta?: string | null;
  deltaLabel?: string | null;
  tone: RunMonitoringTone;
  description?: string | null;
  sourceLabel?: string | null;
  sourceObservedAt?: string | null;
  missingReason?: string | null;
  directionLabel?: string | null;
  sparkline: number[];
}

export interface RunMonitoringBaselineComparison {
  title: string;
  value: string;
  label: string;
  delta?: string | null;
  tone: RunMonitoringTone;
  sparkline: number[];
  footer?: string | null;
  explanation?: string | null;
}

export interface RunMonitoringRunComparison {
  key: string;
  label: string;
  currentValue?: string | null;
  baselineValue?: string | null;
  delta?: string | null;
  tone: RunMonitoringTone;
  sourceLabel?: string | null;
}

export interface RunMonitoringDiagnosticItem {
  key: string;
  label: string;
  value: string;
  tone: RunMonitoringTone;
  sourceLabel?: string | null;
}

export interface RunMonitoringDiagnostics {
  status: string;
  title: string;
  summary: string;
  tone: RunMonitoringTone;
  findings: RunMonitoringDiagnosticItem[];
  recommendedActions: string[];
}

export interface RunMonitoringPipelineComparisonItem {
  key: string;
  label: string;
  plannedStatus?: string | null;
  actualStatus?: string | null;
  deltaLabel?: string | null;
  tone: RunMonitoringTone;
}

export interface RunMonitoringPipelineComparison {
  plannedSteps: number;
  observedSteps: number;
  completedSteps: number;
  activeSteps: number;
  blockedSteps: number;
  missingSteps: number;
  unexpectedSteps: number;
  completenessPercent: number;
  tone: RunMonitoringTone;
  items: RunMonitoringPipelineComparisonItem[];
}

export interface RunMonitoringMetricRail {
  tiles: RunMonitoringMetricTile[];
  baselineComparison: RunMonitoringBaselineComparison;
  blockers: string[];
}

export interface RunMonitoringActionButton {
  key: string;
  label: string;
  icon: string;
  visible: boolean;
  enabled: boolean;
  disabledReason?: string | null;
  tone: RunMonitoringTone;
  requiresComment?: boolean;
  confirmationLabel?: string | null;
}

export interface RunMonitoringActionPanel {
  pause: RunMonitoringActionButton;
  resume?: RunMonitoringActionButton | null;
  cancel?: RunMonitoringActionButton | null;
  retry: RunMonitoringActionButton;
  approve: RunMonitoringActionButton;
  reject: RunMonitoringActionButton;
  scenarioDraft?: RunMonitoringActionButton | null;
  artifacts: RunMonitoringActionButton;
}

export interface RunMonitoringArtifactLink {
  id: string;
  name: string;
  artifactType?: string | null;
  uri?: string | null;
  source?: string | null;
  createdAt?: string | null;
}

export interface RunMonitoringDecisionHistoryItem {
  decision: string;
  decisionLabel: string;
  reviewerId?: string | null;
  reviewedAt?: string | null;
  comment?: string | null;
  score?: number | null;
  tone: RunMonitoringTone;
}

export interface RunMonitoringPageState {
  generatedAt?: string | null;
  terminal: boolean;
  streamRecommended: boolean;
  freshnessSeconds?: number | null;
  streamMode?: string | null;
  emptyReason?: string | null;
  warnings: string[];
}

export interface RunMonitoringResponse {
  header: RunMonitoringHeader;
  metadata: RunMonitoringMetaItem[];
  eventLog: RunMonitoringEventItem[];
  timeline: RunMonitoringTimeline;
  currentTask: RunMonitoringCurrentTask;
  metricRail: RunMonitoringMetricRail;
  actions: RunMonitoringActionPanel;
  artifacts: RunMonitoringArtifactLink[];
  decisionHistory?: RunMonitoringDecisionHistoryItem[];
  runComparison?: RunMonitoringRunComparison[];
  diagnostics?: RunMonitoringDiagnostics | null;
  pipelineComparison?: RunMonitoringPipelineComparison | null;
  pageState: RunMonitoringPageState;
}

export interface RunMonitoringDecisionRequest {
  projectId?: string;
  decision: 'accepted' | 'rejected' | 'needs_changes' | 'overridden' | string;
  comment?: string;
  score?: number;
  reviewerId?: string;
  reviewedAt?: string;
  qualityStatus?: string;
  usedMetricCodes?: string[];
  provenance?: Record<string, unknown>;
  createdBy?: string;
}

export interface RunMonitoringDecisionResponse {
  runId: string;
  decision: string;
  score?: number | null;
  reviewerId?: string | null;
  reviewedAt?: string | null;
  qualityStatus?: string | null;
  recordedSignals: string[];
  recordedAt?: string | null;
  status: string;
}

export interface RunMonitoringActionRequest {
  projectId?: string;
  action: 'pause' | 'resume' | 'cancel' | 'retry' | 'approve' | 'reject' | string;
  comment?: string;
  actorId?: string;
  provenance?: Record<string, unknown>;
  createdBy?: string;
}

export interface RunMonitoringActionResponse {
  runId: string;
  action: string;
  status: string;
  statusLabel: string;
  message?: string | null;
  recordedAt?: string | null;
}

export interface RunToScenarioDraftRequest {
  projectId?: string;
  packageCode?: string;
  name?: string;
  goal?: string;
  checkType?: string;
  qualityThreshold?: number;
  promptVersionId?: string;
  modelId?: string;
  requireHumanApproval?: boolean;
  compareWithBaseline?: boolean;
  baselineId?: string;
  labels?: Record<string, unknown>;
  createdBy?: string;
}

export interface RunToScenarioDraftResponse {
  sourceRunId: string;
  scorecardId?: string | null;
  draft: {
    draftId: string;
    status?: string | null;
    validation?: {
      valid: boolean;
      errors?: Array<{ field: string; message: string }>;
      warnings?: string[];
    } | null;
  };
  sourceRun?: Record<string, unknown> | null;
  failedMetrics: Array<{
    code: string;
    status?: string | null;
    score?: number | null;
    hardGate: boolean;
    reason?: string | null;
  }>;
  traceEventCount: number;
  promotionContext: Record<string, unknown>;
  createdAt?: string | null;
}
