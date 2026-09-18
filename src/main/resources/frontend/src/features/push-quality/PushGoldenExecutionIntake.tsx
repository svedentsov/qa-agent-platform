/* THESIS: confirm an exact execution-derived candidate without confusing it with independent control.
 * OWN-WORLD: inherited graphite/paper controls and inline disclosure.
 * STORY: select dataset, inspect source, propose oracle, confirm transfer.
 * FIRST VIEWPORT: one action below the selected result; source text loads only on request.
 * FORM: local extension for Golden intake.
 * FINISH: unreviewed and undocumented is unfinished; this build ends with the finish review, the verdict, and DESIGN.md.
 */
import React, { useEffect, useId, useRef, useState } from 'react';
import { useInfiniteQuery, useQuery } from '@tanstack/react-query';
import { useUserStore } from '../../state/useUserStore';
import { can } from '../iam/permissions/permissionSelectors';
import { PushButton, PushField, PushTextarea } from './PushQualityPlatformUi';
import { listPushGoldenEvaluatorDatasets } from './pushGoldenProgramApi';
import { createGoldenExecution, previewGoldenExecution, type GoldenExecutionContext, type GoldenExecutionCreated } from './pushGoldenExecutionIntakeApi';
import styles from './PushGoldenExecutionIntake.module.css';

export function PushGoldenExecutionIntake({ context, authScope, enabled }: {
  context: GoldenExecutionContext; authScope: string[]; enabled: boolean;
}) {
  const user = useUserStore(state => state.user);
  if (!enabled || !can(user, 'PUSH_QUALITY_GOLDEN_CURATE') || !can(user, 'PUSH_QUALITY_PROFILE_READ')
    || !can(user, 'PUSH_QUALITY_LLM_TRACE_READ') || !can(user, 'PUSH_QUALITY_EVALUATION_READ')) return null;
  return <IntakeDisclosure key={JSON.stringify([context, authScope])} context={context} authScope={authScope} />;
}

function IntakeDisclosure({ context, authScope }: { context: GoldenExecutionContext; authScope: string[] }) {
  const [opened, setOpened] = useState(false);
  const region = useId();
  return <section className={styles.root} aria-label="Перенос результата в Golden">
    <PushButton aria-expanded={opened} aria-controls={region} onClick={() => setOpened(value => !value)}>
      {opened ? 'Закрыть перенос в Golden' : 'Добавить в Golden'}
    </PushButton>
    <div id={region} hidden={!opened}>{opened && <DatasetSelection context={context} authScope={authScope} />}</div>
  </section>;
}

function DatasetSelection({ context, authScope }: { context: GoldenExecutionContext; authScope: string[] }) {
  const [selected, setSelected] = useState('');
  const [previewTarget, setPreviewTarget] = useState('');
  const query = useInfiniteQuery({
    queryKey: ['golden-intake-datasets', context.projectId, context.evaluatorCode, authScope],
    initialPageParam: undefined as string | undefined,
    queryFn: ({ pageParam }) => listPushGoldenEvaluatorDatasets(context.projectId, context.evaluatorCode, pageParam),
    getNextPageParam: page => page.nextAfterId ?? undefined,
    gcTime: 0, staleTime: 0, retry: false,
  });
  const datasets = query.isError ? [] : query.data?.pages.flatMap(page => page.datasets) ?? [];
  return <div className={styles.form}>
    <p className={styles.note}>Кандидат из выполнения пополняет регрессионные данные. Он не становится независимым контрольным примером.</p>
    {query.isPending && <p role="status">Загружаются наборы этой проверки…</p>}
    {query.isError && <div role="alert">Наборы недоступны. <PushButton onClick={() => void query.refetch()}>Повторить загрузку</PushButton></div>}
    {datasets.length > 0 && <>
      <PushField label="Набор Golden"><select className={styles.select} value={selected} onChange={event => {
        setSelected(event.target.value); setPreviewTarget('');
      }}>
        <option value="">Выберите набор</option>
        {datasets.map(dataset => <option key={dataset.id} value={dataset.id}>
          {dataset.evaluatorCode} · версия {dataset.anchorEvaluatorVersionNumber} · {dataset.status} · {dataset.id}
        </option>)}
      </select></PushField>
      {query.hasNextPage && <PushButton disabled={query.isFetchingNextPage} onClick={() => void query.fetchNextPage()}>Загрузить ещё наборы</PushButton>}
      <PushButton disabled={!selected || query.isFetching} onClick={() => setPreviewTarget(selected)}>Проверить источник и набор</PushButton>
    </>}
    {!query.isPending && !query.isError && datasets.length === 0 && <p role="status">Для этой проверки нет наборов Golden. Создайте программу Golden для профиля.</p>}
    {previewTarget && !query.isError && <Confirmation key={previewTarget} context={context} datasetId={previewTarget} authScope={authScope} />}
  </div>;
}

function Confirmation({ context, datasetId, authScope }: { context: GoldenExecutionContext; datasetId: string; authScope: string[] }) {
  const [expected, setExpected] = useState<'PASS' | 'FAIL'>('FAIL');
  const [rationale, setRationale] = useState('');
  const [busy, setBusy] = useState(false);
  const [expired, setExpired] = useState(false);
  const [error, setError] = useState(false);
  const [created, setCreated] = useState<GoldenExecutionCreated | null>(null);
  const inFlight = useRef(false);
  const query = useQuery({
    queryKey: ['golden-intake-preview', context, datasetId, authScope],
    queryFn: ({ signal }) => previewGoldenExecution(context, datasetId, signal),
    gcTime: 0, staleTime: 0, retry: false, refetchOnWindowFocus: false, refetchOnReconnect: false,
  });
  const deadline = query.data ? Date.parse(query.data.expiresAt) : 0;
  useEffect(() => {
    if (!deadline) return;
    let timer: ReturnType<typeof setTimeout>;
    const check = () => {
      clearTimeout(timer);
      const remaining = deadline - Date.now();
      setExpired(remaining <= 0);
      if (remaining > 0) timer = setTimeout(check, Math.min(remaining, 2_147_483_647));
    };
    check(); document.addEventListener('visibilitychange', check);
    return () => { clearTimeout(timer); document.removeEventListener('visibilitychange', check); };
  }, [deadline]);
  const preview = !query.isError && !query.isFetching && !expired && deadline > Date.now() ? query.data : undefined;
  const submit = async () => {
    if (!preview || inFlight.current || !rationale.trim()) return;
    inFlight.current = true; setBusy(true); setError(false);
    try { setCreated(await createGoldenExecution(context, { datasetId, confirmationDigest: preview.confirmationDigest,
      expectedResult: expected, rationale })); }
    catch { setError(true); }
    finally { inFlight.current = false; setBusy(false); }
  };
  if (created) return <div role="status" className={styles.form}>
    <p>{created.candidate.existing ? 'Найден ранее созданный кандидат.' : 'Кандидат создан.'} Требуется независимое ревью.</p>
    <p className={styles.note}>Кандидат: <code>{created.candidate.id}</code></p>
    {created.cleanupPending && <p>Удаление временного артефакта ожидает завершения.</p>}
  </div>;
  return <div className={styles.form} aria-busy={busy || query.isFetching}>
    {query.isFetching && <p role="status">Проверяется выбранный источник…</p>}
    {(query.isError || expired) && <div role="alert">Предпросмотр недоступен или истёк.
      <PushButton disabled={query.isFetching} onClick={() => void query.refetch()}>Обновить предпросмотр</PushButton></div>}
    {preview && <>
      <dl className={styles.preview}>{([['Заголовок', preview.title], ['Текст', preview.body],
        ['Заголовок инсайта', preview.insightTitle], ['Описание инсайта', preview.insightDescription]] as const)
        .map(([label, value]) => <div key={label}><dt>{label}</dt><dd>{value ?? 'Не указано'}</dd></div>)}</dl>
      <PushField label="Предлагаемый результат"><select className={styles.select} value={expected} disabled={busy}
        onChange={event => setExpected(event.target.value as 'PASS' | 'FAIL')}>
        <option value="FAIL">Не соответствует</option><option value="PASS">Соответствует</option>
      </select></PushField>
      <PushField label="Обоснование" required><PushTextarea value={rationale} maxLength={4000} rows={3} disabled={busy}
        onChange={event => setRationale(event.target.value)} /></PushField>
      <p className={styles.note}>Предложение автора не показывается независимым рецензентам и не заменяет их решение.</p>
      {error && <p role="alert">Перенос не подтверждён. Повторите запрос; сервер проверит наличие ранее созданного кандидата.</p>}
      <PushButton disabled={busy || !rationale.trim()} onClick={() => void submit()}>{busy ? 'Сохраняется…' : 'Подтвердить перенос в Golden'}</PushButton>
    </>}
  </div>;
}
