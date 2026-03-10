import React from 'react';
import styles from '../styles/Menu.module.css';

export interface MenuSectionProps {
  /** Заголовок секции */
  title: string;
  /** Дочерние элементы (MenuItem, MenuDivider) */
  children: React.ReactNode;
  /** Дополнительный className */
  className?: string;
}

/**
 * Атом: Секция меню
 * Группирует пункты меню под общим заголовком
 */
export const MenuSection: React.FC<MenuSectionProps> = ({
  title,
  children,
  className,
}) => {
  return (
    <div className={className}>
      <div className={styles.menuSectionTitle} role="presentation">
        {title}
      </div>
      {children}
    </div>
  );
};

export default MenuSection;