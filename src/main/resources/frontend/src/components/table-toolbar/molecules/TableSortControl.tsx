import { ArrowDown, ArrowUp, ArrowUpDown, Check } from 'lucide-react';
import React, { useEffect, useMemo, useRef, useState } from 'react';
import { Popover } from '../../Popover';
import type { ColumnDef, SortState } from '../../table/types';
import { TableToolbarButton } from '../atoms';
import { TABLE_FILTER_OPEN_EVENT } from './TableFilterControl';
import styles from './TableSortControl.module.css';

type SortColumn<T> = Pick<
  ColumnDef<T>,
  'key' | 'label' | 'settingsLabel' | 'sortable'
>;

export interface TableSortControlProps<T> {
  columns: readonly SortColumn<T>[];
  sortState: SortState;
  onSort: (field: string) => void;
  sortStates?: readonly SortState[];
  onSortStatesChange?: (sortStates: SortState[]) => void;
  className?: string;
  ariaLabel?: string;
}

const focusAdjacentOption = (
  event: React.KeyboardEvent<HTMLButtonElement>,
) => {
  if (!['ArrowDown', 'ArrowUp', 'Home', 'End'].includes(event.key)) return;
  const optionContainer = event.currentTarget.closest('[data-sort-options]')
    ?? event.currentTarget.parentElement;
  const options = Array.from(
    optionContainer?.querySelectorAll<HTMLButtonElement>(
      '[role="menuitemradio"], [data-sort-column-toggle="true"]',
    ) ?? [],
  );
  if (options.length === 0) return;
  event.preventDefault();
  const currentIndex = Math.max(options.indexOf(event.currentTarget), 0);
  const nextIndex = event.key === 'Home'
    ? 0
    : event.key === 'End'
      ? options.length - 1
      : event.key === 'ArrowDown'
        ? (currentIndex + 1) % options.length
        : (currentIndex - 1 + options.length) % options.length;
  options[nextIndex]?.focus();
};

export const TableSortControl = <T,>({
  columns,
  sortState,
  onSort,
  sortStates,
  onSortStatesChange,
  className = '',
  ariaLabel = 'Сортировка таблицы',
}: TableSortControlProps<T>) => {
  const [isOpen, setIsOpen] = useState(false);
  const controlIdRef = useRef(Symbol('table-sort-control'));
  const triggerRef = useRef<HTMLButtonElement>(null);
  const panelRef = useRef<HTMLDivElement>(null);
  const availableColumns = useMemo(
    () => columns.filter(column => column.sortable),
    [columns],
  );
  const multiple = sortStates != null && onSortStatesChange != null;
  const activeSortStates = useMemo(() => {
    const source = multiple ? sortStates : [sortState];
    const availableKeys = new Set(availableColumns.map(column => column.key));
    const seen = new Set<string>();
    return source.filter((state) => {
      if (!state.field || !availableKeys.has(state.field)
        || seen.has(state.field)) {
        return false;
      }
      seen.add(state.field);
      return true;
    });
  }, [availableColumns, multiple, sortState, sortStates]);
  const activeColumn = useMemo(
    () => availableColumns.find(column => (
      column.key === activeSortStates[0]?.field
    )),
    [activeSortStates, availableColumns],
  );

  useEffect(() => {
    const closeForOtherControl = (event: Event) => {
      if (
        event instanceof CustomEvent
        && event.detail === controlIdRef.current
      ) {
        return;
      }
      setIsOpen(false);
    };
    document.addEventListener(TABLE_FILTER_OPEN_EVENT, closeForOtherControl);
    return () => document.removeEventListener(
      TABLE_FILTER_OPEN_EVENT,
      closeForOtherControl,
    );
  }, []);

  useEffect(() => {
    if (!isOpen) return undefined;
    const closeOnPageScroll = (event: Event) => {
      const target = event.target;
      if (target instanceof HTMLElement && panelRef.current?.contains(target)) {
        return;
      }
      setIsOpen(false);
    };
    window.addEventListener('scroll', closeOnPageScroll, true);
    document.addEventListener('scroll', closeOnPageScroll, true);
    return () => {
      window.removeEventListener('scroll', closeOnPageScroll, true);
      document.removeEventListener('scroll', closeOnPageScroll, true);
    };
  }, [isOpen]);

  if (availableColumns.length === 0) return null;

  const primarySortState = activeSortStates[0];
  const hasActiveSort = Boolean(activeColumn && primarySortState);
  const columnLabel = activeSortStates.length > 1
    ? `Сортировка · ${activeSortStates.length}`
    : activeColumn?.settingsLabel ?? activeColumn?.label ?? 'Сортировка';
  const directionLabel = primarySortState?.desc
    ? 'по убыванию'
    : 'по возрастанию';
  const nextDirectionLabel = primarySortState?.desc
    ? 'по возрастанию'
    : 'по убыванию';
  const activeSortDescription = activeSortStates.map((state) => {
    const column = availableColumns.find(item => item.key === state.field);
    const label = column?.settingsLabel ?? column?.label ?? state.field;
    return `${label}, ${state.desc ? 'по убыванию' : 'по возрастанию'}`;
  }).join('; ');
  const groupLabel = hasActiveSort
    ? `${ariaLabel}: ${activeSortDescription}`
    : `${ariaLabel}: не выбрана`;
  const toggleOpen = () => {
    if (isOpen) {
      setIsOpen(false);
      return;
    }
    document.dispatchEvent(new CustomEvent(TABLE_FILTER_OPEN_EVENT, {
      detail: controlIdRef.current,
    }));
    setIsOpen(true);
  };
  const updateSortStates = (next: SortState[]) => {
    onSortStatesChange?.(next);
  };

  return (
    <div
      className={`${styles.control} ${className}`}
      role="group"
      aria-label={groupLabel}
    >
      <Popover
        trigger={(
          <TableToolbarButton
            ref={triggerRef}
            type="button"
            className={styles.columnButton}
            iconOnly={false}
            active={hasActiveSort}
            aria-label={hasActiveSort
              ? activeSortStates.length > 1
                ? `Столбцы сортировки: ${activeSortStates.length}. Открыть настройки`
                : `Столбец сортировки: ${columnLabel}. Открыть список столбцов`
              : 'Столбец сортировки не выбран. Открыть список столбцов'}
            onMouseDown={event => event.stopPropagation()}
            onTouchStart={event => event.stopPropagation()}
            onClick={toggleOpen}
          >
            {columnLabel}
          </TableToolbarButton>
        )}
        isOpen={isOpen}
        onClose={() => setIsOpen(false)}
        triggerRef={triggerRef}
        position="bottom"
        role={multiple ? 'dialog' : 'menu'}
        ariaLabel={multiple
          ? 'Настройка множественной сортировки'
          : 'Выбор столбца сортировки'}
      >
        <div ref={panelRef} className={styles.panel}>
          <span className={styles.panelLabel}>
            {multiple ? 'Столбцы сортировки' : 'Столбец сортировки'}
          </span>
          {multiple && (
            <span className={styles.panelHint}>
              Нажмите название, чтобы включить или выключить столбец
            </span>
          )}
          <div className={styles.options} data-sort-options="true">
            {availableColumns.map(column => {
              const optionLabel = column.settingsLabel ?? column.label;
              const sortIndex = activeSortStates.findIndex(
                state => state.field === column.key,
              );
              const isSelected = sortIndex >= 0;
              const columnSortState = activeSortStates[sortIndex];
              if (multiple) {
                return (
                  <div
                    key={column.key}
                    className={styles.multiOption}
                    data-active={isSelected || undefined}
                  >
                    <button
                      type="button"
                      role="checkbox"
                      aria-checked={isSelected}
                      aria-label={`${optionLabel}: ${isSelected
                        ? `сортировка ${columnSortState?.desc
                          ? 'по убыванию'
                          : 'по возрастанию'}`
                        : 'сортировка выключена'}`}
                      className={styles.sortToggle}
                      data-sort-column-toggle="true"
                      onKeyDown={focusAdjacentOption}
                      onClick={() => updateSortStates(isSelected
                        ? activeSortStates.filter(
                          state => state.field !== column.key,
                        )
                        : [...activeSortStates, {
                          field: column.key,
                          desc: false,
                        }])}
                    >
                      {isSelected && (
                        <span
                          className={styles.priority}
                          aria-label={`Приоритет ${sortIndex + 1}`}
                        >
                          {sortIndex + 1}
                        </span>
                      )}
                      <span>{optionLabel}</span>
                    </button>
                    <button
                      type="button"
                      className={styles.inlineDirection}
                      disabled={!isSelected}
                      aria-label={isSelected
                        ? `${optionLabel}: ${columnSortState?.desc
                          ? 'по убыванию. Изменить на по возрастанию'
                          : 'по возрастанию. Изменить на по убыванию'}`
                        : `${optionLabel}: сначала включите сортировку`}
                      onClick={() => {
                        if (!isSelected) return;
                        updateSortStates(activeSortStates.map((state, index) => (
                          index === sortIndex
                            ? { ...state, desc: !state.desc }
                            : state
                        )));
                      }}
                    >
                      {columnSortState?.desc
                        ? <ArrowDown size={16} aria-hidden="true" />
                        : <ArrowUp size={16} aria-hidden="true" />}
                    </button>
                  </div>
                );
              }
              return (
                <button
                  key={column.key}
                  type="button"
                  role="menuitemradio"
                  aria-checked={isSelected}
                  className={styles.option}
                  onKeyDown={focusAdjacentOption}
                  onClick={() => {
                    if (!isSelected) onSort(column.key);
                    setIsOpen(false);
                  }}
                >
                  <span>{optionLabel}</span>
                  {isSelected && <Check size={16} aria-hidden="true" />}
                </button>
              );
            })}
          </div>
        </div>
      </Popover>
      <TableToolbarButton
        type="button"
        className={styles.directionButton}
        icon={!hasActiveSort
          ? <ArrowUpDown size={16} aria-hidden="true" />
          : sortState.desc
            ? <ArrowDown size={16} aria-hidden="true" />
            : <ArrowUp size={16} aria-hidden="true" />}
        title={hasActiveSort
          ? `Сейчас ${directionLabel}. Изменить на ${nextDirectionLabel}`
          : 'Сначала выберите столбец сортировки'}
        aria-label={hasActiveSort
          ? `Направление сортировки: ${directionLabel}. Изменить на ${nextDirectionLabel}`
          : 'Направление сортировки: сначала выберите столбец'}
        disabled={!hasActiveSort}
        onClick={() => {
          if (!activeColumn) return;
          if (multiple) {
            updateSortStates(activeSortStates.map((state, index) => (
              index === 0 ? { ...state, desc: !state.desc } : state
            )));
            return;
          }
          onSort(activeColumn.key);
        }}
      />
    </div>
  );
};
