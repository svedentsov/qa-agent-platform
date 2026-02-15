import { TestCase } from '../../types';

export type ColumnKey = 'checkbox' | 'title' | 'type' | 'priority' | 'status' | 'createdAt' | 'createdBy' | 'actions';

export type SortField = Exclude<ColumnKey, 'checkbox' | 'actions'>;

export interface ColumnConfig {
  key: ColumnKey;
  label: string;
  width: string;
  sortable: boolean;
  visible: boolean;
  order: number;
}

export interface TableSettings {
  columns: ColumnConfig[];
  pageSize: number;
}

export interface TestCasesTableProps {
  testCases: TestCase[];
  onEdit: (testCase: TestCase) => void;
  onDelete: (testCase: TestCase) => void;
  onView: (testCase: TestCase) => void;
}

export const DEFAULT_COLUMNS: ColumnConfig[] = [
  { key: 'checkbox', label: '', width: '44px', sortable: false, visible: true, order: 0 },
  { key: 'title', label: 'Название', width: 'minmax(150px, 2fr)', sortable: true, visible: true, order: 1 },
  { key: 'type', label: 'Тип', width: '100px', sortable: true, visible: true, order: 2 },
  { key: 'priority', label: 'Приоритет', width: '100px', sortable: true, visible: true, order: 3 },
  { key: 'status', label: 'Статус', width: '110px', sortable: true, visible: true, order: 4 },
  { key: 'createdAt', label: 'Создан', width: '120px', sortable: true, visible: true, order: 5 },
  { key: 'createdBy', label: 'Автор', width: '110px', sortable: true, visible: false, order: 6 },
  { key: 'actions', label: 'Действия', width: '50px', sortable: false, visible: true, order: 7 },
];

export const PAGE_SIZE_OPTIONS = [10, 25, 50, 100];
