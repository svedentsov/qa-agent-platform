export interface ScenarioCoverageMatrixQuery {
  [key: string]: string | number | boolean | undefined;
  projectId?: string;
  modelVersionId?: string;
  periodStart?: string;
  periodEnd?: string;
  environment?: string;
  version?: string;
  agentLevel?: string;
  agentGroup?: string;
  agentName?: string;
  domain?: string;
  checkType?: string;
  tag?: string;
  risk?: string;
  grouping?: string;
  problemOnly?: boolean;
  selectedCellId?: string;
  limit?: number;
}

export interface ScenarioCoverageMatrixResponse {
  header: {
    projectId?: string | null;
    modelVersionId?: string | null;
    periodStart?: string | null;
    periodEnd?: string | null;
    updatedAt?: string | null;
    environment?: string | null;
    version?: string | null;
    title: string;
    subtitle: string;
  };
  summary: {
    totalAgents: number;
    activeAgents: number;
    totalScenarios: number;
    uniqueScenarios: number;
    staleScenarios: number;
    duplicateScenarios: number;
    criticalAgents: number;
    problemRows: number;
    problemCells: number;
    averageCoveragePercent: number;
    coverageGapPercent: number;
    targetCoveragePercent: number;
  };
  filters: {
    environments: string[];
    versions: string[];
    agentLevels: string[];
    agentGroups: string[];
    agents: string[];
    domains: string[];
    checkTypes: string[];
    tags: string[];
    risks: string[];
    groupings: string[];
  };
  kpis: ScenarioCoverageKpiDto[];
  columns: ScenarioCoverageDimensionColumnDto[];
  rows: ScenarioCoverageRowDto[];
  recommendations: ScenarioCoverageRecommendationRailDto;
  insights: ScenarioCoverageBottomInsightsDto;
  selectedCell?: ScenarioCoverageSelectedCellDto | null;
  formula?: ScenarioCoverageFormulaDto | null;
  view: {
    grouping: string;
    problemOnly: boolean;
    visibleDimensions: string[];
    density: string;
  };
}

export interface ScenarioCoverageKpiDto {
  key: string;
  title: string;
  value: string;
  formattedValue: string;
  delta?: number | null;
  deltaLabel?: string | null;
  severity?: string | null;
  meta?: string | null;
  icon?: string | null;
}

export interface ScenarioCoverageDimensionColumnDto {
  key: string;
  label: string;
  description?: string | null;
  targetCoveragePercent: number;
  targetScenarioCount: number;
  weight: number;
  enabled: boolean;
}

export interface ScenarioCoverageRowDto {
  rowId: string;
  parentRowId?: string | null;
  rowType: 'level' | 'group' | 'agent' | string;
  name: string;
  displayName: string;
  agentLevel?: string | null;
  groupName?: string | null;
  depth: number;
  childCount: number;
  active: boolean;
  problem: boolean;
  riskLevel: string;
  totalScenarios: number;
  cells: ScenarioCoverageCellDto[];
  totalCoverage: ScenarioCoverageTotalDto;
}

export interface ScenarioCoverageCellDto {
  cellId: string;
  rowId: string;
  dimensionKey: string;
  coveragePercent: number;
  status: string;
  riskLevel: string;
  scenarioCount: number;
  targetScenarioCount: number;
  freshScenarioCount: number;
  staleScenarioCount: number;
  passedScenarioCount: number;
  failedScenarioCount: number;
  duplicateScenarioCount: number;
  lastRunAt?: string | null;
  gapPercentPoints: number;
  formula?: ScenarioCoverageFormulaBreakdownDto | null;
  dataQuality?: ScenarioCoverageDataQualityDto | null;
  accessibilityLabel?: string | null;
}

export interface ScenarioCoverageTotalDto {
  coveragePercent: number;
  status: string;
  riskLevel: string;
  scenarioCount: number;
  targetScenarioCount: number;
  staleScenarioCount: number;
  failedScenarioCount: number;
  duplicateScenarioCount: number;
}

export interface ScenarioCoverageRecommendationRailDto {
  missingTests: ScenarioCoverageRecommendationItemDto[];
  weakDomains: ScenarioCoverageRecommendationItemDto[];
  duplicateScenarios: ScenarioCoverageRecommendationItemDto[];
  highRiskAgents: ScenarioCoverageRecommendationItemDto[];
  updatedAt?: string | null;
}

export interface ScenarioCoverageRecommendationItemDto {
  id: string;
  title: string;
  description?: string | null;
  severity?: string | null;
  entityType?: string | null;
  entityId?: string | null;
  agentName?: string | null;
  agentLevel?: string | null;
  dimensionKey?: string | null;
  coveragePercent?: number | null;
  impactPercentPoints?: number | null;
  effort?: string | null;
  priorityScore?: number | null;
  priorityLabel?: string | null;
  impactLabel?: string | null;
  count: number;
  actionLabel?: string | null;
  targetPath?: string | null;
}

export interface ScenarioCoverageBottomInsightsDto {
  coverageTrend: Array<{
    date: string;
    averageCoveragePercent: number;
    targetCoveragePercent: number;
    gapPercent: number;
  }>;
  riskDistribution: Array<{
    riskLevel: string;
    count: number;
    percent: number;
    color: string;
  }>;
  levelCoverage: Array<{
    agentLevel: string;
    coveragePercent: number;
    status: string;
    agentCount: number;
  }>;
  runActivity: Array<{
    date: string;
    total: number;
    passed: number;
    failed: number;
    running: number;
  }>;
  environmentStatuses: Array<{
    environment: string;
    status: string;
    runCount: number;
    lastRunAt?: string | null;
  }>;
  freshnessBuckets: Array<{
    key: string;
    label: string;
    count: number;
    percent: number;
    color: string;
  }>;
  dimensionTrends: Array<{
    date: string;
    agentName?: string | null;
    agentLevel?: string | null;
    dimensionKey: string;
    coveragePercent: number;
    scenarioCount: number;
  }>;
  periodComparison?: {
    currentCoveragePercent: number;
    previousCoveragePercent?: number | null;
    deltaPercentPoints?: number | null;
    currentScenarioCount: number;
    previousScenarioCount: number;
    scenarioDelta: number;
    label: string;
    status: string;
  } | null;
}

export interface ScenarioCoverageSelectedCellDto {
  cellId: string;
  rowId: string;
  rowName: string;
  rowType: string;
  agentName?: string | null;
  agentLevel?: string | null;
  dimensionKey: string;
  dimensionLabel: string;
  coveragePercent: number;
  status: string;
  riskLevel: string;
  scenarioCount: number;
  targetScenarioCount: number;
  missingScenarioCount: number;
  formula?: ScenarioCoverageFormulaBreakdownDto | null;
  dataQuality?: ScenarioCoverageDataQualityDto | null;
  scenarios: Array<{
    scenarioId: string;
    sourceType: string;
    code?: string | null;
    name: string;
    domain?: string | null;
    checkType?: string | null;
    dimensions: string[];
    tags: string[];
    riskTags: string[];
    status?: string | null;
    verdict?: string | null;
    score?: number | null;
    riskLevel?: string | null;
    stale: boolean;
    duplicate: boolean;
    runCount: number;
    failedCount: number;
    staleAfterDays: number;
    evidenceSummary?: string | null;
    lastRunAt?: string | null;
    detailsPath?: string | null;
  }>;
  missingScenarioTypes: string[];
  relatedRuns: Array<{
    runId: string;
    agentName?: string | null;
    agentLevel?: string | null;
    status?: string | null;
    startedAt?: string | null;
    inspectorPath?: string | null;
  }>;
  actions: ScenarioCoverageRecommendationItemDto[];
}

export interface ScenarioCoverageFormulaDto {
  targetCoveragePercent: number;
  warningCoveragePercent: number;
  criticalCoveragePercent: number;
  existenceWeight: number;
  freshnessWeight: number;
  passRateWeight: number;
  explanation: string;
}

export interface ScenarioCoverageFormulaBreakdownDto {
  existencePercent: number;
  freshnessPercent: number;
  passRatePercent: number;
  existenceWeight: number;
  freshnessWeight: number;
  passRateWeight: number;
  calculatedCoveragePercent: number;
  explanation: string;
}

export interface ScenarioCoverageDataQualityDto {
  status: string;
  label: string;
  confidencePercent: number;
  signalsCount: number;
  missingSignalsCount: number;
  issues: string[];
}

export interface ScenarioCoverageSavedViewDto {
  id: string;
  owner: string;
  name: string;
  description?: string | null;
  filters: Partial<ScenarioCoverageMatrixQuery> & Record<string, unknown>;
  visibleDimensions: string[];
  density: string;
  colorMode: string;
  shared: boolean;
  createdAt?: string | null;
  updatedAt?: string | null;
}

export interface ScenarioCoverageSavedViewRequest {
  name: string;
  description?: string;
  filters: Partial<ScenarioCoverageMatrixQuery> & Record<string, unknown>;
  visibleDimensions: string[];
  density: string;
  colorMode: string;
  shared?: boolean;
}

export interface ScenarioCoverageRecommendationRequest {
  projectId?: string | null;
  agentName?: string | null;
  priority?: string | null;
  title: string;
  description: string;
  expectedImpact?: Record<string, unknown>;
  status?: string;
  lastComment?: string;
}
