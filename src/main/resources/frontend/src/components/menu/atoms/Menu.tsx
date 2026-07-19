import React, { useEffect, useLayoutEffect, useRef, useState } from 'react';
import { createPortal } from 'react-dom';
import { useCloseOnScroll } from '../../../hooks/useCloseOnScroll';
import styles from '../styles/Menu.module.css';

const VIEWPORT_PADDING = 8;

export interface MenuProps {
  /** Открыто ли меню */
  isOpen: boolean;
  /** Позиция меню { top, left } */
  position: { top: number; left: number };
  /** Callback при закрытии */
  onClose: () => void;
  /** Дочерние элементы (MenuItem, MenuDivider, MenuSection) */
  children: React.ReactNode;
  /** Минимальная ширина меню */
  minWidth?: number;
  /** Дополнительный className */
  className?: string;
  /** Close the menu when scroll, wheel, or touchmove occurs. */
  closeOnScroll?: boolean;
  /** DOM event used to close the menu after interacting outside it. */
  outsideCloseEvent?: 'mousedown' | 'click' | 'none';
}

/**
 * Атом: Контейнер меню
 * Базовый компонент для отображения выпадающего меню
 * Автоматически позиционируется и обрабатывает закрытие
 */
export const Menu: React.FC<MenuProps> = ({
  isOpen,
  position,
  onClose,
  children,
  minWidth = 140,
  className,
  closeOnScroll = true,
  outsideCloseEvent = 'mousedown',
}) => {
  const menuRef = useRef<HTMLDivElement>(null);
  const [adjustedPosition, setAdjustedPosition] = useState(position);

  useCloseOnScroll(isOpen && closeOnScroll, onClose);

  // Закрытие при клике вне меню
  useEffect(() => {
    if (!isOpen) return;

    const handleClickOutside = (e: MouseEvent) => {
      const target = e.target as Node;
      if (menuRef.current && !menuRef.current.contains(target)) {
        onClose();
      }
    };

    const handleEscape = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        onClose();
      }
    };

    // Небольшая задержка для предотвращения немедленного закрытия
    const timer = setTimeout(() => {
      if (outsideCloseEvent !== 'none') {
        document.addEventListener(outsideCloseEvent, handleClickOutside);
      }
      document.addEventListener('keydown', handleEscape);
    }, 0);

    return () => {
      clearTimeout(timer);
      if (outsideCloseEvent !== 'none') {
        document.removeEventListener(outsideCloseEvent, handleClickOutside);
      }
      document.removeEventListener('keydown', handleEscape);
    };
  }, [isOpen, onClose, outsideCloseEvent]);

  useLayoutEffect(() => {
    if (!isOpen) return;

    const menu = menuRef.current;
    if (!menu) return;

    const rect = menu.getBoundingClientRect();
    const maxLeft = Math.max(VIEWPORT_PADDING, window.innerWidth - rect.width - VIEWPORT_PADDING);
    const maxTop = Math.max(VIEWPORT_PADDING, window.innerHeight - rect.height - VIEWPORT_PADDING);
    const nextPosition = {
      top: Math.min(Math.max(VIEWPORT_PADDING, position.top), maxTop),
      left: Math.min(Math.max(VIEWPORT_PADDING, position.left), maxLeft),
    };

    setAdjustedPosition((currentPosition) => (
      currentPosition.top === nextPosition.top && currentPosition.left === nextPosition.left
        ? currentPosition
        : nextPosition
    ));
  }, [children, isOpen, minWidth, position.left, position.top]);

  // Фокус на меню при открытии не нужен - убираем обводку
  // useEffect(() => {
  //   if (isOpen && menuRef.current) {
  //     menuRef.current.focus();
  //   }
  // }, [isOpen]);

  if (!isOpen) return null;

  return createPortal(
    <div
      ref={menuRef}
      className={`${styles.menu} ${className || ''}`}
      style={{
        top: adjustedPosition.top,
        left: adjustedPosition.left,
        minWidth: `${minWidth}px`,
      }}
      role="menu"
    >
      {children}
    </div>,
    document.body
  );
};

export default Menu;
