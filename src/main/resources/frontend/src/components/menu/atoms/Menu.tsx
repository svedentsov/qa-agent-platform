import React, { useCallback, useEffect, useLayoutEffect, useRef, useState } from 'react';
import { createPortal } from 'react-dom';
import { useCloseOnScroll } from '../../../hooks/useCloseOnScroll';
import { cspClassName } from '../../../security/cspDynamicStyles';
import styles from '../styles/Menu.module.css';

const VIEWPORT_PADDING = 8;
const ENABLED_MENU_ITEM_SELECTOR = '[role="menuitem"]:not(:disabled):not([aria-disabled="true"])';

export type MenuCloseReason = 'escape' | 'outside' | 'scroll' | 'programmatic';

export interface MenuProps {
  /** Открыто ли меню */
  isOpen: boolean;
  /** Позиция меню { top, left } */
  position: { top: number; left: number };
  /** Callback при закрытии */
  onClose: (reason?: MenuCloseReason) => void;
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
  /** Stable DOM id used by the trigger's aria-controls relationship. */
  id?: string;
  /** Id of the trigger that labels this menu. */
  ariaLabelledBy?: string;
  /** A trigger or anchor that should not count as an outside interaction. */
  outsideBoundaryRef?: React.RefObject<HTMLElement>;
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
  id,
  ariaLabelledBy,
  outsideBoundaryRef,
}) => {
  const menuRef = useRef<HTMLDivElement>(null);
  const [adjustedPosition, setAdjustedPosition] = useState(position);

  const closeOnViewportScroll = useCallback(() => onClose('scroll'), [onClose]);

  useCloseOnScroll(isOpen && closeOnScroll, closeOnViewportScroll);

  // Закрытие при клике вне меню
  useEffect(() => {
    if (!isOpen) return;

    const handleClickOutside = (e: MouseEvent) => {
      const target = e.target as Node;
      if (
        menuRef.current
        && !menuRef.current.contains(target)
        && !outsideBoundaryRef?.current?.contains(target)
      ) {
        onClose('outside');
      }
    };

    const handleEscape = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        onClose('escape');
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
  }, [isOpen, onClose, outsideBoundaryRef, outsideCloseEvent]);

  const clampToViewport = useCallback(() => {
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
  }, [position.left, position.top]);

  useLayoutEffect(() => {
    if (!isOpen) return;
    clampToViewport();
  }, [children, clampToViewport, isOpen, minWidth]);

  useEffect(() => {
    if (!isOpen) return;

    window.addEventListener('resize', clampToViewport);
    return () => window.removeEventListener('resize', clampToViewport);
  }, [clampToViewport, isOpen]);

  useLayoutEffect(() => {
    if (!isOpen) return;

    const firstEnabledItem = menuRef.current?.querySelector<HTMLElement>(ENABLED_MENU_ITEM_SELECTOR);
    (firstEnabledItem ?? menuRef.current)?.focus({ preventScroll: true });
  }, [isOpen]);

  const handleKeyDown = useCallback((event: React.KeyboardEvent<HTMLDivElement>) => {
    const menuItems = Array.from(
      event.currentTarget.querySelectorAll<HTMLElement>(ENABLED_MENU_ITEM_SELECTOR),
    );

    if (event.key === 'Escape') {
      event.preventDefault();
      event.stopPropagation();
      onClose('escape');
      return;
    }

    if (menuItems.length === 0) return;

    const activeIndex = menuItems.indexOf(document.activeElement as HTMLElement);
    let nextIndex: number | null = null;

    switch (event.key) {
      case 'ArrowDown':
        nextIndex = activeIndex < 0 ? 0 : (activeIndex + 1) % menuItems.length;
        break;
      case 'ArrowUp':
        nextIndex = activeIndex < 0
          ? menuItems.length - 1
          : (activeIndex - 1 + menuItems.length) % menuItems.length;
        break;
      case 'Home':
        nextIndex = 0;
        break;
      case 'End':
        nextIndex = menuItems.length - 1;
        break;
      default:
        return;
    }

    event.preventDefault();
    event.stopPropagation();
    menuItems[nextIndex]?.focus({ preventScroll: true });
  }, [onClose]);

  if (!isOpen) return null;

  return createPortal(
    <div
      ref={menuRef}
      id={id}
      className={cspClassName({
        top: adjustedPosition.top,
        left: adjustedPosition.left,
        minWidth,
      }, `${styles.menu} ${className || ''}`)}
      role="menu"
      tabIndex={-1}
      aria-labelledby={ariaLabelledBy}
      onKeyDown={handleKeyDown}
    >
      {children}
    </div>,
    document.body
  );
};

export default Menu;
