import React from 'react';
import { AlertTriangle, ArrowRight, CheckCircle2, GitBranch, Lightbulb } from 'lucide-react';
import {
  MetricRelationDetailsDto,
  MetricRelationRecommendationDto,
  MetricRelationRuleDto,
} from '../../types';
import {
  influenceTypeLabel,
  metricNameLabel,
  relationTypeLabel,
  riskLabel,
  severityLabel,
  translateMetricRelationText,
} from '../../metricRelationLabels';
import { formatScore } from '../../utils';
import { StatusPill } from '../atoms/StatusPill';
import { SectionPanel } from './SectionPanel';
import styles from '../../styles/AgentOpsGovernance.module.css';

interface MetricRelationDetailsPanelProps {
  relation?: MetricRelationDetailsDto | null;
  rules: MetricRelationRuleDto[];
  recommendations: MetricRelationRecommendationDto[];
}

const relationBadgeClass = (relationType: string): string => {
  if (relationType === 'positive') {
    return styles.relationBadgePositive;
  }
  if (relationType === 'negative') {
    return styles.relationBadgeNegative;
  }
  return styles.relationBadgeNeutral;
};

const riskBadgeClass = (risk: string): string => {
  if (risk === 'high') {
    return styles.riskBadgeHigh;
  }
  if (risk === 'medium') {
    return styles.riskBadgeMedium;
  }
  return styles.riskBadgeLow;
};

const severityClass = (severity: string): string => {
  if (severity === 'critical' || severity === 'high') {
    return styles.riskBadgeHigh;
  }
  if (severity === 'medium') {
    return styles.riskBadgeMedium;
  }
  return styles.riskBadgeLow;
};

export const MetricRelationDetailsPanel: React.FC<MetricRelationDetailsPanelProps> = ({
  relation,
  rules,
  recommendations,
}) => {
  if (!relation) {
    return (
      <SectionPanel title="Детали связи">
        <div className={styles.emptyState}>Выберите связь на графе или строку матрицы для просмотра зависимости.</div>
      </SectionPanel>
    );
  }

  const activeRules = rules.filter((rule) => rule.active);

  return (
    <div className={styles.stack}>
      <SectionPanel
        title="Детали связи"
        subtitle={`${influenceTypeLabel(relation.influenceType)} влияние, уверенность ${formatScore(relation.confidence, 2)}`}
      >
        <div className={styles.relationDetailHeader}>
          <div className={styles.relationMetricSummary}>
            <strong>{metricNameLabel(relation.source?.metricCode, relation.source?.metricName ?? 'Источник')}</strong>
            <span className={styles.metricCode}>{relation.source?.metricCode}</span>
            <span className={styles.smallText}>оценка {formatScore(relation.source?.normalizedScore, 2)}</span>
            <StatusPill value={relation.source?.status ?? 'no_data'} />
          </div>
          <ArrowRight size={18} />
          <div className={styles.relationMetricSummary}>
            <strong>{metricNameLabel(relation.target?.metricCode, relation.target?.metricName ?? 'Цель')}</strong>
            <span className={styles.metricCode}>{relation.target?.metricCode}</span>
            <span className={styles.smallText}>оценка {formatScore(relation.target?.normalizedScore, 2)}</span>
            <StatusPill value={relation.target?.status ?? 'no_data'} />
          </div>
        </div>

        <div className={styles.cardMeta}>
          <span className={relationBadgeClass(relation.relationType)}>{relationTypeLabel(relation.relationType)}</span>
          <span className={riskBadgeClass(relation.conflictRisk)}>{riskLabel(relation.conflictRisk)} риск</span>
          <span className={styles.groupPill}>сила {formatScore(relation.strength, 2)}</span>
          {relation.critical ? <span className={styles.priorityPill}>критично</span> : null}
        </div>

        {relation.explanation ? <p className={styles.relationExplanation}>{translateMetricRelationText(relation.explanation)}</p> : null}

        <div className={styles.relationSection}>
          <h3>Почему это важно</h3>
          <ul className={styles.relationList}>
            {(relation.whyItMatters ?? []).map((item) => (
              <li key={item}>{translateMetricRelationText(item)}</li>
            ))}
          </ul>
        </div>

        <div className={styles.relationSection}>
          <h3>Общие сигналы</h3>
          <div className={styles.signalList}>
            {(relation.sharedSignals ?? []).map((signal) => (
              <span key={signal} className={styles.signalPill}>{translateMetricRelationText(signal)}</span>
            ))}
          </div>
        </div>

        <div className={styles.relationImpactGrid}>
          {(relation.aggregateImpacts ?? []).map((impact) => (
            <div key={`${impact.metricCode}-${impact.tone}`} className={styles.relationImpactCard}>
              <span className={styles.metricCode}>{impact.metricCode}</span>
              <strong>{metricNameLabel(impact.metricCode, impact.metricName)}</strong>
              <p>{translateMetricRelationText(impact.impact)}</p>
            </div>
          ))}
        </div>
      </SectionPanel>

      <SectionPanel title="Сигналы правил">
        <div className={styles.ruleSignalList}>
          {rules.map((rule) => (
            <article key={rule.code} className={`${styles.ruleSignalCard} ${rule.active ? styles.ruleSignalCardActive : ''}`}>
              <span className={styles.ruleSignalIcon}>
                {rule.active ? <AlertTriangle size={15} /> : <CheckCircle2 size={15} />}
              </span>
              <div>
                <div className={styles.ruleSignalHeader}>
                  <strong>{translateMetricRelationText(rule.title)}</strong>
                  <span className={severityClass(rule.severity)}>{severityLabel(rule.severity)}</span>
                </div>
                <p>{translateMetricRelationText(rule.active ? rule.description : rule.condition)}</p>
              </div>
            </article>
          ))}
        </div>
        {activeRules.length === 0 ? <div className={styles.emptyInline}>Для текущих данных нет активных конфликтов правил.</div> : null}
      </SectionPanel>

      <SectionPanel title="Рекомендации">
        <div className={styles.ruleSignalList}>
          {recommendations.length === 0 ? (
            <div className={styles.emptyState}>Для выбранной связи рекомендаций нет.</div>
          ) : null}
          {recommendations.map((recommendation) => (
            <article key={`${recommendation.title}-${recommendation.source}`} className={styles.recommendationCard}>
              <span className={styles.ruleSignalIcon}>
                {recommendation.source === 'rule' ? <Lightbulb size={15} /> : <GitBranch size={15} />}
              </span>
              <div>
                <div className={styles.ruleSignalHeader}>
                  <strong>{translateMetricRelationText(recommendation.title)}</strong>
                  <span className={severityClass(recommendation.priority)}>{severityLabel(recommendation.priority)}</span>
                </div>
                <p>{translateMetricRelationText(recommendation.description)}</p>
                <div className={styles.signalList}>
                  {(recommendation.metricCodes ?? []).map((metricCode) => (
                    <span key={metricCode} className={styles.signalPill}>{metricCode}</span>
                  ))}
                </div>
              </div>
            </article>
          ))}
        </div>
      </SectionPanel>
    </div>
  );
};
