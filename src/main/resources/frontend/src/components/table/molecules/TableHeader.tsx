import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { cspClassName } from '../../../security/cspDynamicStyles';
import { Tooltip } from '../../Tooltip';
import type { ColumnDef, TableHeaderProps } from '../types';
import { TableCheckbox } from '../atoms/TableCheckbox';
import { TableHeaderCell } from '../atoms/TableHeaderCell';
import styles from '../styles/Table.module.css';

interface SortableHeaderCellProps<T> {
  column: ColumnDef<T>;
  canReorder: boolean;
  isFirst: boolean;
  firstColumnClassName?: string;
  isSortable: boolean;
  sorted: boolean;
  desc: boolean;
  onSort?: () => void;
  isDragging: boolean;
  onDragStart: (event: React.DragEvent<HTMLDivElement>) => void;
  onDragOver: (event: React.DragEvent<HTMLDivElement>) => void;
  onDrop: (event: React.DragEvent<HTMLDivElement>) => void;
  onDragEnd: () => void;
  onKeyboardReorder: (direction: 'up' | 'down') => void;
  canResize: boolean;
  currentWidth?: number;
  minResizeWidth: number;
  maxResizeWidth: number;
  onResize: (width: number) => void;
  onAutoFitWidth: () => void;
  onResetWidth: () => void;
  onResizeStart: () => void;
  onResizeEnd: () => void;
}

type ResizeSession = {
  pointerId: number;
  startX: number;
  startWidth: number;
};

const DEFAULT_MIN_RESIZE_WIDTH = 1;
const DEFAULT_MAX_RESIZE_WIDTH = Number.MAX_SAFE_INTEGER;

const declaredColumnWidth = (width: string): number => {
  const minMaxMatch = width.match(/minmax\(\s*(\d+(?:\.\d+)?)px\s*,/i);
  if (minMaxMatch) return Number(minMaxMatch[1]);
  const pixelMatch = width.match(/^\s*(\d+(?:\.\d+)?)px\s*$/i);
  return pixelMatch ? Number(pixelMatch[1]) : 120;
};

const clampColumnWidth = (width: number, minimum: number, maximum: number): number => (
  Math.min(maximum, Math.max(minimum, Math.round(width)))
);

const normalizedResizeBoundary = (value: number | undefined, fallback: number): number => (
  typeof value === 'number' && Number.isFinite(value)
    ? Math.max(DEFAULT_MIN_RESIZE_WIDTH, Math.round(value))
    : fallback
);

const SortableHeaderCell = <T,>({
  column,
  canReorder,
  isFirst,
  firstColumnClassName,
  isSortable,
  sorted,
  desc,
  onSort,
  isDragging,
  onDragStart,
  onDragOver,
  onDrop,
  onDragEnd,
  onKeyboardReorder,
  canResize,
  currentWidth,
  minResizeWidth,
  maxResizeWidth,
  onResize,
  onAutoFitWidth,
  onResetWidth,
  onResizeStart,
  onResizeEnd,
}: SortableHeaderCellProps<T>) => {
  const resizeSessionRef = useRef<ResizeSession | null>(null);
  const resizerRef = useRef<HTMLDivElement | null>(null);
  const removeResizeListenersRef = useRef<(() => void) | null>(null);
  const [isResizing, setIsResizing] = useState(false);
  const dragClassName = `${styles.headerDragSlot} ${
    canReorder ? styles.headerDragSlotEnabled : ''
  } ${isDragging ? styles.headerDragSlotDragging : ''} ${
    isResizing ? styles.headerDragSlotResizing : ''
  }`;

  useEffect(() => () => {
    removeResizeListenersRef.current?.();
    removeResizeListenersRef.current = null;
  }, []);

  const handleResizePointerDown = (event: React.PointerEvent<HTMLDivElement>) => {
    if (!canResize || event.button !== 0) return;
    event.preventDefault();
    event.stopPropagation();
    const headerWidth = event.currentTarget.parentElement?.getBoundingClientRect().width
      ?? currentWidth
      ?? declaredColumnWidth(column.width);
    resizeSessionRef.current = {
      pointerId: event.pointerId,
      startX: event.clientX,
      startWidth: headerWidth,
    };

    const removeResizeListeners = () => {
      window.removeEventListener('pointermove', handleWindowPointerMove);
      window.removeEventListener('pointerup', finishWindowResize);
      window.removeEventListener('pointercancel', finishWindowResize);
      removeResizeListenersRef.current = null;
    };
    const finishWindowResize = (finishEvent: PointerEvent) => {
      const session = resizeSessionRef.current;
      if (!session || session.pointerId !== finishEvent.pointerId) return;
      resizeSessionRef.current = null;
      removeResizeListeners();
      try {
        if (resizerRef.current?.hasPointerCapture?.(finishEvent.pointerId)) {
          resizerRef.current.releasePointerCapture?.(finishEvent.pointerId);
        }
      } catch {
        // The pointer can already be released when the browser finishes the gesture.
      }
      setIsResizing(false);
      onResizeEnd();
    };
    const handleWindowPointerMove = (moveEvent: PointerEvent) => {
      const session = resizeSessionRef.current;
      if (!session || session.pointerId !== moveEvent.pointerId) return;
      moveEvent.preventDefault();
      onResize(clampColumnWidth(
        session.startWidth + moveEvent.clientX - session.startX,
        minResizeWidth,
        maxResizeWidth,
      ));
    };

    removeResizeListenersRef.current?.();
    removeResizeListenersRef.current = removeResizeListeners;
    window.addEventListener('pointermove', handleWindowPointerMove, { passive: false });
    window.addEventListener('pointerup', finishWindowResize);
    window.addEventListener('pointercancel', finishWindowResize);
    try {
      event.currentTarget.setPointerCapture?.(event.pointerId);
    } catch {
      // Pointer capture is an enhancement; document-level movement is not required here.
    }
    setIsResizing(true);
    onResizeStart();
  };

  const handleResizeKeyDown = (event: React.KeyboardEvent<HTMLDivElement>) => {
    if (event.key === 'Enter') {
      event.preventDefault();
      event.stopPropagation();
      onAutoFitWidth();
      return;
    }
    if (event.key === 'Home') {
      event.preventDefault();
      event.stopPropagation();
      onResetWidth();
      return;
    }
    if (event.key !== 'ArrowLeft' && event.key !== 'ArrowRight') return;
    event.preventDefault();
    event.stopPropagation();
    const measuredWidth = event.currentTarget.parentElement?.getBoundingClientRect().width
      ?? currentWidth
      ?? declaredColumnWidth(column.width);
    const step = event.shiftKey ? 24 : 8;
    onResize(clampColumnWidth(
      measuredWidth + (event.key === 'ArrowLeft' ? -step : step),
      minResizeWidth,
      maxResizeWidth,
    ));
  };

  const handleKeyDown = (event: React.KeyboardEvent<HTMLDivElement>) => {
    if (!canReorder || !event.altKey) return;
    if (event.key !== 'ArrowLeft' && event.key !== 'ArrowRight') return;
    event.preventDefault();
    onKeyboardReorder(event.key === 'ArrowLeft' ? 'up' : 'down');
  };

  const headerContent = column.renderHeader
    ? column.renderHeader(column)
    : column.label;

  return (
    <div
      className={dragClassName}
      role="columnheader"
      aria-label={column.label}
      aria-sort={isSortable && sorted ? (desc ? 'descending' : 'ascending') : undefined}
      data-column-key={column.key}
      data-column-reorderable={canReorder ? 'true' : undefined}
      data-column-resizable={canResize ? 'true' : undefined}
      data-column-resizing={isResizing ? 'true' : undefined}
      draggable={canReorder && !isResizing || undefined}
      tabIndex={canReorder && !isSortable ? 0 : undefined}
      aria-keyshortcuts={canReorder ? 'Alt+ArrowLeft Alt+ArrowRight' : undefined}
      onDragStart={canReorder ? (event) => {
        if (resizeSessionRef.current) {
          event.preventDefault();
          event.stopPropagation();
          return;
        }
        onDragStart(event);
      } : undefined}
      onDragOver={canReorder ? onDragOver : undefined}
      onDrop={canReorder ? onDrop : undefined}
      onDragEnd={canReorder ? onDragEnd : undefined}
      onKeyDown={handleKeyDown}
    >
      <TableHeaderCell
        width={column.width}
        align={column.align}
        sortable={isSortable}
        sorted={sorted}
        desc={desc}
        isFirst={isFirst}
        className={firstColumnClassName}
        hideSortIcon={column.hideSortIcon}
        onSort={isSortable ? onSort : undefined}
      >
        {column.headerTooltip && !column.renderHeader ? (
          <Tooltip inline content={column.headerTooltip}>
            {headerContent}
          </Tooltip>
        ) : headerContent}
      </TableHeaderCell>
      {canResize && (
        <div
          ref={resizerRef}
          className={styles.columnResizer}
          role="slider"
          aria-label={`Изменить ширину столбца «${column.label}»`}
          aria-orientation="horizontal"
          aria-valuemin={minResizeWidth}
          aria-valuemax={maxResizeWidth}
          aria-valuenow={Math.round(currentWidth ?? declaredColumnWidth(column.width))}
          aria-keyshortcuts="ArrowLeft ArrowRight Enter Home"
          tabIndex={0}
          title={column.autoFitWidth === undefined
            ? `Перетащите для изменения ширины столбца «${column.label}». Двойной клик — подобрать по содержимому`
            : `Перетащите для изменения ширины столбца «${column.label}». Двойной клик — установить стандартную ширину ${Math.round(column.autoFitWidth)}px`}
          draggable={false}
          data-column-resizer="true"
          data-resizing={isResizing ? 'true' : undefined}
          onPointerDown={handleResizePointerDown}
          onClick={(event) => {
            event.preventDefault();
            event.stopPropagation();
          }}
          onDoubleClick={(event) => {
            event.preventDefault();
            event.stopPropagation();
            onAutoFitWidth();
          }}
          onKeyDown={handleResizeKeyDown}
          onDragStart={(event) => {
            event.preventDefault();
            event.stopPropagation();
          }}
        />
      )}
    </div>
  );
};

export const TableHeader = <T,>({
  columns,
  gridTemplateColumns,
  minTableWidth,
  gridClassName,
  columnWidths,
  isAllSelected,
  isIndeterminate,
  onSelectAll,
  onSort,
  sortState,
  renderColumnSettings,
  onReorderColumns,
  onResizeColumn,
  onAutoFitColumn,
  onResetColumnWidth,
  renderCheckboxHeader,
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
  const [draggedColumnKey, setDraggedColumnKey] = useState<string | null>(null);
  const suppressSortRef = useRef(false);

  const releaseSortSuppression = useCallback(() => {
    window.setTimeout(() => {
      suppressSortRef.current = false;
    }, 0);
  }, []);

  const handleDragEnd = useCallback(() => {
    setDraggedColumnKey(null);
    releaseSortSuppression();
  }, [releaseSortSuppression]);

  const handleDrop = useCallback((overKey: string) => (event: React.DragEvent<HTMLDivElement>) => {
    event.preventDefault();
    const activeKey = draggedColumnKey || event.dataTransfer.getData('text/plain');
    if (activeKey && activeKey !== overKey) {
      onReorderColumns?.(activeKey, overKey);
    }
    handleDragEnd();
  }, [draggedColumnKey, handleDragEnd, onReorderColumns]);

  const handleKeyboardReorder = useCallback((activeKey: string, direction: 'up' | 'down') => {
    const activeIndex = reorderableColumnKeys.indexOf(activeKey);
    const targetIndex = direction === 'up' ? activeIndex - 1 : activeIndex + 1;
    const targetKey = reorderableColumnKeys[targetIndex];
    if (activeIndex < 0 || !targetKey) return;
    onReorderColumns?.(activeKey, targetKey);
  }, [onReorderColumns, reorderableColumnKeys]);

  const handleSort = useCallback((key: string) => {
    if (!suppressSortRef.current) onSort?.(key);
  }, [onSort]);
  
  // Найти первую колонку с данными (после чекбокса)
  const firstDataColumnKey = visibleColumns.find(col => col.key !== 'checkbox')?.key;

  return (
    <div
          data-table-header="true"
          className={gridClassName
            ? `${styles.headerGrid} ${gridClassName}`
            : cspClassName(
              { gridTemplateColumns, width: minTableWidth },
              styles.headerGrid,
            )}
          role="row"
        >
          {visibleColumns.map((col) => {
        if (col.key === 'checkbox') {
          return (
            <div
              key={col.key}
              className={`${styles.headerCell} ${styles.checkboxCell} ${styles.headerCheckboxCell}`}
              role="columnheader"
              aria-label="Выбор строк"
            >
              {renderCheckboxHeader
                ? renderCheckboxHeader()
                : onSelectAll && (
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
              aria-label="Действия со строкой"
            >
              {renderColumnSettings?.()}
            </div>
          );
        }

        const isSortable = col.sortable && Boolean(onSort);
        const canResize = Boolean(onResizeColumn && col.resizable !== false);
        const defaultResizeWidth = declaredColumnWidth(col.width);
        const minimumResizeWidth = normalizedResizeBoundary(
          col.minResizeWidth,
          DEFAULT_MIN_RESIZE_WIDTH,
        );
        const maximumResizeWidth = Math.max(
          minimumResizeWidth,
          normalizedResizeBoundary(col.maxResizeWidth, DEFAULT_MAX_RESIZE_WIDTH),
        );

        return (
          <SortableHeaderCell
            key={col.key}
            column={col}
            canReorder={canReorder}
            sorted={sortState?.field === col.key}
            desc={sortState?.field === col.key ? sortState.desc : true}
            isFirst={hasCheckboxColumn && col.key === firstDataColumnKey}
            firstColumnClassName={!hasCheckboxColumn && col.key === firstDataColumnKey
              ? styles.headerCellFirstNoCheckbox
              : undefined}
            isSortable={isSortable}
            onSort={isSortable ? () => handleSort(col.key) : undefined}
            isDragging={draggedColumnKey === col.key}
            onDragStart={(event) => {
              suppressSortRef.current = true;
              setDraggedColumnKey(col.key);
              event.dataTransfer.effectAllowed = 'move';
              event.dataTransfer.setData('text/plain', col.key);
            }}
            onDragOver={(event) => {
              if (draggedColumnKey && draggedColumnKey !== col.key) {
                event.preventDefault();
                event.dataTransfer.dropEffect = 'move';
              }
            }}
            onDrop={handleDrop(col.key)}
            onDragEnd={handleDragEnd}
            onKeyboardReorder={direction => handleKeyboardReorder(col.key, direction)}
            canResize={canResize}
            currentWidth={columnWidths?.[col.key]}
            minResizeWidth={minimumResizeWidth}
            maxResizeWidth={maximumResizeWidth}
            onResize={width => onResizeColumn?.(col.key, width)}
            onAutoFitWidth={() => {
              if (onAutoFitColumn) {
                onAutoFitColumn(
                  col.key,
                  minimumResizeWidth,
                  maximumResizeWidth,
                );
                return;
              }
              onResetColumnWidth?.(col.key);
            }}
            onResetWidth={() => onResetColumnWidth?.(col.key)}
            onResizeStart={() => {
              suppressSortRef.current = true;
              setDraggedColumnKey(null);
            }}
            onResizeEnd={releaseSortSuppression}
          />
        );
          })}
    </div>
  );
};

export default TableHeader;
