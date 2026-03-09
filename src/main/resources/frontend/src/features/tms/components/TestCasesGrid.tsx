import React, { useCallback, useState, useEffect } from 'react';
import { Pencil, Copy, Trash2 } from 'lucide-react';
import { TestCase } from '../types';
import { StatusBadge } from './StatusBadge';
import { ContextMenu, ContextMenuItem } from '../../../components/table/atoms/ContextMenu';
import { getTokenCosts, TokenCosts } from '../api/testCaseApi';
import styles from './TestCasesGrid.module.css';

interface TestCasesGridProps {
    testCases: TestCase[];
    onEdit: (testCase: TestCase) => void;
    onClone?: (testCase: TestCase) => void;
    onDelete?: (testCase: TestCase) => void;
    selectedIds?: Set<string>;
    onSelectRow?: (id: string) => void;
    detailingIds?: Set<string>;
}

export const TestCasesGrid: React.FC<TestCasesGridProps> = ({
    testCases,
    onEdit,
    onClone,
    onDelete,
    selectedIds,
    onSelectRow,
    detailingIds,
}) => {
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
            .catch(err => console.warn('Failed to load token costs:', err));
    }, []);

    // Формирование пунктов контекстного меню для карточки
    const getContextMenuItems = (tc: TestCase): ContextMenuItem[] => [
        { label: 'Редактировать', icon: <Pencil size={14} />, onClick: () => handleEdit(tc) },
        ...(onClone ? [{ label: 'Клонировать', icon: <Copy size={14} />, onClick: () => handleClone(tc) }] : []),
        { label: 'Удалить', icon: <Trash2 size={14} />, onClick: () => handleDelete(tc), danger: true },
    ];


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
        <div className={styles.gridContainer}>
            <div className={styles.grid}>
                {testCases.map((tc) => {
                    const isDetailing = detailingIds?.has(tc.id);
                    return (
                    <ContextMenu
                        key={tc.id}
                        items={getContextMenuItems(tc)}
                        trigger="contextmenu"
                    >
                        <div
                            className={`${styles.itemCard} ${isDetailing ? styles.detailing : ''} ${selectedIds?.has(tc.id) ? styles.selected : ''}`}
                            onClick={() => onSelectRow?.(tc.id)}
                        >
                            <div className={styles.itemContent}>
                            <div className={styles.itemHeader}>
                                <h4 
                                    className={styles.itemTitle}
                                    onClick={(e) => {
                                        e.stopPropagation();
                                        // Ctrl+ЛКМ или средняя кнопка - открываем в новой вкладке
                                        if (e.ctrlKey || e.metaKey || e.button === 1) {
                                            window.open(`/tms/${tc.id}/edit`, '_blank');
                                        } else {
                                            onEdit(tc);
                                        }
                                    }}
                                    onMouseDown={(e) => {
                                        // Средняя кнопка мыши (button === 1)
                                        if (e.button === 1) {
                                            e.preventDefault();
                                            window.open(`/tms/${tc.id}/edit`, '_blank');
                                        }
                                    }}
                                    title={tc.title}
                                >
                                    {tc.title}
                                </h4>
                                <div className={styles.itemTags}>
                                    <StatusBadge status={tc.type} type="type" />
                                    <StatusBadge status={tc.priority} type="priority" />
                                    <StatusBadge status={tc.status} type="status" />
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
                                                <span className={styles.stepText}>{step.step}</span>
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
                                </div>
                                <div className={styles.footerRight}>
                                    <span className={styles.stepsCount}>
                                        {tc.steps.length} {tc.steps.length === 1 ? 'шаг' : tc.steps.length > 1 && tc.steps.length < 5 ? 'шага' : 'шагов'}
                                    </span>
                                </div>
                            </div>
                            </div>
                        </div>
                    </ContextMenu>
                    );
                })}
            </div>
        </div>
    );
};
