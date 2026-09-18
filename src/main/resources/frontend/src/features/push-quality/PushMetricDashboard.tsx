import {
  PushButton,
  PushFeedbackActions,
  PushFeedbackBanner,
  PushFeedbackBody,
  PushSpinner,
} from './PushQualityPlatformUi';
import {
  ExternalLink,
} from 'lucide-react';
import {useQuery} from '@tanstack/react-query';
import React, {
    useCallback,
    useEffect,
    useMemo,
    useRef,
    useState,
} from 'react';
import {createPortal} from 'react-dom';
import {ApiError} from '../../api';
import {
    TableStatusBadge,
    type TableStatusTone,
} from '../../components/table';
import {useRouter} from '../../hooks/useRouter';
import { cspClassName } from '../../security/cspDynamicStyles';
import {
    getPushDashboard,
    getPushScoreExplanation,
} from './api';
import {pushEvaluatorGroupLabel} from './pushQualityEvaluatorGroups';
import {PushFindingsTable} from './PushFindingsTable';
import {PushSourceRowsTable} from './PushSourceRowsTable';
import {
    isPushMetricVisible,
    pushMetricPresentation,
    pushMetricPresentationCoverage,
    type PushMetricPresentationDefinition,
} from './PushMetricPresentationRegistry';
import type {
  PushDashboardResponse,
  PushMetricResult,
  PushRowFilters,
} from './types';
import {
  parsePushQualityTableFilterUrl,
  serializePushQualityTableFilterUrl,
  type PushQualityChecksFilterState,
  type PushQualityResultsFilterState,
  type PushQualitySourceRowsFilterState,
  type PushQualityTableFilterError,
} from './pushQualityTableFilterUrl';
import {
    pushErrorText,
    pushMachineValueLabel,
    pushReasonLabel,
} from './pushQualityLabels';
import {pushIdentityQuery, pushQualityKeys} from './pushQualityQueryKeys';
import styles from './PushQualityPage.module.css';

type Props = {
    runId: string;
    sourceState: string;
    expectedTotalChecks?: number;
    partialFailure?: boolean;
    partialFailureCount?: number;
    view?: 'all' | 'metrics' | 'findings' | 'sourceRows' | 'unified';
    onOpenFindings?: (target: string) => void;
    onSnapshotContextChange?: (
        context: PushMetricSnapshotContext | null,
    ) => void;
    sourceRowsSectionId?: string;
    evaluatorResultsSectionId?: string;
    allEvaluatorResultsSectionId?: string;
    overviewSectionId?: string;
    summaryChartsTarget?: HTMLElement | null;
    sourceRowFilters?: PushQualitySourceRowsFilterState;
    onSourceRowFiltersChange?: (next: PushQualitySourceRowsFilterState) => void;
    checksFilterState?: PushQualityChecksFilterState;
    onChecksFilterStateChange?: (next: PushQualityChecksFilterState) => void;
    resultsFilterState?: PushQualityResultsFilterState;
    onResultsFilterStateChange?: (next: PushQualityResultsFilterState) => void;
    sourceFilterErrors?: readonly PushQualityTableFilterError[];
    checksFilterErrors?: readonly PushQualityTableFilterError[];
    resultsFilterErrors?: readonly PushQualityTableFilterError[];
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
    'evaluatorCode',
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
    'evaluatorCode',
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
    detailsLabel: 'Состояние' | 'Причины';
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
    partialFailure = false,
    partialFailureCount = 0,
): FileQualitySummary => {
    const verdict = data.effectiveBatchVerdict ?? data.systemBatchVerdict;
    const hasTechnicalPartial = partialFailure || partialFailureCount > 0;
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

    if (hasTechnicalPartial && verdict !== 'BLOCK') {
        const countText = partialFailureCount > 0
            ? `Строк с неполным результатом: ${partialFailureCount.toLocaleString('ru-RU')}`
            : 'Есть проверки с неполным результатом';
        return {
            intent: 'warning',
            title: 'Аудит завершён частично: результат качества нельзя считать полным.',
            details: [
                countText,
                'Доступные показатели относятся к завершённой части проверок',
            ],
            detailsLabel: 'Состояние',
            reviewRows,
        };
    }

    if (verdict === 'BLOCK') {
        return {
            intent: 'error',
            title: hasTechnicalPartial
                ? 'Файл заблокирован правилом; часть проверок завершилась неполно.'
                : 'Система считает файл непригодным без исправлений.',
            details: hasTechnicalPartial
                ? [
                    `Строк с неполным результатом: ${partialFailureCount.toLocaleString('ru-RU')}`,
                    ...details,
                ]
                : details,
            detailsLabel: hasTechnicalPartial ? 'Состояние' : 'Причины',
            reviewRows,
        };
    }
    if (verdict === 'REVIEW' || verdict === 'WARN') {
        return {
            intent: 'warning',
            title: 'Система видит низкое качество файла — нужна доработка.',
            details,
            detailsLabel: 'Причины',
            reviewRows,
        };
    }
    if (verdict === 'PASS') {
        return {
            intent: 'success',
            title: 'Система считает качество файла приемлемым.',
            details,
            detailsLabel: 'Причины',
            reviewRows,
        };
    }
    return {
        intent: 'warning',
        title: 'Система не смогла определить итоговое качество файла.',
        details,
        detailsLabel: 'Причины',
        reviewRows,
    };
};

const bucketLabel = (bucket: Record<string, unknown>): string => {
    if (typeof bucket.key === 'string') return bucket.key;
    const lower = bucket.lower == null ? '−∞' : String(bucket.lower);
    const upper = bucket.upper == null ? '+∞' : String(bucket.upper);
    return `${lower}…${upper}`;
};

const metricBuckets = (metric: PushMetricResult): MetricBucket[] => {
    if (!Array.isArray(metric.buckets)) return [];
    const buckets = metric.buckets
        .filter((bucket): bucket is Record<string, unknown> => (
            typeof bucket === 'object' && bucket !== null
        ))
        .map((bucket) => ({
            key: bucketLabel(bucket),
            value: asNumber(bucket.count) ?? asNumber(bucket.value) ?? 0,
            rate: asNumber(bucket.rate),
        }));
    return metric.metricKey === 'soft_score_histogram'
        ? buckets.reverse()
        : buckets;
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

const MetricDistributionCharts: React.FC<{
    rows: MetricDistributionRow[];
    groupLabels: ReadonlyMap<string, string>;
    onDrilldown: (
        definition: PushMetricPresentationDefinition,
        key: string,
    ) => void;
}> = ({rows, groupLabels, onDrilldown}) => (
    <div className={styles.metricRailCharts}>
        {rows.length === 0 && (
            <p className={styles.metricRailChartsEmpty}>
                Для текущего среза распределения отсутствуют.
            </p>
        )}
        {rows.map((row) => {
            const maxValue = Math.max(1, ...row.buckets.map(bucket => bucket.value));
            return (
                <section
                    key={row.id}
                    className={styles.metricRailChart}
                    aria-label={`${row.definition.label}: распределение`}
                >
                    <h4>{row.definition.label}</h4>
                    {row.metric.status === 'PARTIAL' && <p>Частично</p>}
                    {row.buckets.length === 0 ? (
                        <span className={styles.metricRailChartsEmpty}>
                            {row.metric.reasonCode
                                ? `${pushReasonLabel(row.metric.reasonCode)} · ${row.metric.reasonCode}`
                                : 'Нет данных'}
                        </span>
                    ) : (
                        <ul className={styles.metricRailChartBars}>
                            {row.buckets.map((bucket) => {
                                const label = row.id === 'row_verdict_distribution'
                                    ? pushMachineValueLabel(bucket.key)
                                    : row.id === 'quality_dimension_summary'
                                        ? groupLabels.get(bucket.key.toUpperCase())
                                            ?? pushEvaluatorGroupLabel(bucket.key.toUpperCase())
                                        : bucket.key;
                                const rate = bucketRateText(bucket);
                                const width = bucket.rate == null
                                    ? bucket.value / maxValue * 100
                                    : bucket.rate * 100;
                                const bar = (
                                    <>
                                        <span className={styles.metricRailChartLabels}>
                                            <span title={label}>{label}</span>
                                            <strong>
                                                {bucketValueText(bucket)}
                                                {rate && <small> · {rate}</small>}
                                            </strong>
                                        </span>
                                        <span className={styles.metricRailChartTrack} aria-hidden="true">
                                            <span className={cspClassName({
                                                width: `${Math.min(100, Math.max(0, width))}%`,
                                            }, styles.metricRailChartFill)}/>
                                        </span>
                                    </>
                                );
                                return (
                                    <li key={bucket.key}>
                                        {row.definition.drilldownFilter ? (
                                            <button
                                                type="button"
                                                className={styles.metricRailChartAction}
                                                aria-label={`Показать строки: ${label}, ${bucketValueText(bucket)}${rate ? `, ${rate}` : ''}`}
                                                onClick={() => onDrilldown(row.definition, bucket.key)}
                                            >
                                                {bar}
                                            </button>
                                        ) : (
                                            <div className={styles.metricRailChartValue}>
                                                {bar}
                                            </div>
                                        )}
                                    </li>
                                );
                            })}
                        </ul>
                    )}
                </section>
            );
        })}
    </div>
);

export const PushMetricDashboard: React.FC<Props> = ({
                                                         runId,
                                                         sourceState,
                                                         expectedTotalChecks,
                                                         partialFailure,
                                                         partialFailureCount,
                                                         view = 'all',
                                                         onOpenFindings,
                                                         onSnapshotContextChange,
                                                         sourceRowsSectionId,
                                                         evaluatorResultsSectionId,
                                                          allEvaluatorResultsSectionId,
                                                          overviewSectionId,
                                                          summaryChartsTarget,
                                                         sourceRowFilters: controlledSourceRowFilters,
                                                         onSourceRowFiltersChange,
                                                         checksFilterState: controlledChecksFilterState,
                                                         onChecksFilterStateChange,
                                                         resultsFilterState: controlledResultsFilterState,
                                                         onResultsFilterStateChange,
                                                         sourceFilterErrors: controlledSourceFilterErrors,
                                                         checksFilterErrors: controlledChecksFilterErrors,
                                                         resultsFilterErrors: controlledResultsFilterErrors,
                                                     }) => {
    const {pathname, search, replace} = useRouter();
    const filters = useMemo(() => filtersFromSearch(search), [search]);
    const routeTableFilters = useMemo(
        () => parsePushQualityTableFilterUrl(search),
        [search],
    );
    const sourceRowFilters = controlledSourceRowFilters
        ?? routeTableFilters.state.sourceRows;
    const checksFilterState = controlledChecksFilterState
        ?? routeTableFilters.state.checks;
    const resultsFilterState = controlledResultsFilterState
        ?? routeTableFilters.state.results;
    const sourceFilterErrors = controlledSourceFilterErrors
        ?? routeTableFilters.errors.filter(error => error.scope === 'sourceRows');
    const checksFilterErrors = controlledChecksFilterErrors
        ?? routeTableFilters.errors.filter(error => error.scope === 'checks');
    const resultsFilterErrors = controlledResultsFilterErrors
        ?? routeTableFilters.errors.filter(error => error.scope === 'results');
    const updateSourceRowFilters = useCallback((next: PushQualitySourceRowsFilterState) => {
        if (onSourceRowFiltersChange) {
            onSourceRowFiltersChange(next);
            return;
        }
        replace(serializePushQualityTableFilterUrl(
            `${pathname}${search}${window.location.hash}`,
            'sourceRows',
            next,
        ));
    }, [onSourceRowFiltersChange, pathname, replace, search]);
    const updateChecksFilters = useCallback((next: PushQualityChecksFilterState) => {
        if (onChecksFilterStateChange) {
            onChecksFilterStateChange(next);
            return;
        }
        replace(serializePushQualityTableFilterUrl(
            `${pathname}${search}${window.location.hash}`,
            'checks',
            next,
        ));
    }, [onChecksFilterStateChange, pathname, replace, search]);
    const updateResultsFilters = useCallback((next: PushQualityResultsFilterState) => {
        if (onResultsFilterStateChange) {
            onResultsFilterStateChange(next);
            return;
        }
        replace(serializePushQualityTableFilterUrl(
            `${pathname}${search}${window.location.hash}`,
            'results',
            next,
        ));
    }, [onResultsFilterStateChange, pathname, replace, search]);
    const dashboardFilters = useMemo<PushRowFilters>(() => {
        if (view === 'sourceRows') return EMPTY_FILTERS;
        return Object.fromEntries(
            Object.entries(filters).filter(([key]) => key !== 'evaluatorCode'),
        ) as PushRowFilters;
    }, [filters, view]);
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
    const scoreExplanation = useQuery({
        queryKey: pushQualityKeys.scoreExplanation(runId),
        queryFn: () => getPushScoreExplanation(runId),
        ...pushIdentityQuery,
        enabled: Boolean(summaryChartsTarget) && (view === 'all' || view === 'unified'),
    });
    const groupLabels = useMemo(() => new Map(
        (scoreExplanation.data?.numericScore?.groups ?? []).map((group) => [
            group.groupId.toUpperCase(),
            group.label,
        ]),
    ), [scoreExplanation.data]);
    const setFilters = useCallback((next: PushRowFilters) => {
        replace(`${pathname}${filtersToSearch(search, next)}`);
    }, [pathname, replace, search]);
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
    const data = freshMountSnapshot.current.ready && dashboard.isFetchedAfterMount
        ? dashboard.data
        : undefined;
    // Keep the unified tables mounted while a changed filter resolves its
    // snapshot. Unmounting here would discard an open filter popover after
    // every selection. Rows remain disabled until the new token arrives.
    const unifiedTablesMounted = useRef({runId, ready: false});
    if (unifiedTablesMounted.current.runId !== runId) {
        unifiedTablesMounted.current = {runId, ready: false};
    }
    if (data) {
        unifiedTablesMounted.current.ready = true;
    }
    const qualitySummary = data
        ? fileQualitySummary(data, partialFailure, partialFailureCount)
        : null;
    const hasHardGate = data?.systemBatchVerdict === 'BLOCK';
    const qualitySummaryContent = qualitySummary && (
        <>
            <strong>{qualitySummary.title}</strong>
            {qualitySummary.details.length > 0 && (
                <> {qualitySummary.detailsLabel}: {qualitySummary.details.join('; ')}.</>
            )}
        </>
    );
    const qualitySummaryAction = qualitySummary?.reviewRows != null
        && qualitySummary.reviewRows > 0 && (
        <PushFeedbackActions>
            <PushButton
                className={styles.fileQualitySummaryAction}
                appearance="primary"
                icon={<ExternalLink/>}
                onClick={() => openFilteredRows('effectiveVerdict', 'REVIEW')}
            >
                {reviewRowsActionLabel(qualitySummary.reviewRows)}
            </PushButton>
        </PushFeedbackActions>
    );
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
    const charts = presentable.filter(
        (metric) => pushMetricPresentation(metric).presentation === 'CHART',
    );
    const distributionRows = useMemo<MetricDistributionRow[]>(() => (
        charts.map((metric) => ({
            id: metric.metricKey,
            metric,
            definition: pushMetricPresentation(metric),
            buckets: metricBuckets(metric),
        }))
    ), [charts]);
    return (
        <>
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
                                <p className={styles.metricDashboardDescription}>
                                    Показатели рассчитаны сервером для одного зафиксированного
                                    снимка; интерфейс показывает их без пересчёта.
                                </p>
                            </div>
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
                                            перезагрузите страницу, чтобы получить новый срез.
                                        </PushFeedbackBody>
                                    </PushFeedbackBanner>
                                )}
                                {(hasHardGate || qualitySummary?.intent === 'error') && (
                                    <PushFeedbackBanner
                                        className={styles.fileQualitySummary}
                                        intent="error"
                                        layout="multiline"
                                        data-push-hard-gate-banner={hasHardGate || undefined}
                                        data-push-file-quality-summary={qualitySummary?.intent === 'error' || undefined}
                                    >
                                        <PushFeedbackBody>
                                            {hasHardGate && (
                                                <div>
                                                    Пакет заблокирован обязательным правилом. Высокая средняя
                                                    оценка и фильтры не отменяют блокирующий системный вердикт.
                                                </div>
                                            )}
                                            {qualitySummary?.intent === 'error' && (
                                                <div>{qualitySummaryContent}</div>
                                            )}
                                        </PushFeedbackBody>
                                        {qualitySummary?.intent === 'error' && qualitySummaryAction}
                                    </PushFeedbackBanner>
                                )}
                                {qualitySummary && qualitySummary.intent !== 'error' && (
                                    <PushFeedbackBanner
                                        className={styles.fileQualitySummary}
                                        intent={qualitySummary.intent}
                                        layout="multiline"
                                        data-push-file-quality-summary
                                    >
                                        <PushFeedbackBody>
                                            {qualitySummaryContent}
                                        </PushFeedbackBody>
                                        {qualitySummaryAction}
                                    </PushFeedbackBanner>
                                )}
                                {coverage && coverage.unknown.length > 0 && (
                                    <PushFeedbackBanner intent="warning">
                                        <PushFeedbackBody>
                                            Неизвестные ключи показаны в безопасной резервной таблице:{' '}
                                            {coverage.unknown.join(', ')}.
                                        </PushFeedbackBody>
                                    </PushFeedbackBanner>
                                )}
                            </>
                        )}
                    </section>

                </>
            )}

            {view === 'unified' && unifiedTablesMounted.current.ready && (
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
                        snapshotToken={data?.snapshotToken}
                        snapshotReady={Boolean(data)}
                        snapshotError={dashboard.isError}
                        filters={sourceRowFilters}
                        onFiltersChange={updateSourceRowFilters}
                        checksFilterState={checksFilterState}
                        onChecksFilterStateChange={updateChecksFilters}
                        resultsFilterState={resultsFilterState}
                        onResultsFilterStateChange={updateResultsFilters}
                        sourceFilterErrors={sourceFilterErrors}
                        checksFilterErrors={checksFilterErrors}
                        resultsFilterErrors={resultsFilterErrors}
                        evaluatorResultsSectionId={evaluatorResultsSectionId}
                        allEvaluatorResultsSectionId={allEvaluatorResultsSectionId}
                    />
                </section>
            )}

            {summaryChartsTarget && (view === 'unified' || view === 'all') && createPortal(
                dashboard.isFetching && !data ? (
                    <PushSpinner size="small" label="Загрузка распределений"/>
                ) : data ? (
                    <MetricDistributionCharts
                        rows={distributionRows}
                        groupLabels={groupLabels}
                        onDrilldown={drilldown}
                    />
                ) : dashboard.isError ? (
                    <PushFeedbackBanner intent="error">
                        <PushFeedbackBody>{errorText(dashboard.error)}</PushFeedbackBody>
                    </PushFeedbackBanner>
                ) : null,
                summaryChartsTarget,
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
                    filters={sourceRowFilters}
                    onFiltersChange={updateSourceRowFilters}
                    checksFilterState={checksFilterState}
                    onChecksFilterStateChange={updateChecksFilters}
                    resultsFilterState={resultsFilterState}
                    onResultsFilterStateChange={updateResultsFilters}
                    sourceFilterErrors={sourceFilterErrors}
                    checksFilterErrors={checksFilterErrors}
                    resultsFilterErrors={resultsFilterErrors}
                />
            )}
        </>
    );
};
