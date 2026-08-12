import {
  MessageBar,
  MessageBarBody,
  Spinner,
} from '@fluentui/react-components';
import {useQuery} from '@tanstack/react-query';
import React, {
  useCallback,
  useEffect,
  useMemo,
  useState,
} from 'react';
import {Button} from '../../components/elements';
import {useRouter} from '../../hooks/useRouter';
import {
  getPushDashboard,
  getPushEvaluationRows,
  getPushEvaluationStatus,
  getPushScoreExplanation,
} from './api';
import {
  isPushMetricVisible,
  pushMetricPresentation,
} from './PushMetricPresentationRegistry';
import {
  pushErrorText,
  pushMachineValueLabel,
} from './pushQualityLabels';
import {
  pushIdentityQuery,
  pushQualityKeys,
} from './pushQualityQueryKeys';
import {buildPushQualityRowRoute} from './pushQualityRowRoute';
import {buildPushQualityRunRoute} from './pushQualityRunRoute';
import {
  buildPushRunV2Model,
  pushRunV2DashboardScope,
  pushRunV2ReasonLabel,
  type PushRunV2Distribution,
  type PushRunV2Scope,
  type PushRunV2Tone,
} from './pushQualityRunV2Presentation';
import {PushQualitySectionShell} from './PushQualitySectionShell';
import type {
  PushEvaluationRow,
  PushMetricResult,
} from './types';
import styles from './PushQualityRunV2Page.module.css';

type Props = {
  runId: string;
};

type RunV2Section = 'overview' | 'sourceRows' | 'score' | 'comparison';

const RUN_V2_SECTIONS: Array<{
  id: RunV2Section;
  label: string;
  panelId: string;
}> = [
  {
    id: 'overview',
    label: 'Итог',
    panelId: 'push-quality-section-overview',
  },
  {
    id: 'sourceRows',
    label: 'Строки',
    panelId: 'push-quality-section-sourceRows',
  },
  {
    id: 'score',
    label: 'Расчёт оценки',
    panelId: 'push-quality-section-score',
  },
  {
    id: 'comparison',
    label: 'Контекст',
    panelId: 'push-quality-section-comparison',
  },
];

const TERMINAL_STATUSES = new Set(['COMPLETED', 'FAILED', 'CANCELLED']);

const sectionFromHash = (hash: string): RunV2Section => (
  RUN_V2_SECTIONS.find(section => `#${section.panelId}` === hash)?.id
  ?? 'overview'
);

const formatNumber = (
  value: number | null | undefined,
  maximumFractionDigits = 3,
): string => value == null || !Number.isFinite(value)
  ? 'Нет данных'
  : value.toLocaleString('ru-RU', {maximumFractionDigits});

const formatDate = (value: string | null | undefined): string => {
  if (!value) return 'Нет данных';
  const date = new Date(value);
  return Number.isNaN(date.getTime())
    ? value
    : new Intl.DateTimeFormat('ru-RU', {
      dateStyle: 'medium',
      timeStyle: 'short',
    }).format(date);
};

const formatDuration = (millis: number | null | undefined): string => {
  if (millis == null || !Number.isFinite(millis)) return 'Нет данных';
  if (millis < 1000) return `${Math.max(0, Math.round(millis))} мс`;
  const seconds = millis / 1000;
  if (seconds < 60) return `${formatNumber(seconds, 1)} с`;
  return `${formatNumber(seconds / 60, 1)} мин`;
};

const toneAttribute = (tone: PushRunV2Tone): string => ({
  critical: 'blocked',
  warning: 'review',
  success: 'ready',
  neutral: 'neutral',
})[tone];

const scopeLabel = (scope: PushRunV2Scope): string => ({
  complete: 'Полный снимок',
  partial: 'Доступная часть',
  untrusted: 'Другой снимок',
  unavailable: 'Нет данных',
})[scope];

const withProject = (
  path: string,
  projectId: string,
  hash = '',
): string => {
  const search = new URLSearchParams();
  if (projectId) search.set('projectId', projectId);
  const query = search.toString();
  return `${path}${query ? `?${query}` : ''}${hash}`;
};

const metricValue = (metric: PushMetricResult): string => {
  if (metric.status === 'N/A') {
    return `${pushRunV2ReasonLabel(metric.reasonCode)} · ${metric.reasonCode ?? 'N/A'}`;
  }
  if (metric.status === 'EMPTY') return 'Пустая выборка';
  const finite = (value: unknown): number | null => (
    typeof value === 'number' && Number.isFinite(value) ? value : null
  );
  if (metric.valueType === 'RATE') {
    const value = finite(metric.value);
    return value == null ? 'Нет данных' : `${formatNumber(value * 100, 2)}%`;
  }
  if (metric.valueType === 'QUANTILES') {
    const p10 = finite(metric.p10);
    const p50 = finite(metric.p50);
    const p90 = finite(metric.p90);
    return p10 == null || p50 == null || p90 == null
      ? 'Нет данных'
      : `p10 ${formatNumber(p10)} · p50 ${formatNumber(p50)} · p90 ${formatNumber(p90)}`;
  }
  if (metric.valueType === 'TABLE_REFERENCE') {
    return formatNumber(finite(metric.totalRowCount), 0);
  }
  if (typeof metric.value === 'number') {
    return formatNumber(metric.value, metric.precision);
  }
  if (typeof metric.value === 'string' || typeof metric.value === 'boolean') {
    return String(metric.value);
  }
  if (Array.isArray(metric.buckets)) {
    return `${metric.buckets.length.toLocaleString('ru-RU')} категорий`;
  }
  return 'Структурированный результат';
};

const DistributionView = ({
  distribution,
  ariaLabel,
}: {
  distribution: PushRunV2Distribution;
  ariaLabel: string;
}) => {
  if (distribution.items.length === 0) {
    return (
      <p className={styles.localNotice}>
        Распределение пока недоступно. Оно появится после получения
        сопоставимого результата по строкам.
      </p>
    );
  }
  return (
    <div className={styles.distribution} aria-label={ariaLabel}>
      <div className={styles.distributionSegments} aria-hidden="true">
        {distribution.items.map(item => (
          <span
            key={item.code}
            className={styles.distributionSegment}
            data-tone={toneAttribute(item.tone)}
            style={{
              '--run-v2-count': Math.max(0, item.count),
            } as React.CSSProperties}
          />
        ))}
      </div>
      <ul className={styles.distributionLegend}>
        {distribution.items.map(item => (
          <li
            key={item.code}
            className={styles.distributionLegendItem}
            data-tone={toneAttribute(item.tone)}
          >
            <i aria-hidden="true" />
            <span>{item.label}</span>
            <strong>{item.count.toLocaleString('ru-RU')}</strong>
          </li>
        ))}
      </ul>
    </div>
  );
};

const rowPreview = (row: PushEvaluationRow | undefined): string => {
  if (!row?.content) return 'Исходный текст недоступен';
  return row.content.title || row.content.description || 'Строка без текста';
};

export const PushQualityRunV2Workspace = ({runId}: Props) => {
  const {pathname, search, navigate, replace} = useRouter();
  const [selectedSection, setSelectedSection] = useState<RunV2Section>(
    () => sectionFromHash(window.location.hash),
  );

  const runQuery = useQuery({
    queryKey: pushQualityKeys.run(runId),
    queryFn: () => getPushEvaluationStatus(runId),
    retry: false,
    refetchInterval: query => {
      if (query.state.status !== 'success') return false;
      const status = query.state.data?.status;
      return status && TERMINAL_STATUSES.has(status) ? false : 2000;
    },
    ...pushIdentityQuery,
  });
  const run = runQuery.data;
  const completed = run?.status === 'COMPLETED';
  const rowPageSize = Math.min(200, Math.max(1, run?.totalRows ?? 1));

  const dashboardQuery = useQuery({
    queryKey: pushQualityKeys.dashboard(runId, {}),
    queryFn: () => getPushDashboard(runId),
    enabled: completed,
    retry: false,
    ...pushIdentityQuery,
  });
  const scoreQuery = useQuery({
    queryKey: pushQualityKeys.scoreExplanation(runId),
    queryFn: () => getPushScoreExplanation(runId),
    enabled: completed,
    retry: false,
    ...pushIdentityQuery,
  });
  const rowsQuery = useQuery({
    queryKey: pushQualityKeys.rows(runId, {}, 0, rowPageSize, null),
    queryFn: () => getPushEvaluationRows(
      runId,
      {},
      0,
      rowPageSize,
      undefined,
      !completed,
    ),
    enabled: Boolean(run?.evaluationStarted),
    retry: false,
    refetchInterval: completed ? false : 2000,
    ...pushIdentityQuery,
  });

  const projectFromSearch = useMemo(
    () => new URLSearchParams(search).get('projectId') ?? '',
    [search],
  );
  const projectId = run?.projectId ?? projectFromSearch;
  useEffect(() => {
    if (!run || projectFromSearch === run.projectId) return;
    const params = new URLSearchParams(search);
    params.set('projectId', run.projectId);
    const query = params.toString();
    replace(`${pathname}${query ? `?${query}` : ''}${window.location.hash}`);
  }, [pathname, projectFromSearch, replace, run, search]);

  const model = useMemo(() => run ? buildPushRunV2Model({
    run,
    rows: rowsQuery.data ?? null,
    dashboard: dashboardQuery.data ?? null,
    score: scoreQuery.data ?? null,
  }) : null, [
    dashboardQuery.data,
    rowsQuery.data,
    run,
    scoreQuery.data,
  ]);

  const classicPath = withProject(
    buildPushQualityRunRoute({version: 'legacy', runId}),
    projectId,
    window.location.hash || '#push-quality-section-overview',
  );
  const v2Path = withProject(
    buildPushQualityRunRoute({version: 'v2', runId}),
    projectId,
    window.location.hash || '#push-quality-section-overview',
  );

  const selectSection = useCallback((sectionId: string) => {
    const section = RUN_V2_SECTIONS.find(item => item.id === sectionId);
    if (!section) return;
    setSelectedSection(section.id);
    navigate(`${window.location.pathname}${window.location.search}#${section.panelId}`);
    window.requestAnimationFrame(() => {
      const target = document.getElementById(section.panelId);
      if (target instanceof HTMLDetailsElement) target.open = true;
      target?.scrollIntoView?.({
        behavior: window.matchMedia?.('(prefers-reduced-motion: reduce)').matches
          ? 'auto'
          : 'smooth',
        block: 'start',
      });
    });
  }, [navigate]);

  useEffect(() => {
    const syncHash = () => setSelectedSection(sectionFromHash(window.location.hash));
    window.addEventListener('hashchange', syncHash);
    return () => window.removeEventListener('hashchange', syncHash);
  }, []);

  useEffect(() => {
    if (!run || !window.location.hash) return;
    const section = RUN_V2_SECTIONS.find(
      item => `#${item.panelId}` === window.location.hash,
    );
    if (!section) return;
    const target = document.getElementById(section.panelId);
    if (target instanceof HTMLDetailsElement) target.open = true;
    target?.scrollIntoView?.({
      behavior: window.matchMedia?.('(prefers-reduced-motion: reduce)').matches
        ? 'auto'
        : 'smooth',
      block: 'start',
    });
  }, [run?.runId]);

  const rowById = useMemo(() => new Map(
    (rowsQuery.data?.items ?? []).map(row => [row.rowId, row]),
  ), [rowsQuery.data?.items]);
  const dashboardIsTrusted = Boolean(
    run
    && pushRunV2DashboardScope(run, dashboardQuery.data) === 'complete',
  );
  const scoreIsTrusted = Boolean(
    run
    && scoreQuery.data
    && scoreQuery.data.runId === run.runId
    && scoreQuery.data.projectId === run.projectId
    && scoreQuery.data.totalRowCount === run.totalRows,
  );
  const dashboardMetrics = useMemo(() => (
    (dashboardIsTrusted ? dashboardQuery.data?.metrics ?? [] : [])
      .filter(isPushMetricVisible)
      .sort((left, right) => pushMetricPresentation(left).label.localeCompare(
        pushMetricPresentation(right).label,
        'ru',
      ))
  ), [dashboardIsTrusted, dashboardQuery.data?.metrics]);

  const attentionSummary = useMemo(() => {
    if (!model) return [];
    const items = model.verdictDistribution.items
      .filter(item => item.tone === 'critical' || item.tone === 'warning')
      .map(item => ({
        id: item.code,
        label: item.label,
        reason: item.tone === 'critical'
          ? 'Эти строки влияют на блокирующий итог файла.'
          : 'Для этих строк нужен подтверждённый ручной вывод.',
        value: item.count.toLocaleString('ru-RU'),
        tone: item.tone,
        href: '#push-quality-section-sourceRows',
      }));
    if (model.summary.partialFailureCount > 0) {
      items.push({
        id: 'partial-failure',
        label: 'Частично выполненные строки',
        reason: 'Не все проверки по этим строкам дали полный результат.',
        value: model.summary.partialFailureCount.toLocaleString('ru-RU'),
        tone: 'warning' as const,
        href: '#push-quality-section-sourceRows',
      });
    }
    return items.slice(0, 5);
  }, [model]);

  const refetchRun = () => void runQuery.refetch();

  return (
    <PushQualitySectionShell
      activeSection="audits"
      layout="detail-first"
      title={run ? 'Оценка файла · версия 2' : 'Версия 2 оценки файла'}
      projectId={projectId}
      breadcrumbFileName={run?.sourceFilename
        ?? (run?.sourceSha256 ? `CSV · ${run.sourceSha256.slice(0, 12)}` : null)}
      breadcrumbFileHref={classicPath}
      onProjectChange={nextProjectId => navigate(
        `/ai-agent-testing/push-quality/audits${nextProjectId
          ? `?projectId=${encodeURIComponent(nextProjectId)}`
          : ''}`,
      )}
      navigationActions={(
        <div className={styles.shellActions}>
          <div className={styles.viewSwitch} aria-label="Версия интерфейса">
            <a className={styles.viewLink} href={classicPath}>Классический</a>
            <a
              className={styles.viewSwitchCurrent}
              href={v2Path}
              aria-current="page"
            >
              Версия 2
            </a>
          </div>
        </div>
      )}
      contextNavigation={{
        kind: 'anchors',
        ariaLabel: 'Разделы версии 2 оценки файла',
        selectedValue: selectedSection,
        items: RUN_V2_SECTIONS,
        onSelect: selectSection,
      }}
    >
      <div className={styles.page} data-push-quality-run-v2-page>
        <div className={styles.body}>
          {runQuery.isLoading && !runQuery.isError && (
            <div className={styles.loadingState} role="status">
              <Spinner size="large" label="Загружаем версию 2 оценки файла" />
              <div className={styles.skeleton} data-size="title" />
              <div className={styles.skeleton} data-size="short" />
            </div>
          )}

          {runQuery.isError && (
            <MessageBar intent="error" className={styles.errorState}>
              <MessageBarBody>
                <p>{pushErrorText(
                  runQuery.error,
                  'Не удалось загрузить оценку файла',
                )}</p>
                <div className={styles.stateActions}>
                  <Button appearance="secondary" onClick={refetchRun}>
                    Повторить загрузку
                  </Button>
                  <a className={styles.classicLink} href={classicPath}>
                    Открыть классическую версию
                  </a>
                </div>
              </MessageBarBody>
            </MessageBar>
          )}

          {run && model && (
            <>
              <header className={styles.identityLine}>
                <div className={styles.identityPrimary}>
                  <p className={styles.identityTitle}>
                    {model.provenance.sourceLabel}
                  </p>
                  <ul className={styles.identityMeta}>
                    <li className={styles.identityMetaItem}>
                      Запуск <code>{run.runId}</code>
                    </li>
                    <li className={styles.identityMetaItem}>
                      Создан <strong>{formatDate(run.createdAt)}</strong>
                    </li>
                    <li className={styles.identityMetaItem}>
                      Тип <strong>{pushMachineValueLabel(run.runType)}</strong>
                    </li>
                  </ul>
                </div>
                <span className={styles.readonlyBadge}>
                  Версия 2 · только просмотр
                </span>
              </header>

              <section
                id="push-quality-section-overview"
                className={`${styles.hero} ${styles.sectionAnchor}`}
                data-tone={toneAttribute(model.summary.tone)}
                aria-labelledby="push-run-v2-verdict-title"
              >
                <div className={styles.heroCopy}>
                  <h2 id="push-run-v2-verdict-title">{model.summary.title}</h2>
                  <p className={styles.heroSummary}>{model.summary.description}</p>
                  <p className={styles.heroNextStep}>{model.summary.nextStep}</p>
                </div>
                <div className={styles.verdictScore}>
                  <span>Итоговая оценка</span>
                  <strong>{formatNumber(model.summary.score)}</strong>
                  <small>{model.summary.score == null ? 'не рассчитана' : 'из 100'}</small>
                </div>
                <dl className={styles.heroMetrics}>
                  <div className={styles.heroMetric}>
                    <dt>Статус</dt>
                    <dd>{model.summary.statusLabel}</dd>
                  </div>
                  <div className={styles.heroMetric}>
                    <dt>Итог</dt>
                    <dd>{model.summary.verdictLabel}</dd>
                  </div>
                  <div className={styles.heroMetric}>
                    <dt>Обработано строк</dt>
                    <dd>{model.summary.processedRows.toLocaleString('ru-RU')} из {model.summary.totalRows.toLocaleString('ru-RU')}</dd>
                  </div>
                  <div className={styles.heroMetric}>
                    <dt>Частичный результат</dt>
                    <dd>{model.summary.partialFailureCount.toLocaleString('ru-RU')}</dd>
                  </div>
                </dl>
              </section>

              <div className={styles.cockpit}>
                <section className={styles.composition} aria-labelledby="run-v2-composition-title">
                  <header className={styles.panelHeader}>
                    <div>
                      <h2 id="run-v2-composition-title">Состав результата</h2>
                      <p>Итоговые решения по строкам, а не количество запущенных evaluators.</p>
                    </div>
                    <span className={styles.panelMeta}>
                      {scopeLabel(model.verdictDistribution.scope)}
                    </span>
                  </header>
                  <div className={styles.compositionBody}>
                    <DistributionView
                      distribution={model.verdictDistribution}
                      ariaLabel="Распределение вердиктов по строкам"
                    />
                    <dl className={styles.compositionFacts}>
                      <div className={styles.compositionFact}>
                        <dt>В расчёте</dt>
                        <dd>{formatNumber(model.coverage.includedRows, 0)}</dd>
                      </div>
                      <div className={styles.compositionFact}>
                        <dt>Исключено</dt>
                        <dd>{formatNumber(model.coverage.excludedRows, 0)}</dd>
                      </div>
                      <div className={styles.compositionFact}>
                        <dt>Диапазон баллов</dt>
                        <dd>{model.coverage.minimumRowScore == null
                          || model.coverage.maximumRowScore == null
                          ? 'Нет данных'
                          : `${formatNumber(model.coverage.minimumRowScore)}–${formatNumber(model.coverage.maximumRowScore)}`}</dd>
                      </div>
                    </dl>
                  </div>
                </section>

                <section className={styles.attention} aria-labelledby="run-v2-attention-title">
                  <header className={styles.panelHeader}>
                    <div>
                      <h2 id="run-v2-attention-title">Требуют внимания</h2>
                      <p>Короткая очередь причин, влияющих на решение по файлу.</p>
                    </div>
                  </header>
                  {attentionSummary.length > 0 ? (
                    <ul className={styles.attentionList}>
                      {attentionSummary.map(item => (
                        <li
                          key={item.id}
                          className={styles.attentionRow}
                          data-tone={toneAttribute(item.tone)}
                        >
                          <div className={styles.attentionIdentity}>
                            <a href={item.href}>{item.label}</a>
                            <p className={styles.attentionReason}>{item.reason}</p>
                          </div>
                          <span className={styles.attentionValue}>{item.value}</span>
                        </li>
                      ))}
                    </ul>
                  ) : (
                    <p className={styles.attentionEmpty}>
                      По доступным данным блокирующих и требующих ручной проверки
                      причин нет.
                    </p>
                  )}
                </section>
              </div>

              {model.warnings.map((warning, index) => (
                <p key={`${warning}-${index}`} className={styles.warningNotice}>
                  {warning}
                </p>
              ))}

              <section className={styles.workspace} aria-labelledby="run-v2-workspace-title">
                <header className={styles.workspaceHeader}>
                  <div>
                    <h2 id="run-v2-workspace-title">Доказательства решения</h2>
                    <p>Строки, расчёт и зафиксированный контекст собраны в одном read-only представлении.</p>
                  </div>
                  <a
                    className={styles.sectionLink}
                    href={withProject(
                      buildPushQualityRunRoute({version: 'legacy', runId}),
                      projectId,
                      '#push-quality-section-sourceRows',
                    )}
                  >
                    Все строки и действия
                  </a>
                </header>

                <section
                  id="push-quality-section-sourceRows"
                  className={`${styles.evidencePanel} ${styles.sectionAnchor}`}
                  aria-labelledby="run-v2-rows-title"
                >
                  <div className={styles.sectionHeading}>
                    <div>
                      <h2 id="run-v2-rows-title">Строки, с которых стоит начать</h2>
                      <p>Сначала блокирующие условия, затем ручная проверка и неполные semantic-результаты.</p>
                    </div>
                    <span className={styles.panelMeta}>
                      {scopeLabel(model.attentionRowsScope)} · до {model.attentionRows.length}
                    </span>
                  </div>

                  {rowsQuery.isError && (
                    <div className={styles.errorNotice} role="alert">
                      <p>{pushErrorText(rowsQuery.error, 'Не удалось загрузить строки')}</p>
                      <Button appearance="secondary" onClick={() => void rowsQuery.refetch()}>
                        Повторить
                      </Button>
                    </div>
                  )}
                  {rowsQuery.isLoading && (
                    <p className={styles.localNotice} role="status">Загружаем строки…</p>
                  )}
                  {!rowsQuery.isLoading && !rowsQuery.isError
                    && model.attentionRows.length === 0 && (
                    <p className={styles.emptyNotice}>
                      В доступной части результата нет строк, требующих внимания.
                    </p>
                  )}
                  <div className={styles.evidenceList}>
                    {model.attentionRows.map(attentionRow => {
                      const sourceRow = rowById.get(attentionRow.rowId);
                      const rowPath = buildPushQualityRowRoute({
                        version: 'v2',
                        runId,
                        rowId: attentionRow.rowId,
                        rowEvaluationId: sourceRow?.latestRowEvaluationId ?? undefined,
                      });
                      return (
                        <article key={attentionRow.rowId} className={styles.evidenceRow}>
                          <div className={styles.rowIdentity}>
                            <a
                              className={styles.rowLink}
                              href={withProject(rowPath, projectId)}
                            >
                              Строка #{attentionRow.rowNumber} · {rowPreview(sourceRow)}
                            </a>
                            <span>{attentionRow.maskedUserId} · {attentionRow.reasons.slice(0, 2).map(reason => reason.label).join(' · ')}</span>
                          </div>
                          <div className={styles.rowFact}>
                            <span>Вердикт</span>
                            <strong>{attentionRow.verdictLabel}</strong>
                          </div>
                          <div className={styles.rowFact}>
                            <span>Балл</span>
                            <strong>{formatNumber(attentionRow.qualityScore)}</strong>
                          </div>
                          <div className={styles.rowFact}>
                            <span>Важность</span>
                            <strong>{pushMachineValueLabel(attentionRow.maxSeverity)}</strong>
                          </div>
                          <div className={styles.rowFact}>
                            <span>Проверки</span>
                            <strong>{attentionRow.completedChecks} / {attentionRow.totalChecks}</strong>
                          </div>
                        </article>
                      );
                    })}
                  </div>
                </section>

                <section
                  id="push-quality-section-score"
                  className={`${styles.scoreSection} ${styles.sectionAnchor}`}
                  aria-labelledby="run-v2-score-title"
                >
                  <div className={styles.sectionHeading}>
                    <div>
                      <h2 id="run-v2-score-title">Расчёт итоговой оценки</h2>
                      <p>Проверяемые слагаемые и coverage сохранённого score explanation.</p>
                    </div>
                  </div>
                  {scoreQuery.isError && (
                    <div className={styles.errorNotice} role="alert">
                      <p>{pushErrorText(scoreQuery.error, 'Не удалось загрузить расчёт оценки')}</p>
                      <Button appearance="secondary" onClick={() => void scoreQuery.refetch()}>
                        Повторить
                      </Button>
                    </div>
                  )}
                  {scoreQuery.isLoading && completed && (
                    <p className={styles.localNotice} role="status">Загружаем расчёт оценки…</p>
                  )}
                  {!completed && !scoreQuery.isLoading && (
                    <p className={styles.localNotice}>
                      Итоговый расчёт появляется только после успешного завершения
                      аудита. Текущий статус: {pushMachineValueLabel(run.status)}.
                    </p>
                  )}
                  {scoreQuery.data && !scoreIsTrusted && (
                    <p className={styles.warningNotice}>
                      Полученный расчёт относится к другой области данных и не
                      показан как доказательство текущего запуска.
                    </p>
                  )}
                  {scoreIsTrusted && scoreQuery.data && (
                    <dl className={styles.metricGrid}>
                      <div><dt>Сохранённый итог</dt><dd>{formatNumber(scoreQuery.data.totalScore)}</dd></div>
                      <div><dt>Повторный расчёт</dt><dd>{formatNumber(scoreQuery.data.recomputedTotalScore)}</dd></div>
                      <div><dt>Сумма баллов</dt><dd>{formatNumber(scoreQuery.data.scoreSum)}</dd></div>
                      <div><dt>Итоги совпадают</dt><dd>{scoreQuery.data.totalsMatch ? 'Да' : 'Нет'}</dd></div>
                      <div><dt>Строк в расчёте</dt><dd>{scoreQuery.data.includedRowCount.toLocaleString('ru-RU')}</dd></div>
                      <div><dt>Строк исключено</dt><dd>{scoreQuery.data.excludedRowCount.toLocaleString('ru-RU')}</dd></div>
                      <div><dt>Semantic-попытки</dt><dd>{scoreQuery.data.semanticUsage.completedAttemptCount.toLocaleString('ru-RU')} из {scoreQuery.data.semanticUsage.attemptCount.toLocaleString('ru-RU')}</dd></div>
                      <div><dt>Токены LLM</dt><dd>{scoreQuery.data.semanticUsage.inputTokens.toLocaleString('ru-RU')} вход · {scoreQuery.data.semanticUsage.outputTokens.toLocaleString('ru-RU')} выход</dd></div>
                      <div><dt>Суммарное время LLM</dt><dd>{formatDuration(scoreQuery.data.semanticUsage.latencyMillis)}</dd></div>
                      <div><dt>Версии расчёта</dt><dd>{scoreQuery.data.versionsConsistent ? 'Согласованы' : 'Не согласованы'}</dd></div>
                    </dl>
                  )}
                  {model.evaluatorSignals.items.length > 0 && (
                    <div className={styles.dimensions}>
                      <h3>Измерения, вошедшие в расчёт</h3>
                      <p className={styles.localNotice}>{model.evaluatorSignals.note}</p>
                      <ul className={styles.dimensionList}>
                        {model.evaluatorSignals.items.map(signal => (
                          <li key={signal.code} className={styles.dimensionRow}>
                            <strong>{signal.code}</strong>
                            <span>{formatNumber(signal.averageScore)}</span>
                          </li>
                        ))}
                      </ul>
                    </div>
                  )}
                </section>

                <details className={styles.metricDisclosure}>
                  <summary>
                    <span>Сводные метрики запуска</span>
                    <small>{dashboardMetrics.length.toLocaleString('ru-RU')} доступных представлений</small>
                  </summary>
                  <div className={styles.disclosureBody}>
                    {dashboardQuery.isError && (
                      <div className={styles.errorNotice} role="alert">
                        <p>{pushErrorText(dashboardQuery.error, 'Не удалось загрузить сводные метрики')}</p>
                        <Button appearance="secondary" onClick={() => void dashboardQuery.refetch()}>
                          Повторить
                        </Button>
                      </div>
                    )}
                    {dashboardQuery.isLoading && completed && (
                      <p className={styles.localNotice} role="status">Загружаем сводные метрики…</p>
                    )}
                    {!completed && !dashboardQuery.isLoading && (
                      <p className={styles.localNotice}>
                        Сводные метрики будут рассчитаны после завершения аудита.
                      </p>
                    )}
                    {dashboardQuery.data && !dashboardIsTrusted && (
                      <p className={styles.warningNotice}>
                        Устаревший или отфильтрованный снимок исключён из этого
                        представления.
                      </p>
                    )}
                    {dashboardMetrics.length > 0 && (
                      <dl className={styles.metricGrid}>
                        {dashboardMetrics.map(metric => (
                          <div key={metric.metricKey}>
                            <dt>{pushMetricPresentation(metric).label}</dt>
                            <dd>{metricValue(metric)}</dd>
                          </div>
                        ))}
                      </dl>
                    )}
                  </div>
                </details>

                <details
                  id="push-quality-section-comparison"
                  className={`${styles.provenance} ${styles.sectionAnchor}`}
                >
                  <summary>
                    <span>Зафиксированный контекст запуска</span>
                    <small>Источник, профиль, версии и снимок</small>
                  </summary>
                  <div className={styles.provenanceBody}>
                    <dl className={styles.provenanceGrid}>
                      <div><dt>Run ID</dt><dd><code>{run.runId}</code></dd></div>
                      <div><dt>Project ID</dt><dd><code>{run.projectId}</code></dd></div>
                      <div><dt>SHA-256 источника</dt><dd><code>{run.sourceSha256}</code></dd></div>
                      <div><dt>Состояние источника</dt><dd>{pushMachineValueLabel(run.sourceState)}</dd></div>
                      <div><dt>Хранение до</dt><dd>{formatDate(run.retentionDeadline)}</dd></div>
                      <div><dt>Версия решения</dt><dd>{run.decisionVersion}</dd></div>
                      <div><dt>Версия профиля</dt><dd>{run.evaluatorPlan?.profileVersion ?? 'Нет данных'}</dd></div>
                      <div><dt>Evaluators в плане</dt><dd>{run.evaluatorPlan?.bindings.length ?? 'Нет данных'}</dd></div>
                      <div><dt>Digest плана</dt><dd><code>{run.evaluatorPlan?.executionPlanDigest ?? 'Нет данных'}</code></dd></div>
                      <div><dt>Обновлён</dt><dd>{formatDate(run.updatedAt)}</dd></div>
                      <div><dt>Завершён</dt><dd>{formatDate(run.completedAt)}</dd></div>
                      <div><dt>Снимок метрик</dt><dd>{dashboardIsTrusted && dashboardQuery.data ? formatDate(dashboardQuery.data.generatedAt) : 'Нет данных'}</dd></div>
                    </dl>

                    {run.evaluatorPlan && (
                      <details className={styles.details}>
                        <summary>
                          Закреплённый набор evaluators · {run.evaluatorPlan.bindings.length.toLocaleString('ru-RU')}
                        </summary>
                        <div className={styles.detailsBody}>
                          <ul className={styles.signalList}>
                            {run.evaluatorPlan.bindings.map(binding => (
                              <li key={binding.evaluatorVersionId} className={styles.signalItem}>
                                <div className={styles.signalIdentity}>
                                  <strong>{binding.evaluatorCode}</strong>
                                  <span>{binding.familyCode} · {pushMachineValueLabel(binding.taskType)}</span>
                                </div>
                                <span className={styles.signalValue}>v{binding.evaluatorVersion}</span>
                              </li>
                            ))}
                          </ul>
                        </div>
                      </details>
                    )}

                    <div className={styles.stateActions}>
                      <a
                        className={styles.sectionLink}
                        href={withProject(
                          buildPushQualityRunRoute({version: 'legacy', runId}),
                          projectId,
                          '#push-quality-section-comparison',
                        )}
                      >
                        Сравнение запусков и действия — в классической версии
                      </a>
                    </div>
                  </div>
                </details>
              </section>
            </>
          )}
        </div>
      </div>
    </PushQualitySectionShell>
  );
};
