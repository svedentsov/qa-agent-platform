import React, { useState, useEffect, useMemo, useCallback } from 'react';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import { FolderOpen, Plus, Loader2, Trash2, Archive, Copy, Play, PlayCircle } from 'lucide-react';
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
import { useTableSelection } from '../../../components/table';
import { BulkActionButton, DataTableToolbar, SearchInput, FilterButton, FilterDropdown, FilterConfig } from '../../../components/table-toolbar';
import toast from 'react-hot-toast';
import styles from './ProjectTestCasesContent.module.css';

// Конфигурация фильтров для планов тестирования
const PLAN_FILTER_CONFIGS: FilterConfig[] = [
  {
    key: 'status',
    label: 'Статус',
    options: [
      { value: PlanStatus.DRAFT, label: PlanStatusLabels[PlanStatus.DRAFT] },
      { value: PlanStatus.ACTIVE, label: PlanStatusLabels[PlanStatus.ACTIVE] },
      { value: PlanStatus.ARCHIVED, label: PlanStatusLabels[PlanStatus.ARCHIVED] },
    ],
  },
  {
    key: 'type',
    label: 'Тип',
    options: [
      { value: PlanType.REGRESSION, label: PlanTypeLabels[PlanType.REGRESSION] },
      { value: PlanType.SMOKE, label: PlanTypeLabels[PlanType.SMOKE] },
      { value: PlanType.EXPLORATORY, label: PlanTypeLabels[PlanType.EXPLORATORY] },
      { value: PlanType.FUNCTIONAL, label: PlanTypeLabels[PlanType.FUNCTIONAL] },
    ],
  },
];

interface TestPlansTabProps {
  projectId: string;
  isCreateModalOpen?: boolean;
  onCloseCreateModal?: () => void;
}

export const TestPlansTab: React.FC<TestPlansTabProps> = ({ projectId, isCreateModalOpen: externalIsCreateModalOpen, onCloseCreateModal }) => {
  const queryClient = useQueryClient();
  const [selectedPlan, setSelectedPlan] = useState<TestPlan | null>(null);
  const [internalIsCreateModalOpen, setInternalIsCreateModalOpen] = useState(false);
  
  // Состояние поиска и фильтров
  const [searchQuery, setSearchQuery] = useState('');
  const [filterValues, setFilterValues] = useState<Record<string, string | null>>({ status: null, type: null });
  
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

  // Fetch plans
  const { data: plans = [], isLoading } = useQuery({
    queryKey: ['testPlans', projectId],
    queryFn: () => api.getPlansByProject(projectId),
    enabled: !!projectId,
  });

  // Table selection
  const planIds = plans.map(p => p.id);
  const {
    selectedIds,
    clearSelection,
    isAllSelected,
    isIndeterminate,
    selectAll,
    selectRow,
    setSelectedIds,
  } = useTableSelection(planIds);

  const selectedCount = selectedIds.size;
  const hasSelected = selectedCount > 0;
  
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
      toast.success('План тестирования удален');
      queryClient.invalidateQueries({ queryKey: ['testPlans', projectId] });
    },
    onError: (error: Error) => {
      toast.error(`Ошибка удаления: ${error.message}`);
    },
  });

  // Bulk delete mutation
  const bulkDeleteMutation = useMutation({
    mutationFn: async (ids: string[]) => {
      await Promise.all(ids.map(id => api.deletePlan(id)));
    },
    onSuccess: () => {
      toast.success(`Удалено ${selectedCount} планов тестирования`);
      queryClient.invalidateQueries({ queryKey: ['testPlans', projectId] });
      clearSelection();
    },
    onError: (error: Error) => {
      toast.error(`Ошибка удаления: ${error.message}`);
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
      toast.success('План тестирования скопирован');
      queryClient.invalidateQueries({ queryKey: ['testPlans', projectId] });
    },
    onError: (error: Error) => {
      toast.error(`Ошибка копирования: ${error.message}`);
    },
  });

  // Bulk clone mutation
  const bulkCloneMutation = useMutation({
    mutationFn: async (ids: string[]) => {
      const planNames = new Map(plans.map(p => [p.id, p.name]));
      await Promise.all(ids.map(id => 
        api.clonePlan(id, `${planNames.get(id) || 'План'} (копия)`)
      ));
    },
    onSuccess: () => {
      toast.success(`Скопировано ${selectedCount} планов тестирования`);
      queryClient.invalidateQueries({ queryKey: ['testPlans', projectId] });
      clearSelection();
    },
    onError: (error: Error) => {
      toast.error(`Ошибка копирования: ${error.message}`);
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

  // Bulk action handlers
  const handleCloneSelected = async () => {
    if (selectedCount === 0) return;
    bulkCloneMutation.mutate(Array.from(selectedIds));
  };

  const handleDeleteSelected = async () => {
    if (selectedCount === 0) return;
    if (confirm(`Удалить ${selectedCount} выбранных планов тестирования? Это действие нельзя отменить.`)) {
      bulkDeleteMutation.mutate(Array.from(selectedIds));
    }
  };

  if (isLoading) {
    return (
      <div className={styles.loadingState}>
        <Loader2 className={styles.spinner} size={32} />
        <span>Загрузка планов тестирования...</span>
      </div>
    );
  }

  return (
    <div className={styles.testCasesListContainer}>
      {/* Plans List Section */}
      <section className={styles.section}>
        {/* Header with actions - using atomic design DataTableToolbar */}
        <DataTableToolbar
          visible={plans.length > 0}
          left={
            <>
              <BulkActionButton
                icon={<Copy size={18} />}
                selectedCount={selectedCount}
                tooltipWithSelection="Клонировать {count} выбранных"
                tooltipWithoutSelection="Выберите планы для клонирования"
                onClick={handleCloneSelected}
                disabled={bulkCloneMutation.isPending}
              />
              <BulkActionButton
                icon={<Trash2 size={18} />}
                variant="danger"
                selectedCount={selectedCount}
                tooltipWithSelection="Удалить {count} выбранных"
                tooltipWithoutSelection="Выберите планы для удаления"
                onClick={handleDeleteSelected}
                disabled={bulkDeleteMutation.isPending}
              />
            </>
          }
          right={
            <>
              <SearchInput
                placeholder="Поиск планов..."
                value={searchQuery}
                onChange={(e) => setSearchQuery(e.target.value)}
              />
              <FilterButton
                tooltip="Фильтры"
                active={Object.values(filterValues).some(v => v !== null)}
                count={Object.values(filterValues).filter(v => v !== null).length}
                dropdown={
                  <FilterDropdown
                    configs={PLAN_FILTER_CONFIGS}
                    values={filterValues}
                    onChange={(key, value) => setFilterValues(prev => ({ ...prev, [key]: value }))}
                    onClear={() => setFilterValues({ status: null, type: null })}
                  />
                }
              />
            </>
          }
        />

        {/* Plans Table */}
        {plans.length === 0 ? (
          <div className={styles.emptySection}>
            <p>У вас пока нет планов тестирования. Создайте первый план для организации тестирования.</p>
            <button
              className={styles.primaryBtn}
              onClick={() => setInternalIsCreateModalOpen(true)}
              style={{ marginTop: '1rem' }}
            >
              <Plus size={16} />
              Создать план
            </button>
          </div>
        ) : (
          <div className={styles.tableWrapper}>
            <TestPlansTable
              plans={plans}
              onOpen={handleOpenPlan}
              onCreateRun={handleCreateRun}
              onClone={handleClonePlan}
              onArchive={handleArchivePlan}
              onDelete={handleDeletePlan}
              selectedIds={selectedIds}
              onSelectRow={selectRow}
              onSelectAll={selectAll}
              onSelectIds={setSelectedIds}
              isAllSelected={isAllSelected}
              isIndeterminate={isIndeterminate}
            />
          </div>
        )}
      </section>

      {/* Create Modal */}
      {isCreateModalOpen && (
        <CreatePlanModal
          projectId={projectId}
          onClose={handleCloseCreateModal}
          onSuccess={() => {
            handleCloseCreateModal();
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