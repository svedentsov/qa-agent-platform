import React, { memo } from 'react';
import styles from './NavigationListLoading.module.css';

export interface NavigationListLoadingProps {
  label?: string;
  className?: string;
}

export const NavigationListLoading: React.FC<NavigationListLoadingProps> = memo(({
  label = 'Загрузка списка',
  className,
}) => {
  return (
    <div className={`${styles.loading} ${className || ''}`}>
      <div
        className={styles.spinner}
        role="status"
        aria-label={label}
      />
    </div>
  );
});

NavigationListLoading.displayName = 'NavigationListLoading';

export default NavigationListLoading;
