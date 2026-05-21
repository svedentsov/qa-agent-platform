import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { agentOpsGovernanceApi } from '../api/agentOpsGovernanceApi';
import type {
  AgentEvaluationQuery,
  AgentEvaluationPanelQuery,
  AlertsEscalationsAlertActionPayload,
  AlertsEscalationsChainPayload,
  AlertsEscalationsDryRunRequest,
  AlertsEscalationsRuleEnabledPayload,
  AlertsEscalationsRulePayload,
  AlertsEscalationsWorkspaceQuery,
  EvaluationAlertsDashboardQuery,
  AgentMetricsEvaluationRunRequest,
  AgentMetricsDashboardQuery,
  TrendsDriftDashboardQuery,
  DomainManagementDomainRequest,
  EvidenceLinkBulkReviewPayload,
  EvidenceLinkReviewPayload,
  EvidenceTraceQuery,
  DomainManagementFormulaSettingsRequest,
  DomainManagementGroupRulesUpdateRequest,
  DomainManagementMatrixQuery,
  DomainManagementMetricRulesUpdateRequest,
  DomainProfileAgentTypesUpdateRequest,
  DomainProfileCreateRequest,
  DomainProfileEnvironmentOverrideRequest,
  DomainProfilesWorkspaceQuery,
  MetricDomainOverviewQuery,
  MetricRiskDashboardQuery,
  MetricRiskDashboardRunsQuery,
  NormalizationWorkbenchQuery,
  NormalizationWorkbenchSaveRequest,
  NormalizationWorkbenchSimulationRequest,
  SignalAnomalyDashboardQuery,
  EvaluationProfileComparisonQuery,
  EvaluationProfileDraftSaveRequest,
  EvaluationProfileEditorWorkspaceQuery,
  FailureDiagnosticsQuery,
  FailureDiagnosticsRetryRequest,
  MetricDetailUpdatePayload,
  MetricCatalogQuery,
  MetricRelationsQuery,
  MetricsHubQuery,
  PolicyPreviewQuery,
  RecommendationQuery,
  RecommendationRequest,
  RawSignalRegistryQuery,
  ReviewerInputRequest,
  RunInspectorQuery,
  RunReviewDetailsQuery,
  RunLineageQuery,
  ScoringSimulationRequest,
  SignalCoverageMatrixQuery,
  SecurityComplianceDashboardQuery,
  SignalContractQuery,
  SignalContractValidationPayload,
  SignalDomainUsageMatrixQuery,
  SignalDomainUsageUpdateRequest,
  SignalMetricMappingQuery,
  SignalQualityRuleQuery,
  SourceHealthQuery,
  SupportQualityQuery,
  SupportQualityRunRequest,
  WhatIfScenarioRequest,
  WhatIfSimulationRequest,
  WeightRebalanceRequest,
} from '../types';

export const useMetricCatalog = () =>
  useQuery({
    queryKey: ['agentops', 'governance', 'metric-catalog'],
    queryFn: async () => {
      const [groups, metrics] = await Promise.all([
        agentOpsGovernanceApi.getMetricGroups(),
        agentOpsGovernanceApi.getMetricDefinitions(),
      ]);
      return { groups, metrics };
    },
  });

export const useSecurityComplianceDashboard = (query: SecurityComplianceDashboardQuery = {}) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'security-compliance-dashboard', query],
    queryFn: () => agentOpsGovernanceApi.getSecurityComplianceDashboard(query),
  });

export const useMetricCatalogSearch = (query: MetricCatalogQuery) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'metric-catalog-search', query],
    queryFn: () => agentOpsGovernanceApi.searchMetricCatalog(query),
  });

export const useMetricDetail = (metricId?: string) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'metric-detail', metricId],
    queryFn: () => agentOpsGovernanceApi.getMetricDetail(metricId as string),
    enabled: Boolean(metricId),
  });

export const useUpdateMetricDetail = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ metricId, payload }: { metricId: string; payload: MetricDetailUpdatePayload }) =>
      agentOpsGovernanceApi.updateMetricDetail(metricId, payload),
    onSuccess: (detail, variables) => {
      queryClient.setQueryData(['agentops', 'governance', 'metric-detail', variables.metricId], detail);
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'metric-catalog-search'] });
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'metric-catalog'] });
    },
  });
};

export const useSignalContracts = (query: SignalContractQuery = {}) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'signal-contracts', query],
    queryFn: () => agentOpsGovernanceApi.getSignalContracts(query),
  });

export const useSignalContractDetail = (contractId?: string) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'signal-contract-detail', contractId],
    queryFn: () => agentOpsGovernanceApi.getSignalContractDetail(contractId as string),
    enabled: Boolean(contractId),
  });

export const useSignalContractCompare = (contractId?: string, fromVersionId?: string | null, toVersionId?: string | null) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'signal-contract-compare', contractId, fromVersionId, toVersionId],
    queryFn: () => agentOpsGovernanceApi.compareSignalContractVersions(contractId as string, fromVersionId, toVersionId),
    enabled: Boolean(contractId),
  });

export const useValidateSignalContractPayload = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ versionId, payload }: { versionId: string; payload: SignalContractValidationPayload }) =>
      agentOpsGovernanceApi.validateSignalContractPayload(versionId, payload),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'signal-contract-detail'] });
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'signal-contracts'] });
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'signal-contract-compare'] });
    },
  });
};

export const useRawSignalRegistry = (query: RawSignalRegistryQuery) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'raw-signals', query],
    queryFn: () => agentOpsGovernanceApi.getRawSignals(query),
  });

export const useRawSignalDetail = (signalId?: string) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'raw-signal-detail', signalId],
    queryFn: () => agentOpsGovernanceApi.getRawSignalDetail(signalId as string),
    enabled: Boolean(signalId),
  });

export const useRawSignalFilters = () =>
  useQuery({
    queryKey: ['agentops', 'governance', 'raw-signal-filters'],
    queryFn: () => agentOpsGovernanceApi.getRawSignalFilters(),
  });

export const useEvaluationModels = (projectId?: string) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'evaluation-models', projectId ?? 'global'],
    queryFn: () => agentOpsGovernanceApi.getEvaluationModels(projectId),
  });

export const useEvaluationProfilePresets = () =>
  useQuery({
    queryKey: ['agentops', 'governance', 'evaluation-profile-presets'],
    queryFn: () => agentOpsGovernanceApi.getEvaluationProfilePresets(),
  });

export const useEvaluationProfileEditorWorkspace = (query: EvaluationProfileEditorWorkspaceQuery = {}) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'evaluation-profile-editor-workspace', query],
    queryFn: () => agentOpsGovernanceApi.getEvaluationProfileEditorWorkspace(query),
  });

export const useCreateEvaluationProfileDraft = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (payload: EvaluationProfileDraftSaveRequest) => agentOpsGovernanceApi.createEvaluationProfileDraft(payload),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'evaluation-profile-editor-workspace'] });
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'evaluation-models'] });
    },
  });
};

export const useSaveEvaluationProfileDraft = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ modelVersionId, payload }: { modelVersionId: string; payload: EvaluationProfileDraftSaveRequest }) =>
      agentOpsGovernanceApi.saveEvaluationProfileDraft(modelVersionId, payload),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'evaluation-profile-editor-workspace'] });
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'evaluation-model-configuration'] });
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'evaluation-models'] });
    },
  });
};

export const useApplyEvaluationProfilePreset = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ modelVersionId, presetCode, requestedBy }: { modelVersionId: string; presetCode: string; requestedBy?: string }) =>
      agentOpsGovernanceApi.applyEvaluationProfilePreset(modelVersionId, presetCode, requestedBy),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'evaluation-profile-editor-workspace'] });
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'evaluation-model-configuration'] });
    },
  });
};

export const usePublishEvaluationProfileDraft = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ modelVersionId, requestedBy }: { modelVersionId: string; requestedBy?: string }) =>
      agentOpsGovernanceApi.publishEvaluationProfileDraft(modelVersionId, requestedBy),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'evaluation-profile-editor-workspace'] });
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'evaluation-models'] });
    },
  });
};

export const useDomainProfilesWorkspace = (query: DomainProfilesWorkspaceQuery = {}) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'domain-profiles-workspace', query],
    queryFn: () => agentOpsGovernanceApi.getDomainProfilesWorkspace(query),
  });

export const useMetricDomainsOverview = (
  query: MetricDomainOverviewQuery = {},
  options: { enabled?: boolean } = {}
) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'metric-domains-overview', query],
    queryFn: () => agentOpsGovernanceApi.getMetricDomainsOverview(query),
    enabled: options.enabled ?? true,
  });

export const useDomainManagementMatrix = (query: DomainManagementMatrixQuery = {}) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'domain-management-matrix', query],
    queryFn: () => agentOpsGovernanceApi.getDomainManagementMatrix(query),
  });

export const useCreateDomainManagementDomain = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (payload: DomainManagementDomainRequest) => agentOpsGovernanceApi.createDomainManagementDomain(payload),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'domain-management-matrix'] });
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'domain-profiles-workspace'] });
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'metric-domains-overview'] });
    },
  });
};

export const useUpdateDomainManagementDomain = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ domainCode, payload }: { domainCode: string; payload: DomainManagementDomainRequest }) =>
      agentOpsGovernanceApi.updateDomainManagementDomain(domainCode, payload),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'domain-management-matrix'] });
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'domain-profiles-workspace'] });
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'metric-domains-overview'] });
    },
  });
};

export const useUpdateDomainManagementGroupRules = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ profileId, payload }: { profileId: string; payload: DomainManagementGroupRulesUpdateRequest }) =>
      agentOpsGovernanceApi.updateDomainManagementGroupRules(profileId, payload),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'domain-management-matrix'] });
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'domain-profiles-workspace'] });
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'evaluation-model-configuration'] });
    },
  });
};

export const useUpdateDomainManagementMetricRules = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ profileId, payload }: { profileId: string; payload: DomainManagementMetricRulesUpdateRequest }) =>
      agentOpsGovernanceApi.updateDomainManagementMetricRules(profileId, payload),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'domain-management-matrix'] });
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'domain-profiles-workspace'] });
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'evaluation-model-configuration'] });
    },
  });
};

export const useUpdateDomainManagementAgentTypes = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ profileId, payload }: { profileId: string; payload: DomainProfileAgentTypesUpdateRequest }) =>
      agentOpsGovernanceApi.updateDomainManagementAgentTypes(profileId, payload),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'domain-management-matrix'] });
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'domain-profiles-workspace'] });
    },
  });
};

export const useUpsertDomainManagementEnvironmentOverride = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ modelVersionId, payload }: { modelVersionId: string; payload: DomainProfileEnvironmentOverrideRequest }) =>
      agentOpsGovernanceApi.upsertDomainManagementEnvironmentOverride(modelVersionId, payload),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'domain-management-matrix'] });
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'domain-profiles-workspace'] });
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'evaluation-model-configuration'] });
    },
  });
};

export const useUpdateDomainManagementFormulaSettings = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ modelVersionId, payload }: { modelVersionId: string; payload: DomainManagementFormulaSettingsRequest }) =>
      agentOpsGovernanceApi.updateDomainManagementFormulaSettings(modelVersionId, payload),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'domain-management-matrix'] });
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'evaluation-model-configuration'] });
    },
  });
};

export const useCreateDomainProfile = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (payload: DomainProfileCreateRequest) => agentOpsGovernanceApi.createDomainProfile(payload),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'domain-profiles-workspace'] });
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'evaluation-models'] });
    },
  });
};

export const useUpdateDomainProfileAgentTypes = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ modelId, payload }: { modelId: string; payload: DomainProfileAgentTypesUpdateRequest }) =>
      agentOpsGovernanceApi.updateDomainProfileAgentTypes(modelId, payload),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'domain-profiles-workspace'] });
    },
  });
};

export const useUpsertDomainProfileEnvironmentOverride = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ modelVersionId, payload }: { modelVersionId: string; payload: DomainProfileEnvironmentOverrideRequest }) =>
      agentOpsGovernanceApi.upsertDomainProfileEnvironmentOverride(modelVersionId, payload),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'domain-profiles-workspace'] });
    },
  });
};

export const useEvaluationModelVersions = (modelId?: string) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'evaluation-model-versions', modelId],
    queryFn: () => agentOpsGovernanceApi.getEvaluationModelVersions(modelId as string),
    enabled: Boolean(modelId),
    placeholderData: undefined,
  });

export const useEvaluationModelRules = (modelVersionId?: string) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'evaluation-model-rules', modelVersionId],
    queryFn: () => agentOpsGovernanceApi.getEvaluationModelRules(modelVersionId as string),
    enabled: Boolean(modelVersionId),
    placeholderData: undefined,
  });

export const useEvaluationModelConfiguration = (modelVersionId?: string) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'evaluation-model-configuration', modelVersionId],
    queryFn: () => agentOpsGovernanceApi.getEvaluationModelConfiguration(modelVersionId as string),
    enabled: Boolean(modelVersionId),
    placeholderData: undefined,
  });

export const useNormalizationWorkbench = (query: NormalizationWorkbenchQuery = {}) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'normalization-workbench', query],
    queryFn: () => agentOpsGovernanceApi.getNormalizationWorkbench(query),
  });

export const useRunNormalizationWorkbenchSimulation = () =>
  useMutation({
    mutationFn: (payload: NormalizationWorkbenchSimulationRequest) =>
      agentOpsGovernanceApi.simulateNormalizationWorkbench(payload),
  });

export const useSaveNormalizationWorkbench = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (payload: NormalizationWorkbenchSaveRequest) =>
      agentOpsGovernanceApi.saveNormalizationWorkbench(payload),
    onSuccess: (response) => {
      queryClient.setQueryData(
        ['agentops', 'governance', 'normalization-workbench', {
          modelVersionId: response.modelVersionId,
          projectId: undefined,
          distributionDays: 30,
        }],
        response
      );
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'normalization-workbench'] });
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'evaluation-model-configuration'] });
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'evaluation-model-versions'] });
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'metrics-hub'] });
    },
  });
};

export const useEvaluationModelHistory = (modelVersionId?: string) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'evaluation-model-history', modelVersionId],
    queryFn: () => agentOpsGovernanceApi.getEvaluationModelHistory(modelVersionId as string),
    enabled: Boolean(modelVersionId),
    placeholderData: undefined,
  });

export const usePolicyPreview = (modelVersionId?: string, query: PolicyPreviewQuery = {}) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'policy-preview', modelVersionId, query],
    queryFn: () => agentOpsGovernanceApi.getPolicyPreview(modelVersionId as string, query),
    enabled: Boolean(modelVersionId),
    placeholderData: undefined,
  });

export const useUpdateEvaluationModelStarred = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ modelId, starred, updatedBy }: { modelId: string; starred: boolean; updatedBy?: string }) =>
      agentOpsGovernanceApi.updateEvaluationModelStarred(modelId, { starred, updatedBy }),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'evaluation-models'] });
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'evaluation-model-configuration'] });
    },
  });
};

export const useCompareEvaluationModelVersions = () =>
  useMutation({
    mutationFn: ({ leftVersionId, rightVersionId }: { leftVersionId: string; rightVersionId: string }) =>
      agentOpsGovernanceApi.compareEvaluationModelVersions(leftVersionId, rightVersionId),
  });

export const useEvaluationProfileComparison = (
  query: EvaluationProfileComparisonQuery,
  options: { enabled?: boolean } = {}
) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'evaluation-profile-comparison', query],
    queryFn: () => agentOpsGovernanceApi.compareEvaluationProfiles(query),
    enabled: (options.enabled ?? true) && query.modelVersionIds.length >= 2,
  });

export const useRebalanceEvaluationModelWeights = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ modelVersionId, payload }: { modelVersionId: string; payload?: WeightRebalanceRequest }) =>
      agentOpsGovernanceApi.rebalanceEvaluationModelWeights(modelVersionId, payload),
    onSuccess: (_result, variables) => {
      void queryClient.invalidateQueries({
        queryKey: ['agentops', 'governance', 'evaluation-model-configuration', variables.modelVersionId],
      });
      void queryClient.invalidateQueries({
        queryKey: ['agentops', 'governance', 'evaluation-model-history', variables.modelVersionId],
      });
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'policy-preview', variables.modelVersionId] });
    },
  });
};

export const useRevertEvaluationModelDraft = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ modelVersionId, requestedBy }: { modelVersionId: string; requestedBy?: string }) =>
      agentOpsGovernanceApi.revertEvaluationModelDraft(modelVersionId, requestedBy),
    onSuccess: (_result, variables) => {
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'evaluation-model-versions'] });
      void queryClient.invalidateQueries({
        queryKey: ['agentops', 'governance', 'evaluation-model-configuration', variables.modelVersionId],
      });
      void queryClient.invalidateQueries({
        queryKey: ['agentops', 'governance', 'evaluation-model-history', variables.modelVersionId],
      });
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'policy-preview', variables.modelVersionId] });
    },
  });
};

export const useWhatIfScenarios = (
  modelVersionId?: string,
  query: { projectId?: string; agentName?: string; createdBy?: string } = {}
) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'what-if-scenarios', modelVersionId, query],
    queryFn: () => agentOpsGovernanceApi.listWhatIfScenarios(modelVersionId as string, query),
    enabled: Boolean(modelVersionId),
    placeholderData: undefined,
  });

export const useWhatIfScenario = (scenarioId?: string) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'what-if-scenario', scenarioId],
    queryFn: () => agentOpsGovernanceApi.getWhatIfScenario(scenarioId as string),
    enabled: Boolean(scenarioId),
    placeholderData: undefined,
  });

export const useRunWhatIfSimulation = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ modelVersionId, payload }: { modelVersionId: string; payload: WhatIfSimulationRequest }) =>
      agentOpsGovernanceApi.runWhatIfSimulation(modelVersionId, payload),
    onSuccess: (result, variables) => {
      void queryClient.invalidateQueries({
        queryKey: ['agentops', 'governance', 'evaluation-model-configuration', variables.modelVersionId],
      });
      if (result.savedScenarioId) {
        void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'what-if-scenarios'] });
      }
    },
  });
};

export const useRunScoringSimulation = () =>
  useMutation({
    mutationFn: ({ modelVersionId, payload }: { modelVersionId: string; payload: ScoringSimulationRequest }) =>
      agentOpsGovernanceApi.simulateScore(modelVersionId, payload),
  });

export const useCreateMetricDomain = useCreateDomainManagementDomain;
export const useUpdateMetricDomain = useUpdateDomainManagementDomain;

export const useRunMetricDomainSimulation = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ domainCode, payload }: { domainCode: string; payload: ScoringSimulationRequest }) =>
      agentOpsGovernanceApi.simulateMetricDomain(domainCode, payload),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'metric-domains-overview'] });
    },
  });
};

export const useSaveWhatIfScenario = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ modelVersionId, payload }: { modelVersionId: string; payload: WhatIfScenarioRequest }) =>
      agentOpsGovernanceApi.saveWhatIfScenario(modelVersionId, payload),
    onSuccess: (_result, variables) => {
      void queryClient.invalidateQueries({
        queryKey: ['agentops', 'governance', 'what-if-scenarios', variables.modelVersionId],
      });
    },
  });
};

export const useMetricsHub = (query: MetricsHubQuery) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'metrics-hub', query],
    queryFn: () => agentOpsGovernanceApi.getMetricsHub(query),
  });

export const useMetricRelations = (query: MetricRelationsQuery) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'metric-relations', query],
    queryFn: () => agentOpsGovernanceApi.getMetricRelations(query),
  });

export const useMetricRiskDashboard = (metricCode?: string, query: MetricRiskDashboardQuery = {}) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'metric-risk-dashboard', metricCode, query],
    queryFn: () => agentOpsGovernanceApi.getMetricRiskDashboard(metricCode as string, query),
    enabled: Boolean(metricCode),
  });

export const useMetricRiskDashboardRuns = (
  metricCode?: string,
  query: MetricRiskDashboardRunsQuery = {},
  enabled = true
) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'metric-risk-dashboard-runs', metricCode, query],
    queryFn: () => agentOpsGovernanceApi.getMetricRiskDashboardRuns(metricCode as string, query),
    enabled: Boolean(metricCode) && enabled,
  });

export const useSignalAnomalyDashboard = (query: SignalAnomalyDashboardQuery = {}) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'signal-anomalies-dashboard', query],
    queryFn: () => agentOpsGovernanceApi.getSignalAnomalyDashboard(query),
  });

export const useSignalAnomalyDetails = (
  signalCode?: string,
  query: Omit<SignalAnomalyDashboardQuery, 'signalCode' | 'severity' | 'status' | 'limit'> = {},
  enabled = true
) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'signal-anomaly-details', signalCode, query],
    queryFn: () => agentOpsGovernanceApi.getSignalAnomalyDetails(signalCode as string, query),
    enabled: Boolean(signalCode) && enabled,
  });

export const useSignalAnomalyRuns = (
  signalCode?: string,
  query: Omit<SignalAnomalyDashboardQuery, 'signalCode' | 'severity' | 'status' | 'limit'> = {},
  enabled = true
) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'signal-anomaly-runs', signalCode, query],
    queryFn: () => agentOpsGovernanceApi.getSignalAnomalyRuns(signalCode as string, query),
    enabled: Boolean(signalCode) && enabled,
  });

export const useSignalMetricMappings = (query: SignalMetricMappingQuery) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'signal-metric-mappings', query],
    queryFn: () => agentOpsGovernanceApi.getSignalMetricMappings(query),
  });

export const useSignalMetricMappingFilters = (modelVersionId?: string) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'signal-metric-mapping-filters', modelVersionId ?? 'default'],
    queryFn: () => agentOpsGovernanceApi.getSignalMetricMappingFilters(modelVersionId),
  });

export const useSignalQualityRules = (query: SignalQualityRuleQuery) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'signal-quality-rules', query],
    queryFn: () => agentOpsGovernanceApi.getSignalQualityRules(query),
  });

export const useSignalQualityReferences = () =>
  useQuery({
    queryKey: ['agentops', 'governance', 'signal-quality-references'],
    queryFn: async () => {
      const [groups, profiles] = await Promise.all([
        agentOpsGovernanceApi.getSignalQualityRuleGroups(),
        agentOpsGovernanceApi.getSignalQualityProfiles(),
      ]);
      return { groups, profiles };
    },
  });

export const useSignalQualityHistory = (limit = 50) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'signal-quality-history', limit],
    queryFn: () => agentOpsGovernanceApi.getSignalQualityHistory(limit),
  });

export const useAlertsEscalationsWorkspace = (query: AlertsEscalationsWorkspaceQuery = {}) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'alerts-escalations-workspace', query],
    queryFn: () => agentOpsGovernanceApi.getAlertsEscalationsWorkspace(query),
  });

export const useEvaluationAlertsDashboard = (query: EvaluationAlertsDashboardQuery = {}) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'evaluation-alerts-dashboard', query],
    queryFn: () => agentOpsGovernanceApi.getEvaluationAlertsDashboard(query),
    refetchInterval: 15_000,
  });

export const useCreateAlertsEscalationsRule = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (payload: AlertsEscalationsRulePayload) => agentOpsGovernanceApi.createAlertsEscalationsRule(payload),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'alerts-escalations-workspace'] });
    },
  });
};

export const useUpdateAlertsEscalationsRule = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ ruleId, payload }: { ruleId: string; payload: AlertsEscalationsRulePayload }) =>
      agentOpsGovernanceApi.updateAlertsEscalationsRule(ruleId, payload),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'alerts-escalations-workspace'] });
    },
  });
};

export const useUpdateAlertsEscalationsRuleEnabled = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ ruleId, payload }: { ruleId: string; payload: AlertsEscalationsRuleEnabledPayload }) =>
      agentOpsGovernanceApi.updateAlertsEscalationsRuleEnabled(ruleId, payload),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'alerts-escalations-workspace'] });
    },
  });
};

export const useDryRunAlertsEscalationsRules = () =>
  useMutation({
    mutationFn: (payload: AlertsEscalationsDryRunRequest) =>
      agentOpsGovernanceApi.dryRunAlertsEscalationsRules(payload),
  });

export const useAcknowledgeAlert = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ alertId, payload }: { alertId: string; payload: AlertsEscalationsAlertActionPayload }) =>
      agentOpsGovernanceApi.acknowledgeAlert(alertId, payload),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'alerts-escalations-workspace'] });
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'evaluation-alerts-dashboard'] });
    },
  });
};

export const useResolveAlert = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ alertId, payload }: { alertId: string; payload: AlertsEscalationsAlertActionPayload }) =>
      agentOpsGovernanceApi.resolveAlert(alertId, payload),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'alerts-escalations-workspace'] });
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'evaluation-alerts-dashboard'] });
    },
  });
};

export const useCreateEvaluationAlertIncident = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ alertId, payload }: { alertId: string; payload: AlertsEscalationsAlertActionPayload }) =>
      agentOpsGovernanceApi.createEvaluationAlertIncident(alertId, payload),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'evaluation-alerts-dashboard'] });
    },
  });
};

export const useAssignAlert = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ alertId, payload }: { alertId: string; payload: AlertsEscalationsAlertActionPayload }) =>
      agentOpsGovernanceApi.assignAlert(alertId, payload),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'alerts-escalations-workspace'] });
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'evaluation-alerts-dashboard'] });
    },
  });
};

export const useSnoozeAlert = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ alertId, payload }: { alertId: string; payload: AlertsEscalationsAlertActionPayload }) =>
      agentOpsGovernanceApi.snoozeAlert(alertId, payload),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'alerts-escalations-workspace'] });
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'evaluation-alerts-dashboard'] });
    },
  });
};

export const useCommentAlert = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ alertId, payload }: { alertId: string; payload: AlertsEscalationsAlertActionPayload }) =>
      agentOpsGovernanceApi.commentAlert(alertId, payload),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'alerts-escalations-workspace'] });
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'evaluation-alerts-dashboard'] });
    },
  });
};

export const useCreateEscalationChain = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (payload: AlertsEscalationsChainPayload) =>
      agentOpsGovernanceApi.createEscalationChain(payload),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'alerts-escalations-workspace'] });
    },
  });
};

export const useUpdateEscalationChain = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ chainId, payload }: { chainId: string; payload: AlertsEscalationsChainPayload }) =>
      agentOpsGovernanceApi.updateEscalationChain(chainId, payload),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'alerts-escalations-workspace'] });
    },
  });
};

export const useSupportQuality = (query: SupportQualityQuery) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'support-quality', query],
    queryFn: () => agentOpsGovernanceApi.getSupportQuality(query),
  });

export const useRunLineage = (runId?: string, query: RunLineageQuery = {}) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'run-lineage', runId, query],
    queryFn: () => agentOpsGovernanceApi.getRunLineage(runId as string, query),
    enabled: Boolean(runId),
  });

export const useRunInspector = (runId?: string, query: RunInspectorQuery = {}) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'run-inspector', runId, query],
    queryFn: () => agentOpsGovernanceApi.getRunInspector(runId as string, query),
    enabled: Boolean(runId),
  });

export const useRunReviewDetails = (runId?: string, query: RunReviewDetailsQuery = {}) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'run-review-details', runId, query],
    queryFn: () => agentOpsGovernanceApi.getRunReviewDetails(runId as string, query),
    enabled: Boolean(runId),
  });

export const useEvidenceTrace = (runId?: string, query: EvidenceTraceQuery = {}) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'evidence-trace', runId, query],
    queryFn: () => agentOpsGovernanceApi.getEvidenceTrace(runId as string, query),
    enabled: Boolean(runId),
  });

export const useUpdateEvidenceLinkReview = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ runId, linkId, payload }: { runId: string; linkId: string; payload: EvidenceLinkReviewPayload }) =>
      agentOpsGovernanceApi.updateEvidenceLinkReview(runId, linkId, payload),
    onSuccess: (_result, variables) => {
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'evidence-trace', variables.runId] });
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'run-review-details', variables.runId] });
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'run-lineage', variables.runId] });
    },
  });
};

export const useBulkUpdateEvidenceLinkReview = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ runId, payload }: { runId: string; payload: EvidenceLinkBulkReviewPayload }) =>
      agentOpsGovernanceApi.bulkUpdateEvidenceLinkReview(runId, payload),
    onSuccess: (_result, variables) => {
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'evidence-trace', variables.runId] });
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'run-review-details', variables.runId] });
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'run-lineage', variables.runId] });
    },
  });
};

export const useAgentEvaluationPanel = (runId?: string, query: AgentEvaluationPanelQuery = {}) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'agent-evaluation-panel', runId, query],
    queryFn: () => agentOpsGovernanceApi.getAgentEvaluationPanel(runId as string, query),
    enabled: Boolean(runId),
  });

export const useFailureDiagnostics = (runId?: string, query: FailureDiagnosticsQuery = {}) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'failure-diagnostics', runId, query],
    queryFn: () => agentOpsGovernanceApi.getFailureDiagnostics(runId as string, query),
    enabled: Boolean(runId),
  });

export const useRetryFailureDiagnosticsRun = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ runId, payload }: { runId: string; payload: FailureDiagnosticsRetryRequest }) =>
      agentOpsGovernanceApi.retryFailureDiagnosticsRun(runId, payload),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'failure-diagnostics'] });
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'support-quality'] });
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'agent-evaluation-panel'] });
    },
  });
};

export const useMetricLibraryTemplates = () =>
  useQuery({
    queryKey: ['agentops', 'governance', 'metric-library-templates'],
    queryFn: () => agentOpsGovernanceApi.getMetricLibraryTemplates(),
  });

export const useAgentEvaluationOverview = (query: AgentEvaluationQuery) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'agent-evaluation-overview', query],
    queryFn: () => agentOpsGovernanceApi.getAgentEvaluationOverview(query),
  });

export const useAgentMetricsDashboard = (query: AgentMetricsDashboardQuery) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'agent-metrics-dashboard', query],
    queryFn: () => agentOpsGovernanceApi.getAgentMetricsDashboard(query),
  });

export const useTrendsDriftDashboard = (query: TrendsDriftDashboardQuery) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'trends-drift-dashboard', query],
    queryFn: () => agentOpsGovernanceApi.getTrendsDriftDashboard(query),
  });

export const useStartAgentMetricsEvaluationRuns = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (payload: AgentMetricsEvaluationRunRequest) => agentOpsGovernanceApi.startAgentMetricsEvaluationRuns(payload),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'agent-metrics-dashboard'] });
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'support-quality'] });
    },
  });
};

export const useStartSupportQualityRun = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (payload: SupportQualityRunRequest) => agentOpsGovernanceApi.startSupportQualityRun(payload),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'agent-metrics-dashboard'] });
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'support-quality'] });
    },
  });
};

export const useSourceHealth = (query: SourceHealthQuery) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'source-health', query],
    queryFn: () => agentOpsGovernanceApi.getSourceHealth(query),
  });

export const useSignalCoverageMatrix = (query: SignalCoverageMatrixQuery) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'signal-coverage-matrix', query],
    queryFn: () => agentOpsGovernanceApi.getSignalCoverageMatrix(query),
  });

export const useSignalDomainUsageMatrix = (query: SignalDomainUsageMatrixQuery) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'signal-domain-usage-matrix', query],
    queryFn: () => agentOpsGovernanceApi.getSignalDomainUsageMatrix(query),
  });

export const useUpdateSignalDomainUsageCell = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (payload: SignalDomainUsageUpdateRequest) => agentOpsGovernanceApi.updateSignalDomainUsageCell(payload),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'signal-domain-usage-matrix'] });
    },
  });
};

export const useRecordReviewerInput = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ runId, payload }: { runId: string; payload: ReviewerInputRequest }) =>
      agentOpsGovernanceApi.recordReviewerInput(runId, payload),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'signal-coverage-matrix'] });
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'run-inspector'] });
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'run-review-details'] });
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'source-health'] });
    },
  });
};

export const useAgentOpsRecommendations = (query: RecommendationQuery) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'recommendations', query],
    queryFn: () => agentOpsGovernanceApi.getRecommendations(query),
  });

export const useCreateAgentOpsRecommendation = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (payload: RecommendationRequest) => agentOpsGovernanceApi.createRecommendation(payload),
    onSuccess: (recommendation) => {
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'recommendations'] });
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'agent-evaluation-panel'] });
      if (recommendation.metricId) {
        void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'metric-risk-dashboard'] });
      }
    },
  });
};
