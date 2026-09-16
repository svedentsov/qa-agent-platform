import {

  useMutation,
  useQuery,
} from '@tanstack/react-query';
import { ArrowLeft, ExternalLink } from 'lucide-react';
import React, {
  useCallback,
  useEffect,
  useMemo,
  useRef,
} from 'react';
import { useRouter } from '../../hooks/useRouter';
import type {
  PushEvaluatorQualityBaselineModeV1,
  PushEvaluatorQualityComparisonPurposeV1,
  PushEvaluatorQualityMetricCodeV1,
  PushEvaluatorQualityPreflightRequestV1,
  PushEvaluatorQualityRunScopeV1,
  PushEvaluatorQualityTruthPointV1,
} from './pushEvaluatorQualityApiContract.generated';
import type { PushEvaluatorQualityClient } from './pushEvaluatorQualityClient';
import {
  PUSH_EVALUATOR_QUALITY_FIXTURE_PROJECT_ID,
  type PushEvaluatorQualityFixtureScenario,
} from './pushEvaluatorQualityContractFixtures';
import { PushEvaluatorQualityComparisonPanel } from './PushEvaluatorQualityComparisonPanel';
import { PushEvaluatorQualityFixtureBanner } from './PushEvaluatorQualityFixtureBanner';
import { PushEvaluatorQualityMigrationNotice } from './PushEvaluatorQualityMigrationNotice';
import {
  formatPushEvaluatorQualityDateTime,
  PUSH_EVALUATOR_QUALITY_METRIC_LABELS,
  pushEvaluatorQualityHumanVerdictLabel,
  pushEvaluatorQualityRecommendationLabel,
  pushEvaluatorQualityRecommendationTone,
  pushEvaluatorQualityStatusLabel,
} from './pushEvaluatorQualityPresentation';
import { pushEvaluatorQualityKeys } from './pushEvaluatorQualityQueryKeys';
import type { PushEvaluatorQualityRuntime } from './pushEvaluatorQualityRuntime';
import { PushEvaluatorTimeline } from './PushEvaluatorTimeline';
import { PushQualityNavigationLink } from './PushQualityNavigationLink';
import {
  PushSemanticButton,
  PushButton,
  PushPageState,
  PushStatusBadge,
} from './PushQualityPlatformUi';
import { PushQualitySectionShell } from './PushQualitySectionShell';
import styles from './PushEvaluatorDetailWorkspace.module.css';

type EvaluatorDetailTab = 'quality' | 'definition' | 'versions';

export interface PushEvaluatorDetailWorkspaceProps {
  evaluatorCode: string;
  runtime: PushEvaluatorQualityRuntime;
  client: PushEvaluatorQualityClient;
  embedded?: boolean;
}

const baselineModeFromSearch = (
  search: string,
): PushEvaluatorQualityBaselineModeV1 => {
  const value = new URLSearchParams(search).get('draftBaselineMode');
  return ['PREVIOUS_APPROVED', 'GOLDEN_VERSION', 'MANUAL_RUN', 'SAVED_VERSION', 'NONE'].includes(value ?? '')
    ? value as PushEvaluatorQualityBaselineModeV1
    : 'PREVIOUS_APPROVED';
};

const tabFromSearch = (search: string): EvaluatorDetailTab => {
  const value = new URLSearchParams(search).get('tab');
  return value === 'definition' || value === 'versions' ? value : 'quality';
};

const purposeFromSearch = (search: string): PushEvaluatorQualityComparisonPurposeV1 => (
  new URLSearchParams(search).get('draftPurpose') === 'EXPLORATORY'
    ? 'EXPLORATORY'
    : 'APPROVAL'
);

const metricFromSearch = (search: string): PushEvaluatorQualityMetricCodeV1 => {
  const value = new URLSearchParams(search).get('metric');
  return value && Object.prototype.hasOwnProperty.call(
    PUSH_EVALUATOR_QUALITY_METRIC_LABELS,
    value,
  ) ? value as PushEvaluatorQualityMetricCodeV1 : 'F1';
};

const runScopeFromSearch = (search: string): PushEvaluatorQualityRunScopeV1 => {
  const value = new URLSearchParams(search).get('runScope');
  return value === 'all' || value === 'corrections' ? value : 'batch';
};

const errorText = (error: unknown, fallback: string): string => (
  error instanceof Error && error.message ? error.message : fallback
);

const commandKey = (scope: string): string => {
  const random = globalThis.crypto?.randomUUID?.() ?? `${Date.now()}-${scope}`;
  return `eqd-early-ui-${scope}-${random}`;
};

const compactDigest = (value: string): string => `${value.slice(0, 8)}…${value.slice(-6)}`;

export const PushEvaluatorDetailWorkspace: React.FC<
PushEvaluatorDetailWorkspaceProps
> = ({ client, evaluatorCode, runtime, embedded = false }) => {
  const { navigate, pathname, replace, search } = useRouter();
  const parameters = useMemo(() => new URLSearchParams(search), [search]);
  const requestedProjectId = parameters.get('projectId') ?? '';
  const projectId = requestedProjectId
    || (runtime.fixtureMode ? PUSH_EVALUATOR_QUALITY_FIXTURE_PROJECT_ID : '');
  const tab = tabFromSearch(search);
  const baselineMode = baselineModeFromSearch(search);
  const purpose = purposeFromSearch(search);
  const metric = metricFromSearch(search);
  const runScope = runScopeFromSearch(search);
  const scenario = runtime.fixtureMode ? runtime.fixtureScenario : null;
  const createAttempt = useRef<{ fingerprint: string; key: string } | null>(null);

  const evaluatorQuery = useQuery({
    queryKey: pushEvaluatorQualityKeys.evaluator({
      projectId,
      evaluatorCode,
      windowDays: Number(parameters.get('windowDays') ?? 30),
      runScope,
      metric,
    }, scenario),
    queryFn: ({ signal }) => client.getEvaluatorQuality({
      projectId,
      evaluatorCode,
      windowDays: Number(parameters.get('windowDays') ?? 30),
      runScope,
      metric,
    }, { signal }),
    enabled: Boolean(projectId),
    retry: false,
  });

  const detail = evaluatorQuery.data;
  const requestedBaselineSelectorId = parameters.get('draftBaselineSelectorId');
  const selectedBaseline = detail?.baselineOptions.find(option => (
    option.mode === baselineMode
    && option.selectorId === requestedBaselineSelectorId
  )) ?? detail?.baselineOptions.find(option => option.mode === baselineMode)
    ?? detail?.baselineOptions[0];
  const effectiveBaselineMode = selectedBaseline?.mode ?? baselineMode;
  const baselineSelectorId = selectedBaseline?.selectorId ?? '';
  const candidateVersionId = parameters.get('draftCandidateVersionId')
    ?? detail?.candidateOptions[0]?.versionId
    ?? '';
  const policyVersionId = parameters.get('policyVersionId')
    ?? detail?.policyOptions[0]?.policyVersionId
    ?? '';

  const replaceParameters = useCallback((updates: Record<string, string | null>) => {
    const next = new URLSearchParams(search);
    Object.entries(updates).forEach(([name, value]) => {
      if (value) next.set(name, value);
      else next.delete(name);
    });
    replace(`${pathname}?${next}`);
  }, [pathname, replace, search]);

  useEffect(() => {
    if (!runtime.fixtureMode || requestedProjectId) return;
    replaceParameters({ projectId });
  }, [projectId, replaceParameters, requestedProjectId, runtime.fixtureMode]);

  const qualityContextParameters = () => {
    const query = new URLSearchParams({ projectId });
    ['windowDays', 'runScope', 'metric', 'q', 'changesOnly', 'operationalRunId'].forEach(name => {
      const value = parameters.get(name);
      if (value) query.set(name, value);
    });
    if (runtime.fixtureMode) query.set('fixtureScenario', runtime.fixtureScenario);
    return query;
  };

  const evidenceRevisions = useMemo(() => detail?.timeline
    .find((point): point is PushEvaluatorQualityTruthPointV1 => (
      point.pointKind === 'TRUTH_BASED_QUALITY'
    ))
    ?.sourceRevisions ?? [], [detail?.timeline]);

  const preflight = useMutation({
    mutationFn: async () => {
      if (!detail) throw new Error('Данные проверки ещё не загружены.');
      const golden = evidenceRevisions.find(item => item.source === 'GOLDEN');
      const production = evidenceRevisions.find(item => item.source === 'PRODUCTION');
      if (!golden || !production) {
        throw new Error(
          'Для предварительной проверки нужны версии эталонных и рабочих данных.',
        );
      }
      const baselineId = effectiveBaselineMode === 'NONE'
        ? null : selectedBaseline?.selectorId ?? null;
      const request: PushEvaluatorQualityPreflightRequestV1 = {
        type: effectiveBaselineMode === 'NONE' ? 'INITIAL_BASELINE' : 'PAIR',
        purpose,
        baselineMode: effectiveBaselineMode,
        baselineId,
        candidateVersionId,
        policyVersionId,
        goldenRevisionId: golden.revisionId,
        productionRevisionId: production.revisionId,
      };
      return client.preflightComparison({
        projectId,
        evaluatorCode,
      }, request);
    },
  });

  useEffect(() => {
    preflight.reset();
  // Reset an inspected preflight whenever its draft identity changes.
  // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [effectiveBaselineMode, baselineSelectorId, candidateVersionId, policyVersionId, purpose, runtime.fixtureScenario]);

  const createComparison = useMutation({
    mutationFn: async () => {
      if (!preflight.data) throw new Error('Сначала выполните предварительную проверку.');
      const fingerprint = preflight.data.preflightId;
      if (createAttempt.current?.fingerprint !== fingerprint) {
        createAttempt.current = {
          fingerprint,
          key: commandKey('create-comparison'),
        };
      }
      return client.createComparison({
        projectId,
        evaluatorCode,
      }, {
        preflightId: preflight.data.preflightId,
      }, {
        idempotencyKey: createAttempt.current.key,
      });
    },
    onSuccess: (accepted) => {
      createAttempt.current = null;
      const next = qualityContextParameters();
      navigate(
        `/ai-agent-testing/push-quality/evaluators/${encodeURIComponent(evaluatorCode)}`
        + `/quality-comparisons/${encodeURIComponent(accepted.comparisonId)}?${next}`,
      );
    },
  });

  useEffect(() => {
    createAttempt.current = null;
  }, [preflight.data?.preflightId]);

  const changeScenario = (nextScenario: PushEvaluatorQualityFixtureScenario) => {
    replaceParameters({ fixtureScenario: nextScenario });
  };

  const changeProject = (nextProjectId: string) => {
    replaceParameters({
      projectId: nextProjectId,
      draftBaselineMode: null,
      draftBaselineSelectorId: null,
      draftCandidateVersionId: null,
      policyVersionId: null,
    });
  };

  const matrixParameters = qualityContextParameters();
  matrixParameters.set('evaluator', evaluatorCode);
  const catalogParameters = new URLSearchParams({ projectId, peek: evaluatorCode });

  const Shell = embedded ? React.Fragment : PushQualitySectionShell;
  const shellProps = embedded ? {} : {
    activeSection: 'evaluators' as const, layout: 'detail-first' as const,
    title: 'Качество проверки', projectId, onProjectChange: changeProject,
  };
  return (
    <Shell
      {...shellProps as React.ComponentProps<typeof PushQualitySectionShell>}
    >
      <div className={styles.page} data-push-evaluator-quality-detail>
        {runtime.fixtureMode && (
          <PushEvaluatorQualityFixtureBanner
            scenario={runtime.fixtureScenario}
            onScenarioChange={changeScenario}
          />
        )}
        <PushEvaluatorQualityMigrationNotice />

        {evaluatorQuery.isPending && (
          <PushPageState
            kind="loading"
            title="Загружаем качество проверки"
            description="Собираем операционную динамику и качество по эталонным данным."
          />
        )}
        {evaluatorQuery.isError && (
          <PushPageState
            kind="error"
            title="Качество проверки недоступно"
            description={errorText(
              evaluatorQuery.error,
              'Не удалось загрузить сведения о качестве проверки.',
            )}
            actionLabel="Повторить"
            onAction={() => void evaluatorQuery.refetch()}
          />
        )}

        {detail && (
          <>
            {!embedded && <header className={styles.identity}>
              <PushQualityNavigationLink
                className={styles.backLink}
                href={`/ai-agent-testing/push-quality/check-matrix?${matrixParameters}`}
              >
                <ArrowLeft size={14} aria-hidden="true" />
                Матрица проверок
              </PushQualityNavigationLink>
              <div className={styles.titleRow}>
                <div>
                  <h1>{detail.evaluatorName}</h1>
                  <p>
                    <code>{detail.evaluatorCode}</code>
                    <span>{detail.familyCode}</span>
                  </p>
                </div>
                <div className={styles.versionBadges} aria-label="Закреплённые версии">
                  <PushStatusBadge tone="brand">Текущая v{detail.currentVersion.version}</PushStatusBadge>
                  {detail.approvedVersion && (
                    <PushStatusBadge tone="success">Одобрена v{detail.approvedVersion.version}</PushStatusBadge>
                  )}
                  {detail.goldenVersion && (
                    <PushStatusBadge tone="informative">Эталонная v{detail.goldenVersion.version}</PushStatusBadge>
                  )}
                </div>
              </div>
              <dl className={styles.identityFacts}>
                <div><dt>Текущий артефакт</dt><dd><code>{compactDigest(detail.currentVersion.artifactDigest)}</code></dd></div>
                <div><dt>Последний снимок</dt><dd>{formatPushEvaluatorQualityDateTime(detail.asOf)}</dd></div>
                <div><dt>Версия представления</dt><dd>v{detail.readModelVersion}</dd></div>
              </dl>
            </header>}

            {!embedded && <nav className={styles.tabs} aria-label="Разделы проверки" role="tablist">
              {([
                ['quality', 'Качество'],
                ['definition', 'Определение'],
                ['versions', 'Версии'],
              ] as const).map(([value, label]) => (
                <PushSemanticButton
                  key={value}
                  type="button"
                  role="tab"
                  aria-selected={tab === value}
                  onClick={() => replaceParameters({ tab: value === 'quality' ? null : value })}
                >
                  {label}
                </PushSemanticButton>
              ))}
            </nav>}

            {tab === 'quality' && (
              <div className={styles.qualityLayout}>
                <main className={styles.qualityMain}>
                  <PushEvaluatorTimeline
                    evaluatorCode={detail.evaluatorCode}
                    projectId={projectId}
                    metric={metric}
                    selectedOperationalRunId={parameters.get('operationalRunId') ?? undefined}
                    fixtureScenario={runtime.fixtureMode ? runtime.fixtureScenario : undefined}
                    contextQuery={qualityContextParameters().toString()}
                    points={detail.timeline}
                  />
                  <section className={styles.history} aria-labelledby="comparison-history-title">
                    <div className={styles.sectionHeading}>
                      <div>
                        <h2 id="comparison-history-title">История сравнений</h2>
                        <p>Каждая строка — неизменяемое сравнение, пригодное для решения и ссылки.</p>
                      </div>
                    </div>
                    {detail.comparisons.length === 0 ? (
                      <p className={styles.emptyHistory}>
                        Сравнений ещё нет. Подготовьте первую базовую версию в панели справа.
                      </p>
                    ) : (
                      <div className={styles.historyTableScroll}>
                        <table>
                          <thead>
                            <tr>
                              <th>Создано</th>
                              <th>Версии</th>
                              <th>Состояние</th>
                              <th>Рекомендация</th>
                              <th>Вердикт</th>
                              <th aria-label="Открыть" />
                            </tr>
                          </thead>
                          <tbody>
                            {detail.comparisons.map(comparison => {
                              const query = qualityContextParameters();
                              const href = `/ai-agent-testing/push-quality/evaluators/${encodeURIComponent(detail.evaluatorCode)}`
                                + `/quality-comparisons/${encodeURIComponent(comparison.comparisonId)}?${query}`;
                              return (
                                <tr key={comparison.comparisonId}>
                                  <td>{formatPushEvaluatorQualityDateTime(comparison.createdAt)}</td>
                                  <td>{comparison.baseline ? `v${comparison.baseline.version} → ` : 'первый → '}v{comparison.candidate.version}</td>
                                  <td>{pushEvaluatorQualityStatusLabel(comparison.status)}</td>
                                  <td>
                                    <PushStatusBadge tone={pushEvaluatorQualityRecommendationTone(comparison.recommendation)}>
                                      {pushEvaluatorQualityRecommendationLabel(comparison.recommendation)}
                                    </PushStatusBadge>
                                  </td>
                                  <td>{comparison.humanDecision
                                    ? pushEvaluatorQualityHumanVerdictLabel(comparison.humanDecision.verdict)
                                    : 'Не вынесен'}</td>
                                  <td>
                                    <PushQualityNavigationLink
                                      className={styles.openComparison}
                                      href={href}
                                      aria-label={`Открыть сравнение ${comparison.comparisonId}`}
                                    >
                                      <ExternalLink size={14} aria-hidden="true" />
                                    </PushQualityNavigationLink>
                                  </td>
                                </tr>
                              );
                            })}
                          </tbody>
                        </table>
                      </div>
                    )}
                  </section>
                </main>
                <PushEvaluatorQualityComparisonPanel
                  detail={detail}
                  baselineMode={effectiveBaselineMode}
                  baselineSelectorId={baselineSelectorId}
                  purpose={purpose}
                  candidateVersionId={candidateVersionId}
                  policyVersionId={policyVersionId}
                  preflight={preflight.data ?? null}
                  preflightPending={preflight.isPending}
                  preflightError={preflight.isError
                    ? errorText(preflight.error, 'Предварительная проверка завершилась ошибкой.')
                    : ''}
                  createPending={createComparison.isPending}
                  createError={createComparison.isError
                    ? errorText(createComparison.error, 'Сравнение не создано.')
                    : ''}
                  onBaselineChange={(mode, selectorId) => replaceParameters({
                    draftBaselineMode: mode,
                    draftBaselineSelectorId: selectorId,
                  })}
                  onCandidateVersionChange={value => replaceParameters({ draftCandidateVersionId: value })}
                  onPurposeChange={value => replaceParameters({
                    draftPurpose: value === 'APPROVAL' ? null : value,
                  })}
                  onPolicyVersionChange={value => replaceParameters({ policyVersionId: value })}
                  onPreflight={() => preflight.mutate()}
                  onCreate={() => createComparison.mutate()}
                />
              </div>
            )}

            {tab === 'definition' && (
              <section className={styles.singleTab} aria-labelledby="definition-tab-title">
                <h2 id="definition-tab-title">Определение проверки</h2>
                <p>
                  Этот экран не копирует определение проверки. Канонический редактор
                  и сравнение версий остаются в каталоге проверок.
                </p>
                <dl className={styles.definitionFacts}>
                  <div><dt>Код</dt><dd><code>{detail.evaluatorCode}</code></dd></div>
                  <div><dt>Семейство</dt><dd>{detail.familyCode}</dd></div>
                  <div><dt>Текущая версия</dt><dd>{detail.currentVersion.label}</dd></div>
                  <div><dt>Контрольная сумма артефакта</dt><dd><code>{detail.currentVersion.artifactDigest}</code></dd></div>
                </dl>
                <PushButton
                  as="a"
                  appearance="secondary"
                  href={`/ai-agent-testing/push-quality/evaluators?${catalogParameters}`}
                  icon={<ExternalLink />}
                >
                  Открыть определение в каталоге
                </PushButton>
              </section>
            )}

            {tab === 'versions' && (
              <section className={styles.singleTab} aria-labelledby="versions-tab-title">
                <h2 id="versions-tab-title">Версии, доступные для гипотез</h2>
                <p>
                  Выбор версии сам по себе ничего не запускает. Точная версия
                  закрепляется только при предварительной проверке и в неизменяемом сравнении.
                </p>
                <div className={styles.versionList}>
                  {[
                    ...detail.baselineOptions.flatMap(option => (
                      option.version ? [option.version] : []
                    )),
                    ...detail.candidateOptions,
                  ]
                    .filter((item, index, all) => all.findIndex(candidate => candidate.versionId === item.versionId) === index)
                    .map(item => (
                      <div key={item.versionId}>
                        <strong>{item.label}</strong>
                        <code>{item.versionId}</code>
                        <span>{compactDigest(item.artifactDigest)}</span>
                      </div>
                    ))}
                </div>
              </section>
            )}
          </>
        )}
      </div>
    </Shell>
  );
};

export default PushEvaluatorDetailWorkspace;
