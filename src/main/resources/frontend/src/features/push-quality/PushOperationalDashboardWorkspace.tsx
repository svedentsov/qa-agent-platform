import {
  Button,
  MessageBar,
  MessageBarBody,
  Spinner,
} from '@fluentui/react-components';
import { ArrowClockwise20Regular } from '@fluentui/react-icons';
import { useQuery } from '@tanstack/react-query';
import React, {
  useCallback,
  useEffect,
  useMemo,
  useState,
} from 'react';
import type { ColumnDef } from '../../components/table';
import {
  FilterField,
  FilterSelect,
} from '../../components/table-toolbar';
import { useRouter } from '../../hooks/useRouter';
import { useTestCasesStore } from '../tms/useTestCasesStore';
import {
  getPushOperationalDashboard,
  listPushEvaluationProjects,
} from './api';
import { PushDataTable } from './PushDataTable';
import type {
  PushOperationalGroup,
  PushOperationalObservation,
} from './types';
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

const displayValue = (observation: PushOperationalObservation): string => {
  if (observation.status !== 'AVAILABLE'
      || observation.value == null) {
    return 'Нет данных';
  }
  if (observation.unit === 'ratio') {
    return `${(observation.value * 100).toLocaleString('ru-RU', {
      maximumFractionDigits: 2,
    })}%`;
  }
  return observation.value.toLocaleString('ru-RU', {
    maximumFractionDigits: 3,
  });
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
        ? new Date(observation.bucketStart).toLocaleDateString('ru-RU')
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
    render: observation => displayValue(observation),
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
    width: '152px',
    sortable: true,
    visible: true,
    order: 6,
    render: observation => displayStatus(observation.status),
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

  return (
    <section
      className={styles.card}
      aria-labelledby={`push-ops-${group.groupKey}`}
    >
      <div className={styles.sectionHeading}>
        <div>
          {group.status !== 'AVAILABLE' && (
            <span className={styles.eyebrow}>
              {displayStatus(group.status)}
            </span>
          )}
          <h2 id={`push-ops-${group.groupKey}`}>
            {pushOperationalGroupLabel(group.groupKey, group.label)}
          </h2>
        </div>
      </div>

      {kpis.length > 0 && (
        <div className={styles.metricKpiGrid}>
          {kpis.map((observation) => (
            <article
              className={styles.metricKpi}
              key={observation.metricKey}
            >
              <span>
                {pushOperationalMetricLabel(
                  observation.metricKey,
                  observation.label,
                )}
              </span>
              <strong>{displayValue(observation)}</strong>
              <small>
                {pushUnitLabel(observation.unit)}
                {observation.status !== 'AVAILABLE'
                  ? ` · ${displayStatus(observation.status)}`
                  : ''}
              </small>
              {observation.reasonCode && (
                <small>
                  {pushReasonLabel(observation.reasonCode)}
                  {' '}
                  <code>{observation.reasonCode}</code>
                </small>
              )}
            </article>
          ))}
        </div>
      )}

      {detailGroupCount > 0 && (
        <details className={styles.metricDetails}>
          <summary>
            Подробные данные · {detailGroupCount}
          </summary>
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
        <MessageBar intent="warning">
          <MessageBarBody>
            {unavailable.length} наблюдений явно недоступны; причина
            показана в карточке показателя или резервной таблице и не
            заменена нулём.
          </MessageBarBody>
        </MessageBar>
      )}
      {group.observations.length === 0 && (
        <MessageBar intent="info">
          <MessageBarBody>
            В выбранном периоде нет сохранённых наблюдений.
          </MessageBarBody>
        </MessageBar>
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
    () => new Date().toISOString(),
  );
  const window = useMemo(() => {
    const to = new Date(windowTo);
    const from = new Date(to);
    from.setUTCDate(from.getUTCDate() - windowDays);
    return { from: from.toISOString(), to: to.toISOString() };
  }, [windowDays, windowTo]);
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
  const displayedDashboard = dashboard.data?.projectId === projectId
    && Date.parse(dashboard.data.from) === Date.parse(window.from)
    && Date.parse(dashboard.data.to) === Date.parse(window.to)
    ? dashboard.data
    : undefined;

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
      void dashboard.refetch();
      return;
    }
    setWindowTo(nextWindowTo);
  };

  useEffect(() => {
    if (requestedWindowDays === windowDays) return;
    setWindowDays(requestedWindowDays);
    setWindowTo(new Date().toISOString());
  }, [requestedWindowDays, windowDays]);

  return (
    <PushQualitySectionShell
      activeSection="operations"
      title="Операционные метрики качества push-сообщений"
      projectId={projectId}
      onProjectChange={changeProject}
      actions={projectId ? (
        <Button
          as="a"
          appearance="secondary"
          href={`/agentops/metrics-hub?source=push-quality&projectId=${
            encodeURIComponent(projectId)
          }`}
        >
          Центр метрик AgentOps
        </Button>
      ) : undefined}
    >
      <div className={styles.page} data-push-operational-dashboard>
        <div className={styles.content}>
        <div className={styles.body}>
          <section className={styles.card}>
            <div className={styles.formGrid}>
              <FilterField label="Окно">
                <FilterSelect
                  aria-label="Окно"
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
            </div>
            <div className={styles.actions}>
              <Button
                appearance="secondary"
                icon={<ArrowClockwise20Regular />}
                disabled={!projectId || dashboard.isFetching}
                onClick={refresh}
              >
                Обновить сводку
              </Button>
            </div>
          </section>

          {dashboard.isFetching && !displayedDashboard && (
            <Spinner label="Загрузка операционной сводки" />
          )}
          {dashboard.isError && (
            <MessageBar intent={displayedDashboard ? 'warning' : 'error'}>
              <MessageBarBody>
                {displayedDashboard
                  ? PUSH_STALE_DATA_MESSAGE
                  : `${errorText(dashboard.error)} Запрошенный период: ${
                    new Date(window.from).toLocaleString('ru-RU')
                  } — ${new Date(window.to).toLocaleString('ru-RU')}.`}
                <Button
                  appearance="transparent"
                  onClick={() => void dashboard.refetch()}
                >
                  Повторить загрузку
                </Button>
              </MessageBarBody>
            </MessageBar>
          )}
          {displayedDashboard && (
            <>
              <section className={styles.card}>
                <div className={styles.metricSnapshotMeta}>
                  <span>
                    Покрытие <strong>{
                      displayedDashboard.presentedGroupCount
                    }/{displayedDashboard.registeredGroupCount}</strong>
                  </span>
                  <span>
                    Каталог <code>{
                      displayedDashboard.operationalCatalogVersion
                    }</code>
                  </span>
                  <span>
                    Версия сводки <code>{
                      displayedDashboard.rollupVersion
                    }</code>
                  </span>
                  <span>
                    Период{' '}
                    <time dateTime={displayedDashboard.from}>
                      {new Date(
                        displayedDashboard.from,
                      ).toLocaleString('ru-RU')}
                    </time>
                    {' — '}
                    <time dateTime={displayedDashboard.to}>
                      {new Date(
                        displayedDashboard.to,
                      ).toLocaleString('ru-RU')}
                    </time>
                  </span>
                  <span>
                    Снимок БД{' '}
                    <time dateTime={displayedDashboard.asOf}>
                      {new Date(
                        displayedDashboard.asOf,
                      ).toLocaleString('ru-RU')}
                    </time>
                  </span>
                  <span>
                    Сформировано{' '}
                    <time dateTime={displayedDashboard.generatedAt}>
                      {new Date(
                        displayedDashboard.generatedAt,
                      ).toLocaleString('ru-RU')}
                    </time>
                  </span>
                </div>
              </section>
              {displayedDashboard.groups.map((group) => (
                <OperationalGroupCard
                  group={group}
                  key={group.groupKey}
                />
              ))}
            </>
          )}
        </div>
      </div>
      </div>
    </PushQualitySectionShell>
  );
};
