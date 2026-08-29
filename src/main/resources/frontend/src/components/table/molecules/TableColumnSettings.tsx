import {
  useCallback,
  useEffect,
  useId,
  useMemo,
  useRef,
  useState,
} from 'react';
import { createPortal } from 'react-dom';
import { GripVertical, LockKeyhole, RotateCcw, X } from 'lucide-react';
import type { ColumnDef, TableColumnSettingsProps } from '../types';
import styles from '../styles/Table.module.css';

const NON_CONFIGURABLE_COLUMN_KEYS = new Set(['checkbox', 'actions']);

interface SortableColumnItemProps<T> {
  column: ColumnDef<T>;
  canReorder: boolean;
  canMoveUp: boolean;
  canMoveDown: boolean;
  isDragging: boolean;
  onToggleVisibility: (key: string) => void;
  onMove: (key: string, direction: 'up' | 'down') => void;
  onDragStart: (event: React.DragEvent<HTMLButtonElement>) => void;
  onDragOver: (event: React.DragEvent<HTMLDivElement>) => void;
  onDrop: (event: React.DragEvent<HTMLDivElement>) => void;
  onDragEnd: () => void;
}

const SortableColumnItem = <T,>({
  column,
  canReorder,
  canMoveUp,
  canMoveDown,
  isDragging,
  onToggleVisibility,
  onMove,
  onDragStart,
  onDragOver,
  onDrop,
  onDragEnd,
}: SortableColumnItemProps<T>) => {
  const isHideable = column.hideable !== false;
  const settingsLabel = column.settingsLabel ?? column.label;

  const handleReorderKeyDown = (event: React.KeyboardEvent<HTMLButtonElement>) => {
    if (!canReorder) return;
    if (event.key !== 'ArrowUp' && event.key !== 'ArrowDown') return;
    const direction = event.key === 'ArrowUp' ? 'up' : 'down';
    if ((direction === 'up' && !canMoveUp) || (direction === 'down' && !canMoveDown)) return;
    event.preventDefault();
    onMove(column.key, direction);
  };

  return (
    <div
      className={`${styles.columnVisibilityItem} ${isDragging ? styles.columnVisibilityItemDragging : ''}`}
      data-column-key={column.key}
      onDragOver={canReorder ? onDragOver : undefined}
      onDrop={canReorder ? onDrop : undefined}
    >
      <label
        className={`${styles.columnVisibilityLabel} ${!isHideable ? styles.columnVisibilityLabelLocked : ''}`}
        title={!isHideable ? 'Эту колонку нельзя скрыть' : undefined}
      >
        <input
          type="checkbox"
          className={styles.checkbox}
          checked={column.visible}
          disabled={!isHideable}
          onChange={() => onToggleVisibility(column.key)}
        />
        <span className={styles.columnVisibilityName}>{settingsLabel}</span>
        {!isHideable && <LockKeyhole size={14} aria-hidden="true" />}
      </label>

      <button
        type="button"
        className={styles.columnDragHandle}
        disabled={!canReorder}
        draggable={canReorder || undefined}
        title="Перетащите или используйте стрелки вверх и вниз"
        aria-keyshortcuts="ArrowUp ArrowDown"
        aria-label={`Изменить порядок колонки «${settingsLabel}»`}
        onDragStart={canReorder ? onDragStart : undefined}
        onDragEnd={canReorder ? onDragEnd : undefined}
        onKeyDown={handleReorderKeyDown}
      >
        <GripVertical size={16} aria-hidden="true" />
      </button>
    </div>
  );
};

export const TableColumnSettings = <T,>({
  columns,
  onToggleVisibility,
  onMoveColumn,
  onReset,
  trigger,
}: TableColumnSettingsProps<T>) => {
  const [isOpen, setIsOpen] = useState(false);
  const triggerRef = useRef<HTMLDivElement>(null);
  const drawerRef = useRef<HTMLElement>(null);
  const closeButtonRef = useRef<HTMLButtonElement>(null);
  const previouslyFocusedRef = useRef<HTMLElement | null>(null);
  const titleId = useId();
  const descriptionId = useId();
  const [draggedColumnKey, setDraggedColumnKey] = useState<string | null>(null);

  const sortedColumns = useMemo(
    () => [...columns].sort((left, right) => left.order - right.order),
    [columns],
  );
  const configurableColumns = useMemo(
    () => sortedColumns.filter(column => !NON_CONFIGURABLE_COLUMN_KEYS.has(column.key)),
    [sortedColumns],
  );
  const visibleColumnCount = configurableColumns.filter(column => column.visible).length;
  const hiddenHideableColumns = configurableColumns.filter(
    column => !column.visible && column.hideable !== false,
  );

  const closeDrawer = useCallback(() => {
    setIsOpen(false);
    previouslyFocusedRef.current?.focus();
  }, []);

  const handleTriggerClick = useCallback(() => {
    if (isOpen) {
      closeDrawer();
      return;
    }

    previouslyFocusedRef.current = document.activeElement as HTMLElement | null;
    setIsOpen(true);
  }, [closeDrawer, isOpen]);

  useEffect(() => {
    if (!isOpen) return;

    closeButtonRef.current?.focus();
    const handleEscape = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        event.preventDefault();
        closeDrawer();
      }
    };
    const handlePointerDownOutside = (event: PointerEvent) => {
      const target = event.target as Node | null;
      if (
        !target
        || drawerRef.current?.contains(target)
        || triggerRef.current?.contains(target)
      ) return;
      closeDrawer();
    };

    document.addEventListener('keydown', handleEscape);
    document.addEventListener('pointerdown', handlePointerDownOutside);
    return () => {
      document.removeEventListener('keydown', handleEscape);
      document.removeEventListener('pointerdown', handlePointerDownOutside);
    };
  }, [closeDrawer, isOpen]);

  const handleSelectAll = useCallback(() => {
    hiddenHideableColumns.forEach(column => onToggleVisibility(column.key));
  }, [hiddenHideableColumns, onToggleVisibility]);

  const moveColumnTo = useCallback((activeKey: string, overKey: string) => {
    const activeIndex = sortedColumns.findIndex(column => column.key === activeKey);
    const overIndex = sortedColumns.findIndex(column => column.key === overKey);
    if (activeIndex === -1 || overIndex === -1) return;

    const direction = activeIndex < overIndex ? 'down' : 'up';
    const moveCount = Math.abs(activeIndex - overIndex);
    for (let index = 0; index < moveCount; index += 1) {
      onMoveColumn(activeKey, direction);
    }
  }, [onMoveColumn, sortedColumns]);

  const handleDrop = useCallback((overKey: string) => (event: React.DragEvent<HTMLDivElement>) => {
    event.preventDefault();
    const activeKey = draggedColumnKey || event.dataTransfer.getData('text/plain');
    if (activeKey && activeKey !== overKey) moveColumnTo(activeKey, overKey);
    setDraggedColumnKey(null);
  }, [draggedColumnKey, moveColumnTo]);

  const drawer = isOpen ? (
    <aside
      ref={drawerRef}
      className={styles.columnSettingsDrawer}
      role="dialog"
      aria-modal="false"
      aria-labelledby={titleId}
      aria-describedby={descriptionId}
    >
      <p id={descriptionId} className={styles.visuallyHidden}>
        Выберите видимые колонки и измените их порядок перетаскиванием.
      </p>

      <header className={styles.columnSettingsHeader}>
        <h2 id={titleId} className={styles.columnSettingsTitle}>Видимость колонок</h2>
        <div className={styles.columnSettingsHeaderActions}>
          <button
            type="button"
            className={styles.columnSettingsSelectAllButton}
            onClick={handleSelectAll}
            disabled={hiddenHideableColumns.length === 0}
            aria-label={`Выбрать все колонки: отображается ${visibleColumnCount} из ${configurableColumns.length}`}
            title="Выбрать все колонки"
          >
            <span>Все</span>
            <span className={styles.columnSettingsCount} aria-hidden="true">
              {visibleColumnCount}/{configurableColumns.length}
            </span>
          </button>
          <button
            type="button"
            className={styles.columnSettingsResetButton}
            onClick={onReset}
            aria-label="Восстановить по умолчанию"
          >
            <RotateCcw size={16} aria-hidden="true" />
            <span>По умолчанию</span>
          </button>
          <button
            ref={closeButtonRef}
            type="button"
            className={styles.columnSettingsCloseButton}
            onClick={closeDrawer}
            aria-label="Закрыть настройки колонок"
          >
            <X size={16} aria-hidden="true" />
          </button>
        </div>
      </header>

      <div className={styles.columnSettingsScrollArea}>
        <div className={styles.columnVisibilityList}>
              {configurableColumns.map((column, index) => (
                <SortableColumnItem
                  key={column.key}
                  column={column}
                  canReorder={configurableColumns.length > 1}
                  canMoveUp={index > 0}
                  canMoveDown={index < configurableColumns.length - 1}
                  isDragging={draggedColumnKey === column.key}
                  onToggleVisibility={onToggleVisibility}
                  onMove={onMoveColumn}
                  onDragStart={(event) => {
                    setDraggedColumnKey(column.key);
                    event.dataTransfer.effectAllowed = 'move';
                    event.dataTransfer.setData('text/plain', column.key);
                  }}
                  onDragOver={(event) => {
                    if (draggedColumnKey && draggedColumnKey !== column.key) {
                      event.preventDefault();
                      event.dataTransfer.dropEffect = 'move';
                    }
                  }}
                  onDrop={handleDrop(column.key)}
                  onDragEnd={() => setDraggedColumnKey(null)}
                />
              ))}
        </div>
      </div>
    </aside>
  ) : null;

  return (
    <>
      <div ref={triggerRef} className={styles.triggerWrapper} onClick={handleTriggerClick}>
        {trigger}
      </div>
      {drawer && typeof document !== 'undefined' ? createPortal(drawer, document.body) : null}
    </>
  );
};

export default TableColumnSettings;
