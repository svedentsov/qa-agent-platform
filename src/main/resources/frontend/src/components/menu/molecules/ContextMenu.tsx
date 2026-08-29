import React, { useState, useCallback, useRef } from 'react';
import { Menu, MenuItem, MenuDivider, MenuSection } from '../atoms';
import type { MenuCloseReason, MenuItemVariant } from '../atoms';
import styles from '../styles/Menu.module.css';

export interface ContextMenuItem {
  /** Уникальный ключ */
  key?: string;
  /** Текст пункта */
  label: string;
  /** Иконка */
  icon?: React.ReactNode;
  /** Обработчик клика */
  onClick?: () => void;
  /** Вариант отображения */
  variant?: MenuItemVariant;
  danger?: boolean;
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
  /** Порог долгого нажатия в мс (по умолчанию 500мс). При долгом нажатии показывается стандартное браузерное меню */
  longPressThreshold?: number;
  trigger?: string;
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
  longPressThreshold = 500,
}) => {
  const [isOpen, setIsOpen] = useState(false);
  const [position, setPosition] = useState({ top: 0, left: 0 });
  const triggerRef = useRef<HTMLDivElement>(null);
  const returnFocusRef = useRef<HTMLElement | null>(null);
  
  // Ref для отслеживания времени нажатия правой кнопки мыши
  const rightMouseDownTimeRef = useRef<number | null>(null);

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

  // Обработчик нажатия кнопки мыши (для отслеживания времени)
  const handleMouseDown = useCallback((e: React.MouseEvent) => {
    if (e.button === 2) { // Правая кнопка мыши
      rightMouseDownTimeRef.current = Date.now();
    }
  }, []);

  const handleContextMenu = useCallback((e: React.MouseEvent) => {
    // Вычисляем длительность нажатия
    const pressDuration = rightMouseDownTimeRef.current 
      ? Date.now() - rightMouseDownTimeRef.current 
      : 0;
    rightMouseDownTimeRef.current = null;
    
    // Если долгое нажатие - НЕ вызываем preventDefault, позволяя браузеру показать стандартное меню
    if (pressDuration >= longPressThreshold) {
      // Не вызываем preventDefault() - браузер покажет стандартное контекстное меню
      return;
    }
    
    // Быстрое нажатие - предотвращаем стандартное меню и показываем своё
    e.preventDefault();
    returnFocusRef.current = document.activeElement instanceof HTMLElement
      ? document.activeElement
      : null;
    setPosition(calculatePosition(e.clientX, e.clientY));
    setIsOpen(true);
    onOpen?.();
  }, [calculatePosition, onOpen, longPressThreshold]);

  const handleClose = useCallback((reason?: MenuCloseReason) => {
    setIsOpen(false);
    onClose?.();

    if (reason === 'escape') {
      returnFocusRef.current?.focus({ preventScroll: true });
    }
  }, [onClose]);

  const handleKeyDown = useCallback((event: React.KeyboardEvent<HTMLDivElement>) => {
    const isContextMenuKey = event.key === 'ContextMenu' || (event.shiftKey && event.key === 'F10');
    if (!isContextMenuKey) return;

    event.preventDefault();
    event.stopPropagation();
    const target = event.target as HTMLElement;
    const rect = target.getBoundingClientRect();
    returnFocusRef.current = target;
    setPosition(calculatePosition(rect.left, rect.bottom));
    setIsOpen(true);
    onOpen?.();
  }, [calculatePosition, onOpen]);

  const handleItemClick = useCallback((onClick?: () => void) => {
    if (onClick) {
      onClick();
    }
    handleClose();
  }, [handleClose]);

  // Рендер пункта меню
  const renderItem = (item: ContextMenuItem) => {
    const itemKey = item.key ?? item.label;
    const itemVariant = item.danger ? 'danger' : item.variant;

    switch (item.type) {
      case 'divider':
        return <MenuDivider key={itemKey} />;
      case 'section':
        return (
          <MenuSection key={itemKey} title={item.sectionTitle || item.label}>
            {/* Секция может содержать вложенные items */}
          </MenuSection>
        );
      default:
        return (
          <MenuItem
            key={itemKey}
            label={item.label}
            icon={item.icon}
            onClick={() => handleItemClick(item.onClick)}
            variant={itemVariant}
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
        onMouseDown={handleMouseDown}
        onContextMenu={handleContextMenu}
        onKeyDown={handleKeyDown}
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
        outsideBoundaryRef={triggerRef}
      >
        {items.map(renderItem)}
      </Menu>
    </>
  );
};

export default ContextMenu;
