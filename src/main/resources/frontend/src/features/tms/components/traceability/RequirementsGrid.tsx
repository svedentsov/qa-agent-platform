import React from 'react';
import { RequirementDto, RequirementLinkDto } from '../../api/requirementsApi';
import { InlineEditableRequirementField } from './InlineEditableRequirementField';
import { RequirementStatusBadge } from './RequirementStatusBadge';
import styles from './styles/Traceability.module.css';
import cardStyles from '../../../../components/card/styles/CardView.module.css';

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
  onUpdateField?: (requirementId: string, field: 'type' | 'priority' | 'status', value: string) => Promise<void>;
}

export const RequirementsGrid: React.FC<RequirementsGridProps> = ({
  requirements,
  linksMap,
  coverageScores,
  selectedIds,
  onSelectRow,
  onEdit,
  onUpdateField,
}) => {
  const formatDate = (dateString: string) => {
    const date = new Date(dateString);
    const day = date.getDate().toString().padStart(2, '0');
    const month = (date.getMonth() + 1).toString().padStart(2, '0');
    const year = date.getFullYear();
    return `${day}.${month}.${year}`;
  };

  return (
    <div className={`${styles.requirementsGrid} ${cardStyles.grid}`}>
      {requirements.map((req) => {
        const links = linksMap[req.id] || [];
        const coverage = coverageScores[req.id] ?? 0;
        const isSelected = selectedIds?.has(req.id);

        let cardClass = `${styles.requirementCard} ${cardStyles.itemCard} ${cardStyles.openAiTileCard}`;
        if (isSelected) {
          cardClass += ` ${cardStyles.selected}`;
        }

        return (
          <div
            key={req.id}
            className={cardClass}
            onClick={(e) => {
              if (e.ctrlKey || e.metaKey) {
                onSelectRow?.(req.id);
                return;
              }
              onEdit?.(req);
            }}
          >
            <div className={cardStyles.itemContent}>
              <div className={cardStyles.itemHeader}>
                <div className={cardStyles.titleRow}>
                  <h4 className={`${styles.cardTitle} ${cardStyles.itemTitle}`} title={req.title}>
                    {req.title}
                  </h4>
                </div>

                <div className={cardStyles.itemTags}>
                  {onUpdateField ? (
                    <>
                      <InlineEditableRequirementField
                        requirementId={req.id}
                        field="type"
                        value={req.type}
                        onUpdate={onUpdateField}
                      />
                      <InlineEditableRequirementField
                        requirementId={req.id}
                        field="priority"
                        value={req.priority}
                        onUpdate={onUpdateField}
                      />
                      <InlineEditableRequirementField
                        requirementId={req.id}
                        field="status"
                        value={req.status}
                        onUpdate={onUpdateField}
                      />
                    </>
                  ) : (
                    <>
                  <span className={cardStyles.metaInfo}>
                    <span className={cardStyles.metaLabel}>Статус:</span>
                    <span className={styles.footerValue}>
                      <RequirementStatusBadge status={req.status} size="small" />
                    </span>
                  </span>
                  <span className={cardStyles.metaInfo}>
                    <span className={cardStyles.metaLabel}>Тип:</span>
                    {getRequirementTypeLabel(req.type)}
                  </span>
                  <span className={cardStyles.metaInfo}>
                    <span className={cardStyles.metaLabel}>Приоритет:</span>
                    <span className={`${styles.priorityBadge} ${styles[req.priority?.toLowerCase() || 'medium']}`}>
                      {getRequirementPriorityLabel(req.priority)}
                    </span>
                  </span>
                    </>
                  )}
                </div>
              </div>

              <p className={`${styles.cardDescription} ${cardStyles.itemDescription}`}>
                {req.description
                  ? (req.description.length > 140 ? `${req.description.substring(0, 140)}...` : req.description)
                  : 'Без описания'}
              </p>

              <div className={cardStyles.itemFooter}>
                <div className={cardStyles.footerLeft}>
                  <span className={cardStyles.metaInfo}>
                    <span className={cardStyles.metaLabel}>Покрытие:</span>
                    {coverage.toFixed(0)}%
                  </span>
                  <span className={cardStyles.metaInfo}>
                    <span className={cardStyles.metaLabel}>Связанные тест-кейсы:</span>
                    {links.length}
                  </span>
                  <span className={`${cardStyles.metaInfo} ${styles.footerDate}`}>
                    <span className={cardStyles.metaLabel}>Создан:</span>
                    {formatDate(req.createdAt)}
                  </span>
                </div>
              </div>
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
