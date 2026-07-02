import type { AgentOpsStatus, MetricDirection } from '../types';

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
  scenarios: Array<{
    id?: string | null;
    code: string;
    name?: string | null;
    description?: string | null;
    inputExample?: Record<string, unknown> | null;
    expectedOutput?: Record<string, unknown> | null;
    sampleScore?: number | null;
    observedScore?: number | null;
    source?: string | null;
    observedAt?: string | null;
    sortOrder?: number;
  }>;
  examples?: Array<{
    id: string;
    name?: string | null;
    request?: unknown;
    expectedAnswer?: unknown;
    agentAnswer?: unknown;
    score?: number | null;
    status?: string | null;
    source?: string | null;
    observedAt?: string | null;
    metadata?: Record<string, unknown> | null;
  }>;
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
  effectiveThresholds?: Array<{
    profileCode: string;
    passThreshold?: number | null;
    warnThreshold?: number | null;
    failThreshold?: number | null;
    hardGate: boolean;
    normalization?: string | null;
    source?: string | null;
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
  relatedRuns?: Array<{
    runId?: string | null;
    scorecardId?: string | null;
    metricResultId?: string | null;
    modelVersionId?: string | null;
    projectId?: string | null;
    agentName?: string | null;
    agentLevel?: string | null;
    profile?: string | null;
    environment?: string | null;
    modelName?: string | null;
    metricValue?: number | null;
    normalizedScore?: number | null;
    status?: string | null;
    verdict?: string | null;
    durationMs?: number | null;
    costUsd?: number | null;
    totalTokens?: number | null;
    calculatedAt?: string | null;
  }>;
  usage?: {
    evaluationModelCount: number;
    modelVersionCount: number;
    publishedModelVersionCount: number;
    scorecardCount: number;
    metricResultCount: number;
    sourceCount: number;
    domainCount: number;
    profileCount: number;
    thresholdProfileCount: number;
    scenarioCount: number;
    usedInPublishedModel: boolean;
    hasHardGate: boolean;
    hasRecentFailures: boolean;
  } | null;
  changeHistory?: Array<{
    id: string;
    action: string;
    actor: string;
    changedFields: string[];
    details: Record<string, unknown>;
    createdAt: string;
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

export interface MetricDetailUpdatePayload {
  metric?: Partial<MetricDefinitionResponse> & { groupCode?: string; changedBy?: string };
  sources?: Array<{ sourceId: string; role?: string; confidence?: number | null }>;
  domains?: Array<{ code: string; name?: string | null }>;
  profiles?: Array<{ code: string; name?: string | null; weightHint?: number | null; hardGateHint?: boolean }>;
  thresholdProfiles?: Array<{
    profileCode: string;
    passThreshold?: number | null;
    warnThreshold?: number | null;
    failThreshold?: number | null;
    hardGate?: boolean;
    normalization?: string | null;
  }>;
  scenarios?: Array<{
    code: string;
    name?: string | null;
    description?: string | null;
    inputExample?: Record<string, unknown>;
    expectedOutput?: Record<string, unknown>;
    sampleScore?: number | null;
    sortOrder?: number;
  }>;
  changedBy?: string;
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
