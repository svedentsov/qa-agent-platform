import React from 'react';
import { AppPageState } from '../../../../../components/fluent/AppPageState';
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
    return <AppPageState kind="loading" title="Загружаем KPI…" />;
  }

  if (errorMessage) {
    return <AppPageState kind="error" title="Не удалось загрузить KPI" description={errorMessage} actionLabel={onRetry ? 'Повторить' : undefined} onAction={onRetry} />;
  }

  if (kpis.length === 0) {
    return <AppPageState kind="empty" title="Нет KPI за выбранный период" description="Измените период или фильтры. Нулевые показатели будут показаны как 0." />;
  }

  return (
    <section className={styles.kpiGrid}>
      {kpis.map((kpi) => (
        <KpiCard key={kpi.key} kpi={kpi} deltaContextLabel={deltaContextLabel} />
      ))}
    </section>
  );
};
