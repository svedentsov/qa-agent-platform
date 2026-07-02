import { agentOpsGovernanceAgentDashboardsApi } from './agentOpsGovernanceAgentDashboardsApi';
import { agentOpsGovernanceAlertsEscalationsApi } from './agentOpsGovernanceAlertsEscalationsApi';
import { agentOpsGovernanceCitationAuditApi } from './agentOpsGovernanceCitationAuditApi';
import { agentOpsGovernanceDomainManagementApi } from './agentOpsGovernanceDomainManagementApi';
import { agentOpsGovernanceEvaluationModelsApi } from './agentOpsGovernanceEvaluationModelsApi';
import { agentOpsGovernanceEvaluationPanelApi } from './agentOpsGovernanceEvaluationPanelApi';
import { agentOpsGovernanceEvaluationProfileEditorApi } from './agentOpsGovernanceEvaluationProfileEditorApi';
import { agentOpsGovernanceEvidenceTraceApi } from './agentOpsGovernanceEvidenceTraceApi';
import { agentOpsGovernanceFailureDiagnosticsApi } from './agentOpsGovernanceFailureDiagnosticsApi';
import { agentOpsGovernanceMetricCatalogApi } from './agentOpsGovernanceMetricCatalogApi';
import { agentOpsGovernanceMetricLibraryApi } from './agentOpsGovernanceMetricLibraryApi';
import { agentOpsGovernanceMetricRelationsApi } from './agentOpsGovernanceMetricRelationsApi';
import { agentOpsGovernanceMetricRiskDashboardApi } from './agentOpsGovernanceMetricRiskDashboardApi';
import { agentOpsGovernanceNormalizationApi } from './agentOpsGovernanceNormalizationApi';
import { agentOpsGovernanceProfileComparisonApi } from './agentOpsGovernanceProfileComparisonApi';
import { agentOpsGovernanceRawSignalRegistryApi } from './agentOpsGovernanceRawSignalRegistryApi';
import { agentOpsGovernanceRecommendationsApi } from './agentOpsGovernanceRecommendationsApi';
import { agentOpsGovernanceRunMonitoringApi } from './agentOpsGovernanceRunMonitoringApi';
import { agentOpsGovernanceRunLineageInspectorApi } from './agentOpsGovernanceRunLineageInspectorApi';
import { agentOpsGovernanceRunReviewDetailsApi } from './agentOpsGovernanceRunReviewDetailsApi';
import { agentOpsGovernanceSecurityComplianceApi } from './agentOpsGovernanceSecurityComplianceApi';
import { agentOpsGovernanceSignalAnomaliesApi } from './agentOpsGovernanceSignalAnomaliesApi';
import { agentOpsGovernanceSignalContractsApi } from './agentOpsGovernanceSignalContractsApi';
import { agentOpsGovernanceSignalMetricMappingApi } from './agentOpsGovernanceSignalMetricMappingApi';
import { agentOpsGovernanceSignalQualityApi } from './agentOpsGovernanceSignalQualityApi';
import { agentOpsGovernanceSourceSignalsApi } from './agentOpsGovernanceSourceSignalsApi';
import { agentOpsGovernanceSupportQualityApi } from './agentOpsGovernanceSupportQualityApi';

export const agentOpsGovernanceApi = {
  ...agentOpsGovernanceSecurityComplianceApi,

  ...agentOpsGovernanceAgentDashboardsApi,

  ...agentOpsGovernanceMetricRelationsApi,

  ...agentOpsGovernanceMetricRiskDashboardApi,

  ...agentOpsGovernanceSignalAnomaliesApi,

  ...agentOpsGovernanceSignalMetricMappingApi,

  ...agentOpsGovernanceSignalQualityApi,

  ...agentOpsGovernanceAlertsEscalationsApi,

  ...agentOpsGovernanceSupportQualityApi,

  ...agentOpsGovernanceCitationAuditApi,

  ...agentOpsGovernanceRunLineageInspectorApi,

  ...agentOpsGovernanceRunMonitoringApi,

  ...agentOpsGovernanceRunReviewDetailsApi,

  ...agentOpsGovernanceEvidenceTraceApi,

  ...agentOpsGovernanceEvaluationPanelApi,

  ...agentOpsGovernanceFailureDiagnosticsApi,

  ...agentOpsGovernanceMetricCatalogApi,

  ...agentOpsGovernanceSignalContractsApi,

  ...agentOpsGovernanceRawSignalRegistryApi,

  ...agentOpsGovernanceEvaluationModelsApi,

  ...agentOpsGovernanceEvaluationProfileEditorApi,

  ...agentOpsGovernanceDomainManagementApi,

  ...agentOpsGovernanceNormalizationApi,

  ...agentOpsGovernanceProfileComparisonApi,

  ...agentOpsGovernanceMetricLibraryApi,

  ...agentOpsGovernanceSourceSignalsApi,

  ...agentOpsGovernanceRecommendationsApi,

};
