import React, { FC } from 'react';
import { FileText } from 'lucide-react';
import { Message, SourceCitation } from '../../../types';
import styles from './Sources.module.css';

interface SourcesProps {
  message: Message;
  onViewSource: (source: SourceCitation) => void;
}

/**
 * Вычисляет цвет бейджа в зависимости от скора схожести.
 */
const getScoreColor = (score?: number) => {
    if (!score) return 'hsl(var(--muted))';
    if (score >= 0.8) return 'hsl(142.1 76.2% 36.3%)'; // Зеленый
    if (score >= 0.7) return 'hsl(47.9 95.8% 53.1%)'; // Желтый/Оранжевый
    return 'hsl(0 84.2% 60.2%)'; // Красный
};

const SourceCard: FC<{ source: SourceCitation; index: number; onClick: () => void; }> = ({ source, index, onClick }) => {
    // Преобразуем 0.85 -> 85%
    const percentage = source.similarityScore ? Math.round(source.similarityScore * 100) : null;

    return (
        <button
            onClick={onClick}
            className={styles.sourceCard}
            title="Нажмите, чтобы просмотреть полный текст"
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
