import React, { useEffect, useState } from 'react';
import { useRouter } from '../../hooks/useRouter';
import { useChatSessions } from '../../hooks/useChatSessions';
import { ChatSidebar } from './ChatSidebar';
import { App as ChatApp } from './App';
import { WelcomePage } from '../../pages/WelcomePage';
import styles from './ChatPage.module.css';

export function ChatPage() {
    const { sessionId, navigate } = useRouter();
    const [hasRedirected, setHasRedirected] = useState(false);
    
    // Загружаем список сессий без поискового запроса
    const { sessions, isLoading } = useChatSessions('');

    useEffect(() => {
        // Если нет sessionId и загрузка завершена
        if (!sessionId && !isLoading && !hasRedirected) {
            if (sessions.length > 0) {
                // Если есть сессии, перенаправляем на первую
                const firstSessionId = sessions[0].sessionId;
                navigate(`/chat?sessionId=${firstSessionId}`);
            }
            // Помечаем что проверка выполнена
            setHasRedirected(true);
        }
    }, [sessionId, sessions, isLoading, navigate, hasRedirected]);

    // Показываем загрузку пока проверяем наличие сессий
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

    // Если нет sessionId и нет сессий - показываем приветственный экран
    if (!sessionId && !isLoading && sessions.length === 0) {
        return (
            <div className="chat-page-layout">
                <ChatSidebar currentSessionId={sessionId} />
                <WelcomePage />
            </div>
        );
    }

    // Если есть sessionId - показываем чат
    if (sessionId) {
        return (
            <div className="chat-page-layout">
                <ChatSidebar currentSessionId={sessionId} />
                <ChatApp sessionId={sessionId} />
            </div>
        );
    }

    // Заглушка на время редиректа
    return (
        <div className="chat-page-layout">
            <ChatSidebar currentSessionId={sessionId} />
            <div className={styles.chatLoadingContainer}>
                <div className={styles.chatLoadingSpinner} />
            </div>
        </div>
    );
}