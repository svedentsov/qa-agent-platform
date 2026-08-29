import React from 'react';
import { cspClassName } from '../../security/cspDynamicStyles';
import { Heading, HeadingLevel, HeadingVariant, HeadingSize } from '../elements';
import styles from './SectionHeader.module.css';

export type SectionHeaderSpacing = 'compact' | 'default' | 'spacious';

export type SectionHeaderVariant = 'default' | 'bordered' | 'card' | 'secondary';

export type SectionHeaderAlign = 'start' | 'center' | 'end';

export interface SectionHeaderProps {
  /** Заголовок секции (строка или ReactNode) */
  title: React.ReactNode;
  /** Подзаголовок секции */
  subtitle?: string;
  /** Уровень заголовка (по умолчанию 3) */
  level?: HeadingLevel;
  /** Вариант цвета заголовка */
  headingVariant?: HeadingVariant;
  /** Размер заголовка */
  size?: HeadingSize;
  /** Иконка перед заголовком */
  icon?: React.ReactNode;
  /** Действия (кнопки и т.д.) */
  actions?: React.ReactNode;
  /** Дочерние элементы (например, вкладки для заголовка страницы) */
  children?: React.ReactNode;
  /** Отступы */
  spacing?: SectionHeaderSpacing;
  /** Вариант оформления */
  variant?: SectionHeaderVariant;
  /** Выравнивание */
  align?: SectionHeaderAlign;
  /** Использовать как заголовок страницы (48px, sticky, border-bottom) */
  isPageHeader?: boolean;
  /** Ограничение максимальной ширины */
  maxWidth?: string;
  /** Дополнительные классы */
  className?: string;
  /** ID элемента */
  id?: string;
}

const spacingToClass: Record<SectionHeaderSpacing, string> = {
  compact: styles.sectionHeaderCompact,
  default: '',
  spacious: styles.sectionHeaderSpacious,
};

const variantToClass: Record<SectionHeaderVariant, string> = {
  default: '',
  bordered: styles.sectionHeaderBordered,
  card: styles.sectionHeaderCard,
  secondary: styles.sectionHeaderSecondary,
};

const alignToClass: Record<SectionHeaderAlign, string> = {
  start: styles.sectionHeaderAlignStart,
  center: styles.sectionHeaderAlignCenter,
  end: styles.sectionHeaderAlignEnd,
};

/**
 * Контейнер SectionHeader - заголовок секции с опциональными иконкой и действиями
 * 
 * Использование:
 * <SectionHeader title="Основная информация" />
 * <SectionHeader title="Шаги" icon={<ListIcon />} actions={<AddButton />} />
 * <SectionHeader title="Комментарии" variant="card" />
 * 
 * Для заголовка страницы:
 * <SectionHeader isPageHeader title="База знаний" actions={<Button>Создать</Button>} />
 */
export const SectionHeader: React.FC<SectionHeaderProps> = ({
  title,
  subtitle,
  level = 3,
  headingVariant = 'default',
  size,
  icon,
  actions,
  children,
  spacing = 'default',
  variant: headerVariant = 'default',
  align = 'start',
  isPageHeader = false,
  maxWidth,
  className = '',
  id,
}) => {
  const classNames = [
    styles.sectionHeader,
    isPageHeader && styles.sectionHeaderPage,
    spacingToClass[spacing],
    variantToClass[headerVariant],
    alignToClass[align],
    className,
  ].filter(Boolean).join(' ');

  const containerStyle: React.CSSProperties = maxWidth ? { maxWidth } : {};

  return (
    <div
      data-app-page-header={isPageHeader ? 'true' : undefined}
      data-page-header-layout={isPageHeader ? 'compact' : undefined}
      data-page-header-sticky={isPageHeader ? 'true' : undefined}
      className={cspClassName(containerStyle, classNames)}
      id={id}
    >
      <div
        data-app-page-header-leading={isPageHeader ? 'true' : undefined}
        className={styles.sectionTitleWrapper}
      >
        {icon && <span className={styles.sectionIcon}>{icon}</span>}
        <div className={styles.sectionText}>
          <div
            data-app-page-header-title={isPageHeader ? 'true' : undefined}
            className={styles.sectionTitleSlot}
          >
            {typeof title === 'string' ? (
              <Heading level={level} variant={headingVariant} size={size} className={styles.sectionTitle}>
                {title}
              </Heading>
            ) : (
              title
            )}
          </div>
          {subtitle && (
            <p
              data-app-page-header-meta={isPageHeader ? 'true' : undefined}
              className={styles.sectionSubtitle}
            >
              {subtitle}
            </p>
          )}
        </div>
      </div>
      {children}
      {actions && (
        <div
          data-app-page-header-actions={isPageHeader ? 'true' : undefined}
          className={styles.sectionActions}
        >
          {actions}
        </div>
      )}
    </div>
  );
};

export default SectionHeader;
