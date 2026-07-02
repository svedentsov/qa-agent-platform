import type { ScoringSimulationResponse } from '../types';

export interface NormalizationWorkbenchQuery {
  modelVersionId?: string;
  projectId?: string;
  distributionDays?: number;
}

export interface NormalizationWorkbenchResponse {
  modelId: string;
  modelName: string;
  modelVersionId: string;
  modelVersion: string;
  versionStatus?: string | null;
  formula?: string | null;
  generatedAt?: string | null;
  versions: NormalizationVersionOption[];
  rows: NormalizationMetricRow[];
  distributions: NormalizationDistribution[];
  scoreSummary?: NormalizationScoreSummary | null;
  formulaGuide?: NormalizationFormulaGuide | null;
  summary?: NormalizationWorkbenchSummary | null;
}

export interface NormalizationVersionOption {
  id: string;
  version: string;
  status?: string | null;
  selected: boolean;
  publishedAt?: string | null;
  createdAt?: string | null;
}

export interface NormalizationMetricRow {
  index: number;
  ruleId?: string | null;
  metricId?: string | null;
  groupId?: string | null;
  metricCode?: string | null;
  metricName?: string | null;
  metricDescription?: string | null;
  rawSignalCode?: string | null;
  rawSignalName?: string | null;
  rawSignalRole?: string | null;
  rawSignalConfidence?: number | null;
  unit?: string | null;
  direction?: string | null;
  directionLabel?: string | null;
  normalization?: string | null;
  normalizationLabel?: string | null;
  displayFormula?: string | null;
  minBound?: number | null;
  targetValue?: number | null;
  warnThreshold?: number | null;
  failThreshold?: number | null;
  maxBound?: number | null;
  clampEnabled: boolean;
  invertEnabled: boolean;
  weightPercent?: number | null;
  exampleRawValue?: number | null;
  normalizedScoreExample?: number | null;
  contributionExample?: number | null;
  status?: string | null;
  groupCode?: string | null;
  groupName?: string | null;
  groupColor?: string | null;
  impactMode?: string | null;
  hardGate: boolean;
  gateMode?: string | null;
  hardGateAction?: string | null;
  included: boolean;
  sortOrder: number;
  controlRange?: {
    min?: number | null;
    max?: number | null;
    step?: number | null;
    defaultValue?: number | null;
  } | null;
}

export interface NormalizationDistribution {
  metricCode?: string | null;
  metricName?: string | null;
  unit?: string | null;
  empty: boolean;
  sampleCount: number;
  min?: number | null;
  max?: number | null;
  p50?: number | null;
  p95?: number | null;
  bins: Array<{
    start?: number | null;
    end?: number | null;
    count: number;
  }>;
}

export interface NormalizationScoreSummary {
  totalScore?: number | null;
  totalScoreRatio?: number | null;
  verdict?: string | null;
  title?: string | null;
  message?: string | null;
  hardGatesPassed: number;
  hardGatesTotal: number;
  topNegativeContributors: Array<{
    metricId?: string | null;
    metricCode?: string | null;
    metricName?: string | null;
    groupCode?: string | null;
    groupName?: string | null;
    contribution?: number | null;
    contributionLoss?: number | null;
    status?: string | null;
  }>;
}

export interface NormalizationFormulaGuide {
  lowerIsBetterFormula?: string | null;
  higherIsBetterFormula?: string | null;
  targetRangeFormula?: string | null;
  booleanFormula?: string | null;
  clampRule?: string | null;
  invertRule?: string | null;
  finalFormula?: string | null;
}

export interface NormalizationWorkbenchSummary {
  metricCount: number;
  normalizedMetricCount: number;
  hardGateCount: number;
  totalWeightPercent?: number | null;
  hasDistributionData: boolean;
}

export interface NormalizationWorkbenchSimulationRequest {
  modelVersionId: string;
  projectId?: string | null;
  runId?: string | null;
  agentName?: string | null;
  agentLevel?: string | null;
  metricValues?: Record<string, number>;
  createdBy?: string;
}

export interface NormalizationWorkbenchSaveRequest {
  modelVersionId: string;
  projectId?: string | null;
  distributionDays?: number;
  updatedBy?: string;
  rules: NormalizationRulePatch[];
}

export interface NormalizationRulePatch {
  ruleId: string;
  minValue?: number | null;
  targetValue?: number | null;
  warnThreshold?: number | null;
  failThreshold?: number | null;
  weightPercent?: number | null;
  normalizationEnabled?: boolean;
  normalizationOverride?: string | null;
}

export interface NormalizationWorkbenchSimulationResponse {
  modelVersionId: string;
  totalScore?: number | null;
  totalScoreRatio?: number | null;
  verdict?: string | null;
  title?: string | null;
  message?: string | null;
  metrics: Record<string, NormalizationMetricSimulation>;
  hardGateResults: ScoringSimulationResponse['hardGateResults'];
  summary?: ScoringSimulationResponse['summary'] | null;
  decisionSummary?: ScoringSimulationResponse['decisionSummary'] | null;
  formulaExplanation?: ScoringSimulationResponse['formulaExplanation'] | null;
}

export interface NormalizationMetricSimulation {
  metricId?: string | null;
  metricCode?: string | null;
  metricName?: string | null;
  rawValue?: number | null;
  normalizedScore?: number | null;
  normalizedScoreRatio?: number | null;
  weightPercent?: number | null;
  effectiveWeightPercent?: number | null;
  contribution?: number | null;
  status?: string | null;
  reason?: string | null;
  hardGate: boolean;
}
