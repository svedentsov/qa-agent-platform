export interface ScenarioLibraryQuery {
  projectId?: string;
  modelVersionId?: string;
  environment?: string;
  query?: string;
  agentLevel?: string;
  agentType?: string;
  domain?: string;
  checkType?: string;
  status?: string;
  owner?: string;
  attentionRequired?: boolean;
  selectedPackageId?: string;
  sort?: string;
  direction?: 'asc' | 'desc' | string;
  page?: number;
  pageSize?: number;
}

export interface FilterOptionDto {
  value: string;
  label: string;
  count: number;
}

export interface ScenarioLibraryResponse {
  header: HeaderDto;
  filters: FilterStateDto;
  levelOptions: FilterOptionDto[];
  checkTypeOptions: FilterOptionDto[];
  domainOptions: FilterOptionDto[];
  agentTypeOptions: FilterOptionDto[];
  statusOptions: FilterOptionDto[];
  ownerOptions: FilterOptionDto[];
  savedViews: SavedViewDto[];
  qualityProfiles: QualityProfileDto[];
  kpis: KpiStripDto;
  packages: PackageRowDto[];
  selectedPackage?: PackageDetailDto | null;
  page: PageDto;
}

export interface HeaderDto {
  projectId?: string | null;
  modelVersionId?: string | null;
  environment?: string | null;
  generatedAt: string;
  title: string;
  subtitle: string;
}

export interface FilterStateDto {
  query?: string | null;
  agentLevel?: string | null;
  agentType?: string | null;
  domain?: string | null;
  checkType?: string | null;
  status?: string | null;
  owner?: string | null;
  attentionRequired?: boolean | null;
  selectedPackageId?: string | null;
  sort?: string | null;
  direction?: string | null;
  page: number;
  pageSize: number;
}

export interface KpiStripDto {
  totalPackages: number;
  totalScenarios: number;
  averageCoverage?: number | null;
  averageScore?: number | null;
  runs30d: number;
  failed30d: number;
  approvedPackages: number;
  reviewPackages: number;
  totalPackagesDeltaPercent?: number | null;
  totalScenariosDeltaPercent?: number | null;
  averageCoverageDelta?: number | null;
  averageScoreDelta?: number | null;
  runs30dDeltaPercent?: number | null;
  failed30dDeltaPercent?: number | null;
  failed30dDeltaIsPositive?: boolean | null;
}

export interface PackageRowDto {
  id: string;
  code: string;
  name: string;
  description?: string | null;
  domainCode: string;
  checkType: string;
  agentType?: string | null;
  agentLevels: string[];
  scenarioCount: number;
  coverage?: number | null;
  averageScore?: number | null;
  lastScore?: number | null;
  lastVerdict?: string | null;
  lastRunStatus?: string | null;
  runStatus?: string | null;
  lastRunId?: string | null;
  lastScorecardId?: string | null;
  lastRunAt?: string | null;
  runs30d: number;
  passed30d: number;
  failed30d: number;
  lifecycleStatus: string;
  approvalStatus: string;
  version: string;
  owner: string;
  tags: string[];
  icon?: string | null;
  color?: string | null;
  healthStatus?: string | null;
  attentionRequired?: boolean;
  stale?: boolean;
  staleReason?: string | null;
  attentionReasonCount?: number;
}

export interface PackageDetailDto {
  id: string;
  code: string;
  name: string;
  description?: string | null;
  domainCode: string;
  checkType: string;
  agentType?: string | null;
  agentLevels?: string[];
  owner: string;
  version: string;
  lifecycleStatus: string;
  approvalStatus: string;
  runStatus?: string | null;
  healthStatus?: string | null;
  attentionRequired?: boolean;
  stale?: boolean;
  staleReason?: string | null;
  lastRunId?: string | null;
  lastScorecardId?: string | null;
  summary: SummaryDto;
  trend: TrendPointDto[];
  scoreDistribution: ScoreDistributionDto;
  scenarios: ScenarioDto[];
  datasets: DatasetDto[];
  baseline: BaselineDto;
  qualityGates: QualityGateDto[];
  qualityPolicy: QualityPolicyDto;
  attentionReasons: AttentionReasonDto[];
  analytics: PackageAnalyticsDto;
  comparisons: PackageComparisonDto[];
  versions: PackageVersionDto[];
  approval: ApprovalDto;
  recentFailures: RecentFailureDto[];
  recommendations: RecommendationDto[];
  quickActions: QuickActionsDto;
  tabs: TabDto[];
}

export interface SummaryDto {
  scenarioCount: number;
  coverage?: number | null;
  averageScore?: number | null;
  lastScore?: number | null;
  lastVerdict?: string | null;
  lastRunAt?: string | null;
  runs30d: number;
  passed30d: number;
  failed30d: number;
}

export interface TrendPointDto {
  date: string;
  averageScore?: number | null;
  passRate?: number | null;
  runCount: number;
}

export interface ScoreDistributionDto {
  total: number;
  buckets: ScoreBucketDto[];
}

export interface ScoreBucketDto {
  code: string;
  label: string;
  color: string;
  count: number;
  percent?: number | null;
}

export interface ScenarioDto {
  id: string;
  code: string;
  name: string;
  description?: string | null;
  locale: string;
  riskTags: string[];
  lastStatus?: string | null;
  lastScore?: number | null;
  lastVerdict?: string | null;
  riskLevel?: string | null;
  lastRunAt?: string | null;
  runCount30d: number;
  failedCount30d: number;
  failureRate30d?: number | null;
  flaky: boolean;
  inspectorUrl?: string | null;
  failureDiagnosticsUrl?: string | null;
}

export interface DatasetDto {
  code?: string | null;
  name?: string | null;
  kind?: string | null;
  role?: string | null;
  version?: string | null;
  status?: string | null;
  records?: number | null;
  source?: string | null;
  updatedAt?: string | null;
  metadata?: Record<string, unknown> | null;
}

export interface BaselineDto {
  runId?: string | null;
  scorecardId?: string | null;
  version?: string | null;
  score?: number | null;
  verdict?: string | null;
  createdAt?: string | null;
  configured: boolean;
}

export interface QualityGateDto {
  code: string;
  label: string;
  threshold: string;
  actual: string;
  status: string;
  severity: string;
}

export interface QualityPolicyDto {
  profileCode: string;
  scoreMin: number;
  scoreCriticalMin: number;
  coverageMin: number;
  maxFailed30d: number;
  failedWarningMin: number;
  failedCriticalMin: number;
  requireApproval: boolean;
  staleAfterDays: number;
  reviewSlaHours: number;
}

export interface AttentionReasonDto {
  code: string;
  label: string;
  severity: string;
  actual?: string | null;
  threshold?: string | null;
  recommendation?: string | null;
}

export interface PackageAnalyticsDto {
  flakyScenarioCount: number;
  recommendedScenarioCount: number;
  baselineOutdated: boolean;
  stale: boolean;
  staleReason?: string | null;
  qualityGateProposal?: string | null;
  qualityGateProposalScoreMin?: number | null;
  qualityGateProposalCoverageMin?: number | null;
}

export interface PackageComparisonDto {
  packageId: string;
  packageName: string;
  domainCode: string;
  averageScore?: number | null;
  coverage?: number | null;
  failed30d: number;
  healthStatus: string;
}

export interface PackageVersionDto {
  id: string;
  version: string;
  changeType: string;
  actor?: string | null;
  summary?: string | null;
  createdAt?: string | null;
}

export interface ApprovalDto {
  status: string;
  lifecycleStatus: string;
  reasonCode?: string | null;
  requestedBy?: string | null;
  requestedAt?: string | null;
  approvedBy?: string | null;
  approvedAt?: string | null;
  slaDueAt?: string | null;
  overdue: boolean;
  events: ApprovalEventDto[];
}

export interface ApprovalEventDto {
  id: string;
  fromStatus?: string | null;
  toStatus: string;
  lifecycleStatus?: string | null;
  actor?: string | null;
  comment?: string | null;
  reasonCode?: string | null;
  slaDueAt?: string | null;
  createdAt: string;
}

export interface RecentFailureDto {
  runScenarioId: string;
  runId: string;
  scenarioCode: string;
  scenarioName: string;
  score?: number | null;
  verdict?: string | null;
  riskLevel?: string | null;
  message?: string | null;
  occurredAt?: string | null;
}

export interface RecommendationDto {
  id: string;
  priority: string;
  title: string;
  description?: string | null;
  status: string;
  assignedTo?: string | null;
  dueAt?: string | null;
}

export interface QuickActionsDto {
  canRun: boolean;
  canCopy: boolean;
  canRequestApproval: boolean;
  canApprove: boolean;
  canCompareBaseline: boolean;
  runUrl?: string | null;
  monitoringUrl?: string | null;
  inspectorUrl?: string | null;
  failureDiagnosticsUrl?: string | null;
  baselineUrl?: string | null;
}

export interface TabDto {
  code: string;
  label: string;
  count: number;
}

export interface PageDto {
  page: number;
  pageSize: number;
  totalItems: number;
  totalPages: number;
}

export interface SavedViewDto {
  id: string;
  name: string;
  description?: string | null;
  filters: Record<string, unknown>;
  shared: boolean;
  owner?: string | null;
  updatedAt?: string | null;
}

export interface QualityProfileDto {
  code: string;
  label: string;
  scoreMin: number;
  scoreCriticalMin: number;
  coverageMin: number;
  maxFailed30d: number;
  failedWarningMin: number;
  failedCriticalMin: number;
  requireApproval: boolean;
}

export interface ScenarioPackageRunRequest {
  projectId?: string;
  modelVersionId?: string;
  environment?: string;
  agentName: string;
  agentLevel?: string;
  language?: string;
  modelName: string;
  temperature?: number;
  maxTokens?: number;
  timeoutSeconds?: number;
  parallelism?: number;
  retryCount?: number;
  stopOnCriticalFailure?: boolean;
  runMode?: string;
  createdBy?: string;
}

export interface ScenarioPackageCopyRequest {
  code?: string;
  name?: string;
  owner?: string;
  actor?: string;
}

export interface ScenarioPackageStatusUpdateRequest {
  lifecycleStatus?: string;
  approvalStatus?: string;
  reasonCode?: string;
  comment?: string;
  actor?: string;
}

export interface ScenarioQualityPolicyUpdateRequest {
  profileCode?: string;
  scoreMin?: number;
  scoreCriticalMin?: number;
  coverageMin?: number;
  maxFailed30d?: number;
  failedWarningMin?: number;
  failedCriticalMin?: number;
  requireApproval?: boolean;
  staleAfterDays?: number;
  reviewSlaHours?: number;
  comment?: string;
  actor?: string;
}

export interface ScenarioLibrarySavedViewRequest {
  name: string;
  description?: string;
  filters: Record<string, unknown>;
  shared?: boolean;
  actor?: string;
}

export interface ScenarioPackageBulkActionRequest {
  packageIds: string[];
  action: string;
  lifecycleStatus?: string;
  approvalStatus?: string;
  owner?: string;
  reasonCode?: string;
  comment?: string;
  actor?: string;
}

export interface ScenarioPackageBulkActionResponse {
  requested: number;
  updated: number;
  packageIds: string[];
  action: string;
}

export interface SupportQualityRunStartResponse {
  runId: string;
  status: string;
  scorecardId?: string | null;
}
