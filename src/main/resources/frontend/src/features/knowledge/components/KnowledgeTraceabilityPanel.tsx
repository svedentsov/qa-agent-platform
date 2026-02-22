import React, { useState } from 'react';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import { 
  GitBranch, 
  Loader2, 
  AlertTriangle, 
  FileText,
  ExternalLink,
  Link2,
  Sparkles,
  Trash2,
  Plus,
  Network,
  ChevronDown,
  ChevronUp
} from 'lucide-react';
import { 
  getRelationsForKnowledgePage,
  deleteRelation,
  autoLinkKnowledgePage,
  getCoverageStats,
  KnowledgeTestRelation,
  PageCoverageMetrics
} from '../api/knowledgeTraceabilityApi';
import { useRouter } from '../../../hooks/useRouter';
import styles from './KnowledgeTraceabilityPanel.module.css';

interface KnowledgeTraceabilityPanelProps {
  knowledgePageId: string;
}

/**
 * Расширенная панель отслеживания связей для страницы Базы знаний.
 * Показывает связанные тест-кейсы, покрытие и позволяет управлять связями.
 */
export const KnowledgeTraceabilityPanel: React.FC<KnowledgeTraceabilityPanelProps> = ({
  knowledgePageId
}) => {
  const navigate = useRouter().navigate;
  const queryClient = useQueryClient();
  const [showGraph, setShowGraph] = useState(false);
  const [expandedGroups, setExpandedGroups] = useState<Record<string, boolean>>({});

  // Загрузка связей
  const { 
    data: relations = [], 
    isLoading, 
    error,
    refetch 
  } = useQuery<KnowledgeTestRelation[]>({
    queryKey: ['traceability', 'relations', knowledgePageId],
    queryFn: () => getRelationsForKnowledgePage(knowledgePageId),
    enabled: !!knowledgePageId
  });

  // Загрузка статистики покрытия
  const { data: coverageStats } = useQuery<PageCoverageMetrics>({
    queryKey: ['coverage-stats', knowledgePageId],
    queryFn: () => getCoverageStats(knowledgePageId),
    enabled: !!knowledgePageId
  });

  // Мутация для автоматического связывания
  const autoLinkMutation = useMutation({
    mutationFn: () => autoLinkKnowledgePage(knowledgePageId),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['traceability', 'relations', knowledgePageId] });
      queryClient.invalidateQueries({ queryKey: ['coverage-stats', knowledgePageId] });
    }
  });

  // Мутация для удаления связи
  const deleteMutation = useMutation({
    mutationFn: (relationId: string) => deleteRelation(relationId),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['traceability', 'relations', knowledgePageId] });
      queryClient.invalidateQueries({ queryKey: ['coverage-stats', knowledgePageId] });
    }
  });

  // Группировка по типу связи
  const groupedRelations = React.useMemo(() => {
    const groups: Record<string, KnowledgeTestRelation[]> = {};
    relations.forEach(relation => {
      const type = relation.relationType || 'covers';
      if (!groups[type]) {
        groups[type] = [];
      }
      groups[type].push(relation);
    });
    return groups;
  }, [relations]);

  // Переключение группы
  const toggleGroup = (groupKey: string) => {
    setExpandedGroups(prev => ({
      ...prev,
      [groupKey]: !prev[groupKey]
    }));
  };

  // Форматирование даты
  const formatDate = (dateStr: string) => {
    return new Date(dateStr).toLocaleDateString('ru-RU', {
      day: '2-digit',
      month: '2-digit',
      year: 'numeric'
    });
  };

  // Получить название типа связи
  const getRelationTypeLabel = (type: string) => {
    const labels: Record<string, string> = {
      'covers': 'Покрывает',
      'validates': 'Валидирует',
      'references': 'Ссылается',
      'depends_on': 'Зависит от'
    };
    return labels[type] || type;
  };

  if (isLoading) {
    return (
      <div className={styles.loading}>
        <Loader2 className="animate-spin" size={20} />
        <span>Загрузка связей...</span>
      </div>
    );
  }

  if (error) {
    return (
      <div className={styles.error}>
        <AlertTriangle size={20} />
        <span>Ошибка загрузки</span>
        <button onClick={() => refetch()} className={styles.retryBtn}>
          Повторить
        </button>
      </div>
    );
  }

  return (
    <div className={styles.panel}>
      {/* Заголовок с действиями */}
      <div className={styles.header}>
        <div className={styles.titleRow}>
          <GitBranch size={18} />
          <h4 className={styles.title}>Отслеживание</h4>
        </div>
        <div className={styles.actions}>
          <button
            className={styles.actionBtn}
            onClick={() => setShowGraph(!showGraph)}
            title="Показать граф связей"
          >
            <Network size={14} />
          </button>
          <button
            className={styles.actionBtn}
            onClick={() => autoLinkMutation.mutate()}
            disabled={autoLinkMutation.isPending}
            title="AI-связывание"
          >
            <Sparkles size={14} />
            {autoLinkMutation.isPending && <Loader2 className="animate-spin" size={12} />}
          </button>
        </div>
      </div>

      {/* Индикатор покрытия */}
      {coverageStats && (
        <div className={styles.coverageInfo}>
          <div className={styles.coverageStats}>
            <span className={styles.coverageValue}>
              {Math.round(coverageStats.coverageScore * 100)}%
            </span>
            <span className={styles.coverageLabel}>покрытие</span>
          </div>
          <div className={styles.coverageBar}>
            <div
              className={styles.coverageFill}
              style={{ width: `${coverageStats.coverageScore * 100}%` }}
            />
          </div>
          <div className={styles.testCount}>
            {coverageStats.totalTestCases} тестов
          </div>
        </div>
      )}

      {/* Список связей */}
      {relations.length === 0 ? (
        <div className={styles.emptyState}>
          <GitBranch size={32} className={styles.emptyIcon} />
          <p>Нет связанных тест-кейсов</p>
          <button 
            className={styles.autoLinkBtn}
            onClick={() => autoLinkMutation.mutate()}
            disabled={autoLinkMutation.isPending}
          >
            <Sparkles size={14} />
            AI-связывание
          </button>
        </div>
      ) : (
        <div className={styles.relationsList}>
          {Object.entries(groupedRelations).map(([relationType, typeRelations]) => (
            <div key={relationType} className={styles.relationGroup}>
              <div 
                className={styles.groupHeader}
                onClick={() => toggleGroup(relationType)}
              >
                <div className={styles.groupInfo}>
                  <span className={styles.groupLabel}>
                    {getRelationTypeLabel(relationType)}
                  </span>
                  <span className={styles.groupCount}>{typeRelations.length}</span>
                </div>
                {expandedGroups[relationType] ? (
                  <ChevronUp size={14} />
                ) : (
                  <ChevronDown size={14} />
                )}
              </div>
              
              {(expandedGroups[relationType] === undefined || expandedGroups[relationType]) && (
                <div className={styles.relationCards}>
                  {typeRelations.map(relation => (
                    <div key={relation.id} className={styles.relationCard}>
                      <div 
                        className={styles.relationInfo}
                        onClick={() => navigate(`/tms/${relation.testCaseId}/edit`)}
                      >
                        <div className={styles.relationIcon}>
                          <FileText size={14} />
                        </div>
                        <div className={styles.relationContent}>
                          <span className={styles.relationTitle}>
                            Тест-кейс #{relation.testCaseId.slice(0, 8)}
                          </span>
                          <div className={styles.relationMeta}>
                            <span className={styles.relationDate}>
                              {formatDate(relation.createdAt)}
                            </span>
                            {relation.createdByAi && (
                              <span className={styles.aiBadge}>AI</span>
                            )}
                            {relation.confidenceScore !== undefined && (
                              <span className={styles.confidence}>
                                {Math.round(relation.confidenceScore * 100)}%
                              </span>
                            )}
                          </div>
                        </div>
                        <ExternalLink size={12} className={styles.externalIcon} />
                      </div>
                      <button
                        className={styles.deleteBtn}
                        onClick={(e) => {
                          e.stopPropagation();
                          deleteMutation.mutate(relation.id);
                        }}
                        title="Удалить связь"
                      >
                        <Trash2 size={12} />
                      </button>
                    </div>
                  ))}
                </div>
              )}
            </div>
          ))}
        </div>
      )}

      {/* Визуализация графа (пока свернута) */}
      {showGraph && (
        <div className={styles.graphSection}>
          <div className={styles.graphPlaceholder}>
            <Network size={24} />
            <span>Визуализация графа связей</span>
            <small>Будет реализовано в следующей итерации</small>
          </div>
        </div>
      )}
    </div>
  );
};

export default KnowledgeTraceabilityPanel;