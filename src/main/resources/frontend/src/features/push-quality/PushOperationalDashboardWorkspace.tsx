import {
  PushButton,
  PushFeedbackBanner,
  PushFeedbackBody,
  PushSpinner,
} from './PushQualityPlatformUi';
import {
  ArrowRight,
  CircleCheck,
  CircleX,
  ExternalLink,
  RefreshCw,
  TrendingDown,
  TrendingUp,
  TriangleAlert,
} from 'lucide-react';
import { useQuery } from '@tanstack/react-query';
import React, {
  useCallback,
  useEffect,
  useMemo,
  useState,
} from 'react';
import {
  TABLE_STATUS_COLUMN_PRESET,
  TableStatusBadge,
  type TableStatusTone,
  type ColumnDef,
} from '../../components/table';
import {
  formatCompactTableNumber,
  formatCompactTableUsd,
} from '../../utils/formatters';
import {
  FilterField,
  FilterSelect,
} from '../../components/table-toolbar';
import { useRouter } from '../../hooks/useRouter';
import { agentOpsGovernanceMetricRiskDashboardApi } from '../agentops/governance/api/agentOpsGovernanceMetricRiskDashboardApi';
import { useTestCasesStore } from '../tms/useTestCasesStore';
import {
  getPushOperationalDashboard,
  listPushEvaluationProjects,
} from './api';
import { PushDataTable } from './PushDataTable';
import { PushAgentOpsInsightCharts } from './PushAgentOpsInsightCharts';
import type {
  PushOperationalDashboardResponse,
  PushOperationalGroup,
  PushOperationalObservation,
} from './types';
import {
  buildPushOperationalSummary,
  formatOperationalDate,
  formatOperationalDateTime,
  operationalObservationCount,
  russianCount,
  summarizePushOperationalTrend,
  type PushOperationalSummaryModel,
} from './pushOperationalPresentation';
import {
  PUSH_STALE_DATA_MESSAGE,
  pushErrorText,
  pushMachineValueLabel,
  pushOperationalGroupLabel,
  pushOperationalMetricLabel,
  pushReasonLabel,
  pushUnitLabel,
} from './pushQualityLabels';
import {
  pushIdentityQuery,
  pushQualityKeys,
  resolvePushQualityProjectId,
} from './pushQualityQueryKeys';
import { PushQualitySectionShell } from './PushQualitySectionShell';
import { getPreparedPushQualityWindowTo } from './pushQualityRoutePreparation';
import styles from './PushQualityPage.module.css';

const WINDOWS = [7, 30, 90] as const;
type WindowDays = (typeof WINDOWS)[number];

const windowDaysFromSearch = (search: string): WindowDays => {
  const requested = Number(new URLSearchParams(search).get('windowDays'));
  return WINDOWS.find((value) => value === requested) ?? 30;
};

const errorText = (error: unknown): string => pushErrorText(
  error,
  'Не удалось загрузить операционную сводку',
);

const displayStatus = (status: string): string => (
  pushMachineValueLabel(status)
);

const operationalStatusTone = (
  status: PushOperationalObservation['status'],
): TableStatusTone => ({
  AVAILABLE: 'success',
  PARTIAL: 'warning',
  NOT_AVAILABLE: 'neutral',
  EMPTY: 'neutral',
} satisfies Record<PushOperationalObservation['status'], TableStatusTone>)[status];

const isTokenUnit = (unit: string): boolean => unit === 'tokens';

const isUsdUnit = (unit: string): boolean => unit.toUpperCase() === 'USD';

const isCompactCostUnit = (unit: string): boolean => (
  unit.includes('cost') || unit.includes('currency')
);

const exactObservationValue = (
  observation: PushOperationalObservation,
): string | undefined => {
  if (observation.status !== 'AVAILABLE'
      || observation.value == null
      || !Number.isFinite(observation.value)) {
    return undefined;
  }
  if (isUsdUnit(observation.unit)) {
    return `Значение: ${formatCompactTableUsd(observation.value)}`;
  }
  if (isTokenUnit(observation.unit) || isCompactCostUnit(observation.unit)) {
    return `Значение: ${formatCompactTableNumber(observation.value)}`;
  }
  return undefined;
};

const displayValue = (observation: PushOperationalObservation): string => {
  if (observation.status !== 'AVAILABLE'
      || observation.value == null
      || !Number.isFinite(observation.value)) {
    return 'Нет данных';
  }
  if (observation.unit === 'ratio') {
    return `${(observation.value * 100).toLocaleString('ru-RU', {
      maximumFractionDigits: 2,
    })}%`;
  }
  if (isUsdUnit(observation.unit)) {
    return formatCompactTableUsd(observation.value);
  }
  if (isTokenUnit(observation.unit) || isCompactCostUnit(observation.unit)) {
    return formatCompactTableNumber(observation.value);
  }
  return observation.value.toLocaleString('ru-RU', {
    maximumFractionDigits: 3,
  });
};

const displayDelta = (
  observation: PushOperationalObservation,
  delta: number,
): string => {
  if (observation.unit === 'ratio') {
    const value = delta * 100;
    const sign = value > 0 ? '+' : '';
    return `${sign}${value.toLocaleString('ru-RU', {
      maximumFractionDigits: 2,
    })} п. п.`;
  }
  if (isUsdUnit(observation.unit)) {
    const formatted = formatCompactTableUsd(delta);
    return delta > 0 ? `+${formatted}` : formatted;
  }
  if (isTokenUnit(observation.unit) || isCompactCostUnit(observation.unit)) {
    const formatted = formatCompactTableNumber(delta);
    return delta > 0 ? `+${formatted}` : formatted;
  }
  const sign = delta > 0 ? '+' : '';
  return `${sign}${delta.toLocaleString('ru-RU', {
    maximumFractionDigits: 3,
  })}`;
};

const grouped = (
  observations: PushOperationalObservation[],
  kind: PushOperationalObservation['kind'],
): Map<string, PushOperationalObservation[]> => {
  const result = new Map<string, PushOperationalObservation[]>();
  observations
    .filter((observation) => observation.kind === kind)
    .forEach((observation) => {
      const values = result.get(observation.metricKey) ?? [];
      values.push(observation);
      result.set(observation.metricKey, values);
    });
  return result;
};

const OBSERVATION_COLUMNS: ColumnDef<PushOperationalObservation>[] = [
  {
    key: 'metricLabel',
    label: 'Метрика',
    width: 'minmax(240px, 1.3fr)',
    sortable: true,
    visible: true,
    order: 0,
    render: observation => pushOperationalMetricLabel(
      observation.metricKey,
      observation.label,
    ),
  },
  {
    key: 'metricKey',
    label: 'Код метрики',
    width: 'minmax(220px, 1fr)',
    sortable: true,
    visible: false,
    order: 1,
    render: observation => (
      <code className={styles.tableCellLine} title={observation.metricKey}>
        {observation.metricKey}
      </code>
    ),
  },
  {
    key: 'slice',
    label: 'Срез',
    width: 'minmax(150px, 0.8fr)',
    sortable: false,
    visible: true,
    order: 2,
    render: observation => observation.category
      ? pushMachineValueLabel(observation.category)
      : (observation.bucketStart
        ? formatOperationalDate(observation.bucketStart)
        : '—'),
  },
  {
    key: 'sliceCode',
    label: 'Код среза',
    width: 'minmax(180px, 0.9fr)',
    sortable: false,
    visible: false,
    order: 3,
    render: observation => observation.category
      ?? observation.bucketStart
      ?? '—',
  },
  {
    key: 'value',
    label: 'Значение',
    width: 'minmax(120px, 0.6fr)',
    sortable: true,
    visible: true,
    order: 4,
    align: 'right',
    render: observation => (
      <span title={exactObservationValue(observation)}>
        {displayValue(observation)}
      </span>
    ),
  },
  {
    key: 'unit',
    label: 'Единица',
    width: 'minmax(130px, 0.7fr)',
    sortable: true,
    visible: true,
    order: 5,
    render: observation => pushUnitLabel(observation.unit),
  },
  {
    key: 'status',
    label: 'Статус',
    ...TABLE_STATUS_COLUMN_PRESET,
    sortable: true,
    visible: true,
    order: 6,
    render: observation => {
      const label = displayStatus(observation.status);
      return (
        <TableStatusBadge
          tone={operationalStatusTone(observation.status)}
          data-status={observation.status}
          title={label}
        >
          {label}
        </TableStatusBadge>
      );
    },
  },
  {
    key: 'reason',
    label: 'Причина',
    width: 'minmax(220px, 1.2fr)',
    sortable: false,
    visible: true,
    order: 7,
    render: observation => observation.reasonCode
      ? pushReasonLabel(observation.reasonCode)
      : '—',
  },
  {
    key: 'reasonCode',
    label: 'Код причины',
    width: 'minmax(220px, 1fr)',
    sortable: true,
    visible: false,
    order: 8,
    render: observation => observation.reasonCode
      ? <code>{observation.reasonCode}</code>
      : '—',
  },
];

const ObservationTable: React.FC<{
  caption: string;
  observations: PushOperationalObservation[];
  tableId: string;
}> = ({ caption, observations, tableId }) => (
  <PushDataTable<PushOperationalObservation>
    tableId={`${tableId}-v2`}
    ariaLabel={caption}
    data={observations}
    defaultColumns={OBSERVATION_COLUMNS}
    getItemId={observation => [
      observation.metricKey,
      observation.category ?? '',
      observation.bucketStart ?? '',
      observation.kind,
    ].join(':')}
    pagination={false}
  />
);

const SummaryStatusIcon = ({
  tone,
}: {
  tone: PushOperationalSummaryModel['tone'];
}) => {
  if (tone === 'ready') return <CircleCheck />;
  if (tone === 'attention') return <CircleX />;
  return <TriangleAlert />;
};

const OperationalSummary: React.FC<{
  dashboard: PushOperationalDashboardResponse;
  model: PushOperationalSummaryModel;
  showAllExceptions: boolean;
  onShowAllExceptions: () => void;
  onNavigateToGroup: (groupKey: string) => void;
}> = ({
  dashboard,
  model,
  showAllExceptions,
  onShowAllExceptions,
  onNavigateToGroup,
}) => {
  const visibleExceptions = showAllExceptions
    ? model.exceptions
    : model.exceptions.slice(0, 5);
  const hiddenExceptionCount = model.exceptions.length - visibleExceptions.length;

  return (
    <section
      className={styles.operationalOverview}
      data-tone={model.tone}
      aria-labelledby="push-operational-overview-title"
    >
      <div className={styles.operationalVerdict}>
        <span className={styles.operationalVerdictIcon} aria-hidden="true">
          <SummaryStatusIcon tone={model.tone} />
        </span>
        <div>
          <h2 id="push-operational-overview-title">{model.title}</h2>
          <p>{model.description}</p>
        </div>
      </div>

      <dl className={styles.operationalFacts}>
        <div>
          <dt>Группы метрик</dt>
          <dd>{dashboard.presentedGroupCount} из {dashboard.registeredGroupCount}</dd>
        </div>
        <div>
          <dt>С неполными данными</dt>
          <dd>{model.partialGroupCount}</dd>
        </div>
        <div>
          <dt>Недоступные группы</dt>
          <dd>{model.unavailableGroupCount}</dd>
        </div>
        <div>
          <dt>Без наблюдений</dt>
          <dd>{model.emptyGroupCount}</dd>
        </div>
        <div className={styles.operationalFreshness}>
          <dt>Актуально на</dt>
          <dd>
            <time dateTime={dashboard.asOf}>
              {formatOperationalDateTime(dashboard.asOf)}
            </time>
          </dd>
        </div>
      </dl>

      {visibleExceptions.length > 0 && (
        <div className={styles.exceptionQueue}>
          <div className={styles.exceptionQueueHeading}>
            <h3>Требуют внимания</h3>
            <span>{russianCount(model.exceptions.length, [
              'группа',
              'группы',
              'групп',
            ])}</span>
          </div>
          <ul>
            {visibleExceptions.map(exception => (
              <li key={exception.groupKey} data-status={exception.status}>
                <PushButton
                  type="button"
                  appearance="transparent"
                  icon={<ArrowRight aria-hidden="true" />}
                  iconPosition="after"
                  onClick={() => onNavigateToGroup(exception.groupKey)}
                >
                  <span className={styles.exceptionQueueContent}>
                    <strong>{exception.groupLabel}</strong>
                    <small>{exception.reason}</small>
                  </span>
                </PushButton>
              </li>
            ))}
          </ul>
          {hiddenExceptionCount > 0 && (
            <PushButton appearance="subtle" onClick={onShowAllExceptions}>
              Показать ещё {russianCount(hiddenExceptionCount, [
                'группу',
                'группы',
                'групп',
              ])}
            </PushButton>
          )}
        </div>
      )}
    </section>
  );
};

const TrendSummary: React.FC<{
  metricKey: string;
  observations: PushOperationalObservation[];
}> = ({ metricKey, observations }) => {
  const trend = summarizePushOperationalTrend(observations);
  if (!trend) return null;
  const metricLabel = pushOperationalMetricLabel(
    metricKey,
    observations[0]?.label,
  );
  const TrendIcon = trend.direction === 'down'
    ? TrendingDown
    : TrendingUp;
  const directionLabel = trend.direction === 'up'
    ? 'рост'
    : trend.direction === 'down'
      ? 'снижение'
      : 'без изменений';
  const firstDate = formatOperationalDate(trend.first.bucketStart);
  const lastDate = formatOperationalDate(trend.last.bucketStart);
  const changeLabel = trend.direction === 'flat'
    ? directionLabel
    : `${directionLabel}: ${displayDelta(trend.last, trend.delta)}`;

  return (
    <div className={styles.operationalTrend}>
      <span className={styles.operationalTrendIcon} aria-hidden="true">
        <TrendIcon />
      </span>
      <div>
        <strong>{metricLabel}</strong>
        <span title={[
          exactObservationValue(trend.first),
          exactObservationValue(trend.last),
        ].filter(Boolean).join(' → ') || undefined}>
          {displayValue(trend.first)} → {displayValue(trend.last)}
          {' · '}
          {changeLabel}
        </span>
      </div>
      <small>
        {firstDate === lastDate ? (
          <time dateTime={trend.last.bucketStart ?? undefined}>{lastDate}</time>
        ) : (
          <>
            <time dateTime={trend.first.bucketStart ?? undefined}>{firstDate}</time>
            {' — '}
            <time dateTime={trend.last.bucketStart ?? undefined}>{lastDate}</time>
          </>
        )}
      </small>
    </div>
  );
};

const TechnicalDetails: React.FC<{
  dashboard: PushOperationalDashboardResponse;
}> = ({ dashboard }) => (
  <details className={styles.operationalTechnicalDetails}>
    <summary>Версии и период сводки</summary>
    <dl>
      <div><dt>Каталог</dt><dd><code>{dashboard.operationalCatalogVersion}</code></dd></div>
      <div><dt>Версия сводки</dt><dd><code>{dashboard.rollupVersion}</code></dd></div>
      <div><dt>Модель чтения</dt><dd><code>{dashboard.readModelVersion}</code></dd></div>
      <div><dt>Схема</dt><dd><code>{dashboard.schemaVersion}</code></dd></div>
      <div>
        <dt>Период</dt>
        <dd>
          <time dateTime={dashboard.from}>
            {formatOperationalDateTime(dashboard.from)}
          </time>
          {' — '}
          <time dateTime={dashboard.to}>
            {formatOperationalDateTime(dashboard.to)}
          </time>
        </dd>
      </div>
      <div>
        <dt>Сформировано</dt>
        <dd><time dateTime={dashboard.generatedAt}>{
          formatOperationalDateTime(dashboard.generatedAt)
        }</time></dd>
      </div>
    </dl>
  </details>
);

const OperationalGroupCard: React.FC<{
  group: PushOperationalGroup;
}> = ({ group }) => {
  const kpis = group.observations.filter(
    (observation) => observation.kind === 'KPI',
  );
  const percentiles = grouped(group.observations, 'PERCENTILE');
  const categories = grouped(group.observations, 'CATEGORY');
  const series = grouped(group.observations, 'TIME_SERIES');
  const unavailable = group.observations.filter(
    (observation) => observation.status !== 'AVAILABLE',
  );
  const detailGroupCount = percentiles.size + categories.size + series.size;
  const detailLabels = [
    series.size > 0
      ? russianCount(series.size, ['тренд', 'тренда', 'трендов'])
      : null,
    percentiles.size > 0
      ? russianCount(percentiles.size, ['набор процентилей', 'набора процентилей', 'наборов процентилей'])
      : null,
    categories.size > 0
      ? russianCount(categories.size, ['разбивка', 'разбивки', 'разбивок'])
      : null,
  ].filter(Boolean).join(' · ');
  const reasonCodes = [...new Set(group.observations
    .map(observation => observation.reasonCode)
    .filter((reasonCode): reasonCode is string => Boolean(reasonCode))
  )];

  return (
    <section
      className={`${styles.card} ${styles.operationalGroup}`}
      aria-labelledby={`push-ops-${group.groupKey}`}
      data-operational-status={group.status}
    >
      <div className={styles.sectionHeading}>
        <h2 id={`push-ops-${group.groupKey}`} tabIndex={-1}>
          {pushOperationalGroupLabel(group.groupKey, group.label)}
        </h2>
        <span className={styles.operationalStatus} data-status={group.status}>
          {displayStatus(group.status)}
        </span>
      </div>

      {kpis.length > 0 && (
        <dl className={styles.metricKpiGrid}>
          {kpis.map((observation) => (
            <div
              className={styles.metricKpi}
              key={observation.metricKey}
            >
              <dt>
                {pushOperationalMetricLabel(
                  observation.metricKey,
                  observation.label,
                )}
              </dt>
              <dd>
                <strong title={exactObservationValue(observation)}>
                  {displayValue(observation)}
                </strong>
              </dd>
              <dd className={styles.metricKpiUnit}>
                {pushUnitLabel(observation.unit, observation.value)}
                {observation.status !== 'AVAILABLE'
                  ? ` · ${displayStatus(observation.status)}`
                  : ''}
              </dd>
              {observation.reasonCode && (
                <dd className={styles.metricKpiReason}>
                  {pushReasonLabel(observation.reasonCode)}
                </dd>
              )}
            </div>
          ))}
        </dl>
      )}

      {series.size > 0 && (
        <div className={styles.operationalTrendList} aria-label="Динамика метрик">
          {[...series.entries()].map(([key, observations]) => (
            <TrendSummary
              key={key}
              metricKey={key}
              observations={observations}
            />
          ))}
        </div>
      )}

      {detailGroupCount > 0 && (
        <details className={styles.metricDetails}>
          <summary>{detailLabels || `Подробные данные · ${detailGroupCount}`}</summary>
          <div className={styles.metricDetailsBody}>
            {[...percentiles.entries()].map(([key, observations]) => (
              <ObservationTable
                key={key}
                tableId={`push-quality-ops-${group.groupKey}-percentile-${key}`}
                caption={`${
                  pushOperationalGroupLabel(group.groupKey, group.label)
                }: процентили ${key}`}
                observations={observations}
              />
            ))}
            {[...categories.entries()].map(([key, observations]) => (
              <ObservationTable
                key={key}
                tableId={`push-quality-ops-${group.groupKey}-category-${key}`}
                caption={`${
                  pushOperationalGroupLabel(group.groupKey, group.label)
                }: категории ${key}`}
                observations={observations}
              />
            ))}
            {[...series.entries()].map(([key, observations]) => (
              <div className={styles.metricDetailBlock} key={key}>
                <strong>
                  {pushOperationalMetricLabel(
                    key,
                    observations[0]?.label,
                  )}
                </strong>
                <ObservationTable
                  tableId={`push-quality-ops-${group.groupKey}-series-${key}`}
                  caption={`${
                    pushOperationalGroupLabel(group.groupKey, group.label)
                  }: временной ряд ${key}`}
                  observations={observations}
                />
              </div>
            ))}
          </div>
        </details>
      )}

      {unavailable.length > 0 && (
        <PushFeedbackBanner intent="warning" className={styles.operationalMessage}>
          <PushFeedbackBody>
            {operationalObservationCount(unavailable.length)}
            {unavailable.length === 1 ? ' недоступно' : ' недоступны'}.
            Причина указана в карточке или таблице; отсутствующие данные не
            заменены нулём.
          </PushFeedbackBody>
        </PushFeedbackBanner>
      )}
      {group.observations.length === 0 && (
        <PushFeedbackBanner intent="info" className={styles.operationalMessage}>
          <PushFeedbackBody>
            За выбранный период наблюдений нет.
          </PushFeedbackBody>
        </PushFeedbackBanner>
      )}
      {reasonCodes.length > 0 && (
        <details className={styles.operationalReasonCodes}>
          <summary>Причины и коды</summary>
          <ul>
            {reasonCodes.map(reasonCode => (
              <li key={reasonCode}>
                <span>{pushReasonLabel(reasonCode)}</span>
                <code>{reasonCode}</code>
              </li>
            ))}
          </ul>
        </details>
      )}
    </section>
  );
};

export const PushOperationalDashboardWorkspace: React.FC = () => {
  const { pathname, search, replace } = useRouter();
  const storedProjectId = useTestCasesStore(
    (state) => state.selectedProjectId,
  );
  const setStoredProjectId = useTestCasesStore(
    (state) => state.setSelectedProjectId,
  );
  const requestedProjectId = useMemo(
    () => new URLSearchParams(search).get('projectId') ?? '',
    [search],
  );
  const requestedWindowDays = useMemo(
    () => windowDaysFromSearch(search),
    [search],
  );
  const [projectId, setProjectId] = useState(
    requestedProjectId || storedProjectId || '',
  );
  const [windowDays, setWindowDays] =
    useState<WindowDays>(requestedWindowDays);
  const [windowTo, setWindowTo] = useState(
    () => getPreparedPushQualityWindowTo('operations', pathname, search),
  );
  const [showAllExceptions, setShowAllExceptions] = useState(false);
  const [showAllGroups, setShowAllGroups] = useState(false);
  const window = useMemo(() => {
    const to = new Date(windowTo);
    const from = new Date(to);
    from.setUTCDate(from.getUTCDate() - windowDays);
    return { from: from.toISOString(), to: to.toISOString() };
  }, [windowDays, windowTo]);
  const compareWindow = useMemo(() => {
    const duration = Date.parse(window.to) - Date.parse(window.from);
    const to = new Date(window.from);
    const from = new Date(to.getTime() - duration);
    return { from: from.toISOString(), to: to.toISOString() };
  }, [window.from, window.to]);
  const replaceFilters = useCallback((
    nextProjectId: string,
    nextWindowDays: WindowDays,
  ) => {
    const params = new URLSearchParams(search);
    if (nextProjectId) {
      params.set('projectId', nextProjectId);
    } else {
      params.delete('projectId');
    }
    params.set('windowDays', String(nextWindowDays));
    replace(`${pathname}?${params.toString()}`);
  }, [pathname, replace, search]);
  const projects = useQuery({
    queryKey: pushQualityKeys.projects(),
    queryFn: listPushEvaluationProjects,
    ...pushIdentityQuery,
  });
  const dashboard = useQuery({
    queryKey: pushQualityKeys.operationalDashboard(
      projectId,
      window.from,
      window.to,
    ),
    queryFn: () => getPushOperationalDashboard(
      projectId,
      window.from,
      window.to,
    ),
    enabled: Boolean(projectId),
    ...pushIdentityQuery,
  });
  const canonicalRisk = useQuery({
    queryKey: [
      'push-quality-agentops-risk',
      'push_content_canonical_score',
      projectId,
      window.from,
      window.to,
    ],
    queryFn: () => (
      agentOpsGovernanceMetricRiskDashboardApi.getMetricRiskDashboard(
        'push_content_canonical_score',
        {
          projectId,
          agentName: 'push-content-quality-gate',
          start: window.from,
          end: window.to,
          compareStart: compareWindow.from,
          compareEnd: compareWindow.to,
          granularity: '1d',
          limit: 20,
        },
      )
    ),
    enabled: Boolean(projectId),
    ...pushIdentityQuery,
  });
  const displayedDashboard = dashboard.data?.projectId === projectId
    && Date.parse(dashboard.data.from) === Date.parse(window.from)
    && Date.parse(dashboard.data.to) === Date.parse(window.to)
    ? dashboard.data
    : undefined;
  const displayedCanonicalRisk = !canonicalRisk.data?.headerMeta?.projectId
    || canonicalRisk.data.headerMeta.projectId === projectId
    ? canonicalRisk.data
    : undefined;
  const summary = useMemo(() => (
    displayedDashboard
      ? buildPushOperationalSummary(displayedDashboard)
      : null
  ), [displayedDashboard]);

  useEffect(() => {
    if (!projects.data?.length) return;
    const next = resolvePushQualityProjectId(
      requestedProjectId,
      projectId,
      storedProjectId,
      projects.data,
    );
    if (next !== projectId) {
      setProjectId(next);
      setWindowTo(new Date().toISOString());
    }
    if (next !== storedProjectId) setStoredProjectId(next);
    if (next !== requestedProjectId) {
      replaceFilters(next, windowDays);
    }
  }, [
    projectId,
    projects.data,
    replaceFilters,
    requestedProjectId,
    setStoredProjectId,
    storedProjectId,
    windowDays,
  ]);

  const changeProject = (next: string) => {
    setProjectId(next);
    setStoredProjectId(next || null);
    setWindowTo(new Date().toISOString());
    replaceFilters(next, windowDays);
  };
  const changeWindow = (next: WindowDays) => {
    setWindowDays(next);
    setWindowTo(new Date().toISOString());
    replaceFilters(projectId, next);
  };
  const refresh = () => {
    const nextWindowTo = new Date().toISOString();
    if (nextWindowTo === windowTo) {
      void Promise.all([
        dashboard.refetch(),
        canonicalRisk.refetch(),
      ]);
      return;
    }
    setWindowTo(nextWindowTo);
  };

  useEffect(() => {
    if (requestedWindowDays === windowDays) return;
    setWindowDays(requestedWindowDays);
    setWindowTo(new Date().toISOString());
  }, [requestedWindowDays, windowDays]);

  useEffect(() => {
    setShowAllExceptions(false);
    setShowAllGroups(false);
  }, [projectId, windowDays]);

  const navigateToGroup = useCallback((groupKey: string) => {
    setShowAllGroups(true);
    globalThis.requestAnimationFrame(() => {
      const heading = document.getElementById(`push-ops-${groupKey}`);
      if (typeof heading?.scrollIntoView === 'function') {
        heading.scrollIntoView({ behavior: 'smooth', block: 'start' });
      }
      heading?.focus({ preventScroll: true });
    });
  }, []);

  useEffect(() => {
    if (!displayedDashboard) return undefined;
    const navigateFromHash = () => {
      const match = globalThis.location.hash.match(/^#push-ops-([A-Z0-9_]+)$/);
      const groupKey = match?.[1];
      if (!groupKey || !displayedDashboard.groups.some(
        group => group.groupKey === groupKey,
      )) return;
      navigateToGroup(groupKey);
    };
    navigateFromHash();
    globalThis.addEventListener('hashchange', navigateFromHash);
    return () => globalThis.removeEventListener('hashchange', navigateFromHash);
  }, [displayedDashboard, navigateToGroup]);

  const controls = (
    <section className={styles.operationalToolbar} aria-label="Управление сводкой">
      <FilterField label="Период">
        <FilterSelect
          aria-label="Период"
          value={windowDays}
          onChange={(event) => changeWindow(
            Number(event.target.value) as WindowDays,
          )}
        >
          {WINDOWS.map((days) => (
            <option key={days} value={days}>
              Последние {days} дней
            </option>
          ))}
        </FilterSelect>
      </FilterField>
      <div className={styles.operationalToolbarActions}>
        <PushButton
          appearance="secondary"
          icon={<RefreshCw />}
          disabled={!projectId || dashboard.isFetching || canonicalRisk.isFetching}
          onClick={refresh}
        >
          {dashboard.isFetching || canonicalRisk.isFetching
            ? 'Обновляем…'
            : 'Обновить сводку'}
        </PushButton>
        {projectId && (
          <PushButton
            as="a"
            appearance="subtle"
            icon={<ExternalLink />}
            href={`/agentops/metrics-hub?source=push-quality&projectId=${
              encodeURIComponent(projectId)
            }`}
          >
            Расширенный анализ в AgentOps
          </PushButton>
        )}
      </div>
    </section>
  );

  return (
    <PushQualitySectionShell
      activeSection="operations"
      title="Метрики push-аудита"
      projectId={projectId}
      onProjectChange={changeProject}
    >
      <div className={styles.page} data-push-operational-dashboard>
        <div className={styles.content}>
        <div className={styles.body}>
          {displayedDashboard && summary && (
            <OperationalSummary
              dashboard={displayedDashboard}
              model={summary}
              showAllExceptions={showAllExceptions}
              onShowAllExceptions={() => setShowAllExceptions(true)}
              onNavigateToGroup={navigateToGroup}
            />
          )}

          {projectId && controls}

          {!projectId && projects.isFetching && (
            <div
              className={styles.operationalState}
              aria-live="polite"
              aria-busy="true"
            >
              <PushSpinner label="Загружаем список проектов…" />
            </div>
          )}
          {!projectId && projects.isError && (
            <PushFeedbackBanner
              className={styles.operationalState}
              intent="error"
              aria-live="assertive"
            >
              <PushFeedbackBody>
                {pushErrorText(
                  projects.error,
                  'Не удалось загрузить список проектов',
                )}
                <PushButton
                  appearance="transparent"
                  disabled={projects.isFetching}
                  onClick={() => void projects.refetch()}
                >
                  {projects.isFetching ? 'Повторяем…' : 'Повторить загрузку'}
                </PushButton>
              </PushFeedbackBody>
            </PushFeedbackBanner>
          )}
          {!projectId
            && projects.isSuccess
            && projects.data.length === 0 && (
            <PushFeedbackBanner
              className={styles.operationalState}
              intent="info"
              aria-live="polite"
            >
              <PushFeedbackBody>
                Проектов для push-аудита пока нет. Создайте проект, затем
                вернитесь к метрикам.
                <PushButton as="a" appearance="transparent" href="/projects">
                  Открыть проекты
                </PushButton>
              </PushFeedbackBody>
            </PushFeedbackBanner>
          )}
          {projectId && dashboard.isFetching && !displayedDashboard && (
            <div
              className={styles.operationalState}
              aria-live="polite"
              aria-busy="true"
            >
              <PushSpinner label="Загружаем метрики…" />
            </div>
          )}
          {projectId && dashboard.isError && (
            <PushFeedbackBanner
              className={styles.operationalState}
              intent={displayedDashboard ? 'warning' : 'error'}
              aria-live={displayedDashboard ? 'polite' : 'assertive'}
            >
              <PushFeedbackBody>
                {displayedDashboard
                  ? PUSH_STALE_DATA_MESSAGE
                  : `${errorText(dashboard.error)} Запрошенный период: ${
                    formatOperationalDateTime(window.from)
                  } — ${formatOperationalDateTime(window.to)}.`}
                <PushButton
                  appearance="transparent"
                  disabled={dashboard.isFetching}
                  onClick={() => void dashboard.refetch()}
                >
                  {dashboard.isFetching ? 'Повторяем…' : 'Повторить загрузку'}
                </PushButton>
              </PushFeedbackBody>
            </PushFeedbackBanner>
          )}
          {displayedDashboard && (
            <>
              <PushAgentOpsInsightCharts
                dashboard={displayedDashboard}
                riskData={displayedCanonicalRisk}
                riskLoading={canonicalRisk.isLoading}
                riskError={canonicalRisk.error}
                onRetryRisk={() => void canonicalRisk.refetch()}
              />
              {displayedDashboard.groups.length > 0 && (
                <>
                  <div className={styles.mobileOperationalCatalogControl}>
                    <PushButton
                      appearance="secondary"
                      aria-expanded={showAllGroups}
                      aria-controls="push-operational-groups"
                      onClick={() => setShowAllGroups(value => !value)}
                    >
                      {showAllGroups
                        ? 'Скрыть группы метрик'
                        : 'Показать все группы метрик'}
                    </PushButton>
                  </div>
                  <div
                    id="push-operational-groups"
                    className={styles.operationalGroups}
                    data-mobile-expanded={showAllGroups}
                  >
                    {(summary?.orderedGroups ?? displayedDashboard.groups).map(
                      group => (
                        <OperationalGroupCard
                          group={group}
                          key={group.groupKey}
                        />
                      ),
                    )}
                  </div>
                </>
              )}
              <TechnicalDetails dashboard={displayedDashboard} />
            </>
          )}
        </div>
      </div>
      </div>
    </PushQualitySectionShell>
  );
};
