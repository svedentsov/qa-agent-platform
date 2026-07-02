export interface AIAgentTestingRunCompare {
  left: RunComparisonSideDto;
  right: RunComparisonSideDto;
  deltas: RunComparisonDeltaDto[];
  summary: ComparisonSummaryDto;
  generatedAt: string;
}

export interface RunComparisonSideDto {
  runId: string;
  title?: string | null;
  agentName: string;
  status: string;
  verdict?: string | null;
  totalScore?: number | null;
  riskLevel?: string | null;
  durationMs?: number | null;
  totalTokens?: number | null;
  estimatedCostUsd?: number | null;
}

export interface RunComparisonDeltaDto {
  group: string;
  label: string;
  leftValue: string;
  rightValue: string;
  direction: string;
  severity: string;
  explanation: string;
}

export interface ComparisonSummaryDto {
  verdict: string;
  title: string;
  message: string;
  improved: number;
  degraded: number;
  unchanged: number;
}

export interface BaselineComparisonQuery {
  leftRunId?: string | null;
  baselineRunId?: string | null;
  scenarioId?: string | null;
  packageId?: string | null;
  selectedMetric?: string | null;
  selectedAssertion?: string | null;
}

export interface AIAgentTestingBaselineComparison {
  breadcrumbs: BaselineComparisonBreadcrumb[];
  tabs: BaselineComparisonTab[];
  context: BaselineComparisonContext;
  runs: BaselineComparisonRunPair;
  metrics: BaselineComparisonMetricRow[];
  recommendation: BaselineComparisonRecommendation;
  details: BaselineComparisonDetails;
  responsePreview: BaselineComparisonResponsePreview;
  assertions: BaselineComparisonAssertionTransition[];
  failedMetrics: BaselineComparisonFailedMetric[];
  metricDrillDown: BaselineComparisonMetricDrillDown[];
  caseComparisons: BaselineComparisonCaseComparison[];
  scoreDistribution: BaselineComparisonScoreDistribution;
  scoreHistory: BaselineComparisonScoreHistoryPoint[];
  baselineFreshness: BaselineComparisonFreshness;
  auditTrail: BaselineComparisonAuditEvent[];
  actions: BaselineComparisonAction[];
  pageState: BaselineComparisonPageState;
  generatedAt: string;
}

export interface BaselineComparisonBreadcrumb {
  label: string;
  path?: string | null;
  current: boolean;
}

export interface BaselineComparisonTab {
  key: string;
  label: string;
  active: boolean;
  enabled: boolean;
  badgeCount?: number | null;
}

export interface BaselineComparisonContext {
  scenarioName?: string | null;
  scenarioId?: string | null;
  scenarioCode?: string | null;
  agentName: string;
  agentTitle?: string | null;
  modelName?: string | null;
  promptVersion?: string | null;
  datasetName?: string | null;
  environment?: string | null;
  ownerName?: string | null;
  teamName?: string | null;
}

export interface BaselineComparisonRunPair {
  candidate: BaselineComparisonRunSide;
  baseline?: BaselineComparisonRunSide | null;
}

export interface BaselineComparisonRunSide {
  runId: string;
  role: 'candidate' | 'baseline' | string;
  title?: string | null;
  status?: string | null;
  verdict?: string | null;
  startedAt?: string | null;
  completedAt?: string | null;
  environment?: string | null;
  ownerName?: string | null;
  totalScore?: number | null;
  passRate?: number | null;
  latencySeconds?: number | null;
  estimatedCostUsd?: number | null;
  totalTokens?: number | null;
  baseline: boolean;
}

export interface BaselineComparisonMetricRow {
  key: string;
  label: string;
  unit?: string | null;
  candidate: BaselineComparisonMetricValue;
  baseline: BaselineComparisonMetricValue;
  absoluteDelta?: number | null;
  absoluteDeltaDisplay?: string | null;
  percentDelta?: number | null;
  percentDeltaDisplay?: string | null;
  confidenceInterval?: string | null;
  pValue?: number | null;
  significanceLabel?: string | null;
  direction: 'improved' | 'degraded' | 'flat' | string;
  trend: 'up' | 'down' | 'flat' | string;
  severity: 'success' | 'warning' | 'danger' | 'neutral' | string;
  lowerIsBetter: boolean;
}

export interface BaselineComparisonMetricValue {
  numeric?: number | null;
  display: string;
}

export interface BaselineComparisonRecommendation {
  decision: 'promote' | 'reject' | 'review_required' | string;
  tone: 'success' | 'warning' | 'danger' | 'info' | string;
  title: string;
  message: string;
  primaryActionLabel: string;
  primaryActionEnabled: boolean;
  confidenceLevel?: string | null;
  confidenceScore?: number | null;
  reasons: string[];
}

export interface BaselineComparisonDetails {
  candidateSampleSize: number;
  baselineSampleSize: number;
  matchedCount: number;
  unmatchedCount: number;
  method: string;
  multiplicityCorrection: string;
  unitOfAnalysis: string;
  stratification: string;
  configurationPath?: string | null;
}

export interface BaselineComparisonResponsePreview {
  requestId: string;
  promptSnippet?: string | null;
  candidateAnswer?: string | null;
  baselineAnswer?: string | null;
  differenceCount: number;
  selectedExampleLabel?: string | null;
  diffSegments: BaselineComparisonResponseDiffSegment[];
}

export interface BaselineComparisonResponseDiffSegment {
  type: 'equal' | 'added' | 'removed' | 'changed' | string;
  candidateText?: string | null;
  baselineText?: string | null;
}

export interface BaselineComparisonAssertionTransition {
  code: string;
  title: string;
  baselineStatus: string;
  candidateStatus: string;
  transition: string;
  tone: 'success' | 'warning' | 'danger' | 'neutral' | string;
  changed: boolean;
  blocking: boolean;
  summary?: string | null;
}

export interface BaselineComparisonFailedMetric {
  key: string;
  label: string;
  candidateValue: string;
  baselineValue: string;
  delta: string;
  severity: string;
}

export interface BaselineComparisonMetricDrillDown {
  metricKey: string;
  title: string;
  severity: string;
  reasons: string[];
  cases: BaselineComparisonCaseEvidence[];
  relatedAssertions: string[];
  artifactRefs: string[];
}

export interface BaselineComparisonCaseEvidence {
  caseKey: string;
  title: string;
  candidateStatus: string;
  baselineStatus: string;
  candidateScore?: number | null;
  baselineScore?: number | null;
  deltaDisplay?: string | null;
  severity: string;
}

export interface BaselineComparisonCaseComparison {
  caseKey: string;
  title: string;
  candidateStatus: string;
  baselineStatus: string;
  candidateScore?: number | null;
  baselineScore?: number | null;
  deltaDisplay?: string | null;
  matched: boolean;
  changed: boolean;
  severity: string;
}

export interface BaselineComparisonScoreDistribution {
  candidate: BaselineComparisonDistributionPoint[];
  baseline: BaselineComparisonDistributionPoint[];
}

export interface BaselineComparisonDistributionPoint {
  label: string;
  value?: number | null;
}

export interface BaselineComparisonScoreHistoryPoint {
  runId: string;
  startedAt?: string | null;
  score?: number | null;
  verdict?: string | null;
  candidate: boolean;
  baseline: boolean;
}

export interface BaselineComparisonFreshness {
  status: 'fresh' | 'aging' | 'review_required' | 'missing' | string;
  label: string;
  message: string;
  ageDays: number;
  promptChanged: boolean;
  modelChanged: boolean;
  datasetChanged: boolean;
  reasons: string[];
}

export interface BaselineComparisonAuditEvent {
  action: string;
  actor: string;
  createdAt?: string | null;
  summary: string;
  details: Record<string, unknown>;
}

export interface BaselineComparisonAction {
  code: string;
  label: string;
  tone: string;
  enabled: boolean;
  path?: string | null;
  disabledReason?: string | null;
}

export interface BaselineComparisonPageState {
  status: string;
  baselineFound: boolean;
  candidateFound: boolean;
  terminal: boolean;
  warnings: string[];
  metadata: Record<string, unknown>;
}

export interface BaselinePromotionResult {
  baselineId: string;
  runId: string;
  baselineVersion: string;
  status: string;
  approvedBy?: string | null;
  approvedAt?: string | null;
}

