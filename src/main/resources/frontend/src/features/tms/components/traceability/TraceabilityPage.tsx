import React, { useState, useEffect, useMemo, useCallback, useRef } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { 
  AlertTriangle,
  Pencil,
  Trash2,
  Plus,
  ArrowLeft,
  Copy,
  Link,
  Sparkles,
  ChevronUp,
  ChevronDown
} from 'lucide-react';
import {
  RequirementDto,
  RequirementLinkDto,
  TraceabilityMatrixDto,
  CoverageStats,
  getProjectRequirements,
  getTraceabilityMatrix,
  getCoverageStats,
  getRequirementLinks,
  approveRequirement,
  rejectRequirement,
  updateRequirement,
  deleteRequirement,
  deleteLink,
  createRequirement,
  matchRequirements,
  cancelMatchTask,
  getMatchTaskStatus,
  generateDraftsFromRequirements
} from '../../api/requirementsApi';
import { RequirementStatusBadge } from './RequirementStatusBadge';
import { LinkEditor } from './LinkEditor';
import { RequirementsTable } from './RequirementsTable';
import { RequirementsGrid } from './RequirementsGrid';
import { RequirementEditor } from './RequirementEditor';
import { AiLinkSuggestionsModal } from './AiLinkSuggestionsModal';
import { getRequirementLinks as getRequirementDocumentLinks } from '../../api/traceabilityApi';
import { GenerationSettingsModal, GenerationSettings } from '../GenerationSettingsModal';
import { ViewModeToggle, SearchInput, FilterButton, BulkActionButton } from '../../../../components/table-toolbar';
import { useTableSelection } from '../../../../components/table';
import { ScrollOverlay } from '../../../../components/scroll/organisms/ScrollOverlay';
import { Content, SectionHeader } from '../../../../components/containers';
import { TraceabilityFilters, TraceabilityFilterPanel } from './TraceabilityFilterPanel';
import styles from './styles/Traceability.module.css';

// Функции для перевода типа и приоритета на русский
const getRequirementTypeLabel = (type: string | undefined): string => {
  switch (type) {
    case 'FUNCTIONAL': return 'Функциональный';
    case 'NON_FUNCTIONAL': return 'Нефункциональный';
    case 'BUSINESS_RULE': return 'Бизнес-правило';
    case 'CONSTRAINT': return 'Ограничение';
    case 'SECURITY': return 'Безопасность';
    case 'PERFORMANCE': return 'Производительность';
    case 'USABILITY': return 'Юзабилити';
    case 'AVAILABILITY': return 'Доступность';
    default: return type || '—';
  }
};

const getRequirementPriorityLabel = (priority: string | undefined): string => {
  switch (priority) {
    case 'CRITICAL': return 'Критический';
    case 'HIGH': return 'Высокий';
    case 'MEDIUM': return 'Средний';
    case 'LOW': return 'Низкий';
    case 'OPTIONAL': return 'Опциональный';
    default: return priority || 'Средний';
  }
};

const getLinkTypeLabel = (linkType: string | undefined): string => {
  switch (linkType) {
    case 'COVERS': return 'Покрывает';
    case 'PARTIALLY_COVERS': return 'Частично покрывает';
    case 'VALIDATES': return 'Проверяет';
    case 'REFERENCES': return 'Связан';
    case 'IMPLEMENTS': return 'Реализует';
    case 'RELATED_TO': return 'Связан';
    default: return linkType || '—';
  }
};

const EMPTY_TRACEABILITY_FILTERS: TraceabilityFilters = {
  status: null,
  type: null,
  priority: null,
  coverage: null,
  links: null,
  sourceType: null,
  createdBy: null,
  createdAt: null,
  updatedAt: null,
  approvedAt: null,
  confidence: null,
};

const DAY_MS = 24 * 60 * 60 * 1000;

const isNonEmptyString = (value: string | undefined | null): value is string => Boolean(value);

const normalizeFilterPercent = (value?: number): number => {
  if (value == null) return 0;
  return value <= 1 ? value * 100 : value;
};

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

const matchesCoverageFilter = (coverage: number, filter: string | null): boolean => {
  switch (filter) {
    case 'none':
      return coverage <= 0;
    case 'under50':
      return coverage > 0 && coverage < 50;
    case '50-79':
      return coverage >= 50 && coverage < 80;
    case '80plus':
      return coverage >= 80;
    case 'full':
      return coverage >= 100;
    default:
      return true;
  }
};

const matchesLinksFilter = (count: number, filter: string | null): boolean => {
  switch (filter) {
    case 'none':
      return count === 0;
    case 'one':
      return count === 1;
    case '2-5':
      return count >= 2 && count <= 5;
    case '6plus':
      return count >= 6;
    default:
      return true;
  }
};

const matchesConfidenceFilter = (confidence: number | undefined, filter: string | null): boolean => {
  if (!filter) return true;
  if (filter === 'notSet') return confidence == null;

  const percent = normalizeFilterPercent(confidence);
  switch (filter) {
    case 'under50':
      return percent > 0 && percent < 50;
    case '50-79':
      return percent >= 50 && percent < 80;
    case '80plus':
      return percent >= 80;
    default:
      return true;
  }
};

type ViewMode = 'list' | 'grid';

interface TraceabilityPageProps {
  projectId: string;
  onShowGraph?: () => void;
}

export const TraceabilityPage: React.FC<TraceabilityPageProps> = ({
  projectId,
  onShowGraph
}) => {
  const queryClient = useQueryClient();
  
  const [viewMode, setViewMode] = useState<ViewMode>(() => {
    const saved = localStorage.getItem('requirementsViewMode');
    return (saved === 'grid' || saved === 'list') ? saved : 'list';
  });

  useEffect(() => {
    localStorage.setItem('requirementsViewMode', viewMode);
  }, [viewMode]);

  const [searchQuery, setSearchQuery] = useState('');
  const [showFilters, setShowFilters] = useState(false);
  const [filters, setFilters] = useState<TraceabilityFilters>(EMPTY_TRACEABILITY_FILTERS);
  const [selectedRequirement, setSelectedRequirement] = useState<RequirementDto | null>(null);
  const [showLinkEditor, setShowLinkEditor] = useState(false);
  const [linkEditorRequirement, setLinkEditorRequirement] = useState<RequirementDto | null>(null);
  const [showRequirementEditor, setShowRequirementEditor] = useState(false);
  const [editingRequirement, setEditingRequirement] = useState<RequirementDto | null>(null);
  const [deletingRequirement, setDeletingRequirement] = useState<RequirementDto | null>(null);
  const [showAiLinkModal, setShowAiLinkModal] = useState(false);
  const [showBulkDeleteConfirm, setShowBulkDeleteConfirm] = useState(false);
  const [isProcessing, setIsProcessing] = useState(false);
  const [showGenerationSettingsModal, setShowGenerationSettingsModal] = useState(false);
  const [isGeneratingDrafts, setIsGeneratingDrafts] = useState(false);
  const [sortedRequirements, setSortedRequirements] = useState<RequirementDto[]>([]);
  const [isAiMatching, setIsAiMatching] = useState(false);
  const [aiMatchingIds, setAiMatchingIds] = useState<Set<string>>(new Set());
  const [currentTaskId, setCurrentTaskId] = useState<string | null>(null);
  const [isRestoringTask, setIsRestoringTask] = useState(true); // Состояние восстановления задачи при загрузке
  const abortControllerRef = useRef<AbortController | null>(null);

  // Ключ для хранения состояния задачи в sessionStorage
  const taskStorageKey = `requirementMatchingTask_${projectId}`;

  // Сохранение состояния задачи в sessionStorage
  const saveTaskToStorage = useCallback((taskId: string, requirementIds: string[]) => {
    try {
      sessionStorage.setItem(taskStorageKey, JSON.stringify({ taskId, requirementIds }));
    } catch (e) {
      console.error('Не удалось сохранить задачу в sessionStorage:', e);
    }
  }, [taskStorageKey]);

  // Загрузка состояния задачи из sessionStorage
  const loadTaskFromStorage = useCallback((): { taskId: string; requirementIds: string[] } | null => {
    try {
      const stored = sessionStorage.getItem(taskStorageKey);
      if (stored) {
        return JSON.parse(stored);
      }
    } catch (e) {
      console.error('Не удалось загрузить задачу из sessionStorage:', e);
    }
    return null;
  }, [taskStorageKey]);

  // Очистка состояния задачи из sessionStorage
  const clearTaskFromStorage = useCallback(() => {
    try {
      sessionStorage.removeItem(taskStorageKey);
    } catch (e) {
      console.error('Не удалось очистить задачу из sessionStorage:', e);
    }
  }, [taskStorageKey]);

  // Восстановление состояния задачи при загрузке страницы
  useEffect(() => {
    const restoreTask = async () => {
      const storedTask = loadTaskFromStorage();
      if (storedTask) {
        try {
          const statusResult = await getMatchTaskStatus(storedTask.taskId);
          if (statusResult.status === 'RUNNING') {
            // Задача всё ещё выполняется - восстанавливаем состояние
            setIsAiMatching(true);
            setAiMatchingIds(new Set(storedTask.requirementIds));
            setCurrentTaskId(storedTask.taskId);
          } else {
            // Задача уже завершена - очищаем хранилище
            clearTaskFromStorage();
          }
        } catch (error) {
          // Если не удалось получить статус, очищаем хранилище
          console.error('Не удалось проверить статус задачи:', error);
          clearTaskFromStorage();
        }
      }
      // В любом случае завершаем восстановление
      setIsRestoringTask(false);
    };

    restoreTask();
  }, [loadTaskFromStorage, clearTaskFromStorage]);

  // ==================== React Query Hooks ====================
  
  // Fetch requirements
  const { 
    data: requirements = [], 
    isLoading: isRequirementsLoading,
    refetch: refetchRequirements
  } = useQuery({
    queryKey: ['projectRequirements', projectId],
    queryFn: () => getProjectRequirements(projectId),
    enabled: !!projectId,
  });

  // Fetch traceability matrix
  const { 
    data: matrix, 
    isLoading: isMatrixLoading,
    refetch: refetchMatrix
  } = useQuery<TraceabilityMatrixDto | null>({
    queryKey: ['traceabilityMatrix', projectId],
    queryFn: () => getTraceabilityMatrix(projectId),
    enabled: !!projectId,
  });

  // Fetch coverage stats
  const { 
    data: stats, 
    isLoading: isStatsLoading,
    refetch: refetchStats
  } = useQuery<CoverageStats | null>({
    queryKey: ['coverageStats', projectId],
    queryFn: () => getCoverageStats(projectId),
    enabled: !!projectId,
  });

  // Fetch links for all requirements
  const { 
    data: linksMap = {}, 
    isLoading: isLinksLoading,
    refetch: refetchLinks
  } = useQuery<Record<string, RequirementLinkDto[]>>({
    queryKey: ['requirementLinks', projectId],
    queryFn: async () => {
      if (!requirements || requirements.length === 0) return {};
      const linksPromises = requirements.map(req => 
        getRequirementLinks(req.id).then(links => ({ id: req.id, links: links || [] }))
      );
      const linksResults = await Promise.all(linksPromises);
      const map: Record<string, RequirementLinkDto[]> = {};
      linksResults.forEach(({ id, links }) => {
        map[id] = links.map(link => {
          const normalizedTitle = link.testCaseTitle || link.testCase?.title;
          return {
            ...link,
            testCaseTitle: normalizedTitle,
            testCase: link.testCase
              ? { ...link.testCase, title: normalizedTitle || link.testCase.title }
              : undefined,
          };
        });
      });
      return map;
    },
    enabled: !!projectId && requirements.length > 0,
  });

  const { data: requirementDocumentLinks = [] } = useQuery({
    queryKey: ['requirementDocumentLinks', selectedRequirement?.id],
    queryFn: () => getRequirementDocumentLinks(selectedRequirement!.id),
    enabled: !!selectedRequirement?.id,
  });

  const loading = isRequirementsLoading || isMatrixLoading || isStatsLoading || isLinksLoading;

  // Refresh all data
  const refreshData = useCallback(() => {
    queryClient.invalidateQueries({ queryKey: ['projectRequirements', projectId] });
    queryClient.invalidateQueries({ queryKey: ['traceabilityMatrix', projectId] });
    queryClient.invalidateQueries({ queryKey: ['coverageStats', projectId] });
    queryClient.invalidateQueries({ queryKey: ['requirementLinks', projectId] });
  }, [queryClient, projectId]);

  const handleApprove = async (id: string) => {
    try {
      await approveRequirement(id);
      refreshData();
    } catch (error) {
      console.error('Не удалось согласовать требование:', error);
    }
  };

  const handleReject = async (id: string) => {
    try {
      await rejectRequirement(id);
      refreshData();
    } catch (error) {
      console.error('Не удалось отклонить требование:', error);
    }
  };

  const handleUpdateRequirementField = useCallback(async (
    requirementId: string,
    field: 'type' | 'priority' | 'status',
    value: string
  ) => {
    try {
      await updateRequirement(requirementId, { [field]: value });
      refreshData();
    } catch (error) {
      console.error('Не удалось обновить поле требования:', error);
      throw error;
    }
  }, [refreshData]);

  const createdByOptions = useMemo(() => (
    Array.from(new Set(requirements.map(requirement => requirement.createdBy).filter(isNonEmptyString)))
      .sort((a, b) => a.localeCompare(b, 'ru'))
  ), [requirements]);

  const hasActiveFilters = Object.values(filters).some(value => value !== null);
  const activeFiltersCount = Object.values(filters).filter(value => value !== null).length;

  const clearFilters = useCallback(() => {
    setFilters(EMPTY_TRACEABILITY_FILTERS);
  }, []);

  const handleFilterChange = useCallback((key: keyof TraceabilityFilters, value: string | null) => {
    setFilters(prev => ({
      ...prev,
      [key]: value,
    }));
  }, []);

  const filteredRequirements = useMemo(() => {
    const query = searchQuery.trim().toLowerCase();

    return requirements.filter(req => {
      const links = linksMap[req.id] || [];
      const linkCoverage = links.length > 0
        ? links.reduce((sum, link) => sum + normalizeFilterPercent(link.confidence), 0) / links.length
        : null;
      const matrixCoverage = normalizeFilterPercent(matrix?.requirements?.find(row => row.id === req.id)?.coverageScore);
      const coverage = linkCoverage ?? matrixCoverage;

      const matchesSearch = !query || [
        req.title,
        req.description,
        req.createdBy,
        req.updatedBy,
        req.approvedBy,
        req.sourceReference,
        req.sourceType,
        getRequirementTypeLabel(req.type),
        getRequirementPriorityLabel(req.priority),
      ].some(value => value?.toLowerCase().includes(query));

      const matchesStatus = !filters.status ||
        req.status === filters.status ||
        (filters.status === 'DRAFT' && (req.status === 'NEW' || req.status === 'REJECTED'));
      const matchesType = !filters.type || req.type === filters.type;
      const matchesPriority = !filters.priority || req.priority === filters.priority;
      const matchesCoverage = matchesCoverageFilter(coverage, filters.coverage);
      const matchesLinks = matchesLinksFilter(links.length, filters.links);
      const matchesSourceType = !filters.sourceType || req.sourceType === filters.sourceType;
      const matchesCreatedBy = !filters.createdBy || req.createdBy === filters.createdBy;
      const matchesCreatedAt = matchesDatePreset(req.createdAt, filters.createdAt);
      const matchesUpdatedAt = matchesDatePreset(req.updatedAt, filters.updatedAt);
      const matchesApprovedAt = filters.approvedAt === 'notApproved'
        ? !req.approvedAt
        : matchesDatePreset(req.approvedAt, filters.approvedAt);
      const matchesConfidence = matchesConfidenceFilter(req.confidence, filters.confidence);

      return matchesSearch &&
        matchesStatus &&
        matchesType &&
        matchesPriority &&
        matchesCoverage &&
        matchesLinks &&
        matchesSourceType &&
        matchesCreatedBy &&
        matchesCreatedAt &&
        matchesUpdatedAt &&
        matchesApprovedAt &&
        matchesConfidence;
    });
  }, [requirements, filters, searchQuery, linksMap, matrix]);

  const getCoverageForRequirement = (reqId: string): number => {
    const row = matrix?.requirements?.find(r => r.id === reqId);
    return row?.coverageScore || 0;
  };

  const normalizePercent = (value?: number): number => {
    if (value == null) return 0;
    return value <= 1 ? value * 100 : value;
  };

  // Coverage scores map
  const coverageScores = useMemo(() => {
    const scores: Record<string, number> = {};
    requirements.forEach(req => {
      const links = linksMap[req.id] || [];
      const linkCoverage = links.length > 0
        ? links.reduce((sum, link) => sum + normalizePercent(link.confidence), 0) / links.length
        : null;
      const matrixCoverage = normalizePercent(getCoverageForRequirement(req.id));
      scores[req.id] = linkCoverage ?? matrixCoverage;
    });
    return scores;
  }, [requirements, matrix, linksMap]);

  // Selection
  const requirementIds = filteredRequirements.map(r => r.id);
  const {
    selectedIds,
    clearSelection,
    isAllSelected,
    isIndeterminate,
    selectAll,
    selectRow,
    setSelectedIds,
  } = useTableSelection(requirementIds);

  // ID требований с открытой панелью деталей (для выделения)
  const detailingIds = useMemo(() => {
    const ids = new Set<string>();
    if (selectedRequirement) {
      ids.add(selectedRequirement.id);
    }
    return ids;
  }, [selectedRequirement]);

  // ID требований в процессе ИИ-поиска (для пульсации)
  const processingIds = useMemo(() => {
    return new Set(aiMatchingIds);
  }, [aiMatchingIds]);

  // Навигация между требованиями (использует отсортированный список из таблицы)
  const navigationInfo = useMemo(() => {
    // В режиме таблицы используем sortedRequirements, в режиме grid - filteredRequirements
    const navList = viewMode === 'list' && sortedRequirements.length > 0 ? sortedRequirements : filteredRequirements;
    
    if (!selectedRequirement || navList.length === 0) {
      return { currentIndex: -1, totalCount: 0, hasPrev: false, hasNext: false };
    }
    const currentIndex = navList.findIndex(r => r.id === selectedRequirement.id);
    return {
      currentIndex,
      totalCount: navList.length,
      hasPrev: currentIndex > 0,
      hasNext: currentIndex < navList.length - 1,
    };
  }, [selectedRequirement, filteredRequirements, sortedRequirements, viewMode]);

  const handlePrevRequirement = useCallback(() => {
    const navList = viewMode === 'list' && sortedRequirements.length > 0 ? sortedRequirements : filteredRequirements;
    if (navigationInfo.hasPrev) {
      setSelectedRequirement(navList[navigationInfo.currentIndex - 1]);
    }
  }, [navigationInfo, filteredRequirements, sortedRequirements, viewMode]);

  const handleNextRequirement = useCallback(() => {
    const navList = viewMode === 'list' && sortedRequirements.length > 0 ? sortedRequirements : filteredRequirements;
    if (navigationInfo.hasNext) {
      setSelectedRequirement(navList[navigationInfo.currentIndex + 1]);
    }
  }, [navigationInfo, filteredRequirements, sortedRequirements, viewMode]);

  // Обработка клавиатурной навигации (стрелки вверх/вниз)
  useEffect(() => {
    if (!selectedRequirement || viewMode !== 'list') return;

    const handleKeyDown = (e: KeyboardEvent) => {
      // Игнорируем если фокус в поле ввода
      if (e.target instanceof HTMLInputElement || e.target instanceof HTMLTextAreaElement || e.target instanceof HTMLSelectElement) {
        return;
      }

      if (e.key === 'ArrowUp') {
        e.preventDefault();
        handlePrevRequirement();
      } else if (e.key === 'ArrowDown') {
        e.preventDefault();
        handleNextRequirement();
      }
    };

    window.addEventListener('keydown', handleKeyDown);
    return () => window.removeEventListener('keydown', handleKeyDown);
  }, [selectedRequirement, viewMode, handlePrevRequirement, handleNextRequirement]);

  const handleEditRequirement = useCallback((req: RequirementDto) => {
    setSelectedRequirement(req);
  }, []);

  // Открыть редактор связей
  const handleOpenLinkEditor = useCallback((req: RequirementDto) => {
    setLinkEditorRequirement(req);
    setShowLinkEditor(true);
  }, []);

  // Открыть редактор требования
  const handleOpenRequirementEditor = useCallback((req: RequirementDto) => {
    setEditingRequirement(req);
    setShowRequirementEditor(true);
  }, []);

  // Закрыть редактор требования
  const handleCloseRequirementEditor = useCallback(() => {
    setShowRequirementEditor(false);
    setEditingRequirement(null);
  }, []);

  // Удалить требование (показать подтверждение)
  const handleDeleteRequirement = useCallback((req: RequirementDto) => {
    setDeletingRequirement(req);
  }, []);

  // Подтвердить удаление требования
  const confirmDeleteRequirement = useCallback(async () => {
    if (!deletingRequirement) return;
    
    setIsProcessing(true);
    try {
      await deleteRequirement(deletingRequirement.id);
      setSelectedRequirement(null);
      setDeletingRequirement(null);
      refreshData();
    } catch (error) {
      console.error('Не удалось удалить требование:', error);
    } finally {
      setIsProcessing(false);
    }
  }, [deletingRequirement, refreshData]);

  // Клонировать одно требование
  const handleCloneRequirement = useCallback(async (req: RequirementDto) => {
    setIsProcessing(true);
    try {
      await createRequirement({
        projectId: req.projectId,
        title: `${req.title} (копия)`,
        description: req.description,
        type: req.type,
        priority: req.priority,
        status: 'DRAFT',
        sourceType: 'MANUAL',
        metadata: req.metadata,
      });
      
      refreshData();
    } catch (error) {
      console.error('Не удалось клонировать требование:', error);
    } finally {
      setIsProcessing(false);
    }
  }, [refreshData]);

  // Клонировать выбранные требования
  const handleCloneSelected = useCallback(async () => {
    if (selectedIds.size === 0) return;
    
    setIsProcessing(true);
    try {
      const selectedReqs = requirements.filter(req => selectedIds.has(req.id));
      
      for (const req of selectedReqs) {
        await createRequirement({
          projectId: req.projectId,
          title: `${req.title} (копия)`,
          description: req.description,
          type: req.type,
          priority: req.priority,
          status: 'DRAFT',
          sourceType: 'MANUAL',
          metadata: req.metadata,
        });
      }
      
      clearSelection();
      refreshData();
    } catch (error) {
      console.error('Не удалось клонировать требования:', error);
    } finally {
      setIsProcessing(false);
    }
  }, [selectedIds, requirements, clearSelection, refreshData]);

  // Массовое удаление выбранных требований
  const handleBulkDelete = useCallback(async () => {
    if (selectedIds.size === 0) return;
    
    setIsProcessing(true);
    try {
      await Promise.all(
        Array.from(selectedIds).map(id => deleteRequirement(id))
      );
      
      clearSelection();
      setShowBulkDeleteConfirm(false);
      refreshData();
    } catch (error) {
      console.error('Не удалось удалить требования:', error);
    } finally {
      setIsProcessing(false);
    }
  }, [selectedIds, clearSelection, refreshData]);

  const handleOpenGenerationSettings = useCallback(() => {
    if (selectedIds.size === 0 || isGeneratingDrafts) {
      return;
    }
    setShowGenerationSettingsModal(true);
  }, [selectedIds.size, isGeneratingDrafts]);

  const handleGenerateDraftsFromRequirements = useCallback(async (settings: GenerationSettings) => {
    if (selectedIds.size === 0 || isGeneratingDrafts) {
      return;
    }
    setIsGeneratingDrafts(true);
    try {
      await generateDraftsFromRequirements({
        projectId,
        requirementIds: Array.from(selectedIds),
        testTypes: settings.testTypes,
        count: settings.count,
        priority: settings.priority,
      });
      clearSelection();
      refreshData();
      queryClient.invalidateQueries({ queryKey: ['testCases', projectId] });
      queryClient.invalidateQueries({ queryKey: ['testCaseProjects'] });
    } catch (error) {
      console.error('Не удалось сгенерировать черновики из требований:', error);
    } finally {
      setIsGeneratingDrafts(false);
      setShowGenerationSettingsModal(false);
    }
  }, [selectedIds, isGeneratingDrafts, projectId, clearSelection, refreshData, queryClient]);

  // ИИ-поиск тестов для выбранных требований
  const handleAiFindTests = useCallback(async () => {
    // Если уже выполняется - отменяем
    if (isAiMatching) {
      // Сначала вызываем API отмены на бэкенде
      if (currentTaskId) {
        try {
          await cancelMatchTask(currentTaskId);
        } catch (error) {
          console.error('Не удалось отменить задачу:', error);
        }
      }
      // Затем прерываем HTTP-соединение
      if (abortControllerRef.current) {
        abortControllerRef.current.abort();
      }
      setIsAiMatching(false);
      setAiMatchingIds(new Set());
      setCurrentTaskId(null);
      abortControllerRef.current = null;
      // Очищаем состояние из sessionStorage
      clearTaskFromStorage();
      return;
    }
    
    if (selectedIds.size === 0) return;
    
    // Создаём новый AbortController для возможности отмены
    abortControllerRef.current = new AbortController();
    
    setIsAiMatching(true);
    
    // Добавляем выбранные ID в aiMatchingIds для подсветки
    const selectedIdSet = new Set(selectedIds);
    setAiMatchingIds(selectedIdSet);
    
    try {
      const result = await matchRequirements({
        projectId,
        requirementIds: Array.from(selectedIds),
      }, abortControllerRef.current.signal);
      
      // Сохраняем taskId из ответа для возможности отмены
      if (result.details && typeof result.details === 'object' && 'taskId' in result.details) {
        const taskId = result.details.taskId as string;
        setCurrentTaskId(taskId);
        // Сохраняем состояние в sessionStorage для восстановления после обновления страницы
        saveTaskToStorage(taskId, Array.from(selectedIds));
      }
      
      // Обновляем данные
      refreshData();
    } catch (error) {
      // Игнорируем ошибки отмены
      if (error instanceof Error && error.name === 'AbortError') {
        return;
      }
      console.error('Не удалось найти тесты:', error);
    } finally {
      setIsAiMatching(false);
      setAiMatchingIds(new Set());
      abortControllerRef.current = null;
      // Очищаем состояние из sessionStorage при завершении
      clearTaskFromStorage();
    }
  }, [selectedIds, projectId, refreshData, isAiMatching, currentTaskId, saveTaskToStorage, clearTaskFromStorage]);

  const handleLinksUpdated = () => {
    refreshData();
    setShowLinkEditor(false);
    setLinkEditorRequirement(null);
  };

  // Обработка Escape для закрытия модальных окон
  useEffect(() => {
    const handleKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        // Закрываем модальные окна в порядке приоритета
        if (showGenerationSettingsModal) {
          setShowGenerationSettingsModal(false);
        } else if (showBulkDeleteConfirm) {
          setShowBulkDeleteConfirm(false);
        } else if (deletingRequirement) {
          setDeletingRequirement(null);
        } else if (showAiLinkModal) {
          setShowAiLinkModal(false);
        } else if (showRequirementEditor) {
          handleCloseRequirementEditor();
        } else if (showLinkEditor) {
          setShowLinkEditor(false);
          setLinkEditorRequirement(null);
        } else if (selectedRequirement) {
          setSelectedRequirement(null);
        }
      }
    };

    window.addEventListener('keydown', handleKeyDown);
    return () => window.removeEventListener('keydown', handleKeyDown);
  }, [showGenerationSettingsModal, showBulkDeleteConfirm, deletingRequirement, showAiLinkModal, showRequirementEditor, showLinkEditor, selectedRequirement, handleCloseRequirementEditor]);

  // ==================== Render Detail Panel ====================
  
  const renderDetailPanel = () => {
    if (!selectedRequirement) return null;

    const links = linksMap[selectedRequirement.id] || [];
    const coveragePercent = coverageScores[selectedRequirement.id] || 0;

    return (
      <div className={styles.detailPanel}>
        <div className={styles.detailPanelHeader}>
          <button
            className={`${styles.button} ${styles.buttonSecondary}`}
            onClick={() => setSelectedRequirement(null)}
          >
            <ArrowLeft size={14} />
            Назад
          </button>
          
          {navigationInfo.totalCount > 0 && (
            <div className={styles.navigationControls}>
              <span className={styles.navigationCounter}>
                {navigationInfo.currentIndex + 1}/{navigationInfo.totalCount}
              </span>
              <div className={styles.navigationButtons}>
                <button
                  className={`${styles.button} ${styles.buttonSecondary} ${styles.buttonIcon}`}
                  onClick={handlePrevRequirement}
                  disabled={!navigationInfo.hasPrev}
                  title={navigationInfo.hasPrev ? 'Предыдущее требование' : 'Нет предыдущего требования'}
                >
                  <ChevronUp size={16} />
                </button>
                <button
                  className={`${styles.button} ${styles.buttonSecondary} ${styles.buttonIcon}`}
                  onClick={handleNextRequirement}
                  disabled={!navigationInfo.hasNext}
                  title={navigationInfo.hasNext ? 'Следующее требование' : 'Нет следующего требования'}
                >
                  <ChevronDown size={16} />
                </button>
              </div>
            </div>
          )}
          <div className={styles.detailPanelHeaderRight}>
            <button
              className={`${styles.button} ${styles.buttonSecondary} ${styles.buttonIcon}`}
              onClick={() => setShowAiLinkModal(true)}
              title="Найти тест-кейсы"
            >
              <Sparkles size={14} />
            </button>
            <button
              className={`${styles.button} ${styles.buttonDanger} ${styles.buttonIcon}`}
              onClick={() => setDeletingRequirement(selectedRequirement)}
              title="Удалить требование"
            >
              <Trash2 size={14} />
            </button>
          </div>
        </div>

        <div className={styles.detailHeader}>
          <h2 className={styles.detailTitle}>{selectedRequirement.title}</h2>
          <div className={styles.detailMeta}>
            <RequirementStatusBadge status={selectedRequirement.status} />
            <span style={{ color: '#6b7280' }}>|</span>
            <span>{getRequirementTypeLabel(selectedRequirement.type)}</span>
            <span style={{ color: '#6b7280' }}>|</span>
            <span>{getRequirementPriorityLabel(selectedRequirement.priority)}</span>
            <span style={{ color: '#6b7280' }}>|</span>
            <span className={styles.detailMetaCoverage}>{Math.round(coveragePercent)}%</span>
          </div>
        </div>

        {selectedRequirement.description && (
          <div className={styles.detailSection}>
            <SectionHeader
              title="Описание"
              variant="default"
              spacing="compact"
              actions={(
                <button
                  className={`${styles.button} ${styles.buttonSecondary}`}
                  onClick={() => handleOpenRequirementEditor(selectedRequirement)}
                >
                  <Pencil size={14} />
                  Редактировать
                </button>
              )}
            />
            <p style={{ color: '#374151', lineHeight: 1.6 }}>
              {selectedRequirement.description}
            </p>
          </div>
        )}

        <div className={styles.detailSection}>
          <SectionHeader 
            title={`Связанные тест-кейсы (${links.length})`} 
            variant="default" 
            spacing="compact"
            actions={(
              <button
                className={`${styles.button} ${styles.buttonSecondary}`}
                onClick={() => handleOpenLinkEditor(selectedRequirement)}
              >
                <Plus size={14} />
                Добавить связь
              </button>
            )}
          />
          {links.map(link => (
            <div key={link.id} className={styles.linkedTestCard}>
              <div className={styles.linkedTestHeader}>
                <a
                  className={styles.linkedTestTitleLink}
                  href={`/tms/${link.testCaseId}/edit?tab=details`}
                  title={link.testCaseTitle || link.testCase?.title || 'Без названия тест-кейса'}
                >
                  {link.testCaseTitle || link.testCase?.title || 'Без названия тест-кейса'}
                </a>
                <span style={{ 
                  fontSize: '11px', 
                  padding: '2px 6px', 
                  background: link.linkedBy === 'AI' ? '#ede9fe' : '#dbeafe',
                  borderRadius: '4px',
                  color: link.linkedBy === 'AI' ? '#7c3aed' : '#2563eb'
                }}>
                  {link.linkedBy === 'AI' ? 'ИИ' : 'Ручная'}
                </span>
                <button
                  className={`${styles.button} ${styles.buttonDanger} ${styles.buttonIcon}`}
                  title="Удалить связь"
                  aria-label="Удалить связь"
                  onClick={async () => {
                    try {
                      await deleteLink(link.id);
                      refreshData();
                    } catch (error) {
                      console.error('Не удалось удалить связь:', error);
                    }
                  }}
                >
                  <Trash2 size={12} />
                </button>
              </div>
              <div className={styles.linkedTestMeta}>
                <span>Тип: {getLinkTypeLabel(link.linkType)}</span>
                <span>Уверенность: {Math.round(normalizePercent(link.confidence))}%</span>
              </div>
            </div>
          ))}

          {links.length === 0 && (
            <div style={{ 
              padding: '24px', 
              textAlign: 'center', 
              background: '#fef2f2', 
              borderRadius: '8px',
              color: '#dc2626'
            }}>
              <AlertTriangle size={24} style={{ marginBottom: '8px' }} />
              <div>Нет связанных тест-кейсов</div>
            </div>
          )}

        </div>

        <div className={styles.detailSection}>
          <SectionHeader
            title={`Связанные документы (${requirementDocumentLinks.length})`}
            variant="default"
            spacing="compact"
          />
          {requirementDocumentLinks.length === 0 && (
            <div style={{ color: '#6b7280', fontSize: '14px' }}>
              Документы не привязаны
            </div>
          )}
          {requirementDocumentLinks.map(link => (
            <div key={link.id} className={styles.linkedTestCard}>
              <div className={styles.linkedTestHeader}>
                <span className={styles.linkedTestTitle}>
                  {link.document?.title || `DOC-${link.targetEntityId.slice(0, 8)}`}
                </span>
              </div>
              <div className={styles.linkedTestMeta}>
                <span>Тип: {link.linkType}</span>
                <span>Источник: {link.document?.sourceSystem || 'N/A'}</span>
              </div>
            </div>
          ))}
        </div>

      </div>
    );
  };

  // ==================== Main Render ====================

  if (loading) {
    return (
      <div className={styles.loading}>
        <div className={styles.spinner} />
        <span style={{ marginLeft: '12px' }}>Загрузка матрицы трассировки...</span>
      </div>
    );
  }

  // Проверяем, есть ли требования вообще (до фильтрации)
  const hasRequirements = requirements.length > 0;
  const showEmptyState = filteredRequirements.length === 0 && !loading;

  return (
    <div className={styles.traceabilityPage}>
      <div className={styles.mainContent}>
        <Content>
          {/* Toolbar - скрываем при отсутствии требований */}
          {hasRequirements && (
            <div className={styles.toolbar}>
              <div className={styles.toolbarLeft}>
                <BulkActionButton
                  icon={<Copy size={18} />}
                  selectedCount={selectedIds.size}
                  tooltipWithSelection="Клонировать {count} требований"
                  tooltipWithoutSelection="Выберите требования для клонирования"
                  onClick={handleCloneSelected}
                  disabled={isProcessing}
                />
                <BulkActionButton
                  icon={<Trash2 size={18} />}
                  selectedCount={selectedIds.size}
                  tooltipWithSelection="Удалить {count} требований"
                  tooltipWithoutSelection="Выберите требования для удаления"
                  variant="danger"
                  onClick={() => setShowBulkDeleteConfirm(true)}
                  disabled={isProcessing}
                />
                <BulkActionButton
                  icon={<Link size={18} />}
                  selectedCount={isAiMatching ? aiMatchingIds.size || 1 : selectedIds.size}
                  tooltipWithSelection={isAiMatching ? "Остановить поиск" : "Найти тесты для {count} требований"}
                  tooltipWithoutSelection="Выберите требования для поиска тестов"
                  variant="ai"
                  loading={isAiMatching || isRestoringTask}
                  forceActive={isAiMatching}
                  onClick={handleAiFindTests}
                  disabled={isRestoringTask}
                />
                <BulkActionButton
                  icon={<Sparkles size={18} />}
                  selectedCount={selectedIds.size}
                  tooltipWithSelection="Сгенерировать черновики для {count} требований"
                  tooltipWithoutSelection="Выберите требования для генерации черновиков"
                  variant="ai"
                  loading={isGeneratingDrafts}
                  onClick={handleOpenGenerationSettings}
                  disabled={isGeneratingDrafts}
                />
              </div>
              <div className={styles.toolbarRight}>
                <SearchInput
                  placeholder="Поиск требований..."
                  value={searchQuery}
                  onChange={(e) => setSearchQuery(e.target.value)}
                />
                <FilterButton
                  tooltip={activeFiltersCount > 0 ? `Фильтры: ${activeFiltersCount}` : 'Фильтры'}
                  active={showFilters || hasActiveFilters}
                  count={activeFiltersCount}
                  onClick={() => setShowFilters(prev => !prev)}
                  onClearFilters={clearFilters}
                />
                <ViewModeToggle value={viewMode} onChange={setViewMode} />
              </div>
            </div>
          )}

          {hasRequirements && showFilters && (
            <TraceabilityFilterPanel
              filters={filters}
              createdByOptions={createdByOptions}
              onFilterChange={handleFilterChange}
            />
          )}

          {/* Content - скрываем при отсутствии требований */}
          {!showEmptyState && (
            viewMode === 'grid' ? (
              <ScrollOverlay className={styles.gridWrapper}>
                <RequirementsGrid
                  requirements={filteredRequirements}
                  linksMap={linksMap}
                  coverageScores={coverageScores}
                  selectedIds={selectedIds}
                  onSelectRow={selectRow}
                  onEdit={handleEditRequirement}
                  onApprove={handleApprove}
                  onReject={handleReject}
                  onUpdateField={handleUpdateRequirementField}
                />
              </ScrollOverlay>
            ) : (
              <div 
                className={styles.tableWrapper}
                tabIndex={0}
                ref={(el) => {
                  // Автофокус при выборе требования
                  if (selectedRequirement && el && viewMode === 'list') {
                    el.focus();
                  }
                }}
              >
                <RequirementsTable
                  requirements={filteredRequirements}
                  linksMap={linksMap}
                  coverageScores={coverageScores}
                  selectedIds={selectedIds}
                  onSelectRow={selectRow}
                  onSelectAll={selectAll}
                  onSelectIds={setSelectedIds}
                  isAllSelected={isAllSelected}
                  isIndeterminate={isIndeterminate}
                  onEdit={handleEditRequirement}
                  onApprove={handleApprove}
                  onReject={handleReject}
                  onClone={handleCloneRequirement}
                  onDelete={handleDeleteRequirement}
                  onBulkClone={handleCloneSelected}
                  onBulkDelete={() => setShowBulkDeleteConfirm(true)}
                  onUpdateField={handleUpdateRequirementField}
                  detailingIds={detailingIds}
                  processingIds={processingIds}
                  onSortedRequirementsChange={setSortedRequirements}
                />
              </div>
            )
          )}

          {showEmptyState && (
            <div className={styles.emptyState}>
              <div className={styles.emptyIcon}>📋</div>
              <div className={styles.emptyTitle}>Требования не найдены</div>
              <div className={styles.emptyDescription}>
                Измените фильтры или импортируйте требования из документов
              </div>
            </div>
          )}
        </Content>

        {/* Detail Panel */}
        {selectedRequirement && renderDetailPanel()}
      </div>

      {/* Link Editor Modal */}
      {showLinkEditor && linkEditorRequirement && (
        <LinkEditor
          isOpen={showLinkEditor}
          onClose={() => {
            setShowLinkEditor(false);
            setLinkEditorRequirement(null);
          }}
          projectId={projectId}
          requirementId={linkEditorRequirement.id}
          requirementTitle={linkEditorRequirement.title}
          onLinkCreated={handleLinksUpdated}
          onLinkDeleted={handleLinksUpdated}
        />
      )}

      {/* Requirement Editor Modal */}
      <RequirementEditor
        isOpen={showRequirementEditor}
        onClose={handleCloseRequirementEditor}
        projectId={projectId}
        onRequirementCreated={() => {
          refreshData();
          handleCloseRequirementEditor();
        }}
        requirement={editingRequirement}
      />

      {/* Модальное окно ИИ-подбора связей */}
      {selectedRequirement && (
        <AiLinkSuggestionsModal
          isOpen={showAiLinkModal}
          onClose={() => setShowAiLinkModal(false)}
          requirementId={selectedRequirement.id}
          requirementTitle={selectedRequirement.title}
          projectId={projectId}
          existingLinks={linksMap[selectedRequirement.id] || []}
          onLinksUpdated={refreshData}
        />
      )}

      {/* Bulk Delete Confirmation Modal */}
      {showBulkDeleteConfirm && (
        <div className={styles.modalOverlay}>
          <div className={styles.modal}>
            <h3>Удалить выбранные требования?</h3>
            <p style={{ color: '#6b7280', margin: '16px 0' }}>
              Вы уверены, что хотите удалить {selectedIds.size} требований?
              Это действие нельзя отменить.
            </p>
            <div style={{ display: 'flex', gap: '8px', justifyContent: 'flex-end' }}>
              <button 
                className={`${styles.button} ${styles.buttonSecondary}`}
                onClick={() => setShowBulkDeleteConfirm(false)}
                disabled={isProcessing}
              >
                Отмена
              </button>
              <button 
                className={`${styles.button} ${styles.buttonDanger}`}
                onClick={handleBulkDelete}
                disabled={isProcessing}
                autoFocus
              >
                {isProcessing ? 'Удаление...' : 'Удалить'}
              </button>
            </div>
          </div>
        </div>
      )}

      {/* Single Delete Confirmation Modal */}
      {deletingRequirement && (
        <div className={styles.modalOverlay}>
          <div className={styles.modal}>
            <h3>Удалить требование?</h3>
            <p style={{ color: '#6b7280', margin: '16px 0' }}>
              Вы уверены, что хотите удалить требование "{deletingRequirement.title}"?
              Это действие нельзя отменить.
            </p>
            <div style={{ display: 'flex', gap: '8px', justifyContent: 'flex-end' }}>
              <button 
                className={`${styles.button} ${styles.buttonSecondary}`}
                onClick={() => setDeletingRequirement(null)}
                disabled={isProcessing}
              >
                Отмена
              </button>
              <button 
                className={`${styles.button} ${styles.buttonDanger}`}
                onClick={confirmDeleteRequirement}
                disabled={isProcessing}
                autoFocus
              >
                {isProcessing ? 'Удаление...' : 'Удалить'}
              </button>
            </div>
          </div>
        </div>
      )}

      <GenerationSettingsModal
        isOpen={showGenerationSettingsModal}
        onClose={() => setShowGenerationSettingsModal(false)}
        onGenerate={handleGenerateDraftsFromRequirements}
        sourceTitle={`Выбрано требований: ${selectedIds.size}`}
        isGenerating={isGeneratingDrafts}
      />

    </div>
  );
};
