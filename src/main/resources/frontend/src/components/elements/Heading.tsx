import React from 'react';
import { cspClassName } from '../../security/cspDynamicStyles';
import styles from './Heading.module.css';

export type HeadingLevel = 1 | 2 | 3 | 4 | 5 | 6;

export type HeadingVariant = 'default' | 'muted' | 'primary' | 'success' | 'warning' | 'danger';

export type HeadingSize = 'small' | 'medium' | 'large' | 'sm' | 'md' | 'lg';

export interface HeadingProps {
  /** Уровень заголовка (h1-h6) */
  level?: HeadingLevel;
  /** Вариант цвета текста */
  variant?: HeadingVariant;
  /** Размер шрифта (переопределяет уровень) */
  size?: HeadingSize;
  /** Дополнительные классы */
  className?: string;
  /** Дочерние элементы */
  children?: React.ReactNode;
  /** Встроенные стили */
  style?: React.CSSProperties;
  /** Дополнительные атрибуты */
  id?: string;
  /** Обработчик клика */
  onClick?: () => void;
}

const sizeToClass: Record<HeadingSize, string> = {
  small: styles.headingSmall,
  medium: styles.headingMedium,
  large: styles.headingLarge,
  sm: styles.headingSmall,
  md: styles.headingMedium,
  lg: styles.headingLarge,
};

const variantToClass: Record<HeadingVariant, string> = {
  default: '',
  muted: styles.headingMuted,
  primary: styles.headingPrimary,
  success: styles.headingSuccess,
  warning: styles.headingWarning,
  danger: styles.headingDanger,
};

/**
 * Элемент Heading - базовый компонент для всех заголовков
 * 
 * Использование:
 * <Heading level={1}>Заголовок страницы</Heading>
 * <Heading level={2} variant="muted">Подзаголовок</Heading>
 * <Heading level={3} size="small">Маленький заголовок</Heading>
 */
export const Heading: React.FC<HeadingProps> = ({
  level = 2,
  variant = 'default',
  size,
  className = '',
  children,
  style,
  id,
  onClick,
}) => {
  const Tag = `h${level}` as keyof JSX.IntrinsicElements;
  
  const classNames = [
    styles.heading,
    styles[`heading${level}`],
    size && sizeToClass[size],
    variant !== 'default' && variantToClass[variant],
    className,
  ].filter(Boolean).join(' ');

  return (
    <Tag
      className={cspClassName(style, classNames)}
      id={id}
      onClick={onClick}
    >
      {children}
    </Tag>
  );
};

export default Heading;
