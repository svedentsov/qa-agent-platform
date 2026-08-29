import React from 'react';
import { PageState } from '../../../../../components';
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
    return <PageState kind="loading" title="Загружаем KPI…" variant="compact" />;
  }

  if (errorMessage) {
    return <PageState kind="error" title="Не удалось загрузить KPI" description={errorMessage} onRetry={onRetry} variant="compact" />;
  }

  if (kpis.length === 0) {
    return <PageState kind="empty" title="Нет KPI за выбранный период" description="Измените период или фильтры. Нулевые показатели будут показаны как 0." variant="compact" />;
  }

  return (
    <section className={styles.kpiGrid}>
      {kpis.map((kpi) => (
        <KpiCard key={kpi.key} kpi={kpi} deltaContextLabel={deltaContextLabel} />
      ))}
    </section>
  );
};
