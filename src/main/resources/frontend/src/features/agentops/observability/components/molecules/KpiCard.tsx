import React from 'react';
import { KpiCardDto } from '../../types';
import { DeltaBadge } from '../atoms/DeltaBadge';
import styles from '../../styles/ObservabilityDashboard.module.css';

interface KpiCardProps {
  kpi: KpiCardDto;
  deltaContextLabel?: string | null;
}

const KPI_TITLE_BY_KEY: Record<string, string> = {
  total_cost: 'Общая стоимость',
  avg_cost: 'Стоимость за запуск',
  total_tokens: 'Всего токенов',
  input_tokens: 'Входные токены',
  output_tokens: 'Выходные токены',
  avg_latency: 'Средняя задержка',
  success_rate: 'Успех',
  failed_exec: 'Нарушения SLA',
};

const hasMojibake = (value?: string): boolean => {
  if (!value) {
    return false;
  }
  return /[ÐÑ�]/.test(value);
};

const resolveTitle = (kpi: KpiCardDto): string => {
  const fallback = KPI_TITLE_BY_KEY[kpi.key];
  if (!kpi.title || !kpi.title.trim()) {
    return fallback ?? '-';
  }
  if (hasMojibake(kpi.title) && fallback) {
    return fallback;
  }
  return kpi.title;
};

const resolveValue = (kpi: KpiCardDto): string => {
  if (kpi.formattedValue && kpi.formattedValue.trim() && !hasMojibake(kpi.formattedValue)) {
    return kpi.formattedValue;
  }
  if (kpi.value === undefined || kpi.value === null || Number.isNaN(kpi.value)) {
    return '-';
  }
  if (kpi.unit === 'USD') {
    return new Intl.NumberFormat('en-US', {
      style: 'currency',
      currency: 'USD',
      maximumFractionDigits: Math.abs(kpi.value) < 1 ? 4 : 2,
    }).format(kpi.value);
  }
  if (kpi.unit === 'percent') {
    return `${kpi.value.toFixed(1)}%`;
  }
  if (kpi.unit === 'seconds') {
    return `${kpi.value.toFixed(2)}s`;
  }
  if (kpi.unit === 'count') {
    return Math.round(kpi.value).toString();
  }
  return kpi.value.toString();
};

export const KpiCard: React.FC<KpiCardProps> = ({ kpi, deltaContextLabel }) => {
  const title = resolveTitle(kpi);
  const value = resolveValue(kpi);
  const secondaryValue = kpi.secondaryValue?.trim();
  const secondaryLabel = kpi.secondaryLabel?.trim();
  const hasDelta = kpi.deltaPercent !== undefined && kpi.deltaPercent !== null;

  return (
    <article className={styles.kpiCard}>
      <h4 className={styles.kpiTitle}>{title}</h4>
      <div className={styles.kpiValue}>{value}</div>
      {secondaryValue ? (
        <div className={styles.kpiSecondary}>
          {secondaryLabel ? <span className={styles.kpiSecondaryLabel}>{secondaryLabel}</span> : null}
          <span>{secondaryValue}</span>
        </div>
      ) : null}
      {hasDelta ? (
        <div className={styles.kpiDelta}>
          <DeltaBadge value={kpi.deltaPercent} direction={kpi.deltaDirection} />
          {deltaContextLabel ? <span className={styles.deltaContext}>{deltaContextLabel}</span> : null}
        </div>
      ) : null}
    </article>
  );
};
