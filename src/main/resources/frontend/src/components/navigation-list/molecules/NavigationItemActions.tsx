import React, { memo, useState, useRef, useCallback } from 'react';
import { createPortal } from 'react-dom';
import { MoreVertical } from 'lucide-react';
import type { ContextMenuItem } from '../../menu';
import { Spinner } from '../../shared/atoms';
import { useCloseOnScroll } from '../../../hooks/useCloseOnScroll';
import styles from './NavigationItemActions.module.css';

export interface NavigationItemActionsProps {
  isInProgress?: boolean;
  hasNotification?: boolean;
  isHovered?: boolean;
  items?: ContextMenuItem[];
  className?: string;
}

export const NavigationItemActions: React.FC<NavigationItemActionsProps> = memo(({
  isInProgress = false,
  hasNotification = false,
  isHovered = false,
  items = [],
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

  const handleItemClick = useCallback((item: ContextMenuItem) => (e: React.MouseEvent) => {
    e.stopPropagation();
    if (item.disabled) {
      return;
    }
    closeMenu();
    item.onClick?.();
  }, [closeMenu]);

  const hasActions = items.length > 0;
  const showMoreButton = isHovered || isMenuOpen;
  const showStatusIcon = !isHovered || isInProgress;

  return (
    <div className={`${styles.actions} ${className || ''}`}>
      <div 
        className={styles.statusIcon}
        style={{ opacity: showStatusIcon ? 1 : 0 }}
      >
        {isInProgress ? (
          <Spinner size={14} />
        ) : hasNotification ? (
          <span className={styles.notificationDot} />
        ) : null}
      </div>

      {hasActions && (
        <button
          ref={moreButtonRef}
          className={styles.moreButton}
          data-visible={showMoreButton ? 'true' : undefined}
          onClick={handleMoreClick}
          aria-label="Действия"
          aria-haspopup="menu"
          aria-expanded={isMenuOpen}
          data-button-height="auto"
          data-button-width="auto"
        >
          <MoreVertical size={16} />
        </button>
      )}

      {hasActions && isMenuOpen && createPortal(
        <div
          className={styles.menuDropdown}
          style={{ top: menuPosition.top, left: menuPosition.left }}
          role="menu"
        >
          {items.map((item) => (
            <button
              key={item.key ?? item.label}
              className={`${styles.menuItem} ${item.variant === 'danger' || item.danger ? styles.menuItemDanger : ''}`}
              onClick={handleItemClick(item)}
              disabled={item.disabled}
              role="menuitem"
              type="button"
              data-button-height="auto"
            >
              {item.icon && <span className={styles.menuIcon}>{item.icon}</span>}
              <span>{item.label}</span>
            </button>
          ))}
        </div>,
        document.body
      )}
    </div>
  );
});

NavigationItemActions.displayName = 'NavigationItemActions';

export default NavigationItemActions;
