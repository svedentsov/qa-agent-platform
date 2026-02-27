import React, { FC, useCallback } from 'react';
import { Loader2, ChevronUp, ChevronDown, Play } from 'lucide-react';
import { UnifiedItem, SortBy, SortDirection } from '../types';
import { UnifiedRow } from './UnifiedRow';
import styles from '../KnowledgeBase.module.css';

interface DataGridProps {
    items: UnifiedItem[];
    selectedIds: Set<string>;
    sortBy: SortBy;
    sortDirection: SortDirection;
    isLoading: boolean;
    searchTerm: string;
    onSort: (column: SortBy) => void;
    onSelectAll: () => void;
    onSelectRow: (id: string) => void;
    onEdit: (item: UnifiedItem) => void;
    onView: (item: UnifiedItem) => void;
    onDelete: (item: UnifiedItem) => void;
    onGenerateTests?: (item: UnifiedItem) => void;
    onLinkToProject?: (item: UnifiedItem) => void;
}

export const DataGrid: FC<DataGridProps> = ({
    items,
    selectedIds,
    sortBy,
    sortDirection,
    isLoading,
    searchTerm,
    onSort,
    onSelectAll,
    onSelectRow,
    onEdit,
    onView,
    onDelete,
    onGenerateTests,
    onLinkToProject
}) => {
    const isIndeterminate = selectedIds.size > 0 && selectedIds.size < items.length;
    const isAllSelected = items.length > 0 && selectedIds.size === items.length;

    const headerCheckboxRef = useCallback((node: HTMLInputElement | null) => {
        if (node) node.indeterminate = isIndeterminate;
    }, [isIndeterminate]);

    return (
        <div className={`${styles.listWrapper} customScrollbar`}>
            <div role="grid" className={styles.grid} style={{ gridTemplateColumns: '44px minmax(100px, 1fr) minmax(150px, 2fr) 100px 120px 60px 50px' }}>
                <div role="row" className={styles.headerRow}>
                    <div role="columnheader" className={`${styles.headerCell} ${styles.checkboxCell}`}>
                        <input ref={headerCheckboxRef} type="checkbox" className={styles.checkbox} checked={isAllSelected} onChange={onSelectAll} />
                    </div>
                    <div role="columnheader" className={`${styles.headerCell} ${styles.sortableHeader}`} onClick={() => onSort('name')}>
                        <span>Название</span>{sortBy === 'name' && (sortDirection === 'asc' ? <ChevronUp size={14} /> : <ChevronDown size={14} />)}
                    </div>
                    <div role="columnheader" className={styles.headerCell}>Содержимое / Тип</div>
                    <div role="columnheader" className={`${styles.headerCell} ${styles.sortableHeader}`} onClick={() => onSort('size')}>
                        <span>Размер</span>{sortBy === 'size' && (sortDirection === 'asc' ? <ChevronUp size={14} /> : <ChevronDown size={14} />)}
                    </div>
                    <div role="columnheader" className={`${styles.headerCell} ${styles.sortableHeader}`} onClick={() => onSort('date')}>
                        <span>Изменен</span>{sortBy === 'date' && (sortDirection === 'asc' ? <ChevronUp size={14} /> : <ChevronDown size={14} />)}
                    </div>
                    <div role="columnheader" className={styles.headerCell}>Статус</div>
                    <div role="columnheader" className={styles.headerCell}></div>
                </div>
                {isLoading ? <div className={styles.centered}><Loader2 className="animate-spin" size={32} /></div> :
                    items.length > 0 ? items.map(item => (
                        <UnifiedRow
                            key={`${item.type}-${item.id}`}
                            item={item}
                            isSelected={selectedIds.has(item.id)}
                            onSelect={(e) => { e.stopPropagation(); onSelectRow(item.id); }}
                            onClick={() => item.type === 'page' ? onEdit(item) : onView(item)}
                            onEdit={() => onEdit(item)}
                            onDelete={() => onDelete(item)}
                            onView={() => onView(item)}
                            onGenerateTests={onGenerateTests ? () => onGenerateTests(item) : undefined}
                            onLinkToProject={onLinkToProject}
                        />
                    )) : <div className={styles.centered}>{searchTerm ? 'Ничего не найдено' : 'База знаний пуста'}</div>}
            </div>
        </div>
    );
};
