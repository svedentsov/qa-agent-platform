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
