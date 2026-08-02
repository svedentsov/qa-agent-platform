import {
  Button,
  MessageBar,
  MessageBarBody,
  Spinner,
} from '@fluentui/react-components';
import {
  ArrowClockwise20Regular,
  Open20Regular,
} from '@fluentui/react-icons';
import { useQuery } from '@tanstack/react-query';
import React, {
  useCallback,
  useEffect,
  useMemo,
  useRef,
  useState,
} from 'react';
import type { ContextMenuItem } from '../../components/menu';
import type { ColumnDef } from '../../components/table';
import { FilterField, FilterSelect } from '../../components/table-toolbar';
import { useRouter } from '../../hooks/useRouter';
import {
  getPushDashboard,
  getPushMetricTrends,
} from './api';
import { PushDataTable } from './PushDataTable';
import { PushFindingsTable } from './PushFindingsTable';
import { PushSourceRowsTable } from './PushSourceRowsTable';
import {
  isPushMetricVisible,
  PUSH_METRIC_PRESENTATION_REGISTRY_VERSION,
  pushMetricPresentation,
  pushMetricPresentationCoverage,
  type PushMetricPresentationDefinition,
} from './PushMetricPresentationRegistry';
import type {
  PushMetricResult,
  PushRowFilters,
  PushTrendPoint,
} from './types';
import {
  pushErrorText,
  pushMachineValueLabel,
  pushReasonLabel,
} from './pushQualityLabels';
import { pushIdentityQuery, pushQualityKeys } from './pushQualityQueryKeys';
import styles from './PushQualityPage.module.css';

type Props = {
  projectId: string;
  runId: string;
  sourceState: string;
  view?: 'all' | 'metrics' | 'findings' | 'sourceRows';
  onOpenFindings?: () => void;
};

const EMPTY_FILTERS: PushRowFilters = {};

type MetricBucket = {
  key: string;
  value: number;
  rate: number | null;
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
  'platform',
  'provider',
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
  'platform',
  'provider',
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

const metricPopulation = (metric: PushMetricResult): string => (
  `${metric.evaluatedPopulation}/${metric.eligiblePopulation}/${
    metric.totalPopulation
  }`
);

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
    width: 'minmax(130px, 0.7fr)',
    sortable: true,
    visible: true,
    order: 3,
    render: metric => pushMachineValueLabel(metric.status),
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
    width: 'minmax(130px, 0.7fr)',
    sortable: true,
    visible: true,
    order: 1,
    render: metric => <strong>{pushMachineValueLabel(metric.status)}</strong>,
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
    width: 'minmax(260px, 1.4fr)',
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
    width: 'minmax(130px, 0.7fr)',
    sortable: false,
    visible: true,
    order: 4,
    render: point => pushMachineValueLabel(point.metric.status),
  },
];

const KpiCard: React.FC<{
  definition: PushMetricPresentationDefinition;
  metric: PushMetricResult;
}> = ({ definition, metric }) => (
  <article
    className={`${styles.metricKpi} ${
      definition.group === 'safety' ? styles.metricKpiCritical : ''
    }`}
  >
    <span>{definition.label}</span>
    <strong>{metricValue(metric)}</strong>
    <small>
      {statusText(metric)} · охват {metricPopulation(metric)}
    </small>
  </article>
);

const MetricChart: React.FC<{
  definition: PushMetricPresentationDefinition;
  metric: PushMetricResult;
  onDrilldown: (definition: PushMetricPresentationDefinition, key: string) => void;
}> = ({ definition, metric, onDrilldown }) => {
  const buckets = metricBuckets(metric);
  const maxValue = Math.max(1, ...buckets.map((bucket) => bucket.value));
  const bucketColumns = useMemo<ColumnDef<MetricBucket>[]>(() => [
    {
      key: 'key',
      label: 'Категория / интервал',
      width: 'minmax(180px, 1.2fr)',
      sortable: true,
      visible: true,
      order: 0,
    },
    {
      key: 'value',
      label: 'Значение',
      width: 'minmax(100px, 0.6fr)',
      sortable: true,
      visible: true,
      order: 1,
      align: 'right',
      render: bucket => bucket.value.toLocaleString('ru-RU'),
    },
    {
      key: 'rate',
      label: 'Доля',
      width: 'minmax(100px, 0.6fr)',
      sortable: true,
      visible: true,
      order: 2,
      align: 'right',
      render: bucket => bucket.rate == null
        ? 'Нет данных'
        : `${(bucket.rate * 100).toLocaleString('ru-RU', {
          maximumFractionDigits: 2,
        })}%`,
    },
  ], []);
  return (
    <article className={styles.metricChart}>
      <header>
        <div>
          <h3>{definition.label}</h3>
          <span>
            {statusText(metric)} · охват {metricPopulation(metric)}
          </span>
        </div>
        <code>{metric.metricKey}</code>
      </header>
      {buckets.length === 0 ? (
        <MessageBar intent={metric.status === 'N/A' ? 'warning' : 'info'}>
          <MessageBarBody>
            {pushMachineValueLabel(metric.status)}:{' '}
            {metric.reasonCode
              ? (
                <>
                  {pushReasonLabel(metric.reasonCode)}{' '}
                  <code>{metric.reasonCode}</code>
                </>
              )
              : 'данные отсутствуют'}
          </MessageBarBody>
        </MessageBar>
      ) : (
        <>
          <div
            className={styles.metricBars}
            role="img"
            aria-label={`${definition.label}: ${buckets.map((bucket) => (
              `${bucket.key} ${bucket.value}`
            )).join(', ')}`}
          >
            {buckets.map((bucket) => (
              <div className={styles.metricBarRow} key={bucket.key}>
                <span title={bucket.key}>{bucket.key}</span>
                <div aria-hidden="true">
                  <i style={{
                    width: `${Math.max(2, (bucket.value / maxValue) * 100)}%`,
                  }} />
                </div>
                <strong>{bucket.value.toLocaleString('ru-RU')}</strong>
              </div>
            ))}
          </div>
          <details className={styles.metricFallback}>
            <summary>Табличное представление</summary>
            <PushDataTable<MetricBucket>
              framed
              tableId={`push-quality-metric-buckets-${metric.metricKey}-v2`}
              ariaLabel={`${definition.label}, резервное табличное представление`}
              data={buckets}
              defaultColumns={bucketColumns}
              getItemId={bucket => bucket.key}
              pagination={false}
              onRowClick={definition.drilldownFilter
                ? bucket => onDrilldown(definition, bucket.key)
                : undefined}
              getAdditionalContextMenuItems={definition.drilldownFilter
                ? (bucket): ContextMenuItem[] => [{
                    key: 'open',
                    label: 'Показать строки',
                    icon: <Open20Regular />,
                    onClick: () => onDrilldown(definition, bucket.key),
                  }]
                : undefined}
            />
          </details>
        </>
      )}
    </article>
  );
};

export const PushMetricDashboard: React.FC<Props> = ({
  projectId,
  runId,
  sourceState,
  view = 'all',
  onOpenFindings,
}) => {
  const { pathname, search, replace } = useRouter();
  const filters = useMemo(() => filtersFromSearch(search), [search]);
  const dashboardFilters = view === 'sourceRows' ? EMPTY_FILTERS : filters;
  const [trendMetricKey, setTrendMetricKey] =
    useState<string>('batch_quality_score');
  const snapshotAnchor = useRef<{
    runId: string;
    token: string;
  } | null>(null);
  const freshMountSnapshot = useRef({
    runId,
    ready: false,
  });
  if (freshMountSnapshot.current.runId !== runId) {
    freshMountSnapshot.current = { runId, ready: false };
    snapshotAnchor.current = null;
  }
  const focusFindingsAfterDrilldown = useRef(false);
  const trendRange = useMemo(() => {
    const to = new Date();
    const from = new Date(to);
    from.setUTCDate(from.getUTCDate() - 30);
    return { from: from.toISOString(), to: to.toISOString() };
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
      const response = await getPushDashboard(
        runId,
        dashboardFilters,
        snapshotAnchor.current?.runId === runId
          ? snapshotAnchor.current.token
          : undefined,
      );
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
    ),
    queryFn: () => getPushMetricTrends(
      projectId,
      trendMetricKey,
      trendRange.from,
      trendRange.to,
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
  const drilldown = useCallback((
    definition: PushMetricPresentationDefinition,
    key: string,
  ) => {
    if (!definition.drilldownFilter) return;
    focusFindingsAfterDrilldown.current = true;
    setFilters({
      ...filters,
      [definition.drilldownFilter]:
        definition.drilldownFilter === 'outlier' ? 'true' : key,
    });
    onOpenFindings?.();
  }, [filters, onOpenFindings, setFilters]);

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
  useEffect(() => {
    if (!data || !focusFindingsAfterDrilldown.current) return;
    focusFindingsAfterDrilldown.current = false;
    document.getElementById('push-findings-title')?.focus();
  }, [data]);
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
  const exactMetricColumns = useMemo<ColumnDef<PushMetricResult>[]>(() => [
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
      width: 'minmax(150px, 0.8fr)',
      sortable: true,
      visible: true,
      order: 1,
      render: metric => statusText(metric),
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
  ], []);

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
      icon: <Open20Regular />,
      onClick: () => drilldown(definition, 'true'),
    }] : [];
  }, [drilldown]);

  return (
    <>
      {(view === 'all' || view === 'metrics') && (
        <>
      <section className={styles.card} aria-labelledby="push-metrics-title">
        <div className={styles.sectionHeading}>
          <div>
            <h2 id="push-metrics-title">Качество push-контента</h2>
            <p>
              Серверные KPI, распределения и таблицы используют один
              неизменяемый снимок; интерфейс не пересчитывает вердикт и
              доли самостоятельно.
            </p>
          </div>
          <Button
            appearance="secondary"
            icon={<ArrowClockwise20Regular />}
            disabled={dashboard.isFetching}
            onClick={() => void refreshSnapshot()}
          >
            Обновить снимок
          </Button>
        </div>

        {dashboard.isFetching && !data && <Spinner label="Загрузка метрик" />}
        {dashboard.isError && (
          <MessageBar intent="error">
            <MessageBarBody>{errorText(dashboard.error)}</MessageBarBody>
          </MessageBar>
        )}

        {data && (
          <>
            {!data.isCurrent && (
              <MessageBar intent="warning">
                <MessageBarBody>
                  Доступна новая версия решения. Этот экран остаётся
                  согласованным со снимком v{data.runDecisionVersion};
                  нажмите «Обновить снимок», чтобы получить новый срез.
                </MessageBarBody>
              </MessageBar>
            )}
            {data.systemBatchVerdict === 'BLOCK' && (
              <MessageBar intent="error" data-push-hard-gate-banner>
                <MessageBarBody>
                  Пакет заблокирован обязательным правилом. Высокая средняя
                  оценка и фильтры не отменяют блокирующий системный вердикт.
                </MessageBarBody>
              </MessageBar>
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
                Ключи в интерфейсе ({interfaceMetrics.length})
              </summary>
              <PushDataTable<PushMetricResult>
                framed
                tableId="push-quality-metric-registry"
                ariaLabel="Полный реестр продуктовых метрик текущего снимка"
                data={interfaceMetrics}
                defaultColumns={METRIC_REGISTRY_COLUMNS}
                getItemId={metric => metric.metricKey}
                pagination={{ initialPageSize: 50, pageSizeOptions: [50, 100, 200] }}
              />
            </details>
            {coverage && coverage.unknown.length > 0 && (
              <MessageBar intent="warning">
                <MessageBarBody>
                  Неизвестные ключи показаны в безопасной резервной таблице:{' '}
                  {coverage.unknown.join(', ')}.
                </MessageBarBody>
              </MessageBar>
            )}

            <section aria-labelledby="push-kpi-title">
              <h3 id="push-kpi-title">Ключевые показатели</h3>
              <div className={styles.metricKpiGrid}>
                {kpis.map((metric) => (
                  <KpiCard
                    key={metric.metricKey}
                    definition={pushMetricPresentation(metric)}
                    metric={metric}
                  />
                ))}
              </div>
            </section>

            <section aria-labelledby="push-chart-title">
              <h3 id="push-chart-title">Распределения и состав</h3>
              <div className={styles.metricChartGrid}>
                {charts.map((metric) => (
                  <MetricChart
                    key={metric.metricKey}
                    definition={pushMetricPresentation(metric)}
                    metric={metric}
                    onDrilldown={drilldown}
                  />
                ))}
              </div>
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
                <MessageBar intent="success">
                  <MessageBarBody>
                    Все {data.registeredMetricCount} измерений доступны.
                  </MessageBarBody>
                </MessageBar>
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

      <section className={styles.card} aria-labelledby="push-trends-title">
        <div className={styles.sectionHeading}>
          <div>
            <h2 id="push-trends-title">Динамика по запускам</h2>
            <p>
              Точки с разными определениями и конфигурациями не соединяются
              в одну ложную линию.
            </p>
          </div>
          <FilterField label="Метрика" wide className={styles.metricTrendSelect}>
            <FilterSelect
              aria-label="Метрика тренда"
              value={trendMetricKey}
              onChange={(event) => setTrendMetricKey(event.target.value)}
            >
              {KPI_TREND_KEYS.map((key) => (
                <option key={key} value={key}>
                  {pushMetricPresentation({ metricKey: key }).label}
                </option>
              ))}
            </FilterSelect>
          </FilterField>
        </div>
        {trends.isFetching && <Spinner size="small" label="Загрузка тренда" />}
        {trends.isError && (
          <MessageBar intent="error">
            <MessageBarBody>{errorText(trends.error)}</MessageBarBody>
          </MessageBar>
        )}
        {trendSegments.size > 1 && (
          <MessageBar intent="warning">
            <MessageBarBody>
              Найдено {trendSegments.size} несовместимых сегмента; они
              показаны раздельно.
            </MessageBarBody>
          </MessageBar>
        )}
        {trends.data && (
          <PushDataTable<PushTrendPoint>
            framed
            tableId={`push-quality-trends-${trendMetricKey}`}
            ariaLabel="Совместимые точки динамики по завершённым запускам"
            data={trends.data.points}
            defaultColumns={TREND_COLUMNS}
            getItemId={point => `${point.runId}-${point.occurredAt}`}
            pagination={{ initialPageSize: 50, pageSizeOptions: [50, 100, 200] }}
            emptyMessage="Нет совместимых завершённых запусков за последние 30 дней"
          />
        )}
      </section>

      <section className={styles.card} aria-labelledby="push-ops-link-title">
        <div className={styles.sectionHeading}>
          <div>
            <h2 id="push-ops-link-title">Операционные метрики — отдельно</h2>
            <p>
              Пропускная способность, задержки, ошибки, очередь и телеметрия
              модели и кеша не смешиваются с качеством конкретного CSV.
            </p>
          </div>
          <a
            className={styles.exportLink}
            href={`/ai-agent-testing/push-quality/operations?projectId=${
              encodeURIComponent(projectId)
            }`}
          >
            Открыть операционный дашборд
          </a>
        </div>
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
          snapshotToken={data.snapshotToken}
        />
      )}
    </>
  );
};
