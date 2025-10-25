import React, { useState, useRef, useEffect, useMemo, useCallback } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { useChatSessions } from '../../hooks/useChatSessions';
import { useRouter } from '../../hooks/useRouter';
import { useNotificationStore } from '../../state/notificationStore';
import { useChatSidebarStore } from '../../state/useChatSidebarStore';
import { ChatListItem } from './components/ChatListItem';
import { Plus } from 'lucide-react';
import { api } from '../../api';
import styles from './ChatSidebar.module.css';

/**
 * @interface ChatSidebarProps
 * @description Пропсы для компонента боковой панели чатов.
 */
interface ChatSidebarProps {
  /** @param {string | null} currentSessionId - ID текущей активной сессии чата. */
  currentSessionId: string | null;
}

/**
 * Компонент боковой панели, отображающий список чатов и управляющий навигацией.
 * @param {ChatSidebarProps} props - Пропсы компонента.
 * @returns {React.ReactElement}
 */
export function ChatSidebar({ currentSessionId }: ChatSidebarProps) {
  const { sessions, isLoading, createChat, deleteChat, renameChat } = useChatSessions();
  const { navigate } = useRouter();
  const { notifications, clearNotification } = useNotificationStore();
  const searchTerm = useChatSidebarStore((state) => state.searchTerm);
  const [isScrolled, setIsScrolled] = useState(false);
  const scrollContainerRef = useRef<HTMLDivElement>(null);
  const queryClient = useQueryClient();

  const filteredSessions = useMemo(() => {
    if (!sessions) return [];
    if (!searchTerm) return sessions;
    return sessions.filter(session =>
      session.chatName.toLowerCase().includes(searchTerm.toLowerCase())
    );
  }, [sessions, searchTerm]);

  useEffect(() => {
    const scrollContainer = scrollContainerRef.current;
    if (!scrollContainer) return;

    const handleScroll = () => {
      setIsScrolled(scrollContainer.scrollTop > 0);
    };

    scrollContainer.addEventListener('scroll', handleScroll, { passive: true });
    handleScroll();

    return () => scrollContainer.removeEventListener('scroll', handleScroll);
  }, [isLoading]);

  const handleNavigation = useCallback((sessionId: string) => {
    if (notifications.has(sessionId)) {
      clearNotification(sessionId);
    }
    queryClient.prefetchQuery({
      queryKey: ['messages', sessionId],
      queryFn: () => api.fetchMessages(sessionId),
    });
    navigate(`/chat?sessionId=${sessionId}`);
  }, [navigate, notifications, clearNotification, queryClient]);

  const handleRename = useCallback((sessionId: string, newName: string) => {
    renameChat({ sessionId, newName });
  }, [renameChat]);

  const handleDelete = useCallback((sessionId: string) => {
    if (window.confirm(`Вы уверены, что хотите удалить этот чат?`)) {
        deleteChat(sessionId);
    }
  }, [deleteChat]);

  return (
    <nav className={styles.sidebar}>
      <div className={`${styles.sidebarHeader} ${isScrolled ? styles.scrolled : ''}`}>
        <button className={styles.newChatButton} onClick={() => createChat()}>
          <Plus size={16} aria-hidden="true" />
          <span className={styles.chatTitle}>Новый чат</span>
        </button>
      </div>

      <div ref={scrollContainerRef} className={`${styles.sidebarContent} customScrollbar`}>
        {isLoading && <div className={styles.centered}><div className={styles.spinner} role="status" aria-label="Загрузка чатов"></div></div>}

        {!isLoading && filteredSessions.length === 0 && (
            <div className={styles.emptyState}>
                <small>{searchTerm ? 'Чаты не найдены.' : 'История чатов пуста.'}</small>
            </div>
        )}

        {!isLoading && filteredSessions.length > 0 && (
          <ul className={styles.navList}>
            {filteredSessions.map(session => (
              <li key={session.sessionId}>
                <ChatListItem
                  session={session}
                  isActive={session.sessionId === currentSessionId}
                  hasNotification={notifications.has(session.sessionId)}
                  onNavigate={handleNavigation}
                  onRename={(newName) => handleRename(session.sessionId, newName)}
                  onDelete={() => handleDelete(session.sessionId)}
                />
              </li>
            ))}
          </ul>
        )}
      </div>
    </nav>
  );
}
