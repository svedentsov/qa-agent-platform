import React from 'react';
import { SectionHeader, SidebarToggleButton } from '../../../../components';
import styles from '../../components/ProjectTestCasesContent.module.css';

interface TestingPageSkeletonProps {
  part?: 'header' | 'content';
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
        actions={<div className={styles.skeletonButton} aria-hidden="true" />}
      >
        <div
          className={`${styles.pageTabs} ${styles.tabsSkeleton}`}
          aria-hidden="true"
        >
          {Array.from({ length: 6 }, (_, index) => (
            <div key={`testing-tab-skeleton-${index}`} className={styles.skeletonTab} />
          ))}
        </div>
      </SectionHeader>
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
