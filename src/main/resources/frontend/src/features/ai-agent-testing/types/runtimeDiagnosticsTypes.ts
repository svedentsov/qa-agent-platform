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
