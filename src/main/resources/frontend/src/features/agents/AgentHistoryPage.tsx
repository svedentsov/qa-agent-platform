import React, { FC, useCallback, useEffect, useMemo, useState, useRef } from 'react';
import { X, CheckCircle, XCircle, Clock, Bot, ExternalLink, FileText } from 'lucide-react';
import { AgentExecutionHistoryDto } from '../../types';
import { useAgentHistoryStore } from './useAgentHistoryStore';
import { useThemeStore } from '../../state/useThemeStore';
import { useDebounce } from '../../hooks/useDebounce';
import { useRouter } from '../../hooks/useRouter';
import { SectionHeader, SearchInput, Heading } from '../../components';
import {
  CHECKBOX_COLUMN_WIDTH,
  ColumnDef,
  DataTable,
  DataTableProps,
  useTableSettings,
} from '../../components/table';
import sharedStyles from '../knowledge/styles/shared.module.css';
import styles from './AgentHistoryPage.module.css';
import tableStyles from '../../components/table/styles/Table.module.css';

const COLUMNS: ColumnDef<AgentExecutionHistoryDto>[] = [
  { key: 'checkbox', label: '', width: CHECKBOX_COLUMN_WIDTH, sortable: false, visible: true, order: 0 },
  { key: 'agentName', label: 'Агент', width: 'minmax(180px, 1fr)', sortable: true, visible: true, order: 1 },
  { key: 'pipelineName', label: 'Пайплайн', width: 'minmax(150px, 1fr)', sortable: true, visible: true, order: 2 },
  { key: 'status', label: 'Статус', width: '100px', sortable: true, visible: true, order: 3, align: 'center' },
  { key: 'durationMs', label: 'Длительность', width: '120px', sortable: true, visible: true, order: 4, align: 'right' },
  { key: 'startedAt', label: 'Начало', width: '150px', sortable: true, visible: true, order: 5 },
  { key: 'completedAt', label: 'Завершение', width: '150px', sortable: true, visible: true, order: 6 },
  { key: 'actions', label: '', width: '50px', sortable: false, visible: true, order: 7 },
];

const formatDuration = (ms: number | null): string => {
  if (!ms) return '-';
  if (ms < 1000) return `${ms}ms`;
  if (ms < 60000) return `${(ms / 1000).toFixed(2)}s`;
  const minutes = Math.floor(ms / 60000);
  const seconds = Math.floor((ms % 60000) / 1000);
  return `${minutes}m ${seconds}s`;
};

const formatDateTime = (dateStr: string | null): string => {
  if (!dateStr) return '-';
  const date = new Date(dateStr);
  return date.toLocaleString('ru-RU', {
    day: '2-digit',
    month: '2-digit',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
  });
};

const StatusBadge: FC<{ status: string }> = ({ status }) => {
  const statusClasses: Record<string, string> = {
    SUCCESS: styles.statusSuccess,
    FAILURE: styles.statusFailure,
    RUNNING: styles.statusRunning,
  };

  const icons: Record<string, React.ReactNode> = {
    SUCCESS: <CheckCircle size={12} />,
    FAILURE: <XCircle size={12} />,
    RUNNING: <Clock size={12} />,
  };

  return (
    <span className={`${styles.status} ${statusClasses[status] || ''}`}>
      {icons[status]}
      {status}
    </span>
  );
};

const ExecutionDetailPanel: FC<{
  execution: AgentExecutionHistoryDto;
  onClose: () => void;
}> = ({ execution, onClose }) => {
  return (
    <div className={styles.detailPanelContainer}>
      <div className={styles.detailHeader}>
        <h3 className={styles.detailTitle}>
          <Bot size={18} style={{ marginRight: '0.5rem' }} />
          {execution.agentName}
        </h3>
        <button className={styles.closeButton} onClick={onClose}>
          <X size={20} />
        </button>
      </div>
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
    </div>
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

  const contentLayout = useThemeStore((state) => state.contentLayout);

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
  } = useTableSettings<AgentExecutionHistoryDto>('agent-history-table', COLUMNS);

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
            case 'actions':
              return null;
            case 'agentName':
              return (
                <div className={styles.agentNameCell}>
                  <Bot size={16} />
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

  const columnSettings = useMemo(
    (): DataTableProps<AgentExecutionHistoryDto>['columnSettings'] => ({
      allColumns: configuredColumns as ColumnDef<AgentExecutionHistoryDto>[],
      onToggleVisibility: toggleColumnVisibility,
      onMoveColumn: moveColumn,
      onReset: resetSettings,
    }),
    [configuredColumns, moveColumn, resetSettings, toggleColumnVisibility]
  );

  const containerClass = `${sharedStyles.pageContainer} ${contentLayout === 'centered' ? sharedStyles.centeredLayout : ''}`;

  return (
    <div className={containerClass}>
      <div className={styles.mainContent}>
        <div className={styles.pageContent}>
          <SectionHeader
            isPageHeader
            title={<Heading level={2}>История агентов</Heading>}
            actions={
              <>
                {testCaseIdParam && (
                  <button
                    className={styles.clearFilterButton}
                    onClick={clearTestCaseFilter}
                    title="Сбросить фильтр"
                  >
                    <X size={14} />
                    Сбросить фильтр
                  </button>
                )}
                <div style={{ width: '240px', marginLeft: 'auto' }}>
                  <SearchInput
                    value={localSearch}
                    onChange={setLocalSearch}
                    placeholder="Поиск по имени агента..."
                  />
                </div>
              </>
            }
          />

          <div className={styles.contentBody}>
            <div className={styles.tableSection}>
              {testCaseIdParam && (
                <div className={styles.filterInfo}>
                  <FileText size={16} />
                  <span>Фильтр по тест-кейсу: </span>
                  <code>{testCaseIdParam}</code>
                  <button
                    className={styles.goToTestCaseButton}
                    onClick={() => goToTestCase(testCaseIdParam)}
                    title="Перейти к тест-кейсу"
                  >
                    <ExternalLink size={14} />
                    Перейти
                  </button>
                </div>
              )}

              <div
                className={styles.tableContainer}
                tabIndex={0}
                onFocus={handleTableFocus}
                onBlur={handleTableBlur}
              >
                {error ? (
                  <div className={styles.centered}>
                    <div className={styles.errorAlert}>
                      Не удалось загрузить историю: {error.message}
                    </div>
                  </div>
                ) : (
                  <DataTable<AgentExecutionHistoryDto>
                    className={styles.tableWrapper}
                    data={executions}
                    columns={columns}
                    getItemId={(execution) => execution.id}
                    detailingIds={detailingIds}
                    onSelectRow={(id) => {
                      setSelectedExecution((prev) => {
                        if (prev?.id === id) {
                          return null;
                        }
                        return executions.find((e) => e.id === id) ?? prev;
                      });
                    }}
                    isLoading={isLoading || !isColumnsLoaded}
                    sortState={sortState}
                    onSort={handleSort}
                    renderActions={() => null}
                    columnSettings={columnSettings}
                    emptyMessage="Нет записей о запусках агентов"
                  />
                )}
              </div>
            </div>

            {selectedExecution && (
              <div className={styles.detailPanelWrapper}>
                <ExecutionDetailPanel execution={selectedExecution} onClose={() => setSelectedExecution(null)} />
              </div>
            )}
          </div>
        </div>
      </div>
    </div>
  );
};
