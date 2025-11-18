import React, { useState, useRef, useEffect, useCallback, useLayoutEffect, RefObject, useMemo } from 'react';
import { useChatSessions } from '../../hooks/useChatSessions';
import { useRouter } from '../../hooks/useRouter';
import { useNotificationStore } from '../../state/notificationStore';
import { useChatSidebarStore } from '../../state/useChatSidebarStore';
import { useDebounce } from '../../hooks/useDebounce';
import { useSlidingHighlight } from '../../hooks/useSlidingHighlight';
import { ChatListItem } from './components/ChatListItem';
import { SearchInput } from '../../components/SearchInput';
import { Plus } from 'lucide-react';
import styles from './ChatSidebar.module.css';

/**
 * @interface ChatSidebarProps
 * @description Пропсы для компонента боковой панели чатов.
 * @param {string | null} currentSessionId - ID текущей активной сессии чата.
 */
interface ChatSidebarProps {
  currentSessionId: string | null;
}

/**
 * @description Кастомный хук для определения, является ли контент в элементе прокручиваемым.
 */
const useScrollDetection = (ref: RefObject<HTMLElement>): boolean => {
    const [isScrollable, setIsScrollable] = useState(false);

    useLayoutEffect(() => {
        const element = ref.current;
        if (!element) return;

        const checkForScroll = () => {
            const hasScrollbar = element.scrollHeight > element.clientHeight;
            setIsScrollable(hasScrollbar);
        };

        const resizeObserver = new ResizeObserver(checkForScroll);
        resizeObserver.observe(element);

        checkForScroll();

        return () => resizeObserver.disconnect();
    }, [ref]);

    return isScrollable;
};


/**
 * Компонент боковой панели, отображающий список чатов и управляющий навигацией и поиском.
 */
export function ChatSidebar({ currentSessionId }: ChatSidebarProps) {
  const { searchTerm, setSearchTerm } = useChatSidebarStore();
  const debouncedSearchTerm = useDebounce(searchTerm, 300);
  const { sessions, isLoading, createChat, deleteChat } = useChatSessions(debouncedSearchTerm);
  const { navigate } = useRouter();
  const { notifications, clearNotification } = useNotificationStore();
  const searchInputRef = useRef<HTMLInputElement>(null);
  const contentRef = useRef<HTMLDivElement>(null);
  const navListRef = useRef<HTMLUListElement>(null);
  const isContentScrollable = useScrollDetection(contentRef);

  // Создаем стабильный ключ, зависящий от порядка ID сессий.
  // Если порядок меняется (например, после переименования), этот ключ изменится,
  // заставляя хук пересчитать позицию подсветки.
  const sessionOrderKey = useMemo(() => sessions.map(s => s.sessionId).join(','), [sessions]);

  const highlightStyle = useSlidingHighlight(
      navListRef,
      currentSessionId,
      { direction: 'vertical' },
      [sessionOrderKey] // Передаем ключ порядка как зависимость
  );

  useEffect(() => {
    const handleGlobalKeyDown = (event: KeyboardEvent) => {
      const isModifierPressed = event.metaKey || event.ctrlKey;
      const isSearchKey = event.key.toLowerCase() === 'f' || event.key.toLowerCase() === 'а';

      if (isModifierPressed && isSearchKey) {
        event.preventDefault();
        searchInputRef.current?.focus();
      }
    };
    document.addEventListener('keydown', handleGlobalKeyDown);
    return () => document.removeEventListener('keydown', handleGlobalKeyDown);
  }, []);

  const handleCreateChat = useCallback(async () => {
    const newChat = await createChat();
    setSearchTerm('');
    navigate(`/chat?sessionId=${newChat.sessionId}`);
  }, [createChat, navigate, setSearchTerm]);

  const handleNavigation = useCallback((sessionId: string) => {
    if (notifications.has(sessionId)) {
      clearNotification(sessionId);
    }
    navigate(`/chat?sessionId=${sessionId}`);
  }, [navigate, notifications, clearNotification]);

  const handleDelete = useCallback((sessionId: string) => {
    if (window.confirm(`Вы уверены, что хотите удалить этот чат?`)) {
      deleteChat(sessionId);
      if (currentSessionId === sessionId) {
        navigate('/chat');
      }
    }
  }, [deleteChat, currentSessionId, navigate]);

  const sidebarClasses = `${styles.sidebar} ${isContentScrollable ? styles.isScrollable : ''}`;

  return (
    <nav className={sidebarClasses}>
      <div className={styles.sidebarTop}>
        <SearchInput
            ref={searchInputRef}
            value={searchTerm}
            onChange={setSearchTerm}
            placeholder="Поиск в чатах (Ctrl+F)"
            aria-label="Поиск в чатах (Ctrl+F)"
            isAlwaysHighlighted={!!searchTerm}
        />
      </div>

      <div ref={contentRef} className={`${styles.sidebarContent} customScrollbar`}>
        {isLoading && <div className={styles.centered}><div className={styles.spinner} role="status" aria-label="Загрузка чатов"></div></div>}

        {!isLoading && sessions.length === 0 && (
            <div className={styles.emptyState}>
                <small>{searchTerm ? 'Чаты не найдены.' : 'История чатов пуста.'}</small>
            </div>
        )}

        {!isLoading && sessions.length > 0 && (
          <div className={styles.navListWrapper}>
            <div className={styles.highlight} style={highlightStyle} />
            <ul ref={navListRef} className={styles.navList}>
              {sessions.map(session => (
                <li key={session.sessionId} data-highlight-id={session.sessionId}>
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
          </div>
        )}
      </div>

      <div className={styles.sidebarFooter}>
        <button
            onClick={handleCreateChat}
            className={styles.newChatButton}
        >
          <Plus size={16} aria-hidden="true" />
          <span>Новый чат</span>
        </button>
      </div>
    </nav>
  );
}
