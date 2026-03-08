import React, { useCallback } from 'react';
import { Pencil, Copy, Trash2 } from 'lucide-react';
import { TestCase, TestTypeLabels, PriorityLabels } from '../types';
import { StatusBadge } from './StatusBadge';
import { ContextMenu, ContextMenuItem } from '../../../components/table/atoms/ContextMenu';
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

    // Формирование пунктов контекстного меню для карточки
    const getContextMenuItems = (tc: TestCase): ContextMenuItem[] => [
        { label: 'Редактировать', icon: <Pencil size={14} />, onClick: () => handleEdit(tc) },
        ...(onClone ? [{ label: 'Клонировать', icon: <Copy size={14} />, onClick: () => handleClone(tc) }] : []),
        { label: 'Удалить', icon: <Trash2 size={14} />, onClick: () => handleDelete(tc), danger: true },
    ];

    const getTypeLabel = (type: string) => {
        return TestTypeLabels[type as keyof typeof TestTypeLabels] || type;
    };

    const getPriorityLabel = (priority: string) => {
        return PriorityLabels[priority as keyof typeof PriorityLabels] || priority;
    };

    const getPriorityClass = (priority: string) => {
        switch (priority) {
            case 'HIGH': return styles.priorityHigh;
            case 'MEDIUM': return styles.priorityMedium;
            case 'LOW': return styles.priorityLow;
            default: return '';
        }
    };

    const getTypeClass = (type: string) => {
        switch (type) {
            case 'POSITIVE': return styles.typePositive;
            case 'NEGATIVE': return styles.typeNegative;
            case 'EDGE_CASE': return styles.typeEdgeCase;
            default: return '';
        }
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
                                    <span className={`${styles.typeBadge} ${getTypeClass(tc.type)}`}>
                                        {getTypeLabel(tc.type)}
                                    </span>
                                    <span className={`${styles.priorityBadge} ${getPriorityClass(tc.priority)}`}>
                                        {getPriorityLabel(tc.priority)}
                                    </span>
                                    <span className={styles.statusBadge}>
                                        <StatusBadge status={tc.status} />
                                    </span>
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
