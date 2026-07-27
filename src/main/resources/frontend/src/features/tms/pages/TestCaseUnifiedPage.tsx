import React, { useState, useEffect, useCallback, useRef, useMemo } from 'react';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import {
  Save,
  Clock,
  User,
  AlertTriangle,
  Folder,
  Paperclip,
  History,
  ClipboardCheck,
  X,
} from 'lucide-react';
import { TestCaseType, Priority, TestCaseStatus, ReviewDecision, ReviewDecisionType, TestCaseProject } from '../types';
import * as api from '../api/testCaseApi';
import { ReviewModal } from '../components/ReviewModal';
import { ProjectListSidebar } from '../components/ProjectListSidebar';
import { ProjectPanel } from '../components/ProjectPanel';
import { PipelineRunnerModal } from '../components/PipelineRunnerModal'
import { useRouter } from '../../../hooks/useRouter';
import { useTestCaseId } from '../hooks/useTestCaseParams';
import { formatDateTime } from '../utils/formatters';
import { useTestCaseForm } from '../hooks';
import { StepsEditor, LoadingState, ErrorState, PageHeader, PageHeaderAction, HeaderTab, TestCaseSkeleton } from '../components/shared';
import { TraceabilityPanel } from '../components/TraceabilityPanel';
import { CommentsPanel } from '../components/CommentsPanel';
import { VersionsPanel } from '../components/VersionsPanel';
import { useSlidingHighlight } from '../../../hooks/useSlidingHighlight';
import { useTestCasesStore } from '../useTestCasesStore';
import { ModalOverlay, Button, SidebarToggleButton } from '../../../components';
import sharedStyles from './styles/shared.module.css';
import styles from './TestCaseUnifiedPage.module.css';
import { TestCasePageShell } from './TestCasePageShell';
import { buildTestCaseHeaderActions } from './testCaseHeaderActions';
import toast from 'react-hot-toast';

/**
 * Режим работы компонента
 */
type Mode = 'create' | 'edit';

/**
 * Вкладки страницы тест-кейса
 */
type TabId = 'details' | 'steps' | 'attachments' | 'traceability' | 'comments' | 'history';

type LeaveConfirmation = {
  message: string;
  onConfirm: () => void;
};

const TABS: HeaderTab[] = [
  { id: 'details', label: 'Подробнее' },
  { id: 'steps', label: 'Шаги' },
  { id: 'traceability', label: 'Отслеживание' },
  { id: 'attachments', label: 'Вложения' },
  { id: 'comments', label: 'Комментарии' },
  { id: 'history', label: 'История' },
];

const normalizeTabId = (tabParam: string | null): TabId => {
  if (tabParam === 'sources') return 'traceability';
  return (tabParam && TABS.some(t => t.id === tabParam) ? tabParam : 'details') as TabId;
};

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

  // Pipeline state
  const [showPipelineModal, setShowPipelineModal] = useState(false);
  const [leaveConfirmation, setLeaveConfirmation] = useState<LeaveConfirmation | null>(null);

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
    return normalizeTabId(tabParam);
  });
  const tabsRef = useRef<HTMLDivElement>(null);
  const tabsHighlightStyle = useSlidingHighlight(tabsRef, activeTab, { direction: 'horizontal' });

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
    placeholderData: (previousData) => previousData,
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
    setIsDirty,
  } = useTestCaseForm(existingTestCase);

  // Refs для textarea полей
  const handleConfirmLeave = useCallback(() => {
    const action = leaveConfirmation?.onConfirm;
    setLeaveConfirmation(null);
    setTestCaseFormDirty(false);
    setIsDirty(false);
    action?.();
  }, [leaveConfirmation, setIsDirty, setTestCaseFormDirty]);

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
      setTestCaseFormDirty(false); // Сбрасываем флаг изменений в store
      setIsDirty(false); // Сбрасываем локальный флаг isDirty
      queryClient.invalidateQueries({ queryKey: ['testCases', projectId] });
      queryClient.invalidateQueries({ queryKey: ['testCaseProjects'] });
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
      setTestCaseFormDirty(false); // Сбрасываем флаг изменений в store
      setIsDirty(false); // Сбрасываем локальный флаг isDirty
      queryClient.invalidateQueries({ queryKey: ['testCase', testCaseId] });
      queryClient.invalidateQueries({ queryKey: ['testCases', projectId] });
      queryClient.invalidateQueries({ queryKey: ['testCaseProjects'] });
    },
    onError: (error: Error) => {
      toast.error(`Ошибка обновления: ${error.message}`);
    },
  });

  // Мутация ревью
  const reviewMutation = useMutation({
    mutationFn: ({ id, decision, comments }: { id: string; decision: ReviewDecisionType; comments?: string }) =>
      api.reviewTestCase(id, { decision, comments }),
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
  const handleSubmit = (e?: React.FormEvent) => {
    e?.preventDefault();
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
      setLeaveConfirmation({
        message: 'Вы изменили тест-кейс. Если уйти сейчас, изменения не сохранятся.',
        onConfirm: () => navigate(`/tms/projects/${effectiveProjectId}`),
      });
      return;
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
  const handleReview = (decision: ReviewDecisionType, comments?: string) => {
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
      console.error('Не удалось архивировать проект:', error);
    }
  }, [queryClient]);

  const handleUnarchiveProject = useCallback(async (projectId: string) => {
    try {
      await api.unarchiveProject(projectId);
      queryClient.invalidateQueries({ queryKey: ['testCaseProjects'] });
    } catch (error) {
      console.error('Не удалось восстановить проект из архива:', error);
    }
  }, [queryClient]);

  const handleSelectProject = (newProjectId: string) => {
    // Проверяем, есть ли несохраненные изменения
    if (isDirty) {
      setLeaveConfirmation({
        message: 'Вы изменили тест-кейс. Перейти к другому проекту без сохранения?',
        onConfirm: () => {
          setStoreProjectId(newProjectId);
          navigate(`/tms/projects/${newProjectId}`);
        },
      });
      return;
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
  // Используем ref для хранения последнего корректного состояния навигации
  const lastValidNavigationRef = useRef<{ currentIndex: number; totalCount: number; hasPrev: boolean; hasNext: boolean; prevId: string | null; nextId: string | null } | null>(null);
  
  const navigationInfo = useMemo(() => {
    // В режиме создания всегда возвращаем пустую навигацию
    if (isCreateMode || !testCaseId) {
      lastValidNavigationRef.current = null;
      return { currentIndex: -1, totalCount: 0, hasPrev: false, hasNext: false, prevId: null, nextId: null };
    }
    
    // Если список пуст, используем последнее корректное состояние
    // чтобы избежать моргания при навигации между тест-кейсами
    if (sortedTestCaseIds.length === 0) {
      return lastValidNavigationRef.current || { currentIndex: -1, totalCount: 0, hasPrev: false, hasNext: false, prevId: null, nextId: null };
    }
    
    const currentIndex = sortedTestCaseIds.indexOf(testCaseId);
    const totalCount = sortedTestCaseIds.length;
    
    // Если тест-кейс не найден в списке, используем последнее корректное состояние
    // чтобы избежать моргания при навигации
    if (currentIndex === -1 && lastValidNavigationRef.current) {
      return lastValidNavigationRef.current;
    }
    
    const hasPrev = currentIndex > 0;
    const hasNext = currentIndex < totalCount - 1 && currentIndex !== -1;
    
    const result = {
      currentIndex,
      totalCount,
      hasPrev,
      hasNext,
      prevId: hasPrev ? sortedTestCaseIds[currentIndex - 1] : null,
      nextId: hasNext ? sortedTestCaseIds[currentIndex + 1] : null,
    };
    
    // Сохраняем только корректное состояние (когда тест-кейс найден)
    if (currentIndex !== -1) {
      lastValidNavigationRef.current = result;
    }
    
    return result;
  }, [isCreateMode, testCaseId, sortedTestCaseIds]);

  // Обработчик навигации к предыдущему/следующему тест-кейсу
  const handleNavigateToTestCase = useCallback((id: string) => {
    if (isDirty) {
      setLeaveConfirmation({
        message: 'Вы изменили тест-кейс. Перейти к другому тест-кейсу без сохранения?',
        onConfirm: () => navigate(`/tms/${id}/edit?tab=${activeTab}`),
      });
      return;
    }
    // Сохраняем текущую вкладку при навигации
    navigate(`/tms/${id}/edit?tab=${activeTab}`);
  }, [isDirty, navigate, activeTab]);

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

  const isLoading = createMutation.isPending || updateMutation.isPending;

  // Формирование заголовка страницы - мемоизировано (должно быть до условных возвратов!)
  const pageTitle = useMemo(() => {
    if (isCreateMode) return 'Создание теста';
    return 'Редактирование теста';
  }, [isCreateMode]);

  // Формирование действий в хедере - мемоизировано (должно быть до условных возвратов!)
  const headerActions = useMemo((): PageHeaderAction[] => {
    return buildTestCaseHeaderActions({
      isCreateMode,
      isLoading,
      isDirty,
      isReviewing: reviewMutation.isPending,
      onClose: handleCancel,
      onSave: handleSubmit,
      onReview: () => setShowReviewModal(true),
      icons: {
        close: <X size={16} />,
        review: <ClipboardCheck size={16} />,
        save: <Save size={16} />,
      },
    });
  }, [
    isCreateMode,
    isLoading,
    isDirty,
    reviewMutation.isPending,
    handleCancel,
    handleSubmit,
  ]);

  const projectSidebar = (
    <ProjectListSidebar
      currentProjectId={effectiveProjectId || null}
      onSelectProject={handleSelectProject}
      onEditProject={handleEditProject}
      onArchiveProject={handleArchiveProject}
      onUnarchiveProject={handleUnarchiveProject}
    />
  );

  // Загрузка - показываем скелетон только при первой загрузке (когда нет existingTestCase)
  // При навигации между тест-кейсами сохраняем текущий контент видимым
  const showSkeleton = isLoadingTestCase && !existingTestCase;
  
  if (showSkeleton) {
    return (
      <div className={styles.pageWrapper}>
        <TestCasePageShell
          header={<TestCaseSkeleton part="header" />}
          sidebar={projectSidebar}
        >
          <TestCaseSkeleton part="content" />
        </TestCasePageShell>
      </div>
    );
  }

  // Ошибка загрузки
  if (loadError) {
    return (
      <div className={styles.pageWrapper}>
        <TestCasePageShell
          header={(
            <PageHeader
              title={pageTitle}
              leading={<SidebarToggleButton sidebarLabel="список проектов" />}
            />
          )}
          sidebar={projectSidebar}
        >
          <ErrorState
            message="Не удалось загрузить тест-кейс"
            onRetry={refetch}
          />
        </TestCasePageShell>
      </div>
    );
  }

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
      <TestCasePageShell
        header={(
          <PageHeader
            title={pageTitle}
            leading={<SidebarToggleButton sidebarLabel="список проектов" />}
            actions={headerActions}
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
        )}
        sidebar={projectSidebar}
      >
        {!effectiveProjectId ? (
          <div className={styles.noSelection}>
            <Folder size={48} className={styles.noSelectionIcon} />
            <p>Выберите проект из списка слева для создания тест-кейса</p>
          </div>
        ) : (
          <>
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
                          <Clock size={16} />
                          <span className={styles.infoLabel}>Обновлён:</span>
                          <span className={styles.infoValue}>{formatDateTime(existingTestCase.updatedAt)}</span>
                        </div>
                        <div className={sharedStyles['info-row']}>
                          <User size={16} />
                          <span className={styles.infoLabel}>Автор:</span>
                          <span className={styles.infoValue}>{existingTestCase.createdBy}</span>
                        </div>
                        <div className={sharedStyles['info-row']}>
                          <User size={16} />
                          <span className={styles.infoLabel}>Обновил:</span>
                          <span className={styles.infoValue}>{existingTestCase.updatedBy || existingTestCase.createdBy}</span>
                        </div>
                      </div>
                    )}

                    <div className={styles.editorGrid}>
                      {/* Левая колонка - основные поля */}
                      <div className={styles.mainColumn}>
                        {/* Карточка: Детали тест-кейса */}
                        <div className={styles.card}>
                          <div className={styles.cardContent}>
                            {/* Название */}
                            <div className={styles.formItem}>
                              <label className={styles.formLabel}>Название</label>
                              <div className={styles.formControl}>
                                <input
                                  id="title"
                                  type="text"
                                  className={`${styles.formInput} ${errors.title ? styles.inputError : ''}`}
                                  value={formData.title}
                                  onChange={(e) => handleChange('title', e.target.value)}
                                  placeholder="Например: Проверка авторизации с валидными данными"
                                />
                              </div>
                              {errors.title && <span className={styles.fieldError}>{errors.title}</span>}
                            </div>

                            {/* Задача тест-кейса */}
                            <div className={styles.formItem}>
                              <label className={styles.formLabel}>Задача тест-кейса</label>
                              <div className={styles.formControl}>
                                <textarea
                                  id="description"
                                  ref={descriptionRef}
                                  className={styles.formTextarea}
                                  value={formData.description}
                                  onChange={(e) => handleChange('description', e.target.value)}
                                  onInput={handleTextareaInput}
                                  placeholder="Краткое описание назначения тест-кейса..."
                                  rows={1}
                                />
                              </div>
                            </div>

                            {/* Предварительные действия */}
                            <div className={styles.formItem}>
                              <label className={styles.formLabel}>Предварительные действия до начала работы с тест-кейсом</label>
                              <div className={styles.formControl}>
                                <textarea
                                  id="preconditions"
                                  ref={preconditionsRef}
                                  className={styles.formTextarea}
                                  value={formData.preconditions}
                                  onChange={(e) => handleChange('preconditions', e.target.value)}
                                  onInput={handleTextareaInput}
                                  placeholder="Условия, которые должны быть выполнены перед тестом..."
                                  rows={1}
                                />
                              </div>
                            </div>

                            {/* Ожидаемый результат */}
                            <div className={styles.formItem}>
                              <label className={styles.formLabel}>Ожидаемый результат</label>
                              <div className={styles.formControl}>
                                <textarea
                                  id="expectedResult"
                                  ref={expectedResultRef}
                                  className={`${styles.formTextarea} ${errors.expectedResult ? styles.inputError : ''}`}
                                  value={formData.expectedResult}
                                  onChange={(e) => handleChange('expectedResult', e.target.value)}
                                  onInput={handleTextareaInput}
                                  placeholder="Опишите ожидаемое поведение системы..."
                                  rows={1}
                                />
                              </div>
                              {errors.expectedResult && (
                                <span className={styles.fieldError}>{errors.expectedResult}</span>
                              )}
                            </div>
                          </div>
                        </div>
                      </div>

                      {/* Правая колонка - сайдбар */}
                      <div className={styles.sidebarColumn}>
                        {/* Карточка: Свойства */}
                        <div className={styles.card}>
                          <div className={styles.cardContent}>
                            {/* Статус */}
                            <div className={styles.formItem}>
                              <label className={styles.formLabel}>Статус</label>
                              <div className={styles.formControl}>
                                <select
                                  id="status"
                                  className={styles.formSelect}
                                  value={formData.status}
                                  onChange={(e) => handleChange('status', e.target.value as TestCaseStatus)}
                                >
                                  <option value={TestCaseStatus.DRAFT}>Черновик</option>
                                  <option value={TestCaseStatus.DETAILING}>Детализация</option>
                                  <option value={TestCaseStatus.EDITING}>В работе</option>
                                  <option value={TestCaseStatus.PENDING_APPROVAL}>На ревью</option>
                                  <option value={TestCaseStatus.APPROVED}>Одобрен</option>
                                  <option value={TestCaseStatus.ACTIVE}>Активен</option>
                                  <option value={TestCaseStatus.ARCHIVED}>Архивирован</option>
                                </select>
                              </div>
                            </div>

                            {/* Приоритет */}
                            <div className={styles.formItem}>
                              <label className={styles.formLabel}>Приоритет</label>
                              <div className={styles.formControl}>
                                <select
                                  id="priority"
                                  className={styles.formSelect}
                                  value={formData.priority}
                                  onChange={(e) => handleChange('priority', e.target.value as Priority)}
                                >
                                  <option value={Priority.CRITICAL}>Критический</option>
                                  <option value={Priority.HIGH}>Высокий</option>
                                  <option value={Priority.MEDIUM}>Средний</option>
                                  <option value={Priority.LOW}>Низкий</option>
                                </select>
                              </div>
                            </div>

                            {/* Тип теста */}
                            <div className={styles.formItem}>
                              <label className={styles.formLabel}>Тип теста</label>
                              <div className={styles.formControl}>
                                <select
                                  id="type"
                                  className={styles.formSelect}
                                  value={formData.type}
                                  onChange={(e) => handleChange('type', e.target.value as TestCaseType)}
                                >
                                  <option value={TestCaseType.POSITIVE}>Позитивный</option>
                                  <option value={TestCaseType.NEGATIVE}>Негативный</option>
                                  <option value={TestCaseType.EDGE_CASE}>Граничный</option>
                                  <option value={TestCaseType.SECURITY}>Безопасность</option>
                                  <option value={TestCaseType.PERFORMANCE}>Производительность</option>
                                  <option value={TestCaseType.USABILITY}>Удобство использования</option>
                                  <option value={TestCaseType.COMPATIBILITY}>Совместимость</option>
                                  <option value={TestCaseType.REGRESSION}>Регрессионный</option>
                                  <option value={TestCaseType.SMOKE}>Дымовой</option>
                                  <option value={TestCaseType.E2E}>E2E</option>
                                  <option value={TestCaseType.API}>API</option>
                                  <option value={TestCaseType.UI}>UI</option>
                                  <option value={TestCaseType.UNIT}>Модульный</option>
                                  <option value={TestCaseType.INTEGRATION}>Интеграционный</option>
                                </select>
                              </div>
                            </div>
                          </div>
                        </div>
                      </div>
                    </div>
                  </>
                )}

                {/* Вкладка Шаги */}
                {activeTab === 'steps' && (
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

              <ModalOverlay
                isOpen={leaveConfirmation !== null}
                onClose={() => setLeaveConfirmation(null)}
                title="Несохраненные изменения"
                maxWidth="420px"
              >
                <p className={styles.leaveConfirmText}>
                  {leaveConfirmation?.message}
                </p>
                <div className={styles.leaveConfirmActions}>
                  <Button
                    type="button"
                    variant="secondary"
                    onClick={() => setLeaveConfirmation(null)}
                  >
                    Остаться
                  </Button>
                  <Button
                    type="button"
                    variant="danger"
                    onClick={handleConfirmLeave}
                  >
                    Покинуть без сохранения
                  </Button>
                </div>
              </ModalOverlay>

            </>
          )}
      </TestCasePageShell>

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

    </div>
  );
};

export default TestCaseUnifiedPage;
