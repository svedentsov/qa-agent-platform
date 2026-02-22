import React from 'react';
import ReactDOM from 'react-dom/client';
import './index.css';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { Toaster } from 'react-hot-toast';

import { WelcomePage } from './pages/WelcomePage';
import { AgentsPage } from './features/agents/AgentsPage';
import { AgentHistoryPage } from './features/agents/AgentHistoryPage';
import { PipelinesPage } from './features/pipelines/PipelinesPage';
import { DocsPage } from './pages/DocsPage';
import { PromptEditorPage } from './features/prompts';
import { SettingsPage } from './features/settings/SettingsPage';
import { IntegrationsPage } from './features/integrations/IntegrationsPage';
import { ModelsPage } from './features/models';
import { KnowledgeBasePage } from './features/knowledge';
import { TestCasesPage, DraftEditorPage, DraftDetailPage, TestCaseUnifiedPage } from './features/testcases';

import { App as ChatApp } from './features/chat/App';
import { ChatSidebar } from './features/chat/ChatSidebar';
import { AgentsPageToolbar } from './features/agents/components/AgentsPageToolbar';
import { IntegrationsPageToolbar } from './features/integrations/components/IntegrationsPageToolbar';
import { ModelsPageToolbar } from './features/models';

import { RootSidebar } from './components/RootSidebar';
import { Header } from './components/Header';
import { ThemeApplier } from './components/ThemeApplier';

import { SettingsProvider } from './features/settings/SettingsContext';

import { RouterProvider, useRouter } from './hooks/useRouter';

const queryClient = new QueryClient({
  defaultOptions: {
    queries: {
      staleTime: 1000 * 60 * 5,
      refetchOnWindowFocus: false,
    },
  },
});

const routes = [
    { path: '/agents', PageComponent: AgentsPage, ToolbarComponent: AgentsPageToolbar },
    { path: '/agent-history', PageComponent: AgentHistoryPage, ToolbarComponent: null },
    { path: '/pipelines', PageComponent: PipelinesPage, ToolbarComponent: null },
    { path: '/prompts', PageComponent: PromptEditorPage, ToolbarComponent: null },
    { path: '/docs', PageComponent: DocsPage, ToolbarComponent: null },
    { path: '/integrations', PageComponent: IntegrationsPage, ToolbarComponent: IntegrationsPageToolbar },
    { path: '/models', PageComponent: ModelsPage, ToolbarComponent: ModelsPageToolbar },
    { path: '/settings', PageComponent: SettingsPage, ToolbarComponent: null },
    { path: '/knowledge', PageComponent: KnowledgeBasePage, ToolbarComponent: null },
    { path: '/tms', PageComponent: TestCasesPage, ToolbarComponent: null },
    { path: '/chat', PageComponent: ChatApp, ToolbarComponent: null },
];

const PageRouter = () => {
    const { pathname, sessionId, navigate } = useRouter();

    // Перенаправление со старого URL /files на /knowledge
    if (pathname.startsWith('/files')) {
        navigate('/knowledge');
        return null;
    }

    if (pathname.startsWith('/chat') || pathname === '/') {
        return (
            <div className="chat-page-layout">
                <ChatSidebar currentSessionId={sessionId} />
                {sessionId ? <ChatApp sessionId={sessionId} /> : <WelcomePage />}
            </div>
        );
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

    const route = routes.find(r => pathname.startsWith(r.path));

    if (route && route.PageComponent) {
        return <route.PageComponent />;
    }

    return <WelcomePage />;
};

const AppLayout = () => {
    const { pathname } = useRouter();
    const route = routes.find(r => pathname.startsWith(r.path));

    return (
        <div id="root-layout">
            <RootSidebar />
            <div className="main-content-area">
                <Header
                    DefaultToolbar={route?.ToolbarComponent ?? null}
                />
                <main className="page-content">
                    <PageRouter />
                </main>
            </div>
        </div>
    );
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
                    <AppLayout />
                </RouterProvider>
            </SettingsProvider>
        </QueryClientProvider>
    );
};

const rootEl = document.getElementById('app-root');
if (rootEl) {
    ReactDOM.createRoot(rootEl).render(
        <React.StrictMode>
            <AppRoot />
        </React.StrictMode>
    );
}
