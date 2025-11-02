import React, { FC, useRef } from 'react';
import { Message, SourceCitation } from '../../../types';
import { useSuperellipse } from '../../../hooks/useSuperellipse';
import containerStyles from '../../../components/SuperellipseContainer.module.css';
import styles from './Sources.module.css';

/**
 * @interface SourcesProps
 * @description Пропсы для компонента отображения источников.
 */
interface SourcesProps {
  /** @param {Message} message - Объект сообщения, содержащий источники, подтверждающие ответ. */
  message: Message;
  /** @param {(source: SourceCitation) => void} onViewSource - Колбэк для открытия просмотра источника. */
  onViewSource: (source: SourceCitation) => void;
}

/**
 * @description Внутренний компонент для одной карточки источника
 * с применением хука `useSuperellipse`.
 */
const SourceCard: FC<{ source: SourceCitation; index: number; onClick: () => void; }> = ({ source, index, onClick }) => {
    const cardRef = useRef<HTMLButtonElement>(null);
    useSuperellipse(cardRef);

    return (
        <button
            ref={cardRef}
            onClick={onClick}
            className={`${styles.sourceCard} ${containerStyles.container}`}
            title={source.textSnippet}
        >
            <div className={styles.sourceHeader}>
              <span className={styles.sourceIndex}>{index + 1}</span>
              <span className={styles.sourceName}>{source.sourceName}</span>
            </div>
            <p className={styles.sourceSnippet}>{source.textSnippet}</p>
        </button>
    );
};

/**
 * Презентационный компонент, отвечающий за рендеринг сетки с карточками источников (цитат).
 * @param {SourcesProps} props - Пропсы компонента.
 * @returns {React.ReactElement | null} Отрендеренный компонент или null, если у сообщения нет источников.
 */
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
