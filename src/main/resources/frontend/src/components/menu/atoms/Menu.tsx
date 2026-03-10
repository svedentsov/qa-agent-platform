import React, { useEffect, useRef, useCallback } from 'react';
import { createPortal } from 'react-dom';
import styles from '../styles/Menu.module.css';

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
}) => {
  const menuRef = useRef<HTMLDivElement>(null);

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
      document.addEventListener('mousedown', handleClickOutside);
      document.addEventListener('keydown', handleEscape);
    }, 0);

    return () => {
      clearTimeout(timer);
      document.removeEventListener('mousedown', handleClickOutside);
      document.removeEventListener('keydown', handleEscape);
    };
  }, [isOpen, onClose]);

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
        top: position.top,
        left: position.left,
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