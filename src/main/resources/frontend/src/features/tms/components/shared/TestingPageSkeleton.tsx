import React from 'react';
import { SectionHeader, SidebarToggleButton } from '../../../../components';
import styles from '../../components/ProjectTestCasesContent.module.css';

interface TestingPageSkeletonProps {
  part?: 'header' | 'navigation' | 'content';
}

/**
 * Скелетон для страницы "Тестирование"
 * Сохраняет layout страницы во время загрузки
 */
export const TestingPageSkeleton: React.FC<TestingPageSkeletonProps> = ({ part = 'content' }) => {
  if (part === 'header') {
    return (
      <SectionHeader
        isPageHeader
        className={styles.projectPageHeader}
        icon={<SidebarToggleButton sidebarLabel="список проектов" />}
        title={<div className={styles.skeletonTitle} aria-hidden="true" />}
      />
    );
  }

  if (part === 'navigation') {
    return (
      <div
        className={styles.sectionNavigationRow}
        data-tms-section-navigation-row="true"
        aria-hidden="true"
      >
        <div
          className={`${styles.pageTabs} ${styles.tabsSkeleton}`}
        >
          {Array.from({ length: 6 }, (_, index) => (
            <div key={`testing-tab-skeleton-${index}`} className={styles.skeletonTab} />
          ))}
        </div>
        <div className={styles.sectionNavigationActions}>
          <div className={styles.skeletonButton} />
        </div>
      </div>
    );
  }

  return (
    <>
      <div className={styles.testCasesHeader}>
        <div className={styles.searchFilterContainer}>
          <div className={styles.skeletonSearchInput} />
          <div className={styles.skeletonFilterBtn} />
        </div>
      </div>
      <div className={styles.tableWrapper}>
        <div className={styles.skeletonTable}>
          <div className={styles.skeletonTableRow} />
          <div className={styles.skeletonTableRow} />
          <div className={styles.skeletonTableRow} />
          <div className={styles.skeletonTableRow} />
          <div className={styles.skeletonTableRow} />
        </div>
      </div>
    </>
  );
};
