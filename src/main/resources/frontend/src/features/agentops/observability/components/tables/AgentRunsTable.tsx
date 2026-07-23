import React from 'react';
import { Button, MessageBar, MessageBarActions, MessageBarBody, Text } from '@fluentui/react-components';
import { Search20Regular } from '@fluentui/react-icons';
import { AppDataGrid, type AppDataGridColumn } from '../../../../../components/fluent/AppDataGrid';
import { AppPageState } from '../../../../../components/fluent/AppPageState';
import { MetricDelta, MetricStatusBadge } from '../../../metrics/components';
import { AgentRunRowDto, RunsDrillDownFilter } from '../../types';
import { formatCurrency, formatDateTime, formatDurationSec, formatNumber, formatPercent } from '../../utils/formatters';
import { buildRunsFilterHints, matchesRunsDrillDownFilter } from '../../utils/runsFilter';
import styles from '../../styles/ObservabilityDashboard.module.css';
import metricStyles from '../../../metrics/components/MetricsFluent.module.css';

interface AgentRunsTableProps {
  rows: AgentRunRowDto[];
  isLoading?: boolean;
  errorMessage?: string | null;
  filter?: RunsDrillDownFilter | null;
  onClearFilter?: () => void;
  onRetry?: () => void;
  onInspectRun?: (run: AgentRunRowDto) => void;
}

const timestamp = (value: string): number => {
  const result = Date.parse(value);
  return Number.isNaN(result) ? 0 : result;
};

const optionalNumber = (value?: number | null): number => value ?? Number.NEGATIVE_INFINITY;

export const AgentRunsTable: React.FC<AgentRunsTableProps> = ({
  rows,
  isLoading = false,
  errorMessage,
  filter,
  onClearFilter,
  onRetry,
  onInspectRun,
}) => {
  if (errorMessage) {
    return (
      <AppPageState
        kind="error"
        title="Не удалось загрузить запуски"
        description={errorMessage}
        actionLabel={onRetry ? 'Повторить' : undefined}
        onAction={onRetry}
      />
    );
  }

  const filteredRows = (filter ? rows.filter((run) => matchesRunsDrillDownFilter(run, filter)) : rows)
    .slice()
    .sort((left, right) => timestamp(right.startedAt) - timestamp(left.startedAt));
  const columns: AppDataGridColumn<AgentRunRowDto>[] = [
    {
      columnId: 'startedAt',
      label: 'Время запуска',
      minWidth: 150,
      compare: (left, right) => timestamp(left.startedAt) - timestamp(right.startedAt),
      renderCell: (run) => formatDateTime(run.startedAt),
    },
    {
      columnId: 'agent',
      label: 'Агент',
      minWidth: 165,
      compare: (left, right) => left.agentName.localeCompare(right.agentName, 'ru'),
      renderCell: (run) => (
        <div className={metricStyles.metricNameCell}>
          <Text weight="semibold">{run.agentName}</Text>
          <Text size={200} className={metricStyles.metricCode}>{run.agentLevel?.trim() || 'Группа не указана'}</Text>
        </div>
      ),
    },
    {
      columnId: 'model',
      label: 'Модель',
      minWidth: 130,
      compare: (left, right) => (left.modelName ?? '').localeCompare(right.modelName ?? '', 'ru'),
      renderCell: (run) => run.modelName?.trim() || '-',
    },
    {
      columnId: 'status',
      label: 'Результат',
      minWidth: 150,
      compare: (left, right) => left.status.localeCompare(right.status, 'ru'),
      renderCell: (run) => (
        <div className={metricStyles.metricNameCell}>
          <MetricStatusBadge status={run.status} />
          {run.verdict ? <MetricStatusBadge status={run.verdict} /> : null}
        </div>
      ),
    },
    {
      columnId: 'usage',
      label: 'Ресурсы',
      minWidth: 170,
      compare: (left, right) => optionalNumber(left.totalTokens) - optionalNumber(right.totalTokens),
      renderCell: (run) => (
        <div className={metricStyles.metricNameCell}>
          <Text>{formatNumber(run.inputTokens)} + {formatNumber(run.outputTokens)} токенов</Text>
          <Text size={200}>{formatDurationSec(run.durationMs)} · повторов: {formatNumber(run.retryCount)}</Text>
        </div>
      ),
    },
    {
      columnId: 'cost',
      label: 'Стоимость',
      minWidth: 150,
      compare: (left, right) => optionalNumber(left.costUsd) - optionalNumber(right.costUsd),
      renderCell: (run) => (
        <div className={metricStyles.metricNameCell}>
          <Text weight="semibold">{formatCurrency(run.costUsd)}</Text>
          <MetricDelta
            value={run.baselineCostDeltaPercent}
            formattedValue={run.baselineCostDeltaPercent == null ? undefined : formatPercent(run.baselineCostDeltaPercent)}
            context="к базовой стоимости"
            betterWhen="down"
          />
        </div>
      ),
    },
  ];
  if (onInspectRun) {
    columns.push({
      columnId: 'action',
      label: 'Диагностика',
      minWidth: 112,
      renderCell: (run) => (
        <Button appearance="secondary" icon={<Search20Regular />} onClick={() => onInspectRun(run)}>
          Инспектор
        </Button>
      ),
    });
  }

  return (
    <>
      {filter ? (
        <MessageBar intent="info" className={styles.filterBanner}>
          <MessageBarBody>
            <Text weight="semibold">Фильтр запусков: «{filter.label}»</Text>
            <div className={styles.filterHints}>
              {buildRunsFilterHints(filter).map((hint) => <MetricStatusBadge key={hint} status="filter" label={hint} showRawStatusInTitle={false} />)}
            </div>
          </MessageBarBody>
          {onClearFilter ? <MessageBarActions><Button appearance="secondary" onClick={onClearFilter}>Сбросить</Button></MessageBarActions> : null}
        </MessageBar>
      ) : null}
      <AppDataGrid
        items={filteredRows}
        columns={columns}
        getRowId={(run) => run.runId}
        getRowLabel={(run) => `${run.agentName}, ${run.status}, ${formatDateTime(run.startedAt)}`}
        ariaLabel="Запуски агентов"
        loading={isLoading}
        emptyTitle="Нет запусков за выбранный период"
        emptyDescription="Измените период или дополнительные фильтры."
        responsiveCards
      />
    </>
  );
};
