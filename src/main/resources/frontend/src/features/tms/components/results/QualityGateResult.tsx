import React from 'react';
import {
  FiCheckCircle, FiXCircle, FiAlertTriangle, FiShield,
  FiArrowRight, FiCheck, FiX
} from 'react-icons/fi';
import styles from './QualityGateResult.module.css';

export interface CriterionResult {
  criterion: string;
  target: number;
  actual: number;
  passed: boolean;
  weight: number;
  notes: string;
}

export interface Risk {
  area: string;
  severity: 'LOW' | 'MEDIUM' | 'HIGH' | 'CRITICAL';
  description: string;
  mitigation: string;
}

export interface RiskAssessment {
  overallRisk: 'LOW' | 'MEDIUM' | 'HIGH' | 'CRITICAL';
  risks: Risk[];
}

export interface Recommendation {
  priority: 'HIGH' | 'MEDIUM' | 'LOW';
  recommendation: string;
  impact: string;
}

export interface SignOff {
  ready: boolean;
  confidence: number;
  nextSteps: string[];
}

export interface QualityGateData {
  passed: boolean;
  overallScore: number;
  decision: 'GO' | 'NO_GO' | 'CONDITIONAL_GO';
  criteriaResults: CriterionResult[];
  riskAssessment: RiskAssessment;
  recommendations: Recommendation[];
  blockers: string[];
  criticalIssuesCount: number;
  conditionsForGo: string[];
  signOff: SignOff;
}

interface QualityGateResultProps {
  data: QualityGateData;
  onApprove?: () => void;
  onReject?: () => void;
  onViewDetails?: (criterion: string) => void;
}

const getDecisionClass = (decision: string): string => {
  switch (decision) {
    case 'GO': return styles.go;
    case 'NO_GO': return styles.noGo;
    case 'CONDITIONAL_GO': return styles.conditionalGo;
    default: return '';
  }
};

const getDecisionIcon = (decision: string) => {
  switch (decision) {
    case 'GO': return <FiCheckCircle />;
    case 'NO_GO': return <FiXCircle />;
    case 'CONDITIONAL_GO': return <FiAlertTriangle />;
    default: return null;
  }
};

const getDecisionLabel = (decision: string): string => {
  switch (decision) {
    case 'GO': return 'GO — Релиз готов';
    case 'NO_GO': return 'NO GO — Релиз не готов';
    case 'CONDITIONAL_GO': return 'CONDITIONAL GO — Требуются условия';
    default: return decision;
  }
};

const getSeverityClass = (severity: string): string => {
  switch (severity) {
    case 'CRITICAL': return styles.critical;
    case 'HIGH': return styles.high;
    case 'MEDIUM': return styles.medium;
    case 'LOW': return styles.low;
    default: return '';
  }
};

const getSeverityLabel = (severity: string): string => {
  switch (severity) {
    case 'CRITICAL': return 'Критический';
    case 'HIGH': return 'Высокий';
    case 'MEDIUM': return 'Средний';
    case 'LOW': return 'Низкий';
    default: return severity;
  }
};

const getPriorityClass = (priority: string): string => {
  switch (priority) {
    case 'HIGH': return styles.highPriority;
    case 'MEDIUM': return styles.mediumPriority;
    case 'LOW': return styles.lowPriority;
    default: return '';
  }
};

export const QualityGateResult: React.FC<QualityGateResultProps> = ({
  data,
  onApprove,
  onReject,
  onViewDetails
}) => {
  const getScoreColor = (score: number): string => {
    if (score >= 80) return styles.excellent;
    if (score >= 60) return styles.good;
    if (score >= 40) return styles.moderate;
    return styles.poor;
  };

  const passedCount = data.criteriaResults.filter(c => c.passed).length;
  const totalCount = data.criteriaResults.length;

  return (
    <div className={styles.container}>
      {/* Decision Header */}
      <div className={`${styles.decisionHeader} ${getDecisionClass(data.decision)}`}>
        <div className={styles.decisionIcon}>
          {getDecisionIcon(data.decision)}
        </div>
        <div className={styles.decisionContent}>
          <h3 className={styles.decisionTitle}>{getDecisionLabel(data.decision)}</h3>
          <div className={styles.decisionStats}>
            <span className={styles.score}>
              Оценка: <strong>{data.overallScore}/100</strong>
            </span>
            <span className={styles.passedCount}>
              Критерии: {passedCount}/{totalCount} пройдено
            </span>
          </div>
        </div>
        <div className={`${styles.statusBadge} ${getDecisionClass(data.decision)}`}>
          {data.passed ? <FiCheck /> : <FiX />}
          {data.passed ? 'PASSED' : 'FAILED'}
        </div>
      </div>

      {/* Blockers */}
      {data.blockers.length > 0 && (
        <div className={styles.blockers}>
          <h4 className={styles.blockersTitle}>
            <FiXCircle className={styles.blockerIcon} />
            Блокеры ({data.blockers.length})
          </h4>
          <ul className={styles.blockersList}>
            {data.blockers.map((blocker, index) => (
              <li key={index} className={styles.blockerItem}>
                {blocker}
              </li>
            ))}
          </ul>
        </div>
      )}

      {/* Criteria Results */}
      <div className={styles.section}>
        <h4 className={styles.sectionTitle}>Результаты критериев</h4>
        <div className={styles.criteriaList}>
          {data.criteriaResults.map((criterion, index) => (
            <div 
              key={index} 
              className={`${styles.criterionCard} ${criterion.passed ? styles.passed : styles.failed}`}
            >
              <div className={styles.criterionHeader}>
                <span className={styles.criterionName}>{criterion.criterion}</span>
                <span className={`${styles.passedBadge} ${criterion.passed ? styles.passed : styles.failed}`}>
                  {criterion.passed ? <FiCheck /> : <FiX />}
                  {criterion.passed ? 'Пройден' : 'Не пройден'}
                </span>
              </div>
              <div className={styles.criterionValues}>
                <div className={styles.valueItem}>
                  <span className={styles.valueLabel}>Цель:</span>
                  <span className={styles.valueNumber}>{criterion.target}</span>
                </div>
                <FiArrowRight className={styles.arrow} />
                <div className={styles.valueItem}>
                  <span className={styles.valueLabel}>Факт:</span>
                  <span className={`${styles.valueNumber} ${getScoreColor(criterion.actual)}`}>
                    {criterion.actual}
                  </span>
                </div>
                <div className={styles.weightBadge}>
                  Вес: {criterion.weight}
                </div>
              </div>
              {criterion.notes && (
                <div className={styles.criterionNotes}>{criterion.notes}</div>
              )}
            </div>
          ))}
        </div>
      </div>

      {/* Risk Assessment */}
      <div className={styles.section}>
        <h4 className={styles.sectionTitle}>
          <FiShield /> Оценка рисков
        </h4>
        <div className={`${styles.riskOverview} ${getSeverityClass(data.riskAssessment.overallRisk)}`}>
          <span className={styles.riskLabel}>Общий уровень риска:</span>
          <span className={styles.riskValue}>
            {getSeverityLabel(data.riskAssessment.overallRisk)}
          </span>
        </div>
        {data.riskAssessment.risks.length > 0 && (
          <div className={styles.risksList}>
            {data.riskAssessment.risks.map((risk, index) => (
              <div key={index} className={`${styles.riskCard} ${getSeverityClass(risk.severity)}`}>
                <div className={styles.riskHeader}>
                  <span className={styles.riskArea}>{risk.area}</span>
                  <span className={`${styles.severityBadge} ${getSeverityClass(risk.severity)}`}>
                    {getSeverityLabel(risk.severity)}
                  </span>
                </div>
                <div className={styles.riskContent}>
                  <div className={styles.riskDescription}>{risk.description}</div>
                  <div className={styles.riskMitigation}>
                    <strong>Митигация:</strong> {risk.mitigation}
                  </div>
                </div>
              </div>
            ))}
          </div>
        )}
      </div>

      {/* Conditions for GO */}
      {data.decision === 'CONDITIONAL_GO' && data.conditionsForGo.length > 0 && (
        <div className={styles.section}>
          <h4 className={styles.sectionTitle}>
            <FiAlertTriangle /> Условия для GO
          </h4>
          <ul className={styles.conditionsList}>
            {data.conditionsForGo.map((condition, index) => (
              <li key={index} className={styles.conditionItem}>
                <FiArrowRight /> {condition}
              </li>
            ))}
          </ul>
        </div>
      )}

      {/* Recommendations */}
      {data.recommendations.length > 0 && (
        <div className={styles.section}>
          <h4 className={styles.sectionTitle}>Рекомендации</h4>
          <div className={styles.recommendationsList}>
            {data.recommendations.map((rec, index) => (
              <div key={index} className={`${styles.recommendationCard} ${getPriorityClass(rec.priority)}`}>
                <div className={styles.recommendationPriority}>
                  {rec.priority}
                </div>
                <div className={styles.recommendationContent}>
                  <div className={styles.recommendationText}>{rec.recommendation}</div>
                  <div className={styles.recommendationImpact}>
                    <strong>Влияние:</strong> {rec.impact}
                  </div>
                </div>
              </div>
            ))}
          </div>
        </div>
      )}

      {/* Sign Off */}
      <div className={styles.signOff}>
        <div className={styles.signOffHeader}>
          <h4 className={styles.signOffTitle}>Готовность к релизу</h4>
          <div className={styles.confidenceBar}>
            <div 
              className={`${styles.confidenceFill} ${getScoreColor(data.signOff.confidence)}`}
              style={{ width: `${data.signOff.confidence}%` }}
            />
            <span className={styles.confidenceValue}>{data.signOff.confidence}%</span>
          </div>
        </div>
        {data.signOff.nextSteps.length > 0 && (
          <div className={styles.nextSteps}>
            <strong>Следующие шаги:</strong>
            <ul>
              {data.signOff.nextSteps.map((step, index) => (
                <li key={index}>{step}</li>
              ))}
            </ul>
          </div>
        )}
        {onApprove && onReject && (
          <div className={styles.signOffActions}>
            <button 
              className={`${styles.actionButton} ${styles.rejectButton}`}
              onClick={onReject}
            >
              <FiX /> Отклонить
            </button>
            <button 
              className={`${styles.actionButton} ${styles.approveButton}`}
              onClick={onApprove}
              disabled={!data.signOff.ready}
            >
              <FiCheck /> Утвердить
            </button>
          </div>
        )}
      </div>
    </div>
  );
};

export default QualityGateResult;