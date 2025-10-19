import React, { useState, useRef, useEffect } from 'react';
import { useChatSessions } from '../../hooks/useChatSessions';
import { useRouter } from '../../hooks/useRouter';
import { useNotificationStore } from '../../state/notificationStore';
import { ChatListItem } from './components/ChatListItem';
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
 * Является "умным" компонентом, который получает данные и функции для мутаций из хука `useChatSessions`.
 * @param {ChatSidebarProps} props - Пропсы компонента.
 * @returns {React.ReactElement}
 */
export function ChatSidebar({ currentSessionId }: ChatSidebarProps) {
  const { sessions, isLoading, createChat, deleteChat, renameChat } = useChatSessions();
  const { navigate } = useRouter();
  const { notifications, clearNotification } = useNotificationStore();
  const [isScrolled, setIsScrolled] = useState(false);
  const scrollContainerRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    const scrollContainer = scrollContainerRef.current;
    if (!scrollContainer) return;

    const handleScroll = () => {
      setIsScrolled(scrollContainer.scrollTop > 0);
    };

    scrollContainer.addEventListener('scroll', handleScroll, { passive: true });
    // Проверяем состояние скролла при монтировании
    handleScroll();

    return () => scrollContainer.removeEventListener('scroll', handleScroll);
  }, [isLoading]); // Перезапускаем эффект, когда список появляется после загрузки

  const handleNavigation = (sessionId: string) => {
    if (notifications.has(sessionId)) {
      clearNotification(sessionId);
    }
    navigate(`/chat?sessionId=${sessionId}`);
  };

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

        {!isLoading && sessions.length === 0 && (
            <div className={styles.emptyState}>
                <small>История чатов пуста.</small>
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
                  onRename={(newName) => renameChat({ sessionId: session.sessionId, newName })}
                  onDelete={() => {
                    if (window.confirm(`Вы уверены, что хотите удалить чат "${session.chatName}"?`)) {
                      deleteChat(session.sessionId);
                    }
                  }}
                />
              </li>
            ))}
          </ul>
        )}
      </div>
    </nav>
  );
}
