import React, { useCallback, useRef } from 'react';
import { TableRowProps } from '../types';
import { TableCheckbox } from '../atoms/TableCheckbox';
import { TableCellValue } from '../atoms/TableCellValue';
import { ContextMenu } from '../../menu/molecules';
import { RowActionsMenu } from '../../menu/organisms';
import type { ContextMenuItem } from '../../menu/molecules';
import { Pencil, Trash2, Copy } from 'lucide-react';
import styles from '../styles/Table.module.css';

/**
 * Молекула: Строка таблицы
 * Объединяет атомы (Checkbox, ContextMenu) и молекулы (RowActionsMenu)
 * для формирования функциональной строки таблицы
 */
export const TableRow = <T,>({
  item,
  columns,
  isSelected,
  onRowClick,
  onSelect,
  onEdit,
  onClone,
  onDelete,
  onBulkClone,
  onBulkDelete,
  getAdditionalContextMenuItems,
  cloneDisabled,
  deleteDisabled,
  renderActions,
  getItemId,
  isDetailing,
  isProcessing,
  selectOnRowClick = false,
  isDragSelecting,
  onMouseDown,
  onMouseEnter,
  onAuxClick,
  selectedIds,
  selectedItems,
  getRowLabel,
  renderCheckbox,
}: TableRowProps<T>) => {
  const rowRef = useRef<HTMLDivElement>(null);

  const safeColumns = columns ?? [];
  const visibleColumns = safeColumns.filter(col => col.visible).sort((a, b) => a.order - b.order);
  const hasCheckboxColumn = visibleColumns.some(col => col.key === 'checkbox');
  const canSelectRow = hasCheckboxColumn && Boolean(onSelect);
  
  // Найти первую колонку с данными (после чекбокса)
  const firstDataColumnKey = visibleColumns.find(col => col.key !== 'checkbox')?.key;

  // Определяем, есть ли множественное выделение
  const hasMultipleSelection = selectedIds && selectedIds.size > 1 && isSelected;
  const selectedCount = selectedIds?.size ?? 0;
  const actionItems = hasMultipleSelection && selectedItems ? selectedItems : [item];
  const rowLabel = getRowLabel?.(item);

  const handleEdit = useCallback(() => {
    onEdit?.(item);
  }, [item, onEdit]);

  const handleClone = useCallback(() => {
    // Если выделено несколько элементов и есть массовый обработчик - используем его
    if (hasMultipleSelection && selectedItems && onBulkClone) {
      onBulkClone(selectedItems);
    } else if (hasMultipleSelection && selectedItems && onClone) {
      // Fallback: вызываем для каждого элемента отдельно
      selectedItems.forEach(selectedItem => onClone?.(selectedItem));
    } else {
      onClone?.(item);
    }
  }, [item, onClone, onBulkClone, hasMultipleSelection, selectedItems]);

  const handleDelete = useCallback(() => {
    // Если выделено несколько элементов и есть массовый обработчик - используем его
    if (hasMultipleSelection && selectedItems && onBulkDelete) {
      onBulkDelete(selectedItems);
    } else if (hasMultipleSelection && selectedItems && onDelete) {
      // Fallback: вызываем для каждого элемента отдельно
      selectedItems.forEach(selectedItem => onDelete?.(selectedItem));
    } else {
      onDelete?.(item);
    }
  }, [item, onDelete, onBulkDelete, hasMultipleSelection, selectedItems]);

  // Пункты контекстного меню
  const contextMenuItems: ContextMenuItem[] = [
    ...(onEdit ? [{
      key: 'edit',
      label: 'Редактировать',
      icon: <Pencil size={16} />,
      onClick: handleEdit,
    }] : []),
    ...(onClone ? [{ 
      key: 'clone', 
      label: hasMultipleSelection ? `Клонировать (${selectedCount})` : 'Клонировать', 
      icon: <Copy size={16} />,
      onClick: handleClone,
      disabled: cloneDisabled,
    }] : []),
    ...(onDelete ? [{
      key: 'delete', 
      label: hasMultipleSelection ? `Удалить (${selectedCount})` : 'Удалить', 
      icon: <Trash2 size={16} />,
      onClick: handleDelete, 
      variant: 'danger' as const,
      disabled: deleteDisabled,
    }] : []),
    ...(getAdditionalContextMenuItems?.(item, actionItems) ?? []),
  ];

  // Обработчик mouseDown для drag selection
  const handleMouseDown = useCallback((e: React.MouseEvent) => {
    onMouseDown?.(e);
  }, [onMouseDown]);

  // Обработчик mouseEnter для drag selection
  const handleMouseEnter = useCallback(() => {
    onMouseEnter?.();
  }, [onMouseEnter]);

  const handleDataCellMouseEnter = useCallback(() => {
    handleMouseEnter();
  }, [handleMouseEnter]);

  // Обработчик auxClick для средней кнопки мыши
  const handleAuxClick = useCallback((e: React.MouseEvent) => {
    onAuxClick?.(e);
  }, [onAuxClick]);

  const handleRowClick = useCallback((e: React.MouseEvent) => {
    const isModifiedClick = e.shiftKey || e.ctrlKey || e.metaKey;

    if (isDragSelecting && !isModifiedClick) {
      return;
    }

    const selectedText = window.getSelection()?.toString().trim();
    if (selectedText) {
      return;
    }

    const target = e.target as HTMLElement;
    if (isModifiedClick) {
      const isBlockingInteractiveTarget = Boolean(
        target.closest('a[href]') ||
        target.closest('button') ||
        target.closest('input') ||
        target.closest('textarea') ||
        target.closest('select')
      );

      if (!isBlockingInteractiveTarget && canSelectRow) {
        e.preventDefault();
        onSelect?.(e);
      }
      return;
    }

    if (
      target.closest('button') ||
      target.closest('a') ||
      target.closest('input') ||
      target.closest('textarea') ||
      target.closest('select') ||
      target.closest('[role="button"]')
    ) {
      return;
    }

    if (onRowClick) {
      onRowClick(item);
      return;
    }

    if (selectOnRowClick && canSelectRow) {
      onSelect?.(e);
    }
  }, [canSelectRow, isDragSelecting, item, onRowClick, onSelect, selectOnRowClick]);

  const handleModifiedRowClickCapture = useCallback((e: React.MouseEvent) => {
    if (!(e.shiftKey || e.ctrlKey || e.metaKey) || !canSelectRow) {
      return;
    }

    const selectedText = window.getSelection()?.toString().trim();
    if (selectedText) {
      return;
    }

    const target = e.target as HTMLElement;
    // Preserve the browser's native modified-link behavior. Other controls
    // belong to the row-selection gesture when a modifier is held.
    if (target.closest('a[href]')) {
      return;
    }

    // The checkbox owns its native click and invokes onSelect itself. Keep it
    // out of the row-level capture handler so Ctrl+clicking the checkbox does
    // not toggle the same row twice.
    if (target.closest(`.${styles.checkboxCell}`)) {
      return;
    }

    e.preventDefault();
    e.stopPropagation();
    onSelect?.(e);
  }, [canSelectRow, onSelect]);

  const handleActionCellClick = useCallback((e: React.MouseEvent) => {
    if (!(e.shiftKey || e.ctrlKey || e.metaKey)) {
      return;
    }

    const selectedText = window.getSelection()?.toString().trim();
    if (selectedText) {
      return;
    }

    if (!canSelectRow) {
      return;
    }

    e.preventDefault();
    onSelect?.(e);
  }, [canSelectRow, onSelect]);

  const handleRowKeyDown = useCallback((event: React.KeyboardEvent<HTMLDivElement>) => {
    if (!onRowClick) return;
    const target = event.target as HTMLElement;
    if (target.closest('button, a, input, textarea, select, [role="button"]')) return;
    if (event.key !== 'Enter' && event.key !== ' ') return;
    event.preventDefault();
    onRowClick(item);
  }, [item, onRowClick]);

  return (
    <ContextMenu items={contextMenuItems}>
      <div
        ref={rowRef}
        data-table-row="true"
        data-row-id={getItemId(item)}
        role="row"
        aria-label={rowLabel}
        aria-selected={isSelected}
        aria-busy={isProcessing || undefined}
        className={`${styles.tableRow} ${onRowClick ? styles.tableRowInteractive : ''} ${isSelected ? styles.selected : ''} ${isDetailing ? styles.detailing : ''} ${isProcessing ? styles.processing : ''}`}
        onClickCapture={handleModifiedRowClickCapture}
        onAuxClick={handleAuxClick}
        onKeyDown={handleRowKeyDown}
      >
        {visibleColumns.map(col => {
          if (col.key === 'checkbox') {
            return (
              <div
                key={col.key}
                data-column-key={col.key}
                data-label={col.label || 'Выбор'}
                data-row-id={getItemId(item)}
                className={`${styles.cell} ${styles.checkboxCell}`}
                role="cell"
              >
                {renderCheckbox
                  ? renderCheckbox(item)
                  : onSelect && (
                  <TableCheckbox
                    checked={isSelected}
                    ariaLabel={`Выбрать строку ${getItemId(item)}`}
                    onClick={(e) => {
                      e.stopPropagation();
                      onSelect(e);
                    }}
                  />
                )}
              </div>
            );
          }

          if (col.key === 'actions') {
            return (
              <div
                key={col.key}
                data-column-key={col.key}
                data-label={col.label || 'Действия'}
                data-row-id={getItemId(item)}
                className={`${styles.cell} ${styles.cellCenter}`}
                role="cell"
                aria-label={rowLabel ? `Действия: ${rowLabel}` : 'Действия со строкой'}
                onClick={handleActionCellClick}
              >
                {renderActions ? (
                  renderActions(item)
                ) : (
                  <RowActionsMenu
                    onEdit={handleEdit}
                    onClone={onClone ? handleClone : undefined}
                    onDelete={handleDelete}
                    isDetailing={isDetailing}
                  />
                )}
              </div>
            );
          }

          return (
            <div
              key={col.key}
              data-column-key={col.key}
              data-label={col.label}
              data-row-id={getItemId(item)}
              data-table-cell-cardinality="one"
              className={`${styles.cell} ${col.key === firstDataColumnKey
                ? (hasCheckboxColumn ? styles.cellFirst : styles.cellFirstNoCheckbox)
                : ''} ${col.key === 'progress' ? styles.cellProgress : ''}`}
              role="cell"
              tabIndex={onRowClick && col.key === firstDataColumnKey ? 0 : undefined}
              aria-label={onRowClick && col.key === firstDataColumnKey ? rowLabel : undefined}
              onClick={handleRowClick}
              onMouseDown={handleMouseDown}
              onMouseEnter={handleDataCellMouseEnter}
            >
              {col.render
                ? col.render(item, col)
                : (
                  <TableCellValue>
                    {col.renderValue
                      ? col.renderValue(item, col)
                      : String((item as Record<string, unknown>)[col.key] ?? '')}
                  </TableCellValue>
                )}
            </div>
          );
        })}
      </div>
    </ContextMenu>
  );
};

export default TableRow;
