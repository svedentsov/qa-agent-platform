import React, { useState, useMemo, useEffect } from 'react';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import { 
  ExternalLink, 
  FileText, 
  GitBranch, 
  Loader2, 
  Trash2, 
  Plus,
  Link2,
  BookOpen,
  AlertTriangle,
  Sparkles,
  RefreshCw,
  BarChart3,
  ArrowLeft
} from 'lucide-react';
import { confirmAction } from '@/components/confirmation/confirmAction';
import toast from 'react-hot-toast';
import * as api from '../api/traceabilityApi';
import { TraceabilityLinkDto, getLinkTypeLabel, getSourceSystemLabel, evaluateLinkConfidence, LinkConfidenceResult } from '../api/traceabilityApi';
import {
  getTestCaseRequirementLinks,
  RequirementLinkDto,
  getProjectRequirements,
  RequirementDto,
  createLink as createRequirementLink
} from '../api/requirementsApi';
import { useRouter } from '../../../hooks/useRouter';
import { DetailPanel } from '../../../components/containers';
import { SourceAttachModal } from './SourceAttachModal';
import styles from './shared/SourceTraceability.module.css';

interface TraceabilityPanelProps {
  testCaseId: string;
  projectId?: string;
}

/**
 * Панель отслеживания связей тест-кейса
 */
export const TraceabilityPanel: React.FC<TraceabilityPanelProps> = ({
  testCaseId,
  projectId
}) => {
  const navigate = useRouter().navigate;
  const queryClient = useQueryClient();
  
  // Состояние модального окна прикрепления источника
  const [showAttachModal, setShowAttachModal] = useState(false);
  const [selectedRequirementId, setSelectedRequirementId] = useState<string>('');

  // Загрузка связей тест-кейса
  const { 
    data: links = [], 
    isLoading, 
    error,
    refetch 
  } = useQuery({
    queryKey: ['traceability', 'test-case', testCaseId],
    queryFn: () => api.getTestCaseLinks(testCaseId),
    enabled: !!testCaseId
  });

  // Загрузка количества связей
  const { data: linkCount } = useQuery({
    queryKey: ['traceability', 'count', 'TEST_CASE', testCaseId],
    queryFn: () => api.countLinks('TEST_CASE', testCaseId),
    enabled: !!testCaseId
  });

  const { data: requirementLinks = [] } = useQuery<RequirementLinkDto[]>({
    queryKey: ['requirements', 'test-case-links', testCaseId],
    queryFn: () => getTestCaseRequirementLinks(testCaseId),
    enabled: !!testCaseId
  });

  const { data: projectRequirements = [] } = useQuery<RequirementDto[]>({
    queryKey: ['requirements', 'project', projectId],
    queryFn: () => getProjectRequirements(projectId!),
    enabled: !!projectId
  });

  // Мутация для удаления связи
  const deleteMutation = useMutation({
    mutationFn: (linkId: string) => api.deactivateLink(linkId, 'Удалено пользователем'),
    onSuccess: () => {
      toast.success('Связь удалена');
      queryClient.invalidateQueries({ queryKey: ['traceability', 'test-case', testCaseId] });
      queryClient.invalidateQueries({ queryKey: ['traceability', 'count'] });
    },
    onError: (error: Error) => {
      toast.error(`Ошибка удаления: ${error.message}`);
    }
  });

  const createRequirementLinkMutation = useMutation({
    mutationFn: (requirementId: string) =>
      createRequirementLink({
        requirementId,
        testCaseId,
        linkType: 'COVERS',
        reason: 'Manual link from traceability panel',
        confidence: 1.0
      }),
    onSuccess: () => {
      toast.success('Требование привязано');
      setSelectedRequirementId('');
      queryClient.invalidateQueries({ queryKey: ['requirements', 'test-case-links', testCaseId] });
      queryClient.invalidateQueries({ queryKey: ['traceability', 'test-case', testCaseId] });
      queryClient.invalidateQueries({ queryKey: ['traceability', 'count', 'TEST_CASE', testCaseId] });
    },
    onError: (error: Error) => {
      toast.error(`Ошибка привязки: ${error.message}`);
    }
  });

  // Состояние для оценки уверенности
  const [evaluatingLinkId, setEvaluatingLinkId] = useState<string | null>(null);
  const [evaluationResults, setEvaluationResults] = useState<Map<string, LinkConfidenceResult>>(new Map());
  const [selectedSourceForPanel, setSelectedSourceForPanel] = useState<TraceabilityLinkDto | null>(null);

  // Восстановление результатов оценки из данных связи при загрузке
  useEffect(() => {
    if (links && links.length > 0) {
      const results = new Map<string, LinkConfidenceResult>();
      links.forEach(link => {
        // Если у связи есть context (проведена оценка), восстанавливаем результат
        // Проверяем наличие context, а не значение confidence (0% тоже валидная оценка)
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
  }, [links]);

  // Оценка уверенности связи
  const handleEvaluateConfidence = async (linkId: string) => {
    setEvaluatingLinkId(linkId);
    try {
      const result = await evaluateLinkConfidence(linkId);
      // Сохраняем результат в Map
      setEvaluationResults(prev => new Map(prev).set(linkId, result));
      // Находим связь и открываем панель
      const link = links.find(l => l.id === linkId);
      if (link) {
        setSelectedSourceForPanel(link);
      }
      // Обновляем данные
      queryClient.invalidateQueries({ queryKey: ['traceability', 'test-case', testCaseId] });
    } catch (error) {
      toast.error('Ошибка оценки уверенности');
    } finally {
      setEvaluatingLinkId(null);
    }
  };

  // Открыть панель с результатом оценки (или скрыть при повторном клике)
  const handleShowEvaluation = (linkId: string) => {
    const link = links.find(l => l.id === linkId);
    if (link) {
      // Если уже выбрана эта связь - скрываем панель
      if (selectedSourceForPanel?.id === linkId) {
        setSelectedSourceForPanel(null);
      } else {
        setSelectedSourceForPanel(link);
      }
    }
  };

  // Получить цвет уверенности
  const getConfidenceColor = (confidence: number) => {
    if (confidence >= 0.7) return '#10b981'; // зелёный
    if (confidence >= 0.4) return '#f59e0b'; // жёлтый
    return '#ef4444'; // красный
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

  // Обработчик удаления связи
  const handleDeleteLink = async (link: TraceabilityLinkDto) => {
    const docTitle = link.document?.title || 'документом';
    if (await confirmAction(`Удалить связь с "${docTitle}"?`)) {
      deleteMutation.mutate(link.id);
    }
  };

  // Группировка связей по типу
  const groupedLinks = useMemo(() => {
    const groups: Record<string, TraceabilityLinkDto[]> = {};
    links.forEach(link => {
      const type = link.linkType;
      if (!groups[type]) {
        groups[type] = [];
      }
      groups[type].push(link);
    });
    return groups;
  }, [links]);

  const availableRequirements = useMemo(() => {
    const linkedIds = new Set(requirementLinks.map(link => link.requirementId));
    return projectRequirements.filter(req => !linkedIds.has(req.id));
  }, [projectRequirements, requirementLinks]);

  const handleAttachRequirement = () => {
    if (!selectedRequirementId || createRequirementLinkMutation.isPending) {
      return;
    }
    createRequirementLinkMutation.mutate(selectedRequirementId);
  };

  // Форматирование даты
  const formatDate = (dateStr: string) => {
    return new Date(dateStr).toLocaleDateString('ru-RU', {
      day: '2-digit',
      month: '2-digit',
      year: 'numeric',
      hour: '2-digit',
      minute: '2-digit'
    });
  };

  const getSourceBadgeClass = (sourceSystem?: string) => {
    switch (sourceSystem) {
      case 'CONFLUENCE':
        return styles.badgeInfo;
      case 'KNOWLEDGE_BASE':
        return styles.badgeSuccess;
      case 'FILE':
        return styles.badgeNeutral;
      case 'MANUAL':
        return styles.badgeWarning;
      default:
        return styles.badgePrimary;
    }
  };

  if (isLoading) {
    return (
      <div className={styles.stateBlock}>
        <Loader2 className="animate-spin" size={24} />
        <span>Загрузка связей...</span>
      </div>
    );
  }

  if (error) {
    return (
      <div className={styles.stateBlock}>
        <AlertTriangle size={24} className={styles.stateIcon} />
        <span className={styles.stateTitle}>Ошибка загрузки связей</span>
        <button onClick={() => refetch()} className={styles.retryBtn}>
          Повторить
        </button>
      </div>
    );
  }

  return (
    <div className={styles.content}>
      <div className={`${styles.contentArea} ${selectedSourceForPanel ? styles.withPanel : ''}`}>
        <div className={styles.panel}>
          {/* Заголовок со статистикой */}
          <div className={styles.header}>
        <div className={styles.titleRow}>
          <GitBranch size={20} />
          <h3 className={styles.title}>Отслеживание</h3>
        </div>
        {linkCount && (
          <div className={styles.stats}>
            <span className={styles.statItem}>
              <Link2 size={14} />
              {linkCount.outgoing} исходящих
            </span>
            <span className={styles.statItem}>
              {linkCount.incoming} входящих
            </span>
          </div>
        )}
      </div>

      {/* Список связей */}
      {links.length === 0 ? (
        <div 
          className={`${styles.stateBlock} ${styles.stateBlockClickable}`}
          onClick={() => setShowAttachModal(true)}
        >
          <GitBranch size={48} className={styles.stateIcon} />
          <p className={styles.stateTitle}>Нет связей для отслеживания</p>
          <small className={styles.stateHint}>
            Нажмите, чтобы добавить источник. Связи создаются автоматически при генерации тест-кейсов 
            из документов или можно добавить вручную
          </small>
        </div>
      ) : (
        <div className={styles.list}>
          {Object.entries(groupedLinks).map(([linkType, typeLinks]) => (
            <div key={linkType} className={styles.group}>
              {linkType !== 'DERIVED_FROM' && (
                <div className={styles.groupHeader}>
                  <span className={styles.groupLabel}>
                    {getLinkTypeLabel(linkType as api.LinkType)}
                  </span>
                  <span className={styles.groupCount}>{typeLinks.length}</span>
                </div>
              )}
              
              {typeLinks.map(link => (
                <div key={link.id} className={styles.card}>
                  <div className={styles.cardMain}>
                    <div className={styles.cardIcon}>
                      {link.document?.sourceSystem === 'KNOWLEDGE_BASE' ? (
                        <BookOpen size={18} />
                      ) : (
                        <FileText size={18} />
                      )}
                    </div>
                    
                    <div className={styles.cardContent}>
                      <div className={styles.cardTitle}>
                        {link.document?.title || `Документ ${link.targetEntityId.slice(0, 8)}`}
                      </div>
                      
                      <div className={styles.cardMeta}>
                        <span className={`${styles.badge} ${getSourceBadgeClass(link.document?.sourceSystem)}`}>
                          {link.document?.sourceSystem 
                            ? getSourceSystemLabel(link.document.sourceSystem)
                            : 'Документ'}
                        </span>
                        <span className={styles.metaText}>
                          {formatDate(link.createdAt)}
                        </span>
                        {link.isManual && (
                          <span className={`${styles.badge} ${styles.badgeWarning}`}>Ручная</span>
                        )}
                      </div>
                    </div>
                  </div>
                  
                  {/* Правая часть: уверенность + кнопки */}
                  <div className={styles.cardActions}>
                    {/* Отображение уверенности - показываем если есть context (проведена оценка) */}
                    {link.context && link.confidence !== undefined && (
                      <div className={styles.confidenceDisplay} title={`Уверенность: ${Math.round(link.confidence * 100)}%`}>
                        <div 
                          className={styles.confidenceMiniBar}
                          style={{ 
                            backgroundColor: link.confidence >= 0.7 ? '#10b981' : link.confidence >= 0.4 ? '#f59e0b' : '#ef4444'
                          }}
                        />
                        <span className={styles.confidenceMiniValue}>{Math.round(link.confidence * 100)}%</span>
                      </div>
                    )}
                    
                    <div className={styles.actions}>
                      {/* Кнопка оценки уверенности / просмотра отчёта */}
                      {evaluationResults.has(link.id) ? (
                        <>
                          <button
                            className={styles.actionBtn}
                            onClick={() => handleShowEvaluation(link.id)}
                            title="Просмотреть отчёт об оценке"
                            style={{ color: '#10b981', borderColor: '#10b98140' }}
                                          >
                            <BarChart3 size={14} />
                          </button>
                          <button
                            className={styles.actionBtn}
                            onClick={() => handleEvaluateConfidence(link.id)}
                            disabled={evaluatingLinkId === link.id}
                            title="Переоценить уверенность связи"
                          >
                            {evaluatingLinkId === link.id ? (
                              <Loader2 size={14} className="animate-spin" />
                            ) : (
                              <RefreshCw size={14} />
                            )}
                          </button>
                        </>
                      ) : (
                        <button
                          className={styles.actionBtn}
                          onClick={() => handleEvaluateConfidence(link.id)}
                          disabled={evaluatingLinkId === link.id}
                          title="Оценить уверенность связи"
                        >
                          {evaluatingLinkId === link.id ? (
                            <Loader2 size={14} className="animate-spin" />
                          ) : (
                            <Sparkles size={14} />
                          )}
                        </button>
                      )}
                      
                      {link.document?.sourceUrl && (
                        <a
                          href={link.document.sourceUrl}
                          target="_blank"
                          rel="noopener noreferrer"
                          className={styles.actionBtn}
                          title="Открыть оригинал"
                        >
                          <ExternalLink size={14} />
                        </a>
                      )}
                      
                      {link.document?.sourceSystem === 'KNOWLEDGE_BASE' && link.document.id && (
                        <button
                          className={styles.actionBtn}
                          onClick={() => navigate(`/knowledge/${link.document.id}`)}
                          title="Открыть в Базе знаний"
                        >
                          <BookOpen size={14} />
                        </button>
                      )}
                      
                      <button
                        className={`${styles.actionBtn} ${styles.actionBtnDanger}`}
                        onClick={() => handleDeleteLink(link)}
                        disabled={deleteMutation.isPending}
                        title="Удалить связь"
                      >
                        <Trash2 size={14} />
                      </button>
                    </div>
                  </div>
                  
                  {/* Индикатор силы связи */}
                  {link.strength < 1.0 && (
                    <div className={styles.strengthBar}>
                      <div 
                        className={styles.strengthFill}
                        style={{ width: `${link.strength * 100}%` }}
                      />
                    </div>
                  )}
                </div>
              ))}
            </div>
          ))}
        </div>
      )}

      {/* Кнопка добавления источника - показываем только если есть связи */}
      <div className={styles.group}>
        <div className={styles.groupHeader}>
          <span className={styles.groupLabel}>Связанные требования</span>
          <span className={styles.groupCount}>{requirementLinks.length}</span>
        </div>
        <div style={{ display: 'flex', gap: 8, marginBottom: 12, alignItems: 'center' }}>
          <select
            value={selectedRequirementId}
            onChange={(e) => setSelectedRequirementId(e.target.value)}
            disabled={!projectId || availableRequirements.length === 0 || createRequirementLinkMutation.isPending}
            style={{
              flex: 1,
              minHeight: 36,
              border: '1px solid hsl(var(--border))',
              borderRadius: 6,
              background: 'hsl(var(--background))',
              color: 'hsl(var(--foreground))',
              padding: '0 10px'
            }}
          >
            <option value="">Выберите требование для привязки</option>
            {availableRequirements.map((requirement) => (
              <option key={requirement.id} value={requirement.id}>
                {requirement.title}
              </option>
            ))}
          </select>
          <button
            className={styles.addBtn}
            style={{ width: 'auto', marginTop: 0, padding: '8px 12px' }}
            onClick={handleAttachRequirement}
            disabled={!selectedRequirementId || createRequirementLinkMutation.isPending}
          >
            {createRequirementLinkMutation.isPending ? <Loader2 size={14} className="animate-spin" /> : <Plus size={14} />}
            Привязать
          </button>
        </div>
        {requirementLinks.length === 0 ? (
          <div className={styles.stateBlock}>
            <span className={styles.stateHint}>Для тест-кейса пока нет связей с требованиями</span>
          </div>
        ) : (
          requirementLinks.map((link) => (
            <div key={link.id} className={styles.card}>
              <div className={styles.cardMain}>
                <div className={styles.cardIcon}>
                  <BookOpen size={18} />
                </div>
                <div className={styles.cardContent}>
                  <div className={styles.cardTitle}>
                    {link.requirement?.title || link.requirementTitle || `REQ-${link.requirementId.slice(0, 8)}`}
                  </div>
                  <div className={styles.cardMeta}>
                    <span className={`${styles.badge} ${styles.badgeInfo}`}>{link.linkType}</span>
                    <span className={styles.metaText}>Уверенность: {Math.round((link.confidence || 0) * 100)}%</span>
                  </div>
                </div>
              </div>
            </div>
          ))
        )}
      </div>

      {links.length > 0 && (
        <button 
          className={styles.addBtn}
          onClick={() => setShowAttachModal(true)}
        >
          <Plus size={16} />
          Добавить источник
        </button>
      )}

      {/* Модальное окно добавления источника */}
      <SourceAttachModal
        isOpen={showAttachModal}
        onClose={() => setShowAttachModal(false)}
        title="Добавить источники"
        testCaseId={testCaseId}
        allowKnowledge
        allowFiles
      />
        </div>
      </div>

      {/* Detail Panel для отчёта об оценке связи */}
      {selectedSourceForPanel && (
        <DetailPanel
          className={styles.traceabilityDetailPanel}
          onClose={() => setSelectedSourceForPanel(null)}
          actions={
            <>
              <button
                className={`${styles.button} ${styles.buttonSecondary}`}
                onClick={() => setSelectedSourceForPanel(null)}
                style={{ fontSize: 0 }}
              >
                <ArrowLeft size={14} />
                <span style={{ fontSize: '14px' }}>Назад</span>
              </button>
              {evaluationResults.has(selectedSourceForPanel.id) && (
                <button 
                  className={`${styles.button} ${styles.buttonSecondary}`}
                  onClick={() => handleEvaluateConfidence(selectedSourceForPanel.id)}
                  disabled={evaluatingLinkId === selectedSourceForPanel.id}
                  style={{ fontSize: 0 }}
                >
                  <RefreshCw size={14} className={evaluatingLinkId === selectedSourceForPanel.id ? 'animate-spin' : ''} />
                  <span style={{ fontSize: '14px' }}>Переоценить</span>
                </button>
              )}
            </>
          }
        >
            <div className={styles.detailPanelHeader}>
              <button
                className={`${styles.button} ${styles.buttonSecondary}`}
                onClick={() => setSelectedSourceForPanel(null)}
                style={{ fontSize: 0 }}
              >
                <ArrowLeft size={14} />
                <span style={{ fontSize: '14px' }}>Назад</span>
                Назад
              </button>
              {evaluationResults.has(selectedSourceForPanel.id) && (
                <button 
                  className={`${styles.button} ${styles.buttonSecondary}`}
                  onClick={() => handleEvaluateConfidence(selectedSourceForPanel.id)}
                  disabled={evaluatingLinkId === selectedSourceForPanel.id}
                  style={{ fontSize: 0 }}
                >
                  <RefreshCw size={14} className={evaluatingLinkId === selectedSourceForPanel.id ? 'animate-spin' : ''} />
                  <span style={{ fontSize: '14px' }}>Переоценить</span>
                  Переоценить
                </button>
              )}
            </div>

            <div className={styles.detailHeader}>
              <h2 className={styles.detailTitle}>
                {selectedSourceForPanel.document?.title || `Документ ${selectedSourceForPanel.targetEntityId.slice(0, 8)}`}
              </h2>
              <div className={styles.detailMeta}>
                <span className={`${styles.badge} ${getSourceBadgeClass(selectedSourceForPanel.document?.sourceSystem)}`}>
                  {selectedSourceForPanel.document?.sourceSystem 
                    ? getSourceSystemLabel(selectedSourceForPanel.document.sourceSystem)
                    : 'Документ'}
                </span>
                <span className={styles.detailMetaSeparator}>|</span>
                <span>{getLinkTypeLabelRu(selectedSourceForPanel.linkType)}</span>
              </div>
            </div>

            {/* Уверенность связи */}
            {evaluationResults.has(selectedSourceForPanel.id) && (() => {
              const evaluation = evaluationResults.get(selectedSourceForPanel.id)!;
              return (
                <>
                  <div className={styles.detailSection}>
                    <h3 className={`${styles.sectionTitle} ${styles.detailConfidenceTitle}`}>
                      Уверенность связи: {Math.round(evaluation.confidence * 100)}%
                    </h3>
                    <div className={`${styles.confidenceBar} ${styles.detailConfidenceBar}`}>
                      <div
                        className={`${styles.confidenceFill} ${evaluation.confidence >= 0.7 ? styles.confidenceHigh : evaluation.confidence >= 0.4 ? styles.confidenceMedium : styles.confidenceLow}`}
                        style={{ width: `${evaluation.confidence * 100}%` }}
                      />
                    </div>
                  </div>

                  {/* Предложенный тип связи */}
                  <div className={styles.detailSection}>
                    <h3 className={styles.sectionTitle}>Предложенный тип связи</h3>
                    <div className={styles.linkTypeBadge}>
                      {getLinkTypeLabelRu(evaluation.suggestedLinkType)}
                    </div>
                  </div>

                  {/* Обоснование */}
                  {evaluation.reason && (
                    <div className={styles.detailSection}>
                      <h3 className={styles.sectionTitle}>Обоснование</h3>
                      <p className={styles.detailReasonText}>
                        {evaluation.reason}
                      </p>
                    </div>
                  )}

                  {/* Релевантные фрагменты */}
                  {evaluation.evidence && (
                    <div className={styles.detailSection}>
                      <h3 className={styles.sectionTitle}>Релевантные фрагменты</h3>
                      <div className={styles.evidenceBlock}>
                        <blockquote className={styles.evidenceQuote}>
                          "{evaluation.evidence}"
                        </blockquote>
                      </div>
                    </div>
                  )}
                </>
              );
            })()}

            {/* Если оценка ещё не проведена */}
            {!evaluationResults.has(selectedSourceForPanel.id) && (
              <div className={styles.detailSection}>
                <div className={styles.detailEmptyState}>
                  <BarChart3 size={24} className={styles.detailEmptyIcon} />
                  <div className={styles.detailEmptyText}>
                    Оценка уверенности не проведена
                  </div>
                  <button 
                    className={`${styles.button} ${styles.buttonPrimary} ${styles.detailPrimaryAction}`}
                    onClick={() => handleEvaluateConfidence(selectedSourceForPanel.id)}
                    disabled={evaluatingLinkId === selectedSourceForPanel.id}
                  >
                    {evaluatingLinkId === selectedSourceForPanel.id ? (
                      <Loader2 size={14} className="animate-spin" />
                    ) : (
                      <Sparkles size={14} />
                    )}
                    Оценить уверенность
                  </button>
                </div>
              </div>
            )}

            {/* Действия */}
            <div className={styles.detailSection}>
              <div className={styles.detailActions}>
                {selectedSourceForPanel.document?.sourceUrl && (
                  <a
                    href={selectedSourceForPanel.document.sourceUrl}
                    target="_blank"
                    rel="noopener noreferrer"
                    className={`${styles.button} ${styles.buttonSecondary}`}
                  >
                    <ExternalLink size={14} />
                    Открыть оригинал
                  </a>
                )}
              </div>
            </div>
          </DetailPanel>
      )}
    </div>
  );
};

export default TraceabilityPanel;
