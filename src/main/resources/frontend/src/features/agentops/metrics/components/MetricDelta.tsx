import { ArrowDown, ArrowRight, ArrowUp } from 'lucide-react';
import styles from './MetricsPlatform.module.css';

interface MetricDeltaProps {
  value?: number | null;
  formattedValue?: string;
  direction?: string | null;
  context?: string | null;
  betterWhen?: 'up' | 'down' | 'neutral';
}

export const MetricDelta = ({
  value,
  formattedValue,
  direction,
  context,
  betterWhen = 'neutral',
}: MetricDeltaProps) => {
  if (value == null || Number.isNaN(value)) {
    return <span className={styles.deltaNeutral}>Сравнение недоступно</span>;
  }

  const normalizedDirection = direction?.toLowerCase() === 'down' || value < 0
    ? 'down'
    : direction?.toLowerCase() === 'up' || value > 0
      ? 'up'
      : 'flat';
  const isGood = betterWhen !== 'neutral' && normalizedDirection === betterWhen;
  const isBad = betterWhen !== 'neutral' && normalizedDirection !== 'flat' && normalizedDirection !== betterWhen;
  const className = isGood ? styles.deltaGood : isBad ? styles.deltaBad : styles.deltaNeutral;
  const Icon = normalizedDirection === 'up' ? ArrowUp : normalizedDirection === 'down' ? ArrowDown : ArrowRight;
  const valueLabel = formattedValue ?? `${Math.abs(value).toLocaleString('ru-RU', { maximumFractionDigits: 1 })}%`;
  const directionLabel = normalizedDirection === 'up' ? 'рост' : normalizedDirection === 'down' ? 'снижение' : 'без изменений';

  return (
    <span className={`${styles.delta} ${className}`} title={context ?? undefined}>
      <Icon aria-hidden="true" size={16} />
      <span>{valueLabel}</span>
      <span className={styles.visuallyHidden}>{directionLabel}{context ? `, ${context}` : ''}</span>
    </span>
  );
};
