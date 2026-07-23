import React from 'react';
import { AlertTriangle } from 'lucide-react';
import { CostAnomalyDto } from '../../types';
import { formatCurrency, formatPercent } from '../../utils/formatters';
import { Panel } from '../molecules/Panel';
import styles from '../../styles/ObservabilityDashboard.module.css';
import { Button } from '@fluentui/react-components';

interface CostAnomaliesCardProps {
  anomalies: CostAnomalyDto[];
  isLoading?: boolean;
  errorMessage?: string | null;
  onRetry?: () => void;
  onDrillDown?: (anomaly: CostAnomalyDto) => void;
}

const SEVERITY_LABELS: Record<string, string> = {
  low: 'Низкая',
  medium: 'Средняя',
  high: 'Высокая',
  critical: 'Критичная',
};

const formatSeverityLabel = (value: string): string => SEVERITY_LABELS[value.toLowerCase()] ?? value;

export const CostAnomaliesCard: React.FC<CostAnomaliesCardProps> = ({
  anomalies,
  isLoading = false,
  errorMessage,
  onRetry,
  onDrillDown,
}) => {
  const [showAllAnomalies, setShowAllAnomalies] = React.useState(false);
  const visibleAnomalies = showAllAnomalies ? anomalies : anomalies.slice(0, 3);

  if (isLoading) {
    return (
      <Panel title="Аномалии стоимости">
        <div className={styles.loadingState}>Загрузка аномалий...</div>
      </Panel>
    );
  }

  if (errorMessage) {
    return (
      <Panel title="Аномалии стоимости">
        <div className={styles.errorState}>
          <div>Ошибка загрузки аномалий: {errorMessage}</div>
          {onRetry && (
            <Button type="button" className={styles.secondaryButton} onClick={onRetry}>
              Повторить
            </Button>
          )}
        </div>
      </Panel>
    );
  }

  return (
    <Panel
      title="Аномалии стоимости"
      action={
        <Button
          type="button"
          className={styles.linkButton}
          aria-label={showAllAnomalies ? 'Свернуть аномалии стоимости' : 'Смотреть все аномалии стоимости'}
          onClick={() => setShowAllAnomalies((prev) => !prev)}
        >
          {showAllAnomalies ? 'Свернуть' : `Смотреть все (${anomalies.length})`}
        </Button>
      }
    >
      <ul className={styles.insightList}>
        {anomalies.length === 0 && <li className={styles.emptyHint}>Аномалии за выбранный период не обнаружены.</li>}
        {visibleAnomalies.map((anomaly) => (
          <li key={`${anomaly.title}-${anomaly.metricName}`} className={styles.insightItem}>
            <Button
              type="button"
              className={styles.insightButton}
              onClick={() => onDrillDown?.(anomaly)}
              aria-label={`Показать запуски по аномалии: ${anomaly.title}`}
            >
              <AlertTriangle size={16} className={styles.iconWarning} />
              <div>
                <div className={styles.insightTitle}>{anomaly.title}</div>
                <div className={styles.insightMeta}>
                  {anomaly.metricName} {anomaly.deviationPercent ? formatPercent(anomaly.deviationPercent) : ''}
                </div>
                <div className={styles.insightValueRow}>
                  <span className={styles.severityChip}>{formatSeverityLabel(anomaly.severity)}</span>
                  <strong>{anomaly.currentValue ? formatCurrency(anomaly.currentValue) : '—'}</strong>
                </div>
              </div>
            </Button>
          </li>
        ))}
      </ul>
    </Panel>
  );
};
