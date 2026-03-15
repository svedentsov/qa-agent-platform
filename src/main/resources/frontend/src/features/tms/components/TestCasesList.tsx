import React, { useState, useMemo, useEffect, useCallback, useRef } from 'react';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import { Plus, Copy, Trash2, Wand2 } from 'lucide-react';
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
import { useAnimatedProgressMap } from '../hooks/useAnimatedProgress';
import { EnrichmentStatus } from '../../../components/table/molecules/MiniProgress';
import { 
    BulkActionButton, 
    DataTableToolbar, 
    ViewModeToggle,
    SearchInput,
    FilterButton,
    FilterDropdown,
    FilterConfig
} from '../../../components/table-toolbar';
import styles from './ProjectTestCasesContent.module.css';

interface TestCaseEnrichmentState {
  status: EnrichmentStatus;
  progress: number;
  message: string;
  testCaseTitle: string;
  /** Время начала генерации */
  startedAt: number | null;
  /** Прогнозируемая длительность */
  estimatedDuration: number | null;
  /** Оставшееся время */
  remainingTime: number | null;
  /** Использовать indeterminate-режим */
  indeterminate: boolean;
  /** Отключить анимацию перехода */
  noTransition: boolean;
  /** Время генерации в мс (при завершении) */
  generationDurationMs: number | null;
  /** Флаг, что состояние завершено и должно сохраняться */
  isPersisted: boolean;
  /** ID сессии обогащения (для фильтрации старых событий) */
  sessionId: string | null;
}

interface TestCasesListProps {
  projectId: string;
  onCreateTestCase?: () => void;
}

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

    useEffect(() => {
        localStorage.setItem('testCasesViewMode', viewMode);
    }, [viewMode]);

    // Состояние поиска
    const [searchQuery, setSearchQuery] = useState('');

    // Состояние фильтров
    const [filters, setFilters] = useState<{
        type: string | null;
        priority: string | null;
        status: string | null;
    }>({
        type: null,
        priority: null,
        status: null,
    });

    const hasActiveFilters = filters.type !== null || filters.priority !== null || filters.status !== null;
    const activeFiltersCount = [filters.type, filters.priority, filters.status].filter(Boolean).length;

    const clearFilters = useCallback(() => {
        setFilters({ type: null, priority: null, status: null });
    }, []);

    const handleFilterChange = useCallback((key: string, value: string | null) => {
        setFilters(prev => ({
            ...prev,
            [key]: value,
        }));
    }, []);

    // Конфигурация фильтров для dropdown
    const filterConfigs: FilterConfig[] = useMemo(() => [
        {
            key: 'type',
            label: 'Тип',
            options: [
                { value: 'POSITIVE', label: 'Позитивный' },
                { value: 'NEGATIVE', label: 'Негативный' },
                { value: 'EDGE_CASE', label: 'Граничный' },
            ],
        },
        {
            key: 'priority',
            label: 'Приоритет',
            options: [
                { value: 'HIGH', label: 'Высокий' },
                { value: 'MEDIUM', label: 'Средний' },
                { value: 'LOW', label: 'Низкий' },
            ],
        },
        {
            key: 'status',
            label: 'Статус',
            options: [
                { value: 'DRAFT', label: 'Черновик' },
                { value: 'DETAILING', label: 'Детализация' },
                { value: 'EDITING', label: 'В работе' },
                { value: 'PENDING_APPROVAL', label: 'На ревью' },
                { value: 'APPROVED', label: 'Одобрен' },
                { value: 'ACTIVE', label: 'Активен' },
                { value: 'ARCHIVED', label: 'Архивирован' },
            ],
        },
    ], []);

    const sortField = useTestCasesStore((state) => state.sortField);
    const sortDesc = useTestCasesStore((state) => state.sortDesc);
    const [detailingIds, setDetailingIds] = useState<Set<string>>(new Set());
    
    // ID активной сессии обогащения (для фильтрации старых SSE событий)
    const activeSessionIdRef = useRef<string | null>(null);
    
    // Состояние обогащения для каждого тест-кейса
    const [enrichmentStates, setEnrichmentStates] = useState<Map<string, TestCaseEnrichmentState>>(new Map());
    
    // Ref для отслеживания инициализированных тест-кейсов (чтобы не перезаписывать при каждом рендере)
    const initializedTestCasesRef = useRef<Set<string>>(new Set());
    
    // Очищаем initializedTestCasesRef при смене проекта
    useEffect(() => {
        initializedTestCasesRef.current = new Set();
        setEnrichmentStates(new Map());
    }, [projectId]);
    
    // Хук для истории генераций (прогнозирование времени)
    const { saveRecord, estimateDuration } = useGenerationHistory(projectId);
    
    // Ref для таймера обновления оставшегося времени
    const remainingTimeUpdateRef = useRef<NodeJS.Timeout | null>(null);
    
    // Эффект для синхронизации detailingIds с enrichmentStates
    // Это обеспечивает пульсацию строки для активных тест-кейсов
    useEffect(() => {
        setDetailingIds(prev => {
            const newSet = new Set<string>();
            enrichmentStates.forEach((state, testCaseId) => {
                // Добавляем в detailingIds только активные (не завершённые) состояния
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

    // Эффект для отметки инициализированных тест-кейсов
    // Используется для предотвращения обработки старых SSE событий
    useEffect(() => {
        if (!testCases.length) return;
        
        testCases.forEach(tc => {
            initializedTestCasesRef.current.add(tc.id);
        });
    }, [testCases]);

    // Эффект для обновления оставшегося времени каждую секунду
    // (только для отображения времени, не трогает прогресс от сервера)
    useEffect(() => {
        const updateRemainingTime = () => {
            setEnrichmentStates(prev => {
                const now = Date.now();
                let hasUpdates = false;
                
                const newMap = new Map(prev);
                newMap.forEach((state, testCaseId) => {
                    // Обновляем только если есть startedAt и estimatedDuration и статус processing
                    if (state.status === 'processing' && state.startedAt && state.estimatedDuration && !state.indeterminate) {
                        const elapsed = now - state.startedAt;
                        const remaining = Math.max(0, state.estimatedDuration - elapsed);
                        
                        // Обновляем только remainingTime, не трогаем progress
                        if (Math.abs((state.remainingTime || 0) - remaining) > 500) {
                            hasUpdates = true;
                            newMap.set(testCaseId, {
                                ...state,
                                remainingTime: remaining,
                            });
                        }
                    }
                });
                
                return hasUpdates ? newMap : prev;
            });
        };
        
        // Запускаем обновление каждую секунду
        remainingTimeUpdateRef.current = setInterval(updateRemainingTime, 1000);
        
        return () => {
            if (remainingTimeUpdateRef.current) {
                clearInterval(remainingTimeUpdateRef.current);
            }
        };
    }, []);

    // Обработчик SSE событий обогащения
    const handleEnrichmentEvent = useCallback((event: EnrichmentProgressEvent) => {
        // Логируем входящее событие для отладки
        console.log('[Enrichment] Event received:', {
            sessionId: event.sessionId,
            testCaseId: event.testCaseId,
            status: event.status,
            testCaseProgress: event.testCaseProgress,
            progress: event.progress,
            message: event.message,
            activeSessionId: activeSessionIdRef.current
        });
        
        // При получении события STARTED обновляем activeSessionId
        if (event.status === 'STARTED' && event.sessionId) {
            activeSessionIdRef.current = event.sessionId;
            console.log('[Enrichment] Active session updated from STARTED event:', event.sessionId);
        }
        
        setEnrichmentStates(prev => {
            const newMap = new Map(prev);
            
            if (event.testCaseId) {
                const existingState = newMap.get(event.testCaseId);
                
                // Проверяем принадлежность к текущей сессии (если есть активная сессия)
                // Это предотвращает обработку старых событий из буфера SSE
                if (activeSessionIdRef.current && event.sessionId && event.sessionId !== activeSessionIdRef.current) {
                    console.log('[Enrichment] Event from different session, skipping. Event session:', event.sessionId, 'Active:', activeSessionIdRef.current);
                    return prev;
                }
                
                // Если состояние уже завершено (isPersisted), проверяем - это новая сессия или старая?
                // Разрешаем сброс только при STARTED (новая сессия), но не при PROCESSING
                // Это предотвращает перезапись 100% прогресса старыми PROCESSING событиями из буфера SSE
                if (existingState?.isPersisted) {
                    if (event.status === 'STARTED') {
                        // Новая сессия - сбрасываем и начинаем заново
                        console.log('[Enrichment] Resetting persisted state for new enrichment:', event.testCaseId);
                    } else if (event.status === 'PROCESSING') {
                        // PROCESSING после COMPLETED - это старое событие из буфера, пропускаем
                        console.log('[Enrichment] Ignoring PROCESSING for already completed test case:', event.testCaseId);
                        return prev;
                    } else {
                        // Другие статусы - пропускаем
                        console.log('[Enrichment] State already persisted, skipping update for:', event.testCaseId);
                        return prev;
                    }
                }
                
                const now = Date.now();
                
                // Получаем прогноз времени генерации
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
                    // При перезапуске детализации сбрасываем прогресс без анимации
                    // noTransition будет установлен ниже
                } else if (event.status === 'PROCESSING') {
                    testCaseStatus = 'processing';
                    
                    // Используем testCaseProgress из события сервера (прогресс конкретного тест-кейса)
                    // Если testCaseProgress не предоставлен, используем indeterminate режим
                    if (typeof event.testCaseProgress === 'number' && event.testCaseProgress !== null) {
                        testCaseProgress = event.testCaseProgress;
                        indeterminate = false;
                        console.log('[Enrichment] Using server progress:', testCaseProgress);
                    } else {
                        // Сервер не предоставляет детальный прогресс - используем indeterminate
                        testCaseProgress = existingState?.progress || 0;
                        indeterminate = true;
                        console.log('[Enrichment] No server progress, using indeterminate');
                    }
                    
                    // Устанавливаем время начала и прогноз
                    startedAt = existingState?.startedAt ?? now;
                    if (estimate.estimatedDuration > 1000) {
                        estimatedDuration = estimate.estimatedDuration;
                        remainingTime = estimate.estimatedDuration;
                    }
                    
                } else if (event.status === 'COMPLETED') {
                    testCaseStatus = 'completed';
                    testCaseProgress = 100;
                    
                    // Сохраняем запись в историю и вычисляем время генерации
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
                      status: 'completed',
                      progress: 100,
                      message: event.message || 'Завершено',
                      testCaseTitle: event.testCaseTitle || existingState?.testCaseTitle || '',
                      startedAt: existingState?.startedAt ?? null,
                      estimatedDuration: null,
                      remainingTime: null,
                      indeterminate: false,
                      noTransition: false,
                      generationDurationMs,
                      isPersisted: true,
                      sessionId: event.sessionId || existingState?.sessionId || null,
                    };
                    newMap.set(event.testCaseId, newState);
                    return newMap;
                } else if (event.status === 'FAILED') {
                    testCaseStatus = 'failed';
                    testCaseProgress = 100;
                    
                    // Сохраняем неудачную запись тоже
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
                    
                    // Сохраняем состояние с флагом isPersisted
                    const newState: TestCaseEnrichmentState = {
                      status: 'failed',
                      progress: 100,
                      message: event.message || 'Ошибка',
                      testCaseTitle: event.testCaseTitle || existingState?.testCaseTitle || '',
                      startedAt: existingState?.startedAt ?? null,
                      estimatedDuration: null,
                      remainingTime: null,
                      indeterminate: false,
                      noTransition: false,
                      generationDurationMs,
                      isPersisted: true,
                      sessionId: event.sessionId || existingState?.sessionId || null,
                    };
                    newMap.set(event.testCaseId, newState);
                    return newMap;
                } else {
                    testCaseStatus = 'idle';
                    testCaseProgress = 0;
                }
                
                const newState: TestCaseEnrichmentState = {
                  status: testCaseStatus,
                  progress: testCaseProgress,
                  message: event.message,
                  testCaseTitle: event.testCaseTitle || existingState?.testCaseTitle || '',
                  startedAt: startedAt ?? existingState?.startedAt ?? null,
                  estimatedDuration: estimatedDuration ?? existingState?.estimatedDuration ?? null,
                  remainingTime: (remainingTime && remainingTime > 0) ? remainingTime : (existingState?.remainingTime ?? null),
                  indeterminate,
                  noTransition: testCaseStatus === 'queued',
                  generationDurationMs: null,
                  isPersisted: false,
                  sessionId: event.sessionId || existingState?.sessionId || null,
                };
                newMap.set(event.testCaseId, newState);
            }
            
            return newMap;
        });
    }, [estimateDuration, saveRecord, projectId]);

    // Подписка на SSE события обогащения
    useEnrichmentProgress({
        projectId,
        onEvent: handleEnrichmentEvent,
        onSessionCompleted: (event) => {
            // Обновляем данные после завершения сессии
            queryClient.invalidateQueries({ queryKey: ['testCases', projectId] });
            
            // Очищаем detailingIds после завершения сессии
            setDetailingIds(prev => {
                const newSet = new Set(prev);
                newSet.clear();
                return newSet;
            });
            
            // После завершения сессии очищаем все состояния обогащения
            // Зелёная рамка и сообщение "Детализация завершена" не должны отображаться
            setTimeout(() => {
                setEnrichmentStates(new Map());
            }, 100);
        },
        enabled: !!projectId,
    });

    // Фильтрация и сортировка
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

        if (filters.type) {
            result = result.filter(tc => tc.type === filters.type);
        }
        if (filters.priority) {
            result = result.filter(tc => tc.priority === filters.priority);
        }
        if (filters.status) {
            result = result.filter(tc => tc.status === filters.status);
        }

        result.sort((a, b) => {
            let comparison = 0;
            switch (sortField) {
                case 'title':
                    comparison = a.title.localeCompare(b.title, 'ru');
                    break;
                case 'type':
                    comparison = a.type.localeCompare(b.type);
                    break;
                case 'priority':
                    const priorityOrder = { 'HIGH': 0, 'MEDIUM': 1, 'LOW': 2 };
                    comparison = (priorityOrder[a.priority] ?? 2) - (priorityOrder[b.priority] ?? 2);
                    break;
                case 'status':
                    comparison = a.status.localeCompare(b.status);
                    break;
                case 'createdAt':
                    comparison = new Date(a.createdAt).getTime() - new Date(b.createdAt).getTime();
                    break;
                case 'createdBy':
                    comparison = a.createdBy.localeCompare(b.createdBy, 'ru');
                    break;
                default:
                    comparison = 0;
            }
            return sortDesc ? -comparison : comparison;
        });

        return result;
    }, [testCases, searchQuery, filters, sortField, sortDesc]);

    const testCaseIds = testCases.map(tc => tc.id);
    const {
        selectedIds,
        clearSelection,
        isAllSelected,
        isIndeterminate,
        selectAll,
        selectRow,
        setSelectedIds,
    } = useTableSelection(testCaseIds);

    const selectedCount = selectedIds.size;

    const enrichMutation = useMutation({
        mutationFn: (ids: string[]) => api.enrichTestCases(ids, projectId),
        onSuccess: (result, ids) => {
            toast.success(`Обогащение запущено для ${ids.length} тест-кейсов`);
            
            // Сохраняем ID сессии из результата (если есть) или генерируем новый
            const sessionId = result?.sessionId || `session-${Date.now()}`;
            activeSessionIdRef.current = sessionId;
            console.log('[Enrichment] Active session set:', sessionId);
            
            // Устанавливаем начальный статус "queued" для всех выбранных тест-кейсов
            setDetailingIds(prev => {
                const newSet = new Set(prev);
                ids.forEach(id => newSet.add(id));
                return newSet;
            });
            
            // Получаем прогноз времени
            const estimate = estimateDuration();
            
            // Устанавливаем состояние enrichmentStates для всех выбранных
            setEnrichmentStates(prev => {
                const newMap = new Map(prev);
                ids.forEach(id => {
                    const testCase = testCases.find(tc => tc.id === id);
                    newMap.set(id, {
                        status: 'queued',
                        progress: 0,
                        message: 'Добавлен в очередь на детализацию',
                        testCaseTitle: testCase?.title || '',
                        startedAt: null,
                        estimatedDuration: estimate.estimatedDuration,
                        remainingTime: null,
                        indeterminate: false,
                        noTransition: true,
                        generationDurationMs: null,
                        isPersisted: false,
                        sessionId: sessionId,
                    });
                });
                return newMap;
            });
            
            clearSelection();
        },
        onError: (error: Error) => {
            toast.error(`Ошибка обогащения: ${error.message}`);
        },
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
        onError: (error: Error) => {
            toast.error(`Ошибка удаления: ${error.message}`);
        },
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
        onError: (error: Error) => {
            toast.error(`Ошибка удаления: ${error.message}`);
        },
    });

    const cloneMutation = useMutation({
        mutationFn: (id: string) => api.cloneTestCase({ sourceTestCaseId: id }),
        onSuccess: () => {
            toast.success('Тест-кейс скопирован');
            queryClient.invalidateQueries({ queryKey: ['testCases', projectId] });
            queryClient.invalidateQueries({ queryKey: ['testCaseProjects'] });
        },
        onError: (error: Error) => {
            toast.error(`Ошибка копирования: ${error.message}`);
        },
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
        onError: (error: Error) => {
            toast.error(`Ошибка копирования: ${error.message}`);
        },
    });

    const handleCloneSelected = async () => {
        if (selectedCount === 0) return;
        bulkCloneMutation.mutate(Array.from(selectedIds));
    };

    const handleClone = async (tc: TestCase) => {
        cloneMutation.mutate(tc.id);
    };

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

    // Массовое удаление из контекстного меню (с одним подтверждением)
    const handleBulkDelete = async (testCases: TestCase[]) => {
        const count = testCases.length;
        if (confirm(`Удалить ${count} выбранных тест-кейсов? Это действие нельзя отменить.`)) {
            const ids = testCases.map(tc => tc.id);
            bulkDeleteMutation.mutate(ids);
        }
    };

    // Массовое клонирование из контекстного меню
    const handleBulkClone = async (testCases: TestCase[]) => {
        const ids = testCases.map(tc => tc.id);
        bulkCloneMutation.mutate(ids);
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

    return (
        <div className={styles.testCasesListContainer}>
            <section className={styles.section}>
                <DataTableToolbar
                    visible={totalTestCases > 0}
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
                                icon={<Wand2 size={18} />}
                                selectedCount={selectedCount}
                                tooltipWithSelection="Детализировать {count} выбранных"
                                tooltipWithoutSelection="Выберите тест-кейсы для детализации"
                                onClick={handleEnrichSelected}
                                disabled={enrichMutation.isPending}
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
                                tooltip="Фильтры"
                                active={hasActiveFilters}
                                count={activeFiltersCount}
                                dropdown={
                                    <FilterDropdown
                                        configs={filterConfigs}
                                        values={filters}
                                        onChange={handleFilterChange}
                                        onClear={hasActiveFilters ? clearFilters : undefined}
                                    />
                                }
                            />
                            <ViewModeToggle
                                value={viewMode}
                                onChange={setViewMode}
                            />
                        </>
                    }
                />

                {testCases.length === 0 ? (
                    <div className={styles.emptySection}>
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
                ) : viewMode === 'grid' ? (
                    <div className={styles.gridWrapper}>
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
                    <div className={styles.tableWrapper}>
                        <TestCasesTableNew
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
                    </div>
                )}
            </section>
        </div>
    );
};