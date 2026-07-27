import React, { useMemo } from 'react';
import { AlertTriangle, ExternalLink, FileText, GitBranch, Loader2 } from 'lucide-react';
import { useQuery } from '@tanstack/react-query';
import {
  getKnowledgePageLinks,
  getLinkTypeLabel,
  type LinkType,
  type TraceabilityLinkDto,
} from '../../tms/api/traceabilityApi';
import { useRouter } from '../../../hooks/useRouter';
import styles from './KnowledgeTraceabilityPanel.module.css';

interface KnowledgeTraceabilityPanelProps {
  knowledgePageId: string;
}

/**
 * Обратная сторона единой TMS traceability-связи.
 *
 * Компонент намеренно читает тот же traceability_links-контур, в который пишет
 * Traceability tab тест-кейса. Это исключает рассинхронизацию с устаревшей
 * knowledge_test_relations таблицей.
 */
export const KnowledgeTraceabilityPanel: React.FC<KnowledgeTraceabilityPanelProps> = ({
  knowledgePageId,
}) => {
  const navigate = useRouter().navigate;
  const {
    data: links = [],
    isLoading,
    error,
    refetch,
  } = useQuery<TraceabilityLinkDto[]>({
    queryKey: ['traceability', 'knowledge-page', knowledgePageId],
    queryFn: () => getKnowledgePageLinks(knowledgePageId),
    enabled: Boolean(knowledgePageId),
  });

  const groupedLinks = useMemo(() => {
    return links.reduce<Record<string, TraceabilityLinkDto[]>>((groups, link) => {
      const key = link.linkType;
      groups[key] = [...(groups[key] || []), link];
      return groups;
    }, {});
  }, [links]);

  if (isLoading) {
    return (
      <div className={styles.loading} role="status">
        <Loader2 className="animate-spin" size={20} />
        <span>Загрузка связанных тест-кейсов…</span>
      </div>
    );
  }

  if (error) {
    return (
      <div className={styles.error} role="alert">
        <AlertTriangle size={20} />
        <span>Не удалось загрузить связанные тест-кейсы</span>
        <button type="button" onClick={() => refetch()} className={styles.retryBtn}>
          Повторить
        </button>
      </div>
    );
  }

  return (
    <section className={styles.panel} aria-label="Связанные тест-кейсы">
      <div className={styles.header}>
        <div className={styles.titleRow}>
          <GitBranch size={18} />
          <h2 className={styles.title}>Связанные тест-кейсы</h2>
        </div>
        <div className={styles.stats}>
          <span className={styles.statItem}>{links.length}</span>
        </div>
      </div>

      {links.length === 0 ? (
        <div className={styles.emptyState}>
          <GitBranch size={32} className={styles.emptyIcon} />
          <p>Нет связей с тест-кейсами</p>
          <small>Связь можно добавить на вкладке «Отслеживание» тест-кейса.</small>
        </div>
      ) : (
        <div className={styles.linksList}>
          {Object.entries(groupedLinks).map(([linkType, typeLinks]) => (
            <div key={linkType} className={styles.linkGroup}>
              <div className={styles.groupHeader}>
                <span className={styles.groupLabel}>
                  {getLinkTypeLabel(linkType as LinkType)}
                </span>
                <span className={styles.groupCount}>{typeLinks.length}</span>
              </div>
              <div className={styles.linkCards}>
                {typeLinks.map((link) => (
                  <button
                    type="button"
                    key={link.id}
                    className={styles.linkCard}
                    onClick={() => navigate(`/tms/${link.sourceEntityId}/edit?tab=traceability`)}
                    aria-label={`Открыть тест-кейс ${link.sourceEntityId}`}
                  >
                    <span className={styles.linkIcon}>
                      <FileText size={15} />
                    </span>
                    <span className={styles.linkContent}>
                      <span className={styles.linkTitle}>Тест-кейс {link.sourceEntityId}</span>
                      <span className={styles.linkMeta}>
                        <span className={styles.linkDate}>
                          {new Date(link.createdAt).toLocaleString('ru-RU')}
                        </span>
                        {link.isManual && <span className={styles.manualBadge}>Вручную</span>}
                      </span>
                    </span>
                    <ExternalLink size={14} className={styles.linkArrow} />
                  </button>
                ))}
              </div>
            </div>
          ))}
        </div>
      )}
    </section>
  );
};

export default KnowledgeTraceabilityPanel;
