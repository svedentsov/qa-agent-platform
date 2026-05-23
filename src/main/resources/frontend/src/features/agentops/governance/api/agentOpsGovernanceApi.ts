import { api } from '../../../../api';
import {
  AgentMetricsDashboardQuery,
  AgentMetricsDashboardResponse,
  AgentMetricsEvaluationRunRequest,
  AgentMetricsEvaluationRunResponse,
  AgentEvaluationPanelQuery,
  AgentEvaluationPanelResponse,
  CitationAuditQuery,
  CitationAuditResponse,
  EvidenceLinkBulkReviewPayload,
  EvidenceLinkReviewPayload,
  EvidenceTraceQuery,
  EvidenceTraceRelatedObject,
  EvidenceTraceResponse,
  AlertsEscalationsAlertActionPayload,
  AlertsEscalationsChainDto,
  AlertsEscalationsChainPayload,
  AlertsEscalationsDryRunRequest,
  AlertsEscalationsDryRunResponse,
  AlertsEscalationsRecentAlertDto,
  AlertsEscalationsRuleEnabledPayload,
  AlertsEscalationsRulePayload,
  AlertsEscalationsRuleRowDto,
  AlertsEscalationsWorkspaceQuery,
  AlertsEscalationsWorkspaceResponse,
  TrendsDriftDashboardQuery,
  TrendsDriftDashboardResponse,
  DomainManagementDomainRequest,
  DomainManagementFormulaSettingsRequest,
  DomainManagementGroupRulesUpdateRequest,
  DomainManagementMatrixQuery,
  DomainManagementMatrixResponse,
  DomainManagementMetricRulesUpdateRequest,
  DomainProfileAgentTypesUpdateRequest,
  DomainProfileCreateRequest,
  DomainProfileEnvironmentOverrideRequest,
  DomainProfilesWorkspaceQuery,
  DomainProfilesWorkspaceResponse,
  MetricDomainOverviewQuery,
  MetricDomainOverviewResponse,
  AgentEvaluationOverviewResponse,
  AgentEvaluationQuery,
  EvaluationModelRuleResponse,
  EvaluationModelConfigurationResponse,
  EvaluationAlertsDashboardQuery,
  EvaluationAlertsDashboardResponse,
  EvaluationAlertsIncidentDto,
  EvaluationModelHistoryResponse,
  EvaluationModelSummaryResponse,
  EvaluationModelVersionCompareResponse,
  EvaluationProfileDraftSaveRequest,
  EvaluationProfileEditorWorkspaceQuery,
  EvaluationProfileEditorWorkspaceResponse,
  EvaluationProfileComparisonQuery,
  EvaluationProfileComparisonResponse,
  EvaluationProfilePresetDto,
  EvaluationModelVersionParametersDraft,
  EvaluationModelValidationResponse,
  EvaluationModelVersionResponse,
  FailureDiagnosticsQuery,
  FailureDiagnosticsResponse,
  FailureDiagnosticsRetryRequest,
  FailureDiagnosticsRetryResponse,
  MetricCatalogQuery,
  MetricCatalogResponse,
  MetricDefinitionResponse,
  MetricDetailResponse,
  MetricDetailUpdatePayload,
  MetricGroupResponse,
  MetricLibraryTemplateResponse,
  MetricLibraryTemplateComparisonResponse,
  NormalizationWorkbenchQuery,
  NormalizationWorkbenchResponse,
  NormalizationWorkbenchSaveRequest,
  NormalizationWorkbenchSimulationRequest,
  NormalizationWorkbenchSimulationResponse,
  MetricRelationsQuery,
  MetricRelationsResponse,
  MetricNoteQuery,
  MetricNoteRequest,
  MetricNoteResponse,
  MetricRiskDashboardQuery,
  MetricRiskDashboardResponse,
  MetricRiskDashboardRunsQuery,
  SignalAnomalyDashboardQuery,
  SignalAnomalyDashboardResponse,
  SignalAnomalyRelatedRunDto,
  SignalAnomalySelectedSignalDto,
  MetricGroupRuleRequest,
  MetricRuleRequest,
  MetricsHubQuery,
  MetricsHubResponse,
  PolicyPreviewQuery,
  PolicyPreviewResponse,
  RecommendationQuery,
  RecommendationRequest,
  RecommendationResponse,
  ReviewerInputRequest,
  ReviewerInputResponse,
  RagEvaluationDashboardQuery,
  RagEvaluationDashboardResponse,
  RunMonitoringDecisionRequest,
  RunMonitoringDecisionResponse,
  RunMonitoringActionRequest,
  RunMonitoringActionResponse,
  RunMonitoringRecentRunsQuery,
  RunMonitoringRecentRunsResponse,
  RunMonitoringQuery,
  RunMonitoringResponse,
  RunToScenarioDraftRequest,
  RunToScenarioDraftResponse,
  RawSignalDetailResponse,
  RawSignalFiltersResponse,
  RawSignalHistoryEventDto,
  RawSignalRelatedRunDto,
  RawSignalRegistryQuery,
  RawSignalRegistryResponse,
  RunInspectorQuery,
  RunInspectorResponse,
  RunReviewDetailsQuery,
  RunReviewDetailsResponse,
  RunLineageQuery,
  RunLineageResponse,
  ScoringSimulationRequest,
  ScoringSimulationResponse,
  SecurityComplianceDashboardQuery,
  SecurityComplianceDashboardResponse,
  SignalContractCompareResponse,
  SignalContractDetailResponse,
  SignalContractQuery,
  SignalContractResponse,
  SignalContractValidationPayload,
  SignalContractValidationRunDto,
  SignalMetricLinksUpdatePayload,
  SignalMetricMappingExplainPayload,
  SignalMetricMappingQuery,
  SignalMetricMappingResponse,
  SignalMetricMappingSelectedChainDto,
  SignalCoverageMatrixQuery,
  SignalCoverageMatrixResponse,
  SignalDomainUsageMatrixQuery,
  SignalDomainUsageMatrixResponse,
  SignalDomainUsageUpdateRequest,
  SignalQualityCheckPayload,
  SignalQualityCheckResponse,
  SignalQualityHistoryResponse,
  SignalQualityProfileDto,
  SignalQualityRuleGroupDto,
  SignalQualityRuleListResponse,
  SignalQualityRulePayload,
  SignalQualityRuleQuery,
  SignalQualityRuleResponse,
  SignalUpsertPayload,
  SourceHealthQuery,
  SourceHealthResponse,
  SupportQualityPageResponse,
  SupportQualityQuery,
  SupportQualityRunRequest,
  SupportQualityRunStartResponse,
  WhatIfScenarioRequest,
  WhatIfScenarioResponse,
  WhatIfSimulationRequest,
  WhatIfSimulationResponse,
  WeightRebalanceRequest,
} from '../types';
import { canonicalDomainCode, canonicalDomainCodes } from '../utils/metricDomains';

const stripEmpty = (params: object): Record<string, unknown> =>
  Object.fromEntries(
    Object.entries(params)
      .map(([key, value]) => [key, typeof value === 'string' ? value.trim() : value])
      .filter(([, value]) => value !== undefined && value !== null && value !== '')
  );

const withQueryString = (endpoint: string, params: object): string => {
  const queryParams = new URLSearchParams();
  Object.entries(stripEmpty(params)).forEach(([key, value]) => {
    queryParams.append(key, String(value));
  });
  const query = queryParams.toString();
  return query ? `${endpoint}?${query}` : endpoint;
};

const canonicalDomainParam = (value?: string | null): string | undefined => {
  const code = canonicalDomainCode(value);
  return code && code !== 'all' ? code : undefined;
};

const withCanonicalDomainParams = <T extends object>(query: T): T => {
  const typedQuery = query as T & { domain?: unknown; domainCode?: unknown };
  return {
    ...query,
    domain: typeof typedQuery.domain === 'string' ? canonicalDomainParam(typedQuery.domain) : typedQuery.domain,
    domainCode: typeof typedQuery.domainCode === 'string' ? canonicalDomainParam(typedQuery.domainCode) : typedQuery.domainCode,
  } as T;
};

const withCanonicalDomainPayload = <T extends { domain?: string | null; domainCode?: string | null; domains?: string[] | null; parentCode?: string | null; code?: string | null }>(
  payload: T
): T => ({
  ...payload,
  domain: typeof payload.domain === 'string' ? canonicalDomainCode(payload.domain) : payload.domain,
  domainCode: typeof payload.domainCode === 'string' ? canonicalDomainCode(payload.domainCode) : payload.domainCode,
  domains: Array.isArray(payload.domains) ? canonicalDomainCodes(payload.domains) : payload.domains,
  parentCode: typeof payload.parentCode === 'string' ? canonicalDomainCode(payload.parentCode) || null : payload.parentCode,
  code: typeof payload.code === 'string' ? canonicalDomainCode(payload.code) : payload.code,
});

export const agentOpsGovernanceApi = {
  async getSecurityComplianceDashboard(
    query: SecurityComplianceDashboardQuery = {}
  ): Promise<SecurityComplianceDashboardResponse> {
    const response = await api.get<SecurityComplianceDashboardResponse>('/agentops/compliance/dashboard', {
      params: stripEmpty(withCanonicalDomainParams(query)),
    });
    return response.data;
  },

  async getMetricsHub(query: MetricsHubQuery = {}): Promise<MetricsHubResponse> {
    const response = await api.get<MetricsHubResponse>('/agentops/metrics-hub', { params: stripEmpty(withCanonicalDomainParams(query)) });
    return response.data;
  },

  async getMetricRelations(query: MetricRelationsQuery = {}): Promise<MetricRelationsResponse> {
    const response = await api.get<MetricRelationsResponse>('/agentops/metric-relations', {
      params: stripEmpty(withCanonicalDomainParams(query)),
    });
    return response.data;
  },

  async getMetricRiskDashboard(metricCode: string, query: MetricRiskDashboardQuery = {}): Promise<MetricRiskDashboardResponse> {
    const response = await api.get<MetricRiskDashboardResponse>(`/agentops/metrics/${metricCode}/risk-dashboard`, {
      params: stripEmpty(withCanonicalDomainParams(query)),
    });
    return response.data;
  },

  async getMetricRiskDashboardRuns(
    metricCode: string,
    query: MetricRiskDashboardRunsQuery = {}
  ): Promise<MetricRiskDashboardResponse['latestRuns']> {
    const response = await api.get<MetricRiskDashboardResponse['latestRuns']>(
      `/agentops/metrics/${metricCode}/risk-dashboard/runs`,
      { params: stripEmpty(query) }
    );
    return response.data;
  },

  async getSignalAnomalyDashboard(query: SignalAnomalyDashboardQuery = {}): Promise<SignalAnomalyDashboardResponse> {
    const response = await api.get<SignalAnomalyDashboardResponse>('/agentops/signal-anomalies/dashboard', {
      params: stripEmpty(withCanonicalDomainParams(query)),
    });
    return response.data;
  },

  async getSignalAnomalyDetails(
    signalCode: string,
    query: Omit<SignalAnomalyDashboardQuery, 'signalCode' | 'severity' | 'status' | 'limit'> = {}
  ): Promise<SignalAnomalySelectedSignalDto> {
    const response = await api.get<SignalAnomalySelectedSignalDto>(`/agentops/signal-anomalies/${signalCode}`, {
      params: stripEmpty(withCanonicalDomainParams(query)),
    });
    return response.data;
  },

  async getSignalAnomalyRuns(
    signalCode: string,
    query: Omit<SignalAnomalyDashboardQuery, 'signalCode' | 'severity' | 'status' | 'limit'> = {}
  ): Promise<SignalAnomalyRelatedRunDto[]> {
    const response = await api.get<SignalAnomalyRelatedRunDto[]>(`/agentops/signal-anomalies/${signalCode}/runs`, {
      params: stripEmpty(query),
    });
    return response.data;
  },

  async getSignalMetricMappings(query: SignalMetricMappingQuery = {}): Promise<SignalMetricMappingResponse> {
    const response = await api.get<SignalMetricMappingResponse>('/agentops/signal-metric-mappings', {
      params: stripEmpty(query),
    });
    return response.data;
  },

  async getSignalMetricMappingFilters(
    modelVersionId?: string
  ): Promise<SignalMetricMappingResponse['filters']> {
    const response = await api.get<SignalMetricMappingResponse['filters']>('/agentops/signal-metric-mappings/filters', {
      params: stripEmpty({ modelVersionId }),
    });
    return response.data;
  },

  async getSignalMetricMappingDetail(
    mappingId: string,
    query: Omit<SignalMetricMappingQuery, 'selectedMappingId' | 'query' | 'metricGroup' | 'domain' | 'status' | 'includeInactive' | 'offset' | 'limit' | 'sort'> = {}
  ): Promise<SignalMetricMappingSelectedChainDto> {
    const response = await api.get<SignalMetricMappingSelectedChainDto>(`/agentops/signal-metric-mappings/${mappingId}`, {
      params: stripEmpty(query),
    });
    return response.data;
  },

  async explainSignalMetricMapping(
    mappingId: string,
    payload: SignalMetricMappingExplainPayload
  ): Promise<SignalMetricMappingSelectedChainDto> {
    const response = await api.post<SignalMetricMappingSelectedChainDto>(
      `/agentops/signal-metric-mappings/${mappingId}/explain`,
      payload
    );
    return response.data;
  },

  async getSignalQualityRules(query: SignalQualityRuleQuery = {}): Promise<SignalQualityRuleListResponse> {
    const response = await api.get<SignalQualityRuleListResponse>('/agentops/signal-quality-rules', {
      params: stripEmpty(query),
    });
    return response.data;
  },

  async getSignalQualityRule(ruleId: string): Promise<SignalQualityRuleResponse> {
    const response = await api.get<SignalQualityRuleResponse>(`/agentops/signal-quality-rules/${ruleId}`);
    return response.data;
  },

  async createSignalQualityRule(payload: SignalQualityRulePayload): Promise<SignalQualityRuleResponse> {
    const response = await api.post<SignalQualityRuleResponse>('/agentops/signal-quality-rules', withCanonicalDomainPayload(payload));
    return response.data;
  },

  async updateSignalQualityRule(ruleId: string, payload: SignalQualityRulePayload): Promise<SignalQualityRuleResponse> {
    const response = await api.put<SignalQualityRuleResponse>(`/agentops/signal-quality-rules/${ruleId}`, withCanonicalDomainPayload(payload));
    return response.data;
  },

  async updateSignalQualityRuleEnabled(
    ruleId: string,
    payload: { enabled: boolean; changedBy?: string }
  ): Promise<SignalQualityRuleResponse> {
    const response = await api.patch<SignalQualityRuleResponse>(`/agentops/signal-quality-rules/${ruleId}/enabled`, payload);
    return response.data;
  },

  async getSignalQualityRuleGroups(): Promise<SignalQualityRuleGroupDto[]> {
    const response = await api.get<SignalQualityRuleGroupDto[]>('/agentops/signal-quality-rules/groups');
    return response.data;
  },

  async getSignalQualityProfiles(): Promise<SignalQualityProfileDto[]> {
    const response = await api.get<SignalQualityProfileDto[]>('/agentops/signal-quality-rules/profiles');
    return response.data;
  },

  async getSignalQualityHistory(limit = 50): Promise<SignalQualityHistoryResponse[]> {
    const response = await api.get<SignalQualityHistoryResponse[]>('/agentops/signal-quality-rules/history', {
      params: { limit },
    });
    return response.data;
  },

  async runSignalQualityCheck(
    runId: string,
    payload: SignalQualityCheckPayload = {}
  ): Promise<SignalQualityCheckResponse> {
    const response = await api.post<SignalQualityCheckResponse>(`/agentops/runs/${runId}/signal-quality-check`, payload);
    return response.data;
  },

  async getSignalQualityCheck(checkId: string): Promise<SignalQualityCheckResponse> {
    const response = await api.get<SignalQualityCheckResponse>(`/agentops/signal-quality-checks/${checkId}`);
    return response.data;
  },

  async getAlertsEscalationsWorkspace(
    query: AlertsEscalationsWorkspaceQuery = {}
  ): Promise<AlertsEscalationsWorkspaceResponse> {
    const response = await api.get<AlertsEscalationsWorkspaceResponse>('/agentops/alerts-escalations/workspace', {
      params: stripEmpty(query),
    });
    return response.data;
  },

  async getEvaluationAlertsDashboard(
    query: EvaluationAlertsDashboardQuery = {}
  ): Promise<EvaluationAlertsDashboardResponse> {
    const response = await api.get<EvaluationAlertsDashboardResponse>('/agentops/evaluation-alerts/dashboard', {
      params: stripEmpty(withCanonicalDomainParams(query)),
    });
    return response.data;
  },

  async createEvaluationAlertIncident(
    alertId: string,
    payload: AlertsEscalationsAlertActionPayload = {}
  ): Promise<EvaluationAlertsIncidentDto> {
    const response = await api.post<EvaluationAlertsIncidentDto>(
      `/agentops/evaluation-alerts/alerts/${alertId}/incident`,
      payload
    );
    return response.data;
  },

  async createAlertsEscalationsRule(payload: AlertsEscalationsRulePayload): Promise<AlertsEscalationsRuleRowDto> {
    const response = await api.post<AlertsEscalationsRuleRowDto>('/agentops/alerts-escalations/rules', payload);
    return response.data;
  },

  async updateAlertsEscalationsRule(
    ruleId: string,
    payload: AlertsEscalationsRulePayload
  ): Promise<AlertsEscalationsRuleRowDto> {
    const response = await api.put<AlertsEscalationsRuleRowDto>(`/agentops/alerts-escalations/rules/${ruleId}`, payload);
    return response.data;
  },

  async updateAlertsEscalationsRuleEnabled(
    ruleId: string,
    payload: AlertsEscalationsRuleEnabledPayload
  ): Promise<AlertsEscalationsRuleRowDto> {
    const response = await api.patch<AlertsEscalationsRuleRowDto>(
      `/agentops/alerts-escalations/rules/${ruleId}/enabled`,
      payload
    );
    return response.data;
  },

  async dryRunAlertsEscalationsRules(
    payload: AlertsEscalationsDryRunRequest
  ): Promise<AlertsEscalationsDryRunResponse> {
    const response = await api.post<AlertsEscalationsDryRunResponse>(
      '/agentops/alerts-escalations/rules/dry-run',
      payload
    );
    return response.data;
  },

  async acknowledgeAlert(
    alertId: string,
    payload: AlertsEscalationsAlertActionPayload = {}
  ): Promise<AlertsEscalationsRecentAlertDto> {
    const response = await api.post<AlertsEscalationsRecentAlertDto>(
      `/agentops/alerts-escalations/alerts/${alertId}/acknowledge`,
      payload
    );
    return response.data;
  },

  async resolveAlert(
    alertId: string,
    payload: AlertsEscalationsAlertActionPayload = {}
  ): Promise<AlertsEscalationsRecentAlertDto> {
    const response = await api.post<AlertsEscalationsRecentAlertDto>(
      `/agentops/alerts-escalations/alerts/${alertId}/resolve`,
      payload
    );
    return response.data;
  },

  async assignAlert(
    alertId: string,
    payload: AlertsEscalationsAlertActionPayload
  ): Promise<AlertsEscalationsRecentAlertDto> {
    const response = await api.post<AlertsEscalationsRecentAlertDto>(
      `/agentops/alerts-escalations/alerts/${alertId}/assign`,
      payload
    );
    return response.data;
  },

  async snoozeAlert(
    alertId: string,
    payload: AlertsEscalationsAlertActionPayload
  ): Promise<AlertsEscalationsRecentAlertDto> {
    const response = await api.post<AlertsEscalationsRecentAlertDto>(
      `/agentops/alerts-escalations/alerts/${alertId}/snooze`,
      payload
    );
    return response.data;
  },

  async commentAlert(
    alertId: string,
    payload: AlertsEscalationsAlertActionPayload
  ): Promise<AlertsEscalationsRecentAlertDto> {
    const response = await api.post<AlertsEscalationsRecentAlertDto>(
      `/agentops/alerts-escalations/alerts/${alertId}/comments`,
      payload
    );
    return response.data;
  },

  async createEscalationChain(
    payload: AlertsEscalationsChainPayload
  ): Promise<AlertsEscalationsChainDto> {
    const response = await api.post<AlertsEscalationsChainDto>(
      '/agentops/alerts-escalations/escalation-chains',
      payload
    );
    return response.data;
  },

  async updateEscalationChain(
    chainId: string,
    payload: AlertsEscalationsChainPayload
  ): Promise<AlertsEscalationsChainDto> {
    const response = await api.put<AlertsEscalationsChainDto>(
      `/agentops/alerts-escalations/escalation-chains/${chainId}`,
      payload
    );
    return response.data;
  },

  async getSupportQuality(query: SupportQualityQuery = {}): Promise<SupportQualityPageResponse> {
    const response = await api.get<SupportQualityPageResponse>('/agentops/support-quality', {
      params: stripEmpty(withCanonicalDomainParams(query)),
    });
    return response.data;
  },

  async getRagEvaluationDashboard(query: RagEvaluationDashboardQuery = {}): Promise<RagEvaluationDashboardResponse> {
    const response = await api.get<RagEvaluationDashboardResponse>('/agentops/rag-evaluation', {
      params: stripEmpty(query),
    });
    return response.data;
  },

  async getCitationAudit(query: CitationAuditQuery = {}): Promise<CitationAuditResponse> {
    const response = await api.get<CitationAuditResponse>('/agentops/citation-audit', {
      params: stripEmpty(query),
    });
    return response.data;
  },

  async getRunLineage(runId: string, query: RunLineageQuery = {}): Promise<RunLineageResponse> {
    const response = await api.get<RunLineageResponse>(`/agentops/runs/${runId}/lineage`, {
      params: stripEmpty(query),
    });
    return response.data;
  },

  async getRunInspector(runId: string, query: RunInspectorQuery = {}): Promise<RunInspectorResponse> {
    const response = await api.get<RunInspectorResponse>(`/agentops/runs/${runId}/inspector`, {
      params: stripEmpty(query),
    });
    return response.data;
  },

  async getRunMonitoring(runId: string, query: RunMonitoringQuery = {}): Promise<RunMonitoringResponse> {
    const response = await api.get<RunMonitoringResponse>(`/agentops/runs/${runId}/monitoring`, {
      params: stripEmpty(query),
    });
    return response.data;
  },

  async getRecentRunMonitoringRuns(query: RunMonitoringRecentRunsQuery = {}): Promise<RunMonitoringRecentRunsResponse> {
    const response = await api.get<RunMonitoringRecentRunsResponse>('/agentops/runs/monitoring/recent', {
      params: stripEmpty(query),
    });
    return response.data;
  },

  async submitRunMonitoringDecision(
    runId: string,
    payload: RunMonitoringDecisionRequest
  ): Promise<RunMonitoringDecisionResponse> {
    const response = await api.post<RunMonitoringDecisionResponse>(`/agentops/runs/${runId}/monitoring/decision`, payload);
    return response.data;
  },

  async submitRunMonitoringAction(
    runId: string,
    payload: RunMonitoringActionRequest
  ): Promise<RunMonitoringActionResponse> {
    const response = await api.post<RunMonitoringActionResponse>(`/agentops/runs/${runId}/monitoring/actions`, payload);
    return response.data;
  },

  async createRunScenarioDraft(
    runId: string,
    payload: RunToScenarioDraftRequest
  ): Promise<RunToScenarioDraftResponse> {
    const response = await api.post<RunToScenarioDraftResponse>(`/agentops/runs/${runId}/scenario-drafts`, payload);
    return response.data;
  },

  async getRunReviewDetails(runId: string, query: RunReviewDetailsQuery = {}): Promise<RunReviewDetailsResponse> {
    const response = await api.get<RunReviewDetailsResponse>(`/agentops/runs/${runId}/review-details`, {
      params: stripEmpty(query),
    });
    return response.data;
  },

  async getEvidenceTrace(runId: string, query: EvidenceTraceQuery = {}): Promise<EvidenceTraceResponse> {
    const response = await api.get<EvidenceTraceResponse>(`/agentops/runs/${runId}/evidence-trace`, {
      params: stripEmpty(query),
    });
    return response.data;
  },

  async updateEvidenceLinkReview(
    runId: string,
    linkId: string,
    payload: EvidenceLinkReviewPayload
  ): Promise<EvidenceTraceRelatedObject> {
    const response = await api.patch<EvidenceTraceRelatedObject>(`/agentops/runs/${runId}/evidence-links/${linkId}`, payload);
    return response.data;
  },

  async reviewCitationClaim(
    linkId: string,
    payload: EvidenceLinkReviewPayload
  ): Promise<EvidenceTraceRelatedObject> {
    const response = await api.patch<EvidenceTraceRelatedObject>(`/agentops/citation-audit/claims/${linkId}/review`, payload);
    return response.data;
  },

  async bulkUpdateEvidenceLinkReview(
    runId: string,
    payload: EvidenceLinkBulkReviewPayload
  ): Promise<EvidenceTraceRelatedObject[]> {
    const response = await api.patch<EvidenceTraceRelatedObject[]>(`/agentops/runs/${runId}/evidence-links`, payload);
    return response.data;
  },

  async getAgentEvaluationPanel(runId: string, query: AgentEvaluationPanelQuery = {}): Promise<AgentEvaluationPanelResponse> {
    const response = await api.get<AgentEvaluationPanelResponse>(`/agentops/runs/${runId}/evaluation-panel`, {
      params: stripEmpty(query),
    });
    return response.data;
  },

  async getFailureDiagnostics(runId: string, query: FailureDiagnosticsQuery = {}): Promise<FailureDiagnosticsResponse> {
    const response = await api.get<FailureDiagnosticsResponse>(`/agentops/runs/${runId}/failure-diagnostics`, {
      params: stripEmpty(query),
    });
    return response.data;
  },

  async retryFailureDiagnosticsRun(
    runId: string,
    payload: FailureDiagnosticsRetryRequest
  ): Promise<FailureDiagnosticsRetryResponse> {
    const response = await api.post<FailureDiagnosticsRetryResponse>(`/agentops/runs/${runId}/retry`, payload);
    return response.data;
  },

  async startSupportQualityRun(payload: SupportQualityRunRequest): Promise<SupportQualityRunStartResponse> {
    const response = await api.post<SupportQualityRunStartResponse>('/agentops/evaluation-runs', payload);
    return response.data;
  },

  async getMetricGroups(): Promise<MetricGroupResponse[]> {
    const response = await api.get<MetricGroupResponse[]>('/agentops/metric-catalog/groups');
    return response.data;
  },

  async getMetricDefinitions(groupId?: string): Promise<MetricDefinitionResponse[]> {
    const response = await api.get<MetricDefinitionResponse[]>('/agentops/metric-catalog/metrics', {
      params: stripEmpty({ groupId }),
    });
    return response.data;
  },

  async searchMetricCatalog(query: MetricCatalogQuery = {}): Promise<MetricCatalogResponse> {
    const response = await api.get<MetricCatalogResponse>('/agentops/metric-catalog/metrics/search', {
      params: stripEmpty(withCanonicalDomainParams(query)),
    });
    return response.data;
  },

  async getMetricDetail(metricId: string): Promise<MetricDetailResponse> {
    const response = await api.get<MetricDetailResponse>(`/agentops/metric-catalog/metrics/${metricId}`);
    return response.data;
  },

  async updateMetricDetail(metricId: string, payload: MetricDetailUpdatePayload): Promise<MetricDetailResponse> {
    const response = await api.put<MetricDetailResponse>(`/agentops/metric-catalog/metrics/${metricId}/detail`, {
      ...payload,
      metric: payload.metric ? withCanonicalDomainPayload(payload.metric) : payload.metric,
      domains: payload.domains?.map((domain) => withCanonicalDomainPayload(domain)),
    });
    return response.data;
  },

  async getSignalContracts(query: SignalContractQuery = {}): Promise<SignalContractResponse> {
    const response = await api.get<SignalContractResponse>('/agentops/signal-contracts', {
      params: stripEmpty(query),
    });
    return response.data;
  },

  async getSignalContractDetail(contractId: string): Promise<SignalContractDetailResponse> {
    const response = await api.get<SignalContractDetailResponse>(`/agentops/signal-contracts/${contractId}`);
    return response.data;
  },

  async compareSignalContractVersions(
    contractId: string,
    fromVersionId?: string | null,
    toVersionId?: string | null
  ): Promise<SignalContractCompareResponse> {
    const response = await api.get<SignalContractCompareResponse>(`/agentops/signal-contracts/${contractId}/versions/compare`, {
      params: stripEmpty({ fromVersionId, toVersionId }),
    });
    return response.data;
  },

  async validateSignalContractPayload(
    versionId: string,
    payload: SignalContractValidationPayload = {}
  ): Promise<SignalContractValidationRunDto> {
    const response = await api.post<SignalContractValidationRunDto>(`/agentops/signal-contracts/versions/${versionId}/validate`, payload);
    return response.data;
  },

  async getRawSignals(query: RawSignalRegistryQuery = {}): Promise<RawSignalRegistryResponse> {
    const response = await api.get<RawSignalRegistryResponse>('/agentops/signals', {
      params: stripEmpty(withCanonicalDomainParams(query)),
    });
    return response.data;
  },

  async getRawSignalDetail(signalId: string): Promise<RawSignalDetailResponse> {
    const response = await api.get<RawSignalDetailResponse>(`/agentops/signals/${signalId}`);
    return response.data;
  },

  async getRawSignalFilters(): Promise<RawSignalFiltersResponse> {
    const response = await api.get<RawSignalFiltersResponse>('/agentops/signals/filters');
    return response.data;
  },

  async createSignal(payload: SignalUpsertPayload): Promise<RawSignalDetailResponse> {
    const response = await api.post<RawSignalDetailResponse>('/agentops/signals', withCanonicalDomainPayload(payload));
    return response.data;
  },

  async updateSignal(signalId: string, payload: SignalUpsertPayload): Promise<RawSignalDetailResponse> {
    const response = await api.put<RawSignalDetailResponse>(`/agentops/signals/${signalId}`, withCanonicalDomainPayload(payload));
    return response.data;
  },

  async updateSignalStatus(signalId: string, payload: { status: string; changedBy?: string }): Promise<RawSignalDetailResponse> {
    const response = await api.patch<RawSignalDetailResponse>(`/agentops/signals/${signalId}/status`, payload);
    return response.data;
  },

  async updateSignalMetricLinks(signalId: string, payload: SignalMetricLinksUpdatePayload): Promise<RawSignalDetailResponse> {
    const response = await api.put<RawSignalDetailResponse>(`/agentops/signals/${signalId}/metric-links`, payload);
    return response.data;
  },

  async getSignalRuns(signalId: string, limit = 50): Promise<RawSignalRelatedRunDto[]> {
    const response = await api.get<RawSignalRelatedRunDto[]>(`/agentops/signals/${signalId}/runs`, {
      params: { limit },
    });
    return response.data;
  },

  async getSignalHistory(signalId: string, limit = 50): Promise<RawSignalHistoryEventDto[]> {
    const response = await api.get<RawSignalHistoryEventDto[]>(`/agentops/signals/${signalId}/history`, {
      params: { limit },
    });
    return response.data;
  },

  async createMetricDefinition(payload: {
    code: string;
    name: string;
    groupCode: string;
    description?: string;
    whatMeasures?: string;
    unit?: string;
    direction?: string;
    defaultAggregation?: string;
    sourceType?: string;
    signalSource?: string;
    formula?: string;
    normalization?: string;
    passThreshold?: number;
    warnThreshold?: number;
    failThreshold?: number;
    defaultHardGate?: boolean;
    domains?: string[];
    profiles?: string[];
    tags?: string[];
    changedBy?: string;
  }): Promise<MetricDefinitionResponse> {
    const response = await api.post<MetricDefinitionResponse>('/agentops/metric-catalog/metrics', withCanonicalDomainPayload(payload));
    return response.data;
  },

  async updateMetricDefinition(
    metricId: string,
    payload: {
      code: string;
      name: string;
      groupCode: string;
      description?: string;
      whatMeasures?: string;
      unit?: string;
      direction?: string;
      defaultAggregation?: string;
      sourceType?: string;
      signalSource?: string;
      formula?: string;
      normalization?: string;
      passThreshold?: number;
      warnThreshold?: number;
      failThreshold?: number;
      defaultHardGate?: boolean;
      status?: string;
      domains?: string[];
      profiles?: string[];
      tags?: string[];
      changedBy?: string;
      active?: boolean;
    }
  ): Promise<MetricDefinitionResponse> {
    const response = await api.put<MetricDefinitionResponse>(`/agentops/metric-catalog/metrics/${metricId}`, withCanonicalDomainPayload(payload));
    return response.data;
  },

  async updateMetricStatus(
    metricId: string,
    payload: { status: string; changedBy?: string }
  ): Promise<MetricDefinitionResponse> {
    const response = await api.patch<MetricDefinitionResponse>(
      `/agentops/metric-catalog/metrics/${metricId}/status`,
      payload
    );
    return response.data;
  },

  async createMetricGroup(payload: {
    code: string;
    name: string;
    displayNameRu?: string;
    displayNameEn?: string;
    description?: string;
    sortOrder?: number;
    color?: string;
    icon?: string;
    active?: boolean;
    riskWeight?: number;
    changedBy?: string;
  }): Promise<MetricGroupResponse> {
    const response = await api.post<MetricGroupResponse>('/agentops/metric-catalog/groups', payload);
    return response.data;
  },

  async updateMetricGroup(
    groupId: string,
    payload: {
      code: string;
      name: string;
      displayNameRu?: string;
      displayNameEn?: string;
      description?: string;
      sortOrder?: number;
      color?: string;
      icon?: string;
      active?: boolean;
      riskWeight?: number;
      changedBy?: string;
    }
  ): Promise<MetricGroupResponse> {
    const response = await api.put<MetricGroupResponse>(`/agentops/metric-catalog/groups/${groupId}`, payload);
    return response.data;
  },

  async updateMetricGroupStatus(
    groupId: string,
    payload: { active: boolean; changedBy?: string }
  ): Promise<MetricGroupResponse> {
    const response = await api.patch<MetricGroupResponse>(`/agentops/metric-catalog/groups/${groupId}/status`, payload);
    return response.data;
  },

  async getEvaluationModels(projectId?: string): Promise<EvaluationModelSummaryResponse[]> {
    const response = await api.get<EvaluationModelSummaryResponse[]>('/agentops/evaluation-models', {
      params: stripEmpty({ projectId }),
    });
    return response.data;
  },

  async getEvaluationProfilePresets(): Promise<EvaluationProfilePresetDto[]> {
    const response = await api.get<EvaluationProfilePresetDto[]>('/agentops/evaluation-profile-editor/presets');
    return response.data;
  },

  async getEvaluationProfileEditorWorkspace(
    query: EvaluationProfileEditorWorkspaceQuery = {}
  ): Promise<EvaluationProfileEditorWorkspaceResponse> {
    const response = await api.get<EvaluationProfileEditorWorkspaceResponse>('/agentops/evaluation-profile-editor/workspace', {
      params: stripEmpty(withCanonicalDomainParams(query)),
    });
    return response.data;
  },

  async createEvaluationProfileDraft(
    payload: EvaluationProfileDraftSaveRequest
  ): Promise<EvaluationProfileEditorWorkspaceResponse> {
    const response = await api.post<EvaluationProfileEditorWorkspaceResponse>('/agentops/evaluation-profile-editor/drafts', {
      ...payload,
      updatedBy: payload.updatedBy?.trim() || undefined,
    });
    return response.data;
  },

  async saveEvaluationProfileDraft(
    modelVersionId: string,
    payload: EvaluationProfileDraftSaveRequest
  ): Promise<EvaluationProfileEditorWorkspaceResponse> {
    const response = await api.put<EvaluationProfileEditorWorkspaceResponse>(
      `/agentops/evaluation-profile-editor/drafts/${modelVersionId}`,
      { ...payload, updatedBy: payload.updatedBy?.trim() || undefined }
    );
    return response.data;
  },

  async applyEvaluationProfilePreset(
    modelVersionId: string,
    presetCode: string,
    requestedBy?: string
  ): Promise<EvaluationProfileEditorWorkspaceResponse> {
    const response = await api.post<EvaluationProfileEditorWorkspaceResponse>(
      withQueryString(`/agentops/evaluation-profile-editor/drafts/${modelVersionId}/apply-preset`, { presetCode, requestedBy })
    );
    return response.data;
  },

  async publishEvaluationProfileDraft(
    modelVersionId: string,
    requestedBy?: string
  ): Promise<EvaluationProfileEditorWorkspaceResponse> {
    const response = await api.post<EvaluationProfileEditorWorkspaceResponse>(
      withQueryString(`/agentops/evaluation-profile-editor/drafts/${modelVersionId}/publish`, { requestedBy })
    );
    return response.data;
  },

  async getDomainProfilesWorkspace(
    query: DomainProfilesWorkspaceQuery = {}
  ): Promise<DomainProfilesWorkspaceResponse> {
    const response = await api.get<DomainProfilesWorkspaceResponse>('/agentops/domain-profiles/workspace', {
      params: stripEmpty(withCanonicalDomainParams(query)),
    });
    return response.data;
  },

  async getMetricDomainsOverview(
    query: MetricDomainOverviewQuery = {}
  ): Promise<MetricDomainOverviewResponse> {
    const response = await api.get<MetricDomainOverviewResponse>('/agentops/metric-domains', {
      params: stripEmpty(withCanonicalDomainParams(query)),
    });
    return response.data;
  },

  async getDomainManagementMatrix(
    query: DomainManagementMatrixQuery = {}
  ): Promise<DomainManagementMatrixResponse> {
    const response = await api.get<DomainManagementMatrixResponse>('/agentops/domain-management/matrix', {
      params: stripEmpty(withCanonicalDomainParams(query)),
    });
    return response.data;
  },

  async createDomainManagementDomain(
    payload: DomainManagementDomainRequest
  ): Promise<DomainManagementMatrixResponse> {
    const response = await api.post<DomainManagementMatrixResponse>('/agentops/domain-management/domains', {
      ...withCanonicalDomainPayload(payload),
      updatedBy: payload.updatedBy?.trim() || undefined,
    });
    return response.data;
  },

  async updateDomainManagementDomain(
    domainCode: string,
    payload: DomainManagementDomainRequest
  ): Promise<DomainManagementMatrixResponse> {
    const response = await api.put<DomainManagementMatrixResponse>(
      `/agentops/domain-management/domains/${canonicalDomainCode(domainCode)}`,
      { ...withCanonicalDomainPayload(payload), updatedBy: payload.updatedBy?.trim() || undefined }
    );
    return response.data;
  },

  async updateDomainManagementGroupRules(
    profileId: string,
    payload: DomainManagementGroupRulesUpdateRequest
  ): Promise<DomainManagementMatrixResponse> {
    const response = await api.put<DomainManagementMatrixResponse>(
      `/agentops/domain-management/profiles/${profileId}/groups`,
      { ...payload, updatedBy: payload.updatedBy?.trim() || undefined }
    );
    return response.data;
  },

  async updateDomainManagementMetricRules(
    profileId: string,
    payload: DomainManagementMetricRulesUpdateRequest
  ): Promise<DomainManagementMatrixResponse> {
    const response = await api.put<DomainManagementMatrixResponse>(
      `/agentops/domain-management/profiles/${profileId}/metrics`,
      { ...payload, updatedBy: payload.updatedBy?.trim() || undefined }
    );
    return response.data;
  },

  async updateDomainManagementAgentTypes(
    profileId: string,
    payload: DomainProfileAgentTypesUpdateRequest
  ): Promise<DomainManagementMatrixResponse> {
    const response = await api.put<DomainManagementMatrixResponse>(
      `/agentops/domain-management/profiles/${profileId}/agent-types`,
      { ...payload, updatedBy: payload.updatedBy?.trim() || undefined }
    );
    return response.data;
  },

  async upsertDomainManagementEnvironmentOverride(
    modelVersionId: string,
    payload: DomainProfileEnvironmentOverrideRequest
  ): Promise<DomainManagementMatrixResponse> {
    const response = await api.put<DomainManagementMatrixResponse>(
      `/agentops/domain-management/versions/${modelVersionId}/environment-overrides`,
      { ...payload, updatedBy: payload.updatedBy?.trim() || undefined }
    );
    return response.data;
  },

  async updateDomainManagementFormulaSettings(
    modelVersionId: string,
    payload: DomainManagementFormulaSettingsRequest
  ): Promise<EvaluationModelVersionResponse> {
    const response = await api.put<EvaluationModelVersionResponse>(
      `/agentops/domain-management/versions/${modelVersionId}/formula-settings`,
      { ...payload, updatedBy: payload.updatedBy?.trim() || undefined }
    );
    return response.data;
  },

  async createDomainProfile(payload: DomainProfileCreateRequest): Promise<DomainProfilesWorkspaceResponse> {
    const response = await api.post<DomainProfilesWorkspaceResponse>('/agentops/domain-profiles', {
      ...withCanonicalDomainPayload(payload),
      createdBy: payload.createdBy?.trim() || undefined,
    });
    return response.data;
  },

  async updateDomainProfileAgentTypes(
    modelId: string,
    payload: DomainProfileAgentTypesUpdateRequest
  ): Promise<DomainProfilesWorkspaceResponse> {
    const response = await api.put<DomainProfilesWorkspaceResponse>(
      `/agentops/domain-profiles/${modelId}/agent-types`,
      { ...payload, updatedBy: payload.updatedBy?.trim() || undefined }
    );
    return response.data;
  },

  async upsertDomainProfileEnvironmentOverride(
    modelVersionId: string,
    payload: DomainProfileEnvironmentOverrideRequest
  ): Promise<DomainProfilesWorkspaceResponse> {
    const response = await api.put<DomainProfilesWorkspaceResponse>(
      `/agentops/domain-profiles/versions/${modelVersionId}/environment-overrides`,
      { ...payload, updatedBy: payload.updatedBy?.trim() || undefined }
    );
    return response.data;
  },

  async createEvaluationModel(payload: {
    projectId?: string | null;
    name: string;
    description?: string;
    applicabilityScope?: string;
    responseLanguage?: string;
    profileKind?: string;
    starred?: boolean;
    createdBy?: string;
  }): Promise<EvaluationModelSummaryResponse> {
    const response = await api.post<EvaluationModelSummaryResponse>('/agentops/evaluation-models', payload);
    return response.data;
  },

  async updateEvaluationModelStarred(
    modelId: string,
    payload: { starred: boolean; updatedBy?: string }
  ): Promise<EvaluationModelSummaryResponse> {
    const response = await api.patch<EvaluationModelSummaryResponse>(
      `/agentops/evaluation-models/${modelId}/starred`,
      { ...payload, updatedBy: payload.updatedBy?.trim() || undefined }
    );
    return response.data;
  },

  async getEvaluationModelVersions(modelId: string): Promise<EvaluationModelVersionResponse[]> {
    const response = await api.get<EvaluationModelVersionResponse[]>(`/agentops/evaluation-models/${modelId}/versions`);
    return response.data;
  },

  async getEvaluationModelRules(modelVersionId: string): Promise<EvaluationModelRuleResponse[]> {
    const response = await api.get<EvaluationModelRuleResponse[]>(
      `/agentops/evaluation-models/versions/${modelVersionId}/rules`
    );
    return response.data;
  },

  async getEvaluationModelConfiguration(modelVersionId: string): Promise<EvaluationModelConfigurationResponse> {
    const response = await api.get<EvaluationModelConfigurationResponse>(
      `/agentops/evaluation-models/versions/${modelVersionId}/configuration`
    );
    return response.data;
  },

  async getNormalizationWorkbench(query: NormalizationWorkbenchQuery = {}): Promise<NormalizationWorkbenchResponse> {
    const response = await api.get<NormalizationWorkbenchResponse>('/agentops/normalization/workbench', {
      params: stripEmpty(query),
    });
    return response.data;
  },

  async simulateNormalizationWorkbench(
    payload: NormalizationWorkbenchSimulationRequest
  ): Promise<NormalizationWorkbenchSimulationResponse> {
    const response = await api.post<NormalizationWorkbenchSimulationResponse>(
      '/agentops/normalization/workbench/simulate',
      payload
    );
    return response.data;
  },

  async saveNormalizationWorkbench(
    payload: NormalizationWorkbenchSaveRequest
  ): Promise<NormalizationWorkbenchResponse> {
    const response = await api.put<NormalizationWorkbenchResponse>(
      '/agentops/normalization/workbench',
      { ...payload, updatedBy: payload.updatedBy?.trim() || undefined }
    );
    return response.data;
  },

  async getEvaluationModelHistory(modelVersionId: string): Promise<EvaluationModelHistoryResponse> {
    const response = await api.get<EvaluationModelHistoryResponse>(
      `/agentops/evaluation-models/versions/${modelVersionId}/history`
    );
    return response.data;
  },

  async getPolicyPreview(modelVersionId: string, query: PolicyPreviewQuery = {}): Promise<PolicyPreviewResponse> {
    const response = await api.get<PolicyPreviewResponse>(
      `/agentops/evaluation-models/versions/${modelVersionId}/policy-preview`,
      { params: stripEmpty(query) }
    );
    return response.data;
  },

  async compareEvaluationModelVersions(
    leftVersionId: string,
    rightVersionId: string
  ): Promise<EvaluationModelVersionCompareResponse> {
    const response = await api.get<EvaluationModelVersionCompareResponse>('/agentops/evaluation-models/versions/compare', {
      params: { leftVersionId, rightVersionId },
    });
    return response.data;
  },

  async compareEvaluationProfiles(
    query: EvaluationProfileComparisonQuery
  ): Promise<EvaluationProfileComparisonResponse> {
    const params = new URLSearchParams();
    query.modelVersionIds.forEach((modelVersionId) => {
      if (modelVersionId) {
        params.append('modelVersionIds', modelVersionId);
      }
    });
    if (query.projectId) {
      params.set('projectId', query.projectId);
    }
    if (query.baselineModelVersionId) {
      params.set('baselineModelVersionId', query.baselineModelVersionId);
    }
    if (query.runId) {
      params.set('runId', query.runId);
    }
    if (query.environment) {
      params.set('environment', query.environment);
    }
    if (query.differencesOnly !== undefined) {
      params.set('differencesOnly', String(query.differencesOnly));
    }
    if (query.includeInactive !== undefined) {
      params.set('includeInactive', String(query.includeInactive));
    }
    const response = await api.get<EvaluationProfileComparisonResponse>(
      `/agentops/evaluation-profiles/compare?${params.toString()}`
    );
    return response.data;
  },

  async rebalanceEvaluationModelWeights(
    modelVersionId: string,
    payload: WeightRebalanceRequest = {}
  ): Promise<EvaluationModelValidationResponse> {
    const response = await api.post<EvaluationModelValidationResponse>(
      `/agentops/evaluation-models/versions/${modelVersionId}/rebalance`,
      { ...payload, updatedBy: payload.updatedBy?.trim() || undefined }
    );
    return response.data;
  },

  async revertEvaluationModelDraft(modelVersionId: string, requestedBy?: string): Promise<EvaluationModelVersionResponse> {
    const response = await api.post<EvaluationModelVersionResponse>(
      withQueryString(`/agentops/evaluation-models/versions/${modelVersionId}/revert-to-source`, { requestedBy })
    );
    return response.data;
  },

  async createEvaluationModelVersion(
    modelId: string,
    payload: { version: string; sourceVersionId?: string | null; createdBy?: string }
  ): Promise<EvaluationModelVersionResponse> {
    const response = await api.post<EvaluationModelVersionResponse>(
      `/agentops/evaluation-models/${modelId}/versions`,
      payload
    );
    return response.data;
  },

  async updateEvaluationModelVersion(
    modelVersionId: string,
    payload: EvaluationModelVersionParametersDraft
  ): Promise<EvaluationModelVersionResponse> {
    const response = await api.put<EvaluationModelVersionResponse>(
      `/agentops/evaluation-models/versions/${modelVersionId}`,
      {
        formula: payload.formula,
        verdictPassThreshold: Number(payload.verdictPassThreshold),
        verdictWarnThreshold: Number(payload.verdictWarnThreshold),
        verdictFailThreshold: Number(payload.verdictFailThreshold),
        verdictTargetThreshold: payload.verdictTargetThreshold?.trim()
          ? Number(payload.verdictTargetThreshold)
          : undefined,
        verdictExcellentThreshold: payload.verdictExcellentThreshold?.trim()
          ? Number(payload.verdictExcellentThreshold)
          : undefined,
        normalizationConfig: {
          normalizationEnabled: payload.normalizationEnabled,
          weightingEnabled: payload.weightingEnabled,
          missingDataPolicy: payload.missingDataPolicy,
          roundingScale: Number(payload.roundingScale),
          partialImpactFactor: Number(payload.partialImpactFactor),
        },
        updatedBy: payload.updatedBy?.trim() || undefined,
      }
    );
    return response.data;
  },

  async bulkUpdateEvaluationModelRules(
    modelVersionId: string,
    payload: {
      metricIds?: string[];
      included?: boolean;
      hardGate?: boolean;
      aggregation?: string;
      scenarioTypes?: string[];
      impactMode?: string;
      impactWeightFactor?: number;
      normalizationEnabled?: boolean;
      normalizationOverride?: string | null;
      weightPercent?: number;
      hardGateAction?: string;
      severity?: string;
      updatedBy?: string;
    }
  ): Promise<EvaluationModelValidationResponse> {
    const response = await api.patch<EvaluationModelValidationResponse>(
      `/agentops/evaluation-models/versions/${modelVersionId}/rules/bulk`,
      { ...payload, updatedBy: payload.updatedBy?.trim() || undefined }
    );
    return response.data;
  },

  async updateEvaluationModelRules(
    modelVersionId: string,
    rules: MetricRuleRequest[],
    updatedBy?: string
  ): Promise<EvaluationModelValidationResponse> {
    const response = await api.put<EvaluationModelValidationResponse>(
      `/agentops/evaluation-models/versions/${modelVersionId}/rules`,
      { rules, updatedBy: updatedBy?.trim() || undefined }
    );
    return response.data;
  },

  async updateEvaluationModelGroupRules(
    modelVersionId: string,
    groupRules: MetricGroupRuleRequest[],
    updatedBy?: string
  ): Promise<EvaluationModelValidationResponse> {
    const response = await api.put<EvaluationModelValidationResponse>(
      `/agentops/evaluation-models/versions/${modelVersionId}/group-rules`,
      { groupRules, updatedBy: updatedBy?.trim() || undefined }
    );
    return response.data;
  },

  async bulkUpdateEvaluationModelGroupRules(
    modelVersionId: string,
    payload: {
      groupIds?: string[];
      included?: boolean;
      hardGate?: boolean;
      aggregation?: string;
      scenarioTypes?: string[];
      impactMode?: string;
      impactWeightFactor?: number;
      normalizationEnabled?: boolean;
      normalizationOverride?: string | null;
      weightPercent?: number;
      hardGateAction?: string;
      severity?: string;
      updatedBy?: string;
    }
  ): Promise<EvaluationModelValidationResponse> {
    const response = await api.patch<EvaluationModelValidationResponse>(
      `/agentops/evaluation-models/versions/${modelVersionId}/group-rules/bulk`,
      { ...payload, updatedBy: payload.updatedBy?.trim() || undefined }
    );
    return response.data;
  },

  async validateEvaluationModelVersion(modelVersionId: string, requestedBy?: string): Promise<EvaluationModelValidationResponse> {
    const response = await api.post<EvaluationModelValidationResponse>(
      withQueryString(`/agentops/evaluation-models/versions/${modelVersionId}/validate`, { requestedBy })
    );
    return response.data;
  },

  async publishEvaluationModelVersion(modelVersionId: string, requestedBy?: string): Promise<EvaluationModelVersionResponse> {
    const response = await api.post<EvaluationModelVersionResponse>(
      withQueryString(`/agentops/evaluation-models/versions/${modelVersionId}/publish`, { requestedBy })
    );
    return response.data;
  },

  async simulateScore(
    modelVersionId: string,
    payload: ScoringSimulationRequest
  ): Promise<ScoringSimulationResponse> {
    const response = await api.post<ScoringSimulationResponse>(
      `/agentops/evaluation-models/versions/${modelVersionId}/simulate`,
      payload
    );
    return response.data;
  },

  async simulateMetricDomain(
    domainCode: string,
    payload: ScoringSimulationRequest
  ): Promise<ScoringSimulationResponse> {
    const response = await api.post<ScoringSimulationResponse>(
      `/agentops/metric-domains/${domainCode}/simulate`,
      payload
    );
    return response.data;
  },

  async runWhatIfSimulation(
    modelVersionId: string,
    payload: WhatIfSimulationRequest
  ): Promise<WhatIfSimulationResponse> {
    const response = await api.post<WhatIfSimulationResponse>(
      `/agentops/evaluation-models/versions/${modelVersionId}/what-if`,
      payload
    );
    return response.data;
  },

  async saveWhatIfScenario(
    modelVersionId: string,
    payload: WhatIfScenarioRequest
  ): Promise<WhatIfScenarioResponse> {
    const response = await api.post<WhatIfScenarioResponse>(
      `/agentops/evaluation-models/versions/${modelVersionId}/what-if/scenarios`,
      payload
    );
    return response.data;
  },

  async listWhatIfScenarios(
    modelVersionId: string,
    query: { projectId?: string; agentName?: string; createdBy?: string } = {}
  ): Promise<WhatIfScenarioResponse[]> {
    const response = await api.get<WhatIfScenarioResponse[]>(
      `/agentops/evaluation-models/versions/${modelVersionId}/what-if/scenarios`,
      { params: stripEmpty(query) }
    );
    return response.data;
  },

  async getWhatIfScenario(scenarioId: string): Promise<WhatIfScenarioResponse> {
    const response = await api.get<WhatIfScenarioResponse>(
      `/agentops/evaluation-models/what-if/scenarios/${scenarioId}`
    );
    return response.data;
  },

  async getMetricLibraryTemplates(): Promise<MetricLibraryTemplateResponse[]> {
    const response = await api.get<MetricLibraryTemplateResponse[]>('/agentops/metric-library/templates');
    return response.data;
  },

  async applyMetricLibraryTemplate(
    templateId: string,
    payload: { projectId?: string | null; modelName: string; createdBy?: string; publish: boolean }
  ): Promise<EvaluationModelSummaryResponse> {
    const response = await api.post<EvaluationModelSummaryResponse>(
      `/agentops/metric-library/templates/${templateId}/apply`,
      payload
    );
    return response.data;
  },

  async cloneMetricLibraryTemplate(
    templateId: string,
    payload: { code?: string; name?: string; description?: string; createdBy?: string }
  ): Promise<MetricLibraryTemplateResponse> {
    const response = await api.post<MetricLibraryTemplateResponse>(
      `/agentops/metric-library/templates/${templateId}/clone`,
      payload
    );
    return response.data;
  },

  async compareMetricLibraryTemplates(
    leftTemplateId: string,
    rightTemplateId: string
  ): Promise<MetricLibraryTemplateComparisonResponse> {
    const response = await api.get<MetricLibraryTemplateComparisonResponse>('/agentops/metric-library/templates/compare', {
      params: { leftTemplateId, rightTemplateId },
    });
    return response.data;
  },

  async getAgentEvaluationOverview(query: AgentEvaluationQuery = {}): Promise<AgentEvaluationOverviewResponse> {
    const response = await api.get<AgentEvaluationOverviewResponse>('/agentops/agents/evaluation-overview', {
      params: stripEmpty(query),
    });
    return response.data;
  },

  async getAgentMetricsDashboard(query: AgentMetricsDashboardQuery = {}): Promise<AgentMetricsDashboardResponse> {
    const response = await api.get<AgentMetricsDashboardResponse>('/agentops/agents/metrics-dashboard', {
      params: stripEmpty(query),
    });
    return response.data;
  },

  async getTrendsDriftDashboard(query: TrendsDriftDashboardQuery = {}): Promise<TrendsDriftDashboardResponse> {
    const response = await api.get<TrendsDriftDashboardResponse>('/agentops/agents/trends-drift-dashboard', {
      params: stripEmpty(query),
    });
    return response.data;
  },

  async startAgentMetricsEvaluationRuns(payload: AgentMetricsEvaluationRunRequest): Promise<AgentMetricsEvaluationRunResponse> {
    const response = await api.post<AgentMetricsEvaluationRunResponse>(
      '/agentops/agents/metrics-dashboard/evaluation-runs',
      stripEmpty(payload)
    );
    return response.data;
  },

  async getSourceHealth(query: SourceHealthQuery = {}): Promise<SourceHealthResponse> {
    const response = await api.get<SourceHealthResponse>('/agentops/source-health', {
      params: stripEmpty(withCanonicalDomainParams(query)),
    });
    return response.data;
  },

  async getSignalCoverageMatrix(query: SignalCoverageMatrixQuery = {}): Promise<SignalCoverageMatrixResponse> {
    const response = await api.get<SignalCoverageMatrixResponse>('/agentops/signal-coverage-matrix', {
      params: stripEmpty(withCanonicalDomainParams(query)),
    });
    return response.data;
  },

  async getSignalDomainUsageMatrix(query: SignalDomainUsageMatrixQuery = {}): Promise<SignalDomainUsageMatrixResponse> {
    const response = await api.get<SignalDomainUsageMatrixResponse>('/agentops/signal-domain-usage-matrix', {
      params: stripEmpty(withCanonicalDomainParams(query)),
    });
    return response.data;
  },

  async updateSignalDomainUsageCell(payload: SignalDomainUsageUpdateRequest): Promise<SignalDomainUsageMatrixResponse['rows'][number]['cells'][number]> {
    const response = await api.put<SignalDomainUsageMatrixResponse['rows'][number]['cells'][number]>(
      '/agentops/signal-domain-usage-matrix/cells',
      withCanonicalDomainPayload(payload)
    );
    return response.data;
  },

  async recordReviewerInput(runId: string, payload: ReviewerInputRequest): Promise<ReviewerInputResponse> {
    const response = await api.post<ReviewerInputResponse>(`/agentops/runs/${runId}/reviewer-input`, payload);
    return response.data;
  },

  async getRecommendations(query: RecommendationQuery = {}): Promise<RecommendationResponse[]> {
    const response = await api.get<RecommendationResponse[]>('/agentops/recommendations', {
      params: stripEmpty(query),
    });
    return response.data;
  },

  async createRecommendation(payload: RecommendationRequest): Promise<RecommendationResponse> {
    const response = await api.post<RecommendationResponse>('/agentops/recommendations', payload);
    return response.data;
  },

  async updateRecommendationStatus(
    recommendationId: string,
    payload: {
      status: 'open' | 'in_progress' | 'done' | 'dismissed';
      assignedTo?: string;
      dueAt?: string;
      actualImpact?: Record<string, unknown>;
      comment?: string;
      updatedBy?: string;
    }
  ): Promise<RecommendationResponse> {
    const response = await api.patch<RecommendationResponse>(`/agentops/recommendations/${recommendationId}/status`, payload);
    return response.data;
  },

  async getMetricNotes(query: MetricNoteQuery = {}): Promise<MetricNoteResponse[]> {
    const response = await api.get<MetricNoteResponse[]>('/agentops/metric-notes', {
      params: stripEmpty(query),
    });
    return response.data;
  },

  async createMetricNote(payload: MetricNoteRequest): Promise<MetricNoteResponse> {
    const response = await api.post<MetricNoteResponse>('/agentops/metric-notes', payload);
    return response.data;
  },

  async updateMetricNoteStatus(noteId: string, payload: { status: 'open' | 'resolved' | 'archived'; updatedBy?: string }): Promise<MetricNoteResponse> {
    const response = await api.patch<MetricNoteResponse>(`/agentops/metric-notes/${noteId}/status`, payload);
    return response.data;
  },

  async recalculateSourceHealth(): Promise<number> {
    const response = await api.post<number>('/agentops/source-health/recalculate');
    return response.data;
  },

};
