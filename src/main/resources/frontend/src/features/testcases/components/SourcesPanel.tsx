import React, { useState } from 'react';
import { X, Loader2, ExternalLink, Trash2, RefreshCw, FileText, AlertTriangle } from 'lucide-react';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import * as api from '../api/testCaseApi';
import { useRouter } from '../../../hooks/useRouter';
import styles from './SourcesPanel.module.css';

interface SourcesPanelProps {
  isOpen: boolean;
  onClose: () => void;
  projectId: string;
}

export const SourcesPanel: React.FC<SourcesPanelProps> = ({
  isOpen,
  onClose,
  projectId,
}) => {
  const navigate = useRouter().navigate;
  const queryClient = useQueryClient();
  const [showImportForm, setShowImportForm] = useState(false);
  const [importFormData, setImportFormData] = useState({
    title: '',
    confluenceUrl: '',
    confluencePageId: '',
  });

  // Fetch sources
  const { data: sources = [], isLoading } = useQuery({
    queryKey: ['testCaseSources', projectId],
    queryFn: () => api.getSourcesByProject(projectId),
    enabled: !!projectId && isOpen,
  });

  // Fetch drafts for showing generation status
  const { data: drafts = [] } = useQuery({
    queryKey: ['checklistDrafts', projectId],
    queryFn: () => api.getDraftsByProject(projectId),
    enabled: !!projectId && isOpen,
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

  // Import mutation
  const importMutation = useMutation({
    mutationFn: (data: { projectId: string; confluenceUrl: string; confluencePageId?: string; title?: string }) =>
      api.importFromConfluence(data),
    onSuccess: () => {
      toast.success('Источник импортирован');
      queryClient.invalidateQueries({ queryKey: ['testCaseSources', projectId] });
      queryClient.invalidateQueries({ queryKey: ['checklistDrafts', projectId] });
      setShowImportForm(false);
      setImportFormData({ title: '', confluenceUrl: '', confluencePageId: '' });
    },
    onError: (error: Error) => {
      toast.error(`Ошибка импорта: ${error.message}`);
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

  const handleImportSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    if (!importFormData.confluenceUrl.trim()) {
      toast.error('URL Confluence обязателен');
      return;
    }
    importMutation.mutate({
      projectId,
      confluenceUrl: importFormData.confluenceUrl,
      confluencePageId: importFormData.confluencePageId || undefined,
      title: importFormData.title || undefined,
    });
  };

  const handleGenerateDraft = (sourceId: string) => {
    generateDraftMutation.mutate(sourceId);
  };

  const getDraftsForSource = (sourceId: string) => {
    return drafts.filter(d => d.sourceId === sourceId);
  };

  // Handle escape key
  React.useEffect(() => {
    const handleKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape' && isOpen) {
        onClose();
      }
    };
    document.addEventListener('keydown', handleKeyDown, true);
    return () => document.removeEventListener('keydown', handleKeyDown, true);
  }, [isOpen, onClose]);

  return (
    <>
      <div
        className={`${styles.overlay} ${isOpen ? styles.visible : ''}`}
        onClick={onClose}
      />
      <div className={`${styles.panel} ${isOpen ? styles.open : ''}`}>
        <div className={styles.header}>
          <div className={styles.headerLeft}>
            <div className={styles.iconBox}>
              <FileText size={20} strokeWidth={1.5} />
            </div>
            <div className={styles.titleRow}>
              <h3 className={styles.title}>Управление источниками</h3>
              <span className={styles.category}>Тест-кейсы</span>
            </div>
          </div>
          <button className={styles.closeButton} onClick={onClose}>
            <X size={20} />
          </button>
        </div>

        <div className={`${styles.body} customScrollbar`}>
          {/* Import Form */}
          {showImportForm ? (
            <div className={styles.importFormContainer}>
              <h4 className={styles.sectionTitle}>Импорт из Confluence</h4>
              <form onSubmit={handleImportSubmit} className={styles.importForm}>
                <div className={styles.fieldGroup}>
                  <label className={styles.label}>Название</label>
                  <input
                    type="text"
                    className={styles.input}
                    value={importFormData.title}
                    onChange={(e) => setImportFormData(prev => ({ ...prev, title: e.target.value }))}
                    placeholder="Например: User Story - Авторизация"
                  />
                </div>

                <div className={styles.fieldGroup}>
                  <label className={styles.label}>
                    URL страницы <span className={styles.required}>*</span>
                  </label>
                  <input
                    type="url"
                    className={styles.input}
                    value={importFormData.confluenceUrl}
                    onChange={(e) => setImportFormData(prev => ({ ...prev, confluenceUrl: e.target.value }))}
                    placeholder="https://wiki.company.com/pages/viewpage.action?pageId=12345"
                    required
                  />
                </div>

                <div className={styles.fieldGroup}>
                  <label className={styles.label}>Page ID</label>
                  <input
                    type="text"
                    className={styles.input}
                    value={importFormData.confluencePageId}
                    onChange={(e) => setImportFormData(prev => ({ ...prev, confluencePageId: e.target.value }))}
                    placeholder="12345"
                  />
                </div>

                <div className={styles.formActions}>
                  <button
                    type="button"
                    className={styles.secondaryBtn}
                    onClick={() => setShowImportForm(false)}
                    disabled={importMutation.isPending}
                  >
                    Отмена
                  </button>
                  <button
                    type="submit"
                    className={styles.primaryBtn}
                    disabled={importMutation.isPending}
                  >
                    {importMutation.isPending ? (
                      <Loader2 className="animate-spin" size={16} />
                    ) : (
                      <RefreshCw size={16} />
                    )}
                    Импортировать
                  </button>
                </div>
              </form>
            </div>
          ) : (
            <button
              className={styles.addSourceBtn}
              onClick={() => setShowImportForm(true)}
            >
              <RefreshCw size={18} />
              Импортировать из Confluence
            </button>
          )}

          {/* Sources List */}
          <div className={styles.sourcesList}>
            <h4 className={styles.sectionTitle}>
              Источники ({sources.length})
            </h4>

            {isLoading ? (
              <div className={styles.centered}>
                <Loader2 className="animate-spin" size={24} />
              </div>
            ) : sources.length === 0 ? (
              <div className={styles.emptyState}>
                <AlertTriangle size={32} />
                <p>Нет источников</p>
                <small>Импортируйте страницу из Confluence, чтобы начать</small>
              </div>
            ) : (
              sources.map(source => {
                const sourceDrafts = getDraftsForSource(source.id);
                return (
                  <div key={source.id} className={styles.sourceCard}>
                    <div className={styles.sourceHeader}>
                      <h5 className={styles.sourceTitle}>{source.title}</h5>
                      <span className={styles.sourceType}>{source.sourceType}</span>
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
                        {source.contentPreview.substring(0, 150)}...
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
                              onClick={() => navigate(`/test-cases/drafts/${draft.id}`)}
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
              })
            )}
          </div>
        </div>
      </div>
    </>
  );
};
