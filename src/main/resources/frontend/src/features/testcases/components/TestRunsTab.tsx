import React, { useState, useEffect, useMemo, useRef, useCallback } from 'react';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import { Play, Pause, CheckCircle, XCircle, Clock, Loader2, Plus, Trash2, PlayCircle, StopCircle, Filter, Download, Search, X, MoreHorizontal, Edit, Copy } from 'lucide-react';
import * as api from '../api/testRunApi';
import * as testCaseApi from '../api/testCaseApi';
import {
  TestRun,
  RunStatus,
  RunStatusLabels,
  RunStatusColors,
  ResultStatusLabels,
  ResultStatusColors,
  RunStatusType
} from '../types';
import { Heading } from '../../../components/elements';
import styles from './ProjectTestCasesContent.module.css';

interface TestRunsTabProps {
  projectId: string;
  onRegisterCreateAction?: (action: (() => void) | null) => void;
}

export const TestRunsTab: React.FC<TestRunsTabProps> = ({ projectId, onRegisterCreateAction }) => {
  const queryClient = useQueryClient();
  const [selectedRun, setSelectedRun] = useState<TestRun | null>(null);
  const [isCreateModalOpen, setIsCreateModalOpen] = useState(false);
  const carouselRef = useRef<HTMLDivElement>(null);
  
  // Selection state
  const [selectedIds, setSelectedIds] = useState<Set<string>>(new Set());
  const [activeMenuId, setActiveMenuId] = useState<string | null>(null);
  const [dropdownPosition, setDropdownPosition] = useState<{ x: number; y: number } | null>(null);
  const [contextMenuId, setContextMenuId] = useState<string | null>(null);
  const [contextMenuPosition, setContextMenuPosition] = useState<{ x: number; y: number } | null>(null);
  const menuRef = useRef<HTMLDivElement>(null);
  const contextMenuRef = useRef<HTMLDivElement>(null);
  
  // Filters
  const [statusFilter, setStatusFilter] = useState<RunStatusType | 'all'>('all');
  const [environmentFilter, setEnvironmentFilter] = useState<string>('');
  const [searchQuery, setSearchQuery] = useState('');
  const [showFilters, setShowFilters] = useState(false);

  // Register create action callback
  const handleCreateRun = () => setIsCreateModalOpen(true);
  
  useEffect(() => {
    if (onRegisterCreateAction) {
      onRegisterCreateAction(handleCreateRun);
      return () => onRegisterCreateAction(null);
    }
  }, [onRegisterCreateAction]);

  // Close menu on outside click
  useEffect(() => {
    const handleClickOutside = (event: MouseEvent) => {
      if (menuRef.current && !menuRef.current.contains(event.target as Node)) {
        setActiveMenuId(null);
      }
      if (contextMenuRef.current && !contextMenuRef.current.contains(event.target as Node)) {
        setContextMenuPosition(null);
        setContextMenuId(null);
      }
    };
    document.addEventListener('mousedown', handleClickOutside);
    return () => document.removeEventListener('mousedown', handleClickOutside);
  }, []);

  // Close context menu on escape key
  useEffect(() => {
    const handleKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        setContextMenuPosition(null);
        setContextMenuId(null);
        setActiveMenuId(null);
      }
    };
    document.addEventListener('keydown', handleKeyDown);
    return () => document.removeEventListener('keydown', handleKeyDown);
  }, []);

  // Handle context menu (right-click)
  const handleContextMenu = useCallback((e: React.MouseEvent, run: TestRun) => {
    e.preventDefault();
    e.stopPropagation();
    
    // Close dropdown menu if open
    setActiveMenuId(null);
    
    // Calculate position to keep menu within viewport
    const menuWidth = 160;
    const menuHeight = 200;
    let x = e.clientX;
    let y = e.clientY;
    
    if (x + menuWidth > window.innerWidth) {
      x = window.innerWidth - menuWidth - 8;
    }
    if (y + menuHeight > window.innerHeight) {
      y = window.innerHeight - menuHeight - 8;
    }
    
    setContextMenuPosition({ x, y });
    setContextMenuId(run.id);
  }, []);

  // Fetch runs
  const { data: runs = [], isLoading } = useQuery({
    queryKey: ['testRuns', projectId],
    queryFn: () => api.getRunsByProject(projectId),
    enabled: !!projectId,
  });
  
  // Get unique environments
  const environments = useMemo(() => 
    [...new Set(runs.map((r) => r.environment).filter(Boolean))],
    [runs]
  );

  // Filter runs
  const filteredRuns = useMemo(() => runs.filter((run) => {
    if (statusFilter !== 'all' && run.status !== statusFilter) return false;
    if (environmentFilter && run.environment !== environmentFilter) return false;
    if (searchQuery && !run.name.toLowerCase().includes(searchQuery.toLowerCase())) return false;
    return true;
  }), [runs, statusFilter, environmentFilter, searchQuery]);

  // Check if any filter is active
  const hasActiveFilters = statusFilter !== 'all' || environmentFilter !== '' || searchQuery !== '';

  // Clear all filters
  const clearFilters = () => {
    setStatusFilter('all');
    setEnvironmentFilter('');
    setSearchQuery('');
  };

  // Toggle filter
  const toggleStatusFilter = (status: RunStatusType) => {
    setStatusFilter(prev => prev === status ? 'all' : status);
  };

  // Handle horizontal scroll with mouse wheel
  const handleWheel = (e: React.WheelEvent<HTMLDivElement>) => {
    if (carouselRef.current) {
      e.preventDefault();
      carouselRef.current.scrollLeft += e.deltaY;
    }
  };
  
  // Selection handlers
  const handleSelectAll = useCallback(() => {
    if (selectedIds.size === filteredRuns.length) {
      setSelectedIds(new Set());
    } else {
      setSelectedIds(new Set(filteredRuns.map(r => r.id)));
    }
  }, [filteredRuns, selectedIds.size]);

  const handleSelectRow = useCallback((id: string) => {
    setSelectedIds(prev => {
      const newSet = new Set(prev);
      if (newSet.has(id)) {
        newSet.delete(id);
      } else {
        newSet.add(id);
      }
      return newSet;
    });
  }, []);

  const isAllSelected = filteredRuns.length > 0 && selectedIds.size === filteredRuns.length;
  const isIndeterminate = selectedIds.size > 0 && selectedIds.size < filteredRuns.length;

  // Header checkbox ref for indeterminate state
  const headerCheckboxRef = useCallback((node: HTMLInputElement | null) => {
    if (node) node.indeterminate = isIndeterminate;
  }, [isIndeterminate]);
  
  // Fetch active runs
  const { data: activeRuns = [] } = useQuery({
    queryKey: ['activeTestRuns', projectId],
    queryFn: () => api.getActiveRuns(projectId),
    enabled: !!projectId,
  });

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
      queryClient.invalidateQueries({ queryKey: ['testRuns', projectId] });
      setSelectedIds(prev => {
        const newSet = new Set(prev);
        newSet.delete(runId);
        return newSet;
      });
    },
  });

  // Menu actions
  const handleMenuAction = (action: string, run: TestRun) => {
    setActiveMenuId(null);
    setContextMenuPosition(null);
    setContextMenuId(null);
    switch (action) {
      case 'start':
        startRunMutation.mutate(run.id);
        break;
      case 'complete':
        completeRunMutation.mutate(run.id);
        break;
      case 'open':
        setSelectedRun(run);
        break;
      case 'delete':
        if (confirm('Удалить прогон?')) {
          deleteRunMutation.mutate(run.id);
        }
        break;
    }
  };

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

  const formatDate = (dateStr: string) => {
    return new Date(dateStr).toLocaleDateString('ru-RU', {
      day: '2-digit',
      month: '2-digit',
      year: 'numeric',
      hour: '2-digit',
      minute: '2-digit',
    });
  };

  if (isLoading) {
    return (
      <div className={styles.loadingState}>
        <Loader2 className={styles.spinner} size={32} />
        <span>Загрузка прогонов...</span>
      </div>
    );
  }

  const totalRuns = runs.length;

  return (
    <div className={styles.testCasesListContainer}>
      {/* Active runs section */}
      {activeRuns.length > 0 && (
        <div className={styles.activeRunsSection}>
          <Heading level={3} className={styles.sectionTitle}>Активные прогоны</Heading>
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
      <section className={styles.section}>
        {/* Search and Filters */}
        {totalRuns > 0 && (
          <div className={styles.testCasesHeader}>
            <div className={styles.headerActionsLeft}>
              {/* Placeholder for alignment */}
            </div>

            {/* Active Filters Display */}
            {hasActiveFilters && (
              <div className={styles.activeFiltersWrapper}>
                <div
                  ref={carouselRef}
                  className={styles.activeFiltersCarousel}
                  onWheel={handleWheel}
                >
                  {searchQuery && (
                    <span className={styles.activeFilterChip}>
                      Поиск: "{searchQuery}"
                      <button onClick={() => setSearchQuery('')}><X size={12} /></button>
                    </span>
                  )}
                  {statusFilter !== 'all' && (
                    <span className={styles.activeFilterChip}>
                      {RunStatusLabels[statusFilter as RunStatusType]}
                      <button onClick={() => setStatusFilter('all')}><X size={12} /></button>
                    </span>
                  )}
                  {environmentFilter && (
                    <span className={styles.activeFilterChip}>
                      {environmentFilter}
                      <button onClick={() => setEnvironmentFilter('')}><X size={12} /></button>
                    </span>
                  )}
                </div>
                <button
                  className={styles.clearAllFiltersBtn}
                  onClick={clearFilters}
                  title="Очистить все фильтры"
                >
                  <X size={14} />
                </button>
              </div>
            )}

            <div className={styles.searchFilterContainer}>
              {/* Search Input */}
              <div className={styles.searchWrapper}>
                <Search size={16} className={styles.searchIcon} />
                <input
                  type="text"
                  className={styles.searchInput}
                  placeholder="Поиск прогонов..."
                  value={searchQuery}
                  onChange={(e) => setSearchQuery(e.target.value)}
                  onKeyDown={(e) => {
                    if (e.key === 'Escape') {
                      setSearchQuery('');
                    }
                  }}
                />
                {searchQuery && (
                  <button
                    className={styles.clearSearch}
                    onClick={() => setSearchQuery('')}
                  >
                    <X size={14} />
                  </button>
                )}
              </div>

              {/* Filter Toggle Button */}
              <button
                className={`${styles.filterToggle} ${showFilters || hasActiveFilters ? styles.active : ''}`}
                onClick={() => setShowFilters(!showFilters)}
                title="Фильтры"
              >
                <Filter size={18} />
                {hasActiveFilters && <span className={styles.filterBadge}>!</span>}
              </button>
            </div>
          </div>
        )}

        {/* Filters Panel */}
        {showFilters && (
          <div className={styles.filtersPanel}>
            {/* Status Filters */}
            <div className={styles.filterGroup}>
              <label className={styles.filterLabel}>Статус</label>
              <div className={styles.filterOptions}>
                {Object.entries(RunStatusLabels).map(([key, label]) => (
                  <button
                    key={key}
                    className={`${styles.filterChip} ${statusFilter === key ? styles.active : ''}`}
                    onClick={() => toggleStatusFilter(key as RunStatusType)}
                  >
                    {label}
                  </button>
                ))}
              </div>
            </div>

            {/* Environment Filters */}
            {environments.length > 0 && (
              <div className={styles.filterGroup}>
                <label className={styles.filterLabel}>Окружение</label>
                <div className={styles.filterOptions}>
                  {environments.map((env) => (
                    <button
                      key={env}
                      className={`${styles.filterChip} ${environmentFilter === env ? styles.active : ''}`}
                      onClick={() => setEnvironmentFilter(prev => prev === env ? '' : env)}
                    >
                      {env}
                    </button>
                  ))}
                </div>
              </div>
            )}

            {/* Clear Filters */}
            {hasActiveFilters && (
              <button className={styles.clearFilters} onClick={clearFilters}>
                <X size={14} />
                Сбросить фильтры
              </button>
            )}
          </div>
        )}

        {/* Runs Table */}
        {filteredRuns.length === 0 && !hasActiveFilters ? (
          <div className={styles.emptySection}>
            <p>У вас пока нет тестовых прогонов. Создайте первый прогон для выполнения тестов.</p>
            <button
              className={styles.primaryBtn}
              onClick={() => setIsCreateModalOpen(true)}
              style={{ marginTop: '1rem' }}
            >
              <Plus size={16} />
              Создать прогон
            </button>
          </div>
        ) : filteredRuns.length === 0 && hasActiveFilters ? (
          <div className={styles.emptySection}>
            <p>Нет прогонов, соответствующих фильтрам</p>
          </div>
        ) : (
          <div className={styles.tableWrapper}>
            <div className={styles.runsTableContainer}>
              <div className={styles.runsTableWrapper}>
                <div className={styles.runsGrid} style={{ gridTemplateColumns: '44px 1fr 120px 120px 80px 140px 60px' }}>
                  {/* Header Row */}
                  <div role="row" className={styles.runsHeaderRow}>
                    <div role="columnheader" className={`${styles.runsHeaderCell} ${styles.checkboxCell}`}>
                      <input
                        ref={headerCheckboxRef}
                        type="checkbox"
                        className={styles.checkbox}
                        checked={isAllSelected}
                        onChange={handleSelectAll}
                      />
                    </div>
                    <div role="columnheader" className={styles.runsHeaderCell}>
                      Название
                    </div>
                    <div role="columnheader" className={styles.runsHeaderCell}>
                      Статус
                    </div>
                    <div role="columnheader" className={styles.runsHeaderCell}>
                      Прогресс
                    </div>
                    <div role="columnheader" className={styles.runsHeaderCell}>
                      Pass Rate
                    </div>
                    <div role="columnheader" className={styles.runsHeaderCell}>
                      Дата
                    </div>
                    <div role="columnheader" className={`${styles.runsHeaderCell} ${styles.actionsHeader}`}>
                    </div>
                  </div>

                  {/* Data Rows */}
                  {filteredRuns.map((run) => (
                    <div 
                      key={run.id} 
                      role="row" 
                      className={`${styles.runsTableRow} ${selectedIds.has(run.id) ? styles.selected : ''}`}
                      onContextMenu={(e) => handleContextMenu(e, run)}
                    >
                      <div role="cell" className={`${styles.runsCell} ${styles.checkboxCell}`}>
                        <input
                          type="checkbox"
                          className={styles.checkbox}
                          checked={selectedIds.has(run.id)}
                          onChange={() => handleSelectRow(run.id)}
                        />
                      </div>
                      <div role="cell" className={styles.runsCell}>
                        <div className={styles.colName}>
                          <a 
                            href="#" 
                            className={styles.runNameLink}
                            title={run.name}
                            onClick={(e) => {
                              e.preventDefault();
                              setSelectedRun(run);
                            }}
                          >
                            {run.name}
                          </a>
                          {run.description && (
                            <span className={styles.runDescription}>{run.description}</span>
                          )}
                        </div>
                      </div>
                      <div role="cell" className={styles.runsCell}>
                        <span
                          className={styles.statusBadge}
                          style={{ backgroundColor: RunStatusColors[run.status] }}
                        >
                          {getStatusIcon(run.status)}
                          {RunStatusLabels[run.status]}
                        </span>
                      </div>
                      <div role="cell" className={styles.runsCell}>
                        <div className={styles.miniProgress}>
                          <div className={styles.miniProgressBar}>
                            <div
                              className={styles.miniProgressFill}
                              style={{ width: `${run.totalCases > 0 ? ((run.passedCount + run.failedCount + run.blockedCount + run.skippedCount) / run.totalCases) * 100 : 0}%` }}
                            />
                          </div>
                          <span>{run.totalCases > 0 ? Math.round(((run.passedCount + run.failedCount + run.blockedCount + run.skippedCount) / run.totalCases) * 100) : 0}%</span>
                        </div>
                      </div>
                      <div role="cell" className={styles.runsCell}>
                        <span
                          className={styles.passRateValue}
                          style={{ color: run.totalCases > 0 && (run.passedCount / run.totalCases) >= 0.8 ? '#28a745' : run.totalCases > 0 && (run.passedCount / run.totalCases) >= 0.5 ? '#ffc107' : '#dc3545' }}
                        >
                          {run.totalCases > 0 ? Math.round((run.passedCount / run.totalCases) * 100) : 0}%
                        </span>
                      </div>
                      <div role="cell" className={styles.runsCell}>
                        <span className={styles.colDate}>
                          {run.createdAt ? formatDate(run.createdAt) : '-'}
                        </span>
                      </div>
                      <div role="cell" className={styles.runsCell}>
                        <button
                          className={styles.menuBtn}
                          onClick={(e) => {
                            e.stopPropagation();
                            if (activeMenuId === run.id) {
                              setActiveMenuId(null);
                            } else {
                              const rect = e.currentTarget.getBoundingClientRect();
                              setDropdownPosition({ x: rect.right, y: rect.bottom });
                              setActiveMenuId(run.id);
                            }
                          }}
                        >
                          <MoreHorizontal size={16} />
                        </button>
                      </div>
                    </div>
                  ))}
                </div>
              </div>
            </div>
          </div>
        )}
      </section>

      {/* Dropdown Menu (from three-dot button) */}
      {activeMenuId && dropdownPosition && (
        <div 
          ref={menuRef}
          className={styles.contextDropdown}
          style={{ 
            left: dropdownPosition.x - 160, 
            top: dropdownPosition.y
          }}
        >
          {(() => {
            const run = filteredRuns.find(r => r.id === activeMenuId);
            if (!run) return null;
            
            return (
              <>
                {run.status === RunStatus.PLANNED && (
                  <button
                    className={styles.menuItem}
                    onClick={() => handleMenuAction('start', run)}
                  >
                    <Play size={14} />
                    Запустить
                  </button>
                )}
                {run.status === RunStatus.IN_PROGRESS && (
                  <>
                    <button
                      className={styles.menuItem}
                      onClick={() => handleMenuAction('open', run)}
                    >
                      <PlayCircle size={14} />
                      Открыть
                    </button>
                    <button
                      className={styles.menuItem}
                      onClick={() => handleMenuAction('complete', run)}
                    >
                      <CheckCircle size={14} />
                      Завершить
                    </button>
                  </>
                )}
                <button
                  className={styles.menuItem}
                  onClick={() => handleMenuAction('open', run)}
                >
                  <Edit size={14} />
                  Детали
                </button>
                <div className={styles.menuDivider} />
                <button
                  className={`${styles.menuItem} ${styles.menuItemDanger}`}
                  onClick={() => handleMenuAction('delete', run)}
                >
                  <Trash2 size={14} />
                  Удалить
                </button>
              </>
            );
          })()}
        </div>
      )}

      {/* Context Menu */}
      {contextMenuPosition && contextMenuId && (
        <div 
          ref={contextMenuRef}
          className={styles.contextDropdown}
          style={{ 
            left: contextMenuPosition.x, 
            top: contextMenuPosition.y
          }}
        >
          {(() => {
            const run = filteredRuns.find(r => r.id === contextMenuId);
            if (!run) return null;
            
            return (
              <>
                {run.status === RunStatus.PLANNED && (
                  <button
                    className={styles.menuItem}
                    onClick={() => handleMenuAction('start', run)}
                  >
                    <Play size={14} />
                    Запустить
                  </button>
                )}
                {run.status === RunStatus.IN_PROGRESS && (
                  <>
                    <button
                      className={styles.menuItem}
                      onClick={() => handleMenuAction('open', run)}
                    >
                      <PlayCircle size={14} />
                      Открыть
                    </button>
                    <button
                      className={styles.menuItem}
                      onClick={() => handleMenuAction('complete', run)}
                    >
                      <CheckCircle size={14} />
                      Завершить
                    </button>
                  </>
                )}
                <button
                  className={styles.menuItem}
                  onClick={() => handleMenuAction('open', run)}
                >
                  <Edit size={14} />
                  Детали
                </button>
                <div className={styles.menuDivider} />
                <button
                  className={`${styles.menuItem} ${styles.menuItemDanger}`}
                  onClick={() => handleMenuAction('delete', run)}
                >
                  <Trash2 size={14} />
                  Удалить
                </button>
              </>
            );
          })()}
        </div>
      )}

      {/* Create Run Modal */}
      {isCreateModalOpen && (
        <CreateRunModal
          projectId={projectId}
          onClose={() => setIsCreateModalOpen(false)}
          onSuccess={() => {
            setIsCreateModalOpen(false);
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
    mutationFn: ({ testCaseId, status, actualResult }: { testCaseId: string; status: string; actualResult?: string }) =>
      api.executeTest(run.id, testCaseId, { status: status as any, actualResult }),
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
const exportReport = (run: TestRun, results: any[], statistics: any) => {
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