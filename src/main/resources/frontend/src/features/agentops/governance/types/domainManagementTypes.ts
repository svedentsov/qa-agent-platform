import type {
  AgentOpsStatus,
  EvaluationModelGroupRuleResponse,
  EvaluationModelRuleResponse,
  EvaluationModelScoringSettings,
  MetricGroupRuleRequest,
  MetricRuleRequest,
} from '../types';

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
