import React, { useEffect, useRef } from 'react';
import { createPortal } from 'react-dom';
import { ActionsMenuProps } from '../types';
import { useCloseOnScroll } from '../../../hooks/useCloseOnScroll';
import { cspClassName } from '../../../security/cspDynamicStyles';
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

    menuRef.current?.querySelector<HTMLButtonElement>('[role="menuitem"]')?.focus();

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

  const handleMenuKeyDown = (event: React.KeyboardEvent<HTMLDivElement>) => {
    if (!['ArrowDown', 'ArrowUp', 'Home', 'End'].includes(event.key)) return;
    const items = Array.from(
      menuRef.current?.querySelectorAll<HTMLButtonElement>('[role="menuitem"]') ?? [],
    );
    if (items.length === 0) return;
    event.preventDefault();
    const currentIndex = items.indexOf(document.activeElement as HTMLButtonElement);
    const nextIndex = event.key === 'Home'
      ? 0
      : event.key === 'End'
        ? items.length - 1
        : event.key === 'ArrowDown'
          ? (currentIndex + 1 + items.length) % items.length
          : (currentIndex - 1 + items.length) % items.length;
    items[nextIndex]?.focus();
  };

  const menuContent = (
    <div
      ref={menuRef}
      className={cspClassName(
        { top: position.top, left: position.left },
        styles.dropdown,
      )}
      role="menu"
      onKeyDown={handleMenuKeyDown}
    >
      {items.map((item, index) => (
        <React.Fragment key={index}>
          {item.label === '-' ? (
            <div className={styles.menuDivider} role="separator" />
          ) : (
            <button
              className={`${styles.menuItem} ${item.danger ? styles.menuItemDanger : ''}`}
              onClick={() => {
                item.onClick();
                onClose();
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

  return createPortal(menuContent, document.body);
};

export default ActionsMenu;
