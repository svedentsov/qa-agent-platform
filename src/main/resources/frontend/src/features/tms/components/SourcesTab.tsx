import React, { useEffect, useRef, useState } from 'react';
import { Loader2, ExternalLink, Trash2, RefreshCw, FileText, Unlink, BookOpen, GitBranch, Link2 } from 'lucide-react';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import * as api from '../api/testCaseApi';
import { api as fileApi } from '../../../api';
import { useRouter } from '../../../hooks/useRouter';
import { SourceTypeType, GenerateDraftRequest } from '../types';
import { useTestCasesStore } from '../useTestCasesStore';
import { GenerationSettingsModal, GenerationSettings } from './GenerationSettingsModal';
import styles from './shared/SourceTraceability.module.css';

interface SourcesTabProps {
  projectId: string;
  onAttachSource?: () => void;
}

const SOURCE_TYPE_LABELS: Record<SourceTypeType, string> = {
  CONFLUENCE: 'Confluence',
  MANUAL: 'Вручную',
  FILE: 'Файл',
  KNOWLEDGE_PAGE: 'База знаний'
};

export const SourcesTab: React.FC<SourcesTabProps> = ({ projectId, onAttachSource }) => {
  const navigate = useRouter().navigate;
  const queryClient = useQueryClient();
  const { startGeneration, stopGeneration } = useTestCasesStore();
  
  // Состояние для модального окна настроек генерации
  const [isModalOpen, setIsModalOpen] = useState(false);
  const [selectedSourceId, setSelectedSourceId] = useState<string | null>(null);
  const [selectedSourceTitle, setSelectedSourceTitle] = useState<string>('');

  // Fetch sources
  const { data: sources = [], isLoading } = useQuery({
    queryKey: ['testCaseSources', projectId],
    queryFn: () => api.getSourcesByProject(projectId),
    enabled: !!projectId,
  });

  // Fetch project files
  const { data: projectFiles = [], isLoading: isLoadingFiles } = useQuery({
    queryKey: ['projectFiles', projectId],
    queryFn: async () => {
      return fileApi.getFilesByProject(projectId);
    },
    enabled: !!projectId,
  });

  // Unlink file from project mutation
  const unlinkFileMutation = useMutation({
    mutationFn: (fileId: string) => fileApi.unlinkFileFromProject(fileId),
    onSuccess: () => {
      toast.success('Файл отвязан от проекта');
      queryClient.invalidateQueries({ queryKey: ['projectFiles', projectId] });
    },
    onError: (error: Error) => {
      toast.error(`Ошибка: ${error.message}`);
    },
  });

  // Fetch test cases for each source
  const { data: sourceTestCases = {} } = useQuery({
    queryKey: ['sourceTestCases', projectId, sources],
    queryFn: async () => {
      const results: Record<string, api.TestCase[]> = {};
      for (const source of sources) {
        try {
          results[source.id] = await api.getTestCasesBySource(source.id);
        } catch {
          results[source.id] = [];
        }
      }
      return results;
    },
    enabled: !!projectId && sources.length > 0,
  });

  // Delete source mutation
  const deleteMutation = useMutation({
    mutationFn: (sourceId: string) => api.deleteSource(sourceId),
    onSuccess: () => {
      toast.success('Источник удален');
      queryClient.invalidateQueries({ queryKey: ['testCaseSources', projectId] });
      queryClient.invalidateQueries({ queryKey: ['testCaseProjects'] });
    },
    onError: (error: Error) => {
      toast.error(`Ошибка: ${error.message}`);
    },
  });

  // Ref для отслеживания polling интервала
  const pollingIntervalRef = useRef<NodeJS.Timeout | null>(null);

  // Generate test cases mutation
  const generateDraftMutation = useMutation({
    mutationFn: ({ sourceId, request }: { sourceId: string; request: GenerateDraftRequest }) => 
      api.generateDraft(sourceId, request),
    onSuccess: (_, variables) => {
      const sourceId = variables.sourceId;
      toast.success('Генерация тест-кейсов запущена');
      // Инвалидируем кэш тест-кейсов проекта для обновления вкладки "Тест-кейсы"
      queryClient.invalidateQueries({ queryKey: ['testCases', projectId] });
      
      // Запускаем polling для обновления данных каждые 3 секунды в течение 60 секунд
      let pollingCount = 0;
      const maxPollingCount = 20; // 20 * 3 сек = 60 сек
      
      if (pollingIntervalRef.current) {
        clearInterval(pollingIntervalRef.current);
      }
      
      pollingIntervalRef.current = setInterval(() => {
        pollingCount++;
        // Обновляем тест-кейсы проекта
        queryClient.invalidateQueries({ queryKey: ['testCases', projectId] });
        queryClient.invalidateQueries({ queryKey: ['sourceTestCases', projectId] });
        
        if (pollingCount >= maxPollingCount) {
          if (pollingIntervalRef.current) {
            clearInterval(pollingIntervalRef.current);
            pollingIntervalRef.current = null;
          }
          // Останавливаем состояние генерации
          stopGeneration();
        }
      }, 3000);
    },
    onError: (error: Error) => {
      toast.error(`Ошибка: ${error.message}`);
      // Останавливаем состояние генерации при ошибке
      stopGeneration();
    },
  });

  // Очищаем polling при размонтировании компонента
  useEffect(() => {
    return () => {
      if (pollingIntervalRef.current) {
        clearInterval(pollingIntervalRef.current);
      }
    };
  }, []);

  const handleDeleteSource = (sourceId: string, sourceTitle: string) => {
    if (confirm(`Удалить источник "${sourceTitle}"? Это действие нельзя отменить.`)) {
      deleteMutation.mutate(sourceId);
    }
  };

  const handleUnlinkFile = (fileId: string, fileName: string) => {
    if (confirm(`Отвязать файл "${fileName}" от проекта?`)) {
      unlinkFileMutation.mutate(fileId);
    }
  };

  const handleOpenGenerateModal = (sourceId: string) => {
    const source = sources.find(s => s.id === sourceId);
    setSelectedSourceId(sourceId);
    setSelectedSourceTitle(source?.title || 'Источник');
    setIsModalOpen(true);
  };

  const handleCloseModal = () => {
    setIsModalOpen(false);
    setSelectedSourceId(null);
    setSelectedSourceTitle('');
  };

  const handleGenerateWithSettings = (settings: GenerationSettings) => {
    if (!selectedSourceId) return;
    
    const source = sources.find(s => s.id === selectedSourceId);
    const sourceTitle = source?.title || null;
    startGeneration(selectedSourceId, sourceTitle);
    
    const request: GenerateDraftRequest = {
      testTypes: settings.testTypes,
      count: settings.count,
      priority: settings.priority,
    };
    
    generateDraftMutation.mutate({ sourceId: selectedSourceId, request });
    handleCloseModal();
  };

  const getTestCasesForSource = (sourceId: string) => {
    return sourceTestCases[sourceId] || [];
  };

  const sortedSources = React.useMemo(() => {
    return [...sources].sort((a, b) => {
      const timeA = new Date(a.createdAt).getTime();
      const timeB = new Date(b.createdAt).getTime();
      return timeB - timeA;
    });
  }, [sources]);

  const sortedFiles = React.useMemo(() => {
    return [...projectFiles].sort((a: any, b: any) => {
      const timeA = a.createdAt ? new Date(a.createdAt).getTime() : 0;
      const timeB = b.createdAt ? new Date(b.createdAt).getTime() : 0;
      return timeB - timeA;
    });
  }, [projectFiles]);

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

  const getSourceBadgeClass = (sourceType: SourceTypeType) => {
    const typeMap: Record<SourceTypeType, string> = {
      CONFLUENCE: styles.badgeInfo,
      MANUAL: styles.badgeWarning,
      FILE: styles.badgeNeutral,
      KNOWLEDGE_PAGE: styles.badgeSuccess
    };
    return typeMap[sourceType] || styles.badgePrimary;
  };

  const getSourceIcon = (sourceType: SourceTypeType) => {
    switch (sourceType) {
      case 'KNOWLEDGE_PAGE':
        return <BookOpen size={18} />;
      case 'FILE':
        return <FileText size={18} />;
      case 'CONFLUENCE':
        return <ExternalLink size={18} />;
      default:
        return <FileText size={18} />;
    }
  };

  const hasAnySources = sources.length > 0 || projectFiles.length > 0;
  const isDataLoading = isLoading || isLoadingFiles;
  const outgoingCount = sources.length + projectFiles.length;
  const incomingCount = 0;

  return (
    <div className={styles.panelWrapper}>
      <div className={styles.panel}>
      <div className={styles.header}>
        <div className={styles.titleRow}>
          <GitBranch size={20} />
          <h3 className={styles.title}>Отслеживание</h3>
        </div>
        <div className={styles.stats}>
          <span className={styles.statItem}>
            <Link2 size={14} />
            {outgoingCount} исходящих
          </span>
          <span className={styles.statItem}>
            {incomingCount} входящих
          </span>
        </div>
      </div>

      {isDataLoading ? (
        <div className={styles.stateBlock}>
          <Loader2 className="animate-spin" size={24} />
          <span>Загрузка источников...</span>
        </div>
      ) : !hasAnySources ? (
        <div 
          className={`${styles.stateBlock} ${styles.stateBlockClickable}`}
          onClick={() => onAttachSource?.()}
        >
          <GitBranch size={48} className={styles.stateIcon} />
          <p className={styles.stateTitle}>Нет связей для отслеживания</p>
          <small className={styles.stateHint}>
            Нажмите, чтобы добавить источник. Связи создаются автоматически при генерации тест-кейсов из документов или можно добавить вручную
          </small>
        </div>
      ) : (
        <div className={styles.list}>
          {sortedSources.map((source) => {
            const sourceTestCasesList = getTestCasesForSource(source.id);
            return (
              <div key={source.id} className={styles.card}>
                <div className={styles.cardMain}>
                  <div className={styles.cardIcon}>
                    {getSourceIcon(source.sourceType)}
                  </div>
                  <div className={styles.cardContent}>
                    <div className={styles.cardTitle}>{source.title}</div>
                    <div className={styles.cardMeta}>
                      <span className={`${styles.badge} ${getSourceBadgeClass(source.sourceType)}`}>
                        {SOURCE_TYPE_LABELS[source.sourceType] || source.sourceType}
                      </span>
                      <span className={styles.metaText}>
                        {formatDate(source.createdAt)}
                      </span>
                      {source.confluenceUrl && (
                        <a
                          href={source.confluenceUrl}
                          target="_blank"
                          rel="noopener noreferrer"
                          className={styles.metaLink}
                        >
                          <ExternalLink size={12} />
                          Открыть
                        </a>
                      )}
                    </div>
                    {sourceTestCasesList.length > 0 && (
                      <div className={styles.metaPills}>
                        {sourceTestCasesList.map((tc) => (
                          <span
                            key={tc.id}
                            className={styles.metaPill}
                            onClick={() => navigate(`/tms/test-cases/${tc.id}`)}
                          >
                            #{tc.id.slice(0, 6)} {tc.title}
                          </span>
                        ))}
                      </div>
                    )}
                  </div>
                </div>
                <div className={styles.actions}>
                  <button
                    className={styles.actionBtn}
                    onClick={() => handleOpenGenerateModal(source.id)}
                    disabled={generateDraftMutation.isPending}
                    title="Настройки генерации"
                  >
                    <RefreshCw size={14} />
                  </button>
                  <button
                    className={`${styles.actionBtn} ${styles.actionBtnDanger}`}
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

          {sortedFiles.map((file: any) => (
            <div key={`file-${file.id}`} className={styles.card}>
              <div className={styles.cardMain}>
                <div className={styles.cardIcon}>
                  <FileText size={18} />
                </div>
                <div className={styles.cardContent}>
                  <div className={styles.cardTitle}>
                    {file.fileName || file.title || 'Без названия'}
                  </div>
                  <div className={styles.cardMeta}>
                    <span className={`${styles.badge} ${styles.badgeNeutral}`}>Файл</span>
                    <span className={styles.metaText}>
                      {file.createdAt ? formatDate(file.createdAt) : '—'}
                    </span>
                    {file.fileSize && (
                      <span className={styles.metaText}>
                        {(file.fileSize / 1024).toFixed(1)} KB
                      </span>
                    )}
                  </div>
                </div>
              </div>
              <div className={styles.actions}>
                <button
                  className={`${styles.actionBtn} ${styles.actionBtnDanger}`}
                  onClick={() => handleUnlinkFile(file.id, file.fileName || file.title || 'Без названия')}
                  disabled={unlinkFileMutation.isPending}
                  title="Отвязать от проекта"
                >
                  <Unlink size={14} />
                </button>
              </div>
            </div>
          ))}
        </div>
      )}

      {hasAnySources && (
        <button
          className={styles.addBtn}
          onClick={() => onAttachSource?.()}
        >
          Прикрепить источник
        </button>
      )}
      </div>

      <GenerationSettingsModal
        isOpen={isModalOpen}
        onClose={handleCloseModal}
        onGenerate={handleGenerateWithSettings}
        sourceTitle={selectedSourceTitle}
        isGenerating={generateDraftMutation.isPending}
      />
    </div>
  );
};
