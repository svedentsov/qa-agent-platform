import React, { useState, useCallback, useRef, useLayoutEffect } from 'react';
import { createPortal } from 'react-dom';
import styles from '../styles/Table.module.css';

export interface TokensCellProps {
  /** Общее количество токенов */
  totalTokens: number;
  /** Количество входных токенов */
  inputTokens: number;
  /** Количество выходных токенов */
  outputTokens: number;
  /** Общая стоимость в USD */
  totalCostUsd: number;
  /** Стоимость входных токенов в USD */
  inputCost: number;
  /** Стоимость выходных токенов в USD */
  outputCost: number;
  /** Дополнительный CSS класс */
  className?: string;
}

/**
 * Форматирует число с разделителями тысяч
 */
function formatNumber(num: number): string {
  return num.toLocaleString('ru-RU');
}

/**
 * Атомарный компонент для отображения количества токенов в ячейке таблицы.
 * При наведении показывает детальную информацию о токенах и стоимости через портал.
 */
export const TokensCell: React.FC<TokensCellProps> = ({
  totalTokens,
  inputTokens,
  outputTokens,
  totalCostUsd,
  inputCost,
  outputCost,
  className = '',
}) => {
  const [showTooltip, setShowTooltip] = useState(false);
  const [tooltipPos, setTooltipPos] = useState({ top: 0, left: 0 });
  const containerRef = useRef<HTMLDivElement>(null);
  const tooltipRef = useRef<HTMLDivElement>(null);
  const tooltipRoot = document.getElementById('tooltip-root');

  const calculatePosition = useCallback(() => {
    if (!containerRef.current || !tooltipRef.current) return;
    
    const triggerRect = containerRef.current.getBoundingClientRect();
    const tooltipRect = tooltipRef.current.getBoundingClientRect();
    const space = 8;
    
    // Позиционируем сверху по центру
    let top = triggerRect.top - tooltipRect.height - space;
    let left = triggerRect.left + (triggerRect.width - tooltipRect.width) / 2;
    
    // Проверяем границы экрана
    if (left < space) left = space;
    if (left + tooltipRect.width > window.innerWidth - space) {
      left = window.innerWidth - tooltipRect.width - space;
    }
    if (top < space) {
      // Если не помещается сверху, показываем снизу
      top = triggerRect.bottom + space;
    }
    if (top + tooltipRect.height > window.innerHeight - space) {
      top = triggerRect.top - tooltipRect.height - space;
    }
    
    setTooltipPos({ top, left });
  }, []);

  const handleMouseEnter = useCallback(() => {
    setShowTooltip(true);
  }, []);

  const handleMouseLeave = useCallback(() => {
    setShowTooltip(false);
  }, []);

  useLayoutEffect(() => {
    if (showTooltip) {
      calculatePosition();
    }
  }, [showTooltip, calculatePosition]);

  if (totalTokens === 0) {
    return (
      <div className={`${styles.tokensCellWrapper} ${className}`}>
        <span className={`${styles.tokensCell} ${styles.tokensCellEmpty}`}>
          —
        </span>
      </div>
    );
  }

  // Контент тултипа
  const tooltipContent = (
    <div className={styles.tokensTooltipContent}>
      <div className={styles.tokensTooltipSection}>
        <span className={styles.tokensTooltipTitle}>Использование токенов</span>
        <div className={styles.tokensTooltipRow}>
          <span className={styles.tokensTooltipLabel}>Входные:</span>
          <span className={styles.tokensTooltipValue}>{formatNumber(inputTokens)}</span>
        </div>
        <div className={styles.tokensTooltipRow}>
          <span className={styles.tokensTooltipLabel}>Выходные:</span>
          <span className={styles.tokensTooltipValue}>{formatNumber(outputTokens)}</span>
        </div>
        <div className={styles.tokensTooltipRow}>
          <span className={styles.tokensTooltipLabel}>Всего:</span>
          <span className={styles.tokensTooltipValue}>{formatNumber(totalTokens)}</span>
        </div>
      </div>
      <div className={styles.tokensTooltipDivider} />
      <div className={styles.tokensTooltipSection}>
        <span className={styles.tokensTooltipTitle}>Оценка стоимости</span>
        <div className={styles.tokensTooltipRow}>
          <span className={styles.tokensTooltipLabel}>Входные:</span>
          <span className={styles.tokensTooltipValue}>${inputCost.toFixed(4)}</span>
        </div>
        <div className={styles.tokensTooltipRow}>
          <span className={styles.tokensTooltipLabel}>Выходные:</span>
          <span className={styles.tokensTooltipValue}>${outputCost.toFixed(4)}</span>
        </div>
        <div className={styles.tokensTooltipRow}>
          <span className={styles.tokensTooltipLabel}>Общая:</span>
          <span className={styles.tokensTooltipValue}>${totalCostUsd.toFixed(4)}</span>
        </div>
      </div>
    </div>
  );

  return (
    <>
      <div 
        ref={containerRef}
        className={`${styles.tokensCellWrapper} ${className}`}
        onMouseEnter={handleMouseEnter}
        onMouseLeave={handleMouseLeave}
      >
        <span className={styles.tokensCell}>
          {formatNumber(totalTokens)}
        </span>
      </div>
      
      {tooltipRoot && createPortal(
        <div
          ref={tooltipRef}
          className={`${styles.tokensTooltipPortal} ${showTooltip ? styles.visible : ''}`}
          style={{ top: tooltipPos.top, left: tooltipPos.left }}
          role="tooltip"
        >
          {tooltipContent}
        </div>,
        tooltipRoot
      )}
    </>
  );
};

export default TokensCell;
