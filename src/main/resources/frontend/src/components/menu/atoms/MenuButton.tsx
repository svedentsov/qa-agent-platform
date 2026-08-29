import React from 'react';
import styles from '../styles/Menu.module.css';

export interface MenuButtonProps {
  /** Иконка кнопки */
  icon?: React.ReactNode;
  /** Текст кнопки (если используется как dropdown trigger) */
  label?: string;
  /** Открыто ли меню (для стилизации) */
  isOpen?: boolean;
  /** Обработчик клика */
  onClick: (e: React.MouseEvent) => void;
  /** Отключена ли кнопка */
  disabled?: boolean;
  /** Размер кнопки */
  size?: 'sm' | 'md' | 'lg';
  /** Дополнительный className */
  className?: string;
  /** Показывать ли кнопку всегда (без скрытия при наведении) */
  alwaysVisible?: boolean;
  ariaLabel?: string;
  ariaControls?: string;
  id?: string;
  onKeyDown?: React.KeyboardEventHandler<HTMLButtonElement>;
}

/**
 * Атом: Кнопка меню
 * Триггер для открытия выпадающего меню
 * По умолчанию скрыта и показывается при наведении на родительский элемент
 */
export const MenuButton = React.forwardRef<HTMLButtonElement, MenuButtonProps>(({
  icon,
  label,
  isOpen = false,
  onClick,
  disabled = false,
  size = 'md',
  className,
  alwaysVisible = false,
  ariaLabel,
  ariaControls,
  id,
  onKeyDown,
}, ref) => {
  const sizeClass = {
    sm: styles.menuButtonSm,
    md: '',
    lg: styles.menuButtonLg,
  }[size];

  return (
    <button
      ref={ref}
      id={id}
      type="button"
      className={`${styles.menuButton} ${label ? styles.menuButtonWithLabel : ''} ${sizeClass} ${isOpen ? styles.menuButtonOpen : ''} ${alwaysVisible ? styles.menuButtonAlwaysVisible : ''} ${className || ''}`}
      onClick={onClick}
      onKeyDown={onKeyDown}
      disabled={disabled}
      aria-haspopup="menu"
      aria-expanded={isOpen}
      aria-controls={ariaControls}
      aria-label={ariaLabel ?? (label ? undefined : 'Действия')}
    >
      {icon}
      {label && <span>{label}</span>}
    </button>
  );
});

MenuButton.displayName = 'MenuButton';

export default MenuButton;
