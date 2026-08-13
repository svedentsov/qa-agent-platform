import React, { useMemo, useCallback, useEffect, useState } from 'react';
import { TestCase, TestCaseStep } from '../../types';
import {
  DataTable,
  ColumnDef,
  useTableSettings,
  useTableSelection,
  CHECKBOX_COLUMN_WIDTH,
  DATE_TIME_COLUMN_WIDTH,
  SortState,
  GenerationRowConfig,
  TitleCell,
  DateCell,
  StepsCell,
  TokensCell,
  AuthorCell,
  MiniProgress,
  EnrichmentStatus,
} from '../../../../components/table';
import { useTestCasesStore, SortField } from '../../useTestCasesStore';
import { naturalSortCompare } from '../../../../utils/formatters';
import { getTokenCosts, TokenCosts, quickUpdateTestCase } from '../../api/testCaseApi';
import { InlineEditableField } from '../InlineEditableField';
import type { ContextMenuItem } from '../../../../components/menu/molecules';
import styles from '../../../../components/table/styles/Table.module.css';

interface TestCaseEnrichmentState {
  status: EnrichmentStatus;
  progress: number;
  message: string;
  testCaseTitle: string;
  /** Время начала генерации */
  startedAt: number | null;
  /** Прогнозируемая длительность */
  estimatedDuration: number | null;
  /** Оставшееся время */
  remainingTime: number | null;
  /** Использовать indeterminate-режим */
  indeterminate: boolean;
  /** Отключить анимацию перехода */
  noTransition: boolean;
  /** Время генерации в мс (при завершении) */
  generationDurationMs: number | null;
  /** Флаг, что состояние завершено и должно сохраняться */
  isPersisted: boolean;
}

interface TestCasesTableProps {
  testCases: TestCase[];
  className?: string;
  onEdit: (testCase: TestCase) => void;
  onClone?: (testCase: TestCase) => void;
  onDelete: (testCase: TestCase) => void;
  /** Массовое клонирование выбранных элементов */
  onBulkClone?: (testCases: TestCase[]) => void;
  /** Массовое удаление выбранных элементов */
  onBulkDelete?: (testCases: TestCase[]) => void;
  getAdditionalContextMenuItems?: (testCase: TestCase, actionTestCases: TestCase[]) => ContextMenuItem[];
  cloneDisabled?: boolean;
  deleteDisabled?: boolean;
  // Selection props - passed from parent
  selectedIds?: Set<string>;
  onSelectRow?: (id: string) => void;
  onSelectAll?: () => void;
  onSelectIds?: (ids: Set<string>) => void;
  isAllSelected?: boolean;
  isIndeterminate?: boolean;
  // Column settings props
  allColumns?: ColumnDef<TestCase>[];
  areColumnSettingsLoaded?: boolean;
  onToggleColumnVisibility?: (key: string) => void;
  onMoveColumn?: (key: string, direction: 'up' | 'down') => void;
  onResetSettings?: () => void;
  // Generation row
  generationRow?: GenerationRowConfig;
  // Detailing (enrichment) state
  detailingIds?: Set<string>;
  // Enrichment states for progress visualization
  enrichmentStates?: Map<string, TestCaseEnrichmentState>;
  // Field update success callback
  onFieldUpdateSuccess?: () => void;
}

export const TEST_CASE_DEFAULT_COLUMNS: ColumnDef<TestCase>[] = [
  { key: 'checkbox', label: '', width: CHECKBOX_COLUMN_WIDTH, sortable: false, visible: true, order: 0 },
  { key: 'title', label: 'Название', width: 'minmax(150px, 2fr)', sortable: true, visible: true, order: 1 },
  { key: 'steps', label: 'Шагов', width: '80px', sortable: true, visible: false, order: 2 },
  { key: 'type', label: 'Тип', width: '100px', sortable: true, visible: true, order: 3 },
  { key: 'priority', label: 'Приоритет', width: '100px', sortable: true, visible: true, order: 4 },
  { key: 'status', label: 'Статус', width: '110px', sortable: true, visible: true, order: 5 },
  { key: 'progress', label: 'Прогресс', width: '100px', sortable: true, visible: false, order: 6 },
  { key: 'tokens', label: 'Токены', width: '90px', sortable: true, visible: false, order: 7 },
  { key: 'generationDuration', label: 'Генерация', width: '100px', sortable: true, visible: false, order: 8 },
  { key: 'createdAt', label: 'Создан', width: DATE_TIME_COLUMN_WIDTH, sortable: true, visible: true, order: 9 },
  { key: 'createdBy', label: 'Автор', width: '110px', sortable: true, visible: false, order: 10 },
];

export const TestCasesTable: React.FC<TestCasesTableProps> = ({
  testCases,
  className,
  onEdit,
  onClone,
  onDelete,
  onBulkClone,
  onBulkDelete,
  getAdditionalContextMenuItems,
  cloneDisabled,
  deleteDisabled,
  selectedIds: externalSelectedIds,
  onSelectRow,
  onSelectAll,
  onSelectIds,
  isAllSelected: externalIsAllSelected,
  isIndeterminate: externalIsIndeterminate,
  allColumns: externalAllColumns,
  areColumnSettingsLoaded,
  onToggleColumnVisibility,
  onMoveColumn,
  onResetSettings,
  generationRow,
  detailingIds,
  enrichmentStates,
  onFieldUpdateSuccess,
}) => {
  const testCaseIds = testCases.map(tc => tc.id);

  const {
    columns: internalColumns,
    isLoaded: areInternalColumnSettingsLoaded,
    toggleColumnVisibility: internalToggleColumnVisibility,
    moveColumn: internalMoveColumn,
    resetSettings: internalResetSettings,
  } = useTableSettings<TestCase>('testcases-table', TEST_CASE_DEFAULT_COLUMNS);

  const {
    selectedIds: internalSelectedIds,
    isAllSelected: internalIsAllSelected,
    isIndeterminate: internalIsIndeterminate,
    selectAll: internalSelectAll,
    selectRow: internalSelectRow,
  } = useTableSelection(testCaseIds);

  // Use external column settings if provided, otherwise use internal
  const columns = externalAllColumns ?? internalColumns;
  const isLoaded = externalAllColumns
    ? (areColumnSettingsLoaded ?? true)
    : areInternalColumnSettingsLoaded;
  const toggleColumnVisibility = onToggleColumnVisibility ?? internalToggleColumnVisibility;
  const moveColumn = onMoveColumn ?? internalMoveColumn;
  const resetSettings = onResetSettings ?? internalResetSettings;

  // Use external selection state if provided, otherwise use internal
  const activeSelectedIds = externalSelectedIds ?? internalSelectedIds;
  const activeIsAllSelected = externalIsAllSelected ?? internalIsAllSelected;
  const activeIsIndeterminate = externalIsIndeterminate ?? internalIsIndeterminate;
  const activeSelectAll = onSelectAll ?? internalSelectAll;
  const activeSelectRow = onSelectRow ?? internalSelectRow;

  // Глобальное состояние сортировки из store
  const storeSortField = useTestCasesStore((state) => state.sortField);
  const storeSortDesc = useTestCasesStore((state) => state.sortDesc);
  const setSortSettings = useTestCasesStore((state) => state.setSortSettings);
  const setSortedTestCaseIds = useTestCasesStore((state) => state.setSortedTestCaseIds);

  // Преобразуем состояние сортировки из store в формат SortState
  const sortState: SortState = useMemo(() => ({
    field: storeSortField,
    desc: storeSortDesc,
  }), [storeSortField, storeSortDesc]);

  // Handle sort - сохраняем в глобальный store
  const handleSort = useCallback((field: string) => {
    if (storeSortField === field) {
      setSortSettings(field as SortField, !storeSortDesc);
    } else {
      setSortSettings(field as SortField, true);
    }
  }, [storeSortField, storeSortDesc, setSortSettings]);

  // Sort test cases - используем глобальное состояние сортировки
  const sortedTestCases = useMemo(() => {
    return [...testCases].sort((a, b) => {
      let valA: unknown = a[storeSortField as keyof TestCase];
      let valB: unknown = b[storeSortField as keyof TestCase];

      // Handle date fields
      if (storeSortField === 'createdAt' || storeSortField === 'updatedAt') {
        valA = new Date(valA as string).getTime();
        valB = new Date(valB as string).getTime();
      }

      // Handle steps field (sort by array length)
      if (storeSortField === 'steps') {
        valA = (valA as TestCaseStep[])?.length ?? 0;
        valB = (valB as TestCaseStep[])?.length ?? 0;
      }

      // Handle tokens field (sort by total tokens)
      if (storeSortField === 'tokens') {
        const inputA = a.inputTokens ?? 0;
        const outputA = a.outputTokens ?? 0;
        const inputB = b.inputTokens ?? 0;
        const outputB = b.outputTokens ?? 0;
        valA = inputA + outputA;
        valB = inputB + outputB;
      }

      // Handle generationDuration field (sort by duration in ms)
      if (storeSortField === 'generationDuration') {
        valA = a.generationDurationMs ?? 0;
        valB = b.generationDurationMs ?? 0;
      }

      // Handle progress field (sort by progress percentage)
      if (storeSortField === 'progress') {
        valA = a.progress ?? 0;
        valB = b.progress ?? 0;
      }

      // Handle string comparison with natural sort (English first, then Russian)
      if (typeof valA === 'string' && typeof valB === 'string') {
        const result = naturalSortCompare(valA, valB);
        return storeSortDesc ? -result : result;
      }

      // Handle numeric comparison
      if (typeof valA === 'number' && typeof valB === 'number') {
        return storeSortDesc ? valB - valA : valA - valB;
      }

      if (valA < valB) return storeSortDesc ? 1 : -1;
      if (valA > valB) return storeSortDesc ? -1 : 1;
      return 0;
    });
  }, [testCases, storeSortField, storeSortDesc]);

  // Сохраняем отсортированные ID в store для навигации
  useEffect(() => {
    const sortedIds = sortedTestCases.map(tc => tc.id);
    setSortedTestCaseIds(sortedIds);
  }, [sortedTestCases, setSortedTestCaseIds]);

  // Загрузка цен токенов из конфигурации сервера
  const [tokenCosts, setTokenCosts] = useState<TokenCosts | null>(null);
  
  useEffect(() => {
    getTokenCosts()
      .then(setTokenCosts)
      .catch(err => console.warn('Не удалось загрузить стоимость токенов:', err));
  }, []);

  // Обработчик быстрого обновления полей
  const handleFieldUpdate = useCallback(async (testCaseId: string, field: 'type' | 'priority' | 'status', value: string) => {
    await quickUpdateTestCase(testCaseId, { field, value });
  }, []);

  // Column renderers
  const columnsWithRenderers = useMemo((): ColumnDef<TestCase>[] => {
    return columns.map(col => {
      if (col.key === 'checkbox') return col;

      return {
        ...col,
        render: (testCase: TestCase) => {
          switch (col.key) {
            case 'title':
              return (
                <TitleCell
                  title={testCase.title}
                  href={`/tms/${testCase.id}/edit`}
                  tags={testCase.tags}
                  onClick={() => onEdit(testCase)}
                  onMiddleClick={() => window.open(`/tms/${testCase.id}/edit`, '_blank')}
                  isDetailing={detailingIds?.has(testCase.id)}
                />
              );

            case 'steps':
              return <StepsCell count={testCase.steps?.length ?? 0} />;

            case 'type':
              return (
                <InlineEditableField
                  testCaseId={testCase.id}
                  field="type"
                  value={testCase.type}
                  onUpdate={handleFieldUpdate}
                  onSuccess={onFieldUpdateSuccess}
                  hidePillBorder
                  plain
                />
              );

            case 'priority':
              return (
                <InlineEditableField
                  testCaseId={testCase.id}
                  field="priority"
                  value={testCase.priority}
                  onUpdate={handleFieldUpdate}
                  onSuccess={onFieldUpdateSuccess}
                  hidePillBorder
                  plain
                />
              );

            case 'status':
              return (
                <InlineEditableField
                  testCaseId={testCase.id}
                  field="status"
                  value={testCase.status}
                  onUpdate={handleFieldUpdate}
                  onSuccess={onFieldUpdateSuccess}
                />
              );

            case 'tokens': {
              const inputTokens = testCase.inputTokens ?? 0;
              const outputTokens = testCase.outputTokens ?? 0;
              const totalTokens = inputTokens + outputTokens;
              
              // Используем цены из конфигурации или дефолтные значения
              const inputCostPer1k = tokenCosts?.inputCostPer1k ?? 0.001;
              const outputCostPer1k = tokenCosts?.outputCostPer1k ?? 0.003;
              
              // Расчет стоимости в USD
              const inputCost = (inputTokens / 1000) * inputCostPer1k;
              const outputCost = (outputTokens / 1000) * outputCostPer1k;
              const totalCostUsd = inputCost + outputCost;
              
              return (
                <TokensCell
                  totalTokens={totalTokens}
                  inputTokens={inputTokens}
                  outputTokens={outputTokens}
                  totalCostUsd={totalCostUsd}
                  inputCost={inputCost}
                  outputCost={outputCost}
                />
              );
            }

            case 'generationDuration': {
              const durationMs = testCase.generationDurationMs ?? 0;
              if (durationMs === 0) {
                return <span className={styles.tableTextMuted}>—</span>;
              }
              
              // Форматирование времени
              let durationText: string;
              if (durationMs < 1000) {
                durationText = `${durationMs} мс`;
              } else if (durationMs < 60000) {
                durationText = `${(durationMs / 1000).toFixed(1)} сек`;
              } else {
                const minutes = Math.floor(durationMs / 60000);
                const seconds = Math.round((durationMs % 60000) / 1000);
                durationText = `${minutes} мин ${seconds} сек`;
              }
              
              return (
                <span className={`${styles.tableText} ${styles.tableNumeric}`} title={`${durationMs} мс`}>
                  {durationText}
                </span>
              );
            }

            case 'progress': {
              const enrichmentState = enrichmentStates?.get(testCase.id);
              // Если есть состояние обогащения с прогрессом, используем его
              // Иначе используем прогресс из данных тест-кейса
              // Важно: enrichmentState с isPersisted имеет наивысший приоритет
              let progressValue: number;
              let statusValue: EnrichmentStatus;
              let indeterminate = false;
              let remainingTime: number | undefined;
              let noTransition = false;
              
              if (enrichmentState) {
                // Если состояние завершено и сохранено (isPersisted), всегда показываем 100%
                // Это предотвращает отображение промежуточных значений из API
                if (enrichmentState.isPersisted) {
                  progressValue = 100;
                  statusValue = enrichmentState.status;
                  indeterminate = false;
                  noTransition = false;
                } else {
                  // Активное состояние обогащения
                  statusValue = enrichmentState.status;
                  indeterminate = enrichmentState.indeterminate;
                  remainingTime = enrichmentState.remainingTime ?? undefined;
                  noTransition = enrichmentState.noTransition;
                  
                  // При статусе completed всегда показываем 100%
                  if (statusValue === 'completed') {
                    progressValue = 100;
                  } else if (typeof enrichmentState.progress === 'number') {
                    progressValue = enrichmentState.progress;
                  } else {
                    progressValue = 0;
                  }
                }
              } else if (typeof testCase.progress === 'number') {
                // Нет активного состояния - используем прогресс из базы
                progressValue = testCase.progress;
                statusValue = 'idle';
              } else {
                // Нет ничего - показываем 0
                progressValue = 0;
                statusValue = 'idle';
              }
              
              return (
                <MiniProgress 
                  value={progressValue}
                  status={statusValue}
                  indeterminate={indeterminate}
                  remainingTime={remainingTime}
                  noTransition={noTransition}
                />
              );
            }

            case 'createdAt':
              return <DateCell date={testCase.createdAt} />;

            case 'createdBy':
              return <AuthorCell author={testCase.createdBy} />;

            default:
              return null;
          }
        },
      };
    });
  }, [columns, onEdit, detailingIds, tokenCosts, enrichmentStates, handleFieldUpdate, onFieldUpdateSuccess]);

  const handleEdit = useCallback((testCase: TestCase) => {
    onEdit(testCase);
  }, [onEdit]);

  const handleClone = useCallback((testCase: TestCase) => {
    onClone?.(testCase);
  }, [onClone]);

  const handleDelete = useCallback((testCase: TestCase) => {
    onDelete(testCase);
  }, [onDelete]);

  const columnSettings = externalAllColumns ? undefined : {
    allColumns: columns,
    onToggleVisibility: toggleColumnVisibility,
    onMoveColumn: moveColumn,
    onReset: resetSettings,
  };

  if (!isLoaded) {
    return <div className={styles.loading}>Загрузка...</div>;
  }

  return (
    <DataTable<TestCase>
      data={sortedTestCases}
      columns={columnsWithRenderers}
      getItemId={(testCase) => testCase.id}
      generationRow={generationRow}
      onEdit={handleEdit}
      onClone={handleClone}
      onDelete={handleDelete}
      onBulkClone={onBulkClone}
      onBulkDelete={onBulkDelete}
      getAdditionalContextMenuItems={getAdditionalContextMenuItems}
      cloneDisabled={cloneDisabled}
      deleteDisabled={deleteDisabled}
      selectedIds={activeSelectedIds}
      onSelectRow={activeSelectRow}
      onSelectAll={activeSelectAll}
      onSelectIds={onSelectIds}
      isAllSelected={activeIsAllSelected}
      isIndeterminate={activeIsIndeterminate}
      sortState={sortState}
      onSort={handleSort}
      onMoveColumn={moveColumn}
      columnSettings={columnSettings}
      pagination={false}
      emptyMessage="Тест-кейсы не найдены"
      detailingIds={detailingIds}
      className={className}
    />
  );
};

export default TestCasesTable;
