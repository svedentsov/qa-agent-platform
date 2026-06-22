import React, { useRef, useState, FC, useEffect, memo, useMemo } from 'react';
import { createPortal } from 'react-dom';
import { ChatSession } from '../../../types';
import { useChatSessions } from '../../../hooks/useChatSessions';
import { Trash, Edit, MoreVertical } from 'lucide-react';
import { formatChatDateSmart } from '../../../utils/formatters';
import { useCloseOnScroll } from '../../../hooks/useCloseOnScroll';
import styles from '../ChatSidebar.module.css';

// Компонент меню действий
const ActionMenu: FC<{
    isOpen: boolean;
    position: { top: number; left: number };
    onClose: () => void;
    onRename: () => void;
    onDelete: () => void;
}> = ({ isOpen, position, onClose, onRename, onDelete }) => {
    useCloseOnScroll(isOpen, onClose);

    useEffect(() => {
        if (!isOpen) return;

        const handleClickOutside = (event: MouseEvent) => {
            const target = event.target as HTMLElement;
            if (!target.closest('.chat-action-menu-root')) {
                onClose();
            }
        };

        document.addEventListener('mousedown', handleClickOutside);
        return () => document.removeEventListener('mousedown', handleClickOutside);
    }, [isOpen, onClose]);

    if (!isOpen) return null;

    return createPortal(
        <div
            className={`${styles.actionMenuDropdown} chat-action-menu-root`}
            style={{ top: position.top, left: position.left }}
        >
            <button className={styles.actionMenuItem} onClick={(e) => { e.stopPropagation(); onRename(); }}>
                <Edit size={14} />
                <span>Переименовать</span>
            </button>
            <button className={`${styles.actionMenuItem} ${styles.actionMenuItemDanger}`} onClick={(e) => { e.stopPropagation(); onDelete(); }}>
                <Trash size={14} />
                <span>Удалить</span>
            </button>
        </div>,
        document.body
    );
};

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
  const [isMenuOpen, setIsMenuOpen] = useState(false);
  const [menuPosition, setMenuPosition] = useState({ top: 0, left: 0 });
  const editInputRef = useRef<HTMLInputElement>(null);
  const moreButtonRef = useRef<HTMLButtonElement>(null);

  useEffect(() => {
    if (isEditing && editInputRef.current) {
      editInputRef.current.focus();
      editInputRef.current.select();
    }
  }, [isEditing]);

  const handleContextMenu = (e: React.MouseEvent) => {
    e.preventDefault();
    e.stopPropagation();
    const rect = { left: e.clientX, top: e.clientY };
    setMenuPosition({ top: rect.top, left: rect.left });
    setIsMenuOpen(true);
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
    setIsMenuOpen(false);
  };

  const handleDelete = () => {
    onDelete();
    setIsMenuOpen(false);
  };

  const handleMoreClick = (e: React.MouseEvent) => {
    e.stopPropagation();
    if (moreButtonRef.current) {
      const rect = moreButtonRef.current.getBoundingClientRect();
      setMenuPosition({
        top: rect.bottom + 4,
        left: rect.right - 140
      });
    }
    setIsMenuOpen(true);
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
                        ref={moreButtonRef}
                        className={styles.moreButton}
                        onClick={handleMoreClick}
                        aria-label={`Действия для чата ${session.chatName}`}
                    >
                        <MoreVertical size={16} />
                    </button>
                </div>
            </div>
          </>
        )}
      </div>

      <ActionMenu
        isOpen={isMenuOpen}
        position={menuPosition}
        onClose={() => setIsMenuOpen(false)}
        onRename={handleStartRename}
        onDelete={handleDelete}
      />
    </>
  );
});
