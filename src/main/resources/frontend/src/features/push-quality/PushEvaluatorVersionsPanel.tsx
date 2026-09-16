import React, { useRef, useState } from 'react';
import { useMutation, useQuery } from '@tanstack/react-query';
import { ApiError } from '../../api';
import { confirmAction } from '../../components/confirmation';
import {
  createGlobalPushEvaluatorIdempotencyKey, createGlobalPushEvaluatorVersion,
  getGlobalPushEvaluatorVersion, getProjectPushEvaluatorDefinitionVersion,
  type PushGlobalEvaluatorDetailV1, type PushGlobalEvaluatorEnvelope,
  type PushGlobalEvaluatorVersionV1, type CreatePushGlobalEvaluatorVersionRequestV1,
} from './pushGlobalEvaluatorApi';
import { PushButton, PushFeedbackBanner, PushField, PushPageState, PushSelect } from './PushQualityPlatformUi';
import { pushErrorText } from './pushQualityLabels';
import styles from './PushEvaluatorDetailWorkspace.module.css';
import { PushEvaluatorMetadataHistoryPanel } from './PushEvaluatorMetadataHistoryPanel';

const canonicalJson = (value: unknown) => JSON.stringify(value, (_key, current) => (
  current && typeof current === 'object' && !Array.isArray(current)
    ? Object.fromEntries(Object.keys(current).sort().map(key => [key, current[key]]))
    : current
), 2);

/** Only immutable fields participate. Current name/description are NOT historical data. */
export const evaluatorVersionDiffFields = (version: PushGlobalEvaluatorVersionV1) => ({
  'Содержание': canonicalJson(version.content),
  'Скомпилированная инструкция модели': version.compiledPrompt,
  'Модель': canonicalJson(version.modelConfiguration),
  'Входы и схема результата': canonicalJson(version.runtimeConfiguration),
});

type RestoreOperation = {
  evaluatorCode: string;
  projectId: string;
  sourceVersionId: string;
  sourceVersion: number;
  etag: string;
  idempotencyKey: string;
  body: CreatePushGlobalEvaluatorVersionRequestV1;
};

const unknownRestoreOutcome = (error: unknown) => !(error instanceof ApiError)
  || error.status >= 500 || error.status === 408;

export const PushEvaluatorVersionsPanel: React.FC<{
  projectId: string;
  evaluatorCode: string;
  detail: PushGlobalEvaluatorEnvelope<PushGlobalEvaluatorDetailV1>;
  canManage: boolean;
  canCompare: boolean;
  comparisonAvailable: boolean;
  active: boolean;
  baseVersionId: string;
  compareVersionId: string;
  onCompare: (baseVersionId: string, compareVersionId: string) => void;
  onCompareOnData: (baseVersionId: string, compareVersionId: string) => void;
  onOpenVersion: (versionId: string) => void;
  onRestored: (versionId: string) => void;
}> = ({ projectId, evaluatorCode, detail, canManage, canCompare, comparisonAvailable, active, baseVersionId,
  compareVersionId, onCompare, onCompareOnData, onOpenVersion, onRestored }) => {
  const versions = detail.resource.versions;
  const selectedId = compareVersionId || detail.resource.definition.currentVersionId || '';
  const selected = versions.find(item => item.versionId === selectedId);
  const baselineId = baseVersionId || selected?.baseVersionId || '';
  const belongs = (id: string) => versions.some(item => item.versionId === id);
  const readVersion = async (id: string) => {
    const result = await (canManage
      ? getGlobalPushEvaluatorVersion(evaluatorCode, id)
      : getProjectPushEvaluatorDefinitionVersion(projectId, evaluatorCode, id));
    if (result.resource.evaluatorCode !== evaluatorCode || result.resource.versionId !== id) {
      throw new Error('Получены данные другой версии. Повторите загрузку.');
    }
    return result;
  };
  const queryKey = ['push-evaluator-definition-version', projectId, evaluatorCode, canManage];
  const baseline = useQuery({
    queryKey: [...queryKey, baselineId], queryFn: () => readVersion(baselineId),
    enabled: active && belongs(baselineId), retry: false, placeholderData: undefined,
  });
  const candidate = useQuery({
    queryKey: [...queryKey, selectedId], queryFn: () => readVersion(selectedId),
    enabled: active && belongs(selectedId), retry: false, placeholderData: undefined,
  });
  const [notice, setNotice] = useState<{ evaluatorCode: string; projectId: string; text: string } | null>(null);
  const [pendingRestore, setPendingRestore] = useState<RestoreOperation | null>(null);
  const [confirming, setConfirming] = useState(false);
  const confirmingRef = useRef(false);
  const selectionIdentity = JSON.stringify([
    evaluatorCode, projectId, selectedId, detail.etag,
    detail.resource.definition.currentVersionId, canManage, active,
  ]);
  const currentSelectionRef = useRef(selectionIdentity);
  currentSelectionRef.current = selectionIdentity;
  const currentScopeRef = useRef({ evaluatorCode, projectId });
  currentScopeRef.current = { evaluatorCode, projectId };
  const candidateVersion = belongs(selectedId)
    && candidate.data?.resource.evaluatorCode === evaluatorCode
    && candidate.data.resource.versionId === selectedId ? candidate.data.resource : undefined;
  const baselineVersion = belongs(baselineId)
    && baseline.data?.resource.evaluatorCode === evaluatorCode
    && baseline.data.resource.versionId === baselineId ? baseline.data.resource : undefined;
  const restore = useMutation({
    mutationFn: (operation: RestoreOperation) => createGlobalPushEvaluatorVersion(
      operation.evaluatorCode, operation.etag, operation.idempotencyKey, operation.body,
    ),
    retry: false,
    onError: error => {
      // A network/5xx failure can arrive after the server has committed the version.
      // Keep the original key, ETag and body for an exact retry of that logical request.
      if (!unknownRestoreOutcome(error)) setPendingRestore(null);
    },
    onSuccess: (created, operation) => {
      setPendingRestore(null);
      if (currentScopeRef.current.evaluatorCode !== operation.evaluatorCode
        || currentScopeRef.current.projectId !== operation.projectId) return;
      setNotice({ evaluatorCode, projectId,
        text: `Создана новая v${created.resource.version}. Рабочая версия и подключения профилей не изменены.` });
      onRestored(created.resource.versionId);
    },
  });
  const restoreSelected = async () => {
    if (!canManage || !active || !candidateVersion || candidate.isFetching || candidate.isError
      || selectedId === detail.resource.definition.currentVersionId
      || pendingRestore || restore.isPending || confirmingRef.current) return;
    const identity = selectionIdentity;
    const source = candidateVersion;
    const restoreBody = structuredClone({
      baseVersionId: detail.resource.definition.currentVersionId,
      content: source.content, modelConfiguration: source.modelConfiguration,
      runtimeConfiguration: source.runtimeConfiguration,
    });
    confirmingRef.current = true;
    setConfirming(true);
    try {
      if (!await confirmAction({
        title: `Создать новую версию из v${source.version}?`,
        message: 'Содержание, модель и настройки выполнения будут скопированы. Название, описание, рабочая версия и подключения профилей не изменятся.',
        confirmLabel: 'Создать новую версию', cancelLabel: 'Отмена', tone: 'warning',
      }) || currentSelectionRef.current !== identity) return;
      const operation: RestoreOperation = {
        evaluatorCode, projectId, sourceVersionId: source.versionId,
        sourceVersion: source.version, etag: detail.etag,
        idempotencyKey: createGlobalPushEvaluatorIdempotencyKey('restore'),
        body: restoreBody,
      };
      setNotice(null);
      setPendingRestore(operation);
      restore.mutate(operation);
    } finally {
      confirmingRef.current = false;
      setConfirming(false);
    }
  };
  const before = baselineVersion && evaluatorVersionDiffFields(baselineVersion);
  const after = candidateVersion && evaluatorVersionDiffFields(candidateVersion);
  return <section className={styles.singleTab} aria-label="История версий проверки">
    <h2>Версии и изменения</h2>
    <p>Сравниваются только сохранённые данные версий. История названия и описания не входит в это сравнение.</p>
    <div className={styles.compareSelectors}>
      <PushField label="Базовая версия"><PushSelect value={baselineId} onChange={event => onCompare(event.target.value, selectedId)}>
        <option value="">Выберите версию</option>
        {versions.map(item => <option value={item.versionId} key={item.versionId}>v{item.version}</option>)}
      </PushSelect></PushField>
      <PushField label="Сравниваемая версия"><PushSelect value={selectedId} onChange={event => onCompare(baselineId, event.target.value)}>
        {versions.map(item => <option value={item.versionId} key={item.versionId}>v{item.version}{item.current ? ' · текущая' : ''}{item.production ? ' · рабочая' : ''}</option>)}
      </PushSelect></PushField>
    </div>
    {!versions.length && <PushPageState kind="empty" title="Версий пока нет"
      description="Первая сохранённая версия появится здесь после создания инструкции." />}
    {(Boolean(baselineId) && !belongs(baselineId) || Boolean(selectedId) && !belongs(selectedId))
      && <PushFeedbackBanner intent="error" title="Версия не найдена">Выберите одну из версий этой проверки.</PushFeedbackBanner>}
    {(baseline.isFetching || candidate.isFetching) && <PushPageState kind="loading" title="Загружаем версии" />}
    {(baseline.isError || candidate.isError) && <PushPageState kind="error" title="Не удалось загрузить сравнение" description={pushErrorText(baseline.error || candidate.error, 'Повторите загрузку.')} actionLabel="Повторить" onAction={() => {
      if (active && baseline.isError && belongs(baselineId)) void baseline.refetch();
      if (active && candidate.isError && belongs(selectedId)) void candidate.refetch();
    }} />}
    {notice?.evaluatorCode === evaluatorCode && notice.projectId === projectId
      && <PushFeedbackBanner intent="success" title="Версия создана">{notice.text}</PushFeedbackBanner>}
    {restore.isError && (pendingRestore ? (
      <PushFeedbackBanner intent="warning" title="Результат создания пока неизвестен">
        Ответ на создание версии из v{pendingRestore.sourceVersion} проверки {pendingRestore.evaluatorCode} не получен.
        Повторная отправка проверит тот же запрос без создания дубликата.
        <PushButton disabled={!canManage || !active || pendingRestore.evaluatorCode !== evaluatorCode
          || pendingRestore.projectId !== projectId || restore.isPending}
          onClick={() => restore.mutate(pendingRestore)}>Повторить тот же запрос</PushButton>
      </PushFeedbackBanner>
    ) : <PushFeedbackBanner intent="error" title="Версия не создана">{pushErrorText(restore.error, 'Обновите данные и повторите. Текущая версия могла измениться.')}</PushFeedbackBanner>)}
    <div className={styles.compareSelectors}>
      <PushButton disabled={!selected} onClick={() => onOpenVersion(selectedId)}>Открыть определение{selected ? ` v${selected.version}` : ''}</PushButton>
      {canCompare && <PushButton appearance="primary"
        disabled={!comparisonAvailable || !baselineVersion || !candidateVersion || baselineId === selectedId}
        onClick={() => onCompareOnData(baselineId, selectedId)}>Сравнить на данных</PushButton>}
      {canManage && <PushButton disabled={!candidateVersion || candidate.isFetching || candidate.isError
        || selectedId === detail.resource.definition.currentVersionId || Boolean(pendingRestore)
        || restore.isPending || confirming || !active}
        onClick={() => void restoreSelected()}>Создать новую версию из выбранной</PushButton>}
    </div>
    {canCompare && !comparisonAvailable && <p>Сравнение на данных появится после включения раздела качества для этого окружения.</p>}
    {!baselineId && selected && <p>У этой версии нет предыдущей версии. Выберите базу для сравнения.</p>}
    {before && after && Object.entries(after).map(([field, value]) => <details key={field} data-evaluator-version-diff className={styles.versionDiff} open={value !== before[field as keyof typeof before]}>
      <summary>{field} — {value === before[field as keyof typeof before] ? 'без изменений' : 'изменено'}</summary>
      <div className={styles.diffColumns}>
        <div><h3>База v{baselineVersion!.version}</h3><pre>{before[field as keyof typeof before]}</pre></div>
        <div><h3>Версия v{candidateVersion!.version}</h3><pre>{value}</pre></div>
      </div>
    </details>)}
    <h3>Все версии</h3>
    <div className={styles.historyTableScroll} tabIndex={0} role="region" aria-label="Все версии: таблица с горизонтальной прокруткой"><table><thead><tr><th>Версия</th><th>Создана</th><th>Автор</th><th>Содержимое</th></tr></thead><tbody>
      {versions.map(item => <tr key={item.versionId}>
        <td><PushButton appearance="subtle" onClick={() => onOpenVersion(item.versionId)}>v{item.version}{item.current ? ' · текущая' : ''}{item.production ? ' · рабочая' : ''}</PushButton></td>
        <td>{new Date(item.createdAt).toLocaleString('ru-RU')}</td><td>{item.createdBy}</td><td><code title={item.contentDigest}>{item.contentDigest.slice(0, 12)}</code></td>
      </tr>)}
    </tbody></table></div>
    <PushEvaluatorMetadataHistoryPanel projectId={projectId} evaluatorCode={evaluatorCode} active={active} />
  </section>;
};
