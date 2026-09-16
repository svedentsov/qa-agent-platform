import React, { useEffect, useRef } from 'react';
import { useQuery } from '@tanstack/react-query';
import { useUserStore } from '../../state/useUserStore';
import { can, PERMISSIONS } from '../iam/permissions/permissionSelectors';
import { getPushEvaluatorExecutionContract, getPushEvaluatorUsages } from './pushEvaluatorApi';
import { PushButton, PushField, PushPageState, PushSelect, PushStatusBadge } from './PushQualityPlatformUi';
import { pushIdentityQuery, pushQualityKeys } from './pushQualityQueryKeys';
import { pushErrorText } from './pushQualityLabels';
import styles from './PushEvaluatorExecutionContractPanel.module.css';

const BLOCKERS: Record<string, string> = {
  PROFILE_SNAPSHOT_EXECUTION_LINEAGE_UNAVAILABLE: 'Сохранён снимок профиля, но исполнительная публикация не подтверждена.',
  EVALUATOR_PUBLICATION_PROMPT_LINEAGE_UNAVAILABLE: 'В публикации не сохранена полная связь с инструкцией модели.',
  EVALUATOR_BINDING_MATERIAL_MISMATCH: 'Сохранённая версия проверки не совпадает с исполнительной привязкой.',
  EVALUATOR_PROMPT_LINEAGE_MISMATCH: 'Не удалось подтвердить точную инструкцию модели для публикации.',
  REFERENCE_VERSION_UNAVAILABLE: 'Точная версия справочника недоступна.',
  REFERENCE_SELECTION_UNAVAILABLE: 'Выбранные записи справочника недоступны.',
  REFERENCE_READ_UNAVAILABLE: 'Справочник не удалось прочитать.',
  MODEL_OBSERVATION_UNAVAILABLE: 'Модель сейчас недоступна для проверки конфигурации.',
  MODEL_RUNTIME_INCOMPATIBLE: 'Наблюдаемая модель не соответствует требованиям среды выполнения.',
  TRANSPORT_CONFIGURATION_UNAVAILABLE: 'Фактические параметры HTTP-запроса недоступны.',
  RUNTIME_CONTRACT_UNAVAILABLE: 'Исполнительная схема этой публикации недоступна.',
};
const uuid = (value: string) => /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(value);
const missing = 'Не установлено';

export const PushEvaluatorExecutionContractPanel: React.FC<{
  projectId: string;
  evaluatorCode: string;
  evaluatorVersionId: string;
  profileId: string;
  profileVersion: string;
  active: boolean;
  onContextChange: (profileId: string, profileVersion: string) => void;
  onClose: () => void;
}> = ({ projectId, evaluatorCode, evaluatorVersionId, profileId, profileVersion, active, onContextChange, onClose }) => {
  const user = useUserStore(state => state.user);
  const canRead = can(user, PERMISSIONS.PUSH_QUALITY_PROFILE_READ);
  const heading = useRef<HTMLHeadingElement>(null);
  useEffect(() => { if (active) heading.current?.focus(); }, [active]);
  const hasContext = Boolean(profileId || profileVersion);
  const ordinal = /^[1-9][0-9]*$/.test(profileVersion) ? Number(profileVersion) : 0;
  const validContext = uuid(profileId) && Number.isSafeInteger(ordinal) && ordinal > 0 && ordinal <= 2147483647;
  const usages = useQuery({
    ...pushIdentityQuery,
    queryKey: [...pushQualityKeys.evaluatorUsage(projectId, evaluatorCode), user?.id, user?.authorizationStamp, canRead],
    queryFn: async () => {
      const result = await getPushEvaluatorUsages(projectId, evaluatorCode);
      if (result.projectId !== projectId || result.evaluatorCode !== evaluatorCode) throw new Error('Привязки относятся к другому контексту.');
      return result;
    },
    enabled: active && canRead && Boolean(projectId), retry: false, staleTime: 0,
  });
  const query = useQuery({
    ...pushIdentityQuery,
    queryKey: ['push-evaluator-execution-contract', user?.id, user?.authorizationStamp, canRead,
      projectId, evaluatorCode, evaluatorVersionId, profileId, ordinal],
    queryFn: async () => {
      const result = await getPushEvaluatorExecutionContract(projectId, evaluatorCode, evaluatorVersionId, profileId, ordinal);
      if (result.projectId !== projectId || result.evaluatorCode !== evaluatorCode || result.evaluatorVersionId !== evaluatorVersionId
        || (result.context.profileId !== profileId && result.context.profileFamilyId !== profileId)
        || result.context.profileVersion !== ordinal || result.kind !== 'CURRENT_DEPENDENCY_PREVIEW'
        || result.providerCallMade || result.readinessEvidenceCreated) throw new Error('Сервер вернул другой контекст исполнения.');
      return result;
    },
    enabled: active && canRead && validContext && Boolean(projectId && evaluatorVersionId), retry: false, staleTime: 0,
  });
  if (!active) return null;
  const usageData = canRead && !usages.isError ? usages.data : undefined;
  const options = usageData?.summary.available ? usageData.rows.filter(row => row.kind !== 'ACTIVE_DRAFT'
    && row.bindingMode === 'PINNED' && row.evaluatorVersionId === evaluatorVersionId
    && row.profileId && uuid(row.profileId) && row.version != null && row.version > 0) : [];
  const selected = validContext ? `${profileId}:${ordinal}` : '';
  const data = canRead && !query.isError && !query.isFetching && validContext ? query.data : undefined;
  const inference = data?.resolvedInference;
  return <section className={styles.panel} aria-label="Контракт исполнения проверки">
    <header className={styles.heading}>
      <h2 ref={heading} tabIndex={-1}>Контракт исполнения в проекте</h2>
      <PushButton appearance="subtle" onClick={onClose}>Свернуть контракт</PushButton>
    </header>
    <p className={styles.notice}>Сохранённые настройки проверки и фактическая конфигурация выбранной публикации. Расчёт сейчас — не история вызова и не подтверждение качества. Вызов языковой модели не выполняется.</p>
    {!canRead ? <PushPageState kind="empty" title="Нет доступа к контракту" description="Требуется право чтения профилей проекта." /> : <>
      <div className={styles.toolbar}>
        <PushField label="Опубликованный профиль и версия"><PushSelect value={selected}
          onChange={(_, value) => {
            const row = options.find(option => `${option.profileId}:${option.version}` === value.value);
            if (row) onContextChange(row.profileId!, String(row.version));
          }} options={[
            { value: '', label: usages.isPending ? 'Загружаем публикации…' : 'Выберите точную публикацию' },
            ...(selected && !options.some(row => `${row.profileId}:${row.version}` === selected)
              ? [{ value: selected, label: `Профиль из ссылки · v${ordinal}` }] : []),
            ...options.map(row => ({ value: `${row.profileId}:${row.version}`, label: `${row.profileName} · профиль v${row.version}` })),
          ]} /></PushField>
        <PushButton appearance="subtle" disabled={!validContext || query.isFetching} onClick={() => void query.refetch()}>Обновить конфигурацию</PushButton>
      </div>
      {(usages.isError || usageData && !usageData.summary.available) && <p className={styles.notice}>Список публикаций недоступен. Точная ссылка проверяется сервером независимо от списка. <PushButton appearance="subtle" onClick={() => void usages.refetch()}>Повторить загрузку списка</PushButton></p>}
      {!hasContext ? <PushPageState kind="empty" title={usageData?.summary.available && options.length === 0
        ? 'Подтверждённых публикаций этой версии нет' : 'Выберите публикацию для сравнения'}
        description="Черновик или текущая версия профиля автоматически не подставляются." />
        : !validContext ? <PushPageState kind="error" title="Некорректная ссылка на публикацию" description="Выберите точный опубликованный профиль и его версию." />
          : query.isError ? <PushPageState kind="error" title="Контракт исполнения недоступен"
            description={pushErrorText(query.error, 'Проверьте привязку версии и доступ к проекту.')}
            actionLabel="Повторить" onAction={() => void query.refetch()} />
            : query.isPending || query.isFetching ? <PushPageState kind="loading" title="Сверяем зависимости публикации" />
              : data && <>
                <div className={styles.status}>
                  <PushStatusBadge tone={data.status === 'PARTIAL' ? 'warning' : 'neutral'}>{data.status === 'PARTIAL' ? 'Конфигурация неполная' : 'Зависимости разрешены'}</PushStatusBadge>
                  <span>Профиль v{data.context.profileVersion} · проверка v{data.evaluatorVersion}</span>
                  <time dateTime={data.observedAt}>{new Date(data.observedAt).toLocaleString('ru-RU')}</time>
                </div>
                {data.blockers.length > 0 && <ul className={styles.blockers}>{data.blockers.map(code => <li key={code}>{BLOCKERS[code] ?? 'Зависимость не подтверждена.'} <code>{code}</code></li>)}</ul>}
                <div className={styles.comparison}>
                  <table><caption>Сохранено в проверке и разрешено сейчас</caption><thead><tr><th scope="col">Параметр</th><th scope="col">Сохранено</th><th scope="col">Сейчас</th></tr></thead><tbody>
                    <tr><th scope="row">Модель</th><td data-label="Сохранено">{data.saved.configuredModelBinding.mode === 'PROJECT_DEFAULT' ? 'Модель проекта (объявленная привязка)' : data.saved.configuredModelBinding.modelRef ?? missing}</td><td data-label="Сейчас">{inference ? `${inference.provider} · ${inference.modelName}` : data.modelObservation.state === 'NOT_USED' ? 'Не используется' : missing}</td></tr>
                    <tr><th scope="row">Источник модели</th><td data-label="Сохранено">{data.saved.configuredModelBinding.mode === 'PROJECT_DEFAULT' ? 'Модель проекта' : 'Закреплённая модель'}</td><td data-label="Сейчас">{inference ? 'Закреплённая политика выполнения, не настройка проекта' : missing}</td></tr>
                    <tr><th scope="row">Температура</th><td data-label="Сохранено">{data.saved.modelConfiguration.temperature}</td><td data-label="Сейчас">{inference?.options.temperature ?? missing}</td></tr>
                    <tr><th scope="row">Максимум выходных токенов</th><td data-label="Сохранено">{data.saved.modelConfiguration.maxOutputTokens}</td><td data-label="Сейчас">{inference?.maxOutputTokens ?? missing}</td></tr>
                    <tr><th scope="row">Ожидание ответа HTTP</th><td data-label="Сохранено">Не задаётся в проверке</td><td data-label="Сейчас"><span>{data.currentTransport ? `${data.currentTransport.responseTimeoutMillis / 1000} с · фактическое` : missing}</span>{inference && <span className={styles.policy}>{inference.providerTimeoutPolicyMillis / 1000} с · политика</span>}</td></tr>
                    <tr><th scope="row">Схема результата</th><td data-label="Сохранено">{data.saved.runtimeConfiguration.output.schemaVersion}</td><td data-label="Сейчас">{data.effectiveRuntimeConfiguration?.output.schemaVersion ?? missing}</td></tr>
                  </tbody></table>
                </div>
                <h3>Точные справочники</h3>
                {data.references.length === 0 ? <p className={styles.notice}>{data.status === 'RESOLVED' ? 'В этой привязке справочники не используются.' : 'Манифест справочников не подтверждён.'}</p>
                  : <ul className={styles.references}>{data.references.map(reference => <li key={`${reference.type}:${reference.versionId}:${reference.selectedEntryIds.join()}`}>
                    <strong>{reference.type}</strong><br />
                    {reference.state === 'AVAILABLE' ? `Выбрано записей: ${reference.selectedEntryCount} из ${reference.sourceEntryCount}` : 'Содержимое недоступно; количество не установлено.'}
                  </li>)}</ul>}
                <details className={styles.details}><summary>Идентификаторы, отпечатки и полные параметры</summary>
                  <dl className={styles.facts}>
                    <div><dt>Публикация</dt><dd><code>{data.context.publicationId ?? 'Исполнительная публикация не подтверждена'}</code></dd></div>
                    <div><dt>Версия проверки</dt><dd><code>{data.evaluatorVersionId}</code></dd></div>
                    <div><dt>Профиль</dt><dd><code>{data.context.profileId}</code></dd></div>
                    <div><dt>Отпечаток конфигурационных зависимостей</dt><dd><code>{data.dependenciesFingerprint ?? 'Не вычислен: конфигурация неполная'}</code></dd></div>
                    <div><dt>Наблюдаемая модель</dt><dd><code>{data.modelObservation.runtimeFingerprint ?? missing}</code></dd></div>
                  </dl>
                  <p className={styles.notice}>Отпечаток не включает выбранные строки данных и не заменяет ключ конкретного вызова или контрольную оценку качества.</p>
                  <h3>Исполнительные параметры</h3><pre tabIndex={0} role="region" aria-label="Полные исполнительные параметры">{JSON.stringify({ inference: data.resolvedInference, transport: data.currentTransport,
                    runtime: data.effectiveRuntimeConfiguration, runtimeContracts: data.runtimeContracts, references: data.references }, null, 2)}</pre>
                </details>
              </>}
    </>}
  </section>;
};
