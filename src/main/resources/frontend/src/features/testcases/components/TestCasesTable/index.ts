// Legacy exports (для обратной совместимости)
export { TestCasesTable } from './index.tsx';
export type { ColumnKey, ColumnConfig, TableSettings, TestCasesTableProps } from './types';
export { DEFAULT_COLUMNS, PAGE_SIZE_OPTIONS } from './types';
export { useTableSettings } from './useTableSettings';
export { TestCasesTableRow } from './TestCasesTableRow';
export { Pagination } from './Pagination';
export { ColumnSettings } from './ColumnSettings';

// New atomic design table
export { TestCasesTableNew } from './TestCasesTableNew';

// SortField экспортируется напрямую из useTestCasesStore - не реэкспортируем здесь во избежание цикла
