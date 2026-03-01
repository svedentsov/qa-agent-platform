import React from 'react';
import { Sparkles, AlertCircle, CheckCircle, Lightbulb, XCircle } from 'lucide-react';
import { Button } from './shared';
import { AIReviewResult } from '../api/testCaseApi';
import sharedStyles from '../pages/styles/shared.module.css';
import styles from './AIReviewPanel.module.css';

interface AIReviewPanelProps {
  result: AIReviewResult | null;
  isLoading: boolean;
  onReview: () => void;
  onApplyFix?: (suggestion: string) => void;
}

const getScoreColor = (score: number): string => {
  if (score >= 90) return styles.excellent;
  if (score >= 70) return styles.good;
  if (score >= 50) return styles.needsWork;
  return styles.poor;
};

const getScoreLabel = (category: string): string => {
  switch (category) {
    case 'EXCELLENT': return 'Отлично';
    case 'GOOD': return 'Хорошо';
    case 'NEEDS_WORK': return 'Требует доработки';
    case 'POOR': return 'Низкое качество';
    default: return category;
  }
};

const getSeverityIcon = (severity: string) => {
  switch (severity) {
    case 'CRITICAL': return <XCircle size={16} className={styles.critical} />;
    case 'HIGH': return <AlertCircle size={16} className={styles.high} />;
    case 'MEDIUM': return <AlertCircle size={16} className={styles.medium} />;
    case 'LOW': return <AlertCircle size={16} className={styles.low} />;
    default: return <AlertCircle size={16} />;
  }
};

const getSeverityLabel = (severity: string): string => {
  switch (severity) {
    case 'CRITICAL': return 'Критично';
    case 'HIGH': return 'Высокая';
    case 'MEDIUM': return 'Средняя';
    case 'LOW': return 'Низкая';
    default: return severity;
  }
};

export const AIReviewPanel: React.FC<AIReviewPanelProps> = ({
  result,
  isLoading,
  onReview,
  onApplyFix
}) => {
  if (isLoading) {
    return (
      <div className={`${sharedStyles['info-card']} ${styles.panel}`}>
        <div className={styles.loading}>
          <Sparkles className={styles.spinning} size={24} />
          <span>AI анализирует тест-кейс...</span>
        </div>
      </div>
    );
  }

  if (!result) {
    return (
      <div className={`${sharedStyles['info-card']} ${styles.panel}`}>
        <h4 className={styles.title}>
          <Sparkles size={20} />
          AI-ревью
        </h4>
        <p className={styles.description}>
          Получите экспертную оценку качества тест-кейса от AI
        </p>
        <Button onClick={onReview} icon={<Sparkles size={16} />}>
          Запустить ревью
        </Button>
      </div>
    );
  }

  const scoreClass = getScoreColor(result.overallScore);

  return (
    <div className={`${sharedStyles['info-card']} ${styles.panel}`}>
      <div className={styles.header}>
        <h4 className={styles.title}>
          <Sparkles size={20} />
          AI-ревью
        </h4>
        <Button
          variant="ghost"
          size="small"
          onClick={onReview}
          loading={isLoading}
          icon={<Sparkles size={14} />}
        >
          Обновить
        </Button>
      </div>

      {/* Score Section */}
      <div className={`${styles.scoreSection} ${scoreClass}`}>
        <div className={styles.scoreValue}>{result.overallScore}</div>
        <div className={styles.scoreInfo}>
          <div className={styles.scoreLabel}>{getScoreLabel(result.category)}</div>
          <div className={styles.scoreMax}>из 100</div>
        </div>
      </div>

      {/* Summary */}
      <div className={styles.summary}>{result.summary}</div>

      {/* Positives */}
      {result.positives.length > 0 && (
        <div className={styles.section}>
          <h5 className={styles.sectionTitle}>
            <CheckCircle size={16} className={styles.success} />
            Положительные моменты
          </h5>
          <ul className={styles.list}>
            {result.positives.map((positive, idx) => (
              <li key={idx} className={styles.positiveItem}>{positive}</li>
            ))}
          </ul>
        </div>
      )}

      {/* Issues */}
      {result.issues.length > 0 && (
        <div className={styles.section}>
          <h5 className={styles.sectionTitle}>
            <AlertCircle size={16} className={styles.warning} />
            Найденные проблемы ({result.issues.length})
          </h5>
          <div className={styles.issuesList}>
            {result.issues.map((issue, idx) => (
              <div key={idx} className={styles.issueCard}>
                <div className={styles.issueHeader}>
                  {getSeverityIcon(issue.severity)}
                  <span className={styles.issueSeverity}>{getSeverityLabel(issue.severity)}</span>
                  <span className={styles.issueLocation}>{issue.location}</span>
                </div>
                <div className={styles.issueDescription}>{issue.description}</div>
              </div>
            ))}
          </div>
        </div>
      )}

      {/* Suggestions */}
      {result.suggestions.length > 0 && (
        <div className={styles.section}>
          <h5 className={styles.sectionTitle}>
            <Lightbulb size={16} className={styles.info} />
            Рекомендации
          </h5>
          <ul className={styles.list}>
            {result.suggestions.map((suggestion, idx) => (
              <li key={idx} className={styles.suggestionItem}>
                {suggestion}
                {onApplyFix && (
                  <Button
                    variant="ghost"
                    size="small"
                    onClick={() => onApplyFix(suggestion)}
                    className={styles.applyBtn}
                  >
                    Применить
                  </Button>
                )}
              </li>
            ))}
          </ul>
        </div>
      )}
    </div>
  );
};

export default AIReviewPanel;
