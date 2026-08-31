import React from 'react';
import ReactDOM from 'react-dom/client';
import './index.css';
import {installCsrfFetchInterceptor} from './security/csrfFetch';
import {QueryClientProvider} from '@tanstack/react-query';
import {
    AbExperimentsPage,
    AgentBuilderPage,
    AgentDoctorHealthPage,
    AgentDraftTestbenchPage,
    AgentEvaluationPage,
    AgentEvaluationPanelPage,
    AgentExperienceMemoryPage,
    AgentHistoryPage,
    AgentLearningPage,
    AgentPostRunReviewsPage,
    AgentRuntimeTaskBoardPage,
    AgentRuntimeTrajectoriesPage,
    AgentsPage,
    AgentSkillCuratorPage,
    AgentTaskWorkspacesPage,
    AgentTestbenchPage,
    AIAgentTestingComparePage,
    AIAgentTestingPage,
    AIAgentTestingRunDetailPage,
    AIAgentTestingRuntimeDiagnosticsPage,
    AIAgentTestingScenarioDetailPage,
    AIAgentTestingScenariosPage,
    AlertsEscalationsPage,
    AuditPage,
    ChatPage,
    CitationAuditPage,
    DataToolsPage,
    DesignSystemPage,
    DocsPage,
    DomainManagementPage,
    DomainProfilesPage,
    EvaluationAlertsDashboardPage,
    EvaluationModelsPage,
    EvaluationProfileEditorPage,
    EvidenceTracePage,
    FailureDiagnosticsPage,
    FormulaLabPage,
    IntegrationsPage,
    IssueDetailPage,
    IssuesPage,
    KnowledgeBasePage,
    KnowledgeEditorPage,
    LearningJourneyPage,
    MetricCatalogPage,
    MetricDomainsPage,
    MetricLibraryPage,
    MetricRelationsPage,
    MetricRiskDashboardPage,
    MetricsHubPage,
    ModelsPage,
    NormalizationWorkbenchPage,
    ObservabilityCostPerformancePage,
    PipelinesPage,
    ProfileComparisonPage,
    PromptsPage,
    ProjectsPage,
    PushProfileBuilderPage,
    PushEvaluatorDetailPage,
    PushEvaluatorQualityComparisonPage,
    PushQualityAnnotationPage,
    PushQualityAnnotationBatchesPage,
    PushEvaluatorLibraryPage,
    PushDictionariesPage,
    PushDatasetsPage,
    PushGoldenProgramPage,
    PushOperationalDashboardPage,
    PushOperationsOverviewPage,
    PushQualityControlRoomPage,
    PushQualityInvestigationPage,
    PushQualityCalendarPage,
    PushQualityDynamicsPage,
    PushQualityRegressionPage,
    PushQualityEfficiencyPage,
    PushQualityStabilityPage,
    PushQualityTransitionsPage,
    PushEvaluatorHealthPage,
    PushCoverageDebuggerPage,
    PushCheckRunMatrixPage,
    PushProblemAssociationsPage,
    PushPersonalizationLabPage,
    PushQualityPage,
    PushAuditTriagePage,
    PushQualityRowNextPage,
    PushReferenceSnapshotsPage,
    RagEvaluationDashboardPage,
    RawSignalRegistryPage,
    RunInspectorPage,
    RunLineagePage,
    RunMonitoringPage,
    RunReviewDetailsPage,
    ScenarioBuilderPage,
    ScenarioCoverageMatrixPage,
    ScenarioLibraryPage,
    ScenarioReleaseApprovalPage,
    SchedulePage,
    SecurityCompliancePage,
    SettingsPage,
    SignalAnomalyCenterPage,
    SignalContractsPage,
    SignalCoverageMatrixPage,
    SignalDomainUsageMatrixPage,
    SignalMetricMappingPage,
    SignalQualityRulesPage,
    SkillsPage,
    SourceHealthPage,
    SupportQualityPage,
    TestCasesPage,
    TestCaseUnifiedPage,
    TrendsDriftPage,
    WelcomePage,
} from './routing/lazyPages';
import {getPageBoundaryKey} from './routing/pageBoundaryKey';
import {getScenarioBuilderPath} from './features/ai-agent-testing/testingNavigation';
import {matchPushQualityRunRoute} from './features/push-quality/pushQualityRunRoute';
import {matchPushQualityRowNextRoute} from './features/push-quality/pushQualityRowNextRoute';
import {matchPushQualityTriageRoute} from './features/push-quality/pushQualityTriageRoute';
import {PushEvaluatorQualityLegacyRouteGate} from './features/push-quality/PushEvaluatorQualityLegacyRouteGate';

import {RootSidebar} from './components/RootSidebar';
import {ThemeApplier} from './components/ThemeApplier';
import {CspHotToaster} from './components/CspHotToaster';
import {ConfirmationDialogHost} from './components/confirmation';

import {SettingsProvider} from './features/settings/SettingsContext';

import {
    RouterProvider,
    useRouter,
    type NavigationPreparation,
} from './hooks/useRouter';
import {usePrefetchPages} from './hooks/usePrefetchPages';
import {LoginPage, AuthLoadingScreen} from './features/auth/LoginPage';
import {PasswordChangeGate} from './features/auth/PasswordChangeGate';
import {isMetricsSectionPath, MetricsSectionShell} from './features/agentops/navigation/MetricsSectionShell';
import {
    AgentTestingSectionShell,
    isAgentTestingSectionPath,
} from './features/ai-agent-testing/AgentTestingSectionShell';
import {
    AgentsSectionShell,
    isAgentsSectionPath,
} from './features/agents/AgentsSectionShell';
import {
    CompactHeaderSectionShell,
    isCompactHeaderSectionPath,
} from './features/navigation/CompactHeaderSectionShell';
import {AUTH_UNAUTHORIZED_EVENT} from './features/auth/authEvents';
import {createLoginPath} from './features/auth/authNavigation';
import {clearAuthenticatedClientState} from './features/auth/clearAuthenticatedState';
import {useAuthStore} from './state/useUserStore';
import {useSettingsDialogStore} from './state/useSettingsDialogStore';
import {queryClient} from './queryClient';
import {preparePushQualityNavigation} from './features/push-quality/pushQualityRoutePreparation';

installCsrfFetchInterceptor();

const prepareApplicationNavigation: NavigationPreparation = (request) => (
    preparePushQualityNavigation(queryClient, request)
);

type AppRoute = {
    path: string;
    PageComponent: React.ElementType;
};

const LegacyHealthPage = () => (
    <PushEvaluatorQualityLegacyRouteGate routeId="health">
        <PushEvaluatorHealthPage/>
    </PushEvaluatorQualityLegacyRouteGate>
);
const LegacyDynamicsPage = () => (
    <PushEvaluatorQualityLegacyRouteGate routeId="dynamics">
        <PushQualityDynamicsPage/>
    </PushEvaluatorQualityLegacyRouteGate>
);
const LegacyStabilityPage = () => (
    <PushEvaluatorQualityLegacyRouteGate routeId="stability">
        <PushQualityStabilityPage/>
    </PushEvaluatorQualityLegacyRouteGate>
);
const LegacyEfficiencyPage = () => (
    <PushEvaluatorQualityLegacyRouteGate routeId="efficiency">
        <PushQualityEfficiencyPage/>
    </PushEvaluatorQualityLegacyRouteGate>
);
const LegacyTransitionsPage = () => (
    <PushEvaluatorQualityLegacyRouteGate routeId="transitions">
        <PushQualityTransitionsPage/>
    </PushEvaluatorQualityLegacyRouteGate>
);

const routes: AppRoute[] = [
    {path: '/audit', PageComponent: AuditPage},
    {path: '/projects', PageComponent: ProjectsPage},
    {path: '/design-system', PageComponent: DesignSystemPage},
    {path: '/schedule', PageComponent: SchedulePage},
    {path: '/ai-agent-testing', PageComponent: AIAgentTestingPage},
    {path: '/ai-agent-testing/push-quality/profiles', PageComponent: PushProfileBuilderPage},
    {path: '/ai-agent-testing/push-quality/evaluators', PageComponent: PushEvaluatorLibraryPage},
    {path: '/ai-agent-testing/push-quality/templates', PageComponent: PushEvaluatorLibraryPage},
    {path: '/ai-agent-testing/push-quality/operations', PageComponent: PushOperationalDashboardPage},
    {path: '/ai-agent-testing/push-quality/overview', PageComponent: PushOperationsOverviewPage},
    {path: '/ai-agent-testing/push-quality/control-room', PageComponent: PushQualityControlRoomPage},
    {path: '/ai-agent-testing/push-quality/investigation', PageComponent: PushQualityInvestigationPage},
    {path: '/ai-agent-testing/push-quality/calendar', PageComponent: PushQualityCalendarPage},
    {path: '/ai-agent-testing/push-quality/dynamics', PageComponent: LegacyDynamicsPage},
    {path: '/ai-agent-testing/push-quality/regressions', PageComponent: PushQualityRegressionPage},
    {path: '/ai-agent-testing/push-quality/efficiency', PageComponent: LegacyEfficiencyPage},
    {path: '/ai-agent-testing/push-quality/stability', PageComponent: LegacyStabilityPage},
    {path: '/ai-agent-testing/push-quality/transitions', PageComponent: LegacyTransitionsPage},
    {path: '/ai-agent-testing/push-quality/health', PageComponent: LegacyHealthPage},
    {path: '/ai-agent-testing/push-quality/coverage', PageComponent: PushCoverageDebuggerPage},
    {path: '/ai-agent-testing/push-quality/check-matrix', PageComponent: PushCheckRunMatrixPage},
    {path: '/ai-agent-testing/push-quality/related-issues', PageComponent: PushProblemAssociationsPage},
    {path: '/ai-agent-testing/push-quality/audits', PageComponent: PushQualityPage},
    {path: '/ai-agent-testing/push-quality/datasets/golden', PageComponent: PushGoldenProgramPage},
    {path: '/ai-agent-testing/push-quality/datasets', PageComponent: PushDatasetsPage},
    {path: '/ai-agent-testing/push-quality/annotation-batches', PageComponent: PushQualityAnnotationBatchesPage},
    {path: '/ai-agent-testing/push-quality/personalization', PageComponent: PushPersonalizationLabPage},
    {path: '/ai-agent-testing/push-quality/references', PageComponent: PushReferenceSnapshotsPage},
    {path: '/ai-agent-testing/push-quality/dictionaries', PageComponent: PushDictionariesPage},
    {path: '/ai-agent-testing/push-quality', PageComponent: PushOperationsOverviewPage},
    {path: '/agents/builder', PageComponent: AgentBuilderPage},
    {path: '/agents', PageComponent: AgentsPage},
    {path: '/agent-history', PageComponent: AgentHistoryPage},
    {path: '/pipelines', PageComponent: PipelinesPage},
    {path: '/docs', PageComponent: DocsPage},
    {path: '/integrations', PageComponent: IntegrationsPage},
    {path: '/models', PageComponent: ModelsPage},
    {path: '/users', PageComponent: SettingsPage},
    {path: '/access', PageComponent: SettingsPage},
    {path: '/knowledge', PageComponent: KnowledgeBasePage},
    {path: '/prompts', PageComponent: PromptsPage},
    {path: '/skills', PageComponent: SkillsPage},
    {path: '/agent-doctor-health', PageComponent: AgentDoctorHealthPage},
    {path: '/agent-experience-memory', PageComponent: AgentExperienceMemoryPage},
    {path: '/agent-learning/journey', PageComponent: LearningJourneyPage},
    {path: '/agent-learning', PageComponent: AgentLearningPage},
    {path: '/agent-skill-curator', PageComponent: AgentSkillCuratorPage},
    {path: '/tms', PageComponent: TestCasesPage},
    {path: '/data-tools', PageComponent: DataToolsPage},
    {path: '/issues', PageComponent: IssuesPage},
    {path: '/agentops/observability', PageComponent: ObservabilityCostPerformancePage},
    {path: '/agentops/ab-experiments', PageComponent: AbExperimentsPage},
    {path: '/ai-agent-testing/scenarios/new', PageComponent: ScenarioBuilderPage},
    {path: '/ai-agent-testing/scenario-coverage-matrix', PageComponent: ScenarioCoverageMatrixPage},
    {path: '/ai-agent-testing/scenarios', PageComponent: AIAgentTestingScenariosPage},
    {path: '/ai-agent-testing/scenario-library', PageComponent: ScenarioLibraryPage},
    {path: '/agentops/scenarios/new', PageComponent: ScenarioBuilderPage},
    {path: '/agentops/scenario-coverage-matrix', PageComponent: ScenarioCoverageMatrixPage},
    {path: '/agentops/scenario-library', PageComponent: ScenarioLibraryPage},
    {path: '/agentops/support-quality', PageComponent: SupportQualityPage},
    {path: '/agentops/rag-evaluation', PageComponent: RagEvaluationDashboardPage},
    {path: '/agentops/citation-audit', PageComponent: CitationAuditPage},
    {path: '/agentops/signal-coverage-matrix', PageComponent: SignalCoverageMatrixPage},
    {path: '/agentops/signal-domain-usage-matrix', PageComponent: SignalDomainUsageMatrixPage},
    {path: '/agentops/raw-signals', PageComponent: RawSignalRegistryPage},
    {path: '/agentops/signal-contracts', PageComponent: SignalContractsPage},
    {path: '/agentops/signal-anomalies', PageComponent: SignalAnomalyCenterPage},
    {path: '/agentops/trends-drift', PageComponent: TrendsDriftPage},
    {path: '/agentops/metric-catalog', PageComponent: MetricCatalogPage},
    {path: '/agentops/metrics-hub', PageComponent: MetricsHubPage},
    {path: '/agentops/metrics', PageComponent: MetricRiskDashboardPage},
    {path: '/agentops/failure-diagnostics', PageComponent: FailureDiagnosticsPage},
    {path: '/agentops/evidence-trace', PageComponent: EvidenceTracePage},
    {path: '/agentops/run-monitoring', PageComponent: RunMonitoringPage},
    {path: '/agentops/run-inspector', PageComponent: RunInspectorPage},
    {path: '/agentops/run-lineage', PageComponent: RunLineagePage},
    {path: '/agentops/metric-relations', PageComponent: MetricRelationsPage},
    {path: '/agentops/signal-metric-mappings', PageComponent: SignalMetricMappingPage},
    {path: '/agentops/signal-quality-rules', PageComponent: SignalQualityRulesPage},
    {path: '/agentops/evaluation-alerts', PageComponent: EvaluationAlertsDashboardPage},
    {path: '/agentops/alerts-escalations', PageComponent: AlertsEscalationsPage},
    {path: '/agentops/domains-profiles', PageComponent: DomainProfilesPage},
    {path: '/agentops/evaluation-profiles/new', PageComponent: EvaluationProfileEditorPage},
    {path: '/agentops/profile-comparison', PageComponent: ProfileComparisonPage},
    {path: '/agentops/metric-domains', PageComponent: MetricDomainsPage},
    {path: '/agentops/domain-management', PageComponent: DomainManagementPage},
    {path: '/agentops/evaluation-models', PageComponent: EvaluationModelsPage},
    {path: '/agentops/formula-lab', PageComponent: FormulaLabPage},
    {path: '/agentops/normalization', PageComponent: NormalizationWorkbenchPage},
    {path: '/agentops/metric-library', PageComponent: MetricLibraryPage},
    {path: '/agentops/agents/evaluation', PageComponent: AgentEvaluationPage},
    {path: '/agentops/evaluation-panel', PageComponent: AgentEvaluationPanelPage},
    {path: '/agentops/source-health', PageComponent: SourceHealthPage},
    {path: '/agentops/security-compliance', PageComponent: SecurityCompliancePage},
];

const normalizeRoutePath = (path: string) => (path.endsWith('/') ? path.slice(0, -1) : path);

const routeMatches = (pathname: string, routePath: string) => {
    const normalizedRoutePath = normalizeRoutePath(routePath);
    return pathname === normalizedRoutePath || pathname.startsWith(`${normalizedRoutePath}/`);
};

const PageSuspense: React.FC<{ children: React.ReactNode }> = ({children}) => (
    <React.Suspense fallback={<div className="page-loading">Загружаем страницу...</div>}>
        {children}
    </React.Suspense>
);

type AppErrorBoundaryProps = {
    children: React.ReactNode;
    onRecover?: () => void;
};

type AppErrorBoundaryState = {
    error: Error | null;
};

class AppErrorBoundary extends React.Component<AppErrorBoundaryProps, AppErrorBoundaryState> {
    state: AppErrorBoundaryState = {
        error: null,
    };

    static getDerivedStateFromError(error: Error): AppErrorBoundaryState {
        return {error};
    }

    componentDidCatch(error: Error, errorInfo: React.ErrorInfo) {
        document.documentElement.classList.remove('knowledge-route-transition-exit', 'knowledge-route-transition-enter');
        console.error('Ошибка рендера приложения:', error, errorInfo);
    }

    private handleRecover = () => {
        this.setState({error: null});
        this.props.onRecover?.();
    };

    private handleReload = () => {
        window.location.reload();
    };

    render() {
        if (!this.state.error) {
            return this.props.children;
        }

        return (
            <div className="app-error-state" role="alert">
                <div className="app-error-state__content">
                    <h1>Не удалось отобразить страницу</h1>
                    <p>Интерфейс столкнулся с ошибкой рендера. Можно вернуться в базу знаний или обновить страницу.</p>
                    <pre>{this.state.error.message}</pre>
                    <div className="app-error-state__actions">
                        <button type="button" onClick={this.handleRecover}>Вернуться в базу знаний</button>
                        <button type="button" onClick={this.handleReload}>Обновить</button>
                    </div>
                </div>
            </div>
        );
    }
}

const PageRouter = () => {
    const {pathname, search, navigate} = useRouter();

    const legacyTestCasePathMatch = pathname.match(/^\/tms\/test-cases\/([^\/]+)(?:\/edit)?$/);
    const tmsTestCasePathMatch = pathname.match(/^\/tms\/([a-f0-9-]+)$/i);
    const redirectPath = (() => {
        if (pathname === '/qa-assistant') {
            return '/welcome';
        }
        if (pathname.startsWith('/files')) {
            return '/knowledge';
        }
        if (pathname === '/agentops') {
            return '/agentops/observability';
        }
        if (pathname === '/agentops/scenarios/new') {
            return `/ai-agent-testing/scenarios/new${search}`;
        }
        if (pathname.startsWith('/agentops/scenario-library')) {
            return `${pathname.replace('/agentops/scenario-library', '/ai-agent-testing/scenario-library')}${search}`;
        }
        if (pathname.startsWith('/agentops/scenario-coverage-matrix')) {
            return `${pathname.replace('/agentops/scenario-coverage-matrix', '/ai-agent-testing/scenario-coverage-matrix')}${search}`;
        }
        if (pathname === '/agentops/scenario-generator') {
            return search ? `/ai-agent-testing/scenarios/new${search}` : getScenarioBuilderPath();
        }
        if (legacyTestCasePathMatch) {
            return `/tms/${legacyTestCasePathMatch[1]}/edit${search}`;
        }
        if (tmsTestCasePathMatch && pathname !== '/tms/new' && !pathname.endsWith('/edit')) {
            return `/tms/${tmsTestCasePathMatch[1]}/edit`;
        }
        return null;
    })();

    React.useEffect(() => {
        if (redirectPath) {
            navigate(redirectPath);
        }
    }, [navigate, redirectPath]);

    if (redirectPath) {
        return null;
    }

    // Приветственная страница
    if (pathname === '/welcome') {
        return <WelcomePage/>;
    }

    const pushTriageRoute = matchPushQualityTriageRoute(pathname);
    if (pushTriageRoute) {
        return <PushAuditTriagePage runId={pushTriageRoute.runId}/>;
    }

    const pushRowNextRoute = matchPushQualityRowNextRoute(pathname);
    if (pushRowNextRoute) {
        return (
            <PushQualityRowNextPage
                runId={pushRowNextRoute.runId}
                rowId={pushRowNextRoute.rowId}
                rowEvaluationId={pushRowNextRoute.rowEvaluationId}
            />
        );
    }

    const pushEvaluatorComparisonMatch = pathname.match(
        /^\/ai-agent-testing\/push-quality\/evaluators\/([^/]+)\/quality-comparisons\/([^/]+)$/,
    );
    if (pushEvaluatorComparisonMatch) {
        return (
            <PushEvaluatorQualityComparisonPage
                evaluatorCode={decodeURIComponent(pushEvaluatorComparisonMatch[1])}
                comparisonId={decodeURIComponent(pushEvaluatorComparisonMatch[2])}
            />
        );
    }

    const pushQualityAnnotationMatch = pathname.match(
        /^\/ai-agent-testing\/push-quality\/annotation-batches\/([^/]+)$/,
    );
    if (pushQualityAnnotationMatch) {
        return (
            <PushQualityAnnotationPage
                batchId={decodeURIComponent(pushQualityAnnotationMatch[1])}
            />
        );
    }

    const pushEvaluatorDetailMatch = pathname.match(
        /^\/ai-agent-testing\/push-quality\/evaluators\/([^/]+)$/,
    );
    if (pushEvaluatorDetailMatch) {
        return (
            <PushEvaluatorDetailPage
                evaluatorCode={decodeURIComponent(pushEvaluatorDetailMatch[1])}
            />
        );
    }

    if (pathname.startsWith('/chat') || pathname === '/') {
        return <ChatPage/>;
    }

    if (pathname === '/ai-agent-testing/task-board') {
        return (
            <React.Suspense fallback={<div className="page-loading">Загрузка доски задач агентского режима...</div>}>
                <AgentRuntimeTaskBoardPage/>
            </React.Suspense>
        );
    }

    const pushRunRoute = matchPushQualityRunRoute(pathname);
    if (pushRunRoute) {
        return <PushQualityPage initialRunId={pushRunRoute.runId}/>;
    }

    if (pathname === '/agent-runtime/task-workspaces') {
        return (
            <React.Suspense fallback={<div className="page-loading">Загружаем рабочие окружения задач...</div>}>
                <AgentTaskWorkspacesPage/>
            </React.Suspense>
        );
    }

    if (pathname === '/ai-agent-testing/trajectories') {
        return (
            <React.Suspense fallback={<div className="page-loading">Загрузка записей выполнения...</div>}>
                <AgentRuntimeTrajectoriesPage/>
            </React.Suspense>
        );
    }

    if (pathname === '/ai-agent-testing/post-run-reviews') {
        return (
            <React.Suspense fallback={<div className="page-loading">Загружаем post-run review...</div>}>
                <AgentPostRunReviewsPage/>
            </React.Suspense>
        );
    }

    if (pathname.startsWith('/ai-agent-testing/runs/') && pathname.endsWith('/diagnostics')) {
        const runId = pathname.replace('/ai-agent-testing/runs/', '').replace('/diagnostics', '');
        return (
            <React.Suspense fallback={<div className="page-loading">Загружаем диагностику выполнения...</div>}>
                <AIAgentTestingRuntimeDiagnosticsPage runId={decodeURIComponent(runId)}/>
            </React.Suspense>
        );
    }

    if (pathname.startsWith('/ai-agent-testing/runs/')) {
        const runId = pathname.replace('/ai-agent-testing/runs/', '');
        return <AIAgentTestingRunDetailPage runId={decodeURIComponent(runId)}/>;
    }

    if (pathname.startsWith('/ai-agent-testing/compare')) {
        return <AIAgentTestingComparePage/>;
    }

    if (pathname === '/ai-agent-testing/scenarios') {
        return <AIAgentTestingScenariosPage/>;
    }

    if (pathname.startsWith('/ai-agent-testing/scenario-library/') && pathname.endsWith('/release-approval')) {
        return <PageSuspense><ScenarioReleaseApprovalPage/></PageSuspense>;
    }

    if (pathname.startsWith('/ai-agent-testing/scenarios/') && pathname !== '/ai-agent-testing/scenarios/new') {
        const scenarioId = pathname.replace('/ai-agent-testing/scenarios/', '');
        return <AIAgentTestingScenarioDetailPage scenarioId={decodeURIComponent(scenarioId)}/>;
    }

    if (pathname.startsWith('/agentops/runs/') && pathname.endsWith('/review')) {
        return <RunReviewDetailsPage/>;
    }

    if (pathname.startsWith('/agentops/runs/') && pathname.endsWith('/monitoring')) {
        return <RunMonitoringPage/>;
    }

    if (pathname.startsWith('/agentops/runs/') && pathname.endsWith('/failure-diagnostics')) {
        return <FailureDiagnosticsPage/>;
    }

    if (pathname === '/agents/test-case-draft-generator/testbench') {
        return <AgentDraftTestbenchPage/>;
    }

    if (pathname.startsWith('/agents/') && pathname.endsWith('/testbench')) {
        const agentName = pathname.replace('/agents/', '').replace('/testbench', '');
        return <AgentTestbenchPage agentName={decodeURIComponent(agentName)}/>;
    }

    // Редактор страниц Базы знаний
    // Создание новой страницы: /knowledge/new
    if (pathname === '/knowledge/new') {
        return <KnowledgeEditorPage/>;
    }

    // Редактирование файла: /knowledge/files/{fileId}/edit
    if (pathname.startsWith('/knowledge/files/') && pathname.endsWith('/edit')) {
        const fileId = pathname.replace('/knowledge/files/', '').replace('/edit', '');
        return <KnowledgeEditorPage fileId={fileId} itemType="file"/>;
    }

    if (pathname.startsWith('/knowledge/files/') && !pathname.endsWith('/edit')) {
        const fileId = pathname.replace('/knowledge/files/', '');
        return <KnowledgeEditorPage fileId={fileId} itemType="file" readOnly/>;
    }

    // Редактирование страницы: /knowledge/{id}/edit
    if (pathname.startsWith('/knowledge/') && pathname.endsWith('/edit')) {
        const pageId = pathname.replace('/knowledge/', '').replace('/edit', '');
        return <KnowledgeEditorPage pageId={pageId}/>;
    }

    if (pathname.startsWith('/knowledge/') && !pathname.endsWith('/edit')) {
        const pageId = pathname.replace('/knowledge/', '');
        return <KnowledgeEditorPage pageId={pageId} readOnly/>;
    }

    // Детали проекта тест-кейсов - используем новый интерфейс TestCasesPage
    if (pathname.startsWith('/tms/projects/')) {
        return <TestCasesPage/>;
    }

    // Unified интерфейс тест-кейса (создание/редактирование)
    // Создание нового тест-кейса: /tms/new
    if (pathname === '/tms/new') {
        return <TestCaseUnifiedPage key="new"/>;
    }

    // Редактор тест-кейса (создание/редактирование) - /tms/{uuid}/edit
    // Используем pathname как key, чтобы компонент перемонтировался при переходе с /tms/new
    if (pathname.startsWith('/tms/') && pathname.endsWith('/edit')) {
        return <TestCaseUnifiedPage key={pathname}/>;
    }

    // Детали проекта задач
    if (pathname.startsWith('/issues/projects/')) {
        return <IssuesPage/>;
    }

    // Детальная страница задачи
    if (pathname.startsWith('/issues/') && pathname.endsWith('/edit')) {
        return <IssuesPage/>;
    }

    if (pathname.startsWith('/issues/') && pathname.length > 8) {
        return <IssueDetailPage/>;
    }

    const route = [...routes]
        .sort((left, right) => normalizeRoutePath(right.path).length - normalizeRoutePath(left.path).length)
        .find(r => routeMatches(pathname, r.path));

    if (route && route.PageComponent) {
        const RoutePageComponent = route.PageComponent;
        const routeContent = <RoutePageComponent/>;
        return (
            <PageSuspense>
                {isMetricsSectionPath(pathname)
                    ? <MetricsSectionShell>{routeContent}</MetricsSectionShell>
                    : routeContent}
            </PageSuspense>
        );
    }

    return <WelcomePage/>;
};

const PageContentBoundary = () => {
    const {pathname, search, navigate} = useRouter();
    const pageContent = <PageSuspense><PageRouter/></PageSuspense>;
    const isAgentTestingSection = isAgentTestingSectionPath(pathname);
    const isAgentsSection = isAgentsSectionPath(pathname);
    const isCompactHeaderSection = isCompactHeaderSectionPath(pathname);
    const scopedPageContent = isAgentTestingSection
        ? <AgentTestingSectionShell>{pageContent}</AgentTestingSectionShell>
        : isAgentsSection
            ? <AgentsSectionShell>{pageContent}</AgentsSectionShell>
            : isCompactHeaderSection
                ? <CompactHeaderSectionShell>{pageContent}</CompactHeaderSectionShell>
                : pageContent;
    const boundaryKey = getPageBoundaryKey(
        pathname,
        search,
        isAgentTestingSection || isAgentsSection || isCompactHeaderSection,
    );

    return (
        <AppErrorBoundary key={boundaryKey} onRecover={() => navigate('/knowledge')}>
            {scopedPageContent}
        </AppErrorBoundary>
    );
};

const AppLayout = () => {
    usePrefetchPages();
    return (
        <div id="root-layout">
            <RootSidebar/>
            <div className="main-content-area">
                <main className="page-content">
                    <PageContentBoundary/>
                </main>
            </div>
        </div>
    );
};

const AppShell = () => {
    const {pathname, search, replace} = useRouter();
    const status = useAuthStore((state) => state.status);
    const authIssue = useAuthStore((state) => state.authIssue);
    const user = useAuthStore((state) => state.user);
    const bootstrap = useAuthStore((state) => state.bootstrap);
    const isAnonymousRoot = status === 'anonymous'
        && window.location.pathname === '/'
        && window.location.search === ''
        && window.location.hash === '';

    React.useEffect(() => {
        if (status === 'unknown') void bootstrap();
    }, [bootstrap, status]);

    React.useEffect(() => {
        const handleUnauthorized = () => {
            const currentAuth = useAuthStore.getState();
            if (pathname === '/login' || currentAuth.status !== 'authenticated') return;
            currentAuth.markAnonymous('session-expired');
            clearAuthenticatedClientState(queryClient);
            replace(createLoginPath(pathname, search, 'session-expired'));
        };
        window.addEventListener(AUTH_UNAUTHORIZED_EVENT, handleUnauthorized);
        return () => window.removeEventListener(AUTH_UNAUTHORIZED_EVENT, handleUnauthorized);
    }, [pathname, replace, search]);

    React.useEffect(() => {
        if (pathname !== '/login' && status === 'anonymous' && !isAnonymousRoot) {
            const navigationReason = authIssue === 'session-expired' || authIssue === 'password-changed'
                ? authIssue
                : undefined;
            replace(createLoginPath(pathname, search, navigationReason));
        }
    }, [authIssue, isAnonymousRoot, pathname, replace, search, status]);

    if (pathname === '/login' || isAnonymousRoot) return <LoginPage/>;
    if (status !== 'authenticated') return <AuthLoadingScreen/>;
    if (user?.mustChangePassword) return <PasswordChangeGate/>;

    const isFullScreenWorkbench = pathname.startsWith('/agents/') && pathname.endsWith('/testbench');
    return isFullScreenWorkbench ? <PageContentBoundary/> : <AppLayout/>;
};

const SettingsDialogHost = () => {
    const isOpen = useSettingsDialogStore((state) => state.isOpen);
    const closeSettings = useSettingsDialogStore((state) => state.closeSettings);
    const status = useAuthStore((state) => state.status);

    React.useEffect(() => {
        if (isOpen && status !== 'authenticated') closeSettings();
    }, [closeSettings, isOpen, status]);

    if (!isOpen || status !== 'authenticated') return null;

    return (
        <React.Suspense fallback={null}>
            <SettingsPage overlay onClose={closeSettings}/>
        </React.Suspense>
    );
};

const AppRoot = () => {
    return (
        <QueryClientProvider client={queryClient}>
            <SettingsProvider>
                <ThemeApplier/>
                <CspHotToaster/>
                <ConfirmationDialogHost/>
                <RouterProvider prepareNavigation={prepareApplicationNavigation}>
                    <AppShell/>
                    <SettingsDialogHost/>
                </RouterProvider>
            </SettingsProvider>
        </QueryClientProvider>
    );
};

type RootElementWithCache = HTMLElement & {
    __qaAgentPlatformRoot?: ReturnType<typeof ReactDOM.createRoot>;
};

const rootEl = document.getElementById('app-root') as RootElementWithCache | null;
if (rootEl) {
    const root = rootEl.__qaAgentPlatformRoot ?? ReactDOM.createRoot(rootEl);
    rootEl.__qaAgentPlatformRoot = root;
    root.render(
        <React.StrictMode>
            <AppRoot/>
        </React.StrictMode>
    );
}
