import React, { useState, useMemo, useEffect, useCallback, useRef } from 'react';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import { Plus, Wand2, GitCompare, Merge, Link } from 'lucide-react';
import * as api from '../api/testCaseApi';
import toast from 'react-hot-toast';
import { TestCase } from '../types';
import { useRouter } from '../../../hooks/useRouter';
import { confirmAction } from '@/components/confirmation/confirmAction';
import { TEST_CASE_DEFAULT_COLUMNS, TestCasesTableNew } from './TestCasesTable';
import { TestCasesGrid } from './TestCasesGrid';
import {
    TableColumnSettings,
    TablePagination,
    useTableSelection,
    useTableSettings,
} from '../../../components/table';
import { useTestCasesStore } from '../useTestCasesStore';
import { useEnrichmentProgress, EnrichmentProgressEvent } from '../hooks/useEnrichmentProgress';
import { useGenerationHistory } from '../hooks/useGenerationHistory';
import { EnrichmentStatus } from '../../../components/table/molecules/MiniProgress';
import { DuplicateScanPanel } from './DuplicateScanPanel';
import MergePreviewModal from './MergePreviewModal';
import {
    DataTableToolbar,
    TableToolbarButton,
    ViewModeToggle,
    SearchInput,
    FilterButton,
} from '../../../components/table-toolbar';
import { Content } from '../../../components/containers';
import { TestCasesFilterPanel, TestCasesFilters } from './TestCasesFilterPanel';
import styles from './ProjectTestCasesContent.module.css';

interface TestCaseEnrichmentState {
  status: EnrichmentStatus;
  progress: number;
  message: string;
  testCaseTitle: string;
  startedAt: number | null;
  estimatedDuration: number | null;
  remainingTime: number | null;
  indeterminate: boolean;
  noTransition: boolean;
  generationDurationMs: number | null;
  isPersisted: boolean;
  sessionId: string | null;
}

interface TestCasesListProps {
  projectId: string;
  onCreateTestCase?: () => void;
}

const EMPTY_FILTERS: TestCasesFilters = {
    type: null,
    priority: null,
    status: null,
    createdBy: null,
    updatedBy: null,
    createdAt: null,
    updatedAt: null,
    steps: null,
    progress: null,
    tokens: null,
    generationDuration: null,
};

const DAY_MS = 24 * 60 * 60 * 1000;
const DEFAULT_PAGE_SIZE = 50;
const PAGE_SIZE_OPTIONS = [DEFAULT_PAGE_SIZE, 100, 200];
const PAGE_SIZE_STORAGE_KEY = 'testCasesPageSize';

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

const matchesStepsFilter = (stepsCount: number, filter: string | null): boolean => {
    switch (filter) {
        case 'none':
            return stepsCount === 0;
        case 'has':
            return stepsCount > 0;
        case '1-3':
            return stepsCount >= 1 && stepsCount <= 3;
        case '4plus':
            return stepsCount >= 4;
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

const isNonEmptyString = (value: string | undefined | null): value is string => Boolean(value);

export const TestCasesList: React.FC<TestCasesListProps> = ({
    projectId,
    onCreateTestCase
}) => {
    const { navigate } = useRouter();
    const queryClient = useQueryClient();
    const [viewMode, setViewMode] = useState<'list' | 'grid'>(() => {
        const saved = localStorage.getItem('testCasesViewMode');
        return (saved === 'grid' || saved === 'list') ? saved : 'list';
    });
    const [isCompactViewport, setIsCompactViewport] = useState(() => (
        typeof window !== 'undefined' && window.matchMedia('(max-width: 768px)').matches
    ));

    useEffect(() => {
        localStorage.setItem('testCasesViewMode', viewMode);
    }, [viewMode]);

    useEffect(() => {
        if (typeof window === 'undefined') {
            return undefined;
        }

        const mediaQuery = window.matchMedia('(max-width: 768px)');
        const updateViewportMode = () => setIsCompactViewport(mediaQuery.matches);

        updateViewportMode();
        if (typeof mediaQuery.addEventListener === 'function') {
            mediaQuery.addEventListener('change', updateViewportMode);
            return () => mediaQuery.removeEventListener('change', updateViewportMode);
        }

        mediaQuery.addListener(updateViewportMode);
        return () => mediaQuery.removeListener(updateViewportMode);
    }, []);

    const effectiveViewMode = isCompactViewport ? 'grid' : viewMode;
    const {
        columns: tableColumns,
        isLoaded: areColumnSettingsLoaded,
        toggleColumnVisibility,
        moveColumn,
        resetSettings,
    } = useTableSettings<TestCase>('testcases-table', TEST_CASE_DEFAULT_COLUMNS);
    const configurableColumns = useMemo(
        () => tableColumns.filter(column => column.key !== 'checkbox' && column.key !== 'actions'),
        [tableColumns],
    );
    const visibleConfigurableColumnsCount = useMemo(
        () => configurableColumns.filter(column => column.visible).length,
        [configurableColumns],
    );

    const [searchQuery, setSearchQuery] = useState('');
    const [showFilters, setShowFilters] = useState(false);

    const [filters, setFilters] = useState<TestCasesFilters>(EMPTY_FILTERS);
    const [currentPage, setCurrentPage] = useState(1);
    const [pageSize, setPageSize] = useState(() => {
        const savedPageSize = Number(localStorage.getItem(PAGE_SIZE_STORAGE_KEY));
        return PAGE_SIZE_OPTIONS.includes(savedPageSize) ? savedPageSize : DEFAULT_PAGE_SIZE;
    });

    useEffect(() => {
        localStorage.setItem(PAGE_SIZE_STORAGE_KEY, String(pageSize));
    }, [pageSize]);

    const hasActiveFilters = Object.values(filters).some(Boolean);
    const activeFiltersCount = Object.values(filters).filter(Boolean).length;

    const clearFilters = useCallback(() => {
        setFilters(EMPTY_FILTERS);
    }, []);

    const handleFilterChange = useCallback((key: keyof TestCasesFilters, value: string | null) => {
        setFilters(prev => ({
            ...prev,
            [key]: value,
        }));
    }, []);

    const sortField = useTestCasesStore((state) => state.sortField);
    const sortDesc = useTestCasesStore((state) => state.sortDesc);
    const [detailingIds, setDetailingIds] = useState<Set<string>>(new Set());

    // Duplicate scan state
    const [showDuplicateScan, setShowDuplicateScan] = useState(false);
    const [isDuplicateScanning, setIsDuplicateScanning] = useState(false);
    
    // Merge state
    const [showMergeModal, setShowMergeModal] = useState(false);
    const [isMergeLoading, setIsMergeLoading] = useState(false);

    const activeSessionIdRef = useRef<string | null>(null);
    const [enrichmentStates, setEnrichmentStates] = useState<Map<string, TestCaseEnrichmentState>>(new Map());
    const initializedTestCasesRef = useRef<Set<string>>(new Set());

    useEffect(() => {
        initializedTestCasesRef.current = new Set();
        setEnrichmentStates(new Map());
    }, [projectId]);

    const { saveRecord, estimateDuration } = useGenerationHistory(projectId);
    const remainingTimeUpdateRef = useRef<NodeJS.Timeout | null>(null);

    useEffect(() => {
        setDetailingIds(prev => {
            const newSet = new Set<string>();
            enrichmentStates.forEach((state, testCaseId) => {
                if (state.status === 'processing' || state.status === 'queued') {
                    newSet.add(testCaseId);
                }
            });
            return newSet;
        });
    }, [enrichmentStates]);

    const includeArchived = filters.status === 'ARCHIVED';
    const { data: testCases = [], isLoading: isTestCasesLoading } = useQuery({
        queryKey: ['testCases', projectId, { includeArchived }],
        queryFn: () => api.getTestCasesByProject(projectId, 0, 20, includeArchived),
        enabled: !!projectId,
    });

    const createdByOptions = useMemo(() => (
        Array.from(new Set(testCases.map(tc => tc.createdBy).filter(isNonEmptyString)))
            .sort((a, b) => a.localeCompare(b, 'ru'))
    ), [testCases]);

    const updatedByOptions = useMemo(() => (
        Array.from(new Set(testCases.map(tc => tc.updatedBy || tc.createdBy).filter(isNonEmptyString)))
            .sort((a, b) => a.localeCompare(b, 'ru'))
    ), [testCases]);

    useEffect(() => {
        if (!testCases.length) return;
        testCases.forEach(tc => {
            initializedTestCasesRef.current.add(tc.id);
        });
    }, [testCases]);

    useEffect(() => {
        const updateRemainingTime = () => {
            setEnrichmentStates(prev => {
                const now = Date.now();
                let hasUpdates = false;
                const newMap = new Map(prev);
                newMap.forEach((state, testCaseId) => {
                    if (state.status === 'processing' && state.startedAt && state.estimatedDuration && !state.indeterminate) {
                        const elapsed = now - state.startedAt;
                        const remaining = Math.max(0, state.estimatedDuration - elapsed);
                        if (Math.abs((state.remainingTime || 0) - remaining) > 500) {
                            hasUpdates = true;
                            newMap.set(testCaseId, { ...state, remainingTime: remaining });
                        }
                    }
                });
                return hasUpdates ? newMap : prev;
            });
        };

        remainingTimeUpdateRef.current = setInterval(updateRemainingTime, 1000);
        return () => {
            if (remainingTimeUpdateRef.current) {
                clearInterval(remainingTimeUpdateRef.current);
            }
        };
    }, []);

    const handleEnrichmentEvent = useCallback((event: EnrichmentProgressEvent) => {
        if (event.status === 'STARTED' && event.sessionId) {
            activeSessionIdRef.current = event.sessionId;
        }

        setEnrichmentStates(prev => {
            const newMap = new Map(prev);
            if (event.testCaseId) {
                const existingState = newMap.get(event.testCaseId);
                if (activeSessionIdRef.current && event.sessionId && event.sessionId !== activeSessionIdRef.current) {
                    return prev;
                }
                if (existingState?.isPersisted) {
                    if (event.status === 'PROCESSING') {
                        return prev;
                    }
                }

                const now = Date.now();
                const estimate = estimateDuration();
                let testCaseProgress: number;
                let testCaseStatus: EnrichmentStatus;
                let startedAt: number | null = null;
                let estimatedDuration: number | null = null;
                let remainingTime: number | null = null;
                let indeterminate = false;

                if (event.status === 'STARTED') {
                    testCaseStatus = 'queued';
                    testCaseProgress = 0;
                } else if (event.status === 'PROCESSING') {
                    testCaseStatus = 'processing';
                    if (typeof event.testCaseProgress === 'number' && event.testCaseProgress !== null) {
                        testCaseProgress = event.testCaseProgress;
                        indeterminate = false;
                    } else {
                        testCaseProgress = existingState?.progress || 0;
                        indeterminate = true;
                    }
                    startedAt = existingState?.startedAt ?? now;
                    if (estimate.estimatedDuration > 1000) {
                        estimatedDuration = estimate.estimatedDuration;
                        remainingTime = estimate.estimatedDuration;
                    }
                } else if (event.status === 'COMPLETED') {
                    testCaseStatus = 'completed';
                    testCaseProgress = 100;
                    let generationDurationMs: number | null = null;
                    if (existingState?.startedAt) {
                        generationDurationMs = now - existingState.startedAt;
                        saveRecord({
                            testCaseId: event.testCaseId,
                            projectId: projectId,
                            duration: generationDurationMs,
                            timestamp: now,
                            success: true,
                        });
                    }
                    const newState: TestCaseEnrichmentState = {
                        status: 'completed', progress: 100,
                        message: event.message || 'Завершено',
                        testCaseTitle: event.testCaseTitle || existingState?.testCaseTitle || '',
                        startedAt: existingState?.startedAt ?? null,
                        estimatedDuration: null, remainingTime: null,
                        indeterminate: false, noTransition: false,
                        generationDurationMs, isPersisted: true,
                        sessionId: event.sessionId || existingState?.sessionId || null,
                    };
                    newMap.set(event.testCaseId, newState);
                    return newMap;
                } else if (event.status === 'FAILED') {
                    testCaseStatus = 'failed';
                    testCaseProgress = 100;
                    let generationDurationMs: number | null = null;
                    if (existingState?.startedAt) {
                        generationDurationMs = now - existingState.startedAt;
                        saveRecord({
                            testCaseId: event.testCaseId,
                            projectId: projectId,
                            duration: generationDurationMs,
                            timestamp: now,
                            success: false,
                        });
                    }
                    const newState: TestCaseEnrichmentState = {
                        status: 'failed', progress: 100,
                        message: event.message || 'Ошибка',
                        testCaseTitle: event.testCaseTitle || existingState?.testCaseTitle || '',
                        startedAt: existingState?.startedAt ?? null,
                        estimatedDuration: null, remainingTime: null,
                        indeterminate: false, noTransition: false,
                        generationDurationMs, isPersisted: true,
                        sessionId: event.sessionId || existingState?.sessionId || null,
                    };
                    newMap.set(event.testCaseId, newState);
                    return newMap;
                } else {
                    testCaseStatus = 'idle';
                    testCaseProgress = 0;
                }

                const newState: TestCaseEnrichmentState = {
                    status: testCaseStatus, progress: testCaseProgress,
                    message: event.message,
                    testCaseTitle: event.testCaseTitle || existingState?.testCaseTitle || '',
                    startedAt: startedAt ?? existingState?.startedAt ?? null,
                    estimatedDuration: estimatedDuration ?? existingState?.estimatedDuration ?? null,
                    remainingTime: (remainingTime && remainingTime > 0) ? remainingTime : (existingState?.remainingTime ?? null),
                    indeterminate, noTransition: testCaseStatus === 'queued',
                    generationDurationMs: null, isPersisted: false,
                    sessionId: event.sessionId || existingState?.sessionId || null,
                };
                newMap.set(event.testCaseId, newState);
            }
            return newMap;
        });
    }, [estimateDuration, saveRecord, projectId]);

    useEnrichmentProgress({
        projectId,
        onEvent: handleEnrichmentEvent,
        onSessionCompleted: () => {
            queryClient.invalidateQueries({ queryKey: ['testCases', projectId] });
            setDetailingIds(prev => {
                const newSet = new Set(prev);
                newSet.clear();
                return newSet;
            });
            setTimeout(() => {
                setEnrichmentStates(new Map());
            }, 100);
        },
        enabled: !!projectId,
    });

    const filteredAndSortedTestCases = useMemo(() => {
        let result = [...testCases];

        if (searchQuery.trim()) {
            const query = searchQuery.toLowerCase().trim();
            result = result.filter(tc =>
                tc.title.toLowerCase().includes(query) ||
                tc.description?.toLowerCase().includes(query) ||
                tc.tags?.some(tag => tag.toLowerCase().includes(query))
            );
        }

        if (filters.type) result = result.filter(tc => tc.type === filters.type);
        if (filters.priority) result = result.filter(tc => tc.priority === filters.priority);
        if (filters.status) result = result.filter(tc => tc.status === filters.status);
        if (filters.createdBy) result = result.filter(tc => tc.createdBy === filters.createdBy);
        if (filters.updatedBy) result = result.filter(tc => (tc.updatedBy || tc.createdBy) === filters.updatedBy);
        if (filters.createdAt) result = result.filter(tc => matchesDatePreset(tc.createdAt, filters.createdAt));
        if (filters.updatedAt) result = result.filter(tc => matchesDatePreset(tc.updatedAt, filters.updatedAt));
        if (filters.steps) result = result.filter(tc => matchesStepsFilter(tc.steps?.length ?? 0, filters.steps));
        if (filters.progress) result = result.filter(tc => matchesProgressFilter(tc.progress ?? 0, filters.progress));
        if (filters.tokens) {
            result = result.filter(tc => {
                const totalTokens = (tc.inputTokens ?? 0) + (tc.outputTokens ?? 0);
                return filters.tokens === 'withTokens' ? totalTokens > 0 : totalTokens === 0;
            });
        }
        if (filters.generationDuration) {
            result = result.filter(tc => {
                const duration = tc.generationDurationMs ?? 0;
                return filters.generationDuration === 'withDuration' ? duration > 0 : duration === 0;
            });
        }

        result.sort((a, b) => {
            let comparison = 0;
            switch (sortField) {
                case 'title': comparison = a.title.localeCompare(b.title, 'ru'); break;
                case 'type': comparison = a.type.localeCompare(b.type); break;
                case 'priority':
                    const priorityOrder = { 'HIGH': 0, 'MEDIUM': 1, 'LOW': 2 };
                    comparison = (priorityOrder[a.priority] ?? 2) - (priorityOrder[b.priority] ?? 2);
                    break;
                case 'status': comparison = a.status.localeCompare(b.status); break;
                case 'createdAt': comparison = new Date(a.createdAt).getTime() - new Date(b.createdAt).getTime(); break;
                case 'createdBy': comparison = a.createdBy.localeCompare(b.createdBy, 'ru'); break;
                default: comparison = 0;
            }
            return sortDesc ? -comparison : comparison;
        });

        return result;
    }, [testCases, searchQuery, filters, sortField, sortDesc]);

    const totalPages = Math.max(1, Math.ceil(filteredAndSortedTestCases.length / pageSize));
    const safeCurrentPage = Math.min(currentPage, totalPages);
    const paginatedTestCases = useMemo(() => {
        const firstItemIndex = (safeCurrentPage - 1) * pageSize;
        return filteredAndSortedTestCases.slice(firstItemIndex, firstItemIndex + pageSize);
    }, [filteredAndSortedTestCases, pageSize, safeCurrentPage]);

    const testCaseIds = testCases.map(tc => tc.id);
    const {
        selectedIds, clearSelection, selectRow, setSelectedIds,
    } = useTableSelection(testCaseIds);

    const paginatedTestCaseIds = useMemo(
        () => paginatedTestCases.map(testCase => testCase.id),
        [paginatedTestCases],
    );
    const isCurrentPageSelected = paginatedTestCaseIds.length > 0
        && paginatedTestCaseIds.every(id => selectedIds.has(id));
    const isCurrentPageIndeterminate = !isCurrentPageSelected
        && paginatedTestCaseIds.some(id => selectedIds.has(id));

    const selectCurrentPage = useCallback(() => {
        setSelectedIds(previousIds => {
            const nextIds = new Set(previousIds);
            if (paginatedTestCaseIds.every(id => nextIds.has(id))) {
                paginatedTestCaseIds.forEach(id => nextIds.delete(id));
            } else {
                paginatedTestCaseIds.forEach(id => nextIds.add(id));
            }
            return nextIds;
        });
    }, [paginatedTestCaseIds, setSelectedIds]);

    const selectAllFilteredTestCases = useCallback(() => {
        setSelectedIds(new Set(filteredAndSortedTestCases.map(testCase => testCase.id)));
    }, [filteredAndSortedTestCases, setSelectedIds]);

    useEffect(() => {
        setCurrentPage(1);
    }, [projectId, searchQuery, filters, sortField, sortDesc]);

    useEffect(() => {
        setCurrentPage(page => Math.min(page, totalPages));
    }, [totalPages]);

    useEffect(() => {
        clearSelection();
    }, [
        clearSelection,
        currentPage,
        filters,
        pageSize,
        projectId,
        searchQuery,
        sortDesc,
        sortField,
    ]);

    const handlePageSizeChange = useCallback((nextPageSize: number) => {
        setPageSize(nextPageSize);
        setCurrentPage(1);
    }, []);

    const selectedCount = selectedIds.size;

    // Стабильные callback для MergePreviewModal (определены после clearSelection)
    const handleMergeClose = useCallback(() => {
        setShowMergeModal(false);
        setIsMergeLoading(false);
    }, []);

    const handleMergeMerged = useCallback(() => {
        queryClient.invalidateQueries({ queryKey: ['testCases', projectId] });
        clearSelection();
        setShowMergeModal(false);
    }, [projectId, clearSelection]);

    const enrichMutation = useMutation({
        mutationFn: (ids: string[]) => api.enrichTestCases(ids, projectId),
        onSuccess: (result, ids) => {
            toast.success(`Обогащение запущено для ${ids.length} тест-кейсов`);
            const sessionId = result?.sessionId || `session-${Date.now()}`;
            activeSessionIdRef.current = sessionId;
            setDetailingIds(prev => {
                const newSet = new Set(prev);
                ids.forEach(id => newSet.add(id));
                return newSet;
            });
            const estimate = estimateDuration();
            setEnrichmentStates(prev => {
                const newMap = new Map(prev);
                ids.forEach(id => {
                    const testCase = testCases.find(tc => tc.id === id);
                    newMap.set(id, {
                        status: 'queued', progress: 0,
                        message: 'Добавлен в очередь на детализацию',
                        testCaseTitle: testCase?.title || '',
                        startedAt: null, estimatedDuration: estimate.estimatedDuration,
                        remainingTime: null, indeterminate: false, noTransition: true,
                        generationDurationMs: null, isPersisted: false, sessionId,
                    });
                });
                return newMap;
            });
            clearSelection();
        },
        onError: (error: Error) => toast.error(`Ошибка обогащения: ${error.message}`),
    });

    const deleteMutation = useMutation({
        mutationFn: (id: string) => api.deleteTestCase(id),
        onSuccess: () => {
            toast.success('Тест-кейс удален');
            queryClient.invalidateQueries({ queryKey: ['testCases', projectId] });
            queryClient.invalidateQueries({ queryKey: ['testCaseProjects'] });
        },
        onError: (error: Error) => toast.error(`Ошибка удаления: ${error.message}`),
    });

    const bulkDeleteMutation = useMutation({
        mutationFn: async (ids: string[]) => {
            await Promise.all(ids.map(id => api.deleteTestCase(id)));
        },
        onSuccess: () => {
            toast.success(`Удалено ${selectedCount} тест-кейсов`);
            queryClient.invalidateQueries({ queryKey: ['testCases', projectId] });
            queryClient.invalidateQueries({ queryKey: ['testCaseProjects'] });
            clearSelection();
        },
        onError: (error: Error) => toast.error(`Ошибка удаления: ${error.message}`),
    });

    const cloneMutation = useMutation({
        mutationFn: (id: string) => api.cloneTestCase({ sourceTestCaseId: id }),
        onSuccess: () => {
            toast.success('Тест-кейс скопирован');
            queryClient.invalidateQueries({ queryKey: ['testCases', projectId] });
            queryClient.invalidateQueries({ queryKey: ['testCaseProjects'] });
        },
        onError: (error: Error) => toast.error(`Ошибка копирования: ${error.message}`),
    });

    const bulkCloneMutation = useMutation({
        mutationFn: async (ids: string[]) => {
            await Promise.all(ids.map(id => api.cloneTestCase({ sourceTestCaseId: id })));
        },
        onSuccess: () => {
            toast.success(`Скопировано ${selectedCount} тест-кейсов`);
            queryClient.invalidateQueries({ queryKey: ['testCases', projectId] });
            queryClient.invalidateQueries({ queryKey: ['testCaseProjects'] });
            clearSelection();
        },
        onError: (error: Error) => toast.error(`Ошибка копирования: ${error.message}`),
    });

    const handleClone = async (tc: TestCase) => cloneMutation.mutate(tc.id);

    const handleDelete = async (tc: TestCase) => {
        if (await confirmAction(`Удалить тест-кейс "${tc.title}"? Это действие нельзя отменить.`)) {
            deleteMutation.mutate(tc.id);
        }
    };

    const handleBulkDelete = async (testCases: TestCase[]) => {
        const count = testCases.length;
        if (await confirmAction(`Удалить ${count} выбранных тест-кейсов? Это действие нельзя отменить.`)) {
            bulkDeleteMutation.mutate(testCases.map(tc => tc.id));
        }
    };

    const handleBulkClone = async (testCases: TestCase[]) => {
        bulkCloneMutation.mutate(testCases.map(tc => tc.id));
    };

    // Traceability analysis mutation
    const traceabilityMutation = useMutation({
        mutationFn: async (params: { testCaseIds: string[]; projectId: string }) => {
            const response = await fetch('/api/v1/tms/agents/traceability/execute', {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({
                    mode: 'BATCH',
                    testCaseIds: params.testCaseIds,
                    projectId: params.projectId,
                }),
            });
            if (!response.ok) throw new Error('Ошибка анализа связей');
            return response.json();
        },
        onSuccess: (result) => {
            const createdCount = result.createdCount || 0;
            const pendingCount = result.pendingCount || 0;
            toast.success(`Создано ${createdCount} связей, ${pendingCount} на подтверждении`);
            queryClient.invalidateQueries({ queryKey: ['testCases', projectId] });
            clearSelection();
        },
        onError: (error: Error) => toast.error(`Ошибка: ${error.message}`),
    });

    const getAdditionalContextMenuItems = useCallback((_testCase: TestCase, actionTestCases: TestCase[]) => {
        const actionIds = actionTestCases.map(testCase => testCase.id);
        const actionCount = actionIds.length;
        const countSuffix = actionCount > 1 ? ` (${actionCount})` : '';

        return [
            {
                key: 'test-case-actions-divider',
                label: 'Действия с тест-кейсами',
                type: 'divider' as const,
            },
            {
                key: 'enrich',
                label: `Детализировать${countSuffix}`,
                icon: <Wand2 size={14} />,
                onClick: () => enrichMutation.mutate(actionIds),
                disabled: enrichMutation.isPending,
            },
            {
                key: 'find-similar',
                label: `Найти похожие${countSuffix}`,
                icon: <GitCompare size={14} />,
                onClick: () => {
                    setSelectedIds(new Set(actionIds));
                    setShowDuplicateScan(true);
                },
                disabled: isDuplicateScanning,
            },
            {
                key: 'merge',
                label: `Объединить${countSuffix}`,
                icon: <Merge size={14} />,
                onClick: () => {
                    setSelectedIds(new Set(actionIds));
                    setShowMergeModal(true);
                },
                disabled: actionCount < 2 || isMergeLoading,
            },
            {
                key: 'link-documents',
                label: `Связать с документами${countSuffix}`,
                icon: <Link size={14} />,
                onClick: () => traceabilityMutation.mutate({
                    testCaseIds: actionIds,
                    projectId,
                }),
                disabled: traceabilityMutation.isPending,
            },
        ];
    }, [
        enrichMutation,
        isDuplicateScanning,
        isMergeLoading,
        projectId,
        setSelectedIds,
        traceabilityMutation,
    ]);

    const isLoading = isTestCasesLoading || deleteMutation.isPending || bulkDeleteMutation.isPending;

    if (isLoading) {
        return (
            <div className={styles.loadingState}>
                <span>Загрузка...</span>
            </div>
        );
    }

    const totalTestCases = testCases.length;
    const toolbarVisible = totalTestCases > 0 || hasActiveFilters || searchQuery.trim().length > 0;

    return (
        <div className="data-table-list-shell">
            <Content>
                <DataTableToolbar
                    visible={toolbarVisible}
                    left={
                        <>
                            <SearchInput
                                placeholder="Поиск тест-кейсов..."
                                value={searchQuery}
                                onChange={(e) => setSearchQuery(e.target.value)}
                            />
                            <FilterButton
                                tooltip={activeFiltersCount > 0 ? `Фильтры: ${activeFiltersCount}` : 'Фильтры'}
                                active={showFilters || hasActiveFilters}
                                count={activeFiltersCount}
                                onClearFilters={clearFilters}
                                onClick={() => setShowFilters(prev => !prev)}
                            />
                        </>
                    }
                    right={!isCompactViewport ? (
                        <>
                            {viewMode === 'list' && areColumnSettingsLoaded && (
                                <TableColumnSettings
                                    columns={tableColumns}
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
                            )}
                            <ViewModeToggle value={viewMode} onChange={setViewMode} />
                        </>
                    ) : undefined}
                />

                {showFilters && (
                    <TestCasesFilterPanel
                        filters={filters}
                        createdByOptions={createdByOptions}
                        updatedByOptions={updatedByOptions}
                        onFilterChange={handleFilterChange}
                    />
                )}

                {testCases.length === 0 ? (
                    <div className="data-table-empty-section">
                        <p>У вас пока нет тест-кейсов. Создайте первый тест-кейс, чтобы начать работу.</p>
                        <button
                            className={styles.primaryBtn}
                            onClick={() => onCreateTestCase ? onCreateTestCase() : navigate(`/tms/new?projectId=${projectId}`)}
                            style={{ marginTop: '1rem' }}
                        >
                            <Plus size={16} />
                            Создать тест-кейс
                        </button>
                    </div>
                ) : effectiveViewMode === 'grid' ? (
                    <div className={`data-table-grid-frame ${styles.testCasesGridFrame}`}>
                        <TestCasesGrid
                            testCases={paginatedTestCases}
                            onEdit={(tc) => navigate(`/tms/${tc.id}/edit`)}
                            onClone={handleClone}
                            onDelete={handleDelete}
                            onBulkClone={handleBulkClone}
                            onBulkDelete={handleBulkDelete}
                            getAdditionalContextMenuItems={getAdditionalContextMenuItems}
                            cloneDisabled={bulkCloneMutation.isPending}
                            deleteDisabled={bulkDeleteMutation.isPending}
                            selectedIds={selectedIds}
                            onSelectRow={selectRow}
                            detailingIds={detailingIds}
                            enrichmentStates={enrichmentStates}
                            onFieldUpdateSuccess={() => queryClient.invalidateQueries({ queryKey: ['testCases', projectId] })}
                        />
                    </div>
                ) : (
                    <TestCasesTableNew
                        className={`data-table-frame ${styles.testCasesTableFrame}`}
                        testCases={paginatedTestCases}
                        onEdit={(tc) => navigate(`/tms/${tc.id}/edit`)}
                        onClone={handleClone}
                        onDelete={handleDelete}
                        onBulkClone={handleBulkClone}
                        onBulkDelete={handleBulkDelete}
                        getAdditionalContextMenuItems={getAdditionalContextMenuItems}
                        cloneDisabled={bulkCloneMutation.isPending}
                        deleteDisabled={bulkDeleteMutation.isPending}
                        selectedIds={selectedIds}
                        onSelectRow={selectRow}
                        onSelectAll={selectCurrentPage}
                        onSelectIds={setSelectedIds}
                        isAllSelected={isCurrentPageSelected}
                        isIndeterminate={isCurrentPageIndeterminate}
                        allColumns={tableColumns}
                        areColumnSettingsLoaded={areColumnSettingsLoaded}
                        onToggleColumnVisibility={toggleColumnVisibility}
                        onMoveColumn={moveColumn}
                        onResetSettings={resetSettings}
                        detailingIds={detailingIds}
                        enrichmentStates={enrichmentStates}
                        onFieldUpdateSuccess={() => queryClient.invalidateQueries({ queryKey: ['testCases', projectId] })}
                    />
                )}

                {testCases.length > 0 && (
                    <TablePagination
                        currentPage={safeCurrentPage}
                        totalPages={totalPages}
                        pageSize={pageSize}
                        pageSizeOptions={PAGE_SIZE_OPTIONS}
                        selectedRowCount={selectedIds.size}
                        selectedCurrentPageRowCount={paginatedTestCaseIds.filter(
                            id => selectedIds.has(id),
                        ).length}
                        currentPageRowCount={paginatedTestCaseIds.length}
                        totalRowCount={filteredAndSortedTestCases.length}
                        onPageChange={setCurrentPage}
                        onPageSizeChange={handlePageSizeChange}
                        onSelectCurrentPage={selectCurrentPage}
                        onSelectAllRows={selectAllFilteredTestCases}
                        onClearSelection={clearSelection}
                    />
                )}
            </Content>

            {/* Duplicate Scan Panel */}
            {showDuplicateScan && (
                <DuplicateScanPanel
                    projectId={projectId}
                    testCaseIds={Array.from(selectedIds)}
                    onClose={() => {
                        setShowDuplicateScan(false);
                        setIsDuplicateScanning(false);
                    }}
                    onActionApplied={() => {
                        queryClient.invalidateQueries({ queryKey: ['testCases', projectId] });
                        clearSelection();
                    }}
                    onViewTestCase={(id) => {
                        setShowDuplicateScan(false);
                        navigate(`/tms/${id}/edit`);
                    }}
                    onScanningStateChange={setIsDuplicateScanning}
                />
            )}
            
            {/* Merge Preview Modal */}
            {showMergeModal && (
                <MergePreviewModal
                    projectId={projectId}
                    testCaseIds={Array.from(selectedIds)}
                    onClose={handleMergeClose}
                    onMerged={handleMergeMerged}
                    onLoadingStateChange={setIsMergeLoading}
                />
            )}
        </div>
    );
};
