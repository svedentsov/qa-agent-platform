import React, { useState, useCallback, useEffect, useRef } from 'react';
import { createPortal } from 'react-dom';
import { useCloseOnScroll } from '../../../hooks/useCloseOnScroll';
import styles from '../styles/Table.module.css';

export interface ContextMenuItem {
  label: string;
  icon?: React.ReactNode;
  onClick: () => void;
  danger?: boolean;
}

interface ContextMenuProps {
  items: ContextMenuItem[];
  children: React.ReactNode;
  /** Триггер: 'contextmenu' для правого клика, 'click' для левого клика */
  trigger?: 'contextmenu' | 'click';
  /** Позиция меню при открытии (если не указана, вычисляется автоматически) */
  position?: { top: number; left: number };
  /** Callback при открытии меню */
  onOpen?: () => void;
  /** Callback при закрытии меню */
  onClose?: () => void;
  /** Порог долгого нажатия в мс (по умолчанию 500мс). При долгом нажатии показывается стандартное браузерное меню */
  longPressThreshold?: number;
}

/**
 * Атом: Контекстное меню
 * Универсальный компонент для отображения меню по правому или левому клику
 * Автоматически позиционируется в пределах viewport
 */
export const ContextMenu: React.FC<ContextMenuProps> = ({
  items,
  children,
  trigger = 'contextmenu',
  position: externalPosition,
  onOpen,
  onClose,
  longPressThreshold = 500,
}) => {
  const [isOpen, setIsOpen] = useState(false);
  const [position, setPosition] = useState({ top: 0, left: 0 });
  const triggerRef = useRef<HTMLDivElement>(null);
  const menuRef = useRef<HTMLDivElement>(null);
  
  // Ref для отслеживания времени нажатия правой кнопки мыши
  const rightMouseDownTimeRef = useRef<number | null>(null);

  // Размеры меню (приблизительные)
  const MENU_WIDTH = 160;
  const MENU_HEIGHT = 100;
  const PADDING = 8;

  // Вычисление позиции с учётом границ viewport
  const calculatePosition = useCallback((
    clientX: number,
    clientY: number,
    triggerRect?: DOMRect
  ) => {
    let left = clientX;
    let top = clientY;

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
      // Если есть triggerRect, показываем меню над элементом
      if (triggerRect) {
        top = triggerRect.top - MENU_HEIGHT - 4;
      } else {
        top = window.innerHeight - MENU_HEIGHT - PADDING;
      }
    }

    // Минимальные отступы
    left = Math.max(PADDING, left);
    top = Math.max(PADDING, top);

    return { top, left };
  }, []);

  // Открытие меню
  const openMenu = useCallback((clientX: number, clientY: number) => {
    const triggerRect = triggerRef.current?.getBoundingClientRect();
    const newPosition = calculatePosition(clientX, clientY, triggerRect);
    setPosition(newPosition);
    setIsOpen(true);
    onOpen?.();
  }, [calculatePosition, onOpen]);

  // Закрытие меню
  const closeMenu = useCallback(() => {
    setIsOpen(false);
    onClose?.();
  }, [onClose]);

  useCloseOnScroll(isOpen, closeMenu);

  // Обработчик нажатия кнопки мыши (для отслеживания времени)
  const handleMouseDown = useCallback((e: React.MouseEvent) => {
    if (e.button === 2) { // Правая кнопка мыши
      rightMouseDownTimeRef.current = Date.now();
    }
  }, []);

  // Обработчик правого клика
  const handleContextMenu = useCallback((e: React.MouseEvent) => {
    if (trigger === 'contextmenu') {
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
      openMenu(e.clientX, e.clientY);
    }
  }, [trigger, openMenu, longPressThreshold]);

  // Обработчик левого клика
  const handleClick = useCallback((e: React.MouseEvent) => {
    e.stopPropagation();
    if (trigger === 'click') {
      const rect = (e.target as HTMLElement).getBoundingClientRect();
      openMenu(rect.right - MENU_WIDTH, rect.bottom + 4);
    }
  }, [trigger, openMenu]);

  // Закрытие при клике вне меню
  useEffect(() => {
    if (!isOpen) return;

    const handleClickOutside = (e: MouseEvent) => {
      const target = e.target as Node;
      if (
        menuRef.current &&
        !menuRef.current.contains(target) &&
        triggerRef.current &&
        !triggerRef.current.contains(target)
      ) {
        closeMenu();
      }
    };

    const handleEscape = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        closeMenu();
      }
    };

    document.addEventListener('mousedown', handleClickOutside);
    document.addEventListener('keydown', handleEscape);

    return () => {
      document.removeEventListener('mousedown', handleClickOutside);
      document.removeEventListener('keydown', handleEscape);
    };
  }, [isOpen, closeMenu]);

  // Открытие по внешней позиции
  useEffect(() => {
    if (externalPosition) {
      setPosition(externalPosition);
      setIsOpen(true);
      onOpen?.();
    }
  }, [externalPosition, onOpen]);

  // Рендер меню через портал
  const menuContent = isOpen && (
    <div
      ref={menuRef}
      className={styles.dropdown}
      style={{ top: position.top, left: position.left }}
      role="menu"
    >
      {items.map((item, index) => (
        <React.Fragment key={index}>
          {item.label === '-' ? (
            <div className={styles.menuDivider} />
          ) : (
            <button
              className={`${styles.menuItem} ${item.danger ? styles.menuItemDanger : ''}`}
              onClick={() => {
                item.onClick();
                closeMenu();
              }}
              role="menuitem"
              type="button"
              data-button-height="auto"
            >
              {item.icon && <span className={styles.menuIcon}>{item.icon}</span>}
              {item.label}
            </button>
          )}
        </React.Fragment>
      ))}
    </div>
  );

  return (
    <>
      <div
        ref={triggerRef}
        onMouseDown={handleMouseDown}
        onContextMenu={handleContextMenu}
        onClick={handleClick}
        style={{ display: 'contents' }}
      >
        {children}
      </div>
      {createPortal(menuContent, document.body)}
    </>
  );
};

export default ContextMenu;
