import type { HTMLAttributes } from 'react';
import styles from '../styles/Table.module.css';

export interface TableRangeValues {
  from: number;
  to: number;
  total: number;
}

export interface TableRangeProps
  extends Omit<HTMLAttributes<HTMLSpanElement>, 'children'>,
    TableRangeValues {
  /** Optional label shown before the numeric range, for example «Показано». */
  label?: string;
}

const integerOrFallback = (value: number, fallback: number) => (
  Number.isFinite(value) ? Math.trunc(value) : fallback
);

/**
 * Formats the shared table range presentation without owning pagination state.
 * The stateful pagination molecule supplies the three numbers as parameters.
 */
export const formatTableRange = ({ from, to, total }: TableRangeValues) => {
  const safeTotal = Math.max(0, integerOrFallback(total, 0));
  if (safeTotal === 0) {
    return '0 из 0';
  }

  const safeFrom = Math.min(
    Math.max(1, integerOrFallback(from, 1)),
    safeTotal,
  );
  const safeTo = Math.min(
    Math.max(safeFrom, integerOrFallback(to, safeFrom)),
    safeTotal,
  );

  return `${safeFrom}-${safeTo} из ${safeTotal}`;
};

/** Atomic, reusable range text for table headers and pagination summaries. */
export const TableRange = ({
  from,
  to,
  total,
  label,
  className = '',
  ...props
}: TableRangeProps) => (
  <span
    {...props}
    className={`${styles.tableRange} ${className}`.trim()}
    data-table-range="true"
  >
    {label ? `${label} ` : ''}{formatTableRange({ from, to, total })}
  </span>
);

export default TableRange;
