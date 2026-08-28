import { useQuery } from '@tanstack/react-query';
import { ArrowRight, ClipboardCheck } from 'lucide-react';
import React, { useMemo } from 'react';
import { useRouter } from '../../hooks/useRouter';
import type { PushEvaluatorQualityClient } from './pushEvaluatorQualityClient';
import { PUSH_EVALUATOR_QUALITY_FIXTURE_PROJECT_ID } from './pushEvaluatorQualityContractFixtures';
import { PushEvaluatorQualityFixtureBanner } from './PushEvaluatorQualityFixtureBanner';
import { pushEvaluatorQualityKeys } from './pushEvaluatorQualityQueryKeys';
import type { PushEvaluatorQualityRuntime } from './pushEvaluatorQualityRuntime';
import { formatPushEvaluatorQualityDateTime } from './pushEvaluatorQualityPresentation';
import {
  PushButton,
  PushPageState,
  PushStatusBadge,
  type PushStatusTone,
} from './PushQualityPlatformUi';
import { PushQualitySectionShell } from './PushQualitySectionShell';
import styles from './PushQualityAnnotationBatchesWorkspace.module.css';

export interface PushQualityAnnotationBatchesWorkspaceProps {
  runtime: PushEvaluatorQualityRuntime;
  client: PushEvaluatorQualityClient;
}

const errorText = (error: unknown): string => (
  error instanceof Error && error.message
    ? error.message
    : 'Не удалось загрузить batches разметки.'
);

const badgeTone = (status: string): PushStatusTone => {
  if (status === 'PUBLISHED') return 'success';
  if (status === 'ADJUDICATING' || status === 'READY_TO_PUBLISH') return 'warning';
  if (status === 'LABELING' || status === 'SAMPLING' || status === 'SCREENING') {
    return 'informative';
  }
  return 'neutral';
};

export const PushQualityAnnotationBatchesWorkspace: React.FC<
PushQualityAnnotationBatchesWorkspaceProps
> = ({ runtime, client }) => {
  const { pathname, replace, search } = useRouter();
  const parameters = useMemo(() => new URLSearchParams(search), [search]);
  const projectId = parameters.get('projectId')
    || (runtime.fixtureMode ? PUSH_EVALUATOR_QUALITY_FIXTURE_PROJECT_ID : '');
  const evaluatorFilter = parameters.get('evaluatorCode')?.trim().toUpperCase() ?? '';
  const goldenProgramId = parameters.get('goldenProgramId')?.trim() ?? '';
  const scenario = runtime.fixtureMode ? runtime.fixtureScenario : null;
  const batches = useQuery({
    queryKey: pushEvaluatorQualityKeys.annotationBatches(projectId, scenario),
    queryFn: ({ signal }) => client.listAnnotationBatches(projectId, { signal }),
    enabled: Boolean(projectId),
    retry: false,
  });
  const visible = batches.data?.items.filter(item => (
    (!evaluatorFilter || item.evaluatorCode === evaluatorFilter)
    && (!goldenProgramId || item.goldenProgramId === goldenProgramId)
  )) ?? [];
  const goldenQueue = Boolean(goldenProgramId);

  const replaceParameters = (updates: Record<string, string | null>) => {
    const next = new URLSearchParams(search);
    Object.entries(updates).forEach(([name, value]) => {
      if (value) next.set(name, value);
      else next.delete(name);
    });
    replace(`${pathname}?${next}`);
  };

  return (
    <PushQualitySectionShell
      activeSection="datasets"
      layout="detail-first"
      title="Очереди разметки"
      projectId={projectId}
      onProjectChange={nextProjectId => replaceParameters({ projectId: nextProjectId })}
    >
      <div className={styles.page} data-push-quality-annotation-batches>
        {runtime.fixtureMode && (
          <PushEvaluatorQualityFixtureBanner
            scenario={runtime.fixtureScenario}
            onScenarioChange={fixtureScenario => replaceParameters({ fixtureScenario })}
          />
        )}
        <header className={styles.header}>
          <span className={styles.icon}><ClipboardCheck aria-hidden="true" /></span>
          <div>
            <h1>{goldenQueue
              ? 'Golden-разметка всех LLM-проверок'
              : 'Разметка качества проверок'}</h1>
            <p>
              {goldenQueue
                ? 'Показаны только очереди выбранной Golden-программы. Каждый разметчик видит исходный текст и рубрику, но не ответ проверки и не голос второго разметчика.'
                : 'Выберите очередь, чтобы получить независимое задание разметчика или разрешить расхождение. Ответы проверок не раскрываются.'}
            </p>
          </div>
        </header>

        {batches.isPending && (
          <PushPageState kind="loading" title="Загружаем очереди разметки" />
        )}
        {batches.isError && (
          <PushPageState
            kind="error"
            title="Очереди недоступны"
            description={errorText(batches.error)}
            actionLabel="Повторить"
            onAction={() => void batches.refetch()}
          />
        )}
        {batches.data && visible.length === 0 && (
          <PushPageState
            kind="empty"
            title="Подходящих batches нет"
            description={goldenQueue
              ? 'Для этой Golden-программы очереди ещё не созданы или текущему участнику они недоступны.'
              : evaluatorFilter
              ? `Для ${evaluatorFilter} очередь ещё не создана.`
              : 'Очереди появляются после подготовки и фиксации набора для разметки.'}
          />
        )}
        {visible.length > 0 && (
          <ul className={styles.list} aria-label="Batches разметки">
            {visible.map(batch => {
              const next = new URLSearchParams({
                projectId,
                evaluatorCode: batch.evaluatorCode,
                annotationMode: 'REVIEWER',
              });
              if (runtime.fixtureMode) next.set('fixtureScenario', runtime.fixtureScenario);
              if (batch.goldenProgramId) next.set('goldenProgramId', batch.goldenProgramId);
              return (
                <li key={batch.batchId} className={styles.card}>
                  <div className={styles.cardTop}>
                    <div>
                      <strong>{batch.evaluatorCode}</strong>
                      <code>{batch.batchId}</code>
                    </div>
                    <div className={styles.cardStatuses}>
                      <PushStatusBadge tone={batch.source === 'GOLDEN' ? 'informative' : 'neutral'}>
                        {batch.source === 'GOLDEN' ? 'Golden' : 'Производственная'}
                      </PushStatusBadge>
                      <PushStatusBadge tone={badgeTone(batch.status)}>{batch.status}</PushStatusBadge>
                    </div>
                  </div>
                  <dl className={styles.stats}>
                    <div><dt>Готово</dt><dd>{batch.completedCount}/{batch.targetCount}</dd></div>
                    <div><dt>Осталось</dt><dd>{batch.remainingCount ?? '—'}</dd></div>
                    <div><dt>Расхождения</dt><dd>{batch.disagreementCount}</dd></div>
                    <div><dt>Создан</dt><dd>{formatPushEvaluatorQualityDateTime(batch.createdAt)}</dd></div>
                    <div>
                      <dt>Расчёт объёма</dt>
                      <dd>{batch.sampleSizeMethod ?? 'Legacy / не зафиксирован'}</dd>
                    </div>
                    <div>
                      <dt>Pilot snapshot</dt>
                      <dd className={styles.monospace}>
                        {batch.pilotHash ? `${batch.pilotHash.slice(0, 12)}…` : '—'}
                      </dd>
                    </div>
                    <div>
                      <dt>Raw retention до</dt>
                      <dd>{batch.rawContentRetentionUntil
                        ? formatPushEvaluatorQualityDateTime(batch.rawContentRetentionUntil)
                        : '—'}</dd>
                    </div>
                    <div>
                      <dt>Evidence hold</dt>
                      <dd>{batch.retentionHoldActive ? 'Активен' : 'Снят'}</dd>
                    </div>
                  </dl>
                  <PushButton
                    as="a"
                    appearance="primary"
                    icon={<ArrowRight />}
                    href={`/ai-agent-testing/push-quality/annotation-batches/${encodeURIComponent(batch.batchId)}?${next}`}
                  >
                    Открыть мою очередь
                  </PushButton>
                </li>
              );
            })}
          </ul>
        )}
      </div>
    </PushQualitySectionShell>
  );
};

export default PushQualityAnnotationBatchesWorkspace;
