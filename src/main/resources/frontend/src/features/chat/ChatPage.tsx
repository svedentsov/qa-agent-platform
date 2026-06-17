import React, { useCallback, useEffect, useState } from 'react';
import { useRouter } from '../../hooks/useRouter';
import { useChatSessions } from '../../hooks/useChatSessions';
import { useChatSidebarStore } from '../../state/useChatSidebarStore';
import { ChatSidebar } from './ChatSidebar';
import { App as ChatApp } from './App';
import { WelcomePage } from '../../pages/WelcomePage';
import styles from './ChatPage.module.css';

export function ChatPage() {
    const { sessionId, navigate, search } = useRouter();
    const [hasRedirected, setHasRedirected] = useState(false);
    const [isChatSidebarOpen, setIsChatSidebarOpen] = useState(() => (
        typeof window === 'undefined' ? true : window.innerWidth > 900
    ));
    const { sessions, isLoading, createChat, renameChat } = useChatSessions('');
    const setChatSidebarSearchTerm = useChatSidebarStore(state => state.setSearchTerm);

    const closeChatSidebar = useCallback(() => {
        setIsChatSidebarOpen(false);
    }, []);

    const toggleChatSidebar = useCallback(() => {
        setIsChatSidebarOpen(isOpen => !isOpen);
    }, []);

    useEffect(() => {
        if (typeof window !== 'undefined' && window.matchMedia('(max-width: 900px)').matches) {
            closeChatSidebar();
        }
    }, [closeChatSidebar, sessionId]);

    useEffect(() => {
        if (!isChatSidebarOpen) {
            return;
        }

        const handleKeyDown = (event: KeyboardEvent) => {
            if (
                event.key === 'Escape'
                && typeof window !== 'undefined'
                && window.matchMedia('(max-width: 900px)').matches
            ) {
                closeChatSidebar();
            }
        };

        window.addEventListener('keydown', handleKeyDown);
        return () => window.removeEventListener('keydown', handleKeyDown);
    }, [closeChatSidebar, isChatSidebarOpen]);

    const handleCreateChatFromHeader = useCallback(() => {
        setChatSidebarSearchTerm('');
        void createChat().then((newChat) => {
            if (typeof window !== 'undefined' && window.matchMedia('(max-width: 900px)').matches) {
                closeChatSidebar();
            }
            navigate(`/chat?sessionId=${newChat.sessionId}`);
        });
    }, [closeChatSidebar, createChat, navigate, setChatSidebarSearchTerm]);

    const handleRenameChatFromHeader = useCallback((newName: string) => {
        if (!sessionId) {
            return;
        }

        renameChat({ sessionId, newName });
    }, [renameChat, sessionId]);

    const currentChatTitle = sessionId
        ? sessions.find(session => session.sessionId === sessionId)?.chatName
        : undefined;

    const renderChatLayout = (content: React.ReactNode) => (
        <div className="chat-page-layout">
            <div className={styles.chatShell}>
                {isChatSidebarOpen && (
                    <div
                        className={styles.chatSidebarScrim}
                        onClick={closeChatSidebar}
                        aria-hidden="true"
                    />
                )}
                <div className={`${styles.chatSidebarLayer} ${isChatSidebarOpen ? styles.chatSidebarLayerOpen : styles.chatSidebarLayerCollapsed}`}>
                    <ChatSidebar currentSessionId={sessionId} />
                </div>
                {content}
            </div>
        </div>
    );

    useEffect(() => {
        if (sessionId || isLoading || hasRedirected) {
            return;
        }

        const promptId = new URLSearchParams(search).get('promptId');
        const navigateToSession = (targetSessionId: string) => {
            const params = new URLSearchParams({ sessionId: targetSessionId });
            if (promptId) {
                params.set('promptId', promptId);
            }
            navigate(`/chat?${params.toString()}`);
        };

        if (sessions.length > 0) {
            navigateToSession(sessions[0].sessionId);
            setHasRedirected(true);
            return;
        }

        if (promptId) {
            setHasRedirected(true);
            void createChat().then((newChat) => {
                navigateToSession(newChat.sessionId);
            });
            return;
        }

        setHasRedirected(true);
    }, [createChat, hasRedirected, isLoading, navigate, search, sessionId, sessions]);

    if (!sessionId && isLoading) {
        return renderChatLayout(
            <div className={styles.chatLoadingContainer}>
                <div className={styles.chatLoadingSpinner} />
            </div>
        );
    }

    if (!sessionId && !isLoading && sessions.length === 0) {
        return renderChatLayout(<WelcomePage />);
    }

    if (sessionId) {
        return renderChatLayout(
            <ChatApp
                sessionId={sessionId}
                chatTitle={currentChatTitle}
                isChatSidebarOpen={isChatSidebarOpen}
                onToggleChatSidebar={toggleChatSidebar}
                onCreateChat={handleCreateChatFromHeader}
                onRenameChat={handleRenameChatFromHeader}
            />
        );
    }

    return renderChatLayout(
        <div className={styles.chatLoadingContainer}>
            <div className={styles.chatLoadingSpinner} />
        </div>
    );
}
