import React, { memo, useState, useRef, useCallback } from 'react';
import { createPortal } from 'react-dom';
import { MoreVertical } from 'lucide-react';
import type { DropdownItem } from '../../menu';
import styles from './ItemActions.module.css';

export interface ItemActionsProps {
  /** Пункты меню */
  items: DropdownItem[];
  /** Находится ли элемент в состоянии наведения */
  isHovered?: boolean;
  /** Дополнительный className */
  className?: string;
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
}) => {
  const moreButtonRef = useRef<HTMLButtonElement>(null);
  const [isMenuOpen, setIsMenuOpen] = useState(false);
  const [menuPosition, setMenuPosition] = useState({ top: 0, left: 0 });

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
    setIsMenuOpen(false);
    item.onClick?.();
  }, []);

  // Показываем кнопку при наведении или если меню открыто
  const showMoreButton = isHovered || isMenuOpen;

  return (
    <div className={`${styles.actions} ${className || ''}`}>
      <button
        ref={moreButtonRef}
        className={styles.moreButton}
        style={{ opacity: showMoreButton ? 1 : 0 }}
        onClick={handleMoreClick}
        aria-label="Действия"
        aria-haspopup="menu"
        aria-expanded={isMenuOpen}
      >
        <MoreVertical size={16} />
      </button>

      {isMenuOpen && createPortal(
        <div
          className={styles.menuDropdown}
          style={{ top: menuPosition.top, left: menuPosition.left }}
        >
          {items.map((item) => (
            <button
              key={item.key}
              className={`${styles.menuItem} ${item.variant === 'danger' ? styles.menuItemDanger : ''}`}
              onClick={handleItemClick(item)}
              disabled={item.disabled}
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
