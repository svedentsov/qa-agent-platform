import type { HTMLAttributes, ReactNode } from 'react';
import styles from '../styles/Table.module.css';

export type TableStatusTone =
  | 'neutral'
  | 'neutral-strong'
  | 'info'
  | 'accent'
  | 'warning'
  | 'success'
  | 'danger';

export interface TableStatusBadgeProps extends HTMLAttributes<HTMLSpanElement> {
  children: ReactNode;
  tone?: TableStatusTone;
}

export const TableStatusBadge = ({
  children,
  className = '',
  tone = 'neutral',
  ...props
}: TableStatusBadgeProps) => (
  <span
    {...props}
    className={`${styles.statusBadge} ${className}`.trim()}
    data-table-status-badge="true"
    data-tone={tone}
  >
    {children}
  </span>
);

export default TableStatusBadge;
