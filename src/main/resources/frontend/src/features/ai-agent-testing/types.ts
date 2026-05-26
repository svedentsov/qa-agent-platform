export interface AIAgentTestingOverview {
  agents: AIAgentTestingAgent[];
  recentRuns: AIAgentTestingRun[];
  analytics: AIAgentTestingAnalytics;
  successTrend: AIAgentTestingTrendPoint[];
  generatedAt: string;
}

export interface AIAgentTestingAgent {
  name: string;
  title: string;
  description: string;
  level: string;
  category?: string | null;
  categoryLabel?: string | null;
  status: string;
  latestRunAt?: string | null;
  runCount: number;
  successRate?: number | null;
}

export interface AIAgentTestingRun {
  id: string;
  agentName: string;
  title: string;
  status: string;
  verdict: string;
  durationMs?: number | null;
  startedAt?: string | null;
  completedAt?: string | null;
  source: 'history' | 'testbench' | string;
}

export interface AIAgentTestingAnalytics {
  agentsCount: number;
  totalRuns: number;
  passedRuns: number;
  failedRuns: number;
  runningRuns: number;
  testbenchRuns: number;
  successRate: number;
  successRateDelta: number;
  avgResponseTimeSeconds: number;
  avgResponseTimeDeltaSeconds: number;
}

export interface AIAgentTestingTrendPoint {
  label: string;
  value: number;
}

export interface AIAgentTestingRunDetail {
  run: RunIdentityDto;
  scenario?: ScenarioIdentityDto | null;
  agent: AgentIdentityDto;
  input: RunInputDto;
  prompt?: PromptSnapshotDto | null;
  output: RunOutputDto;
  metrics: RunMetricsDto;
  scorecard: RunScorecardDto;
  risk: RunRiskDto;
  qualityChecks: QualityCheckDetailDto[];
  trace: TraceEventDetailDto[];
  artifacts: ArtifactSummaryDto[];
  baseline?: BaselineSummaryDto | null;
  recommendation: RecommendationDto;
  generatedAt: string;
}

export interface RunIdentityDto {
  id: string;
  runSetId?: string | null;
  status: string;
  verdict?: string | null;
  progress?: number | null;
  currentStage?: string | null;
  startedAt?: string | null;
  completedAt?: string | null;
  durationMs?: number | null;
  errorMessage?: string | null;
}

export interface ScenarioIdentityDto {
  id?: string | null;
  versionId?: string | null;
  version?: string | null;
  code?: string | null;
  title?: string | null;
  packageTitle?: string | null;
}

export interface AgentIdentityDto {
  name: string;
  title: string;
  description?: string | null;
  level?: string | null;
  category?: string | null;
  categoryLabel?: string | null;
}

export interface RunInputDto {
  payload: Record<string, unknown>;
  expectedBehavior: Record<string, unknown>;
  policyConstraints: Record<string, unknown>;
  modelConfig: Record<string, unknown>;
}

export interface PromptSnapshotDto {
  renderedPrompt?: string | null;
  available: boolean;
}

export interface RunOutputDto {
  rawModelOutput?: string | null;
  parsedOutput: Record<string, unknown>;
  parsedItemCount: number;
  empty: boolean;
}

export interface RunMetricsDto {
  durationMs?: number | null;
  durationSeconds?: number | null;
  promptTokens?: number | null;
  completionTokens?: number | null;
  totalTokens?: number | null;
  estimatedCostUsd?: number | null;
  checksPassed: number;
  checksFailed: number;
  checksWarning: number;
  blockingFailures: number;
  traceEvents: number;
}

export interface RunScorecardDto {
  totalScore: number;
  verdict: string;
  verdictLabel: string;
  source: string;
  weightsVisibleByDefault: boolean;
  criteria: ScoreCriterionDto[];
}

export interface ScoreCriterionDto {
  code: string;
  label: string;
  score: number;
  weight?: number | null;
  contribution?: number | null;
  status: string;
  explanation?: string | null;
}

export interface RunRiskDto {
  level: 'LOW' | 'MEDIUM' | 'HIGH' | string;
  score: number;
  distribution: RiskDistributionDto[];
  factors: RiskFactorDto[];
  majorIssues: number;
  minorIssues: number;
}

export interface RiskDistributionDto {
  level: string;
  label: string;
  count: number;
  percent: number;
}

export interface RiskFactorDto {
  code: string;
  title: string;
  severity: string;
  explanation: string;
}

export interface QualityCheckDetailDto {
  code: string;
  title: string;
  status: string;
  blocking: boolean;
  summary?: string | null;
  details: Record<string, unknown>;
  sortOrder: number;
}

export interface TraceEventDetailDto {
  stage: string;
  status: string;
  progress?: number | null;
  message?: string | null;
  timestamp?: string | null;
}

export interface ArtifactSummaryDto {
  id: string;
  artifactType: string;
  title: string;
  internalUri: string;
  metadata: Record<string, unknown>;
  createdAt?: string | null;
}

export interface BaselineSummaryDto {
  id: string;
  runId: string;
  baselineVersion: string;
  status: string;
  approvedBy?: string | null;
  approvedAt?: string | null;
}

export interface RecommendationDto {
  tone: 'success' | 'warning' | 'danger' | 'info' | string;
  title: string;
  message: string;
}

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

export interface AIAgentTestingScenarioCatalog {
  packages: ScenarioPackageSummaryDto[];
  generatedAt: string;
}

export interface ScenarioPackageSummaryDto {
  id: string;
  code: string;
  title: string;
  version?: string | null;
  description?: string | null;
  status: string;
  scenarios: ScenarioSummaryDto[];
}

export interface ScenarioSummaryDto {
  id: string;
  code: string;
  title: string;
  agentName: string;
  activeVersionId?: string | null;
  activeVersion?: string | null;
  lastRunId?: string | null;
  lastVerdict?: string | null;
  lastRiskLevel?: string | null;
  baselineRunId?: string | null;
  runCount: number;
  successRate?: number | null;
  hasOracle: boolean;
}

export interface TestbenchRunDto {
  runId: string;
  agentName: string;
  scenarioVersionId: string;
  scenarioId: string;
  status: string;
  verdict?: string | null;
  progress?: number | null;
}

export interface TestbenchBaselineDto {
  id: string;
  agentName: string;
  scenarioId: string;
  scenarioVersionId: string;
  runId: string;
  baselineVersion: string;
  status: string;
}

export interface AIAgentTestingScenarioDetail {
  header: ScenarioDetailHeaderDto;
  meta: ScenarioDetailMetaStripDto;
  payload: ScenarioPayloadDto;
  expectedResult: ScenarioExpectedResultDto;
  description: ScenarioDescriptionDto;
  scoreTrend: ScoreTrendPointDto[];
  latestRun?: ScenarioLatestRunDto | null;
  failedAssertions: ScenarioAssertionDto[];
  approvalChecklist: ScenarioApprovalChecklistDto;
  artifacts: ScenarioArtifactDto[];
  artifactPreviews: ScenarioArtifactPreviewDto[];
  liveRun?: ScenarioLiveRunDto | null;
  versions: ScenarioVersionHistoryDto[];
  versionDiff?: ScenarioVersionDiffDto | null;
  reviewReadiness: ScenarioReviewReadinessDto;
  actions: ScenarioActionDto[];
  tags: string[];
  additional: ScenarioAdditionalInfoDto;
  generatedAt: string;
}

export interface ScenarioDetailHeaderDto {
  scenarioId: string;
  code: string;
  title: string;
  status: string;
  statusLabel: string;
  ownerName?: string | null;
  ownerRole?: string | null;
  version?: string | null;
  agentName: string;
  agentTitle: string;
  agentVersion?: string | null;
  promptVersion?: string | null;
  model?: string | null;
  temperature?: number | null;
}

export interface ScenarioDetailMetaStripDto {
  dataset?: ScenarioDatasetDto | null;
  knowledgeSource?: ScenarioKnowledgeSourceDto | null;
  baseline?: ScenarioBaselineReferenceDto | null;
}

export interface ScenarioDatasetDto {
  title: string;
  recordCount?: number | null;
}

export interface ScenarioKnowledgeSourceDto {
  title: string;
  version?: string | null;
  updatedAt?: string | null;
}

export interface ScenarioBaselineReferenceDto {
  runId?: string | null;
  version?: string | null;
  date?: string | null;
  metricName?: string | null;
  score?: number | null;
}

export interface ScenarioPayloadDto {
  value: Record<string, unknown>;
  format: string;
  empty: boolean;
}

export interface ScenarioExpectedResultDto {
  schema: Record<string, unknown>;
  schemaUri?: string | null;
  schemaLabel?: string | null;
  stats: SchemaStatDto[];
  successCriteria: string[];
  negativeCases: string[];
  boundaryCases: string[];
  traceabilityRequirements: string[];
  validationIssues: SchemaValidationIssueDto[];
}

export interface SchemaStatDto {
  label: string;
  value: number;
}

export interface SchemaValidationIssueDto {
  code: string;
  severity: string;
  message: string;
}

export interface ScenarioDescriptionDto {
  text?: string | null;
}

export interface ScoreTrendPointDto {
  timestamp?: string | null;
  label: string;
  score?: number | null;
  threshold?: number | null;
  runId?: string | null;
  status?: string | null;
}

export interface ScenarioLatestRunDto {
  runId: string;
  status: string;
  statusLabel: string;
  startedAt?: string | null;
  durationMs?: number | null;
  environment?: string | null;
  initiatedBy?: string | null;
  agentVersion?: string | null;
  promptVersion?: string | null;
  model?: string | null;
  score?: number | null;
  threshold?: number | null;
  reviewStatus?: string | null;
}

export interface ScenarioLiveRunDto {
  runId: string;
  status: string;
  statusLabel: string;
  progress?: number | null;
  currentStage?: string | null;
  running: boolean;
  stages: RunStageDto[];
  logs: RunLogDto[];
  scorecard: ScenarioRunScorecardDto;
  failedAssertions: ScenarioAssertionDto[];
  artifacts: ScenarioArtifactDto[];
}

export interface RunStageDto {
  code: string;
  label: string;
  status: string;
  progress?: number | null;
  message?: string | null;
  timestamp?: string | null;
}

export interface RunLogDto {
  level: string;
  source: string;
  message: string;
  timestamp?: string | null;
}

export interface ScenarioRunScorecardDto {
  totalScore?: number | null;
  verdict?: string | null;
  verdictLabel?: string | null;
  criteria: ScenarioScoreCriterionDto[];
}

export interface ScenarioScoreCriterionDto {
  code: string;
  label: string;
  score?: number | null;
  weight?: number | null;
  status: string;
  explanation?: string | null;
}

export interface ScenarioAssertionDto {
  code: string;
  title: string;
  message?: string | null;
  severity: string;
  blocking: boolean;
  source: string;
}

export interface ScenarioApprovalChecklistDto {
  completed: number;
  total: number;
  progressPercent: number;
  items: ScenarioApprovalChecklistItemDto[];
  canApprove: boolean;
}

export interface ScenarioApprovalChecklistItemDto {
  code: string;
  label: string;
  checked: boolean;
  required: boolean;
  checkedBy?: string | null;
  checkedAt?: string | null;
}

export interface ScenarioArtifactDto {
  id: string;
  artifactType: string;
  title: string;
  internalUri: string;
  metadata: Record<string, unknown>;
  createdAt?: string | null;
}

export interface ScenarioArtifactPreviewDto {
  id: string;
  title: string;
  artifactType: string;
  previewKind: string;
  payload: Record<string, unknown>;
  lines: string[];
  createdAt?: string | null;
}

export interface ScenarioVersionHistoryDto {
  versionId: string;
  version: string;
  active: boolean;
  promptVersion?: string | null;
  model?: string | null;
  temperature?: number | null;
  payloadFingerprint?: string | null;
  expectedFingerprint?: string | null;
  criteriaCount: number;
}

export interface ScenarioVersionDiffDto {
  leftVersion?: string | null;
  rightVersion?: string | null;
  items: ScenarioVersionDiffItemDto[];
}

export interface ScenarioVersionDiffItemDto {
  section: string;
  label: string;
  changeType: string;
  leftValue: string;
  rightValue: string;
  impact: string;
}

export interface ScenarioReviewReadinessDto {
  status: string;
  blockerCount: number;
  warningCount: number;
  checks: ScenarioReviewCheckDto[];
  recommendations: string[];
}

export interface ScenarioReviewCheckDto {
  code: string;
  label: string;
  status: string;
  severity: string;
  message: string;
}

export interface ScenarioActionDto {
  code: string;
  label: string;
  tone: string;
  enabled: boolean;
  path?: string | null;
}

export interface ScenarioAdditionalInfoDto {
  packageTitle?: string | null;
  environment?: string | null;
  priority?: string | null;
  createdAt?: string | null;
  updatedAt?: string | null;
}

export interface ScenarioRunLaunchResponse {
  runId: string;
  scenarioId: string;
  status: string;
  progress?: number | null;
  runDetailPath?: string | null;
}

export interface RuntimeDiagnosticsQuery {
  modelVersionId?: string;
  projectId?: string;
  baselineRunId?: string;
  includeTracePayload?: boolean;
  eventSource?: string;
  eventType?: string;
  eventStatus?: string;
  search?: string;
  page?: number;
  size?: number;
  sort?: string;
}

export interface RuntimeDiagnosticsResponse {
  header: RuntimeDiagnosticsHeader;
  breadcrumbs: RuntimeDiagnosticsBreadcrumb[];
  tabs: RuntimeDiagnosticsTab[];
  planFact: RuntimeDiagnosticsPlanFact;
  kpis: RuntimeDiagnosticsKpiGrid;
  events: RuntimeDiagnosticsEventPage;
  qualityGate: RuntimeDiagnosticsQualityGate;
  verdictExplanation: RuntimeDiagnosticsVerdictExplanation;
  diagnosticsSummary: RuntimeDiagnosticsSummary;
  charts: RuntimeDiagnosticsCharts;
  insights?: RuntimeDiagnosticsInsights | null;
  rightRail: RuntimeDiagnosticsRightRail;
  actions: RuntimeDiagnosticsActions;
  pageState: RuntimeDiagnosticsPageState;
}

export interface RuntimeDiagnosticsHeader {
  runId: string;
  runDisplayName: string;
  scenarioId?: string | null;
  scenarioName?: string | null;
  projectId?: string | null;
  environment?: string | null;
  agentVersion?: string | null;
  agentName?: string | null;
  status: string;
  statusLabel: string;
  verdict: string;
  verdictLabel: string;
  startedAt?: string | null;
  finishedAt?: string | null;
  durationMs?: number | null;
  durationText?: string | null;
  triggeredBy?: string | null;
  modelName?: string | null;
  modelVersion?: string | null;
  baselineRunId?: string | null;
  live: boolean;
}

export interface RuntimeDiagnosticsBreadcrumb {
  label: string;
  path?: string | null;
  current: boolean;
}

export interface RuntimeDiagnosticsTab {
  key: string;
  label: string;
  targetRoute?: string | null;
  active: boolean;
  enabled: boolean;
  badgeCount?: number | null;
}

export interface RuntimeDiagnosticsPlanFact {
  steps: RuntimeDiagnosticsTimelineStep[];
  legend: RuntimeDiagnosticsLegendItem[];
  expandable: boolean;
  expanded: boolean;
  maxPositiveDeviationMs?: number | null;
  maxNegativeDeviationMs?: number | null;
}

export interface RuntimeDiagnosticsLegendItem {
  key: string;
  label: string;
  tone: string;
}

export interface RuntimeDiagnosticsTimelineStep {
  stepKey: string;
  title: string;
  order: number;
  plannedLabel?: string | null;
  actualLabel?: string | null;
  plannedAt?: string | null;
  actualAt?: string | null;
  plannedDurationMs?: number | null;
  actualDurationMs?: number | null;
  deviationMs?: number | null;
  deviationText?: string | null;
  status: string;
  severity: string;
  blocking: boolean;
  evidenceId?: string | null;
  expectedEventTypes: string[];
  actualEventTypes: string[];
  missingEventTypes: string[];
  eventFilter?: RuntimeDiagnosticsEventFilter | null;
  inspectorPath?: string | null;
}

export interface RuntimeDiagnosticsKpiGrid {
  cards: RuntimeDiagnosticsKpiCard[];
  columnsDesktop: number;
  columnsTablet: number;
  columnsMobile: number;
}

export interface RuntimeDiagnosticsKpiCard {
  key: string;
  title: string;
  value: string;
  unit?: string | null;
  subtitle?: string | null;
  expectedText?: string | null;
  status: string;
  severity: string;
  icon?: string | null;
  numericValue?: number | null;
  threshold?: number | null;
  trend?: string | null;
  eventFilter?: RuntimeDiagnosticsEventFilter | null;
  baselineDelta?: RuntimeDiagnosticsBaselineDelta | null;
}

export interface RuntimeDiagnosticsEventPage {
  rows: RuntimeDiagnosticsEventRow[];
  filters: RuntimeDiagnosticsEventFilters;
  pagination: RuntimeDiagnosticsPagination;
  columns: RuntimeDiagnosticsTableColumn[];
  autoRefreshEnabled: boolean;
  lastUpdatedAt?: string | null;
}

export interface RuntimeDiagnosticsEventFilters {
  eventSource?: string | null;
  eventType?: string | null;
  eventStatus?: string | null;
  search?: string | null;
  sort?: string | null;
  sources: RuntimeDiagnosticsFilterOption[];
  eventTypes: RuntimeDiagnosticsFilterOption[];
  statuses: RuntimeDiagnosticsFilterOption[];
}

export interface RuntimeDiagnosticsFilterOption {
  value: string;
  label: string;
  count: number;
}

export interface RuntimeDiagnosticsPagination {
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
  first: boolean;
  last: boolean;
}

export interface RuntimeDiagnosticsTableColumn {
  key: string;
  label: string;
  width: string;
  visible: boolean;
}

export interface RuntimeDiagnosticsEventRow {
  id: string;
  occurredAt?: string | null;
  timeText?: string | null;
  stepTitle: string;
  source: string;
  eventType: string;
  payloadStatus: string;
  payloadStatusLabel: string;
  payloadSummary?: string | null;
  evidenceLinks: RuntimeDiagnosticsEvidenceLink[];
  tags: string[];
  severity: string;
  expandable: boolean;
  traceId?: string | null;
  spanId?: string | null;
  parentSpanId?: string | null;
  inspectorPath?: string | null;
  maskedPayload?: boolean;
  redactedFields?: string[];
  payload?: Record<string, unknown> | null;
}

export interface RuntimeDiagnosticsEvidenceLink {
  id: string;
  label: string;
  href?: string | null;
  kind: string;
}

export interface RuntimeDiagnosticsQualityGate {
  status: string;
  statusLabel: string;
  score: number;
  threshold: number;
  rulesPassed: number;
  rulesTotal: number;
  blockingViolations: number;
  triggeredRules: RuntimeDiagnosticsTriggeredRule[];
}

export interface RuntimeDiagnosticsVerdictExplanation {
  verdict: string;
  verdictLabel: string;
  tone: string;
  summary: string;
  factors: RuntimeDiagnosticsSummaryItem[];
  recommendations: string[];
}

export interface RuntimeDiagnosticsSummary {
  items: RuntimeDiagnosticsSummaryItem[];
  warnings: string[];
}

export interface RuntimeDiagnosticsSummaryItem {
  key: string;
  label: string;
  value: string;
  tone: string;
  description?: string | null;
}

export interface RuntimeDiagnosticsCharts {
  eventSources: RuntimeDiagnosticsChart;
  latencyDistribution: RuntimeDiagnosticsChart;
  tokenUsage: RuntimeDiagnosticsChart;
  qualityTrend: RuntimeDiagnosticsChart;
}

export interface RuntimeDiagnosticsChart {
  key: string;
  title: string;
  type: string;
  points: RuntimeDiagnosticsChartPoint[];
  emptyReason?: string | null;
}

export interface RuntimeDiagnosticsChartPoint {
  label: string;
  value: number;
  tone: string;
  metadata: Record<string, unknown>;
}

export interface RuntimeDiagnosticsInsights {
  rootCause?: RuntimeDiagnosticsDiagnosticInsight | null;
  anomalies: RuntimeDiagnosticsDiagnosticInsight[];
  recommendations: RuntimeDiagnosticsActionableRecommendation[];
  baselineDeltas: RuntimeDiagnosticsBaselineDelta[];
  emptyStates: RuntimeDiagnosticsEmptyState[];
}

export interface RuntimeDiagnosticsDiagnosticInsight {
  code: string;
  title: string;
  summary?: string | null;
  tone: string;
  severity?: string | null;
  confidence?: string | null;
  source?: string | null;
  eventId?: string | null;
  actionPath?: string | null;
}

export interface RuntimeDiagnosticsActionableRecommendation {
  code: string;
  title: string;
  description?: string | null;
  priority?: string | null;
  tone: string;
  expectedImpact?: string | null;
  eventFilter?: RuntimeDiagnosticsEventFilter | null;
  actionPath?: string | null;
}

export interface RuntimeDiagnosticsBaselineDelta {
  key: string;
  label: string;
  currentValue?: string | null;
  baselineValue?: string | null;
  deltaValue?: number | null;
  deltaText?: string | null;
  tone: string;
  improved: boolean;
}

export interface RuntimeDiagnosticsEmptyState {
  key: string;
  title: string;
  reason: string;
  actionLabel?: string | null;
  actionPath?: string | null;
  tone: string;
}

export interface RuntimeDiagnosticsEventFilter {
  eventSource?: string | null;
  eventType?: string | null;
  eventStatus?: string | null;
  search?: string | null;
}

export interface RuntimeDiagnosticsRightRail {
  finalVerdict: RuntimeDiagnosticsFinalVerdict;
  qualityScore: RuntimeDiagnosticsQualityScore;
  triggeredRules: RuntimeDiagnosticsTriggeredRule[];
  diagnosticsSummary: RuntimeDiagnosticsSummary;
  rootCause?: RuntimeDiagnosticsDiagnosticInsight | null;
  anomalies?: RuntimeDiagnosticsDiagnosticInsight[];
  recommendations?: RuntimeDiagnosticsActionableRecommendation[];
  baselineDeltas?: RuntimeDiagnosticsBaselineDelta[];
  primaryActions: RuntimeDiagnosticsAction[];
}

export interface RuntimeDiagnosticsFinalVerdict {
  verdict: string;
  label: string;
  tone: string;
  summary: string;
  successful: boolean;
}

export interface RuntimeDiagnosticsQualityScore {
  value: number;
  maxValue: number;
  threshold: number;
  tone: string;
  label: string;
}

export interface RuntimeDiagnosticsTriggeredRule {
  code: string;
  name: string;
  source?: string | null;
  severity: string;
  status: string;
  statusLabel: string;
  tone: string;
  passed: boolean;
  blocking: boolean;
  actualValue?: unknown;
  expectedValue?: unknown;
}

export interface RuntimeDiagnosticsActions {
  primary: RuntimeDiagnosticsAction[];
  secondary: RuntimeDiagnosticsAction[];
}

export interface RuntimeDiagnosticsAction {
  key: string;
  label: string;
  icon: string;
  path?: string | null;
  enabled: boolean;
  disabledReason?: string | null;
  tone: string;
}

export interface RuntimeDiagnosticsPageState {
  generatedAt: string;
  terminal: boolean;
  streamRecommended: boolean;
  liveMode?: boolean;
  refreshIntervalMs?: number | null;
  sseEndpoint?: string | null;
  status: string;
  emptyReason?: string | null;
  warnings: string[];
}
