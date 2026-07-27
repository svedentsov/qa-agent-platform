import React from 'react';
import { SidebarToggleButton } from '../../../../components';
import sharedStyles from '../../pages/styles/shared.module.css';
import styles from '../../pages/TestCaseUnifiedPage.module.css';

interface TestCaseSkeletonProps {
  part?: 'header' | 'content';
}

/**
 * Скелетон для страницы редактирования тест-кейса
 * Сохраняет layout страницы во время загрузки
 */
export const TestCaseSkeleton: React.FC<TestCaseSkeletonProps> = ({ part = 'content' }) => {
  if (part === 'header') {
    return (
      <div
        data-app-page-header="true"
        data-page-header-layout="compact"
        className={sharedStyles['page-header']}
      >
        <SidebarToggleButton sidebarLabel="список проектов" />
        <div
          data-app-page-header-leading="true"
          className={sharedStyles['header-content']}
        >
          <div data-app-page-header-title="true" className={styles.skeletonTitle} />
        </div>
        <div className={sharedStyles['header-tabs']}>
          <div className={styles.skeletonTab} />
          <div className={styles.skeletonTab} />
          <div className={styles.skeletonTab} />
        </div>
        <div
          data-app-page-header-actions="true"
          className={sharedStyles['header-actions']}
        >
          <div className={styles.skeletonButton} />
          <div className={styles.skeletonButtonPrimary} />
        </div>
      </div>
    );
  }

  return (
    <>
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
    </>
  );
};
