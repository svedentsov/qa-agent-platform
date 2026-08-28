export type PushInvestigationWindowDays = 7 | 30 | 90;

export type PushInvestigationRunScope = 'batch' | 'all' | 'corrections';

export type PushInvestigationBaselineMode =
  | 'previous-compatible'
  | 'explicit';

export type PushInvestigationHierarchy = 'macro' | 'formula';

export type PushInvestigationMetric =
  | 'delta'
  | 'score'
  | 'coverage'
  | 'state';

export type PushInvestigationMetricStatus =
  | 'AVAILABLE'
  | 'PARTIAL'
  | 'N_A'
  | 'FAILED'
  | 'NOT_CALCULATED';

export type PushInvestigationCompatibility =
  | 'COMPATIBLE'
  | 'DIFFERENT'
  | 'NO_BASELINE';

export type PushInvestigationComparability =
  | 'COMPARABLE'
  | 'INCOMPATIBLE'
  | 'NO_BASELINE';

export type PushInvestigationNodeType =
  | 'MACRO_GROUP'
  | 'FAMILY'
  | 'SCORE_GROUP'
  | 'EVALUATOR';

export type PushInvestigationSeverity =
  | 'danger'
  | 'warning'
  | 'informative'
  | 'neutral'
  | 'DANGER'
  | 'WARNING'
  | 'INFORMATIVE'
  | 'NEUTRAL';

export type PushInvestigationValue = {
  status: PushInvestigationMetricStatus;
  value: number | null;
};

export type PushInvestigationDenominatorValue = {
  status: PushInvestigationMetricStatus;
  numerator: number | null;
  denominator: number | null;
  percent: number | null;
  denominatorCode: string | null;
};

export type PushInvestigationSnapshot = {
  token: string;
  generatedAt: string;
  dataWatermark: string;
  expiresAt: string;
  isCurrent: boolean;
};

export type PushInvestigationCapabilities = {
  export: boolean;
  sourcePreview: boolean;
  explicitBaseline: boolean;
  profileFilter: boolean;
  modelFilter: boolean;
  formulaGroups: boolean;
  uiMacroGroups: boolean;
};

export type PushInvestigationAppliedSelection = {
  windowDays: PushInvestigationWindowDays;
  from: string;
  to: string;
  runScope: PushInvestigationRunScope;
  baselineMode: PushInvestigationBaselineMode;
  hierarchy: PushInvestigationHierarchy;
  metric: PushInvestigationMetric;
  candidateRunId: string | null;
  baselineRunId: string | null;
  populationCompatibilityStatus: PushInvestigationCompatibility;
  populationCompatibilityReason: string | null;
};

export type PushInvestigationSummaryFact = {
  code: string;
  severity: PushInvestigationSeverity;
  runId: string | null;
  baselineRunId: string | null;
  nodeId: string | null;
  parameters: Record<string, unknown>;
};

export type PushInvestigationRun = {
  runId: string;
  shortLabel: string;
  occurredAt: string;
  completedAt: string | null;
  sourceFilename: string | null;
  sourceState: string;
  runType: string;
  status: string;
  systemBatchVerdict: string | null;
  effectiveBatchVerdict: string | null;
  score: PushInvestigationValue;
  formulaCoverage: PushInvestigationDenominatorValue;
  executionCompleteness: PushInvestigationDenominatorValue;
  configFingerprint: string | null;
  populationFingerprint: string | null;
  segmentId: string;
  profileId: string | null;
  profileVersion: string | null;
  baselineRunId: string | null;
  populationCompatibilityStatus: PushInvestigationCompatibility;
  populationCompatibilityReason: string | null;
  resultUrl: string;
};

export type PushInvestigationSegment = {
  segmentId: string;
  runIds: string[];
  reasonCode: string | null;
};

export type PushInvestigationCell = {
  runId: string;
  metricStatus: PushInvestigationMetricStatus;
  score: number | null;
  delta: number | null;
  populationCompatibilityStatus: PushInvestigationCompatibility;
  metricComparabilityStatus: PushInvestigationComparability;
  coverageNumerator: number | null;
  coverageDenominator: number | null;
  coverageCode: string | null;
  executionStatus: string | null;
  systemVerdict: string | null;
  effectiveVerdict: string | null;
  frozenVersion: string | null;
  affectedRowCount: number;
  anomalyIds: string[];
  selectionId: string | null;
};

export type PushInvestigationHierarchyRow = {
  nodeId: string;
  nodeType: PushInvestigationNodeType;
  parentNodeId: string | null;
  code: string;
  name: string;
  depth: number;
  hasChildren: boolean;
  cells: PushInvestigationCell[];
};

export type PushInvestigationAnomaly = {
  anomalyId: string;
  type: string;
  severity: PushInvestigationSeverity;
  rank: number;
  rankReasonCode: string;
  titleCode: string;
  parameters: Record<string, unknown>;
  runId: string;
  baselineRunId: string | null;
  nodeId: string | null;
  evaluatorCode: string | null;
  metric: string | null;
  value: number | null;
  delta: number | null;
  denominator: number | null;
  populationCompatibilityStatus: PushInvestigationCompatibility;
  metricComparabilityStatus: PushInvestigationComparability;
  affectedRowCount: number;
  selectionId: string | null;
  navigationTarget: string | null;
};

export type PushInvestigationLegends = {
  metricStatuses: Record<string, string>;
  comparisonStatuses: Record<string, string>;
  anomalyTypes: Record<string, string>;
};

export type PushQualityInvestigationResponse = {
  contractVersion: 'push-quality-investigation-v1' | string;
  snapshot: PushInvestigationSnapshot;
  capabilities: PushInvestigationCapabilities;
  selection: PushInvestigationAppliedSelection;
  summaryFacts: PushInvestigationSummaryFact[];
  runs: PushInvestigationRun[];
  segments: PushInvestigationSegment[];
  hierarchyRows: PushInvestigationHierarchyRow[];
  anomalies: PushInvestigationAnomaly[];
  legends: PushInvestigationLegends;
};

export type PushInvestigationFilters = {
  windowDays: PushInvestigationWindowDays;
  runScope: PushInvestigationRunScope;
  candidateRunId: string | null;
  baselineMode: PushInvestigationBaselineMode;
  baselineRunId: string | null;
  hierarchy: PushInvestigationHierarchy;
  metric: PushInvestigationMetric;
};

export type PushInvestigationAffectedResult = {
  evaluatorCode: string;
  rowEvaluationId: string | null;
  status: string;
  score: number | null;
  reasonSummary: string | null;
  hasEvidence: boolean;
  rank: number;
  rowDetailUrl: string | null;
};

export type PushInvestigationAffectedRow = {
  rowId: string;
  rowNumber: number;
  rowEvaluationId: string | null;
  systemVerdict: string | null;
  effectiveVerdict: string | null;
  sourceState: string;
  contentVisibility: string;
  sourcePreviewAllowed: boolean;
  sourcePreview: string | null;
  results: PushInvestigationAffectedResult[];
};

export type PushInvestigationAffectedRowsResponse = {
  contractVersion: 'push-quality-investigation-v1' | string;
  snapshotToken: string;
  selection: {
    selectionId: string;
    runId: string;
    nodeId: string;
    nodeType: PushInvestigationNodeType;
    evaluatorCodes: string[];
    policyCode: string | null;
  };
  page: number;
  size: number;
  totalItems: number;
  totalPages: number;
  items: PushInvestigationAffectedRow[];
};

export type PushInvestigationExactResultSelection = {
  runId: string;
  rowId: string;
  rowNumber: number;
  rowEvaluationId: string;
  evaluatorCode: string;
  result: PushInvestigationAffectedResult;
  row: PushInvestigationAffectedRow;
};
