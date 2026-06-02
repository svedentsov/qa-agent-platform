import React from 'react';
import { Loader2 } from 'lucide-react';
import styles from './Button.module.css';

export type ButtonVariant = 'primary' | 'secondary' | 'danger' | 'destructive' | 'success' | 'ghost' | 'outline' | 'link' | 'black';
export type ButtonSize = 'small' | 'medium' | 'large';

export interface ButtonProps extends React.ButtonHTMLAttributes<HTMLButtonElement> {
  /** Вариант кнопки */
  variant?: ButtonVariant;
  /** Размер кнопки */
  size?: ButtonSize;
  /** Состояние загрузки */
  loading?: boolean;
  /** Иконка */
  icon?: React.ReactNode;
  /** Позиция иконки */
  iconPosition?: 'left' | 'right';
  /** Полная ширина */
  fullWidth?: boolean;
  /** Только иконка */
  iconOnly?: boolean;
}

/** 
 * Элемент Button - базовый компонент кнопки
 * 
 * Использование:
 * <Button>Кнопка</Button>
 * <Button variant="primary" size="large">Кнопка</Button>
 * <Button variant="outline" icon={<Icon />}>Кнопка с иконкой</Button>
 * <Button variant="ghost" iconOnly icon={<Icon />} />
 */
export const Button: React.FC<ButtonProps> = ({
  children,
  variant = 'secondary',
  size = 'medium',
  loading = false,
  icon,
  iconPosition = 'left',
  fullWidth = false,
  iconOnly = false,
  disabled,
  className = '',
  ...props
}) => {
  // Карта вариантов к классам
  const variantClass: Record<ButtonVariant, string> = {
    primary: styles.buttonPrimary,
    secondary: styles.buttonSecondary,
    danger: styles.buttonDanger,
    destructive: styles.buttonDanger,
    success: styles.buttonSuccess,
    ghost: styles.buttonGhost,
    outline: styles.buttonOutline,
    link: styles.buttonLink,
    black: styles.buttonBlack,
  };

  // Карта размеров к классам
  const sizeClass: Record<ButtonSize, string> = {
    small: styles.buttonSmall,
    medium: styles.buttonMedium,
    large: styles.buttonLarge,
  };

  // Карта размеров иконок
  const iconSize = size === 'small' ? 14 : size === 'large' ? 20 : 16;

  // Формируем имя класса
  const classNames = [
    styles.button,
    variantClass[variant],
    sizeClass[size],
    iconOnly && styles.buttonIcon,
    fullWidth && styles.buttonFullWidth,
    loading && styles.buttonLoading,
    className,
  ].filter(Boolean).join(' ');

  return (
    <button
      className={classNames}
      disabled={disabled || loading}
      aria-busy={loading}
      {...props}
    >
      {loading ? (
        <Loader2 className={styles.spinner} size={iconSize} />
      ) : (
        <>
          {icon && iconPosition === 'left' && !iconOnly && icon}
          {icon && iconOnly && icon}
          {!iconOnly && children}
          {!loading && icon && iconPosition === 'right' && !iconOnly && icon}
        </>
      )}
    </button>
  );
};

export default Button;
