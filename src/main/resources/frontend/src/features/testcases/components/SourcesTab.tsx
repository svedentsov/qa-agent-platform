import React from 'react';
import { Loader2, ExternalLink, Trash2, RefreshCw, FileText, ChevronUp, ChevronDown } from 'lucide-react';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import * as api from '../api/testCaseApi';
import { useRouter } from '../../../hooks/useRouter';
import { TestCaseSource, SourceTypeType } from '../types';
import styles from './SourcesTab.module.css';

interface SourcesTabProps {
  projectId: string;
}

type SortField = 'title' | 'sourceType' | 'createdAt';

const SOURCE_TYPE_LABELS: Record<SourceTypeType, string> = {
  CONFLUENCE: 'Confluence',
  MANUAL: 'Вручную',
  FILE: 'Файл',
  KNOWLEDGE_PAGE: 'База знаний'
};

export const SourcesTab: React.FC<SourcesTabProps> = ({ projectId }) => {
  const navigate = useRouter().navigate;
  const queryClient = useQueryClient();

  // Sort state
  const [sortField, setSortField] = React.useState<SortField>('createdAt');
  const [sortDesc, setSortDesc] = React.useState(true);

  // Fetch sources
  const { data: sources = [], isLoading } = useQuery({
    queryKey: ['testCaseSources', projectId],
    queryFn: () => api.getSourcesByProject(projectId),
    enabled: !!projectId,
  });

  // Fetch drafts for showing generation status
  const { data: drafts = [] } = useQuery({
    queryKey: ['checklistDrafts', projectId],
    queryFn: () => api.getDraftsByProject(projectId),
    enabled: !!projectId,
  });

  // Delete source mutation
  const deleteMutation = useMutation({
    mutationFn: (sourceId: string) => api.deleteSource(sourceId),
    onSuccess: () => {
      toast.success('Источник удален');
      queryClient.invalidateQueries({ queryKey: ['testCaseSources', projectId] });
    },
    onError: (error: Error) => {
      toast.error(`Ошибка: ${error.message}`);
    },
  });

  // Generate draft mutation
  const generateDraftMutation = useMutation({
    mutationFn: (sourceId: string) => api.generateDraft(sourceId, {}),
    onSuccess: () => {
      toast.success('Генерация черновика запущена');
      setTimeout(() => {
        queryClient.invalidateQueries({ queryKey: ['checklistDrafts', projectId] });
      }, 2000);
    },
    onError: (error: Error) => {
      toast.error(`Ошибка: ${error.message}`);
    },
  });

  const handleDeleteSource = (sourceId: string, sourceTitle: string) => {
    if (confirm(`Удалить источник "${sourceTitle}"? Это действие нельзя отменить.`)) {
      deleteMutation.mutate(sourceId);
    }
  };

  const handleGenerateDraft = (sourceId: string) => {
    generateDraftMutation.mutate(sourceId);
  };

  const getDraftsForSource = (sourceId: string) => {
    return drafts.filter(d => d.sourceId === sourceId);
  };

  // Handle sort
  const handleSort = (field: SortField) => {
    if (sortField === field) {
      setSortDesc(!sortDesc);
    } else {
      setSortField(field);
      setSortDesc(true);
    }
  };

  // Sort sources
  const sortedSources = React.useMemo(() => {
    return [...sources].sort((a, b) => {
      let valA: string | number = a[sortField];
      let valB: string | number = b[sortField];

      // Handle date fields
      if (sortField === 'createdAt') {
        valA = new Date(valA).getTime();
        valB = new Date(valB).getTime();
      }

      // Handle string comparison (case insensitive)
      if (typeof valA === 'string' && typeof valB === 'string') {
        valA = valA.toLowerCase();
        valB = valB.toLowerCase();
      }

      if (valA < valB) return sortDesc ? 1 : -1;
      if (valA > valB) return sortDesc ? -1 : 1;
      return 0;
    });
  }, [sources, sortField, sortDesc]);

  // Format date
  const formatDate = (dateString: string) => {
    const date = new Date(dateString);
    return date.toLocaleDateString('ru-RU', {
      day: '2-digit',
      month: '2-digit',
      year: 'numeric',
      hour: '2-digit',
      minute: '2-digit'
    });
  };

  // Get source type class
  const getSourceTypeClass = (sourceType: SourceTypeType) => {
    const typeMap: Record<SourceTypeType, string> = {
      CONFLUENCE: styles.typeConfluence,
      MANUAL: styles.typeManual,
      FILE: styles.typeFile,
      KNOWLEDGE_PAGE: styles.typeKnowledge
    };
    return typeMap[sourceType] || '';
  };

  return (
    <div className={styles.container}>
      {/* Sources Table */}
      <div className={styles.sourcesList}>
        {isLoading ? (
          <div className={styles.centered}>
            <Loader2 className="animate-spin" size={24} />
          </div>
        ) : sources.length === 0 ? (
          <div className={styles.emptyState}>
            <FileText size={48} strokeWidth={1} />
            <p>Нет источников</p>
            <small>Импортируйте страницу из Confluence или Базы знаний, чтобы начать генерацию тест-кейсов</small>
          </div>
        ) : (
          <div className={styles.tableContainer}>
            <div className={styles.tableWrapper}>
              <div className={styles.grid} style={{ gridTemplateColumns: '44px 2fr 120px 160px 1fr 140px' }}>
                {/* Header */}
                <div role="row" className={styles.headerRow}>
                  <div className={styles.headerCellFiller}></div>
                  <div
                    role="columnheader"
                    className={styles.headerCell}
                    onClick={() => handleSort('title')}
                  >
                    <span className={styles.sortableHeader}>
                      Название
                      {sortField === 'title' && (
                        sortDesc ? <ChevronDown size={14} /> : <ChevronUp size={14} />
                      )}
                    </span>
                  </div>
                  <div
                    role="columnheader"
                    className={styles.headerCell}
                    onClick={() => handleSort('sourceType')}
                  >
                    <span className={styles.sortableHeader}>
                      Тип
                      {sortField === 'sourceType' && (
                        sortDesc ? <ChevronDown size={14} /> : <ChevronUp size={14} />
                      )}
                    </span>
                  </div>
                  <div
                    role="columnheader"
                    className={styles.headerCell}
                    onClick={() => handleSort('createdAt')}
                  >
                    <span className={styles.sortableHeader}>
                      Дата импорта
                      {sortField === 'createdAt' && (
                        sortDesc ? <ChevronDown size={14} /> : <ChevronUp size={14} />
                      )}
                    </span>
                  </div>
                  <div role="columnheader" className={styles.headerCell}>
                    <span className={styles.noSortHeader}>Черновики</span>
                  </div>
                  <div role="columnheader" className={`${styles.headerCell} ${styles.actionsHeader}`}>
                    <span className={styles.noSortHeader}>Действия</span>
                  </div>
                </div>

                {/* Rows */}
                {sortedSources.map((source) => {
                  const sourceDrafts = getDraftsForSource(source.id);
                  return (
                    <div key={source.id} role="row" className={styles.tableRow}>
                      <div className={styles.cellFiller}></div>
                      {/* Title Cell */}
                      <div className={`${styles.cell} ${styles.titleCell}`}>
                        <div className={styles.titleContent}>
                          <span className={styles.sourceTitle}>{source.title}</span>
                          {source.confluenceUrl && (
                            <a
                              href={source.confluenceUrl}
                              target="_blank"
                              rel="noopener noreferrer"
                              className={styles.sourceLink}
                              onClick={(e) => e.stopPropagation()}
                            >
                              <ExternalLink size={12} />
                              Открыть
                            </a>
                          )}
                        </div>
                      </div>

                      {/* Type Cell */}
                      <div className={styles.cell}>
                        <span className={`${styles.typeBadge} ${getSourceTypeClass(source.sourceType)}`}>
                          {SOURCE_TYPE_LABELS[source.sourceType] || source.sourceType}
                        </span>
                      </div>

                      {/* Date Cell */}
                      <div className={`${styles.cell} ${styles.dateCell}`}>
                        {formatDate(source.createdAt)}
                      </div>

                      {/* Drafts Cell */}
                      <div className={styles.cell}>
                        {sourceDrafts.length > 0 ? (
                          <div className={styles.draftsList}>
                            {sourceDrafts.map(draft => (
                              <span
                                key={draft.id}
                                className={styles.draftBadge}
                                onClick={() => navigate(`/tms/drafts/${draft.id}`)}
                              >
                                #{draft.id.slice(0, 6)} - {draft.status}
                              </span>
                            ))}
                          </div>
                        ) : (
                          <span className={styles.noDrafts}>—</span>
                        )}
                      </div>

                      {/* Actions Cell */}
                      <div className={`${styles.cell} ${styles.actionsCell}`}>
                        <button
                          className={styles.actionBtn}
                          onClick={() => handleGenerateDraft(source.id)}
                          disabled={generateDraftMutation.isPending}
                          title="Перегенерировать"
                        >
                          <RefreshCw size={14} />
                        </button>
                        <button
                          className={`${styles.actionBtn} ${styles.dangerBtn}`}
                          onClick={() => handleDeleteSource(source.id, source.title)}
                          disabled={deleteMutation.isPending}
                          title="Удалить"
                        >
                          <Trash2 size={14} />
                        </button>
                      </div>
                    </div>
                  );
                })}
              </div>
            </div>
          </div>
        )}
      </div>
    </div>
  );
};