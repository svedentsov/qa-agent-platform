import { Text } from '@fluentui/react-components';
import styles from './MetricsFluent.module.css';

export type DataFreshnessState = 'fresh' | 'stale' | 'error' | 'no-data' | 'unknown';

interface DataFreshnessProps {
  label?: string | null;
  state?: DataFreshnessState;
  prefix?: string;
}

export const inferDataFreshnessState = (label?: string | null): DataFreshnessState => {
  const normalized = (label ?? '').trim().toLowerCase();
  if (!normalized) return 'unknown';
  if (/error|ошиб|failed|недоступ/.test(normalized)) return 'error';
  if (/no.?data|нет данных|не получен|empty/.test(normalized)) return 'no-data';
  if (/stale|устар|просроч/.test(normalized)) return 'stale';
  return 'fresh';
};

export const DataFreshness = ({ label, state, prefix = 'Данные' }: DataFreshnessProps) => {
  const resolvedState = state ?? inferDataFreshnessState(label);
  const fallback: Record<DataFreshnessState, string> = {
    fresh: 'актуальны',
    stale: 'устарели',
    error: 'недоступны',
    'no-data': 'не получены',
    unknown: 'свежесть неизвестна',
  };
  const stateClass = resolvedState === 'stale'
    ? styles.freshnessStale
    : resolvedState === 'error'
      ? styles.freshnessError
      : resolvedState === 'no-data'
        ? styles.freshnessNoData
        : resolvedState === 'unknown'
          ? styles.freshnessUnknown
          : '';

  return (
    <Text size={200} className={`${styles.freshness} ${stateClass}`.trim()} role="status">
      <span className={styles.freshnessDot} aria-hidden="true" />
      <span className={styles.freshnessText}>{prefix}: {label?.trim() || fallback[resolvedState]}</span>
    </Text>
  );
};
