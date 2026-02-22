import React, { useState, useEffect } from 'react';
import { Loader2, RefreshCw, BookOpen, Upload } from 'lucide-react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import * as api from '../api/testCaseApi';
import * as knowledgeApi from '../../knowledge/api/knowledgeApi';
import styles from './ImportSourceModal.module.css';

interface ImportSourceModalProps {
  isOpen: boolean;
  onClose: () => void;
  projectId: string;
}

type ImportSourceType = 'confluence' | 'knowledge';

export const ImportSourceModal: React.FC<ImportSourceModalProps> = ({
  isOpen,
  onClose,
  projectId,
}) => {
  const queryClient = useQueryClient();
  const [importSourceType, setImportSourceType] = useState<ImportSourceType>('confluence');
  const [formData, setFormData] = useState({
    title: '',
    confluenceUrl: '',
    confluencePageId: '',
    knowledgePageId: '',
  });

  // Fetch knowledge pages for selection
  const { data: knowledgePages = [], isLoading: isLoadingKnowledgePages } = useQuery({
    queryKey: ['knowledge-pages'],
    queryFn: () => knowledgeApi.getKnowledgePages(),
    enabled: isOpen && importSourceType === 'knowledge',
  });

  // Reset form when modal opens
  useEffect(() => {
    if (isOpen) {
      setFormData({
        title: '',
        confluenceUrl: '',
        confluencePageId: '',
        knowledgePageId: '',
      });
      setImportSourceType('confluence');
    }
  }, [isOpen]);

  // Import from Confluence mutation
  const importConfluenceMutation = useMutation({
    mutationFn: (data: { projectId: string; confluenceUrl: string; confluencePageId?: string; title?: string }) =>
      api.importFromConfluence(data),
    onSuccess: () => {
      toast.success('Источник импортирован из Confluence');
      queryClient.invalidateQueries({ queryKey: ['testCaseSources', projectId] });
      queryClient.invalidateQueries({ queryKey: ['checklistDrafts', projectId] });
      onClose();
    },
    onError: (error: Error) => {
      toast.error(`Ошибка импорта: ${error.message}`);
    },
  });

  // Import from Knowledge mutation
  const importKnowledgeMutation = useMutation({
    mutationFn: (data: { projectId: string; knowledgePageId: string; title?: string }) =>
      api.importFromKnowledge(data),
    onSuccess: () => {
      toast.success('Источник импортирован из Базы знаний');
      queryClient.invalidateQueries({ queryKey: ['testCaseSources', projectId] });
      queryClient.invalidateQueries({ queryKey: ['checklistDrafts', projectId] });
      onClose();
    },
    onError: (error: Error) => {
      toast.error(`Ошибка импорта: ${error.message}`);
    },
  });

  const handleChange = (field: string, value: string) => {
    setFormData((prev) => ({ ...prev, [field]: value }));
  };

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();

    if (importSourceType === 'confluence') {
      if (!formData.confluenceUrl.trim()) {
        toast.error('URL Confluence обязателен');
        return;
      }
      importConfluenceMutation.mutate({
        projectId,
        confluenceUrl: formData.confluenceUrl,
        confluencePageId: formData.confluencePageId || undefined,
        title: formData.title || undefined,
      });
    } else {
      if (!formData.knowledgePageId) {
        toast.error('Выберите страницу из Базы знаний');
        return;
      }
      importKnowledgeMutation.mutate({
        projectId,
        knowledgePageId: formData.knowledgePageId,
        title: formData.title || undefined,
      });
    }
  };

  const handleClose = () => {
    if (importConfluenceMutation.isPending || importKnowledgeMutation.isPending) return;
    onClose();
  };

  const isLoading = importConfluenceMutation.isPending || importKnowledgeMutation.isPending;
  const selectedKnowledgePage = knowledgePages.find(p => p.id === formData.knowledgePageId);

  if (!isOpen) return null;

  return (
    <div className={styles.overlay} onClick={handleClose}>
      <div className={styles.modal} onClick={(e) => e.stopPropagation()}>
        <h2 className={styles.title}>Импортировать источник</h2>

        {/* Source Type Selector */}
        <div className={styles.typeSelector}>
          <button
            type="button"
            className={`${styles.typeButton} ${importSourceType === 'confluence' ? styles.active : ''}`}
            onClick={() => setImportSourceType('confluence')}
          >
            <RefreshCw size={16} />
            Confluence
          </button>
          <button
            type="button"
            className={`${styles.typeButton} ${importSourceType === 'knowledge' ? styles.active : ''}`}
            onClick={() => setImportSourceType('knowledge')}
          >
            <BookOpen size={16} />
            База знаний
          </button>
        </div>

        <form onSubmit={handleSubmit}>
          <div className={styles.field}>
            <label className={styles.label}>Название</label>
            <input
              type="text"
              className={styles.input}
              value={formData.title}
              onChange={(e) => handleChange('title', e.target.value)}
              placeholder={importSourceType === 'confluence' 
                ? "Например: User Story - Авторизация" 
                : "Оставьте пустым для использования названия страницы"}
            />
          </div>

          {importSourceType === 'confluence' ? (
            <>
              <div className={styles.field}>
                <label className={styles.label}>
                  URL страницы <span className={styles.required}>*</span>
                </label>
                <input
                  type="url"
                  className={styles.input}
                  value={formData.confluenceUrl}
                  onChange={(e) => handleChange('confluenceUrl', e.target.value)}
                  placeholder="https://wiki.company.com/pages/viewpage.action?pageId=12345"
                  required
                  autoFocus
                />
              </div>

              <div className={styles.field}>
                <label className={styles.label}>Page ID</label>
                <input
                  type="text"
                  className={styles.input}
                  value={formData.confluencePageId}
                  onChange={(e) => handleChange('confluencePageId', e.target.value)}
                  placeholder="12345"
                />
              </div>
            </>
          ) : (
            <div className={styles.field}>
              <label className={styles.label}>
                Страница базы знаний <span className={styles.required}>*</span>
              </label>
              {isLoadingKnowledgePages ? (
                <div className={styles.loadingField}>
                  <Loader2 className="spin" size={16} />
                  <span>Загрузка страниц...</span>
                </div>
              ) : knowledgePages.length === 0 ? (
                <div className={styles.emptyField}>
                  <span>В базе знаний нет страниц</span>
                </div>
              ) : (
                <select
                  className={styles.select}
                  value={formData.knowledgePageId}
                  onChange={(e) => handleChange('knowledgePageId', e.target.value)}
                  required
                >
                  <option value="">Выберите страницу...</option>
                  {knowledgePages.map((page) => (
                    <option key={page.id} value={page.id}>
                      {page.title}
                    </option>
                  ))}
                </select>
              )}
              {selectedKnowledgePage && (
                <div className={styles.hint}>
                  ID: {selectedKnowledgePage.id?.slice(0, 8)}... | Статус: {selectedKnowledgePage.status}
                </div>
              )}
            </div>
          )}
        </form>

        <div className={styles.footer}>
          <button
            type="button"
            className={styles.cancelButton}
            onClick={handleClose}
            disabled={isLoading}
          >
            Отмена
          </button>
          <button
            type="submit"
            className={styles.submitButton}
            onClick={handleSubmit}
            disabled={isLoading || (importSourceType === 'knowledge' && knowledgePages.length === 0)}
          >
            {isLoading ? (
              <>
                <Loader2 size={16} className="spin" />
                <span>Импорт...</span>
              </>
            ) : (
              <>
                <Upload size={16} />
                <span>Импортировать</span>
              </>
            )}
          </button>
        </div>
      </div>
    </div>
  );
};