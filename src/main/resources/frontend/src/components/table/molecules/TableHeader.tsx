import { useCallback, useMemo, useRef } from 'react';
import type { CSSProperties } from 'react';
import {
  closestCenter,
  DndContext,
  PointerSensor,
  useSensor,
  useSensors,
} from '@dnd-kit/core';
import type { DragEndEvent, Modifier } from '@dnd-kit/core';
import {
  horizontalListSortingStrategy,
  SortableContext,
  useSortable,
} from '@dnd-kit/sortable';
import { CSS } from '@dnd-kit/utilities';
import type { ColumnDef, TableHeaderProps } from '../types';
import { TableCheckbox } from '../atoms/TableCheckbox';
import { TableHeaderCell } from '../atoms/TableHeaderCell';
import styles from '../styles/Table.module.css';

const restrictToHorizontalAxis: Modifier = ({ transform }) => ({
  ...transform,
  y: 0,
});
const HEADER_SORT_MODIFIERS: Modifier[] = [restrictToHorizontalAxis];

interface SortableHeaderCellProps<T> {
  column: ColumnDef<T>;
  canReorder: boolean;
  isFirst: boolean;
  isSortable: boolean;
  sorted: boolean;
  desc: boolean;
  onSort?: () => void;
}

const SortableHeaderCell = <T,>({
  column,
  canReorder,
  isFirst,
  isSortable,
  sorted,
  desc,
  onSort,
}: SortableHeaderCellProps<T>) => {
  const {
    isDragging,
    listeners,
    setNodeRef,
    transform,
    transition,
  } = useSortable({ id: column.key, disabled: !canReorder });
  const style: CSSProperties = {
    transform: CSS.Transform.toString(transform),
    transition,
  };

  return (
    <div
      ref={setNodeRef}
      className={`${styles.headerDragSlot} ${
        canReorder ? styles.headerDragSlotEnabled : ''
      } ${isDragging ? styles.headerDragSlotDragging : ''}`}
      style={style}
      data-column-key={column.key}
      data-column-reorderable={canReorder ? 'true' : undefined}
      {...(canReorder ? listeners : {})}
    >
      <TableHeaderCell
        width={column.width}
        align={column.align}
        sortable={isSortable}
        sorted={sorted}
        desc={desc}
        isFirst={isFirst}
        hideSortIcon={column.hideSortIcon}
        onSort={isSortable ? onSort : undefined}
      >
        {column.renderHeader ? column.renderHeader(column) : column.label}
      </TableHeaderCell>
    </div>
  );
};

export const TableHeader = <T,>({
  columns,
  gridTemplateColumns,
  minTableWidth,
  isAllSelected,
  isIndeterminate,
  onSelectAll,
  onSort,
  sortState,
  renderColumnSettings,
  onReorderColumns,
}: TableHeaderProps<T>) => {
  const safeColumns = columns ?? [];
  const visibleColumns = safeColumns.filter(col => col.visible).sort((a, b) => a.order - b.order);
  const hasCheckboxColumn = visibleColumns.some(col => col.key === 'checkbox');
  const reorderableColumnKeys = useMemo(
    () => visibleColumns
      .filter(column => column.key !== 'checkbox' && column.key !== 'actions')
      .map(column => column.key),
    [visibleColumns],
  );
  const canReorder = Boolean(onReorderColumns && reorderableColumnKeys.length > 1);
  const sensors = useSensors(
    useSensor(PointerSensor, { activationConstraint: { distance: 6 } }),
  );
  const suppressSortRef = useRef(false);

  const releaseSortSuppression = useCallback(() => {
    window.setTimeout(() => {
      suppressSortRef.current = false;
    }, 0);
  }, []);

  const handleDragEnd = useCallback((event: DragEndEvent) => {
    const { active, over } = event;
    if (over && active.id !== over.id) {
      onReorderColumns?.(String(active.id), String(over.id));
    }
    releaseSortSuppression();
  }, [onReorderColumns, releaseSortSuppression]);

  const handleSort = useCallback((key: string) => {
    if (!suppressSortRef.current) onSort?.(key);
  }, [onSort]);
  
  // Найти первую колонку с данными (после чекбокса)
  const firstDataColumnKey = visibleColumns.find(col => col.key !== 'checkbox')?.key;

  return (
    <DndContext
      sensors={sensors}
      collisionDetection={closestCenter}
      modifiers={HEADER_SORT_MODIFIERS}
      onDragStart={() => {
        suppressSortRef.current = true;
      }}
      onDragCancel={releaseSortSuppression}
      onDragEnd={handleDragEnd}
    >
      <SortableContext
        items={reorderableColumnKeys}
        strategy={horizontalListSortingStrategy}
      >
        <div
          data-table-header="true"
          className={styles.headerGrid}
          style={{ gridTemplateColumns, width: minTableWidth }}
          role="row"
        >
          {visibleColumns.map((col) => {
        if (col.key === 'checkbox') {
          return (
            <div
              key={col.key}
              className={`${styles.headerCell} ${styles.checkboxCell} ${styles.headerCheckboxCell}`}
              role="columnheader"
            >
              {onSelectAll && (
                <TableCheckbox
                  checked={isAllSelected}
                  indeterminate={isIndeterminate}
                  ariaLabel={isAllSelected ? 'Снять выбор со всех строк' : 'Выбрать все строки'}
                  onChange={onSelectAll}
                />
              )}
            </div>
          );
        }

        if (col.key === 'actions') {
          return (
            <div
              key={col.key}
              className={`${styles.headerCell} ${styles.headerCellActions}`}
              role="columnheader"
            >
              {renderColumnSettings?.()}
            </div>
          );
        }

        const isSortable = col.sortable && Boolean(onSort);

        return (
          <SortableHeaderCell
            key={col.key}
            column={col}
            canReorder={canReorder}
            sorted={sortState?.field === col.key}
            desc={sortState?.field === col.key ? sortState.desc : true}
            isFirst={hasCheckboxColumn && col.key === firstDataColumnKey}
            isSortable={isSortable}
            onSort={isSortable ? () => handleSort(col.key) : undefined}
          />
        );
          })}
        </div>
      </SortableContext>
    </DndContext>
  );
};

export default TableHeader;
