export interface EvidenceTraceQuery {
  modelVersionId?: string;
  projectId?: string;
  selectedMetricCode?: string;
  selectedEvidenceId?: string;
  relationStatus?: string;
  objectType?: string;
  query?: string;
  offset?: number;
  limit?: number;
}

export interface EvidenceTraceHeader {
  runId?: string | null;
  displayEvaluationId?: string | null;
  displayRunId?: string | null;
  scorecardId?: string | null;
  modelVersionId?: string | null;
  projectId?: string | null;
  agentName?: string | null;
  agentLevel?: string | null;
  scenario?: string | null;
  scenarioVersion?: string | null;
  modelName?: string | null;
  environment?: string | null;
  status?: string | null;
  verdict?: string | null;
  score?: number | null;
  scorePercent?: number | null;
  confidence?: number | null;
  startedAt?: string | null;
  calculatedAt?: string | null;
  durationMs?: number | null;
  initiator?: string | null;
}

export interface EvidenceTraceNavigationTab {
  code: string;
  label: string;
  count: number;
  active: boolean;
}

export interface EvidenceTraceGraphStage {
  code: string;
  label: string;
  description?: string | null;
  count: number;
  tone?: string | null;
  icon?: string | null;
  filterRelationStatus?: string | null;
  filterObjectType?: string | null;
  examples: string[];
}

export interface EvidenceTraceGraphEdge {
  from: string;
  to: string;
  label?: string | null;
  count: number;
}

export interface EvidenceTraceGraph {
  stages: EvidenceTraceGraphStage[];
  edges: EvidenceTraceGraphEdge[];
  detailLevel?: string | null;
  linkedOnly: boolean;
}

export interface EvidenceTraceObjectGraphColumn {
  code: string;
  label: string;
  count: number;
  visibleCount: number;
}

export interface EvidenceTraceObjectGraphNode {
  id: string;
  objectRef?: string | null;
  objectType?: string | null;
  label?: string | null;
  subtitle?: string | null;
  column: string;
  status?: string | null;
  coveragePercent?: number | null;
  confidence?: number | null;
  synthetic: boolean;
  metadata?: Record<string, unknown> | null;
}

export interface EvidenceTraceObjectGraphEdge {
  id: string;
  sourceNodeId: string;
  targetNodeId: string;
  linkId?: string | null;
  relationType?: string | null;
  relationStatus?: string | null;
  label?: string | null;
  coveragePercent?: number | null;
  required: boolean;
  verified: boolean;
  impact?: string | null;
  metadata?: Record<string, unknown> | null;
}

export interface EvidenceTraceObjectGraphViewport {
  layout?: string | null;
  maxVisiblePerColumn: number;
  truncated: boolean;
}

export interface EvidenceTraceObjectGraph {
  columns: EvidenceTraceObjectGraphColumn[];
  nodes: EvidenceTraceObjectGraphNode[];
  edges: EvidenceTraceObjectGraphEdge[];
  selectedPathNodeIds?: string[];
  selectedPathEdgeIds?: string[];
  viewport: EvidenceTraceObjectGraphViewport;
}

export interface EvidenceTraceFormulaBreakdown {
  expression?: string | null;
  numerator?: number | null;
  denominator?: number | null;
  resultPercent?: number | null;
  explanation?: string | null;
  source?: string | null;
  sourceLabel?: string | null;
}

export interface EvidenceTraceCalculationSource {
  code: string;
  label: string;
  source?: string | null;
  sourceLabel?: string | null;
  value?: string | null;
  confidence?: string | null;
}

export interface EvidenceTraceRelationCoverage {
  relationType: string;
  label: string;
  total: number;
  supports: number;
  partial: number;
  missing: number;
  coveragePercent?: number | null;
  status?: string | null;
}

export interface EvidenceTraceProblemLink {
  linkId?: string | null;
  sourceRef?: string | null;
  targetRef?: string | null;
  relationType?: string | null;
  relationStatus?: string | null;
  impact?: string | null;
  coveragePercent?: number | null;
  reason?: string | null;
  suggestedAction?: string | null;
}

export interface EvidenceTraceSummary {
  linkId?: string | null;
  objectId?: string | null;
  label?: string | null;
  subtitle?: string | null;
  objectType?: string | null;
  relationStatus?: string | null;
  relationLabel?: string | null;
  coveragePercent?: number | null;
  verified: boolean;
  metricCode?: string | null;
  lastUpdated?: string | null;
}

export interface EvidenceTraceSelectedMetric {
  metricCode?: string | null;
  metricName?: string | null;
  description?: string | null;
  groupCode?: string | null;
  groupName?: string | null;
  rawValue?: number | null;
  normalizedScore?: number | null;
  scorePercent?: number | null;
  weightPercent?: number | null;
  contribution?: number | null;
  confidence?: number | null;
  status?: string | null;
  statusLabel?: string | null;
  formula?: string | null;
  formulaBreakdown?: EvidenceTraceFormulaBreakdown | null;
  calculationSources: EvidenceTraceCalculationSource[];
  relationCoverage: EvidenceTraceRelationCoverage[];
  problemLinks: EvidenceTraceProblemLink[];
  supportedCount: number;
  requiredCount: number;
  missingCount: number;
  ambiguousCount: number;
  supportedEvidence: EvidenceTraceSummary[];
  missingLinks: EvidenceTraceSummary[];
  ambiguities: EvidenceTraceSummary[];
}

export interface EvidenceTraceRelatedObject {
  linkId?: string | null;
  objectId?: string | null;
  objectLabel?: string | null;
  objectSubtitle?: string | null;
  objectType?: string | null;
  source?: string | null;
  metricCode?: string | null;
  metricName?: string | null;
  signalCode?: string | null;
  relationType?: string | null;
  relationStatus?: string | null;
  relationLabel?: string | null;
  evidenceSource?: string | null;
  evidenceSourceLabel?: string | null;
  coveragePercent?: number | null;
  required: boolean;
  verified: boolean;
  reviewerId?: string | null;
  reviewerNote?: string | null;
  reviewerReason?: string | null;
  owner?: string | null;
  lastUpdated?: string | null;
  metadata?: Record<string, unknown> | null;
}

export interface EvidenceTraceAction {
  code: string;
  label: string;
  tone?: string | null;
  enabled: boolean;
}

export interface EvidenceTraceInspectorPanel {
  selectedTab?: string | null;
  evidence: EvidenceTraceSummary[];
  missing: EvidenceTraceSummary[];
  ambiguous: EvidenceTraceSummary[];
  actions: EvidenceTraceAction[];
}

export interface EvidenceTraceAuditStatus {
  status?: string | null;
  label?: string | null;
  lastReviewedAt?: string | null;
  reviewerId?: string | null;
  reviewerName?: string | null;
  comment?: string | null;
  reviewCoveragePercent?: number | null;
  reviewerInputAvailable: boolean;
}

export interface EvidenceTraceQualityMetrics {
  totalLinks: number;
  storedLinkCount: number;
  computedLinkCount: number;
  issueCount: number;
  unresolvedIssueCount: number;
  verifiedCount: number;
  reviewCoveragePercent?: number | null;
  averageCoveragePercent?: number | null;
  missingRatePercent?: number | null;
  lastReviewedAt?: string | null;
}

export interface EvidenceTraceReviewHistory {
  eventId?: string | null;
  linkId?: string | null;
  objectRef?: string | null;
  metricCode?: string | null;
  previousStatus?: string | null;
  newStatus?: string | null;
  previousReviewerNote?: string | null;
  newReviewerNote?: string | null;
  actor?: string | null;
  reason?: string | null;
  createdAt?: string | null;
}

export interface EvidenceTraceDeepLink {
  code: string;
  label: string;
  path: string;
  description?: string | null;
}

export interface EvidenceTraceDataHealthIssue {
  code: string;
  label: string;
  severity?: string | null;
  count: number;
  suggestedAction?: string | null;
}

export interface EvidenceTraceDataHealth {
  status?: string | null;
  label?: string | null;
  totalLinks: number;
  storedLinks: number;
  graphNodeCount: number;
  graphEdgeCount: number;
  orphanLinkCount: number;
  linksWithoutMetricCount: number;
  linksWithoutObjectRefCount: number;
  linksWithoutSourceRefCount: number;
  linksWithoutTargetRefCount: number;
  staleLinkCount: number;
  issues: EvidenceTraceDataHealthIssue[];
}

export interface EvidenceTracePageMeta {
  generatedAt?: string | null;
  selectedMetricCode?: string | null;
  selectedEvidenceId?: string | null;
  relationStatus?: string | null;
  objectType?: string | null;
  query?: string | null;
  offset: number;
  limit: number;
  returned: number;
  total: number;
  supportedCount: number;
  partialCount: number;
  missingCount: number;
  ambiguousCount: number;
  unverifiedCount: number;
  artifactCount: number;
  metricCount: number;
  traceEventCount: number;
  storedLinkCount?: number;
  computedLinkCount?: number;
  issueCount?: number;
  unresolvedIssueCount?: number;
  reviewCoveragePercent?: number | null;
  averageCoveragePercent?: number | null;
  serverFiltered?: boolean;
}

export interface EvidenceTraceResponse {
  header: EvidenceTraceHeader;
  tabs: EvidenceTraceNavigationTab[];
  graph: EvidenceTraceGraph;
  objectGraph?: EvidenceTraceObjectGraph | null;
  selectedMetric?: EvidenceTraceSelectedMetric | null;
  relatedObjects: EvidenceTraceRelatedObject[];
  inspector: EvidenceTraceInspectorPanel;
  auditStatus: EvidenceTraceAuditStatus;
  qualityMetrics?: EvidenceTraceQualityMetrics | null;
  reviewHistory: EvidenceTraceReviewHistory[];
  deepLinks: EvidenceTraceDeepLink[];
  dataHealth?: EvidenceTraceDataHealth | null;
  pageMeta: EvidenceTracePageMeta;
}

export interface EvidenceLinkReviewPayload {
  relationStatus?: string;
  verified?: boolean;
  coveragePercent?: number | null;
  reviewerId?: string;
  reviewerNote?: string;
  reviewerReason?: string;
  owner?: string;
  metadata?: Record<string, unknown>;
}

export interface EvidenceLinkBulkReviewPayload extends EvidenceLinkReviewPayload {
  linkIds: string[];
}
