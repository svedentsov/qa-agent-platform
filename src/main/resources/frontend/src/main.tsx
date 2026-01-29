import React from 'react';
import ReactDOM from 'react-dom/client';
import './index.css';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { Toaster } from 'react-hot-toast';

// Pages
import { WelcomePage } from './pages/WelcomePage';
import { FileManagerPage } from './features/file-manager/FileManagerPage';
import { AgentsPage } from './features/agents/AgentsPage';
import { DocsPage } from './pages/DocsPage';
import { PromptEditorPage } from './features/prompts/PromptEditorPage';
import { SettingsPage } from './features/settings/SettingsPage';
import { IntegrationsPage } from './features/integrations/IntegrationsPage';
import { ModelsPage } from './features/models/ModelsPage';

// Features (Apps & Toolbars)
import { App as ChatApp } from './features/chat/App';
import { ChatSidebar } from './features/chat/ChatSidebar';
import { AgentsPageToolbar } from './features/agents/components/AgentsPageToolbar';
import { FileManagerHeaderToolbar } from './features/file-manager/components/FileManagerHeaderToolbar';
import { IntegrationsPageToolbar } from './features/integrations/components/IntegrationsPageToolbar';
import { ModelsPageToolbar } from './features/models/components/ModelsPageToolbar';

// Shared UI Components
import { RootSidebar } from './components/RootSidebar';
import { Header } from './components/Header';
import { ThemeApplier } from './components/ThemeApplier';

// Contexts
import { SettingsProvider } from './features/settings/SettingsContext'; // Импорт провайдера

// App Logic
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
    { path: '/files', PageComponent: FileManagerPage, ToolbarComponent: FileManagerHeaderToolbar },
    { path: '/agents', PageComponent: AgentsPage, ToolbarComponent: AgentsPageToolbar },
    { path: '/prompts', PageComponent: PromptEditorPage, ToolbarComponent: null },
    { path: '/docs', PageComponent: DocsPage, ToolbarComponent: null },
    { path: '/integrations', PageComponent: IntegrationsPage, ToolbarComponent: IntegrationsPageToolbar },
    { path: '/models', PageComponent: ModelsPage, ToolbarComponent: ModelsPageToolbar },
    { path: '/settings', PageComponent: SettingsPage, ToolbarComponent: null },
    { path: '/chat', PageComponent: ChatApp, ToolbarComponent: null },
];

const PageRouter = () => {
    const { pathname, sessionId } = useRouter();

    if (pathname.startsWith('/chat') || pathname === '/') {
        return (
            <div className="chat-page-layout">
                <ChatSidebar currentSessionId={sessionId} />
                {sessionId ? <ChatApp sessionId={sessionId} /> : <WelcomePage />}
            </div>
        );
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
            {/* Оборачиваем всё приложение в SettingsProvider */}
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
} else {
    console.error('Не найден корневой элемент #app-root.');
}
