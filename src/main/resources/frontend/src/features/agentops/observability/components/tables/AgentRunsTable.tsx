import React from 'react';
import { Search } from 'lucide-react';
import { AgentRunRowDto, RunsDrillDownFilter } from '../../types';
import { formatCurrency, formatDateTime, formatDurationSec, formatNumber, formatPercent } from '../../utils/formatters';
import { buildRunsFilterHints, matchesRunsDrillDownFilter } from '../../utils/runsFilter';
import { StatusPill } from '../atoms/StatusPill';
import styles from '../../styles/ObservabilityDashboard.module.css';

interface AgentRunsTableProps {
  rows: AgentRunRowDto[];
  isLoading?: boolean;
  errorMessage?: string | null;
  filter?: RunsDrillDownFilter | null;
  onClearFilter?: () => void;
  onRetry?: () => void;
  onInspectRun?: (run: AgentRunRowDto) => void;
}

type RunsSortKey =
  | 'startedAt'
  | 'agentName'
  | 'agentLevel'
  | 'modelName'
  | 'status'
  | 'inputTokens'
  | 'outputTokens'
  | 'durationMs'
  | 'retryCount'
  | 'verdict'
  | 'costUsd'
  | 'baselineCostDeltaPercent';

const toComparableValue = (run: AgentRunRowDto, key: RunsSortKey): number | string => {
  if (key === 'startedAt') {
    const timestamp = Date.parse(run.startedAt);
    return Number.isNaN(timestamp) ? 0 : timestamp;
  }

  const value = run[key];
  if (value === undefined || value === null) {
    return 0;
  }
  return typeof value === 'string' ? value.toLowerCase() : value;
};

export const AgentRunsTable: React.FC<AgentRunsTableProps> = ({
  rows,
  isLoading = false,
  errorMessage,
  filter,
  onClearFilter,
  onRetry,
  onInspectRun,
}) => {
  const [sortKey, setSortKey] = React.useState<RunsSortKey>('startedAt');
  const [sortDirection, setSortDirection] = React.useState<'asc' | 'desc'>('desc');

  const handleSort = (key: RunsSortKey) => {
    if (sortKey === key) {
      setSortDirection((prev) => (prev === 'asc' ? 'desc' : 'asc'));
      return;
    }
    setSortKey(key);
    setSortDirection('desc');
  };

  const getAriaSort = (key: RunsSortKey): React.AriaAttributes['aria-sort'] => {
    if (sortKey !== key) {
      return 'none';
    }
    return sortDirection === 'asc' ? 'ascending' : 'descending';
  };

  const renderHeaderButton = (label: string, key: RunsSortKey) => (
    <button
      type="button"
      className={styles.tableHeaderButton}
      onClick={() => handleSort(key)}
      aria-label={`Сортировать по колонке ${label}`}
    >
      {label}
      {sortKey === key ? (sortDirection === 'asc' ? ' ↑' : ' ↓') : ''}
    </button>
  );

  const renderDelta = (value?: number): React.ReactNode => {
    if (value === undefined || value === null || Number.isNaN(value)) {
      return '-';
    }
    const toneClass = value > 0 ? styles.deltaUp : value < 0 ? styles.deltaDown : styles.deltaNeutral;
    return <span className={toneClass}>{formatPercent(value)}</span>;
  };

  const renderVerdict = (value?: string): React.ReactNode => {
    if (!value || !value.trim()) {
      return '-';
    }
    return <StatusPill value={value.toUpperCase()} />;
  };

  if (isLoading) {
    return <div className={styles.loadingState}>Загрузка запусков агентов...</div>;
  }

  if (errorMessage) {
    return (
      <div className={styles.errorState}>
        <div>Не удалось загрузить запуски: {errorMessage}</div>
        {onRetry && (
          <button type="button" className={styles.secondaryButton} onClick={onRetry}>
            Повторить
          </button>
        )}
      </div>
    );
  }

  const filteredRows = filter ? rows.filter((run) => matchesRunsDrillDownFilter(run, filter)) : rows;
  const sortedRows = [...filteredRows].sort((left, right) => {
    const leftValue = toComparableValue(left, sortKey);
    const rightValue = toComparableValue(right, sortKey);

    let compareResult = 0;
    if (typeof leftValue === 'string' && typeof rightValue === 'string') {
      compareResult = leftValue.localeCompare(rightValue);
    } else {
      compareResult = Number(leftValue) - Number(rightValue);
    }

    return sortDirection === 'asc' ? compareResult : -compareResult;
  });

  if (sortedRows.length === 0) {
    return <div className={styles.emptyState}>Нет запусков за выбранный период.</div>;
  }

  return (
    <>
      {filter && (
        <div className={styles.filterBanner}>
          <div className={styles.filterBannerContent}>
            <span>Фильтр запусков: "{filter.label}"</span>
            <div className={styles.filterHints}>
              {buildRunsFilterHints(filter).map((hint) => (
                <span key={hint} className={styles.filterHintChip}>
                  {hint}
                </span>
              ))}
            </div>
          </div>
          {onClearFilter && (
            <button type="button" className={styles.secondaryButton} onClick={onClearFilter}>
              Сбросить
            </button>
          )}
        </div>
      )}
      <table className={styles.dataTable}>
        <thead>
          <tr>
            <th aria-sort={getAriaSort('startedAt')}>{renderHeaderButton('Время запуска', 'startedAt')}</th>
            <th aria-sort={getAriaSort('agentName')}>{renderHeaderButton('Агент', 'agentName')}</th>
            <th aria-sort={getAriaSort('agentLevel')}>{renderHeaderButton('Группа', 'agentLevel')}</th>
            <th aria-sort={getAriaSort('modelName')}>{renderHeaderButton('Модель', 'modelName')}</th>
            <th aria-sort={getAriaSort('status')}>{renderHeaderButton('Статус', 'status')}</th>
            <th aria-sort={getAriaSort('inputTokens')}>{renderHeaderButton('Входные токены', 'inputTokens')}</th>
            <th aria-sort={getAriaSort('outputTokens')}>{renderHeaderButton('Выходные токены', 'outputTokens')}</th>
            <th aria-sort={getAriaSort('durationMs')}>{renderHeaderButton('Длительность', 'durationMs')}</th>
            <th aria-sort={getAriaSort('retryCount')}>{renderHeaderButton('Повторы', 'retryCount')}</th>
            <th aria-sort={getAriaSort('verdict')}>{renderHeaderButton('Вердикт', 'verdict')}</th>
            <th aria-sort={getAriaSort('costUsd')}>{renderHeaderButton('Стоимость', 'costUsd')}</th>
            <th aria-sort={getAriaSort('baselineCostDeltaPercent')}>{renderHeaderButton('Δ к базовой стоимости', 'baselineCostDeltaPercent')}</th>
            {onInspectRun ? <th>Диагностика</th> : null}
          </tr>
        </thead>
        <tbody>
          {sortedRows.map((run) => (
            <tr key={run.runId}>
              <td>{formatDateTime(run.startedAt)}</td>
              <td>{run.agentName}</td>
              <td>{run.agentLevel && run.agentLevel.trim().length > 0 ? run.agentLevel : '-'}</td>
              <td>{run.modelName && run.modelName.trim().length > 0 ? run.modelName : '-'}</td>
              <td>
                <StatusPill value={run.status} />
              </td>
              <td>{formatNumber(run.inputTokens)}</td>
              <td>{formatNumber(run.outputTokens)}</td>
              <td>{formatDurationSec(run.durationMs)}</td>
              <td>{formatNumber(run.retryCount)}</td>
              <td>{renderVerdict(run.verdict)}</td>
              <td>{formatCurrency(run.costUsd)}</td>
              <td>{renderDelta(run.baselineCostDeltaPercent)}</td>
              {onInspectRun ? (
                <td>
                  <button type="button" className={styles.secondaryButton} onClick={() => onInspectRun(run)}>
                    <Search size={14} />
                    Инспектор
                  </button>
                </td>
              ) : null}
            </tr>
          ))}
        </tbody>
      </table>
    </>
  );
};
