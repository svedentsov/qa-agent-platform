import React, { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { DetailsDrawer } from '../../components';
import { useUserStore } from '../../state/useUserStore';
import { can, PERMISSIONS } from '../iam/permissions/permissionSelectors';
import { getPushEvaluatorUsages, type PushEvaluatorUsageRowV1 } from './pushEvaluatorApi';
import { PushButton, PushField, PushPageState, PushSelect, PushStatusBadge } from './PushQualityPlatformUi';
import { PushQualityNavigationLink } from './PushQualityNavigationLink';
import { pushProfileFamilyHref } from './pushProfileModel';
import { pushIdentityQuery, pushQualityKeys } from './pushQualityQueryKeys';
import { pushErrorText } from './pushQualityLabels';
import styles from './PushEvaluatorUsagesSheet.module.css';

const KIND_LABELS = { ACTIVE_DRAFT: 'Активный черновик', PUBLISHED: 'Опубликован', HISTORICAL: 'Исторический' };
const REASON_LABELS: Record<string, string> = {
  EVALUATOR_VERSION_NOT_FOUND: 'Указанная версия проверки не найдена.',
  EVALUATOR_VERSION_UNAVAILABLE: 'Не удалось прочитать указанную версию проверки.',
  EVALUATOR_VERSION_BINDING_MISMATCH: 'Версия не совпадает с сохранённой привязкой.',
  PUBLICATION_BINDING_MISSING: 'В публикации не сохранена точная привязка.',
  PUBLICATION_BINDING_MISMATCH: 'Привязка не совпадает со снимком публикации.',
  PUBLICATION_BINDING_AMBIGUOUS: 'В публикации найдено несколько несовместимых привязок.',
};

/** Accept only the server route for this exact profile revision in this project. */
export const safeEvaluatorUsageHref = (row: PushEvaluatorUsageRowV1, projectId: string): string | undefined => {
  if (!row.href.startsWith('/') || row.href.startsWith('//') || /[\\\u0000-\u0020]/.test(row.href)) return undefined;
  try {
    const url = new URL(row.href, 'https://push-quality.invalid');
    const expected = row.kind === 'ACTIVE_DRAFT' && row.draftId
      ? pushProfileFamilyHref(row.profileFamilyId, projectId, { draftId: row.draftId })
      : row.kind !== 'ACTIVE_DRAFT' && Number.isInteger(row.version) && row.version! > 0
        ? pushProfileFamilyHref(row.profileFamilyId, projectId, { version: row.version! }) : null;
    if (!expected || url.origin !== 'https://push-quality.invalid'
      || `${url.pathname}${url.search}` !== expected || url.hash) return undefined;
    return row.href;
  } catch { return undefined; }
};

export const PushEvaluatorUsagesSheet: React.FC<{
  projectId: string;
  evaluatorCode: string;
  evaluatorVersionId: string;
  evaluatorVersion?: number;
  open: boolean;
  onClose: () => void;
  onOpenContract?: (profileId: string, profileVersion: string) => void;
}> = ({ projectId, evaluatorCode, evaluatorVersionId, evaluatorVersion, open, onClose, onOpenContract }) => {
  const user = useUserStore(state => state.user);
  const canRead = can(user, PERMISSIONS.PUSH_QUALITY_PROFILE_READ);
  const [scope, setScope] = useState('all');
  const query = useQuery({
    ...pushIdentityQuery,
    queryKey: [...pushQualityKeys.evaluatorUsage(projectId, evaluatorCode), user?.id, user?.authorizationStamp, canRead],
    queryFn: async () => {
      const result = await getPushEvaluatorUsages(projectId, evaluatorCode);
      if (result.projectId !== projectId || result.evaluatorCode !== evaluatorCode) {
        throw new Error('Ответ об использовании относится к другой проверке или проекту.');
      }
      return result;
    },
    enabled: open && canRead && Boolean(projectId), retry: false, staleTime: 0,
  });
  // Revoked access and incomplete projections must not render cached rows or invented zero counts.
  const data = canRead && !query.isError ? query.data : undefined;
  const rows = data?.summary.available ? data.rows : [];
  const exactRows = rows.filter(row => row.bindingMode === 'PINNED' && row.evaluatorVersionId === evaluatorVersionId);
  const unresolved = rows.filter(row => row.bindingMode !== 'PINNED' || !row.evaluatorVersionId).length;
  const visibleRows = scope === 'selected' ? exactRows : rows;
  return <DetailsDrawer open={open} onOpenChange={value => { if (!value) onClose(); }}
    title="Где используется проверка" ariaLabel="Где используется проверка" size="large" modalType="non-modal"
    closeLabel="Закрыть использование проверки">
    <section className={styles.content} aria-label="Использование в выбранном проекте">
      <p className={styles.context}>Только выбранный проект · <code>{projectId}</code></p>
      <p className={styles.notice}>Это влияние внутри проекта, не глобальный охват. Уже опубликованные профили сохраняют точную версию проверки; смена текущей или рабочей версии не переписывает их.</p>
      {!canRead ? <PushPageState kind="empty" title="Нет доступа к использованию" description="Требуется право чтения профилей проекта." />
        : query.isPending ? <PushPageState kind="loading" title="Загружаем привязки" />
          : query.isError ? <PushPageState kind="error" title="Не удалось загрузить использование"
            description={pushErrorText(query.error, 'Повторите запрос. Данные не заменены нулевыми счётчиками.')}
            actionLabel="Повторить" onAction={() => void query.refetch()} />
            : data && !data.summary.available ? <PushPageState kind="empty" title="Полный список использования недоступен"
              description="Сервер не подтвердил полноту данных. Счётчики и привязки не показаны; это не означает, что проверка не используется."
              actionLabel="Повторить" onAction={() => void query.refetch()} />
              : data && <>
                <h2>Все версии проверки</h2>
                <dl className={styles.counts}>
                  <div><dt>Опубликованные профили</dt><dd>{data.summary.publishedProfileCount}</dd></div>
                  <div><dt>Активные черновики</dt><dd>{data.summary.activeDraftCount}</dd></div>
                  <div><dt>Профили по умолчанию</dt><dd>{data.summary.defaultProfileCount}</dd></div>
                  <div><dt>Исторические публикации</dt><dd>{data.summary.historicalPublishedProfileCount}</dd></div>
                </dl>
                <p className={styles.notice}>Счётчики относятся к коду <code>{evaluatorCode}</code>. «По умолчанию» — признак профиля, не дополнительная привязка.</p>
                <div className={styles.toolbar}>
                  <PushField label="Показать привязки"><PushSelect value={scope} onChange={(_, data) => setScope(data.value)} options={[
                    { value: 'all', label: `Все версии · ${rows.length}` },
                    { value: 'selected', label: `Выбранная ${evaluatorVersion ? `v${evaluatorVersion}` : 'версия'} · ${exactRows.length}` },
                  ]} /></PushField>
                  <PushButton appearance="subtle" disabled={query.isFetching} onClick={() => void query.refetch()}>Обновить</PushButton>
                </div>
                <p className={styles.notice}>Точная выбранная версия: <code>{evaluatorVersionId}</code>. Подтверждённых привязок: {exactRows.length}. Без точной версии: {unresolved}; они не включены в число выбранной версии.</p>
                {visibleRows.length === 0 ? <PushPageState kind="empty"
                  title={scope === 'selected' ? 'Подтверждённых привязок выбранной версии нет' : 'В этом проекте привязок нет'}
                  description={unresolved ? 'Проверьте строки без точной версии в списке всех версий.' : 'Использование в других проектах здесь не учитывается.'} />
                  : <ol className={styles.rows} aria-label="Привязки проверки к профилям">
                    {visibleRows.map((row, index) => {
                      const href = safeEvaluatorUsageHref(row, projectId);
                      const exact = row.bindingMode === 'PINNED' && row.evaluatorVersionId != null && row.evaluatorVersion != null;
                      return <li key={`${row.kind}:${row.draftId || row.profileId}:${index}`} className={styles.row}>
                        <div className={styles.rowHeading}>
                          <h3>{href ? <PushQualityNavigationLink href={href}>{row.profileName}</PushQualityNavigationLink> : row.profileName}</h3>
                          <PushStatusBadge>{KIND_LABELS[row.kind]}</PushStatusBadge>
                          {row.defaultProfile && <PushStatusBadge tone="informative">По умолчанию</PushStatusBadge>}
                        </div>
                        <dl className={styles.facts}>
                          <div><dt>Версия профиля</dt><dd>{row.kind === 'ACTIVE_DRAFT' ? `Черновик · ревизия ${row.draftRevision ?? 'не сохранена'}` : `v${row.version ?? 'не сохранена'}`}</dd></div>
                          <div><dt>Версия проверки</dt><dd>{exact ? <>v{row.evaluatorVersion} · <code>{row.evaluatorVersionId}</code></> : 'Не установлена'}</dd></div>
                          <div><dt>Привязка</dt><dd>{exact ? 'Точная версия' : 'Не разрешена'}{row.resolutionMode === 'INHERITED_FROM_GROUP' ? ' · унаследована от группы' : ' · явно задана'}</dd></div>
                          <div><dt>Источник версии</dt><dd>{row.resolutionSource === 'EVALUATOR_PUBLICATION' ? 'Точная публикация привязок проверки' : row.resolutionSource === 'PUBLICATION_SNAPSHOT' ? 'Неизменяемый снимок публикации' : row.resolutionSource === 'DRAFT_EXACT_VERSION' ? 'Точная версия в черновике' : 'Не сохранён'}</dd></div>
                        </dl>
                        {!exact && <p className={styles.notice}>{REASON_LABELS[row.resolutionReasonCode] ?? 'Точная версия не подтверждена сервером.'} Текущая версия не подставляется.</p>}
                        <details className={styles.provenance}><summary>Идентификаторы и отпечатки</summary><dl className={styles.facts}>
                          <div><dt>Семейство профиля</dt><dd><code>{row.profileFamilyId}</code></dd></div>
                          <div><dt>Заявленная версия проверки</dt><dd><code>{row.declaredEvaluatorVersionId ?? 'Не сохранена'}</code></dd></div>
                          <div><dt>Отпечаток профиля</dt><dd><code>{row.profileFingerprint ?? 'Не сохранён'}</code></dd></div>
                          <div><dt>Определение / инструкция модели</dt><dd><code>{row.definitionDigest ?? 'Не сохранён'}</code><br /><code>{row.promptDigest ?? 'Не сохранён'}</code></dd></div>
                        </dl></details>
                        {onOpenContract && exact && row.evaluatorVersionId === evaluatorVersionId && row.kind !== 'ACTIVE_DRAFT'
                          && row.profileId && row.version != null && <PushButton appearance="subtle"
                            onClick={() => onOpenContract(row.profileId!, String(row.version))}>
                            Контракт этой публикации
                          </PushButton>}
                      </li>;
                    })}
                  </ol>}
              </>}
    </section>
  </DetailsDrawer>;
};
