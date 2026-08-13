import React, { FC, useCallback, useEffect, useMemo, useState } from 'react';
import { AlertCircle, BarChart3, CheckCircle, Clock, Eye, GitBranch, Loader2, Play, X } from 'lucide-react';
import toast from 'react-hot-toast';
import type { PipelineDefinition, PipelineExecution, PipelineStats } from './types/pipelineApiTypes';
import { api } from '../../api';
import { usePageTitleStore } from '../../state/usePageTitleStore';
import { useFilteredPipelines, usePipelinesStore } from './usePipelinesStore';
import { PipelineStatsChart } from './components/PipelineStatsChart';
import { PipelineDetailPanel } from './components/PipelineDetailPanel';
import { Heading, SectionHeader } from '../../components';
import {
  CHECKBOX_COLUMN_WIDTH,
  ColumnDef,
  DataTable,
  SortState,
  TableColumnSettings,
  useTableSelection,
  useTableSettings,
} from '../../components/table';
import { DataTableToolbar, SearchInput, TableToolbarButton } from '../../components/table-toolbar';
import type { ContextMenuItem } from '../../components/menu';
import sharedStyles from '../knowledge/styles/shared.module.css';
import styles from './PipelinesPage.module.css';
import tableStyles from '../../components/table/styles/Table.module.css';

export const PIPELINE_COLUMNS: ColumnDef<PipelineDefinition>[] = [
  { key: 'checkbox', label: '', width: CHECKBOX_COLUMN_WIDTH, sortable: false, visible: true, order: 0 },
  { key: 'name', label: 'Название', width: 'minmax(220px, 280px)', sortable: true, visible: true, order: 1 },
  { key: 'description', label: 'Описание', width: 'minmax(300px, 2fr)', sortable: true, visible: true, order: 2 },
  { key: 'stagesCount', label: 'Этапы', width: '100px', sortable: true, visible: true, order: 3, align: 'center' },
  { key: 'lastRun', label: 'Последний запуск', width: '140px', sortable: true, visible: false, order: 4 },
];

const formatPipelineStatus = (status: string): string => {
  switch (status) {
    case 'COMPLETED':
      return 'Завершен';
    case 'FAILED':
      return 'Ошибка';
    case 'RUNNING':
      return 'Выполняется';
    case 'PENDING':
      return 'Ожидает';
    case 'CANCELLED':
      return 'Отменен';
    default:
      return status;
  }
};

const StatusBadge: FC<{ status: string }> = ({ status }) => {
  const getStatusStyle = () => {
    switch (status) {
      case 'COMPLETED':
        return { bg: 'hsl(142 70% 45% / 0.1)', color: '#10b981', icon: CheckCircle };
      case 'FAILED':
        return { bg: 'hsl(0 84% 60% / 0.1)', color: '#ef4444', icon: AlertCircle };
      case 'RUNNING':
        return { bg: 'hsl(38 92% 50% / 0.1)', color: '#f59e0b', icon: Loader2 };
      default:
        return { bg: 'hsl(215 20% 65% / 0.1)', color: '#64748b', icon: Clock };
    }
  };

  const { bg, color, icon: Icon } = getStatusStyle();
  return (
    <span
      style={{
        backgroundColor: bg,
        color,
        padding: '0.125rem 0.5rem',
        borderRadius: '4px',
        fontSize: '0.625rem',
        display: 'inline-flex',
        alignItems: 'center',
        gap: '0.25rem',
      }}
    >
      <Icon size={10} className={status === 'RUNNING' ? styles.spinning : ''} />
      {formatPipelineStatus(status)}
    </span>
  );
};

const PipelineRunPanel: FC<{ pipeline: PipelineDefinition; onClose: () => void }> = ({ pipeline, onClose }) => {
  const { runPipeline, isRunning, runResult } = usePipelinesStore();
  const [inputJson, setInputJson] = useState('{}');

  const handleRun = () => {
    try {
      const args = JSON.parse(inputJson);
      runPipeline(pipeline.name, args);
    } catch {
      toast.error('Некорректный JSON');
    }
  };

  return (
    <div className={styles.runPanelContainer}>
      <div className={styles.runPanelHeader}>
        <h3 className={styles.runPanelTitle}>Запуск пайплайна</h3>
        <button className={styles.closeButton} onClick={onClose}>
          <X size={20} />
        </button>
      </div>
      <div className={styles.runPanelBody}>
        <div className={styles.runSection}>
          <div className={styles.sectionTitle}>
            <Play size={14} style={{ marginRight: '0.5rem' }} />
            Входные данные
          </div>
          <textarea
            className={styles.runInput}
            value={inputJson}
            onChange={(e) => setInputJson(e.target.value)}
            placeholder='{"key":"value"}'
          />
          <button className={styles.runButton} onClick={handleRun} disabled={isRunning}>
            {isRunning ? (
              <>
                <Loader2 size={16} className={styles.spinning} style={{ marginRight: '0.5rem' }} />
                Выполнение...
              </>
            ) : (
              <>
                <Play size={16} style={{ marginRight: '0.5rem' }} />
                Запустить
              </>
            )}
          </button>
        </div>

        {runResult && (
          <div className={styles.resultBlock}>
            <div className={styles.resultTitle}>Результат</div>
            <pre className={styles.resultJson}>{JSON.stringify(runResult, null, 2)}</pre>
          </div>
        )}
      </div>
    </div>
  );
};

const PipelineStatsPanel: FC<{ pipeline: PipelineDefinition; onClose: () => void }> = ({ pipeline, onClose }) => {
  const [stats, setStats] = useState<PipelineStats | null>(null);
  const [executions, setExecutions] = useState<PipelineExecution[]>([]);
  const [loading, setLoading] = useState(true);

  useEffect(() => {
    Promise.all([api.getPipelineStats(pipeline.name), api.getPipelineExecutions(pipeline.name, 0, 20)])
      .then(([statsData, execData]) => {
        setStats(statsData);
        setExecutions(execData);
      })
      .catch(console.error)
      .finally(() => setLoading(false));
  }, [pipeline.name]);

  const formatDate = (dateStr: string) =>
    new Date(dateStr).toLocaleString('ru-RU', {
      day: '2-digit',
      month: '2-digit',
      hour: '2-digit',
      minute: '2-digit',
    });

  const formatDuration = (ms: number | null | undefined) => {
    if (!ms) return '-';
    if (ms < 1000) return `${ms}ms`;
    return `${(ms / 1000).toFixed(1)}s`;
  };

  return (
    <div className={styles.statsPanelContainer}>
      <div className={styles.statsPanelHeader}>
        <h3 className={styles.statsPanelTitle}>Статистика и история</h3>
        <button className={styles.closeButton} onClick={onClose}>
          <X size={20} />
        </button>
      </div>
      <div className={styles.statsPanelBody}>
        {loading ? (
          <div className={styles.centered}>
            <Loader2 className={styles.spinning} />
          </div>
        ) : (
          <>
            {stats && <PipelineStatsChart stats={stats} pipelineName={pipeline.name} />}
            <div className={styles.historySection}>
              <div className={styles.sectionTitle}>Последние запуски</div>
              {executions.length === 0 ? (
                <p className={styles.noData}>Запуски не найдены</p>
              ) : (
                <div className={styles.historyList}>
                  {executions.map((exec) => (
                    <div key={exec.id} className={styles.historyItem}>
                      <div className={styles.historyHeader}>
                        <StatusBadge status={exec.status} />
                        <span className={styles.historyDate}>{formatDate(exec.startedAt)}</span>
                      </div>
                      <div className={styles.historyMeta}>
                        <span>Длительность: {formatDuration(exec.durationMs)}</span>
                        {exec.triggeredBy && <span>Запустил: {exec.triggeredBy}</span>}
                      </div>
                      {exec.errorMessage && <div className={styles.historyError}>{exec.errorMessage}</div>}
                    </div>
                  ))}
                </div>
              )}
            </div>
          </>
        )}
      </div>
    </div>
  );
};

export const PipelinesPage: FC = () => {
  const fetchPipelines = usePipelinesStore((state) => state.fetchPipelines);
  const detailPanelPipeline = usePipelinesStore((state) => state.detailPanelPipeline);
  const openDetailPanel = usePipelinesStore((state) => state.openDetailPanel);
  const searchTerm = usePipelinesStore((state) => state.searchTerm);
  const setSearchTerm = usePipelinesStore((state) => state.setSearchTerm);

  const { filteredPipelines, isLoading, error, isAnyFilterActive } = useFilteredPipelines();
  const [sortState, setSortState] = useState<SortState>({ field: 'name', desc: false });
  const setTitle = usePageTitleStore((state) => state.setTitle);

  const [runPipelineName, setRunPipelineName] = useState<string | null>(null);
  const [statsPipelineName, setStatsPipelineName] = useState<string | null>(null);

  useEffect(() => {
    fetchPipelines();
    return () => setTitle(null);
  }, [fetchPipelines, setTitle]);

  useEffect(() => {
    const handleNavigate = (event: CustomEvent) => openDetailPanel(event.detail);
    window.addEventListener('pipeline-detail-navigate', handleNavigate as EventListener);
    return () => window.removeEventListener('pipeline-detail-navigate', handleNavigate as EventListener);
  }, [openDetailPanel]);

  useEffect(() => {
    setTitle(detailPanelPipeline ? detailPanelPipeline.name : null);
  }, [detailPanelPipeline, setTitle]);

  const {
    columns: configuredColumns,
    isLoaded: isColumnsLoaded,
    toggleColumnVisibility,
    moveColumn,
    resetSettings,
  } = useTableSettings<PipelineDefinition>('pipelines-table', PIPELINE_COLUMNS);

  const columns = useMemo(
    (): ColumnDef<PipelineDefinition>[] =>
      configuredColumns.map((col) => ({
        ...col,
        render: (pipeline: PipelineDefinition) => {
          switch (col.key) {
            case 'checkbox':
              return null;
            case 'name':
              return (
                <div className={styles.mainInfo}>
                  <button type="button" className={styles.pipelineNameBtn} onClick={() => openDetailPanel(pipeline)}>
                    {pipeline.name}
                  </button>
                </div>
              );
            case 'description':
              return (
                <div className={styles.descriptionCell}>
                  <span className={tableStyles.tableTextMuted}>{pipeline.description || 'Нет описания'}</span>
                </div>
              );
            case 'stagesCount':
              return (
                <div className={styles.stagesCell}>
                  <GitBranch size={14} className={styles.stagesIcon} />
                  <span className={`${tableStyles.tableText} ${tableStyles.tableNumeric}`}>{pipeline.stages?.length || 0}</span>
                </div>
              );
            case 'lastRun':
              return <span className={tableStyles.tableTextMuted}>-</span>;
            default:
              return null;
          }
        },
      })),
    [configuredColumns, openDetailPanel]
  );

  const sortedPipelines = useMemo(() => {
    const sorted = [...filteredPipelines];
    sorted.sort((a, b) => {
      if (sortState.field === 'stagesCount') {
        const ac = a.stages?.length ?? 0;
        const bc = b.stages?.length ?? 0;
        return sortState.desc ? bc - ac : ac - bc;
      }

      const field = sortState.field as keyof PipelineDefinition;
      const av = a[field];
      const bv = b[field];

      if (typeof av === 'string' && typeof bv === 'string') {
        const cmp = av.localeCompare(bv, 'ru');
        return sortState.desc ? -cmp : cmp;
      }

      return 0;
    });
    return sorted;
  }, [filteredPipelines, sortState]);

  const pipelineIds = useMemo(() => sortedPipelines.map((p) => p.name), [sortedPipelines]);
  const detailingIds = useMemo(
    () => (detailPanelPipeline ? new Set([detailPanelPipeline.name]) : new Set<string>()),
    [detailPanelPipeline]
  );
  const { selectedIds, isAllSelected, isIndeterminate, selectAll, selectRow, setSelectedIds } = useTableSelection(pipelineIds);

  const handleSort = useCallback((field: string) => {
    setSortState((prev) => ({
      field,
      desc: prev.field === field ? !prev.desc : false,
    }));
  }, []);

  const getAdditionalContextMenuItems = useCallback((
    pipeline: PipelineDefinition,
    actionPipelines: PipelineDefinition[],
  ): ContextMenuItem[] => {
    if (actionPipelines.length !== 1) {
      return [];
    }

    return [
      {
        key: 'open-pipeline',
        label: 'Открыть детали',
        icon: <Eye size={14} />,
        onClick: () => openDetailPanel(pipeline),
      },
      {
        key: 'run-pipeline',
        label: 'Запустить',
        icon: <Play size={14} />,
        onClick: () => setRunPipelineName(pipeline.name),
      },
      {
        key: 'pipeline-stats',
        label: 'Статистика и история',
        icon: <BarChart3 size={14} />,
        onClick: () => setStatsPipelineName(pipeline.name),
      },
    ];
  }, [openDetailPanel]);
  const configurableColumns = useMemo(
    () => configuredColumns.filter((column) => column.key !== 'checkbox' && column.key !== 'actions'),
    [configuredColumns]
  );
  const visibleConfigurableColumnsCount = useMemo(
    () => configurableColumns.filter((column) => column.visible).length,
    [configurableColumns]
  );

  const containerClass = sharedStyles.pageContainer;

  return (
    <div className={containerClass}>
      <div className={styles.mainContent}>
        <div className={styles.pageContent}>
          <SectionHeader
            isPageHeader
            title={<Heading level={2}>Каталог пайплайнов</Heading>}
          />

          <div className={styles.contentBody}>
            <div className={styles.tableContainer}>
              <DataTableToolbar
                left={(
                  <SearchInput
                    value={searchTerm}
                    onChange={(event) => setSearchTerm(event.target.value)}
                    placeholder="Поиск пайплайнов..."
                  />
                )}
                right={isColumnsLoaded ? (
                  <TableColumnSettings
                    columns={configuredColumns}
                    onToggleVisibility={toggleColumnVisibility}
                    onMoveColumn={moveColumn}
                    onReset={resetSettings}
                    trigger={(
                      <TableToolbarButton
                        type="button"
                        iconOnly={false}
                        tooltip="Настройка колонок"
                        aria-label={`Настройка колонок: ${visibleConfigurableColumnsCount} из ${configurableColumns.length}`}
                      >
                        Колонки {visibleConfigurableColumnsCount}/{configurableColumns.length}
                      </TableToolbarButton>
                    )}
                  />
                ) : undefined}
              />
              {error ? (
                <div className={styles.centered}>
                  <div className={styles.errorAlert}>Не удалось загрузить пайплайны: {error.message}</div>
                </div>
              ) : (
                <DataTable<PipelineDefinition>
                  className={styles.tableWrapper}
                  data={sortedPipelines}
                  columns={columns}
                  getItemId={(pipeline) => pipeline.name}
                  selectedIds={selectedIds}
                  detailingIds={detailingIds}
                  onSelectRow={selectRow}
                  onSelectAll={selectAll}
                  onSelectIds={setSelectedIds}
                  isAllSelected={isAllSelected}
                  isIndeterminate={isIndeterminate}
                  isLoading={isLoading || !isColumnsLoaded}
                  sortState={sortState}
                  onSort={handleSort}
                  onMoveColumn={moveColumn}
                  getAdditionalContextMenuItems={getAdditionalContextMenuItems}
                  emptyMessage={isAnyFilterActive ? 'По активным фильтрам пайплайны не найдены.' : 'Пайплайны не найдены.'}
                />
              )}
            </div>

            {detailPanelPipeline && (
              <div className={styles.detailPanelWrapper}>
                <PipelineDetailPanel pipeline={detailPanelPipeline} allPipelines={sortedPipelines} onClose={() => openDetailPanel(null)} />
              </div>
            )}
          </div>
        </div>
      </div>

      {runPipelineName && <PipelineRunPanel pipeline={filteredPipelines.find((p) => p.name === runPipelineName)!} onClose={() => setRunPipelineName(null)} />}
      {statsPipelineName && <PipelineStatsPanel pipeline={filteredPipelines.find((p) => p.name === statsPipelineName)!} onClose={() => setStatsPipelineName(null)} />}
    </div>
  );
};
