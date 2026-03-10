import React from 'react';
import styles from '../styles/Menu.module.css';

export interface MenuDividerProps {
  /** Дополнительный className */
  className?: string;
}

/**
 * Атом: Разделитель меню
 * Визуально разделяет группы пунктов меню
 */
export const MenuDivider: React.FC<MenuDividerProps> = ({ className }) => {
  return (
    <div
      className={`${styles.menuDivider} ${className || ''}`}
      role="separator"
      aria-orientation="horizontal"
    />
  );
};

export default MenuDivider;