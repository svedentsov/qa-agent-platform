import React, { FC, useCallback, useEffect, useMemo, useState, useRef } from 'react';
import { X, Bot, ExternalLink, Eye, FileText } from 'lucide-react';
import type { AgentExecutionHistoryDto } from './types';
import { useAgentHistoryStore } from './useAgentHistoryStore';
import { useDebounce } from '../../hooks/useDebounce';
import { useRouter } from '../../hooks/useRouter';
import { formatDateTime } from '../../utils/formatters';
import { Button, DetailsDrawer, Heading, PageState, SectionHeader } from '../../components';
import {
  ColumnDef,
  DataTable,
  TableColumnSettings,
  useTableSettings,
} from '../../components/table';
import { DataTableToolbar, SearchInput, TableToolbarButton } from '../../components/table-toolbar';
import type { ContextMenuItem } from '../../components/menu';
import sharedStyles from '../knowledge/styles/shared.module.css';
import styles from './AgentHistoryPage.module.css';
import tableStyles from '../../components/table/styles/Table.module.css';

export const AGENT_HISTORY_COLUMNS: ColumnDef<AgentExecutionHistoryDto>[] = [
  { key: 'agentName', label: 'Агент', width: 'minmax(180px, 1fr)', sortable: true, visible: true, order: 1 },
  { key: 'pipelineName', label: 'Пайплайн', width: 'minmax(150px, 1fr)', sortable: true, visible: true, order: 2 },
  { key: 'status', label: 'Статус', width: '100px', sortable: true, visible: true, order: 3, align: 'center' },
  { key: 'durationMs', label: 'Длительность', width: '120px', sortable: true, visible: true, order: 4, align: 'right' },
  { key: 'startedAt', label: 'Начало', width: '150px', sortable: true, visible: true, order: 5 },
  { key: 'completedAt', label: 'Завершение', width: '150px', sortable: true, visible: true, order: 6 },
];

const formatDuration = (ms: number | null): string => {
  if (!ms) return '-';
  if (ms < 1000) return `${ms}ms`;
  if (ms < 60000) return `${(ms / 1000).toFixed(2)}s`;
  const minutes = Math.floor(ms / 60000);
  const seconds = Math.floor((ms % 60000) / 1000);
  return `${minutes}m ${seconds}s`;
};

const StatusBadge: FC<{ status: string }> = ({ status }) => {
  const statusClasses: Record<string, string> = {
    SUCCESS: styles.statusSuccess,
    FAILURE: styles.statusFailure,
    RUNNING: styles.statusRunning,
  };

  return (
    <span className={`${styles.status} ${statusClasses[status] || ''}`}>
      {status}
    </span>
  );
};

const ExecutionDetailPanel: FC<{
  execution: AgentExecutionHistoryDto;
  onClose: () => void;
}> = ({ execution, onClose }) => {
  return (
    <DetailsDrawer
      open
      onOpenChange={(open) => { if (!open) onClose(); }}
      modalType="modal"
      title={<span className={styles.detailTitle}><Bot size={18} aria-hidden="true" /> {execution.agentName}</span>}
      ariaLabel={`Детали запуска агента ${execution.agentName}`}
      width="720px"
    >
      <div className={styles.detailBody}>
        <div className={styles.detailSection}>
          <div className={styles.sectionTitle}>Основная информация</div>
          <div className={styles.infoGrid}>
            <div className={styles.infoItem}>
              <span className={styles.infoLabel}>Статус</span>
              <StatusBadge status={execution.status} />
            </div>
            <div className={styles.infoItem}>
              <span className={styles.infoLabel}>Длительность</span>
              <span className={styles.infoValue}>{formatDuration(execution.durationMs)}</span>
            </div>
            <div className={styles.infoItem}>
              <span className={styles.infoLabel}>Начало</span>
              <span className={styles.infoValue}>{formatDateTime(execution.startedAt)}</span>
            </div>
            <div className={styles.infoItem}>
              <span className={styles.infoLabel}>Завершение</span>
              <span className={styles.infoValue}>{formatDateTime(execution.completedAt)}</span>
            </div>
            {execution.pipelineName && (
              <div className={styles.infoItem}>
                <span className={styles.infoLabel}>Пайплайн</span>
                <span className={styles.infoValue}>{execution.pipelineName}</span>
              </div>
            )}
          </div>
        </div>

        {execution.summary && (
          <div className={styles.detailSection}>
            <div className={styles.sectionTitle}>Результат</div>
            <div className={styles.summary}>{execution.summary}</div>
          </div>
        )}

        {execution.errorMessage && (
          <div className={styles.detailSection}>
            <div className={styles.sectionTitle}>Ошибка</div>
            <div className={styles.errorMessage}>{execution.errorMessage}</div>
          </div>
        )}

        {execution.inputPayload && Object.keys(execution.inputPayload).length > 0 && (
          <div className={styles.detailSection}>
            <div className={styles.sectionTitle}>Входные данные</div>
            <pre className={styles.jsonBlock}>{JSON.stringify(execution.inputPayload, null, 2)}</pre>
          </div>
        )}

        {execution.outputResult && Object.keys(execution.outputResult).length > 0 && (
          <div className={styles.detailSection}>
            <div className={styles.sectionTitle}>Выходные данные</div>
            <pre className={styles.jsonBlock}>{JSON.stringify(execution.outputResult, null, 2)}</pre>
          </div>
        )}
      </div>
    </DetailsDrawer>
  );
};

export const AgentHistoryPage: FC = () => {
  const {
    executions,
    isLoading,
    error,
    searchTerm,
    sortState,
    fetchExecutions,
    fetchExecutionsByTestCase,
    searchExecutions,
    setSortState,
    reset,
  } = useAgentHistoryStore();

  const [selectedExecution, setSelectedExecution] = useState<AgentExecutionHistoryDto | null>(null);
  const [localSearch, setLocalSearch] = useState('');
  const debouncedSearch = useDebounce(localSearch, 300);
  const [isTableFocused, setIsTableFocused] = useState(false);

  const { navigate } = useRouter();
  const tableRef = useRef<HTMLDivElement>(null);

  const [testCaseIdParam] = useState<string | null>(() => {
    const params = new URLSearchParams(window.location.search);
    return params.get('test_case_id');
  });


  useEffect(() => {
    if (testCaseIdParam) {
      fetchExecutionsByTestCase(testCaseIdParam, 0);
    } else {
      fetchExecutions(0);
    }
    return () => {
      reset();
    };
  }, [fetchExecutions, fetchExecutionsByTestCase, reset, testCaseIdParam]);

  useEffect(() => {
    if (debouncedSearch !== searchTerm) {
      if (debouncedSearch.trim()) {
        searchExecutions(debouncedSearch);
      } else if (testCaseIdParam) {
        fetchExecutionsByTestCase(testCaseIdParam, 0);
      } else {
        fetchExecutions(0);
      }
    }
  }, [
    debouncedSearch,
    fetchExecutions,
    fetchExecutionsByTestCase,
    searchExecutions,
    searchTerm,
    testCaseIdParam,
  ]);

  const goToTestCase = (tcId: string) => {
    navigate(`/tms/${tcId}`);
  };

  const clearTestCaseFilter = () => {
    navigate('/agent-history');
  };

  const retryLoad = () => {
    if (testCaseIdParam) {
      void fetchExecutionsByTestCase(testCaseIdParam, 0);
    } else {
      void fetchExecutions(0);
    }
  };

  const handleTableFocus = () => setIsTableFocused(true);
  const handleTableBlur = () => setIsTableFocused(false);

  useEffect(() => {
    if (!isTableFocused) return;
    if (!tableRef.current?.contains(document.activeElement)) {
      tableRef.current?.focus();
    }

    const handleKeyDown = (e: KeyboardEvent) => {
      if (executions.length === 0) return;

      const currentIndex = selectedExecution
        ? executions.findIndex((ex) => ex.id === selectedExecution.id)
        : -1;

      if (e.key === 'ArrowDown') {
        e.preventDefault();
        const nextIndex = currentIndex < executions.length - 1 ? currentIndex + 1 : 0;
        setSelectedExecution(executions[nextIndex]);
      } else if (e.key === 'ArrowUp') {
        e.preventDefault();
        const prevIndex = currentIndex > 0 ? currentIndex - 1 : executions.length - 1;
        setSelectedExecution(executions[prevIndex]);
      }
    };

    window.addEventListener('keydown', handleKeyDown);
    return () => window.removeEventListener('keydown', handleKeyDown);
  }, [isTableFocused, executions, selectedExecution]);

  const {
    columns: configuredColumns,
    isLoaded: isColumnsLoaded,
    toggleColumnVisibility,
    moveColumn,
    resetSettings,
  } = useTableSettings<AgentExecutionHistoryDto>('agent-history-table', AGENT_HISTORY_COLUMNS);

  const handleSort = useCallback(
    (field: string) => {
      setSortState({
        field,
        desc: sortState.field === field ? !sortState.desc : false,
      });
    },
    [sortState, setSortState]
  );

  const columns = useMemo(
    (): ColumnDef<AgentExecutionHistoryDto>[] =>
      (configuredColumns as ColumnDef<AgentExecutionHistoryDto>[]).map((col) => ({
        ...col,
        render: (execution: AgentExecutionHistoryDto) => {
          switch (col.key) {
            case 'checkbox':
              return null;
            case 'agentName':
              return (
                <div className={styles.agentNameCell}>
                  <span className={tableStyles.tableText}>{execution.agentName}</span>
                </div>
              );
            case 'pipelineName':
              return <span className={tableStyles.tableTextMuted}>{execution.pipelineName || '-'}</span>;
            case 'status':
              return <StatusBadge status={execution.status} />;
            case 'durationMs':
              return <span className={`${tableStyles.tableTextMuted} ${tableStyles.tableNumeric}`}>{formatDuration(execution.durationMs)}</span>;
            case 'startedAt':
              return <span className={tableStyles.tableTextMuted}>{formatDateTime(execution.startedAt)}</span>;
            case 'completedAt':
              return <span className={tableStyles.tableTextMuted}>{formatDateTime(execution.completedAt)}</span>;
            default:
              return null;
          }
        },
      })),
    [configuredColumns]
  );

  const detailingIds = useMemo(
    () => (selectedExecution ? new Set([selectedExecution.id]) : new Set<string>()),
    [selectedExecution]
  );

  const getAdditionalContextMenuItems = useCallback((
    execution: AgentExecutionHistoryDto,
    actionExecutions: AgentExecutionHistoryDto[],
  ): ContextMenuItem[] => actionExecutions.length === 1 ? [{
    key: 'open-execution',
    label: 'Открыть детали',
    icon: <Eye size={14} />,
    onClick: () => setSelectedExecution(execution),
  }] : [], []);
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
            title={<Heading level={2}>История агентов</Heading>}
          />

          <div className={styles.contentBody}>
            <div className={styles.tableSection}>
              <DataTableToolbar
                left={(
                  <>
                    <SearchInput
                      value={localSearch}
                      onChange={setLocalSearch}
                      placeholder="Поиск по имени агента..."
                    />
                {testCaseIdParam && (
                  <Button
                    variant="secondary"
                    className={styles.clearFilterButton}
                    onClick={clearTestCaseFilter}
                    title="Сбросить фильтр"
                    icon={<X size={14} />}
                  >
                    Сбросить фильтр
                  </Button>
                )}
                  </>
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

              {testCaseIdParam && (
                <div className={styles.filterInfo}>
                  <FileText size={16} />
                  <span>Фильтр по тест-кейсу: </span>
                  <code>{testCaseIdParam}</code>
                  <Button
                    variant="secondary"
                    className={styles.goToTestCaseButton}
                    onClick={() => goToTestCase(testCaseIdParam)}
                    title="Перейти к тест-кейсу"
                    icon={<ExternalLink size={14} />}
                  >
                    Перейти
                  </Button>
                </div>
              )}

              <div
                className={styles.tableContainer}
                tabIndex={0}
                onFocus={handleTableFocus}
                onBlur={handleTableBlur}
              >
                {error ? (
                  <PageState
                    kind="error"
                    variant="compact"
                    title="Не удалось загрузить историю"
                    description={error.message}
                    onRetry={retryLoad}
                  />
                ) : (
                  <DataTable<AgentExecutionHistoryDto>
                    className={styles.tableWrapper}
                    data={executions}
                    columns={columns}
                    getItemId={(execution) => execution.id}
                    detailingIds={detailingIds}
                    onRowClick={(execution) => {
                      setSelectedExecution((prev) => {
                        if (prev?.id === execution.id) {
                          return null;
                        }
                        return execution;
                      });
                    }}
                    isLoading={isLoading || !isColumnsLoaded}
                    sortState={sortState}
                    onSort={handleSort}
                    onMoveColumn={moveColumn}
                    getAdditionalContextMenuItems={getAdditionalContextMenuItems}
                    emptyMessage="Нет записей о запусках агентов"
                    responsiveCards
                  />
                )}
              </div>
            </div>

            {selectedExecution && <ExecutionDetailPanel execution={selectedExecution} onClose={() => setSelectedExecution(null)} />}
          </div>
        </div>
      </div>
    </div>
  );
};
