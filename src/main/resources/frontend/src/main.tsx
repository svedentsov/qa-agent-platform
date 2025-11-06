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
 * Компонент-маршрутизатор, отвечающий за выбор и рендеринг
 * содержимого основной области <main> в зависимости от текущего URL.
 * @returns {React.ReactElement}
 */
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

    if (pathname.startsWith('/files')) {
        return <FileManagerPage />;
    }

    if (pathname.startsWith('/agents')) {
        return <AgentsPage />;
    }

    if (pathname.startsWith('/docs')) {
        return <DocsPage />;
    }


    // Fallback на страницу приветствия
    return <WelcomePage />;
};


/**
 * Корневой компонент макета приложения.
 * Определяет единую и неизменную структуру: глобальная боковая панель и основная область,
 * содержащая заголовок и контент страницы. Логика отображения заголовка и отступов
 * теперь является адаптивной.
 * @returns {React.ReactElement}
 */
const AppLayout = () => {
    const { pathname } = useRouter();

    // Определяем список маршрутов, которые должны отображаться без глобального заголовка и отступов
    const headerlessRoutes = ['/chat', '/docs'];
    const isHeaderlessPage = headerlessRoutes.some(route => pathname.startsWith(route)) || pathname === '/';

    const mainContentClass = `page-content ${isHeaderlessPage ? 'page-content--full-bleed' : ''}`;

    return (
        <div id="root-layout">
            <RootSidebar />
            <div className="main-content-area">
                {!isHeaderlessPage && <Header />}
                <main className={mainContentClass}>
                    <PageRouter />
                </main>
            </div>
        </div>
    );
};

const AppRoot = () => {
    return (
        <QueryClientProvider client={queryClient}>
            <ThemeApplier />
            <Toaster position="bottom-center" />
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
