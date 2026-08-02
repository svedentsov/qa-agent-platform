import type {
  AgentOpsStatus,
  AgentOpsVerdict,
  RecommendationResponse,
} from '../types';

export interface EvaluationModelSummaryResponse {
  id: string;
  projectId?: string | null;
  name: string;
  description?: string | null;
  status: AgentOpsStatus;
  applicabilityScope?: string | null;
  responseLanguage?: string | null;
  profileKind?: 'profile' | 'template' | string | null;
  profileCode?: string | null;
  domainCode?: string | null;
  inheritsFromModelId?: string | null;
  baseProfile?: boolean;
  starred?: boolean;
  overrideCount?: number;
  conflictCount?: number;
  draftVersionId?: string | null;
  publishedVersionId?: string | null;
  createdBy?: string | null;
  lastChangedBy?: string | null;
  createdAt: string;
  updatedAt: string;
  archivedAt?: string | null;
}

export interface EvaluationModelVersionResponse {
  id: string;
  modelId: string;
  sourceVersionId?: string | null;
  version: string;
  status: AgentOpsStatus;
  formula?: string | null;
  verdictPassThreshold?: number | null;
  verdictWarnThreshold?: number | null;
  verdictFailThreshold?: number | null;
  verdictTargetThreshold?: number | null;
  verdictExcellentThreshold?: number | null;
  scoringSettings?: EvaluationModelScoringSettings | null;
  publishedAt?: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface EvaluationModelVersionParametersDraft {
  formula: string;
  verdictPassThreshold: string;
  verdictWarnThreshold: string;
  verdictFailThreshold: string;
  verdictTargetThreshold?: string;
  verdictExcellentThreshold?: string;
  normalizationEnabled: boolean;
  weightingEnabled: boolean;
  missingDataPolicy: string;
  roundingScale: string;
  partialImpactFactor: string;
  updatedBy: string;
}

export interface EvaluationModelValidationResponse {
  modelVersionId: string;
  status: AgentOpsStatus;
  totalWeightPercent: number;
  errors: string[];
  warnings: string[];
  valid?: boolean;
}

export interface MetricRuleRequest {
  metricId: string;
  groupId: string;
  weightPercent: number;
  minValue: number;
  targetValue: number;
  warnThreshold: number;
  failThreshold: number;
  aggregation: string;
  scenarioTypes?: string[];
  impactMode?: string;
  impactWeightFactor?: number;
  normalizationEnabled?: boolean;
  normalizationOverride?: string | null;
  hardGate: boolean;
  gateMode?: string | null;
  hardGateAction?: 'block' | 'review' | 'fail' | 'escalate' | string | null;
  severity?: 'critical' | 'high' | 'medium' | 'low' | string | null;
  escalationTarget?: string | null;
  escalationPolicy?: string | null;
  escalationSlaMinutes?: number | null;
  included: boolean;
  required?: boolean;
  requiredReason?: string | null;
  sortOrder: number;
}

export interface MetricGroupRuleRequest {
  groupId: string;
  weightPercent: number;
  minValue: number;
  targetValue: number;
  warnThreshold: number;
  failThreshold: number;
  aggregation: string;
  scenarioTypes?: string[];
  impactMode?: string;
  impactWeightFactor?: number;
  normalizationEnabled?: boolean;
  normalizationOverride?: string | null;
  hardGate: boolean;
  gateMode?: string | null;
  hardGateAction?: 'block' | 'review' | 'fail' | 'escalate' | string | null;
  severity?: 'critical' | 'high' | 'medium' | 'low' | string | null;
  escalationTarget?: string | null;
  escalationPolicy?: string | null;
  escalationSlaMinutes?: number | null;
  included: boolean;
  sortOrder: number;
}

export interface EvaluationModelGroupRuleResponse extends MetricGroupRuleRequest {
  id?: string | null;
  modelVersionId?: string | null;
  groupCode?: string | null;
  groupName?: string | null;
  groupDescription?: string | null;
  groupColor?: string | null;
  groupIcon?: string | null;
}

export interface EvaluationModelRuleResponse extends MetricRuleRequest {
  id: string;
  modelVersionId: string;
  metricCode?: string | null;
  metricName?: string | null;
  metricDescription?: string | null;
  metricUnit?: string | null;
  metricDirection?: string | null;
  groupCode?: string | null;
  groupName?: string | null;
  groupColor?: string | null;
  groupIcon?: string | null;
  defaultAggregation?: string | null;
  sourceType?: string | null;
  normalization?: string | null;
  required?: boolean;
  requiredReason?: string | null;
}

export interface HardGateResultDto {
  metricId?: string | null;
  metricCode?: string | null;
  metricName?: string | null;
  groupId?: string | null;
  groupCode?: string | null;
  groupName?: string | null;
  scope?: string | null;
  rawValue?: number | null;
  failThreshold?: number | null;
  passed: boolean;
  gateMode?: string | null;
  hardGateAction?: string | null;
  operator?: string | null;
  thresholdLabel?: string | null;
  actualValue?: number | null;
  status?: string | null;
  statusLabel?: string | null;
  reason?: string | null;
}

export interface MetricScoreDto {
  metricId?: string | null;
  metricCode: string;
  metricName: string;
  groupCode: string;
  groupName: string;
  rawValue?: number | null;
  normalizedScore: number;
  weightPercent: number;
  effectiveWeightPercent?: number | null;
  contribution: number;
  compareNormalizedScore?: number | null;
  compareContribution?: number | null;
  scoreDelta?: number | null;
  compareStatus?: string | null;
  status: string;
  impactMode?: string | null;
  scenarioTypes?: string[];
  normalizationApplied?: boolean;
  hardGate: boolean;
  reason?: string | null;
}

export interface MetricsHubResponse {
  headerMeta: {
    generatedAt: string;
    modelVersionId?: string | null;
    dataFreshness?: string | null;
  };
  scoreSummary: {
    totalScore: number;
    verdict: AgentOpsVerdict;
    persistedScorecard: boolean;
    compareScore?: number | null;
    scoreDelta?: number | null;
  };
  batchAggregates?: {
    totalRows: number;
    partialFailureCount: number;
    rowVerdictRates: Array<{
      code: string;
      count: number;
      denominator: number;
      denominatorCode: string;
      rate: number;
    }>;
    issueRates: Array<{
      code: string;
      count: number;
      denominator: number;
      denominatorCode: string;
      rate: number;
    }>;
  } | null;
  lineage?: {
    profileVersion: number;
    ruleVersion: string;
    promptVersion?: string | null;
    rubricVersion?: string | null;
    modelCapabilityProfileVersion?: string | null;
    modelFingerprint?: string | null;
    calibrationProfileVersion?: string | null;
    calibrationStatus: string;
    recommendationPolicyVersion: string;
    sourceSha256: string;
    configFingerprint: string;
    decisionVersion: number;
    rootRunId: string;
    parentRunId?: string | null;
  } | null;
  relatedAlert?: {
    alertId: string;
    severity: string;
    status: string;
    detailsUrl: string;
  } | null;
  compareSummary?: {
    mode: string;
    baselineFound: boolean;
    currentScore?: number | null;
    baselineScore?: number | null;
    scoreDelta?: number | null;
    baselineVerdict?: string | null;
  } | null;
  metrics: MetricScoreDto[];
  hardGateResults: HardGateResultDto[];
  topContributors: Array<{
    metricCode: string;
    metricName: string;
    contribution: number;
  }>;
  recommendations: RecommendationResponse[];
}

export interface ScoringSimulationResponse {
  modelVersionId: string;
  modelVersion: string;
  sourceRunId?: string | null;
  totalScore: number;
  totalScoreRatio?: number | null;
  scoreScale?: string | null;
  verdict: AgentOpsVerdict;
  groupScores?: Array<{
    groupId: string;
    groupCode?: string | null;
    groupName?: string | null;
    rawValue?: number | null;
    normalizedScore?: number | null;
    weightPercent?: number | null;
    effectiveWeightPercent?: number | null;
    contribution?: number | null;
    status: string;
    impactMode?: string | null;
    scenarioTypes?: string[];
    normalizationApplied?: boolean;
    hardGate: boolean;
    reason?: string | null;
  }>;
  metricScores: MetricScoreDto[];
  hardGateResults: HardGateResultDto[];
  summary?: {
    hardGatesPassed: number;
    hardGatesTotal: number;
    metricsBelowWarn: number;
    metricsBelowFail: number;
    observabilityOnlyMetrics?: number;
    partialImpactMetrics?: number;
    topNegativeContributors: Array<{
      metricId?: string | null;
      metricCode: string;
      metricName: string;
      groupCode?: string | null;
      groupName?: string | null;
      contribution?: number | null;
      contributionLoss?: number | null;
      status: string;
    }>;
    topPositiveContributors: Array<{
      metricId?: string | null;
      metricCode: string;
      metricName: string;
      groupCode?: string | null;
      groupName?: string | null;
      contribution?: number | null;
      contributionLoss?: number | null;
      status: string;
    }>;
    groupBreakdown: Array<{
      groupId?: string | null;
      groupCode?: string | null;
      groupName?: string | null;
      weightPercent: number;
      contribution: number;
      normalizedScore: number;
      status?: string | null;
    }>;
  } | null;
  decisionSummary?: ScoringDecisionSummaryDto | null;
  metricSensitivity?: ScoringMetricSensitivityDto[];
  formulaExplanation?: ScoringFormulaExplanationDto | null;
}

export interface ScoringSimulationRequest {
  projectId?: string | null;
  agentName?: string | null;
  agentLevel?: string | null;
  runId?: string | null;
  metricValues?: Record<string, number>;
  groupRules?: MetricGroupRuleRequest[];
  rules?: MetricRuleRequest[];
  verdictPassThreshold?: number;
  verdictWarnThreshold?: number;
  verdictFailThreshold?: number;
  normalizationConfig?: Record<string, unknown>;
  collectMissingValues?: boolean;
  includeDecisionSummary?: boolean;
  includeMetricSensitivity?: boolean;
  metricSensitivityPercent?: number;
  includeFormulaExplanation?: boolean;
  createdBy?: string;
}

export interface ScoringDecisionSummaryDto {
  status?: string | null;
  title?: string | null;
  message?: string | null;
  blockingReason?: string | null;
  failedGateCodes?: string[];
  conditionalGateCodes?: string[];
  warningGateCodes?: string[];
}

export interface ScoringMetricSensitivityDto {
  metricId?: string | null;
  metricCode: string;
  metricName?: string | null;
  groupCode?: string | null;
  groupName?: string | null;
  baseValue?: number | null;
  minusValue?: number | null;
  plusValue?: number | null;
  minusScoreDelta?: number | null;
  plusScoreDelta?: number | null;
  maxAbsImpact?: number | null;
  direction?: string | null;
  unit?: string | null;
}

export interface ScoringFormulaExplanationDto {
  finalFormula?: string | null;
  groupFormula?: string | null;
  normalizationFormula?: string | null;
  verdictFormula?: string | null;
  scoreScale?: string | null;
  normalizationRules: Array<{
    metricId?: string | null;
    metricCode: string;
    metricName?: string | null;
    groupCode?: string | null;
    groupName?: string | null;
    type?: string | null;
    direction?: string | null;
    formula?: string | null;
    minValue?: number | null;
    targetValue?: number | null;
    warnThreshold?: number | null;
    failThreshold?: number | null;
    unit?: string | null;
    normalizationApplied: boolean;
  }>;
  weights: Array<{
    scope: string;
    id?: string | null;
    code?: string | null;
    name?: string | null;
    groupCode?: string | null;
    weightPercent?: number | null;
    effectiveWeightPercent?: number | null;
    impactMode?: string | null;
    impactWeightFactor?: number | null;
    aggregation?: string | null;
    included: boolean;
  }>;
}

export interface WhatIfSimulationRequest {
  projectId?: string | null;
  agentName?: string | null;
  agentLevel?: string | null;
  runId?: string | null;
  signalValues?: Record<string, number>;
  metricValues?: Record<string, number>;
  groupRules?: MetricGroupRuleRequest[];
  rules?: MetricRuleRequest[];
  verdictPassThreshold?: number;
  verdictWarnThreshold?: number;
  verdictFailThreshold?: number;
  normalizationConfig?: Record<string, unknown>;
  baselineMode?: string;
  sensitivityPercent?: number;
  includeSensitivity?: boolean;
  scenarioName?: string;
  saveScenario?: boolean;
  createdBy?: string;
}

export interface WhatIfDecisionSummaryDto {
  status?: string | null;
  title?: string | null;
  message?: string | null;
  blockingReason?: string | null;
  conditionalGateCodes?: string[];
  failedGateCodes?: string[];
}

export interface WhatIfSignalValueDto {
  signalCode: string;
  displayName?: string | null;
  signalType?: string | null;
  currentValue?: number | null;
  simulatedValue?: number | null;
  delta?: number | null;
  unit?: string | null;
  minValue?: number | null;
  maxValue?: number | null;
  step?: number | null;
  precision?: number | null;
  inputType?: string | null;
  options?: Array<{
    value: string;
    label: string;
  }>;
  description?: string | null;
  editable: boolean;
  source?: string | null;
  status?: string | null;
  missingReason?: string | null;
  provenance?: Record<string, unknown> | null;
}

export interface WhatIfDerivedSignalDto {
  signalCode: string;
  displayName?: string | null;
  value?: number | null;
  unit?: string | null;
  formula?: string | null;
  sourceSignalCodes?: string[];
  status?: string | null;
  missingReason?: string | null;
  provenance?: Record<string, unknown> | null;
}

export interface WhatIfMetricMappingDto {
  metricCode: string;
  metricName?: string | null;
  signalCode?: string | null;
  signalRole?: string | null;
  signalValue?: number | null;
  metricValue?: number | null;
  baselineMetricValue?: number | null;
  rawDelta?: number | null;
  formula?: string | null;
  formulaDescription?: string | null;
  sourceSignalCodes?: string[];
  status?: string | null;
  missingReason?: string | null;
  provenance?: Record<string, unknown> | null;
}

export interface WhatIfSensitivityDto {
  signalCode: string;
  displayName?: string | null;
  baseValue?: number | null;
  minusValue?: number | null;
  plusValue?: number | null;
  minusScoreDelta?: number | null;
  plusScoreDelta?: number | null;
  maxAbsImpact?: number | null;
  direction?: string | null;
  unit?: string | null;
}

export interface WhatIfRecommendationDto {
  priority?: string | null;
  signalCode?: string | null;
  metricCode?: string | null;
  currentValue?: number | null;
  targetValue?: number | null;
  expectedScoreDelta?: number | null;
  message?: string | null;
  reason?: string | null;
}

export interface WhatIfSimulationResponse {
  modelVersionId: string;
  modelVersion: string;
  sourceRunId?: string | null;
  savedScenarioId?: string | null;
  scenarioName?: string | null;
  totalScore: number;
  totalScoreRatio?: number | null;
  baselineTotalScore?: number | null;
  scoreDelta?: number | null;
  scoreScale?: string | null;
  verdict: AgentOpsVerdict;
  baselineVerdict?: string | null;
  baselineStatus?: string | null;
  decisionSummary?: WhatIfDecisionSummaryDto | null;
  signals: WhatIfSignalValueDto[];
  derivedSignals: WhatIfDerivedSignalDto[];
  metricMappings: WhatIfMetricMappingDto[];
  groupScores?: ScoringSimulationResponse['groupScores'];
  metricScores: MetricScoreDto[];
  hardGateResults: HardGateResultDto[];
  scoringSummary?: ScoringSimulationResponse['summary'];
  sensitivity: WhatIfSensitivityDto[];
  recommendations: WhatIfRecommendationDto[];
}

export interface WhatIfScenarioRequest {
  name: string;
  simulation: WhatIfSimulationRequest;
  createdBy?: string;
}

export interface WhatIfScenarioResponse {
  id: string;
  modelVersionId: string;
  projectId?: string | null;
  agentName?: string | null;
  agentLevel?: string | null;
  sourceRunId?: string | null;
  name: string;
  totalScore?: number | null;
  verdict?: AgentOpsVerdict | string | null;
  createdBy?: string | null;
  createdAt?: string | null;
  request?: Record<string, unknown> | null;
  responseSummary?: Record<string, unknown> | null;
}

export interface EvaluationModelHistoryResponse {
  runs: Array<{
    id: string;
    modelVersionId: string;
    runType: string;
    status: string;
    totalWeightPercent?: number | null;
    totalScore?: number | null;
    verdict?: string | null;
    issues: string[];
    details: Record<string, unknown>;
    createdBy: string;
    createdAt: string;
  }>;
  auditEvents: Array<{
    id: string;
    projectId?: string | null;
    entityType: string;
    entityId?: string | null;
    action: string;
    actor: string;
    details: Record<string, unknown>;
    createdAt: string;
  }>;
}

export interface EvaluationModelScoringSettings {
  normalizationEnabled: boolean;
  weightingEnabled: boolean;
  missingDataPolicy: string;
  roundingScale: number;
  partialImpactFactor: number;
}

export interface EvaluationModelConfigurationResponse {
  model: EvaluationModelSummaryResponse;
  version: EvaluationModelVersionResponse & {
    verdictPassThreshold?: number | null;
    verdictWarnThreshold?: number | null;
    verdictFailThreshold?: number | null;
    verdictTargetThreshold?: number | null;
    verdictExcellentThreshold?: number | null;
    scoringSettings?: EvaluationModelScoringSettings | null;
  };
  groupRules: EvaluationModelGroupRuleResponse[];
  rules: EvaluationModelRuleResponse[];
  weightTree: {
    totalWeightPercent: number;
    groups: Array<{
      groupId?: string | null;
      groupCode?: string | null;
      groupName?: string | null;
      groupColor?: string | null;
      groupIcon?: string | null;
      weightPercent: number;
      metrics: Array<{
        metricId: string;
        metricCode?: string | null;
        metricName?: string | null;
        weightPercent: number;
        hardGate: boolean;
        included: boolean;
      }>;
    }>;
  };
  formulaPreview: {
    expression: string;
    description?: string | null;
    scoreScale: string;
  };
  scoringSettings?: EvaluationModelScoringSettings | null;
  verdictRanges: Array<{
    verdict: string;
    minInclusive?: number | null;
    maxExclusive?: number | null;
    rule: string;
  }>;
  validation: EvaluationModelValidationResponse;
  latestSimulation?: {
    runId: string;
    totalScorePercent?: number | null;
    totalScoreRatio?: number | null;
    verdict?: string | null;
    status: string;
    createdAt?: string | null;
  } | null;
  historySummary: EvaluationModelHistoryResponse;
}

export interface PolicyPreviewQuery {
  projectId?: string;
  agentName?: string;
  sampleLimit?: number;
  periodStart?: string;
  periodEnd?: string;
  compareVersionId?: string;
}

export interface PolicyPreviewResponse {
  modelVersionId: string;
  compareVersionId?: string | null;
  sampleSize: number;
  forecastScore?: number | null;
  forecastLabel: string;
  scoreRange: {
    min?: number | null;
    max?: number | null;
  };
  impact: {
    scoreDelta?: number | null;
    passThresholdDelta?: number | null;
    passRateDelta?: number | null;
  };
  verdictDistribution: Array<{
    verdict: 'pass' | 'review' | 'fail' | 'blocked' | string;
    count: number;
    percent: number;
  }>;
  histogram: Array<{
    bucketStart: number;
    bucketEnd: number;
    count: number;
  }>;
  warnings?: string[];
  generatedAt: string;
}

export interface EvaluationModelVersionCompareResponse {
  leftVersionId: string;
  rightVersionId: string;
  leftVersion?: string | null;
  rightVersion?: string | null;
  summary: {
    added: number;
    removed: number;
    changed: number;
    weightDelta?: number | null;
    thresholdsChanged: boolean;
    scoringSettingsChanged: boolean;
  };
  diffs: Array<{
    scope: string;
    entityId?: string | null;
    entityCode?: string | null;
    entityName?: string | null;
    field: string;
    leftValue?: string | null;
    rightValue?: string | null;
    delta?: number | null;
    severity: 'critical' | 'high' | 'medium' | 'low' | string;
  }>;
}

export interface WeightRebalanceRequest {
  scope?: 'group_rules' | 'metric_rules' | 'metric_rules_in_group' | string;
  groupId?: string | null;
  strategy?: 'proportional' | 'equal' | string;
  updatedBy?: string;
}
