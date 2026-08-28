import {
  PushButton,
  PushFeedbackActions,
  PushFeedbackBanner,
  PushFeedbackBody,
  PushSpinner,
} from './PushQualityPlatformUi';
import {
  ExternalLink,
  RefreshCw,
} from 'lucide-react';
import {useQuery} from '@tanstack/react-query';
import React, {
    useCallback,
    useEffect,
    useMemo,
    useRef,
    useState,
} from 'react';
import {ApiError} from '../../api';
import type {ContextMenuItem} from '../../components/menu';
import {
    TABLE_STATUS_COLUMN_PRESET,
    TableStatusBadge,
    type TableStatusTone,
    type ColumnDef,
    type SortState,
} from '../../components/table';
import {FilterField, FilterSelect} from '../../components/table-toolbar';
import {useRouter} from '../../hooks/useRouter';
import { cspClassName } from '../../security/cspDynamicStyles';
import {
    getPushDashboard,
    getPushMetricTrends,
} from './api';
import {PushDataTable} from './PushDataTable';
import {PushFindingsTable} from './PushFindingsTable';
import {PushSourceRowsTable} from './PushSourceRowsTable';
import {
    isPushMetricVisible,
    PUSH_METRIC_PRESENTATION_REGISTRY_VERSION,
    pushMetricPresentation,
    pushMetricPresentationCoverage,
    type PushMetricPresentationDefinition,
} from './PushMetricPresentationRegistry';
import type {
    PushDashboardResponse,
    PushMetricResult,
    PushRowFilters,
    PushTrendPoint,
} from './types';
import {
    pushErrorText,
    pushMachineValueLabel,
    pushReasonLabel,
} from './pushQualityLabels';
import {pushIdentityQuery, pushQualityKeys} from './pushQualityQueryKeys';
import styles from './PushQualityPage.module.css';

type Props = {
    projectId: string;
    runId: string;
    sourceState: string;
    expectedTotalChecks?: number;
    view?: 'all' | 'metrics' | 'findings' | 'sourceRows' | 'unified';
    onOpenFindings?: (target: string) => void;
    onSnapshotContextChange?: (
        context: PushMetricSnapshotContext | null,
    ) => void;
    sourceRowsSectionId?: string;
    evaluatorResultsSectionId?: string;
    allEvaluatorResultsSectionId?: string;
    overviewSectionId?: string;
};

export type PushMetricSnapshotContext = {
    runId: string;
    generatedAt: string;
};

const EMPTY_FILTERS: PushRowFilters = {};

const isExpiredSnapshotAnchor = (error: unknown): boolean => (
    error instanceof ApiError
    && (error.status === 409 || error.status === 410)
    && JSON.stringify(error.responseBody).includes('SNAPSHOT_')
);

type MetricBucket = {
    key: string;
    value: number;
    rate: number | null;
};

type MetricDistributionRow = {
    id: string;
    metric: PushMetricResult;
    definition: PushMetricPresentationDefinition;
    buckets: MetricBucket[];
};

const FILTER_KEYS: (keyof PushRowFilters)[] = [
    'systemVerdict',
    'effectiveVerdict',
    'severity',
    'ruleCode',
    'claimType',
    'clusterId',
    'minimumScore',
    'maximumScore',
    'language',
    'duplicate',
    'outlier',
    'semanticState',
    'reviewState',
];

const LOWERCASE_FILTERS = new Set<keyof PushRowFilters>([
    'language',
    'clusterId',
]);

const UPPERCASE_FILTERS = new Set<keyof PushRowFilters>([
    'systemVerdict',
    'effectiveVerdict',
    'severity',
    'ruleCode',
    'claimType',
    'semanticState',
    'reviewState',
]);

const normalizeFilterValue = (
    key: keyof PushRowFilters,
    value: string,
): string => {
    const trimmed = value.trim();
    if (LOWERCASE_FILTERS.has(key)) return trimmed.toLowerCase();
    if (UPPERCASE_FILTERS.has(key)) return trimmed.toUpperCase();
    return trimmed;
};

const KPI_TREND_KEYS = [
    'batch_quality_score',
    'ready_rows',
    'review_rows',
    'blocked_rows',
    'exact_duplicate_rate',
    'near_duplicate_rate',
    'effective_variant_count',
    'top_cluster_share',
] as const;

const DEFAULT_TREND_SORT_STATE: SortState = {
    field: 'occurredAt',
    desc: true,
};

const errorText = (error: unknown): string => pushErrorText(
    error,
    'Не удалось загрузить продуктовые метрики',
);

const filtersFromSearch = (search: string): PushRowFilters => {
    const params = new URLSearchParams(search);
    return FILTER_KEYS.reduce<PushRowFilters>((result, key) => {
        const rawValue = params.get(key);
        const value = rawValue == null
            ? ''
            : normalizeFilterValue(key, rawValue);
        if (value) result[key] = value;
        return result;
    }, {});
};

const filtersToSearch = (
    search: string,
    filters: PushRowFilters,
): string => {
    const params = new URLSearchParams(search);
    FILTER_KEYS.forEach((key) => params.delete(key));
    Object.entries(filters).forEach(([key, value]) => {
        if (!value?.trim()) return;
        params.set(
            key,
            normalizeFilterValue(key as keyof PushRowFilters, value),
        );
    });
    const query = params.toString();
    return query ? `?${query}` : '';
};

const asNumber = (value: unknown): number | null => (
    typeof value === 'number' && Number.isFinite(value) ? value : null
);

type FileQualitySummary = {
    intent: 'success' | 'warning' | 'error';
    title: string;
    details: string[];
    reviewRows: number | null;
};

const availableMetricNumber = (
    data: PushDashboardResponse,
    metricKey: string,
): number | null => {
    const metric = data.metrics.find(item => item.metricKey === metricKey);
    if (!metric || (metric.status !== 'AVAILABLE' && metric.status !== 'PARTIAL')) {
        return null;
    }
    return asNumber(metric.value);
};

const formatRate = (value: number): string => `${(value * 100).toLocaleString(
    'ru-RU',
    {maximumFractionDigits: 1},
)}%`;

const reviewRowsActionLabel = (value: number): string => {
    const count = Math.max(0, Math.trunc(value));
    const lastTwoDigits = count % 100;
    const lastDigit = count % 10;
    const pluralIndex = lastTwoDigits >= 11 && lastTwoDigits <= 14
        ? 2
        : lastDigit === 1
            ? 0
            : lastDigit >= 2 && lastDigit <= 4
                ? 1
                : 2;
    const rowForms = ['строку', 'строки', 'строк'];
    const reviewForms = ['требующую', 'требующие', 'требующих'];

    return `Показать ${count.toLocaleString('ru-RU')} ${
        rowForms[pluralIndex]
    }, ${reviewForms[pluralIndex]} проверки`;
};

const fileQualitySummary = (
    data: PushDashboardResponse,
): FileQualitySummary => {
    const verdict = data.effectiveBatchVerdict ?? data.systemBatchVerdict;
    const score = availableMetricNumber(data, 'batch_quality_score');
    const reviewRows = availableMetricNumber(data, 'review_rows');
    const blockedRows = availableMetricNumber(data, 'blocked_rows');
    const exactDuplicateRate = availableMetricNumber(
        data,
        'exact_duplicate_rate',
    );
    const nearDuplicateRate = availableMetricNumber(
        data,
        'near_duplicate_rate',
    );
    const effectiveVariants = availableMetricNumber(
        data,
        'effective_variant_count',
    );
    const details: string[] = [];

    if (score != null) {
        details.push(`средняя оценка ${score.toLocaleString('ru-RU', {
            maximumFractionDigits: 1,
        })} из 100`);
    }
    if (reviewRows != null && reviewRows > 0) {
        details.push(`редакторская проверка нужна для ${reviewRows.toLocaleString(
            'ru-RU',
        )} из ${data.filteredPopulation.toLocaleString('ru-RU')} строк`);
    }
    if (blockedRows != null && blockedRows > 0) {
        details.push(`заблокировано ${blockedRows.toLocaleString('ru-RU')} строк`);
    }
    if (exactDuplicateRate != null && exactDuplicateRate > 0) {
        details.push(`точные повторы: ${formatRate(exactDuplicateRate)}`);
    }
    if (nearDuplicateRate != null && nearDuplicateRate > 0) {
        details.push(`близкие по смыслу повторы: ${formatRate(nearDuplicateRate)}`);
    }
    if (effectiveVariants != null) {
        details.push(`эффективно различных вариантов: ${effectiveVariants.toLocaleString(
            'ru-RU',
            {maximumFractionDigits: 1},
        )}`);
    }

    if (verdict === 'BLOCK') {
        return {
            intent: 'error',
            title: 'Система считает файл непригодным без исправлений.',
            details,
            reviewRows,
        };
    }
    if (verdict === 'REVIEW' || verdict === 'WARN') {
        return {
            intent: 'warning',
            title: 'Система видит низкое качество файла — нужна доработка.',
            details,
            reviewRows,
        };
    }
    if (verdict === 'PASS') {
        return {
            intent: 'success',
            title: 'Система считает качество файла приемлемым.',
            details,
            reviewRows,
        };
    }
    return {
        intent: 'warning',
        title: 'Система не смогла определить итоговое качество файла.',
        details,
        reviewRows,
    };
};

const metricValue = (metric: PushMetricResult): string => {
    if (metric.status === 'N/A') return 'Нет данных';
    if (metric.status === 'EMPTY') return 'Пустая выборка';
    if (metric.valueType === 'RATE') {
        const value = asNumber(metric.value);
        return value == null
            ? 'Нет данных'
            : `${(value * 100).toLocaleString('ru-RU', {
                maximumFractionDigits: 2,
            })}%`;
    }
    if (metric.valueType === 'QUANTILES') {
        const p10 = asNumber(metric.p10);
        const p50 = asNumber(metric.p50);
        const p90 = asNumber(metric.p90);
        return p10 == null || p50 == null || p90 == null
            ? 'Нет данных'
            : `p10 ${p10} · p50 ${p50} · p90 ${p90}`;
    }
    if (metric.valueType === 'TABLE_REFERENCE') {
        const count = asNumber(metric.totalRowCount);
        return count == null ? 'Нет данных' : count.toLocaleString('ru-RU');
    }
    const value = metric.value;
    if (value == null) return 'Нет данных';
    if (typeof value === 'number') {
        return value.toLocaleString('ru-RU', {
            maximumFractionDigits: metric.precision,
        });
    }
    return String(value);
};

const bucketLabel = (bucket: Record<string, unknown>): string => {
    if (typeof bucket.key === 'string') return bucket.key;
    const lower = bucket.lower == null ? '−∞' : String(bucket.lower);
    const upper = bucket.upper == null ? '+∞' : String(bucket.upper);
    return `${lower}…${upper}`;
};

const metricBuckets = (metric: PushMetricResult): MetricBucket[] => {
    if (!Array.isArray(metric.buckets)) return [];
    return metric.buckets
        .filter((bucket): bucket is Record<string, unknown> => (
            typeof bucket === 'object' && bucket !== null
        ))
        .map((bucket) => ({
            key: bucketLabel(bucket),
            value: asNumber(bucket.count) ?? asNumber(bucket.value) ?? 0,
            rate: asNumber(bucket.rate),
        }));
};

const statusText = (metric: PushMetricResult): string => {
    if (metric.status === 'PARTIAL') {
        return `Частично · ${metric.evaluatedPopulation}/${
            metric.eligiblePopulation
        }`;
    }
    return pushMachineValueLabel(metric.status);
};

const METRIC_STATUS_TONES: Record<
    PushMetricResult['status'],
    TableStatusTone
> = {
    AVAILABLE: 'success',
    PARTIAL: 'warning',
    'N/A': 'neutral',
    EMPTY: 'neutral',
};

const metricStatusBadge = (
    metric: PushMetricResult,
    label = pushMachineValueLabel(metric.status),
) => (
    <TableStatusBadge
        tone={METRIC_STATUS_TONES[metric.status]}
        data-status={metric.status}
        title={label}
    >
        {label}
    </TableStatusBadge>
);

const metricPopulation = (metric: PushMetricResult): string => (
    `${metric.evaluatedPopulation}/${metric.eligiblePopulation}/${
        metric.totalPopulation
    }`
);

const bucketValueText = (bucket: MetricBucket): string => (
    bucket.value.toLocaleString('ru-RU')
);

const bucketRateText = (bucket: MetricBucket): string | null => (
    bucket.rate == null
        ? null
        : `${(bucket.rate * 100).toLocaleString('ru-RU', {
            maximumFractionDigits: 2,
        })}%`
);

const MetricDistributionCell: React.FC<{
    row: MetricDistributionRow;
    onDrilldown: (
        definition: PushMetricPresentationDefinition,
        key: string,
    ) => void;
}> = ({row, onDrilldown}) => {
    if (row.buckets.length === 0) {
        const reason = row.metric.reasonCode
            ? `${pushReasonLabel(row.metric.reasonCode)} · ${row.metric.reasonCode}`
            : 'Нет данных';
        return <span className={styles.metricDistributionEmpty}>{reason}</span>;
    }

    return (
        <div
            className={styles.metricDistributionCell}
            aria-label={`${row.definition.label}: ${row.buckets.map((bucket) => {
                const rate = bucketRateText(bucket);
                return `${bucket.key} ${bucketValueText(bucket)}${rate ? `, ${rate}` : ''}`;
            }).join('; ')}`}
        >
            {row.buckets.map((bucket) => {
                const rate = bucketRateText(bucket);
                const interactive = Boolean(row.definition.drilldownFilter);
                const content = (
                    <>
                        {bucket.rate != null && bucket.rate > 0 && (
                            <span
                                className={cspClassName({
                                    width: `${Math.min(100, bucket.rate * 100)}%`,
                                }, styles.metricDistributionFill)}
                                aria-hidden="true"
                            />
                        )}
                        <span className={styles.metricDistributionBucketContent}>
              <span className={styles.metricDistributionBucketLabel}>
                {bucket.key}
              </span>
              <strong>{bucketValueText(bucket)}</strong>
                            {rate && <small>{rate}</small>}
                            {interactive && <ExternalLink aria-hidden="true"/>}
            </span>
                    </>
                );

                return interactive ? (
                    <PushButton
                        key={bucket.key}
                        type="button"
                        appearance="transparent"
                        className={styles.metricDistributionBucket}
                        aria-label={`Показать строки: ${bucket.key}`}
                        onClick={(event) => {
                            event.stopPropagation();
                            onDrilldown(row.definition, bucket.key);
                        }}
                    >
                        {content}
                    </PushButton>
                ) : (
                    <span
                        key={bucket.key}
                        className={styles.metricDistributionBucket}
                    >
            {content}
          </span>
                );
            })}
        </div>
    );
};

const trendValue = (metric: PushMetricResult): number | null => {
    if (metric.status === 'N/A' || metric.status === 'EMPTY') return null;
    if (metric.valueType === 'QUANTILES') return asNumber(metric.p50);
    return asNumber(metric.value);
};

const METRIC_REGISTRY_COLUMNS: ColumnDef<PushMetricResult>[] = [
    {
        key: 'metricKey',
        label: 'Ключ',
        width: 'minmax(220px, 1.2fr)',
        sortable: true,
        visible: true,
        order: 0,
        render: metric => (
            <code className={styles.tableCellLine} title={metric.metricKey}>
                {metric.metricKey}
            </code>
        ),
    },
    {
        key: 'label',
        label: 'Название',
        width: 'minmax(220px, 1.2fr)',
        sortable: false,
        visible: true,
        order: 1,
        render: metric => pushMetricPresentation(metric).label,
    },
    {
        key: 'presentation',
        label: 'Представление',
        width: 'minmax(150px, 0.8fr)',
        sortable: false,
        visible: true,
        order: 2,
        render: metric => pushMachineValueLabel(
            pushMetricPresentation(metric).presentation,
        ),
    },
    {
        key: 'status',
        label: 'Статус',
        ...TABLE_STATUS_COLUMN_PRESET,
        sortable: true,
        visible: true,
        order: 3,
        render: metric => metricStatusBadge(metric),
    },
];

const KPI_COLUMNS: ColumnDef<PushMetricResult>[] = [
    {
        key: 'metricKey',
        label: 'Показатель',
        width: 'minmax(200px, 1.4fr)',
        sortable: true,
        visible: true,
        order: 0,
        render: metric => pushMetricPresentation(metric).label,
    },
    {
        key: 'status',
        label: 'Статус',
        ...TABLE_STATUS_COLUMN_PRESET,
        sortable: true,
        visible: true,
        order: 1,
        render: metric => metricStatusBadge(metric),
    },
    {
        key: 'value',
        label: 'Значение',
        width: 'minmax(110px, 0.8fr)',
        sortable: false,
        visible: true,
        order: 2,
        align: 'right',
        render: metric => metricValue(metric),
    },
    {
        key: 'population',
        label: 'Оценено / допустимо / всего',
        width: 'minmax(180px, 1fr)',
        sortable: false,
        visible: true,
        order: 3,
        render: metric => metricPopulation(metric),
    },
];

const UNAVAILABLE_METRIC_COLUMNS: ColumnDef<PushMetricResult>[] = [
    {
        key: 'metricKey',
        label: 'Метрика',
        width: 'minmax(220px, 1.2fr)',
        sortable: true,
        visible: true,
        order: 0,
        render: metric => pushMetricPresentation(metric).label,
    },
    {
        key: 'status',
        label: 'Статус',
        ...TABLE_STATUS_COLUMN_PRESET,
        sortable: true,
        visible: true,
        order: 1,
        render: metric => metricStatusBadge(metric),
    },
    {
        key: 'reasonCode',
        label: 'Причина',
        width: 'minmax(260px, 1.5fr)',
        sortable: true,
        visible: true,
        order: 2,
        render: metric => {
            const reasonCode = metric.reasonCode
                ?? (metric.status === 'PARTIAL' ? 'PARTIAL_COVERAGE' : 'N/A');
            return (
                <span className={styles.tableCellLine} title={reasonCode}>
          {pushReasonLabel(reasonCode)} · <code>{reasonCode}</code>
        </span>
            );
        },
    },
    {
        key: 'population',
        label: 'Оценено / допустимо / всего',
        width: 'minmax(190px, 0.9fr)',
        sortable: false,
        visible: true,
        order: 3,
        render: metric => metricPopulation(metric),
    },
];

const TREND_COLUMNS: ColumnDef<PushTrendPoint>[] = [
    {
        key: 'runId',
        label: 'Запуск',
        width: 'minmax(260px, 1.4fr)',
        sortable: true,
        visible: true,
        order: 0,
        render: point => (
            <a
                className={`${styles.rowDetailLink} ${styles.tableCellLine}`}
                href={`/ai-agent-testing/push-quality/${
                    encodeURIComponent(point.runId)
                }`}
                title={point.runId}
            >
                {point.runId}
            </a>
        ),
    },
    {
        key: 'occurredAt',
        label: 'Время',
        width: 'minmax(180px, 0.9fr)',
        sortable: true,
        visible: true,
        order: 1,
        render: point => (
            <time dateTime={point.occurredAt}>
                {new Date(point.occurredAt).toLocaleString('ru-RU')}
            </time>
        ),
    },
    {
        key: 'segment',
        label: 'Сегмент',
        width: 'minmax(240px, 1.4fr)',
        sortable: true,
        visible: true,
        order: 2,
        render: point => (
            <code className={styles.tableCellLine} title={point.segment}>
                {point.segment}
            </code>
        ),
    },
    {
        key: 'metricValue',
        label: 'Значение',
        width: 'minmax(130px, 0.7fr)',
        sortable: false,
        visible: true,
        order: 3,
        align: 'right',
        render: point => trendValue(point.metric)?.toLocaleString('ru-RU')
            ?? 'Нет данных',
    },
    {
        key: 'metricStatus',
        label: 'Статус',
        ...TABLE_STATUS_COLUMN_PRESET,
        sortable: false,
        visible: true,
        order: 4,
        render: point => metricStatusBadge(point.metric),
    },
];

export const PushMetricDashboard: React.FC<Props> = ({
                                                         projectId,
                                                         runId,
                                                         sourceState,
                                                         expectedTotalChecks,
                                                         view = 'all',
                                                         onOpenFindings,
                                                         onSnapshotContextChange,
                                                         sourceRowsSectionId,
                                                         evaluatorResultsSectionId,
                                                         allEvaluatorResultsSectionId,
                                                         overviewSectionId,
                                                     }) => {
    const {pathname, search, replace} = useRouter();
    const filters = useMemo(() => filtersFromSearch(search), [search]);
    const dashboardFilters = view === 'sourceRows' ? EMPTY_FILTERS : filters;
    const [trendMetricKey, setTrendMetricKey] =
        useState<string>('batch_quality_score');
    const [trendPaginationTarget, setTrendPaginationTarget] =
        useState<HTMLDivElement | null>(null);
    const snapshotAnchor = useRef<{
        runId: string;
        token: string;
    } | null>(null);
    const freshMountSnapshot = useRef({
        runId,
        ready: false,
    });
    if (freshMountSnapshot.current.runId !== runId) {
        freshMountSnapshot.current = {runId, ready: false};
        snapshotAnchor.current = null;
    }
    const focusResultsAfterDrilldown = useRef(false);
    const trendRange = useMemo(() => {
        const to = new Date();
        const from = new Date(to);
        from.setUTCDate(from.getUTCDate() - 30);
        return {from: from.toISOString(), to: to.toISOString()};
    }, []);

    const dashboard = useQuery({
        queryKey: pushQualityKeys.dashboard(runId, dashboardFilters),
        // Filter changes must always be resolved by the server against the
        // currently anchored snapshot. The application-wide five-minute
        // staleTime would otherwise reuse a cached filter state and skip the
        // snapshot-token request when a user returns to it.
        staleTime: 0,
        // The global previous-data placeholder would combine the next filter set
        // with the prior filter-bound snapshot token, causing an avoidable 409
        // before the matching dashboard response arrives.
        ...pushIdentityQuery,
        queryFn: async () => {
            const anchorToken = snapshotAnchor.current?.runId === runId
                ? snapshotAnchor.current.token
                : undefined;
            let response: PushDashboardResponse;
            try {
                response = await getPushDashboard(
                    runId,
                    dashboardFilters,
                    anchorToken,
                );
            } catch (error) {
                if (!anchorToken || !isExpiredSnapshotAnchor(error)) {
                    throw error;
                }
                // A completed report intentionally pins all of its tables to
                // one snapshot. Once that snapshot expires (or a row command
                // advances the decision version), recover atomically with a
                // fresh unanchored dashboard instead of leaving pagination on
                // retained stale rows until the whole page is reloaded.
                snapshotAnchor.current = null;
                response = await getPushDashboard(runId, dashboardFilters);
            }
            if (snapshotAnchor.current?.runId !== runId) {
                snapshotAnchor.current = {
                    runId,
                    token: response.snapshotToken,
                };
            }
            return response;
        },
    });
    const trends = useQuery({
        queryKey: pushQualityKeys.trends(
            projectId,
            trendMetricKey,
            trendRange.from,
            trendRange.to,
            runId,
        ),
        queryFn: () => getPushMetricTrends(
            projectId,
            trendMetricKey,
            trendRange.from,
            trendRange.to,
            runId,
        ),
        enabled: Boolean(projectId),
        ...pushIdentityQuery,
    });

    const setFilters = useCallback((next: PushRowFilters) => {
        replace(`${pathname}${filtersToSearch(search, next)}`);
    }, [pathname, replace, search]);
    const refreshSnapshot = async () => {
        snapshotAnchor.current = null;
        const refreshed = await dashboard.refetch();
        if (refreshed.data) {
            snapshotAnchor.current = {
                runId,
                token: refreshed.data.snapshotToken,
            };
        }
    };
    const openFilteredRows = useCallback((
        filter: keyof PushRowFilters,
        key: string,
    ) => {
        focusResultsAfterDrilldown.current = true;
        const nextFilters = {
            ...filters,
            [filter]: filter === 'outlier' ? 'true' : key,
        };
        if (onOpenFindings) {
            const anchor = sourceRowsSectionId ? `#${sourceRowsSectionId}` : '';
            onOpenFindings(
                `${pathname}${filtersToSearch(search, nextFilters)}${anchor}`,
            );
            return;
        }
        setFilters(nextFilters);
    }, [
        filters,
        onOpenFindings,
        pathname,
        search,
        setFilters,
        sourceRowsSectionId,
    ]);
    const drilldown = useCallback((
        definition: PushMetricPresentationDefinition,
        key: string,
    ) => {
        if (!definition.drilldownFilter) return;
        openFilteredRows(definition.drilldownFilter, key);
    }, [openFilteredRows]);

    // A cached dashboard belongs to the snapshot that was current on the
    // previous mount. Do not render rows or enable exports with that token
    // while the mandatory mount refetch is still in flight: a manual row
    // revision may have advanced the server snapshot in the meantime.
    // The query function establishes a fresh unanchored token for this mount.
    if (dashboard.isFetchedAfterMount) {
        freshMountSnapshot.current.ready = true;
    }
    const data = freshMountSnapshot.current.ready
        ? dashboard.data
        : undefined;
    const qualitySummary = data ? fileQualitySummary(data) : null;
    const snapshotContext = useMemo<PushMetricSnapshotContext | null>(() => (
        data
            ? {runId: data.runId, generatedAt: data.generatedAt}
            : null
    ), [data?.generatedAt, data?.runId]);
    useEffect(() => {
        onSnapshotContextChange?.(snapshotContext);
    }, [onSnapshotContextChange, snapshotContext]);
    useEffect(() => {
        if (!data || !focusResultsAfterDrilldown.current) return;
        focusResultsAfterDrilldown.current = false;
        document.getElementById(
            view === 'unified' || view === 'sourceRows'
                ? 'push-source-rows-title'
                : 'push-findings-title',
        )?.focus();
    }, [data, view]);
    const coverage = data
        ? pushMetricPresentationCoverage(data.metrics)
        : null;
    const interfaceMetrics = data?.metrics.filter(isPushMetricVisible) ?? [];
    const presentable = interfaceMetrics.filter(
        (metric) => metric.status !== 'N/A' && metric.status !== 'EMPTY',
    );
    const kpis = presentable.filter(
        (metric) => pushMetricPresentation(metric).presentation === 'KPI',
    );
    const charts = presentable.filter(
        (metric) => pushMetricPresentation(metric).presentation === 'CHART',
    );
    const tables = presentable.filter(
        (metric) => pushMetricPresentation(metric).presentation === 'TABLE',
    );
    const unavailable = interfaceMetrics.filter(
        (metric) => metric.status === 'N/A'
            || metric.status === 'EMPTY'
            || metric.status === 'PARTIAL',
    );
    const trendSegments = new Set(
        trends.data?.points.map((point) => point.segment) ?? [],
    );
    const exactMetricColumns = useMemo<ColumnDef<PushMetricResult>[]>(() => [{
        key: 'metricKey',
        label: 'Метрика',
        width: 'minmax(220px, 1.2fr)',
        sortable: true,
        visible: true,
        order: 0,
        render: metric => pushMetricPresentation(metric).label,
    },
        {
            key: 'status',
            label: 'Статус',
            ...TABLE_STATUS_COLUMN_PRESET,
            sortable: true,
            visible: true,
            order: 1,
            render: metric => metricStatusBadge(metric, statusText(metric)),
        },
        {
            key: 'value',
            label: 'Значение',
            width: 'minmax(150px, 0.8fr)',
            sortable: true,
            visible: true,
            order: 2,
            render: metric => metricValue(metric),
        },
        {
            key: 'population',
            label: 'Охват',
            width: 'minmax(150px, 0.8fr)',
            sortable: false,
            visible: true,
            order: 3,
            render: metric => metricPopulation(metric),
        },
        {
            key: 'action',
            label: 'Действие',
            width: 'minmax(150px, 0.7fr)',
            sortable: false,
            visible: true,
            order: 4,
            render: metric => {
                const definition = pushMetricPresentation(metric);
                return definition.drilldownFilter ? (
                    <PushButton
                        appearance="subtle"
                        icon={<ExternalLink/>}
                        aria-label={`Показать строки: ${definition.label}`}
                        onClick={(event) => {
                            event.stopPropagation();
                            drilldown(definition, 'true');
                        }}
                    >
                        Показать строки
                    </PushButton>
                ) : null;
            },
        },
    ], [drilldown]);

    const drilldownMetric = useCallback((metric: PushMetricResult) => {
        const definition = pushMetricPresentation(metric);
        if (definition.drilldownFilter) {
            drilldown(definition, 'true');
        }
    }, [drilldown]);
    const getMetricActionItems = useCallback((
        metric: PushMetricResult,
    ): ContextMenuItem[] => {
        const definition = pushMetricPresentation(metric);
        return definition.drilldownFilter ? [{
            key: 'open',
            label: 'Показать строки',
            icon: <ExternalLink/>,
            onClick: () => drilldown(definition, 'true'),
        }] : [];
    }, [drilldown]);
    const distributionRows = useMemo<MetricDistributionRow[]>(() => (
        charts.map((metric) => ({
            id: metric.metricKey,
            metric,
            definition: pushMetricPresentation(metric),
            buckets: metricBuckets(metric),
        }))
    ), [charts]);
    const distributionColumns = useMemo<ColumnDef<MetricDistributionRow>[]>(() => [
        {
            key: 'metric',
            label: 'Показатель',
            width: 'minmax(180px, 1.1fr)',
            sortable: true,
            visible: true,
            order: 0,
            render: row => (
                <span className={styles.metricDistributionIdentity}>
          <span>{row.definition.label}</span>
          <code title={row.metric.metricKey}>{row.metric.metricKey}</code>
        </span>
            ),
        },
        {
            key: 'distribution',
            label: 'Распределение',
            width: 'minmax(280px, 2fr)',
            sortable: false,
            visible: true,
            order: 1,
            render: row => (
                <MetricDistributionCell row={row} onDrilldown={drilldown}/>
            ),
        },
        {
            key: 'status',
            label: 'Статус',
            ...TABLE_STATUS_COLUMN_PRESET,
            sortable: true,
            visible: true,
            order: 2,
            render: row => metricStatusBadge(
                row.metric,
                statusText(row.metric),
            ),
        },
        {
            key: 'population',
            label: 'Охват',
            width: 'minmax(110px, 0.7fr)',
            sortable: false,
            visible: true,
            order: 3,
            render: row => (
                <span title="Оценено / допустимо / всего">
          {metricPopulation(row.metric)}
        </span>
            ),
        },
    ], [drilldown]);

    return (
        <>
            {view === 'unified' && data && (
                <section
                    id={sourceRowsSectionId}
                    className={styles.runReportPanel}
                    aria-label="Строки файла"
                >
                    <PushSourceRowsTable
                        runId={runId}
                        live={false}
                        sourceState={sourceState}
                        expectedTotalChecks={expectedTotalChecks}
                        snapshotToken={data.snapshotToken}
                        filters={filters}
                        onFiltersChange={setFilters}
                        evaluatorResultsSectionId={evaluatorResultsSectionId}
                        allEvaluatorResultsSectionId={allEvaluatorResultsSectionId}
                    />
                </section>
            )}
            {(view === 'all' || view === 'metrics' || view === 'unified') && (
                <>
                    <section
                        id={overviewSectionId}
                        className={`${styles.card} ${styles.metricDashboardCard}`}
                        aria-labelledby="push-metrics-title"
                    >
                        <div className={styles.sectionHeading}>
                            <div>
                                <h2 id="push-metrics-title">Качество push-контента</h2>
                                <p>
                                    Показатели и таблицы рассчитаны сервером для одного
                                    зафиксированного снимка; интерфейс показывает их без
                                    пересчёта.
                                </p>
                            </div>
                            <PushButton
                                appearance="secondary"
                                icon={<RefreshCw/>}
                                disabled={dashboard.isFetching}
                                onClick={() => void refreshSnapshot()}
                            >
                                Обновить снимок
                            </PushButton>
                        </div>

                        {dashboard.isFetching && !data && <PushSpinner label="Загрузка метрик"/>}
                        {dashboard.isError && (
                            <PushFeedbackBanner intent="error">
                                <PushFeedbackBody>{errorText(dashboard.error)}</PushFeedbackBody>
                            </PushFeedbackBanner>
                        )}

                        {data && (
                            <>
                                {!data.isCurrent && (
                                    <PushFeedbackBanner intent="warning">
                                        <PushFeedbackBody>
                                            Доступна новая версия решения. Этот экран остаётся
                                            согласованным со снимком v{data.runDecisionVersion};
                                            нажмите «Обновить снимок», чтобы получить новый срез.
                                        </PushFeedbackBody>
                                    </PushFeedbackBanner>
                                )}
                                {data.systemBatchVerdict === 'BLOCK' && (
                                    <PushFeedbackBanner intent="error" data-push-hard-gate-banner>
                                        <PushFeedbackBody>
                                            Пакет заблокирован обязательным правилом. Высокая средняя
                                            оценка и фильтры не отменяют блокирующий системный вердикт.
                                        </PushFeedbackBody>
                                    </PushFeedbackBanner>
                                )}
                                {qualitySummary && (
                                    <PushFeedbackBanner
                                        className={styles.fileQualitySummary}
                                        intent={qualitySummary.intent}
                                        layout="multiline"
                                        data-push-file-quality-summary
                                    >
                                        <PushFeedbackBody>
                                            <strong>{qualitySummary.title}</strong>
                                            {qualitySummary.details.length > 0 && (
                                                <> Причины: {qualitySummary.details.join('; ')}.</>
                                            )}
                                        </PushFeedbackBody>
                                        {qualitySummary.reviewRows != null
                                            && qualitySummary.reviewRows > 0 && (
                                            <PushFeedbackActions>
                                                <PushButton
                                                    className={styles.fileQualitySummaryAction}
                                                    appearance="primary"
                                                    icon={<ExternalLink/>}
                                                    onClick={() => openFilteredRows(
                                                        'effectiveVerdict',
                                                        'REVIEW',
                                                    )}
                                                >
                                                    {reviewRowsActionLabel(
                                                        qualitySummary.reviewRows,
                                                    )}
                                                </PushButton>
                                            </PushFeedbackActions>
                                        )}
                                    </PushFeedbackBanner>
                                )}
                                <div className={styles.metricSnapshotMeta}>
              <span>
                Покрытие: <strong>{coverage?.presented}/{
                  data.registeredMetricCount
              }</strong>
              </span>
                                    <span>
                Реестр: <code>{
                                        PUSH_METRIC_PRESENTATION_REGISTRY_VERSION
                                    }</code>
              </span>
                                    <span>Версия решения: {data.runDecisionVersion}</span>
                                    <span>
                Охват {data.filteredPopulation}/{data.totalPopulation}
              </span>
                                    <span>
                Действует до <time dateTime={data.expiresAt}>
                  {new Date(data.expiresAt).toLocaleString('ru-RU')}
                </time>
              </span>
                                </div>
                                <details className={styles.metricFallback}>
                                    <summary>
                                        Реестр метрик снимка ({interfaceMetrics.length})
                                    </summary>
                                    <PushDataTable<PushMetricResult>
                                        framed
                                        tableId="push-quality-metric-registry"
                                        ariaLabel="Полный реестр продуктовых метрик текущего снимка"
                                        data={interfaceMetrics}
                                        defaultColumns={METRIC_REGISTRY_COLUMNS}
                                        getItemId={metric => metric.metricKey}
                                        pagination={{
                                            initialPageSize: 10,
                                            pageSizeOptions: [10, 50, 100, 200],
                                        }}
                                    />
                                </details>
                                {coverage && coverage.unknown.length > 0 && (
                                    <PushFeedbackBanner intent="warning">
                                        <PushFeedbackBody>
                                            Неизвестные ключи показаны в безопасной резервной таблице:{' '}
                                            {coverage.unknown.join(', ')}.
                                        </PushFeedbackBody>
                                    </PushFeedbackBanner>
                                )}

                                <section aria-labelledby="push-kpi-title">
                                    <h3 id="push-kpi-title">Ключевые показатели</h3>
                                    <PushDataTable<PushMetricResult>
                                        framed
                                        tableId="push-quality-key-metrics-v1"
                                        ariaLabel="Ключевые показатели аудита push-контента"
                                        data={kpis}
                                        defaultColumns={KPI_COLUMNS}
                                        getItemId={metric => metric.metricKey}
                                        pagination={false}
                                        emptyMessage="Ключевые показатели для текущего среза отсутствуют"
                                    />
                                </section>

                                <section aria-labelledby="push-chart-title">
                                    <h3 id="push-chart-title">Распределения и состав</h3>
                                    <PushDataTable<MetricDistributionRow>
                                        framed
                                        className={styles.metricDistributionTable}
                                        tableId="push-quality-distribution-metrics-v1"
                                        ariaLabel="Распределения и состав показателей аудита"
                                        data={distributionRows}
                                        defaultColumns={distributionColumns}
                                        getItemId={row => row.id}
                                        pagination={false}
                                        emptyMessage="Для текущего среза распределения отсутствуют"
                                    />
                                </section>

                                {tables.length > 0 && (
                                    <section aria-labelledby="push-table-metrics-title">
                                        <h3 id="push-table-metrics-title">Точные таблицы</h3>
                                        <PushDataTable<PushMetricResult>
                                            framed
                                            tableId="push-quality-exact-metrics-v2"
                                            ariaLabel="Продуктовые метрики с основным табличным представлением"
                                            data={tables}
                                            defaultColumns={exactMetricColumns}
                                            getItemId={metric => metric.metricKey}
                                            pagination={false}
                                            onRowClick={drilldownMetric}
                                            getAdditionalContextMenuItems={getMetricActionItems}
                                        />
                                    </section>
                                )}

                                <section aria-labelledby="push-na-title">
                                    <h3 id="push-na-title">Что не удалось оценить</h3>
                                    {unavailable.length === 0 ? (
                                        <PushFeedbackBanner intent="success">
                                            <PushFeedbackBody>
                                                Все {data.registeredMetricCount} измерений доступны.
                                            </PushFeedbackBody>
                                        </PushFeedbackBanner>
                                    ) : (
                                        <PushDataTable<PushMetricResult>
                                            framed
                                            tableId="push-quality-unavailable-metrics"
                                            ariaLabel="Недоступные, пустые и частичные продуктовые метрики"
                                            data={unavailable}
                                            defaultColumns={UNAVAILABLE_METRIC_COLUMNS}
                                            getItemId={metric => metric.metricKey}
                                            pagination={false}
                                        />
                                    )}
                                </section>

                                <details className={styles.metricFallback}>
                                    <summary>Снимок аудиторских метаданных</summary>
                                    <dl className={styles.metricAuditGrid}>
                                        <div>
                                            <dt>Каталог метрик</dt>
                                            <dd><code>{data.metricCatalogVersion}</code></dd>
                                        </div>
                                        <div>
                                            <dt>Схема фильтров</dt>
                                            <dd><code>{data.filterSchemaVersion}</code></dd>
                                        </div>
                                        <div>
                                            <dt>Отпечаток фильтров</dt>
                                            <dd><code>{data.filtersFingerprint}</code></dd>
                                        </div>
                                        <div>
                                            <dt>Отпечаток конфигурации</dt>
                                            <dd><code>{data.configFingerprint}</code></dd>
                                        </div>
                                        <div>
                                            <dt>Граница ручных решений</dt>
                                            <dd>{data.reviewCutoff}</dd>
                                        </div>
                                        <div>
                                            <dt>Версия данных</dt>
                                            <dd>{data.dataWatermark}</dd>
                                        </div>
                                    </dl>
                                </details>
                            </>
                        )}
                    </section>

                    <section
                        className={`${styles.card} ${styles.trendTableCard} table-section-shell`}
                        data-table-section="true"
                        aria-labelledby="push-trends-title"
                        aria-busy={trends.isFetching}
                    >
                        <div
                            className={`${styles.sectionHeading} table-section-heading`}
                            data-table-section-heading="true"
                        >
                            <h2 id="push-trends-title">Динамика по запускам</h2>
                            <div
                                ref={setTrendPaginationTarget}
                                className="table-section-heading-pagination-target"
                            />
                        </div>
                        <p className={styles.metricTrendDescription}>
                            Точки с разными определениями и конфигурациями не соединяются
                            в одну ложную линию.
                        </p>
                        {trends.isFetching && <PushSpinner size="small" label="Загрузка тренда"/>}
                        {trends.isError && (
                            <PushFeedbackBanner intent="error">
                                <PushFeedbackBody>{errorText(trends.error)}</PushFeedbackBody>
                            </PushFeedbackBanner>
                        )}
                        {trends.data && (
                            <PushDataTable<PushTrendPoint>
                                framed
                                tableId={`push-quality-trends-${trendMetricKey}`}
                                ariaLabel="Совместимые точки динамики по завершённым запускам"
                                data={trends.data.points}
                                defaultSortState={DEFAULT_TREND_SORT_STATE}
                                defaultColumns={TREND_COLUMNS}
                                getItemId={point => `${point.runId}-${point.occurredAt}`}
                                pagination={{
                                    initialPageSize: 10,
                                    pageSizeOptions: [10, 50, 100, 200],
                                    showSummaryLabel: false,
                                    variant: 'numbered',
                                    placement: 'header',
                                }}
                                paginationClassName="table-section-heading-pagination"
                                paginationTarget={trendPaginationTarget}
                                toolbar={{
                                    left: (
                                        <FilterField
                                            label="Метрика"
                                            wide
                                            className={styles.metricTrendSelect}
                                        >
                                            <FilterSelect
                                                aria-label="Метрика тренда"
                                                value={trendMetricKey}
                                                onChange={(event) => (
                                                    setTrendMetricKey(event.target.value)
                                                )}
                                            >
                                                {KPI_TREND_KEYS.map((key) => (
                                                    <option key={key} value={key}>
                                                        {pushMetricPresentation({
                                                            metricKey: key,
                                                        }).label}
                                                    </option>
                                                ))}
                                            </FilterSelect>
                                        </FilterField>
                                    ),
                                    below: trendSegments.size > 1 ? (
                                        <PushFeedbackBanner intent="warning">
                                            <PushFeedbackBody>
                                                Найдено {trendSegments.size} несовместимых сегмента;
                                                они показаны раздельно.
                                            </PushFeedbackBody>
                                        </PushFeedbackBanner>
                                    ) : null,
                                }}
                                emptyMessage="Нет совместимых завершённых запусков за последние 30 дней"
                            />
                        )}
                    </section>

                </>
            )}

            {(view === 'all' || view === 'findings') && data && (
                <PushFindingsTable
                    runId={runId}
                    live={false}
                    sourceState={sourceState}
                    filters={filters}
                    onFiltersChange={setFilters}
                    snapshotToken={data.snapshotToken}
                    dashboardSummary={data}
                />
            )}
            {view === 'sourceRows' && data && (
                <PushSourceRowsTable
                    runId={runId}
                    live={false}
                    sourceState={sourceState}
                    expectedTotalChecks={expectedTotalChecks}
                    snapshotToken={data.snapshotToken}
                />
            )}
        </>
    );
};
