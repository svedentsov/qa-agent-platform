import React from 'react';
import { ExternalLink, GitMerge, Archive, Link, Eye, Check, AlertTriangle } from 'lucide-react';
import {
  DuplicatePair,
  SimilarityCategoryType,
  SimilarityCategoryLabels,
  SimilarityCategoryColors,
  DuplicateActionTypeType,
  DuplicateActionTypeLabels
} from '../types';
import styles from './DuplicatePairCard.module.css';

interface DuplicatePairCardProps {
  pair: DuplicatePair;
  onApplyAction?: (pair: DuplicatePair, action: DuplicateActionTypeType) => void;
  onViewTestCase?: (id: string) => void;
}

const actionIcons: Record<DuplicateActionTypeType, React.ReactNode> = {
  MERGE: <GitMerge size={14} />,
  DEPRECATE: <Archive size={14} />,
  KEEP_BOTH: <Check size={14} />,
  LINK_AS_RELATED: <Link size={14} />,
  NEEDS_REVIEW: <Eye size={14} />
};

const getCategoryBadgeClass = (category: SimilarityCategoryType): string => {
  switch (category) {
    case 'EXACT_DUPLICATE':
      return styles.categoryCritical;
    case 'SEMANTIC_DUPLICATE':
      return styles.categoryHigh;
    case 'HIGHLY_SIMILAR':
      return styles.categoryMedium;
    case 'SIMILAR':
      return styles.categoryLow;
    case 'RELATED':
      return styles.categoryInfo;
    default:
      return '';
  }
};

export const DuplicatePairCard: React.FC<DuplicatePairCardProps> = ({
  pair,
  onApplyAction,
  onViewTestCase
}) => {
  const similarityPercent = Math.round(pair.similarityScore * 100);

  return (
    <div className={styles.card}>
      <div className={styles.header}>
        <span 
          className={`${styles.categoryBadge} ${getCategoryBadgeClass(pair.category)}`}
          style={{ borderColor: SimilarityCategoryColors[pair.category] }}
        >
          {SimilarityCategoryLabels[pair.category]}
        </span>
        <span className={styles.similarityScore}>
          {similarityPercent}% схожесть
        </span>
      </div>

      <div className={styles.testCasesContainer}>
        <div className={styles.testCaseBox}>
          <div className={styles.testCaseHeader}>
            <span className={styles.testCaseLabel}>Тест-кейс A</span>
            <button
              className={styles.viewButton}
              onClick={() => onViewTestCase?.(pair.testCaseAId)}
              title="Открыть тест-кейс"
            >
              <ExternalLink size={14} />
            </button>
          </div>
          <h4 className={styles.testCaseTitle} title={pair.testCaseATitle}>
            {pair.testCaseATitle}
          </h4>
          <span className={styles.testCaseId}>ID: {pair.testCaseAId?.substring(0, 8) || 'N/A'}...</span>
        </div>

        <div className={styles.divider}>
          <span className={styles.dividerIcon}>⇄</span>
        </div>

        <div className={styles.testCaseBox}>
          <div className={styles.testCaseHeader}>
            <span className={styles.testCaseLabel}>Тест-кейс B</span>
            <button
              className={styles.viewButton}
              onClick={() => onViewTestCase?.(pair.testCaseBId)}
              title="Открыть тест-кейс"
            >
              <ExternalLink size={14} />
            </button>
          </div>
          <h4 className={styles.testCaseTitle} title={pair.testCaseBTitle}>
            {pair.testCaseBTitle}
          </h4>
          <span className={styles.testCaseId}>ID: {pair.testCaseBId?.substring(0, 8) || 'N/A'}...</span>
        </div>
      </div>

      {pair.matchReasons.length > 0 && (
        <div className={styles.reasonsSection}>
          <h5 className={styles.sectionTitle}>Причины совпадения:</h5>
          <ul className={styles.reasonsList}>
            {pair.matchReasons.map((reason, index) => (
              <li key={index} className={styles.reasonItem}>
                <Check size={12} className={styles.reasonIcon} />
                {reason}
              </li>
            ))}
          </ul>
        </div>
      )}

      {pair.differences.length > 0 && (
        <div className={styles.differencesSection}>
          <h5 className={styles.sectionTitle}>Различия:</h5>
          <ul className={styles.differencesList}>
            {pair.differences.slice(0, 2).map((diff, index) => (
              <li key={index} className={styles.diffItem}>
                <AlertTriangle size={12} className={styles.diffIcon} />
                {diff}
              </li>
            ))}
          </ul>
        </div>
      )}

      {pair.recommendedAction && (
        <div className={styles.recommendationSection}>
          <div className={styles.recommendationHeader}>
            <span className={styles.recommendationLabel}>Рекомендация:</span>
            <span className={styles.recommendationAction}>
              {actionIcons[pair.recommendedAction.action]}
              {DuplicateActionTypeLabels[pair.recommendedAction.action]}
            </span>
          </div>
          <p className={styles.recommendationReason}>{pair.recommendedAction.reasoning}</p>
          <div className={styles.confidenceBar}>
            <div 
              className={styles.confidenceFill}
              style={{ width: `${pair.recommendedAction.confidence * 100}%` }}
            />
            <span className={styles.confidenceText}>
              Уверенность: {Math.round(pair.recommendedAction.confidence * 100)}%
            </span>
          </div>
        </div>
      )}

      <div className={styles.actions}>
        <button
          className={styles.actionButton}
          onClick={() => onApplyAction?.(pair, 'MERGE')}
          title="Объединить тест-кейсы"
        >
          <GitMerge size={14} />
          Объединить
        </button>
        <button
          className={`${styles.actionButton} ${styles.secondary}`}
          onClick={() => onApplyAction?.(pair, 'DEPRECATE')}
          title="Пометить один как устаревший"
        >
          <Archive size={14} />
          Устареть
        </button>
        <button
          className={`${styles.actionButton} ${styles.secondary}`}
          onClick={() => onApplyAction?.(pair, 'KEEP_BOTH')}
          title="Оставить оба тест-кейса"
        >
          <Check size={14} />
          Оставить
        </button>
        <button
          className={`${styles.actionButton} ${styles.secondary}`}
          onClick={() => onApplyAction?.(pair, 'LINK_AS_RELATED')}
          title="Связать как связанные"
        >
          <Link size={14} />
          Связать
        </button>
      </div>
    </div>
  );
};