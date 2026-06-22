import React, { memo, useState, useRef, useCallback } from 'react';
import { createPortal } from 'react-dom';
import { MoreVertical, Edit, Trash } from 'lucide-react';
import { Spinner } from '../../../../components/shared/atoms';
import { useCloseOnScroll } from '../../../../hooks/useCloseOnScroll';
import styles from './ChatItemActions.module.css';

export interface ChatItemActionsProps {
  isStreaming?: boolean;
  hasNotification?: boolean;
  isHovered?: boolean;
  onRename: () => void;
  onDelete: () => void;
  className?: string;
}

export const ChatItemActions: React.FC<ChatItemActionsProps> = memo(({
  isStreaming = false,
  hasNotification = false,
  isHovered = false,
  onRename,
  onDelete,
  className,
}) => {
  const moreButtonRef = useRef<HTMLButtonElement>(null);
  const [isMenuOpen, setIsMenuOpen] = useState(false);
  const [menuPosition, setMenuPosition] = useState({ top: 0, left: 0 });

  const closeMenu = useCallback(() => {
    setIsMenuOpen(false);
  }, []);

  useCloseOnScroll(isMenuOpen, closeMenu);

  const handleMoreClick = useCallback((e: React.MouseEvent) => {
    e.stopPropagation();
    if (moreButtonRef.current) {
      const rect = moreButtonRef.current.getBoundingClientRect();
      setMenuPosition({
        top: rect.bottom + 4,
        left: rect.right - 160
      });
    }
    setIsMenuOpen(prev => !prev);
  }, []);

  const handleRename = useCallback((e: React.MouseEvent) => {
    e.stopPropagation();
    closeMenu();
    onRename();
  }, [closeMenu, onRename]);

  const handleDelete = useCallback((e: React.MouseEvent) => {
    e.stopPropagation();
    closeMenu();
    onDelete();
  }, [closeMenu, onDelete]);

  const showMoreButton = isHovered || isMenuOpen;
  const showStatusIcon = !isHovered || isStreaming;

  return (
    <div className={`${styles.actions} ${className || ''}`}>
      <div 
        className={styles.statusIcon}
        style={{ opacity: showStatusIcon ? 1 : 0 }}
      >
        {isStreaming ? (
          <Spinner size={14} />
        ) : hasNotification ? (
          <span className={styles.notificationDot} />
        ) : null}
      </div>

      <button
        ref={moreButtonRef}
        className={styles.moreButton}
        style={{ opacity: showMoreButton ? 1 : 0 }}
        onClick={handleMoreClick}
        aria-label="Действия"
        aria-haspopup="menu"
        aria-expanded={isMenuOpen}
        data-button-height="auto"
        data-button-width="auto"
      >
        <MoreVertical size={16} />
      </button>

      {isMenuOpen && createPortal(
        <div
          className={styles.menuDropdown}
          style={{ top: menuPosition.top, left: menuPosition.left }}
          role="menu"
        >
          <button className={styles.menuItem} onClick={handleRename} role="menuitem" type="button" data-button-height="auto">
            <Edit size={14} />
            <span>Переименовать</span>
          </button>
          <button className={`${styles.menuItem} ${styles.menuItemDanger}`} onClick={handleDelete} role="menuitem" type="button" data-button-height="auto">
            <Trash size={14} />
            <span>Удалить</span>
          </button>
        </div>,
        document.body
      )}
    </div>
  );
});

ChatItemActions.displayName = 'ChatItemActions';

export default ChatItemActions;
