import React from 'react';
import { AppIcon, Button, FeedbackBanner, PageState } from '../../../../../components';
import { DataTable, type ColumnDef, type SortState } from '../../../../../components/table';
import { MetricDelta, MetricStatusBadge } from '../../../metrics/components';
import { AgentRunRowDto, RunsDrillDownFilter } from '../../types';
import { formatCurrency, formatDateTime, formatDurationSec, formatNumber, formatPercent } from '../../utils/formatters';
import { buildRunsFilterHints, matchesRunsDrillDownFilter } from '../../utils/runsFilter';
import styles from '../../styles/ObservabilityDashboard.module.css';
import metricStyles from '../../../metrics/components/MetricsPlatform.module.css';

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
  const [sortState, setSortState] = React.useState<SortState>({ field: 'startedAt', desc: true });

  if (errorMessage) {
    return (
      <PageState
        kind="error"
        title="Не удалось загрузить запуски"
        description={errorMessage}
        onRetry={onRetry}
        variant="compact"
      />
    );
  }

  const filteredRows = filter ? rows.filter((run) => matchesRunsDrillDownFilter(run, filter)) : rows;
  const columns: ColumnDef<AgentRunRowDto>[] = [
    {
      key: 'startedAt',
      label: 'Время запуска',
      width: 'minmax(150px, 1fr)',
      sortable: true,
      visible: true,
      order: 0,
      sortValue: (run) => timestamp(run.startedAt),
      render: (run) => formatDateTime(run.startedAt),
    },
    {
      key: 'agent',
      label: 'Агент',
      width: 'minmax(165px, 1fr)',
      sortable: true,
      visible: true,
      order: 1,
      sortValue: (run) => run.agentName,
      render: (run) => (
        <div className={metricStyles.metricNameCell}>
          <strong>{run.agentName}</strong>
          <span className={metricStyles.metricCode}>{run.agentLevel?.trim() || 'Группа не указана'}</span>
        </div>
      ),
    },
    {
      key: 'model',
      label: 'Модель',
      width: 'minmax(130px, 1fr)',
      sortable: true,
      visible: true,
      order: 2,
      sortValue: (run) => run.modelName ?? '',
      render: (run) => run.modelName?.trim() || '-',
    },
    {
      key: 'status',
      label: 'Результат',
      width: 'minmax(150px, 1fr)',
      sortable: true,
      visible: true,
      order: 3,
      sortValue: (run) => run.status,
      render: (run) => (
        <div className={metricStyles.metricNameCell}>
          <MetricStatusBadge status={run.status} />
          {run.verdict ? <MetricStatusBadge status={run.verdict} /> : null}
        </div>
      ),
    },
    {
      key: 'usage',
      label: 'Ресурсы',
      width: 'minmax(170px, 1fr)',
      sortable: true,
      visible: true,
      order: 4,
      sortValue: (run) => optionalNumber(run.totalTokens),
      render: (run) => (
        <div className={metricStyles.metricNameCell}>
          <span>{formatNumber(run.inputTokens)} + {formatNumber(run.outputTokens)} токенов</span>
          <span>{formatDurationSec(run.durationMs)} · повторов: {formatNumber(run.retryCount)}</span>
        </div>
      ),
    },
    {
      key: 'cost',
      label: 'Стоимость',
      width: 'minmax(150px, 1fr)',
      sortable: true,
      visible: true,
      order: 5,
      sortValue: (run) => optionalNumber(run.costUsd),
      render: (run) => (
        <div className={metricStyles.metricNameCell}>
          <strong>{formatCurrency(run.costUsd)}</strong>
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
      key: 'action',
      label: 'Диагностика',
      width: '112px',
      sortable: false,
      visible: true,
      order: 6,
      stretch: false,
      render: (run) => (
        <Button appearance="secondary" icon={<AppIcon name="search" />} onClick={() => onInspectRun(run)}>
          Инспектор
        </Button>
      ),
    });
  }

  return (
    <>
      {filter ? (
        <FeedbackBanner
          tone="info"
          className={styles.filterBanner}
          title={`Фильтр запусков: «${filter.label}»`}
          body={(
            <div className={styles.filterHints}>
              {buildRunsFilterHints(filter).map((hint) => <MetricStatusBadge key={hint} status="filter" label={hint} showRawStatusInTitle={false} />)}
            </div>
          )}
          actions={onClearFilter ? <Button appearance="secondary" onClick={onClearFilter}>Сбросить</Button> : undefined}
        />
      ) : null}
      <DataTable
        data={filteredRows}
        columns={columns}
        getItemId={(run) => run.runId}
        getRowLabel={(run) => `${run.agentName}, ${run.status}, ${formatDateTime(run.startedAt)}`}
        ariaLabel="Запуски агентов"
        isLoading={isLoading}
        loadingMessage="Загрузка запусков…"
        emptyMessage="Нет запусков за выбранный период. Измените период или дополнительные фильтры."
        sortState={sortState}
        onSort={(field) => setSortState((current) => ({
          field,
          desc: current.field === field ? !current.desc : false,
        }))}
        pagination={false}
        responsiveCards
      />
    </>
  );
};
