import React, { useState } from 'react';
import {
  FiClock, FiAlertTriangle, FiTrendingUp, FiTrendingDown,
  FiMinus, FiChevronDown, FiChevronRight, FiTool, FiZap
} from 'react-icons/fi';
import styles from './DebtAnalysisResult.module.css';

export interface DebtItem {
  testCaseId: string;
  issue: string;
  recommendation: string;
  effort: 'LOW' | 'MEDIUM' | 'HIGH';
}

export interface DebtCategory {
  category: string;
  score: number;
  description: string;
  items: DebtItem[];
}

export interface CriticalItem {
  testCaseId: string;
  title: string;
  issue: string;
  impact: 'HIGH' | 'MEDIUM' | 'LOW';
  recommendation: string;
}

export interface PriorityAction {
  action: string;
  priority: number;
  effort: 'LOW' | 'MEDIUM' | 'HIGH';
  impact: 'HIGH' | 'MEDIUM' | 'LOW';
}

export interface DebtAnalysisData {
  totalDebtScore: number;
  debtCategories: DebtCategory[];
  criticalItems: CriticalItem[];
  criticalItemsCount: number;
  estimatedEffortHours: number;
  priorityActions: PriorityAction[];
  recommendations: string[];
  debtTrend: 'INCREASING' | 'STABLE' | 'DECREASING';
}

interface DebtAnalysisResultProps {
  data: DebtAnalysisData;
  onViewTestCase?: (id: string) => void;
  onFixIssue?: (testCaseId: string, recommendation: string) => void;
}

const getEffortClass = (effort: string): string => {
  switch (effort) {
    case 'HIGH': return styles.highEffort;
    case 'MEDIUM': return styles.mediumEffort;
    case 'LOW': return styles.lowEffort;
    default: return '';
  }
};

const getEffortLabel = (effort: string): string => {
  switch (effort) {
    case 'HIGH': return 'Высокие усилия';
    case 'MEDIUM': return 'Средние усилия';
    case 'LOW': return 'Низкие усилия';
    default: return effort;
  }
};

const getImpactClass = (impact: string): string => {
  switch (impact) {
    case 'HIGH': return styles.highImpact;
    case 'MEDIUM': return styles.mediumImpact;
    case 'LOW': return styles.lowImpact;
    default: return '';
  }
};

const getImpactLabel = (impact: string): string => {
  switch (impact) {
    case 'HIGH': return 'Высокое влияние';
    case 'MEDIUM': return 'Среднее влияние';
    case 'LOW': return 'Низкое влияние';
    default: return impact;
  }
};

const getTrendIcon = (trend: string) => {
  switch (trend) {
    case 'INCREASING': return <FiTrendingUp className={styles.trendUp} />;
    case 'DECREASING': return <FiTrendingDown className={styles.trendDown} />;
    case 'STABLE': return <FiMinus className={styles.trendStable} />;
    default: return null;
  }
};

const getTrendLabel = (trend: string): string => {
  switch (trend) {
    case 'INCREASING': return 'Растёт';
    case 'DECREASING': return 'Снижается';
    case 'STABLE': return 'Стабилен';
    default: return trend;
  }
};

export const DebtAnalysisResult: React.FC<DebtAnalysisResultProps> = ({
  data,
  onViewTestCase,
  onFixIssue
}) => {
  const [expandedCategories, setExpandedCategories] = useState<Set<string>>(new Set());

  const toggleCategory = (category: string) => {
    setExpandedCategories(prev => {
      const next = new Set(prev);
      if (next.has(category)) {
        next.delete(category);
      } else {
        next.add(category);
      }
      return next;
    });
  };

  const getDebtScoreColor = (score: number): string => {
    if (score >= 70) return styles.critical;
    if (score >= 40) return styles.warning;
    return styles.good;
  };

  return (
    <div className={styles.container}>
      {/* Header Stats */}
      <div className={styles.header}>
        <div className={styles.scoreSection}>
          <div className={`${styles.scoreCircle} ${getDebtScoreColor(data.totalDebtScore)}`}>
            <span className={styles.scoreValue}>{data.totalDebtScore}</span>
          </div>
          <div className={styles.scoreInfo}>
            <h3 className={styles.title}>
              <FiClock /> Технический долг
            </h3>
            <div className={styles.trend}>
              {getTrendIcon(data.debtTrend)}
              <span>{getTrendLabel(data.debtTrend)}</span>
            </div>
          </div>
        </div>
        <div className={styles.statsGrid}>
          <div className={styles.statItem}>
            <span className={styles.statValue}>{data.criticalItemsCount}</span>
            <span className={styles.statLabel}>Критических</span>
          </div>
          <div className={styles.statItem}>
            <span className={styles.statValue}>{data.estimatedEffortHours}ч</span>
            <span className={styles.statLabel}>Оценка усилий</span>
          </div>
          <div className={styles.statItem}>
            <span className={styles.statValue}>{data.debtCategories.length}</span>
            <span className={styles.statLabel}>Категорий</span>
          </div>
        </div>
      </div>

      {/* Critical Items */}
      {data.criticalItems.length > 0 && (
        <div className={styles.section}>
          <h4 className={styles.sectionTitle}>
            <FiAlertTriangle className={styles.criticalIcon} />
            Критические элементы ({data.criticalItems.length})
          </h4>
          <div className={styles.criticalList}>
            {data.criticalItems.map((item, index) => (
              <div key={index} className={`${styles.criticalCard} ${getImpactClass(item.impact)}`}>
                <div className={styles.criticalHeader}>
                  <button
                    className={styles.criticalId}
                    onClick={() => onViewTestCase?.(item.testCaseId)}
                  >
                    {item.testCaseId.slice(0, 8)}
                  </button>
                  <span className={styles.criticalTitle}>{item.title}</span>
                  <span className={`${styles.impactBadge} ${getImpactClass(item.impact)}`}>
                    {getImpactLabel(item.impact)}
                  </span>
                </div>
                <div className={styles.criticalContent}>
                  <div className={styles.criticalIssue}>
                    <strong>Проблема:</strong> {item.issue}
                  </div>
                  <div className={styles.criticalRecommendation}>
                    <strong>Решение:</strong> {item.recommendation}
                  </div>
                </div>
                {onFixIssue && (
                  <button
                    className={styles.fixButton}
                    onClick={() => onFixIssue(item.testCaseId, item.recommendation)}
                  >
                    <FiTool /> Исправить
                  </button>
                )}
              </div>
            ))}
          </div>
        </div>
      )}

      {/* Debt Categories */}
      <div className={styles.section}>
        <h4 className={styles.sectionTitle}>
          <FiClock /> Категории долга
        </h4>
        <div className={styles.categoriesList}>
          {data.debtCategories.map((category) => {
            const isExpanded = expandedCategories.has(category.category);
            
            return (
              <div key={category.category} className={styles.categoryCard}>
                <div 
                  className={styles.categoryHeader}
                  onClick={() => toggleCategory(category.category)}
                >
                  <div className={styles.categoryInfo}>
                    <span className={styles.expandIcon}>
                      {isExpanded ? <FiChevronDown /> : <FiChevronRight />}
                    </span>
                    <span className={styles.categoryName}>{category.category}</span>
                    <span className={styles.categoryCount}>
                      {category.items.length} элементов
                    </span>
                  </div>
                  <div className={styles.categoryScore}>
                    <div className={styles.scoreBar}>
                      <div 
                        className={`${styles.scoreBarFill} ${getDebtScoreColor(category.score)}`}
                        style={{ width: `${category.score}%` }}
                      />
                    </div>
                    <span className={styles.scoreText}>{category.score}</span>
                  </div>
                </div>
                
                {isExpanded && (
                  <div className={styles.categoryContent}>
                    <p className={styles.categoryDescription}>{category.description}</p>
                    <div className={styles.itemsList}>
                      {category.items.map((item, index) => (
                        <div key={index} className={styles.itemCard}>
                          <div className={styles.itemHeader}>
                            <button
                              className={styles.itemId}
                              onClick={() => onViewTestCase?.(item.testCaseId)}
                            >
                              {item.testCaseId.slice(0, 8)}
                            </button>
                            <span className={`${styles.effortBadge} ${getEffortClass(item.effort)}`}>
                              {getEffortLabel(item.effort)}
                            </span>
                          </div>
                          <div className={styles.itemIssue}>{item.issue}</div>
                          <div className={styles.itemRecommendation}>
                            <FiZap /> {item.recommendation}
                          </div>
                        </div>
                      ))}
                    </div>
                  </div>
                )}
              </div>
            );
          })}
        </div>
      </div>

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
                  <span className={styles.priorityNumber}>#{action.priority}</span>
                  <span className={`${styles.effortBadge} ${getEffortClass(action.effort)}`}>
                    {getEffortLabel(action.effort)}
                  </span>
                  <span className={`${styles.impactBadge} ${getImpactClass(action.impact)}`}>
                    {getImpactLabel(action.impact)}
                  </span>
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
              <li key={index}>{rec}</li>
            ))}
          </ul>
        </div>
      )}
    </div>
  );
};

export default DebtAnalysisResult;