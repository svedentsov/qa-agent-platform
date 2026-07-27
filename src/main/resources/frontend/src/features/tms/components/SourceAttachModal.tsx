import React, { useEffect, useMemo, useState } from 'react';
import { BookOpen, FileText, Link2, Loader2, RefreshCw } from 'lucide-react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import * as api from '../api/testCaseApi';
import * as knowledgeApi from '../../knowledge/api/knowledgeApi';
import * as traceabilityApi from '../api/traceabilityApi';
import { api as fileApi } from '../../../api';
import { ModalOverlay, Button } from '../../../components';
import { FileDto, KnowledgePage, Page } from '../../../types';
import { excludeLinkedKnowledgePages } from './traceabilitySelection';
import styles from './ImportSourceModal.module.css';

interface SourceAttachModalProps {
  isOpen: boolean;
  onClose: () => void;
  title?: string;
  projectId?: string;
  testCaseId?: string;
  allowConfluence?: boolean;
  allowKnowledge?: boolean;
  allowFiles?: boolean;
  fileScope?: 'all' | 'unlinked';
}

type SourceType = 'confluence' | 'knowledge';
type SelectableKnowledgePage = KnowledgePage & { id: string };

const hasKnowledgePageId = (page: KnowledgePage): page is SelectableKnowledgePage => {
  return typeof page.id === 'string' && page.id.trim().length > 0;
};

export const SourceAttachModal: React.FC<SourceAttachModalProps> = ({
  isOpen,
  onClose,
  title = 'Добавить источники',
  projectId,
  testCaseId,
  allowConfluence = false,
  allowKnowledge = true,
  allowFiles = true,
  fileScope = 'all'
}) => {
  const queryClient = useQueryClient();
  const availableTypes = useMemo<SourceType[]>(() => {
    const types: SourceType[] = [];
    if (allowConfluence) types.push('confluence');
    if (allowKnowledge || allowFiles) types.push('knowledge');
    return types;
  }, [allowConfluence, allowKnowledge, allowFiles]);

  const getDefaultSourceType = () => {
    if (allowKnowledge || allowFiles) return 'knowledge';
    return availableTypes[0] || 'confluence';
  };

  const [sourceType, setSourceType] = useState<SourceType>(getDefaultSourceType());
  const [formData, setFormData] = useState({
    confluenceUrl: '',
    confluencePageId: '',
    fileIds: [] as string[],
    knowledgePageIds: [] as string[]
  });

  useEffect(() => {
    if (isOpen) {
      setSourceType(getDefaultSourceType());
      setFormData({
        confluenceUrl: '',
        confluencePageId: '',
        fileIds: [],
        knowledgePageIds: []
      });
    }
  }, [isOpen, availableTypes, allowKnowledge, allowFiles]);

  const knowledgeQuery = useQuery<KnowledgePage[]>({
    queryKey: ['knowledge-pages', projectId ? 'project' : 'testcase'],
    queryFn: () => knowledgeApi.getKnowledgePages(),
    enabled: isOpen && sourceType === 'knowledge' && allowKnowledge
  });

  const filesQuery = useQuery<FileDto[]>({
    queryKey: ['files-for-attach', fileScope],
    queryFn: async () => {
      const page: Page<FileDto> = await fileApi.getFiles({ page: 0, size: 100, sort: 'createdAt', direction: 'DESC', query: '' });
      return page.content;
    },
    enabled: isOpen && sourceType === 'knowledge' && allowFiles
  });

  const testCaseLinksQuery = useQuery<traceabilityApi.TraceabilityLinkDto[]>({
    queryKey: ['traceability', 'test-case', testCaseId],
    queryFn: () => traceabilityApi.getTestCaseLinks(testCaseId!),
    enabled: isOpen && sourceType === 'knowledge' && Boolean(testCaseId)
  });

  const availableFiles = useMemo(() => {
    const files = filesQuery.data || [];
    if (fileScope === 'unlinked') {
      return files.filter((file) => !file.projectId);
    }
    return files;
  }, [filesQuery.data, fileScope]);

  const availablePages = useMemo(() => {
    const pages = (knowledgeQuery.data || []).filter(hasKnowledgePageId);
    if (!testCaseId) {
      return pages;
    }
    return excludeLinkedKnowledgePages(pages, testCaseLinksQuery.data || []);
  }, [knowledgeQuery.data, testCaseId, testCaseLinksQuery.data]);
  const hasKnowledgeOptions = (allowKnowledge && availablePages.length > 0) || (allowFiles && availableFiles.length > 0);

  const importConfluenceMutation = useMutation({
    mutationFn: (data: { projectId: string; confluenceUrl: string; confluencePageId?: string }) =>
      api.importFromConfluence(data),
    onSuccess: () => {
      toast.success('Источник импортирован из Confluence');
      queryClient.invalidateQueries({ queryKey: ['testCaseSources', projectId] });
      onClose();
    },
    onError: (error: Error) => {
      toast.error(`Ошибка импорта: ${error.message}`);
    }
  });

  const addKnowledgeSourcesMutation = useMutation({
    mutationFn: async ({ pageIds, fileIds }: { pageIds: string[]; fileIds: string[] }) => {
      if (projectId) {
        const pagePromises = pageIds.map((pageId) =>
          api.importFromKnowledge({ projectId, knowledgePageId: pageId })
        );
        const filePromises = fileIds.map((fileId) => fileApi.linkFileToProject(fileId, projectId));
        await Promise.all([...pagePromises, ...filePromises]);
        return;
      }
      if (testCaseId) {
        const pagePromises = pageIds.map((pageId) =>
          traceabilityApi.linkTestCaseToKnowledgePage(testCaseId, pageId, 'DERIVED_FROM', 'manual')
        );
        const filePromises = fileIds.map((fileId) =>
          traceabilityApi.linkTestCaseToFile(testCaseId, fileId, 'DERIVED_FROM', 'manual')
        );
        await Promise.all([...pagePromises, ...filePromises]);
      }
    },
    onSuccess: (_, payload) => {
      const total = payload.pageIds.length + payload.fileIds.length;
      if (total > 0) {
        toast.success(total === 1 ? 'Источник добавлен' : `Источники добавлены: ${total}`);
      }
      if (projectId) {
        queryClient.invalidateQueries({ queryKey: ['testCaseSources', projectId] });
        queryClient.invalidateQueries({ queryKey: ['projectFiles', projectId] });
        queryClient.invalidateQueries({ queryKey: ['available-files'] });
      }
      if (testCaseId) {
        queryClient.invalidateQueries({ queryKey: ['traceability', 'test-case', testCaseId] });
        queryClient.invalidateQueries({ queryKey: ['traceability', 'count'] });
      }
      onClose();
    },
    onError: (error: Error) => {
      toast.error(`Ошибка добавления: ${error.message}`);
    }
  });

  const handleChange = (field: string, value: string | string[]) => {
    setFormData((prev) => ({ ...prev, [field]: value }));
  };

  const handleSubmit = (e?: React.FormEvent) => {
    if (e) e.preventDefault();

    if (sourceType === 'confluence') {
      if (!projectId) {
        toast.error('Проект не выбран');
        return;
      }
      if (!formData.confluenceUrl.trim()) {
        toast.error('URL Confluence обязателен');
        return;
      }
      importConfluenceMutation.mutate({
        projectId,
        confluenceUrl: formData.confluenceUrl,
        confluencePageId: formData.confluencePageId || undefined
      });
      return;
    }

    if (sourceType === 'knowledge') {
      const pageIds = formData.knowledgePageIds;
      const fileIds = formData.fileIds;
      if (pageIds.length === 0 && fileIds.length === 0) {
        toast.error('Выберите страницы или файлы');
        return;
      }
      if (!projectId && !testCaseId) {
        toast.error('Контекст привязки не задан');
        return;
      }
      addKnowledgeSourcesMutation.mutate({ pageIds, fileIds });
    }
  };

  const handleClose = () => {
    if (importConfluenceMutation.isPending || addKnowledgeSourcesMutation.isPending) return;
    onClose();
  };

  const isLoading = importConfluenceMutation.isPending || addKnowledgeSourcesMutation.isPending;
  const filesErrorMessage = filesQuery.error instanceof Error ? filesQuery.error.message : 'Ошибка загрузки файлов';
  const knowledgeErrorMessage = knowledgeQuery.error instanceof Error ? knowledgeQuery.error.message : 'Ошибка загрузки страниц';

  return (
    <ModalOverlay
      isOpen={isOpen}
      onClose={handleClose}
      title={title}
      headerActions={(
        <div className={`${styles.typeSelector} ${styles.typeSelectorHeader}`}>
          {allowConfluence && (
            <button
              type="button"
              className={`${styles.typeButton} ${sourceType === 'confluence' ? styles.active : ''}`}
              onClick={() => setSourceType('confluence')}
            >
              <RefreshCw size={16} />
              Confluence
            </button>
          )}
          {(allowKnowledge || allowFiles) && (
            <button
              type="button"
              className={`${styles.typeButton} ${sourceType === 'knowledge' ? styles.active : ''}`}
              onClick={() => setSourceType('knowledge')}
            >
              <BookOpen size={16} />
              База знаний
            </button>
          )}
        </div>
      )}
      hideClose
    >
      <form onSubmit={handleSubmit}>
        {sourceType === 'confluence' && (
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
        )}

        {sourceType === 'knowledge' && (
          <>
            {allowKnowledge && (
              <div className={styles.field}>
                <label className={styles.label}>
                  Страницы <span className={styles.required}>*</span>
                </label>
                {knowledgeQuery.isLoading || (Boolean(testCaseId) && testCaseLinksQuery.isLoading) ? (
                  <div className={styles.loadingField}>
                    <Loader2 className="spin" size={16} />
                    <span>Загрузка страниц...</span>
                  </div>
                ) : knowledgeQuery.isError ? (
                  <div className={styles.emptyField}>
                    <span>{knowledgeErrorMessage}</span>
                    <Button
                      variant="secondary"
                      size="small"
                      onClick={() => knowledgeQuery.refetch()}
                      style={{ marginTop: '8px' }}
                    >
                      Повторить
                    </Button>
                  </div>
                ) : availablePages.length === 0 ? (
                  <div className={styles.emptyField}>
                    <span>Нет доступных страниц</span>
                  </div>
                ) : (
                  <div className={styles.fileList} role="list">
                    {availablePages.map((page) => {
                      const isChecked = formData.knowledgePageIds.includes(page.id);
                      return (
                        <label key={page.id} className={styles.fileItem}>
                          <input
                            type="checkbox"
                            className={styles.fileCheckbox}
                            checked={isChecked}
                            onChange={(e) => {
                              const next = new Set(formData.knowledgePageIds);
                              if (e.target.checked) {
                                next.add(page.id);
                              } else {
                                next.delete(page.id);
                              }
                              handleChange('knowledgePageIds', Array.from(next));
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
            )}

            {allowFiles && (
              <div className={styles.field}>
                <label className={styles.label}>
                  Файлы <span className={styles.required}>*</span>
                </label>
                {filesQuery.isLoading ? (
                  <div className={styles.loadingField}>
                    <Loader2 className="spin" size={16} />
                    <span>Загрузка файлов...</span>
                  </div>
                ) : filesQuery.isError ? (
                  <div className={styles.emptyField}>
                    <span>{filesErrorMessage}</span>
                    <Button
                      variant="secondary"
                      size="small"
                      onClick={() => filesQuery.refetch()}
                      style={{ marginTop: '8px' }}
                    >
                      Повторить
                    </Button>
                  </div>
                ) : availableFiles.length === 0 ? (
                  <div className={styles.emptyField}>
                    <span>Нет доступных файлов</span>
                  </div>
                ) : (
                  <div className={styles.fileList} role="list">
                    {availableFiles.map((file) => {
                      const isChecked = formData.fileIds.includes(file.id);
                      return (
                        <label key={file.id} className={styles.fileItem}>
                          <input
                            type="checkbox"
                            className={styles.fileCheckbox}
                            checked={isChecked}
                            onChange={(e) => {
                              const next = new Set(formData.fileIds);
                              if (e.target.checked) {
                                next.add(file.id);
                              } else {
                                next.delete(file.id);
                              }
                              handleChange('fileIds', Array.from(next));
                            }}
                          />
                          <span className={styles.fileName}>{file.fileName || 'Без названия'}</span>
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
            )}

            {(formData.knowledgePageIds.length > 0 || formData.fileIds.length > 0) && (
              <div className={styles.hint}>
                Выбрано источников: {formData.knowledgePageIds.length + formData.fileIds.length}
              </div>
            )}
          </>
        )}
      </form>

      <div className={styles.footer}>
        <Button
          variant="secondary"
          onClick={handleClose}
          disabled={isLoading}
        >
          Отменить
        </Button>
        <Button
          variant="primary"
          onClick={handleSubmit}
          disabled={
            isLoading ||
            (sourceType === 'knowledge' && !hasKnowledgeOptions)
          }
          icon={isLoading ? <Loader2 size={16} className="spin" /> : <Link2 size={16} />}
        >
          Добавить
        </Button>
      </div>
    </ModalOverlay>
  );
};

export default SourceAttachModal;
