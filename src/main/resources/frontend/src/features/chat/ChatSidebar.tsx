import React, { useRef, useCallback, useLayoutEffect, RefObject, useMemo } from 'react';
import { useChatSessions } from '../../hooks/useChatSessions';
import { useRouter } from '../../hooks/useRouter';
import { useNotificationStore } from '../../state/notificationStore';
import { useChatSidebarStore } from '../../state/useChatSidebarStore';
import { useStreamingStore } from '../../state/streamingStore';
import { useDebounce } from '../../hooks/useDebounce';
import { ChatList } from './components/organisms';
import { SearchInput } from '../../components/SearchInput';
import { Tooltip } from '../../components/Tooltip';
import { ScrollOverlay } from '../../components/scroll/organisms/ScrollOverlay';
import { Plus } from 'lucide-react';
import styles from './ChatSidebar.module.css';

interface ChatSidebarProps {
  currentSessionId: string | null;
}

let savedChatSidebarScrollTop = 0;

const useScrollDetection = (ref: RefObject<HTMLElement>): boolean => {
    const [isScrollable, setIsScrollable] = React.useState(false);
    useLayoutEffect(() => {
        const element = ref.current;
        if (!element) return;
        const checkForScroll = () => setIsScrollable(element.scrollHeight > element.clientHeight);
        const resizeObserver = new ResizeObserver(checkForScroll);
        resizeObserver.observe(element);
        checkForScroll();
        return () => resizeObserver.disconnect();
    }, [ref]);
    return isScrollable;
};

export function ChatSidebar({ currentSessionId }: ChatSidebarProps) {
  const { searchTerm, setSearchTerm } = useChatSidebarStore();
  const debouncedSearchTerm = useDebounce(searchTerm, 300);
  const { sessions, isLoading, createChat, deleteChat, renameChat, reorderChats } = useChatSessions(debouncedSearchTerm);
  const { navigate } = useRouter();
  const { notifications, clearNotification } = useNotificationStore();

  const activeStreams = useStreamingStore(state => state.activeStreams);

  const searchInputRef = useRef<HTMLInputElement>(null);
  const contentRef = useRef<HTMLDivElement>(null);
  const isContentScrollable = useScrollDetection(contentRef);

  const saveSidebarScrollPosition = useCallback(() => {
    const element = contentRef.current;
    if (!element || debouncedSearchTerm.trim()) {
      return;
    }
    savedChatSidebarScrollTop = element.scrollTop;
  }, [debouncedSearchTerm]);

  useLayoutEffect(() => {
    const element = contentRef.current;
    if (!element || debouncedSearchTerm.trim() || isLoading) {
      return;
    }

    const frameId = requestAnimationFrame(() => {
      const maxScrollTop = Math.max(0, element.scrollHeight - element.clientHeight);
      element.scrollTop = Math.min(savedChatSidebarScrollTop, maxScrollTop);
    });

    return () => cancelAnimationFrame(frameId);
  }, [debouncedSearchTerm, isLoading, sessions.length]);

  useLayoutEffect(() => {
    const element = contentRef.current;
    if (!element) {
      return;
    }

    element.addEventListener('scroll', saveSidebarScrollPosition, { passive: true });

    return () => {
      saveSidebarScrollPosition();
      element.removeEventListener('scroll', saveSidebarScrollPosition);
    };
  }, [saveSidebarScrollPosition]);

  const activeSessionIds = useMemo(() => {
      const ids = new Set<string>();
      activeStreams.forEach((taskState) => {
          ids.add(taskState.sessionId);
      });
      return ids;
  }, [activeStreams]);

  const handleCreateChat = useCallback(async () => {
    const newChat = await createChat();
    setSearchTerm('');
    navigate(`/chat?sessionId=${newChat.sessionId}`);
  }, [createChat, navigate, setSearchTerm]);

  const handleNavigation = useCallback((sessionId: string) => {
    saveSidebarScrollPosition();
    navigate(`/chat?sessionId=${sessionId}`);
  }, [navigate, saveSidebarScrollPosition]);

  const handleDelete = useCallback((sessionId: string) => {
    if (window.confirm(`Вы уверены, что хотите удалить этот чат?`)) {
      deleteChat(sessionId);
      if (currentSessionId === sessionId) {
        navigate('/chat');
      }
    }
  }, [deleteChat, currentSessionId, navigate]);

  const handleRename = useCallback((sessionId: string, newName: string) => {
    renameChat({ sessionId, newName });
  }, [renameChat]);

  const handleReorder = useCallback((sessionIds: string[]) => {
    reorderChats(sessionIds);
  }, [reorderChats]);

  const sidebarClasses = `${styles.sidebar} ${isContentScrollable ? styles.isScrollable : ''}`;

  return (
    <nav className={sidebarClasses}>
      <div className={styles.sidebarTop}>
        <div className={styles.sectionHeader}>
            <h3 className={styles.sectionTitle}>История чатов</h3>
            <Tooltip content="Новый чат" position="bottom">
                <button
                    onClick={handleCreateChat}
                    aria-label="Создать новый чат"
                    className={styles.addChatButton}
                    type="button"
                >
                    <Plus size={20} strokeWidth={2.5} />
                </button>
            </Tooltip>
        </div>

        <SearchInput
            ref={searchInputRef}
            value={searchTerm}
            onChange={setSearchTerm}
            placeholder="Поиск..."
            aria-label="Поиск в чатах"
            isAlwaysHighlighted={!!searchTerm}
        />
      </div>

      <ScrollOverlay
        ref={contentRef}
        className={styles.sidebarContent}
        hideScrollbarsWhenIdle
      >
        <ChatList
          sessions={sessions}
          isLoading={isLoading}
          currentSessionId={currentSessionId}
          activeStreamIds={activeSessionIds}
          notifications={notifications}
          searchTerm={debouncedSearchTerm}
          onNavigate={handleNavigation}
          onDelete={handleDelete}
          onRename={handleRename}
          onReorder={handleReorder}
          onClearNotification={clearNotification}
        />
      </ScrollOverlay>
    </nav>
  );
}
