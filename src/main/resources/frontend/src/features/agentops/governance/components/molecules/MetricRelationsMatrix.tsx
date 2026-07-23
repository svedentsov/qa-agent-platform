import React from 'react';
import { ArrowRight } from 'lucide-react';
import { MetricRelationMatrixRowDto } from '../../types';
import { formatScore } from '../../utils';
import {
  influenceTypeLabel,
  metricNameLabel,
  relationTypeLabel,
  riskLabel,
  translateMetricRelationText,
} from '../../metricRelationLabels';
import styles from '../../styles/AgentOpsGovernance.module.css';

interface MetricRelationsMatrixProps {
  rows: MetricRelationMatrixRowDto[];
  selectedRelationId?: string | null;
  onSelectRelation: (sourceMetricCode: string, targetMetricCode: string) => void;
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

export const MetricRelationsMatrix: React.FC<MetricRelationsMatrixProps> = ({
  rows,
  selectedRelationId,
  onSelectRelation,
}) => (
  <div className={styles.tableWrap}>
    <table className={`${styles.dataTable} ${styles.metricRelationsTable}`}>
      <thead>
        <tr>
          <th>Связь</th>
          <th>Коды</th>
          <th>Тип</th>
          <th>Влияние</th>
          <th>Сила</th>
          <th>Риск</th>
          <th>Сигналы</th>
          <th>Эффект</th>
        </tr>
      </thead>
      <tbody>
        {rows.length === 0 ? (
          <tr>
            <td colSpan={8}>
              <div className={styles.emptyState}>Для выбранных фильтров нет строк связей.</div>
            </td>
          </tr>
        ) : null}
        {rows.map((row) => {
          const isSelected = row.relationId === selectedRelationId;
          return (
            <tr
              key={row.relationId}
              className={isSelected ? styles.selectedTableRow : undefined}
              role="button"
              tabIndex={0}
              onClick={() => onSelectRelation(row.sourceMetricCode, row.targetMetricCode)}
              onKeyDown={(event) => {
                if (event.key === 'Enter' || event.key === ' ') {
                  event.preventDefault();
                  onSelectRelation(row.sourceMetricCode, row.targetMetricCode);
                }
              }}
            >
              <td>
                <div className={styles.relationPairCell}>
                  <span>{metricNameLabel(row.sourceMetricCode, row.sourceMetricName)}</span>
                  <ArrowRight size={14} />
                  <span>{metricNameLabel(row.targetMetricCode, row.targetMetricName)}</span>
                </div>
              </td>
              <td>
                <span className={styles.metricCode}>
                  {row.sourceMetricCode}{' -> '}{row.targetMetricCode}
                </span>
              </td>
              <td>
                <span className={relationBadgeClass(row.relationType)}>{relationTypeLabel(row.relationType)}</span>
              </td>
              <td>{influenceTypeLabel(row.influenceType)}</td>
              <td>{formatScore(row.strength, 2)}</td>
              <td>
                <span className={riskBadgeClass(row.conflictRisk)}>{riskLabel(row.conflictRisk)}</span>
              </td>
              <td>
                <div className={styles.signalList}>
                  {(row.sharedSignals ?? []).slice(0, 3).map((signal) => (
                    <span key={signal} className={styles.signalPill}>{translateMetricRelationText(signal)}</span>
                  ))}
                </div>
              </td>
              <td className={styles.relationImpactCell}>{translateMetricRelationText(row.aggregationImpact)}</td>
            </tr>
          );
        })}
      </tbody>
    </table>
  </div>
);
