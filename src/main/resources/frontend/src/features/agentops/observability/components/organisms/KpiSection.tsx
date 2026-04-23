import React from 'react';
import { KpiCardDto } from '../../types';
import { KpiCard } from '../molecules/KpiCard';
import styles from '../../styles/ObservabilityDashboard.module.css';

interface KpiSectionProps {
  kpis: KpiCardDto[];
  deltaContextLabel?: string | null;
  isLoading?: boolean;
  errorMessage?: string | null;
  onRetry?: () => void;
}

export const KpiSection: React.FC<KpiSectionProps> = ({ kpis, deltaContextLabel, isLoading = false, errorMessage, onRetry }) => {
  if (isLoading) {
    return <div className={styles.loadingState}>Загрузка KPI...</div>;
  }

  if (errorMessage) {
    return (
      <div className={styles.errorState}>
        <div>Не удалось загрузить KPI: {errorMessage}</div>
        {onRetry && (
          <button type="button" className={styles.secondaryButton} onClick={onRetry}>
            Повторить
          </button>
        )}
      </div>
    );
  }

  if (kpis.length === 0) {
    return <div className={styles.emptyState}>Нет данных по KPI за выбранный период.</div>;
  }

  return (
    <section className={styles.kpiGrid}>
      {kpis.map((kpi) => (
        <KpiCard key={kpi.key} kpi={kpi} deltaContextLabel={deltaContextLabel} />
      ))}
    </section>
  );
};
