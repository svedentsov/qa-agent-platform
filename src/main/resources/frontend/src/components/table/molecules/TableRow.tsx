import React, { useCallback, useRef } from 'react';
import { TableRowProps } from '../types';
import { TableCheckbox } from '../atoms/TableCheckbox';
import { ContextMenu, ContextMenuItem } from '../atoms/ContextMenu';
import { RowActionsMenu } from './RowActionsMenu';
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
  gridTemplateColumns,
  isSelected,
  onSelect,
  onContextMenu,
  onEdit,
  onClone,
  onDelete,
  renderActions,
  getItemId,
  isDetailing,
}: TableRowProps<T>) => {
  const rowRef = useRef<HTMLDivElement>(null);

  const visibleColumns = columns.filter(col => col.visible).sort((a, b) => a.order - b.order);
  
  // Найти первую колонку с данными (после чекбокса)
  const firstDataColumnKey = visibleColumns.find(col => col.key !== 'checkbox')?.key;

  const handleEdit = useCallback(() => {
    onEdit?.(item);
  }, [item, onEdit]);

  const handleClone = useCallback(() => {
    onClone?.(item);
  }, [item, onClone]);

  const handleDelete = useCallback(() => {
    onDelete?.(item);
  }, [item, onDelete]);

  // Пункты контекстного меню
  const contextMenuItems: ContextMenuItem[] = [
    { label: 'Редактировать', icon: <Pencil size={14} />, onClick: handleEdit },
    ...(onClone ? [{ label: 'Клонировать', icon: <Copy size={14} />, onClick: handleClone }] : []),
    { label: 'Удалить', icon: <Trash2 size={14} />, onClick: handleDelete, danger: true },
  ];

  // Обработчик клика по строке для выбора
  const handleRowClick = useCallback((e: React.MouseEvent) => {
    // Проверяем, был ли клик по интерактивному элементу
    const target = e.target as HTMLElement;
    const isInteractiveElement = 
      target.closest('a') || 
      target.closest('button') || 
      target.closest('input') ||
      target.closest('[role="button"]') ||
      target.closest(`.${styles.checkboxCell}`);
    
    // Если клик был не по интерактивному элементу и есть функция выбора
    if (!isInteractiveElement && onSelect) {
      onSelect(e);
    }
  }, [onSelect]);

  return (
    <ContextMenu
      items={contextMenuItems}
      trigger="contextmenu"
      onContextMenu={onContextMenu}
    >
      <div
        ref={rowRef}
        className={`${styles.tableRow} ${isSelected ? styles.selected : ''}`}
        onClick={handleRowClick}
      >
        {visibleColumns.map(col => {
          if (col.key === 'checkbox') {
            return (
              <div key={col.key} className={`${styles.cell} ${styles.checkboxCell}`}>
                {onSelect && (
                  <TableCheckbox
                    checked={isSelected}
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
              <div key={col.key} className={`${styles.cell} ${styles.cellCenter}`}>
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
              className={`${styles.cell} ${col.key === firstDataColumnKey ? styles.cellFirst : ''} ${col.align === 'right' ? styles.cellRight : col.align === 'center' ? styles.cellCenter : ''}`}
              style={{ width: col.width }}
            >
              {col.render ? col.render(item, col) : String((item as Record<string, unknown>)[col.key] ?? '')}
            </div>
          );
        })}
      </div>
    </ContextMenu>
  );
};

export default TableRow;