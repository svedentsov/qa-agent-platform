import React, { useState, useEffect, useCallback, useRef, useMemo } from 'react';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import {
  Save,
  Clock,
  User,
  AlertTriangle,
  Folder,
  Paperclip,
  Play,
  History
} from 'lucide-react';
import { TestCaseType, Priority, TestCaseStatus, ReviewDecision, ReviewDecisionType, TestCaseProject } from '../types';
import * as api from '../api/testCaseApi';
import { ReviewModal } from '../components/ReviewModal';
import { ProjectListSidebar } from '../components/ProjectListSidebar';
import { ProjectPanel } from '../components/ProjectPanel';
import { PipelineRunnerModal } from '../components/PipelineRunnerModal';
import { AgentActionsPanel } from '../components/AgentActionsPanel';
import { ApprovalQueuePanel } from '../components/ApprovalQueuePanel';
import { ExecutionHistoryPanel } from '../components/ExecutionHistoryPanel';
import { NotificationCenter } from '../components/NotificationCenter';
import { useRouter } from '../../../hooks/useRouter';
import { useTestCaseId } from '../hooks/useTestCaseParams';
import { formatDateTime } from '../utils/formatters';
import { useTestCaseForm, usePipelineEvents } from '../hooks';
import { StepsEditor, StepNavigation, LoadingState, ErrorState, PageHeader, PageHeaderAction, HeaderTab, AIReviewPanel, SimilarTestCasesModal, Button, TestCaseSkeleton } from '../components/shared';
import { TraceabilityPanel } from '../components/TraceabilityPanel';
import { CommentsPanel } from '../components/CommentsPanel';
import { VersionsPanel } from '../components/VersionsPanel';
import { useAIAgents } from '../hooks';
import { useSlidingHighlight } from '../../../hooks/useSlidingHighlight';
import { useTestCasesStore } from '../useTestCasesStore';
import sharedStyles from './styles/shared.module.css';
import styles from './TestCaseUnifiedPage.module.css';
import toast from 'react-hot-toast';

/**
 * Режим работы компонента
 */
type Mode = 'create' | 'edit';

/**
 * Вкладки страницы тест-кейса
 */
type TabId = 'details' | 'steps' | 'attachments' | 'traceability' | 'comments' | 'history';

const TABS: HeaderTab[] = [
  { id: 'details', label: 'Подробнее' },
  { id: 'steps', label: 'Шаги' },
  { id: 'traceability', label: 'Отслеживание' },
  { id: 'attachments', label: 'Вложения' },
  { id: 'comments', label: 'Комментарии' },
  { id: 'history', label: 'История' },
];

interface TestCaseUnifiedPageProps {
  projectId?: string;
  sourceId?: string;
}

/**
 * Unified компонент для создания/редактирования тест-кейса
 */
export const TestCaseUnifiedPage: React.FC<TestCaseUnifiedPageProps> = ({ 
  projectId: propProjectId, 
  sourceId: propSourceId 
}) => {
  const testCaseId = useTestCaseId();
  const { navigate } = useRouter();
  const queryClient = useQueryClient();

  // Get project from store as fallback
  const storeProjectId = useTestCasesStore((state) => state.selectedProjectId);
  const setStoreProjectId = useTestCasesStore((state) => state.setSelectedProjectId);
  const setTestCaseFormDirty = useTestCasesStore((state) => state.setTestCaseFormDirty);
  // Получаем упорядоченный список ID тест-кейсов для навигации
  const sortedTestCaseIds = useTestCasesStore((state) => state.sortedTestCaseIds);

  // Определяем режим работы
  const urlParams = new URLSearchParams(window.location.search);
  // Priority: prop > URL param > store
  const urlProjectId = propProjectId || urlParams.get('projectId') || '';
  const projectId = urlProjectId || storeProjectId || '';
  const sourceId = propSourceId || urlParams.get('sourceId') || '';
  
  // Определяем режим работы реактивно на основе testCaseId
  // При переходе с /tms/new на /tms/{id}/edit режим должен измениться
  const mode: Mode = (!testCaseId || testCaseId === 'new') ? 'create' : 'edit';
  const [showReviewModal, setShowReviewModal] = useState(false);
  const [reviewDecision, setReviewDecision] = useState<ReviewDecisionType>(ReviewDecision.APPROVED);
  const [reviewComments, setReviewComments] = useState('');

  // AI Agents integration
  const {
    reviewResult,
    similarCases,
    isLoading: isAILoading,
    reviewWithAI,
    findSimilar,
  } = useAIAgents();
  const [showSimilarModal, setShowSimilarModal] = useState(false);

  // Pipeline & Agent Integration State
  const [showPipelineModal, setShowPipelineModal] = useState(false);
  const [showHistoryPanel, setShowHistoryPanel] = useState(false);
  const [showApprovalPanel, setShowApprovalPanel] = useState(false);

  // Project selection state - initialize from effective projectId
  const [selectedProjectId, setSelectedProjectId] = useState<string>(projectId);

  // Sync local state with projectId when it changes (e.g., from store)
  useEffect(() => {
    if (projectId && projectId !== selectedProjectId) {
      setSelectedProjectId(projectId);
    }
  }, [projectId]);

  // Project panel state
  const [isPanelOpen, setIsPanelOpen] = useState(false);
  const [panelMode, setPanelMode] = useState<'create' | 'edit'>('create');
  const [editingProject, setEditingProject] = useState<TestCaseProject | null>(null);

  // Tabs state - инициализируем из URL параметра tab
  const [activeTab, setActiveTab] = useState<TabId>(() => {
    const tabParam = urlParams.get('tab');
    return (tabParam && TABS.some(t => t.id === tabParam) ? tabParam : 'details') as TabId;
  });
  const tabsRef = useRef<HTMLDivElement>(null);
  const tabsHighlightStyle = useSlidingHighlight(tabsRef, activeTab, { direction: 'horizontal' });

  // Active step for navigation
  const [activeStepIndex, setActiveStepIndex] = useState<number>(0);

  // Handler for step navigation click
  const handleStepNavClick = (index: number) => {
    setActiveStepIndex(index);
    const element = document.getElementById(`step-card-${index}`);
    if (element) {
      element.scrollIntoView({ behavior: 'smooth', block: 'center' });
    }
  };

  const isCreateMode = mode === 'create';
  const isEditMode = mode === 'edit';

  // Use selected project ID for form
  const effectiveProjectId = selectedProjectId || projectId;

  // Загрузка существующего тест-кейса
  const { 
    data: existingTestCase, 
    isLoading: isLoadingTestCase,
    error: loadError,
    refetch 
  } = useQuery({
    queryKey: ['testCase', testCaseId],
    queryFn: () => api.getTestCase(testCaseId!),
    enabled: !!testCaseId && testCaseId !== 'new',
    staleTime: 0,
  });

  // Когда тест-кейс загружен, используем его projectId если не указан в URL
  useEffect(() => {
    if (existingTestCase?.projectId && !selectedProjectId) {
      setSelectedProjectId(existingTestCase.projectId);
    }
  }, [existingTestCase, selectedProjectId]);

  // Хук формы
  const {
    formData,
    errors,
    isDirty,
    validate,
    handleChange,
    handleStepChange,
    handleAddStep,
    handleAddStepAfter,
    handleRemoveStep,
    handleMoveStep,
    handleCopyStep,
    getCreatePayload,
    getUpdatePayload,
  } = useTestCaseForm(existingTestCase);

  // Refs для textarea полей
  const descriptionRef = useRef<HTMLTextAreaElement>(null);
  const preconditionsRef = useRef<HTMLTextAreaElement>(null);
  const expectedResultRef = useRef<HTMLTextAreaElement>(null);

  // Авто-ресайз при загрузке данных и переключении вкладок
  useEffect(() => {
    // Ресайз выполняем только когда вкладка "Подробнее" активна
    if (activeTab !== 'details') return;

    const resizeTextarea = (ref: React.RefObject<HTMLTextAreaElement>) => {
      if (ref.current) {
        ref.current.style.height = 'auto';
        ref.current.style.height = `${ref.current.scrollHeight}px`;
      }
    };

    // Небольшая задержка для корректного рендера DOM после переключения вкладки
    const timer = setTimeout(() => {
      resizeTextarea(descriptionRef);
      resizeTextarea(preconditionsRef);
      resizeTextarea(expectedResultRef);
    }, 0);

    return () => clearTimeout(timer);
  }, [formData.description, formData.preconditions, formData.expectedResult, activeTab]);

  // Мутация создания
  const createMutation = useMutation({
    mutationFn: (data: Parameters<typeof api.createTestCase>[0]) => api.createTestCase(data),
    onSuccess: (newTestCase) => {
      toast.success('Тест-кейс создан');
      setTestCaseFormDirty(false); // Сбрасываем флаг изменений
      queryClient.invalidateQueries({ queryKey: ['testCases', projectId] });
      // Переход на страницу редактирования созданного тест-кейса
      if (newTestCase?.id) {
        navigate(`/tms/${newTestCase.id}/edit`);
      } else {
        // Fallback: переход к проекту
        navigate(`/tms/projects/${effectiveProjectId}`);
      }
    },
    onError: (error: Error) => {
      toast.error(`Ошибка создания: ${error.message}`);
    },
  });

  // Мутация обновления
  const updateMutation = useMutation({
    mutationFn: ({ id, data }: { id: string; data: Parameters<typeof api.updateTestCase>[1] }) =>
      api.updateTestCase(id, data),
    onSuccess: () => {
      toast.success('Тест-кейс обновлен');
      setTestCaseFormDirty(false); // Сбрасываем флаг изменений
      queryClient.invalidateQueries({ queryKey: ['testCase', testCaseId] });
      queryClient.invalidateQueries({ queryKey: ['testCases', projectId] });
    },
    onError: (error: Error) => {
      toast.error(`Ошибка обновления: ${error.message}`);
    },
  });

  // Мутация ревью
  const reviewMutation = useMutation({
    mutationFn: ({ id, decision, comments }: { id: string; decision: string; comments?: string }) =>
      api.reviewTestCase(id, { decision: decision as any, comments }),
    onSuccess: () => {
      toast.success('Решение по ревью сохранено');
      queryClient.invalidateQueries({ queryKey: ['testCase', testCaseId] });
      setShowReviewModal(false);
      refetch();
    },
    onError: (error: Error) => {
      toast.error(`Ошибка: ${error.message}`);
    },
  });

  // Обработчик сохранения
  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    if (!validate()) return;

    if (isEditMode && testCaseId && testCaseId !== 'new') {
      updateMutation.mutate({ id: testCaseId, data: getUpdatePayload() });
    } else {
      if (!projectId) {
        toast.error('Не указан projectId');
        return;
      }
      createMutation.mutate({
        ...getCreatePayload(projectId),
        sourceId: sourceId || undefined,
      });
    }
  };

  // Отмена редактирования
  const handleCancel = () => {
    if (isDirty) {
      if (!confirm('Есть несохраненные изменения. Вы уверены?')) return;
    }
    navigate(`/tms/projects/${effectiveProjectId}`);
  };

  // Авто-ресайз textarea
  const handleTextareaInput = (e: React.FormEvent<HTMLTextAreaElement>) => {
    const textarea = e.currentTarget;
    textarea.style.height = 'auto';
    textarea.style.height = `${textarea.scrollHeight}px`;
  };

  // Обработчик ревью
  const handleReview = (decision: string, comments?: string) => {
    if (!testCaseId) return;
    reviewMutation.mutate({ id: testCaseId, decision, comments });
  };

  // Project handlers
  const handleCreateProject = () => {
    setPanelMode('create');
    setEditingProject(null);
    setIsPanelOpen(true);
  };

  const handleEditProject = (project: TestCaseProject) => {
    setEditingProject(project);
    setPanelMode('edit');
    setIsPanelOpen(true);
  };

  const handleArchiveProject = useCallback(async (projectId: string) => {
    try {
      await api.archiveProject(projectId);
      queryClient.invalidateQueries({ queryKey: ['testCaseProjects'] });
    } catch (error) {
      console.error('Failed to archive project:', error);
    }
  }, [queryClient]);

  const handleUnarchiveProject = useCallback(async (projectId: string) => {
    try {
      await api.unarchiveProject(projectId);
      queryClient.invalidateQueries({ queryKey: ['testCaseProjects'] });
    } catch (error) {
      console.error('Failed to unarchive project:', error);
    }
  }, [queryClient]);

  const handleSelectProject = (newProjectId: string) => {
    // Проверяем, есть ли несохраненные изменения
    if (isDirty) {
      const confirmed = confirm('Есть несохраненные изменения. Перейти к другому проекту без сохранения?');
      if (!confirmed) {
        return; // Пользователь отменил переход
      }
    }

    // Сбрасываем флаг изменений
    setTestCaseFormDirty(false);
    
    // Обновляем store
    setStoreProjectId(newProjectId);
    
    // Переходим на страницу проекта (закрываем тест-кейс)
    navigate(`/tms/projects/${newProjectId}`);
  };

  // When project is selected in this page, sync to store
  useEffect(() => {
    if (selectedProjectId && selectedProjectId !== storeProjectId) {
      setStoreProjectId(selectedProjectId);
    }
  }, [selectedProjectId, storeProjectId, setStoreProjectId]);

  // Навигация между тест-кейсами - ДОЛЖНО быть до условных возвратов!
  const navigationInfo = useMemo(() => {
    if (isCreateMode || !testCaseId || sortedTestCaseIds.length === 0) {
      return { currentIndex: -1, totalCount: 0, hasPrev: false, hasNext: false, prevId: null, nextId: null };
    }
    
    const currentIndex = sortedTestCaseIds.indexOf(testCaseId);
    const totalCount = sortedTestCaseIds.length;
    const hasPrev = currentIndex > 0;
    const hasNext = currentIndex < totalCount - 1 && currentIndex !== -1;
    
    return {
      currentIndex,
      totalCount,
      hasPrev,
      hasNext,
      prevId: hasPrev ? sortedTestCaseIds[currentIndex - 1] : null,
      nextId: hasNext ? sortedTestCaseIds[currentIndex + 1] : null,
    };
  }, [isCreateMode, testCaseId, sortedTestCaseIds]);

  // Обработчик навигации к предыдущему/следующему тест-кейсу
  const handleNavigateToTestCase = useCallback((id: string) => {
    if (isDirty) {
      const confirmed = confirm('Есть несохраненные изменения. Перейти к другому тест-кейсу без сохранения?');
      if (!confirmed) return;
      setTestCaseFormDirty(false);
    }
    // Сохраняем текущую вкладку при навигации
    navigate(`/tms/${id}/edit?tab=${activeTab}`);
  }, [isDirty, setTestCaseFormDirty, navigate, activeTab]);

  // Синхронизируем isDirty локального хука с глобальным store
  useEffect(() => {
    setTestCaseFormDirty(isDirty);
  }, [isDirty, setTestCaseFormDirty]);

  // Обработчик beforeunload для предупреждения при закрытии/перезагрузке страницы
  useEffect(() => {
    const handleBeforeUnload = (e: BeforeUnloadEvent) => {
      if (isDirty) {
        // Стандартное сообщение браузера (современные браузеры игнорируют custom текст)
        e.preventDefault();
        e.returnValue = '';
        return '';
      }
    };

    window.addEventListener('beforeunload', handleBeforeUnload);
    return () => window.removeEventListener('beforeunload', handleBeforeUnload);
  }, [isDirty]);

  // Cleanup: сбрасываем флаг грязной формы при размонтировании
  useEffect(() => {
    return () => {
      setTestCaseFormDirty(false);
    };
  }, [setTestCaseFormDirty]);

  // Загрузка - показываем скелетон вместо полноэкранного лоадера
  if (isLoadingTestCase) {
    return (
      <div className={styles.pageWrapper}>
        <div className={styles.layout}>
          <ProjectListSidebar
            currentProjectId={effectiveProjectId || null}
            onSelectProject={handleSelectProject}
            onCreateProject={handleCreateProject}
            onEditProject={handleEditProject}
            onArchiveProject={handleArchiveProject}
            onUnarchiveProject={handleUnarchiveProject}
          />
          <TestCaseSkeleton />
        </div>
      </div>
    );
  }

  // Ошибка загрузки
  if (loadError) {
    return (
      <ErrorState 
        message="Не удалось загрузить тест-кейс" 
        onRetry={refetch} 
      />
    );
  }

  const isLoading = createMutation.isPending || updateMutation.isPending;

  // Формирование заголовка страницы
  const getPageTitle = () => {
    if (isCreateMode) return 'Новый тест-кейс';
    return 'Редактирование тест-кейса';
  };

  // Формирование действий в хедере
  const getHeaderActions = (): PageHeaderAction[] => {
    const actions: PageHeaderAction[] = [];

    actions.push({
      label: 'Закрыть',
      variant: 'secondary',
      onClick: handleCancel,
    });
    actions.push({
      label: isCreateMode ? 'Создать' : 'Сохранить',
      icon: isLoading ? undefined : <Save size={16} />,
      variant: 'primary',
      onClick: handleSubmit,
      loading: isLoading,
    });

    return actions;
  };

  // Навигация между тест-кейсами
  const getNavigation = () => {
    if (!isEditMode || navigationInfo.totalCount === 0) return undefined;
    
    return {
      currentIndex: navigationInfo.currentIndex,
      totalCount: navigationInfo.totalCount,
      hasPrev: navigationInfo.hasPrev,
      hasNext: navigationInfo.hasNext,
      onPrev: navigationInfo.prevId ? () => handleNavigateToTestCase(navigationInfo.prevId!) : undefined,
      onNext: navigationInfo.nextId ? () => handleNavigateToTestCase(navigationInfo.nextId!) : undefined,
    };
  };

  return (
    <div className={styles.pageWrapper}>
      <div className={styles.layout}>
        {/* Left Sidebar - Project List */}
        <ProjectListSidebar
          currentProjectId={effectiveProjectId || null}
          onSelectProject={handleSelectProject}
          onCreateProject={handleCreateProject}
          onEditProject={handleEditProject}
          onArchiveProject={handleArchiveProject}
          onUnarchiveProject={handleUnarchiveProject}
        />

        {/* Right Content - Test Case Form */}
        <div className={styles.content}>
          {!effectiveProjectId ? (
            <div className={styles.noSelection}>
              <Folder size={48} className={styles.noSelectionIcon} />
              <p>Выберите проект из списка слева для создания тест-кейса</p>
            </div>
          ) : (
            <>
              <PageHeader
                title={getPageTitle()}
                actions={getHeaderActions()}
                tabs={TABS}
                activeTab={activeTab}
                onTabChange={(tabId) => {
                  setActiveTab(tabId as TabId);
                  // Обновляем URL при переключении вкладки
                  const newUrl = `${window.location.pathname}?tab=${tabId}`;
                  window.history.replaceState(null, '', newUrl);
                }}
                tabsHighlightStyle={tabsHighlightStyle}
                tabsRef={tabsRef}
                navigation={getNavigation()}
              />

              <div className={styles.scrollableContent}>
                {/* Баннер ошибок валидации */}
                {Object.keys(errors).length > 0 && (
                  <div className={styles.errorBanner}>
                    <AlertTriangle size={20} />
                    <span>Пожалуйста, исправьте ошибки в форме</span>
                  </div>
                )}

                {/* Контент по вкладкам */}
                {activeTab === 'details' && (
                  <>
                    {/* Информационная секция - только на вкладке Подробнее */}
                    {!isCreateMode && existingTestCase && (
                      <div className={styles.infoSection}>
                        <div className={sharedStyles['info-row']}>
                          <span className={styles.infoLabel}>ID:</span>
                          <span className={styles.infoValue}>{existingTestCase.id.slice(0, 8)}</span>
                        </div>
                        <div className={sharedStyles['info-row']}>
                          <Clock size={16} />
                          <span className={styles.infoLabel}>Создан:</span>
                          <span className={styles.infoValue}>{formatDateTime(existingTestCase.createdAt)}</span>
                        </div>
                        <div className={sharedStyles['info-row']}>
                          <User size={16} />
                          <span className={styles.infoLabel}>Автор:</span>
                          <span className={styles.infoValue}>{existingTestCase.createdBy}</span>
                        </div>
                      </div>
                    )}

                    <div className={styles.editorGrid}>
                      {/* Левая колонка - основные поля */}
                      <div className={styles.mainColumn}>
                        {/* Название */}
                        <div className={styles.stackField}>
                          <label className={styles.stackLabel} htmlFor="title">Название</label>
                          <input
                            id="title"
                            type="text"
                            className={`${styles.input} ${errors.title ? styles.inputError : ''}`}
                            value={formData.title}
                            onChange={(e) => handleChange('title', e.target.value)}
                            placeholder="Например: Проверка авторизации с валидными данными"
                          />
                          {errors.title && <span className={styles.fieldError}>{errors.title}</span>}
                        </div>

                        {/* Описание */}
                        <div className={styles.stackField}>
                          <label className={styles.stackLabel} htmlFor="description">Задача тест-кейса</label>
                          <textarea
                            id="description"
                            ref={descriptionRef}
                            className={styles.stackTextarea}
                            value={formData.description}
                            onChange={(e) => handleChange('description', e.target.value)}
                            onInput={handleTextareaInput}
                            placeholder="Краткое описание назначения тест-кейса..."
                            rows={1}
                          />
                        </div>

                        {/* Предусловия */}
                        <div className={styles.stackField}>
                          <label className={styles.stackLabel} htmlFor="preconditions">Предварительные действия до начала работы с тест-кейсом</label>
                          <textarea
                            id="preconditions"
                            ref={preconditionsRef}
                            className={styles.stackTextarea}
                            value={formData.preconditions}
                            onChange={(e) => handleChange('preconditions', e.target.value)}
                            onInput={handleTextareaInput}
                            placeholder="Условия, которые должны быть выполнены перед тестом..."
                            rows={1}
                          />
                        </div>

                        {/* Ожидаемый результат */}
                        <div className={styles.stackField}>
                          <label className={styles.stackLabel} htmlFor="expectedResult">Ожидаемый результат</label>
                          <textarea
                            id="expectedResult"
                            ref={expectedResultRef}
                            className={`${styles.textarea} ${errors.expectedResult ? styles.inputError : ''}`}
                            value={formData.expectedResult}
                            onChange={(e) => handleChange('expectedResult', e.target.value)}
                            onInput={handleTextareaInput}
                            placeholder="Опишите ожидаемое поведение системы..."
                            rows={1}
                          />
                          {errors.expectedResult && (
                            <span className={styles.fieldError}>{errors.expectedResult}</span>
                          )}
                        </div>
                      </div>

                      {/* Правая колонка - сайдбар */}
                      <div className={styles.sidebarColumn}>
                        {/* Статус */}
                        <div className={styles.stackField}>
                          <label className={styles.stackLabel} htmlFor="status">Статус</label>
                          <select
                            id="status"
                            className={styles.stackSelect}
                            value={formData.status}
                            onChange={(e) => handleChange('status', e.target.value as TestCaseStatus)}
                          >
                            <option value={TestCaseStatus.DRAFT}>Черновик</option>
                            <option value={TestCaseStatus.DETAILING}>Детализация</option>
                            <option value={TestCaseStatus.EDITING}>Редактирование</option>
                            <option value={TestCaseStatus.PENDING_APPROVAL}>На ревью</option>
                            <option value={TestCaseStatus.APPROVED}>Одобрен</option>
                            <option value={TestCaseStatus.ACTIVE}>Активен</option>
                            <option value={TestCaseStatus.ARCHIVED}>Архивирован</option>
                          </select>
                        </div>

                        {/* Приоритет */}
                        <div className={styles.stackField}>
                          <label className={styles.stackLabel} htmlFor="priority">Приоритет</label>
                          <select
                            id="priority"
                            className={styles.stackSelect}
                            value={formData.priority}
                            onChange={(e) => handleChange('priority', e.target.value as Priority)}
                          >
                            <option value={Priority.HIGH}>Высокий</option>
                            <option value={Priority.MEDIUM}>Средний</option>
                            <option value={Priority.LOW}>Низкий</option>
                          </select>
                        </div>

                        {/* Тип теста */}
                        <div className={styles.stackField}>
                          <label className={styles.stackLabel} htmlFor="type">Тип теста</label>
                          <select
                            id="type"
                            className={styles.stackSelect}
                            value={formData.type}
                            onChange={(e) => handleChange('type', e.target.value as TestCaseType)}
                          >
                            <option value={TestCaseType.POSITIVE}>Позитивный</option>
                            <option value={TestCaseType.NEGATIVE}>Негативный</option>
                            <option value={TestCaseType.EDGE_CASE}>Граничный случай</option>
                          </select>
                        </div>

                        {/* AI: Поиск похожих тест-кейсов */}
                        {!isCreateMode && existingTestCase && (
                          <div className={styles.stackField}>
                            <Button
                              variant="secondary"
                              size="small"
                              onClick={async () => {
                                await findSimilar(existingTestCase, effectiveProjectId);
                                setShowSimilarModal(true);
                              }}
                              loading={isAILoading}
                            >
                              🔍 Найти похожие
                            </Button>
                          </div>
                        )}

                        {/* AI Review Panel */}
                        {!isCreateMode && existingTestCase && (
                          <AIReviewPanel
                            result={reviewResult}
                            isLoading={isAILoading}
                            onReview={() => reviewWithAI(existingTestCase)}
                          />
                        )}
                      </div>
                    </div>
                  </>
                )}

                {/* Вкладка Шаги */}
                {activeTab === 'steps' && (
                  <div className={styles.stepsWithNavigation}>
                    <div className={styles.stepsEditorColumn}>
                      <StepsEditor
                        steps={formData.steps}
                        onStepChange={handleStepChange}
                        onRemoveStep={handleRemoveStep}
                        onMoveStep={handleMoveStep}
                        onCopyStep={handleCopyStep}
                        onAddStep={handleAddStep}
                        onAddStepAfter={handleAddStepAfter}
                        error={errors.steps}
                      />
                    </div>
                    <div className={styles.stepsNavigationColumn}>
                      <StepNavigation
                        steps={formData.steps}
                        activeStepIndex={activeStepIndex}
                        onStepClick={handleStepNavClick}
                        onAddStep={handleAddStep}
                      />
                    </div>
                  </div>
                )}

                {/* Вкладка Вложения */}
                {activeTab === 'attachments' && (
                  <div className={styles.emptyState}>
                    <Paperclip size={48} className={styles.noSelectionIcon} />
                    <p>Вложения пока не поддерживаются</p>
                  </div>
                )}

                {/* Вкладка Отслеживание */}
                {activeTab === 'traceability' && (
                  <>
                    {isCreateMode ? (
                      <div className={styles.emptyState}>
                        <Paperclip size={48} className={styles.noSelectionIcon} />
                        <p>Отслеживание доступно после создания тест-кейса</p>
                      </div>
                    ) : (
                      <TraceabilityPanel 
                        testCaseId={testCaseId!} 
                        projectId={effectiveProjectId}
                      />
                    )}
                  </>
                )}

                {/* Вкладка Комментарии */}
                {activeTab === 'comments' && (
                  <>
                    {isCreateMode ? (
                      <div className={styles.emptyState}>
                        <Paperclip size={48} className={styles.noSelectionIcon} />
                        <p>Комментарии доступны после создания тест-кейса</p>
                      </div>
                    ) : (
                      <CommentsPanel testCaseId={testCaseId!} />
                    )}
                  </>
                )}

                {/* Вкладка История (версии) */}
                {activeTab === 'history' && (
                  <>
                    {isCreateMode ? (
                      <div className={styles.emptyState}>
                        <History size={48} className={styles.noSelectionIcon} />
                        <p>История версий доступна после создания тест-кейса</p>
                      </div>
                    ) : (
                      <VersionsPanel testCaseId={testCaseId!} />
                    )}
                  </>
                )}
              </div>

              {/* Модалка ревью */}
              <ReviewModal
                title="Ревью тест-кейса"
                isOpen={showReviewModal}
                onClose={() => setShowReviewModal(false)}
                onSubmit={() => handleReview(reviewDecision, reviewComments)}
                decision={reviewDecision}
                onDecisionChange={setReviewDecision}
                comments={reviewComments}
                onCommentsChange={setReviewComments}
                isSubmitting={reviewMutation.isPending}
              />

              {/* AI: Модалка похожих тест-кейсов */}
              <SimilarTestCasesModal
                isOpen={showSimilarModal}
                onClose={() => setShowSimilarModal(false)}
                similarCases={similarCases}
                currentTestCaseTitle={existingTestCase?.title || ''}
                onViewTestCase={(id) => navigate(`/tms/${id}/edit`)}
                isLoading={isAILoading}
              />
            </>
          )}
        </div>
      </div>

      {/* Project Panel */}
      <ProjectPanel
        isOpen={isPanelOpen}
        onClose={() => {
          setIsPanelOpen(false);
          setEditingProject(null);
        }}
        mode={panelMode}
        project={editingProject}
      />

      {/* Pipeline Runner Modal */}
      <PipelineRunnerModal
        isOpen={showPipelineModal}
        onClose={() => setShowPipelineModal(false)}
        projectId={effectiveProjectId}
        sourceId={sourceId}
        onPipelineComplete={(execution) => {
          toast.success(`Пайплайн завершён: ${execution.pipelineName}`);
          queryClient.invalidateQueries({ queryKey: ['testCases', effectiveProjectId] });
        }}
      />

      {/* Agent Actions Panel - показываем только для существующих тест-кейсов */}
      {!isCreateMode && existingTestCase && (
        <div className={styles.agentPanelContainer}>
          <AgentActionsPanel
            testCase={existingTestCase}
            onActionComplete={(action, result) => {
              toast.success(`Действие "${action}" выполнено`);
            }}
          />
        </div>
      )}

      {/* Execution History Panel */}
      {!isCreateMode && testCaseId && testCaseId !== 'new' && showHistoryPanel && (
        <div className={styles.historyPanelContainer}>
          <ExecutionHistoryPanel
            testCaseId={testCaseId}
            onRerun={(execution) => {
              toast.info(`Повторный запуск ${execution.agentName}`);
            }}
          />
        </div>
      )}

      {/* Approval Queue Panel */}
      {showApprovalPanel && (
        <div className={styles.approvalPanelContainer}>
          <ApprovalQueuePanel
            projectId={effectiveProjectId}
            onApprovalHandled={(approvalId, approved) => {
              toast.success(approved ? 'Запрос утверждён' : 'Запрос отклонён');
              queryClient.invalidateQueries({ queryKey: ['testCases', effectiveProjectId] });
            }}
          />
        </div>
      )}
    </div>
  );
};

export default TestCaseUnifiedPage;
