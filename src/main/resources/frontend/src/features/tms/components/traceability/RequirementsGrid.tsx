import React, { useMemo } from 'react';
import { RequirementDto, RequirementLinkDto } from '../../api/requirementsApi';
import { RequirementStatusBadge } from './RequirementStatusBadge';
import styles from './styles/Traceability.module.css';

// Функции для перевода типа и приоритета на русский
const getRequirementTypeLabel = (type: string | undefined): string => {
  switch (type) {
    case 'FUNCTIONAL': return 'Функциональный';
    case 'NON_FUNCTIONAL': return 'Нефункциональный';
    case 'BUSINESS_RULE': return 'Бизнес-правило';
    case 'CONSTRAINT': return 'Ограничение';
    case 'SECURITY': return 'Безопасность';
    case 'PERFORMANCE': return 'Производительность';
    case 'USABILITY': return 'Юзабилити';
    case 'AVAILABILITY': return 'Доступность';
    default: return type || '—';
  }
};

const getRequirementPriorityLabel = (priority: string | undefined): string => {
  switch (priority) {
    case 'CRITICAL': return 'Критический';
    case 'HIGH': return 'Высокий';
    case 'MEDIUM': return 'Средний';
    case 'LOW': return 'Низкий';
    case 'OPTIONAL': return 'Опциональный';
    default: return priority || 'Средний';
  }
};

interface RequirementsGridProps {
  requirements: RequirementDto[];
  linksMap: Record<string, RequirementLinkDto[]>;
  coverageScores: Record<string, number>;
  selectedIds?: Set<string>;
  onSelectRow?: (id: string) => void;
  onEdit?: (requirement: RequirementDto) => void;
  onApprove?: (id: string) => void;
  onReject?: (id: string) => void;
}

export const RequirementsGrid: React.FC<RequirementsGridProps> = ({
  requirements,
  linksMap,
  coverageScores,
  selectedIds,
  onSelectRow,
  onEdit,
  onApprove,
  onReject,
}) => {
  const formatDate = (dateString: string) => {
    const date = new Date(dateString);
    const day = date.getDate().toString().padStart(2, '0');
    const month = (date.getMonth() + 1).toString().padStart(2, '0');
    const year = date.getFullYear();
    return `${day}.${month}.${year}`;
  };

  return (
    <div className={styles.requirementsGrid}>
      {requirements.map((req) => {
        const links = linksMap[req.id] || [];
        const coverage = coverageScores[req.id] ?? 0;
        const isSelected = selectedIds?.has(req.id);
        
        // Определяем класс карточки по покрытию
        let cardClass = styles.requirementCard;
        if (links.length === 0) {
          cardClass += ` ${styles.uncovered}`;
        } else if (links.length < 2) {
          cardClass += ` ${styles.partial}`;
        } else {
          cardClass += ` ${styles.covered}`;
        }
        
        if (isSelected) {
          cardClass += ` ${styles.selectedCard}`;
        }

        return (
          <div
            key={req.id}
            className={cardClass}
            onClick={(e) => {
              // Ctrl+ЛКМ - выбор множественный
              if (e.ctrlKey || e.metaKey) {
                onSelectRow?.(req.id);
                return;
              }
              // Обычный клик - редактирование
              onEdit?.(req);
            }}
          >
            <div className={styles.cardHeader}>
              <h4 className={styles.cardTitle} title={req.title}>
                {req.title}
              </h4>
              <div className={styles.cardBadges}>
                <RequirementStatusBadge status={req.status} size="small" />
              </div>
            </div>

            <div className={styles.cardMeta}>
              <span className={styles.metaItem}>
                <span className={styles.metaLabel}>Тип:</span> {getRequirementTypeLabel(req.type)}
              </span>
              <span className={styles.metaItem}>
                <span className={styles.metaLabel}>Приоритет:</span>{' '}
                <span className={`${styles.priorityBadge} ${styles[req.priority?.toLowerCase() || 'medium']}`}>
                  {getRequirementPriorityLabel(req.priority)}
                </span>
              </span>
            </div>

            {req.description && (
              <p className={styles.cardDescription}>
                {req.description.length > 100 
                  ? `${req.description.substring(0, 100)}...` 
                  : req.description}
              </p>
            )}

            <div className={styles.coverageSection}>
              <div className={styles.coverageHeader}>
                <span className={styles.coverageLabel}>Покрытие</span>
                <span className={styles.coverageValue}>{coverage.toFixed(0)}%</span>
              </div>
              <div className={styles.coverageBar}>
                <div
                  className={`${styles.coverageFill} ${
                    coverage >= 90 ? styles.full : coverage >= 50 ? styles.partial : styles.low
                  }`}
                  style={{ width: `${coverage}%` }}
                />
              </div>
            </div>

            <div className={styles.linkedTests}>
              <span className={styles.linksLabel}>
                Связанные тест-кейсы: {links.length}
              </span>
              {links.length > 0 && (
                <div className={styles.linksList}>
                  {links.slice(0, 3).map((link) => (
                    <div key={link.id} className={styles.linkedTestItem}>
                      <span className={styles.linkIcon}>🔗</span>
                      <span className={styles.linkTitle}>
                        {link.testCase?.title || `TC-${link.testCaseId?.slice(0, 8)}`}
                      </span>
                    </div>
                  ))}
                  {links.length > 3 && (
                    <span className={styles.moreLinks}>+{links.length - 3} ещё</span>
                  )}
                </div>
              )}
            </div>

            <div className={styles.cardFooter}>
              <span className={styles.footerDate}>
                Создан: {formatDate(req.createdAt)}
              </span>
            </div>
          </div>
        );
      })}

      {requirements.length === 0 && (
        <div className={styles.emptyState}>
          <div className={styles.emptyIcon}>📋</div>
          <div className={styles.emptyTitle}>Требования не найдены</div>
          <div className={styles.emptyDescription}>
            Измените фильтры или импортируйте требования из документов
          </div>
        </div>
      )}
    </div>
  );
};