import React from 'react';
import ReactDOM from 'react-dom/client';
import './index.css';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { Toaster } from 'react-hot-toast';

import { WelcomePage } from './pages/WelcomePage';
import { AgentsPage } from './features/agents/AgentsPage';
import { AgentHistoryPage } from './features/agents/AgentHistoryPage';
import { AgentDraftTestbenchPage, AgentTestbenchPage } from './features/agents/testbench';
import {
    AIAgentTestingComparePage,
    AIAgentTestingPage,
    AIAgentTestingRunDetailPage,
    AIAgentTestingScenarioDetailPage,
    AIAgentTestingScenariosPage,
} from './features/ai-agent-testing';
import { getScenarioBuilderPath } from './features/ai-agent-testing/testingNavigation';
import { PipelinesPage } from './features/pipelines/PipelinesPage';
import { DocsPage } from './pages/DocsPage';
import { SettingsPage } from './features/settings/SettingsPage';
import { IntegrationsPage } from './features/integrations/IntegrationsPage';
import { ModelsPage } from './features/models';
import { KnowledgeBasePage, KnowledgeEditorPage } from './features/knowledge';
import { TestCasesPage, DraftEditorPage, DraftDetailPage, TestCaseUnifiedPage } from './features/tms';
import { DataToolsPage } from './features/tms/pages/DataToolsPage';
import { PromptsPage } from './features/prompts';
import { IssuesPage, IssueDetailPage } from './features/issues';
import { SchedulePage } from './features/schedule';
import { ObservabilityCostPerformancePage } from './features/agentops/observability';
import { AbExperimentsPage } from './features/agentops/ab-experiments';
import {
    AgentEvaluationPage,
    AgentEvaluationPanelPage,
    DomainManagementPage,
    DomainProfilesPage,
    ProfileComparisonPage,
    EvaluationProfileEditorPage,
    EvaluationModelsPage,
    FormulaLabPage,
    NormalizationWorkbenchPage,
    MetricCatalogPage,
    MetricDomainsPage,
    MetricLibraryPage,
    MetricRelationsPage,
    MetricsHubPage,
    RawSignalRegistryPage,
    SignalContractsPage,
    FailureDiagnosticsPage,
    EvidenceTracePage,
    RunInspectorPage,
    RunMonitoringPage,
    RunReviewDetailsPage,
    RunLineagePage,
    SignalMetricMappingPage,
    SignalCoverageMatrixPage,
    SignalDomainUsageMatrixPage,
    SignalQualityRulesPage,
    AlertsEscalationsPage,
    EvaluationAlertsDashboardPage,
    SourceHealthPage,
    SupportQualityPage,
    RagEvaluationDashboardPage,
    CitationAuditPage,
    MetricRiskDashboardPage,
    SignalAnomalyCenterPage,
    TrendsDriftPage,
    SecurityCompliancePage,
} from './features/agentops/governance';

import { ChatPage } from './features/chat/ChatPage';

import { RootSidebar } from './components/RootSidebar';
import { ThemeApplier } from './components/ThemeApplier';

import { SettingsProvider } from './features/settings/SettingsContext';

import { RouterProvider, useRouter } from './hooks/useRouter';
import { usePrefetchPages } from './hooks/usePrefetchPages';

const queryClient = new QueryClient({
  defaultOptions: {
    queries: {
      staleTime: 1000 * 60 * 5,
      refetchOnWindowFocus: false,
      placeholderData: (previousData: unknown) => previousData,
      gcTime: 1000 * 60 * 30,
    },
  },
});

const AIAgentTestingRuntimeDiagnosticsPage = React.lazy(() => import('./features/ai-agent-testing/AIAgentTestingRuntimeDiagnosticsPage')
    .then((module) => ({ default: module.AIAgentTestingRuntimeDiagnosticsPage })));

const ScenarioBuilderPage = React.lazy(() => import('./features/agentops/scenario-builder')
    .then((module) => ({ default: module.ScenarioBuilderPage })));

const ScenarioLibraryPage = React.lazy(() => import('./features/agentops/scenario-library')
    .then((module) => ({ default: module.ScenarioLibraryPage })));

const ScenarioReleaseApprovalPage = React.lazy(() => import('./features/agentops/scenario-release-approval')
    .then((module) => ({ default: module.ScenarioReleaseApprovalPage })));

const ScenarioCoverageMatrixPage = React.lazy(() => import('./features/agentops/scenario-coverage-matrix')
    .then((module) => ({ default: module.ScenarioCoverageMatrixPage })));

const routes = [
    { path: '/schedule', PageComponent: SchedulePage, ToolbarComponent: null },
    { path: '/ai-agent-testing', PageComponent: AIAgentTestingPage, ToolbarComponent: null },
    { path: '/agents', PageComponent: AgentsPage, ToolbarComponent: null },
    { path: '/agent-history', PageComponent: AgentHistoryPage, ToolbarComponent: null },
    { path: '/pipelines', PageComponent: PipelinesPage, ToolbarComponent: null },
    { path: '/docs', PageComponent: DocsPage, ToolbarComponent: null },
    { path: '/integrations', PageComponent: IntegrationsPage, ToolbarComponent: null },
    { path: '/models', PageComponent: ModelsPage, ToolbarComponent: null },
    { path: '/settings', PageComponent: SettingsPage, ToolbarComponent: null },
    { path: '/knowledge', PageComponent: KnowledgeBasePage, ToolbarComponent: null },
    { path: '/prompts', PageComponent: PromptsPage, ToolbarComponent: null },
    { path: '/tms', PageComponent: TestCasesPage, ToolbarComponent: null },
    { path: '/data-tools', PageComponent: DataToolsPage, ToolbarComponent: null },
    { path: '/issues', PageComponent: IssuesPage, ToolbarComponent: null },
    { path: '/agentops/observability', PageComponent: ObservabilityCostPerformancePage, ToolbarComponent: null },
    { path: '/agentops/ab-experiments', PageComponent: AbExperimentsPage, ToolbarComponent: null },
    { path: '/ai-agent-testing/scenarios/new', PageComponent: ScenarioBuilderPage, ToolbarComponent: null },
    { path: '/ai-agent-testing/scenario-coverage-matrix', PageComponent: ScenarioCoverageMatrixPage, ToolbarComponent: null },
    { path: '/ai-agent-testing/scenarios', PageComponent: AIAgentTestingScenariosPage, ToolbarComponent: null },
    { path: '/ai-agent-testing/scenario-library', PageComponent: ScenarioLibraryPage, ToolbarComponent: null },
    { path: '/agentops/scenarios/new', PageComponent: ScenarioBuilderPage, ToolbarComponent: null },
    { path: '/agentops/scenario-coverage-matrix', PageComponent: ScenarioCoverageMatrixPage, ToolbarComponent: null },
    { path: '/agentops/scenario-library', PageComponent: ScenarioLibraryPage, ToolbarComponent: null },
    { path: '/agentops/support-quality', PageComponent: SupportQualityPage, ToolbarComponent: null },
    { path: '/agentops/rag-evaluation', PageComponent: RagEvaluationDashboardPage, ToolbarComponent: null },
    { path: '/agentops/citation-audit', PageComponent: CitationAuditPage, ToolbarComponent: null },
    { path: '/agentops/signal-coverage-matrix', PageComponent: SignalCoverageMatrixPage, ToolbarComponent: null },
    { path: '/agentops/signal-domain-usage-matrix', PageComponent: SignalDomainUsageMatrixPage, ToolbarComponent: null },
    { path: '/agentops/raw-signals', PageComponent: RawSignalRegistryPage, ToolbarComponent: null },
    { path: '/agentops/signal-contracts', PageComponent: SignalContractsPage, ToolbarComponent: null },
    { path: '/agentops/signal-anomalies', PageComponent: SignalAnomalyCenterPage, ToolbarComponent: null },
    { path: '/agentops/trends-drift', PageComponent: TrendsDriftPage, ToolbarComponent: null },
    { path: '/agentops/metric-catalog', PageComponent: MetricCatalogPage, ToolbarComponent: null },
    { path: '/agentops/metrics-hub', PageComponent: MetricsHubPage, ToolbarComponent: null },
    { path: '/agentops/metrics', PageComponent: MetricRiskDashboardPage, ToolbarComponent: null },
    { path: '/agentops/failure-diagnostics', PageComponent: FailureDiagnosticsPage, ToolbarComponent: null },
    { path: '/agentops/evidence-trace', PageComponent: EvidenceTracePage, ToolbarComponent: null },
    { path: '/agentops/run-monitoring', PageComponent: RunMonitoringPage, ToolbarComponent: null },
    { path: '/agentops/run-inspector', PageComponent: RunInspectorPage, ToolbarComponent: null },
    { path: '/agentops/run-lineage', PageComponent: RunLineagePage, ToolbarComponent: null },
    { path: '/agentops/metric-relations', PageComponent: MetricRelationsPage, ToolbarComponent: null },
    { path: '/agentops/signal-metric-mappings', PageComponent: SignalMetricMappingPage, ToolbarComponent: null },
    { path: '/agentops/signal-quality-rules', PageComponent: SignalQualityRulesPage, ToolbarComponent: null },
    { path: '/agentops/evaluation-alerts', PageComponent: EvaluationAlertsDashboardPage, ToolbarComponent: null },
    { path: '/agentops/alerts-escalations', PageComponent: AlertsEscalationsPage, ToolbarComponent: null },
    { path: '/agentops/domains-profiles', PageComponent: DomainProfilesPage, ToolbarComponent: null },
    { path: '/agentops/evaluation-profiles/new', PageComponent: EvaluationProfileEditorPage, ToolbarComponent: null },
    { path: '/agentops/profile-comparison', PageComponent: ProfileComparisonPage, ToolbarComponent: null },
    { path: '/agentops/metric-domains', PageComponent: MetricDomainsPage, ToolbarComponent: null },
    { path: '/agentops/domain-management', PageComponent: DomainManagementPage, ToolbarComponent: null },
    { path: '/agentops/evaluation-models', PageComponent: EvaluationModelsPage, ToolbarComponent: null },
    { path: '/agentops/formula-lab', PageComponent: FormulaLabPage, ToolbarComponent: null },
    { path: '/agentops/normalization', PageComponent: NormalizationWorkbenchPage, ToolbarComponent: null },
    { path: '/agentops/metric-library', PageComponent: MetricLibraryPage, ToolbarComponent: null },
    { path: '/agentops/agents/evaluation', PageComponent: AgentEvaluationPage, ToolbarComponent: null },
    { path: '/agentops/evaluation-panel', PageComponent: AgentEvaluationPanelPage, ToolbarComponent: null },
    { path: '/agentops/source-health', PageComponent: SourceHealthPage, ToolbarComponent: null },
    { path: '/agentops/security-compliance', PageComponent: SecurityCompliancePage, ToolbarComponent: null },
    { path: '/agentops/metrics/', PageComponent: MetricRiskDashboardPage, ToolbarComponent: null },
];

const normalizeRoutePath = (path: string) => (path.endsWith('/') ? path.slice(0, -1) : path);

const routeMatches = (pathname: string, routePath: string) => {
    const normalizedRoutePath = normalizeRoutePath(routePath);
    return pathname === normalizedRoutePath || pathname.startsWith(`${normalizedRoutePath}/`);
};

const PageSuspense: React.FC<{ children: React.ReactNode }> = ({ children }) => (
    <React.Suspense fallback={<div className="page-loading">Загружаем страницу...</div>}>
        {children}
    </React.Suspense>
);

const PageRouter = () => {
    const { pathname, search, navigate } = useRouter();

    // Перенаправление со старого URL /files на /knowledge
    if (pathname.startsWith('/files')) {
        navigate('/knowledge');
        return null;
    }

    // Приветственная страница
    if (pathname === '/welcome') {
        return <WelcomePage />;
    }

    if (pathname.startsWith('/chat') || pathname === '/') {
        return <ChatPage />;
    }

    if (pathname === '/agentops') {
        navigate('/agentops/observability');
        return null;
    }

    if (pathname === '/agentops/scenarios/new') {
        navigate(`/ai-agent-testing/scenarios/new${search}`);
        return null;
    }

    if (pathname.startsWith('/agentops/scenario-library')) {
        navigate(`${pathname.replace('/agentops/scenario-library', '/ai-agent-testing/scenario-library')}${search}`);
        return null;
    }

    if (pathname.startsWith('/agentops/scenario-coverage-matrix')) {
        navigate(`${pathname.replace('/agentops/scenario-coverage-matrix', '/ai-agent-testing/scenario-coverage-matrix')}${search}`);
        return null;
    }

    if (pathname.startsWith('/ai-agent-testing/runs/') && pathname.endsWith('/diagnostics')) {
        const runId = pathname.replace('/ai-agent-testing/runs/', '').replace('/diagnostics', '');
        return (
            <React.Suspense fallback={<div className="page-loading">Загружаем диагностику выполнения...</div>}>
                <AIAgentTestingRuntimeDiagnosticsPage runId={decodeURIComponent(runId)} />
            </React.Suspense>
        );
    }

    if (pathname.startsWith('/ai-agent-testing/runs/')) {
        const runId = pathname.replace('/ai-agent-testing/runs/', '');
        return <AIAgentTestingRunDetailPage runId={decodeURIComponent(runId)} />;
    }

    if (pathname.startsWith('/ai-agent-testing/compare')) {
        return <AIAgentTestingComparePage />;
    }

    if (pathname === '/ai-agent-testing/scenarios') {
        return <AIAgentTestingScenariosPage />;
    }

    if (pathname.startsWith('/ai-agent-testing/scenario-library/') && pathname.endsWith('/release-approval')) {
        return <PageSuspense><ScenarioReleaseApprovalPage /></PageSuspense>;
    }

    if (pathname.startsWith('/ai-agent-testing/scenarios/') && pathname !== '/ai-agent-testing/scenarios/new') {
        const scenarioId = pathname.replace('/ai-agent-testing/scenarios/', '');
        return <AIAgentTestingScenarioDetailPage scenarioId={decodeURIComponent(scenarioId)} />;
    }

    if (pathname === '/agentops/scenario-generator') {
        navigate(search ? `/ai-agent-testing/scenarios/new${search}` : getScenarioBuilderPath());
        return null;
    }

    if (pathname.startsWith('/agentops/runs/') && pathname.endsWith('/review')) {
        return <RunReviewDetailsPage />;
    }

    if (pathname.startsWith('/agentops/runs/') && pathname.endsWith('/monitoring')) {
        return <RunMonitoringPage />;
    }

    if (pathname.startsWith('/agentops/runs/') && pathname.endsWith('/failure-diagnostics')) {
        return <FailureDiagnosticsPage />;
    }

    if (pathname === '/agents/test-case-draft-generator/testbench') {
        return <AgentDraftTestbenchPage />;
    }

    if (pathname.startsWith('/agents/') && pathname.endsWith('/testbench')) {
        const agentName = pathname.replace('/agents/', '').replace('/testbench', '');
        return <AgentTestbenchPage agentName={decodeURIComponent(agentName)} />;
    }

    // Редактор страниц Базы знаний
    // Создание новой страницы: /knowledge/new
    if (pathname === '/knowledge/new') {
        return <KnowledgeEditorPage key="new" />;
    }

    // Редактирование файла: /knowledge/files/{fileId}/edit
    if (pathname.startsWith('/knowledge/files/') && pathname.endsWith('/edit')) {
        const fileId = pathname.replace('/knowledge/files/', '').replace('/edit', '');
        return <KnowledgeEditorPage key={`file-${fileId}`} fileId={fileId} itemType="file" />;
    }

    // Редактирование страницы: /knowledge/{id}/edit
    if (pathname.startsWith('/knowledge/') && pathname.endsWith('/edit')) {
        const pageId = pathname.replace('/knowledge/', '').replace('/edit', '');
        return <KnowledgeEditorPage key={pageId} pageId={pageId} />;
    }

    // Детали проекта тест-кейсов - используем новый интерфейс TestCasesPage
    if (pathname.startsWith('/tms/projects/')) {
        return <TestCasesPage />;
    }

    // Редактор черновика
    if (pathname.startsWith('/tms/drafts/') && pathname.endsWith('/edit')) {
        return <DraftEditorPage />;
    }

    // Просмотр черновика (путь вида /tms/drafts/{id} но не /edit)
    if (pathname.startsWith('/tms/drafts/') && !pathname.endsWith('/edit')) {
        return <DraftDetailPage />;
    }

    // Unified интерфейс тест-кейса (создание/редактирование)
    // Создание нового тест-кейса: /tms/new
    if (pathname === '/tms/new') {
        return <TestCaseUnifiedPage key="new" />;
    }

    // Редактор тест-кейса (создание/редактирование) - /tms/{uuid}/edit
    // Используем pathname как key, чтобы компонент перемонтировался при переходе с /tms/new
    if (pathname.startsWith('/tms/') && pathname.endsWith('/edit')) {
        return <TestCaseUnifiedPage key={pathname} />;
    }

    // Перенаправление со старого URL просмотра /tms/{uuid} на /tms/{uuid}/edit
    if (pathname.startsWith('/tms/') && !pathname.startsWith('/tms/projects/') && !pathname.startsWith('/tms/drafts/') && !pathname.endsWith('/edit')) {
        navigate(`${pathname}/edit`);
        return null;
    }

    // Детали проекта задач
    if (pathname.startsWith('/issues/projects/')) {
        return <IssuesPage />;
    }

    // Детальная страница задачи
    if (pathname.startsWith('/issues/') && pathname.endsWith('/edit')) {
        return <IssuesPage />;
    }

    if (pathname.startsWith('/issues/') && pathname.length > 8) {
        return <IssueDetailPage />;
    }

    const route = [...routes]
        .sort((left, right) => normalizeRoutePath(right.path).length - normalizeRoutePath(left.path).length)
        .find(r => routeMatches(pathname, r.path));

    if (route && route.PageComponent) {
        return (
            <PageSuspense>
                <route.PageComponent />
            </PageSuspense>
        );
    }

    return <WelcomePage />;
};

const AppLayout = () => {
    usePrefetchPages();
    return (
        <div id="root-layout">
            <RootSidebar />
            <div className="main-content-area">
                <main className="page-content">
                    <PageRouter />
                </main>
            </div>
        </div>
    );
};

const AppShell = () => {
    const { pathname } = useRouter();
    const isFullScreenWorkbench = pathname.startsWith('/agents/') && pathname.endsWith('/testbench');
    return isFullScreenWorkbench ? <PageRouter /> : <AppLayout />;
};

const AppRoot = () => {
    return (
        <QueryClientProvider client={queryClient}>
            <SettingsProvider>
                <ThemeApplier />
                <Toaster
                    position="bottom-right"
                    toastOptions={{
                        style: {
                            background: 'hsl(var(--background))',
                            color: 'hsl(var(--foreground))',
                            border: '1px solid hsl(var(--border))',
                        },
                    }}
                />
                <RouterProvider>
                    <AppShell />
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
            <AppRoot />
        </React.StrictMode>
    );
}
