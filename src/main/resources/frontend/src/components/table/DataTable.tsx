import React, { useMemo, useCallback, useState, useRef, useEffect } from 'react';
import { createPortal } from 'react-dom';
import {
  type ColumnDef,
  DataTableProps,
  DEFAULT_TABLE_PAGE_SIZE,
  TABLE_PAGE_SIZE_OPTIONS,
} from './types';
import { naturalSortCompare } from '../../utils/formatters';
import { TableHeader } from './molecules/TableHeader';
import { TableRow } from './molecules/TableRow';
import { TableColumnSettings } from './molecules/TableColumnSettings';
import { TablePagination } from './molecules/TablePagination';
import { TableToolbarButton } from '../table-toolbar';
import { type SelectionRect, useDragSelection } from './hooks/useDragSelection';
import { StorybookScrollArea } from '../scroll/organisms/StorybookScrollArea';
import {
  getOrderedDataColumnKeys,
  reorderColumnKeys,
} from './columnOrder';
import styles from './styles/Table.module.css';

const extractMinTrackWidth = (width: string): number => {
  const minMaxMatch = width.match(/minmax\(\s*(\d+(?:\.\d+)?)px\s*,/i);
  if (minMaxMatch) {
    return Number(minMaxMatch[1]);
  }

  const pxMatch = width.match(/^\s*(\d+(?:\.\d+)?)px\s*$/i);
  if (pxMatch) {
    return Number(pxMatch[1]);
  }

  // Fallback for flexible tracks (fr/auto/etc): keep a practical minimum.
  return 120;
};

export const STRETCHED_TABLE_COLUMN_THRESHOLD = 5;

const isStructuralColumn = (key: string): boolean => (
  key === 'checkbox' || key === 'actions'
);

const stretchTrackWidth = (width: string): string => {
  if (/\bfr\s*\)?\s*$/i.test(width)) return width;
  return `minmax(${extractMinTrackWidth(width)}px, 1fr)`;
};

const PIXELS_PER_WHEEL_LINE = 16;

const normalizeVerticalWheelDelta = (
  event: WheelEvent,
  pageSize: number,
): number => {
  if (event.deltaMode === WheelEvent.DOM_DELTA_LINE) {
    return event.deltaY * PIXELS_PER_WHEEL_LINE;
  }
  if (event.deltaMode === WheelEvent.DOM_DELTA_PAGE) {
    return event.deltaY * pageSize;
  }
  return event.deltaY;
};

const canConsumeVerticalDelta = (
  element: HTMLElement,
  delta: number,
): boolean => {
  const overflowY = window.getComputedStyle(element).overflowY;
  if (!/(auto|scroll|overlay)/.test(overflowY)) return false;

  const maxScrollTop = element.scrollHeight - element.clientHeight;
  if (maxScrollTop <= 1) return false;
  return delta < 0
    ? element.scrollTop > 0
    : element.scrollTop < maxScrollTop;
};

const findVerticalScrollHost = (
  element: HTMLElement | null,
  delta: number,
): HTMLElement | null => {
  let current = element?.parentElement ?? null;

  while (current && current !== document.body) {
    if (canConsumeVerticalDelta(current, delta)) return current;
    current = current.parentElement;
  }

  const documentScroller = document.scrollingElement;
  return documentScroller instanceof HTMLElement
    && canConsumeVerticalDelta(documentScroller, delta)
    ? documentScroller
    : null;
};

type SelectionUpdater = Set<string> | ((current: Set<string>) => Set<string>);

export const DataTable = <T,>({
  data,
  columns,
  getItemId,
  ariaLabel,
  generationRow,
  onEdit,
  onClone,
  onDelete,
  onBulkClone,
  onBulkDelete,
  getAdditionalContextMenuItems,
  cloneDisabled,
  deleteDisabled,
  onAuxClick,
  onRowClick,
  selectedIds: externalSelectedIds,
  onSelectRow,
  onSelectAll,
  onSelectIds,
  isAllSelected: externalIsAllSelected,
  isIndeterminate: externalIsIndeterminate,
  sortState,
  onSort,
  onMoveColumn,
  renderActions,
  renderColumnSettings,
  columnSettings,
  pagination,
  grouping,
  paginationClassName,
  isLoading = false,
  emptyMessage = 'Данные не найдены',
  className = '',
  compact = false,
  routeVerticalWheelToAncestor = false,
  detailingIds,
  processingIds,
}: DataTableProps<T>) => {
  const activeSortState = sortState ?? { field: '', desc: true };
  const paginationEnabled = pagination !== false;
  const pageSizeOptions = pagination === false
    ? TABLE_PAGE_SIZE_OPTIONS
    : pagination?.pageSizeOptions ?? TABLE_PAGE_SIZE_OPTIONS;
  const requestedInitialPageSize = pagination === false
    ? DEFAULT_TABLE_PAGE_SIZE
    : pagination?.initialPageSize ?? DEFAULT_TABLE_PAGE_SIZE;
  const initialPageSize = requestedInitialPageSize === 'all'
    ? Number.MAX_SAFE_INTEGER
    : requestedInitialPageSize;
  const [currentPage, setCurrentPage] = useState(1);
  const [pageSize, setPageSize] = useState(initialPageSize);
  const controlledMoveColumn = onMoveColumn ?? columnSettings?.onMoveColumn;
  const sourceDataColumnOrder = useMemo(
    () => getOrderedDataColumnKeys(columns),
    [columns],
  );
  const sourceDataColumnOrderSignature = sourceDataColumnOrder.join('\u0001');
  const [localDataColumnOrder, setLocalDataColumnOrder] = useState<string[]>(
    sourceDataColumnOrder,
  );

  useEffect(() => {
    if (!controlledMoveColumn) {
      setLocalDataColumnOrder(
        sourceDataColumnOrderSignature
          ? sourceDataColumnOrderSignature.split('\u0001')
          : [],
      );
    }
  }, [controlledMoveColumn, sourceDataColumnOrderSignature]);

  const renderedColumns = useMemo(() => {
    if (controlledMoveColumn) return columns;

    const columnsByKey = new Map(columns.map(column => [column.key, column]));
    const dataColumnKeys = [
      ...localDataColumnOrder.filter(key => columnsByKey.has(key)),
      ...sourceDataColumnOrder.filter(key => !localDataColumnOrder.includes(key)),
    ];
    const checkboxColumns = columns.filter(column => column.key === 'checkbox');
    const actionColumns = columns.filter(column => column.key === 'actions');
    const otherColumns = dataColumnKeys
      .map(key => columnsByKey.get(key))
      .filter((column): column is ColumnDef<T> => Boolean(column));

    return [...checkboxColumns, ...otherColumns, ...actionColumns]
      .map((column, index) => ({ ...column, order: index }));
  }, [
    columns,
    controlledMoveColumn,
    localDataColumnOrder,
    sourceDataColumnOrder,
  ]);

  const handleReorderColumns = useCallback((activeKey: string, overKey: string) => {
    if (activeKey === overKey) return;

    if (!controlledMoveColumn) {
      setLocalDataColumnOrder(current => reorderColumnKeys(current, activeKey, overKey));
      return;
    }

    const orderedKeys = getOrderedDataColumnKeys(columns);
    const activeIndex = orderedKeys.indexOf(activeKey);
    const overIndex = orderedKeys.indexOf(overKey);
    if (activeIndex === -1 || overIndex === -1) return;

    const direction = activeIndex < overIndex ? 'down' : 'up';
    const moveCount = Math.abs(activeIndex - overIndex);
    for (let index = 0; index < moveCount; index += 1) {
      controlledMoveColumn(activeKey, direction);
    }
  }, [columns, controlledMoveColumn]);

  // Ref для контейнера таблицы (для вычисления координат рамки)
  const tableContainerRef = useRef<HTMLDivElement>(null);
  const selectionRectElementRef = useRef<HTMLDivElement | null>(null);
  const latestSelectionRectRef = useRef<SelectionRect | null>(null);
  const selectionRectFrameRef = useRef<number | null>(null);

  // Внутреннее состояние выделения для drag selection (если внешнее не предоставлено)
  const [internalSelectedIds, setInternalSelectedIds] = useState<Set<string>>(new Set());
  
  // Используем внешнее или внутреннее состояние выделения
  const selectedIds = externalSelectedIds ?? internalSelectedIds;
  
  // Функция для обновления выделения - использует внешнюю или внутреннюю
  const setSelectedIds = useCallback((ids: SelectionUpdater) => {
    if (onSelectIds) {
      onSelectIds(ids instanceof Set ? ids : ids(selectedIds));
    } else {
      setInternalSelectedIds(ids);
    }
  }, [onSelectIds, selectedIds]);

  const selectionAnchorIdRef = useRef<string | null>(null);

  const handleSort = useCallback((field: string) => {
    if (onSort) {
      onSort(field);
    }
  }, [onSort]);

  const sortedData = useMemo(() => {
    if (!activeSortState.field) return data;

    const activeColumn = columns.find(
      column => column.key === activeSortState.field,
    );

    return [...data].sort((a, b) => {
      const valA = activeColumn?.sortValue
        ? activeColumn.sortValue(a)
        : (a as Record<string, unknown>)[activeSortState.field];
      const valB = activeColumn?.sortValue
        ? activeColumn.sortValue(b)
        : (b as Record<string, unknown>)[activeSortState.field];

      if (valA == null && valB == null) return 0;
      if (valA == null) return 1;
      if (valB == null) return -1;

      if (typeof valA === 'string' && typeof valB === 'string') {
        const dateA = Date.parse(valA);
        const dateB = Date.parse(valB);
        if (!isNaN(dateA) && !isNaN(dateB)) {
          return activeSortState.desc ? dateB - dateA : dateA - dateB;
        }
      }

      if (typeof valA === 'string' && typeof valB === 'string') {
        const comparison = naturalSortCompare(valA, valB);
        return activeSortState.desc ? -comparison : comparison;
      }

      if (typeof valA === 'number' && typeof valB === 'number') {
        return activeSortState.desc ? valB - valA : valA - valB;
      }

      return 0;
    });
  }, [activeSortState, columns, data]);

  const totalPages = useMemo(
    () => Math.max(1, Math.ceil(sortedData.length / pageSize)),
    [pageSize, sortedData.length],
  );
  const safeCurrentPage = Math.min(currentPage, totalPages);
  const displayedData = useMemo(() => {
    if (!paginationEnabled) return sortedData;
    const offset = (safeCurrentPage - 1) * pageSize;
    return sortedData.slice(offset, offset + pageSize);
  }, [pageSize, paginationEnabled, safeCurrentPage, sortedData]);
  const displayedGroups = useMemo(() => {
    if (!grouping?.enabled) return null;

    const groups = new Map<string, T[]>();
    displayedData.forEach((item) => {
      const groupKey = grouping.getGroupKey(item);
      groups.set(groupKey, [...(groups.get(groupKey) ?? []), item]);
    });
    return [...groups.entries()].map(([key, items]) => ({ key, items }));
  }, [displayedData, grouping]);

  useEffect(() => {
    setCurrentPage(page => Math.min(page, totalPages));
  }, [totalPages]);

  useEffect(() => {
    setCurrentPage(1);
  }, [activeSortState.desc, activeSortState.field]);

  useEffect(() => {
    setCurrentPage(1);
  }, [data]);

  // Получаем список ID в отсортированном порядке для drag selection
  const sortedItemIds = useMemo(() => 
    displayedData.map(item => getItemId(item)),
    [displayedData, getItemId]
  );

  const getSelectionAnchorId = useCallback((fallbackId: string) => {
    if (selectionAnchorIdRef.current && sortedItemIds.includes(selectionAnchorIdRef.current)) {
      return selectionAnchorIdRef.current;
    }

    return sortedItemIds.find(id => selectedIds.has(id)) ?? fallbackId;
  }, [selectedIds, sortedItemIds]);

  const selectRange = useCallback((fromId: string, toId: string) => {
    const fromIndex = sortedItemIds.indexOf(fromId);
    const toIndex = sortedItemIds.indexOf(toId);

    if (fromIndex === -1 || toIndex === -1) {
      setSelectedIds(prev => new Set(prev).add(toId));
      return;
    }

    const start = Math.min(fromIndex, toIndex);
    const end = Math.max(fromIndex, toIndex);
    const rangeIds = sortedItemIds.slice(start, end + 1);

    setSelectedIds(prev => {
      const next = new Set(prev);
      rangeIds.forEach(id => next.add(id));
      return next;
    });
  }, [setSelectedIds, sortedItemIds]);

  // Функция переключения выделения строки
  const handleSelectRow = useCallback((id: string) => {
    if (onSelectRow) {
      onSelectRow(id);
    } else {
      setSelectedIds(prev => {
        const next = new Set(prev);
        if (next.has(id)) {
          next.delete(id);
        } else {
          next.add(id);
        }
        return next;
      });
    }
    selectionAnchorIdRef.current = id;
  }, [onSelectRow, setSelectedIds]);

  const handleSelectionClick = useCallback((id: string) => (event: React.MouseEvent) => {
    if (event.shiftKey) {
      const anchorId = getSelectionAnchorId(id);
      selectRange(anchorId, id);

      if (!selectionAnchorIdRef.current) {
        selectionAnchorIdRef.current = anchorId;
      }
      return;
    }

    handleSelectRow(id);
  }, [getSelectionAnchorId, handleSelectRow, selectRange]);

  const applySelectionRect = useCallback(() => {
    selectionRectFrameRef.current = null;

    const element = selectionRectElementRef.current;
    const rect = latestSelectionRectRef.current;

    if (!element || !rect || (rect.width <= 5 && rect.height <= 5)) {
      if (element) {
        element.style.display = 'none';
      }
      return;
    }

    element.style.display = 'block';
    element.style.transform = `translate3d(${rect.left}px, ${rect.top}px, 0)`;
    element.style.width = `${rect.width}px`;
    element.style.height = `${rect.height}px`;
  }, []);

  const handleSelectionRectChange = useCallback((rect: SelectionRect | null) => {
    latestSelectionRectRef.current = rect;

    if (selectionRectFrameRef.current === null) {
      selectionRectFrameRef.current = window.requestAnimationFrame(applySelectionRect);
    }
  }, [applySelectionRect]);

  const setSelectionRectElement = useCallback((element: HTMLDivElement | null) => {
    selectionRectElementRef.current = element;
    applySelectionRect();
  }, [applySelectionRect]);

  useEffect(() => () => {
    if (selectionRectFrameRef.current !== null) {
      window.cancelAnimationFrame(selectionRectFrameRef.current);
    }
  }, []);

  // Drag selection hook
  const {
    isSelecting: isDragSelecting,
    startSelection,
    startAreaSelection,
    updateSelection,
    updateSelectionRect,
  } = useDragSelection({
    itemIds: sortedItemIds,
    selectedIds,
    onSelectIds: setSelectedIds,
    onSelectRow: handleSelectRow,
    containerRef: tableContainerRef,
    selectOnMouseUpWithoutDrag: false,
    onSelectionRectChange: handleSelectionRectChange,
    trackSelectionRectState: false,
  });

  const isInteractiveTableTarget = useCallback((target: HTMLElement) => (
    target.closest('a') ||
    target.closest('button') ||
    target.closest('input') ||
    target.closest('textarea') ||
    target.closest('select') ||
    target.closest('[role="button"]') ||
    target.closest(`.${styles.checkboxCell}`)
  ), []);

  const isSelectionGesture = useCallback((event: React.MouseEvent) => (
    event.shiftKey || event.ctrlKey || event.metaKey
  ), []);

  // Обработчик начала drag selection
  const handleRowMouseDown = useCallback((id: string) => (e: React.MouseEvent) => {
    // Проверяем, что клик был по строке (не по ссылке, кнопке или чекбоксу)
    const target = e.target as HTMLElement;
    const isSelectionBlockedTarget = Boolean(
      target.closest('button') ||
      target.closest('input') ||
      target.closest('textarea') ||
      target.closest('select') ||
      target.closest(`.${styles.checkboxCell}`)
    );
    
    if (!isSelectionBlockedTarget && e.button === 0 && isSelectionGesture(e)) {
      e.preventDefault();
      startSelection(id, 'toggle')(e);
    }
  }, [isSelectionGesture, startSelection]);

  const handleTableContentMouseDown = useCallback((e: React.MouseEvent) => {
    if (e.button !== 0) {
      return;
    }

    const target = e.target as HTMLElement;
    if (
      target.closest('[data-row-id]')
      || target.closest('[data-table-group-row]')
      || isInteractiveTableTarget(target)
    ) {
      return;
    }

    e.preventDefault();
    startAreaSelection(e);
  }, [isInteractiveTableTarget, startAreaSelection]);

  const handleTableContainerMouseDown = useCallback((e: React.MouseEvent) => {
    if (e.button !== 0 || e.target !== e.currentTarget) {
      return;
    }

    e.preventDefault();
    startAreaSelection(e);
  }, [startAreaSelection]);

  // Обработчик наведения мыши при drag selection (fallback для обычного наведения)
  const handleRowMouseEnter = useCallback((id: string) => () => {
    updateSelection(id);
  }, [updateSelection]);

  // Обработчик движения мыши для обновления рамки и определения строки под курсором
  const handleMouseMove = useCallback((e: React.MouseEvent) => {
    updateSelectionRect(e);
    
    // При drag selection определяем строку под курсором через data-атрибут
    if (isDragSelecting) {
      const target = e.target as HTMLElement;
      const rowElement = target.closest('[data-row-id]');
      if (rowElement) {
        const rowId = rowElement.getAttribute('data-row-id');
        if (rowId) {
          updateSelection(rowId);
        }
      }
    }
  }, [updateSelectionRect, isDragSelecting, updateSelection]);

  // Обработчик клика средней кнопкой мыши
  const handleRowAuxClick = useCallback((item: T) => (e: React.MouseEvent) => {
    // Средняя кнопка мыши (button === 1)
    if (e.button === 1) {
      e.preventDefault();
      onAuxClick?.(item);
    }
  }, [onAuxClick]);

  const gridTemplateColumns = useMemo(() => {
    const safeColumns = renderedColumns ?? [];
    const visibleColumns = safeColumns
      .filter(col => col.visible)
      .sort((a, b) => a.order - b.order);
    const contentColumnCount = visibleColumns.filter(
      col => !isStructuralColumn(col.key),
    ).length;
    const stretchToTableWidth = contentColumnCount > 0
      && contentColumnCount <= STRETCHED_TABLE_COLUMN_THRESHOLD;

    return visibleColumns.map(col => (
      stretchToTableWidth && !isStructuralColumn(col.key) && col.stretch !== false
        ? stretchTrackWidth(col.width)
        : col.width
    )).join(' ');
  }, [renderedColumns]);

  const minTableWidth = useMemo(() => {
    const safeColumns = renderedColumns ?? [];
    const visibleColumns = safeColumns
      .filter(col => col.visible)
      .sort((a, b) => a.order - b.order);
    const total = visibleColumns.reduce((sum, col) => sum + extractMinTrackWidth(col.width), 0);
    return total > 0 ? `${Math.ceil(total)}px` : '100%';
  }, [renderedColumns]);

  // The scroll viewport already gives both grids `min-width: 100%`.
  // Keep the explicit width definite so long cell content cannot make the
  // body intrinsically wider than the header. Together these two constraints
  // are equivalent to max(100%, minTableWidth), including narrow viewports.
  const tableWidth = minTableWidth;

  const handleTableWheel = useCallback((event: WheelEvent) => {
    if (
      !routeVerticalWheelToAncestor
      || event.shiftKey
      || event.ctrlKey
      || event.metaKey
      || event.deltaY === 0
      || Math.abs(event.deltaX) > Math.abs(event.deltaY)
    ) return;

    const viewport = tableContainerRef.current;
    const delta = normalizeVerticalWheelDelta(
      event,
      viewport?.clientHeight || window.innerHeight,
    );
    if (delta === 0) return;

    const scrollHost = findVerticalScrollHost(viewport, delta);
    if (!scrollHost) return;

    const maxScrollTop = scrollHost.scrollHeight - scrollHost.clientHeight;
    const nextScrollTop = Math.max(
      0,
      Math.min(scrollHost.scrollTop + delta, maxScrollTop),
    );
    if (nextScrollTop === scrollHost.scrollTop) return;

    event.preventDefault();
    event.stopPropagation();
    scrollHost.scrollTop = nextScrollTop;
  }, [routeVerticalWheelToAncestor]);

  useEffect(() => {
    const viewport = tableContainerRef.current;
    if (!viewport || !routeVerticalWheelToAncestor) return undefined;

    viewport.addEventListener('wheel', handleTableWheel, { passive: false });
    return () => viewport.removeEventListener('wheel', handleTableWheel);
  }, [data.length, handleTableWheel, isLoading, routeVerticalWheelToAncestor]);

  const renderColumnSettingsControl = () => {
    if (columnSettings) {
      const configurableColumns = columnSettings.allColumns.filter(
        column => column.key !== 'checkbox' && column.key !== 'actions',
      );
      const visibleColumns = configurableColumns.filter(column => column.visible).length;

      return (
        <TableColumnSettings
          columns={columnSettings.allColumns}
          onToggleVisibility={columnSettings.onToggleVisibility}
          onMoveColumn={columnSettings.onMoveColumn}
          onReset={columnSettings.onReset}
          trigger={
            <TableToolbarButton
              iconOnly={false}
              tooltip="Настройка колонок"
              aria-label={`Колонки: отображается ${visibleColumns} из ${configurableColumns.length}`}
            >
              Колонки {visibleColumns}/{configurableColumns.length}
            </TableToolbarButton>
          }
        />
      );
    }
    return null;
  };

  // Получаем выбранные элементы для массовых операций
  const selectedItems = useMemo(() => {
    if (!selectedIds || selectedIds.size === 0) return [];
    return sortedData.filter(item => selectedIds.has(getItemId(item)));
  }, [selectedIds, sortedData, getItemId]);

  // Вычисляем состояние "все выбраны"
  const isAllSelected = externalIsAllSelected ?? (selectedIds.size === sortedData.length && sortedData.length > 0);
  const isIndeterminate = externalIsIndeterminate ?? (selectedIds.size > 0 && selectedIds.size < sortedData.length);
  const displayedItemIds = useMemo(
    () => displayedData.map(item => getItemId(item)),
    [displayedData, getItemId],
  );
  const selectedDisplayedCount = displayedItemIds.filter(id => selectedIds.has(id)).length;
  const pageIsAllSelected = displayedItemIds.length > 0 && selectedDisplayedCount === displayedItemIds.length;
  const pageIsIndeterminate = selectedDisplayedCount > 0 && selectedDisplayedCount < displayedItemIds.length;

  const handleSelectDisplayed = useCallback(() => {
    if (!paginationEnabled && onSelectAll) {
      onSelectAll();
      return;
    }

    if (externalSelectedIds && !onSelectIds) {
      if (onSelectRow) {
        const shouldClear = displayedItemIds.every(id => selectedIds.has(id));
        displayedItemIds.forEach(id => {
          if (shouldClear ? selectedIds.has(id) : !selectedIds.has(id)) {
            onSelectRow(id);
          }
        });
      } else {
        onSelectAll?.();
      }
      return;
    }

    setSelectedIds(current => {
      const next = new Set(current);
      const shouldClear = displayedItemIds.every(id => next.has(id));
      displayedItemIds.forEach(id => {
        if (shouldClear) next.delete(id);
        else next.add(id);
      });
      return next;
    });
  }, [
    displayedItemIds,
    externalSelectedIds,
    onSelectAll,
    onSelectIds,
    onSelectRow,
    paginationEnabled,
    selectedIds,
    setSelectedIds,
  ]);

  const supportsDirectSelectionUpdates = !externalSelectedIds || Boolean(onSelectIds);

  const handleSelectAllRows = useCallback(() => {
    setSelectedIds(new Set(sortedData.map(item => getItemId(item))));
  }, [getItemId, setSelectedIds, sortedData]);

  const handleClearSelection = useCallback(() => {
    setSelectedIds(new Set());
  }, [setSelectedIds]);

  const renderTableRow = (item: T) => {
    const itemId = getItemId(item);
    return (
      <TableRow
        key={itemId}
        item={item}
        columns={renderedColumns}
        gridTemplateColumns={gridTemplateColumns}
        isSelected={selectedIds?.has(itemId)}
        onRowClick={onRowClick}
        onSelect={handleSelectionClick(itemId)}
        onEdit={onEdit}
        onClone={onClone}
        onDelete={onDelete}
        onBulkClone={onBulkClone}
        onBulkDelete={onBulkDelete}
        getAdditionalContextMenuItems={getAdditionalContextMenuItems}
        cloneDisabled={cloneDisabled}
        deleteDisabled={deleteDisabled}
        onAuxClick={onAuxClick ? handleRowAuxClick(item) : undefined}
        renderActions={renderActions}
        getItemId={getItemId}
        isDetailing={detailingIds?.has(itemId)}
        isProcessing={processingIds?.has(itemId)}
        isDragSelecting={isDragSelecting}
        onMouseDown={handleRowMouseDown(itemId)}
        onMouseEnter={handleRowMouseEnter(itemId)}
        selectedIds={selectedIds}
        selectedItems={selectedItems}
      />
    );
  };

  if (isLoading) {
    return (
      <div className={`${styles.tableContainer} ${styles.loadingContainer} ${className}`}>
        <div className={styles.loading}>Загрузка...</div>
      </div>
    );
  }

  if (data.length === 0) {
    return (
      <div className={`${styles.tableContainer} ${styles.emptyContainer} ${className}`}>
        <div className={styles.emptyState}>
          <p>{emptyMessage}</p>
        </div>
      </div>
    );
  }

  return (
    <div className={styles.dataTableLayout}>
      {columnSettings && (
        <div className={styles.tableUtilityBar}>
          {renderColumnSettingsControl()}
        </div>
      )}

      <StorybookScrollArea
        ref={tableContainerRef}
        rootClassName={`${styles.tableScrollRoot} ${compact ? styles.compactTable : ''} ${className}`}
        className={styles.tableContainer}
        role="table"
        aria-label={ariaLabel}
        showHorizontalScrollbar
        onMouseDown={handleTableContainerMouseDown}
        onMouseMove={handleMouseMove}
      >
        <TableHeader
          columns={renderedColumns}
          gridTemplateColumns={gridTemplateColumns}
          minTableWidth={tableWidth}
          isAllSelected={paginationEnabled ? pageIsAllSelected : isAllSelected}
          isIndeterminate={paginationEnabled ? pageIsIndeterminate : isIndeterminate}
          onSelectAll={handleSelectDisplayed}
          onSort={onSort ? handleSort : undefined}
          sortState={activeSortState}
          renderColumnSettings={renderColumnSettings}
          onReorderColumns={handleReorderColumns}
        />

        {/* Generation Row */}
        {generationRow?.isVisible && generationRow.content}

        <div
          className={`${styles.tableContent} ${isDragSelecting ? styles.dragSelecting : ''}`}
          style={{ gridTemplateColumns, width: tableWidth }}
          role="rowgroup"
          onMouseDown={handleTableContentMouseDown}
        >
          {displayedGroups
            ? displayedGroups.map(group => (
              <React.Fragment key={`group:${group.key}`}>
                <div
                  className={styles.tableGroupRow}
                  data-table-group-row="true"
                  data-group-key={group.key}
                  role="row"
                >
                  <div className={styles.tableGroupCell} role="rowheader">
                    {grouping?.renderGroupHeader
                      ? grouping.renderGroupHeader(group.key, group.items)
                      : (
                        <>
                          <span>{group.key}</span>
                          <strong>{group.items.length}</strong>
                        </>
                      )}
                  </div>
                </div>
                {group.items.map(renderTableRow)}
              </React.Fragment>
            ))
            : displayedData.map(renderTableRow)}
        </div>

        {/* Selection Rectangle */}
        {isDragSelecting && createPortal(
          <div
            ref={setSelectionRectElement}
            className={styles.selectionRect}
            style={{ display: 'none' }}
          />,
          document.body
        )}
      </StorybookScrollArea>

      {paginationEnabled && (
        <TablePagination
          className={paginationClassName}
          currentPage={safeCurrentPage}
          totalPages={totalPages}
          pageSize={pageSize}
          pageSizeOptions={pageSizeOptions}
          selectedRowCount={selectedItems.length}
          selectedCurrentPageRowCount={selectedDisplayedCount}
          currentPageRowCount={displayedItemIds.length}
          totalRowCount={sortedData.length}
          onPageChange={setCurrentPage}
          onPageSizeChange={(nextPageSize) => {
            setPageSize(nextPageSize);
            setCurrentPage(1);
          }}
          onSelectCurrentPage={handleSelectDisplayed}
          onSelectAllRows={supportsDirectSelectionUpdates
            ? handleSelectAllRows
            : undefined}
          onClearSelection={supportsDirectSelectionUpdates
            ? handleClearSelection
            : undefined}
        />
      )}
    </div>
  );
};

export default DataTable;
