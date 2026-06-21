import React, { useMemo, useCallback, useState, useRef, useEffect } from 'react';
import { createPortal } from 'react-dom';
import { Settings } from 'lucide-react';
import { DataTableProps, SortState } from './types';
import { naturalSortCompare } from '../../utils/formatters';
import { TableHeader } from './molecules/TableHeader';
import { TableRow } from './molecules/TableRow';
import { TableColumnSettings } from './molecules/TableColumnSettings';
import { type SelectionRect, useDragSelection } from './hooks/useDragSelection';
import { ScrollOverlay } from '../scroll/organisms/ScrollOverlay';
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

type SelectionUpdater = Set<string> | ((current: Set<string>) => Set<string>);

export const DataTable = <T,>({
  data,
  columns,
  getItemId,
  generationRow,
  onEdit,
  onClone,
  onDelete,
  onBulkClone,
  onBulkDelete,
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
  renderActions,
  renderColumnSettings,
  columnSettings,
  isLoading = false,
  emptyMessage = 'Данные не найдены',
  className = '',
  detailingIds,
  processingIds,
}: DataTableProps<T>) => {
  const activeSortState = sortState ?? { field: '', desc: true };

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

    return [...data].sort((a, b) => {
      const valA = (a as Record<string, unknown>)[activeSortState.field];
      const valB = (b as Record<string, unknown>)[activeSortState.field];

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
  }, [data, activeSortState]);

  // Получаем список ID в отсортированном порядке для drag selection
  const sortedItemIds = useMemo(() => 
    sortedData.map(item => getItemId(item)),
    [sortedData, getItemId]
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
    if (target.closest('[data-row-id]') || isInteractiveTableTarget(target)) {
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
    const safeColumns = columns ?? [];
    const visibleColumns = safeColumns
      .filter(col => col.visible)
      .sort((a, b) => a.order - b.order);
    return visibleColumns.map(col => col.width).join(' ');
  }, [columns]);

  const minTableWidth = useMemo(() => {
    const safeColumns = columns ?? [];
    const visibleColumns = safeColumns
      .filter(col => col.visible)
      .sort((a, b) => a.order - b.order);
    const total = visibleColumns.reduce((sum, col) => sum + extractMinTrackWidth(col.width), 0);
    return total > 0 ? `${Math.ceil(total)}px` : '100%';
  }, [columns]);

  const tableWidth = useMemo(() => `max(100%, ${minTableWidth})`, [minTableWidth]);

  const renderColumnSettingsTrigger = () => {
    if (columnSettings) {
      return (
        <TableColumnSettings
          columns={columnSettings.allColumns}
          onToggleVisibility={columnSettings.onToggleVisibility}
          onMoveColumn={columnSettings.onMoveColumn}
          onReset={columnSettings.onReset}
          trigger={
            <button className={styles.settingsIconBtn} title="Настройка колонок">
              <Settings size={16} />
            </button>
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
    <ScrollOverlay
      ref={tableContainerRef}
      className={`${styles.tableContainer} ${className}`}
      scrollRight={false}
      hideScrollbarsWhenIdle
      onMouseDown={handleTableContainerMouseDown}
      onMouseMove={handleMouseMove}
    >
      <TableHeader
        columns={columns}
        gridTemplateColumns={gridTemplateColumns}
        minTableWidth={tableWidth}
        isAllSelected={isAllSelected}
        isIndeterminate={isIndeterminate}
        onSelectAll={onSelectAll}
        onSort={handleSort}
        sortState={activeSortState}
        renderColumnSettings={renderColumnSettingsTrigger}
      />

      {/* Generation Row */}
      {generationRow?.isVisible && generationRow.content}

      <div
        className={`${styles.tableContent} ${isDragSelecting ? styles.dragSelecting : ''}`}
        style={{ gridTemplateColumns, width: tableWidth }}
        onMouseDown={handleTableContentMouseDown}
      >
        {sortedData.map((item) => {
          const itemId = getItemId(item);
          return (
            <TableRow
              key={itemId}
              item={item}
              columns={columns}
              gridTemplateColumns={gridTemplateColumns}
              isSelected={selectedIds?.has(itemId)}
              onRowClick={onRowClick}
              onSelect={handleSelectionClick(itemId)}
              onEdit={onEdit}
              onClone={onClone}
              onDelete={onDelete}
              onBulkClone={onBulkClone}
              onBulkDelete={onBulkDelete}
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
        })}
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
    </ScrollOverlay>
  );
};

export default DataTable;
