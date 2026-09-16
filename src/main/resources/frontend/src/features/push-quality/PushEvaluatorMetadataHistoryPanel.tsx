import React from 'react';
import { useInfiniteQuery } from '@tanstack/react-query';
import { useUserStore } from '../../state/useUserStore';
import { can } from '../iam/permissions/permissionSelectors';
import { getEvaluatorMetadataHistory } from './pushEvaluatorMetadataHistoryApi';
import { PushButton, PushPageState } from './PushQualityPlatformUi';
import { pushErrorText } from './pushQualityLabels';
import styles from './PushEvaluatorMetadataHistoryPanel.module.css';

export const PushEvaluatorMetadataHistoryPanel: React.FC<{
  projectId: string; evaluatorCode: string; active: boolean;
}> = ({ projectId, evaluatorCode, active }) => {
  const user = useUserStore(state => state.user);
  const canRead = can(user, 'PUSH_QUALITY_PROFILE_READ');
  const history = useInfiniteQuery({
    queryKey: ['push-evaluator-metadata-history', user?.id, user?.authorizationStamp, canRead, projectId, evaluatorCode],
    initialPageParam: null as { beforeRevision: number; definitionCreatedAt: string } | null,
    queryFn: ({ pageParam, signal }) => getEvaluatorMetadataHistory(projectId, evaluatorCode,
      pageParam?.beforeRevision ?? null, signal, pageParam?.definitionCreatedAt),
    getNextPageParam: page => page.nextBeforeRevision === null ? undefined
      : { beforeRevision: page.nextBeforeRevision, definitionCreatedAt: page.definitionCreatedAt },
    enabled: active && canRead, retry: false, gcTime: 0, placeholderData: undefined,
  });
  if (!canRead) return null;
  const pages = history.isError ? undefined : history.data?.pages;
  const items = pages?.flatMap(page => page.items) ?? [];
  return <section className={styles.timeline} aria-label="История названия и описания">
    <h3>История названия и описания</h3>
    {pages?.[0] && <p>Изменения фиксируются с {new Date(pages[0].recordingStartedAt).toLocaleString('ru-RU')}.
      Более ранние значения не восстановлены.</p>}
    {history.isPending && <PushPageState kind="loading" title="Загружаем изменения сведений" />}
    {history.isError && <PushPageState kind="error" title="История сведений недоступна"
      description={pushErrorText(history.error, 'Повторите загрузку.')}
      actionLabel="Повторить загрузку истории" onAction={() => void history.refetch()} />}
    {pages && items.length === 0 && <p>Зафиксированных изменений пока нет.</p>}
    <ol className={styles.events}>
      {items.map((item, index) => <li key={item.definitionRevision}>
        <details open={index === 0}>
          <summary><time dateTime={item.changedAt}>{new Date(item.changedAt).toLocaleString('ru-RU')}</time>
            {' · '}{item.changedBy}</summary>
          <dl className={styles.changes}>
            {item.previousLabel !== item.label && <>
              <div><dt>Название до изменения</dt><dd>{item.previousLabel}</dd></div>
              <div><dt>Название после изменения</dt><dd>{item.label}</dd></div>
            </>}
            {item.previousDescription !== item.description && <>
              <div><dt>Описание до изменения</dt><dd>{item.previousDescription || 'Не задано'}</dd></div>
              <div><dt>Описание после изменения</dt><dd>{item.description || 'Не задано'}</dd></div>
            </>}
          </dl>
        </details>
      </li>)}
    </ol>
    {pages && history.hasNextPage && <PushButton disabled={history.isFetchingNextPage}
      onClick={() => void history.fetchNextPage()}>
      {history.isFetchingNextPage ? 'Загружаем…' : 'Показать более ранние изменения'}
    </PushButton>}
  </section>;
};
