import React, { useState, useRef, useEffect, useCallback } from 'react';
import { useChatSessions } from '../../hooks/useChatSessions';
import { useRouter } from '../../hooks/useRouter';
import { useNotificationStore } from '../../state/notificationStore';
import { useChatSidebarStore } from '../../state/useChatSidebarStore';
import { useDebounce } from '../../hooks/useDebounce';
import { ChatListItem } from './components/ChatListItem';
import { SearchInput } from '../../components/SearchInput';
import { SuperellipseContainer } from '../../components/SuperellipseContainer';
import { Plus } from 'lucide-react';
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
  const { searchTerm, setSearchTerm } = useChatSidebarStore();
  const debouncedSearchTerm = useDebounce(searchTerm, 300);
  const { sessions, isLoading, createChat, deleteChat } = useChatSessions(debouncedSearchTerm);
  const { navigate } = useRouter();
  const { notifications, clearNotification } = useNotificationStore();
  const [isScrolled, setIsScrolled] = useState(false);
  const scrollContainerRef = useRef<HTMLDivElement>(null);
  const searchInputRef = useRef<HTMLInputElement>(null);

  useEffect(() => {
    const scrollContainer = scrollContainerRef.current;
    if (!scrollContainer) return;
    const handleScroll = () => setIsScrolled(scrollContainer.scrollTop > 0);
    scrollContainer.addEventListener('scroll', handleScroll, { passive: true });
    handleScroll();
    return () => scrollContainer.removeEventListener('scroll', handleScroll);
  }, [isLoading]);

  useEffect(() => {
    const handleGlobalKeyDown = (event: KeyboardEvent) => {
      if (event.ctrlKey && event.code === 'KeyF') {
        event.preventDefault();
        searchInputRef.current?.focus();
      }
    };
    document.addEventListener('keydown', handleGlobalKeyDown);
    return () => document.removeEventListener('keydown', handleGlobalKeyDown);
  }, []);

  const handleCreateChat = useCallback(() => {
      createChat().then((newChat) => {
          setSearchTerm('');
          navigate(`/chat?sessionId=${newChat.sessionId}`);
      });
  }, [createChat, navigate, setSearchTerm]);

  const handleNavigation = useCallback((sessionId: string) => {
    if (notifications.has(sessionId)) {
      clearNotification(sessionId);
    }
    navigate(`/chat?sessionId=${sessionId}`);
  }, [navigate, notifications, clearNotification]);

  const handleDelete = useCallback((sessionId: string) => {
    if (window.confirm(`Вы уверены, что хотите удалить этот чат?`)) {
        deleteChat(sessionId, {
            onSuccess: () => {
                if (currentSessionId === sessionId) {
                    navigate('/chat');
                }
            }
        });
    }
  }, [deleteChat, currentSessionId, navigate]);

  return (
    <nav className={styles.sidebar}>
      <div className={`${styles.sidebarHeader} ${isScrolled ? styles.scrolled : ''}`}>
        <h2 className={styles.sidebarTitle}>Чаты</h2>
        <SuperellipseContainer
            onClick={handleCreateChat}
            className={styles.newChatButton}
            role="button"
            tabIndex={0}
        >
          <Plus size={16} aria-hidden="true" />
          <span>Новый чат</span>
        </SuperellipseContainer>
      </div>

      <div className={styles.searchContainer}>
        <SearchInput
            ref={searchInputRef}
            value={searchTerm}
            onChange={setSearchTerm}
            placeholder="Поиск в чатах..."
            aria-label="Поиск в чатах (Ctrl+F)"
            isAlwaysHighlighted={true}
        />
      </div>

      <div ref={scrollContainerRef} className={`${styles.sidebarContent} customScrollbar`}>
        {isLoading && <div className={styles.centered}><div className={styles.spinner} role="status" aria-label="Загрузка чатов"></div></div>}

        {!isLoading && sessions.length === 0 && (
            <div className={styles.emptyState}>
                <small>{searchTerm ? 'Чаты не найдены.' : 'История чатов пуста.'}</small>
            </div>
        )}

        {!isLoading && sessions.length > 0 && (
          <ul className={styles.navList}>
            {sessions.map(session => (
              <li key={session.sessionId}>
                <ChatListItem
                  session={session}
                  isActive={session.sessionId === currentSessionId}
                  hasNotification={notifications.has(session.sessionId)}
                  onNavigate={handleNavigation}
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
