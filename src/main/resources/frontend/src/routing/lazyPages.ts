import {lazy, type ComponentType, type LazyExoticComponent} from 'react';
import {loadRouteModuleWithRecovery} from './routeModuleRecovery';

type PageComponent = ComponentType<any>;

/**
 * Keeps route modules behind an actual dynamic-import boundary while preserving
 * the props of their named React component export.
 */
const lazyNamedPage = <Module extends object, ExportName extends keyof Module>(
    load: () => Promise<Module>,
    exportName: ExportName,
): LazyExoticComponent<Extract<Module[ExportName], PageComponent>> => {
    type Page = Extract<Module[ExportName], PageComponent>;

    return lazy(async () => {
        const loadedModule = await loadRouteModuleWithRecovery(load);
        const page = loadedModule[exportName] as Page;
        if (!page) {
            throw new Error(`Route module does not export ${String(exportName)}`);
        }
        return {default: page};
    });
};

export const WelcomePage = lazyNamedPage(() => import('../pages/WelcomePage'), 'WelcomePage');
export const DocsPage = lazyNamedPage(() => import('../pages/DocsPage'), 'DocsPage');
export const ChatPage = lazyNamedPage(() => import('../features/chat/ChatPage'), 'ChatPage');
export const DesignSystemPage = lazyNamedPage(() => import('../features/design-system/DesignSystemPage'), 'DesignSystemPage');

export const AgentsPage = lazyNamedPage(() => import('../features/agents/AgentsPage'), 'AgentsPage');
export const AgentBuilderPage = lazyNamedPage(() => import('../features/agents/builder/AgentBuilderPage'), 'AgentBuilderPage');
export const AgentHistoryPage = lazyNamedPage(() => import('../features/agents/AgentHistoryPage'), 'AgentHistoryPage');
export const AgentTestbenchPage = lazyNamedPage(() => import('../features/agents/testbench/AgentTestbenchPage'), 'AgentTestbenchPage');
export const AgentDraftTestbenchPage = lazyNamedPage(() => import('../features/agents/testbench/AgentDraftTestbenchPage'), 'AgentDraftTestbenchPage');

export const AIAgentTestingPage = lazyNamedPage(() => import('../features/ai-agent-testing/AIAgentTestingPage'), 'AIAgentTestingPage');
export const AIAgentTestingRunDetailPage = lazyNamedPage(() => import('../features/ai-agent-testing/AIAgentTestingRunDetailPage'), 'AIAgentTestingRunDetailPage');
export const AIAgentTestingComparePage = lazyNamedPage(() => import('../features/ai-agent-testing/AIAgentTestingComparePage'), 'AIAgentTestingComparePage');
export const AIAgentTestingScenariosPage = lazyNamedPage(() => import('../features/ai-agent-testing/AIAgentTestingScenariosPage'), 'AIAgentTestingScenariosPage');
export const AIAgentTestingScenarioDetailPage = lazyNamedPage(() => import('../features/ai-agent-testing/AIAgentTestingScenarioDetailPage'), 'AIAgentTestingScenarioDetailPage');
export const AIAgentTestingRuntimeDiagnosticsPage = lazyNamedPage(() => import('../features/ai-agent-testing/AIAgentTestingRuntimeDiagnosticsPage'), 'AIAgentTestingRuntimeDiagnosticsPage');
export const AgentRuntimeTaskBoardPage = lazyNamedPage(() => import('../features/ai-agent-testing/AgentRuntimeTaskBoardPage'), 'AgentRuntimeTaskBoardPage');
export const AgentTaskWorkspacesPage = lazyNamedPage(() => import('../features/ai-agent-testing/AgentTaskWorkspacesPage'), 'AgentTaskWorkspacesPage');
export const AgentRuntimeTrajectoriesPage = lazyNamedPage(() => import('../features/ai-agent-testing/AgentRuntimeTrajectoriesPage'), 'AgentRuntimeTrajectoriesPage');
export const AgentPostRunReviewsPage = lazyNamedPage(() => import('../features/ai-agent-testing/AgentPostRunReviewsPage'), 'AgentPostRunReviewsPage');
export const PushQualityPage = lazyNamedPage(() => import('../features/push-quality/PushQualityPage'), 'PushQualityPage');
export const PushProfileBuilderPage = lazyNamedPage(() => import('../features/push-quality/PushProfileBuilderPage'), 'PushProfileBuilderPage');
export const PushEvaluatorLibraryPage = lazyNamedPage(() => import('../features/push-quality/PushEvaluatorLibraryPage'), 'PushEvaluatorLibraryPage');
export const PushEvaluatorDetailPage = lazyNamedPage(() => import('../features/push-quality/PushEvaluatorDetailPage'), 'PushEvaluatorDetailPage');
export const PushEvaluatorQualityComparisonPage = lazyNamedPage(() => import('../features/push-quality/PushEvaluatorQualityComparisonPage'), 'PushEvaluatorQualityComparisonPage');
export const PushQualityAnnotationPage = lazyNamedPage(() => import('../features/push-quality/PushQualityAnnotationPage'), 'PushQualityAnnotationPage');
export const PushQualityAnnotationBatchesPage = lazyNamedPage(() => import('../features/push-quality/PushQualityAnnotationBatchesPage'), 'PushQualityAnnotationBatchesPage');
export const PushDatasetsPage = lazyNamedPage(() => import('../features/push-quality/PushDatasetsPage'), 'PushDatasetsPage');
export const PushGoldenProgramPage = lazyNamedPage(() => import('../features/push-quality/PushGoldenProgramPage'), 'PushGoldenProgramPage');
export const PushQualityRowNextPage = lazyNamedPage(() => import('../features/push-quality/PushQualityRowNextPage'), 'PushQualityRowNextPage');
export const PushAuditTriagePage = lazyNamedPage(() => import('../features/push-quality/PushAuditTriagePage'), 'PushAuditTriagePage');
export const PushOperationalDashboardPage = lazyNamedPage(() => import('../features/push-quality/PushOperationalDashboardPage'), 'PushOperationalDashboardPage');
export const PushOperationsOverviewPage = lazyNamedPage(() => import('../features/push-quality/PushOperationsOverviewPage'), 'PushOperationsOverviewPage');
export const PushQualityControlRoomPage = lazyNamedPage(() => import('../features/push-quality/PushQualityControlRoomPage'), 'PushQualityControlRoomPage');
export const PushQualityInvestigationPage = lazyNamedPage(() => import('../features/push-quality/PushQualityInvestigationPage'), 'PushQualityInvestigationPage');
export const PushQualityCalendarPage = lazyNamedPage(() => import('../features/push-quality/PushQualityCalendarPage'), 'PushQualityCalendarPage');
export const PushQualityDynamicsPage = lazyNamedPage(() => import('../features/push-quality/PushQualityDynamicsPage'), 'PushQualityDynamicsPage');
export const PushQualityRegressionPage = lazyNamedPage(() => import('../features/push-quality/PushQualityRegressionPage'), 'PushQualityRegressionPage');
export const PushQualityEfficiencyPage = lazyNamedPage(() => import('../features/push-quality/PushQualityEfficiencyPage'), 'PushQualityEfficiencyPage');
export const PushQualityStabilityPage = lazyNamedPage(() => import('../features/push-quality/PushQualityStabilityPage'), 'PushQualityStabilityPage');
export const PushQualityTransitionsPage = lazyNamedPage(() => import('../features/push-quality/PushQualityTransitionsPage'), 'PushQualityTransitionsPage');
export const PushEvaluatorHealthPage = lazyNamedPage(() => import('../features/push-quality/PushEvaluatorHealthPage'), 'PushEvaluatorHealthPage');
export const PushCoverageDebuggerPage = lazyNamedPage(() => import('../features/push-quality/PushCoverageDebuggerPage'), 'PushCoverageDebuggerPage');
export const PushCheckRunMatrixPage = lazyNamedPage(() => import('../features/push-quality/PushCheckRunMatrixPage'), 'PushCheckRunMatrixPage');
export const PushProblemAssociationsPage = lazyNamedPage(() => import('../features/push-quality/PushProblemAssociationsPage'), 'PushProblemAssociationsPage');
export const PushReferenceSnapshotsPage = lazyNamedPage(() => import('../features/push-quality/PushReferenceSnapshotsPage'), 'PushReferenceSnapshotsPage');
export const PushDictionariesPage = lazyNamedPage(() => import('../features/push-quality/PushDictionariesPage'), 'PushDictionariesPage');
export const PushPersonalizationLabPage = lazyNamedPage(() => import('../features/push-quality/PushPersonalizationLabPage'), 'PushPersonalizationLabPage');

export const ScenarioBuilderPage = lazyNamedPage(() => import('../features/agentops/scenario-builder'), 'ScenarioBuilderPage');
export const ScenarioLibraryPage = lazyNamedPage(() => import('../features/agentops/scenario-library'), 'ScenarioLibraryPage');
export const ScenarioReleaseApprovalPage = lazyNamedPage(() => import('../features/agentops/scenario-release-approval'), 'ScenarioReleaseApprovalPage');
export const ScenarioCoverageMatrixPage = lazyNamedPage(() => import('../features/agentops/scenario-coverage-matrix'), 'ScenarioCoverageMatrixPage');

export const PipelinesPage = lazyNamedPage(() => import('../features/pipelines/PipelinesPage'), 'PipelinesPage');
export const SettingsPage = lazyNamedPage(() => import('../features/settings/SettingsPage'), 'SettingsPage');
export const IntegrationsPage = lazyNamedPage(() => import('../features/integrations/IntegrationsPage'), 'IntegrationsPage');
export const ModelsPage = lazyNamedPage(() => import('../features/models/pages/ModelsPage'), 'ModelsPage');
export const KnowledgeBasePage = lazyNamedPage(() => import('../features/knowledge/pages/KnowledgeBasePage'), 'KnowledgeBasePage');
export const KnowledgeEditorPage = lazy(() => import('../features/knowledge/pages/KnowledgeEditorPage'));
export const TestCasesPage = lazyNamedPage(() => import('../features/tms/pages/TestCasesPage'), 'TestCasesPage');
export const TestCaseUnifiedPage = lazyNamedPage(() => import('../features/tms/pages/TestCaseUnifiedPage'), 'TestCaseUnifiedPage');
export const DataToolsPage = lazyNamedPage(() => import('../features/tms/pages/DataToolsPage'), 'DataToolsPage');
export const PromptsPage = lazyNamedPage(() => import('../features/prompts/pages/PromptsPage'), 'PromptsPage');
export const SkillsPage = lazyNamedPage(() => import('../features/skills/SkillsPage'), 'SkillsPage');
export const AgentDoctorHealthPage = lazyNamedPage(() => import('../features/agent-doctor-health/AgentDoctorHealthPage'), 'AgentDoctorHealthPage');
export const AgentExperienceMemoryPage = lazyNamedPage(() => import('../features/agent-experience-memory/AgentExperienceMemoryPage'), 'AgentExperienceMemoryPage');
export const AgentLearningPage = lazyNamedPage(() => import('../features/agent-learning/AgentLearningPage'), 'AgentLearningPage');
export const LearningJourneyPage = lazyNamedPage(() => import('../features/agent-learning/LearningJourneyPage'), 'LearningJourneyPage');
export const AgentSkillCuratorPage = lazyNamedPage(() => import('../features/skill-curator/AgentSkillCuratorPage'), 'AgentSkillCuratorPage');
export const IssuesPage = lazyNamedPage(() => import('../features/issues/pages/IssuesPage'), 'IssuesPage');
export const IssueDetailPage = lazyNamedPage(() => import('../features/issues/pages/IssueDetailPage'), 'IssueDetailPage');
export const SchedulePage = lazyNamedPage(() => import('../features/schedule/pages/SchedulePage'), 'SchedulePage');
export const AuditPage = lazyNamedPage(() => import('../features/audit'), 'AuditPage');
export const ProjectsPage = lazyNamedPage(() => import('../features/projects/ProjectsPage'), 'ProjectsPage');
export const ObservabilityCostPerformancePage = lazyNamedPage(() => import('../features/agentops/observability/pages/ObservabilityCostPerformancePage'), 'ObservabilityCostPerformancePage');
export const AbExperimentsPage = lazyNamedPage(() => import('../features/agentops/ab-experiments/pages/AbExperimentsPage'), 'AbExperimentsPage');

export const AgentEvaluationPage = lazyNamedPage(() => import('../features/agentops/governance/pages/AgentEvaluationPage'), 'AgentEvaluationPage');
export const AgentEvaluationPanelPage = lazyNamedPage(() => import('../features/agentops/governance/pages/AgentEvaluationPanelPage'), 'AgentEvaluationPanelPage');
export const DomainManagementPage = lazyNamedPage(() => import('../features/agentops/governance/pages/DomainManagementPage'), 'DomainManagementPage');
export const DomainProfilesPage = lazyNamedPage(() => import('../features/agentops/governance/pages/DomainProfilesPage'), 'DomainProfilesPage');
export const ProfileComparisonPage = lazyNamedPage(() => import('../features/agentops/governance/pages/ProfileComparisonPage'), 'ProfileComparisonPage');
export const EvaluationProfileEditorPage = lazyNamedPage(() => import('../features/agentops/governance/pages/EvaluationProfileEditorPage'), 'EvaluationProfileEditorPage');
export const EvaluationModelsPage = lazyNamedPage(() => import('../features/agentops/governance/pages/EvaluationModelsPage'), 'EvaluationModelsPage');
export const FormulaLabPage = lazyNamedPage(() => import('../features/agentops/governance/pages/FormulaLabPage'), 'FormulaLabPage');
export const NormalizationWorkbenchPage = lazyNamedPage(() => import('../features/agentops/governance/pages/NormalizationWorkbenchPage'), 'NormalizationWorkbenchPage');
export const MetricCatalogPage = lazyNamedPage(() => import('../features/agentops/governance/pages/MetricCatalogPage'), 'MetricCatalogPage');
export const MetricDomainsPage = lazyNamedPage(() => import('../features/agentops/governance/pages/MetricDomainsPage'), 'MetricDomainsPage');
export const MetricLibraryPage = lazyNamedPage(() => import('../features/agentops/governance/pages/MetricLibraryPage'), 'MetricLibraryPage');
export const MetricRelationsPage = lazyNamedPage(() => import('../features/agentops/governance/pages/MetricRelationsPage'), 'MetricRelationsPage');
export const MetricsHubPage = lazyNamedPage(() => import('../features/agentops/governance/pages/MetricsHubPage'), 'MetricsHubPage');
export const RawSignalRegistryPage = lazyNamedPage(() => import('../features/agentops/governance/pages/RawSignalRegistryPage'), 'RawSignalRegistryPage');
export const SignalContractsPage = lazyNamedPage(() => import('../features/agentops/governance/pages/SignalContractsPage'), 'SignalContractsPage');
export const FailureDiagnosticsPage = lazyNamedPage(() => import('../features/agentops/governance/pages/FailureDiagnosticsPage'), 'FailureDiagnosticsPage');
export const EvidenceTracePage = lazyNamedPage(() => import('../features/agentops/governance/pages/EvidenceTracePage'), 'EvidenceTracePage');
export const RunInspectorPage = lazyNamedPage(() => import('../features/agentops/governance/pages/RunInspectorPage'), 'RunInspectorPage');
export const RunMonitoringPage = lazyNamedPage(() => import('../features/agentops/governance/pages/RunMonitoringPage'), 'RunMonitoringPage');
export const RunReviewDetailsPage = lazyNamedPage(() => import('../features/agentops/governance/pages/RunReviewDetailsPage'), 'RunReviewDetailsPage');
export const RunLineagePage = lazyNamedPage(() => import('../features/agentops/governance/pages/RunLineagePage'), 'RunLineagePage');
export const SignalMetricMappingPage = lazyNamedPage(() => import('../features/agentops/governance/pages/SignalMetricMappingPage'), 'SignalMetricMappingPage');
export const SignalCoverageMatrixPage = lazyNamedPage(() => import('../features/agentops/governance/pages/SignalCoverageMatrixPage'), 'SignalCoverageMatrixPage');
export const SignalDomainUsageMatrixPage = lazyNamedPage(() => import('../features/agentops/governance/pages/SignalDomainUsageMatrixPage'), 'SignalDomainUsageMatrixPage');
export const SignalQualityRulesPage = lazyNamedPage(() => import('../features/agentops/governance/pages/SignalQualityRulesPage'), 'SignalQualityRulesPage');
export const AlertsEscalationsPage = lazyNamedPage(() => import('../features/agentops/governance/pages/AlertsEscalationsPage'), 'AlertsEscalationsPage');
export const EvaluationAlertsDashboardPage = lazyNamedPage(() => import('../features/agentops/governance/pages/EvaluationAlertsDashboardPage'), 'EvaluationAlertsDashboardPage');
export const SourceHealthPage = lazyNamedPage(() => import('../features/agentops/governance/pages/SourceHealthPage'), 'SourceHealthPage');
export const SupportQualityPage = lazyNamedPage(() => import('../features/agentops/governance/pages/SupportQualityPage'), 'SupportQualityPage');
export const RagEvaluationDashboardPage = lazyNamedPage(() => import('../features/agentops/governance/pages/RagEvaluationDashboardPage'), 'RagEvaluationDashboardPage');
export const CitationAuditPage = lazyNamedPage(() => import('../features/agentops/governance/pages/CitationAuditPage'), 'CitationAuditPage');
export const MetricRiskDashboardPage = lazyNamedPage(() => import('../features/agentops/governance/pages/MetricRiskDashboardPage'), 'MetricRiskDashboardPage');
export const SignalAnomalyCenterPage = lazyNamedPage(() => import('../features/agentops/governance/pages/SignalAnomalyCenterPage'), 'SignalAnomalyCenterPage');
export const TrendsDriftPage = lazyNamedPage(() => import('../features/agentops/governance/pages/TrendsDriftPage'), 'TrendsDriftPage');
export const SecurityCompliancePage = lazyNamedPage(() => import('../features/agentops/governance/pages/SecurityCompliancePage'), 'SecurityCompliancePage');
