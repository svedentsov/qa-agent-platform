import React from 'react';
import { Loader2 } from 'lucide-react';
import styles from './Button.module.css';

export type ButtonVariant = 'primary' | 'secondary' | 'danger' | 'danger-ghost' | 'destructive' | 'success' | 'ghost' | 'outline' | 'link' | 'black';
export type ButtonSize = 'small' | 'medium' | 'large';
export type ButtonAppearance = 'primary' | 'secondary' | 'subtle' | 'transparent';

export interface ButtonProps extends React.ButtonHTMLAttributes<HTMLButtonElement> {
  /** Явное исключение из глобального 32px-контракта для составных touch-target элементов. */
  'data-button-height'?: '32' | 'auto';
  /** Рендерить кнопку как нативную ссылку для переходов (включая middle/Ctrl/Shift click). */
  as?: 'button' | 'a';
  href?: string;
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
export const Button = React.forwardRef<HTMLButtonElement, ButtonProps>(({
  children,
  variant,
  appearance,
  size = 'medium',
  loading = false,
  icon,
  iconPosition = 'left',
  fullWidth = false,
  iconOnly = false,
  as = 'button',
  href,
  disabled,
  onClick,
  className = '',
  'data-button-height': dataButtonHeight = '32',
  ...props
}, ref) => {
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
    'danger-ghost': styles.buttonDangerGhost,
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

  // Размер самой кнопки не меняет общий визуальный размер её иконки.
  const iconSize = 16;
  const iconGraphic = icon ? (
    <span className={styles.iconGraphic} aria-hidden="true">
      {icon}
    </span>
  ) : null;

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

  const idleContent = (
    <>
      {iconGraphic && resolvedIconPosition === 'left' && !iconOnly && iconGraphic}
      {iconGraphic && iconOnly && iconGraphic}
      {!iconOnly && children}
      {iconGraphic && resolvedIconPosition === 'right' && !iconOnly && iconGraphic}
    </>
  );
  const content = loading ? (
    <>
      <span className={styles.loadingContent} aria-hidden="true">{idleContent}</span>
      <Loader2 className={styles.spinner} size={iconSize} aria-hidden="true" focusable="false" />
      {!iconOnly && <span className={styles.visuallyHidden}>{children}</span>}
    </>
  ) : idleContent;

  if (as === 'a') {
    const anchorProps = props as unknown as Omit<React.AnchorHTMLAttributes<HTMLAnchorElement>, 'onClick'>;
    return (
      <a
        {...anchorProps}
        ref={ref as unknown as React.Ref<HTMLAnchorElement>}
        className={classNames}
        href={href}
        aria-busy={loading || undefined}
        aria-disabled={disabled || loading || undefined}
        data-button-height={dataButtonHeight}
        data-button-width={iconOnly ? 'auto' : undefined}
        tabIndex={disabled || loading ? -1 : anchorProps.tabIndex}
        onClick={(event) => {
          if (disabled || loading) {
            event.preventDefault();
            return;
          }
          (onClick as unknown as React.MouseEventHandler<HTMLAnchorElement> | undefined)?.(event);
        }}
      >
        {content}
      </a>
    );
  }

  return (
    <button
      {...props}
      ref={ref}
      className={classNames}
      disabled={disabled || loading}
      aria-busy={loading || undefined}
      data-button-height={dataButtonHeight}
      data-button-width={iconOnly ? 'auto' : undefined}
      onClick={onClick}
    >
      {content}
    </button>
  );
});

Button.displayName = 'Button';

export default Button;
