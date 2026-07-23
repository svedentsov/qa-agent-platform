import type { ReactNode } from 'react';
import { Text } from '@fluentui/react-components';
import styles from './AppFluent.module.css';

interface AppFilterBarProps {
  label: string;
  children: ReactNode;
  actions?: ReactNode;
  resultCount?: number;
  resultLabel?: string;
  appliedFilters?: ReactNode;
  className?: string;
}

export const AppFilterBar = ({
  label,
  children,
  actions,
  resultCount,
  resultLabel = 'результатов',
  appliedFilters,
  className = '',
}: AppFilterBarProps) => (
  <section data-app-filter-bar="true" className={`${styles.filterBar} ${className}`.trim()} aria-label={label}>
    <div className={styles.filterContent}>{children}</div>
    {actions && <div className={styles.filterActions}>{actions}</div>}
    {(typeof resultCount === 'number' || appliedFilters) && (
      <div className={styles.filterMeta} aria-live="polite">
        {typeof resultCount === 'number' && (
          <Text data-app-filter-result-count="true" size={200}>{resultCount} {resultLabel}</Text>
        )}
        {appliedFilters}
      </div>
    )}
  </section>
);
