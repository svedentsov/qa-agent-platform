import React from 'react';
import { ArrowUpCircle } from 'lucide-react';
import { EfficiencyIndexDto } from '../../types';
import { ProgressBar } from '../atoms/ProgressBar';
import { Panel } from '../molecules/Panel';
import styles from '../../styles/ObservabilityDashboard.module.css';
import { Button } from '../../../../../components';
import { cspClassName } from '../../../../../security/cspDynamicStyles';

interface EfficiencyIndexCardProps {
  efficiencyIndex?: EfficiencyIndexDto | null;
  isLoading?: boolean;
  errorMessage?: string | null;
  onRetry?: () => void;
}

const resolveVerdictClass = (value: string): string => {
  const lower = value.toLowerCase();
  if (lower.includes('excellent') || lower.includes('good') || lower.includes('хорош')) {
    return styles.verdictGood;
  }
  if (lower.includes('risk') || lower.includes('warning') || lower.includes('сред')) {
    return styles.verdictWarning;
  }
  return styles.verdictDanger;
};

const VERDICT_LABELS: Record<string, string> = {
  excellent: 'Отлично',
  good: 'Хорошо',
  warning: 'Требует внимания',
  risk: 'Есть риск',
  critical: 'Критично',
};

const formatVerdictLabel = (value: string): string => VERDICT_LABELS[value.toLowerCase()] ?? value;

export const EfficiencyIndexCard: React.FC<EfficiencyIndexCardProps> = ({
  efficiencyIndex,
  isLoading = false,
  errorMessage,
  onRetry,
}) => {
  if (isLoading) {
    return (
      <Panel title="Итоговый индекс эффективности">
        <div className={styles.loadingState}>Загрузка индекса...</div>
      </Panel>
    );
  }

  if (errorMessage) {
    return (
      <Panel title="Итоговый индекс эффективности">
        <div className={styles.errorState}>
          <div>Ошибка загрузки индекса: {errorMessage}</div>
          {onRetry && (
            <Button type="button" className={styles.secondaryButton} onClick={onRetry}>
              Повторить
            </Button>
          )}
        </div>
      </Panel>
    );
  }

  if (!efficiencyIndex) {
    return (
      <Panel title="Итоговый индекс эффективности">
        <div className={styles.emptyState}>Индекс появится после получения данных.</div>
      </Panel>
    );
  }

  return (
    <Panel title="Итоговый индекс эффективности">
      <div className={styles.efficiencyCard}>
        <div className={styles.scoreRing} role="img" aria-label={`Индекс эффективности ${efficiencyIndex.totalScore} из 100`}>
          <svg viewBox="0 0 120 120" className={styles.scoreRingSvg}>
            <circle cx="60" cy="60" r="50" className={styles.scoreRingBg} />
            <circle
              cx="60"
              cy="60"
              r="50"
              className={cspClassName(
                { strokeDashoffset: `${314 - (314 * efficiencyIndex.totalScore) / 100}` },
                styles.scoreRingValue,
              )}
            />
          </svg>
          <div className={styles.scoreRingText}>
            <strong>{efficiencyIndex.totalScore}</strong>
            <span>/100</span>
          </div>
        </div>
        <div className={`${styles.verdict} ${resolveVerdictClass(efficiencyIndex.verdict)}`}>
          <ArrowUpCircle size={14} />
          {formatVerdictLabel(efficiencyIndex.verdict)}
        </div>
        <div className={styles.metricScale}>
          <div className={styles.metricScaleRow}>
            <span>Стоимость</span>
            <span>{efficiencyIndex.costScore}/100</span>
          </div>
          <ProgressBar percent={efficiencyIndex.costScore} tone={efficiencyIndex.costScore >= 80 ? 'success' : 'warning'} />

          <div className={styles.metricScaleRow}>
            <span>Производительность</span>
            <span>{efficiencyIndex.performanceScore}/100</span>
          </div>
          <ProgressBar
            percent={efficiencyIndex.performanceScore}
            tone={efficiencyIndex.performanceScore >= 80 ? 'success' : 'warning'}
          />

          <div className={styles.metricScaleRow}>
            <span>Надежность</span>
            <span>{efficiencyIndex.reliabilityScore}/100</span>
          </div>
          <ProgressBar
            percent={efficiencyIndex.reliabilityScore}
            tone={efficiencyIndex.reliabilityScore >= 80 ? 'success' : 'warning'}
          />
        </div>
      </div>
    </Panel>
  );
};
