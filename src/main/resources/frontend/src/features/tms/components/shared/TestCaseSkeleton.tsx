import React from 'react';
import sharedStyles from '../../pages/styles/shared.module.css';
import styles from '../../pages/TestCaseUnifiedPage.module.css';

/**
 * Скелетон для страницы редактирования тест-кейса
 * Сохраняет layout страницы во время загрузки
 */
export const TestCaseSkeleton: React.FC = () => {
  return (
    <div className={styles.content}>
      {/* Header skeleton */}
      <div className={sharedStyles['page-header']}>
        <div className={sharedStyles['header-content']}>
          <div className={styles.skeletonTitle} />
        </div>
        <div className={sharedStyles['header-tabs']}>
          <div className={styles.skeletonTab} />
          <div className={styles.skeletonTab} />
          <div className={styles.skeletonTab} />
        </div>
        <div className={sharedStyles['header-actions']}>
          <div className={styles.skeletonButton} />
          <div className={styles.skeletonButtonPrimary} />
        </div>
      </div>

      {/* Content skeleton */}
      <div className={styles.scrollableContent}>
        <div className={styles.editorGrid}>
          {/* Main column skeleton */}
          <div className={styles.mainColumn}>
            <div className={styles.stackField}>
              <div className={styles.skeletonLabel} />
              <div className={styles.skeletonInput} />
            </div>
            <div className={styles.stackField}>
              <div className={styles.skeletonLabel} />
              <div className={styles.skeletonTextarea} />
            </div>
            <div className={styles.stackField}>
              <div className={styles.skeletonLabel} />
              <div className={styles.skeletonTextarea} />
            </div>
            <div className={styles.stackField}>
              <div className={styles.skeletonLabel} />
              <div className={styles.skeletonTextarea} />
            </div>
          </div>

          {/* Sidebar column skeleton */}
          <div className={styles.sidebarColumn}>
            <div className={styles.stackField}>
              <div className={styles.skeletonLabel} />
              <div className={styles.skeletonSelect} />
            </div>
            <div className={styles.stackField}>
              <div className={styles.skeletonLabel} />
              <div className={styles.skeletonSelect} />
            </div>
            <div className={styles.stackField}>
              <div className={styles.skeletonLabel} />
              <div className={styles.skeletonSelect} />
            </div>
          </div>
        </div>
      </div>
    </div>
  );
};