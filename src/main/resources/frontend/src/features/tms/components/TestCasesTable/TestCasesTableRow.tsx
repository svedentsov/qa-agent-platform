import React, { useState, useRef, useEffect, useCallback } from 'react';
import * as ReactDOM from 'react-dom';
import { Edit3, Trash2, MoreVertical } from 'lucide-react';
import { TestCase } from '../../types';
import { StatusBadge } from '../StatusBadge';
import { ColumnConfig } from './types';
import styles from './TestCasesTable.module.css';

interface TestCasesTableRowProps {
  testCase: TestCase;
  columns: ColumnConfig[];
  onEdit: (testCase: TestCase) => void;
  onDelete: (testCase: TestCase) => void;
  isSelected?: boolean;
  onSelect?: (e: React.MouseEvent) => void;
}

const formatDate = (dateString: string): string => {
  const date = new Date(dateString);
  return date.toLocaleDateString('ru-RU', {
    day: '2-digit',
    month: '2-digit',
    year: 'numeric',
  });
};

// Компонент меню действий
interface ActionsMenuProps {
  isOpen: boolean;
  position: { top: number; left: number };
  testCase: TestCase;
  onEdit: () => void;
  onDelete: () => void;
  onClose: () => void;
}

const ActionsMenu: React.FC<ActionsMenuProps> = ({
  isOpen,
  position,
  onEdit,
  onDelete,
  onClose,
}) => {
  useEffect(() => {
    const handleClickOutside = (event: MouseEvent) => {
      const target = event.target as HTMLElement;
      if (!target.closest('.testcase-menu-root')) {
        onClose();
      }
    };

    if (isOpen) {
      document.addEventListener('mousedown', handleClickOutside);
    }

    return () => {
      document.removeEventListener('mousedown', handleClickOutside);
    };
  }, [isOpen, onClose]);

  if (!isOpen) return null;

  return ReactDOM.createPortal(
    <div
      className={`${styles.dropdown} testcase-menu-root`}
      style={{ top: position.top, left: position.left }}
    >
      <button className={styles.menuItem} onClick={onEdit}>
        <Edit3 size={14} />
        <span>Редактировать</span>
      </button>
      <button
        className={`${styles.menuItem} ${styles.menuItemDanger}`}
        onClick={onDelete}
      >
        <Trash2 size={14} />
        <span>Удалить</span>
      </button>
    </div>,
    document.body
  );
};

export const TestCasesTableRow: React.FC<TestCasesTableRowProps> = ({
  testCase,
  columns,
  onEdit,
  onDelete,
  isSelected,
  onSelect,
}) => {
  const [isDropdownOpen, setIsDropdownOpen] = useState(false);
  const [dropdownPosition, setDropdownPosition] = useState({ top: 0, left: 0 });
  const [contextMenuPosition, setContextMenuPosition] = useState<{ top: number; left: number } | null>(null);
  const dropdownButtonRef = useRef<HTMLButtonElement>(null);
  const rowRef = useRef<HTMLDivElement>(null);

  const handleDropdownToggle = useCallback((e: React.MouseEvent) => {
    e.stopPropagation();
    if (!isDropdownOpen && dropdownButtonRef.current) {
      const rect = dropdownButtonRef.current.getBoundingClientRect();
      setDropdownPosition({ top: rect.bottom + 4, left: rect.right - 140 });
    }
    setIsDropdownOpen(!isDropdownOpen);
  }, [isDropdownOpen]);

  const handleContextMenu = useCallback((e: React.MouseEvent) => {
    e.preventDefault();
    e.stopPropagation();
    
    // Закрываем обычное dropdown при открытии контекстного меню
    setIsDropdownOpen(false);
    
    // Позиционируем меню у курсора
    setContextMenuPosition({ top: e.clientY, left: e.clientX });
  }, []);

  const closeMenus = useCallback(() => {
    setIsDropdownOpen(false);
    setContextMenuPosition(null);
  }, []);

  const handleAction = useCallback((action: () => void) => {
    action();
    closeMenus();
  }, [closeMenus]);

  const handleDelete = useCallback(() => {
    if (confirm(`Удалить тест-кейс "${testCase.title}"?`)) {
      onDelete(testCase);
    }
    closeMenus();
  }, [testCase, onDelete, closeMenus]);

  const renderCell = (column: ColumnConfig) => {
    switch (column.key) {
      case 'title':
        return (
          <>
            <a 
              href={`/tms/${testCase.id}`} 
              className={styles.titleLink}
              title={testCase.title}
              onClick={(e) => {
                // Обычный клик - открываем в текущей вкладке через onEdit
                // Ctrl+Click / Cmd+Click - браузер сам откроет в новой вкладке
                if (e.ctrlKey || e.metaKey) {
                  return; // Позволяем браузеру обработать стандартное поведение
                }
                e.preventDefault();
                onEdit(testCase);
              }}
            >
              {testCase.title}
            </a>
            {testCase.tags && testCase.tags.length > 0 && (
              <span className={styles.tags}>
                {testCase.tags.slice(0, 2).join(', ')}
                {testCase.tags.length > 2 && '...'}
              </span>
            )}
          </>
        );

      case 'type':
        return <StatusBadge status={testCase.type} type="type" />;

      case 'priority':
        return <StatusBadge status={testCase.priority} type="priority" />;

      case 'status':
        return <StatusBadge status={testCase.status} type="status" />;

      case 'createdAt':
        return <span className={styles.dateCell}>{formatDate(testCase.createdAt)}</span>;

      case 'createdBy':
        return <span className={styles.authorCell} title={testCase.createdBy}>{testCase.createdBy}</span>;

      case 'actions':
        return (
          <div className={styles.actionsMenu} onClick={(e) => e.stopPropagation()}>
            <button
              ref={dropdownButtonRef}
              className={styles.menuBtn}
              onClick={handleDropdownToggle}
              title="Действия"
            >
              <MoreVertical size={16} />
            </button>
          </div>
        );

      default:
        return null;
    }
  };

  // Split columns: skip checkbox, first column (title) and the rest
  const columnsWithoutCheckbox = columns.filter(col => col.key !== 'checkbox');
  const firstColumn = columnsWithoutCheckbox[0];
  const otherColumns = columnsWithoutCheckbox.slice(1);

  return (
    <>
      <div
        ref={rowRef}
        role="row"
        className={`${styles.tableRow} ${isSelected ? styles.selected : ''}`}
        onContextMenu={handleContextMenu}
      >
        {/* Checkbox cell */}
        <div role="cell" className={`${styles.cell} ${styles.checkboxCell}`}>
          <input
            type="checkbox"
            className={styles.checkbox}
            checked={isSelected}
            onClick={(e) => e.stopPropagation()}
            onChange={(e) => onSelect?.(e as any)}
          />
        </div>
        {/* First column (title) */}
        {firstColumn && (
          <div
            key={firstColumn.key}
            role="cell"
            className={`${styles.cell} ${styles[firstColumn.key]} ${styles.firstDataCell} ${['type', 'priority', 'status', 'createdAt', 'createdBy'].includes(firstColumn.key) ? styles.cellRight : ''}`}
            style={{ width: firstColumn.width }}
          >
            {renderCell(firstColumn)}
          </div>
        )}
        {/* Other columns */}
        {otherColumns.map((column) => (
          <div
            key={column.key}
            role="cell"
            className={`${styles.cell} ${styles[column.key]} ${['type', 'priority', 'status', 'createdAt', 'createdBy'].includes(column.key) ? styles.cellRight : ''}`}
            style={{ width: column.width }}
          >
            {renderCell(column)}
          </div>
        ))}
      </div>
      
      {/* Обычное dropdown меню */}
      <ActionsMenu
        isOpen={isDropdownOpen}
        position={dropdownPosition}
        testCase={testCase}
        onEdit={() => handleAction(() => onEdit(testCase))}
        onDelete={handleDelete}
        onClose={closeMenus}
      />
      
      {/* Контекстное меню по ПКМ */}
      {contextMenuPosition && (
        <ActionsMenu
          isOpen={true}
          position={contextMenuPosition}
          testCase={testCase}
          onEdit={() => handleAction(() => onEdit(testCase))}
          onDelete={handleDelete}
          onClose={closeMenus}
        />
      )}
    </>
  );
};
