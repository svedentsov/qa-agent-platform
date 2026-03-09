import React from 'react';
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
 * Атомарный компонент для отображения количества токенов в ячейке таблицы.
 * При наведении показывает детальную информацию о токенах и стоимости.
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
  if (totalTokens === 0) {
    return (
      <span className={`${styles.tokensCell} ${styles.tokensCellEmpty} ${className}`}>
        —
      </span>
    );
  }

  const tooltipTitle = `Использование токенов: ${totalTokens}
Входные токены: ${inputTokens}
Выходные токены: ${outputTokens}

Оценка стоимости:
Общая стоимость: $${totalCostUsd.toFixed(6)}
Стоимость входных токенов: $${inputCost.toFixed(6)}
Стоимость выходных токенов: $${outputCost.toFixed(6)}`;

  return (
    <span 
      className={`${styles.tokensCell} ${className}`}
      title={tooltipTitle}
    >
      {totalTokens}
    </span>
  );
};

export default TokensCell;