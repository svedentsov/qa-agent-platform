import React, { useState, useCallback, useRef } from 'react';
import { Menu, MenuButton, MenuItem, MenuDivider, MenuSection } from '../atoms';
import type { MenuItemVariant } from '../atoms';
import styles from '../styles/Menu.module.css';

export interface DropdownItem {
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

export interface DropdownMenuProps {
  /** Список пунктов меню */
  items: DropdownItem[];
  /** Иконка кнопки-триггера */
  triggerIcon?: React.ReactNode;
  /** Текст кнопки-триггера */
  triggerLabel?: string;
  /** Размер кнопки */
  triggerSize?: 'sm' | 'md' | 'lg';
  /** Отключена ли кнопка */
  disabled?: boolean;
  /** Минимальная ширина меню */
  minWidth?: number;
  /** Callback при открытии */
  onOpen?: () => void;
  /** Callback при закрытии */
  onClose?: () => void;
  /** Дополнительный className для контейнера */
  className?: string;
  triggerAriaLabel?: string;
}

/**
 * Молекула: Выпадающее меню
 * Комбинирует кнопку-триггер и меню с пунктами
 */
export const DropdownMenu: React.FC<DropdownMenuProps> = ({
  items,
  triggerIcon,
  triggerLabel,
  triggerSize = 'md',
  disabled = false,
  minWidth = 160,
  onOpen,
  onClose,
  className,
  triggerAriaLabel,
}) => {
  const [isOpen, setIsOpen] = useState(false);
  const [position, setPosition] = useState({ top: 0, left: 0 });
  const triggerRef = useRef<HTMLDivElement>(null);

  // Размеры меню для позиционирования
  const MENU_HEIGHT = 100;
  const PADDING = 8;

  // Вычисление позиции
  const calculatePosition = useCallback(() => {
    if (!triggerRef.current) return { top: 0, left: 0 };

    const rect = triggerRef.current.getBoundingClientRect();
    let left = rect.right - minWidth;
    let top = rect.bottom + 4;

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
      top = rect.top - MENU_HEIGHT - 4;
    }

    // Минимальные отступы
    left = Math.max(PADDING, left);
    top = Math.max(PADDING, top);

    return { top, left };
  }, [minWidth]);

  const handleToggle = useCallback((e: React.MouseEvent) => {
    if (e.shiftKey || e.ctrlKey || e.metaKey) {
      return;
    }

    e.stopPropagation();
    if (!isOpen) {
      setPosition(calculatePosition());
      onOpen?.();
    } else {
      onClose?.();
    }
    setIsOpen(prev => !prev);
  }, [isOpen, calculatePosition, onOpen, onClose]);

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
  const renderItem = (item: DropdownItem) => {
    switch (item.type) {
      case 'divider':
        return <MenuDivider key={item.key} />;
      case 'section':
        return (
          <MenuSection key={item.key} title={item.sectionTitle || item.label}>
            {/* Секция может содержать вложенные items, но для простоты оставим пустым */}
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
    <div className={`${styles.dropdownMenu} ${className || ''}`} ref={triggerRef}>
      <MenuButton
        icon={triggerIcon}
        label={triggerLabel}
        isOpen={isOpen}
        onClick={handleToggle}
        disabled={disabled}
        size={triggerSize}
        ariaLabel={triggerAriaLabel}
      />
      <Menu
        isOpen={isOpen}
        position={position}
        onClose={handleClose}
        minWidth={minWidth}
      >
        {items.map(renderItem)}
      </Menu>
    </div>
  );
};

export default DropdownMenu;
