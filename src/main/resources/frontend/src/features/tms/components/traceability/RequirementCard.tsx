import React from 'react';
import { Sparkles, ExternalLink, Check, AlertTriangle, X } from 'lucide-react';
import {
  LinkType,
  RequirementDto,
  RequirementLinkDto,
  getLinkTypeLabel
} from '../../api/requirementsApi';
import {
  RequirementStatusBadge,
  RequirementTypeBadge,
  RequirementPriorityBadge
} from './RequirementStatusBadge';
import styles from './styles/Traceability.module.css';

interface RequirementCardProps {
  requirement: RequirementDto;
  links?: RequirementLinkDto[];
  coverageScore?: number;
  onClick?: () => void;
  onAiSuggest?: () => void;
  onApprove?: () => void;
  onReject?: () => void;
}

const getCoverageClass = (score: number): string => {
  if (score >= 90) return styles.covered;
  if (score >= 50) return styles.partial;
  return styles.uncovered;
};

const getCoverageFillClass = (score: number): string => {
  if (score >= 90) return styles.full;
  if (score >= 50) return styles.partial;
  if (score > 0) return styles.low;
  return styles.none;
};

const getLinkIcon = (linkType: LinkType): React.ReactNode => {
  switch (linkType) {
    case 'COVERS':
      return <Check size={10} className={styles.linkIcon} style={{ color: '#3b82f6' }} />;
    case 'PARTIALLY_COVERS':
      return <AlertTriangle size={10} className={styles.linkIcon} style={{ color: '#f59e0b' }} />;
    case 'RELATED':
      return <ExternalLink size={10} className={styles.linkIcon} style={{ color: '#8b5cf6' }} />;
    default:
      return <Check size={10} className={styles.linkIcon} />;
  }
};

export const RequirementCard: React.FC<RequirementCardProps> = ({
  requirement,
  links = [],
  coverageScore = 0,
  onClick,
  onAiSuggest,
  onApprove,
  onReject
}) => {
  const coverageClass = getCoverageClass(coverageScore);
  const coverageFillClass = getCoverageFillClass(coverageScore);

  return (
    <div
      className={`${styles.requirementCard} ${coverageClass}`}
      onClick={onClick}
    >
      <div className={styles.cardHeader}>
        <h4 className={styles.cardTitle}>
          {requirement.title}
        </h4>
        <div className={styles.cardBadges}>
          <RequirementStatusBadge status={requirement.status} size="small" />
        </div>
      </div>

      <div className={styles.cardMeta}>
        <RequirementTypeBadge type={requirement.type} size="small" />
        <RequirementPriorityBadge priority={requirement.priority} size="small" />
      </div>

      <div className={styles.coverageSection}>
        <div className={styles.coverageHeader}>
          <span className={styles.coverageLabel}>Покрытие</span>
          <span className={styles.coverageValue}>{coverageScore.toFixed(0)}%</span>
        </div>
        <div className={styles.coverageBar}>
          <div
            className={`${styles.coverageFill} ${coverageFillClass}`}
            style={{ width: `${coverageScore}%` }}
          />
        </div>
      </div>

      {links.length > 0 && (
        <div className={styles.linkedTests}>
          <div style={{ marginBottom: '4px', fontWeight: 500 }}>
            Связанные тесты ({links.length}):
          </div>
          {links.slice(0, 3).map(link => (
            <div key={link.id} className={styles.linkedTestItem}>
              {getLinkIcon(link.linkType)}
              <span>{link.testCase?.title || `TC-${link.testCaseId.slice(0, 8)}`}</span>
              <span style={{ color: '#6b7280', fontSize: '10px' }}>
                ({getLinkTypeLabel(link.linkType)})
              </span>
            </div>
          ))}
          {links.length > 3 && (
            <div style={{ color: '#6b7280', fontSize: '11px', marginTop: '4px' }}>
              + ещё {links.length - 3} тестов
            </div>
          )}
        </div>
      )}

      {links.length === 0 && (
        <div style={{ display: 'flex', alignItems: 'center', gap: '8px', color: '#ef4444', fontSize: '12px' }}>
          <AlertTriangle size={14} />
          Нет связанных тестов
        </div>
      )}

      <div className={styles.cardActions}>
        {(requirement.status === 'DRAFT' || requirement.status === 'NEW') && (
          <>
            <button
              className={`${styles.button} ${styles.buttonSmall} ${styles.buttonPrimary}`}
              onClick={(e) => { e.stopPropagation(); onApprove?.(); }}
            >
              <Check size={12} />
              Утвердить
            </button>
            <button
              className={`${styles.button} ${styles.buttonSmall} ${styles.buttonSecondary}`}
              onClick={(e) => { e.stopPropagation(); onReject?.(); }}
            >
              <X size={12} />
              Отклонить
            </button>
          </>
        )}
        {coverageScore < 50 && (
          <button
            className={`${styles.button} ${styles.buttonSmall} ${styles.buttonAi}`}
            onClick={(e) => { e.stopPropagation(); onAiSuggest?.(); }}
          >
            <Sparkles size={12} />
            ИИ: создать тесты
          </button>
        )}
      </div>
    </div>
  );
};
