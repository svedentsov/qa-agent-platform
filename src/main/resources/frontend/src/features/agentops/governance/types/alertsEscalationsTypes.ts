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
