import React, { useCallback, useEffect, useRef, useState } from 'react';
import { useRouter } from '../../hooks/useRouter';
import { useChatSessions } from '../../hooks/useChatSessions';
import { useChatSidebarStore } from '../../state/useChatSidebarStore';
import { usePersistentSidebarVisibility } from '../../components/containers';
import { ChatSidebar } from './ChatSidebar';
import { App as ChatApp } from './App';
import { WelcomePage } from '../../pages/WelcomePage';
import styles from './ChatPage.module.css';

const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;
export const CHAT_SIDEBAR_PERSISTENCE_KEY = 'chat-history';

export function ChatPage() {
    const { sessionId, navigate, search } = useRouter();
    const effectiveSessionId = sessionId && UUID_PATTERN.test(sessionId) ? sessionId : null;
    const [hasRedirected, setHasRedirected] = useState(false);
    const [isChatSidebarOpen, setIsChatSidebarOpen] = usePersistentSidebarVisibility(
        CHAT_SIDEBAR_PERSISTENCE_KEY,
        typeof window === 'undefined' ? true : window.innerWidth > 900,
    );
    const previousSessionIdRef = useRef(effectiveSessionId);
    const { sessions, isLoading, createChat, renameChat } = useChatSessions('');
    const setChatSidebarSearchTerm = useChatSidebarStore(state => state.setSearchTerm);

    const closeChatSidebar = useCallback(() => {
        setIsChatSidebarOpen(false);
    }, []);

    const toggleChatSidebar = useCallback(() => {
        setIsChatSidebarOpen(isOpen => !isOpen);
    }, []);

    useEffect(() => {
        if (typeof window === 'undefined') {
            return undefined;
        }

        const compactViewport = window.matchMedia('(max-width: 900px)');
        const closeForCompactViewport = (event?: MediaQueryListEvent) => {
            if (event?.matches) {
                closeChatSidebar();
            }
        };

        if (
            previousSessionIdRef.current !== effectiveSessionId
            && compactViewport.matches
        ) {
            closeChatSidebar();
        }
        previousSessionIdRef.current = effectiveSessionId;
        compactViewport.addEventListener('change', closeForCompactViewport);

        return () => {
            compactViewport.removeEventListener('change', closeForCompactViewport);
        };
    }, [closeChatSidebar, effectiveSessionId]);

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
        if (!effectiveSessionId) {
            return;
        }

        renameChat({ sessionId: effectiveSessionId, newName });
    }, [effectiveSessionId, renameChat]);

    const currentChatTitle = effectiveSessionId
        ? sessions.find(session => session.sessionId === effectiveSessionId)?.chatName
        : undefined;

    const chatSidebar = (
        <>
            {isChatSidebarOpen && (
                <div
                    className={styles.chatSidebarScrim}
                    onClick={closeChatSidebar}
                    aria-hidden="true"
                />
            )}
            <div
                className={`${styles.chatSidebarLayer} ${isChatSidebarOpen ? styles.chatSidebarLayerOpen : styles.chatSidebarLayerCollapsed}`}
                aria-hidden={isChatSidebarOpen ? undefined : true}
                {...(isChatSidebarOpen ? {} : { inert: '' })}
            >
                <ChatSidebar currentSessionId={effectiveSessionId} isOpen={isChatSidebarOpen} />
            </div>
        </>
    );

    const renderChatLayout = (content: React.ReactNode, withSiblingSidebar = true) => (
        <div className="chat-page-layout">
            <div className={styles.chatShell}>
                {withSiblingSidebar ? chatSidebar : null}
                {content}
            </div>
        </div>
    );

    useEffect(() => {
        if (effectiveSessionId || isLoading || hasRedirected) {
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

        if (promptId) {
            setHasRedirected(true);
            void createChat().then((newChat) => {
                navigateToSession(newChat.sessionId);
            });
            return;
        }

        if (sessions.length > 0) {
            navigateToSession(sessions[0].sessionId);
            setHasRedirected(true);
            return;
        }

        setHasRedirected(true);
    }, [createChat, effectiveSessionId, hasRedirected, isLoading, navigate, search, sessions]);

    if (!effectiveSessionId && isLoading) {
        return renderChatLayout(
            <div className={styles.chatLoadingContainer}>
                <div className={styles.chatLoadingSpinner} />
            </div>
        );
    }

    if (!effectiveSessionId && !isLoading && sessions.length === 0) {
        return renderChatLayout(<WelcomePage onCreateChat={handleCreateChatFromHeader} />);
    }

    if (effectiveSessionId) {
        return renderChatLayout(
            <ChatApp
                sessionId={effectiveSessionId}
                chatTitle={currentChatTitle}
                isChatSidebarOpen={isChatSidebarOpen}
                onToggleChatSidebar={toggleChatSidebar}
                onCreateChat={handleCreateChatFromHeader}
                onRenameChat={handleRenameChatFromHeader}
                workspaceLeading={chatSidebar}
            />,
            false
        );
    }

    return renderChatLayout(
        <div className={styles.chatLoadingContainer}>
            <div className={styles.chatLoadingSpinner} />
        </div>
    );
}
