import React from 'react';
import styles from '../../components/ProjectTestCasesContent.module.css';

/**
 * Скелетон для страницы "Тестирование"
 * Сохраняет layout страницы во время загрузки
 */
export const TestingPageSkeleton: React.FC = () => {
  return (
    <div className={styles.container}>
      {/* Page Header Skeleton */}
      <div className={styles.pageHeader}>
        <div className={styles.pageHeaderLeft}>
          <div className={styles.skeletonTitle} />
        </div>
        <div className={styles.pageHeaderActions}>
          <div className={styles.skeletonButton} />
        </div>
      </div>

      {/* Tabs Skeleton */}
      <div className={styles.tabsSkeleton}>
        <div className={styles.skeletonTab} />
        <div className={styles.skeletonTab} />
        <div className={styles.skeletonTab} />
        <div className={styles.skeletonTab} />
        <div className={styles.skeletonTab} />
      </div>

      {/* Content Skeleton */}
      <div className={styles.content}>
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
      </div>
    </div>
  );
};