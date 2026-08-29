import React from 'react';
import styles from '../styles/Menu.module.css';

export type MenuItemVariant = 'default' | 'danger' | 'primary';

export interface MenuItemProps {
  /** Текст пункта меню */
  label: string;
  /** Иконка (React-элемент) */
  icon?: React.ReactNode;
  /** Обработчик клика */
  onClick: () => void;
  /** Вариант отображения */
  variant?: MenuItemVariant;
  /** Отключён ли пункт */
  disabled?: boolean;
  /** Горячая клавиша (отображается справа) */
  shortcut?: string;
  /** Дополнительный className */
  className?: string;
}

/**
 * Атом: Пункт меню
 * Базовый элемент меню с иконкой, текстом и опциональным шорткатом
 */
export const MenuItem: React.FC<MenuItemProps> = ({
  label,
  icon,
  onClick,
  variant = 'default',
  disabled = false,
  shortcut,
  className,
}) => {
  const variantClass = {
    default: '',
    danger: styles.menuItemDanger,
    primary: styles.menuItemPrimary,
  }[variant];

  const disabledClass = disabled ? styles.menuItemDisabled : '';

  return (
    <button
      className={`${styles.menuItem} ${variantClass} ${disabledClass} ${className || ''}`}
      onClick={onClick}
      disabled={disabled}
      aria-disabled={disabled || undefined}
      role="menuitem"
      tabIndex={-1}
      type="button"
      data-button-height="auto"
    >
      {icon && (
        <span className={styles.menuItemIcon}>
          {icon}
        </span>
      )}
      <span className={styles.menuItemLabel}>
        {label}
      </span>
      {shortcut && (
        <span className={styles.menuItemShortcut}>
          {shortcut}
        </span>
      )}
    </button>
  );
};

export default MenuItem;
