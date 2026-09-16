/* THESIS: one explicit diagnostic intent, one saved version and durable manifest.
 * OWN-WORLD: existing paper/graphite Operate controls; no new visual identity.
 * STORY: select frozen inputs, inspect budget, confirm, follow durable outcomes.
 * FIRST VIEWPORT: saved version, scope and sources; budget and launch follow the selected rows.
 * FORM: local definition extension for the diagnostic test panel.
 * FINISH: unreviewed and undocumented is unfinished; this build ends with the finish review, the verdict, and DESIGN.md.
 */
import React, { useEffect, useId, useRef, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useUserStore } from '../../state/useUserStore';
import { can, canUseAdminControlPlane, PERMISSIONS } from '../iam/permissions/permissionSelectors';
import { PushButton, PushField, PushInput, PushPageState, PushSelect, PushStatusBadge } from './PushQualityPlatformUi';
import { listMappingDatasets, listMappingRevisions, listMappingSourceItems, mappingUuid } from './pushEvaluatorMappingApi';
import {
  cancelDiagnostic, DiagnosticApiError, diagnosticFailureText, diagnosticTerminal, readDiagnostic, readDiagnosticBudget,
  updateDiagnosticBudget,
  readDiagnosticReferences, readDiagnosticVersion, retryDiagnostic, latestDiagnosticRun,
  type DiagnosticContext, type DiagnosticRun,
} from './pushEvaluatorDiagnosticApi';
import { createDiagnosticLaunchCommand, DiagnosticContextChangedError, DiagnosticSaveError } from './pushEvaluatorDiagnosticCommand';
import type { PushProjectDictionaryType } from './pushProfileApi';
import type {
  PushEvaluatorDiagnosticLaunchRequestV1,
  PushEvaluatorMappingSourceItemV1,
  PushProjectSemanticBudgetUpdateV1,
  PushProjectSemanticBudgetV1,
} from './pushQualityAuditApiContract.generated';
import styles from './PushEvaluatorTestPanel.module.css';
import { PushEvaluatorDiagnosticResultsPanel } from './PushEvaluatorDiagnosticResultsPanel';

type Props = DiagnosticContext & {
  active: boolean; dirty: boolean; datasetId: string; revisionId: string; runId: string; itemId?: string;
  onContextChange: (updates: Record<string, string | null>) => void; onClose: () => void;
  saveVersion: () => Promise<string | null>;
  metadataDirty?: boolean; onEditMetadata?: () => void;
};
const metadataPolicy = { retry: false, staleTime: 0, gcTime: 0, placeholderData: undefined, refetchOnWindowFocus: false } as const;
const statusLabels: Record<DiagnosticRun['status'], string> = {
  PREPARING: 'Подготовка', RUNNING: 'Выполняется', COMPLETED: 'Завершён', PARTIAL: 'Частично завершён',
  FAILED: 'Ошибка', CANCEL_REQUESTED: 'Отмена запрошена', CANCELLED: 'Отменён',
};
const itemLabels = { QUEUED: 'В очереди', RUNNING: 'Выполняется', COMPLETED: 'Завершена', FAILED: 'Ошибка', CANCELLED: 'Отменена' };
const referenceLabels: Record<PushProjectDictionaryType, string> = {
  COUNTRY_POLICY: 'Правила стран', HOLIDAY_POLICY: 'Правила праздников', LEGAL_REFERENCE: 'Правовые ограничения',
  EMOJI_COMPATIBILITY_POLICY: 'Совместимость эмодзи', PRODUCT_CATALOG: 'Каталог продуктов', EDITORIAL_LEXICON: 'Редакционный словарь',
  PAIN_WORD_LIST: 'Нежелательные слова', BRAND_DICTIONARY: 'Словарь бренда', WORD_REPLACEMENTS: 'Замены слов',
  EXCEPTIONS: 'Исключения', EMOJI_ALLOWLIST: 'Разрешённые эмодзи',
};
const number = (value: number) => new Intl.NumberFormat('ru-RU', { maximumFractionDigits: 8 }).format(value);
const failureText = (error: unknown) => error instanceof DiagnosticSaveError || error instanceof DiagnosticContextChangedError
  ? error.message : diagnosticFailureText(error);

export const PushEvaluatorTestPanel = (props: Props) => {
  const user = useUserStore(state => state.user);
  const authority = JSON.stringify([user?.id, user?.authorizationStamp, [...user?.roles ?? []].sort(), [...user?.permissions ?? []].sort()]);
  const readable = can(user, PERMISSIONS.PUSH_QUALITY_PROFILE_READ);
  const editable = readable && can(user, 'PUSH_QUALITY_PROFILE_EDIT');
  const launchable = editable && canUseAdminControlPlane(user, PERMISSIONS.PUSH_QUALITY_PROMPT_EDIT);
  if (!readable || !mappingUuid(props.projectId) || !mappingUuid(props.evaluatorVersionId)) return props.active
    ? <section className={styles.panel}><PanelHeading onClose={props.onClose} /><PushPageState kind="empty"
      title={readable ? 'Выберите сохранённую версию проверки' : 'Нет доступа к пробным запускам'} /></section> : null;
  return <DiagnosticSession key={JSON.stringify([props.projectId, props.evaluatorCode, authority])}
    {...props} identity={authority} launchable={launchable} editable={editable} />;
};

const PanelHeading = ({ onClose }: Pick<Props, 'onClose'>) => {
  const heading = useRef<HTMLHeadingElement>(null);
  useEffect(() => { heading.current?.focus(); }, []);
  return <header className={styles.heading}><h2 ref={heading} tabIndex={-1}>Пробный запуск</h2>
    <PushButton appearance="subtle" onClick={onClose}>Свернуть пробный запуск</PushButton></header>;
};

const DiagnosticSession = (props: Props & { identity: string; launchable: boolean; editable: boolean }) => {
  const { projectId, evaluatorCode, evaluatorVersionId, identity } = props;
  const context = { projectId, evaluatorCode, evaluatorVersionId };
  const latest = useRef(props); latest.current = props;
  const mounted = useRef(true);
  useEffect(() => { mounted.current = true; return () => { mounted.current = false; }; }, []);
  const [busy, setBusy] = useState(false), [error, setError] = useState<unknown>(null);
  const flight = useRef(false);
  const launchCommand = useRef<ReturnType<typeof createDiagnosticLaunchCommand> | null>(null);
  const retryKey = useRef<{ runId: string; key: string } | null>(null);
  const queryClient = useQueryClient();
  const runKey = (version: string, run: string) => ['diagnostic-run', identity, projectId, evaluatorCode, version, run];
  const sameSurface = () => mounted.current && latest.current.projectId === projectId && latest.current.evaluatorCode === evaluatorCode;
  const execute = async (operation: () => Promise<DiagnosticRun>, originalVersion: string) => {
    if (flight.current) return;
    const originalRunId = latest.current.runId;
    flight.current = true; setBusy(true); setError(null);
    try {
      const run = await operation();
      if (!sameSurface() || latest.current.runId !== originalRunId
        || (latest.current.evaluatorVersionId !== originalVersion && latest.current.evaluatorVersionId !== run.evaluatorVersionId)) return;
      queryClient.setQueryData<DiagnosticRun>(runKey(run.evaluatorVersionId, run.id), current => latestDiagnosticRun(current, run));
      // Do not reopen a panel closed while its durable command was in flight.
      latest.current.onContextChange({ evaluatorVersionId: run.evaluatorVersionId, testRunId: run.id,
        testDatasetId: run.datasetId, testRevisionId: run.datasetRevisionId, testItemId: null });
      launchCommand.current = null;
      void queryClient.invalidateQueries({ queryKey: ['diagnostic-budget', identity, projectId] });
    } catch (caught) {
      if (sameSurface() && (latest.current.evaluatorVersionId === originalVersion
        || latest.current.evaluatorVersionId === launchCommand.current?.savedVersionId)) setError(caught);
    }
    finally { flight.current = false; if (mounted.current) setBusy(false); }
  };
  const launch = (selection: PushEvaluatorDiagnosticLaunchRequestV1) => {
    if (flight.current || launchCommand.current || !props.launchable || props.metadataDirty) return;
    const originalVersion = evaluatorVersionId;
    const command = createDiagnosticLaunchCommand(context, selection, {
      save: props.dirty ? props.saveVersion : undefined,
      canDispatch: target => sameSurface() && latest.current.launchable
        && (latest.current.evaluatorVersionId === originalVersion || latest.current.evaluatorVersionId === target.evaluatorVersionId),
    });
    launchCommand.current = command;
    void execute(() => command.run(), originalVersion);
  };
  const retry = (run: DiagnosticRun) => {
    if (!props.launchable || flight.current) return;
    if (retryKey.current?.runId !== run.id) retryKey.current = { runId: run.id, key: 'evaluator-retry-' + crypto.randomUUID() };
    void execute(() => retryDiagnostic(context, run, retryKey.current!.key), evaluatorVersionId);
  };
  if (!props.active) return null;
  const otherVersion = launchCommand.current && launchCommand.current.target.evaluatorVersionId !== evaluatorVersionId;
  return <section className={styles.panel} aria-label="Пробный запуск проверки">
    <PanelHeading onClose={props.onClose} />
    <p className={styles.notice}>Диагностический запуск выбранной проверки. Не меняет рабочий профиль и не является независимым доказательством готовности к выпуску.</p>
    {busy && <p role="status">Выполняем запрос. Повторное нажатие не создаёт новый запуск.</p>}
    {!busy && otherVersion && <p role="status">В другой версии остался запрос запуска. <PushButton appearance="subtle"
      onClick={() => latest.current.onContextChange({ evaluatorVersionId: launchCommand.current!.target.evaluatorVersionId, testRunId: null })}>
      Вернуться к версии запроса</PushButton></p>}
    {!busy && !otherVersion && error === null && launchCommand.current && <p role="status">
      В этой версии остался запрос запуска. Откройте его результат или восстановите ответ с прежним ключом. <PushButton
        onClick={() => { const command = launchCommand.current!; void execute(() => command.run(), command.target.evaluatorVersionId); }}>
        Восстановить запуск</PushButton>
    </p>}
    {error !== null && <div role="alert" className={styles.notice}><p>{failureText(error)}</p>
      {launchCommand.current && props.launchable && <PushButton disabled={busy}
        onClick={() => { const command = launchCommand.current!; void execute(() => command.run(), command.target.evaluatorVersionId); }}>Повторить запрос запуска</PushButton>}
      {launchCommand.current && !launchCommand.current.outcomeUncertain && <PushButton disabled={busy} appearance="subtle"
        onClick={() => { launchCommand.current = null; setError(null); }}>Изменить параметры</PushButton>}
      {launchCommand.current?.outcomeUncertain && <p>Ответ запуска не подтверждён. Повторите тот же запрос: он восстановит созданный запуск без новой команды.</p>}
    </div>}
    {mappingUuid(props.runId) ? <RunStatus key={JSON.stringify([evaluatorVersionId, props.runId])} context={context}
      runId={props.runId} itemId={props.itemId ?? ''} queryKey={runKey(evaluatorVersionId, props.runId)} busy={busy} editable={props.editable}
      launchable={props.launchable} onCancel={() => void execute(() => cancelDiagnostic(context, props.runId), evaluatorVersionId)}
      onRetry={retry} onContextChange={props.onContextChange}
      onNew={() => { setError(null); launchCommand.current = null; props.onContextChange({ testRunId: null, testItemId: null }); }} />
      : props.runId ? <PushPageState kind="error" title="Некорректная ссылка на пробный запуск" description="Вернитесь к выбору данных."
        actionLabel="Выбрать данные" onAction={() => props.onContextChange({ testRunId: null })} />
        : props.launchable ? <LaunchSelection key={JSON.stringify([evaluatorVersionId, props.datasetId, props.revisionId])}
          {...props} context={context} disabled={busy || launchCommand.current !== null} onLaunch={launch} />
          : <PushPageState kind="empty" title="Доступен просмотр сохранённого запуска"
            description="Создание и повтор требуют права редактирования проекта и управления проверками. Для просмотра откройте ссылку с идентификатором запуска." />}
    {(props.runId || !props.launchable) && <Budget projectId={projectId} identity={identity} />}
  </section>;
};

const Budget = ({ projectId, identity }: { projectId: string; identity: string }) => {
  const user = useUserStore(state => state.user);
  const canManage = can(user, PERMISSIONS.PUSH_QUALITY_PROFILE_EDIT)
    && canUseAdminControlPlane(user, PERMISSIONS.PUSH_QUALITY_PROMPT_EDIT);
  const queryKey = ['diagnostic-budget', identity, projectId] as const;
  const budget = useQuery({ ...metadataPolicy, queryKey,
    queryFn: ({ signal }) => readDiagnosticBudget(projectId, signal) });
  const queryClient = useQueryClient();
  const [form, setForm] = useState<BudgetForm | null>(null);
  const [formError, setFormError] = useState<string | null>(null);
  const [saved, setSaved] = useState(false);
  const policy = budget.data?.policy;
  useEffect(() => {
    if (!policy) {
      setForm(null);
      return;
    }
    setForm(formFromPolicy(policy));
  }, [policy?.revision, policy?.limits.monthlyCallLimit, policy?.limits.monthlyTokenLimit,
    policy?.limits.diagnosticCallLimit, policy?.limits.diagnosticTokenLimit]);
  const update = useMutation({
    mutationFn: (value: PushProjectSemanticBudgetUpdateV1) => updateDiagnosticBudget(projectId, value),
    onSuccess: next => {
      queryClient.setQueryData(queryKey, next);
      setForm(next.policy ? formFromPolicy(next.policy) : null);
      setFormError(null);
      setSaved(true);
      void budget.refetch();
    },
    onError: error => {
      setSaved(false);
      setFormError(diagnosticFailureText(error));
      if (error instanceof DiagnosticApiError && error.status === 409) void budget.refetch();
    },
  });
  const submit = (event: React.FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (!form) return;
    const values = {
      monthlyCallLimit: integerField(form.monthlyCallLimit),
      monthlyTokenLimit: integerField(form.monthlyTokenLimit),
      diagnosticCallLimit: integerField(form.diagnosticCallLimit),
      diagnosticTokenLimit: integerField(form.diagnosticTokenLimit),
    };
    if (Object.values(values).some(value => value === null)) {
      setSaved(false);
      setFormError('Укажите все четыре лимита целыми неотрицательными числами.');
      return;
    }
    setFormError(null);
    setSaved(false);
    update.mutate({ expectedRevision: form.expectedRevision, ...values } as PushProjectSemanticBudgetUpdateV1);
  };
  const setLimit = (field: BudgetLimitField, value: string) => {
    setForm(current => current ? { ...current, [field]: value } : current);
    setFormError(null);
    setSaved(false);
    update.reset();
  };
  return <section className={styles.budget} aria-label="Бюджет проекта">
    <div className={styles.heading}><h3>Бюджет проекта</h3><PushButton appearance="subtle" disabled={budget.isFetching}
      onClick={() => void budget.refetch()}>Обновить бюджет</PushButton></div>
    {budget.isPending ? <p role="status">Загружаем лимиты и расход…</p>
      : budget.isError ? <p role="alert">{diagnosticFailureText(budget.error)} Бюджет сейчас не подтверждён.</p>
        : <><p>Вызовы проекта: {number(budget.data.total.reservedCalls)}{budget.data.policy && ' из ' + number(budget.data.policy.limits.monthlyCallLimit)}.
          Пробные: {number(budget.data.diagnostic.reservedCalls)}{budget.data.policy && ' из ' + number(budget.data.policy.limits.diagnosticCallLimit)}.</p>
          {!budget.data.policy && <p role="status">Лимиты не настроены. Новый вызов языковой модели будет отклонён; обратитесь к администратору проекта.</p>}
          {budget.data.spend.some(row => row.scope === 'TOTAL' && row.confirmedCost === null)
            && <p>Полная стоимость не подтверждена: есть вызовы без известной цены.</p>}
          <details className={styles.details}><summary>Лимиты, телеметрия и стоимость</summary><BudgetSnapshot budget={budget.data} /></details>
          {canManage && policy && form && <BudgetEditor
            form={form}
            busy={update.isPending}
            error={formError}
            saved={saved}
            onChange={setLimit}
            onSubmit={submit}
          />}</>}
    <p className={styles.notice}>Это снимок, а не резервирование. Допуск и списание проверяются сервером перед вызовом. Число вызовов и цена нового запуска заранее не подтверждены.</p>
  </section>;
};

type BudgetLimitField = 'monthlyCallLimit' | 'monthlyTokenLimit' | 'diagnosticCallLimit' | 'diagnosticTokenLimit';
type BudgetForm = Pick<PushProjectSemanticBudgetUpdateV1, 'expectedRevision'> & Record<BudgetLimitField, string>;

const formFromPolicy = (policy: NonNullable<PushProjectSemanticBudgetV1['policy']>): BudgetForm => ({
  expectedRevision: policy.revision,
  monthlyCallLimit: String(policy.limits.monthlyCallLimit),
  monthlyTokenLimit: String(policy.limits.monthlyTokenLimit),
  diagnosticCallLimit: String(policy.limits.diagnosticCallLimit),
  diagnosticTokenLimit: String(policy.limits.diagnosticTokenLimit),
});

const integerField = (value: string): number | null => {
  if (!/^\d+$/.test(value)) return null;
  const parsed = Number(value);
  return Number.isSafeInteger(parsed) ? parsed : null;
};

const BudgetEditor = ({
  form,
  busy,
  error,
  saved,
  onChange,
  onSubmit,
}: {
  form: BudgetForm;
  busy: boolean;
  error: string | null;
  saved: boolean;
  onChange: (field: BudgetLimitField, value: string) => void;
  onSubmit: (event: React.FormEvent<HTMLFormElement>) => void;
}) => <details className={styles.details} open>
  <summary>Изменить лимиты проекта</summary>
  <p className={styles.notice}>Администратор может изменить лимиты проекта. Учтённые расходы и история сохраняются.</p>
  <form onSubmit={onSubmit}>
    <div className={styles.selectors}>
      <PushField label="Месячный лимит вызовов">
        <PushInput type="number" min={0} step={1} inputMode="numeric" value={form.monthlyCallLimit}
          onChange={(_, data) => onChange('monthlyCallLimit', data.value)} />
      </PushField>
      <PushField label="Месячный лимит токенов">
        <PushInput type="number" min={0} step={1} inputMode="numeric" value={form.monthlyTokenLimit}
          onChange={(_, data) => onChange('monthlyTokenLimit', data.value)} />
      </PushField>
      <PushField label="Лимит пробных вызовов">
        <PushInput type="number" min={0} step={1} inputMode="numeric" value={form.diagnosticCallLimit}
          onChange={(_, data) => onChange('diagnosticCallLimit', data.value)} />
      </PushField>
      <PushField label="Лимит токенов пробных запусков">
        <PushInput type="number" min={0} step={1} inputMode="numeric" value={form.diagnosticTokenLimit}
          onChange={(_, data) => onChange('diagnosticTokenLimit', data.value)} />
      </PushField>
    </div>
    <div className={styles.actions}>
      <PushButton type="submit" disabled={busy}>
        {busy ? 'Сохраняем лимиты…' : 'Сохранить лимиты'}
      </PushButton>
    </div>
    {error && <p role="alert">{error}</p>}
    {saved && <p role="status">Лимиты обновлены. Снимок бюджета перечитан.</p>}
  </form>
</details>;

const BudgetSnapshot = ({ budget }: { budget: PushProjectSemanticBudgetV1 }) => <>
  <p className={styles.notice}>Расчётный месяц (UTC): {budget.periodStart.slice(0, 7)}. Снимок {new Date(budget.observedAt).toLocaleString('ru-RU')}.</p>
  {!budget.policy && <p role="status">Лимиты не настроены. Новый вызов языковой модели будет отклонён; обратитесь к администратору проекта. Детерминированная проверка без модели не требует такого резерва.</p>}
  <dl className={styles.ledger}>
    <dt>Вызовы всего</dt><dd>{number(budget.total.reservedCalls)}{budget.policy && ' из ' + number(budget.policy.limits.monthlyCallLimit)}</dd>
    <dt>Пробные вызовы</dt><dd>{number(budget.diagnostic.reservedCalls)}{budget.policy && ' из ' + number(budget.policy.limits.diagnosticCallLimit)}</dd>
    <dt>Токены: учтено / удерживается</dt><dd>{number(budget.total.chargedTokens)} / {number(budget.total.heldTokens)}</dd>
    <dt>Лимит токенов проекта</dt><dd>{budget.policy ? number(budget.policy.limits.monthlyTokenLimit) : 'Не настроен'}</dd>
    <dt>Токены пробных запусков: учтено / удерживается / лимит</dt><dd>{number(budget.diagnostic.chargedTokens)} / {number(budget.diagnostic.heldTokens)} / {budget.policy ? number(budget.policy.limits.diagnosticTokenLimit) : 'Не настроен'}</dd>
    <dt>Без подтверждённой телеметрии</dt><dd>{number(budget.total.pendingTelemetryCalls)} вызовов</dd>
  </dl>
  {budget.spend.filter(row => row.scope === 'TOTAL' || row.scope === 'DIAGNOSTIC').map(row => <p key={row.scope + ':' + row.currency} className={styles.spend}>
    {row.scope === 'TOTAL' ? 'Всего' : 'Пробные запуски'} · {row.currency ?? 'Валюта неизвестна'}: {row.confirmedCost !== null ? 'подтверждённый итог ' + number(row.confirmedCost)
      : 'известная часть ' + number(row.knownCostSubtotal) + '; итог не подтверждён'}
    {row.unpricedAttempts > 0 && '; без цены: ' + number(row.unpricedAttempts) + ' вызовов'}.
  </p>)}
  {budget.spend.some(row => row.scope === 'TOTAL' && row.unpricedAttempts > 0) && <p className={styles.notice}>Известная часть расходов не равна полному расходу проекта. Валюты не суммируются.</p>}
</>;

const LaunchSelection = (props: Props & { identity: string; context: DiagnosticContext; disabled: boolean;
  onLaunch: (selection: PushEvaluatorDiagnosticLaunchRequestV1) => void }) => {
  const { context, identity, datasetId, revisionId, onContextChange } = props;
  const metadataHintId = useId();
  const version = useQuery({ ...metadataPolicy, queryKey: ['diagnostic-version', identity, context],
    queryFn: ({ signal }) => readDiagnosticVersion(context, signal) });
  const datasets = useQuery({ ...metadataPolicy, queryKey: ['diagnostic-datasets', identity, context.projectId],
    queryFn: ({ signal }) => listMappingDatasets(context.projectId, signal) });
  const revisions = useQuery({ ...metadataPolicy, queryKey: ['diagnostic-revisions', identity, context.projectId, datasetId],
    enabled: mappingUuid(datasetId), queryFn: ({ signal }) => listMappingRevisions(context.projectId, datasetId, signal) });
  const [selected, setSelected] = useState<PushEvaluatorMappingSourceItemV1[]>([]);
  const [references, setReferences] = useState<NonNullable<PushEvaluatorDiagnosticLaunchRequestV1['referenceVersions']>>({});
  const dataset = !datasets.isError && datasets.data?.find(row => row.id === datasetId);
  const revision = !revisions.isError && revisions.data?.find(row => row.id === revisionId && row.purpose === (dataset || undefined)?.purpose);
  const ready = Boolean(version.data && !version.isError && dataset && revision);
  const error = version.error || datasets.error || (datasetId ? revisions.error : null);
  const missingReference = version.data?.requiredReferences.some(type => !references[type]);
  const invalidVersion = !props.dirty && version.data?.invalid;
  return <div className={styles.selection}>
    <h3>Данные для пробного запуска</h3>
    {version.data && <p className={styles.notice}>Сохранённая версия v{version.data.version} · {version.data.mechanism === 'LLM' ? 'Вызов модели' : 'Детерминированная проверка'}.
      {props.dirty && !props.metadataDirty && ' Есть изменения: сначала будет создана новая версия, затем запущена именно она.'}</p>}
    <div className={styles.selectors}>
      <PushField label="Набор данных"><PushSelect disabled={props.disabled} value={dataset ? datasetId : ''}
        options={[{ value: '', label: datasets.isPending ? 'Загружаем наборы…' : 'Выберите набор' }, ...(!datasets.isError ? datasets.data ?? [] : []).map(row => ({ value: row.id, label: row.name }))]}
        onChange={(_, value) => onContextChange({ testDatasetId: value.value || null, testRevisionId: null })} /></PushField>
      <PushField label="Зафиксированная ревизия"><PushSelect disabled={props.disabled || !dataset} value={revision ? revisionId : ''}
        options={[{ value: '', label: revisions.isFetching ? 'Загружаем ревизии…' : 'Выберите ревизию' },
          ...(!revisions.isError ? revisions.data ?? [] : []).filter(row => row.purpose === (dataset || undefined)?.purpose)
            .map(row => ({ value: row.id, label: 'Ревизия ' + row.revisionNumber + ' · строк: ' + row.itemCount }))]}
        onChange={(_, value) => onContextChange({ testRevisionId: value.value || null })} /></PushField>
    </div>
    {version.data?.requiredReferences.map(type => <ReferenceSelector key={type} projectId={context.projectId} identity={identity}
      type={type} selected={references[type] ?? ''} disabled={props.disabled}
      onChange={id => setReferences(current => {
        if (current[type] === (id || undefined)) return current;
        const next = { ...current }; if (id) next[type] = id; else delete next[type]; return next;
      })} />)}
    {error ? <PushPageState kind="error" title="Параметры запуска недоступны" description={diagnosticFailureText(error)}
      actionLabel="Обновить параметры" onAction={() => { void version.refetch(); void datasets.refetch(); if (mappingUuid(datasetId)) void revisions.refetch(); }} />
      : version.isPending || datasets.isPending ? <p role="status">Загружаем сохранённую версию и источники…</p>
        : !datasets.data?.length ? <p>Нет активных регрессионных или калибровочных наборов. Контрольные данные здесь не предлагаются.</p>
          : dataset && !revisions.isPending && !revisions.data?.length ? <p>Зафиксируйте ревизию набора в разделе данных, затем обновите параметры.</p>
            : !ready && <p className={styles.notice}>Выберите набор и ревизию. Исходные тексты и эталонные ответы не загружаются.</p>}
    {ready && <SourceRows projectId={context.projectId} identity={identity} datasetId={datasetId} revisionId={revisionId}
      selected={selected} onChange={setSelected} disabled={props.disabled} />}
    {invalidVersion && <p role="alert">В сохранённой версии есть ошибки проверки. Исправьте определение и создайте новую версию.</p>}
    {props.dirty && !version.data?.current && <p role="alert">Изменения можно сохранить только на основе текущей версии.</p>}
    <Budget projectId={context.projectId} identity={identity} />
    {props.metadataDirty && <div className={styles.notice}>
      <p id={metadataHintId} role="status">Сначала сохраните название и описание. Пробный запуск не сохраняет сведения о проверке; инструкция останется в редакторе.</p>
      {props.onEditMetadata && <PushButton appearance="subtle" onClick={props.onEditMetadata}>Перейти к сохранению сведений</PushButton>}
    </div>}
    <div className={styles.actions}><PushButton appearance="primary" disabled={props.disabled || !ready || !selected.length
      || props.metadataDirty || Boolean(missingReference) || Boolean(invalidVersion) || (props.dirty && !version.data?.current)}
      aria-describedby={props.metadataDirty ? metadataHintId : undefined}
      onClick={() => props.onLaunch({ datasetId, datasetRevisionId: revisionId, itemIds: selected.map(row => row.itemId), referenceVersions: references })}>
      {props.dirty ? 'Сохранить и проверить' : 'Запустить выбранные строки'}
    </PushButton>
    </div>
    <p className={styles.notice}>Нажатие подтверждает выполнение выбранных строк и возможный расход бюджета. Закрытие панели не отменяет запуск.</p>
  </div>;
};

const ReferenceSelector = ({ projectId, identity, type, selected, disabled, onChange }: {
  projectId: string; identity: string; type: PushProjectDictionaryType; selected: string; disabled: boolean; onChange: (id: string) => void;
}) => {
  const query = useQuery({ ...metadataPolicy, queryKey: ['diagnostic-reference', identity, projectId, type],
    queryFn: ({ signal }) => readDiagnosticReferences(projectId, type, signal) });
  useEffect(() => {
    if (selected && (query.isError || (query.data && !query.data.some(row => row.id === selected)))) onChange('');
  }, [selected, query.isError, query.data, onChange]);
  return <div className={styles.reference}><PushField label={referenceLabels[type]} hint="Используются все записи выбранной опубликованной версии.">
    <PushSelect disabled={disabled || query.isPending || query.isError} value={!query.isError && query.data?.some(row => row.id === selected) ? selected : ''}
      options={[{ value: '', label: query.isPending ? 'Загружаем версии…' : 'Выберите версию справочника' },
        ...(!query.isError ? query.data ?? [] : []).map(row => ({ value: row.id, label: row.displayName + ' · v' + row.version + ' · записей: ' + row.entryCount }))]}
      onChange={(_, value) => onChange(value.value)} /></PushField>
    {query.isError && <p role="alert">{diagnosticFailureText(query.error)} <PushButton appearance="subtle" onClick={() => void query.refetch()}>Обновить справочник</PushButton></p>}
    {!query.isPending && !query.isError && !query.data?.length && <p>Нет опубликованных версий этого справочника в проекте.</p>}
  </div>;
};

const SourceRows = ({ projectId, identity, datasetId, revisionId, selected, disabled, onChange }: {
  projectId: string; identity: string; datasetId: string; revisionId: string; selected: PushEvaluatorMappingSourceItemV1[];
  disabled: boolean; onChange: React.Dispatch<React.SetStateAction<PushEvaluatorMappingSourceItemV1[]>>;
}) => {
  const [cursors, setCursors] = useState([0]), cursor = cursors[cursors.length - 1];
  const query = useQuery({ ...metadataPolicy, queryKey: ['diagnostic-items', identity, projectId, datasetId, revisionId, cursor],
    queryFn: ({ signal }) => listMappingSourceItems(projectId, datasetId, revisionId, cursor, signal) });
  const toggle = (row: PushEvaluatorMappingSourceItemV1) => onChange(current => current.some(item => item.itemId === row.itemId)
    ? current.filter(item => item.itemId !== row.itemId) : current.length < 20 ? [...current, row] : current);
  return <div className={styles.sources}>
    <div className={styles.heading}><h3>Строки ревизии</h3><span role="status">Выбрано {selected.length} из 20</span></div>
    <p className={styles.notice}>Номера строк без исходных текстов и эталонов. Выбор сохраняется между страницами.</p>
    {query.isPending ? <p role="status">Загружаем номера строк…</p> : query.isError
      ? <PushPageState kind="error" title="Строки недоступны" description={diagnosticFailureText(query.error)} actionLabel="Обновить строки" onAction={() => void query.refetch()} />
      : <fieldset className={styles.rows}><legend className={styles.srOnly}>Выберите от 1 до 20 строк</legend>
        {query.data.items.map(row => <label key={row.itemId} className={styles.row}><input type="checkbox"
          checked={selected.some(item => item.itemId === row.itemId)} disabled={disabled || (selected.length === 20 && !selected.some(item => item.itemId === row.itemId))}
          onChange={() => toggle(row)} /><span>Строка {row.ordinal}</span></label>)}</fieldset>}
    <div className={styles.actions}><PushButton appearance="subtle" disabled={disabled || cursors.length === 1 || query.isFetching}
      onClick={() => setCursors(current => current.slice(0, -1))}>Предыдущие строки</PushButton><span>Страница {cursors.length}</span>
      <PushButton appearance="subtle" disabled={disabled || query.isFetching || query.isError || !query.data?.nextAfterOrdinal}
        onClick={() => setCursors(current => [...current, query.data!.nextAfterOrdinal!])}>Следующие строки</PushButton></div>
    {selected.length > 0 && <div className={styles.actions} aria-label="Выбранные строки">{selected.map(row => <PushButton key={row.itemId}
      disabled={disabled} appearance="subtle" aria-label={'Убрать строку ' + row.ordinal} onClick={() => toggle(row)}>№ {row.ordinal} · убрать</PushButton>)}</div>}
  </div>;
};

const RunStatus = ({ context, runId, itemId, queryKey, busy, editable, launchable, onCancel, onRetry, onNew, onContextChange }: {
  context: DiagnosticContext; runId: string; itemId: string; queryKey: string[]; busy: boolean; editable: boolean; launchable: boolean;
  onCancel: () => void; onRetry: (run: DiagnosticRun) => void; onNew: () => void; onContextChange: Props['onContextChange'];
}) => {
  const client = useQueryClient();
  const resultTrigger = useRef<HTMLButtonElement | null>(null);
  useEffect(() => { if (!itemId) resultTrigger.current?.focus(); }, [itemId]);
  const query = useQuery({ ...metadataPolicy, queryKey, queryFn: async ({ signal }) => {
    const next = await readDiagnostic(context, runId, signal);
    return latestDiagnosticRun(client.getQueryData<DiagnosticRun>(queryKey), next);
  },
    refetchInterval: current => current.state.error || (current.state.data && diagnosticTerminal(current.state.data.status)) ? false : 1500 });
  const run = query.data;
  if (query.isError) return <PushPageState kind="error" title="Статус запуска недоступен" description={diagnosticFailureText(query.error)}
    actionLabel="Обновить статус" onAction={() => void query.refetch()} />;
  if (!run) return <PushPageState kind="loading" title="Загружаем сохранённый запуск" />;
  return <div className={styles.result}>
    <div className={styles.heading}><h3>Запуск версии v{run.evaluatorVersion}</h3>
      <PushStatusBadge tone={run.status === 'FAILED' ? 'danger' : run.status === 'COMPLETED' ? 'success' : 'neutral'}>{statusLabels[run.status]}</PushStatusBadge></div>
    <p role="status">Завершено {run.progress.completed} из {run.progress.total}; ошибок: {run.progress.failed}; отменено: {run.progress.cancelled}.</p>
    <p className={styles.notice}>Попытка {run.attempt}. Выбор восстановлен из сохранённого манифеста; доступность исходных текстов не меняет этот список.</p>
    {run.status === 'CANCEL_REQUESTED' && <p role="status">Новые вызовы остановлены. Уже начатый вызов может закончиться и учитывается в расходах.</p>}
    <ul className={styles.manifest}>{run.items.map(item => <li key={item.itemId}><span>Строка {item.frozenOrdinal}</span>
      <span>{itemLabels[item.status]}{item.failureCode && ' · ' + item.failureCode}</span>
      <PushButton appearance="subtle" aria-label={'Результат строки ' + item.frozenOrdinal}
        onClick={event => { resultTrigger.current = event.currentTarget as HTMLButtonElement; onContextChange({ testItemId: item.itemId }); }}>Результат</PushButton></li>)}</ul>
    {itemId && <PushEvaluatorDiagnosticResultsPanel context={context} run={run} itemId={itemId}
      onItemChange={id => onContextChange({ testItemId: id })} />}
    <div className={styles.actions}>
      <PushButton appearance="subtle" disabled={query.isFetching} onClick={() => void query.refetch()}>Обновить статус</PushButton>
      <PushButton appearance="subtle" onClick={() => onContextChange({ tab: 'executions', runId: run.id,
        historyRunType: 'EVALUATOR_TEST', historyVersionId: run.evaluatorVersionId, historyItemId: itemId || null,
        attemptId: null, memberId: null })}>Открыть историю попыток</PushButton>
      {editable && !diagnosticTerminal(run.status) && <PushButton disabled={busy || run.status === 'CANCEL_REQUESTED'} onClick={onCancel}>Отменить запуск</PushButton>}
      {launchable && diagnosticTerminal(run.status) && run.progress.failed > 0 && <PushButton disabled={busy} onClick={() => onRetry(run)}>Повторить только ошибки</PushButton>}
      {launchable && diagnosticTerminal(run.status) && <PushButton disabled={busy} appearance="subtle" onClick={onNew}>Новая выборка</PushButton>}
    </div>
    <details className={styles.details}><summary>Идентификаторы и происхождение</summary><dl className={styles.ledger}>
      <dt>Запуск</dt><dd><code>{run.id}</code></dd><dt>Версия проверки</dt><dd><code>{run.evaluatorVersionId}</code></dd>
      <dt>Ревизия данных</dt><dd><code>{run.datasetRevisionId}</code></dd>
      {run.parentRunId && <><dt>Исходная попытка</dt><dd><code>{run.parentRunId}</code></dd></>}
      <dt>Зависимости</dt><dd><code>{run.dependencyFingerprint}</code></dd>
    </dl></details>
  </div>;
};
