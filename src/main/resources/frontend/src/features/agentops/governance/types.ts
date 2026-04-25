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
  publishedAt?: string | null;
  createdAt: string;
  updatedAt: string;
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
  hardGate: boolean;
  included: boolean;
  sortOrder: number;
}

export interface EvaluationModelRuleResponse extends MetricRuleRequest {
  id: string;
  modelVersionId: string;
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
  metricCode: string;
  metricName: string;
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
  contribution: number;
  compareNormalizedScore?: number | null;
  compareContribution?: number | null;
  scoreDelta?: number | null;
  compareStatus?: string | null;
  status: string;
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
  totalScore: number;
  verdict: AgentOpsVerdict;
  metricScores: MetricScoreDto[];
  hardGateResults: HardGateResultDto[];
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
    riskLevel: string;
    affectedMetricGroups: string[];
    affectedMetrics: string[];
    confidenceDropPercent: number;
    verdictImpact: string;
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
