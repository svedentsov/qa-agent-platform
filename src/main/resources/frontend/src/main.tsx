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

// Features
import { App as ChatApp } from './features/chat/App';
import { ChatSidebar } from './features/chat/ChatSidebar';
import { AgentsPageToolbar } from './features/agents/components/AgentsPageToolbar';
import { FileManagerHeaderToolbar } from './features/file-manager/components/FileManagerHeaderToolbar';

// Shared UI Components
import { RootSidebar } from './components/RootSidebar';
import { Header } from './components/Header';
import { ThemeApplier } from './components/ThemeApplier';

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

/**
 * @description Конфигурация маршрутов приложения. Для каждого пути определяется
 * компонент страницы, заголовок и опциональная панель инструментов.
 */
const routes = [
    { path: '/files', PageComponent: FileManagerPage, title: 'Файловый менеджер', ToolbarComponent: FileManagerHeaderToolbar },
    { path: '/agents', PageComponent: AgentsPage, title: 'Каталог агентов', ToolbarComponent: AgentsPageToolbar },
    { path: '/docs', PageComponent: DocsPage, title: null, ToolbarComponent: null },
    // Маршрут для чата должен быть последним, так как он более общий
    { path: '/chat', PageComponent: ChatApp, title: null, ToolbarComponent: null },
];

/**
 * Компонент-маршрутизатор, отвечающий за выбор и рендеринг
 * содержимого основной области <main> в зависимости от текущего URL.
 * @returns {React.ReactElement}
 */
const PageRouter = () => {
    const { pathname, sessionId } = useRouter();

    // Специальная логика для корневого пути и чата
    if (pathname.startsWith('/chat') || pathname === '/') {
        return (
            <div className="chat-page-layout">
                <ChatSidebar currentSessionId={sessionId} />
                {sessionId ? <ChatApp sessionId={sessionId} /> : <WelcomePage />}
            </div>
        );
    }

    // Поиск соответствующего маршрута в конфигурации
    const route = routes.find(r => pathname.startsWith(r.path));

    if (route && route.PageComponent) {
        return <route.PageComponent />;
    }

    // Fallback на страницу приветствия для неизвестных маршрутов
    return <WelcomePage />;
};

/**
 * Корневой компонент макета приложения (App Shell).
 * Определяет единую и неизменную структуру: глобальная боковая панель и основная область,
 * содержащая заголовок и контент страницы.
 * @returns {React.ReactElement}
 */
const AppLayout = () => {
    const { pathname } = useRouter();
    const route = routes.find(r => pathname.startsWith(r.path));

    return (
        <div id="root-layout">
            <RootSidebar />
            <div className="main-content-area">
                <Header
                    title={route?.title ?? null}
                    Toolbar={route?.ToolbarComponent ?? null}
                />
                <main className="page-content">
                    <PageRouter />
                </main>
            </div>
        </div>
    );
};


/**
 * Главный корневой компонент приложения.
 * Инициализирует всех необходимых провайдеров (React Query, Router, Theme).
 * @returns {React.ReactElement}
 */
const AppRoot = () => {
    return (
        <QueryClientProvider client={queryClient}>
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
