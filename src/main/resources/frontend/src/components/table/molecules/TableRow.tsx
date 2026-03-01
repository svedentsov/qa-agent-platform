import React, { useCallback, useRef } from 'react';
import { TableRowProps } from '../types';
import { TableCheckbox } from '../atoms/TableCheckbox';
import { ContextMenu, ContextMenuItem } from '../atoms/ContextMenu';
import { RowActionsMenu } from './RowActionsMenu';
import { Pencil, Trash2 } from 'lucide-react';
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
  onDelete,
  renderActions,
  getItemId,
}: TableRowProps<T>) => {
  const rowRef = useRef<HTMLDivElement>(null);

  const visibleColumns = columns.filter(col => col.visible).sort((a, b) => a.order - b.order);
  
  // Найти первую колонку с данными (после чекбокса)
  const firstDataColumnKey = visibleColumns.find(col => col.key !== 'checkbox')?.key;

  const handleEdit = useCallback(() => {
    onEdit?.(item);
  }, [item, onEdit]);

  const handleDelete = useCallback(() => {
    onDelete?.(item);
  }, [item, onDelete]);

  // Пункты контекстного меню
  const contextMenuItems: ContextMenuItem[] = [
    { label: 'Редактировать', icon: <Pencil size={14} />, onClick: handleEdit },
    { label: 'Удалить', icon: <Trash2 size={14} />, onClick: handleDelete, danger: true },
  ];

  return (
    <ContextMenu
      items={contextMenuItems}
      trigger="contextmenu"
      onContextMenu={onContextMenu}
    >
      <div
        ref={rowRef}
        className={`${styles.tableRow} ${isSelected ? styles.selected : ''}`}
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
                    onDelete={handleDelete}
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