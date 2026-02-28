import React, { useState, useCallback, useRef, useEffect } from 'react';
import { TableRowProps, ColumnDef } from '../types';
import { TableCheckbox } from '../atoms/TableCheckbox';
import { ActionsMenu } from './ActionsMenu';
import { MoreHorizontal, Pencil, Trash2 } from 'lucide-react';
import styles from '../styles/Table.module.css';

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
  const [showMenu, setShowMenu] = useState(false);
  const [menuPosition, setMenuPosition] = useState({ top: 0, left: 0 });
  const menuButtonRef = useRef<HTMLButtonElement>(null);

  const visibleColumns = columns.filter(col => col.visible).sort((a, b) => a.order - b.order);
  
  // Найти первую колонку с данными (после чекбокса)
  const firstDataColumnKey = visibleColumns.find(col => col.key !== 'checkbox')?.key;

  const handleContextMenu = useCallback((e: React.MouseEvent) => {
    e.preventDefault();
    onContextMenu?.(e);
  }, [onContextMenu]);

  const handleMenuClick = useCallback((e: React.MouseEvent) => {
    e.stopPropagation();
    const rect = (e.target as HTMLElement).getBoundingClientRect();
    setMenuPosition({ top: rect.bottom + 4, left: rect.right - 140 });
    setShowMenu(prev => !prev);
  }, []);

  const handleEdit = useCallback(() => {
    setShowMenu(false);
    onEdit?.(item);
  }, [item, onEdit]);

  const handleDelete = useCallback(() => {
    setShowMenu(false);
    onDelete?.(item);
  }, [item, onDelete]);

  useEffect(() => {
    if (!showMenu) return;
    const handleClickOutside = (e: MouseEvent) => {
      if (menuButtonRef.current && !menuButtonRef.current.contains(e.target as Node)) {
        setShowMenu(false);
      }
    };
    document.addEventListener('mousedown', handleClickOutside);
    return () => document.removeEventListener('mousedown', handleClickOutside);
  }, [showMenu]);

  const menuItems = [
    { label: 'Редактировать', icon: <Pencil size={14} />, onClick: handleEdit },
    { label: 'Удалить', icon: <Trash2 size={14} />, onClick: handleDelete, danger: true },
  ];

  return (
    <div
      className={`${styles.tableRow} ${isSelected ? styles.selected : ''}`}
      onContextMenu={handleContextMenu}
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
                <div className={styles.actionsMenu}>
                  <button
                    ref={menuButtonRef}
                    className={styles.menuBtn}
                    onClick={handleMenuClick}
                  >
                    <MoreHorizontal size={16} />
                  </button>
                  {showMenu && (
                    <ActionsMenu
                      isOpen={showMenu}
                      position={menuPosition}
                      items={menuItems}
                      onClose={() => setShowMenu(false)}
                    />
                  )}
                </div>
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
  );
};

export default TableRow;