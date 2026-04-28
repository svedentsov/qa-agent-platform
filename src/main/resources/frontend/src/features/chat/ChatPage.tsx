import React, { useEffect, useState } from 'react';
import { useRouter } from '../../hooks/useRouter';
import { useChatSessions } from '../../hooks/useChatSessions';
import { ChatSidebar } from './ChatSidebar';
import { App as ChatApp } from './App';
import { WelcomePage } from '../../pages/WelcomePage';
import styles from './ChatPage.module.css';

export function ChatPage() {
    const { sessionId, navigate, search } = useRouter();
    const [hasRedirected, setHasRedirected] = useState(false);
    const { sessions, isLoading, createChat } = useChatSessions('');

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
        return (
            <div className="chat-page-layout">
                <ChatSidebar currentSessionId={sessionId} />
                <div className={styles.chatLoadingContainer}>
                    <div className={styles.chatLoadingSpinner} />
                </div>
            </div>
        );
    }

    if (!sessionId && !isLoading && sessions.length === 0) {
        return (
            <div className="chat-page-layout">
                <ChatSidebar currentSessionId={sessionId} />
                <WelcomePage />
            </div>
        );
    }

    if (sessionId) {
        return (
            <div className="chat-page-layout">
                <ChatSidebar currentSessionId={sessionId} />
                <ChatApp sessionId={sessionId} />
            </div>
        );
    }

    return (
        <div className="chat-page-layout">
            <ChatSidebar currentSessionId={sessionId} />
            <div className={styles.chatLoadingContainer}>
                <div className={styles.chatLoadingSpinner} />
            </div>
        </div>
    );
}
