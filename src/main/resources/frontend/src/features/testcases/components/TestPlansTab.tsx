import React, { useState, useEffect, useMemo, useRef, useCallback } from 'react';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import { FolderOpen, Plus, Loader2, Trash2, Archive, Copy, Play, Filter, Search, X, MoreHorizontal, Edit, PlayCircle } from 'lucide-react';
import * as api from '../api/testPlanApi';
import * as testCaseApi from '../api/testCaseApi';
import * as runApi from '../api/testRunApi';
import {
  TestPlan,
  PlanTypeLabels,
  PlanStatusLabels,
  PlanType,
  PlanStatusType,
  PlanStatus
} from '../types';
import { Heading } from '../../../components/elements';
import { TestPlansTable } from './TestPlansTable';
import styles from './ProjectTestCasesContent.module.css';

interface TestPlansTabProps {
  projectId: string;
  onRegisterCreateAction?: (action: (() => void) | null) => void;
}

export const TestPlansTab: React.FC<TestPlansTabProps> = ({ projectId, onRegisterCreateAction }) => {
  const queryClient = useQueryClient();
  const [selectedPlan, setSelectedPlan] = useState<TestPlan | null>(null);
  const [isCreateModalOpen, setIsCreateModalOpen] = useState(false);
  const carouselRef = useRef<HTMLDivElement>(null);
  
  // Filters
  const [typeFilter, setTypeFilter] = useState<PlanType | 'all'>('all');
  const [statusFilter, setStatusFilter] = useState<PlanStatusType | 'all'>('all');
  const [searchQuery, setSearchQuery] = useState('');
  const [showFilters, setShowFilters] = useState(false);

  // Register create action callback
  const handleCreatePlan = () => setIsCreateModalOpen(true);
  
  useEffect(() => {
    if (onRegisterCreateAction) {
      onRegisterCreateAction(handleCreatePlan);
      return () => onRegisterCreateAction(null);
    }
  }, [onRegisterCreateAction]);

  // Handle horizontal scroll with mouse wheel
  const handleWheel = (e: React.WheelEvent<HTMLDivElement>) => {
    if (carouselRef.current) {
      e.preventDefault();
      carouselRef.current.scrollLeft += e.deltaY;
    }
  };

  // Fetch plans
  const { data: plans = [], isLoading } = useQuery({
    queryKey: ['testPlans', projectId],
    queryFn: () => api.getPlansByProject(projectId),
    enabled: !!projectId,
  });
  
  // Filter plans
  const filteredPlans = useMemo(() => plans.filter((plan) => {
    if (typeFilter !== 'all' && plan.type !== typeFilter) return false;
    if (statusFilter !== 'all' && plan.status !== statusFilter) return false;
    if (searchQuery && !plan.name.toLowerCase().includes(searchQuery.toLowerCase())) return false;
    return true;
  }), [plans, typeFilter, statusFilter, searchQuery]);

  // Check if any filter is active
  const hasActiveFilters = typeFilter !== 'all' || statusFilter !== 'all' || searchQuery !== '';

  // Clear all filters
  const clearFilters = () => {
    setTypeFilter('all');
    setStatusFilter('all');
    setSearchQuery('');
  };

  // Toggle filter
  const toggleTypeFilter = (type: PlanType) => {
    setTypeFilter(prev => prev === type ? 'all' : type);
  };

  const toggleStatusFilter = (status: PlanStatusType) => {
    setStatusFilter(prev => prev === status ? 'all' : status);
  };
  
  // Create run from plan mutation
  const createRunMutation = useMutation({
    mutationFn: (planId: string) => runApi.createRun({
      projectId,
      planId,
      name: `Прогон плана ${plans.find(p => p.id === planId)?.name || ''}`,
    }),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['testRuns', projectId] });
    },
  });

  // Delete plan mutation
  const deletePlanMutation = useMutation({
    mutationFn: (planId: string) => api.deletePlan(planId),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['testPlans', projectId] });
    },
  });

  // Archive plan mutation
  const archivePlanMutation = useMutation({
    mutationFn: (planId: string) => api.archivePlan(planId),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['testPlans', projectId] });
    },
  });

  // Clone plan mutation
  const clonePlanMutation = useMutation({
    mutationFn: ({ planId, newName }: { planId: string; newName: string }) =>
      api.clonePlan(planId, newName),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['testPlans', projectId] });
    },
  });

  const formatDate = (dateStr: string) => {
    return new Date(dateStr).toLocaleDateString('ru-RU', {
      day: '2-digit',
      month: '2-digit',
      year: 'numeric',
    });
  };

  const handleOpenPlan = useCallback((plan: TestPlan) => {
    setSelectedPlan(plan);
  }, []);

  const handleCreateRun = useCallback((plan: TestPlan) => {
    createRunMutation.mutate(plan.id);
  }, [createRunMutation]);

  const handleClonePlan = useCallback((plan: TestPlan) => {
    clonePlanMutation.mutate({ planId: plan.id, newName: `${plan.name} (копия)` });
  }, [clonePlanMutation]);

  const handleArchivePlan = useCallback((plan: TestPlan) => {
    archivePlanMutation.mutate(plan.id);
  }, [archivePlanMutation]);

  const handleDeletePlan = useCallback((plan: TestPlan) => {
    deletePlanMutation.mutate(plan.id);
  }, [deletePlanMutation]);

  if (isLoading) {
    return (
      <div className={styles.loadingState}>
        <Loader2 className={styles.spinner} size={32} />
        <span>Загрузка планов тестирования...</span>
      </div>
    );
  }

  const totalPlans = plans.length;

  return (
    <div className={styles.testCasesListContainer}>
      {/* Plans List Section */}
      <section className={styles.section}>
        {/* Search and Filters */}
        {totalPlans > 0 && (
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
                  {typeFilter !== 'all' && (
                    <span className={styles.activeFilterChip}>
                      {PlanTypeLabels[typeFilter as PlanType]}
                      <button onClick={() => setTypeFilter('all')}><X size={12} /></button>
                    </span>
                  )}
                  {statusFilter !== 'all' && (
                    <span className={styles.activeFilterChip}>
                      {PlanStatusLabels[statusFilter as PlanStatusType]}
                      <button onClick={() => setStatusFilter('all')}><X size={12} /></button>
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
                  placeholder="Поиск планов..."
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
            {/* Type Filters */}
            <div className={styles.filterGroup}>
              <label className={styles.filterLabel}>Тип</label>
              <div className={styles.filterOptions}>
                {Object.entries(PlanTypeLabels).map(([key, label]) => (
                  <button
                    key={key}
                    className={`${styles.filterChip} ${typeFilter === key ? styles.active : ''}`}
                    onClick={() => toggleTypeFilter(key as PlanType)}
                  >
                    {label}
                  </button>
                ))}
              </div>
            </div>

            {/* Status Filters */}
            <div className={styles.filterGroup}>
              <label className={styles.filterLabel}>Статус</label>
              <div className={styles.filterOptions}>
                {Object.entries(PlanStatusLabels).map(([key, label]) => (
                  <button
                    key={key}
                    className={`${styles.filterChip} ${statusFilter === key ? styles.active : ''}`}
                    onClick={() => toggleStatusFilter(key as PlanStatusType)}
                  >
                    {label}
                  </button>
                ))}
              </div>
            </div>

            {/* Clear Filters */}
            {hasActiveFilters && (
              <button className={styles.clearFilters} onClick={clearFilters}>
                <X size={14} />
                Сбросить фильтры
              </button>
            )}
          </div>
        )}

        {/* Plans Table */}
        {filteredPlans.length === 0 && !hasActiveFilters ? (
          <div className={styles.emptySection}>
            <p>У вас пока нет планов тестирования. Создайте первый план для организации тестирования.</p>
            <button
              className={styles.primaryBtn}
              onClick={() => setIsCreateModalOpen(true)}
              style={{ marginTop: '1rem' }}
            >
              <Plus size={16} />
              Создать план
            </button>
          </div>
        ) : filteredPlans.length === 0 && hasActiveFilters ? (
          <div className={styles.emptySection}>
            <p>Нет планов, соответствующих фильтрам</p>
          </div>
        ) : (
          <div className={styles.tableWrapper}>
            <TestPlansTable
              plans={filteredPlans}
              onOpen={handleOpenPlan}
              onCreateRun={handleCreateRun}
              onClone={handleClonePlan}
              onArchive={handleArchivePlan}
              onDelete={handleDeletePlan}
            />
          </div>
        )}
      </section>

      {/* Create Modal */}
      {isCreateModalOpen && (
        <CreatePlanModal
          projectId={projectId}
          onClose={() => setIsCreateModalOpen(false)}
          onSuccess={() => {
            setIsCreateModalOpen(false);
            queryClient.invalidateQueries({ queryKey: ['testPlans', projectId] });
          }}
        />
      )}

      {/* Plan Details Modal */}
      {selectedPlan && (
        <PlanDetailsModal
          plan={selectedPlan}
          onClose={() => setSelectedPlan(null)}
          onUpdate={() => {
            queryClient.invalidateQueries({ queryKey: ['testPlans', projectId] });
          }}
        />
      )}
    </div>
  );
};

// Create Plan Modal Component
interface CreatePlanModalProps {
  projectId: string;
  onClose: () => void;
  onSuccess: () => void;
}

const CreatePlanModal: React.FC<CreatePlanModalProps> = ({ projectId, onClose, onSuccess }) => {
  const [name, setName] = useState('');
  const [description, setDescription] = useState('');
  const [type, setType] = useState<PlanType>(PlanType.REGRESSION);
  const [selectedTestCases, setSelectedTestCases] = useState<string[]>([]);

  // Fetch test cases
  const { data: testCases = [] } = useQuery({
    queryKey: ['testCases', projectId],
    queryFn: () => testCaseApi.getTestCasesByProject(projectId),
  });

  const createMutation = useMutation({
    mutationFn: async () => {
      // Сначала создаём план
      const plan = await api.createPlan({
        projectId,
        name,
        description: description || undefined,
        type,
      });
      
      // Затем добавляем тест-кейсы, если они выбраны
      if (selectedTestCases.length > 0) {
        await api.addTestCasesToPlan(plan.id, selectedTestCases);
      }
      
      return plan;
    },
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
        <Heading level={2} className={styles.createModalTitle}>Создать план тестирования</Heading>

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
              placeholder="Например: Регрессионное тестирование Sprint 42"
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
              placeholder="Описание плана тестирования..."
              rows={3}
            />
          </div>

          <div className={styles.formField}>
            <label className={styles.formLabel}>Тип плана</label>
            <select
              className={styles.formSelect}
              value={type}
              onChange={(e) => setType(e.target.value as PlanType)}
            >
              {Object.entries(PlanTypeLabels).map(([key, label]) => (
                <option key={key} value={key}>{label}</option>
              ))}
            </select>
          </div>

          <div className={styles.formField}>
            <label className={styles.formLabel}>Тест-кейсы</label>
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
                {testCases.length === 0 ? (
                  <div className={styles.noTestCases}>Нет доступных тест-кейсов</div>
                ) : (
                  testCases.map((tc) => (
                    <label key={tc.id} className={styles.testCaseOption}>
                      <input
                        type="checkbox"
                        checked={selectedTestCases.includes(tc.id)}
                        onChange={() => handleToggleTestCase(tc.id)}
                      />
                      <span className={styles.testCaseTitle}>{tc.title}</span>
                      <span className={styles.testCaseStatus}>{tc.status}</span>
                    </label>
                  ))
                )}
              </div>
            </div>
          </div>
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
            disabled={!name.trim() || createMutation.isPending}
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

// Plan Details Modal Component
interface PlanDetailsModalProps {
  plan: TestPlan;
  onClose: () => void;
  onUpdate: () => void;
}

const PlanDetailsModal: React.FC<PlanDetailsModalProps> = ({ plan, onClose, onUpdate }) => {
  // Fetch plan test cases
  const { data: planTestCases = [], isLoading } = useQuery({
    queryKey: ['planTestCases', plan.id],
    queryFn: () => api.getPlanTestCases(plan.id),
  });

  const formatDate = (dateStr: string) => {
    return new Date(dateStr).toLocaleDateString('ru-RU', {
      day: '2-digit',
      month: '2-digit',
      year: 'numeric',
      hour: '2-digit',
      minute: '2-digit',
    });
  };

  const getStatusColor = (status: PlanStatusType) => {
    switch (status) {
      case PlanStatus.ACTIVE:
        return '#28a745';
      case PlanStatus.DRAFT:
        return '#ffc107';
      case PlanStatus.ARCHIVED:
        return '#6c757d';
      default:
        return undefined;
    }
  };

  return (
    <div className={styles.modalOverlay} onClick={onClose}>
      <div className={`${styles.modal} ${styles.large}`} onClick={(e) => e.stopPropagation()}>
        <div className={styles.modalHeader}>
          <Heading level={3} className={styles.modalTitle}>{plan.name}</Heading>
          <span
            className={styles.statusBadge}
            style={{ backgroundColor: getStatusColor(plan.status), color: plan.status === PlanStatus.DRAFT ? 'black' : 'white' }}
          >
            {PlanStatusLabels[plan.status]}
          </span>
        </div>

        {/* Plan Info */}
        <div className={styles.statsGrid} style={{ gridTemplateColumns: 'repeat(4, 1fr)' }}>
          <div className={styles.statCard}>
            <span className={styles.statValue}>{PlanTypeLabels[plan.type]}</span>
            <span className={styles.statLabel}>Тип</span>
          </div>
          <div className={styles.statCard}>
            <span className={styles.statValue}>{plan.testCaseCount}</span>
            <span className={styles.statLabel}>Тест-кейсов</span>
          </div>
          <div className={styles.statCard}>
            <span className={styles.statValue}>{plan.createdAt ? formatDate(plan.createdAt) : '-'}</span>
            <span className={styles.statLabel}>Создан</span>
          </div>
          <div className={styles.statCard}>
            <span className={styles.statValue}>{plan.lastRunAt ? formatDate(plan.lastRunAt) : '-'}</span>
            <span className={styles.statLabel}>Последний прогон</span>
          </div>
        </div>

        {/* Description */}
        {plan.description && (
          <div style={{ marginBottom: '1.5rem' }}>
            <h4 style={{ margin: '0 0 0.5rem 0', fontSize: '0.875rem', fontWeight: 600, color: 'hsl(var(--foreground))' }}>Описание</h4>
            <p style={{ margin: 0, fontSize: '0.875rem', color: 'hsl(var(--muted-foreground))', lineHeight: 1.5 }}>{plan.description}</p>
          </div>
        )}

        {/* Test Cases */}
        <div className={styles.resultsSection}>
          <h4>Тест-кейсы в плане</h4>
          {isLoading ? (
            <div className={styles.loadingState}>
              <Loader2 className={styles.spinner} size={24} />
            </div>
          ) : planTestCases.length === 0 ? (
            <p style={{ color: 'hsl(var(--muted-foreground))', fontSize: '0.875rem' }}>Нет тест-кейсов в плане</p>
          ) : (
            <div className={styles.resultsTable}>
              {planTestCases.map((tc: any) => (
                <div key={tc.id} className={styles.resultRow}>
                  <span className={styles.resultTitle}>{tc.title}</span>
                  <span className={styles.resultStatus}>{tc.status}</span>
                </div>
              ))}
            </div>
          )}
        </div>

        <div className={styles.modalActions}>
          <button onClick={onClose} className={styles.cancelButton}>
            Закрыть
          </button>
        </div>
      </div>
    </div>
  );
};

export default TestPlansTab;