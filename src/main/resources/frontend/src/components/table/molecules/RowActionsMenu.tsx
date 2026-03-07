import React, { useState, useCallback, useRef, useEffect } from 'react';
import { createPortal } from 'react-dom';
import { MoreVertical, Pencil, Trash2, Copy, Loader2 } from 'lucide-react';
import styles from '../styles/Table.module.css';

export interface RowActionItem {
  label: string;
  icon?: React.ReactNode;
  onClick: () => void;
  danger?: boolean;
}

interface RowActionsMenuProps {
  onEdit?: () => void;
  onClone?: () => void;
  onDelete?: () => void;
  items?: RowActionItem[];
  isDetailing?: boolean;
}

/**
 * Молекула: Меню действий строки таблицы
 * Отображается по клику на кнопку ⋮
 * Автоматически позиционируется в пределах viewport
 */
export const RowActionsMenu: React.FC<RowActionsMenuProps> = ({
  onEdit,
  onClone,
  onDelete,
  items: customItems,
  isDetailing,
}) => {
  const [isOpen, setIsOpen] = useState(false);
  const [position, setPosition] = useState({ top: 0, left: 0 });
  const buttonRef = useRef<HTMLButtonElement>(null);
  const menuRef = useRef<HTMLDivElement>(null);

  // Размеры меню
  const MENU_WIDTH = 160;
  const MENU_HEIGHT = 100;
  const PADDING = 8;

  // Стандартные пункты меню
  const defaultItems: RowActionItem[] = [
    { label: 'Редактировать', icon: <Pencil size={14} />, onClick: () => onEdit?.() },
    ...(onClone ? [{ label: 'Клонировать', icon: <Copy size={14} />, onClick: () => onClone() }] : []),
    { label: 'Удалить', icon: <Trash2 size={14} />, onClick: () => onDelete?.(), danger: true },
  ];

  const items = customItems || defaultItems;

  // Вычисление позиции
  const calculatePosition = useCallback(() => {
    if (!buttonRef.current) return { top: 0, left: 0 };

    const rect = buttonRef.current.getBoundingClientRect();
    let left = rect.right - MENU_WIDTH;
    let top = rect.bottom + 4;

    // Если меню выходит за правый край
    if (left + MENU_WIDTH + PADDING > window.innerWidth) {
      left = window.innerWidth - MENU_WIDTH - PADDING;
    }

    // Если меню выходит за левый край
    if (left < PADDING) {
      left = PADDING;
    }

    // Если меню выходит за нижний край
    if (top + MENU_HEIGHT + PADDING > window.innerHeight) {
      top = rect.top - MENU_HEIGHT - 4;
    }

    // Минимальные отступы
    left = Math.max(PADDING, left);
    top = Math.max(PADDING, top);

    return { top, left };
  }, []);

  const handleToggle = useCallback((e: React.MouseEvent) => {
    e.stopPropagation();
    if (!isOpen) {
      setPosition(calculatePosition());
    }
    setIsOpen(prev => !prev);
  }, [isOpen, calculatePosition]);

  const handleClose = useCallback(() => {
    setIsOpen(false);
  }, []);

  const handleItemClick = useCallback((onClick: () => void) => {
    onClick();
    handleClose();
  }, [handleClose]);

  // Закрытие при клике вне меню
  useEffect(() => {
    if (!isOpen) return;

    const handleClickOutside = (e: MouseEvent) => {
      const target = e.target as Node;
      if (
        menuRef.current &&
        !menuRef.current.contains(target) &&
        buttonRef.current &&
        !buttonRef.current.contains(target)
      ) {
        handleClose();
      }
    };

    const handleEscape = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        handleClose();
      }
    };

    document.addEventListener('mousedown', handleClickOutside);
    document.addEventListener('keydown', handleEscape);

    return () => {
      document.removeEventListener('mousedown', handleClickOutside);
      document.removeEventListener('keydown', handleEscape);
    };
  }, [isOpen, handleClose]);

  const menuContent = isOpen && (
    <div
      ref={menuRef}
      className={styles.dropdown}
      style={{ top: position.top, left: position.left }}
    >
      {items.map((item, index) => (
        <React.Fragment key={index}>
          {item.label === '-' ? (
            <div className={styles.menuDivider} />
          ) : (
            <button
              className={`${styles.menuItem} ${item.danger ? styles.menuItemDanger : ''}`}
              onClick={() => handleItemClick(item.onClick)}
            >
              {item.icon && <span>{item.icon}</span>}
              {item.label}
            </button>
          )}
        </React.Fragment>
      ))}
    </div>
  );

  // Если идет детализация, показываем спиннер вместо меню
  if (isDetailing) {
    return (
      <div className={styles.actionsMenu}>
        <span className={styles.detailingSpinner}>
          <Loader2 size={16} className="animate-spin" />
        </span>
      </div>
    );
  }

  return (
    <div className={styles.actionsMenu}>
      <button
        ref={buttonRef}
        className={styles.menuBtn}
        onClick={handleToggle}
      >
        <MoreVertical size={16} />
      </button>
      {createPortal(menuContent, document.body)}
    </div>
  );
};

export default RowActionsMenu;