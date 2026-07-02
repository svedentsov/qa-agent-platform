import React, { useState, useEffect } from 'react';
import { Sparkles, X, Check, AlertCircle, Loader2, Trash2 } from 'lucide-react';
import { matchSingleRequirement, createLink, deleteLink, getRequirementLinks, LinkType, RequirementLinkDto } from '../../api/requirementsApi';
import styles from './styles/Traceability.module.css';

interface LinkSuggestion {
  testCaseId: string;
  testCaseTitle: string;
  linkType: LinkType;
  confidence: number;
  reason?: string;
  evidence?: string;
  status: 'suggested' | 'created' | 'existing';
}

const REQUIREMENT_LINK_TYPES = ['COVERS', 'PARTIALLY_COVERS', 'RELATED'] as const satisfies readonly LinkType[];

const isRequirementLinkType = (value: string | undefined): value is LinkType =>
  REQUIREMENT_LINK_TYPES.some((linkType) => linkType === value);

const toRequirementLinkType = (value: string | undefined): LinkType =>
  isRequirementLinkType(value) ? value : 'RELATED';

interface AiLinkSuggestionsModalProps {
  isOpen: boolean;
  onClose: () => void;
  requirementId: string;
  requirementTitle: string;
  projectId: string;
  existingLinks: RequirementLinkDto[];
  onLinksUpdated: () => void;
}

export const AiLinkSuggestionsModal: React.FC<AiLinkSuggestionsModalProps> = ({
  isOpen,
  onClose,
  requirementId,
  requirementTitle,
  projectId,
  existingLinks,
  onLinksUpdated,
}) => {
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [suggestions, setSuggestions] = useState<LinkSuggestion[]>([]);
  const [processingId, setProcessingId] = useState<string | null>(null);

  useEffect(() => {
    if (isOpen) {
      runAiMatching();
    }
  }, [isOpen, requirementId]);

  const runAiMatching = async () => {
    setLoading(true);
    setError(null);
    setSuggestions([]);

    try {
      const existingTestCaseIds = new Set(existingLinks.map(link => link.testCaseId));
      const result = await matchSingleRequirement(requirementId);
      
      if (result.status === 'SUCCESS' && result.details) {
        const details = result.details as {
          createdLinks?: Array<{
            testCaseId: string;
            testCaseTitle?: string;
            linkType: string;
            confidence: number;
            reason?: string;
            evidence?: string;
          }>;
          summary?: string;
        };

        // Преобразуем результаты в предложения
        let newSuggestions: LinkSuggestion[] = (details.createdLinks || []).map(link => {
          // Проверяем, есть ли уже такая связь
          return {
            testCaseId: link.testCaseId,
            testCaseTitle: link.testCaseTitle || `TC-${link.testCaseId.slice(0, 8)}`,
            linkType: toRequirementLinkType(link.linkType),
            confidence: link.confidence,
            reason: link.reason,
            evidence: link.evidence,
            status: existingTestCaseIds.has(link.testCaseId) ? 'existing' : 'created',
          };
        });

        if (newSuggestions.length === 0) {
          const latestLinks = await getRequirementLinks(requirementId);
          const createdAfterMatch = latestLinks.filter(link => !existingTestCaseIds.has(link.testCaseId));
          newSuggestions = createdAfterMatch.map(link => ({
            testCaseId: link.testCaseId,
            testCaseTitle: link.testCaseTitle || link.testCase?.title || `TC-${link.testCaseId.slice(0, 8)}`,
            linkType: link.linkType,
            confidence: link.confidence,
            reason: link.reason,
            evidence: link.evidence,
            status: 'created',
          }));
        }

        setSuggestions(newSuggestions);
        onLinksUpdated();
      } else {
        setError(result.summary || 'Не удалось найти связи');
      }
    } catch (err) {
      console.error('Ошибка ИИ-подбора связей:', err);
      setError('Ошибка при поиске связей');
    } finally {
      setLoading(false);
    }
  };

  const handleRemoveLink = async (suggestion: LinkSuggestion) => {
    if (suggestion.status !== 'created') return;

    setProcessingId(suggestion.testCaseId);
    try {
      // Находим связь для удаления
      const link = existingLinks.find(l => l.testCaseId === suggestion.testCaseId);
      if (link) {
        await deleteLink(link.id);
        setSuggestions(prev => 
          prev.map(s => 
            s.testCaseId === suggestion.testCaseId 
              ? { ...s, status: 'suggested' as const }
              : s
          )
        );
        onLinksUpdated();
      }
    } catch (err) {
      console.error('Не удалось удалить связь:', err);
    } finally {
      setProcessingId(null);
    }
  };

  const handleAddLink = async (suggestion: LinkSuggestion) => {
    setProcessingId(suggestion.testCaseId);
    try {
      await createLink({
        requirementId,
        testCaseId: suggestion.testCaseId,
        linkType: suggestion.linkType,
        reason: suggestion.reason,
        confidence: suggestion.confidence,
      });
      
      setSuggestions(prev => 
        prev.map(s => 
          s.testCaseId === suggestion.testCaseId 
            ? { ...s, status: 'created' as const }
            : s
        )
      );
      onLinksUpdated();
    } catch (err) {
      console.error('Не удалось добавить связь:', err);
    } finally {
      setProcessingId(null);
    }
  };

  const getConfidenceColor = (confidence: number): string => {
    if (confidence >= 0.8) return '#10b981'; // green
    if (confidence >= 0.6) return '#f59e0b'; // yellow
    return '#ef4444'; // red
  };

  const getConfidenceLabel = (confidence: number): string => {
    if (confidence >= 0.8) return 'Высокая';
    if (confidence >= 0.6) return 'Средняя';
    return 'Низкая';
  };

  if (!isOpen) return null;

  return (
    <div className={styles.modalOverlay}>
      <div className={styles.modal} style={{ maxWidth: '600px', width: '100%' }}>
        {/* Header */}
        <div className={styles.modalHeader}>
          <div style={{ display: 'flex', alignItems: 'center', gap: '8px' }}>
            <Sparkles size={20} style={{ color: '#8b5cf6' }} />
            <h3 style={{ margin: 0 }}>ИИ: найти связанные тесты</h3>
          </div>
          <button 
            className={styles.closeButton}
            onClick={onClose}
          >
            <X size={18} />
          </button>
        </div>

        {/* Requirement Info */}
        <div style={{ 
          padding: '12px 16px', 
          background: '#f8fafc', 
          borderBottom: '1px solid #e2e8f0' 
        }}>
          <div style={{ fontSize: '12px', color: '#64748b', marginBottom: '4px' }}>
            Требование
          </div>
          <div style={{ fontWeight: 500, color: '#1e293b' }}>
            {requirementTitle}
          </div>
        </div>

        {/* Content */}
        <div className={styles.modalContent} style={{ maxHeight: '400px', overflowY: 'auto' }}>
          {loading && (
            <div style={{ 
              display: 'flex', 
              flexDirection: 'column', 
              alignItems: 'center', 
              justifyContent: 'center',
              padding: '40px',
              gap: '12px'
            }}>
              <Loader2 size={32} className={styles.spinner} />
              <div style={{ color: '#64748b' }}>
                Анализируем тест-кейсы проекта...
              </div>
            </div>
          )}

          {error && (
            <div style={{ 
              display: 'flex', 
              alignItems: 'center', 
              gap: '8px',
              padding: '16px',
              background: '#fef2f2',
              borderRadius: '8px',
              color: '#dc2626'
            }}>
              <AlertCircle size={20} />
              <div>{error}</div>
            </div>
          )}

          {!loading && !error && suggestions.length === 0 && (
            <div style={{ 
              textAlign: 'center',
              padding: '40px',
              color: '#64748b'
            }}>
              <AlertCircle size={32} style={{ marginBottom: '8px', opacity: 0.5 }} />
              <div>Подходящие тест-кейсы не найдены</div>
            </div>
          )}

          {!loading && suggestions.length > 0 && (
            <div style={{ display: 'flex', flexDirection: 'column', gap: '8px' }}>
              <div style={{ 
                fontSize: '12px', 
                color: '#64748b', 
                marginBottom: '8px',
                padding: '0 4px'
              }}>
                Найдено связей: {suggestions.length}
              </div>

              {suggestions.map((suggestion) => (
                <div 
                  key={suggestion.testCaseId}
                  className={styles.suggestionCard}
                  style={{
                    padding: '12px',
                    border: '1px solid #e2e8f0',
                    borderRadius: '8px',
                    background: suggestion.status === 'created' ? '#f0fdf4' : 
                               suggestion.status === 'existing' ? '#f8fafc' : '#fff'
                  }}
                >
                  <div style={{ 
                    display: 'flex', 
                    justifyContent: 'space-between', 
                    alignItems: 'flex-start',
                    marginBottom: '8px'
                  }}>
                    <div>
                      <div style={{ fontWeight: 500, color: '#1e293b' }}>
                        {suggestion.testCaseTitle}
                      </div>
                      <div style={{ fontSize: '12px', color: '#64748b', marginTop: '2px' }}>
                        ID: {suggestion.testCaseId.slice(0, 8)}...
                      </div>
                    </div>
                    <div style={{ display: 'flex', alignItems: 'center', gap: '8px' }}>
                      <span style={{
                        fontSize: '11px',
                        padding: '2px 8px',
                        borderRadius: '4px',
                        background: '#f1f5f9',
                        color: '#475569'
                      }}>
                        {suggestion.linkType}
                      </span>
                      <span style={{
                        fontSize: '11px',
                        padding: '2px 8px',
                        borderRadius: '4px',
                        background: `${getConfidenceColor(suggestion.confidence)}20`,
                        color: getConfidenceColor(suggestion.confidence)
                      }}>
                        {getConfidenceLabel(suggestion.confidence)} ({(suggestion.confidence * 100).toFixed(0)}%)
                      </span>
                    </div>
                  </div>

                  {suggestion.reason && (
                    <div style={{ 
                      fontSize: '12px', 
                      color: '#64748b',
                      marginTop: '8px',
                      padding: '8px',
                      background: '#f8fafc',
                      borderRadius: '4px'
                    }}>
                      💡 {suggestion.reason}
                    </div>
                  )}

                  <div style={{ 
                    display: 'flex', 
                    justifyContent: 'flex-end', 
                    gap: '8px',
                    marginTop: '12px'
                  }}>
                    {suggestion.status === 'created' && (
                      <>
                        <span style={{
                          display: 'flex',
                          alignItems: 'center',
                          gap: '4px',
                          fontSize: '12px',
                          color: '#10b981'
                        }}>
                          <Check size={14} />
                          Связь создана
                        </span>
                        <button
                          className={`${styles.button} ${styles.buttonSecondary}`}
                          style={{ fontSize: '12px', padding: '4px 8px' }}
                          onClick={() => handleRemoveLink(suggestion)}
                          disabled={processingId === suggestion.testCaseId}
                        >
                          <Trash2 size={12} />
                          Отменить
                        </button>
                      </>
                    )}
                    {suggestion.status === 'existing' && (
                      <span style={{
                        display: 'flex',
                        alignItems: 'center',
                        gap: '4px',
                        fontSize: '12px',
                        color: '#64748b'
                      }}>
                        <Check size={14} />
                        Связь уже существует
                      </span>
                    )}
                    {suggestion.status === 'suggested' && (
                      <button
                        className={`${styles.button} ${styles.buttonPrimary}`}
                        style={{ fontSize: '12px', padding: '4px 12px' }}
                        onClick={() => handleAddLink(suggestion)}
                        disabled={processingId === suggestion.testCaseId}
                      >
                        {processingId === suggestion.testCaseId ? (
                          <Loader2 size={12} className={styles.spinner} />
                        ) : (
                          <>
                            <Check size={12} />
                            Создать связь
                          </>
                        )}
                      </button>
                    )}
                  </div>
                </div>
              ))}
            </div>
          )}
        </div>

        {/* Footer */}
        <div style={{ 
          display: 'flex', 
          justifyContent: 'space-between',
          padding: '16px',
          borderTop: '1px solid #e2e8f0'
        }}>
          <button 
            className={`${styles.button} ${styles.buttonSecondary}`}
            onClick={runAiMatching}
            disabled={loading}
          >
            {loading ? (
              <Loader2 size={14} className={styles.spinner} />
            ) : (
              <Sparkles size={14} />
            )}
            Запустить снова
          </button>
          <button 
            className={`${styles.button} ${styles.buttonPrimary}`}
            onClick={onClose}
          >
            Готово
          </button>
        </div>
      </div>
    </div>
  );
};
