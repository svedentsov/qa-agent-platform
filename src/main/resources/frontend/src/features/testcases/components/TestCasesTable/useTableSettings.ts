import { useState, useEffect, useCallback, useRef } from 'react';
import { ColumnConfig, TableSettings, DEFAULT_COLUMNS, PAGE_SIZE_OPTIONS } from './types';

const STORAGE_KEY = 'testCasesTableSettings';

const getDefaultSettings = (): TableSettings => ({
  columns: DEFAULT_COLUMNS,
  pageSize: 25,
});

export interface SelectionState {
  selectedIds: Set<string>;
  isAllSelected: boolean;
  isIndeterminate: boolean;
}

// Load settings from localStorage
const loadSettingsFromStorage = (): TableSettings => {
  try {
    const stored = localStorage.getItem(STORAGE_KEY);
    if (stored) {
      const parsed = JSON.parse(stored) as TableSettings;
      // Merge with defaults to ensure new columns are included
      const mergedColumns = DEFAULT_COLUMNS.map(defaultCol => {
        const storedCol = parsed.columns.find(c => c.key === defaultCol.key);
        return storedCol
          ? { ...defaultCol, visible: storedCol.visible, order: storedCol.order }
          : defaultCol;
      });
      return {
        columns: mergedColumns,
        pageSize: parsed.pageSize || 25,
      };
    }
  } catch (error) {
    console.error('Failed to load table settings:', error);
  }
  return getDefaultSettings();
};

export const useTableSettings = (testCaseIds: string[] = []) => {
  const [settings, setSettings] = useState<TableSettings>(getDefaultSettings());
  const [isLoaded, setIsLoaded] = useState(false);
  const [selectedIds, setSelectedIds] = useState<Set<string>>(new Set());
  const isUpdatingRef = useRef(false);

  // Load settings from localStorage on mount
  useEffect(() => {
    setSettings(loadSettingsFromStorage());
    setIsLoaded(true);
  }, []);

  // Reset selection when test cases change
  useEffect(() => {
    setSelectedIds(new Set());
  }, [testCaseIds.join(',')]);

  // Selection helpers
  const isAllSelected = testCaseIds.length > 0 && selectedIds.size === testCaseIds.length;
  const isIndeterminate = selectedIds.size > 0 && selectedIds.size < testCaseIds.length;

  const selectAll = useCallback(() => {
    if (isAllSelected) {
      setSelectedIds(new Set());
    } else {
      setSelectedIds(new Set(testCaseIds));
    }
  }, [testCaseIds, isAllSelected]);

  const selectRow = useCallback((id: string) => {
    setSelectedIds(prev => {
      const newSet = new Set(prev);
      if (newSet.has(id)) {
        newSet.delete(id);
      } else {
        newSet.add(id);
      }
      return newSet;
    });
  }, []);

  const clearSelection = useCallback(() => {
    setSelectedIds(new Set());
  }, []);

  // Listen for storage changes from other components/tabs
  useEffect(() => {
    const handleStorageChange = (event: StorageEvent) => {
      if (event.key === STORAGE_KEY && !isUpdatingRef.current) {
        setSettings(loadSettingsFromStorage());
      }
    };

    // Listen for custom event for same-tab synchronization
    const handleCustomChange = () => {
      if (!isUpdatingRef.current) {
        setSettings(loadSettingsFromStorage());
      }
    };

    window.addEventListener('storage', handleStorageChange);
    window.addEventListener('testcases-settings-changed', handleCustomChange);
    return () => {
      window.removeEventListener('storage', handleStorageChange);
      window.removeEventListener('testcases-settings-changed', handleCustomChange);
    };
  }, []);

  // Save settings to localStorage
  const saveSettings = useCallback((newSettings: TableSettings) => {
    try {
      localStorage.setItem(STORAGE_KEY, JSON.stringify(newSettings));
      setSettings(newSettings);
    } catch (error) {
      console.error('Failed to save table settings:', error);
    }
  }, []);

  // Toggle column visibility
  const toggleColumnVisibility = useCallback((key: string) => {
    isUpdatingRef.current = true;
    setSettings(prev => {
      const newColumns = prev.columns.map(col =>
        col.key === key ? { ...col, visible: !col.visible } : col
      );
      const newSettings = { ...prev, columns: newColumns };
      localStorage.setItem(STORAGE_KEY, JSON.stringify(newSettings));
      // Dispatch custom event for same-tab synchronization
      window.dispatchEvent(new CustomEvent('testcases-settings-changed'));
      // Reset the flag after the current execution
      setTimeout(() => { isUpdatingRef.current = false; }, 0);
      return newSettings;
    });
  }, []);

  // Move column up/down
  const moveColumn = useCallback((key: string, direction: 'up' | 'down') => {
    isUpdatingRef.current = true;
    setSettings(prev => {
      const sortedColumns = [...prev.columns]
        .filter(col => col.visible)
        .sort((a, b) => a.order - b.order);
      
      const index = sortedColumns.findIndex(col => col.key === key);
      if (index === -1) return prev;

      const newIndex = direction === 'up' ? index - 1 : index + 1;
      if (newIndex < 0 || newIndex >= sortedColumns.length) return prev;

      // Swap orders
      const temp = sortedColumns[index].order;
      sortedColumns[index].order = sortedColumns[newIndex].order;
      sortedColumns[newIndex].order = temp;

      // Update all columns
      const newColumns = prev.columns.map(col => {
        const updated = sortedColumns.find(c => c.key === col.key);
        return updated || col;
      });

      const newSettings = { ...prev, columns: newColumns };
      localStorage.setItem(STORAGE_KEY, JSON.stringify(newSettings));
      // Dispatch custom event for same-tab synchronization
      window.dispatchEvent(new CustomEvent('testcases-settings-changed'));
      // Reset the flag after the current execution
      setTimeout(() => { isUpdatingRef.current = false; }, 0);
      return newSettings;
    });
  }, []);

  // Set page size
  const setPageSize = useCallback((size: number) => {
    setSettings(prev => {
      const newSettings = { ...prev, pageSize: size };
      localStorage.setItem(STORAGE_KEY, JSON.stringify(newSettings));
      return newSettings;
    });
  }, []);

  // Reset to defaults
  const resetSettings = useCallback(() => {
    isUpdatingRef.current = true;
    const defaults = getDefaultSettings();
    localStorage.setItem(STORAGE_KEY, JSON.stringify(defaults));
    setSettings(defaults);
    // Dispatch custom event for same-tab synchronization
    window.dispatchEvent(new CustomEvent('testcases-settings-changed'));
    // Reset the flag after the current execution
    setTimeout(() => { isUpdatingRef.current = false; }, 0);
  }, []);

  // Get visible columns sorted by order
  const visibleColumns = settings.columns
    .filter(col => col.visible)
    .sort((a, b) => a.order - b.order);

  // Get grid template columns CSS value
  // Checkbox (44px) + visible columns (except checkbox)
  const gridTemplateColumns = (() => {
    const widths = ['44px']; // checkbox column
    visibleColumns
      .filter(col => col.key !== 'checkbox')
      .forEach(col => widths.push(col.width));
    return widths.join(' ');
  })();

  return {
    settings,
    visibleColumns,
    gridTemplateColumns,
    pageSize: settings.pageSize,
    isLoaded,
    toggleColumnVisibility,
    moveColumn,
    setPageSize,
    resetSettings,
    saveSettings,
    allColumns: settings.columns,
    selectedIds,
    isAllSelected,
    isIndeterminate,
    selectAll,
    selectRow,
    clearSelection,
  };
};
