import {lazy, type ComponentType, type LazyExoticComponent} from 'react';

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
        const loadedModule = await load();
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
export const PushQualityRunV2Page = lazyNamedPage(() => import('../features/push-quality/PushQualityRunV2Page'), 'PushQualityRunV2Page');
export const PushProfileBuilderPage = lazyNamedPage(() => import('../features/push-quality/PushProfileBuilderPage'), 'PushProfileBuilderPage');
export const PushEvaluatorLibraryPage = lazyNamedPage(() => import('../features/push-quality/PushEvaluatorLibraryPage'), 'PushEvaluatorLibraryPage');
export const PushEvaluatorDetailPage = lazyNamedPage(() => import('../features/push-quality/PushEvaluatorDetailPage'), 'PushEvaluatorDetailPage');
export const PushQualityRowPage = lazyNamedPage(() => import('../features/push-quality/PushQualityRowPage'), 'PushQualityRowPage');
export const PushQualityRowV2Page = lazyNamedPage(() => import('../features/push-quality/PushQualityRowV2Page'), 'PushQualityRowV2Page');
export const PushOperationalDashboardPage = lazyNamedPage(() => import('../features/push-quality/PushOperationalDashboardPage'), 'PushOperationalDashboardPage');
export const PushOperationsOverviewPage = lazyNamedPage(() => import('../features/push-quality/PushOperationsOverviewPage'), 'PushOperationsOverviewPage');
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
