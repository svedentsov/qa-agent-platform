import { useQuery } from '@tanstack/react-query';
import { getPushGoldenPublication } from './pushDatasetMvpStore';
import { PushPageState, PushFeedbackBanner, PushFeedbackBody } from './PushQualityPlatformUi';
import styles from './PushGoldenDatasetLifecyclePanel.module.css';

const labels: Record<string, string> = {
  CONTROL_PENDING: 'Ожидает независимого контроля', CONTROL_PREPARING: 'Подготовка независимого контроля',
  CONTROL_RUNNING: 'Независимый контроль выполняется', CONTROL_PASSED: 'Контроль пройден, публикация ожидается',
  CONTROL_FAILED: 'Независимый контроль не пройден', RELEASED: 'Ревизия опубликована', FAILED: 'Завершено с ошибкой',
  GENERATING: 'Подготовка контрольных примеров', ISOLATING: 'Проверка независимости контроля',
  RUNNING: 'Контроль выполняется', COMPLETED: 'Контроль завершён',
};
const active = new Set(['CONTROL_PENDING', 'CONTROL_PREPARING', 'CONTROL_RUNNING', 'CONTROL_PASSED',
  'GENERATING', 'ISOLATING', 'RUNNING']);

export const PushGoldenPublicationPanel = ({ projectId, datasetId }: { projectId: string; datasetId: string }) => {
  const result = useQuery({
    queryKey: ['push-golden-publication', projectId, datasetId],
    placeholderData: undefined,
    queryFn: () => getPushGoldenPublication(projectId, datasetId), retry: false,
    refetchInterval: query => active.has(query.state.data?.publication?.state ?? '')
      || active.has(query.state.data?.control?.state ?? '') ? 3000 : false,
  });
  if (result.isLoading) return <PushPageState kind="loading" title="Загружаем состояние публикации" variant="compact" />;
  if (result.error || !result.data) return <PushPageState kind="error" title="Не удалось загрузить состояние публикации"
    description="Данные контроля недоступны. Это не означает, что набор прошёл проверку."
    actionLabel="Повторить" onAction={() => { void result.refetch(); }} variant="compact" />;
  const { publication, control, publishedRevisionId } = result.data;
  const failure = publication?.failureCode ?? control?.failureCode;
  const released = publication?.state === 'RELEASED' && !!publication.releasedRevisionId
    && publication.releasedRevisionId === publishedRevisionId;
  const inconsistent = publication?.state === 'RELEASED' && !released;
  const title = inconsistent ? 'Несогласованное состояние публикации' : publication ? labels[publication.state] ?? publication.state
    : control ? labels[control.state] ?? control.state : 'Публикация ещё не подготовлена';
  return <div className={styles.datasetControlFlow} data-golden-publication={publication?.state ?? control?.state ?? 'NOT_STARTED'}>
    <PushFeedbackBanner intent={failure || inconsistent ? 'error' : released ? 'success' : 'info'} title={title}>
      <PushFeedbackBody>
        {released ? 'Эта ревизия опубликована через независимый контроль.'
          : 'Готовность и завершение контроля не означают публикацию новой ревизии.'}
        {failure && <span> Код причины: <code>{failure}</code>.</span>}
      </PushFeedbackBody>
    </PushFeedbackBanner>
    <dl className={styles.datasetReleaseFacts}>
      {control && <>
        <div><dt>Подготовлено контрольных примеров</dt><dd>{control.preparedItems} / {control.requiredItems}</dd></div>
        <div><dt>Проверено контрольных примеров</dt><dd>{control.completedItems == null ? 'Прогон не начат' : `${control.completedItems} / ${control.requiredItems}`}</dd></div>
        <div><dt>Прогон подготовки</dt><dd>{control.preparationRunId}</dd></div>
      </>}
      {publication && <>
        <div><dt>Кандидат</dt><dd>{publication.candidateRevisionId}</dd></div>
        <div><dt>Версия проверки</dt><dd>{publication.evaluatorVersionId}</dd></div>
      </>}
      {(publication?.controlRunId ?? control?.testRunId) && <div><dt>Прогон контроля</dt><dd>{publication?.controlRunId ?? control?.testRunId}</dd></div>}
      {publishedRevisionId && <div><dt>Опубликованная ревизия</dt><dd>{publishedRevisionId}</dd></div>}
      {(publication?.updatedAt ?? control?.updatedAt) && <div><dt>Обновлено</dt><dd>{new Date((publication?.updatedAt ?? control?.updatedAt)!).toLocaleString('ru-RU')}</dd></div>}
    </dl>
  </div>;
};
