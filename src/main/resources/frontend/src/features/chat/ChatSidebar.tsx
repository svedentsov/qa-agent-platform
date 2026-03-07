import React, { useState, useRef, useCallback, useLayoutEffect, RefObject, useMemo } from 'react';
import { useChatSessions } from '../../hooks/useChatSessions';
import { useRouter } from '../../hooks/useRouter';
import { useNotificationStore } from '../../state/notificationStore';
import { useChatSidebarStore } from '../../state/useChatSidebarStore';
import { useStreamingStore } from '../../state/streamingStore';
import { useDebounce } from '../../hooks/useDebounce';
import { ChatListItem } from './components/ChatListItem';
import { SearchInput } from '../../components/SearchInput';
import { Plus } from 'lucide-react';
import { Tooltip } from '../../components/Tooltip';
import { ChatSession } from '../../types';
import styles from './ChatSidebar.module.css';

interface ChatSidebarProps {
  currentSessionId: string | null;
}

const useScrollDetection = (ref: RefObject<HTMLElement>): boolean => {
    const [isScrollable, setIsScrollable] = useState(false);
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
  const { sessions, isLoading, createChat, deleteChat, reorderChats } = useChatSessions(debouncedSearchTerm);
  const { navigate } = useRouter();
  const { notifications, clearNotification } = useNotificationStore();

  const activeStreams = useStreamingStore(state => state.activeStreams);

  const searchInputRef = useRef<HTMLInputElement>(null);
  const contentRef = useRef<HTMLDivElement>(null);
  const navListRef = useRef<HTMLUListElement>(null);
  const isContentScrollable = useScrollDetection(contentRef);

  const activeSessionIds = useMemo(() => {
      const ids = new Set<string>();
      activeStreams.forEach((taskState) => {
          ids.add(taskState.sessionId);
      });
      return ids;
  }, [activeStreams]);

  // Drag and drop state
  const [draggedIndex, setDraggedIndex] = useState<number | null>(null);
  const [dragOverIndex, setDragOverIndex] = useState<number | null>(null);
  const [isDragging, setIsDragging] = useState(false);

  // Reorder sessions state - используем sessions напрямую как начальное значение
  const [orderedSessions, setOrderedSessions] = useState<ChatSession[]>(() => [...sessions]);

  // Sync ordered sessions with fetched sessions только когда sessions изменился
  const prevSessionsLengthRef = useRef(sessions.length);
  React.useEffect(() => {
    // Обновляем только если изменилось количество или состав сессий
    if (sessions.length !== prevSessionsLengthRef.current || 
        (sessions.length > 0 && orderedSessions.length === 0)) {
      prevSessionsLengthRef.current = sessions.length;
      setOrderedSessions([...sessions]);
    }
  }, [sessions]);

  // Use ordered sessions for display, fallback to filteredSessions
  const displaySessions = useMemo(() => {
    const source = orderedSessions.length > 0 ? orderedSessions : sessions;
    if (debouncedSearchTerm.trim()) {
      return source.filter(
        (s: ChatSession) =>
          s.chatName.toLowerCase().includes(debouncedSearchTerm.toLowerCase())
      );
    }
    return source;
  }, [orderedSessions, sessions, debouncedSearchTerm]);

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

  // Drag handlers
  const handleDragStart = useCallback((e: React.DragEvent, index: number) => {
    setDraggedIndex(index);
    setIsDragging(true);
    e.dataTransfer.effectAllowed = 'move';
    e.dataTransfer.setData('text/plain', index.toString());
  }, []);

  const handleDragOver = useCallback((e: React.DragEvent, index: number) => {
    e.preventDefault();
    e.dataTransfer.dropEffect = 'move';
    if (draggedIndex !== null && draggedIndex !== index) {
      setDragOverIndex(index);
    }
  }, [draggedIndex]);

  const handleDragEnter = useCallback((e: React.DragEvent, index: number) => {
    e.preventDefault();
    if (draggedIndex !== null && draggedIndex !== index) {
      setDragOverIndex(index);
    }
  }, [draggedIndex]);

  const handleDragLeave = useCallback((e: React.DragEvent) => {
    // Only clear if leaving the list entirely
    const relatedTarget = e.relatedTarget as HTMLElement;
    if (!relatedTarget || !e.currentTarget.contains(relatedTarget)) {
      setDragOverIndex(null);
    }
  }, []);

  const handleDrop = useCallback((e: React.DragEvent, dropIndex: number) => {
    e.preventDefault();
    if (draggedIndex === null || draggedIndex === dropIndex) {
      setDraggedIndex(null);
      setDragOverIndex(null);
      setIsDragging(false);
      return;
    }

    // Reorder sessions
    const newOrdered = [...orderedSessions];
    const [draggedItem] = newOrdered.splice(draggedIndex, 1);
    newOrdered.splice(dropIndex, 0, draggedItem);
    
    setOrderedSessions(newOrdered);

    setDraggedIndex(null);
    setDragOverIndex(null);
    setIsDragging(false);
    
    // Сохраняем порядок чатов на сервере
    const sessionIds = newOrdered.map(s => s.sessionId);
    reorderChats(sessionIds);
  }, [draggedIndex, orderedSessions, reorderChats]);

  const handleDragEnd = useCallback(() => {
    setDraggedIndex(null);
    setDragOverIndex(null);
    setIsDragging(false);
  }, []);

  const sidebarClasses = `${styles.sidebar} ${isContentScrollable ? styles.isScrollable : ''}`;

  return (
    <nav className={sidebarClasses}>
      <div className={styles.sidebarTop}>
        <div className={styles.sectionHeader}>
            <h3 className={styles.sectionTitle}>История чатов</h3>
            <Tooltip content="Новый чат" position="bottom">
                <button onClick={handleCreateChat} className={styles.addChatButton} aria-label="Создать новый чат">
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

      <div ref={contentRef} className={`${styles.sidebarContent} customScrollbar`}>
        {isLoading && <div className={styles.centered}><div className={styles.spinner} role="status" aria-label="Загрузка чатов"></div></div>}

        {!isLoading && sessions.length === 0 && (
            <div className={styles.emptyState}>
                <small>{searchTerm ? 'Чаты не найдены.' : 'История чатов пуста.'}</small>
            </div>
        )}

        {!isLoading && displaySessions.length > 0 && (
          <div className={styles.navListWrapper}>
            <ul 
              ref={navListRef} 
              className={`${styles.navList} ${isDragging ? styles.dragging : ''}`}
              onDragOver={(e) => {
                e.preventDefault();
                e.dataTransfer.dropEffect = 'move';
              }}
              onDragLeave={handleDragLeave}
              onDrop={(e) => {
                e.preventDefault();
                handleDrop(e, displaySessions.length);
              }}
            >
              {displaySessions.map((session, index) => (
                <li 
                  key={session.sessionId} 
                  data-highlight-id={session.sessionId}
                  draggable={!debouncedSearchTerm.trim()}
                  onDragStart={(e) => handleDragStart(e, index)}
                  onDragOver={(e) => handleDragOver(e, index)}
                  onDragEnter={(e) => handleDragEnter(e, index)}
                  onDrop={(e) => {
                    e.stopPropagation();
                    handleDrop(e, index);
                  }}
                  onDragEnd={handleDragEnd}
                  className={`
                    ${styles.draggable}
                    ${draggedIndex === index ? styles.draggingItem : ''}
                    ${dragOverIndex === index ? styles.dragOver : ''}
                  `}
                >
                  <ChatListItem
                    session={session}
                    isActive={session.sessionId === currentSessionId}
                    hasNotification={notifications.has(session.sessionId)}
                    isStreaming={activeSessionIds.has(session.sessionId)}
                    onNavigate={handleNavigation}
                    onDelete={() => handleDelete(session.sessionId)}
                  />
                </li>
              ))}
            </ul>
          </div>
        )}
      </div>
    </nav>
  );
}
