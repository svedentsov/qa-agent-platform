import {
  useInfiniteQuery,
  useMutation,
  useQuery,
} from '@tanstack/react-query';
import {
  ArrowLeft, ExternalLink, RefreshCw, RotateCcw, XCircle,
} from 'lucide-react';
import React, {
  useEffect,
  useMemo,
  useRef,
  useState,
} from 'react';
import { useRouter } from '../../hooks/useRouter';
import type {
  PushEvaluatorQualityHumanVerdictV1,
  PushEvaluatorQualityMetricCodeV1,
  PushEvaluatorQualityMetricEstimateV2,
  PushEvaluatorQualityTransitionV1,
} from './pushEvaluatorQualityApiContract.generated';
import type { PushEvaluatorQualityClient } from './pushEvaluatorQualityClient';
import {
  PUSH_EVALUATOR_QUALITY_FIXTURE_BATCH_ID,
  PUSH_EVALUATOR_QUALITY_FIXTURE_PROJECT_ID,
  type PushEvaluatorQualityFixtureScenario,
} from './pushEvaluatorQualityContractFixtures';
import { PushEvaluatorDecisionPanel } from './PushEvaluatorDecisionPanel';
import { PushEvaluatorQualityFixtureBanner } from './PushEvaluatorQualityFixtureBanner';
import { PushEvaluatorQualityMigrationNotice } from './PushEvaluatorQualityMigrationNotice';
import {
  formatPushEvaluatorQualityDateTime,
  formatPushEvaluatorQualityMetric,
  PUSH_EVALUATOR_QUALITY_METRIC_LABELS,
  pushEvaluatorQualityCostStatusLabel,
  pushEvaluatorQualityEvidenceSourceLabel,
  pushEvaluatorQualityHumanVerdictLabel,
  pushEvaluatorQualityOracleAuthorityLabel,
  pushEvaluatorQualityReasonLabel,
  pushEvaluatorQualityRecommendationLabel,
  pushEvaluatorQualityRecommendationTone,
  pushEvaluatorQualityStatusLabel,
  pushEvaluatorQualityTechnicalGateStatusLabel,
} from './pushEvaluatorQualityPresentation';
import { pushEvaluatorQualityKeys } from './pushEvaluatorQualityQueryKeys';
import type { PushEvaluatorQualityRuntime } from './pushEvaluatorQualityRuntime';
import { PushQualityNavigationLink } from './PushQualityNavigationLink';
import {
  PushButton,
  PushFeedbackBanner,
  PushField,
  PushPageState,
  PushSelect,
  PushStatusBadge,
} from './PushQualityPlatformUi';
import { PushQualitySectionShell } from './PushQualitySectionShell';
import styles from './PushEvaluatorQualityComparisonWorkspace.module.css';

export interface PushEvaluatorQualityComparisonWorkspaceProps {
  evaluatorCode: string;
  comparisonId: string;
  runtime: PushEvaluatorQualityRuntime;
  client: PushEvaluatorQualityClient;
}

const IMPORTANT_METRICS: PushEvaluatorQualityMetricCodeV1[] = [
  'ACCURACY',
  'F1',
  'FALSE_POSITIVE_RATE',
  'FALSE_NEGATIVE_RATE',
  'MANUAL_AGREEMENT',
  'COVERAGE',
  'DECISION_COVERAGE',
  'ABSTAIN_RATE',
  'ERROR_RATE',
  'LATENCY_P95_MS',
  'INPUT_TOKENS',
  'COST',
];

const errorText = (error: unknown, fallback: string): string => (
  error instanceof Error && error.message ? error.message : fallback
);

const commandKey = (scope = 'decision'): string => (
  `eqd-early-ui-${scope}-${globalThis.crypto?.randomUUID?.() ?? Date.now()}`
);

const metricByCode = (
  metrics: PushEvaluatorQualityMetricEstimateV2[],
  code: PushEvaluatorQualityMetricCodeV1,
) => metrics.find(metric => metric.code === code);

const formatDelta = (value: number | null | undefined, unit: string): string => {
  if (value == null || !Number.isFinite(value)) return '—';
  const sign = value > 0 ? '+' : value < 0 ? '−' : '';
  const magnitude = Math.abs(value);
  if (unit === 'ratio') {
    return `${sign}${new Intl.NumberFormat('ru-RU', {
      style: 'percent',
      maximumFractionDigits: 1,
    }).format(magnitude)}`;
  }
  return `${sign}${new Intl.NumberFormat('ru-RU', {
    maximumFractionDigits: 2,
  }).format(magnitude)}`;
};

const formatDesignEffectiveSampleSize = (value: number | null | undefined): string => (
  value == null || !Number.isFinite(value)
    ? '—'
    : new Intl.NumberFormat('ru-RU', { maximumFractionDigits: 2 }).format(value)
);

const formatOutcomeDuration = (milliseconds: number): string => {
  if (milliseconds < 1_000) return `${milliseconds} мс`;
  const seconds = Math.round(milliseconds / 1_000);
  if (seconds < 60) return `${seconds} с`;
  const minutes = Math.floor(seconds / 60);
  const remainder = seconds % 60;
  return remainder === 0 ? `${minutes} мин` : `${minutes} мин ${remainder} с`;
};

const formatAttributedCost = (
  value: number | null | undefined,
  currency: string | null | undefined,
): string => (
  value == null || !Number.isFinite(value) || !currency
    ? 'Нет точной оценки'
    : `${new Intl.NumberFormat('ru-RU', {
      minimumFractionDigits: 2,
      maximumFractionDigits: 6,
    }).format(value)} ${currency}`
);

const transitionLabel = (value: PushEvaluatorQualityTransitionV1): string => ({
  TRUE_POSITIVE: 'Истинно-положительный',
  FALSE_POSITIVE: 'Ложноположительный',
  TRUE_NEGATIVE: 'Истинно-отрицательный',
  FALSE_NEGATIVE: 'Ложноотрицательный',
  ABSTAINED: 'Без решения',
  REGRESSION: 'Регрессия',
  IMPROVEMENT: 'Улучшение',
  UNCHANGED_CORRECT: 'Верно в обеих',
  UNCHANGED_INCORRECT: 'Ошибка в обеих',
  MISSING: 'Пропуск',
  ERROR: 'Ошибка запуска',
}[value]);

export const PushEvaluatorQualityComparisonWorkspace: React.FC<
PushEvaluatorQualityComparisonWorkspaceProps
> = ({ client, comparisonId, evaluatorCode, runtime }) => {
  const { pathname, replace, search } = useRouter();
  const parameters = useMemo(() => new URLSearchParams(search), [search]);
  const requestedProjectId = parameters.get('projectId') ?? '';
  const projectId = requestedProjectId
    || (runtime.fixtureMode ? PUSH_EVALUATOR_QUALITY_FIXTURE_PROJECT_ID : '');
  const scenario = runtime.fixtureMode ? runtime.fixtureScenario : null;
  const transition = parameters.get('transition') as PushEvaluatorQualityTransitionV1 | null;
  const [committedMessage, setCommittedMessage] = useState('');
  const [expectedReadModelVersion, setExpectedReadModelVersion] = useState<number | null>(null);
  const [fixtureEvidenceItemId, setFixtureEvidenceItemId] = useState<string | null>(null);
  const fixtureEvidenceRef = useRef<HTMLElement>(null);
  const decisionAttempt = useRef<{ fingerprint: string; key: string } | null>(null);
  const cancelAttempt = useRef<string | null>(null);
  const retryAttempt = useRef<string | null>(null);

  const query = { projectId, evaluatorCode, comparisonId };
  const comparison = useQuery({
    queryKey: pushEvaluatorQualityKeys.comparison(
      projectId,
      evaluatorCode,
      comparisonId,
      scenario,
    ),
    queryFn: ({ signal }) => client.getComparison(query, { signal }),
    enabled: Boolean(projectId && evaluatorCode && comparisonId),
    retry: false,
    refetchInterval: expectedReadModelVersion == null ? false : 1_000,
  });
  useEffect(() => {
    if (expectedReadModelVersion == null) return;
    if ((comparison.data?.readModelVersion ?? 0) >= expectedReadModelVersion) {
      setExpectedReadModelVersion(null);
    }
  }, [comparison.data?.readModelVersion, expectedReadModelVersion]);
  const canViewOracleRows = comparison.data?.capabilities.canViewOracleRows === true;
  const itemLimit = runtime.fixtureScenario === 'large-evidence' ? 40 : 50;
  const items = useInfiniteQuery({
    queryKey: pushEvaluatorQualityKeys.items({
      ...query,
      transition: canViewOracleRows ? transition ?? undefined : undefined,
      limit: itemLimit,
    }, scenario),
    queryFn: ({ pageParam, signal }) => client.listComparisonItems({
      ...query,
      transition: canViewOracleRows ? transition ?? undefined : undefined,
      cursor: pageParam ?? undefined,
      limit: itemLimit,
    }, { signal }),
    initialPageParam: null as string | null,
    getNextPageParam: lastPage => lastPage.hasMore
      ? lastPage.nextCursor ?? undefined
      : undefined,
    enabled: comparison.isSuccess,
    retry: false,
  });
  const itemPages = items.data?.pages ?? [];
  const visibleItems = itemPages.flatMap(page => page.items);
  const firstItemPage = itemPages[0];
  const lastItemPage = itemPages[itemPages.length - 1];
  const selectedFixtureEvidence = runtime.fixtureMode && fixtureEvidenceItemId
    ? visibleItems.find(item => item.itemId === fixtureEvidenceItemId) ?? null
    : null;

  useEffect(() => {
    if (!selectedFixtureEvidence) return;
    fixtureEvidenceRef.current?.focus();
    fixtureEvidenceRef.current?.scrollIntoView?.({ block: 'nearest' });
  }, [selectedFixtureEvidence]);

  const decision = useMutation({
    mutationFn: ({ verdict, rationale }: {
      verdict: PushEvaluatorQualityHumanVerdictV1;
      rationale: string;
    }) => {
      if (!comparison.data) throw new Error('Сравнение ещё не загружено.');
      if (!comparison.data.summary.recommendation
        || !comparison.data.summary.contentHash) {
        throw new Error('Снимок рекомендации ещё не готов к решению.');
      }
      const fingerprint = [
        comparison.data.summary.contentHash,
        verdict,
        rationale,
      ].join(':');
      const attempt = decisionAttempt.current?.fingerprint === fingerprint
        ? decisionAttempt.current
        : { fingerprint, key: commandKey() };
      decisionAttempt.current = attempt;
      return client.submitDecision(query, {
        verdict,
        rationale,
        recommendationSnapshot: comparison.data.summary.recommendation,
        contentHash: comparison.data.summary.contentHash,
      }, {
        idempotencyKey: attempt.key,
        ifMatch: comparison.data.summary.contentHash,
      });
    },
    onSuccess: async (result) => {
      decisionAttempt.current = null;
      setExpectedReadModelVersion(result.expectedReadModelVersion);
      setCommittedMessage(
        `Событие ${result.eventId.slice(0, 8)} записано. Список обновляется до версии представления v${result.expectedReadModelVersion}.`,
      );
      await comparison.refetch();
    },
  });

  const cancelComparison = useMutation({
    mutationFn: () => client.cancelComparison(query, {
      idempotencyKey: cancelAttempt.current
        ?? (cancelAttempt.current = commandKey('cancel')),
    }),
    onSuccess: async (receipt) => {
      cancelAttempt.current = null;
      setCommittedMessage(
        `Отмена принята: остановлено незавершённых заданий — ${receipt.slotsChanged}.`,
      );
      await comparison.refetch();
    },
  });

  const retryComparison = useMutation({
    mutationFn: () => client.retryComparison(query, {
      idempotencyKey: retryAttempt.current
        ?? (retryAttempt.current = commandKey('retry')),
    }),
    onSuccess: async (receipt) => {
      retryAttempt.current = null;
      setCommittedMessage(
        `Повтор принят: переиспользовано завершённых заданий — ${receipt.completedSlotsReused}.`,
      );
      await comparison.refetch();
    },
  });

  const replaceParameters = (updates: Record<string, string | null>) => {
    const next = new URLSearchParams(search);
    Object.entries(updates).forEach(([name, value]) => {
      if (value) next.set(name, value);
      else next.delete(name);
    });
    replace(`${pathname}?${next}`);
  };

  const changeScenario = (nextScenario: PushEvaluatorQualityFixtureScenario) => {
    setCommittedMessage('');
    setExpectedReadModelVersion(null);
    setFixtureEvidenceItemId(null);
    decisionAttempt.current = null;
    cancelAttempt.current = null;
    retryAttempt.current = null;
    decision.reset();
    cancelComparison.reset();
    retryComparison.reset();
    replaceParameters({ fixtureScenario: nextScenario });
  };

  const detail = comparison.data;
  const projectionPending = detail?.summary.projectionPending === true
    || (expectedReadModelVersion != null
      && (detail?.readModelVersion ?? 0) < expectedReadModelVersion);
  const evaluatorQuery = new URLSearchParams({ projectId });
  ['windowDays', 'runScope', 'metric', 'q', 'changesOnly', 'operationalRunId'].forEach(name => {
    const value = parameters.get(name);
    if (value) evaluatorQuery.set(name, value);
  });
  if (runtime.fixtureMode) evaluatorQuery.set('fixtureScenario', runtime.fixtureScenario);
  const annotationQuery = new URLSearchParams({ projectId });
  annotationQuery.set('evaluatorCode', evaluatorCode);
  annotationQuery.set('comparisonId', comparisonId);
  if (runtime.fixtureMode) annotationQuery.set('fixtureScenario', runtime.fixtureScenario);
  const annotationHref = runtime.fixtureMode
    ? `/ai-agent-testing/push-quality/annotation-batches/${PUSH_EVALUATOR_QUALITY_FIXTURE_BATCH_ID}?${annotationQuery}`
    : `/ai-agent-testing/push-quality/annotation-batches?${annotationQuery}`;

  return (
    <PushQualitySectionShell
      activeSection="evaluators"
      layout="detail-first"
      title="Сравнение качества"
      projectId={projectId}
      onProjectChange={nextProjectId => replaceParameters({ projectId: nextProjectId })}
    >
      <div className={styles.page} data-push-evaluator-quality-comparison>
        {runtime.fixtureMode && (
          <PushEvaluatorQualityFixtureBanner
            scenario={runtime.fixtureScenario}
            onScenarioChange={changeScenario}
          />
        )}
        <PushEvaluatorQualityMigrationNotice />

        {comparison.isPending && (
          <PushPageState
            kind="loading"
            title="Загружаем сравнение"
            description="Проверяем происхождение, готовность и доказательства."
          />
        )}
        {comparison.isError && (
          <PushPageState
            kind="error"
            title="Сравнение недоступно"
            description={errorText(comparison.error, 'Не удалось загрузить сравнение.')}
            actionLabel="Повторить"
            onAction={() => void comparison.refetch()}
          />
        )}

        {detail && (
          <>
            <header className={styles.header}>
              <PushQualityNavigationLink
                className={styles.backLink}
                href={`/ai-agent-testing/push-quality/evaluators/${encodeURIComponent(evaluatorCode)}?${evaluatorQuery}`}
              >
                <ArrowLeft size={14} aria-hidden="true" />
                {detail.evaluatorName}
              </PushQualityNavigationLink>
              <div className={styles.titleRow}>
                <div>
                  <h1>
                    {detail.summary.type === 'PAIR' ? 'Сравнение версий' : 'Первая базовая версия'}
                  </h1>
                  <p>
                    <code>{detail.summary.comparisonId}</code>
                    <span>{detail.summary.purpose === 'APPROVAL'
                      ? 'Для решения о выпуске'
                      : 'Исследовательское'}</span>
                  </p>
                </div>
                <div className={styles.statuses}>
                  <PushStatusBadge tone={detail.summary.status === 'READY' ? 'success'
                    : detail.summary.status === 'STALE' || detail.summary.status === 'FAILED' ? 'danger'
                      : 'warning'}>
                    {pushEvaluatorQualityStatusLabel(detail.summary.status)}
                  </PushStatusBadge>
                  <PushStatusBadge tone={pushEvaluatorQualityRecommendationTone(detail.summary.recommendation)}>
                    {pushEvaluatorQualityRecommendationLabel(detail.summary.recommendation)}
                  </PushStatusBadge>
                  {detail.summary.humanDecision && (
                    <PushStatusBadge tone="brand">
                      {pushEvaluatorQualityHumanVerdictLabel(detail.summary.humanDecision.verdict)}
                    </PushStatusBadge>
                  )}
                  {detail.capabilities.canCancelOrRetry
                    && [
                      'REQUESTED', 'VALIDATING', 'RUN_SLOTS_RESERVED',
                      'EVIDENCE_RUNS_QUEUED', 'EVIDENCE_RUNNING',
                      'OBSERVATIONS_PROJECTING', 'CALCULATING',
                    ].includes(detail.summary.status) && (
                      <PushButton
                        appearance="secondary"
                        icon={<XCircle />}
                        disabled={cancelComparison.isPending}
                        onClick={() => cancelComparison.mutate()}
                      >
                        {cancelComparison.isPending ? 'Отменяем…' : 'Отменить'}
                      </PushButton>
                    )}
                  {detail.capabilities.canCancelOrRetry
                    && detail.summary.status === 'FAILED' && (
                      <PushButton
                        appearance="secondary"
                        icon={<RotateCcw />}
                        disabled={retryComparison.isPending}
                        onClick={() => retryComparison.mutate()}
                      >
                        {retryComparison.isPending ? 'Повторяем…' : 'Повторить задания с ошибкой'}
                      </PushButton>
                    )}
                </div>
              </div>
              <dl className={styles.lineageStrip}>
                <div><dt>Базовая версия</dt><dd>{detail.summary.baseline?.label ?? 'Нет'}</dd></div>
                <div><dt>Проверяемая версия</dt><dd>{detail.summary.candidate.label}</dd></div>
                <div><dt>Политика</dt><dd><code>{detail.summary.policyVersionId.slice(0, 8)}</code></dd></div>
                <div><dt>Контрольная сумма содержимого</dt><dd><code>{detail.summary.contentHash}</code></dd></div>
                <div><dt>Снимок</dt><dd>{formatPushEvaluatorQualityDateTime(detail.asOf)}</dd></div>
              </dl>
            </header>

            {projectionPending && (
              <PushFeedbackBanner
                intent="info"
                className={styles.projectionBanner}
                title="Решение записано, список обновляется"
              >
                Записанное событие уже является источником истины; представление данных ещё обновляется.
              </PushFeedbackBanner>
            )}
            {(cancelComparison.isError || retryComparison.isError) && (
              <PushFeedbackBanner intent="error" title="Команда управления не выполнена">
                {errorText(
                  cancelComparison.error ?? retryComparison.error,
                  'Не удалось изменить состояние сравнения.',
                )}
              </PushFeedbackBanner>
            )}
            {committedMessage && !projectionPending && (
              <PushFeedbackBanner intent="info" title="Команда принята">
                {committedMessage}
              </PushFeedbackBanner>
            )}

            <main>
              <section className={styles.section} aria-labelledby="outcome-summary-title">
                <div className={styles.sectionHeading}>
                  <div>
                    <h2 id="outcome-summary-title">Итог на общих данных</h2>
                    <p>
                      Пропуски и ошибки не превращаются в нулевую оценку:
                      они исключены из изменения качества и показаны отдельно.
                    </p>
                  </div>
                  <span className={styles.costState}>
                    Всего строк: {detail.outcomes.totalCount}
                  </span>
                </div>
                {detail.outcomes.totalCount === 0 ? (
                  <PushFeedbackBanner
                    intent={detail.summary.status === 'READY' ? 'warning' : 'info'}
                    title={detail.summary.status === 'READY'
                      ? 'Недостаточно данных'
                      : 'Результат формируется'}
                  >
                    {detail.summary.status === 'READY'
                      ? 'В сравнении нет ни одной строки, поэтому качество не рассчитано.'
                      : 'Итоги появятся после выполнения и обработки общих версий данных и идентификаторов строк.'}
                  </PushFeedbackBanner>
                ) : (
                  <dl className={styles.outcomeGrid}>
                    <div>
                      <dt>{detail.summary.type === 'PAIR' ? 'Сопоставлено' : 'Обработано'}</dt>
                      <dd>{detail.outcomes.matchedCount}</dd>
                    </div>
                    {detail.summary.type === 'PAIR' && <>
                      <div data-outcome="regression">
                        <dt>Регрессии</dt>
                        <dd>{detail.outcomes.regressedCount}</dd>
                      </div>
                      <div data-outcome="improvement">
                        <dt>Улучшения</dt>
                        <dd>{detail.outcomes.improvedCount}</dd>
                      </div>
                      <div>
                        <dt>Без изменений</dt>
                        <dd>{detail.outcomes.unchangedCount}</dd>
                      </div>
                    </>}
                    <div data-outcome="excluded">
                      <dt>Исключено</dt>
                      <dd>{detail.outcomes.excludedCount}</dd>
                      <small>
                        Пропуски {detail.outcomes.missingCount}
                        {' · '}ошибки {detail.outcomes.errorCount}
                      </small>
                    </div>
                    <div>
                      <dt>Время</dt>
                      <dd>{formatOutcomeDuration(detail.outcomes.durationMs)}</dd>
                    </div>
                    <div>
                      <dt>Учтённая стоимость</dt>
                      <dd>{formatAttributedCost(
                        detail.outcomes.attributedCost,
                        detail.outcomes.currency,
                      )}</dd>
                    </div>
                  </dl>
                )}
              </section>

              <section className={styles.section} aria-labelledby="eligibility-title">
                <div className={styles.sectionHeading}>
                  <div>
                    <h2 id="eligibility-title">Готовность к сравнению</h2>
                    <p>Сопоставимость, достаточность разметки и обязательные технические проверки.</p>
                  </div>
                  <PushStatusBadge tone={detail.reasonCodes.length === 0 ? 'success'
                    : ['INCOMPARABLE', 'LABEL_QUALITY_BLOCKED', 'TECHNICAL_BLOCKED'].includes(detail.summary.recommendation) ? 'danger'
                      : 'warning'}>
                    {detail.summary.status === 'READY' ? 'Проверено' : pushEvaluatorQualityStatusLabel(detail.summary.status)}
                  </PushStatusBadge>
                </div>
                <div className={styles.eligibilityGrid}>
                  {detail.evidence.map(source => (
                    <article key={source.source} className={styles.sourceEligibility}>
                      <header>
                        <h3>Доказательства: {pushEvaluatorQualityEvidenceSourceLabel(source.source).toLocaleLowerCase('ru-RU')}</h3>
                        <PushStatusBadge tone={source.comparable ? 'success' : 'danger'}>
                          {source.comparable ? 'Сопоставимо' : 'Несопоставимо'}
                        </PushStatusBadge>
                      </header>
                      <dl>
                        <div><dt>Версия данных</dt><dd><code>{source.revision.revisionId}</code></dd></div>
                        <div><dt>Отпечаток состава</dt><dd><code>{source.revision.populationFingerprint}</code></dd></div>
                        <div><dt>Отпечаток выборки</dt><dd><code>{source.revision.samplingFingerprint}</code></dd></div>
                        <div>
                          <dt>Источник эталонной оценки</dt>
                          <dd>{pushEvaluatorQualityOracleAuthorityLabel(
                            source.revision.oracleAuthorityModel,
                          )}</dd>
                        </div>
                        <div><dt>Размечено</dt><dd>{source.revision.labeledCount}/{source.revision.targetCount}</dd></div>
                        <div>
                          <dt title="Эффективное число первичных единиц выборки с учётом страт и весов">
                            ESS по дизайну (PSU)
                          </dt>
                          <dd>{formatDesignEffectiveSampleSize(source.revision.effectiveSampleSize)}</dd>
                        </div>
                      </dl>
                      <ul className={styles.gates}>
                        {source.technicalGates.map(gate => (
                          <li key={gate.code}>
                            <span>{gate.label}</span>
                            <PushStatusBadge tone={gate.status === 'PASS' ? 'success'
                              : gate.status === 'BLOCK' ? 'danger'
                                : gate.status === 'WARN' ? 'warning' : 'neutral'}>
                              {pushEvaluatorQualityTechnicalGateStatusLabel(gate.status)}
                            </PushStatusBadge>
                          </li>
                        ))}
                      </ul>
                    </article>
                  ))}
                </div>
                {detail.reasonCodes.length > 0 && (
                  <ul className={styles.reasonCodes} aria-label="Причины рекомендации">
                    {detail.reasonCodes.map(reason => (
                      <li key={reason} title={reason}>{pushEvaluatorQualityReasonLabel(reason)}</li>
                    ))}
                  </ul>
                )}
              </section>

              <section className={styles.section} aria-labelledby="evidence-title">
                <div className={styles.sectionHeading}>
                  <div>
                    <h2 id="evidence-title">Доказательства</h2>
                    <p>Качество и техническое здоровье показаны по каждому источнику отдельно.</p>
                  </div>
                  <span className={styles.costState}>
                    Стоимость: {pushEvaluatorQualityCostStatusLabel(detail.costStatus)}
                  </span>
                </div>
                <div className={styles.evidenceTables}>
                  {detail.evidence.map(source => (
                    <div
                      key={source.source}
                      className={styles.metricTableScroll}
                      role="region"
                      aria-label={`Метрики: ${pushEvaluatorQualityEvidenceSourceLabel(source.source).toLocaleLowerCase('ru-RU')}`}
                      tabIndex={0}
                    >
                      <table>
                        <caption>{pushEvaluatorQualityEvidenceSourceLabel(source.source)}</caption>
                        <thead>
                          <tr>
                            <th>Метрика</th>
                            <th>Базовая версия</th>
                            <th>Проверяемая версия</th>
                            <th>Изменение</th>
                          </tr>
                        </thead>
                        <tbody>
                          {IMPORTANT_METRICS.map(code => {
                            const baselineMetric = metricByCode(source.baselineMetrics, code);
                            const candidateMetric = metricByCode(source.candidateMetrics, code);
                            const delta = source.deltas.find(value => value.code === code);
                            return (
                              <tr key={code}>
                                <th scope="row">{PUSH_EVALUATOR_QUALITY_METRIC_LABELS[code]}</th>
                                <td>{formatPushEvaluatorQualityMetric(baselineMetric)}</td>
                                <td data-metric-status={candidateMetric?.status ?? 'UNAVAILABLE'}>
                                  {formatPushEvaluatorQualityMetric(candidateMetric)}
                                </td>
                                <td>{delta && candidateMetric
                                  ? formatDelta(delta.value, candidateMetric.unit)
                                  : '—'}</td>
                              </tr>
                            );
                          })}
                        </tbody>
                      </table>
                    </div>
                  ))}
                </div>
              </section>

              <section className={styles.section} aria-labelledby="rows-title">
                <div className={styles.rowsHeading}>
                  <div className={styles.sectionHeading}>
                    <div>
                      <h2 id="rows-title">Строки и причины</h2>
                      <p>Ложноположительные и ложноотрицательные ответы, переходы, пропуски и ошибки с учётом прав доступа.</p>
                    </div>
                  </div>
                  <div className={styles.rowActions}>
                    {canViewOracleRows ? <PushField label="Переход">
                      <PushSelect
                        size="small"
                        value={transition ?? ''}
                        onChange={(_, data) => replaceParameters({ transition: data.value || null })}
                      >
                        <option value="">Все</option>
                        <option value="FALSE_POSITIVE">Ложноположительный</option>
                        <option value="FALSE_NEGATIVE">Ложноотрицательный</option>
                        <option value="REGRESSION">Регрессия</option>
                        <option value="IMPROVEMENT">Улучшение</option>
                        <option value="MISSING">Пропуск</option>
                        <option value="ERROR">Ошибка</option>
                      </PushSelect>
                    </PushField> : (
                      <span className={styles.costState}>
                        Эталонные классы скрыты политикой доступа
                      </span>
                    )}
                    <PushButton
                      as="a"
                      appearance="secondary"
                      icon={<ExternalLink />}
                      href={annotationHref}
                    >
                      Разметка
                    </PushButton>
                  </div>
                </div>
                {items.isPending && (
                  <PushPageState kind="loading" variant="compact" title="Загружаем строки…" />
                )}
                {items.isError && (
                  <PushFeedbackBanner intent="error" title="Строки временно недоступны">
                    <div className={styles.inlineError}>
                      <span>{errorText(items.error, 'Не удалось загрузить строки доказательств.')}</span>
                      <PushButton
                        appearance="transparent"
                        icon={<RefreshCw />}
                        onClick={() => void items.refetch()}
                      >
                        Повторить
                      </PushButton>
                    </div>
                  </PushFeedbackBanner>
                )}
                {items.data && visibleItems.length === 0 && (
                  <p className={styles.emptyRows}>Для выбранного перехода строк нет.</p>
                )}
                {visibleItems.length > 0 && (
                  <div
                    className={styles.rowsTableScroll}
                    role="region"
                    aria-label="Строки доказательств"
                    tabIndex={0}
                  >
                    <table>
                      <thead>
                        <tr>
                          <th>Источник</th>
                          <th>Строка</th>
                          {canViewOracleRows && <th>Переход</th>}
                          {canViewOracleRows && <th>Эталон</th>}
                          {canViewOracleRows && <th>Базовая версия</th>}
                          <th>Проверяемая версия</th>
                          <th>Причина</th>
                        </tr>
                      </thead>
                      <tbody>
                        {visibleItems.map(item => (
                          <tr key={item.itemId}>
                            <td>
                              {runtime.fixtureMode ? (
                                <PushButton
                                  appearance="transparent"
                                  className={`${styles.evidenceLink} ${styles.evidenceButton}`}
                                  aria-label={`Показать источник ${item.sourceRunId} в тестовом контуре`}
                                  onClick={() => setFixtureEvidenceItemId(item.itemId)}
                                >
                                  {pushEvaluatorQualityEvidenceSourceLabel(item.source)}
                                </PushButton>
                              ) : item.sourceRunHref ? (
                                <PushQualityNavigationLink
                                  className={styles.evidenceLink}
                                  href={item.sourceRunHref}
                                  aria-label={`Открыть исходный запуск ${item.sourceRunId}`}
                                >
                                  {pushEvaluatorQualityEvidenceSourceLabel(item.source)}
                                </PushQualityNavigationLink>
                              ) : pushEvaluatorQualityEvidenceSourceLabel(item.source)}
                            </td>
                            <td>
                              {runtime.fixtureMode ? (
                                <PushButton
                                  appearance="transparent"
                                  className={`${styles.evidenceLink} ${styles.evidenceButton}`}
                                  aria-label={`Показать доказательство строки ${item.sourceRowId}`}
                                  onClick={() => setFixtureEvidenceItemId(item.itemId)}
                                >
                                  {item.inputPreview}
                                </PushButton>
                              ) : item.evidenceHref ? (
                                <PushQualityNavigationLink
                                  className={styles.evidenceLink}
                                  href={item.evidenceHref}
                                  aria-label={`Открыть доказательство строки ${item.sourceRowId}`}
                                >
                                  {item.inputPreview}
                                </PushQualityNavigationLink>
                              ) : item.inputPreview}
                            </td>
                            {canViewOracleRows && <td>{item.evidenceKind === 'FULL_ORACLE_EVIDENCE'
                              ? transitionLabel(item.transition)
                              : 'Скрыто'}</td>}
                            {canViewOracleRows && <td>{item.evidenceKind === 'FULL_ORACLE_EVIDENCE' ? item.expected : 'Скрыто'}</td>}
                            {canViewOracleRows && <td>{item.evidenceKind === 'FULL_ORACLE_EVIDENCE' ? item.baselineOutput : 'Скрыто'}</td>}
                            <td>{item.candidateOutput}</td>
                            <td>{item.reason}</td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                )}
                {(itemPages.length > 1 || lastItemPage?.hasMore) && (
                  <div className={styles.paginationActions}>
                    <p className={styles.paginationNote} role="status">
                      Показано {visibleItems.length} из {firstItemPage?.totalItems ?? visibleItems.length}.
                    </p>
                    {lastItemPage?.hasMore && (
                      <PushButton
                        appearance="secondary"
                        disabled={!items.hasNextPage || items.isFetchingNextPage}
                        onClick={() => void items.fetchNextPage()}
                      >
                        {items.isFetchingNextPage ? 'Загружаем…' : 'Показать ещё'}
                      </PushButton>
                    )}
                  </div>
                )}
                {selectedFixtureEvidence && (
                  <section
                    ref={fixtureEvidenceRef}
                    id="fixture-evidence-preview"
                    className={styles.fixtureEvidencePreview}
                    aria-labelledby="fixture-evidence-preview-title"
                    tabIndex={-1}
                  >
                    <header className={styles.fixtureEvidenceHeader}>
                      <div>
                        <h3 id="fixture-evidence-preview-title">
                          {selectedFixtureEvidence.inputPreview}
                        </h3>
                        <p>Локальное доказательство для проверки интерфейса. Данные не сохраняются.</p>
                      </div>
                      <PushButton
                        appearance="transparent"
                        onClick={() => setFixtureEvidenceItemId(null)}
                      >
                        Закрыть
                      </PushButton>
                    </header>
                    <dl className={styles.fixtureEvidenceGrid}>
                      <div>
                        <dt>Источник</dt>
                        <dd>{pushEvaluatorQualityEvidenceSourceLabel(selectedFixtureEvidence.source)}</dd>
                      </div>
                      <div>
                        <dt>Запуск</dt>
                        <dd><code>{selectedFixtureEvidence.sourceRunId}</code></dd>
                      </div>
                      <div>
                        <dt>Строка</dt>
                        <dd><code>{selectedFixtureEvidence.sourceRowId}</code></dd>
                      </div>
                      <div>
                        <dt>Оценка строки</dt>
                        <dd><code>{selectedFixtureEvidence.rowEvaluationId ?? 'Нет'}</code></dd>
                      </div>
                      {selectedFixtureEvidence.evidenceKind === 'FULL_ORACLE_EVIDENCE' && (
                        <>
                          <div>
                            <dt>Переход</dt>
                            <dd>{transitionLabel(selectedFixtureEvidence.transition)}</dd>
                          </div>
                          <div>
                            <dt>Ожидалось</dt>
                            <dd>{selectedFixtureEvidence.expected}</dd>
                          </div>
                          <div>
                            <dt>Базовая версия</dt>
                            <dd>{selectedFixtureEvidence.baselineOutput ?? 'Нет'}</dd>
                          </div>
                        </>
                      )}
                      <div>
                        <dt>Проверяемая версия</dt>
                        <dd>{selectedFixtureEvidence.candidateOutput}</dd>
                      </div>
                    </dl>
                    <div className={styles.fixtureEvidenceReason}>
                      <h4>Причина</h4>
                      <p>{selectedFixtureEvidence.reason}</p>
                    </div>
                    <div className={styles.fixtureEvidenceActions}>
                      <PushButton
                        as="a"
                        appearance="primary"
                        icon={<ExternalLink />}
                        href={annotationHref}
                      >
                        Открыть строку в разметке
                      </PushButton>
                    </div>
                  </section>
                )}
              </section>

              {detail.summary.status === 'READY'
                && detail.summary.purpose === 'EXPLORATORY' && (
                <PushFeedbackBanner
                  intent="info"
                  title="Исследовательское сравнение"
                >
                  Результаты доступны для анализа, но не изменяют одобренную базовую версию
                  и не принимают релизный вердикт.
                </PushFeedbackBanner>
              )}

              {detail.summary.status === 'READY'
                && detail.summary.purpose === 'APPROVAL'
                && detail.summary.recommendation
                && detail.summary.contentHash && (
                <PushEvaluatorDecisionPanel
                  recommendation={detail.summary.recommendation}
                  canDecide={detail.capabilities.canDecide}
                  canOverride={detail.capabilities.canOverride}
                  existingDecision={detail.summary.humanDecision}
                  pending={decision.isPending}
                  error={decision.isError
                    ? errorText(decision.error, 'Не удалось записать решение.')
                    : ''}
                  committedMessage={committedMessage}
                  onSubmit={(verdict, rationale) => decision.mutate({ verdict, rationale })}
                />
              )}
            </main>
          </>
        )}
      </div>
    </PushQualitySectionShell>
  );
};

export default PushEvaluatorQualityComparisonWorkspace;
