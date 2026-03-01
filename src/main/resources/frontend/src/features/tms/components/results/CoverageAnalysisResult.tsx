import React from 'react';
import {
  FiTarget, FiAlertTriangle, FiCheckCircle, FiTrendingUp,
  FiLayers, FiArrowRight
} from 'react-icons/fi';
import styles from './CoverageAnalysisResult.module.css';

export interface CoverageGap {
  area: string;
  description: string;
  severity: 'HIGH' | 'MEDIUM' | 'LOW';
  suggestedTests: string[];
}

export interface RiskArea {
  area: string;
  riskLevel: 'HIGH' | 'MEDIUM' | 'LOW';
  reason: string;
  mitigation: string;
}

export interface PriorityAction {
  action: string;
  priority: 'HIGH' | 'MEDIUM' | 'LOW';
  effort: 'LOW' | 'MEDIUM' | 'HIGH';
}

export interface CoverageAnalysisData {
  coveragePercentage: number;
  coverageByType: {
    positive: number;
    negative: number;
    edgeCase: number;
  };
  coverageGaps: CoverageGap[];
  riskAreas: RiskArea[];
  recommendations: string[];
  priorityActions: PriorityAction[];
}

interface CoverageAnalysisResultProps {
  data: CoverageAnalysisData;
  onCreateTest?: (gap: CoverageGap) => void;
  onViewArea?: (area: string) => void;
}

const getSeverityClass = (severity: string): string => {
  switch (severity) {
    case 'HIGH': return styles.high;
    case 'MEDIUM': return styles.medium;
    case 'LOW': return styles.low;
    default: return '';
  }
};

const getSeverityIcon = (severity: string) => {
  switch (severity) {
    case 'HIGH': return <FiAlertTriangle className={`${styles.severityIcon} ${styles.high}`} />;
    case 'MEDIUM': return <FiAlertTriangle className={`${styles.severityIcon} ${styles.medium}`} />;
    case 'LOW': return <FiAlertTriangle className={`${styles.severityIcon} ${styles.low}`} />;
    default: return null;
  }
};

const getSeverityLabel = (severity: string): string => {
  switch (severity) {
    case 'HIGH': return 'Высокая';
    case 'MEDIUM': return 'Средняя';
    case 'LOW': return 'Низкая';
    default: return severity;
  }
};

const getEffortLabel = (effort: string): string => {
  switch (effort) {
    case 'LOW': return 'Низкие усилия';
    case 'MEDIUM': return 'Средние усилия';
    case 'HIGH': return 'Высокие усилия';
    default: return effort;
  }
};

export const CoverageAnalysisResult: React.FC<CoverageAnalysisResultProps> = ({
  data,
  onCreateTest,
  onViewArea
}) => {
  const getCoverageColor = (percentage: number): string => {
    if (percentage >= 80) return styles.excellent;
    if (percentage >= 60) return styles.good;
    if (percentage >= 40) return styles.moderate;
    return styles.poor;
  };

  return (
    <div className={styles.container}>
      {/* Header with overall coverage */}
      <div className={styles.header}>
        <div className={styles.coverageCircle}>
          <svg viewBox="0 0 36 36" className={styles.circleChart}>
            <path
              className={styles.circleBg}
              d="M18 2.0845
                a 15.9155 15.9155 0 0 1 0 31.831
                a 15.9155 15.9155 0 0 1 0 -31.831"
            />
            <path
              className={`${styles.circleFill} ${getCoverageColor(data.coveragePercentage)}`}
              strokeDasharray={`${data.coveragePercentage}, 100`}
              d="M18 2.0845
                a 15.9155 15.9155 0 0 1 0 31.831
                a 15.9155 15.9155 0 0 1 0 -31.831"
            />
          </svg>
          <div className={styles.coverageValue}>
            <span className={styles.coverageNumber}>{data.coveragePercentage}</span>
            <span className={styles.coveragePercent}>%</span>
          </div>
        </div>
        <div className={styles.headerInfo}>
          <h3 className={styles.title}>
            <FiTarget /> Анализ покрытия тестами
          </h3>
          <p className={styles.subtitle}>
            Общий процент покрытия тестами
          </p>
        </div>
      </div>

      {/* Coverage by type */}
      <div className={styles.typeCoverage}>
        <h4 className={styles.sectionTitle}>Покрытие по типам тестов</h4>
        <div className={styles.typeBars}>
          <div className={styles.typeBar}>
            <div className={styles.typeLabel}>
              <FiCheckCircle className={styles.positive} /> Позитивные
            </div>
            <div className={styles.barContainer}>
              <div 
                className={`${styles.bar} ${styles.positiveBar}`}
                style={{ width: `${data.coverageByType.positive}%` }}
              />
            </div>
            <span className={styles.typeValue}>{data.coverageByType.positive}%</span>
          </div>
          <div className={styles.typeBar}>
            <div className={styles.typeLabel}>
              <FiAlertTriangle className={styles.negative} /> Негативные
            </div>
            <div className={styles.barContainer}>
              <div 
                className={`${styles.bar} ${styles.negativeBar}`}
                style={{ width: `${data.coverageByType.negative}%` }}
              />
            </div>
            <span className={styles.typeValue}>{data.coverageByType.negative}%</span>
          </div>
          <div className={styles.typeBar}>
            <div className={styles.typeLabel}>
              <FiLayers className={styles.edgeCase} /> Граничные
            </div>
            <div className={styles.barContainer}>
              <div 
                className={`${styles.bar} ${styles.edgeCaseBar}`}
                style={{ width: `${data.coverageByType.edgeCase}%` }}
              />
            </div>
            <span className={styles.typeValue}>{data.coverageByType.edgeCase}%</span>
          </div>
        </div>
      </div>

      {/* Coverage Gaps */}
      {data.coverageGaps.length > 0 && (
        <div className={styles.section}>
          <h4 className={styles.sectionTitle}>
            <FiAlertTriangle /> Пробелы в покрытии ({data.coverageGaps.length})
          </h4>
          <div className={styles.gapsList}>
            {data.coverageGaps.map((gap, index) => (
              <div key={index} className={`${styles.gapCard} ${getSeverityClass(gap.severity)}`}>
                <div className={styles.gapHeader}>
                  {getSeverityIcon(gap.severity)}
                  <span className={styles.gapArea}>{gap.area}</span>
                  <span className={`${styles.severityBadge} ${getSeverityClass(gap.severity)}`}>
                    {getSeverityLabel(gap.severity)}
                  </span>
                </div>
                <p className={styles.gapDescription}>{gap.description}</p>
                {gap.suggestedTests.length > 0 && (
                  <div className={styles.suggestedTests}>
                    <span className={styles.suggestedLabel}>Предлагаемые тесты:</span>
                    <ul>
                      {gap.suggestedTests.map((test, i) => (
                        <li key={i}>{test}</li>
                      ))}
                    </ul>
                  </div>
                )}
                {onCreateTest && (
                  <button 
                    className={styles.actionButton}
                    onClick={() => onCreateTest(gap)}
                  >
                    Создать тест <FiArrowRight />
                  </button>
                )}
              </div>
            ))}
          </div>
        </div>
      )}

      {/* Risk Areas */}
      {data.riskAreas.length > 0 && (
        <div className={styles.section}>
          <h4 className={styles.sectionTitle}>
            <FiTrendingUp /> Зоны риска ({data.riskAreas.length})
          </h4>
          <div className={styles.risksList}>
            {data.riskAreas.map((risk, index) => (
              <div key={index} className={`${styles.riskCard} ${getSeverityClass(risk.riskLevel)}`}>
                <div className={styles.riskHeader}>
                  <span className={styles.riskArea}>{risk.area}</span>
                  <span className={`${styles.riskBadge} ${getSeverityClass(risk.riskLevel)}`}>
                    {getSeverityLabel(risk.riskLevel)} риск
                  </span>
                </div>
                <div className={styles.riskContent}>
                  <div className={styles.riskReason}>
                    <strong>Причина:</strong> {risk.reason}
                  </div>
                  <div className={styles.riskMitigation}>
                    <strong>Митигация:</strong> {risk.mitigation}
                  </div>
                </div>
                {onViewArea && (
                  <button 
                    className={styles.linkButton}
                    onClick={() => onViewArea(risk.area)}
                  >
                    Подробнее
                  </button>
                )}
              </div>
            ))}
          </div>
        </div>
      )}

      {/* Priority Actions */}
      {data.priorityActions.length > 0 && (
        <div className={styles.section}>
          <h4 className={styles.sectionTitle}>
            Приоритетные действия
          </h4>
          <div className={styles.actionsList}>
            {data.priorityActions.map((action, index) => (
              <div key={index} className={styles.actionCard}>
                <div className={styles.actionPriority}>
                  <span className={`${styles.priorityBadge} ${getSeverityClass(action.priority)}`}>
                    {getSeverityLabel(action.priority)}
                  </span>
                  <span className={styles.effortBadge}>{getEffortLabel(action.effort)}</span>
                </div>
                <div className={styles.actionText}>{action.action}</div>
              </div>
            ))}
          </div>
        </div>
      )}

      {/* Recommendations */}
      {data.recommendations.length > 0 && (
        <div className={styles.section}>
          <h4 className={styles.sectionTitle}>Рекомендации</h4>
          <ul className={styles.recommendationsList}>
            {data.recommendations.map((rec, index) => (
              <li key={index} className={styles.recommendationItem}>
                {rec}
              </li>
            ))}
          </ul>
        </div>
      )}
    </div>
  );
};

export default CoverageAnalysisResult;