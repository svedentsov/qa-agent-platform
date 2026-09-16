/* THESIS: inspect exact input mapping before inference. OWN-WORLD: existing operational white/graphite editor.
 * STORY: published binding → frozen revision → selected rows → mapping. FIRST VIEWPORT: explicit selectors and action.
 * FORM: extend the definition surface; retain editor/drawer and explicit input mapping.
 * FINISH: unreviewed and undocumented is unfinished; this build ends with the finish review, the verdict, and DESIGN.md.
 */
import React, { useEffect, useRef, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { useUserStore } from '../../state/useUserStore';
import { can, PERMISSIONS } from '../iam/permissions/permissionSelectors';
import { getPushEvaluatorUsages } from './pushEvaluatorApi';
import { listMappingDatasets, listMappingRevisions, listMappingSourceItems, mappingFailureText, mappingUuid, previewEvaluatorMapping } from './pushEvaluatorMappingApi';
import type { PushEvaluatorInputMappingV1, PushEvaluatorMappingPreviewV1, PushEvaluatorMappingSourceItemV1 } from './pushQualityAuditApiContract.generated';
import { PushButton, PushField, PushPageState, PushSelect, PushStatusBadge } from './PushQualityPlatformUi';
import styles from './PushEvaluatorMappingPreviewPanel.module.css';

type Props = {
  projectId: string; evaluatorCode: string; evaluatorVersionId: string;
  profileId: string; profileVersion: string; datasetId: string; revisionId: string;
  active: boolean; dirty: boolean; onContextChange: (updates: Record<string, string | null>) => void; onClose: () => void;
};
const metadataPolicy = { retry: false, staleTime: 0, gcTime: 0, placeholderData: undefined, refetchOnWindowFocus: false } as const;
const sourceLabels: Record<PushEvaluatorInputMappingV1['source'], string> = {
  TITLE: 'Заголовок', DESCRIPTION: 'Описание', INSIGHT_TITLE: 'Заголовок инсайта', INSIGHT_DESCRIPTION: 'Описание инсайта',
  CAMPAIGN_CONTEXT: 'Контекст кампании', PROJECT_REFERENCE: 'Справочник проекта',
};
const stateLabels: Record<PushEvaluatorInputMappingV1['sourceState'], string> = {
  MISSING: 'Поле отсутствует', NULL: 'Значение null', EMPTY: 'Пустое значение', VALUE: 'Есть значение',
  UNAVAILABLE: 'Недоступно', UNKNOWN: 'Не установлено',
};
const resolutionLabels: Record<PushEvaluatorInputMappingV1['resolutionState'], string> = {
  RESOLVED: 'Подставлено', OMITTED_OPTIONAL: 'Необязательное поле пропущено', BLOCKED_REQUIRED: 'Нет обязательного значения',
  INVALID_INPUT: 'Некорректный вход', UNAVAILABLE_SOURCE: 'Источник недоступен',
};
const invocationLabels: Record<PushEvaluatorMappingPreviewV1['rows'][number]['inputInvocationState'], string> = {
  CALLABLE: 'Входные данные готовы', BLOCKED_REQUIRED: 'Не хватает обязательных данных', NOT_APPLICABLE: 'Проверка неприменима',
  NO_EVIDENCE_WINDOWS: 'Нет фрагментов для проверки', INVALID_INPUT: 'Некорректные входные данные',
  UNAVAILABLE_SOURCE: 'Источник недоступен', NOT_EVALUATED: 'Подстановка не рассчитана',
};
const preparationLabels = { READY: 'Источник подготовлен', INVALID_SOURCE: 'Источник некорректен', UNAVAILABLE: 'Источник недоступен' };

export const PushEvaluatorMappingPreviewPanel: React.FC<Props> = props => {
  const user = useUserStore(state => state.user);
  if (!props.active) return null;
  const identity = JSON.stringify([user?.id, user?.authorizationStamp, props.projectId, props.evaluatorCode, props.evaluatorVersionId]);
  return <section className={styles.panel} aria-label="Подстановка переменных проверки"
    data-impeccable-direction="input-mapping: THESIS exact input mapping before inference; OWN-WORLD incumbent white/graphite; STORY publication, frozen revision, selection, mapping; FIRST VIEWPORT explicit selectors and action; FORM local Operate extension; FINISH unreviewed and undocumented is unfinished; this build ends with the finish review, the verdict, and DESIGN.md">
    <PanelHeading onClose={props.onClose} />
    <p className={styles.notice}>Посмотрите, какие значения получит сохранённая версия проверки. Модель не вызывается, бюджет не расходуется, готовность к выпуску не подтверждается.</p>
    {props.dirty && <p className={styles.notice}>В редакторе есть несохранённые изменения. Подстановка использует только сохранённую версию.</p>}
    {!can(user, PERMISSIONS.PUSH_QUALITY_PROFILE_READ)
      ? <PushPageState kind="empty" title="Нет доступа к подстановке" description="Требуется право чтения профилей проекта." />
      : !mappingUuid(props.evaluatorVersionId)
        ? <PushPageState kind="empty" title="Выберите сохранённую версию проверки" />
        : <MappingContext key={identity} {...props} identity={identity} />}
  </section>;
};

const PanelHeading = ({ onClose }: Pick<Props, 'onClose'>) => {
  const heading = useRef<HTMLHeadingElement>(null);
  useEffect(() => { heading.current?.focus(); }, []);
  return <header className={styles.heading}><h2 ref={heading} tabIndex={-1}>Подстановка переменных</h2>
    <PushButton appearance="subtle" onClick={onClose}>Свернуть подстановку</PushButton></header>;
};

const MappingContext = (props: Props & { identity: string }) => {
  const { projectId, evaluatorCode, evaluatorVersionId, profileId, profileVersion, datasetId, revisionId, identity, onContextChange } = props;
  const usages = useQuery({ ...metadataPolicy, queryKey: ['mapping-profile-options', identity], queryFn: async () => {
    const data = await getPushEvaluatorUsages(projectId, evaluatorCode);
    if (data.projectId !== projectId || data.evaluatorCode !== evaluatorCode) throw new Error('Wrong context');
    return data;
  } });
  const datasets = useQuery({ ...metadataPolicy, queryKey: ['mapping-dataset-options', identity],
    queryFn: ({ signal }) => listMappingDatasets(projectId, signal) });
  const revisions = useQuery({ ...metadataPolicy, queryKey: ['mapping-revision-options', identity, datasetId],
    queryFn: ({ signal }) => listMappingRevisions(projectId, datasetId, signal), enabled: mappingUuid(datasetId) });
  const profiles = usages.data?.summary.available && !usages.isError ? usages.data.rows.filter(row => row.kind !== 'ACTIVE_DRAFT'
    && row.bindingMode === 'PINNED' && row.evaluatorVersionId === evaluatorVersionId && row.profileId && mappingUuid(row.profileId)
    && row.version != null && row.version > 0) : [];
  const selectedProfile = profiles.find(row => row.profileId === profileId && String(row.version) === profileVersion);
  const selectedDataset = !datasets.isError && datasets.data?.find(row => row.id === datasetId);
  const selectedRevision = !revisions.isError && revisions.data?.find(row => row.id === revisionId && row.purpose === (selectedDataset || undefined)?.purpose);
  const ready = Boolean(selectedProfile && selectedDataset && selectedRevision);
  const pending = usages.isPending || datasets.isPending || (Boolean(datasetId) && revisions.isPending);
  const error = usages.error || datasets.error || revisions.error;
  return <>
    <div className={styles.selectors}>
      <PushField label="Опубликованный профиль и версия"><PushSelect value={selectedProfile ? `${profileId}:${profileVersion}` : ''}
        onChange={(_, value) => {
          const row = profiles.find(item => `${item.profileId}:${item.version}` === value.value);
          onContextChange({ contractProfileId: row?.profileId ?? null, contractProfileVersion: row ? String(row.version) : null });
        }} options={[{ value: '', label: usages.isPending ? 'Загружаем публикации…' : 'Выберите публикацию' },
          ...profiles.map(row => ({ value: `${row.profileId}:${row.version}`, label: `v${row.version} · ${row.profileName}` }))]} /></PushField>
      <PushField label="Набор данных"><PushSelect value={selectedDataset ? datasetId : ''}
        onChange={(_, value) => onContextChange({ testDatasetId: value.value || null, testRevisionId: null })}
        options={[{ value: '', label: datasets.isPending ? 'Загружаем наборы…' : 'Выберите набор' },
          ...(!datasets.isError ? datasets.data ?? [] : []).map(row => ({ value: row.id, label: row.name }))]} /></PushField>
      <PushField label="Зафиксированная ревизия"><PushSelect value={selectedRevision ? revisionId : ''} disabled={!selectedDataset}
        onChange={(_, value) => onContextChange({ testRevisionId: value.value || null })}
        options={[{ value: '', label: datasetId && revisions.isPending ? 'Загружаем ревизии…' : 'Выберите ревизию' },
          ...(!revisions.isError ? revisions.data ?? [] : []).filter(row => row.purpose === (selectedDataset || undefined)?.purpose)
            .map(row => ({ value: row.id, label: `Ревизия ${row.revisionNumber} · строк: ${row.itemCount}` }))]} /></PushField>
    </div>
    {error ? <PushPageState kind="error" title="Контекст подстановки недоступен" description={mappingFailureText(error)}
      actionLabel="Повторить загрузку" onAction={() => { void usages.refetch(); void datasets.refetch(); if (datasetId) void revisions.refetch(); }} />
      : pending ? <p className={styles.notice} role="status">Загружаем доступные источники…</p>
        : !profiles.length ? <PushPageState kind="empty" title="Нет публикаций с этой версией проверки" description="Нужна точная сохранённая привязка. Черновики и другие версии не подставляются автоматически." />
          : !datasets.data?.length ? <PushPageState kind="empty" title="Нет доступных наборов" description="Используйте активный регрессионный или калибровочный набор. Контрольные данные здесь недоступны." />
            : selectedDataset && !revisions.data?.length ? <PushPageState kind="empty" title="У набора нет зафиксированных ревизий" description="Зафиксируйте ревизию в разделе наборов данных и обновите список." />
              : !ready && <p className={styles.notice}>Выберите публикацию и зафиксированную ревизию. Затем отметьте от 1 до 10 строк.</p>}
    {ready && !error && <MappingRows key={JSON.stringify([identity, profileId, profileVersion, datasetId, revisionId])} {...props} />}
  </>;
};

const MappingRows = ({ projectId, evaluatorCode, evaluatorVersionId, profileId, profileVersion, datasetId, revisionId, identity }: Props & { identity: string }) => {
  const [cursors, setCursors] = useState([0]);
  const cursor = cursors[cursors.length - 1];
  const [selected, setSelected] = useState<PushEvaluatorMappingSourceItemV1[]>([]);
  // Private projections are component-local only: never a query cache, URL, storage or analytics payload.
  const [preview, setPreview] = useState<PushEvaluatorMappingPreviewV1>();
  const [failure, setFailure] = useState<string>();
  const [pending, setPending] = useState(false);
  const request = useRef<AbortController>();
  useEffect(() => () => { request.current?.abort(); }, []);
  const clearPreview = () => { request.current?.abort(); request.current = undefined; setPreview(undefined); setFailure(undefined); setPending(false); };
  const page = useQuery({ ...metadataPolicy, queryKey: ['mapping-source-items', identity, datasetId, revisionId, cursor],
    queryFn: ({ signal }) => listMappingSourceItems(projectId, datasetId, revisionId, cursor, signal) });
  const toggle = (row: PushEvaluatorMappingSourceItemV1) => {
    clearPreview();
    setSelected(items => items.some(item => item.itemId === row.itemId) ? items.filter(item => item.itemId !== row.itemId)
      : items.length < 10 ? [...items, row] : items);
  };
  const run = async () => {
    clearPreview(); const controller = new AbortController(); request.current = controller; setPending(true);
    try {
      const result = await previewEvaluatorMapping(projectId, evaluatorCode, evaluatorVersionId,
        { profileId, profileVersion: Number(profileVersion), datasetId, datasetRevisionId: revisionId, itemIds: selected.map(row => row.itemId) }, controller.signal);
      if (!controller.signal.aborted) setPreview(result);
    } catch (error) { if (!controller.signal.aborted) setFailure(mappingFailureText(error)); }
    finally { if (!controller.signal.aborted) setPending(false); }
  };
  return <>
    <div className={styles.selectionHeader}><h3>Строки для подстановки</h3><span role="status">Выбрано {selected.length} из 10</span></div>
    <p className={styles.notice}>Показаны номера строк ревизии, без исходных текстов и эталонных ответов. Выбор сохраняется между страницами.</p>
    {page.isPending ? <p role="status">Загружаем номера строк…</p>
      : page.isError ? <PushPageState kind="error" title="Строки недоступны" description={mappingFailureText(page.error)} actionLabel="Повторить загрузку строк" onAction={() => void page.refetch()} />
        : !page.data.items.length ? <p className={styles.notice}>В этой ревизии нет строк.</p>
          : <fieldset className={styles.rows}><legend className={styles.srOnly}>Выберите строки ревизии</legend>
            {page.data.items.map(row => <label key={row.itemId} className={styles.rowChoice}>
              <input type="checkbox" checked={selected.some(item => item.itemId === row.itemId)}
                disabled={selected.length >= 10 && !selected.some(item => item.itemId === row.itemId)} onChange={() => toggle(row)} />
              <span>Строка {row.ordinal}</span>
            </label>)}
          </fieldset>}
    <div className={styles.pagination}>
      <PushButton appearance="subtle" disabled={cursors.length === 1 || page.isFetching} onClick={() => setCursors(items => items.slice(0, -1))}>Предыдущие строки</PushButton>
      <span>Страница {cursors.length}</span>
      <PushButton appearance="subtle" disabled={!page.data?.nextAfterOrdinal || page.isFetching || page.isError}
        onClick={() => { if (page.data?.nextAfterOrdinal) setCursors(items => [...items, page.data.nextAfterOrdinal!]); }}>Следующие строки</PushButton>
    </div>
    {selected.length > 0 && <div className={styles.selected}><span>Выбранные строки:</span>
      {selected.map(row => <PushButton key={row.itemId} appearance="subtle" aria-label={`Убрать строку ${row.ordinal}`} onClick={() => toggle(row)}>№ {row.ordinal} · убрать</PushButton>)}
    </div>}
    <div className={styles.actions}>
      <PushButton appearance="primary" disabled={!selected.length || pending} onClick={() => void run()}>{pending ? 'Рассчитываем подстановку…' : 'Показать подстановку'}</PushButton>
      {pending && <PushButton onClick={clearPreview}>Отменить предпросмотр</PushButton>}
      {!pending && (preview || failure) && <PushButton appearance="subtle" onClick={clearPreview}>Скрыть результат</PushButton>}
    </div>
    {pending && <p role="status">Подготавливаем выбранные входные данные. Вызов языковой модели не выполняется.</p>}
    {failure && <p role="alert" className={styles.notice}>{failure}</p>}
    {preview && <MappingResult preview={preview} />}
  </>;
};

const MappingResult = ({ preview }: { preview: PushEvaluatorMappingPreviewV1 }) => <div className={styles.results} aria-label="Результат подстановки">
  <h3>Подстановка для {preview.rows.length} строк</h3>
  <p className={styles.notice}>Версия проверки v{preview.evaluatorVersion} · профиль v{preview.context.profileVersion} · ревизия данных {preview.dataset.revisionNumber}. Готовность входных данных не означает готовность модели или выпуска.</p>
  {preview.rows.map((row, index) => <section key={row.itemId} className={styles.resultRow} aria-label={row.ordinal ? `Подстановка строки ${row.ordinal}` : `Подстановка выбранной строки ${index + 1}`}>
    <header className={styles.resultHeading}><h4>{row.ordinal ? `Строка ${row.ordinal}` : `Выбранная строка ${index + 1}`}</h4>
      <PushStatusBadge tone={row.inputInvocationState === 'CALLABLE' ? 'informative' : 'neutral'}>{invocationLabels[row.inputInvocationState]}</PushStatusBadge></header>
    {row.sourceState !== 'READY' && <p className={styles.notice}>{preparationLabels[row.sourceState]}. Значения не подменяются пустой строкой.</p>}
    {row.inputs.length > 0 && <div className={styles.mapping}><table><caption className={styles.srOnly}>Переменные и значения</caption>
      <thead><tr><th>Переменная / источник</th><th>Состояние</th><th>Значение для подстановки</th></tr></thead>
      <tbody>{row.inputs.map(input => <tr key={input.name}>
        <th scope="row"><code>{input.name}</code><span className={styles.secondary}>{sourceLabels[input.source]} · {input.required ? 'обязательное' : 'необязательное'}</span></th>
        <td data-label="Состояние">{resolutionLabels[input.resolutionState]}<span className={styles.secondary}>{stateLabels[input.sourceState]}</span></td>
        <td data-label="Значение"><MappingValue input={input} /></td>
      </tr>)}</tbody>
    </table></div>}
    {row.conditions.length > 0 && <ul className={styles.conditions}>{row.conditions.map((condition, i) => <li key={i}>
      <code>{condition.inputName}</code> · {({ PRESENT: 'Наличие', EQUALS: 'Равенство', ONE_OF: 'Одно из значений', MATCHED: 'Совпадение' })[condition.operator]}: {condition.matched === null ? 'не рассчитано' : condition.matched ? 'выполнено' : 'не выполнено'}
    </li>)}</ul>}
    <details className={styles.details}><summary>Точные идентификаторы и причины</summary><dl>
      <dt>Идентификатор строки (UUID)</dt><dd><code>{row.itemId}</code></dd><dt>Версия строки</dt><dd>{row.itemRevision ?? 'Недоступна'}</dd>
      {row.sourceReasonCode && <><dt>Причина источника</dt><dd><code>{row.sourceReasonCode}</code></dd></>}
      {row.inputs.map(input => <React.Fragment key={input.name}><dt>{input.name}</dt><dd><code>{input.sourceStateReason} · {input.reason}</code></dd></React.Fragment>)}
    </dl></details>
  </section>)}
  <details className={styles.details}><summary>Контекст и версии обработчиков</summary><dl>
    <dt>Версия проверки</dt><dd><code>{preview.evaluatorVersionId}</code></dd>
    <dt>Публикация</dt><dd><code>{preview.context.publicationId}</code></dd>
    <dt>Ревизия данных</dt><dd><code>{preview.dataset.revisionId}</code></dd>
    <dt>Подготовка источника</dt><dd><code>{preview.sourceMaterializationVersion}</code></dd>
    <dt>Подстановка</dt><dd><code>{preview.inputResolutionVersion}</code></dd>
  </dl></details>
</div>;

const MappingValue = ({ input }: { input: PushEvaluatorInputMappingV1 }) => {
  if (input.valueVisibility === 'REFERENCE_METADATA_ONLY') return input.reference ? <>
    <span>Только метаданные справочника · {input.reference.state === 'AVAILABLE' ? 'доступен' : input.reference.state === 'NOT_EVALUATED' ? 'не проверен' : 'недоступен'}</span>
    <span className={styles.secondary}>Выбранных записей: {input.reference.selectedEntryCount ?? 'не установлено'}</span>
    <details className={styles.details}><summary>Версия и записи справочника</summary><code>{input.reference.versionId}</code>
      {input.reference.selectedEntryIds.map(id => <div key={id}><code>{id}</code></div>)}
      <p>Digest: <code>{input.reference.contentDigest ?? 'недоступен'}</code></p>
    </details>
  </> : <>Метаданные справочника недоступны</>;
  if ((input.valueVisibility === 'AVAILABLE' || input.valueVisibility === 'TRUNCATED') && input.valuePreview !== null) return <>
    <span className={styles.value}>{input.valuePreview}</span>
    {input.valueVisibility === 'TRUNCATED' && <span className={styles.secondary}>Показаны первые 2048 символов. Исполнительный вход не сокращается.</span>}
  </>;
  return <>{input.valueVisibility === 'OMITTED' ? 'Не передаётся' : 'Значение недоступно'}</>;
};
