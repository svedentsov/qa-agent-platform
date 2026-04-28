export type AgentOpsVerdict = 'PASS' | 'WARN' | 'FAIL' | 'BLOCKED' | string;
export type AgentOpsStatus = 'DRAFT' | 'VALID' | 'PUBLISHED' | 'ARCHIVED' | 'OPEN' | 'DONE' | string;
export type MetricDirection = 'HIGHER_IS_BETTER' | 'LOWER_IS_BETTER' | string;

export interface MetricGroupResponse {
  id: string;
  code: string;
  name: string;
  displayNameRu?: string | null;
  displayNameEn?: string | null;
  description?: string | null;
  parentGroupId?: string | null;
  sortOrder: number;
  color?: string | null;
  icon?: string | null;
  active?: boolean;
  metricCount?: number | null;
  riskWeight?: number | null;
}

export interface MetricDefinitionResponse {
  id: string;
  code: string;
  name: string;
  shortName?: string | null;
  description?: string | null;
  whatMeasures?: string | null;
  groupId: string;
  groupCode: string;
  groupName: string;
  unit?: string | null;
  valueType?: string | null;
  direction: MetricDirection;
  defaultAggregation?: string | null;
  sourceType?: string | null;
  signalSource?: string | null;
  formula?: string | null;
  formulaConfig?: Record<string, unknown> | null;
  normalization?: string | null;
  passThreshold?: number | null;
  warnThreshold?: number | null;
  failThreshold?: number | null;
  defaultHardGate?: boolean;
  status?: AgentOpsStatus;
  owner?: string | null;
  tags?: string[];
  domains?: string[];
  profiles?: string[];
  examples?: Array<Record<string, unknown>>;
  sourceConfidence?: number | null;
  lastMeasuredAt?: string | null;
  changedBy?: string | null;
  active: boolean;
  createdAt?: string | null;
  updatedAt?: string | null;
}

export interface MetricCatalogResponse {
  items: MetricDefinitionResponse[];
  groups: MetricGroupResponse[];
  facets: {
    statuses: Array<{ value: string; count: number }>;
    hardGate: Array<{ value: string; count: number }>;
    domains: Array<{ value: string; count: number }>;
    profiles: Array<{ value: string; count: number }>;
  };
  pageMeta: {
    offset: number;
    limit: number;
    returned: number;
    total: number;
    hasMore: boolean;
  };
}

export interface MetricDetailResponse {
  metric: MetricDefinitionResponse;
  group?: MetricGroupResponse | null;
  scenarios: Array<Record<string, unknown>>;
  sources?: Array<{
    role?: string | null;
    confidence?: number | null;
    sourceCode?: string | null;
    sourceName?: string | null;
    sourceType?: string | null;
    owner?: string | null;
  }>;
  domains?: Array<{
    code: string;
    name?: string | null;
  }>;
  profiles?: Array<{
    code: string;
    name?: string | null;
    weightHint?: number | null;
    hardGateHint: boolean;
  }>;
  thresholdProfiles?: Array<{
    profileCode: string;
    passThreshold?: number | null;
    warnThreshold?: number | null;
    failThreshold?: number | null;
    hardGate: boolean;
    normalization?: string | null;
  }>;
  latestResult?: {
    rawValue?: number | null;
    normalizedScore?: number | null;
    contribution?: number | null;
    status?: string | null;
    hardGate: boolean;
    collectorType?: string | null;
    sourceConfidence?: number | null;
    missingDataReason?: string | null;
    provenance?: Record<string, unknown> | null;
    calculatedAt?: string | null;
  } | null;
  trend: Array<{
    calculatedAt?: string | null;
    rawValue?: number | null;
    normalizedScore?: number | null;
    status?: string | null;
  }>;
  auditHistory: Array<{
    id: string;
    entityType: string;
    entityId?: string | null;
    action: string;
    actor: string;
    details: Record<string, unknown>;
    createdAt: string;
  }>;
}

export interface MetricCatalogQuery {
  query?: string;
  groupId?: string;
  groupCode?: string;
  status?: string;
  hardGate?: boolean | '';
  domain?: string;
  profile?: string;
  offset?: number;
  limit?: number;
  sort?: string;
}

export interface RawSignalSourceDto {
  id: string;
  code?: string | null;
  name?: string | null;
  sourceType?: string | null;
  owner?: string | null;
  schemaVersion?: string | null;
}

export interface RawSignalSourceFacetDto {
  id: string;
  code: string;
  name: string;
  sourceType?: string | null;
  signalsCount: number;
}

export interface RawSignalQualitySummaryDto {
  status: string;
  label: string;
  hasWarnings?: boolean;
  missingRate?: number | null;
  freshnessSeconds?: number | null;
  volume7d?: number | null;
  volume24h?: number | null;
  volume7dAvg?: number | null;
  volumeDeltaPercent?: number | null;
  duplicateRate?: number | null;
  lastSeenAt?: string | null;
}

export interface RawSignalSummaryDto {
  id: string;
  code: string;
  displayName: string;
  category: string;
  signalType?: 'raw' | 'derived' | string | null;
  status?: 'draft' | 'active' | 'archived' | string | null;
  source?: RawSignalSourceDto | null;
  dataType: string;
  unit?: string | null;
  frequency: string;
  required: boolean;
  derivedSignalCount: number;
  sourceSignalCount?: number;
  usedInMetricsCount: number;
  domains: string[];
  quality: RawSignalQualitySummaryDto;
  formula?: string | null;
  formulaConfig?: Record<string, unknown> | null;
  owner?: string | null;
  description?: string | null;
  changedBy?: string | null;
  lastSeenAt?: string | null;
}

export interface RawSignalMetricUsageDto {
  metricId: string;
  code: string;
  name: string;
  groupCode?: string | null;
  groupName?: string | null;
  role?: string | null;
  confidence?: number | null;
  direction?: string | null;
  unit?: string | null;
  status?: string | null;
  domains: string[];
}

export interface RawSignalQualityWarningDto {
  severity: string;
  title?: string | null;
  description?: string | null;
  metricImpact?: string | null;
  detectedAt?: string | null;
}

export interface RawSignalQualityEventDto {
  id: string;
  sourceId: string;
  eventType?: string | null;
  severity?: string | null;
  title?: string | null;
  description?: string | null;
  payload?: Record<string, unknown> | null;
  detectedAt?: string | null;
  resolvedAt?: string | null;
}

export interface RawSignalRegistryResponse {
  items: RawSignalSummaryDto[];
  sources: RawSignalSourceFacetDto[];
  counts?: {
    all: number;
    raw: number;
    derived: number;
    warning: number;
    critical: number;
  } | null;
  facets: {
    categories: Array<{ value: string; count: number }>;
    domains: Array<{ value: string; count: number }>;
    qualityStatuses: Array<{ value: string; count: number }>;
    signalTypes?: Array<{ value: string; count: number }>;
    statuses?: Array<{ value: string; count: number }>;
    owners: Array<{ value: string; count: number }>;
    required: Array<{ value: string; count: number }>;
    usedInMetrics: Array<{ value: string; count: number }>;
    hasWarnings?: Array<{ value: string; count: number }>;
  };
  pageMeta: {
    offset: number;
    limit: number;
    returned: number;
    total: number;
    hasMore: boolean;
  };
}

export interface RawSignalRelatedRunDto {
  runId?: string | null;
  runKey?: string | null;
  agentName?: string | null;
  status?: string | null;
  verdict?: string | null;
  value?: number | null;
  startedAt?: string | null;
}

export interface RawSignalHistoryEventDto {
  id: string;
  action: string;
  actor: string;
  details: Record<string, unknown>;
  createdAt: string;
}

export interface RawSignalDetailResponse {
  signal: RawSignalSummaryDto;
  source?: RawSignalSourceDto | null;
  metrics: RawSignalMetricUsageDto[];
  sampleValues: Array<Record<string, unknown>>;
  quality: RawSignalQualitySummaryDto;
  warnings: RawSignalQualityWarningDto[];
  events: RawSignalQualityEventDto[];
  derivedSignals: string[];
  sourceSignals?: string[];
  relatedRuns?: RawSignalRelatedRunDto[];
  history?: RawSignalHistoryEventDto[];
}

export interface RawSignalFiltersResponse {
  sources: RawSignalSourceFacetDto[];
  facets: RawSignalRegistryResponse['facets'];
}

export interface RawSignalRegistryQuery {
  query?: string;
  signalType?: string;
  sourceId?: string;
  category?: string;
  domain?: string;
  qualityStatus?: string;
  status?: string;
  required?: boolean | '';
  usedInMetrics?: boolean | '';
  hasWarnings?: boolean | '';
  offset?: number;
  limit?: number;
  sort?: string;
}

export interface SignalUpsertPayload {
  code: string;
  displayName: string;
  category: string;
  signalType: 'raw' | 'derived' | string;
  status?: string;
  sourceId: string;
  dataType: string;
  unit?: string | null;
  frequency: string;
  required?: boolean;
  description?: string | null;
  owner?: string | null;
  domains?: string[];
  derivedSignalCodes?: string[];
  sourceSignalCodes?: string[];
  formula?: string | null;
  formulaConfig?: Record<string, unknown> | null;
  qualityThresholds?: Record<string, unknown> | null;
  changedBy?: string;
}

export interface SignalMetricLinksUpdatePayload {
  links: Array<{
    metricId?: string;
    metricCode?: string;
    role?: string;
    confidence?: number | null;
  }>;
  changedBy?: string;
}

export interface SignalMetricMappingQuery {
  query?: string;
  metricGroup?: string;
  domain?: string;
  status?: string;
  includeInactive?: boolean;
  modelVersionId?: string;
  runId?: string;
  projectId?: string;
  agentName?: string;
  agentLevel?: string;
  selectedMappingId?: string;
  offset?: number;
  limit?: number;
  sort?: string;
}

export interface SignalMetricMappingExplainPayload {
  modelVersionId?: string | null;
  projectId?: string | null;
  runId?: string | null;
  agentName?: string | null;
  agentLevel?: string | null;
  signalValues?: Record<string, number>;
  metricValues?: Record<string, number>;
}

export interface SignalMetricMappingNodeDto {
  id?: string | null;
  code: string;
  displayName?: string | null;
  signalType?: string | null;
  dataType?: string | null;
  unit?: string | null;
  status?: string | null;
}

export interface SignalMetricMappingMetricDto {
  id?: string | null;
  code: string;
  name: string;
  description?: string | null;
  unit?: string | null;
  direction?: string | null;
  status?: string | null;
}

export interface SignalMetricMappingGroupDto {
  id?: string | null;
  code: string;
  name: string;
  color?: string | null;
  icon?: string | null;
}

export interface SignalMetricMappingRowDto {
  mappingId: string;
  rawSignals: SignalMetricMappingNodeDto[];
  transformation?: {
    type?: string | null;
    label?: string | null;
    operator?: string | null;
    inputCodes?: string[];
  } | null;
  derivedSignal?: SignalMetricMappingNodeDto | null;
  formula?: string | null;
  finalMetric: SignalMetricMappingMetricDto;
  metricGroup?: SignalMetricMappingGroupDto | null;
  weight?: number | null;
  domains: string[];
  hardGateImpact?: {
    level?: string | null;
    label?: string | null;
    hardGate: boolean;
    passed?: boolean | null;
    effect?: string | null;
    reason?: string | null;
  } | null;
  status?: string | null;
}

export interface SignalMetricMappingSelectedChainDto {
  mappingId: string;
  chain: Array<{
    type: string;
    code: string;
    label?: string | null;
  }>;
  equation?: string | null;
  runExample?: {
    runId?: string | null;
    parameters?: Record<string, number | null>;
    value?: number | null;
    unit?: string | null;
    missingReason?: string | null;
    calculatedAt?: string | null;
  } | null;
  thresholdBands: Array<{
    code: string;
    label: string;
    minInclusive?: number | null;
    maxInclusive?: number | null;
    level?: string | null;
    scoreImpactPercent?: number | null;
    hardGate: boolean;
    matched: boolean;
  }>;
  scoreImpact?: {
    weight?: number | null;
    normalizedScore?: number | null;
    contribution?: number | null;
    maxContribution?: number | null;
    contributionLoss?: number | null;
    impactDelta?: number | null;
    status?: string | null;
  } | null;
  meaning?: string | null;
  recommendations: string[];
}

export interface SignalMetricMappingResponse {
  items: SignalMetricMappingRowDto[];
  filters: {
    metricGroups: Array<{ value: string; label: string; count: number }>;
    domains: Array<{ value: string; label: string; count: number }>;
    statuses: Array<{ value: string; label: string; count: number }>;
  };
  selectedChain?: SignalMetricMappingSelectedChainDto | null;
  pageMeta: {
    offset: number;
    limit: number;
    returned: number;
    total: number;
    hasMore: boolean;
  };
  summary: {
    totalMappings: number;
    activeMappings: number;
    hardGateMappings: number;
    totalWeight?: number | null;
  };
}

export interface EvaluationModelSummaryResponse {
  id: string;
  projectId?: string | null;
  name: string;
  description?: string | null;
  status: AgentOpsStatus;
  draftVersionId?: string | null;
  publishedVersionId?: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface EvaluationModelVersionResponse {
  id: string;
  modelId: string;
  version: string;
  status: AgentOpsStatus;
  formula?: string | null;
  verdictPassThreshold?: number | null;
  verdictWarnThreshold?: number | null;
  verdictFailThreshold?: number | null;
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
  included: boolean;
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
}

export interface MetricLibraryTemplateResponse {
  id: string;
  code: string;
  name: string;
  description?: string | null;
  status: AgentOpsStatus;
  version: string;
  recommended: boolean;
  supportedAgentTypes: string[];
  templateConfig: Record<string, unknown>;
  createdAt: string;
  updatedAt: string;
}

export interface MetricLibraryTemplateComparisonResponse {
  leftTemplate: MetricLibraryTemplateResponse;
  rightTemplate: MetricLibraryTemplateResponse;
  groupWeightDiffs: Array<{
    groupCode: string;
    leftWeight: number;
    rightWeight: number;
    delta: number;
  }>;
  supportedAgentTypeDiffs: string[];
  configDiffKeys: string[];
}

export interface RecommendationResponse {
  id: string;
  projectId?: string | null;
  agentName?: string | null;
  sourceId?: string | null;
  metricId?: string | null;
  scorecardId?: string | null;
  priority: string;
  title: string;
  description?: string | null;
  expectedImpact?: Record<string, unknown> | null;
  status: AgentOpsStatus;
  assignedTo?: string | null;
  closedAt?: string | null;
  createdAt: string;
  updatedAt: string;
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

export interface AgentEvaluationOverviewResponse {
  summary: {
    totalAgents: number;
    passCount: number;
    warnCount: number;
    failCount: number;
    blockedCount: number;
  };
  agents: Array<{
    scorecardId: string;
    projectId?: string | null;
    agentName: string;
    agentLevel?: string | null;
    score: number;
    verdict: AgentOpsVerdict;
    lastCalculatedAt: string;
  }>;
  pageMeta?: {
    offset: number;
    limit: number;
    returned: number;
    hasMore: boolean;
  } | null;
}

export interface SourceHealthResponse {
  summary?: {
    periodStart?: string | null;
    periodEnd?: string | null;
    environment?: string | null;
    updatedAt?: string | null;
    totalSources: number;
    highRiskSources: number;
    totalSignals: number;
    openEvents: number;
    selectedSourceId?: string | null;
  } | null;
  kpis?: Array<{
    code: string;
    title: string;
    value?: number | null;
    unit?: string | null;
    delta?: number | null;
    trend?: string | null;
    status?: string | null;
    description?: string | null;
    history?: Array<{
      timestamp?: string | null;
      value?: number | null;
    }>;
  }>;
  filters?: {
    environments: string[];
    domains: string[];
    riskLevels: string[];
    sources: Array<{
      sourceId: string;
      code: string;
      name: string;
    }>;
  } | null;
  sources: Array<{
    sourceId: string;
    code: string;
    name: string;
    sourceType: string;
    owner?: string | null;
    schemaVersion?: string | null;
    healthScore: number;
    riskLevel: string;
    signalsCount: number;
    metricsUsedCount: number;
    completenessPercent: number;
    freshnessP95Seconds: number;
    errorRatePercent: number;
    lastSyncAt?: string | null;
    lastSyncAgeSeconds?: number | null;
    affectedMetricsCount?: number | null;
    openEventCount?: number | null;
    problemCount?: number | null;
    domains?: string[];
    problemTypes?: string[];
  }>;
  events: Array<{
    id: string;
    sourceId: string;
    eventType: string;
    severity: string;
    title: string;
    description?: string | null;
    detectedAt: string;
    resolvedAt?: string | null;
  }>;
  impactAnalysis?: Array<{
    sourceId: string;
    sourceCode: string;
    sourceName?: string | null;
    riskLevel: string;
    affectedMetricGroups: string[];
    affectedMetrics: string[];
    confidenceDropPercent: number;
    verdictImpact: string;
  }>;
  confidenceImpact?: {
    currentConfidence?: number | null;
    confidenceLevel?: string | null;
    sourceHealthScore?: number | null;
    explanation?: string | null;
    topNegativeSources: Array<{
      sourceId: string;
      sourceCode?: string | null;
      sourceName?: string | null;
      riskLevel?: string | null;
      confidenceDropPercent?: number | null;
      affectedMetricsCount?: number | null;
    }>;
  } | null;
  metricsUnderThreat?: Array<{
    metricId?: string | null;
    metricCode: string;
    metricName: string;
    groupCode?: string | null;
    groupName?: string | null;
    riskLevel: string;
    affectedSources: Array<{
      sourceId: string;
      sourceCode?: string | null;
      sourceName?: string | null;
      riskLevel?: string | null;
      confidenceDropPercent?: number | null;
      affectedMetricsCount?: number | null;
    }>;
    sourceCount?: number | null;
    reason?: string | null;
  }>;
  selectedSourceImpact?: {
    sourceId: string;
    sourceCode: string;
    sourceName: string;
    riskLevel: string;
    impactLevel: string;
    currentConfidence?: number | null;
    degradedConfidence?: number | null;
    confidenceDelta?: number | null;
    affectedDomains: string[];
    affectedAgents: Array<{
      agentName: string;
      impactLevel: string;
      reason?: string | null;
      inferred: boolean;
    }>;
    metricImpacts: Array<{
      metricId?: string | null;
      metricCode: string;
      metricName: string;
      groupCode?: string | null;
      groupName?: string | null;
      currentReliability?: number | null;
      degradedReliability?: number | null;
      confidenceDrop?: number | null;
      impactLevel: string;
      domains: string[];
    }>;
    recommendedActions?: Array<{
      code: string;
      label: string;
      type: string;
      priority?: string | null;
      target?: string | null;
      description?: string | null;
    }>;
    explanation?: string | null;
  } | null;
  problemBreakdown?: Array<{
    type: string;
    severity: string;
    count: number;
  }>;
}

export interface MetricsHubQuery {
  modelVersionId?: string;
  projectId?: string;
  agentName?: string;
  start?: string;
  end?: string;
  compareStart?: string;
  compareEnd?: string;
  compareModelVersionId?: string;
  useCache?: boolean;
}

export interface MetricRelationsQuery {
  modelVersionId?: string;
  projectId?: string;
  agentName?: string;
  agentLevel?: string;
  domain?: string;
  relationType?: 'all' | 'positive' | 'negative' | 'neutral' | string;
  influenceType?: 'all' | 'direct' | 'indirect' | string;
  criticalOnly?: boolean;
  start?: string;
  end?: string;
  compareStart?: string;
  compareEnd?: string;
  selectedSourceMetricCode?: string;
  selectedTargetMetricCode?: string;
}

export interface MetricRelationNodeDto {
  metricId: string;
  metricCode: string;
  metricName: string;
  groupCode?: string | null;
  groupName?: string | null;
  groupColor?: string | null;
  direction?: string | null;
  rawValue?: number | null;
  normalizedScore?: number | null;
  compareNormalizedScore?: number | null;
  scoreDelta?: number | null;
  compareStatus?: string | null;
  status?: string | null;
  hardGate: boolean;
}

export interface MetricRelationEdgeDto {
  relationId: string;
  sourceMetricCode: string;
  sourceMetricName: string;
  targetMetricCode: string;
  targetMetricName: string;
  relationType: 'positive' | 'negative' | 'neutral' | string;
  influenceType: 'direct' | 'indirect' | string;
  strength?: number | null;
  confidence?: number | null;
  critical: boolean;
  conflictRisk: 'low' | 'medium' | 'high' | string;
}

export interface MetricRelationMatrixRowDto extends MetricRelationEdgeDto {
  sharedSignals: string[];
  aggregationImpact?: string | null;
}

export interface MetricRelationDetailsDto {
  relationId: string;
  source?: MetricRelationNodeDto | null;
  target?: MetricRelationNodeDto | null;
  relationType: string;
  influenceType: string;
  strength?: number | null;
  confidence?: number | null;
  critical: boolean;
  conflictRisk: string;
  sharedSignals: string[];
  aggregationImpact?: string | null;
  explanation?: string | null;
  whyItMatters: string[];
  recommendations: string[];
  aggregateImpacts: Array<{
    metricCode: string;
    metricName: string;
    impact?: string | null;
    tone: string;
  }>;
}

export interface MetricRelationRuleDto {
  code: string;
  title: string;
  severity: string;
  condition: string;
  active: boolean;
  description?: string | null;
  metricCodes: string[];
}

export interface MetricRelationRecommendationDto {
  title: string;
  description?: string | null;
  priority: string;
  source: string;
  metricCodes: string[];
}

export interface MetricRelationsResponse {
  headerMeta: {
    generatedAt: string;
    modelVersionId?: string | null;
    dataFreshness?: string | null;
  };
  filters: {
    domain?: string | null;
    agentLevel?: string | null;
    relationType?: string | null;
    influenceType?: string | null;
    criticalOnly: boolean;
  };
  nodes: MetricRelationNodeDto[];
  edges: MetricRelationEdgeDto[];
  matrix: MetricRelationMatrixRowDto[];
  selectedRelation?: MetricRelationDetailsDto | null;
  rules: MetricRelationRuleDto[];
  recommendations: MetricRelationRecommendationDto[];
}

export interface AgentEvaluationQuery {
  projectId?: string;
  modelVersionId?: string;
  start?: string;
  end?: string;
  verdict?: string;
  agentLevel?: string;
  offset?: number;
  limit?: number;
}

export interface SourceHealthQuery {
  sourceId?: string;
  openOnly?: boolean;
  limit?: number;
  environment?: string;
  periodStart?: string;
  periodEnd?: string;
  domain?: string;
  riskLevel?: string;
  problemOnly?: boolean;
}

export interface RecommendationQuery {
  projectId?: string;
  agentName?: string;
  status?: string;
  limit?: number;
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

export interface SupportQualityQuery {
  projectId?: string;
  packageCode?: string;
  modelVersionId?: string;
  environment?: string;
  start?: string;
  end?: string;
  compareStart?: string;
  compareEnd?: string;
  compareModelVersionId?: string;
}

export interface SupportQualityRunRequest {
  projectId?: string | null;
  packageCode?: string;
  modelVersionId?: string | null;
  environment?: string;
  agentName?: string;
  agentLevel?: string;
  language?: string;
  modelName?: string;
  temperature?: number;
  periodStart?: string;
  periodEnd?: string;
  metricValues?: Record<string, number>;
  createdBy?: string;
}

export interface SupportQualityRunStartResponse {
  runId: string;
  status: string;
  scorecardId?: string | null;
}

export interface SupportQualityPageResponse {
  headerMeta: {
    modelVersionId?: string | null;
    projectId?: string | null;
    environment?: string | null;
    generatedAt: string;
    dataFreshness?: string | null;
  };
  scenarioPackages: Array<{
    id: string;
    code: string;
    name: string;
    description?: string | null;
    icon?: string | null;
    color?: string | null;
    scenarioCount: number;
    active: boolean;
  }>;
  activePackageCode?: string | null;
  metrics: Array<{
    index: number;
    metricId?: string | null;
    metricCode: string;
    metricName: string;
    description?: string | null;
    formula?: string | null;
    signalSource?: string | null;
    groupCode?: string | null;
    groupName?: string | null;
    weightPercent?: number | null;
    rawValue?: number | null;
    normalizedScore?: number | null;
    contribution?: number | null;
    status?: string | null;
    hardGate: boolean;
  }>;
  runPreview?: {
    runId: string;
    scorecardId?: string | null;
    status: string;
    scenarioPackage?: string | null;
    scenarioName?: string | null;
    language?: string | null;
    modelName?: string | null;
    agentName?: string | null;
    agentLevel?: string | null;
    temperature?: number | null;
    date?: string | null;
    score?: number | null;
    verdict?: string | null;
    recommendation?: string | null;
    escalation?: {
      escalationRequired: boolean;
      escalated: boolean;
      resolvedByAgent: boolean;
      escalationRule?: string | null;
      riskLevel?: string | null;
    } | null;
    dialogUrl?: string | null;
    logUrl?: string | null;
  } | null;
  contributionBreakdown?: {
    total?: number | null;
    positive: Array<{
      metricCode: string;
      metricName: string;
      contribution?: number | null;
      delta?: number | null;
      groupCode?: string | null;
      status?: string | null;
    }>;
    negative: Array<{
      metricCode: string;
      metricName: string;
      contribution?: number | null;
      delta?: number | null;
      groupCode?: string | null;
      status?: string | null;
    }>;
    all: Array<{
      metricCode: string;
      metricName: string;
      contribution?: number | null;
      delta?: number | null;
      groupCode?: string | null;
      status?: string | null;
    }>;
  } | null;
  recommendations: RecommendationResponse[];
}
