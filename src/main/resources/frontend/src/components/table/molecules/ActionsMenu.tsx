import React, { useEffect, useRef } from 'react';
import { createPortal } from 'react-dom';
import { ActionsMenuProps } from '../types';
import { useCloseOnScroll } from '../../../hooks/useCloseOnScroll';
import styles from '../styles/Table.module.css';

export const ActionsMenu: React.FC<ActionsMenuProps> = ({
  isOpen,
  position,
  items,
  onClose,
}) => {
  const menuRef = useRef<HTMLDivElement>(null);

  useCloseOnScroll(isOpen, onClose);

  useEffect(() => {
    if (!isOpen) return;

    const handleClickOutside = (e: MouseEvent) => {
      if (menuRef.current && !menuRef.current.contains(e.target as Node)) {
        onClose();
      }
    };

    const handleEscape = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        onClose();
      }
    };

    document.addEventListener('mousedown', handleClickOutside);
    document.addEventListener('keydown', handleEscape);

    return () => {
      document.removeEventListener('mousedown', handleClickOutside);
      document.removeEventListener('keydown', handleEscape);
    };
  }, [isOpen, onClose]);

  if (!isOpen) return null;

  const menuContent = (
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
              onClick={item.onClick}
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

  return createPortal(menuContent, document.body);
};

export default ActionsMenu;
