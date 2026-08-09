import React from 'react';
import { Loader2 } from 'lucide-react';
import styles from './Button.module.css';

export type ButtonVariant = 'primary' | 'secondary' | 'danger' | 'destructive' | 'success' | 'ghost' | 'outline' | 'link' | 'black';
export type ButtonSize = 'small' | 'medium' | 'large';
export type ButtonAppearance = 'primary' | 'secondary' | 'subtle' | 'transparent';

export interface ButtonProps extends React.ButtonHTMLAttributes<HTMLButtonElement> {
  /** Вариант кнопки */
  variant?: ButtonVariant;
  /** Совместимый алиас для постепенного перехода со старых кнопок на общий компонент. */
  appearance?: ButtonAppearance;
  /** Размер кнопки */
  size?: ButtonSize;
  /** Состояние загрузки */
  loading?: boolean;
  /** Иконка */
  icon?: React.ReactNode;
  /** Позиция иконки */
  iconPosition?: 'left' | 'right' | 'before' | 'after';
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
  variant,
  appearance,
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
  const resolvedVariant: ButtonVariant = variant ?? ({
    primary: 'primary',
    secondary: 'secondary',
    subtle: 'ghost',
    transparent: 'ghost',
  } satisfies Record<ButtonAppearance, ButtonVariant>)[appearance ?? 'secondary'];
  const resolvedIconPosition = iconPosition === 'after' || iconPosition === 'right'
    ? 'right'
    : 'left';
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
    variantClass[resolvedVariant],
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
          {icon && resolvedIconPosition === 'left' && !iconOnly && icon}
          {icon && iconOnly && icon}
          {!iconOnly && children}
          {!loading && icon && resolvedIconPosition === 'right' && !iconOnly && icon}
        </>
      )}
    </button>
  );
};

export default Button;
