import React, { useState, useMemo, useEffect, useCallback, useRef } from 'react';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import { Plus, Copy, Trash2, Wand2, GitCompare, Merge, Link } from 'lucide-react';
import * as api from '../api/testCaseApi';
import toast from 'react-hot-toast';
import { TestCase } from '../types';
import { useRouter } from '../../../hooks/useRouter';
import { TestCasesTableNew } from './TestCasesTable';
import { TestCasesGrid } from './TestCasesGrid';
import { useTableSelection } from '../../../components/table';
import { useTestCasesStore } from '../useTestCasesStore';
import { useEnrichmentProgress, EnrichmentProgressEvent } from '../hooks/useEnrichmentProgress';
import { useGenerationHistory } from '../hooks/useGenerationHistory';
import { EnrichmentStatus } from '../../../components/table/molecules/MiniProgress';
import { DuplicateScanPanel } from './DuplicateScanPanel';
import MergePreviewModal from './MergePreviewModal';
import {
    BulkActionButton,
    DataTableToolbar,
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

    const [searchQuery, setSearchQuery] = useState('');
    const [showFilters, setShowFilters] = useState(false);

    const [filters, setFilters] = useState<TestCasesFilters>(EMPTY_FILTERS);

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

    const { data: testCases = [], isLoading: isTestCasesLoading } = useQuery({
        queryKey: ['testCases', projectId],
        queryFn: () => api.getTestCasesByProject(projectId),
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

    const testCaseIds = testCases.map(tc => tc.id);
    const {
        selectedIds, clearSelection, isAllSelected, isIndeterminate,
        selectAll, selectRow, setSelectedIds,
    } = useTableSelection(testCaseIds);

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

    const handleEnrichSelected = async () => {
        if (selectedCount === 0) return;
        enrichMutation.mutate(Array.from(selectedIds));
    };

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

    const handleCloneSelected = async () => {
        if (selectedCount === 0) return;
        bulkCloneMutation.mutate(Array.from(selectedIds));
    };

    const handleClone = async (tc: TestCase) => cloneMutation.mutate(tc.id);

    const handleDelete = async (tc: TestCase) => {
        if (confirm(`Удалить тест-кейс "${tc.title}"? Это действие нельзя отменить.`)) {
            deleteMutation.mutate(tc.id);
        }
    };

    const handleDeleteSelected = async () => {
        if (selectedCount === 0) return;
        if (confirm(`Удалить ${selectedCount} выбранных тест-кейсов? Это действие нельзя отменить.`)) {
            bulkDeleteMutation.mutate(Array.from(selectedIds));
        }
    };

    const handleBulkDelete = async (testCases: TestCase[]) => {
        const count = testCases.length;
        if (confirm(`Удалить ${count} выбранных тест-кейсов? Это действие нельзя отменить.`)) {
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

    const handleTraceabilityAnalysis = async () => {
        if (selectedCount === 0) return;
        traceabilityMutation.mutate({
            testCaseIds: Array.from(selectedIds),
            projectId,
        });
    };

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
                            <BulkActionButton
                                icon={<Copy size={18} />}
                                selectedCount={selectedCount}
                                tooltipWithSelection="Клонировать {count} выбранных"
                                tooltipWithoutSelection="Выберите тест-кейсы для клонирования"
                                onClick={handleCloneSelected}
                                disabled={bulkCloneMutation.isPending}
                            />
                            <BulkActionButton
                                icon={<Trash2 size={18} />}
                                variant="danger"
                                selectedCount={selectedCount}
                                tooltipWithSelection="Удалить {count} выбранных"
                                tooltipWithoutSelection="Выберите тест-кейсы для удаления"
                                onClick={handleDeleteSelected}
                                disabled={bulkDeleteMutation.isPending}
                            />
                            <BulkActionButton
                                icon={<Wand2 size={18} />}
                                selectedCount={selectedCount}
                                tooltipWithSelection="Детализировать {count} выбранных"
                                tooltipWithoutSelection="Выберите тест-кейсы для детализации"
                                variant="ai"
                                loading={enrichMutation.isPending}
                                onClick={handleEnrichSelected}
                                disabled={enrichMutation.isPending}
                            />
                            <BulkActionButton
                                icon={<GitCompare size={18} />}
                                selectedCount={selectedCount}
                                tooltipWithSelection="Найти похожие для {count} выбранных"
                                tooltipWithoutSelection="Выберите тест-кейсы для поиска похожих"
                                variant="ai"
                                loading={isDuplicateScanning}
                                onClick={() => setShowDuplicateScan(true)}
                                disabled={isDuplicateScanning}
                            />
                            <BulkActionButton
                                icon={<Merge size={18} />}
                                selectedCount={selectedCount}
                                tooltipWithSelection="Объединить {count} выбранных"
                                tooltipWithoutSelection="Выберите минимум 2 тест-кейса для объединения"
                                variant="ai"
                                loading={isMergeLoading}
                                onClick={() => setShowMergeModal(true)}
                                disabled={selectedCount < 2 || isMergeLoading}
                            />
                            <BulkActionButton
                                icon={<Link size={18} />}
                                selectedCount={selectedCount}
                                tooltipWithSelection="Связать {count} с документами"
                                tooltipWithoutSelection="Выберите тест-кейсы для связывания с документами"
                                variant="ai"
                                loading={traceabilityMutation.isPending}
                                onClick={() => handleTraceabilityAnalysis()}
                                disabled={traceabilityMutation.isPending}
                            />
                        </>
                    }
                    right={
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
                            {!isCompactViewport && (
                                <ViewModeToggle value={viewMode} onChange={setViewMode} />
                            )}
                        </>
                    }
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
                    <div className="data-table-grid-frame">
                        <TestCasesGrid
                            testCases={filteredAndSortedTestCases}
                            onEdit={(tc) => navigate(`/tms/${tc.id}/edit`)}
                            onClone={handleClone}
                            onDelete={handleDelete}
                            selectedIds={selectedIds}
                            onSelectRow={selectRow}
                            detailingIds={detailingIds}
                            enrichmentStates={enrichmentStates}
                            onFieldUpdateSuccess={() => queryClient.invalidateQueries({ queryKey: ['testCases', projectId] })}
                        />
                    </div>
                ) : (
                    <TestCasesTableNew
                        className="data-table-frame"
                        testCases={filteredAndSortedTestCases}
                        onEdit={(tc) => navigate(`/tms/${tc.id}/edit`)}
                        onClone={handleClone}
                        onDelete={handleDelete}
                        onBulkClone={handleBulkClone}
                        onBulkDelete={handleBulkDelete}
                        selectedIds={selectedIds}
                        onSelectRow={selectRow}
                        onSelectAll={selectAll}
                        onSelectIds={setSelectedIds}
                        isAllSelected={isAllSelected}
                        isIndeterminate={isIndeterminate}
                        detailingIds={detailingIds}
                        enrichmentStates={enrichmentStates}
                        onFieldUpdateSuccess={() => queryClient.invalidateQueries({ queryKey: ['testCases', projectId] })}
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
