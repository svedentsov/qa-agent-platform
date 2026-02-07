import React, { useRef, useState, FC, useEffect, memo, useMemo } from 'react';
import { ChatSession } from '../../../types';
import { useContextMenu } from '../../../hooks/useContextMenu';
import { useChatSessions } from '../../../hooks/useChatSessions';
import { Trash, Edit, MoreVertical } from 'lucide-react';
import { formatChatDateSmart } from '../../../utils/formatters';
import styles from '../ChatSidebar.module.css';

interface ChatListItemProps {
  session: ChatSession;
  isActive: boolean;
  hasNotification: boolean;
  isStreaming?: boolean;
  onNavigate: (sessionId: string) => void;
  onDelete: () => void;
}

const IosLoader: FC = () => {
    const blades = Array.from({ length: 8 });
    return (
        <div className={styles.iosSpinner} aria-label="Загрузка...">
            {blades.map((_, i) => (
                <div
                    key={i}
                    className={styles.iosBlade}
                    style={{
                        transform: `rotate(${i * 45}deg)`,
                        animationDelay: `-${0.8 - (i * 0.1)}s`
                    }}
                />
            ))}
        </div>
    );
};

export const ChatListItem: FC<ChatListItemProps> = memo(({
  session,
  isActive,
  hasNotification,
  isStreaming = false,
  onNavigate,
  onDelete,
}) => {
  const { renameChat } = useChatSessions();
  const [isEditing, setIsEditing] = useState(false);
  const [editingName, setEditingName] = useState(session.chatName);
  const editInputRef = useRef<HTMLInputElement>(null);
  const menuRef = useRef<HTMLDivElement>(null);
  const { menuState, openMenu, closeMenu } = useContextMenu<ChatSession>(menuRef);

  useEffect(() => {
    if (isEditing && editInputRef.current) {
      editInputRef.current.focus();
      editInputRef.current.select();
    }
  }, [isEditing]);

  const handleContextMenu = (e: React.MouseEvent) => {
    e.preventDefault();
    e.stopPropagation();
    openMenu(e, session);
  };

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    setIsEditing(false);
    if (editingName.trim() && editingName !== session.chatName) {
      renameChat({ sessionId: session.sessionId, newName: editingName.trim() });
    } else {
      setEditingName(session.chatName);
    }
  };

  const handleKeyDown = (e: React.KeyboardEvent<HTMLInputElement>) => {
    if (e.key === 'Escape') {
      e.preventDefault();
      e.stopPropagation();
      setEditingName(session.chatName);
      setIsEditing(false);
    } else if (e.key === 'Enter') {
      handleSubmit(e);
    }
  };

  const handleStartRename = () => {
    setIsEditing(true);
    setEditingName(session.chatName);
    closeMenu();
  };

  const handleDelete = () => {
    onDelete();
    closeMenu();
  };

  const formattedDate = useMemo(() =>
      formatChatDateSmart(session.lastMessageTimestamp),
  [session.lastMessageTimestamp]);

  const itemClasses = [
      styles.chatItem,
      isActive && !isEditing ? styles.active : '',
      isStreaming ? styles.streaming : ''
  ].filter(Boolean).join(' ');

  const handleClick = (e: React.MouseEvent) => {
    if (e.ctrlKey || e.metaKey || e.button === 1) {
      e.preventDefault();
      window.open(`/chat?sessionId=${session.sessionId}`, '_blank');
      return;
    }
    onNavigate(session.sessionId);
  };

  const handleAuxClick = (e: React.MouseEvent) => {
    if (e.button === 1) {
      e.preventDefault();
      window.open(`/chat?sessionId=${session.sessionId}`, '_blank');
    }
  };

  return (
    <>
      <div
        onClick={handleClick}
        onAuxClick={handleAuxClick}
        onContextMenu={handleContextMenu}
        className={itemClasses}
        role="button"
        tabIndex={0}
        aria-current={isActive ? 'page' : undefined}
      >
        {isEditing ? (
          <form onSubmit={handleSubmit} className={styles.renameForm}>
            <input
              ref={editInputRef}
              type="text"
              value={editingName}
              onChange={(e) => setEditingName(e.target.value)}
              onBlur={handleSubmit}
              onKeyDown={handleKeyDown}
              onClick={(e) => e.stopPropagation()}
              className={styles.renameInput}
              aria-label={`Новое имя для чата ${session.chatName}`}
            />
          </form>
        ) : (
          <>
            <div className={styles.chatItemHeader}>
                <span className={styles.chatTitle} title={session.chatName}>
                    {session.chatName}
                </span>
                <span className={styles.chatDate}>{formattedDate}</span>
            </div>

            <div className={styles.chatItemBody}>
                <span className={styles.messagePreview}>
                    {session.lastMessageContent || 'Нет сообщений'}
                </span>

                <div className={styles.chatItemActions}>
                    <div className={styles.statusIcon}>
                        {isStreaming ? (
                            <IosLoader />
                        ) : hasNotification ? (
                            <span className={styles.notificationDot} />
                        ) : null}
                    </div>

                    <button
                        className={styles.moreButton}
                        onClick={(e) => {
                            e.stopPropagation();
                            openMenu(e, session);
                        }}
                        aria-label={`Действия для чата ${session.chatName}`}
                    >
                        <MoreVertical size={16} />
                    </button>
                </div>
            </div>
          </>
        )}
      </div>

      {menuState.show && menuState.item?.sessionId === session.sessionId && (
        <div
            ref={menuRef}
            className={styles.contextMenu}
            style={{ top: menuState.y, left: menuState.x }}
            role="menu"
            aria-label={`Действия для чата ${session.chatName}`}
        >
          <button className={styles.contextMenuItem} onClick={handleStartRename} role="menuitem">
            <Edit size={14} aria-hidden="true" /> Переименовать
          </button>
          <button className={`${styles.contextMenuItem} ${styles.danger}`} onClick={handleDelete} role="menuitem">
            <Trash size={14} aria-hidden="true" /> Удалить
          </button>
        </div>
      )}
    </>
  );
});
