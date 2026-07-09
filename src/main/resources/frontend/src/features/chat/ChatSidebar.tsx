import React, { useRef, useCallback, useLayoutEffect, useMemo } from 'react';
import { useChatSessions } from '../../hooks/useChatSessions';
import { useRouter } from '../../hooks/useRouter';
import { useNotificationStore } from '../../state/notificationStore';
import { useChatSidebarStore } from '../../state/useChatSidebarStore';
import { useStreamingStore } from '../../state/streamingStore';
import { useDebounce } from '../../hooks/useDebounce';
import { NavigationList } from '../../components/navigation-list';
import type { NavigationListEntry } from '../../components/navigation-list';
import { SearchInput } from '../../components/SearchInput';
import { Tooltip } from '../../components/Tooltip';
import { ScrollOverlay } from '../../components/scroll/organisms/ScrollOverlay';
import { Pin, PinOff, Plus } from 'lucide-react';
import { sortChatSessionsByActivity } from './utils/chatSessionSorting';
import styles from './ChatSidebar.module.css';

interface ChatSidebarProps {
  currentSessionId: string | null;
  isOpen: boolean;
}

let savedChatSidebarScrollTop = 0;

const getChatHref = (sessionId: string) => `/chat?sessionId=${sessionId}`;

const getChatDeleteConfirmationMessage = (count: number) => {
  if (count <= 1) {
    return 'Вы уверены, что хотите удалить этот чат?';
  }

  const mod10 = count % 10;
  const mod100 = count % 100;
  const chatNoun =
    mod10 === 1 && mod100 !== 11
      ? 'чат'
      : mod10 >= 2 && mod10 <= 4 && (mod100 < 12 || mod100 > 14)
        ? 'чата'
        : 'чатов';

  return `Вы уверены, что хотите удалить ${count} ${chatNoun}?`;
};

export function ChatSidebar({ currentSessionId, isOpen }: ChatSidebarProps) {
  const { searchTerm, setSearchTerm } = useChatSidebarStore();
  const debouncedSearchTerm = useDebounce(searchTerm, 300);
  const { sessions, isLoading, createChat, deleteChat, renameChat, setChatPinned } = useChatSessions(debouncedSearchTerm);
  const { navigate } = useRouter();
  const { notifications, clearNotification } = useNotificationStore();

  const activeStreams = useStreamingStore(state => state.activeStreams);

  const searchInputRef = useRef<HTMLInputElement>(null);
  const contentRef = useRef<HTMLDivElement>(null);
  const [contentScrollEdges, setContentScrollEdges] = React.useState({ top: false, bottom: false });

  const updateContentScrollEdges = useCallback(() => {
    const scrollElement = contentRef.current;

    if (!scrollElement) {
      setContentScrollEdges((current) => (
        current.top || current.bottom ? { top: false, bottom: false } : current
      ));
      return;
    }

    const maxScrollTop = scrollElement.scrollHeight - scrollElement.clientHeight;
    const hasOverflow = maxScrollTop > 1;
    const nextEdges = {
      top: hasOverflow && scrollElement.scrollTop > 1,
      bottom: hasOverflow && scrollElement.scrollTop < maxScrollTop - 1,
    };

    setContentScrollEdges((current) => (
      current.top === nextEdges.top && current.bottom === nextEdges.bottom
        ? current
        : nextEdges
    ));
  }, []);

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
      updateContentScrollEdges();
    });

    return () => cancelAnimationFrame(frameId);
  }, [debouncedSearchTerm, isLoading, sessions.length, updateContentScrollEdges]);

  useLayoutEffect(() => {
    updateContentScrollEdges();

    const scrollElement = contentRef.current;
    if (!scrollElement || typeof ResizeObserver === 'undefined') {
      return undefined;
    }

    const resizeObserver = new ResizeObserver(updateContentScrollEdges);
    resizeObserver.observe(scrollElement);
    if (scrollElement.firstElementChild instanceof Element) {
      resizeObserver.observe(scrollElement.firstElementChild);
    }

    return () => resizeObserver.disconnect();
  }, [debouncedSearchTerm, isLoading, sessions.length, updateContentScrollEdges]);

  const handleContentScroll = useCallback(() => {
    saveSidebarScrollPosition();
    updateContentScrollEdges();
  }, [saveSidebarScrollPosition, updateContentScrollEdges]);

  useLayoutEffect(() => {
    const element = contentRef.current;
    if (!element) {
      return;
    }

    element.addEventListener('scroll', handleContentScroll, { passive: true });

    return () => {
      saveSidebarScrollPosition();
      element.removeEventListener('scroll', handleContentScroll);
    };
  }, [handleContentScroll, saveSidebarScrollPosition]);

  const activeSessionIds = useMemo(() => {
      const ids = new Set<string>();
      activeStreams.forEach((taskState) => {
          ids.add(taskState.sessionId);
      });
      return ids;
  }, [activeStreams]);

  const sortedSessions = useMemo(() => sortChatSessionsByActivity(sessions), [sessions]);

  const handlePinToggle = useCallback((sessionId: string, pinned: boolean) => {
    setChatPinned({ sessionId, pinned });
  }, [setChatPinned]);

  const navigationItems = useMemo<NavigationListEntry[]>(() => (
    sortedSessions.map((session) => ({
      id: session.sessionId,
      title: session.chatName,
      href: getChatHref(session.sessionId),
      description: session.lastMessageContent || undefined,
      timestamp: session.lastMessageTimestamp,
      badge: session.pinned ? <Pin size={12} aria-label="Закреплён" /> : undefined,
      searchText: [
        session.chatName,
        session.lastMessageContent ?? '',
      ].join(' '),
      actions: [
        {
          key: session.pinned ? 'unpin-chat' : 'pin-chat',
          label: session.pinned ? 'Открепить чат' : 'Закрепить чат',
          icon: session.pinned ? <PinOff size={14} /> : <Pin size={14} />,
          onClick: () => handlePinToggle(session.sessionId, !session.pinned),
        },
      ],
    }))
  ), [handlePinToggle, sortedSessions]);

  const handleCreateChat = useCallback(async () => {
    const newChat = await createChat();
    setSearchTerm('');
    navigate(getChatHref(newChat.sessionId));
  }, [createChat, navigate, setSearchTerm]);

  const handleNavigation = useCallback((sessionId: string) => {
    saveSidebarScrollPosition();
    navigate(getChatHref(sessionId));
  }, [navigate, saveSidebarScrollPosition]);

  const handleDelete = useCallback((sessionIds: string[]) => {
    const sessionIdsToDelete = Array.from(new Set(sessionIds));

    if (
      sessionIdsToDelete.length === 0 ||
      !window.confirm(getChatDeleteConfirmationMessage(sessionIdsToDelete.length))
    ) {
      return false;
    }

    sessionIdsToDelete.forEach((sessionId) => deleteChat(sessionId));

    if (currentSessionId && sessionIdsToDelete.includes(currentSessionId)) {
      navigate('/chat');
    }

    return true;
  }, [deleteChat, currentSessionId, navigate]);

  const handleRename = useCallback((sessionId: string, newName: string) => {
    renameChat({ sessionId, newName });
  }, [renameChat]);

  const sidebarClasses = styles.sidebar;
  const contentFrameClasses = [
    styles.sidebarContentFrame,
    contentScrollEdges.top ? styles.sidebarContentScrolledTop : '',
    contentScrollEdges.bottom ? styles.sidebarContentScrolledBottom : '',
  ].filter(Boolean).join(' ');

  return (
    <nav className={sidebarClasses} aria-label="История чатов">
      <div className={styles.sidebarTop}>
        <div className={styles.searchRow}>
          <SearchInput
            ref={searchInputRef}
            value={searchTerm}
            onChange={setSearchTerm}
            placeholder="Поиск чатов"
            aria-label="Поиск чатов"
            wrapperClassName={styles.searchInputInRow}
            isAlwaysHighlighted={!!searchTerm}
          />
          <Tooltip content="Новый чат" position="bottom">
              <button
                  onClick={handleCreateChat}
                  aria-label="Создать новый чат"
                  className={styles.addChatButton}
                  data-button-height="auto"
                  type="button"
              >
                  <Plus size={20} strokeWidth={2.5} />
              </button>
          </Tooltip>
        </div>
      </div>

      <div className={contentFrameClasses}>
        <ScrollOverlay
          ref={contentRef}
          className={styles.sidebarContent}
          hidden={!isOpen}
          hideHorizontalScrollbar
          hideScrollbarsWhenIdle
          verticalOverlayOffsetX={0}
          verticalOverlayScope="parent"
        >
          <NavigationList
            items={navigationItems}
            isLoading={isLoading}
            activeItemId={currentSessionId}
            activeProgressIds={activeSessionIds}
            notificationIds={notifications}
            searchTerm={debouncedSearchTerm}
            titleTypography="compact"
            emptyLabel="История чатов пуста."
            emptySearchLabel="Чаты не найдены."
            fallbackDescription="Нет сообщений"
            loadingLabel="Загрузка чатов"
            highlightCacheKey="chat-sidebar-history"
            onNavigate={handleNavigation}
            onDelete={handleDelete}
            onRename={handleRename}
            onClearNotification={clearNotification}
          />
        </ScrollOverlay>
      </div>
    </nav>
  );
}
