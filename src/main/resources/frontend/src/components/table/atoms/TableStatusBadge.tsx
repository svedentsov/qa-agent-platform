import type { ReactNode } from 'react';
import {
  Badge,
  type BadgeProps,
  type BadgeVariant,
} from '../../elements/Badge';
import styles from '../styles/Table.module.css';

export type TableStatusTone =
  | 'neutral'
  | 'neutral-strong'
  | 'info'
  | 'accent'
  | 'warning'
  | 'success'
  | 'danger';

export interface TableStatusBadgeProps extends Omit<
  BadgeProps,
  'children' | 'color' | 'size' | 'variant'
> {
  children: ReactNode;
  tone?: TableStatusTone;
}

const TABLE_STATUS_VARIANT: Record<TableStatusTone, BadgeVariant> = {
  neutral: 'neutral',
  'neutral-strong': 'neutral',
  info: 'info',
  accent: 'primary',
  warning: 'warning',
  success: 'success',
  danger: 'danger',
};

export const TableStatusBadge = ({
  children,
  className = '',
  tone = 'neutral',
  ...props
}: TableStatusBadgeProps) => (
  <Badge
    {...props}
    className={`${styles.statusBadge} ${className}`.trim()}
    size="sm"
    variant={TABLE_STATUS_VARIANT[tone]}
    data-table-status-badge="true"
    data-tone={tone}
  >
    <span className={styles.statusBadgeLabel}>{children}</span>
  </Badge>
);

export default TableStatusBadge;
