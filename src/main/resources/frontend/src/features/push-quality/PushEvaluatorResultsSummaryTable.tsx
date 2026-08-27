import {
  PushFeedbackBanner,
  PushFeedbackBody,
  PushSpinner,
} from './PushQualityPlatformUi';
import {
  RefreshCw,
} from 'lucide-react';
import { useQuery } from '@tanstack/react-query';
import React, {
  useEffect,
  useMemo,
  useState,
  useSyncExternalStore,
} from 'react';
import {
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
  FilterButton,
  FilterDropdown,
  SearchInput,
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
  currentPushQualityVisibility,
  pushQualityPollInterval,
  subscribeToPushQualityVisibility,
} from './pushQualityPolling';
import { buildPushQualityEvaluatorAnalysisRoute } from './pushQualityRowNextRoute';
import styles from './PushQualityPage.module.css';

const PAGE_SIZE_STORAGE_KEY = 'push-quality-evaluator-summary-page-size';
const DEFAULT_INPUT_COST_PER_1K = 0.001;
const DEFAULT_OUTPUT_COST_PER_1K = 0.003;

type Props = {
  runId: string;
  live: boolean;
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

const columns = (
  inputCostPer1k: number,
  outputCostPer1k: number,
  analysisRowHref?: string,
): ColumnDef<PushEvaluatorResultSummaryItem>[] => [
  {
    key: 'evaluatorName',
    label: PUSH_QUALITY_COLUMN_LABELS.evaluatorName,
    width: PUSH_QUALITY_EVALUATOR_COLUMN_WIDTHS.name,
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
    width: PUSH_QUALITY_EVALUATOR_COLUMN_WIDTHS.description,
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
    ...TABLE_STATUS_COLUMN_PRESET,
    sortable: true,
    visible: true,
    order: 2,
    sortValue: item => statusLabel(item.status),
    render: item => (
      <TableStatusBadge
        tone={evaluatorSummaryStatusTone(item.status)}
        data-status={item.status}
        title={statusLabel(item.status)}
      >
        {statusLabel(item.status)}
      </TableStatusBadge>
    ),
  },
  {
    key: 'averageScore',
    label: 'Оценка',
    ...TABLE_SCORE_COLUMN_PRESET,
    sortable: true,
    visible: true,
    order: 3,
    align: 'right',
    render: item => <PushScoreBadge value={item.averageScore} />,
  },
  {
    key: 'coveragePercent',
    label: 'Охват',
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
    width: '184px',
    sortable: true,
    visible: false,
    order: 5,
    render: item => <code>{item.evaluatorCode}</code>,
  },
  {
    key: 'familyCode',
    label: 'Группа',
    width: '136px',
    sortable: true,
    visible: true,
    order: 6,
    sortValue: item => pushEvaluatorGroupLabelForFamily(item.familyCode),
    render: item => pushEvaluatorGroupLabelForFamily(item.familyCode),
  },
  {
    key: 'scoredRows',
    label: 'Рассчитано',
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
    width: '96px',
    sortable: true,
    visible: false,
    order: 12,
    align: 'right',
    render: item => integerFormat.format(item.missingRows),
  },
];

export const PushEvaluatorResultsSummaryTable: React.FC<Props> = ({
  runId,
  live,
  sectionId,
  analysisRowHref,
}) => {
  const [searchQuery, setSearchQuery] = useState('');
  const [statusFilter, setStatusFilter] = useState<string | null>(null);
  const [groupFilter, setGroupFilter] = useState<string | null>(null);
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
  useEffect(() => {
    const handleGroupNavigation = (event: Event) => {
      const detail = (event as CustomEvent<PushEvaluatorGroupNavigationDetail>)
        .detail;
      if (detail?.runId !== runId) return;
      setGroupFilter(detail.groupCode);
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
  const groupOptions = useMemo(() => summarizePushEvaluatorGroups(
    query.data?.items ?? [],
  ).map(group => ({
    value: group.groupCode,
    label: group.label,
  })), [query.data?.items]);
  const activeFilters = Number(Boolean(statusFilter))
    + Number(Boolean(groupFilter));
  const items = useMemo(() => {
    const normalized = searchQuery.trim().toLocaleLowerCase('ru-RU');
    return (query.data?.items ?? []).filter(item => (
      (!statusFilter || item.status === statusFilter)
      && (!groupFilter
        || pushEvaluatorGroupCodeForFamily(item.familyCode) === groupFilter)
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
  }, [groupFilter, query.data?.items, searchQuery, statusFilter]);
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
        <h2 id="push-evaluator-summary-title">Проверки</h2>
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
      {query.data && (
        <PushDataTable<PushEvaluatorResultSummaryItem>
          framed
          columnSettingsIconOnly
          stablePaginationHeight
          tableId="push-quality-evaluator-results-summary-v4"
          ariaLabel="Результаты проверок по всем строкам файла"
          data={items}
          defaultColumns={tableColumns}
          sortState={sortState}
          onSort={handleSort}
          getItemId={item => item.evaluatorCode}
          pagination={{
            initialPageSize: 10,
            pageSizeOptions: [10, 20, 50, 100],
            storageKey: PAGE_SIZE_STORAGE_KEY,
            showSummaryLabel: false,
            variant: 'numbered',
            placement: 'header',
          }}
          paginationClassName="table-section-heading-pagination"
          paginationTarget={paginationTarget}
          toolbar={{
            layout: 'table',
            left: (
              <>
                <SearchInput
                  className={styles.sourceRowsSearch}
                  aria-label="Поиск по проверкам"
                  placeholder="Поиск по проверкам..."
                  value={searchQuery}
                  onChange={setSearchQuery}
                />
                <FilterButton
                  tooltip={activeFilters > 0
                    ? `Фильтры проверок: ${activeFilters}`
                    : 'Фильтры проверок'}
                  active={activeFilters > 0}
                  count={activeFilters}
                  onClearFilters={() => {
                    setStatusFilter(null);
                    setGroupFilter(null);
                    requestPushEvaluatorGroupNavigation({
                      runId,
                      groupCode: null,
                    });
                  }}
                  dropdown={(
                    <FilterDropdown
                      configs={[
                        {
                          key: 'status',
                          label: 'Статус',
                          options: [
                            { value: 'COMPLETED', label: 'Рассчитано' },
                            { value: 'PARTIAL', label: 'Частично' },
                            {
                              value: 'NOT_CALCULATED',
                              label: 'Не рассчитано',
                            },
                          ],
                        },
                        {
                          key: 'groupCode',
                          label: 'Группа',
                          options: groupOptions,
                        },
                      ]}
                      values={{
                        status: statusFilter,
                        groupCode: groupFilter,
                      }}
                      onChange={(key, value) => {
                        if (key === 'status') setStatusFilter(value);
                        if (key === 'groupCode') {
                          setGroupFilter(value);
                          requestPushEvaluatorGroupNavigation({
                            runId,
                            groupCode: value,
                          });
                        }
                      }}
                      onClear={() => {
                        setStatusFilter(null);
                        setGroupFilter(null);
                        requestPushEvaluatorGroupNavigation({
                          runId,
                          groupCode: null,
                        });
                      }}
                    />
                  )}
                />
              </>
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
          emptyMessage="Проверки для текущего аудита не найдены"
        />
      )}
    </section>
  );
};
