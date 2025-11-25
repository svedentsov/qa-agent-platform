import React, { useRef, useState, FC, useEffect, memo, useMemo } from 'react';
import { ChatSession } from '../../../types';
import { useContextMenu } from '../../../hooks/useContextMenu';
import { useChatSessions } from '../../../hooks/useChatSessions';
import { Trash, Edit, MoreVertical, Circle } from 'lucide-react'; // Loader2 удален
import styles from '../ChatSidebar.module.css';

interface ChatListItemProps {
  session: ChatSession;
  isActive: boolean;
  hasNotification: boolean;
  isStreaming?: boolean;
  onNavigate: (sessionId: string) => void;
  onDelete: () => void;
}

const NOTIFICATION_DURATION = 3000;

/**
 * Внутренний компонент для отображения лоадера в стиле iOS.
 * Генерирует 8 лепестков с поворотом и задержкой анимации.
 */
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

  const syncStyle = useMemo(() => {
    if (hasNotification) {
        return { animationDelay: `-${Date.now() % NOTIFICATION_DURATION}ms` };
    }
    return undefined;
  }, [hasNotification]);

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

  return (
    <>
      <div
        onClick={() => onNavigate(session.sessionId)}
        onContextMenu={handleContextMenu}
        className={`${styles.navLink} ${isActive && !isEditing ? styles.active : ''}`}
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
            <span className={styles.chatTitle}>{session.chatName}</span>

            <div className={styles.chatItemActions}>
                <div className={styles.statusIcon}>
                    {isStreaming ? (
                        <IosLoader />
                    ) : hasNotification ? (
                        <span className={styles.notificationDot} style={syncStyle} />
                    ) : (
                        <Circle size={6} className={styles.idleDot} fill="currentColor" />
                    )}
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
          </>
        )}
      </div>

      {menuState.show && menuState.item?.sessionId === session.sessionId && (
        <div ref={menuRef} className={styles.contextMenu} style={{ top: menuState.y, left: menuState.x }} role="menu" aria-label={`Действия для чата ${session.chatName}`}>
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
