import { useState, useEffect, useCallback, useMemo } from 'react';
import { ColumnDef, TableSettings } from '../types';

const STORAGE_KEY_PREFIX = 'table-settings-';

const cloneColumns = <T,>(columns: ColumnDef<T>[]): ColumnDef<T>[] => (
  columns.map(column => ({ ...column }))
);

type UseTableSettingsOptions = {
  columnOrderRevision?: number;
  columnVisibilityRevision?: number;
};

type StoredTableSettings<T> = TableSettings<T> & {
  columnOrderRevision?: number;
  columnVisibilityRevision?: number;
};

export function useTableSettings<T>(
  tableId: string,
  defaultColumns: ColumnDef<T>[],
  options: UseTableSettingsOptions = {},
) {
  const storageKey = `${STORAGE_KEY_PREFIX}${tableId}`;
  const { columnOrderRevision, columnVisibilityRevision } = options;

  const [settings, setSettings] = useState<TableSettings<T>>(() => ({
    columns: cloneColumns(defaultColumns),
  }));
  const [isLoaded, setIsLoaded] = useState(false);

  useEffect(() => {
    try {
      const stored = localStorage.getItem(storageKey);
      if (stored) {
        const parsed = JSON.parse(stored) as StoredTableSettings<T>;
        const shouldAdoptDefaultOrder = columnOrderRevision !== undefined
          && parsed.columnOrderRevision !== columnOrderRevision;
        const shouldAdoptDefaultVisibility = columnVisibilityRevision
          !== undefined
          && parsed.columnVisibilityRevision !== columnVisibilityRevision;
        // Merge с дефолтными значениями, чтобы новые свойства (например, align) применялись
        // Приоритет: дефолтные значения для новых свойств, сохранённые для пользовательских настроек
        const mergedColumns = defaultColumns.map(defaultCol => {
          const storedCol = parsed.columns.find(c => c.key === defaultCol.key);
          if (storedCol) {
            return {
              ...defaultCol,
              visible: shouldAdoptDefaultVisibility
                ? defaultCol.visible
                : storedCol.visible,
              order: shouldAdoptDefaultOrder
                ? defaultCol.order
                : storedCol.order,
            };
          }
          return defaultCol;
        });
        setSettings({ columns: mergedColumns });
      }
    } catch (e) {
      console.error('Не удалось загрузить настройки таблицы:', e);
    }
    setIsLoaded(true);
  }, [
    columnOrderRevision,
    columnVisibilityRevision,
    defaultColumns,
    storageKey,
  ]);

  useEffect(() => {
    if (isLoaded) {
      try {
        const persistedSettings: StoredTableSettings<T> = {
          ...settings,
          ...(columnOrderRevision === undefined
            ? {}
            : { columnOrderRevision }),
          ...(columnVisibilityRevision === undefined
            ? {}
            : { columnVisibilityRevision }),
        };
        localStorage.setItem(storageKey, JSON.stringify(persistedSettings));
      } catch (e) {
        console.error('Не удалось сохранить настройки таблицы:', e);
      }
    }
  }, [
    columnOrderRevision,
    columnVisibilityRevision,
    settings,
    storageKey,
    isLoaded,
  ]);

  const toggleColumnVisibility = useCallback((key: string) => {
    setSettings(prev => ({
      ...prev,
      columns: prev.columns.map(col =>
        col.key === key ? { ...col, visible: !col.visible } : col
      ),
    }));
  }, []);

  const moveColumn = useCallback((key: string, direction: 'up' | 'down') => {
    setSettings(prev => {
      const columns = cloneColumns(prev.columns)
        .sort((left, right) => left.order - right.order);
      const index = columns.findIndex(col => col.key === key);
      if (index === -1) return prev;

      const newIndex = direction === 'up' ? index - 1 : index + 1;
      if (newIndex < 0 || newIndex >= columns.length) return prev;

      [columns[index], columns[newIndex]] = [columns[newIndex], columns[index]];
      return {
        ...prev,
        columns: columns.map((column, columnIndex) => ({
          ...column,
          order: columnIndex,
        })),
      };
    });
  }, []);

  const resetSettings = useCallback(() => {
    setSettings({
      columns: cloneColumns(defaultColumns),
    });
  }, [defaultColumns]);

  const visibleColumns = useMemo(
    () => settings.columns.filter(col => col.visible).sort((a, b) => a.order - b.order),
    [settings.columns]
  );

  const gridTemplateColumns = useMemo(
    () => visibleColumns.map(col => col.width).join(' '),
    [visibleColumns]
  );

  return {
    columns: settings.columns,
    visibleColumns,
    isLoaded,
    toggleColumnVisibility,
    moveColumn,
    resetSettings,
    gridTemplateColumns,
  };
}

export function useTableSelection(itemIds: string[]) {
  const [selectedIds, setSelectedIds] = useState<Set<string>>(new Set());

  useEffect(() => {
    setSelectedIds(new Set());
  }, [itemIds.join(',')]);

  const selectRow = useCallback((id: string) => {
    setSelectedIds(prev => {
      const next = new Set(prev);
      if (next.has(id)) {
        next.delete(id);
      } else {
        next.add(id);
      }
      return next;
    });
  }, []);

  const selectAll = useCallback(() => {
    setSelectedIds(prev => {
      if (prev.size === itemIds.length) {
        return new Set();
      }
      return new Set(itemIds);
    });
  }, [itemIds]);

  const clearSelection = useCallback(() => {
    setSelectedIds(new Set());
  }, []);

  const isAllSelected = selectedIds.size === itemIds.length && itemIds.length > 0;
  const isIndeterminate = selectedIds.size > 0 && selectedIds.size < itemIds.length;

  return {
    selectedIds,
    isAllSelected,
    isIndeterminate,
    selectAll,
    selectRow,
    clearSelection,
    setSelectedIds,
  };
}
