import type { ReactNode } from 'react';
import { Tooltip } from '../../../../components';
import { MetricDelta } from './MetricDelta';
import { MetricStatusBadge } from './MetricStatusBadge';
import styles from './MetricsPlatform.module.css';

export type MetricValueState = 'value' | 'zero' | 'no-data' | 'not-calculated' | 'stale' | 'error';

interface MetricCardProps {
  title: string;
  value?: string | number | null;
  unit?: string;
  state?: MetricValueState;
  period?: string | null;
  meta?: ReactNode;
  definition?: ReactNode;
  status?: string | null;
  delta?: number | null;
  deltaFormattedValue?: string;
  deltaDirection?: string | null;
  deltaContext?: string | null;
  betterWhen?: 'up' | 'down' | 'neutral';
  active?: boolean;
  ariaLabel?: string;
  onClick?: () => void;
}

const stateCopy: Record<Exclude<MetricValueState, 'value' | 'zero' | 'stale'>, string> = {
  'no-data': 'Нет данных',
  'not-calculated': 'Не рассчитано',
  error: 'Ошибка данных',
};

export const MetricCard = ({
  title,
  value,
  unit,
  state = value === 0 || value === '0' ? 'zero' : value == null || value === '' ? 'no-data' : 'value',
  period,
  meta,
  definition,
  status,
  delta,
  deltaFormattedValue,
  deltaDirection,
  deltaContext,
  betterWhen,
  active = false,
  ariaLabel,
  onClick,
}: MetricCardProps) => {
  const displayValue = state === 'no-data' || state === 'not-calculated' || state === 'error'
    ? stateCopy[state]
    : value;
  const stateStatus = state === 'no-data'
    ? 'no_data'
    : state === 'not-calculated'
      ? 'not_calculated'
      : state === 'stale'
        ? 'stale'
        : state === 'error'
          ? 'error'
          : status;
  const content = (
    <>
      <div className={styles.metricCardHeader}>
        {definition ? (
          <Tooltip content={definition} position="top" inline>
            <span className={styles.metricTitle} tabIndex={0}>{title}</span>
          </Tooltip>
        ) : (
          <span className={styles.metricTitle}>{title}</span>
        )}
        {stateStatus ? <MetricStatusBadge status={stateStatus} /> : null}
      </div>
      <div className={styles.metricValueRow}>
        <strong
          className={`${styles.metricValue} ${state === 'error' ? styles.metricStateError : ''} ${state !== 'value' && state !== 'zero' && state !== 'stale' ? styles.metricStateValue : ''}`.trim()}
        >
          {displayValue}
        </strong>
        {unit && state !== 'no-data' && state !== 'not-calculated' && state !== 'error' ? (
          <span className={styles.metricUnit}>{unit}</span>
        ) : null}
      </div>
      <div className={styles.metricMeta}>
        {period ? <span>{period}</span> : null}
        {delta !== undefined ? (
          <MetricDelta
            value={delta}
            formattedValue={deltaFormattedValue}
            direction={deltaDirection}
            context={deltaContext}
            betterWhen={betterWhen}
          />
        ) : null}
        {meta}
      </div>
    </>
  );

  const className = `${styles.metricCard} ${onClick ? styles.metricCardInteractive : ''} ${active ? styles.metricCardActive : ''}`.trim();

  return onClick ? (
    <button type="button" className={className} aria-label={ariaLabel ?? title} aria-pressed={active} onClick={onClick}>
      {content}
    </button>
  ) : <article className={className}>{content}</article>;
};
