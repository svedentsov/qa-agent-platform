import React from 'react';
import { ModelComparisonRowDto } from '../../types';
import { formatCurrency, formatNumber } from '../../utils/formatters';
import styles from '../../styles/ObservabilityDashboard.module.css';
import { Button } from '@fluentui/react-components';

interface ModelComparisonTableProps {
  rows: ModelComparisonRowDto[];
  isLoading?: boolean;
  errorMessage?: string | null;
  onRetry?: () => void;
}

export const ModelComparisonTable: React.FC<ModelComparisonTableProps> = ({ rows, isLoading = false, errorMessage, onRetry }) => {
  const [sortKey, setSortKey] = React.useState<keyof ModelComparisonRowDto>('totalCostUsd');
  const [sortDirection, setSortDirection] = React.useState<'asc' | 'desc'>('desc');

  const handleSort = (key: keyof ModelComparisonRowDto) => {
    if (sortKey === key) {
      setSortDirection((prev) => (prev === 'asc' ? 'desc' : 'asc'));
      return;
    }
    setSortKey(key);
    setSortDirection('desc');
  };

  const sortedRows = React.useMemo(() => {
    const sorted = [...rows].sort((left, right) => {
      const leftValue = left[sortKey];
      const rightValue = right[sortKey];

      const leftComparable = leftValue ?? (typeof rightValue === 'string' ? '' : 0);
      const rightComparable = rightValue ?? (typeof leftValue === 'string' ? '' : 0);

      if (typeof leftComparable === 'string' && typeof rightComparable === 'string') {
        return leftComparable.localeCompare(rightComparable);
      }

      return Number(leftComparable) - Number(rightComparable);
    });

    return sortDirection === 'asc' ? sorted : sorted.reverse();
  }, [rows, sortDirection, sortKey]);

  const getAriaSort = (key: keyof ModelComparisonRowDto): React.AriaAttributes['aria-sort'] => {
    if (sortKey !== key) {
      return 'none';
    }
    return sortDirection === 'asc' ? 'ascending' : 'descending';
  };

  const renderHeaderButton = (label: string, key: keyof ModelComparisonRowDto) => (
    <Button
      type="button"
      className={styles.tableHeaderButton}
      onClick={() => handleSort(key)}
      aria-label={`Сортировать по колонке ${label}`}
    >
      {label}
      {sortKey === key ? (sortDirection === 'asc' ? ' ↑' : ' ↓') : ''}
    </Button>
  );

  const formatModelName = (value?: string): string => {
    if (!value || !value.trim()) {
      return '-';
    }
    return value;
  };

  const formatCurrencyMaybe = (value?: number): string => {
    if (value === undefined || value === null || Number.isNaN(value)) {
      return '-';
    }
    return formatCurrency(value);
  };

  if (isLoading) {
    return <div className={styles.loadingState}>Загрузка таблицы моделей...</div>;
  }

  if (errorMessage) {
    return (
      <div className={styles.errorState}>
        <div>Не удалось загрузить модели: {errorMessage}</div>
        {onRetry && (
          <Button type="button" className={styles.secondaryButton} onClick={onRetry}>
            Повторить
          </Button>
        )}
      </div>
    );
  }

  if (rows.length === 0) {
    return <div className={styles.emptyState}>Нет данных по моделям за выбранный период.</div>;
  }

  return (
    <table className={styles.dataTable}>
      <thead>
        <tr>
          <th aria-sort={getAriaSort('modelName')}>{renderHeaderButton('Модель', 'modelName')}</th>
          <th aria-sort={getAriaSort('executions')}>{renderHeaderButton('Запуски', 'executions')}</th>
          <th aria-sort={getAriaSort('successRate')}>{renderHeaderButton('Успех %', 'successRate')}</th>
          <th aria-sort={getAriaSort('totalCostUsd')}>{renderHeaderButton('Стоимость', 'totalCostUsd')}</th>
          <th aria-sort={getAriaSort('costPerExecutionUsd')}>{renderHeaderButton('Стоимость/успех', 'costPerExecutionUsd')}</th>
          <th aria-sort={getAriaSort('inputTokens')}>{renderHeaderButton('Входные токены', 'inputTokens')}</th>
          <th aria-sort={getAriaSort('outputTokens')}>{renderHeaderButton('Выходные токены', 'outputTokens')}</th>
          <th aria-sort={getAriaSort('avgLatencySec')}>{renderHeaderButton('Ср. задержка', 'avgLatencySec')}</th>
        </tr>
      </thead>
      <tbody>
        {sortedRows.map((row, index) => (
          <tr key={`${row.modelName ?? ''}-${index}`}>
            <td>{formatModelName(row.modelName)}</td>
            <td>{formatNumber(row.executions)}</td>
            <td>{row.successRate === undefined || row.successRate === null ? '-' : `${row.successRate.toFixed(1)}%`}</td>
            <td>{formatCurrencyMaybe(row.totalCostUsd)}</td>
            <td>{formatCurrencyMaybe(row.costPerExecutionUsd)}</td>
            <td>{formatNumber(row.inputTokens)}</td>
            <td>{formatNumber(row.outputTokens)}</td>
            <td>{row.avgLatencySec === undefined || row.avgLatencySec === null ? '-' : `${row.avgLatencySec.toFixed(2)}s`}</td>
          </tr>
        ))}
      </tbody>
    </table>
  );
};
