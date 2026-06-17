import React, { useState, useCallback, useRef, memo, useMemo, useEffect } from 'react';
import { ChatSession } from '../../../../types';
import { ChatListItem } from './ChatListItem';
import { ChatListEmpty, ChatListLoading } from '../molecules';
import styles from './ChatList.module.css';

export interface ChatListProps {
  /** Список сессий */
  sessions: ChatSession[];
  /** Идёт ли загрузка */
  isLoading: boolean;
  /** ID текущей сессии */
  currentSessionId: string | null;
  /** ID активных стримов */
  activeStreamIds: Set<string>;
  /** Уведомления */
  notifications: Set<string>;
  /** Поисковый запрос */
  searchTerm: string;
  /** Callback при навигации */
  onNavigate: (sessionId: string) => void;
  /** Callback при удалении */
  onDelete: (sessionId: string) => void;
  /** Callback при переименовании */
  onRename: (sessionId: string, newName: string) => void;
  /** Callback при изменении порядка */
  onReorder: (sessionIds: string[]) => void;
  /** Callback при очистке уведомления */
  onClearNotification?: (sessionId: string) => void;
}

/**
 * Организм: ChatList
 * Список чатов с поддержкой drag-and-drop, поиска и состояний загрузки
 * 
 * Использует:
 * - ChatListItem (организм)
 * - ChatListEmpty (молекула)
 * - ChatListLoading (молекула)
 */
export const ChatList: React.FC<ChatListProps> = memo(({
  sessions,
  isLoading,
  currentSessionId,
  activeStreamIds,
  notifications,
  searchTerm,
  onNavigate,
  onDelete,
  onRename,
  onReorder,
  onClearNotification,
}) => {
  const listRef = useRef<HTMLUListElement>(null);

  // Drag and drop state
  const [draggedIndex, setDraggedIndex] = useState<number | null>(null);
  const [dragOverIndex, setDragOverIndex] = useState<number | null>(null);
  const [isDragging, setIsDragging] = useState(false);

  // Локальное состояние для порядка сессий
  const [orderedSessions, setOrderedSessions] = useState<ChatSession[]>(() => [...sessions]);

  // Синхронизация с пропсами
  useEffect(() => {
    if (isDragging) {
      return;
    }

    setOrderedSessions((currentSessions) => {
      if (sessions.length === 0) {
        return currentSessions.length === 0 ? currentSessions : [];
      }

      if (currentSessions.length === 0) {
        return [...sessions];
      }

      const latestById = new Map(sessions.map(session => [session.sessionId, session]));
      const hasDifferentMembership =
        currentSessions.length !== sessions.length ||
        currentSessions.some(session => !latestById.has(session.sessionId));

      if (hasDifferentMembership) {
        return [...sessions];
      }

      let hasUpdates = false;
      const mergedSessions = currentSessions.map((session) => {
        const latestSession = latestById.get(session.sessionId);

        if (latestSession && latestSession !== session) {
          hasUpdates = true;
          return latestSession;
        }

        return session;
      });

      return hasUpdates ? mergedSessions : currentSessions;
    });
  }, [isDragging, sessions]);

  // Фильтрация по поиску
  const displaySessions = useMemo(() => {
    const source = orderedSessions.length > 0 ? orderedSessions : sessions;
    if (searchTerm.trim()) {
      return source.filter(
        (s: ChatSession) =>
          s.chatName.toLowerCase().includes(searchTerm.toLowerCase())
      );
    }
    return source;
  }, [orderedSessions, sessions, searchTerm]);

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

    const newOrdered = [...orderedSessions];
    const [draggedItem] = newOrdered.splice(draggedIndex, 1);
    newOrdered.splice(dropIndex, 0, draggedItem);

    setOrderedSessions(newOrdered);
    setDraggedIndex(null);
    setDragOverIndex(null);
    setIsDragging(false);

    const sessionIds = newOrdered.map(s => s.sessionId);
    onReorder(sessionIds);
  }, [draggedIndex, orderedSessions, onReorder]);

  const handleDragEnd = useCallback(() => {
    setDraggedIndex(null);
    setDragOverIndex(null);
    setIsDragging(false);
  }, []);

  // Navigation handler
  const handleNavigate = useCallback((sessionId: string) => {
    if (notifications.has(sessionId) && onClearNotification) {
      onClearNotification(sessionId);
    }
    onNavigate(sessionId);
  }, [onNavigate, notifications, onClearNotification]);

  // Render states
  if (isLoading) {
    return <ChatListLoading />;
  }

  if (sessions.length === 0) {
    return <ChatListEmpty hasSearchTerm={!!searchTerm} />;
  }

  if (displaySessions.length === 0) {
    return <ChatListEmpty hasSearchTerm={!!searchTerm} />;
  }

  return (
    <div className={styles.wrapper}>
      <ul
        ref={listRef}
        className={`${styles.list} ${isDragging ? styles.dragging : ''}`}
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
            draggable={!searchTerm.trim()}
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
              isStreaming={activeStreamIds.has(session.sessionId)}
              onNavigate={handleNavigate}
              onDelete={() => onDelete(session.sessionId)}
              onRename={onRename}
            />
          </li>
        ))}
      </ul>
    </div>
  );
});

ChatList.displayName = 'ChatList';

export default ChatList;
