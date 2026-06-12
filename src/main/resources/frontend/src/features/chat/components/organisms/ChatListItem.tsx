import React, { useState, useCallback, memo } from 'react';
import { Edit, Trash } from 'lucide-react';
import { ChatSession } from '../../../../types';
import { ContextMenu } from '../../../../components/menu';
import type { ContextMenuItem } from '../../../../components/menu';
import { ChatItemHeader, ChatItemActions, ChatItemRenameForm } from '../molecules';
import styles from './ChatListItem.module.css';

export interface ChatListItemProps {
  /** Сессия чата */
  session: ChatSession;
  /** Активен ли чат */
  isActive: boolean;
  /** Есть ли уведомление */
  hasNotification: boolean;
  /** Идёт ли стриминг */
  isStreaming?: boolean;
  /** Callback при навигации */
  onNavigate: (sessionId: string) => void;
  /** Callback при удалении */
  onDelete: () => void;
  /** Callback при переименовании */
  onRename: (sessionId: string, newName: string) => void;
}

/**
 * Хук для отслеживания наведения на элемент
 */
const useHover = () => {
  const [isHovered, setIsHovered] = useState(false);
  
  const onMouseEnter = useCallback(() => setIsHovered(true), []);
  const onMouseLeave = useCallback(() => setIsHovered(false), []);
  
  return { isHovered, onMouseEnter, onMouseLeave };
};

/**
 * Организм: ChatListItem
 * Элемент списка чатов с поддержкой редактирования и контекстного меню
 * 
 * Использует:
 * - ChatItemHeader (молекула)
 * - ChatItemActions (молекула)
 * - ChatItemRenameForm (молекула)
 * - ContextMenu (из components/menu)
 */
export const ChatListItem: React.FC<ChatListItemProps> = memo(({
  session,
  isActive,
  hasNotification,
  isStreaming = false,
  onNavigate,
  onDelete,
  onRename,
}) => {
  const [isEditing, setIsEditing] = useState(false);
  const [editingName, setEditingName] = useState(session.chatName);
  const { isHovered, onMouseEnter, onMouseLeave } = useHover();

  const handleRename = useCallback(() => {
    setIsEditing(true);
    setEditingName(session.chatName);
  }, [session.chatName]);

  const handleRenameSubmit = useCallback(() => {
    setIsEditing(false);
    if (editingName.trim() && editingName !== session.chatName) {
      onRename(session.sessionId, editingName.trim());
    } else {
      setEditingName(session.chatName);
    }
  }, [editingName, session.chatName, session.sessionId, onRename]);

  const handleRenameCancel = useCallback(() => {
    setEditingName(session.chatName);
    setIsEditing(false);
  }, [session.chatName]);

  const handleClick = useCallback((e: React.MouseEvent) => {
    if (e.ctrlKey || e.metaKey || e.button === 1) {
      e.preventDefault();
      window.open(`/chat?sessionId=${session.sessionId}`, '_blank');
      return;
    }
    onNavigate(session.sessionId);
  }, [onNavigate, session.sessionId]);

  const handleAuxClick = useCallback((e: React.MouseEvent) => {
    if (e.button === 1) {
      e.preventDefault();
      window.open(`/chat?sessionId=${session.sessionId}`, '_blank');
    }
  }, [session.sessionId]);

  // Пункты контекстного меню
  const menuItems: ContextMenuItem[] = [
    {
      key: 'rename',
      label: 'Переименовать',
      icon: <Edit size={14} />,
      onClick: handleRename,
    },
    {
      key: 'delete',
      label: 'Удалить',
      icon: <Trash size={14} />,
      onClick: onDelete,
      variant: 'danger',
    },
  ];

  const itemClasses = [
    styles.chatItem,
    isActive && !isEditing ? styles.active : '',
    isStreaming ? styles.streaming : ''
  ].filter(Boolean).join(' ');

  return (
    <ContextMenu items={menuItems}>
      <div
        onClick={handleClick}
        onAuxClick={handleAuxClick}
        onMouseEnter={onMouseEnter}
        onMouseLeave={onMouseLeave}
        className={itemClasses}
        role="button"
        data-button-height="auto"
        tabIndex={0}
        aria-current={isActive ? 'page' : undefined}
      >
        {isEditing ? (
          <ChatItemRenameForm
            value={editingName}
            onChange={setEditingName}
            onSubmit={handleRenameSubmit}
            onCancel={handleRenameCancel}
          />
        ) : (
          <>
            <ChatItemHeader
              title={session.chatName}
              timestamp={session.lastMessageTimestamp}
            />

            <div className={styles.body}>
              <span className={styles.preview}>
                {session.lastMessageContent || 'Нет сообщений'}
              </span>

              <ChatItemActions
                isStreaming={isStreaming}
                hasNotification={hasNotification}
                isHovered={isHovered}
                onRename={handleRename}
                onDelete={onDelete}
              />
            </div>
          </>
        )}
      </div>
    </ContextMenu>
  );
});

ChatListItem.displayName = 'ChatListItem';

export default ChatListItem;
