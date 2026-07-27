import React, { useState, useEffect, useMemo, useCallback } from 'react';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import { Pause, CheckCircle, XCircle, Clock, Loader2, Plus, PlayCircle, StopCircle, Download, Copy, Trash2 } from 'lucide-react';
import * as api from '../api/testRunApi';
import * as testCaseApi from '../api/testCaseApi';
import { confirmAction } from '@/components/confirmation/confirmAction';
import {
  TestRun,
  RunStatus,
  RunStatusLabels,
  RunStatusColors,
  ResultStatusLabels,
  ResultStatusColors,
  ResultStatusType,
  RunStatistics,
  TestRunResult,
} from '../types';
import { Heading } from '../../../components/elements';
import { TestRunsTable } from './TestRunsTable';
import { useTableSelection } from '../../../components/table';
import { BulkActionButton, DataTableToolbar, SearchInput, FilterButton } from '../../../components/table-toolbar';
import { Content, SectionHeader } from '../../../components/containers';
import { TestRunFilters, TestRunsFilterPanel } from './TestRunsFilterPanel';
import toast from 'react-hot-toast';
import styles from './ProjectTestCasesContent.module.css';

interface TestRunsTabProps {
  projectId: string;
  isCreateModalOpen?: boolean;
  onCloseCreateModal?: () => void;
}

// Конфигурация фильтров для тестовых прогонов
const RUN_FILTER_CONFIGS = [
  {
    key: 'status',
    label: 'Статус',
    options: [
      { value: RunStatus.PLANNED, label: RunStatusLabels[RunStatus.PLANNED] },
      { value: RunStatus.IN_PROGRESS, label: RunStatusLabels[RunStatus.IN_PROGRESS] },
      { value: RunStatus.COMPLETED, label: RunStatusLabels[RunStatus.COMPLETED] },
      { value: RunStatus.CANCELLED, label: RunStatusLabels[RunStatus.CANCELLED] },
      { value: RunStatus.PAUSED, label: RunStatusLabels[RunStatus.PAUSED] },
    ],
  },
];

const EMPTY_RUN_FILTERS: TestRunFilters = {
  status: null,
  environment: null,
  createdBy: null,
  createdAt: null,
  startedAt: null,
  completedAt: null,
  totalCases: null,
  progress: null,
  passRate: null,
  failures: null,
};

const DAY_MS = 24 * 60 * 60 * 1000;

const isNonEmptyString = (value: string | undefined | null): value is string => Boolean(value);

const matchesDatePreset = (dateString: string | undefined, preset: string | null): boolean => {
  if (!preset) return true;
  if (!dateString) return false;

  const date = new Date(dateString);
  if (Number.isNaN(date.getTime())) return false;

  const now = new Date();
  const startOfToday = new Date(now.getFullYear(), now.getMonth(), now.getDate()).getTime();
  const startOfTomorrow = startOfToday + DAY_MS;
  const time = date.getTime();

  switch (preset) {
    case 'today':
      return time >= startOfToday && time < startOfTomorrow;
    case 'last7':
      return time >= now.getTime() - 7 * DAY_MS;
    case 'last30':
      return time >= now.getTime() - 30 * DAY_MS;
    case 'older30':
      return time < now.getTime() - 30 * DAY_MS;
    default:
      return true;
  }
};

const getProgressPercent = (run: TestRun): number => {
  if (run.totalCases <= 0) return 0;
  const completed = run.passedCount + run.failedCount + run.blockedCount + run.skippedCount;
  return Math.round((completed / run.totalCases) * 100);
};

const getPassRate = (run: TestRun): number => (
  run.totalCases > 0 ? Math.round((run.passedCount / run.totalCases) * 100) : 0
);

const matchesTotalCasesFilter = (totalCases: number, filter: string | null): boolean => {
  switch (filter) {
    case 'none':
      return totalCases === 0;
    case '1-10':
      return totalCases >= 1 && totalCases <= 10;
    case '11-50':
      return totalCases >= 11 && totalCases <= 50;
    case '51plus':
      return totalCases >= 51;
    default:
      return true;
  }
};

const matchesProgressFilter = (progress: number, filter: string | null): boolean => {
  switch (filter) {
    case 'notStarted':
      return progress <= 0;
    case 'inProgress':
      return progress > 0 && progress < 100;
    case 'complete':
      return progress >= 100;
    default:
      return true;
  }
};

const matchesPassRateFilter = (passRate: number, filter: string | null): boolean => {
  switch (filter) {
    case 'zero':
      return passRate === 0;
    case 'under50':
      return passRate > 0 && passRate < 50;
    case '50-79':
      return passRate >= 50 && passRate < 80;
    case '80plus':
      return passRate >= 80;
    case 'perfect':
      return passRate === 100;
    default:
      return true;
  }
};

export const TestRunsTab: React.FC<TestRunsTabProps> = ({ projectId, isCreateModalOpen: externalIsCreateModalOpen, onCloseCreateModal }) => {
  const queryClient = useQueryClient();
  const [selectedRun, setSelectedRun] = useState<TestRun | null>(null);
  const [internalIsCreateModalOpen, setInternalIsCreateModalOpen] = useState(false);
  
  // Состояние поиска и фильтров
  const [searchQuery, setSearchQuery] = useState('');
  const [showFilters, setShowFilters] = useState(false);
  const [filterValues, setFilterValues] = useState<TestRunFilters>(EMPTY_RUN_FILTERS);
  const hasActiveRunFilters = Object.values(filterValues).some(v => v !== null);
  const activeRunFiltersCount = Object.values(filterValues).filter(v => v !== null).length;
  const clearRunFilters = useCallback(() => setFilterValues(EMPTY_RUN_FILTERS), []);
  const handleFilterChange = useCallback((key: keyof TestRunFilters, value: string | null) => {
    setFilterValues(prev => ({
      ...prev,
      [key]: value,
    }));
  }, []);
  
  // Синхронизируем внутренний state с внешним (для открытия модального окна извне)
  useEffect(() => {
    if (externalIsCreateModalOpen) {
      setInternalIsCreateModalOpen(true);
    }
  }, [externalIsCreateModalOpen]);
  
  // Используем внутренний state для управления модальным окном
  const isCreateModalOpen = internalIsCreateModalOpen;
  
  // Функция для закрытия модального окна
  const handleCloseCreateModal = () => {
    setInternalIsCreateModalOpen(false);
    if (onCloseCreateModal) {
      onCloseCreateModal();
    }
  };
  
  // Fetch runs
  const { data: runs = [], isLoading } = useQuery({
    queryKey: ['testRuns', projectId],
    queryFn: () => api.getRunsByProject(projectId),
    enabled: !!projectId,
  });
  
  // Fetch active runs
  const { data: activeRuns = [] } = useQuery({
    queryKey: ['activeTestRuns', projectId],
    queryFn: () => api.getActiveRuns(projectId),
    enabled: !!projectId,
  });

  const environmentOptions = useMemo(() => (
    Array.from(new Set(runs.map(run => run.environment).filter(isNonEmptyString)))
      .sort((a, b) => a.localeCompare(b, 'ru'))
  ), [runs]);

  const createdByOptions = useMemo(() => (
    Array.from(new Set(runs.map(run => run.createdBy).filter(isNonEmptyString)))
      .sort((a, b) => a.localeCompare(b, 'ru'))
  ), [runs]);

  const filteredRuns = useMemo(() => {
    const query = searchQuery.trim().toLowerCase();

    return runs.filter((run) => {
      const matchesSearch = !query || [
        run.name,
        run.description,
        run.environment,
        run.createdBy,
        run.buildNumber,
        run.branch,
        run.browser,
        run.os,
        run.version,
      ].some(value => value?.toLowerCase().includes(query));
      const matchesStatus = !filterValues.status || run.status === filterValues.status;
      const matchesEnvironment = !filterValues.environment || run.environment === filterValues.environment;
      const matchesCreatedBy = !filterValues.createdBy || run.createdBy === filterValues.createdBy;
      const matchesCreatedAt = matchesDatePreset(run.createdAt, filterValues.createdAt);
      const matchesStartedAt = matchesDatePreset(run.actualStartDate || run.plannedStartDate, filterValues.startedAt);
      const matchesCompletedAt = matchesDatePreset(run.completedAt || run.actualEndDate, filterValues.completedAt);
      const matchesTotalCases = matchesTotalCasesFilter(run.totalCases, filterValues.totalCases);
      const matchesProgress = matchesProgressFilter(getProgressPercent(run), filterValues.progress);
      const matchesPassRate = matchesPassRateFilter(getPassRate(run), filterValues.passRate);
      const matchesFailures = !filterValues.failures ||
        (filterValues.failures === 'withFailures' ? run.failedCount > 0 : run.failedCount === 0);

      return matchesSearch &&
        matchesStatus &&
        matchesEnvironment &&
        matchesCreatedBy &&
        matchesCreatedAt &&
        matchesStartedAt &&
        matchesCompletedAt &&
        matchesTotalCases &&
        matchesProgress &&
        matchesPassRate &&
        matchesFailures;
    });
  }, [runs, searchQuery, filterValues]);

  // Table selection
  const runIds = filteredRuns.map(r => r.id);
  const {
    selectedIds,
    clearSelection,
    isAllSelected,
    isIndeterminate,
    selectAll,
    selectRow,
    setSelectedIds,
  } = useTableSelection(runIds);

  const selectedCount = selectedIds.size;

  // Start run mutation
  const startRunMutation = useMutation({
    mutationFn: (runId: string) => api.startRun(runId),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['testRuns', projectId] });
      queryClient.invalidateQueries({ queryKey: ['activeTestRuns', projectId] });
    },
  });

  // Complete run mutation
  const completeRunMutation = useMutation({
    mutationFn: (runId: string) => api.completeRun(runId),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['testRuns', projectId] });
      queryClient.invalidateQueries({ queryKey: ['activeTestRuns', projectId] });
    },
  });

  // Delete run mutation
  const deleteRunMutation = useMutation({
    mutationFn: (runId: string) => api.deleteRun(runId),
    onSuccess: () => {
      toast.success('Тестовый прогон удален');
      queryClient.invalidateQueries({ queryKey: ['testRuns', projectId] });
    },
    onError: (error: Error) => {
      toast.error(`Ошибка удаления: ${error.message}`);
    },
  });

  // Bulk delete mutation
  const bulkDeleteMutation = useMutation({
    mutationFn: async (ids: string[]) => {
      await Promise.all(ids.map(id => api.deleteRun(id)));
    },
    onSuccess: () => {
      toast.success(`Удалено ${selectedCount} тестовых прогонов`);
      queryClient.invalidateQueries({ queryKey: ['testRuns', projectId] });
      clearSelection();
    },
    onError: (error: Error) => {
      toast.error(`Ошибка удаления: ${error.message}`);
    },
  });

  // Clone run mutation
  const cloneRunMutation = useMutation({
    mutationFn: ({ runId, newName }: { runId: string; newName: string }) =>
      api.cloneRun(runId, newName),
    onSuccess: () => {
      toast.success('Тестовый прогон скопирован');
      queryClient.invalidateQueries({ queryKey: ['testRuns', projectId] });
    },
    onError: (error: Error) => {
      toast.error(`Ошибка копирования: ${error.message}`);
    },
  });

  // Bulk clone mutation
  const bulkCloneMutation = useMutation({
    mutationFn: async (ids: string[]) => {
      const runNames = new Map(runs.map(r => [r.id, r.name]));
      await Promise.all(ids.map(id => 
        api.cloneRun(id, `${runNames.get(id) || 'Прогон'} (копия)`)
      ));
    },
    onSuccess: () => {
      toast.success(`Скопировано ${selectedCount} тестовых прогонов`);
      queryClient.invalidateQueries({ queryKey: ['testRuns', projectId] });
      clearSelection();
    },
    onError: (error: Error) => {
      toast.error(`Ошибка копирования: ${error.message}`);
    },
  });

  const getStatusIcon = (status: string) => {
    switch (status) {
      case RunStatus.PLANNED:
        return <Clock size={14} />;
      case RunStatus.IN_PROGRESS:
        return <PlayCircle size={14} />;
      case RunStatus.COMPLETED:
        return <CheckCircle size={14} />;
      case RunStatus.CANCELLED:
        return <XCircle size={14} />;
      case RunStatus.PAUSED:
        return <Pause size={14} />;
      default:
        return <Clock size={14} />;
    }
  };

  const handleOpenRun = useCallback((run: TestRun) => {
    setSelectedRun(run);
  }, []);

  const handleStartRun = useCallback((run: TestRun) => {
    startRunMutation.mutate(run.id);
  }, [startRunMutation]);

  const handleCompleteRun = useCallback((run: TestRun) => {
    completeRunMutation.mutate(run.id);
  }, [completeRunMutation]);

  const handleDeleteRun = useCallback((run: TestRun) => {
    deleteRunMutation.mutate(run.id);
  }, [deleteRunMutation]);

  const handleCloneRun = useCallback((run: TestRun) => {
    cloneRunMutation.mutate({ runId: run.id, newName: `${run.name} (копия)` });
  }, [cloneRunMutation]);

  // Bulk action handlers
  const handleCloneSelected = async () => {
    if (selectedCount === 0) return;
    bulkCloneMutation.mutate(Array.from(selectedIds));
  };

  const handleDeleteSelected = async () => {
    if (selectedCount === 0) return;
    if (await confirmAction(`Удалить ${selectedCount} выбранных тестовых прогонов? Это действие нельзя отменить.`)) {
      bulkDeleteMutation.mutate(Array.from(selectedIds));
    }
  };

  if (isLoading) {
    return (
      <div className={styles.loadingState}>
        <Loader2 className={styles.spinner} size={32} />
        <span>Загрузка прогонов...</span>
      </div>
    );
  }

  const toolbarVisible = runs.length > 0 || hasActiveRunFilters || searchQuery.trim().length > 0;

  return (
    <div className={styles.testCasesListContainer}>
      {/* Active runs section */}
      {activeRuns.length > 0 && (
        <div className={styles.activeRunsSection}>
          <SectionHeader title="Активные прогоны" variant="bordered" />
          <div className={styles.activeRunsGrid}>
            {activeRuns.map((run) => (
              <div key={run.id} className={styles.activeRunCard}>
                <div className={styles.activeRunHeader}>
                  <span className={styles.activeRunName}>{run.name}</span>
                  <span
                    className={styles.statusBadge}
                    style={{ backgroundColor: RunStatusColors[run.status] }}
                  >
                    {getStatusIcon(run.status)}
                    {RunStatusLabels[run.status]}
                  </span>
                </div>
                <div className={styles.activeRunProgress}>
                  <div className={styles.progressBar}>
                    <div
                      className={styles.progressFill}
                      style={{ width: `${run.passedCount + run.failedCount > 0 ? ((run.passedCount + run.failedCount) / run.totalCases) * 100 : 0}%` }}
                    />
                  </div>
                  <div className={styles.progressStats}>
                    <span className={styles.passed}>✓ {run.passedCount}</span>
                    <span className={styles.failed}>✗ {run.failedCount}</span>
                    <span className={styles.remaining}>○ {run.notRunCount}</span>
                  </div>
                </div>
                <div className={styles.activeRunActions}>
                  <button
                    className={styles.smallBtn}
                    onClick={() => setSelectedRun(run)}
                    title="Открыть"
                  >
                    Открыть
                  </button>
                  <button
                    className={styles.iconBtn}
                    onClick={() => completeRunMutation.mutate(run.id)}
                    disabled={completeRunMutation.isPending}
                    title="Завершить"
                  >
                    <StopCircle size={16} />
                  </button>
                </div>
              </div>
            ))}
          </div>
        </div>
      )}

      {/* Runs List Section */}
      <Content>
        {/* Header with actions - using atomic design DataTableToolbar */}
        <DataTableToolbar
          visible={toolbarVisible}
          left={
            <>
              <BulkActionButton
                icon={<Copy size={18} />}
                selectedCount={selectedCount}
                tooltipWithSelection="Клонировать {count} выбранных"
                tooltipWithoutSelection="Выберите прогоны для клонирования"
                onClick={handleCloneSelected}
                disabled={bulkCloneMutation.isPending}
              />
              <BulkActionButton
                icon={<Trash2 size={18} />}
                variant="danger"
                selectedCount={selectedCount}
                tooltipWithSelection="Удалить {count} выбранных"
                tooltipWithoutSelection="Выберите прогоны для удаления"
                onClick={handleDeleteSelected}
                disabled={bulkDeleteMutation.isPending}
              />
            </>
          }
          right={
            <>
              <SearchInput
                placeholder="Поиск прогонов..."
                value={searchQuery}
                onChange={(e) => setSearchQuery(e.target.value)}
              />
              <FilterButton
                tooltip={activeRunFiltersCount > 0 ? `Фильтры: ${activeRunFiltersCount}` : 'Фильтры'}
                active={showFilters || hasActiveRunFilters}
                count={activeRunFiltersCount}
                onClearFilters={clearRunFilters}
                onClick={() => setShowFilters(prev => !prev)}
              />
            </>
          }
        />

        {showFilters && (
          <TestRunsFilterPanel
            filters={filterValues}
            environmentOptions={environmentOptions}
            createdByOptions={createdByOptions}
            onFilterChange={handleFilterChange}
          />
        )}

        {/* Runs Table */}
        {runs.length === 0 ? (
          <div className={styles.emptySection}>
            <p>У вас пока нет тестовых прогонов. Создайте первый прогон для выполнения тестов.</p>
            <button
              className={styles.primaryBtn}
              onClick={() => setInternalIsCreateModalOpen(true)}
              style={{ marginTop: '1rem' }}
            >
              <Plus size={16} />
              Создать прогон
            </button>
          </div>
        ) : filteredRuns.length === 0 ? (
          <div className={styles.emptySection}>
            <p>Прогоны не найдены. Измените фильтры или поисковый запрос.</p>
          </div>
        ) : (
          <div className={styles.tableWrapper}>
            <TestRunsTable
              runs={filteredRuns}
              onOpen={handleOpenRun}
              onStart={handleStartRun}
              onComplete={handleCompleteRun}
              onDelete={handleDeleteRun}
              onClone={handleCloneRun}
              selectedIds={selectedIds}
              onSelectRow={selectRow}
              onSelectAll={selectAll}
              onSelectIds={setSelectedIds}
              isAllSelected={isAllSelected}
              isIndeterminate={isIndeterminate}
            />
          </div>
        )}
      </Content>

      {/* Create Run Modal */}
      {isCreateModalOpen && (
        <CreateRunModal
          projectId={projectId}
          onClose={handleCloseCreateModal}
          onSuccess={() => {
            handleCloseCreateModal();
            queryClient.invalidateQueries({ queryKey: ['testRuns', projectId] });
          }}
        />
      )}

      {/* Run Details Modal */}
      {selectedRun && (
        <RunDetailsModal
          run={selectedRun}
          onClose={() => setSelectedRun(null)}
          onUpdate={() => {
            queryClient.invalidateQueries({ queryKey: ['testRuns', projectId] });
          }}
        />
      )}
    </div>
  );
};

// Create Run Modal Component
interface CreateRunModalProps {
  projectId: string;
  onClose: () => void;
  onSuccess: () => void;
}

const CreateRunModal: React.FC<CreateRunModalProps> = ({ projectId, onClose, onSuccess }) => {
  const [name, setName] = useState('');
  const [description, setDescription] = useState('');
  const [environment, setEnvironment] = useState('');
  const [sourceType, setSourceType] = useState<'all' | 'suite' | 'selection'>('all');
  const [selectedSuiteId, setSelectedSuiteId] = useState<string>('');
  const [selectedTestCases, setSelectedTestCases] = useState<string[]>([]);

  // Fetch test cases
  const { data: testCases = [] } = useQuery({
    queryKey: ['testCases', projectId],
    queryFn: () => testCaseApi.getTestCasesByProject(projectId),
    enabled: sourceType === 'selection',
  });

  const createMutation = useMutation({
    mutationFn: () => api.createRun({
      projectId,
      name,
      description: description || undefined,
      environment: environment || undefined,
      suiteId: sourceType === 'suite' ? selectedSuiteId : undefined,
    }),
    onSuccess,
  });

  const handleToggleTestCase = (testCaseId: string) => {
    setSelectedTestCases((prev) =>
      prev.includes(testCaseId)
        ? prev.filter((id) => id !== testCaseId)
        : [...prev, testCaseId]
    );
  };

  const handleSelectAll = () => {
    if (selectedTestCases.length === testCases.length) {
      setSelectedTestCases([]);
    } else {
      setSelectedTestCases(testCases.map((tc) => tc.id));
    }
  };

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    if (!name.trim()) return;
    createMutation.mutate();
  };

  const handleClose = () => {
    if (createMutation.isPending) return;
    onClose();
  };

  return (
    <div className={styles.modalOverlay} onClick={handleClose}>
      <div className={styles.createModal} onClick={(e) => e.stopPropagation()}>
        <Heading level={2} className={styles.createModalTitle}>Создать тестовый прогон</Heading>

        <form onSubmit={handleSubmit}>
          <div className={styles.formField}>
            <label className={styles.formLabel}>
              Название <span className={styles.required}>*</span>
            </label>
            <input
              type="text"
              className={styles.formInput}
              value={name}
              onChange={(e) => setName(e.target.value)}
              placeholder="Например: Регрессионный прогон Sprint 42"
              required
              autoFocus
            />
          </div>

          <div className={styles.formField}>
            <label className={styles.formLabel}>Описание</label>
            <textarea
              className={styles.formTextarea}
              value={description}
              onChange={(e) => setDescription(e.target.value)}
              placeholder="Описание прогона..."
              rows={3}
            />
          </div>

          <div className={styles.formField}>
            <label className={styles.formLabel}>Окружение</label>
            <input
              type="text"
              className={styles.formInput}
              value={environment}
              onChange={(e) => setEnvironment(e.target.value)}
              placeholder="Например: staging, production"
            />
          </div>

          <div className={styles.formField}>
            <label className={styles.formLabel}>Источник тест-кейсов</label>
            <div className={styles.sourceTypeButtons}>
              <button
                type="button"
                className={`${styles.sourceBtn} ${sourceType === 'all' ? styles.active : ''}`}
                onClick={() => setSourceType('all')}
              >
                Все тест-кейсы проекта
              </button>
              <button
                type="button"
                className={`${styles.sourceBtn} ${sourceType === 'selection' ? styles.active : ''}`}
                onClick={() => setSourceType('selection')}
              >
                Выбрать вручную
              </button>
            </div>
          </div>

          {sourceType === 'selection' && (
            <div className={styles.testCaseSelector}>
              <div className={styles.selectorHeader}>
                <span>Выбрано: {selectedTestCases.length} из {testCases.length}</span>
                <button
                  type="button"
                  className={styles.selectAllBtn}
                  onClick={handleSelectAll}
                >
                  {selectedTestCases.length === testCases.length ? 'Снять все' : 'Выбрать все'}
                </button>
              </div>
              <div className={styles.testCaseList}>
                {testCases.map((tc) => (
                  <label key={tc.id} className={styles.testCaseOption}>
                    <input
                      type="checkbox"
                      checked={selectedTestCases.includes(tc.id)}
                      onChange={() => handleToggleTestCase(tc.id)}
                    />
                    <span className={styles.testCaseTitle}>{tc.title}</span>
                    <span className={styles.testCaseStatus}>{tc.status}</span>
                  </label>
                ))}
              </div>
            </div>
          )}
        </form>

        <div className={styles.createModalFooter}>
          <button
            type="button"
            className={styles.cancelButton}
            onClick={handleClose}
            disabled={createMutation.isPending}
          >
            Отмена
          </button>
          <button
            type="submit"
            className={styles.submitButton}
            onClick={handleSubmit}
            disabled={!name.trim() || (sourceType === 'selection' && selectedTestCases.length === 0) || createMutation.isPending}
          >
            {createMutation.isPending ? (
              <>
                <Loader2 size={16} className="spin" />
                <span>Создание...</span>
              </>
            ) : (
              <>
                <Plus size={16} />
                <span>Создать</span>
              </>
            )}
          </button>
        </div>
      </div>
    </div>
  );
};

// Run Details Modal Component
interface RunDetailsModalProps {
  run: TestRun;
  onClose: () => void;
  onUpdate: () => void;
}

const RunDetailsModal: React.FC<RunDetailsModalProps> = ({ run, onClose, onUpdate }) => {
  const { data: results = [], isLoading } = useQuery({
    queryKey: ['runResults', run.id],
    queryFn: () => api.getRunResults(run.id),
  });

  const { data: statistics } = useQuery({
    queryKey: ['runStatistics', run.id],
    queryFn: () => api.getRunStatistics(run.id),
  });

  const executeMutation = useMutation({
    mutationFn: ({ testCaseId, status, actualResult }: { testCaseId: string; status: ResultStatusType; actualResult?: string }) =>
      api.executeTest(run.id, testCaseId, { status, actualResult }),
    onSuccess: onUpdate,
  });

  return (
    <div className={styles.modalOverlay} onClick={onClose}>
      <div className={`${styles.modal} ${styles.large}`} onClick={(e) => e.stopPropagation()}>
        <div className={styles.modalHeader}>
          <Heading level={3} className={styles.modalTitle}>{run.name}</Heading>
          <span
            className={styles.statusBadge}
            style={{ backgroundColor: RunStatusColors[run.status] }}
          >
            {RunStatusLabels[run.status]}
          </span>
        </div>

        {/* Statistics */}
        {statistics && (
          <div className={styles.statsGrid}>
            <div className={styles.statCard}>
              <span className={styles.statValue}>{statistics.totalCases}</span>
              <span className={styles.statLabel}>Всего</span>
            </div>
            <div className={`${styles.statCard} ${styles.passed}`}>
              <span className={styles.statValue}>{statistics.passedCount}</span>
              <span className={styles.statLabel}>Пройдено</span>
            </div>
            <div className={`${styles.statCard} ${styles.failed}`}>
              <span className={styles.statValue}>{statistics.failedCount}</span>
              <span className={styles.statLabel}>Провалено</span>
            </div>
            <div className={`${styles.statCard} ${styles.blocked}`}>
              <span className={styles.statValue}>{statistics.blockedCount}</span>
              <span className={styles.statLabel}>Заблокировано</span>
            </div>
            <div className={`${styles.statCard} ${styles.notRun}`}>
              <span className={styles.statValue}>{statistics.notRunCount}</span>
              <span className={styles.statLabel}>Не выполнено</span>
            </div>
            <div className={styles.statCard}>
              <span className={styles.statValue}>{Math.round(statistics.passRate)}%</span>
              <span className={styles.statLabel}>Pass Rate</span>
            </div>
          </div>
        )}

        {/* Results */}
        <div className={styles.resultsSection}>
          <h4>Результаты</h4>
          {isLoading ? (
            <div className={styles.loadingState}>
              <Loader2 className={styles.spinner} size={24} />
            </div>
          ) : (
            <div className={styles.resultsTable}>
              {results.map((result) => (
                <div key={result.id} className={styles.resultRow}>
                  <span className={styles.resultTitle}>{result.testCaseTitle || result.testCaseId}</span>
                  <span
                    className={styles.resultStatus}
                    style={{ color: ResultStatusColors[result.status] }}
                  >
                    {ResultStatusLabels[result.status]}
                  </span>
                  {run.status === 'IN_PROGRESS' && result.status === 'NOT_RUN' && (
                    <div className={styles.quickActions}>
                      <button
                        className={`${styles.quickButton} ${styles.passBtn}`}
                        onClick={() => executeMutation.mutate({ testCaseId: result.testCaseId, status: 'PASSED' })}
                      >
                        ✓ Pass
                      </button>
                      <button
                        className={`${styles.quickButton} ${styles.failBtn}`}
                        onClick={() => executeMutation.mutate({ testCaseId: result.testCaseId, status: 'FAILED' })}
                      >
                        ✗ Fail
                      </button>
                      <button
                        className={`${styles.quickButton} ${styles.blockBtn}`}
                        onClick={() => executeMutation.mutate({ testCaseId: result.testCaseId, status: 'BLOCKED' })}
                      >
                        ⊘ Block
                      </button>
                    </div>
                  )}
                </div>
              ))}
            </div>
          )}
        </div>

        <div className={styles.modalActions}>
          <button onClick={onClose} className={styles.cancelButton}>
            Закрыть
          </button>
          {run.status === RunStatus.COMPLETED && (
            <button
              onClick={() => exportReport(run, results, statistics)}
              className={styles.exportButton}
            >
              <Download size={16} />
              Экспорт отчёта
            </button>
          )}
        </div>
      </div>
    </div>
  );
};

// Export report function
const exportReport = (run: TestRun, results: TestRunResult[], statistics: RunStatistics | undefined) => {
  const report = {
    title: `Отчёт о тестовом прогоне: ${run.name}`,
    date: new Date().toISOString(),
    run: {
      id: run.id,
      name: run.name,
      description: run.description,
      environment: run.environment,
      status: RunStatusLabels[run.status],
      createdAt: run.createdAt,
      completedAt: run.completedAt,
    },
    statistics: statistics ? {
      total: statistics.totalCases,
      passed: statistics.passedCount,
      failed: statistics.failedCount,
      blocked: statistics.blockedCount,
      skipped: statistics.skippedCount,
      notRun: statistics.notRunCount,
      passRate: `${Math.round(statistics.passRate)}%`,
    } : null,
    results: results.map((r) => ({
      testCase: r.testCaseTitle || r.testCaseId,
      status: ResultStatusLabels[r.status],
      actualResult: r.actualResult,
      comments: r.comments,
      duration: r.durationSeconds ? `${r.durationSeconds}s` : null,
    })),
  };

  const blob = new Blob([JSON.stringify(report, null, 2)], { type: 'application/json' });
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = `test-run-report-${run.id.slice(0, 8)}.json`;
  document.body.appendChild(a);
  a.click();
  document.body.removeChild(a);
  URL.revokeObjectURL(url);
};

export default TestRunsTab;
