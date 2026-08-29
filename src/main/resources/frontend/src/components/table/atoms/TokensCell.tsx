import React, { useState, useCallback, useRef, useLayoutEffect, useId } from 'react';
import { createPortal } from 'react-dom';
import tooltipStyles from '../../shared/tooltip.module.css';
import tableStyles from '../styles/Table.module.css';
import {
  formatCompactTableNumber,
  formatCompactTableUsd,
} from '../../../utils/formatters';
import { cspClassName } from '../../../security/cspDynamicStyles';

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
  /** Use the compact four-digit presentation in details and accessibility text. */
  compactDetails?: boolean;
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
  compactDetails = false,
}) => {
  const [showTooltip, setShowTooltip] = useState(false);
  const [tooltipPos, setTooltipPos] = useState({ top: 0, left: 0 });
  const containerRef = useRef<HTMLDivElement>(null);
  const tooltipRef = useRef<HTMLDivElement>(null);
  const tooltipRoot = document.getElementById('tooltip-root');
  const tooltipId = useId();
  const formatTokenValue = compactDetails
    ? formatCompactTableNumber
    : formatNumber;
  const formatCostValue = compactDetails
    ? formatCompactTableUsd
    : (value: number) => `$${value.toFixed(4)}`;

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
      <div
        className={`${tableStyles.tokensCellWrapper} ${className}`}
        data-table-cell-tooltip-owner="true"
      >
        <span className={`${tableStyles.tokensCell} ${tableStyles.tokensCellEmpty}`}>
          —
        </span>
      </div>
    );
  }

  // Контент тултипа
  const tooltipContent = (
    <div className={tooltipStyles.tooltipBody}>
      <div className={tooltipStyles.tooltipSection}>
        <span className={tooltipStyles.tooltipTitle}>Использование токенов</span>
        <div className={tooltipStyles.tooltipRow}>
          <span className={tooltipStyles.tooltipLabel}>Входные:</span>
          <span className={tooltipStyles.tooltipValue}>{formatTokenValue(inputTokens)}</span>
        </div>
        <div className={tooltipStyles.tooltipRow}>
          <span className={tooltipStyles.tooltipLabel}>Выходные:</span>
          <span className={tooltipStyles.tooltipValue}>{formatTokenValue(outputTokens)}</span>
        </div>
        <div className={tooltipStyles.tooltipRow}>
          <span className={tooltipStyles.tooltipLabel}>Всего:</span>
          <span className={tooltipStyles.tooltipValue}>{formatTokenValue(totalTokens)}</span>
        </div>
      </div>
      <div className={tooltipStyles.tooltipDivider} />
      <div className={tooltipStyles.tooltipSection}>
        <span className={tooltipStyles.tooltipTitle}>Оценка стоимости</span>
        <div className={tooltipStyles.tooltipRow}>
          <span className={tooltipStyles.tooltipLabel}>Входные:</span>
          <span className={tooltipStyles.tooltipValue}>{formatCostValue(inputCost)}</span>
        </div>
        <div className={tooltipStyles.tooltipRow}>
          <span className={tooltipStyles.tooltipLabel}>Выходные:</span>
          <span className={tooltipStyles.tooltipValue}>{formatCostValue(outputCost)}</span>
        </div>
        <div className={tooltipStyles.tooltipRow}>
          <span className={tooltipStyles.tooltipLabel}>Общая:</span>
          <span className={tooltipStyles.tooltipValue}>{formatCostValue(totalCostUsd)}</span>
        </div>
      </div>
    </div>
  );

  return (
    <>
      <div 
        ref={containerRef}
        className={`${tableStyles.tokensCellWrapper} ${className}`}
        data-table-cell-tooltip-owner="true"
        onMouseEnter={handleMouseEnter}
        onMouseLeave={handleMouseLeave}
        onFocus={handleMouseEnter}
        onBlur={handleMouseLeave}
        tabIndex={0}
        aria-label={`${formatTokenValue(totalTokens)} токенов`}
        aria-describedby={showTooltip && tooltipRoot ? tooltipId : undefined}
      >
        <span className={tableStyles.tokensCell}>
          {formatCompactTableNumber(totalTokens)}
        </span>
      </div>
      
      {tooltipRoot && createPortal(
        <div
          id={tooltipId}
          ref={tooltipRef}
          className={cspClassName(
            { top: tooltipPos.top, left: tooltipPos.left },
            `${tooltipStyles.tooltipPortal} ${tableStyles.tableTooltipPortal} ${
              showTooltip ? tooltipStyles.visible : ''
            }`,
          )}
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
