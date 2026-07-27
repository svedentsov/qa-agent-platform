import React from 'react';
import { Heading, HeadingLevel, HeadingSize } from '../elements';
import styles from './PageHeader.module.css';

export interface PageHeaderProps {
  /** Заголовок страницы */
  title: React.ReactNode;
  /** Подзаголовок */
  subtitle?: string;
  /** Бейджи рядом с заголовком */
  badges?: React.ReactNode;
  /** Действия (кнопки) */
  actions?: React.ReactNode;
  /** Навигация (кнопки назад/вперед, счётчик) */
  navigation?: React.ReactNode;
  /** Вкладки в заголовке */
  tabs?: React.ReactNode;
  /** Иконка перед заголовком */
  icon?: React.ReactNode;
  /** Уровень заголовка */
  level?: HeadingLevel;
  /** Размер заголовка */
  size?: HeadingSize;
  /** Sticky заголовок */
  sticky?: boolean;
  /** Дополнительные классы */
  className?: string;
  /** ID элемента */
  id?: string;
}

/**
 * Контейнер PageHeader - заголовок страницы с действиями
 * 
 * Использование:
 * <PageHeader title="Трассировка" actions={<Button>Создать</Button>} />
 * <PageHeader title="Тест-кейсы" badges={<Badge>42</Badge>} sticky />
 */
export const PageHeader: React.FC<PageHeaderProps> = ({
  title,
  subtitle,
  badges,
  actions,
  navigation,
  tabs,
  icon,
  level = 1,
  size = 'lg',
  sticky = true,
  className = '',
  id,
}) => {
  const classNames = [
    styles.pageHeader,
    sticky && styles.pageHeaderSticky,
    className,
  ].filter(Boolean).join(' ');

  return (
    <header
      data-app-page-header="true"
      data-page-header-layout="compact"
      data-page-header-sticky={sticky ? 'true' : undefined}
      className={classNames}
      id={id}
    >
      <div
        data-app-page-header-leading="true"
        className={styles.headerContent}
      >
        {icon && <span className={styles.headerIcon}>{icon}</span>}
        <div
          data-app-page-header-title="true"
          className={styles.headerTitleSlot}
        >
          {typeof title === 'string' ? (
            <Heading level={level} size={size} className={styles.headerTitle}>
              {title}
            </Heading>
          ) : (
            title
          )}
        </div>
        {badges && <div className={styles.headerBadges}>{badges}</div>}
        {subtitle && (
          <span
            data-app-page-header-meta="true"
            className={styles.headerSubtitle}
          >
            {subtitle}
          </span>
        )}
      </div>
      
      {navigation && <div className={styles.headerNavigation}>{navigation}</div>}
      {tabs && <div className={styles.headerTabs}>{tabs}</div>}
      
      {actions && (
        <div
          data-app-page-header-actions="true"
          className={styles.headerActions}
        >
          {actions}
        </div>
      )}
    </header>
  );
};

export default PageHeader;
