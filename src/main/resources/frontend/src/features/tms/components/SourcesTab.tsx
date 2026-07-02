import React, { useEffect, useRef, useState, useMemo } from 'react';
import { Loader2, ExternalLink, Trash2, RefreshCw, FileText, Unlink, BookOpen, GitBranch, Link2, BarChart3, Sparkles, X, MessageSquare, FileSearch, ArrowLeft, ChevronUp, ChevronDown } from 'lucide-react';
import { TableToolbarButton } from '../../../components/table-toolbar/atoms/TableToolbarButton';
import { SectionHeader } from '../../../components/containers';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import * as api from '../api/testCaseApi';
import * as traceabilityApi from '../api/traceabilityApi';
import { TraceabilityLinkDto, LinkConfidenceResult, evaluateLinkConfidence } from '../api/traceabilityApi';
import { api as fileApi } from '../../../api';
import { useRouter } from '../../../hooks/useRouter';
import { FileDto } from '../../../types';
import { SourceTypeType, GenerateDraftRequest, TestCase } from '../types';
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
  const { startGeneration, stopGeneration, generation } = useTestCasesStore();
  
  // Состояние для модального окна настроек генерации
  const [isModalOpen, setIsModalOpen] = useState(false);
  const [selectedSourceId, setSelectedSourceId] = useState<string | null>(null);
  const [selectedSourceTitle, setSelectedSourceTitle] = useState<string>('');
  
  // Состояние для оценки уверенности связей
  const [evaluatingLinkId, setEvaluatingLinkId] = useState<string | null>(null);
  const [evaluationResults, setEvaluationResults] = useState<Map<string, LinkConfidenceResult>>(new Map());
  const [selectedEvaluation, setSelectedEvaluation] = useState<LinkConfidenceResult | null>(null);
  const [selectedSourceForPanel, setSelectedSourceForPanel] = useState<{ id: string; title: string } | null>(null);

  // Fetch sources
  const { data: sources = [], isLoading } = useQuery({
    queryKey: ['testCaseSources', projectId],
    queryFn: () => api.getSourcesByProject(projectId),
    enabled: !!projectId,
  });

  // Fetch project files
  const { data: projectFiles = [], isLoading: isLoadingFiles } = useQuery<FileDto[]>({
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
      const results: Record<string, TestCase[]> = {};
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

  // Fetch traceability links for the project
  const { data: traceabilityLinks = [], refetch: refetchLinks } = useQuery({
    queryKey: ['traceabilityLinks', projectId],
    queryFn: () => traceabilityApi.getProjectLinks(projectId),
    enabled: !!projectId,
  });

  // Group links by source/document
  const linksBySource = useMemo(() => {
    const map: Record<string, TraceabilityLinkDto[]> = {};
    traceabilityLinks.forEach(link => {
      // Группируем по targetEntityId (документ/источник)
      const sourceId = link.targetEntityId;
      if (!map[sourceId]) {
        map[sourceId] = [];
      }
      map[sourceId].push(link);
    });
    return map;
  }, [traceabilityLinks]);

  // Восстановление результатов оценки из данных связи при загрузке
  useEffect(() => {
    if (traceabilityLinks && traceabilityLinks.length > 0) {
      const results = new Map<string, LinkConfidenceResult>();
      traceabilityLinks.forEach(link => {
        // Если у связи есть context (проведена оценка), восстанавливаем результат
        if (link.context) {
          results.set(link.id, {
            linkId: link.id,
            confidence: link.confidence ?? 0,
            suggestedLinkType: link.context.suggestedLinkType || 'RELATED',
            reason: link.context.reason || 'Оценка загружена из базы данных',
            evidence: link.context.evidence || null
          });
        }
      });
      setEvaluationResults(results);
    }
  }, [traceabilityLinks]);

  // Оценка уверенности связи
  const handleEvaluateConfidence = async (linkId: string, sourceInfo: { id: string; title: string }) => {
    setEvaluatingLinkId(linkId);
    try {
      const result = await evaluateLinkConfidence(linkId);
      setEvaluationResults(prev => new Map(prev).set(linkId, result));
      setSelectedEvaluation(result);
      setSelectedSourceForPanel(sourceInfo);
      refetchLinks();
    } catch (error) {
      toast.error('Ошибка оценки уверенности');
    } finally {
      setEvaluatingLinkId(null);
    }
  };

  // Открыть боковую панель с результатом оценки
  const handleShowEvaluation = (linkId: string, sourceInfo: { id: string; title: string }) => {
    const result = evaluationResults.get(linkId);
    if (result) {
      setSelectedEvaluation(result);
      setSelectedSourceForPanel(sourceInfo);
    }
  };

  // Получить цвет уверенности
  const getConfidenceColor = (confidence: number) => {
    if (confidence >= 0.7) return '#10b981';
    if (confidence >= 0.4) return '#f59e0b';
    return '#ef4444';
  };

  // Получить метку типа связи на русском
  const getLinkTypeLabelRu = (linkType: string) => {
    const labels: Record<string, string> = {
      'COVERS': 'Покрывает',
      'VALIDATES': 'Проверяет',
      'DERIVED_FROM': 'Создан на основе',
      'REFERENCES': 'Ссылается на',
      'RELATED_TO': 'Связан с',
      'PARTIALLY_COVERS': 'Частично покрывает',
      'NONE': 'Нет связи'
    };
    return labels[linkType] || linkType;
  };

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

  // Ref для отслеживания polling интервала и таймаута остановки генерации
  const pollingIntervalRef = useRef<NodeJS.Timeout | null>(null);
  const stopGenerationTimeoutRef = useRef<NodeJS.Timeout | null>(null);

  // Generate test cases mutation
  const generateDraftMutation = useMutation({
    mutationFn: ({ sourceId, request }: { sourceId: string; request: GenerateDraftRequest }) => 
      api.generateDraft(sourceId, request),
    onSuccess: (_, variables) => {
      const sourceId = variables.sourceId;
      toast.success('Генерация тест-кейсов запущена');
      // Инвалидируем кэш тест-кейсов проекта для обновления вкладки "Тест-кейсы"
      queryClient.invalidateQueries({ queryKey: ['testCases', projectId] });
      
      // Запускаем polling для обновления данных каждые 2 секунды в течение 30 секунд
      let pollingCount = 0;
      const maxPollingCount = 15; // 15 * 2 сек = 30 сек
      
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
      }, 2000);
      
      // Останавливаем пульсацию через 10 секунд после запуска (генерация обычно завершается быстро)
      stopGenerationTimeoutRef.current = setTimeout(() => {
        stopGeneration();
      }, 10000);
    },
    onError: (error: Error) => {
      toast.error(`Ошибка: ${error.message}`);
      // Останавливаем состояние генерации при ошибке
      stopGeneration();
    },
  });

  // Очищаем polling и таймауты при размонтировании компонента
  useEffect(() => {
    return () => {
      if (pollingIntervalRef.current) {
        clearInterval(pollingIntervalRef.current);
      }
      if (stopGenerationTimeoutRef.current) {
        clearTimeout(stopGenerationTimeoutRef.current);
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
    return [...projectFiles].sort((a, b) => {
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
            const sourceLinks = linksBySource[source.id] || [];
            // Берём первую связь для отображения оценки (или можно агрегировать)
            const primaryLink = sourceLinks[0];
            const hasEvaluation = primaryLink && evaluationResults.has(primaryLink.id);
            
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
                            onClick={() => navigate(`/tms/${tc.id}/edit`)}
                          >
                            #{tc.id.slice(0, 6)} {tc.title}
                          </span>
                        ))}
                      </div>
                    )}
                  </div>
                </div>
                <div className={styles.cardActions}>
                  {/* Отображение уверенности - показываем если есть оценка */}
                  {primaryLink && primaryLink.context && primaryLink.confidence !== undefined && (
                    <div className={styles.confidenceDisplay} title={`Уверенность: ${Math.round(primaryLink.confidence * 100)}%`}>
                      <div 
                        className={styles.confidenceMiniBar}
                        style={{ 
                          backgroundColor: primaryLink.confidence >= 0.7 ? '#10b981' : primaryLink.confidence >= 0.4 ? '#f59e0b' : '#ef4444'
                        }}
                      />
                      <span className={styles.confidenceMiniValue}>{Math.round(primaryLink.confidence * 100)}%</span>
                    </div>
                  )}
                  
                  <div className={styles.actions}>
                    {/* Кнопка оценки уверенности / просмотра отчёта */}
                    {primaryLink && (
                      <>
                        {hasEvaluation ? (
                          <>
                            <button
                              className={styles.actionBtn}
                              onClick={() => handleShowEvaluation(primaryLink.id, { id: source.id, title: source.title })}
                              title="Просмотреть отчёт об оценке"
                              style={{ color: '#10b981', borderColor: '#10b98140' }}
                            >
                              <BarChart3 size={14} />
                            </button>
                            <button
                              className={styles.actionBtn}
                              onClick={() => handleEvaluateConfidence(primaryLink.id, { id: source.id, title: source.title })}
                              disabled={evaluatingLinkId === primaryLink.id}
                              title="Переоценить уверенность связи"
                            >
                              {evaluatingLinkId === primaryLink.id ? (
                                <Loader2 size={14} className="animate-spin" />
                              ) : (
                                <RefreshCw size={14} />
                              )}
                            </button>
                          </>
                        ) : (
                          <button
                            className={`${styles.actionBtn} ai-action-btn`}
                            onClick={() => handleEvaluateConfidence(primaryLink.id, { id: source.id, title: source.title })}
                            disabled={evaluatingLinkId === primaryLink.id}
                            title="Оценить уверенность связи"
                          >
                            {evaluatingLinkId === primaryLink.id ? (
                              <Loader2 size={14} className="animate-spin" />
                            ) : (
                              <Sparkles size={14} />
                            )}
                          </button>
                        )}
                      </>
                    )}
                    <TableToolbarButton
                       icon={generation.isGenerating && generation.sourceId === source.id ? <Loader2 size={14} className="animate-spin" /> : <RefreshCw size={14} />}
                       variant="ai"
                       loading={generation.isGenerating && generation.sourceId === source.id}
                       onClick={() => handleOpenGenerateModal(source.id)}
                       disabled={generateDraftMutation.isPending}
                       tooltip="Настройки генерации"
                     />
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
              </div>
            );
          })}

          {sortedFiles.map((file) => (
            <div key={`file-${file.id}`} className={styles.card}>
              <div className={styles.cardMain}>
                <div className={styles.cardIcon}>
                  <FileText size={18} />
                </div>
                <div className={styles.cardContent}>
                  <div className={styles.cardTitle}>
                    {file.fileName || 'Без названия'}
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
                  onClick={() => handleUnlinkFile(file.id, file.fileName || 'Без названия')}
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

      {/* Боковая панель отчёта об оценке связи */}
      {selectedEvaluation && selectedSourceForPanel && (
        <div className={styles.detailPanel}>
          <div className={styles.detailPanelHeader}>
            <button
              className={`${styles.button} ${styles.buttonSecondary}`}
              aria-label="Назад"
              style={{ fontSize: 0 }}
              onClick={() => {
                setSelectedEvaluation(null);
                setSelectedSourceForPanel(null);
              }}
            >
              <ArrowLeft size={14} />
              <span style={{ fontSize: '14px' }}>Назад</span>
              Назад
            </button>
          </div>

          <div className={styles.detailHeader}>
            <h2 className={styles.detailTitle}>Отчёт об оценке связи</h2>
            <div className={styles.detailMeta}>
              <span style={{ color: '#6b7280' }}>{selectedSourceForPanel.title}</span>
            </div>
          </div>

          {/* Уверенность */}
          <div className={styles.detailSection}>
            <SectionHeader 
              title="Уверенность связи" 
              icon={<BarChart3 size={16} />} 
              variant="bordered" 
              spacing="compact" 
            />
            <div className={styles.confidenceRow}>
              <div className={styles.confidenceBarLarge}>
                <div 
                  className={styles.confidenceFill}
                  style={{ 
                    width: `${selectedEvaluation.confidence * 100}%`,
                    backgroundColor: getConfidenceColor(selectedEvaluation.confidence)
                  }}
                />
              </div>
              <span 
                className={styles.confidenceValueLarge}
                style={{ color: getConfidenceColor(selectedEvaluation.confidence) }}
              >
                {Math.round(selectedEvaluation.confidence * 100)}%
              </span>
            </div>
          </div>

          {/* Предложенный тип связи */}
          <div className={styles.detailSection}>
            <SectionHeader 
              title="Предложенный тип связи" 
              icon={<Link2 size={16} />} 
              variant="bordered" 
              spacing="compact" 
            />
            <div className={styles.linkTypeBadge}>
              {getLinkTypeLabelRu(selectedEvaluation.suggestedLinkType)}
            </div>
          </div>

          {/* Обоснование */}
          {selectedEvaluation.reason && (
            <div className={styles.detailSection}>
              <SectionHeader 
                title="Обоснование" 
                icon={<MessageSquare size={16} />} 
                variant="bordered" 
                spacing="compact" 
              />
              <div className={styles.evaluationText}>
                {selectedEvaluation.reason}
              </div>
            </div>
          )}

          {/* Релевантные фрагменты */}
          {selectedEvaluation.evidence && (
            <div className={styles.detailSection}>
              <SectionHeader 
                title="Релевантные фрагменты" 
                icon={<FileSearch size={16} />} 
                variant="bordered" 
                spacing="compact" 
              />
              <div className={styles.evidenceBlock}>
                <blockquote className={styles.evidenceQuote}>
                  "{selectedEvaluation.evidence}"
                </blockquote>
              </div>
            </div>
          )}
        </div>
      )}
    </div>
  );
};
