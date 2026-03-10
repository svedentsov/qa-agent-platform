import React, { useState, useCallback, useRef } from 'react';
import { Menu, MenuItem, MenuDivider, MenuSection } from '../atoms';
import type { MenuItemVariant } from '../atoms';
import styles from '../styles/Menu.module.css';

export interface ContextMenuItem {
  /** Уникальный ключ */
  key: string;
  /** Текст пункта */
  label: string;
  /** Иконка */
  icon?: React.ReactNode;
  /** Обработчик клика */
  onClick?: () => void;
  /** Вариант отображения */
  variant?: MenuItemVariant;
  /** Отключён ли пункт */
  disabled?: boolean;
  /** Шорткат */
  shortcut?: string;
  /** Тип: divider или section */
  type?: 'item' | 'divider' | 'section';
  /** Заголовок секции (только для type: 'section') */
  sectionTitle?: string;
}

export interface ContextMenuProps {
  /** Список пунктов меню */
  items: ContextMenuItem[];
  /** Дочерние элементы (триггер) */
  children: React.ReactNode;
  /** Минимальная ширина меню */
  minWidth?: number;
  /** Callback при открытии */
  onOpen?: () => void;
  /** Callback при закрытии */
  onClose?: () => void;
  /** Дополнительный className */
  className?: string;
}

/**
 * Молекула: Контекстное меню
 * Отображается по правому клику на дочернем элементе
 */
export const ContextMenu: React.FC<ContextMenuProps> = ({
  items,
  children,
  minWidth = 160,
  onOpen,
  onClose,
  className,
}) => {
  const [isOpen, setIsOpen] = useState(false);
  const [position, setPosition] = useState({ top: 0, left: 0 });
  const triggerRef = useRef<HTMLDivElement>(null);

  // Размеры меню для позиционирования
  const MENU_HEIGHT = 100;
  const PADDING = 8;

  // Вычисление позиции с учётом границ viewport
  const calculatePosition = useCallback((clientX: number, clientY: number) => {
    let left = clientX;
    let top = clientY;

    // Если меню выходит за правый край
    if (left + minWidth + PADDING > window.innerWidth) {
      left = window.innerWidth - minWidth - PADDING;
    }

    // Если меню выходит за левый край
    if (left < PADDING) {
      left = PADDING;
    }

    // Если меню выходит за нижний край
    if (top + MENU_HEIGHT + PADDING > window.innerHeight) {
      top = window.innerHeight - MENU_HEIGHT - PADDING;
    }

    // Минимальные отступы
    left = Math.max(PADDING, left);
    top = Math.max(PADDING, top);

    return { top, left };
  }, [minWidth]);

  const handleContextMenu = useCallback((e: React.MouseEvent) => {
    e.preventDefault();
    setPosition(calculatePosition(e.clientX, e.clientY));
    setIsOpen(true);
    onOpen?.();
  }, [calculatePosition, onOpen]);

  const handleClose = useCallback(() => {
    setIsOpen(false);
    onClose?.();
  }, [onClose]);

  const handleItemClick = useCallback((onClick?: () => void) => {
    if (onClick) {
      onClick();
    }
    handleClose();
  }, [handleClose]);

  // Рендер пункта меню
  const renderItem = (item: ContextMenuItem) => {
    switch (item.type) {
      case 'divider':
        return <MenuDivider key={item.key} />;
      case 'section':
        return (
          <MenuSection key={item.key} title={item.sectionTitle || item.label}>
            {/* Секция может содержать вложенные items */}
          </MenuSection>
        );
      default:
        return (
          <MenuItem
            key={item.key}
            label={item.label}
            icon={item.icon}
            onClick={() => handleItemClick(item.onClick)}
            variant={item.variant}
            disabled={item.disabled}
            shortcut={item.shortcut}
          />
        );
    }
  };

  return (
    <>
      <div
        ref={triggerRef}
        onContextMenu={handleContextMenu}
        className={styles.contextTrigger}
      >
        {children}
      </div>
      <Menu
        isOpen={isOpen}
        position={position}
        onClose={handleClose}
        minWidth={minWidth}
        className={className}
      >
        {items.map(renderItem)}
      </Menu>
    </>
  );
};

export default ContextMenu;