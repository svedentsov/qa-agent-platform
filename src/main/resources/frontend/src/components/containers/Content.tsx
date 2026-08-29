import React from 'react';
import { cspClassName } from '../../security/cspDynamicStyles';
import styles from './Content.module.css';

export type ContentVariant = 'default' | 'section' | 'card';

export type ContentPadding = 'none' | 'compact' | 'default' | 'spacious';

export interface ContentProps {
  /** Дочерние элементы */
  children: React.ReactNode;
  /** Вариант оформления */
  variant?: ContentVariant;
  /** Отступы */
  padding?: ContentPadding;
  /** Растягивать на всю высоту */
  fullHeight?: boolean;
  /** Ограничение максимальной ширины */
  maxWidth?: string;
  /** Дополнительные классы */
  className?: string;
  /** ID элемента */
  id?: string;
  /** Обработчик прокрутки */
  onScroll?: (event: React.UIEvent<HTMLDivElement>) => void;
}

const paddingToClass: Record<ContentPadding, string> = {
  none: '',
  compact: styles.contentPaddingCompact,
  default: styles.contentPaddingDefault,
  spacious: styles.contentPaddingSpacious,
};

const variantToClass: Record<ContentVariant, string> = {
  default: '',
  section: styles.contentSection,
  card: styles.contentCard,
};

/**
 * Контейнер Content - универсальный контейнер для контента
 * 
 * Использование:
 * <Content>Основной контент страницы</Content>
 * <Content variant="section">Контент в карточке с границей</Content>
 * <Content variant="card" padding="spacious">Контент в карточке</Content>
 */
export const Content: React.FC<ContentProps> = ({
  children,
  variant = 'default',
  padding = 'default',
  fullHeight = false,
  maxWidth,
  className = '',
  id,
  onScroll,
}) => {
  const classNames = [
    styles.content,
    variantToClass[variant],
    paddingToClass[padding],
    fullHeight && styles.contentFullHeight,
    className,
  ].filter(Boolean).join(' ');

  const containerStyle: React.CSSProperties = maxWidth ? { maxWidth } : {};

  return (
    <div 
      className={cspClassName(containerStyle, classNames)}
      id={id} 
      onScroll={onScroll}
    >
      {children}
    </div>
  );
};

export default Content;
