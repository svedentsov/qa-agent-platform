import {
  PushFeedbackBanner,
  PushSpinner,
  PushStatusBadge,
  type PushStatusTone,
} from './PushQualityPlatformUi';
import { RefreshCw } from 'lucide-react';
import React, { useMemo } from 'react';
import {
  CHECKBOX_COLUMN_WIDTH,
  type ColumnDef,
  DateCell,
  type SortState,
} from '../../components/table';
import type { ContextMenuItem } from '../../components/menu';
import {
  FilterButton,
  FilterControlsPanel,
  FilterField,
  FilterSelect,
  SearchInput,
  TableToolbarButton,
} from '../../components/table-toolbar';
import type { PushGlobalEvaluatorDefinitionSummaryV1 } from './pushGlobalEvaluatorApi';
import {
  pushEvaluatorSortValue,
} from './pushEvaluatorCatalogModel';
import {
  PUSH_QUALITY_COLUMN_LABELS,
  pushErrorText,
  pushEvaluatorLifecycleLabel,
  pushMachineValueLabel,
} from './pushQualityLabels';
import { PushQualityNavigationLink } from './PushQualityNavigationLink';
import { PushDataTable } from './PushDataTable';
import styles from './PushEvaluatorLibraryWorkspace.module.css';

const lifecycleTone = (state: string): PushStatusTone => ({
  ACTIVE: 'success',
  ARCHIVED: 'neutral',
  DRAFT: 'warning',
}[state] as PushStatusTone | undefined) ?? 'neutral';

const executionMechanismLabel = (
  mechanism: PushGlobalEvaluatorDefinitionSummaryV1['executionMechanism'],
): string => {
  if (mechanism === 'LLM') return 'Языковая модель';
  if (mechanism === 'DETERMINISTIC') return 'Обычная';
  return 'Не задан';
};

const evaluatorColumns = (
  getPageHref: (item: PushGlobalEvaluatorDefinitionSummaryV1) => string,
  onOpenPage: (item: PushGlobalEvaluatorDefinitionSummaryV1) => void,
): ColumnDef<PushGlobalEvaluatorDefinitionSummaryV1>[] => [
  {
    key: 'checkbox',
    label: '',
    width: CHECKBOX_COLUMN_WIDTH,
    sortable: false,
    visible: true,
    order: 0,
    hideable: false,
  },
  {
    key: 'label',
    label: PUSH_QUALITY_COLUMN_LABELS.evaluatorName,
    width: 'minmax(240px, max-content)',
    stretch: false,
    sortable: true,
    visible: true,
    order: 1,
    render: item => {
      const href = getPageHref(item);
      return (
        <PushQualityNavigationLink
          className={`${styles.evaluatorLink} ${styles.evaluatorCellText}`}
          href={href}
          title={item.label}
          onNavigate={() => onOpenPage(item)}
        >
          {item.label}
        </PushQualityNavigationLink>
      );
    },
  },
  {
    key: 'description',
    label: PUSH_QUALITY_COLUMN_LABELS.evaluatorDescription,
    width: 'minmax(240px, 1fr)',
    stretch: true,
    sortable: true,
    visible: true,
    order: 2,
    render: item => (
      <span className={styles.evaluatorCellText} title={item.description}>
        {item.description}
      </span>
    ),
  },
  {
    key: 'executionMechanism',
    label: 'Тип',
    width: '112px',
    stretch: false,
    sortable: true,
    visible: true,
    order: 3,
    render: item => {
      const label = executionMechanismLabel(item.executionMechanism);
      if (!item.executionMechanism) {
        return <span title="Тип появится после создания версии">{label}</span>;
      }
      return (
        <PushStatusBadge
          tone={item.executionMechanism === 'LLM' ? 'informative' : 'neutral'}
          title={item.executionMechanism === 'LLM'
            ? 'Проверка использует языковую модель'
            : 'Обычная проверка: выполняется без языковой модели'}
        >
          {label}
        </PushStatusBadge>
      );
    },
  },
  {
    key: 'evaluatorCode',
    label: 'Код',
    width: 'minmax(180px, max-content)',
    stretch: false,
    sortable: true,
    visible: true,
    order: 4,
    render: item => <code>{item.evaluatorCode}</code>,
  },
  {
    key: 'familyCode',
    label: 'Группа',
    width: 'minmax(180px, max-content)',
    stretch: false,
    sortable: true,
    visible: true,
    order: 5,
    sortValue: item => pushMachineValueLabel(item.familyCode),
    render: item => {
      const label = pushMachineValueLabel(item.familyCode);
      return (
        <span className={styles.evaluatorCellText} title={label}>
          {label}
        </span>
      );
    },
  },
  {
    key: 'lifecycleState',
    label: 'Состояние',
    width: '112px',
    stretch: false,
    sortable: true,
    visible: true,
    order: 6,
    render: item => (
      <PushStatusBadge tone={lifecycleTone(item.lifecycleState)}>
        {pushEvaluatorLifecycleLabel(item.lifecycleState)}
      </PushStatusBadge>
    ),
  },
  {
    key: 'definitionRevision',
    label: 'Ревизия',
    width: '84px',
    stretch: false,
    align: 'right',
    sortable: true,
    visible: true,
    order: 7,
  },
  {
    key: 'currentVersionId',
    label: 'Текущая версия',
    width: 'minmax(150px, max-content)',
    stretch: false,
    sortable: true,
    visible: true,
    order: 8,
    render: item => item.currentVersionId
      ? <code title={item.currentVersionId}>{item.currentVersionId}</code>
      : <span>—</span>,
  },
  {
    key: 'productionVersionId',
    label: 'Рабочая версия',
    width: 'minmax(150px, max-content)',
    stretch: false,
    sortable: true,
    visible: true,
    order: 9,
    render: item => item.productionVersionId
      ? <code title={item.productionVersionId}>{item.productionVersionId}</code>
      : <span>—</span>,
  },
  {
    key: 'createdAt',
    label: 'Создано',
    width: '152px',
    stretch: false,
    sortable: true,
    visible: true,
    order: 10,
    sortValue: item => Date.parse(item.createdAt),
    render: item => <DateCell date={item.createdAt} includeTime />,
  },
  {
    key: 'updatedAt',
    label: 'Обновлено',
    width: '152px',
    stretch: false,
    sortable: true,
    visible: true,
    order: 11,
    sortValue: item => Date.parse(item.updatedAt),
    render: item => <DateCell date={item.updatedAt} includeTime />,
  },
];

export const PushEvaluatorCatalogTable: React.FC<{
  items: PushGlobalEvaluatorDefinitionSummaryV1[];
  selection: {
    selectedIds: Set<string>;
    isAllSelected: boolean;
    isIndeterminate: boolean;
    selectAll: () => void;
    selectRow: (id: string) => void;
    setSelectedIds: React.Dispatch<React.SetStateAction<Set<string>>>;
  };
  sortState: SortState;
  query: string;
  lifecycleFilter: string;
  familyFilter: string;
  familyOptions: string[];
  showFilters: boolean;
  activeFilters: number;
  catalogIsError: boolean;
  catalogError?: unknown;
  actionError: string;
  actionNotice: string;
  isLoading: boolean;
  isFetching: boolean;
  selectedCode: string;
  processingEvaluatorCode: string;
  onSort: (field: string) => void;
  onUpdateContext: (update: {
    query?: string;
    lifecycle?: string;
    family?: string;
  }) => void;
  onToggleFilters: () => void;
  getPageHref: (item: PushGlobalEvaluatorDefinitionSummaryV1) => string;
  onOpenPage: (item: PushGlobalEvaluatorDefinitionSummaryV1) => void;
  onSelect: (item: PushGlobalEvaluatorDefinitionSummaryV1) => void;
  getContextMenuItems: (
    item: PushGlobalEvaluatorDefinitionSummaryV1,
  ) => ContextMenuItem[];
  onRefresh: () => void;
}> = ({
  items,
  selection,
  sortState,
  query,
  lifecycleFilter,
  familyFilter,
  familyOptions,
  showFilters,
  activeFilters,
  catalogIsError,
  catalogError,
  actionError,
  actionNotice,
  isLoading,
  isFetching,
  selectedCode,
  processingEvaluatorCode,
  onSort,
  onUpdateContext,
  onToggleFilters,
  getPageHref,
  onOpenPage,
  onSelect,
  getContextMenuItems,
  onRefresh,
}) => {
  const {
    selectedIds,
    isAllSelected,
    isIndeterminate,
    selectAll,
    selectRow,
    setSelectedIds,
  } = selection;
  const columns = useMemo(
    () => evaluatorColumns(getPageHref, onOpenPage),
    [getPageHref, onOpenPage],
  );

  return (
    <section
      className={styles.globalCatalogList}
      aria-label="Список проверок"
      data-evaluator-library-area="catalog"
    >
      {actionError && (
        <PushFeedbackBanner intent="error" title="Действие не выполнено">
          {actionError}
        </PushFeedbackBanner>
      )}
      {actionNotice && (
        <PushFeedbackBanner intent="success" title="Операция завершена">
          {actionNotice}
        </PushFeedbackBanner>
      )}
      {catalogIsError && (
        <p className={styles.globalError}>
          {pushErrorText(catalogError, 'Не удалось загрузить каталог.')}
        </p>
      )}
      <PushDataTable
        ariaLabel="Глобальный каталог проверок"
        tableId="push-global-evaluator-catalog"
        columnOrderRevision={1}
        className={styles.globalCatalogTable}
        data={items}
        sortState={sortState}
        onSort={onSort}
        defaultColumns={columns}
        configurable
        getItemId={item => item.evaluatorCode}
        selectedIds={selectedIds}
        onSelectRow={selectRow}
        onSelectAll={selectAll}
        onSelectIds={setSelectedIds}
        isAllSelected={isAllSelected}
        isIndeterminate={isIndeterminate}
        onRowClick={onSelect}
        getAdditionalContextMenuItems={getContextMenuItems}
        detailingIds={selectedCode ? new Set([selectedCode]) : undefined}
        processingIds={processingEvaluatorCode
          ? new Set([processingEvaluatorCode])
          : undefined}
        isLoading={isLoading}
        emptyMessage={query || activeFilters > 0
          ? 'Проверки по заданным параметрам не найдены.'
          : 'Глобальный каталог пока пуст.'}
        pagination={{ initialPageSize: 'all' }}
        toolbar={{
          className: styles.toolbar,
          left: (
            <>
              <SearchInput
                aria-label="Поиск проверок"
                placeholder="Поиск на текущей странице..."
                value={query}
                onChange={value => onUpdateContext({ query: value })}
              />
              <FilterButton
                tooltip={activeFilters > 0
                  ? `Фильтры текущей страницы: ${activeFilters}`
                  : 'Фильтры текущей страницы'}
                active={showFilters || activeFilters > 0}
                count={activeFilters}
                aria-expanded={showFilters}
                onClearFilters={() => onUpdateContext({ lifecycle: '', family: '' })}
                onClick={onToggleFilters}
              />
            </>
          ),
          right: (
            <TableToolbarButton
              type="button"
              icon={isFetching ? <PushSpinner size="tiny" /> : <RefreshCw />}
              tooltip="Обновить"
              aria-label="Обновить каталог проверок"
              disabled={isFetching}
              onClick={onRefresh}
            />
          ),
          below: showFilters ? (
            <FilterControlsPanel
              role="region"
              aria-label="Фильтры каталога проверок"
            >
              <FilterField label="Состояние">
                <FilterSelect
                  aria-label="Состояние проверки"
                  value={lifecycleFilter}
                  onChange={event => onUpdateContext({ lifecycle: event.target.value })}
                >
                  <option value="">Все состояния</option>
                  <option value="ACTIVE">Активные</option>
                  <option value="DRAFT">Черновики</option>
                  <option value="ARCHIVED">Архивные</option>
                </FilterSelect>
              </FilterField>
              <FilterField label="Группа">
                <FilterSelect
                  aria-label="Группа проверки"
                  value={familyFilter}
                  onChange={event => onUpdateContext({ family: event.target.value })}
                >
                  <option value="">Все группы</option>
                  {familyOptions.map(familyCode => (
                    <option key={familyCode} value={familyCode}>
                      {familyCode}
                    </option>
                  ))}
                </FilterSelect>
              </FilterField>
            </FilterControlsPanel>
          ) : undefined,
        }}
      />
    </section>
  );
};
