import React, { useState } from 'react';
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
  AlertTriangle
} from 'lucide-react';
import toast from 'react-hot-toast';
import * as api from '../api/traceabilityApi';
import { TraceabilityLinkDto, getLinkTypeLabel, getSourceSystemLabel } from '../api/traceabilityApi';
import { useRouter } from '../../../hooks/useRouter';
import { KnowledgeLinkModal } from './KnowledgeLinkModal';
import styles from './TraceabilityPanel.module.css';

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
  
  // Состояние модального окна добавления из Базы знаний
  const [showKnowledgeLinkModal, setShowKnowledgeLinkModal] = useState(false);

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

  // Обработчик удаления связи
  const handleDeleteLink = (link: TraceabilityLinkDto) => {
    const docTitle = link.document?.title || 'документом';
    if (confirm(`Удалить связь с "${docTitle}"?`)) {
      deleteMutation.mutate(link.id);
    }
  };

  // Группировка связей по типу
  const groupedLinks = React.useMemo(() => {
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

  // Получаем ID страниц Базы знаний из связей (для исключения при добавлении)
  const linkedKnowledgePageIds = React.useMemo(() => {
    return links
      .filter(link => link.document?.sourceSystem === 'KNOWLEDGE_BASE')
      .map(link => link.targetEntityId);
  }, [links]);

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

  if (isLoading) {
    return (
      <div className={styles.loading}>
        <Loader2 className="animate-spin" size={24} />
        <span>Загрузка связей...</span>
      </div>
    );
  }

  if (error) {
    return (
      <div className={styles.error}>
        <AlertTriangle size={24} />
        <span>Ошибка загрузки связей</span>
        <button onClick={() => refetch()} className={styles.retryBtn}>
          Повторить
        </button>
      </div>
    );
  }

  return (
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
        <div className={styles.emptyState}>
          <GitBranch size={48} className={styles.emptyIcon} />
          <p>Нет связей для отслеживания</p>
          <small>
            Связи создаются автоматически при генерации тест-кейсов 
            из документов или можно добавить вручную
          </small>
        </div>
      ) : (
        <div className={styles.linksList}>
          {Object.entries(groupedLinks).map(([linkType, typeLinks]) => (
            <div key={linkType} className={styles.linkGroup}>
              <div className={styles.groupHeader}>
                <span className={styles.groupLabel}>
                  {getLinkTypeLabel(linkType as api.LinkType)}
                </span>
                <span className={styles.groupCount}>{typeLinks.length}</span>
              </div>
              
              {typeLinks.map(link => (
                <div key={link.id} className={styles.linkCard}>
                  <div className={styles.linkMain}>
                    <div className={styles.linkIcon}>
                      {link.document?.sourceSystem === 'KNOWLEDGE_BASE' ? (
                        <BookOpen size={18} />
                      ) : (
                        <FileText size={18} />
                      )}
                    </div>
                    
                    <div className={styles.linkContent}>
                      <div className={styles.linkTitle}>
                        {link.document?.title || `Документ ${link.targetEntityId.slice(0, 8)}`}
                      </div>
                      
                      <div className={styles.linkMeta}>
                        <span className={styles.sourceBadge}>
                          {link.document?.sourceSystem 
                            ? getSourceSystemLabel(link.document.sourceSystem)
                            : 'Документ'}
                        </span>
                        <span className={styles.linkDate}>
                          {formatDate(link.createdAt)}
                        </span>
                        {link.isManual && (
                          <span className={styles.manualBadge}>Ручная</span>
                        )}
                      </div>
                    </div>
                  </div>
                  
                  <div className={styles.linkActions}>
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
                        onClick={() => navigate(`/knowledge/${link.targetEntityId}`)}
                        title="Открыть в Базе знаний"
                      >
                        <BookOpen size={14} />
                      </button>
                    )}
                    
                    <button
                      className={`${styles.actionBtn} ${styles.deleteBtn}`}
                      onClick={() => handleDeleteLink(link)}
                      disabled={deleteMutation.isPending}
                      title="Удалить связь"
                    >
                      <Trash2 size={14} />
                    </button>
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

      {/* Кнопка добавления связи из Базы знаний */}
      <button 
        className={styles.addLinkBtn}
        onClick={() => setShowKnowledgeLinkModal(true)}
      >
        <Plus size={16} />
        Прикрепить из Базы знаний
      </button>

      {/* Модальное окно добавления из Базы знаний */}
      <KnowledgeLinkModal
        isOpen={showKnowledgeLinkModal}
        onClose={() => setShowKnowledgeLinkModal(false)}
        testCaseId={testCaseId}
        linkedPageIds={linkedKnowledgePageIds}
      />
    </div>
  );
};

export default TraceabilityPanel;
