import type { ReactNode } from 'react';
import styles from './AgentTestingFilterBar.module.css';

export interface AgentTestingFilterBarProps {
  label: string;
  children: ReactNode;
  actions?: ReactNode;
  resultCount?: number;
}

/** Семантическая раскладка фильтров, стилизуемая страницей через data-контракт. */
export const AgentTestingFilterBar = ({
  label,
  children,
  actions,
  resultCount,
}: AgentTestingFilterBarProps) => (
  <div className={styles.filterBar} data-app-filter-bar="true" role="group" aria-label={label}>
    {children}
    {actions ? <div className={styles.actions} data-agent-testing-filter-actions="true">{actions}</div> : null}
    {resultCount !== undefined ? (
      <output className={styles.resultCount} data-app-filter-result-count="true" aria-live="polite">
        Найдено: {resultCount}
      </output>
    ) : null}
  </div>
);
