import React from 'react';
import { Loader2, ExternalLink, Trash2, RefreshCw, FileText } from 'lucide-react';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import * as api from '../api/testCaseApi';
import { useRouter } from '../../../hooks/useRouter';
import styles from './SourcesTab.module.css';

interface SourcesTabProps {
  projectId: string;
}

export const SourcesTab: React.FC<SourcesTabProps> = ({ projectId }) => {
  const navigate = useRouter().navigate;
  const queryClient = useQueryClient();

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

  return (
    <div className={styles.container}>
      {/* Header */}
      <div className={styles.header}>
        <div className={styles.headerInfo}>
          <h3 className={styles.title}>Источники тест-кейсов</h3>
          <p className={styles.description}>
            Импортируйте требования из Confluence или Базы знаний для генерации тест-кейсов
          </p>
        </div>
      </div>

      {/* Sources List */}
      <div className={styles.sourcesList}>
        <h4 className={styles.sectionTitle}>
          Импортированные источники ({sources.length})
        </h4>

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
          <div className={styles.sourcesGrid}>
            {sources.map(source => {
              const sourceDrafts = getDraftsForSource(source.id);
              return (
                <div key={source.id} className={styles.sourceCard}>
                  <div className={styles.sourceHeader}>
                    <h5 className={styles.sourceTitle}>{source.title}</h5>
                    <span className={`${styles.sourceType} ${styles[source.sourceType.toLowerCase()]}`}>
                      {source.sourceType === 'CONFLUENCE' && 'Confluence'}
                      {source.sourceType === 'KNOWLEDGE' && 'База знаний'}
                      {source.sourceType === 'MANUAL' && 'Вручную'}
                    </span>
                  </div>

                  {source.confluenceUrl && (
                    <a
                      href={source.confluenceUrl}
                      target="_blank"
                      rel="noopener noreferrer"
                      className={styles.sourceLink}
                    >
                      <ExternalLink size={14} />
                      Открыть в Confluence
                    </a>
                  )}

                  {source.contentPreview && (
                    <p className={styles.sourcePreview}>
                      {source.contentPreview.substring(0, 200)}...
                    </p>
                  )}

                  {/* Drafts info */}
                  {sourceDrafts.length > 0 && (
                    <div className={styles.draftsInfo}>
                      <span className={styles.draftsLabel}>Черновики:</span>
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
                    </div>
                  )}

                  <div className={styles.sourceActions}>
                    <button
                      className={styles.actionBtn}
                      onClick={() => handleGenerateDraft(source.id)}
                      disabled={generateDraftMutation.isPending}
                    >
                      <RefreshCw size={14} />
                      Перегенерировать
                    </button>
                    <button
                      className={`${styles.actionBtn} ${styles.dangerBtn}`}
                      onClick={() => handleDeleteSource(source.id, source.title)}
                      disabled={deleteMutation.isPending}
                    >
                      <Trash2 size={14} />
                      Удалить
                    </button>
                  </div>
                </div>
              );
            })}
          </div>
        )}
      </div>
    </div>
  );
};