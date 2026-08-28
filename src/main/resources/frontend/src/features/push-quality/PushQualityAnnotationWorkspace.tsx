import { useMutation, useQuery } from '@tanstack/react-query';
import { ArrowLeft } from 'lucide-react';
import React, { useMemo, useState } from 'react';
import { useRouter } from '../../hooks/useRouter';
import type { PushEvaluatorQualityClient } from './pushEvaluatorQualityClient';
import {
  PUSH_EVALUATOR_QUALITY_FIXTURE_COMPARISON_ID,
  PUSH_EVALUATOR_QUALITY_FIXTURE_EVALUATOR_CODE,
  PUSH_EVALUATOR_QUALITY_FIXTURE_PROJECT_ID,
  type PushEvaluatorQualityFixtureScenario,
} from './pushEvaluatorQualityContractFixtures';
import { PushEvaluatorQualityFixtureBanner } from './PushEvaluatorQualityFixtureBanner';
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
  PushTextarea,
} from './PushQualityPlatformUi';
import { PushQualitySectionShell } from './PushQualitySectionShell';
import styles from './PushQualityAnnotationWorkspace.module.css';

export interface PushQualityAnnotationWorkspaceProps {
  batchId: string;
  runtime: PushEvaluatorQualityRuntime;
  client: PushEvaluatorQualityClient;
}

type AnnotationLabel = 'PASS' | 'FAIL' | 'ABSTAIN';

const errorText = (error: unknown, fallback: string): string => (
  error instanceof Error && error.message ? error.message : fallback
);

const modeLabel = (mode: string): string => ({
  REVIEWER_A: 'Разметчик A',
  REVIEWER_B: 'Разметчик B',
  ADJUDICATOR: 'Арбитр',
}[mode] ?? mode);

const formatVoteTime = (value: string): string => {
  const submittedAt = new Date(value);
  if (Number.isNaN(submittedAt.valueOf())) return 'Время недоступно';
  return new Intl.DateTimeFormat('ru-RU', {
    dateStyle: 'medium',
    timeStyle: 'short',
  }).format(submittedAt);
};

export const PushQualityAnnotationWorkspace: React.FC<
PushQualityAnnotationWorkspaceProps
> = ({ batchId, client, runtime }) => {
  const { pathname, replace, search } = useRouter();
  const parameters = useMemo(() => new URLSearchParams(search), [search]);
  const requestedProjectId = parameters.get('projectId') ?? '';
  const projectId = requestedProjectId
    || (runtime.fixtureMode ? PUSH_EVALUATOR_QUALITY_FIXTURE_PROJECT_ID : '');
  const scenario = runtime.fixtureMode ? runtime.fixtureScenario : null;
  const requestedMode = parameters.get('annotationMode') === 'ADJUDICATOR'
    ? 'ADJUDICATOR'
    : 'REVIEWER';
  const contextEvaluatorCode = parameters.get('evaluatorCode')
    || (runtime.fixtureMode ? PUSH_EVALUATOR_QUALITY_FIXTURE_EVALUATOR_CODE : '');
  const contextComparisonId = parameters.get('comparisonId')
    || (runtime.fixtureMode ? PUSH_EVALUATOR_QUALITY_FIXTURE_COMPARISON_ID : '');
  const goldenProgramId = parameters.get('goldenProgramId') ?? '';
  const [label, setLabel] = useState<AnnotationLabel>('PASS');
  const [rationale, setRationale] = useState('');
  const [notice, setNotice] = useState('');

  const assignment = useQuery({
    queryKey: pushEvaluatorQualityKeys.annotationAssignment(
      projectId,
      batchId,
      requestedMode,
      scenario,
    ),
    queryFn: ({ signal }) => client.getMyAnnotationAssignment(
      projectId,
      batchId,
      requestedMode,
      { signal },
    ),
    enabled: Boolean(projectId && batchId),
    retry: false,
  });
  const currentUnit = assignment.data?.units.find(unit => (
    unit.state !== 'VOTED' && unit.state !== 'ADJUDICATED'
  )) ?? assignment.data?.units[0];
  const primaryVotes = assignment.data?.mode === 'ADJUDICATOR'
    && assignment.data.blind === false
    ? currentUnit?.primaryVotes ?? []
    : [];
  const primaryVoteRoles = new Set(primaryVotes.map(vote => vote.role));
  const adjudicationContextValid = assignment.data?.mode !== 'ADJUDICATOR'
    || (currentUnit?.state === 'DISAGREEMENT'
      && primaryVotes.length === 2
      && primaryVoteRoles.size === 2
      && primaryVoteRoles.has('REVIEWER_A')
      && primaryVoteRoles.has('REVIEWER_B')
      && new Set(primaryVotes.map(vote => vote.label)).size === 2);

  const submit = useMutation({
    mutationFn: async () => {
      if (!assignment.data || !currentUnit) {
        throw new Error('Нет строки для разметки.');
      }
      if (!adjudicationContextValid) {
        throw new Error(
          'Решение арбитра заблокировано: нужны два неизменяемых расходящихся первичных голоса.',
        );
      }
      const context = {
        idempotencyKey: `eqd-annotation-${globalThis.crypto?.randomUUID?.() ?? Date.now()}`,
        ifMatch: String(assignment.data.assignmentRevision),
        leaseToken: assignment.data.leaseToken,
      };
      const request = { label, rationale: rationale.trim() };
      if (assignment.data.mode === 'ADJUDICATOR') {
        await client.submitAnnotationAdjudication(
          projectId,
          currentUnit.annotationUnitId,
          request,
          context,
        );
      } else {
        await client.submitAnnotationVote(
          projectId,
          currentUnit.annotationUnitId,
          request,
          context,
        );
      }
    },
    onSuccess: async () => {
      setNotice(assignment.data?.mode === 'ADJUDICATOR'
        ? 'Решение арбитра сохранено.'
        : 'Независимый голос сохранён.');
      setRationale('');
      await assignment.refetch();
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
    setNotice('');
    submit.reset();
    replaceParameters({ fixtureScenario: nextScenario });
  };

  const comparisonQuery = new URLSearchParams({ projectId });
  if (runtime.fixtureMode) comparisonQuery.set('fixtureScenario', runtime.fixtureScenario);
  const comparisonHref = goldenProgramId
    ? `/ai-agent-testing/push-quality/datasets/golden?${comparisonQuery}`
    : contextEvaluatorCode && contextComparisonId
    ? `/ai-agent-testing/push-quality/evaluators/${encodeURIComponent(contextEvaluatorCode)}`
      + `/quality-comparisons/${encodeURIComponent(contextComparisonId)}?${comparisonQuery}`
    : `/ai-agent-testing/push-quality/datasets?${comparisonQuery}`;

  return (
    <PushQualitySectionShell
      activeSection="datasets"
      layout="detail-first"
      title="Разметка качества"
      projectId={projectId}
      onProjectChange={nextProjectId => replaceParameters({ projectId: nextProjectId })}
    >
      <div className={styles.page} data-push-quality-annotation-workspace>
        {runtime.fixtureMode && (
          <PushEvaluatorQualityFixtureBanner
            scenario={runtime.fixtureScenario}
            onScenarioChange={changeScenario}
          />
        )}
        {assignment.isPending && (
          <PushPageState
            kind="loading"
            title="Получаем слепую очередь"
            description="Голос второго разметчика скрыт до передачи расхождения арбитру."
          />
        )}
        {assignment.isError && (
          <PushPageState
            kind="error"
            title="Очередь недоступна"
            description={errorText(assignment.error, 'Не удалось загрузить очередь разметки.')}
            actionLabel="Повторить"
            onAction={() => void assignment.refetch()}
          />
        )}
        {assignment.data && (
          <>
            <header className={styles.header}>
              <PushQualityNavigationLink
                className={styles.backLink}
                href={comparisonHref}
              >
                <ArrowLeft size={14} aria-hidden="true" />
                {goldenProgramId
                  ? 'Вернуться к Golden-программе'
                  : contextComparisonId ? 'Вернуться к сравнению' : 'Вернуться к наборам данных'}
              </PushQualityNavigationLink>
              <div className={styles.titleRow}>
                <div>
                  <h1>
                    {modeLabel(assignment.data.mode)} · {assignment.data.blind
                      ? 'слепая очередь'
                      : 'расхождения'}
                  </h1>
                  <p><code>{assignment.data.batchId}</code></p>
                </div>
                <div className={styles.headerStatuses}>
                  <PushStatusBadge tone={assignment.data.blind ? 'informative' : 'warning'}>
                    {assignment.data.blind ? 'Ответы скрыты' : 'Решение по расхождению'}
                  </PushStatusBadge>
                  <PushStatusBadge tone="neutral">
                    {assignment.data.progress}/{assignment.data.total}
                  </PushStatusBadge>
                </div>
              </div>
              {(runtime.fixtureMode
                || runtime.capabilities?.canAdjudicate
                || runtime.capabilities?.canAnnotate) && (
                <PushField label="Режим очереди">
                  <PushSelect
                    value={requestedMode}
                    disabled={submit.isPending}
                    onChange={(_, data) => replaceParameters({
                      annotationMode: String(data.value),
                    })}
                  >
                    {(runtime.fixtureMode || runtime.capabilities?.canAnnotate) && (
                      <option value="REVIEWER">Независимая разметка</option>
                    )}
                    {(runtime.fixtureMode || runtime.capabilities?.canAdjudicate) && (
                      <option value="ADJUDICATOR">Разрешение расхождений</option>
                    )}
                  </PushSelect>
                </PushField>
              )}
              <progress
                className={styles.progress}
                value={assignment.data.progress}
                max={Math.max(assignment.data.total, 1)}
                aria-label="Прогресс разметки"
              />
            </header>

            <main className={styles.workspace}>
              <section className={styles.queue} aria-labelledby="annotation-unit-title">
                <div className={styles.queueHeading}>
                  <div>
                    <h2 id="annotation-unit-title">Строка для решения</h2>
                    <p>
                      {assignment.data.blind
                        ? 'Ответ проверки и голос второго разметчика не показываются.'
                        : 'Есть расхождение двух независимых голосов; выберите итоговую эталонную метку.'}
                    </p>
                  </div>
                  {currentUnit && (
                    <PushStatusBadge tone={currentUnit.state === 'DISAGREEMENT' ? 'warning' : 'neutral'}>
                      {currentUnit.state}
                    </PushStatusBadge>
                  )}
                </div>
                {currentUnit ? (
                  <article className={styles.unit}>
                    <blockquote>{currentUnit.inputPreview}</blockquote>
                    <div>
                      <h3>Рубрика</h3>
                      <p>{currentUnit.rubric}</p>
                    </div>
                    <code>{currentUnit.annotationUnitId}</code>
                  </article>
                ) : (
                  <p className={styles.empty}>Очередь завершена.</p>
                )}
              </section>

              <aside className={styles.decision} aria-labelledby="annotation-decision-title">
                <h2 id="annotation-decision-title">
                  {assignment.data.mode === 'ADJUDICATOR' ? 'Итоговая метка' : 'Независимый голос'}
                </h2>
                <p>
                  {runtime.fixtureMode
                    ? 'Все значения вымышлены и существуют только внутри fixture client.'
                    : 'Ответ будет неизменяемо сохранён в текущем задании.'}
                </p>
                {notice && <PushFeedbackBanner intent="success">{notice}</PushFeedbackBanner>}
                {submit.isError && (
                  <PushFeedbackBanner intent="error" title="Метка не сохранена">
                    {errorText(submit.error, 'Не удалось сохранить fixture-голос.')}
                  </PushFeedbackBanner>
                )}
                {assignment.data.mode === 'ADJUDICATOR' && !adjudicationContextValid && (
                  <PushFeedbackBanner intent="error" title="Контекст adjudication неполон">
                    Получите очередь заново. Решение доступно только после расхождения
                    ровно двух первичных голосов.
                  </PushFeedbackBanner>
                )}
                {assignment.data.mode === 'ADJUDICATOR' && adjudicationContextValid && (
                  <section
                    className={styles.primaryVotes}
                    aria-labelledby="annotation-primary-votes-title"
                  >
                    <h3 id="annotation-primary-votes-title">Два первичных голоса</h3>
                    <ol role="list">
                      {primaryVotes.map(vote => (
                        <li key={vote.role}>
                          <div className={styles.voteHeading}>
                            <strong>{modeLabel(vote.role)}</strong>
                            <PushStatusBadge tone={vote.label === 'FAIL' ? 'warning' : 'neutral'}>
                              {vote.label}
                            </PushStatusBadge>
                          </div>
                          <p>{vote.rationale}</p>
                          <time dateTime={vote.submittedAt}>
                            Отправлен {formatVoteTime(vote.submittedAt)}
                          </time>
                        </li>
                      ))}
                    </ol>
                  </section>
                )}
                <PushField label="Метка">
                  <PushSelect
                    value={label}
                    disabled={!currentUnit || submit.isPending}
                    onChange={(_, data) => setLabel(data.value as AnnotationLabel)}
                  >
                    <option value="PASS">PASS · нарушение отсутствует</option>
                    <option value="FAIL">FAIL · нарушение есть</option>
                    <option value="ABSTAIN">ABSTAIN · недостаточно контекста</option>
                  </PushSelect>
                </PushField>
                <PushField
                  label="Обоснование"
                  required
                  hint="Опишите наблюдаемый факт, не предполагая ответ модели."
                >
                  <PushTextarea
                    rows={5}
                    resize="vertical"
                    value={rationale}
                    disabled={!currentUnit || submit.isPending}
                    onChange={(_, data) => setRationale(data.value)}
                  />
                </PushField>
                <PushButton
                  appearance="primary"
                  disabled={!currentUnit || submit.isPending || rationale.trim().length < 3
                    || !adjudicationContextValid}
                  onClick={() => submit.mutate()}
                >
                  {submit.isPending
                    ? 'Сохраняем…'
                    : assignment.data.mode === 'ADJUDICATOR'
                      ? 'Зафиксировать решение арбитра'
                      : 'Отправить независимый голос'}
                </PushButton>
              </aside>
            </main>
          </>
        )}
      </div>
    </PushQualitySectionShell>
  );
};

export default PushQualityAnnotationWorkspace;
