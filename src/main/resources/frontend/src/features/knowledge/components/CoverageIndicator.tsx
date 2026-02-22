import React from 'react';
import { useQuery } from '@tanstack/react-query';
import {
  CheckCircle,
  XCircle,
  AlertTriangle,
  Loader2,
  Brain,
  FileText
} from 'lucide-react';
import { getCoverageStats, PageCoverageMetrics } from '../api/knowledgeTraceabilityApi';
import styles from './CoverageIndicator.module.css';

interface CoverageIndicatorProps {
  knowledgePageId: string;
  compact?: boolean;
}

/**
 * Индикатор покрытия документа тестами
 * Отображается на странице документа
 */
export const CoverageIndicator: React.FC<CoverageIndicatorProps> = ({
  knowledgePageId,
  compact = false
}) => {
  const {
    data: metrics,
    isLoading,
    error
  } = useQuery<PageCoverageMetrics>({
    queryKey: ['coverage-stats', knowledgePageId],
    queryFn: () => getCoverageStats(knowledgePageId),
    enabled: !!knowledgePageId
  });

  if (isLoading) {
    return (
      <div className={styles.loading}>
        <Loader2 className="animate-spin" size={14} />
        {!compact && <span>Загрузка...</span>}
      </div>
    );
  }

  if (error || !metrics) {
    return null;
  }

  const coveragePercent = Math.round(metrics.coverageScore * 100);
  
  // Определяем цвет и иконку в зависимости от уровня покрытия
  const getLevelConfig = () => {
    switch (metrics.coverageLevel) {
      case 'HIGH':
        return {
          icon: <CheckCircle size={compact ? 14 : 18} />,
          className: styles.high,
          label: 'Высокое покрытие',
          color: '#22c55e'
        };
      case 'MEDIUM':
        return {
          icon: <AlertTriangle size={compact ? 14 : 18} />,
          className: styles.medium,
          label: 'Среднее покрытие',
          color: '#3b82f6'
        };
      case 'LOW':
        return {
          icon: <AlertTriangle size={compact ? 14 : 18} />,
          className: styles.low,
          label: 'Низкое покрытие',
          color: '#f59e0b'
        };
      case 'NONE':
      default:
        return {
          icon: <XCircle size={compact ? 14 : 18} />,
          className: styles.none,
          label: 'Нет покрытия',
          color: '#ef4444'
        };
    }
  };

  const config = getLevelConfig();

  if (compact) {
    return (
      <div className={`${styles.indicatorCompact} ${config.className}`} title={config.label}>
        {config.icon}
        <span className={styles.percentCompact}>{coveragePercent}%</span>
      </div>
    );
  }

  return (
    <div className={`${styles.indicator} ${config.className}`}>
      <div className={styles.header}>
        <div className={styles.iconWrapper}>
          {config.icon}
        </div>
        <div className={styles.titleWrapper}>
          <span className={styles.label}>{config.label}</span>
          <span className={styles.percent}>{coveragePercent}%</span>
        </div>
      </div>
      
      <div className={styles.progressBar}>
        <div
          className={styles.progressFill}
          style={{ width: `${coveragePercent}%`, backgroundColor: config.color }}
        />
      </div>

      <div className={styles.stats}>
        <div className={styles.stat}>
          <FileText size={12} />
          <span>{metrics.totalTestCases} тестов</span>
        </div>
        <div className={styles.stat}>
          <Brain size={12} />
          <span>{metrics.aiGeneratedTestCases} AI</span>
        </div>
        <div className={styles.stat}>
          <span className={styles.statMuted}>
            Уверенность: {Math.round(metrics.averageConfidence * 100)}%
          </span>
        </div>
      </div>
    </div>
  );
};

export default CoverageIndicator;