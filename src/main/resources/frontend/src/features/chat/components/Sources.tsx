import React, { FC } from 'react';
import { FileText } from 'lucide-react';
import { Message, SourceCitation } from '../../../types';
import {
    abbreviatedIdentity,
    sourceCitationIdentity,
    sourceCitationTransportStatus,
} from './sourceCitationIdentity';
import styles from './Sources.module.css';

interface SourcesProps {
  message: Message;
  onViewSource: (source: SourceCitation) => void;
}

const getScoreColor = (score?: number) => {
    if (!score) return 'hsl(var(--muted))';
    if (score >= 0.8) return 'hsl(142.1 76.2% 36.3%)';
    if (score >= 0.7) return 'hsl(47.9 95.8% 53.1%)';
    return 'hsl(0 84.2% 60.2%)';
};

const SourceCard: FC<{ source: SourceCitation; index: number; onClick: () => void; }> = ({ source, index, onClick }) => {
    const percentage = source.similarityScore ? Math.round(source.similarityScore * 100) : null;
    if (sourceCitationTransportStatus(source) === 'UNVERIFIED') {
        return (
            <div
                className={`${styles.sourceCard} ${styles.sourceCardUnverified}`}
                role="status"
                aria-live="polite"
                data-testid={`chat-citation-${index}`}
                data-validation-status="unverified"
            >
                <div className={styles.sourceHeader}>
                    <div className={styles.sourceIndex}>?</div>
                    <div className={styles.sourceNameWrapper}>
                        <FileText size={14} className={styles.sourceIcon} />
                        <span className={styles.sourceName}>Источник ожидает канонической проверки</span>
                    </div>
                </div>
                <p className={styles.sourceSnippet}>Координаты и содержимое источника пока не считаются проверенным доказательством.</p>
            </div>
        );
    }
    const identity = sourceCitationIdentity(source);
    const visibleVersion = abbreviatedIdentity(identity.versionId);

    return (
        <button
            onClick={onClick}
            className={styles.sourceCard}
            title="Нажмите, чтобы просмотреть полный текст"
            aria-label={`Источник ${index + 1}: ${source.sourceName}${visibleVersion ? `, версия ${visibleVersion}` : ''}`}
            data-testid={`chat-citation-${index}`}
            data-citation-id={identity.citationId}
            data-evidence-id={identity.evidenceId}
            data-source-id={identity.sourceId}
            data-version-id={identity.versionId}
            data-content-hash={identity.contentHash}
            data-chunk-id={source.chunkId}
        >
            <div className={styles.sourceHeader}>
              <div className={styles.sourceIndex}>{index + 1}</div>
              <div className={styles.sourceNameWrapper}>
                  <FileText size={14} className={styles.sourceIcon} />
                  <span className={styles.sourceName}>{source.sourceName}</span>
              </div>
              {percentage !== null && (
                  <div
                      className={styles.similarityBadge}
                      style={{ backgroundColor: getScoreColor(source.similarityScore) }}
                      title={`Сходство: ${percentage}%`}
                  >
                      {percentage}%
                  </div>
              )}
            </div>
            {(identity.sourceId || identity.versionId) && (
              <div className={styles.sourceIdentity} aria-label="Координаты источника">
                {identity.sourceId && <span>Источник {abbreviatedIdentity(identity.sourceId)}</span>}
                {identity.versionId && <span>Версия {visibleVersion}</span>}
              </div>
            )}
            <p className={styles.sourceSnippet}>{source.textSnippet}</p>
        </button>
    );
};

export const Sources: FC<SourcesProps> = ({ message, onViewSource }) => {
  const hasSources = message.sources && message.sources.length > 0;

  if (!hasSources) {
    return null;
  }

  return (
    <div className={styles.sourcesContainer}>
      <div className={styles.sourcesHeader}>
        <h4 className={styles.sourcesTitle}>Источники:</h4>
      </div>
      <div className={styles.sourcesGrid}>
        {message.sources!.map((source, index) => (
            <SourceCard
                key={source.chunkId || index}
                source={source}
                index={index}
                onClick={() => onViewSource(source)}
            />
        ))}
      </div>
    </div>
  );
};
