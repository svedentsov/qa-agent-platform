import React, { useRef, useCallback, useLayoutEffect, RefObject, useMemo } from 'react';
import { useChatSessions } from '../../hooks/useChatSessions';
import { useRouter } from '../../hooks/useRouter';
import { useNotificationStore } from '../../state/notificationStore';
import { useChatSidebarStore } from '../../state/useChatSidebarStore';
import { useStreamingStore } from '../../state/streamingStore';
import { useDebounce } from '../../hooks/useDebounce';
import { ChatList } from './components/organisms';
import { SearchInput } from '../../components/SearchInput';
import { Button } from '../../components/elements';
import { Tooltip } from '../../components/Tooltip';
import { Plus } from 'lucide-react';
import styles from './ChatSidebar.module.css';

interface ChatSidebarProps {
  currentSessionId: string | null;
}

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
    navigate(`/chat?sessionId=${sessionId}`);
  }, [navigate]);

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
                <Button
                    onClick={handleCreateChat}
                    variant="primary"
                    icon={<Plus size={20} strokeWidth={2.5} />}
                    iconOnly
                    size="medium"
                    aria-label="Создать новый чат"
                    className={styles.addChatButton}
                />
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

      <div ref={contentRef} className={`${styles.sidebarContent} customScrollbar`}>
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
      </div>
    </nav>
  );
}