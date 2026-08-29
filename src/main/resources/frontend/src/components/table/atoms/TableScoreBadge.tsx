import type { HTMLAttributes, ReactNode } from 'react';
import styles from '../styles/Table.module.css';

export type TableScoreTone =
  | 'excellent'
  | 'good'
  | 'average'
  | 'fair'
  | 'poor'
  | 'empty';

export interface TableScoreBadgeProps extends HTMLAttributes<HTMLSpanElement> {
  children: ReactNode;
  tone?: TableScoreTone;
}

/** Compact score badge shared by Push Quality score columns. */
export const TableScoreBadge = ({
  children,
  className = '',
  tone = 'empty',
  ...props
}: TableScoreBadgeProps) => (
  <span
    {...props}
    className={`${styles.scoreBadge} ${className}`.trim()}
    data-table-score-badge="true"
    data-tone={tone}
  >
    {children}
  </span>
);

export default TableScoreBadge;
