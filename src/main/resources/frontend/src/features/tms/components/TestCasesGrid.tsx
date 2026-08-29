import React, { useCallback, useState, useEffect, useMemo, useRef } from 'react';
import { Pencil, Copy, Trash2, Clock, Loader2, CheckCircle2, XCircle, Pause } from 'lucide-react';
import { TestCase, TestCaseStep } from '../types';
import { InlineEditableField } from './InlineEditableField';
import { ContextMenu, ContextMenuItem } from '../../../components/menu/molecules';
import { RowActionsMenu } from '../../../components/menu/organisms';
import { getTokenCosts, TokenCosts, quickUpdateTestCase } from '../api/testCaseApi';
import { useTestCasesStore } from '../useTestCasesStore';
import { EnrichmentStatus } from '../../../components/table/molecules/MiniProgress';
import { SelectionRect, useSelectionHandlers } from '../../../components/table';
import { StorybookScrollArea } from '../../../components/scroll/organisms/StorybookScrollArea';
import styles from '../../../components/card/styles/CardView.module.css';
import tableStyles from '../../../components/table/styles/Table.module.css';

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
}

interface TestCasesGridProps {
    testCases: TestCase[];
    onEdit: (testCase: TestCase) => void;
    onClone?: (testCase: TestCase) => void;
    onDelete?: (testCase: TestCase) => void;
    onBulkClone?: (testCases: TestCase[]) => void;
    onBulkDelete?: (testCases: TestCase[]) => void;
    getAdditionalContextMenuItems?: (testCase: TestCase, actionTestCases: TestCase[]) => ContextMenuItem[];
    cloneDisabled?: boolean;
    deleteDisabled?: boolean;
    selectedIds?: Set<string>;
    onSelectRow?: (id: string) => void;
    detailingIds?: Set<string>;
    enrichmentStates?: Map<string, TestCaseEnrichmentState>;
    onFieldUpdateSuccess?: () => void;
}

// Конфигурация статусов для отображения
const statusConfig: Record<EnrichmentStatus, {
  icon: React.ReactNode;
  label: string;
  color: string;
  borderClass: string;
}> = {
  idle: {
    icon: null,
    label: 'Ожидает',
    color: 'hsl(var(--muted-foreground))',
    borderClass: '',
  },
  queued: {
    icon: <Clock size={14} />,
    label: 'В очереди',
    color: 'hsl(var(--muted-foreground))',
    borderClass: styles.queued,
  },
  processing: {
    icon: <Loader2 size={14} className={styles.statusIconSpin} />,
    label: 'В обработке',
    color: 'hsl(var(--primary))',
    borderClass: styles.processing,
  },
  paused: {
    icon: <Pause size={14} />,
    label: 'На паузе',
    color: 'hsl(var(--warning))',
    borderClass: '',
  },
  completed: {
    icon: <CheckCircle2 size={14} />,
    label: 'Завершено',
    color: 'hsl(142 76% 36%)',
    borderClass: styles.completed,
  },
  failed: {
    icon: <XCircle size={14} />,
    label: 'Ошибка',
    color: 'hsl(0 84% 60%)',
    borderClass: styles.failed,
  },
};

export const TestCasesGrid: React.FC<TestCasesGridProps> = ({
    testCases,
    onEdit,
    onClone,
    onDelete,
    onBulkClone,
    onBulkDelete,
    getAdditionalContextMenuItems,
    cloneDisabled,
    deleteDisabled,
    selectedIds: externalSelectedIds,
    onSelectRow: externalOnSelectRow,
    detailingIds,
    enrichmentStates,
    onFieldUpdateSuccess,
}) => {
    // Ref для контейнера grid
    const gridContainerRef = useRef<HTMLDivElement>(null);
    
    // Внутреннее состояние выделения (если внешнее не предоставлено)
    const [internalSelectedIds, setInternalSelectedIds] = useState<Set<string>>(new Set());
    
    // Используем внешнее или внутреннее состояние выделения
    const selectedIds = externalSelectedIds ?? internalSelectedIds;
    
    // Обработчики действий
    const handleEdit = useCallback((tc: TestCase) => {
        onEdit(tc);
    }, [onEdit]);

    const handleClone = useCallback((tc: TestCase) => {
        onClone?.(tc);
    }, [onClone]);

    const handleDelete = useCallback((tc: TestCase) => {
        onDelete?.(tc);
    }, [onDelete]);

    // Загрузка цен токенов из конфигурации сервера
    const [tokenCosts, setTokenCosts] = useState<TokenCosts | null>(null);
    
    useEffect(() => {
        getTokenCosts()
            .then(setTokenCosts)
            .catch(err => console.warn('Не удалось загрузить стоимость токенов:', err));
    }, []);

    // Обработчик быстрого обновления полей
    const handleFieldUpdate = useCallback(async (testCaseId: string, field: 'type' | 'priority' | 'status', value: string) => {
        await quickUpdateTestCase(testCaseId, { field, value });
    }, []);

    // Глобальное состояние сортировки из store
    const storeSortField = useTestCasesStore((state) => state.sortField);
    const storeSortDesc = useTestCasesStore((state) => state.sortDesc);
    const setSortedTestCaseIds = useTestCasesStore((state) => state.setSortedTestCaseIds);

    // Сортировка тест-кейсов - используем глобальное состояние сортировки
    const sortedTestCases = useMemo(() => {
        return [...testCases].sort((a, b) => {
            let valA: unknown = a[storeSortField as keyof TestCase];
            let valB: unknown = b[storeSortField as keyof TestCase];

            // Handle date fields
            if (storeSortField === 'createdAt' || storeSortField === 'updatedAt') {
                valA = new Date(valA as string).getTime();
                valB = new Date(valB as string).getTime();
            }

            // Handle steps field (sort by array length)
            if (storeSortField === 'steps') {
                valA = (valA as TestCaseStep[])?.length ?? 0;
                valB = (valB as TestCaseStep[])?.length ?? 0;
            }

            // Handle tokens field (sort by total tokens)
            if (storeSortField === 'tokens') {
                const inputA = a.inputTokens ?? 0;
                const outputA = a.outputTokens ?? 0;
                const inputB = b.inputTokens ?? 0;
                const outputB = b.outputTokens ?? 0;
                valA = inputA + outputA;
                valB = inputB + outputB;
            }

            // Handle generationDuration field (sort by duration in ms)
            if (storeSortField === 'generationDuration') {
                valA = a.generationDurationMs ?? 0;
                valB = b.generationDurationMs ?? 0;
            }

            // Handle progress field (sort by progress percentage)
            if (storeSortField === 'progress') {
                valA = a.progress ?? 0;
                valB = b.progress ?? 0;
            }

            // Handle string comparison (case insensitive)
            if (typeof valA === 'string' && typeof valB === 'string') {
                valA = valA.toLowerCase();
                valB = valB.toLowerCase();
            }

            if (valA < valB) return storeSortDesc ? 1 : -1;
            if (valA > valB) return storeSortDesc ? -1 : 1;
            return 0;
        });
    }, [testCases, storeSortField, storeSortDesc]);

    // Сохраняем отсортированные ID в store для навигации
    useEffect(() => {
        const sortedIds = sortedTestCases.map(tc => tc.id);
        setSortedTestCaseIds(sortedIds);
    }, [sortedTestCases, setSortedTestCaseIds]);

    // Функция для обновления выделения
    const setSelectedIds = useCallback((ids: Set<string>) => {
        setInternalSelectedIds(ids);
    }, []);
    
    // Функция переключения выделения строки
    const handleSelectRow = useCallback((id: string) => {
        if (externalOnSelectRow) {
            externalOnSelectRow(id);
        } else {
            setInternalSelectedIds(prev => {
                const next = new Set(prev);
                if (next.has(id)) {
                    next.delete(id);
                } else {
                    next.add(id);
                }
                return next;
            });
        }
    }, [externalOnSelectRow]);
    
    // Используем хук для обработки выделения (drag selection)
    const {
        handleMouseDown: handleCardMouseDown,
        handleMouseEnter: handleCardMouseEnter,
        handleMouseMove,
        dragState,
    } = useSelectionHandlers({
        items: sortedTestCases,
        getItemId: (tc: TestCase) => tc.id,
        selectedIds,
        onSelectIds: setSelectedIds,
        onSelectRow: externalOnSelectRow,
        containerRef: gridContainerRef,
        checkboxCellClass: styles.itemTitle, // Исключаем клики по заголовку карточки
    });
    
    const { isSelecting: isDragSelecting, hasDragged, selectionRect } = dragState;

    const hasSelectedText = useCallback(() => (
        Boolean(window.getSelection()?.toString().trim())
    ), []);

    // Формирование пунктов контекстного меню для карточки
    const getContextMenuItems = (tc: TestCase): ContextMenuItem[] => {
        const selectedTestCases = sortedTestCases.filter(item => selectedIds.has(item.id));
        const actionTestCases = selectedIds.has(tc.id) && selectedTestCases.length > 1
            ? selectedTestCases
            : [tc];
        const actionCount = actionTestCases.length;

        return [
            { label: 'Редактировать', icon: <Pencil size={14} />, onClick: () => handleEdit(tc) },
            ...(onClone ? [{
                label: actionCount > 1 ? `Клонировать (${actionCount})` : 'Клонировать',
                icon: <Copy size={14} />,
                onClick: () => actionCount > 1 && onBulkClone
                    ? onBulkClone(actionTestCases)
                    : actionTestCases.forEach(handleClone),
                disabled: cloneDisabled,
            }] : []),
            {
                label: actionCount > 1 ? `Удалить (${actionCount})` : 'Удалить',
                icon: <Trash2 size={14} />,
                onClick: () => actionCount > 1 && onBulkDelete
                    ? onBulkDelete(actionTestCases)
                    : actionTestCases.forEach(handleDelete),
                danger: true,
                disabled: deleteDisabled,
            },
            ...(getAdditionalContextMenuItems?.(tc, actionTestCases) ?? []),
        ];
    };

    const formatDate = (dateString: string) => {
        const date = new Date(dateString);
        const day = date.getDate().toString().padStart(2, '0');
        const month = (date.getMonth() + 1).toString().padStart(2, '0');
        const year = date.getFullYear();
        const hours = date.getHours().toString().padStart(2, '0');
        const minutes = date.getMinutes().toString().padStart(2, '0');
        return `${day}.${month}.${year} ${hours}:${minutes}`;
    };

    return (
        <div 
            ref={gridContainerRef}
            className={`${styles.gridContainer} ${isDragSelecting ? tableStyles.dragSelecting : ''}`}
            onMouseMove={handleMouseMove}
        >
            <StorybookScrollArea
                rootClassName={styles.gridScrollRoot}
                className={styles.gridScroll}
            >
                <div className={styles.grid}>
                {sortedTestCases.map((tc) => {
                    const enrichmentState = enrichmentStates?.get(tc.id);
                    // Для сохранённых состояний (isPersisted) не показываем статус completed - это вызывает мигание рамки при F5
                    const status = enrichmentState?.isPersisted ? 'idle' : (enrichmentState?.status ?? 'idle');
                    const config = statusConfig[status];
                    
                    return (
                        <ContextMenu
                            key={tc.id}
                            items={getContextMenuItems(tc)}
                            trigger="contextmenu"
                        >
                            <div
                                className={`${styles.itemCard} ${styles.openAiTileCard} ${config.borderClass} ${selectedIds?.has(tc.id) ? styles.selected : ''} ${detailingIds?.has(tc.id) ? styles.detailing : ''}`}
                                onMouseDown={handleCardMouseDown(tc.id)}
                                onMouseEnter={handleCardMouseEnter(tc.id)}
                                onClick={(e) => {
                                    // Если был drag, игнорируем клик
                                    if (hasDragged) {
                                        e.preventDefault();
                                        return;
                                    }
                                    if (hasSelectedText()) {
                                        return;
                                    }
                                    // Ctrl+ЛКМ - открываем в новой вкладке
                                    if (e.ctrlKey || e.metaKey) {
                                        e.preventDefault();
                                        window.open(`/tms/${tc.id}/edit`, '_blank');
                                        return;
                                    }
                                    handleSelectRow(tc.id);
                                }}
                                onAuxClick={(e) => {
                                    // Нажатие колесика мыши (button === 1) - открываем в новой вкладке
                                    if (e.button === 1) {
                                        e.preventDefault();
                                        e.stopPropagation();
                                        window.open(`/tms/${tc.id}/edit`, '_blank');
                                    }
                                }}
                            >
                                <div className={styles.itemContent}>
                            <div className={styles.itemHeader}>
                                <div className={styles.titleRow}>
                                    {status !== 'idle' && (
                                        <span 
                                            className={styles.statusIcon} 
                                            style={{ color: config.color }}
                                            title={config.label}
                                        >
                                            {config.icon}
                                        </span>
                                    )}
                                    <h4 
                                        className={styles.itemTitle}
                                        onClick={(e) => {
                                            if (hasSelectedText()) {
                                                e.stopPropagation();
                                                return;
                                            }
                                            e.preventDefault();
                                            e.stopPropagation();
                                            // Ctrl+ЛКМ - открываем в новой вкладке
                                            if (e.ctrlKey || e.metaKey) {
                                                window.open(`/tms/${tc.id}/edit`, '_blank');
                                                return;
                                            }
                                            onEdit(tc);
                                        }}
                                        onMouseDown={(e) => {
                                            // Предотвращаем autoscroll при нажатии колесика
                                            if (e.button === 1) {
                                                e.preventDefault();
                                            }
                                        }}
                                        onAuxClick={(e) => {
                                            // Нажатие колесика мыши (button === 1) - открываем в новой вкладке
                                            if (e.button === 1) {
                                                e.preventDefault();
                                                e.stopPropagation();
                                                window.open(`/tms/${tc.id}/edit`, '_blank');
                                            }
                                        }}
                                        title={tc.title}
                                    >
                                        {tc.title}
                                    </h4>
                                </div>
                                {enrichmentState?.message && status !== 'idle' && (
                                    <div className={styles.enrichmentMessage} style={{ color: config.color }}>
                                        {enrichmentState.message}
                                    </div>
                                )}
                                <div
                                    className={styles.itemActionMenu}
                                    onMouseDown={(e) => e.stopPropagation()}
                                    onClick={(e) => e.stopPropagation()}
                                >
                                    <RowActionsMenu
                                        onEdit={() => handleEdit(tc)}
                                        onClone={onClone ? () => handleClone(tc) : undefined}
                                        onDelete={onDelete ? () => handleDelete(tc) : undefined}
                                    />
                                </div>
                                <div className={styles.itemTags}>
                                    <InlineEditableField
                                        testCaseId={tc.id}
                                        field="type"
                                        value={tc.type}
                                        onUpdate={handleFieldUpdate}
                                        onSuccess={onFieldUpdateSuccess}
                                    />
                                    <InlineEditableField
                                        testCaseId={tc.id}
                                        field="priority"
                                        value={tc.priority}
                                        onUpdate={handleFieldUpdate}
                                        onSuccess={onFieldUpdateSuccess}
                                    />
                                    <InlineEditableField
                                        testCaseId={tc.id}
                                        field="status"
                                        value={tc.status}
                                        onUpdate={handleFieldUpdate}
                                        onSuccess={onFieldUpdateSuccess}
                                    />
                                </div>
                            </div>
                            
                            {tc.description && (
                                <p className={styles.itemDescription}>{tc.description}</p>
                            )}
                            
                            {tc.steps.length > 0 && (
                                <div className={styles.stepsSection}>
                                    <div className={styles.stepsList}>
                                        {tc.steps.slice(0, 3).map((step, stepIndex) => (
                                            <div key={stepIndex} className={styles.stepItem}>
                                                <span className={styles.stepNumber}>{stepIndex + 1}</span>
                                                <span className={styles.stepText}>{step.action}</span>
                                            </div>
                                        ))}
                                        {tc.steps.length > 3 && (
                                            <div className={styles.moreSteps}>
                                                +{tc.steps.length - 3} ещё
                                            </div>
                                        )}
                                    </div>
                                </div>
                            )}
                            
                            <div className={styles.itemFooter}>
                                <div className={styles.footerLeft}>
                                    <span className={styles.metaInfo}>
                                        <span className={styles.metaLabel}>ID:</span> {tc.id.substring(0, 8)}
                                    </span>
                                    <span className={styles.metaInfo}>
                                        <span className={styles.metaLabel}>Создан:</span> {formatDate(tc.createdAt)}
                                    </span>
                                    <span className={styles.metaInfo}>
                                        <span className={styles.metaLabel}>Обновлён:</span> {formatDate(tc.updatedAt)}
                                    </span>
                                    <span className={styles.metaInfo}>
                                        <span className={styles.metaLabel}>Автор:</span> {tc.createdBy}
                                    </span>
                                    <span className={styles.metaInfo}>
                                        <span className={styles.metaLabel}>Обновил:</span> {tc.updatedBy || tc.createdBy}
                                    </span>
                                    {(() => {
                                        const inputTokens = tc.inputTokens ?? 0;
                                        const outputTokens = tc.outputTokens ?? 0;
                                        const totalTokens = inputTokens + outputTokens;
                                        if (totalTokens > 0) {
                                            // Используем цены из конфигурации или дефолтные значения
                                            const inputCostPer1k = tokenCosts?.inputCostPer1k ?? 0.001;
                                            const outputCostPer1k = tokenCosts?.outputCostPer1k ?? 0.003;
                                            
                                            // Расчет стоимости в USD
                                            const inputCost = (inputTokens / 1000) * inputCostPer1k;
                                            const outputCost = (outputTokens / 1000) * outputCostPer1k;
                                            const totalCostUsd = inputCost + outputCost;
                                            
                                            const tooltipTitle = `Использование токенов: ${totalTokens}
Входные токены: ${inputTokens}
Выходные токены: ${outputTokens}

Оценка стоимости:
Общая стоимость: $${totalCostUsd.toFixed(6)}
Стоимость входных токенов: $${inputCost.toFixed(6)}
Стоимость выходных токенов: $${outputCost.toFixed(6)}`;
                                            
                                            return (
                                                <span 
                                                    className={styles.metaInfo}
                                                    title={tooltipTitle}
                                                >
                                                    <span className={styles.metaLabel}>Токены:</span> {totalTokens}
                                                </span>
                                            );
                                        }
                                        return null;
                                    })()}
                                    {(() => {
                                        const durationMs = tc.generationDurationMs ?? 0;
                                        if (durationMs > 0) {
                                            let durationText: string;
                                            if (durationMs < 1000) {
                                                durationText = `${durationMs} мс`;
                                            } else if (durationMs < 60000) {
                                                durationText = `${(durationMs / 1000).toFixed(1)} сек`;
                                            } else {
                                                const minutes = Math.floor(durationMs / 60000);
                                                const seconds = Math.round((durationMs % 60000) / 1000);
                                                durationText = `${minutes} мин ${seconds} сек`;
                                            }
                                            
                                            return (
                                                <span 
                                                    className={styles.metaInfo}
                                                    title={`Время генерации: ${durationMs} мс`}
                                                >
                                                    <span className={styles.metaLabel}>Время ген.:</span> {durationText}
                                                </span>
                                            );
                                        }
                                        return null;
                                    })()}
                                    <a
                                        href={`/tms/${tc.id}/edit?tab=steps`}
                                        className={styles.metaInfo}
                                        onClick={(e) => {
                                            if (hasSelectedText()) {
                                                e.stopPropagation();
                                                return;
                                            }
                                            if (e.ctrlKey || e.metaKey) {
                                                e.preventDefault();
                                                e.stopPropagation();
                                                window.open(`/tms/${tc.id}/edit?tab=steps`, '_blank');
                                                return;
                                            }
                                            e.preventDefault();
                                            e.stopPropagation();
                                            window.location.href = `/tms/${tc.id}/edit?tab=steps`;
                                        }}
                                        title="Открыть шаги тест-кейса"
                                    >
                                        <span className={styles.metaLabel}>Шаги:</span> {tc.steps.length}
                                    </a>
                                </div>
                            </div>
                            </div>
                        </div>
                        </ContextMenu>
                    );
                })}
                </div>
            </StorybookScrollArea>
            
            {/* Прямоугольник выделения */}
            <SelectionRect
                rect={selectionRect}
                isActive={isDragSelecting}
                hasDragged={hasDragged}
            />
        </div>
    );
};
