import React, { useMemo, useCallback, useState, useRef, useEffect, useId } from 'react';
import { createPortal } from 'react-dom';
import {
  type ColumnDef,
  DataTableProps,
  DEFAULT_TABLE_PAGE_SIZE,
  TABLE_PAGE_SIZE_OPTIONS,
} from './types';
import {
  orderTableData,
  type TableSortableValue,
} from './sorting';
import { TableHeader } from './molecules/TableHeader';
import { TableRow } from './molecules/TableRow';
import { TableColumnSettings } from './molecules/TableColumnSettings';
import { TablePagination } from './molecules/TablePagination';
import { SelectionRect } from './atoms/SelectionRect';
import { TableToolbarButton } from '../table-toolbar';
import { useDragSelection } from './hooks/useDragSelection';
import { StorybookScrollArea } from '../scroll/organisms/StorybookScrollArea';
import {
  getOrderedDataColumnKeys,
  reorderColumnKeys,
} from './columnOrder';
import styles from './styles/Table.module.css';
import { cspMutableClassName } from '../../security/cspDynamicStyles';
import { useDataTableContextMenuActions } from './DataTableContextMenuActions';

const STABLE_PAGE_SIZE_CLASSES: Record<number, string> = {
  10: styles.stablePaginationHeight10,
  20: styles.stablePaginationHeight20,
  50: styles.stablePaginationHeight50,
  100: styles.stablePaginationHeight100,
  200: styles.stablePaginationHeight200,
};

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

const isStructuralColumn = (key: string): boolean => (
  key === 'checkbox' || key === 'actions'
);

const stretchTrackWidth = (width: string): string => {
  if (/\bfr\s*\)?\s*$/i.test(width)) return width;
  return `minmax(${extractMinTrackWidth(width)}px, 1fr)`;
};

const AUTO_FIT_WIDTH_GUTTER = 2;

const measureColumnContentWidth = (
  viewport: HTMLElement,
  columnKey: string,
): number | null => {
  const matchingElements = Array.from(
    viewport.querySelectorAll<HTMLElement>('[data-column-key]'),
  ).filter(element => element.dataset.columnKey === columnKey);
  if (matchingElements.length === 0 || !document.body) return null;

  const measurementRoot = document.createElement('div');
  measurementRoot.className = styles.columnAutoFitMeasurementRoot;
  measurementRoot.setAttribute('aria-hidden', 'true');

  const clones = matchingElements.map((element) => {
    const measurementTarget = element.getAttribute('role') === 'columnheader'
      ? Array.from(element.children).find(child => (
        child instanceof HTMLElement
        && !child.hasAttribute('data-column-resizer')
      )) as HTMLElement | undefined ?? element
      : element;
    const clone = measurementTarget.cloneNode(true) as HTMLElement;
    clone.removeAttribute('id');
    clone.setAttribute('aria-hidden', 'true');
    clone.classList.add(styles.columnAutoFitMeasurementCell);
    clone.querySelectorAll<HTMLElement>('[id]').forEach(descendant => {
      descendant.removeAttribute('id');
    });
    return clone;
  });

  measurementRoot.append(...clones);
  document.body.appendChild(measurementRoot);
  try {
    const measuredWidth = clones.reduce((maximum, clone) => Math.max(
      maximum,
      clone.scrollWidth,
      clone.getBoundingClientRect().width,
    ), 0);
    return measuredWidth > 0
      ? Math.ceil(measuredWidth) + AUTO_FIT_WIDTH_GUTTER
      : null;
  } finally {
    measurementRoot.remove();
  }
};

const PIXELS_PER_WHEEL_LINE = 16;
const HORIZONTAL_OVERFLOW_EDGE_THRESHOLD = 1;

const updateHorizontalOverflowIndicators = (viewport: HTMLDivElement) => {
  const frame = viewport.closest<HTMLElement>('[data-storybook-scroll-area="true"]');
  if (!frame) return;

  const maximumScrollLeft = Math.max(0, viewport.scrollWidth - viewport.clientWidth);
  const hasHorizontalOverflow = maximumScrollLeft > HORIZONTAL_OVERFLOW_EDGE_THRESHOLD;

  frame.toggleAttribute(
    'data-overflow-left',
    hasHorizontalOverflow
      && viewport.scrollLeft > HORIZONTAL_OVERFLOW_EDGE_THRESHOLD,
  );
  frame.toggleAttribute(
    'data-overflow-right',
    hasHorizontalOverflow
      && viewport.scrollLeft < maximumScrollLeft - HORIZONTAL_OVERFLOW_EDGE_THRESHOLD,
  );
};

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
  let current = element;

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
  getRowLabel,
  renderCheckbox,
  renderCheckboxHeader,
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
  selectOnRowClick = false,
  selectedIds: externalSelectedIds,
  onSelectRow,
  onSelectAll,
  onSelectIds,
  isAllSelected: externalIsAllSelected,
  isIndeterminate: externalIsIndeterminate,
  sortState,
  sortStates,
  onSort,
  onMoveColumn,
  enableColumnResizing = true,
  renderActions,
  renderColumnSettings,
  columnSettings,
  pagination,
  grouping,
  paginationClassName,
  paginationTarget,
  footerPlacement = 'inside',
  footer,
  showFooter = true,
  isLoading = false,
  loadingMessage = 'Загрузка данных…',
  error,
  renderLoadingState,
  renderEmptyState,
  renderErrorState,
  emptyMessage = 'Данные не найдены',
  className = '',
  compact = false,
  responsiveCards = false,
  verticalScroll = false,
  routeVerticalWheelToAncestor = false,
  stablePaginationHeight = false,
  stablePageSize,
  detailingIds,
  processingIds,
}: DataTableProps<T>) => {
  const sharedContextMenuActions = useDataTableContextMenuActions();
  const mergedContextMenuItems = useCallback((
    item: T,
    actionItems: T[],
  ) => {
    const itemActions = getAdditionalContextMenuItems?.(
      item,
      actionItems,
    ) ?? [];
    if (sharedContextMenuActions.length === 0) return itemActions;
    return [
      ...itemActions,
      ...(itemActions.length > 0 ? [{
        key: 'shared-actions-divider',
        label: '-',
        type: 'divider' as const,
      }] : []),
      ...sharedContextMenuActions,
    ];
  }, [getAdditionalContextMenuItems, sharedContextMenuActions]);
  const activeSortStates = useMemo(() => {
    const candidates = sortStates !== undefined
      ? sortStates
      : sortState
        ? [sortState]
        : [];
    const sortableFields = new Set(
      columns.filter(column => column.sortable).map(column => column.key),
    );
    const seenFields = new Set<string>();
    return candidates.filter((state) => {
      if (!state.field
        || !sortableFields.has(state.field)
        || seenFields.has(state.field)) {
        return false;
      }
      seenFields.add(state.field);
      return true;
    });
  }, [columns, sortState, sortStates]);
  const activeSortState = activeSortStates[0] ?? { field: '', desc: true };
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
  const [pageSize, setPageSize] = useState(() => {
    const storageKey = pagination === false ? undefined : pagination?.storageKey;
    if (!storageKey || typeof window === 'undefined') return initialPageSize;
    try {
      const persisted = Number(window.localStorage.getItem(storageKey));
      return pageSizeOptions.includes(persisted) ? persisted : initialPageSize;
    } catch {
      return initialPageSize;
    }
  });
  const controlledMoveColumn = onMoveColumn ?? columnSettings?.onMoveColumn;
  const sourceDataColumnOrder = useMemo(
    () => getOrderedDataColumnKeys(columns),
    [columns],
  );
  const sourceDataColumnOrderSignature = sourceDataColumnOrder.join('\u0001');
  const [localDataColumnOrder, setLocalDataColumnOrder] = useState<string[]>(
    sourceDataColumnOrder,
  );
  const [columnWidthOverrides, setColumnWidthOverrides] = useState<Record<string, number>>({});
  const tableGridStyleKey = useId();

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
  const hasSelectionColumn = renderedColumns.some(
    column => column.key === 'checkbox' && column.visible,
  );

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

  const handleResizeColumn = useCallback((key: string, width: number) => {
    if (!Number.isFinite(width)) return;
    const roundedWidth = Math.round(width);
    setColumnWidthOverrides((current) => (
      current[key] === roundedWidth
        ? current
        : { ...current, [key]: roundedWidth }
    ));
  }, []);

  const handleResetColumnWidth = useCallback((key: string) => {
    setColumnWidthOverrides((current) => {
      if (!(key in current)) return current;
      const next = { ...current };
      delete next[key];
      return next;
    });
  }, []);

  // Ref для контейнера таблицы (для вычисления координат рамки)
  const tableContainerRef = useRef<HTMLDivElement>(null);

  const handleAutoFitColumn = useCallback((
    key: string,
    minimum: number,
    maximum: number,
  ) => {
    const preferredWidth = renderedColumns.find(
      column => column.key === key,
    )?.autoFitWidth;
    if (preferredWidth !== undefined && Number.isFinite(preferredWidth)) {
      handleResizeColumn(
        key,
        Math.min(maximum, Math.max(minimum, preferredWidth)),
      );
      return;
    }

    const viewport = tableContainerRef.current;
    if (!viewport) return;
    const measuredWidth = measureColumnContentWidth(viewport, key);
    if (measuredWidth === null) return;
    handleResizeColumn(
      key,
      Math.min(maximum, Math.max(minimum, measuredWidth)),
    );
  }, [handleResizeColumn, renderedColumns]);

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
    const itemSortValue = (item: T, field: string): TableSortableValue => {
      const activeColumn = columns.find(column => column.key === field);
      const value = activeColumn?.sortValue
        ? activeColumn.sortValue(item)
        : (item as Record<string, unknown>)[field];
      if (value == null || typeof value === 'string' || typeof value === 'number') {
        return value as TableSortableValue;
      }
      return undefined;
    };
    return orderTableData({
      data,
      sortStates: activeSortStates,
      getSortValue: itemSortValue,
      sortMissingLastFields: new Set(columns
        .filter(column => column.sortMissingLast)
        .map(column => column.key)),
      grouping,
    });
  }, [activeSortStates, columns, data, grouping]);

  const totalPages = useMemo(
    () => Math.max(1, Math.ceil(sortedData.length / pageSize)),
    [pageSize, sortedData.length],
  );
  const dataIdentity = useMemo(
    () => data.map(item => getItemId(item)).join('\u0001'),
    [data, getItemId],
  );
  const safeCurrentPage = Math.min(currentPage, totalPages);
  const stablePageSizeClass = stablePaginationHeight
    ? STABLE_PAGE_SIZE_CLASSES[stablePageSize ?? pageSize] ?? ''
    : '';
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
  }, [dataIdentity]);

  const handlePageSizeChange = useCallback((nextPageSize: number) => {
    setPageSize(nextPageSize);
    setCurrentPage(1);
    const storageKey = pagination !== false
      ? pagination?.storageKey
      : undefined;
    if (storageKey && typeof window !== 'undefined') {
      try {
        window.localStorage.setItem(storageKey, String(nextPageSize));
      } catch {
        // Storage can be unavailable in restricted browser contexts.
      }
    }
  }, [pagination]);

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

  // Drag selection hook
  const {
    isSelecting: isDragSelecting,
    hasDragged,
    selectionRect,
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
      target.closest('a[href]') ||
      target.closest('button') ||
      target.closest('input') ||
      target.closest('textarea') ||
      target.closest('select') ||
      target.closest(`.${styles.checkboxCell}`)
    );
    
    if (
      hasSelectionColumn
      && !isSelectionBlockedTarget
      && e.button === 0
      && isSelectionGesture(e)
    ) {
      e.preventDefault();
      startSelection(id, 'toggle')(e);
    }
  }, [hasSelectionColumn, isSelectionGesture, startSelection]);

  const handleTableContentMouseDown = useCallback((e: React.MouseEvent) => {
    if (!hasSelectionColumn || e.button !== 0) {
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
  }, [hasSelectionColumn, isInteractiveTableTarget, startAreaSelection]);

  const handleTableContainerMouseDown = useCallback((e: React.MouseEvent) => {
    if (!hasSelectionColumn || e.button !== 0 || e.target !== e.currentTarget) {
      return;
    }

    e.preventDefault();
    startAreaSelection(e);
  }, [hasSelectionColumn, startAreaSelection]);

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

  const hasError = error !== null && error !== undefined && error !== false;
  const stateKind = isLoading
    ? 'loading'
    : hasError
      ? 'error'
      : data.length === 0
        ? 'empty'
        : null;

  const gridTemplateColumns = useMemo(() => {
    const safeColumns = renderedColumns ?? [];
    const visibleColumns = safeColumns
      .filter(col => col.visible)
      .sort((a, b) => a.order - b.order);

    if (stateKind === 'empty') {
      return visibleColumns.map(col => {
        if (isStructuralColumn(col.key)) return col.width;
        const declaredWidth = Math.max(1, extractMinTrackWidth(col.width));
        return `minmax(0, ${declaredWidth}fr)`;
      }).join(' ');
    }

    return visibleColumns.map((col) => {
      const resizedWidth = columnWidthOverrides[col.key];
      if (resizedWidth !== undefined) return `${resizedWidth}px`;
      return !isStructuralColumn(col.key) && col.stretch !== false
        ? stretchTrackWidth(col.width)
        : col.width;
    }).join(' ');
  }, [columnWidthOverrides, renderedColumns, stateKind]);

  const minTableWidth = useMemo(() => {
    if (stateKind === 'empty') return '100%';

    const safeColumns = renderedColumns ?? [];
    const visibleColumns = safeColumns
      .filter(col => col.visible)
      .sort((a, b) => a.order - b.order);
    const total = visibleColumns.reduce((sum, col) => (
      sum + (columnWidthOverrides[col.key] ?? extractMinTrackWidth(col.width))
    ), 0);
    return total > 0 ? `${Math.ceil(total)}px` : '100%';
  }, [columnWidthOverrides, renderedColumns, stateKind]);

  // Filled tables retain their declared minimum width. Empty tables instead
  // use the viewport width and shrink only their data tracks until rows return.
  // Keeping a definite width prevents body content from widening the header.
  const tableWidth = minTableWidth;
  const tableGridClassName = cspMutableClassName(
    `data-table-grid:${tableGridStyleKey}`,
    { gridTemplateColumns, width: tableWidth },
  );

  useEffect(() => {
    const viewport = tableContainerRef.current;
    if (!viewport) return undefined;

    const updateIndicators = () => updateHorizontalOverflowIndicators(viewport);
    const resizeObserver = typeof ResizeObserver === 'function'
      ? new ResizeObserver(updateIndicators)
      : null;

    updateIndicators();
    viewport.addEventListener('scroll', updateIndicators, { passive: true });
    window.addEventListener('resize', updateIndicators);
    resizeObserver?.observe(viewport);
    Array.from(viewport.children).forEach(child => resizeObserver?.observe(child));

    return () => {
      viewport.removeEventListener('scroll', updateIndicators);
      window.removeEventListener('resize', updateIndicators);
      resizeObserver?.disconnect();
      const frame = viewport.closest<HTMLElement>('[data-storybook-scroll-area="true"]');
      frame?.removeAttribute('data-overflow-left');
      frame?.removeAttribute('data-overflow-right');
    };
  }, [data.length, gridTemplateColumns, isLoading, tableWidth]);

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
          onReset={() => {
            setColumnWidthOverrides({});
            columnSettings.onReset();
          }}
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
        getAdditionalContextMenuItems={mergedContextMenuItems}
        cloneDisabled={cloneDisabled}
        deleteDisabled={deleteDisabled}
        onAuxClick={onAuxClick ? handleRowAuxClick(item) : undefined}
        renderActions={renderActions}
        getItemId={getItemId}
        selectOnRowClick={selectOnRowClick}
        isDetailing={detailingIds?.has(itemId)}
        isProcessing={processingIds?.has(itemId)}
        isDragSelecting={isDragSelecting}
        onMouseDown={handleRowMouseDown(itemId)}
        onMouseEnter={handleRowMouseEnter(itemId)}
        selectedIds={selectedIds}
        selectedItems={selectedItems}
        getRowLabel={getRowLabel}
        renderCheckbox={renderCheckbox}
      />
    );
  };

  const resolvedError = error instanceof Error
    ? error.message
    : error || 'Не удалось загрузить данные';
  const stateContent = stateKind === 'loading'
    ? renderLoadingState?.() ?? (
      <>
        <span className={styles.loadingSkeleton} aria-hidden="true">
          <span />
          <span />
          <span />
        </span>
        <span>{loadingMessage}</span>
      </>
    )
    : stateKind === 'error'
      ? renderErrorState?.(error!) ?? resolvedError
      : stateKind === 'empty'
        ? renderEmptyState?.() ?? emptyMessage
        : null;

  const splitPaginationSummary = paginationEnabled
    && stateKind === null
    && pagination?.splitSummary === true;
  const paginationPlacement = pagination === false
    ? 'footer'
    : pagination?.placement ?? 'footer';
  const paginationFooterVisible = paginationEnabled
    && showFooter
    && pagination?.showFooter !== false;
  const paginationShowSelectionSummary = pagination === false
    || pagination?.showSelectionSummary !== false;
  const splitFooter = pagination !== false
    ? pagination?.splitFooter
    : undefined;
  const splitFooterShowSelectionSummary = paginationShowSelectionSummary
    && splitFooter?.showSelectionSummary !== false;
  const paginationElement = paginationEnabled
    && stateKind === null
    && (paginationPlacement === 'header' || paginationFooterVisible) ? (
    <TablePagination
      className={paginationClassName}
      currentPage={safeCurrentPage}
      totalPages={totalPages}
      pageSize={pageSize}
      pageSizeOptions={pageSizeOptions}
      showSummary={splitPaginationSummary
        ? pagination?.showSummary !== false
        : pagination?.showSummary}
      showSummaryLabel={pagination?.showSummaryLabel}
      showNavigation={pagination?.showNavigation}
      showPageSizeSelector={pagination?.showPageSizeSelector}
      variant={pagination?.variant}
      placement={paginationPlacement}
      selectedRowCount={splitPaginationSummary || !paginationShowSelectionSummary
        ? 0
        : selectedItems.length}
      selectedCurrentPageRowCount={splitPaginationSummary || !paginationShowSelectionSummary
        ? 0
        : selectedDisplayedCount}
      currentPageRowCount={displayedItemIds.length}
      totalRowCount={sortedData.length}
      onPageChange={setCurrentPage}
      onPageSizeChange={handlePageSizeChange}
      onSelectCurrentPage={splitPaginationSummary || !paginationShowSelectionSummary
        ? undefined
        : handleSelectDisplayed}
      onSelectAllRows={splitPaginationSummary || !paginationShowSelectionSummary
        || !supportsDirectSelectionUpdates
        ? undefined
        : handleSelectAllRows}
      onClearSelection={splitPaginationSummary || !paginationShowSelectionSummary
        || !supportsDirectSelectionUpdates
        ? undefined
        : handleClearSelection}
    />
  ) : null;
  const paginationSummaryElement = splitPaginationSummary
    && pagination?.showSummary !== false
    && paginationFooterVisible ? (
      <TablePagination
        className={paginationClassName}
        currentPage={safeCurrentPage}
        totalPages={totalPages}
        pageSize={pageSize}
        pageSizeOptions={pageSizeOptions}
        showSummary
        showSummaryLabel={splitFooter?.showSummaryLabel ?? true}
        showNavigation={splitFooter?.showNavigation ?? false}
        showPageSizeSelector={pagination?.showPageSizeSelector}
        variant={splitFooter?.variant ?? 'default'}
        placement="footer"
        selectedRowCount={splitFooterShowSelectionSummary
          ? selectedItems.length
          : 0}
        selectedCurrentPageRowCount={splitFooterShowSelectionSummary
          ? selectedDisplayedCount
          : 0}
        currentPageRowCount={displayedItemIds.length}
        totalRowCount={sortedData.length}
        onPageChange={setCurrentPage}
        onPageSizeChange={handlePageSizeChange}
        onSelectCurrentPage={splitFooterShowSelectionSummary
          ? handleSelectDisplayed
          : undefined}
        onSelectAllRows={splitFooterShowSelectionSummary
          && supportsDirectSelectionUpdates
          ? handleSelectAllRows
          : undefined}
        onClearSelection={splitFooterShowSelectionSummary
          && supportsDirectSelectionUpdates
          ? handleClearSelection
          : undefined}
      />
    ) : null;
  const localPaginationFooterElement = paginationTarget === undefined
    && paginationPlacement === 'footer'
    ? paginationElement
    : null;
  const paginationAfterTableElement = paginationTarget === null
    ? null
    : paginationTarget
      ? paginationElement
        ? createPortal(paginationElement, paginationTarget)
        : null
      : paginationPlacement === 'header'
        ? paginationElement
        : null;
  const localFooterElement = showFooter ? footer : null;
  const tableFooterElement = (localPaginationFooterElement
    || paginationSummaryElement
    || localFooterElement) ? (
    <div
      className={styles.tableFooter}
      data-table-footer="true"
    >
      {localPaginationFooterElement}
      {paginationSummaryElement}
      {localFooterElement}
    </div>
  ) : null;
  const outsideTableFooterElement = footerPlacement === 'outside'
    && tableFooterElement ? (
      <div
        className={styles.tableFooterOutside}
        data-table-footer="true"
        data-table-footer-placement="outside"
      >
        {localPaginationFooterElement}
        {paginationSummaryElement}
        {localFooterElement}
      </div>
    ) : null;

  return (
    <div className={styles.dataTableLayout}>
      {columnSettings && (
        <div className={styles.tableUtilityBar}>
          {renderColumnSettingsControl()}
        </div>
      )}

        <StorybookScrollArea
          ref={tableContainerRef}
          rootClassName={`${styles.tableScrollRoot} ${compact ? styles.compactTable : ''} ${
            stablePaginationHeight ? styles.stablePaginationHeight : ''
          } ${stablePageSizeClass} ${responsiveCards ? styles.responsiveCards : ''} ${
            verticalScroll ? styles.verticalScroll : ''
          } ${stateKind === 'empty' ? styles.emptyTableState : ''} ${
            stateKind === null && displayedData.length === 1
              ? styles.singleRowTableState
              : ''
          } ${className}`}
        className={styles.tableContainer}
        role="table"
        aria-label={ariaLabel}
        aria-busy={isLoading || undefined}
        data-table-state={stateKind ?? 'ready'}
        tabIndex={0}
        showHorizontalScrollbar
        showHorizontalOverflowShadows
        footer={footerPlacement === 'inside' ? tableFooterElement : null}
        onMouseDown={handleTableContainerMouseDown}
        onMouseMove={handleMouseMove}
      >
        <TableHeader
          columns={renderedColumns}
          gridTemplateColumns={gridTemplateColumns}
          minTableWidth={tableWidth}
          gridClassName={tableGridClassName}
          columnWidths={columnWidthOverrides}
          isAllSelected={paginationEnabled ? pageIsAllSelected : isAllSelected}
          isIndeterminate={paginationEnabled ? pageIsIndeterminate : isIndeterminate}
          onSelectAll={handleSelectDisplayed}
          onSort={onSort ? handleSort : undefined}
          sortState={activeSortState}
          renderColumnSettings={renderColumnSettings}
          onReorderColumns={handleReorderColumns}
          onResizeColumn={enableColumnResizing ? handleResizeColumn : undefined}
          onAutoFitColumn={enableColumnResizing ? handleAutoFitColumn : undefined}
          onResetColumnWidth={enableColumnResizing ? handleResetColumnWidth : undefined}
          renderCheckboxHeader={renderCheckboxHeader}
        />

        {/* Generation Row */}
        {stateKind === null && generationRow?.isVisible && generationRow.content}

        <div
          className={`${styles.tableContent} ${
            isDragSelecting ? styles.dragSelecting : ''
          } ${tableGridClassName}`}
          role="rowgroup"
          onMouseDown={handleTableContentMouseDown}
        >
          {stateKind ? (
            <div className={styles.tableStateRow} role="row">
              <div
                className={`${styles.tableStateCell} ${
                  stateKind === 'loading' ? styles.loading : stateKind === 'error' ? styles.errorState : styles.emptyState
                }`}
                role="cell"
              >
                <div
                  className={styles.tableStateContent}
                  role={stateKind === 'error' ? 'alert' : 'status'}
                  aria-live={stateKind === 'error' ? 'assertive' : 'polite'}
                >
                  {stateKind === 'empty' && typeof stateContent === 'string'
                    ? <span className={styles.emptyStateText}>{stateContent}</span>
                    : stateContent}
                </div>
              </div>
            </div>
          ) : displayedGroups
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
          <SelectionRect
            rect={selectionRect}
            isActive={isDragSelecting}
            hasDragged={hasDragged}
          />,
          document.body
        )}
      </StorybookScrollArea>

      {paginationAfterTableElement}
      {outsideTableFooterElement}
    </div>
  );
};

export default DataTable;
