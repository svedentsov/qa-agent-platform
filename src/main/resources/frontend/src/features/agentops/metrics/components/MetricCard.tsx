import type { KeyboardEvent, ReactNode } from 'react';
import { Card, InfoLabel, Text } from '@fluentui/react-components';
import { MetricDelta } from './MetricDelta';
import { MetricStatusBadge } from './MetricStatusBadge';
import styles from './MetricsFluent.module.css';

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
  const handleKeyDown = (event: KeyboardEvent<HTMLElement>) => {
    if (!onClick || (event.key !== 'Enter' && event.key !== ' ')) return;
    event.preventDefault();
    onClick();
  };

  return (
    <Card
      className={`${styles.metricCard} ${onClick ? styles.metricCardInteractive : ''} ${active ? styles.metricCardActive : ''}`.trim()}
      role={onClick ? 'button' : undefined}
      tabIndex={onClick ? 0 : undefined}
      aria-label={onClick ? ariaLabel ?? title : undefined}
      aria-pressed={onClick ? active : undefined}
      onClick={onClick}
      onKeyDown={handleKeyDown}
    >
      <div className={styles.metricCardHeader}>
        {definition ? (
          <InfoLabel info={definition} size="small" className={styles.metricTitle}>{title}</InfoLabel>
        ) : (
          <Text size={200} weight="semibold" className={styles.metricTitle}>{title}</Text>
        )}
        {stateStatus ? <MetricStatusBadge status={stateStatus} /> : null}
      </div>
      <div className={styles.metricValueRow}>
        <Text
          size={state === 'no-data' || state === 'not-calculated' || state === 'error' ? 400 : 700}
          weight="semibold"
          className={`${styles.metricValue} ${state === 'error' ? styles.metricStateError : ''} ${state !== 'value' && state !== 'zero' && state !== 'stale' ? styles.metricStateValue : ''}`.trim()}
        >
          {displayValue}
        </Text>
        {unit && state !== 'no-data' && state !== 'not-calculated' && state !== 'error' ? (
          <Text size={300} className={styles.metricUnit}>{unit}</Text>
        ) : null}
      </div>
      <div className={styles.metricMeta}>
        {period ? <Text size={200}>{period}</Text> : null}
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
    </Card>
  );
};
