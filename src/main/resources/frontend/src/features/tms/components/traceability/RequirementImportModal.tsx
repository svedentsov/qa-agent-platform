import React, { useEffect, useMemo, useState } from 'react';
import { BookOpen, FileText, Loader2, RefreshCw, Sparkles } from 'lucide-react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import * as knowledgeApi from '../../../knowledge/api/knowledgeApi';
import { api as fileApi } from '../../../../api';
import { extractAndMatch, ExtractRequest } from '../../api/requirementsApi';
import { ModalOverlay, Button } from '../../../../components';
import styles from '../ImportSourceModal.module.css';

interface RequirementImportModalProps {
  isOpen: boolean;
  onClose: () => void;
  projectId: string;
  onImportComplete?: () => void;
  onExtractStart?: () => void;
}

export const RequirementImportModal: React.FC<RequirementImportModalProps> = ({
  isOpen,
  onClose,
  projectId,
  onImportComplete,
  onExtractStart
}) => {
  const queryClient = useQueryClient();
  const [selectedPageIds, setSelectedPageIds] = useState<string[]>([]);
  const [selectedFileIds, setSelectedFileIds] = useState<string[]>([]);
  const [isExtracting, setIsExtracting] = useState(false);

  // Reset state on open
  useEffect(() => {
    if (isOpen) {
      setSelectedPageIds([]);
      setSelectedFileIds([]);
      setIsExtracting(false);
    }
  }, [isOpen]);

  // Fetch knowledge pages
  const knowledgeQuery = useQuery({
    queryKey: ['knowledge-pages-for-requirements'],
    queryFn: () => knowledgeApi.getKnowledgePages(),
    enabled: isOpen
  });

  // Fetch files
  const filesQuery = useQuery({
    queryKey: ['files-for-requirements'],
    queryFn: async () => {
      const response = await fileApi.getFiles({ page: 0, size: 100, sort: 'createdAt', direction: 'DESC', query: '' });
      const page = (response as any)?.data ?? response;
      return page?.content ?? [];
    },
    enabled: isOpen
  });

  const availablePages = useMemo(() => knowledgeQuery.data || [], [knowledgeQuery.data]);
  const availableFiles = useMemo(() => filesQuery.data || [], [filesQuery.data]);

  // Extract requirements mutation
  const extractMutation = useMutation({
    mutationFn: async (request: ExtractRequest) => {
      return extractAndMatch(request);
    },
    onSuccess: () => {
      toast.success('Извлечение требований запущено');
      queryClient.invalidateQueries({ queryKey: ['projectRequirements', projectId] });
      queryClient.invalidateQueries({ queryKey: ['requirements', projectId] });
      queryClient.invalidateQueries({ queryKey: ['traceabilityMatrix', projectId] });
      queryClient.invalidateQueries({ queryKey: ['coverageStats', projectId] });
      queryClient.invalidateQueries({ queryKey: ['requirementLinks', projectId] });
      onImportComplete?.();
      onClose();
    },
    onError: (error: Error) => {
      toast.error(`Ошибка извлечения: ${error.message}`);
      setIsExtracting(false);
    }
  });

  const handleExtract = async () => {
    if (selectedPageIds.length === 0 && selectedFileIds.length === 0) {
      toast.error('Выберите страницы или файлы для извлечения требований');
      return;
    }

    // Сохраняем выбранные элементы перед закрытием
    const pagesToProcess = selectedPageIds.map(pageId => 
      availablePages.find((p: any) => p.id === pageId)
    ).filter(Boolean);
    
    const filesToProcess = selectedFileIds.map(fileId => 
      availableFiles.find((f: any) => f.id === fileId)
    ).filter(Boolean);

    // Закрываем модальное окно и уведомляем о начале извлечения
    onExtractStart?.();
    onClose();

    // Запускаем извлечение в фоне
    const processExtraction = async () => {
      // Process each selected page
      for (const page of pagesToProcess) {
        if (page) {
          const request: ExtractRequest = {
            projectId,
            documentTitle: page.title,
            documentContent: page.content || '',
            sourceType: 'KNOWLEDGE_BASE',
            sourceId: page.id,
            sourceReference: page.title
          };
          try {
            await extractMutation.mutateAsync(request);
          } catch (e) {
            console.error('Failed to extract from page:', page.id, e);
          }
        }
      }

      // Process each selected file
      for (const file of filesToProcess) {
        if (file) {
          const request: ExtractRequest = {
            projectId,
            documentTitle: file.fileName || file.title || 'Untitled',
            documentContent: '', // File content will be processed on backend
            sourceType: 'FILE',
            sourceId: file.id,
            sourceReference: file.fileName || file.title
          };
          try {
            await extractMutation.mutateAsync(request);
          } catch (e) {
            console.error('Failed to extract from file:', file.id, e);
          }
        }
      }

      toast.success('Извлечение требований завершено');
      onImportComplete?.();
    };

    processExtraction();
  };

  const handleClose = () => {
    if (isExtracting || extractMutation.isPending) return;
    onClose();
  };

  const isLoading = isExtracting || extractMutation.isPending;
  const totalSelected = selectedPageIds.length + selectedFileIds.length;

  return (
    <ModalOverlay
      isOpen={isOpen}
      onClose={handleClose}
      title="Импорт требований"
      hideClose
    >
      <div style={{ marginBottom: '16px' }}>
        <p style={{ color: '#6b7280', fontSize: '14px' }}>
          Выберите источники для извлечения требований. AI-агент проанализирует содержимое и создаст требования с привязкой к тест-кейсам.
        </p>
      </div>

      {/* Knowledge Pages */}
      <div className={styles.field}>
        <label className={styles.label}>
          <BookOpen size={16} style={{ marginRight: '6px' }} />
          Страницы базы знаний
        </label>
        {knowledgeQuery.isLoading ? (
          <div className={styles.loadingField}>
            <Loader2 className="spin" size={16} />
            <span>Загрузка страниц...</span>
          </div>
        ) : knowledgeQuery.isError ? (
          <div className={styles.emptyField}>
            <span>Ошибка загрузки страниц</span>
            <Button variant="secondary" size="small" onClick={() => knowledgeQuery.refetch()} style={{ marginTop: '8px' }}>
              Повторить
            </Button>
          </div>
        ) : availablePages.length === 0 ? (
          <div className={styles.emptyField}>
            <span>Нет доступных страниц</span>
          </div>
        ) : (
          <div className={styles.fileList} role="list">
            {availablePages.map((page: any) => {
              const isChecked = selectedPageIds.includes(page.id);
              return (
                <label key={page.id} className={styles.fileItem}>
                  <input
                    type="checkbox"
                    className={styles.fileCheckbox}
                    checked={isChecked}
                    onChange={(e) => {
                      const next = new Set(selectedPageIds);
                      if (e.target.checked) {
                        next.add(page.id);
                      } else {
                        next.delete(page.id);
                      }
                      setSelectedPageIds(Array.from(next));
                    }}
                  />
                  <span className={styles.fileName}>{page.title}</span>
                  {page.status && (
                    <span className={styles.fileMeta}>{page.status}</span>
                  )}
                </label>
              );
            })}
          </div>
        )}
      </div>

      {/* Files */}
      <div className={styles.field}>
        <label className={styles.label}>
          <FileText size={16} style={{ marginRight: '6px' }} />
          Файлы
        </label>
        {filesQuery.isLoading ? (
          <div className={styles.loadingField}>
            <Loader2 className="spin" size={16} />
            <span>Загрузка файлов...</span>
          </div>
        ) : filesQuery.isError ? (
          <div className={styles.emptyField}>
            <span>Ошибка загрузки файлов</span>
            <Button variant="secondary" size="small" onClick={() => filesQuery.refetch()} style={{ marginTop: '8px' }}>
              Повторить
            </Button>
          </div>
        ) : availableFiles.length === 0 ? (
          <div className={styles.emptyField}>
            <span>Нет доступных файлов</span>
          </div>
        ) : (
          <div className={styles.fileList} role="list">
            {availableFiles.map((file: any) => {
              const isChecked = selectedFileIds.includes(file.id);
              return (
                <label key={file.id} className={styles.fileItem}>
                  <input
                    type="checkbox"
                    className={styles.fileCheckbox}
                    checked={isChecked}
                    onChange={(e) => {
                      const next = new Set(selectedFileIds);
                      if (e.target.checked) {
                        next.add(file.id);
                      } else {
                        next.delete(file.id);
                      }
                      setSelectedFileIds(Array.from(next));
                    }}
                  />
                  <span className={styles.fileName}>{file.fileName || file.title}</span>
                  {file.fileSize && (
                    <span className={styles.fileMeta}>
                      {(file.fileSize / 1024).toFixed(1)} KB
                    </span>
                  )}
                </label>
              );
            })}
          </div>
        )}
      </div>

      {totalSelected > 0 && (
        <div className={styles.hint}>
          Выбрано источников: {totalSelected}
        </div>
      )}

      <div className={styles.footer}>
        <Button variant="secondary" onClick={handleClose} disabled={isLoading}>
          Отменить
        </Button>
        <Button
          variant="primary"
          onClick={handleExtract}
          disabled={isLoading || totalSelected === 0}
          icon={isLoading ? <Loader2 size={16} className="spin" /> : <Sparkles size={16} />}
        >
          {isLoading ? 'Извлечение...' : 'Извлечь требования'}
        </Button>
      </div>
    </ModalOverlay>
  );
};

export default RequirementImportModal;