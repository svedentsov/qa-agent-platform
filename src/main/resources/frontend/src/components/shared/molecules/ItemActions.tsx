import React, { memo, useState, useRef, useCallback } from 'react';
import { createPortal } from 'react-dom';
import { MoreVertical } from 'lucide-react';
import type { DropdownItem } from '../../menu';
import { useCloseOnScroll } from '../../../hooks/useCloseOnScroll';
import styles from './ItemActions.module.css';

export interface ItemActionsProps {
  /** Пункты меню */
  items: DropdownItem[];
  /** Находится ли элемент в состоянии наведения */
  isHovered?: boolean;
  /** Дополнительный className */
  className?: string;
  idleIcon?: React.ReactNode;
}

/**
 * Молекула: ItemActions
 * Кнопка с тремя точками и выпадающим меню
 * Кнопка скрыта по умолчанию и показывается при наведении
 */
export const ItemActions: React.FC<ItemActionsProps> = memo(({
  items,
  isHovered = false,
  className,
  idleIcon,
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

  const handleItemClick = useCallback((item: DropdownItem) => (e: React.MouseEvent) => {
    e.stopPropagation();
    if (item.disabled) {
      return;
    }
    closeMenu();
    item.onClick?.();
  }, [closeMenu]);

  // Показываем кнопку при наведении или если меню открыто
  const showMoreButton = isHovered || isMenuOpen;
  const showActionButton = showMoreButton || Boolean(idleIcon);

  return (
    <div className={`${styles.actions} ${className || ''}`}>
      <button
        ref={moreButtonRef}
        className={styles.moreButton}
        data-button-height="auto"
        data-button-width="auto"
        data-project-sidebar-action-button="true"
        data-visible={showActionButton ? 'true' : undefined}
        data-has-idle-icon={idleIcon ? 'true' : undefined}
        data-menu-open={isMenuOpen ? 'true' : undefined}
        data-show-menu-icon={showMoreButton ? 'true' : undefined}
        onClick={handleMoreClick}
        aria-label="Действия"
        aria-haspopup="menu"
        aria-expanded={isMenuOpen}
      >
        {idleIcon && (
          <span className={styles.idleIcon} data-project-sidebar-action-idle="true">
            {idleIcon}
          </span>
        )}
        <span className={styles.moreIcon} data-project-sidebar-action-menu="true">
          <MoreVertical size={16} />
        </span>
      </button>

      {isMenuOpen && createPortal(
        <div
          className={styles.menuDropdown}
          style={{ top: menuPosition.top, left: menuPosition.left }}
          role="menu"
        >
          {items.map((item) => (
            <button
              key={item.key}
              className={`${styles.menuItem} ${item.variant === 'danger' ? styles.menuItemDanger : ''}`}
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

ItemActions.displayName = 'ItemActions';

export default ItemActions;
