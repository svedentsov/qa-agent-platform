import {
  PushFeedbackBanner,
  PushFeedbackBody,
  PushSpinner,
} from './PushQualityPlatformUi';
import {
  ExternalLink,
  RefreshCw,
} from 'lucide-react';
import { useQuery } from '@tanstack/react-query';
import React, {
  useEffect,
  useMemo,
  useRef,
  useState,
  useSyncExternalStore,
} from 'react';
import {
  CHECKBOX_COLUMN_WIDTH,
  TABLE_SCORE_COLUMN_PRESET,
  TABLE_STATUS_COLUMN_PRESET,
  TableNonLlmIndicator,
  TableStatusBadge,
  type TableStatusTone,
  type ColumnDef,
  type SortState,
} from '../../components/table';
import {
  formatCompactTableNumber,
  formatCompactTableUsd,
} from '../../utils/formatters';
import {
  DataTableToolbar,
  SearchInput,
  TableFilterVisibilityControl,
  TableOptionFilterControl,
  TableToolbarButton,
} from '../../components/table-toolbar';
import { getPushEvaluatorResultsSummary, getTokenCosts } from './api';
import { PushDataTable } from './PushDataTable';
import type { PushEvaluatorResultSummaryItem } from './types';
import { PushScoreBadge } from './PushScoreBadge';
import {
  PUSH_EVALUATOR_GROUP_NAVIGATION_EVENT,
  requestPushEvaluatorGroupNavigation,
  type PushEvaluatorGroupNavigationDetail,
} from './pushQualityEvaluatorGroupNavigation';
import {
  pushEvaluatorGroupCodeForFamily,
  pushEvaluatorGroupLabel,
  pushEvaluatorGroupLabelForFamily,
  summarizePushEvaluatorGroups,
} from './pushQualityEvaluatorGroups';
import {
  PUSH_QUALITY_COLUMN_LABELS,
  PUSH_STALE_DATA_MESSAGE,
  pushErrorText,
  pushMachineValueLabel,
} from './pushQualityLabels';
import { PUSH_QUALITY_EVALUATOR_COLUMN_WIDTHS } from './pushQualityEvaluatorColumnPresentation';
import { pushIdentityQuery, pushQualityKeys } from './pushQualityQueryKeys';
import {
  pushEvaluatorRerunProgressLabel,
  pushEvaluatorRerunStatusLabel,
  usePushEvaluatorRerunAction,
} from './usePushEvaluatorRerunAction';
import type {
  PushQualityChecksFilterState,
  PushQualityTableFilterError,
} from './pushQualityTableFilterUrl';
import {
  currentPushQualityVisibility,
  pushQualityPollInterval,
  subscribeToPushQualityVisibility,
} from './pushQualityPolling';
import { buildPushQualityEvaluatorAnalysisRoute } from './pushQualityRowNextRoute';
import styles from './PushQualityPage.module.css';

const PAGE_SIZE_STORAGE_KEY = 'push-quality-evaluator-summary-page-size';
const DEFAULT_INPUT_COST_PER_1K = 0.001;
const DEFAULT_OUTPUT_COST_PER_1K = 0.003;

type EvaluatorSummaryFilterKey = 'status' | 'group' | 'evaluator';

const DEFAULT_EVALUATOR_SUMMARY_FILTER_VISIBILITY: Record<
EvaluatorSummaryFilterKey,
boolean
> = {
  status: true,
  group: true,
  evaluator: true,
};

const isEvaluatorSummaryFilterKey = (
  key: string,
): key is EvaluatorSummaryFilterKey => (
  key === 'status' || key === 'group' || key === 'evaluator'
);

const EVALUATOR_STATUS_FILTER_OPTIONS = [
  { value: 'COMPLETED', label: 'Рассчитано', countTone: 'success' },
  { value: 'PARTIAL', label: 'Частично', countTone: 'warning' },
  {
    value: 'NOT_CALCULATED',
    label: 'Не рассчитано',
    countTone: 'danger',
  },
] as const;

type Props = {
  runId: string;
  live: boolean;
  filterState: PushQualityChecksFilterState;
  onFilterStateChange: (next: PushQualityChecksFilterState) => void;
  filterErrors?: readonly PushQualityTableFilterError[];
  sectionId?: string;
  analysisRowHref?: string;
};


const statusLabel = (
  status: PushEvaluatorResultSummaryItem['status'],
): string => ({
  COMPLETED: 'Рассчитано',
  PARTIAL: 'Частично',
  NOT_CALCULATED: 'Не рассчитано',
}[status]);

const evaluatorSummaryStatusTone = (
  status: PushEvaluatorResultSummaryItem['status'],
): TableStatusTone => ({
  COMPLETED: 'success',
  PARTIAL: 'warning',
  NOT_CALCULATED: 'danger',
} satisfies Record<PushEvaluatorResultSummaryItem['status'], TableStatusTone>)[status];

const integerFormat = new Intl.NumberFormat('ru-RU', {
  maximumFractionDigits: 0,
});

const percentFormat = new Intl.NumberFormat('ru-RU', {
  minimumFractionDigits: 0,
  maximumFractionDigits: 1,
});

const formatDuration = (durationMillis: number): string => {
  const totalSeconds = Math.max(0, Math.round(durationMillis / 1_000));
  const hours = Math.floor(totalSeconds / 3_600);
  const minutes = Math.floor((totalSeconds % 3_600) / 60);
  const seconds = totalSeconds % 60;
  return [hours, minutes, seconds]
    .map(value => String(value).padStart(2, '0'))
    .join(':');
};

const evaluatorPrice = (
  item: PushEvaluatorResultSummaryItem,
  inputCostPer1k: number,
  outputCostPer1k: number,
): number => (
  (item.inputTokens / 1_000) * inputCostPer1k
  + (item.outputTokens / 1_000) * outputCostPer1k
);

const EVALUATOR_SUMMARY_CHECKBOX_COLUMN: ColumnDef<PushEvaluatorResultSummaryItem> = {
  key: 'checkbox',
  label: '',
  width: CHECKBOX_COLUMN_WIDTH,
  sortable: false,
  visible: true,
  hideable: false,
  order: -1,
};

const columns = (
  inputCostPer1k: number,
  outputCostPer1k: number,
  analysisRowHref?: string,
): ColumnDef<PushEvaluatorResultSummaryItem>[] => {
  const definitions: ColumnDef<PushEvaluatorResultSummaryItem>[] = [
  EVALUATOR_SUMMARY_CHECKBOX_COLUMN,
  {
    key: 'evaluatorName',
    label: PUSH_QUALITY_COLUMN_LABELS.evaluatorName,
    headerTooltip: 'Название проверки из каталога.',
    width: PUSH_QUALITY_EVALUATOR_COLUMN_WIDTHS.name,
    stretch: false,
    sortable: true,
    visible: true,
    order: 0,
    render: item => analysisRowHref ? (
      <a
        className={`${styles.sourceCellText} ${styles.sourceRowCellLink}`}
        href={buildPushQualityEvaluatorAnalysisRoute(
          analysisRowHref,
          item.evaluatorCode,
        )}
        title={`Анализ сообщений по проверке «${item.evaluatorName}»`}
        aria-label={`Анализ сообщений по проверке «${item.evaluatorName}»`}
      >
        {item.evaluatorName}
      </a>
    ) : (
      <span
        className={styles.sourceCellText}
        title={item.evaluatorName}
      >
        {item.evaluatorName}
      </span>
    ),
  },
  {
    key: 'evaluatorDescription',
    label: PUSH_QUALITY_COLUMN_LABELS.evaluatorDescription,
    headerTooltip: 'Описание того, что проверяет evaluator.',
    width: PUSH_QUALITY_EVALUATOR_COLUMN_WIDTHS.description,
    stretch: true,
    sortable: true,
    visible: true,
    order: 1,
    render: item => (
      <span
        className={styles.evaluatorSummaryDescription}
        title={item.evaluatorDescription ?? ''}
      >
        {item.evaluatorDescription || '—'}
      </span>
    ),
  },
  {
    key: 'status',
    label: 'Статус',
    headerTooltip: 'Состояние расчёта проверки по строкам файла.',
    ...TABLE_STATUS_COLUMN_PRESET,
    sortable: true,
    visible: true,
    order: 2,
    sortValue: item => statusLabel(item.status),
    render: item => (
      <span>
        <TableStatusBadge
          tone={evaluatorSummaryStatusTone(item.status)}
          data-status={item.status}
          title={statusLabel(item.status)}
        >
          {statusLabel(item.status)}
        </TableStatusBadge>
        {item.latestRerun && (
          <small
            role="status"
            aria-label={`Повторная проверка: ${pushEvaluatorRerunProgressLabel(item.latestRerun)}`}
            title={`Повторная проверка: ${pushEvaluatorRerunProgressLabel(item.latestRerun)}`}
            style={{ display: 'block' }}
          >
            Повторная: {pushEvaluatorRerunStatusLabel(item.latestRerun.status)}
            {' · '}
            {item.latestRerun.completedCount.toLocaleString('ru-RU')}
            {'/' }
            {item.latestRerun.targetCount.toLocaleString('ru-RU')}
            {item.latestRerun.failedCount > 0
              ? ` · ошибок: ${item.latestRerun.failedCount.toLocaleString('ru-RU')}`
              : ''}
          </small>
        )}
      </span>
    ),
  },
  {
    key: 'averageScore',
    label: 'Оценка',
    headerTooltip: 'Средняя оценка проверки по рассчитанным строкам.',
    ...TABLE_SCORE_COLUMN_PRESET,
    sortable: true,
    visible: true,
    order: 3,
    align: 'right',
    sortMissingLast: true,
    render: item => <PushScoreBadge value={item.averageScore} />,
  },
  {
    key: 'coveragePercent',
    label: 'Охват',
    headerTooltip: 'Доля строк, для которых проверка вернула результат.',
    width: '80px',
    sortable: true,
    visible: true,
    order: 4,
    align: 'right',
    render: item => percentFormat.format(item.coveragePercent) + '%',
  },
  {
    key: 'evaluatorCode',
    label: 'Код',
    headerTooltip: 'Стабильный код проверки.',
    width: 'minmax(184px, max-content)',
    sortable: true,
    visible: false,
    order: 5,
    render: item => <code>{item.evaluatorCode}</code>,
  },
  {
    key: 'familyCode',
    label: 'Группа',
    headerTooltip: 'Группа, к которой относится проверка.',
    width: 'minmax(160px, max-content)',
    sortable: true,
    visible: true,
    order: 6,
    sortValue: item => pushEvaluatorGroupLabelForFamily(item.familyCode),
    render: item => pushEvaluatorGroupLabelForFamily(item.familyCode),
  },
  {
    key: 'scoredRows',
    label: 'Рассчитано',
    headerTooltip: 'Количество строк с рассчитанным результатом относительно ожидаемого числа.',
    width: '80px',
    sortable: true,
    visible: false,
    order: 7,
    align: 'right',
    render: item => integerFormat.format(item.scoredRows)
      + '/' + integerFormat.format(item.expectedRows),
  },
  {
    key: 'inputTokens',
    label: 'Токены',
    headerTooltip: 'Общее количество входных и выходных токенов проверки.',
    width: '72px',
    sortable: true,
    visible: true,
    order: 8,
    align: 'right',
    sortValue: item => item.executionMechanism === 'DETERMINISTIC'
      || !item.usageAvailable
      ? null
      : item.inputTokens + item.outputTokens,
    render: (item) => {
      if (item.executionMechanism === 'DETERMINISTIC') {
        return <TableNonLlmIndicator />;
      }
      if (!item.usageAvailable) {
        return (
          <span title="Данные о токенах ещё не доступны">—</span>
        );
      }
      return (
        <span title={`Всего: ${formatCompactTableNumber(
          item.inputTokens + item.outputTokens,
        )} · Входные: ${formatCompactTableNumber(item.inputTokens)} · выходные: ${
          formatCompactTableNumber(item.outputTokens)
        }`}>
          {formatCompactTableNumber(item.inputTokens + item.outputTokens)}
        </span>
      );
    },
  },
  {
    key: 'processingDurationMillis',
    label: 'Время',
    headerTooltip: 'Суммарная продолжительность обработки проверки.',
    width: '72px',
    sortable: true,
    visible: true,
    order: 9,
    align: 'right',
    render: item => formatDuration(item.processingDurationMillis),
  },
  {
    key: 'price',
    label: 'Цена',
    headerTooltip: 'Расчётная стоимость использованных токенов проверки.',
    width: '72px',
    sortable: true,
    visible: false,
    order: 10,
    align: 'right',
    sortValue: item => evaluatorPrice(
      item,
      inputCostPer1k,
      outputCostPer1k,
    ),
    render: (item) => {
      const price = evaluatorPrice(item, inputCostPer1k, outputCostPer1k);
      return (
        <span title={`Стоимость: ${formatCompactTableUsd(price)}`}>
          {formatCompactTableUsd(price)}
        </span>
      );
    },
  },
  {
    key: 'failedRows',
    label: 'Ошибки',
    headerTooltip: 'Количество строк, для которых проверка завершилась ошибкой.',
    width: '64px',
    sortable: true,
    visible: false,
    order: 11,
    align: 'right',
    render: item => integerFormat.format(item.failedRows),
  },
  {
    key: 'missingRows',
    label: 'Нет результата',
    headerTooltip: 'Количество строк без результата проверки.',
    width: '96px',
    sortable: true,
    visible: false,
    order: 12,
    align: 'right',
    render: item => integerFormat.format(item.missingRows),
  },
  ];
  return definitions.map(column => ({
    ...column,
    stretch: column.stretch ?? false,
  }));
};

export const PushEvaluatorResultsSummaryTable: React.FC<Props> = ({
  runId,
  live,
  filterState,
  onFilterStateChange,
  filterErrors = [],
  sectionId,
  analysisRowHref,
}) => {
  const { getRerunActionItems } = usePushEvaluatorRerunAction(runId);
  const [searchQuery, setSearchQuery] = useState('');
  const [selectedIds, setSelectedIds] = useState<Set<string>>(new Set());
  const [filterVisibility, setFilterVisibility] = useState(
    DEFAULT_EVALUATOR_SUMMARY_FILTER_VISIBILITY,
  );
  const [paginationTarget, setPaginationTarget] = useState<HTMLDivElement | null>(
    null,
  );
  const [sortState, setSortState] = useState<SortState>(() => ({
    field: 'averageScore',
    desc: false,
  }));
  const handleSort = (field: string) => {
    setSortState(current => ({
      field,
      desc: current.field === field ? !current.desc : false,
    }));
  };
  const filterStateRef = useRef(filterState);
  filterStateRef.current = filterState;
  const onFilterStateChangeRef = useRef(onFilterStateChange);
  onFilterStateChangeRef.current = onFilterStateChange;
  const publishFilterState = (next: PushQualityChecksFilterState) => {
    filterStateRef.current = next;
    onFilterStateChangeRef.current(next);
  };
  useEffect(() => {
    const handleGroupNavigation = (event: Event) => {
      const detail = (event as CustomEvent<PushEvaluatorGroupNavigationDetail>)
        .detail;
      if (detail?.runId !== runId) return;
      const nextFilterState = {
        ...filterStateRef.current,
        group: detail.groupCode as PushQualityChecksFilterState['group'],
      };
      filterStateRef.current = nextFilterState;
      onFilterStateChangeRef.current(nextFilterState);
      if (detail.groupCode) {
        setFilterVisibility(current => ({ ...current, group: true }));
      }
      setSelectedIds(current => current.size === 0 ? current : new Set());
    };
    window.addEventListener(
      PUSH_EVALUATOR_GROUP_NAVIGATION_EVENT,
      handleGroupNavigation,
    );
    return () => window.removeEventListener(
      PUSH_EVALUATOR_GROUP_NAVIGATION_EVENT,
      handleGroupNavigation,
    );
  }, [runId]);
  useEffect(() => {
    setSelectedIds(current => current.size === 0 ? current : new Set());
  }, [filterState.evaluatorCode, filterState.group, filterState.status]);
  const visibility = useSyncExternalStore(
    subscribeToPushQualityVisibility,
    currentPushQualityVisibility,
    (): DocumentVisibilityState => 'visible',
  );
  const query = useQuery({
    queryKey: pushQualityKeys.evaluatorResultsSummary(runId),
    queryFn: () => getPushEvaluatorResultsSummary(runId),
    refetchInterval: pushQualityPollInterval(live, visibility),
    refetchIntervalInBackground: true,
    placeholderData: previousData => previousData,
    ...pushIdentityQuery,
  });
  const tokenCostsQuery = useQuery({
    queryKey: ['token-costs'],
    queryFn: getTokenCosts,
    staleTime: 5 * 60 * 1_000,
  });
  const tableColumns = useMemo(() => columns(
    tokenCostsQuery.data?.inputCostPer1k ?? DEFAULT_INPUT_COST_PER_1K,
    tokenCostsQuery.data?.outputCostPer1k ?? DEFAULT_OUTPUT_COST_PER_1K,
    analysisRowHref,
  ), [
    analysisRowHref,
    tokenCostsQuery.data?.inputCostPer1k,
    tokenCostsQuery.data?.outputCostPer1k,
  ]);
  const statusFilterOptions = useMemo(() => (
    EVALUATOR_STATUS_FILTER_OPTIONS.map(option => ({
      ...option,
      count: query.data?.items.filter(
        item => item.status === option.value,
      ).length,
    }))
  ), [query.data?.items]);
  const groupOptions = useMemo(() => {
    const options = summarizePushEvaluatorGroups(
      query.data?.items ?? [],
    ).map(group => ({
      value: group.groupCode,
      label: group.label,
      count: group.evaluatorCount,
      countTone: 'info' as const,
    }));
    if (filterState.group && !options.some(
      option => option.value === filterState.group,
    )) {
      options.push({
        value: filterState.group,
        label: pushEvaluatorGroupLabel(filterState.group),
        count: 0,
        countTone: 'info' as const,
      });
    }
    return options;
  }, [filterState.group, query.data?.items]);
  const evaluatorOptions = useMemo(() => {
    const options = (query.data?.items ?? []).map(item => ({
      value: item.evaluatorCode,
      label: item.evaluatorName,
      count: item.observedRows,
      countTone: 'info' as const,
    }));
    if (filterState.evaluatorCode && !options.some(
      option => option.value === filterState.evaluatorCode,
    )) {
      options.unshift({
        value: filterState.evaluatorCode,
        label: filterState.evaluatorCode,
        count: 0,
        countTone: 'info' as const,
      });
    }
    return options;
  }, [filterState.evaluatorCode, query.data?.items]);
  const activeFilters = Number(Boolean(filterState.status))
    + Number(Boolean(filterState.group))
    + Number(Boolean(filterState.evaluatorCode));
  const fitFilteredRows = activeFilters > 0 || searchQuery.trim().length > 0;
  const checksFilterErrors = filterErrors.filter(
    error => error.scope === 'checks',
  );
  const hasChecksFilterErrors = checksFilterErrors.length > 0;
  const filterIndicatorCount = activeFilters + Number(hasChecksFilterErrors);
  const clearAllFilters = () => {
    publishFilterState({ status: null, group: null, evaluatorCode: null });
    requestPushEvaluatorGroupNavigation({
      runId,
      groupCode: null,
    });
  };
  const handleFilterVisibilityChange = (
    key: string,
    visible: boolean,
  ) => {
    if (!isEvaluatorSummaryFilterKey(key)) return;
    setFilterVisibility(current => ({ ...current, [key]: visible }));
    if (visible) return;
    const current = filterStateRef.current;
    if (key === 'status') {
      publishFilterState({ ...current, status: null });
    } else if (key === 'group') {
      publishFilterState({ ...current, group: null });
      requestPushEvaluatorGroupNavigation({ runId, groupCode: null });
    } else {
      publishFilterState({ ...current, evaluatorCode: null });
    }
  };
  const items = useMemo(() => {
    const normalized = searchQuery.trim().toLocaleLowerCase('ru-RU');
    return (query.data?.items ?? []).filter(item => (
      (!filterState.status || item.status === filterState.status)
      && (!filterState.group
        || pushEvaluatorGroupCodeForFamily(item.familyCode) === filterState.group)
      && (!filterState.evaluatorCode
        || item.evaluatorCode === filterState.evaluatorCode)
      && (!normalized || [
        item.evaluatorName,
        item.evaluatorCode,
        item.evaluatorDescription ?? '',
        item.familyCode,
        pushMachineValueLabel(item.familyCode),
        pushEvaluatorGroupLabelForFamily(item.familyCode),
        item.scoreGroupId,
        statusLabel(item.status),
      ].some(value => value.toLocaleLowerCase('ru-RU').includes(normalized)))
    ));
  }, [
    filterState.evaluatorCode,
    filterState.group,
    filterState.status,
    query.data?.items,
    searchQuery,
  ]);
  const filterBadgeCount = items.length;
  const filterErrorMessage = 'Некорректные параметры фильтров таблицы «Проверки». Сбросьте фильтры и попробуйте снова.';
  const filtersToolbar = (
    <>
      <TableFilterVisibilityControl
        tooltip={filterIndicatorCount > 0
          ? `Фильтры проверок: ${filterIndicatorCount}`
          : 'Фильтры проверок'}
        activeCount={filterIndicatorCount}
        onClearFilters={clearAllFilters}
        popoverLabel="Отображаемые фильтры проверок"
        options={[
          {
            key: 'status',
            label: 'Статус',
            visible: filterVisibility.status,
          },
          {
            key: 'group',
            label: 'Группа',
            visible: filterVisibility.group,
          },
          {
            key: 'evaluator',
            label: 'Проверка',
            visible: filterVisibility.evaluator,
          },
        ]}
        onChange={handleFilterVisibilityChange}
      />
      {filterVisibility.status && (
        <TableOptionFilterControl
          label="Статус"
          value={filterState.status}
          options={statusFilterOptions}
          badgeCount={filterState.status ? filterBadgeCount : undefined}
          onChange={value => publishFilterState({
            ...filterStateRef.current,
            status: value as PushQualityChecksFilterState['status'],
          })}
          ariaLabel="Фильтр по статусу проверок"
          popoverLabel="Выбор статуса проверок"
          allOptionsLabel="Все статусы"
        />
      )}
      {filterVisibility.group && (
        <TableOptionFilterControl
          label="Группа"
          value={filterState.group}
          options={groupOptions}
          badgeCount={filterState.group ? filterBadgeCount : undefined}
          onChange={value => {
            publishFilterState({
              ...filterStateRef.current,
              group: value as PushQualityChecksFilterState['group'],
            });
            requestPushEvaluatorGroupNavigation({ runId, groupCode: value });
          }}
          ariaLabel="Фильтр по группе проверок"
          popoverLabel="Выбор группы проверок"
          allOptionsLabel="Все группы"
        />
      )}
      {filterVisibility.evaluator && (
        <TableOptionFilterControl
          label="Проверка"
          value={filterState.evaluatorCode ?? null}
          options={evaluatorOptions}
          badgeCount={filterState.evaluatorCode ? filterBadgeCount : undefined}
          onChange={value => publishFilterState({
            ...filterStateRef.current,
            evaluatorCode: value,
          })}
          ariaLabel="Фильтр по проверке"
          popoverLabel="Выбор проверки"
          allOptionsLabel="Все проверки"
        />
      )}
    </>
  );
  return (
    <section
      id={sectionId}
      className={`${styles.card} ${styles.evaluatorSummaryCard} table-section-shell`}
      data-table-section="true"
      aria-labelledby="push-evaluator-summary-title"
      aria-busy={query.isFetching}
    >
      <div
        className={`${styles.sectionHeading} table-section-heading`}
        data-table-section-heading="true"
      >
        <h2
          id="push-evaluator-summary-title"
          data-table-section-title="true"
        >
          Проверки
        </h2>
        <div
          ref={setPaginationTarget}
          className="table-section-heading-pagination-target"
        />
      </div>

      {query.isLoading && (
        <PushSpinner size="small" label="Загрузка результатов проверок" />
      )}
      {query.isError && (
        <PushFeedbackBanner intent={query.data ? 'warning' : 'error'}>
          <PushFeedbackBody>
            {query.data
              ? PUSH_STALE_DATA_MESSAGE
              : pushErrorText(
                query.error,
                'Не удалось загрузить результаты проверок',
              )}
          </PushFeedbackBody>
        </PushFeedbackBanner>
      )}
      {hasChecksFilterErrors && (
        <PushFeedbackBanner intent="error">
          <PushFeedbackBody>{filterErrorMessage}</PushFeedbackBody>
        </PushFeedbackBanner>
      )}
      {(!query.data || hasChecksFilterErrors) && (
        <DataTableToolbar visible layout="table" filtering={filtersToolbar} />
      )}
      {query.data && !hasChecksFilterErrors && (
        <PushDataTable<PushEvaluatorResultSummaryItem>
          key={fitFilteredRows ? 'filtered-results' : 'paged-results'}
          getAdditionalContextMenuItems={item => [
            ...(analysisRowHref ? [{
              key: 'open',
              label: 'Открыть строку',
              icon: <ExternalLink />,
              onClick: () => window.open(
                buildPushQualityEvaluatorAnalysisRoute(
                  analysisRowHref,
                  item.evaluatorCode,
                ),
                '_blank',
                'noopener,noreferrer',
              ),
            }, { key: 'rerun-divider', label: '-', type: 'divider' as const }] : []),
            ...getRerunActionItems(item.evaluatorCode),
          ]}
          framed
          columnSettingsIconOnly
          className={fitFilteredRows ? styles.autoFitFilteredRowsTable : undefined}
          stablePaginationHeight
          tableId="push-quality-evaluator-results-summary-v4"
          ariaLabel="Результаты проверок по всем строкам файла"
          data={items}
          defaultColumns={tableColumns}
          selectedIds={selectedIds}
          onSelectIds={setSelectedIds}
          sortState={sortState}
          onSort={handleSort}
          getItemId={item => item.evaluatorCode}
          pagination={{
            initialPageSize: fitFilteredRows ? 'all' : 10,
            pageSizeOptions: [10, 20, 50, 100],
            storageKey: fitFilteredRows ? undefined : PAGE_SIZE_STORAGE_KEY,
            showPageSizeSelector: !fitFilteredRows,
            showSummaryLabel: false,
            variant: 'numbered',
            placement: 'header',
          }}
          paginationClassName="table-section-heading-pagination"
          paginationTarget={paginationTarget}
          toolbar={{
            layout: 'table',
            filtering: filtersToolbar,
            left: (
              <SearchInput
                className={styles.sourceRowsSearch}
                aria-label="Поиск по проверкам"
                placeholder="Поиск по проверкам..."
                value={searchQuery}
                onChange={setSearchQuery}
              />
            ),
            right: (
              <TableToolbarButton
                type="button"
                icon={<RefreshCw />}
                tooltip="Обновить"
                aria-label="Обновить результаты проверок"
                aria-busy={query.isFetching}
                disabled={query.isFetching}
                onClick={() => query.refetch()}
              />
            ),
          }}
          emptyMessage={searchQuery.trim() || activeFilters > 0
            ? 'Проверки по заданным условиям не найдены'
            : 'Проверки для текущего аудита отсутствуют'}
        />
      )}
    </section>
  );
};
