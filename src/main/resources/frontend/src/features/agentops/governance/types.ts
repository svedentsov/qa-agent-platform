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

export interface SignalQualityRuleQuery {
  query?: string;
  domain?: string;
  severity?: string;
  action?: string;
  enabled?: boolean | '';
  offset?: number;
  limit?: number;
}

export interface SignalQualityRuleResponse {
  id: string;
  code: string;
  name: string;
  description?: string | null;
  signalCode: string;
  conditionType: string;
  conditionConfig: Record<string, unknown>;
  severity: 'critical' | 'medium' | 'low' | string;
  action: 'block_metric_calculation' | 'reduce_confidence' | string;
  domain: string;
  groupId?: string | null;
  groupCode?: string | null;
  groupName?: string | null;
  metricCodes: string[];
  enabled: boolean;
  lastTriggeredAt?: string | null;
  createdAt?: string | null;
  updatedAt?: string | null;
  changedBy?: string | null;
}

export interface SignalQualityRuleListResponse {
  items: SignalQualityRuleResponse[];
  facets: {
    domains: Array<{ value: string; count: number }>;
    severities: Array<{ value: string; count: number }>;
    actions: Array<{ value: string; count: number }>;
    enabled: Array<{ value: string; count: number }>;
  };
  pageMeta: {
    offset: number;
    limit: number;
    returned: number;
    total: number;
    hasMore: boolean;
  };
}

export interface SignalQualityRulePayload {
  code: string;
  name: string;
  description?: string | null;
  signalCode: string;
  conditionType: string;
  conditionConfig?: Record<string, unknown>;
  severity: string;
  action: string;
  domain: string;
  groupId?: string | null;
  metricCodes?: string[];
  enabled?: boolean;
  changedBy?: string;
}

export interface SignalQualityRuleGroupDto {
  id: string;
  code: string;
  name: string;
  description?: string | null;
  sortOrder: number;
  enabled: boolean;
  createdAt?: string | null;
  updatedAt?: string | null;
}

export interface SignalQualityProfileDto {
  id: string;
  code: string;
  name: string;
  description?: string | null;
  ruleCodes: string[];
  enabled: boolean;
  createdAt?: string | null;
  updatedAt?: string | null;
}

export interface SignalQualityViolationResponse {
  id: string;
  checkId: string;
  ruleId: string;
  ruleCode: string;
  ruleName: string;
  signalCode: string;
  severity: string;
  action: string;
  actualValue?: unknown;
  expectedValue?: unknown;
  message?: string | null;
  metricCodes: string[];
  createdAt?: string | null;
}

export interface SignalQualityCheckResponse {
  id?: string | null;
  runId?: string | null;
  scorecardId?: string | null;
  status: string;
  agentName?: string | null;
  scenario?: string | null;
  domain?: string | null;
  profileCode?: string | null;
  startedAt?: string | null;
  completedAt?: string | null;
  severityCounts: {
    critical: number;
    medium: number;
    low: number;
  };
  metricCalculationStatus: 'allowed' | 'blocked' | 'confidence_reduced' | string;
  context?: Record<string, unknown> | null;
  violations: SignalQualityViolationResponse[];
}

export interface SignalQualityHistoryResponse {
  checkId: string;
  runId: string;
  profileCode?: string | null;
  status: string;
  metricCalculationStatus: string;
  critical: number;
  medium: number;
  low: number;
  completedAt?: string | null;
}

export interface SignalQualityCheckPayload {
  profileCode?: string | null;
  modelVersionId?: string | null;
  projectId?: string | null;
  agentName?: string | null;
  agentLevel?: string | null;
  createdBy?: string;
}

export interface AlertsEscalationsWorkspaceQuery {
  projectId?: string | null;
  modelVersionId?: string | null;
  query?: string;
  sourceType?: string;
  ruleSeverity?: string;
  ruleStatus?: string;
  activeOnly?: boolean;
  agentName?: string;
  alertSeverity?: string;
  alertStatus?: string;
  offset?: number;
  limit?: number;
}

export interface AlertsEscalationsRuleSetDto {
  modelId: string;
  modelVersionId: string;
  name: string;
  status: string;
  profileCode?: string | null;
  domainCode?: string | null;
  selected: boolean;
}

export interface AlertsEscalationsRuleRowDto {
  id: string;
  metadataId?: string | null;
  sourceType: string;
  sourceRuleId?: string | null;
  sourceCode?: string | null;
  displayName: string;
  technicalName?: string | null;
  description?: string | null;
  conditionLabel?: string | null;
  severity: string;
  routingTarget?: string | null;
  ownerTeam?: string | null;
  confirmationRequired: boolean;
  escalationDelayMinutes: number;
  escalationChainId?: string | null;
  notificationChannels: string[];
  actionCodes: string[];
  active: boolean;
  status: string;
  weightPercent?: number | null;
  sortOrder: number;
  updatedAt?: string | null;
}

export interface AlertsEscalationsStepDto {
  id: string;
  stepNumber: number;
  title: string;
  targetType: string;
  target?: string | null;
  waitMinutes: number;
  actionType: string;
  terminal: boolean;
  sortOrder: number;
}

export interface AlertsEscalationsChainDto {
  id: string;
  code: string;
  name: string;
  description?: string | null;
  projectId?: string | null;
  modelVersionId?: string | null;
  ownerTeam?: string | null;
  primaryChannel?: string | null;
  primary: boolean;
  active: boolean;
  steps: AlertsEscalationsStepDto[];
  updatedAt?: string | null;
}

export interface AlertsEscalationsNotificationDto {
  id: string;
  channel: string;
  recipient?: string | null;
  status: string;
  errorMessage?: string | null;
  sentAt?: string | null;
}

export interface AlertsEscalationsActionDto {
  id: string;
  actionType: string;
  actionStatus: string;
  actor?: string | null;
  comment?: string | null;
  createdAt?: string | null;
  details?: Record<string, unknown>;
}

export interface AlertsEscalationsRecentAlertDto {
  id: string;
  alertType: string;
  severity: string;
  projectId?: string | null;
  modelVersionId?: string | null;
  scorecardId?: string | null;
  runId?: string | null;
  sourceType?: string | null;
  sourceRuleId?: string | null;
  sourceCode?: string | null;
  agentId?: string | null;
  agentName?: string | null;
  title: string;
  message: string;
  metricName?: string | null;
  metricValue?: number | null;
  thresholdValue?: number | null;
  status: string;
  routingTarget?: string | null;
  ownerTeam?: string | null;
  assignedTo?: string | null;
  escalationChainId?: string | null;
  escalationStepNumber?: number | null;
  nextEscalationAt?: string | null;
  lastEscalatedAt?: string | null;
  escalationCompleted?: boolean;
  snoozedUntil?: string | null;
  triggeredAt?: string | null;
  acknowledgedAt?: string | null;
  acknowledgedBy?: string | null;
  resolvedAt?: string | null;
  resolvedBy?: string | null;
  notifications: AlertsEscalationsNotificationDto[];
  actions: AlertsEscalationsActionDto[];
  details?: Record<string, unknown>;
}

export interface AlertsEscalationsDryRunRequest {
  projectId?: string | null;
  modelVersionId?: string | null;
  scorecardId: string;
  runId?: string | null;
  agentName?: string | null;
}

export interface AlertsEscalationsDryRunResponse {
  projectId?: string | null;
  modelVersionId?: string | null;
  scorecardId: string;
  runId?: string | null;
  agentName?: string | null;
  candidateCount: number;
  candidates: Array<{
    dedupeKey: string;
    alertType: string;
    severity: string;
    sourceType?: string | null;
    sourceRuleId?: string | null;
    sourceCode?: string | null;
    title: string;
    message: string;
    metricName?: string | null;
    metricValue?: number | null;
    thresholdValue?: number | null;
    routingTarget?: string | null;
    ownerTeam?: string | null;
    escalationChainId?: string | null;
    notificationChannels: string[];
    actionCodes: string[];
    details?: Record<string, unknown>;
  }>;
}

export interface AlertsEscalationsWorkspaceResponse {
  projectId?: string | null;
  selectedModelVersionId?: string | null;
  ruleSets: AlertsEscalationsRuleSetDto[];
  rules: AlertsEscalationsRuleRowDto[];
  escalationChains: AlertsEscalationsChainDto[];
  recentAlerts: AlertsEscalationsRecentAlertDto[];
  summary: {
    totalRules: number;
    activeRules: number;
    criticalRules: number;
    escalationChains: number;
    activeAlerts: number;
    pendingConfirmation: number;
  };
  severities: Array<{ value: string; label: string; count: number }>;
  statuses: Array<{ value: string; label: string; count: number }>;
  sourceTypes: Array<{ value: string; label: string; count: number }>;
  pageMeta: {
    offset: number;
    limit: number;
    total: number;
    hasMore: boolean;
  };
}

export interface AlertsEscalationsRulePayload {
  projectId?: string | null;
  sourceType?: string | null;
  sourceRuleId?: string | null;
  sourceCode?: string | null;
  displayName: string;
  description?: string | null;
  conditionLabel?: string | null;
  severity: string;
  routingTarget?: string | null;
  confirmationRequired?: boolean;
  escalationDelayMinutes?: number;
  escalationChainId?: string | null;
  ownerTeam?: string | null;
  notificationChannels?: string[];
  actionCodes?: string[];
  active?: boolean;
  actor?: string;
}

export interface AlertsEscalationsRuleEnabledPayload {
  active: boolean;
  projectId?: string | null;
  sourceType?: string | null;
  sourceRuleId?: string | null;
  sourceCode?: string | null;
  displayName?: string | null;
  actor?: string;
}

export interface AlertsEscalationsAlertActionPayload {
  projectId?: string | null;
  actor?: string;
  comment?: string | null;
  assignee?: string | null;
  snoozeUntil?: string | null;
}

export interface AlertsEscalationsChainPayload {
  projectId?: string | null;
  modelVersionId?: string | null;
  code?: string;
  name?: string;
  description?: string | null;
  ownerTeam?: string | null;
  primaryChannel?: string | null;
  primary?: boolean;
  active?: boolean;
  steps?: Array<{
    id?: string | null;
    stepNumber: number;
    title: string;
    targetType: string;
    target?: string | null;
    waitMinutes?: number;
    actionType: string;
    terminal?: boolean;
    sortOrder: number;
  }>;
  actor?: string;
}

export interface EvaluationAlertsDashboardQuery {
  projectId?: string | null;
  modelVersionId?: string | null;
  period?: string;
  periodStart?: string | null;
  periodEnd?: string | null;
  severity?: string;
  domain?: string;
  agentName?: string;
  environment?: string;
  scenarioPackageCode?: string;
  escalationStage?: string;
  status?: string;
  responsible?: string;
  offset?: number;
  limit?: number;
}

export interface EvaluationAlertsKpiDto {
  key: string;
  label: string;
  value: number;
  deltaPercent?: number | null;
  deltaDirection: 'up' | 'down' | 'flat' | string;
  deltaLabel: string;
  tone: string;
}

export interface EvaluationAlertsActiveAlertDto {
  id: string;
  alertType: string;
  severity: string;
  scorecardId?: string | null;
  runId?: string | null;
  sourceCode?: string | null;
  dedupeKey?: string | null;
  metricCode?: string | null;
  metricName?: string | null;
  thresholdLabel?: string | null;
  observedValue?: number | null;
  thresholdValue?: number | null;
  domainCode?: string | null;
  domainName?: string | null;
  agentName?: string | null;
  agentLevel?: string | null;
  environment?: string | null;
  scenarioPackageCode?: string | null;
  scenarioPackageName?: string | null;
  escalationStage: string;
  escalationStepTitle?: string | null;
  responsible?: string | null;
  status: string;
  confirmationRequired: boolean;
  hardGate: boolean;
  slaRisk?: 'normal' | 'warning' | 'breached' | string;
  repeatCount?: number | null;
  ageSeconds: number;
  triggeredAt?: string | null;
  nextEscalationAt?: string | null;
  lastObservedAt?: string | null;
  inspectorPath?: string | null;
  lineagePath?: string | null;
  title?: string | null;
  message?: string | null;
  details?: Record<string, unknown>;
}

export interface EvaluationAlertsRouteStepDto {
  level: number;
  stage: string;
  title: string;
  targetType?: string | null;
  target?: string | null;
  waitMinutes: number;
  queuedAlerts: number;
  state: string;
}

export interface EvaluationAlertsIncidentDto {
  code: string;
  alertId?: string | null;
  severity: string;
  status: string;
  title: string;
  summary?: string | null;
  agentName?: string | null;
  ageSeconds: number;
  openedAt?: string | null;
}

export interface EvaluationAlertsAutoCloseRuleDto {
  code: string;
  title: string;
  description: string;
  enabled: boolean;
}

export interface EvaluationAlertsDeduplicationPolicyDto {
  keyPattern: string;
  window: string;
  similarityThresholdPercent: number;
  action: string;
}

export interface EvaluationAlertsTrendBucketDto {
  bucketStart: string;
  label: string;
  info: number;
  warning: number;
  critical: number;
  hardGate: number;
  total: number;
}

export interface EvaluationAlertsDomainDistributionDto {
  domainCode: string;
  domainName: string;
  color: string;
  count: number;
  percent: number;
}

export interface EvaluationAlertsAcknowledgementDto {
  alertId?: string | null;
  actor?: string | null;
  agentName?: string | null;
  metricName?: string | null;
  title?: string | null;
  ageSeconds: number;
  acknowledgedAt?: string | null;
}

export interface EvaluationAlertsTopDimensionDto {
  code?: string | null;
  label: string;
  count: number;
  percent: number;
}

export interface EvaluationAlertsOperationalMetricsDto {
  mttaSeconds?: number | null;
  mttrSeconds?: number | null;
  repeatRatePercent?: number | null;
  autoCloseRatioPercent?: number | null;
  totalObservations: number;
  topNoisyAgents: EvaluationAlertsTopDimensionDto[];
  topNoisyDomains: EvaluationAlertsTopDimensionDto[];
  topNoisyMetrics: EvaluationAlertsTopDimensionDto[];
}

export interface EvaluationAlertsFacetDto {
  value: string;
  label: string;
  count: number;
}

export interface EvaluationAlertsDashboardResponse {
  generatedAt: string;
  periodStart: string;
  periodEnd: string;
  periodLabel: string;
  live: boolean;
  refreshIntervalSeconds: number;
  kpis: EvaluationAlertsKpiDto[];
  activeAlerts: EvaluationAlertsActiveAlertDto[];
  escalationRoute: {
    chainId?: string | null;
    chainName: string;
    steps: EvaluationAlertsRouteStepDto[];
  };
  recentIncidents: EvaluationAlertsIncidentDto[];
  autoCloseRules: EvaluationAlertsAutoCloseRuleDto[];
  deduplication: EvaluationAlertsDeduplicationPolicyDto;
  trend: EvaluationAlertsTrendBucketDto[];
  domainDistribution: EvaluationAlertsDomainDistributionDto[];
  recentAcknowledgements: EvaluationAlertsAcknowledgementDto[];
  operationalMetrics?: EvaluationAlertsOperationalMetricsDto | null;
  filters: {
    severities: EvaluationAlertsFacetDto[];
    statuses: EvaluationAlertsFacetDto[];
    domains: EvaluationAlertsFacetDto[];
    agents: EvaluationAlertsFacetDto[];
    environments: EvaluationAlertsFacetDto[];
    scenarioPackages: EvaluationAlertsFacetDto[];
    escalationStages: EvaluationAlertsFacetDto[];
    responsibles: EvaluationAlertsFacetDto[];
  };
  pageMeta: {
    offset: number;
    limit: number;
    total: number;
    hasMore: boolean;
  };
}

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

export interface EvaluationProfilePolicySettings {
  tracingMode: string;
  evidencePolicy: string;
  costMode: string;
  maxCostPerRunUsd?: number | null;
  approvalLogic: string;
  hardGateAction: string;
  exclusions: string[];
  additionalSettings?: Record<string, unknown> | null;
}

export interface EvaluationProfilePresetDto {
  id: string;
  code: string;
  name: string;
  subtitle?: string | null;
  agentClass: string;
  domainCode: string;
  description?: string | null;
  icon?: string | null;
  color?: string | null;
  metricProfile?: string | null;
  recommendedMetricCodes: string[];
  requiredMetricCodes: string[];
  scenarioPackageCodes: string[];
  defaultPolicySettings: Record<string, unknown>;
  sortOrder: number;
}

export interface EvaluationProfileDraftDto {
  modelId?: string | null;
  modelVersionId?: string | null;
  projectId?: string | null;
  name: string;
  description?: string | null;
  status: AgentOpsStatus | string;
  version?: string | null;
  presetCode?: string | null;
  agentClass?: string | null;
  domainCode?: string | null;
  applicabilityScope?: string | null;
  responseLanguage?: string | null;
  formula?: string | null;
  verdictPassThreshold?: number | null;
  verdictWarnThreshold?: number | null;
  verdictFailThreshold?: number | null;
  verdictTargetThreshold?: number | null;
  verdictExcellentThreshold?: number | null;
  scoringSettings?: EvaluationModelScoringSettings | Record<string, unknown> | null;
  policySettings?: EvaluationProfilePolicySettings | null;
  updatedAt?: string | null;
}

export interface EvaluationProfileMetricEditorRow extends MetricRuleRequest {
  ruleId?: string | null;
  metricCode?: string | null;
  metricName?: string | null;
  metricDescription?: string | null;
  metricUnit?: string | null;
  metricDirection?: string | null;
  groupCode?: string | null;
  groupName?: string | null;
  sourceType?: string | null;
  required?: boolean;
  requiredReason?: string | null;
}

export interface EvaluationProfileGroupEditorRow extends MetricGroupRuleRequest {
  ruleId?: string | null;
  groupCode?: string | null;
  groupName?: string | null;
  groupDescription?: string | null;
  groupColor?: string | null;
  groupIcon?: string | null;
}

export interface EvaluationProfileScenarioPackageDto {
  id: string;
  code: string;
  name: string;
  domainCode?: string | null;
  description?: string | null;
  icon?: string | null;
  color?: string | null;
  scenarioCount: number;
  active: boolean;
  selected: boolean;
  required: boolean;
  sortOrder: number;
}

export interface EvaluationProfileConfigurationSummary {
  metricCount: number;
  includedMetricCount: number;
  requiredMetricCount: number;
  hardGateCount: number;
  scenarioPackageCount: number;
  scenarioSetCount: number;
  scenarioCount: number;
  totalMetricWeight?: number | null;
  totalGroupWeight?: number | null;
  weightsStatus?: string | null;
  thresholdsStatus?: string | null;
  approvalLogic?: string | null;
  tracingMode?: string | null;
  costMode?: string | null;
}

export interface EvaluationProfileExpectedVerdict {
  score?: number | null;
  label: string;
  sampleSize: number;
  distribution: Array<{
    verdict: string;
    count: number;
    percent: number;
  }>;
  warnings?: string[];
}

export interface EvaluationProfileEditorWorkspaceResponse {
  presets: EvaluationProfilePresetDto[];
  draft?: EvaluationProfileDraftDto | null;
  metrics: EvaluationProfileMetricEditorRow[];
  groups: EvaluationProfileGroupEditorRow[];
  scenarioPackages: EvaluationProfileScenarioPackageDto[];
  configurationSummary: EvaluationProfileConfigurationSummary;
  expectedVerdict?: EvaluationProfileExpectedVerdict | null;
  validation?: EvaluationModelValidationResponse | null;
  blockers: string[];
  warnings: string[];
  generatedAt: string;
}

export interface EvaluationProfileEditorWorkspaceQuery {
  projectId?: string;
  modelVersionId?: string;
  presetCode?: string;
}

export interface EvaluationProfileDraftSaveRequest {
  projectId?: string | null;
  name: string;
  description?: string | null;
  presetCode?: string | null;
  agentClass?: string | null;
  domainCode?: string | null;
  applicabilityScope?: string | null;
  responseLanguage?: string | null;
  metricRules?: MetricRuleRequest[];
  groupRules?: MetricGroupRuleRequest[];
  scenarioPackageIds?: string[];
  policySettings?: EvaluationProfilePolicySettings;
  versionParameters?: {
    formula?: string | null;
    verdictPassThreshold?: number | null;
    verdictWarnThreshold?: number | null;
    verdictFailThreshold?: number | null;
    verdictTargetThreshold?: number | null;
    verdictExcellentThreshold?: number | null;
    normalizationConfig?: Record<string, unknown>;
  };
  updatedBy?: string;
}

export interface DomainProfilesWorkspaceQuery {
  projectId?: string;
  domainCode?: string;
  profileId?: string;
  environment?: string;
}

export interface DomainManagementMatrixQuery {
  projectId?: string;
  domainCode?: string;
  profileId?: string;
  environment?: string;
  query?: string;
  status?: 'assigned' | 'partial' | 'not_assigned' | 'conflict' | string;
  conflictsOnly?: boolean;
}

export interface DomainManagementMatrixResponse {
  metricGroups: DomainManagementMetricGroupColumnDto[];
  domains: DomainManagementDomainRowDto[];
  selectedDomainCode?: string | null;
  selectedProfileId?: string | null;
  selectedEnvironment?: string | null;
  selectedDomain?: DomainManagementSelectedDomainDto | null;
  environments: string[];
  inspector?: DomainManagementInspectorDto | null;
  summary: DomainManagementSummaryDto;
}

export interface DomainManagementMetricGroupColumnDto {
  groupId: string;
  groupCode: string;
  groupName: string;
  color?: string | null;
  icon?: string | null;
  metricCount: number;
}

export interface DomainManagementSelectedDomainDto {
  domainCode: string;
  domainName?: string | null;
  profileId?: string | null;
  modelVersionId?: string | null;
  environment?: string | null;
  editable: boolean;
}

export interface DomainManagementDomainRowDto {
  domainId: string;
  domainCode: string;
  domainName: string;
  description?: string | null;
  profileId?: string | null;
  profileName?: string | null;
  profileStatus?: string | null;
  modelVersionId?: string | null;
  agentCount: number;
  conflictCount: number;
  totalWeightPercent?: number | null;
  cells: DomainManagementCellDto[];
}

export interface DomainManagementCellDto {
  groupId: string;
  groupCode: string;
  status: 'assigned' | 'partial' | 'not_assigned' | 'conflict' | string;
  statusLabel?: string | null;
  statusReason?: string | null;
  statusDetails?: string[];
  partialReasons?: string[];
  weightPercent?: number | null;
  includedMetricCount: number;
  totalMetricCount: number;
  hardGate: boolean;
  conflictCodes: string[];
  tooltip?: string | null;
}

export interface DomainManagementInspectorDto {
  domain?: DomainManagementDomainDto | null;
  profile?: DomainManagementProfileDto | null;
  formula?: DomainManagementFormulaDto | null;
  thresholds?: DomainManagementThresholdsDto | null;
  latestScore?: DomainManagementLatestScoreDto | null;
  hardGates: DomainManagementHardGateDto[];
  affectedAgents: DomainManagementAffectedAgentDto[];
  supportedAgentTypes: DomainManagementSupportedAgentTypeDto[];
  environmentOverrides: DomainManagementEnvironmentOverrideDto[];
  conflicts: DomainManagementConflictDto[];
  auditHighlights: string[];
  editable: boolean;
}

export interface DomainManagementDomainDto {
  id: string;
  code: string;
  name: string;
  description?: string | null;
  sortOrder: number;
  status?: string | null;
}

export interface DomainManagementProfileDto {
  id: string;
  name: string;
  description?: string | null;
  status?: string | null;
  profileCode?: string | null;
  draftVersionId?: string | null;
  publishedVersionId?: string | null;
  selectedVersionId?: string | null;
  overrideCount: number;
  conflictCount: number;
}

export interface DomainManagementFormulaDto {
  expression?: string | null;
  sourceExpression?: string | null;
  description?: string | null;
  totalWeightPercent?: number | null;
  balanced: boolean;
}

export interface DomainManagementThresholdsDto {
  fail?: number | null;
  warn?: number | null;
  pass?: number | null;
  target?: number | null;
  excellent?: number | null;
}

export interface DomainManagementLatestScoreDto {
  scorecardId?: string | null;
  runId?: string | null;
  score?: number | null;
  verdict?: string | null;
  calculatedAt?: string | null;
}

export interface DomainManagementHardGateDto {
  scope: string;
  ruleId?: string | null;
  code?: string | null;
  name?: string | null;
  groupCode?: string | null;
  failThreshold?: number | null;
  gateMode?: string | null;
  hardGateAction?: string | null;
  severity?: string | null;
  status?: string | null;
  actualValue?: number | null;
  thresholdLabel?: string | null;
}

export interface DomainManagementAffectedAgentDto {
  name: string;
  description?: string | null;
  level?: string | null;
  category?: string | null;
  status: string;
  lastRunId?: string | null;
  lastScore?: number | null;
  lastVerdict?: string | null;
  lastCalculatedAt?: string | null;
}

export interface DomainManagementSupportedAgentTypeDto {
  name: string;
  description?: string | null;
  level?: string | null;
  category?: string | null;
  tags?: string[];
  supported: boolean;
}

export interface DomainManagementEnvironmentOverrideDto {
  id: string;
  environment: string;
  ruleId?: string | null;
  ruleKind?: 'metric' | 'group' | string | null;
  weightPercent?: number | null;
  warnThreshold?: number | null;
  failThreshold?: number | null;
  hardGate?: boolean | null;
  gateMode?: string | null;
  hardGateAction?: string | null;
  severity?: string | null;
  updatedBy?: string | null;
  updatedAt?: string | null;
}

export interface DomainManagementConflictDto {
  code: string;
  severity: string;
  title?: string | null;
  message: string;
  ruleKind?: string | null;
  ruleId?: string | null;
  affectedEntityName?: string | null;
  suggestedFix?: string | null;
}

export interface DomainManagementSummaryDto {
  domainCount: number;
  groupCount: number;
  assignedCount: number;
  partialCount: number;
  notAssignedCount: number;
  conflictCount: number;
  domainsWithConflictsCount: number;
  partialDomainsCount: number;
  domainsWithoutProfileCount: number;
}

export interface MetricDomainOverviewQuery {
  projectId?: string;
  domainCode?: string;
  query?: string;
  status?: string;
  type?: 'business' | 'technical' | 'internal' | string;
  profileKind?: string;
  environment?: string;
  offset?: number;
  limit?: number;
}

export interface MetricDomainOverviewResponse {
  domains: MetricDomainRowDto[];
  selectedDomainCode?: string | null;
  inspector?: MetricDomainInspectorDto | null;
  summary: MetricDomainSummaryDto;
  filters: MetricDomainFiltersDto;
}

export interface MetricDomainRowDto {
  domainId: string;
  domainCode: string;
  domainName: string;
  description?: string | null;
  domainType: 'business' | 'technical' | 'internal' | string;
  domainTypeLabel?: string | null;
  parentDomainCode?: string | null;
  parentDomainName?: string | null;
  activeMetricCount: number;
  scoringModelLabel?: string | null;
  selectedProfileId?: string | null;
  selectedVersionId?: string | null;
  thresholds?: MetricDomainThresholdBadgeSetDto | null;
  verdictPolicyLabel?: string | null;
  inheritance?: MetricDomainInheritanceSummaryDto | null;
  overrideCount: number;
  conflictCount: number;
  lastChangedAt?: string | null;
  status: string;
}

export interface MetricDomainInspectorDto {
  domain: MetricDomainRowDto;
  relatedProfiles: MetricDomainRelatedProfileDto[];
  supportedAgentTypes: DomainProfileSupportedAgentTypeDto[];
  metricGroups: MetricDomainGroupAssignmentDto[];
  scoringModel?: MetricDomainScoringModelDto | null;
  hardGates: MetricDomainHardGateDto[];
  conflicts: DomainProfileConflictDto[];
  environmentOverrides: DomainProfileEnvironmentOverrideDto[];
  history: MetricDomainHistoryEventDto[];
  editable: boolean;
}

export interface MetricDomainRelatedProfileDto {
  id: string;
  projectId?: string | null;
  name: string;
  profileCode?: string | null;
  profileKind?: string | null;
  status: string;
  baseProfile: boolean;
  starred: boolean;
  overrideCount: number;
  conflictCount: number;
  draftVersionId?: string | null;
  publishedVersionId?: string | null;
  selectedVersionId?: string | null;
  selectedVersionStatus?: string | null;
  supportedAgentTypes: string[];
  updatedAt?: string | null;
}

export interface MetricDomainGroupAssignmentDto {
  groupId?: string | null;
  groupCode?: string | null;
  groupName?: string | null;
  groupColor?: string | null;
  groupIcon?: string | null;
  weightPercent?: number | null;
  metricCount: number;
  metrics: MetricDomainMetricDto[];
}

export interface MetricDomainMetricDto {
  metricId?: string | null;
  metricCode?: string | null;
  metricName?: string | null;
  weightPercent?: number | null;
  targetValue?: number | null;
  warnThreshold?: number | null;
  failThreshold?: number | null;
  hardGate: boolean;
  hardGateAction?: string | null;
  severity?: string | null;
  included: boolean;
}

export interface MetricDomainScoringModelDto {
  modelId?: string | null;
  modelVersionId?: string | null;
  version?: string | null;
  versionStatus?: string | null;
  formula?: string | null;
  totalWeightPercent?: number | null;
  scoreScale?: string | null;
  verdictRanges: MetricDomainVerdictRangeDto[];
  scoringSettings?: EvaluationModelScoringSettings | null;
  latestSimulation?: MetricDomainLatestSimulationDto | null;
  latestScorecard?: MetricDomainLatestScorecardDto | null;
}

export interface MetricDomainVerdictRangeDto {
  verdict: string;
  minInclusive?: number | null;
  maxExclusive?: number | null;
  rule?: string | null;
}

export interface MetricDomainLatestScorecardDto {
  id: string;
  runId?: string | null;
  agentName?: string | null;
  agentLevel?: string | null;
  totalScore?: number | null;
  verdict?: string | null;
  calculatedAt?: string | null;
}

export interface MetricDomainLatestSimulationDto {
  runId: string;
  totalScorePercent?: number | null;
  totalScoreRatio?: number | null;
  verdict?: string | null;
  status?: string | null;
  createdAt?: string | null;
}

export interface MetricDomainThresholdBadgeSetDto {
  excellent?: number | null;
  target?: number | null;
  pass?: number | null;
  warn?: number | null;
  fail?: number | null;
}

export interface MetricDomainInheritanceSummaryDto {
  enabled: boolean;
  parentProfileId?: string | null;
  parentProfileName?: string | null;
  inheritedCount: number;
  localCount: number;
  overriddenCount: number;
  inheritedPercent?: number | null;
}

export interface MetricDomainHardGateDto {
  ruleId?: string | null;
  ruleKind: string;
  name?: string | null;
  action?: string | null;
  severity?: string | null;
  gateMode?: string | null;
  warnThreshold?: number | null;
  failThreshold?: number | null;
}

export interface MetricDomainHistoryEventDto {
  id: string;
  entityType?: string | null;
  entityId?: string | null;
  action?: string | null;
  actor?: string | null;
  details?: string | null;
  label?: string | null;
  createdAt?: string | null;
}

export interface MetricDomainSummaryDto {
  totalDomains: number;
  activeDomains: number;
  draftDomains: number;
  businessDomains: number;
  technicalDomains: number;
  internalDomains: number;
  totalActiveMetrics: number;
  totalConflicts: number;
}

export interface MetricDomainFiltersDto {
  domainTypes: string[];
  statuses: string[];
  environments: string[];
  profileKinds: string[];
}

export interface DomainManagementDomainRequest {
  projectId?: string | null;
  code?: string;
  name: string;
  description?: string | null;
  parentCode?: string | null;
  domainType?: 'business' | 'technical' | 'internal' | string | null;
  sortOrder?: number | null;
  status?: string | null;
  createProfile?: boolean;
  profileCode?: string;
  profileName?: string;
  profileDescription?: string;
  inheritsFromModelId?: string | null;
  baseProfile?: boolean;
  supportedAgentTypes?: string[];
  updatedBy?: string;
}

export interface DomainManagementGroupRulesUpdateRequest {
  projectId?: string | null;
  environment?: string | null;
  groupRules: MetricGroupRuleRequest[];
  updatedBy?: string;
}

export interface DomainManagementMetricRulesUpdateRequest {
  projectId?: string | null;
  environment?: string | null;
  rules: MetricRuleRequest[];
  updatedBy?: string;
}

export interface DomainManagementFormulaSettingsRequest {
  formula?: string | null;
  verdictPassThreshold?: number | null;
  verdictWarnThreshold?: number | null;
  verdictFailThreshold?: number | null;
  verdictTargetThreshold?: number | null;
  verdictExcellentThreshold?: number | null;
  normalizationConfig?: Record<string, unknown> | null;
  updatedBy?: string;
}

export interface DomainProfileCreateRequest {
  projectId?: string | null;
  domainCode?: string;
  profileCode?: string;
  name: string;
  description?: string;
  inheritsFromModelId?: string | null;
  baseProfile?: boolean;
  supportedAgentTypes?: string[];
  createdBy?: string;
}

export interface DomainProfileAgentTypesUpdateRequest {
  agentTypes: string[];
  updatedBy?: string;
}

export interface DomainProfileEnvironmentOverrideRequest {
  ruleId: string;
  ruleKind?: 'metric' | 'group' | string;
  environment: string;
  weightPercent?: number | null;
  warnThreshold?: number | null;
  failThreshold?: number | null;
  hardGate?: boolean | null;
  gateMode?: string | null;
  hardGateAction?: string | null;
  severity?: string | null;
  escalationTarget?: string | null;
  escalationPolicy?: string | null;
  escalationSlaMinutes?: number | null;
  updatedBy?: string;
}

export interface DomainProfilesWorkspaceResponse {
  domains: DomainProfileDomainDto[];
  profiles: DomainProfileDto[];
  environments: string[];
  selectedProfileId?: string | null;
  selectedDomainCode?: string | null;
  selectedEnvironment?: string | null;
  matrix: DomainProfileMatrixDto;
  inspector: DomainProfileInspectorDto;
  preview: Record<string, unknown>;
}

export interface DomainProfileDomainDto {
  id: string;
  code: string;
  name: string;
  description?: string | null;
  parentCode?: string | null;
  sortOrder: number;
  profileCount: number;
  conflictCount: number;
}

export interface DomainProfileDto {
  id: string;
  projectId?: string | null;
  name: string;
  description?: string | null;
  status: AgentOpsStatus;
  profileCode?: string | null;
  domainCode?: string | null;
  inheritsFromModelId?: string | null;
  inheritsFromName?: string | null;
  baseProfile: boolean;
  starred: boolean;
  overrideCount: number;
  conflictCount: number;
  draftVersionId?: string | null;
  publishedVersionId?: string | null;
  selectedVersionId?: string | null;
  supportedAgentTypes: string[];
  createdAt?: string | null;
  updatedAt?: string | null;
}

export interface DomainProfileMatrixDto {
  modelVersionId?: string | null;
  version?: string | null;
  status?: AgentOpsStatus | null;
  groups: DomainProfileGroupRowDto[];
  totals: DomainProfileTotalsDto;
  conflicts: DomainProfileConflictDto[];
}

export interface DomainProfileGroupRowDto {
  rule: EvaluationModelGroupRuleResponse;
  origin: string;
  overridden: boolean;
  conflict: boolean;
  environmentOverride?: DomainProfileEnvironmentOverrideDto | null;
  metrics: DomainProfileMetricRowDto[];
}

export interface DomainProfileMetricRowDto {
  rule: EvaluationModelRuleResponse;
  origin: string;
  overridden: boolean;
  conflict: boolean;
  domainMismatch?: boolean;
  catalogDomains?: DomainProfileMetricDomainDto[];
  escalationTarget?: string | null;
  escalationPolicy?: string | null;
  escalationSlaMinutes?: number | null;
  environmentOverride?: DomainProfileEnvironmentOverrideDto | null;
}

export interface DomainProfileMetricDomainDto {
  code?: string | null;
  name?: string | null;
}

export interface DomainProfileEnvironmentOverrideDto {
  id: string;
  environment: string;
  weightPercent?: number | null;
  warnThreshold?: number | null;
  failThreshold?: number | null;
  hardGate?: boolean | null;
  gateMode?: string | null;
  hardGateAction?: string | null;
  severity?: string | null;
  escalationTarget?: string | null;
  escalationPolicy?: string | null;
  escalationSlaMinutes?: number | null;
  updatedBy?: string | null;
  updatedAt?: string | null;
}

export interface DomainProfileTotalsDto {
  includedGroupWeight: number;
  includedMetricWeight: number;
  groupCount: number;
  metricCount: number;
  overriddenCount: number;
  conflictCount: number;
}

export interface DomainProfileConflictDto {
  code: string;
  severity: string;
  title?: string | null;
  message: string;
  ruleKind?: string | null;
  ruleId?: string | null;
  affectedEntityName?: string | null;
  suggestedFix?: string | null;
}

export interface DomainProfileInspectorDto {
  profile?: DomainProfileDto | null;
  supportedAgentTypes: DomainProfileSupportedAgentTypeDto[];
  conflicts: DomainProfileConflictDto[];
  environmentOverrides: DomainProfileEnvironmentOverrideDto[];
  auditHighlights: string[];
}

export interface DomainProfileSupportedAgentTypeDto {
  name: string;
  description?: string | null;
  level?: string | null;
  category?: string | null;
  tags?: string[];
  supported: boolean;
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
  dueAt?: string | null;
  lastComment?: string | null;
  lastStatusChangedAt?: string | null;
  completedAt?: string | null;
  actualImpact?: Record<string, unknown> | null;
  closedAt?: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface RecommendationRequest {
  projectId?: string | null;
  agentName?: string | null;
  sourceId?: string | null;
  metricId?: string | null;
  scorecardId?: string | null;
  priority?: string | null;
  title: string;
  description: string;
  expectedImpact?: Record<string, unknown> | null;
  assignedTo?: string | null;
  dueAt?: string | null;
  lastComment?: string | null;
  actualImpact?: Record<string, unknown> | null;
  status?: string | null;
}

export interface MetricNoteQuery {
  projectId?: string;
  metricCode?: string;
  runId?: string;
  status?: string;
  limit?: number;
}

export interface MetricNoteRequest {
  projectId?: string | null;
  metricCode: string;
  runId?: string | null;
  scorecardId?: string | null;
  noteType?: string | null;
  body: string;
  status?: string | null;
  createdBy?: string | null;
  updatedBy?: string | null;
}

export interface MetricNoteResponse {
  id: string;
  projectId?: string | null;
  metricCode?: string | null;
  runId?: string | null;
  scorecardId?: string | null;
  noteType?: string | null;
  body: string;
  status: string;
  createdBy?: string | null;
  updatedBy?: string | null;
  createdAt?: string | null;
  updatedAt?: string | null;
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

export interface EvaluationProfileComparisonQuery {
  projectId?: string;
  modelVersionIds: string[];
  baselineModelVersionId?: string;
  runId?: string;
  environment?: string;
  differencesOnly?: boolean;
  includeInactive?: boolean;
}

export interface EvaluationProfileComparisonBadgeDto {
  label: string;
  tone?: 'positive' | 'warning' | 'negative' | 'info' | 'neutral' | string | null;
}

export interface EvaluationProfileComparisonProfileCardDto {
  modelId: string;
  modelVersionId: string;
  profileCode?: string | null;
  name: string;
  description?: string | null;
  domainCode?: string | null;
  version?: string | null;
  status?: string | null;
  baseline: boolean;
  selected: boolean;
  baseProfile: boolean;
  supportedAgentTypes: string[];
  tone?: string | null;
  icon?: string | null;
  badges: EvaluationProfileComparisonBadgeDto[];
}

export interface EvaluationProfileComparisonCellDto {
  modelVersionId: string;
  value?: unknown;
  displayValue?: string | null;
  numericValue?: number | null;
  deltaFromBaseline?: number | null;
  deltaDisplayValue?: string | null;
  deltaDirection?: 'positive' | 'negative' | 'neutral' | string | null;
  severity?: string | null;
  badges: EvaluationProfileComparisonBadgeDto[];
  explanation?: string | null;
}

export interface EvaluationProfileComparisonRowDto {
  code: string;
  label: string;
  helpText?: string | null;
  unit?: string | null;
  valueType?: string | null;
  different: boolean;
  important: boolean;
  cells: EvaluationProfileComparisonCellDto[];
}

export interface EvaluationProfileComparisonSectionDto {
  code: string;
  title: string;
  description?: string | null;
  rows: EvaluationProfileComparisonRowDto[];
}

export interface EvaluationProfileComparisonKeyDifferenceDto {
  code: string;
  title: string;
  description?: string | null;
  tone?: string | null;
  icon?: string | null;
  modelVersionId?: string | null;
  metricCodes: string[];
}

export interface EvaluationProfileComparisonRunExampleDto {
  runId?: string | null;
  scorecardId?: string | null;
  agentName?: string | null;
  agentLevel?: string | null;
  scenario?: string | null;
  scenarioPackage?: string | null;
  provider?: string | null;
  modelName?: string | null;
  startedAt?: string | null;
  durationMs?: number | null;
  costUsd?: number | null;
  tags: string[];
  detailsUrl?: string | null;
}

export interface EvaluationProfileComparisonScoreChipDto {
  code: string;
  label: string;
  value?: number | null;
  displayValue?: string | null;
  tone?: string | null;
}

export interface EvaluationProfileComparisonHardGateDto {
  code?: string | null;
  label?: string | null;
  passed: boolean;
  action?: string | null;
  tone?: string | null;
  reason?: string | null;
}

export interface EvaluationProfileComparisonMetricDeltaDto {
  metricCode: string;
  metricName?: string | null;
  unit?: string | null;
  value?: number | null;
  displayValue?: string | null;
  deltaFromBaseline?: number | null;
  deltaDisplayValue?: string | null;
  deltaDirection?: string | null;
}

export interface EvaluationProfileComparisonProfileScoreDto {
  modelVersionId: string;
  totalScore?: number | null;
  verdict?: string | null;
  verdictLabel?: string | null;
  statusTone?: string | null;
  confidence?: number | null;
  chips: EvaluationProfileComparisonScoreChipDto[];
  hardGates: EvaluationProfileComparisonHardGateDto[];
  keyMetricDeltas: EvaluationProfileComparisonMetricDeltaDto[];
}

export interface EvaluationProfileComparisonRecommendedProfileDto {
  modelVersionId?: string | null;
  title?: string | null;
  reason?: string | null;
  supportingMetricCodes: string[];
}

export interface EvaluationProfileComparisonResponse {
  generatedAt: string;
  projectId?: string | null;
  baselineModelVersionId: string;
  environment?: string | null;
  differencesOnly: boolean;
  profiles: EvaluationProfileComparisonProfileCardDto[];
  sections: EvaluationProfileComparisonSectionDto[];
  keyDifferences: EvaluationProfileComparisonKeyDifferenceDto[];
  runExample?: EvaluationProfileComparisonRunExampleDto | null;
  scores: EvaluationProfileComparisonProfileScoreDto[];
  recommendation?: EvaluationProfileComparisonRecommendedProfileDto | null;
  warnings: string[];
}

export interface WeightRebalanceRequest {
  scope?: 'group_rules' | 'metric_rules' | 'metric_rules_in_group' | string;
  groupId?: string | null;
  strategy?: 'proportional' | 'equal' | string;
  updatedBy?: string;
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
    runId?: string | null;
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

export interface AgentMetricsDashboardQuery {
  projectId?: string;
  modelVersionId?: string;
  start?: string;
  end?: string;
  compareStart?: string;
  compareEnd?: string;
  agentLevel?: string;
  verdict?: string;
  agentName?: string;
  sortBy?: string;
  sortDirection?: 'asc' | 'desc' | string;
  offset?: number;
  limit?: number;
}

export interface AgentMetricsEvaluationRunRequest {
  projectId?: string | null;
  modelVersionId?: string | null;
  packageCode: string;
  environment?: string;
  agentLevel?: string;
  verdict?: string;
  agentName?: string;
  start?: string;
  end?: string;
  sortBy?: string;
  sortDirection?: 'asc' | 'desc' | string;
  limit?: number;
  language?: string;
  modelName?: string;
  temperature?: number;
  createdBy?: string;
}

export interface AgentMetricsEvaluationRunResponse {
  requestedAgents: number;
  createdRuns: number;
  skippedAgents: number;
  failedAgents: number;
  items: Array<{
    agentName?: string | null;
    agentLevel?: string | null;
    status: string;
    reason?: string | null;
    runId?: string | null;
    scorecardId?: string | null;
  }>;
}

export interface AgentMetricsDashboardResponse {
  headerMeta: {
    generatedAt: string;
    projectId?: string | null;
    modelVersionId?: string | null;
    periodStart?: string | null;
    periodEnd?: string | null;
    compareStart?: string | null;
    compareEnd?: string | null;
    baselineFound: boolean;
    dataFreshness?: string | null;
    dataQualityStatus?: 'full_data' | 'partial_data' | 'stale_data' | 'no_data' | string | null;
    dataQualityWarnings?: string[];
    actionPlanUrl?: string | null;
  };
  kpis: Array<{
    key: string;
    title: string;
    value?: number | null;
    formattedValue?: string | null;
    unit?: string | null;
    delta?: number | null;
    deltaUnit?: string | null;
    deltaDirection?: 'improved' | 'degraded' | 'flat' | string | null;
    severity?: 'good' | 'warning' | 'critical' | string | null;
    sourceMetricCode?: string | null;
  }>;
  levelSummaries: Array<{
    agentLevel: string;
    score?: number | null;
    status?: 'good' | 'warning' | 'attention' | 'no_data' | string | null;
    scoreDelta?: number | null;
    successRate?: number | null;
    reliability?: number | null;
    safety?: number | null;
    p95LatencySec?: number | null;
    failures: number;
    hardGateViolations: number;
    agentCount: number;
  }>;
  agents: Array<{
    scorecardId?: string | null;
    projectId?: string | null;
    agentName: string;
    agentLevel?: string | null;
    modelName?: string | null;
    score?: number | null;
    verdict?: AgentOpsVerdict | null;
    scoreTrend?: Array<{
      timestamp?: string | null;
      value?: number | null;
    }>;
    costUsd?: number | null;
    p95LatencySec?: number | null;
    failures: number;
    hardGateViolation: boolean;
    lastRunId?: string | null;
    lastRunAt?: string | null;
    lastCalculatedAt?: string | null;
  }>;
  topRisks: Array<{
    title: string;
    description?: string | null;
    severity?: string | null;
    entityType?: string | null;
    entityId?: string | null;
    agentLevel?: string | null;
    metricCode?: string | null;
    currentValue?: number | null;
    baselineValue?: number | null;
    delta?: number | null;
  }>;
  degradingMetrics: Array<{
    metricCode: string;
    metricName?: string | null;
    scope?: string | null;
    agentLevel?: string | null;
    currentValue?: number | null;
    baselineValue?: number | null;
    delta?: number | null;
    deltaDirection?: string | null;
    severity?: string | null;
    unit?: string | null;
  }>;
  recommendedActions: Array<{
    code: string;
    title: string;
    description?: string | null;
    priority?: string | null;
    status?: string | null;
    agentLevel?: string | null;
    agentName?: string | null;
    metricCode?: string | null;
    sourceRiskTitle?: string | null;
  }>;
  actionPlan?: {
    totalActions: number;
    openActions: number;
    inProgressActions: number;
    completedActions: number;
    dismissedActions: number;
    completionPercent?: number | null;
    status?: string | null;
    url?: string | null;
  } | null;
  hardGateSummary: {
    totalViolations: number;
    delta?: number | null;
    violatingAgents: string[];
    violatingMetrics: string[];
    highestSeverity?: string | null;
    items: Array<{
      scorecardId?: string | null;
      agentName?: string | null;
      agentLevel?: string | null;
      metricCode?: string | null;
      metricName?: string | null;
      groupCode?: string | null;
      rawValue?: number | null;
      failThreshold?: number | null;
      reason?: string | null;
      severity?: string | null;
    }>;
  };
  pageMeta?: {
    offset: number;
    limit: number;
    returned: number;
    total: number;
    hasMore: boolean;
  } | null;
}

export interface TrendsDriftDashboardQuery {
  projectId?: string;
  modelVersionId?: string;
  start?: string;
  end?: string;
  compareStart?: string;
  compareEnd?: string;
  agentName?: string;
  agentLevel?: string;
  metricCodes?: string[];
  severity?: string;
  status?: string;
  groupBy?: string;
  interval?: 'hour' | 'day' | string;
  selectedMetricCode?: string;
  selectedAgentName?: string;
  sortBy?: string;
  sortDirection?: 'asc' | 'desc' | string;
  offset?: number;
  limit?: number;
}

export interface TrendsDriftDashboardResponse {
  headerMeta: {
    generatedAt?: string | null;
    projectId?: string | null;
    modelVersionId?: string | null;
    periodStart?: string | null;
    periodEnd?: string | null;
    compareStart?: string | null;
    compareEnd?: string | null;
    currentBucketStart?: string | null;
    currentBucketEnd?: string | null;
    baselineWindowStart?: string | null;
    baselineWindowEnd?: string | null;
    baselineFound?: boolean;
    dataFreshness?: string | null;
    dataQualityStatus?: string | null;
    dataQualityWarnings?: string[];
    selectedMetricCode?: string | null;
    selectedAgentName?: string | null;
  };
  filters?: {
    projectId?: string | null;
    modelVersionId?: string | null;
    start?: string | null;
    end?: string | null;
    compareStart?: string | null;
    compareEnd?: string | null;
    agentName?: string | null;
    agentLevel?: string | null;
    metricCodes?: string[];
    severity?: string | null;
    status?: string | null;
    groupBy?: string | null;
    interval?: string | null;
    selectedMetricCode?: string | null;
    selectedAgentName?: string | null;
    availableMetricCodes?: string[];
    availableAgentNames?: string[];
    availableAgentLevels?: string[];
    availableSeverities?: string[];
    availableStatuses?: string[];
  } | null;
  kpis: Array<{
    key: string;
    title: string;
    value?: number | null;
    formattedValue?: string | null;
    unit?: string | null;
    delta?: number | null;
    formattedDelta?: string | null;
    deltaUnit?: string | null;
    deltaDirection?: string | null;
    severity?: string | null;
    sourceMetricCode?: string | null;
    sourceType?: string | null;
    currentSampleCount?: number | null;
    baselineSampleCount?: number | null;
    currentStdDev?: number | null;
    baselineStdDev?: number | null;
    severityReason?: string | null;
    periodLabel?: string | null;
    comparePeriodLabel?: string | null;
  }>;
  metricTrends: Array<{
    metricCode: string;
    metricName?: string | null;
    unit?: string | null;
    direction?: string | null;
    points: Array<{
      timestamp?: string | null;
      value?: number | null;
      formattedValue?: string | null;
      baselineValue?: number | null;
      formattedBaselineValue?: string | null;
      severity?: string | null;
      sampleCount?: number | null;
      delta?: number | null;
      formattedDelta?: string | null;
      deltaDirection?: string | null;
    }>;
  }>;
  driftHeatmap: {
    metricCodes: string[];
    metricNames: string[];
    metricGroups?: Array<{
      groupCode?: string | null;
      groupName?: string | null;
      startIndex?: number | null;
      span?: number | null;
      metricCodes?: string[];
    }>;
    rows: Array<{
      agentName: string;
      agentLevel?: string | null;
      maxSeverity?: string | null;
      cells: Array<{
        agentName: string;
        agentLevel?: string | null;
        metricCode: string;
        metricName?: string | null;
        currentValue?: number | null;
        formattedCurrentValue?: string | null;
        baselineValue?: number | null;
        formattedBaselineValue?: string | null;
        delta?: number | null;
        formattedDelta?: string | null;
        relativeDeltaPercent?: number | null;
        zScore?: number | null;
        driftScore?: number | null;
        severity?: string | null;
        status?: string | null;
        direction?: string | null;
        unit?: string | null;
        groupCode?: string | null;
        groupName?: string | null;
        sourceType?: string | null;
        lastSeenAt?: string | null;
        currentSampleCount?: number | null;
        baselineSampleCount?: number | null;
        currentStdDev?: number | null;
        baselineStdDev?: number | null;
        severityReason?: string | null;
        thresholdContext?: string | null;
        tooltip?: string | null;
      }>;
    }>;
    minZScore?: number | null;
    maxZScore?: number | null;
  };
  regressions: Array<{
    anomalyId: string;
    detectedAt?: string | null;
    agentName?: string | null;
    agentLevel?: string | null;
    metricCode: string;
    metricName?: string | null;
    severity?: string | null;
    delta?: number | null;
    formattedDelta?: string | null;
    zScore?: number | null;
    duration?: string | null;
    status?: string | null;
    currentValue?: number | null;
    formattedCurrentValue?: string | null;
    baselineValue?: number | null;
    formattedBaselineValue?: string | null;
    unit?: string | null;
    direction?: string | null;
    linkedRunCount?: number | null;
    anomalyType?: string | null;
    relatedRunIds?: string[];
    drillDownParams?: Record<string, string> | null;
    detectionModel?: string | null;
    confidenceDeltaPct?: number | null;
    confidenceLabel?: string | null;
    baselineWindowLabel?: string | null;
    currentWindowLabel?: string | null;
    severityReason?: string | null;
  }>;
  selectedDrift?: {
    title?: string | null;
    metricCode?: string | null;
    metricName?: string | null;
    agentName?: string | null;
    severity?: string | null;
    status?: string | null;
    explanation?: string | null;
    currentValue?: number | null;
    formattedCurrentValue?: string | null;
    baselineValue?: number | null;
    formattedBaselineValue?: string | null;
    delta?: number | null;
    formattedDelta?: string | null;
    relativeDeltaPercent?: number | null;
    zScore?: number | null;
    periodStart?: string | null;
    periodEnd?: string | null;
    compareStart?: string | null;
    compareEnd?: string | null;
    affectedAgents?: Array<{
      agentName?: string | null;
      agentLevel?: string | null;
      currentValue?: number | null;
      formattedCurrentValue?: string | null;
      baselineValue?: number | null;
      formattedBaselineValue?: string | null;
      delta?: number | null;
      formattedDelta?: string | null;
      severity?: string | null;
    }>;
    verdictChanges?: Array<{
      agentName?: string | null;
      agentLevel?: string | null;
      fromVerdict?: string | null;
      toVerdict?: string | null;
      currentScore?: number | null;
      baselineScore?: number | null;
    }>;
    verdictDistribution?: Array<{
      category?: string | null;
      label?: string | null;
      currentCount?: number | null;
      baselineCount?: number | null;
      currentPercent?: number | null;
      baselinePercent?: number | null;
      deltaPercent?: number | null;
      formattedCurrentPercent?: string | null;
      formattedBaselinePercent?: string | null;
      formattedDeltaPercent?: string | null;
    }>;
    alertStatus?: {
      sourceAlertId?: string | null;
      level?: string | null;
      createdAt?: string | null;
      openedAt?: string | null;
      lastTriggeredAt?: string | null;
      frequency?: string | null;
      channel?: string | null;
      channels?: string[];
      status?: string | null;
    } | null;
    recommendedActions?: Array<{
      code?: string | null;
      title?: string | null;
      description?: string | null;
      priority?: string | null;
      status?: string | null;
      actionType?: string | null;
      sourceAnomalyId?: string | null;
      metricCode?: string | null;
      agentName?: string | null;
      expectedImpact?: Record<string, unknown> | null;
      linkParams?: Record<string, string> | null;
    }>;
    drillDownParams?: Record<string, string> | null;
    currentWindowLabel?: string | null;
    baselineWindowLabel?: string | null;
    comparePeriodLabel?: string | null;
    severityReason?: string | null;
    detectionModel?: string | null;
    confidenceDeltaPct?: number | null;
    relatedLinks?: Array<{
      code?: string | null;
      title?: string | null;
      type?: string | null;
      path?: string | null;
    }>;
    recentChanges?: Array<{
      entityType?: string | null;
      entityName?: string | null;
      action?: string | null;
      actor?: string | null;
      changedAt?: string | null;
      details?: Record<string, unknown> | null;
    }>;
  } | null;
  dataQuality?: {
    status?: string | null;
    currentSampleCount?: number | null;
    baselineSampleCount?: number | null;
    baselineFound?: boolean;
    warnings?: string[];
    notes?: string[];
  } | null;
  pageMeta?: {
    offset: number;
    limit: number;
    returned: number;
    total: number;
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

export interface MetricRiskDashboardQuery {
  projectId?: string;
  modelVersionId?: string;
  start?: string;
  end?: string;
  compareStart?: string;
  compareEnd?: string;
  agentName?: string;
  agentLevel?: string;
  scenarioPackageCode?: string;
  environment?: string;
  modelName?: string;
  granularity?: string;
  limit?: number;
}

export interface MetricRiskDashboardRunsQuery extends Omit<MetricRiskDashboardQuery, 'compareStart' | 'compareEnd'> {
  minValue?: number | string;
  maxValue?: number | string;
  includeMin?: boolean | string;
  includeMax?: boolean | string;
  criticalOnly?: boolean | string;
}

export interface MetricRiskDashboardResponse {
  headerMeta: {
    generatedAt?: string | null;
    metricCode?: string | null;
    projectId?: string | null;
    modelVersionId?: string | null;
    periodStart?: string | null;
    periodEnd?: string | null;
    compareStart?: string | null;
    compareEnd?: string | null;
    baselineFound?: boolean;
    dataFreshness?: string | null;
    granularity?: string | null;
  };
  summary?: {
    metricCode?: string | null;
    metricName?: string | null;
    groupCode?: string | null;
    groupName?: string | null;
    currentValue?: number | null;
    formattedValue?: string | null;
    baselineValue?: number | null;
    delta?: number | null;
    formattedDelta?: string | null;
    deltaPercent?: number | null;
    formattedDeltaPercent?: string | null;
    deltaDirection?: string | null;
    status?: string | null;
    statusReasons?: string[];
  } | null;
  thresholds?: {
    target?: number | null;
    warning?: number | null;
    critical?: number | null;
    formattedTarget?: string | null;
    formattedWarning?: string | null;
    formattedCritical?: string | null;
    unit?: string | null;
    direction?: string | null;
  } | null;
  thresholdProfile?: {
    profileId?: string | null;
    profileCode?: string | null;
    profileLabel?: string | null;
    target?: number | null;
    warning?: number | null;
    critical?: number | null;
    formattedTarget?: string | null;
    formattedWarning?: string | null;
    formattedCritical?: string | null;
    hardGate?: boolean;
    normalization?: string | null;
    source?: string | null;
  } | null;
  trend: Array<{
    timestamp?: string | null;
    value?: number | null;
    formattedValue?: string | null;
    movingAverageValue?: number | null;
    formattedMovingAverageValue?: string | null;
    status?: string | null;
    sampleCount?: number | null;
    drillDownParams?: Record<string, string> | null;
  }>;
  distribution?: {
    buckets: Array<{
      code: string;
      label: string;
      minInclusive?: number | null;
      maxExclusive?: number | null;
      count: number;
      percent?: number | null;
      status?: string | null;
      criticalRunCount?: number | null;
      criticalRunPercent?: number | null;
      drillDownParams?: Record<string, string> | null;
    }>;
    target?: number | null;
    warning?: number | null;
    critical?: number | null;
  } | null;
  agentBreakdown: Array<{
    entityType?: string | null;
    code?: string | null;
    name?: string | null;
    currentValue?: number | null;
    formattedCurrentValue?: string | null;
    baselineValue?: number | null;
    formattedBaselineValue?: string | null;
    delta?: number | null;
    formattedDelta?: string | null;
    deltaPercent?: number | null;
    formattedDeltaPercent?: string | null;
    deltaDirection?: string | null;
    status?: string | null;
    runCount?: number | null;
    runSharePercent?: number | null;
    formattedRunSharePercent?: string | null;
    totalTokens?: number | null;
    tokenSharePercent?: number | null;
    formattedTokenSharePercent?: string | null;
    drillDownParams?: Record<string, string> | null;
  }>;
  modelBreakdown?: Array<{
    entityType?: string | null;
    code?: string | null;
    name?: string | null;
    currentValue?: number | null;
    formattedCurrentValue?: string | null;
    baselineValue?: number | null;
    formattedBaselineValue?: string | null;
    delta?: number | null;
    formattedDelta?: string | null;
    deltaPercent?: number | null;
    formattedDeltaPercent?: string | null;
    deltaDirection?: string | null;
    status?: string | null;
    runCount?: number | null;
    runSharePercent?: number | null;
    formattedRunSharePercent?: string | null;
    totalTokens?: number | null;
    tokenSharePercent?: number | null;
    formattedTokenSharePercent?: string | null;
    drillDownParams?: Record<string, string> | null;
  }>;
  scenarioPackageBreakdown: Array<{
    entityType?: string | null;
    code?: string | null;
    name?: string | null;
    currentValue?: number | null;
    formattedCurrentValue?: string | null;
    baselineValue?: number | null;
    formattedBaselineValue?: string | null;
    delta?: number | null;
    formattedDelta?: string | null;
    deltaPercent?: number | null;
    formattedDeltaPercent?: string | null;
    deltaDirection?: string | null;
    status?: string | null;
    runCount?: number | null;
    runSharePercent?: number | null;
    formattedRunSharePercent?: string | null;
    totalTokens?: number | null;
    tokenSharePercent?: number | null;
    formattedTokenSharePercent?: string | null;
    drillDownParams?: Record<string, string> | null;
  }>;
  baselineComparison: Array<{
    metricCode?: string | null;
    metricName?: string | null;
    currentValue?: number | null;
    formattedCurrentValue?: string | null;
    baselineValue?: number | null;
    formattedBaselineValue?: string | null;
    delta?: number | null;
    formattedDelta?: string | null;
    deltaDirection?: string | null;
    status?: string | null;
    unit?: string | null;
  }>;
  latestRuns: Array<{
    runId?: string | null;
    startedAt?: string | null;
    calculatedAt?: string | null;
    scorecardId?: string | null;
    projectId?: string | null;
    modelVersionId?: string | null;
    agentName?: string | null;
    agentLevel?: string | null;
    modelName?: string | null;
    totalTokens?: number | null;
    inputTokens?: number | null;
    outputTokens?: number | null;
    scenarioPackageCode?: string | null;
    scenarioPackageName?: string | null;
    scenarioName?: string | null;
    metricValue?: number | null;
    formattedMetricValue?: string | null;
    status?: string | null;
    verdict?: string | null;
    tags?: string[];
    comment?: string | null;
    inspectorPath?: string | null;
  }>;
  versionComparison?: Array<{
    modelVersionId?: string | null;
    versionLabel?: string | null;
    currentValue?: number | null;
    formattedCurrentValue?: string | null;
    baselineValue?: number | null;
    formattedBaselineValue?: string | null;
    delta?: number | null;
    formattedDelta?: string | null;
    deltaPercent?: number | null;
    formattedDeltaPercent?: string | null;
    deltaDirection?: string | null;
    status?: string | null;
    runCount?: number | null;
    drillDownParams?: Record<string, string> | null;
  }>;
  metricDetails?: {
    formula?: string | null;
    formulaConfig?: Record<string, unknown> | null;
    description?: string | null;
    whatMeasures?: string | null;
    sourceType?: string | null;
    signalSource?: string | null;
    normalization?: string | null;
    valueType?: string | null;
    defaultAggregation?: string | null;
  } | null;
  sourceSignals: Array<{
    signalId?: string | null;
    code?: string | null;
    displayName?: string | null;
    signalType?: string | null;
    sourceCode?: string | null;
    sourceName?: string | null;
    sourceType?: string | null;
    owner?: string | null;
    role?: string | null;
    confidence?: number | null;
    qualityStatus?: string | null;
    freshnessSeconds?: number | null;
    missingRate?: number | null;
    lastSeenAt?: string | null;
    drillDownParams?: Record<string, string> | null;
  }>;
  dataQuality?: {
    status?: string | null;
    currentSamples?: number | null;
    baselineSamples?: number | null;
    sourceSignalCount?: number | null;
    staleSignalCount?: number | null;
    missingSignalCount?: number | null;
    latestMetricAt?: string | null;
    latestSignalAt?: string | null;
    warnings?: string[];
  } | null;
  affectedProfiles: string[];
  scoreContribution?: {
    weightPercent?: number | null;
    formattedWeightPercent?: string | null;
    contribution?: number | null;
    formattedContribution?: string | null;
    status?: string | null;
  } | null;
  relatedMetrics: Array<{
    metricCode?: string | null;
    metricName?: string | null;
    currentValue?: number | null;
    formattedCurrentValue?: string | null;
    baselineValue?: number | null;
    formattedBaselineValue?: string | null;
    delta?: number | null;
    formattedDelta?: string | null;
    deltaDirection?: string | null;
    status?: string | null;
  }>;
  owner?: {
    name?: string | null;
    email?: string | null;
    raw?: string | null;
  } | null;
  status?: string | null;
  hardGate?: {
    enabled?: boolean;
    passed?: boolean;
    failThreshold?: number | null;
    formattedFailThreshold?: string | null;
    reason?: string | null;
  } | null;
  anomalies: Array<{
    code?: string | null;
    title?: string | null;
    severity?: string | null;
    detectedAt?: string | null;
    segmentType?: string | null;
    segmentName?: string | null;
    actualValue?: number | null;
    formattedActualValue?: string | null;
    baselineValue?: number | null;
    formattedBaselineValue?: string | null;
    thresholdValue?: number | null;
    formattedThresholdValue?: string | null;
    explanation?: string | null;
    drillDownParams?: Record<string, string> | null;
  }>;
  tokenCorrelation?: {
    coefficientType?: string | null;
    coefficient?: number | null;
    formattedCoefficient?: string | null;
    sampleSize: number;
    sufficientData: boolean;
    explanation?: string | null;
    points: Array<{
      runId?: string | null;
      timestamp?: string | null;
      agentName?: string | null;
      modelName?: string | null;
      latencyValue?: number | null;
      formattedLatencyValue?: string | null;
      totalTokens?: number | null;
      inputTokens?: number | null;
      outputTokens?: number | null;
      status?: string | null;
      inspectorPath?: string | null;
    }>;
  } | null;
  analysisPanel?: {
    detectedAnomalies: Array<{
      code?: string | null;
      title?: string | null;
      description?: string | null;
      severity?: string | null;
      context?: Record<string, unknown> | null;
    }>;
    affectedAgents: Array<{
      entityType?: string | null;
      code?: string | null;
      name?: string | null;
      impactValue?: number | null;
      formattedImpactValue?: string | null;
      delta?: number | null;
      formattedDelta?: string | null;
      runCount?: number | null;
      sharePercent?: number | null;
      formattedSharePercent?: string | null;
      status?: string | null;
      drillDownParams?: Record<string, string> | null;
    }>;
    affectedModels: Array<{
      entityType?: string | null;
      code?: string | null;
      name?: string | null;
      impactValue?: number | null;
      formattedImpactValue?: string | null;
      delta?: number | null;
      formattedDelta?: string | null;
      runCount?: number | null;
      sharePercent?: number | null;
      formattedSharePercent?: string | null;
      status?: string | null;
      drillDownParams?: Record<string, string> | null;
    }>;
    possibleCauses: Array<{
      code?: string | null;
      title?: string | null;
      description?: string | null;
      severity?: string | null;
      context?: Record<string, unknown> | null;
    }>;
    recommendedActions: Array<{
      code?: string | null;
      title?: string | null;
      description?: string | null;
      priority?: string | null;
      metricCode?: string | null;
      segmentType?: string | null;
      segmentName?: string | null;
      sourceAnomalyCode?: string | null;
      expectedImpact?: Record<string, unknown> | null;
      status?: string | null;
      assignedTo?: string | null;
      dueAt?: string | null;
      lastComment?: string | null;
      lastStatusChangedAt?: string | null;
      completedAt?: string | null;
      closedAt?: string | null;
      actualImpact?: Record<string, unknown> | null;
    }>;
    relatedLinks: Array<{
      code?: string | null;
      title?: string | null;
      type?: string | null;
      path?: string | null;
    }>;
  } | null;
  recommendedActions: Array<{
    code?: string | null;
    title?: string | null;
    description?: string | null;
    priority?: string | null;
    metricCode?: string | null;
    segmentType?: string | null;
    segmentName?: string | null;
    sourceAnomalyCode?: string | null;
    expectedImpact?: Record<string, unknown> | null;
    status?: string | null;
    assignedTo?: string | null;
    dueAt?: string | null;
    lastComment?: string | null;
    lastStatusChangedAt?: string | null;
    completedAt?: string | null;
    closedAt?: string | null;
    actualImpact?: Record<string, unknown> | null;
  }>;
  pageMeta?: {
    limit?: number | null;
    returnedLatestRuns?: number | null;
    totalMetricResults?: number | null;
    totalBaselineResults?: number | null;
  } | null;
}

export interface SignalAnomalyDashboardQuery {
  projectId?: string;
  modelVersionId?: string;
  start?: string;
  end?: string;
  compareStart?: string;
  compareEnd?: string;
  anomalyStart?: string;
  anomalyEnd?: string;
  agentName?: string;
  agentLevel?: string;
  environment?: string;
  severity?: string;
  status?: string;
  signalCode?: string;
  limit?: number;
  relatedRunLimit?: number;
}

export interface SignalAnomalyDashboardResponse {
  headerMeta?: {
    generatedAt?: string | null;
    projectId?: string | null;
    modelVersionId?: string | null;
    periodStart?: string | null;
    periodEnd?: string | null;
    compareStart?: string | null;
    compareEnd?: string | null;
    selectedSignalCode?: string | null;
    dataFreshness?: string | null;
  } | null;
  summary?: {
    activeAnomalies?: number | null;
    criticalSpikes?: number | null;
    driftingSignals?: number | null;
    brokenSources?: number | null;
    confidenceLossPercent?: number | null;
    status?: string | null;
    statusReasons?: string[];
  } | null;
  kpis: SignalAnomalyKpiDto[];
  signals: SignalAnomalySignalCardDto[];
  anomalies: SignalAnomalyRowDto[];
  selectedSignal?: SignalAnomalySelectedSignalDto | null;
  filters?: {
    signalCodes?: string[];
    severities?: string[];
    statuses?: string[];
    agentNames?: string[];
    metricCodes?: string[];
    environments?: string[];
  } | null;
  dataQuality?: {
    status?: string | null;
    totalSamples?: number | null;
    currentSamples?: number | null;
    baselineSamples?: number | null;
    insufficientDataSignalCount?: number | null;
    notes?: string[];
  } | null;
  pageMeta?: {
    limit?: number | null;
    returnedAnomalies?: number | null;
    totalAnomalies?: number | null;
    relatedRunLimit?: number | null;
  } | null;
}

export interface SignalAnomalyKpiDto {
  code: string;
  title: string;
  value?: number | null;
  formattedValue?: string | null;
  delta?: number | null;
  formattedDelta?: string | null;
  trend?: string | null;
  status?: string | null;
  description?: string | null;
}

export interface SignalAnomalySignalCardDto {
  signalCode: string;
  displayName?: string | null;
  unit?: string | null;
  direction?: string | null;
  currentValue?: number | null;
  formattedCurrentValue?: string | null;
  baselineValue?: number | null;
  formattedBaselineValue?: string | null;
  expectedMin?: number | null;
  expectedMax?: number | null;
  formattedExpectedRange?: string | null;
  zScore?: number | null;
  driftScore?: number | null;
  severity?: string | null;
  status?: string | null;
  sampleCount?: number | null;
  affectedMetricCodes?: string[];
  series: Array<{
    timestamp?: string | null;
    observedValue?: number | null;
    formattedObservedValue?: string | null;
    expectedMin?: number | null;
    expectedMax?: number | null;
    anomalous?: boolean;
    severity?: string | null;
    runId?: string | null;
  }>;
  anomalyWindows: Array<{
    startedAt?: string | null;
    endedAt?: string | null;
    peakValue?: number | null;
    formattedPeakValue?: string | null;
    zScore?: number | null;
    severity?: string | null;
    status?: string | null;
    sampleCount?: number | null;
  }>;
}

export interface SignalAnomalyRowDto {
  anomalyId?: string | null;
  signalCode: string;
  signalName?: string | null;
  observedValue?: number | null;
  formattedObservedValue?: string | null;
  expectedRange?: string | null;
  expectedMin?: number | null;
  expectedMax?: number | null;
  zScore?: number | null;
  driftScore?: number | null;
  affectedMetrics: Array<{
    metricCode?: string | null;
    metricName?: string | null;
    groupCode?: string | null;
    direction?: string | null;
    impactLevel?: string | null;
  }>;
  affectedAgents: string[];
  severity?: string | null;
  status?: string | null;
  firstDetected?: string | null;
  lastDetected?: string | null;
  linkedRunCount?: number | null;
  drillDownParams?: Record<string, string> | null;
}

export interface SignalAnomalySelectedSignalDto {
  signalCode: string;
  displayName?: string | null;
  overview?: string | null;
  possibleCauses: Array<{
    code?: string | null;
    title?: string | null;
    description?: string | null;
    evidence?: string | null;
    confidence?: number | null;
  }>;
  relatedRuns: SignalAnomalyRelatedRunDto[];
  recommendedActions: Array<{
    code?: string | null;
    title?: string | null;
    description?: string | null;
    priority?: string | null;
    actionType?: string | null;
    rationale?: string | null;
    expectedImpact?: Record<string, unknown> | null;
    linkParams?: Record<string, string> | null;
  }>;
  confidenceRecommendation?: {
    currentConfidence?: number | null;
    recommendedConfidence?: number | null;
    confidenceDelta?: number | null;
    confidenceLevel?: string | null;
    reason?: string | null;
    appliedSignals?: string[];
  } | null;
  detectionMetadata?: {
    detectionModel?: string | null;
    minimumSampleCount?: number | null;
    zScoreWarningThreshold?: number | null;
    zScoreCriticalThreshold?: number | null;
    ewmaAlpha?: number | null;
    baselineStart?: string | null;
    baselineEnd?: string | null;
    baselineSampleCount?: number | null;
    dataStatus?: string | null;
  } | null;
}

export interface SignalAnomalyRelatedRunDto {
  runId?: string | null;
  scorecardId?: string | null;
  projectId?: string | null;
  modelVersionId?: string | null;
  startedAt?: string | null;
  agentName?: string | null;
  agentLevel?: string | null;
  environment?: string | null;
  signalValue?: number | null;
  formattedSignalValue?: string | null;
  score?: number | null;
  verdict?: string | null;
  anomalyStatus?: string | null;
  inspectorPath?: string | null;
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

export interface SignalCoverageMatrixQuery {
  projectId?: string;
  modelVersionId?: string;
  periodStart?: string;
  periodEnd?: string;
  environment?: string;
  profile?: string;
  agentLevel?: string;
  agentName?: string;
  grouping?: string;
  problemOnly?: boolean;
  selectedGapId?: string;
  limit?: number;
}

export interface SignalCoverageMatrixResponse {
  summary?: {
    periodStart?: string | null;
    periodEnd?: string | null;
    updatedAt?: string | null;
    environment?: string | null;
    profile?: string | null;
    grouping?: string | null;
    problemOnly: boolean;
    totalRuns: number;
    totalAgents: number;
    totalRows: number;
    problemRows: number;
    warningCells: number;
    dangerCells: number;
    averageCoveragePercent?: number | null;
  } | null;
  filters?: {
    environments: string[];
    profiles: string[];
    agentLevels: string[];
    agents: string[];
    groupings: string[];
    statuses: string[];
  } | null;
  columns: Array<{
    key: string;
    label: string;
    description?: string | null;
    thresholdPercent: number;
    signalCodes: string[];
    affectedMetricCodes: string[];
  }>;
  rows: SignalCoverageMatrixRowDto[];
  selectedGap?: SignalCoverageSelectedGapDto | null;
}

export interface SignalCoverageMatrixRowDto {
  rowId: string;
  parentRowId?: string | null;
  rowType: 'level' | 'group' | 'agent' | string;
  name: string;
  displayName: string;
  agentLevel?: string | null;
  groupName?: string | null;
  depth: number;
  childCount: number;
  totalRuns: number;
  problem: boolean;
  cells: SignalCoverageMatrixCellDto[];
}

export interface SignalCoverageMatrixCellDto {
  gapId: string;
  rowId: string;
  categoryKey: string;
  coveragePercent: number;
  status: 'good' | 'warning' | 'danger' | 'no_data' | string;
  lastSeenAt?: string | null;
  freshnessSeconds?: number | null;
  totalRuns: number;
  runsWithSignal: number;
  thresholdPercent: number;
  gapPercentPoints: number;
  signalCodes: string[];
  affectedMetricCodes: string[];
  affectedProfiles: string[];
}

export interface SignalCoverageSelectedGapDto {
  gapId: string;
  rowId: string;
  rowType: string;
  rowName: string;
  categoryKey: string;
  categoryLabel: string;
  coveragePercent: number;
  thresholdPercent: number;
  gapPercentPoints: number;
  status: string;
  lastSeenAt?: string | null;
  freshnessSeconds?: number | null;
  signalCodes: string[];
  affectedMetricCodes: string[];
  affectedProfiles: string[];
  relatedRuns: Array<{
    runId: string;
    agentName?: string | null;
    agentLevel?: string | null;
    status?: string | null;
    startedAt?: string | null;
    inspectorPath?: string | null;
  }>;
  recommendations: Array<{
    code: string;
    title: string;
    description?: string | null;
    priority?: string | null;
    actionType?: string | null;
    target?: string | null;
  }>;
}

export interface SignalDomainUsageMatrixQuery {
  query?: string;
  signalType?: string;
  status?: string;
  source?: string;
  domain?: string;
  differencesOnly?: boolean;
}

export type SignalDomainUsageStatus =
  | 'REQUIRED'
  | 'OPTIONAL'
  | 'HARD_GATE_SOURCE'
  | 'INHERITED'
  | 'OVERRIDDEN'
  | 'NOT_USED'
  | string;

export interface SignalDomainUsageUpdateRequest {
  signalCode: string;
  domainCode: string;
  usageStatus: SignalDomainUsageStatus;
  overrideReason?: string | null;
  priority?: number;
  changedBy?: string;
}

export interface SignalDomainUsageMatrixResponse {
  summary?: {
    totalSignals: number;
    totalDomains: number;
    requiredCells: number;
    optionalCells: number;
    hardGateCells: number;
    inheritedCells: number;
    overriddenCells: number;
    notUsedCells: number;
    inconsistencyCount: number;
    updatedAt?: string | null;
  } | null;
  filters?: {
    signalTypes: string[];
    statuses: string[];
    sources: string[];
    domains: string[];
  } | null;
  domains: SignalDomainUsageDomainDto[];
  rows: SignalDomainUsageRowDto[];
  selectedDomain?: SignalDomainUsageDomainPanelDto | null;
}

export interface SignalDomainUsageDomainDto {
  code: string;
  name: string;
  description?: string | null;
  parentDomainCode?: string | null;
  sortOrder: number;
  active: boolean;
}

export interface SignalDomainUsageRowDto {
  signalId: string;
  signalCode: string;
  displayName: string;
  category?: string | null;
  signalType?: string | null;
  source?: string | null;
  required: boolean;
  metricCodes: string[];
  cells: SignalDomainUsageCellDto[];
}

export interface SignalDomainUsageCellDto {
  signalCode: string;
  domainCode: string;
  usageStatus: SignalDomainUsageStatus;
  computedStatus?: string | null;
  explicitStatus?: string | null;
  inherited: boolean;
  overridden: boolean;
  hardGate: boolean;
  editable: boolean;
  overrideReason?: string | null;
  changedBy?: string | null;
  updatedAt?: string | null;
  metricCodes: string[];
  inconsistencyCodes: string[];
}

export interface SignalDomainUsageDomainPanelDto {
  domain?: SignalDomainUsageDomainDto | null;
  evaluationModel?: string | null;
  hardGateSignals: number;
  parentDomainCode?: string | null;
  overrideCount: number;
  criticalSignals: Array<{
    signalCode: string;
    displayName: string;
    usageStatus: SignalDomainUsageStatus;
    metricCodes: string[];
  }>;
  inconsistencies: Array<{
    code: string;
    severity: string;
    domainCode: string;
    signalCode: string;
    title: string;
    recommendation: string;
  }>;
}

export interface ReviewerInputRequest {
  projectId?: string;
  decision: 'accepted' | 'rejected' | 'needs_changes' | 'overridden';
  comment?: string;
  score?: number;
  reviewerId?: string;
  reviewedAt?: string;
  qualityStatus?: string;
  usedMetricCodes?: string[];
  provenance?: Record<string, unknown>;
  createdBy?: string;
}

export interface ReviewerInputResponse {
  runId: string;
  decision: string;
  score?: number | null;
  reviewerId?: string | null;
  reviewedAt?: string | null;
  qualityStatus?: string | null;
  recordedSignals: string[];
  recordedAt?: string | null;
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

export interface RagEvaluationDashboardQuery {
  projectId?: string;
  agentName?: string;
  modelVersionId?: string;
  environment?: string;
  scenarioPackageCode?: string;
  segment?: string;
  start?: string;
  end?: string;
  compareStart?: string;
  compareEnd?: string;
  selectedRunId?: string;
  selectedMetricCode?: string;
  selectedScenarioCode?: string;
}

export interface RagEvaluationFilterOption {
  value: string;
  label: string;
}

export interface RagEvaluationDashboardResponse {
  header: {
    title: string;
    subtitle?: string | null;
    periodLabel?: string | null;
    comparePeriodLabel?: string | null;
    updatedAt?: string | null;
    dataFreshnessStatus?: string | null;
  };
  filters: {
    agents: RagEvaluationFilterOption[];
    versions: RagEvaluationFilterOption[];
    scenarioPackages: RagEvaluationFilterOption[];
    segments: RagEvaluationFilterOption[];
    environments: RagEvaluationFilterOption[];
    selected: {
      projectId?: string | null;
      agentName?: string | null;
      modelVersionId?: string | null;
      environment?: string | null;
      scenarioPackageCode?: string | null;
      segment?: string | null;
      start?: string | null;
      end?: string | null;
      compareStart?: string | null;
      compareEnd?: string | null;
      selectedRunId?: string | null;
      selectedMetricCode?: string | null;
      selectedScenarioCode?: string | null;
    };
  };
  scenarioPackages: Array<{
    code: string;
    title: string;
    questionCount: number;
    score?: number | null;
    delta?: number | null;
    trend?: string | null;
    status?: string | null;
    iconKey?: string | null;
  }>;
  metrics: {
    groups: Array<{
      code: string;
      title: string;
      weight?: number | null;
      colorToken?: string | null;
      iconKey?: string | null;
    }>;
    rows: Array<{
      groupCode: string;
      metricCode: string;
      metricName: string;
      formulaLabel?: string | null;
      sourceLabel?: string | null;
      sourceSignalCode?: string | null;
      type?: string | null;
      targetLabel?: string | null;
      value?: number | null;
      delta?: number | null;
      direction?: string | null;
      quality?: string | null;
      status?: string | null;
      selected: boolean;
    }>;
    legend: Array<{
      code: string;
      label: string;
      colorToken?: string | null;
    }>;
  };
  answerPanel: {
    tabs: Array<{
      code: string;
      label: string;
      count: number;
      status?: string | null;
    }>;
    activeTab?: string | null;
    request?: string | null;
    scenario?: string | null;
    runId?: string | null;
    answer?: string | null;
    citations: Array<{
      rank: number;
      title?: string | null;
      sourceType?: string | null;
      version?: string | null;
      date?: string | null;
      page?: string | null;
      supportStatus?: string | null;
      snippet?: string | null;
    }>;
    trace: Array<{
      id?: string | null;
      eventType?: string | null;
      name?: string | null;
      status?: string | null;
      startedAt?: string | null;
      offsetMs?: number | null;
      durationMs?: number | null;
      toolName?: string | null;
      summary?: string | null;
    }>;
    signals: Array<{
      id?: string | null;
      code: string;
      signalType?: string | null;
      value?: unknown;
      numericValue?: number | null;
      unit?: string | null;
      source?: string | null;
      observedAt?: string | null;
      qualityStatus?: string | null;
    }>;
    evidenceSummary?: {
      citationCount?: number | null;
      artifactCount?: number | null;
      evidenceLinkCount?: number | null;
      traceEventCount?: number | null;
      signalCount?: number | null;
      inspectorPath?: string | null;
      evidenceTracePath?: string | null;
    } | null;
    jsonPreview?: Record<string, unknown> | null;
  };
  scoreSummary: {
    weightedScore?: number | null;
    grade?: string | null;
    gradeLabel?: string | null;
    scoreDelta?: number | null;
    mainReasons: string[];
  };
  metricContributions: Array<{
    groupCode: string;
    groupName: string;
    weight?: number | null;
    score?: number | null;
    contribution?: number | null;
    delta?: number | null;
  }>;
  checks: Array<{
    checkCode: string;
    title: string;
    status?: string | null;
    value?: number | null;
    details?: string | null;
    severity?: string | null;
  }>;
  metricDrilldown?: {
    metricCode?: string | null;
    metricName?: string | null;
    worstRuns: Array<{
      runId?: string | null;
      agentName?: string | null;
      scenarioCode?: string | null;
      scenarioName?: string | null;
      environment?: string | null;
      startedAt?: string | null;
      value?: number | null;
      status?: string | null;
      details?: string | null;
      inspectorPath?: string | null;
      evidenceTracePath?: string | null;
    }>;
    insights: string[];
  } | null;
  versionComparison: Array<{
    modelVersionId?: string | null;
    versionLabel?: string | null;
    score?: number | null;
    delta?: number | null;
    runCount: number;
    status?: string | null;
  }>;
  pageMeta: {
    hasBaseline: boolean;
    hasSampleRun: boolean;
    partialData: boolean;
    warnings: string[];
    emptyReasons: string[];
  };
}

export interface RunLineageQuery {
  modelVersionId?: string;
  projectId?: string;
  selectedSignalCode?: string;
  selectedMetricCode?: string;
}

export interface RunLineageResponse {
  runHeader: {
    runId: string;
    scorecardId?: string | null;
    modelVersionId?: string | null;
    projectId?: string | null;
    status?: string | null;
    startedAt?: string | null;
    durationMs?: number | null;
    agentName?: string | null;
    agentLevel?: string | null;
    scenario?: string | null;
    modelName?: string | null;
    costUsd?: number | null;
    totalTokens?: number | null;
    totalScore?: number | null;
    totalScoreRatio?: number | null;
    verdict?: AgentOpsVerdict | null;
    calculatedAt?: string | null;
  };
  pipelineStages: Array<{
    code: string;
    label: string;
    description?: string | null;
    count?: number | null;
    score?: number | null;
    verdict?: string | null;
    tone?: string | null;
  }>;
  legend: Array<{
    code: string;
    label: string;
    color: string;
    description?: string | null;
  }>;
  eventRows: RunLineageEventRow[];
  summary: {
    runEvents: number;
    rawSignals: number;
    derivedSignals: number;
    metrics: number;
    groups: number;
    artifacts: number;
    finalScore?: number | null;
    finalScoreRatio?: number | null;
    verdict?: AgentOpsVerdict | null;
  };
  scoreExplanation: {
    totalScore?: number | null;
    totalScoreRatio?: number | null;
    scoreScale?: string | null;
    verdict?: AgentOpsVerdict | null;
    thresholds?: {
      pass?: number | null;
      warn?: number | null;
      fail?: number | null;
    } | null;
    topPositiveDrivers: RunLineageContribution[];
    topNegativeDrivers: RunLineageContribution[];
    groupBreakdown: Array<{
      groupCode?: string | null;
      groupName?: string | null;
      contribution?: number | null;
      normalizedScore?: number | null;
      status?: string | null;
    }>;
    hardGatesPassed: number;
    hardGatesTotal: number;
    explanation?: string | null;
  };
  selectedSignal: {
    selectedCode?: string | null;
    selectedType?: string | null;
    label?: string | null;
    value?: number | null;
    contribution?: number | null;
    status?: string | null;
    chain: Array<{
      type: string;
      code?: string | null;
      label?: string | null;
      value?: number | null;
      status?: string | null;
      metadata?: Record<string, unknown> | null;
    }>;
    artifacts: RunLineageArtifact[];
    details?: Record<string, unknown> | null;
  };
  relatedArtifacts: RunLineageArtifact[];
}

export interface RunLineageEventRow {
  index: number;
  eventId?: string | null;
  eventTime?: string | null;
  eventType?: string | null;
  eventStatus?: string | null;
  rawSignalCode?: string | null;
  rawValue?: unknown;
  transformationRule?: string | null;
  derivedSignalCode?: string | null;
  derivedValue?: number | null;
  metricCode?: string | null;
  metricName?: string | null;
  groupCode?: string | null;
  groupName?: string | null;
  metricImpact?: number | null;
  weightImpact?: number | null;
  verdictImpact?: number | null;
  evidenceObjectId?: string | null;
  evidenceObjectLabel?: string | null;
  payload?: Record<string, unknown> | null;
}

export interface RunLineageArtifact {
  id?: string | null;
  runId?: string | null;
  artifactType?: string | null;
  name?: string | null;
  uri?: string | null;
  contentHash?: string | null;
  metadata?: Record<string, unknown> | null;
  createdAt?: string | null;
}

export interface RunLineageContribution {
  metricCode?: string | null;
  metricName?: string | null;
  groupCode?: string | null;
  groupName?: string | null;
  contribution?: number | null;
  contributionLoss?: number | null;
  status?: string | null;
}

export interface RunInspectorQuery extends RunLineageQuery {
  includeTracePayload?: boolean;
}

export interface RunInspectorTabSummary {
  code: string;
  label: string;
  count: number;
  status?: string | null;
}

export interface RunInspectorSignalValue {
  id?: string | null;
  code: string;
  displayName?: string | null;
  signalType: 'raw' | 'derived' | string;
  value?: unknown;
  numericValue?: number | null;
  unit?: string | null;
  source?: string | null;
  observedAt?: string | null;
  qualityStatus?: string | null;
  usedMetricCodes: string[];
  formula?: string | null;
  qualityThresholds?: Record<string, unknown> | null;
  provenance?: Record<string, unknown> | null;
}

export interface RunInspectorTraceEvent {
  id?: string | null;
  parentEventId?: string | null;
  eventType?: string | null;
  name?: string | null;
  status?: string | null;
  startedAt?: string | null;
  completedAt?: string | null;
  offsetMs?: number | null;
  durationMs?: number | null;
  payload?: Record<string, unknown> | null;
}

export interface RunInspectorToolCall {
  id?: string | null;
  name?: string | null;
  status?: string | null;
  startedAt?: string | null;
  offsetMs?: number | null;
  durationMs?: number | null;
  inputSummary?: string | null;
  outputSummary?: string | null;
  errorMessage?: string | null;
  payload?: Record<string, unknown> | null;
}

export interface RunInspectorEvidence {
  id?: string | null;
  runId?: string | null;
  artifactType?: string | null;
  name?: string | null;
  uri?: string | null;
  contentHash?: string | null;
  metadata?: Record<string, unknown> | null;
  createdAt?: string | null;
}

export interface RunInspectorMetricImpact {
  metricResultId?: string | null;
  metricCode: string;
  metricName?: string | null;
  groupCode?: string | null;
  groupName?: string | null;
  rawValue?: number | null;
  normalizedScore?: number | null;
  weightPercent?: number | null;
  contribution?: number | null;
  status?: string | null;
  missingDataReason?: string | null;
  signalCodes: string[];
  provenance?: Record<string, unknown> | null;
}

export interface RunInspectorExtractedSignal {
  id?: string | null;
  signalCode: string;
  displayName?: string | null;
  rawValue?: unknown;
  rawValuePreview?: string | null;
  unit?: string | null;
  sourceEvent?: string | null;
  sourceTraceEventId?: string | null;
  extractionRule?: string | null;
  quality?: number | null;
  qualityStatus?: string | null;
  usedMetricCodes: string[];
  usedMetricLabel?: string | null;
  contribution?: number | null;
  contributionLabel?: string | null;
  payload?: Record<string, unknown> | null;
  provenance?: Record<string, unknown> | null;
}

export interface RunInspectorScoreGroup {
  code: string;
  label?: string | null;
  value?: number | null;
  maxValue?: number | null;
  normalizedScore?: number | null;
  contribution?: number | null;
}

export interface RunInspectorScoreSummary {
  totalScore?: number | null;
  adjustedScore?: number | null;
  confidence?: number | null;
  verdict?: AgentOpsVerdict | string | null;
  operationalStatus?: string | null;
  groups: RunInspectorScoreGroup[];
}

export interface RunInspectorAnomaly {
  code: string;
  title: string;
  signalCode?: string | null;
  metricCode?: string | null;
  severity?: string | null;
  actualValue?: number | null;
  thresholdValue?: number | null;
  baselineValue?: number | null;
  scoreImpact?: number | null;
  confidenceImpact?: number | null;
  explanation?: string | null;
}

export interface RunInspectorMissingSignal {
  signalCode: string;
  displayName?: string | null;
  source?: string | null;
  expectedFrequency?: string | null;
  scoreImpact?: number | null;
  confidenceImpact?: number | null;
  delayed: boolean;
  reason?: string | null;
  recommendation?: string | null;
}

export interface RunInspectorSuspiciousValue {
  signalCode: string;
  displayName?: string | null;
  value?: unknown;
  unit?: string | null;
  severity?: string | null;
  label?: string | null;
  threshold?: number | null;
  baseline?: number | null;
  reason?: string | null;
  traceEventId?: string | null;
}

export interface RunInspectorTriggeredCheck {
  code: string;
  name?: string | null;
  source?: string | null;
  severity?: string | null;
  status?: string | null;
  badgeLabel?: string | null;
  description?: string | null;
  signalCode?: string | null;
  metricCode?: string | null;
  actualValue?: unknown;
  expectedValue?: unknown;
  scoreImpact?: number | null;
  checkId?: string | null;
  ruleId?: string | null;
}

export interface RunInspectorImpactItem {
  code: string;
  label: string;
  value?: number | null;
  tone?: string | null;
}

export interface RunInspectorScoreImpact {
  baseScore?: number | null;
  anomalyPenalty?: number | null;
  missingSignalPenalty?: number | null;
  adjustedScore?: number | null;
  formula?: string | null;
  items: RunInspectorImpactItem[];
}

export interface RunInspectorConfidenceImpact {
  baseConfidence?: number | null;
  anomalyPenalty?: number | null;
  missingSignalPenalty?: number | null;
  finalConfidence?: number | null;
  formula?: string | null;
}

export interface RunInspectorRecommendation {
  code: string;
  title: string;
  description?: string | null;
  priority?: string | null;
  signalCode?: string | null;
  metricCode?: string | null;
  traceEventId?: string | null;
  expectedImpact?: number | null;
}

export interface RunInspectorSelectedContext {
  selectedSignalCode?: string | null;
  selectedMetricCode?: string | null;
  signal?: RunInspectorSignalValue | null;
  metric?: RunInspectorMetricImpact | null;
  traceEvents: RunInspectorTraceEvent[];
  evidence: RunInspectorEvidence[];
  notes: string[];
}

export interface RunInspectorResponse {
  runHeader: {
    runId: string;
    scorecardId?: string | null;
    modelVersionId?: string | null;
    projectId?: string | null;
    status?: string | null;
    startedAt?: string | null;
    durationMs?: number | null;
    agentName?: string | null;
    agentLevel?: string | null;
    scenario?: string | null;
    modelName?: string | null;
    environment?: string | null;
    scenarioBuilderDraftId?: string | null;
    scenarioBuilderUrl?: string | null;
    costUsd?: number | null;
    totalTokens?: number | null;
    inputTokens?: number | null;
    outputTokens?: number | null;
    totalScore?: number | null;
    adjustedScore?: number | null;
    confidence?: number | null;
    verdict?: AgentOpsVerdict | null;
    operationalStatus?: string | null;
    calculatedAt?: string | null;
  };
  tabs: RunInspectorTabSummary[];
  rawSignals: RunInspectorSignalValue[];
  derivedSignals: RunInspectorSignalValue[];
  traceEvents: RunInspectorTraceEvent[];
  toolCalls: RunInspectorToolCall[];
  evidence: RunInspectorEvidence[];
  metricsImpact: RunInspectorMetricImpact[];
  extractedSignals: RunInspectorExtractedSignal[];
  scoreSummary?: RunInspectorScoreSummary | null;
  anomalies: RunInspectorAnomaly[];
  suspiciousValues: RunInspectorSuspiciousValue[];
  missingSignals: RunInspectorMissingSignal[];
  triggeredChecks: RunInspectorTriggeredCheck[];
  scoreImpact?: RunInspectorScoreImpact | null;
  confidenceImpact?: RunInspectorConfidenceImpact | null;
  recommendations: RunInspectorRecommendation[];
  signalQualityCheck?: SignalQualityCheckResponse | null;
  selectedContext: RunInspectorSelectedContext;
}

export interface RunReviewDetailsQuery extends RunInspectorQuery {
  selectedMetricCode?: string;
  selectedSignalCode?: string;
}

export interface RunReviewDetailsResponse {
  header: {
    runId: string;
    displayRunId?: string | null;
    scorecardId?: string | null;
    modelVersionId?: string | null;
    projectId?: string | null;
    agentName?: string | null;
    agentLevel?: string | null;
    scenario?: string | null;
    modelName?: string | null;
    environment?: string | null;
    startedAt?: string | null;
    durationMs?: number | null;
    costUsd?: number | null;
    inputTokens?: number | null;
    outputTokens?: number | null;
    totalTokens?: number | null;
    status?: string | null;
    operationalStatus?: string | null;
    verdict?: string | null;
    score?: number | null;
    confidence?: number | null;
  };
  tabs: RunInspectorTabSummary[];
  metrics: Array<{
    metricResultId?: string | null;
    metricCode?: string | null;
    metricName?: string | null;
    description?: string | null;
    groupCode?: string | null;
    groupName?: string | null;
    rawValue?: number | null;
    normalizedScore?: number | null;
    normalizedScorePercent?: number | null;
    weightPercent?: number | null;
    contribution?: number | null;
    contributionLabel?: string | null;
    thresholdLabel?: string | null;
    thresholdPassed?: boolean | null;
    status?: string | null;
    hardGate: boolean;
    hardGatePassed?: boolean | null;
    evidenceCount: number;
    evidenceIds: string[];
    traceEventIds: string[];
    signalCodes: string[];
    reason?: string | null;
    provenanceSummary?: string | null;
  }>;
  scorePanel: {
    score?: number | null;
    maxScore?: number | null;
    scorePercent?: number | null;
    passThreshold?: number | null;
    verdict?: string | null;
    confidence?: number | null;
    hardGatesPassed: number;
    hardGatesTotal: number;
    hardGateViolations: number;
    hardGateViolationDetails: Array<{
      metricCode?: string | null;
      metricName?: string | null;
      thresholdLabel?: string | null;
      actualValue?: number | null;
      status?: string | null;
      reason?: string | null;
    }>;
    reviewerDecision?: string | null;
    reviewerId?: string | null;
    reviewedAt?: string | null;
    reviewerComment?: string | null;
    reviewerScore?: number | null;
    decisionExplanation?: string | null;
  };
  trace: Array<RunInspectorTraceEvent & {
    rawEventType?: string | null;
    inputSummary?: string | null;
    outputSummary?: string | null;
    errorMessage?: string | null;
    payloadPreview?: string | null;
  }>;
  toolCalls: Array<RunInspectorToolCall & {
    payloadPreview?: string | null;
  }>;
  output: {
    inputPreview?: string | null;
    finalAnswer?: string | null;
    rawInput?: Record<string, unknown> | null;
    rawOutput?: Record<string, unknown> | null;
    dialogMessages: Array<Record<string, unknown>>;
    modelUsage?: Record<string, unknown> | null;
  };
  evidence: Array<RunInspectorEvidence & {
    metricCodes: string[];
    signalCodes: string[];
    metadataPreview?: string | null;
  }>;
  reviewerNotes: {
    decision?: string | null;
    score?: number | null;
    comment?: string | null;
    flags: string[];
    reviewerId?: string | null;
    reviewedAt?: string | null;
    qualityStatus?: string | null;
    usedMetricCodes: string[];
    provenance?: Record<string, unknown> | null;
  };
  linkedContext: {
    runId: string;
    scorecardId?: string | null;
    modelVersionId?: string | null;
    projectId?: string | null;
    selectedMetricCode?: string | null;
    selectedSignalCode?: string | null;
    inspectorPath?: string | null;
    lineagePath?: string | null;
    evaluationPanelPath?: string | null;
  };
  pageMeta: {
    generatedAt?: string | null;
    includeTracePayload: boolean;
    metricCount: number;
    traceEventCount: number;
    toolCallCount: number;
    evidenceCount: number;
    reviewerInputAvailable: boolean;
  };
}

export interface AgentEvaluationPanelQuery extends RunInspectorQuery {
  start?: string;
  end?: string;
  compareStart?: string;
  compareEnd?: string;
}

export interface AgentEvaluationPanelResponse {
  header: {
    runId: string;
    scorecardId?: string | null;
    modelVersionId?: string | null;
    projectId?: string | null;
    agentName?: string | null;
    agentLevel?: string | null;
    scenario?: string | null;
    modelName?: string | null;
    environment?: string | null;
    status?: string | null;
    verdict?: string | null;
    startedAt?: string | null;
    calculatedAt?: string | null;
    durationMs?: number | null;
    totalScore?: number | null;
    adjustedScore?: number | null;
    confidence?: number | null;
  };
  context: {
    periodStart?: string | null;
    periodEnd?: string | null;
    compareStart?: string | null;
    compareEnd?: string | null;
    selectedSignalCode?: string | null;
    selectedMetricCode?: string | null;
    includeTracePayload: boolean;
    baselineFound: boolean;
    dataQualityStatus?: string | null;
    dataQualityWarnings: string[];
  };
  agentCatalog: Array<{
    level: string;
    title: string;
    total: number;
    agents: Array<{
      name: string;
      description?: string | null;
      implementationClass?: string | null;
      level?: string | null;
      categoryCode?: string | null;
      categoryLabel?: string | null;
      tags: string[];
      promptTemplateName?: string | null;
      lastRunId?: string | null;
      lastRunAt?: string | null;
      selected: boolean;
    }>;
  }>;
  kpis: Array<{
    key: string;
    title: string;
    value?: number | null;
    formattedValue?: string | null;
    unit?: string | null;
    delta?: number | null;
    deltaUnit?: string | null;
    deltaDirection?: string | null;
    severity?: string | null;
    statusLabel?: string | null;
    source?: string | null;
  }>;
  secondaryMetrics: Array<{
    key: string;
    label: string;
    value?: string | null;
    unit?: string | null;
    severity?: string | null;
    source?: string | null;
  }>;
  baselineComparison: Array<{
    metricKey: string;
    label: string;
    baselineValue?: number | null;
    currentValue?: number | null;
    absoluteDelta?: number | null;
    percentDelta?: number | null;
    deltaDirection?: string | null;
    severity?: string | null;
    source?: string | null;
  }>;
  metricProfile: {
    axes: Array<{
      key: string;
      label: string;
      value?: number | null;
      baselineValue?: number | null;
      severity?: string | null;
    }>;
    baselineAxes: Array<{
      key: string;
      label: string;
      value?: number | null;
      baselineValue?: number | null;
      severity?: string | null;
    }>;
  };
  trends: {
    series: Array<{
      key: string;
      label: string;
      unit?: string | null;
      severity?: string | null;
      points: Array<{
        timestamp?: string | null;
        value?: number | null;
      }>;
    }>;
  };
  qualityChecks: Array<{
    code: string;
    name?: string | null;
    source?: string | null;
    severity?: string | null;
    status?: string | null;
    badgeLabel?: string | null;
    description?: string | null;
    signalCode?: string | null;
    metricCode?: string | null;
    actualValue?: unknown;
    expectedValue?: unknown;
    scoreImpact?: number | null;
    blocking: boolean;
  }>;
  trace: {
    summary: {
      eventCount: number;
      toolCallCount: number;
      durationMs?: number | null;
      status?: string | null;
    };
    timeline: Array<{
      id?: string | null;
      parentId?: string | null;
      type?: string | null;
      name?: string | null;
      status?: string | null;
      startedAt?: string | null;
      completedAt?: string | null;
      offsetMs?: number | null;
      durationMs?: number | null;
      payload?: Record<string, unknown> | null;
    }>;
    toolCalls: Array<{
      id?: string | null;
      name?: string | null;
      status?: string | null;
      startedAt?: string | null;
      offsetMs?: number | null;
      durationMs?: number | null;
      inputSummary?: string | null;
      outputSummary?: string | null;
      errorMessage?: string | null;
      payload?: Record<string, unknown> | null;
    }>;
  };
  dataTabs: {
    input: Record<string, unknown>;
    output: Record<string, unknown>;
    rawSignals: RunInspectorSignalValue[];
    derivedSignals: RunInspectorSignalValue[];
    metricsImpact: RunInspectorMetricImpact[];
    extractedSignals: RunInspectorExtractedSignal[];
    selectedContext?: RunInspectorSelectedContext | null;
  };
  artifacts: RunLineageArtifact[];
  runHistory: Array<{
    runId: string;
    status?: string | null;
    verdict?: string | null;
    startedAt?: string | null;
    durationMs?: number | null;
    costUsd?: number | null;
    totalTokens?: number | null;
    totalScore?: number | null;
    scoreDelta?: number | null;
    modelName?: string | null;
  }>;
  failedAssertions: Array<{
    code: string;
    title: string;
    source?: string | null;
    severity?: string | null;
    status?: string | null;
    expectedValue?: unknown;
    actualValue?: unknown;
    scenarioCode?: string | null;
    metricCode?: string | null;
    signalCode?: string | null;
  }>;
  scenarioCoverage: {
    total: number;
    passed: number;
    warning: number;
    failed: number;
    metricColumns: string[];
    rows: Array<{
      scenarioId?: string | null;
      scenarioCode?: string | null;
      title?: string | null;
      status?: string | null;
      score?: number | null;
      verdict?: string | null;
      riskLevel?: string | null;
      escalationRequired: boolean;
      cells: Array<{
        metricKey: string;
        status?: string | null;
        value?: number | null;
        label?: string | null;
      }>;
    }>;
  };
  recommendations: Array<{
    code?: string | null;
    title: string;
    description?: string | null;
    priority?: string | null;
    status?: string | null;
    metricCode?: string | null;
    signalCode?: string | null;
    expectedImpact?: number | null;
    sourceId?: string | null;
  }>;
  relatedEntities: {
    requirements: Array<{ id: string; label: string; type?: string | null; status?: string | null; relation?: string | null; uri?: string | null }>;
    testCases: Array<{ id: string; label: string; type?: string | null; status?: string | null; relation?: string | null; uri?: string | null }>;
    documents: Array<{ id: string; label: string; type?: string | null; status?: string | null; relation?: string | null; uri?: string | null }>;
    tools: Array<{ id: string; label: string; type?: string | null; status?: string | null; relation?: string | null; uri?: string | null }>;
    childAgents: Array<{ id: string; label: string; type?: string | null; status?: string | null; relation?: string | null; uri?: string | null }>;
  };
  verdictRail: {
    verdict?: string | null;
    status?: string | null;
    score?: number | null;
    maxScore?: number | null;
    title: string;
    message?: string | null;
    canApproveBaseline: boolean;
    regressionRisk: {
      value?: number | null;
      status?: string | null;
      label?: string | null;
      formula?: string | null;
      blockers: string[];
    };
    blockers: string[];
    weightedScores: Array<{
      key: string;
      label: string;
      value?: number | null;
      weightPercent?: number | null;
      severity?: string | null;
    }>;
  };
  pageMeta: {
    generatedAt?: string | null;
    kpiCount: number;
    checkCount: number;
    failedAssertionCount: number;
    artifactCount: number;
    runHistoryCount: number;
  };
}

export interface FailureDiagnosticsQuery extends RunInspectorQuery {
  selectedStepCode?: string;
}

export interface FailureDiagnosticsHeader {
  runId: string;
  displayRunId?: string | null;
  projectId?: string | null;
  scorecardId?: string | null;
  modelVersionId?: string | null;
  status?: string | null;
  verdict?: string | null;
  agentName?: string | null;
  agentLevel?: string | null;
  scenario?: string | null;
  modelName?: string | null;
  environment?: string | null;
  startedAt?: string | null;
  durationMs?: number | null;
  triggeredBy?: string | null;
  commitSha?: string | null;
  commitUrl?: string | null;
}

export interface FailureDiagnosticsResponse {
  header: FailureDiagnosticsHeader;
  navigation: {
    inspectorPath?: string | null;
    reviewDetailsPath?: string | null;
    evaluationPanelPath?: string | null;
    lineagePath?: string | null;
    supportQualityPath?: string | null;
  };
  testCase: {
    scenarioId?: string | null;
    testCaseId?: string | null;
    title?: string | null;
    description?: string | null;
    packageCode?: string | null;
    packageName?: string | null;
    userInput?: string | null;
    inputPayload?: Record<string, unknown> | null;
    expectedOutcome?: Record<string, unknown> | null;
    riskTags: string[];
  };
  resultSummary: {
    stepsExecuted: number;
    stepsTotal: number;
    assertionsPassed: number;
    assertionsFailed: number;
    assertionsTotal: number;
    scorePercent?: number | null;
    severity?: string | null;
    severityLabel?: string | null;
    verdict?: string | null;
  };
  failureReason: {
    title?: string | null;
    summary?: string | null;
    category?: string | null;
    source?: string | null;
    metricCode?: string | null;
    signalCode?: string | null;
    assertionCode?: string | null;
  };
  status: {
    status?: string | null;
    firstFailure?: string | null;
    failedAssertions: string[];
    badgeTone?: string | null;
  };
  failedStep: {
    stepCode?: string | null;
    stepTitle?: string | null;
    status?: string | null;
    userInput?: string | null;
    expected?: FailureDiagnosticsTextBlock | null;
    actual?: FailureDiagnosticsTextBlock | null;
    assertion?: FailureDiagnosticsAssertion | null;
    diff?: FailureDiagnosticsDiff | null;
    traceRefs: FailureDiagnosticsTraceRef[];
  };
  rootCause: {
    likelyRootCause?: string | null;
    confidence?: string | null;
    contributingFactors: FailureDiagnosticsRootCauseFactor[];
    recommendations: FailureDiagnosticsRecommendation[];
    retrievedDocuments: FailureDiagnosticsRetrievedDocument[];
  };
  logsTrace: {
    lines: FailureDiagnosticsLogLine[];
    total: number;
    truncated: boolean;
  };
  stackTrace: {
    errorType?: string | null;
    message?: string | null;
    frames: string[];
    traceEventId?: string | null;
    available: boolean;
  };
  relatedFailures: FailureDiagnosticsRelatedFailure[];
  retryOptions: {
    retryFrom: FailureDiagnosticsOption[];
    retryMode: FailureDiagnosticsOption[];
    defaults?: {
      retryFrom?: string | null;
      retryMode?: string | null;
    } | null;
    canRetry: boolean;
    disabledReason?: string | null;
  };
  pageMeta: {
    generatedAt?: string | null;
    includeTracePayload: boolean;
    relatedFailureCount: number;
    logLineCount: number;
    stackTraceAvailable: boolean;
    warnings: string[];
  };
}

export interface FailureDiagnosticsTextBlock {
  title?: string | null;
  text?: string | null;
  tone?: string | null;
  payload?: Record<string, unknown> | null;
}

export interface FailureDiagnosticsAssertion {
  code?: string | null;
  title?: string | null;
  status?: string | null;
  severity?: string | null;
  expected?: string | null;
  actual?: string | null;
  metricCode?: string | null;
  signalCode?: string | null;
}

export interface FailureDiagnosticsDiff {
  chunks: Array<{
    type: 'equal' | 'removed' | 'added' | 'changed' | string;
    text: string;
    oldStart: number;
    oldLines: number;
    newStart: number;
    newLines: number;
  }>;
  expectedText?: string | null;
  actualText?: string | null;
  mode?: string | null;
}

export interface FailureDiagnosticsTraceRef {
  traceEventId?: string | null;
  eventType?: string | null;
  name?: string | null;
  status?: string | null;
  offsetMs?: number | null;
}

export interface FailureDiagnosticsRootCauseFactor {
  code?: string | null;
  label?: string | null;
  evidence?: string | null;
  severity?: string | null;
  traceEventId?: string | null;
}

export interface FailureDiagnosticsRecommendation {
  code?: string | null;
  title?: string | null;
  description?: string | null;
  priority?: string | null;
  metricCode?: string | null;
  signalCode?: string | null;
  expectedImpact?: number | null;
}

export interface FailureDiagnosticsRetrievedDocument {
  documentId?: string | null;
  title?: string | null;
  version?: string | null;
  status?: string | null;
  similarityScore?: number | null;
  reranked?: boolean | null;
  traceEventId?: string | null;
}

export interface FailureDiagnosticsLogLine {
  timestamp?: string | null;
  offsetMs?: number | null;
  level?: string | null;
  message?: string | null;
  status?: string | null;
  eventType?: string | null;
  traceEventId?: string | null;
}

export interface FailureDiagnosticsRelatedFailure {
  runId: string;
  displayRunId?: string | null;
  testCaseId?: string | null;
  testCaseTitle?: string | null;
  failedStep?: string | null;
  failureReason?: string | null;
  date?: string | null;
  environment?: string | null;
  status?: string | null;
  diagnosticsPath?: string | null;
}

export interface FailureDiagnosticsOption {
  value: string;
  label: string;
  description?: string | null;
  disabled: boolean;
}

export interface FailureDiagnosticsRetryRequest {
  retryFrom: 'failed_scenario' | 'entire_run' | string;
  mode: 'same_configuration' | 'latest_model_version' | 'latest_scenario_definition' | string;
  createdBy?: string;
}

export interface FailureDiagnosticsRetryResponse {
  runId: string;
  status?: string | null;
  scorecardId?: string | null;
  diagnosticsPath?: string | null;
}

export interface SecurityComplianceDashboardQuery {
  projectId?: string;
  modelVersionId?: string;
  start?: string;
  end?: string;
  compareStart?: string;
  compareEnd?: string;
  environment?: string;
  agentLevel?: string;
  agentName?: string;
  limit?: number;
}

export interface SecurityComplianceDashboardResponse {
  headerMeta: {
    generatedAt?: string | null;
    projectId?: string | null;
    modelVersionId?: string | null;
    periodStart?: string | null;
    periodEnd?: string | null;
    compareStart?: string | null;
    compareEnd?: string | null;
    environment?: string | null;
    agentLevel?: string | null;
    agentName?: string | null;
    dataFreshness?: string | null;
  };
  kpis: SecurityComplianceKpi[];
  trendSeries: SecurityComplianceTrendSeries[];
  frameworkScores: SecurityComplianceFrameworkScore[];
  policyMatrix: SecurityCompliancePolicyMatrix;
  activeBlockers: SecurityComplianceBlocker[];
  failedControls: SecurityComplianceFailedControl[];
  checkStatus: SecurityComplianceCheckStatus;
  recommendations: SecurityComplianceRecommendation[];
  auditEvidence: SecurityComplianceAuditEvidence[];
  dataQuality: {
    status: string;
    warnings: string[];
    missingMetrics: string[];
    details?: Record<string, unknown> | null;
  };
}

export interface SecurityComplianceKpi {
  key: string;
  title: string;
  value?: number | null;
  formattedValue?: string | null;
  unit?: string | null;
  delta?: number | null;
  formattedDelta?: string | null;
  deltaDirection?: string | null;
  severity?: string | null;
  status?: string | null;
  sourceMetricCode?: string | null;
  details?: string | null;
  drillDownPath?: string | null;
}

export interface SecurityComplianceTrendSeries {
  key: string;
  title: string;
  unit?: string | null;
  sourceMetricCode?: string | null;
  points: Array<{
    timestamp?: string | null;
    value?: number | null;
    formattedValue?: string | null;
    status?: string | null;
  }>;
}

export interface SecurityComplianceFrameworkScore {
  code: string;
  name: string;
  score?: number | null;
  formattedScore?: string | null;
  status?: string | null;
  passedControls: number;
  totalControls: number;
  topGaps: string[];
}

export interface SecurityCompliancePolicyMatrix {
  agentTypes: Array<{
    code: string;
    name: string;
    sortOrder: number;
  }>;
  rows: Array<{
    controlCode: string;
    policyName: string;
    frameworkCode?: string | null;
    frameworkName?: string | null;
    severity?: string | null;
    applicability?: string | null;
    cells: Array<{
      agentTypeCode: string;
      status: string;
      statusLabel?: string | null;
      applicability?: string | null;
      evidenceCount: number;
      drillDownPath?: string | null;
    }>;
  }>;
}

export interface SecurityComplianceBlocker {
  id: string;
  title: string;
  description?: string | null;
  severity?: string | null;
  source?: string | null;
  agentName?: string | null;
  agentLevel?: string | null;
  metricCode?: string | null;
  controlCode?: string | null;
  detectedAt?: string | null;
  ageLabel?: string | null;
  drillDownPath?: string | null;
}

export interface SecurityComplianceFailedControl {
  controlCode: string;
  name: string;
  frameworkCode?: string | null;
  severity?: string | null;
  status?: string | null;
  score?: number | null;
  formattedScore?: string | null;
  affectedAgents: number;
  drillDownPath?: string | null;
}

export interface SecurityComplianceCheckStatus {
  total: number;
  completed: number;
  inProgress: number;
  pendingAction: number;
  overdue: number;
  segments: Array<{
    key: string;
    label: string;
    count: number;
    percent: number;
    color?: string | null;
  }>;
}

export interface SecurityComplianceRecommendation {
  id?: string | null;
  title: string;
  description?: string | null;
  priority?: string | null;
  status?: string | null;
  agentName?: string | null;
  metricCode?: string | null;
  controlCode?: string | null;
  drillDownPath?: string | null;
}

export interface SecurityComplianceAuditEvidence {
  id?: string | null;
  evidenceId?: string | null;
  controlCode?: string | null;
  controlName?: string | null;
  frameworkCode?: string | null;
  source?: string | null;
  period?: string | null;
  collectedAt?: string | null;
  verified: boolean;
  status?: string | null;
  uri?: string | null;
  drillDownPath?: string | null;
}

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

export interface SignalContractQuery {
  query?: string;
  sourceId?: string;
  status?: string;
  validationStatus?: string;
  showDeprecated?: boolean;
  offset?: number;
  limit?: number;
  sort?: string;
}

export interface SignalContractSourceDto {
  id: string;
  code?: string | null;
  name?: string | null;
  sourceType?: string | null;
  owner?: string | null;
  schemaVersion?: string | null;
}

export interface SignalContractSourceFacetDto {
  id: string;
  code: string;
  name?: string | null;
  sourceType?: string | null;
  contractCount: number;
}

export interface SignalContractSummaryDto {
  id: string;
  code: string;
  displayName?: string | null;
  description?: string | null;
  status?: string | null;
  domain?: string | null;
  currentVersionId?: string | null;
  version?: string | null;
  lifecycleStatus?: string | null;
  fieldCount: number;
  requiredFieldCount: number;
  compatibleMetricCount: number;
  breakingChangeCount: number;
  compatibilityStatus?: string | null;
  validationStatus?: string | null;
  source?: SignalContractSourceDto | null;
  owner?: string | null;
  changedBy?: string | null;
  updatedAt?: string | null;
}

export interface SignalContractVersionDto {
  id: string;
  version: string;
  versionOrder: number;
  lifecycleStatus?: string | null;
  compatibilityStatus?: string | null;
  validationStatus?: string | null;
  fieldCount: number;
  requiredCount: number;
  breakingChangeCount: number;
  previousVersionId?: string | null;
  changeSummary?: Record<string, unknown> | null;
  publishedAt?: string | null;
  updatedAt?: string | null;
}

export interface SignalContractFieldDto {
  id: string;
  versionId: string;
  fieldPath: string;
  fieldName?: string | null;
  parentPath?: string | null;
  jsonType: string;
  format?: string | null;
  required: boolean;
  nullable: boolean;
  enumValues: string[];
  description?: string | null;
  sourceSignalId?: string | null;
  sourceSignalCode?: string | null;
  sortOrder: number;
}

export interface SignalContractConsumerDto {
  id: string;
  consumerType: string;
  consumerId?: string | null;
  consumerCode: string;
  consumerName?: string | null;
  relationRole?: string | null;
  impactLevel?: string | null;
  requiresUpdate: boolean;
  details?: Record<string, unknown> | null;
}

export interface SignalContractValidationResultDto {
  id: string;
  severity: string;
  fieldPath?: string | null;
  message: string;
  expectedValue?: unknown;
  actualValue?: unknown;
  sampleRef?: string | null;
}

export interface SignalContractValidationRunDto {
  id: string;
  runScope?: string | null;
  status: string;
  errorCount: number;
  warningCount: number;
  sampleSize: number;
  completedAt?: string | null;
  context?: Record<string, unknown> | null;
  results: SignalContractValidationResultDto[];
}

export interface SignalContractFieldChangeDto {
  fieldPath: string;
  changeType: 'added' | 'changed' | 'removed' | string;
  fromType?: string | null;
  toType?: string | null;
  fromRequired?: boolean | null;
  toRequired?: boolean | null;
  compatibility?: string | null;
  breaking: boolean;
  description?: string | null;
}

export interface SignalContractDiffSummaryDto {
  added: number;
  changed: number;
  removed: number;
  compatible: number;
  warnings: number;
  breaking: number;
}

export interface SignalContractImpactBucketDto {
  total: number;
  requireUpdate: number;
  compatible: number;
}

export interface SignalContractImpactDto {
  totalConsumers: number;
  metrics: SignalContractImpactBucketDto;
  profiles: SignalContractImpactBucketDto;
  checks: SignalContractImpactBucketDto;
  impactedConsumers: SignalContractConsumerDto[];
}

export interface SignalContractCompareResponse {
  fromVersion?: SignalContractVersionDto | null;
  toVersion?: SignalContractVersionDto | null;
  summary: SignalContractDiffSummaryDto;
  changes: SignalContractFieldChangeDto[];
  impact: SignalContractImpactDto;
}

export interface SignalContractDetailResponse {
  contract: SignalContractSummaryDto;
  fields: SignalContractFieldDto[];
  jsonSchema: Record<string, unknown>;
  latestValidation?: SignalContractValidationRunDto | null;
  consumers: SignalContractConsumerDto[];
  impact: SignalContractImpactDto;
  versions: SignalContractVersionDto[];
  compare?: SignalContractCompareResponse | null;
}

export interface SignalContractResponse {
  items: SignalContractSummaryDto[];
  sources: SignalContractSourceFacetDto[];
  counts: {
    all: number;
    current: number;
    deprecated: number;
    withWarnings: number;
    withErrors: number;
  };
  facets: {
    statuses: Array<{ value: string; count: number }>;
    sources: Array<{ value: string; count: number }>;
    domains: Array<{ value: string; count: number }>;
    owners: Array<{ value: string; count: number }>;
    validationStatuses: Array<{ value: string; count: number }>;
  };
  pageMeta: {
    offset: number;
    limit: number;
    returned: number;
    total: number;
    hasMore: boolean;
  };
}

export interface SignalContractValidationPayload {
  payload?: Record<string, unknown>;
  context?: Record<string, unknown>;
  createdBy?: string;
}

export type RunMonitoringTone = 'neutral' | 'success' | 'info' | 'warning' | 'danger' | string;

export interface RunMonitoringQuery {
  modelVersionId?: string;
  projectId?: string;
}

export interface RunMonitoringRecentRunsQuery {
  projectId?: string;
  limit?: number;
}

export interface RunMonitoringRecentRun {
  runId: string;
  title: string;
  agentName?: string | null;
  modelName?: string | null;
  status: string;
  statusLabel: string;
  tone: RunMonitoringTone;
  active: boolean;
  startedAt?: string | null;
  durationMs?: number | null;
  verdict?: string | null;
  costUsd?: number | null;
  totalTokens?: number | null;
  monitoringPath?: string | null;
}

export interface RunMonitoringRecentRunsResponse {
  runs: RunMonitoringRecentRun[];
  generatedAt?: string | null;
  emptyReason?: string | null;
}

export interface RunMonitoringHeader {
  runId: string;
  title: string;
  status: string;
  statusLabel: string;
  tone: RunMonitoringTone;
  active: boolean;
  startedAt?: string | null;
  updatedAt?: string | null;
  refreshIntervalSeconds?: number | null;
  stale: boolean;
}

export interface RunMonitoringMetaItem {
  key: string;
  label: string;
  value: string;
  secondary?: string | null;
  tone: RunMonitoringTone;
}

export interface RunMonitoringEventItem {
  id: string;
  timestamp?: string | null;
  timeLabel: string;
  severity: string;
  category?: string | null;
  title: string;
  details: string[];
  icon: string;
  tone: RunMonitoringTone;
}

export interface RunMonitoringTimelineSegment {
  id: string;
  stepId: string;
  startedAt?: string | null;
  finishedAt?: string | null;
  tone: RunMonitoringTone;
  progressPercent?: number | null;
}

export interface RunMonitoringTimelineTick {
  timestamp?: string | null;
  label: string;
}

export interface RunMonitoringCounter {
  key: string;
  label: string;
  value: string;
  tone: RunMonitoringTone;
}

export interface RunMonitoringStepDetail {
  label: string;
  value: string;
  tone: RunMonitoringTone;
}

export interface RunMonitoringPipelineStep {
  id: string;
  order: number;
  title: string;
  description?: string | null;
  status: string;
  statusLabel: string;
  tone: RunMonitoringTone;
  details?: RunMonitoringStepDetail[];
  progressPercent?: number | null;
  startedAt?: string | null;
  finishedAt?: string | null;
  durationMs?: number | null;
  counters: RunMonitoringCounter[];
  active: boolean;
  blocked: boolean;
}

export interface RunMonitoringPipelineEdge {
  id: string;
  sourceStepId: string;
  targetStepId: string;
  tone: RunMonitoringTone;
}

export interface RunMonitoringTimeline {
  segments: RunMonitoringTimelineSegment[];
  ticks: RunMonitoringTimelineTick[];
  cursorTime?: string | null;
  steps: RunMonitoringPipelineStep[];
  edges: RunMonitoringPipelineEdge[];
  activeView: 'timeline' | 'dag' | string;
  overallProgressPercent?: number | null;
}

export interface RunMonitoringCurrentTask {
  stepId?: string | null;
  title?: string | null;
  description?: string | null;
  progressPercent?: number | null;
  processedItems?: number | null;
  totalItems?: number | null;
  estimatedRemainingMs?: number | null;
  visible: boolean;
}

export interface RunMonitoringMetricTile {
  key: string;
  title: string;
  value: string;
  unit?: string | null;
  delta?: string | null;
  deltaLabel?: string | null;
  tone: RunMonitoringTone;
  description?: string | null;
  sourceLabel?: string | null;
  sourceObservedAt?: string | null;
  missingReason?: string | null;
  directionLabel?: string | null;
  sparkline: number[];
}

export interface RunMonitoringBaselineComparison {
  title: string;
  value: string;
  label: string;
  delta?: string | null;
  tone: RunMonitoringTone;
  sparkline: number[];
  footer?: string | null;
  explanation?: string | null;
}

export interface RunMonitoringRunComparison {
  key: string;
  label: string;
  currentValue?: string | null;
  baselineValue?: string | null;
  delta?: string | null;
  tone: RunMonitoringTone;
  sourceLabel?: string | null;
}

export interface RunMonitoringDiagnosticItem {
  key: string;
  label: string;
  value: string;
  tone: RunMonitoringTone;
  sourceLabel?: string | null;
}

export interface RunMonitoringDiagnostics {
  status: string;
  title: string;
  summary: string;
  tone: RunMonitoringTone;
  findings: RunMonitoringDiagnosticItem[];
  recommendedActions: string[];
}

export interface RunMonitoringPipelineComparisonItem {
  key: string;
  label: string;
  plannedStatus?: string | null;
  actualStatus?: string | null;
  deltaLabel?: string | null;
  tone: RunMonitoringTone;
}

export interface RunMonitoringPipelineComparison {
  plannedSteps: number;
  observedSteps: number;
  completedSteps: number;
  activeSteps: number;
  blockedSteps: number;
  missingSteps: number;
  unexpectedSteps: number;
  completenessPercent: number;
  tone: RunMonitoringTone;
  items: RunMonitoringPipelineComparisonItem[];
}

export interface RunMonitoringMetricRail {
  tiles: RunMonitoringMetricTile[];
  baselineComparison: RunMonitoringBaselineComparison;
  blockers: string[];
}

export interface RunMonitoringActionButton {
  key: string;
  label: string;
  icon: string;
  visible: boolean;
  enabled: boolean;
  disabledReason?: string | null;
  tone: RunMonitoringTone;
  requiresComment?: boolean;
  confirmationLabel?: string | null;
}

export interface RunMonitoringActionPanel {
  pause: RunMonitoringActionButton;
  resume?: RunMonitoringActionButton | null;
  cancel?: RunMonitoringActionButton | null;
  retry: RunMonitoringActionButton;
  approve: RunMonitoringActionButton;
  reject: RunMonitoringActionButton;
  scenarioDraft?: RunMonitoringActionButton | null;
  artifacts: RunMonitoringActionButton;
}

export interface RunMonitoringArtifactLink {
  id: string;
  name: string;
  artifactType?: string | null;
  uri?: string | null;
  source?: string | null;
  createdAt?: string | null;
}

export interface RunMonitoringDecisionHistoryItem {
  decision: string;
  decisionLabel: string;
  reviewerId?: string | null;
  reviewedAt?: string | null;
  comment?: string | null;
  score?: number | null;
  tone: RunMonitoringTone;
}

export interface RunMonitoringPageState {
  generatedAt?: string | null;
  terminal: boolean;
  streamRecommended: boolean;
  freshnessSeconds?: number | null;
  streamMode?: string | null;
  emptyReason?: string | null;
  warnings: string[];
}

export interface RunMonitoringResponse {
  header: RunMonitoringHeader;
  metadata: RunMonitoringMetaItem[];
  eventLog: RunMonitoringEventItem[];
  timeline: RunMonitoringTimeline;
  currentTask: RunMonitoringCurrentTask;
  metricRail: RunMonitoringMetricRail;
  actions: RunMonitoringActionPanel;
  artifacts: RunMonitoringArtifactLink[];
  decisionHistory?: RunMonitoringDecisionHistoryItem[];
  runComparison?: RunMonitoringRunComparison[];
  diagnostics?: RunMonitoringDiagnostics | null;
  pipelineComparison?: RunMonitoringPipelineComparison | null;
  pageState: RunMonitoringPageState;
}

export interface RunMonitoringDecisionRequest {
  projectId?: string;
  decision: 'accepted' | 'rejected' | 'needs_changes' | 'overridden' | string;
  comment?: string;
  score?: number;
  reviewerId?: string;
  reviewedAt?: string;
  qualityStatus?: string;
  usedMetricCodes?: string[];
  provenance?: Record<string, unknown>;
  createdBy?: string;
}

export interface RunMonitoringDecisionResponse {
  runId: string;
  decision: string;
  score?: number | null;
  reviewerId?: string | null;
  reviewedAt?: string | null;
  qualityStatus?: string | null;
  recordedSignals: string[];
  recordedAt?: string | null;
  status: string;
}

export interface RunMonitoringActionRequest {
  projectId?: string;
  action: 'pause' | 'resume' | 'cancel' | 'retry' | 'approve' | 'reject' | string;
  comment?: string;
  actorId?: string;
  provenance?: Record<string, unknown>;
  createdBy?: string;
}

export interface RunMonitoringActionResponse {
  runId: string;
  action: string;
  status: string;
  statusLabel: string;
  message?: string | null;
  recordedAt?: string | null;
}

export interface RunToScenarioDraftRequest {
  projectId?: string;
  packageCode?: string;
  name?: string;
  goal?: string;
  checkType?: string;
  qualityThreshold?: number;
  promptVersionId?: string;
  modelId?: string;
  requireHumanApproval?: boolean;
  compareWithBaseline?: boolean;
  baselineId?: string;
  labels?: Record<string, unknown>;
  createdBy?: string;
}

export interface RunToScenarioDraftResponse {
  sourceRunId: string;
  scorecardId?: string | null;
  draft: {
    draftId: string;
    status?: string | null;
    validation?: {
      valid: boolean;
      errors?: Array<{ field: string; message: string }>;
      warnings?: string[];
    } | null;
  };
  sourceRun?: Record<string, unknown> | null;
  failedMetrics: Array<{
    code: string;
    status?: string | null;
    score?: number | null;
    hardGate: boolean;
    reason?: string | null;
  }>;
  traceEventCount: number;
  promotionContext: Record<string, unknown>;
  createdAt?: string | null;
}

export interface CitationAuditQuery {
  projectId?: string;
  agentName?: string;
  modelVersionId?: string;
  environment?: string;
  scenarioPackageCode?: string;
  status?: string;
  reviewerId?: string;
  start?: string;
  end?: string;
  selectedClaimId?: string;
  query?: string;
  offset?: number;
  limit?: number;
  sort?: string;
}

export interface CitationAuditFilterOption {
  value: string;
  label: string;
  count: number;
}

export interface CitationAuditScenarioTab {
  code: string;
  label: string;
  answerCount: number;
  claimCount: number;
  status?: string | null;
  active: boolean;
  iconKey?: string | null;
}

export interface CitationAuditKpi {
  code: string;
  label: string;
  value?: number | null;
  unit?: string | null;
  delta?: number | null;
  deltaLabel?: string | null;
  direction?: string | null;
  quality?: string | null;
  tooltip?: string | null;
}

export interface CitationAuditClaimRow {
  index: number;
  linkId?: string | null;
  runId?: string | null;
  claimText: string;
  sourceDocument?: string | null;
  sourceType?: string | null;
  sourcePage?: string | null;
  citationSpan?: string | null;
  citationCoverage?: number | null;
  supportStrength?: string | null;
  conflictRisk?: string | null;
  freshnessLabel?: string | null;
  freshnessDays?: number | null;
  reviewerDecision?: string | null;
  decisionReason?: string | null;
  confidencePercent?: number | null;
  hallucinationRiskPercent?: number | null;
  riskLevel?: string | null;
  suggestedAction?: string | null;
  selected: boolean;
  tone?: string | null;
}

export interface CitationAuditSourceDiagnostic {
  sourcePath?: string | null;
  authorityLevel?: string | null;
  version?: string | null;
  freshnessStatus?: string | null;
  conflictReason?: string | null;
}

export interface CitationAuditCitationFragment {
  documentTitle?: string | null;
  documentType?: string | null;
  page?: string | null;
  section?: string | null;
  text?: string | null;
  coveragePercent?: number | null;
  sourceRole?: string | null;
  sourceUri?: string | null;
  documentDate?: string | null;
  diagnostics?: CitationAuditSourceDiagnostic | null;
  highlightTerms: string[];
  primary: boolean;
}

export interface CitationAuditRelatedDocument {
  title?: string | null;
  documentType?: string | null;
  page?: string | null;
  date?: string | null;
  relevance?: number | null;
  authorityLevel?: string | null;
  version?: string | null;
  conflictRisk?: string | null;
  sourceUri?: string | null;
}

export interface CitationAuditUnsupportedPart {
  text: string;
  reason?: string | null;
  severity?: string | null;
  suggestedAction?: string | null;
}

export interface CitationAuditQualityImpact {
  coverageContribution?: number | null;
  supportContribution?: number | null;
  conflictContribution?: number | null;
  freshnessContribution?: number | null;
  totalContribution?: number | null;
}

export interface CitationAuditClaimAssessment {
  decisionCode?: string | null;
  decisionLabel?: string | null;
  confidencePercent?: number | null;
  hallucinationRiskPercent?: number | null;
  riskLevel?: string | null;
  coverageReason?: string | null;
  supportReason?: string | null;
  conflictReason?: string | null;
  freshnessReason?: string | null;
  suggestedAction?: string | null;
  gateStatus?: string | null;
}

export interface CitationAuditReviewerQuickAction {
  code: string;
  label: string;
  relationStatus?: string | null;
  verified?: boolean | null;
  reasonTemplate?: string | null;
}

export interface CitationAuditReviewer {
  decision?: string | null;
  reviewerId?: string | null;
  reviewerName?: string | null;
  reviewedAt?: string | null;
  note?: string | null;
  reason?: string | null;
  history: Array<{
    decision?: string | null;
    reviewerId?: string | null;
    reviewedAt?: string | null;
    note?: string | null;
    reason?: string | null;
  }>;
}

export interface CitationAuditProblemBucket {
  code: string;
  label: string;
  count: number;
  tone?: string | null;
}

export interface CitationAuditResponse {
  header: {
    title: string;
    subtitle?: string | null;
    periodLabel?: string | null;
    updatedAt?: string | null;
    dataFreshnessStatus?: string | null;
    totalAnswers: number;
    totalClaims: number;
    modelName?: string | null;
    environment?: string | null;
  };
  filters: {
    answerOptions: CitationAuditFilterOption[];
    statusOptions: CitationAuditFilterOption[];
    reviewerOptions: CitationAuditFilterOption[];
    environmentOptions: CitationAuditFilterOption[];
    modelOptions: CitationAuditFilterOption[];
    selected: CitationAuditQuery;
  };
  scenarioTabs: CitationAuditScenarioTab[];
  kpis: CitationAuditKpi[];
  claimTable: {
    columns: Array<{ key: string; label: string; width?: string | null }>;
    rows: CitationAuditClaimRow[];
    pagination: {
      offset: number;
      limit: number;
      returned: number;
      total: number;
      hasMore: boolean;
    };
    legend: Array<{ code: string; label: string; tone?: string | null }>;
  };
  selectedClaim?: {
    positionLabel?: string | null;
    claim?: CitationAuditClaimRow | null;
    answerFragment?: string | null;
    primaryCitation?: CitationAuditCitationFragment | null;
    additionalSources: CitationAuditCitationFragment[];
    relatedDocuments: CitationAuditRelatedDocument[];
    unsupportedParts: CitationAuditUnsupportedPart[];
    qualityImpact?: CitationAuditQualityImpact | null;
    reviewer?: CitationAuditReviewer | null;
    assessment?: CitationAuditClaimAssessment | null;
    quickActions: CitationAuditReviewerQuickAction[];
    conflictSources: CitationAuditCitationFragment[];
  } | null;
  scoreSummary: {
    score?: number | null;
    label?: string | null;
    quality?: string | null;
    maxScore?: number | null;
    qualityGateStatus?: string | null;
    qualityGateReason?: string | null;
    contributions: Array<{
      code: string;
      label: string;
      value?: number | null;
      unit?: string | null;
      tone?: string | null;
    }>;
  };
  pageMeta: {
    generatedAt?: string | null;
    selectedClaimId?: string | null;
    supportedCount: number;
    partialCount: number;
    unsupportedCount: number;
    contradictedCount: number;
    unverifiedCount: number;
    problemCount: number;
    waitingReviewCount: number;
    staleSourceCount: number;
    warnings: string[];
    topProblemSources: CitationAuditProblemBucket[];
    debug?: Record<string, unknown> | null;
  };
}
