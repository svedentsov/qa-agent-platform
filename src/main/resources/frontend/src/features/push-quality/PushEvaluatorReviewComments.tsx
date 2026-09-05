import { useInfiniteQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import { MessageSquarePlus, ThumbsDown, ThumbsUp } from 'lucide-react';
import React, { type FormEvent, useMemo, useState } from 'react';
import {
  PushButton,
  PushFeedbackBanner,
  PushField,
  PushInput,
  PushPageState,
  PushSelect,
  PushStatusBadge,
  PushTextarea,
} from './PushQualityPlatformUi';
import {
  createPushEvaluatorReviewFeedback,
  createPushEvaluatorReviewFeedbackIdempotencyKey,
  listPushEvaluatorReviewFeedback,
  reviewerSentimentLabel,
  type CreatePushEvaluatorReviewFeedbackRequestV1,
  type PushEvaluatorReviewerSentimentV1,
} from './pushEvaluatorReviewFeedbackApi';
import { pushErrorText } from './pushQualityLabels';
import { pushIdentityQuery } from './pushQualityQueryKeys';
import styles from './PushEvaluatorReviewComments.module.css';

type ReviewDraft = {
  sentiment: PushEvaluatorReviewerSentimentV1;
  pushTitle: string;
  pushDescription: string;
  reviewerComment: string;
  proposedTitle: string;
  proposedDescription: string;
};

const EMPTY_DRAFT: ReviewDraft = {
  sentiment: 'DISLIKE',
  pushTitle: '',
  pushDescription: '',
  reviewerComment: '',
  proposedTitle: '',
  proposedDescription: '',
};

const formatDateTime = (value: string): string => {
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return 'Дата неизвестна';
  return new Intl.DateTimeFormat(
    'ru-RU',
    {
      day: '2-digit',
      month: '2-digit',
      year: 'numeric',
      hour: '2-digit',
      minute: '2-digit',
      second: '2-digit',
    },
  ).format(date);
};

export type PushEvaluatorReviewCommentsProps = {
  projectId: string;
  evaluatorCode: string;
  observedEvaluatorVersionId?: string;
  canCreate: boolean;
  active: boolean;
};

export const PushEvaluatorReviewComments: React.FC<
  PushEvaluatorReviewCommentsProps
> = ({
  projectId,
  evaluatorCode,
  observedEvaluatorVersionId,
  canCreate,
  active,
}) => {
  const queryClient = useQueryClient();
  const [formOpen, setFormOpen] = useState(false);
  const [draft, setDraft] = useState<ReviewDraft>(EMPTY_DRAFT);
  const [notice, setNotice] = useState('');
  const queryKey = useMemo(
    () => ['push-quality', 'evaluator-review-feedback', projectId, evaluatorCode],
    [evaluatorCode, projectId],
  );
  const feedback = useInfiniteQuery({
    queryKey,
    queryFn: ({ pageParam }) => listPushEvaluatorReviewFeedback(
      projectId,
      evaluatorCode,
      pageParam,
    ),
    initialPageParam: undefined as string | undefined,
    getNextPageParam: page => page.nextCursor ?? undefined,
    enabled: active && Boolean(projectId && evaluatorCode),
    ...pushIdentityQuery,
  });
  const create = useMutation({
    mutationFn: (body: CreatePushEvaluatorReviewFeedbackRequestV1) => (
      createPushEvaluatorReviewFeedback(
        projectId,
        evaluatorCode,
        body,
        createPushEvaluatorReviewFeedbackIdempotencyKey('create'),
      )
    ),
    onSuccess: async () => {
      setDraft(EMPTY_DRAFT);
      setFormOpen(false);
      setNotice('Комментарий сохранён и привязан к проверке.');
      await queryClient.invalidateQueries({ queryKey });
    },
  });
  const items = feedback.data?.pages.flatMap(page => page.items) ?? [];

  const submit = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    setNotice('');
    create.mutate({
      sentiment: draft.sentiment,
      pushTitle: draft.pushTitle.trim(),
      pushDescription: draft.pushDescription.trim(),
      reviewerComment: draft.reviewerComment.trim() || null,
      proposedTitle: draft.proposedTitle.trim() || null,
      proposedDescription: draft.proposedDescription.trim() || null,
      observedEvaluatorVersionId: observedEvaluatorVersionId || null,
    });
  };

  return (
    <section
      className={styles.root}
      aria-label={`Комментарии ревьюверов: ${evaluatorCode}`}
      data-evaluator-review-comments="true"
    >
      <header className={styles.toolbar}>
        <div>
          <h2>Комментарии ревьюверов</h2>
          <p>Примеры обратной связи для анализа и калибровки проверки.</p>
        </div>
        {canCreate && (
          <PushButton
            appearance="secondary"
            icon={<MessageSquarePlus aria-hidden="true" />}
            aria-expanded={formOpen}
            aria-controls="push-review-feedback-form"
            onClick={() => {
              setFormOpen(value => !value);
              setNotice('');
            }}
          >
            Добавить
          </PushButton>
        )}
      </header>

      {notice && (
        <PushFeedbackBanner intent="success" title="Готово">
          {notice}
        </PushFeedbackBanner>
      )}

      {formOpen && (
        <form id="push-review-feedback-form" className={styles.form} onSubmit={submit}>
          <PushField label="Статус" required>
            <PushSelect
              value={draft.sentiment}
              onChange={(_, data) => setDraft(value => ({
                ...value,
                sentiment: data.value as PushEvaluatorReviewerSentimentV1,
              }))}
            >
              <option value="DISLIKE">Не нравится</option>
              <option value="LIKE">Нравится</option>
            </PushSelect>
          </PushField>
          <PushField label="Заголовок пуша" required>
            <PushInput
              required
              maxLength={5000}
              value={draft.pushTitle}
              onChange={(_, data) => setDraft(value => ({
                ...value,
                pushTitle: data.value,
              }))}
            />
          </PushField>
          <PushField className={styles.fullWidth} label="Текст пуша" required>
            <PushTextarea
              required
              rows={3}
              maxLength={10000}
              value={draft.pushDescription}
              onChange={(_, data) => setDraft(value => ({
                ...value,
                pushDescription: data.value,
              }))}
            />
          </PushField>
          <PushField
            className={styles.fullWidth}
            label="Комментарий ревьювера"
            hint="Что хорошо или плохо и почему"
          >
            <PushTextarea
              rows={4}
              maxLength={20000}
              value={draft.reviewerComment}
              onChange={(_, data) => setDraft(value => ({
                ...value,
                reviewerComment: data.value,
              }))}
            />
          </PushField>
          <PushField label="Предлагаемый заголовок">
            <PushInput
              maxLength={5000}
              value={draft.proposedTitle}
              onChange={(_, data) => setDraft(value => ({
                ...value,
                proposedTitle: data.value,
              }))}
            />
          </PushField>
          <PushField label="Предлагаемый текст">
            <PushTextarea
              rows={2}
              maxLength={10000}
              value={draft.proposedDescription}
              onChange={(_, data) => setDraft(value => ({
                ...value,
                proposedDescription: data.value,
              }))}
            />
          </PushField>
          {create.isError && (
            <PushFeedbackBanner
              className={styles.fullWidth}
              intent="error"
              title="Комментарий не сохранён"
            >
              {pushErrorText(
                create.error,
                'Повторите сохранение после восстановления связи.',
              )}
            </PushFeedbackBanner>
          )}
          <div className={`${styles.actions} ${styles.fullWidth}`}>
            <PushButton
              appearance="secondary"
              onClick={() => {
                setFormOpen(false);
                create.reset();
              }}
            >
              Отмена
            </PushButton>
            <PushButton
              appearance="primary"
              type="submit"
              disabled={create.isPending}
            >
              {create.isPending ? 'Сохраняем…' : 'Сохранить комментарий'}
            </PushButton>
          </div>
        </form>
      )}

      {feedback.isLoading && (
        <PushPageState kind="loading" title="Загружаем комментарии…" />
      )}
      {feedback.isError && (
        <PushPageState
          kind="error"
          title="Не удалось загрузить комментарии"
          description={pushErrorText(
            feedback.error,
            'Проверьте соединение и повторите запрос.',
          )}
          actionLabel="Повторить"
          onAction={() => void feedback.refetch()}
        />
      )}
      {!feedback.isLoading && !feedback.isError && items.length === 0 && (
        <PushPageState
          kind="empty"
          title="Комментариев пока нет"
          description="Добавьте пример пуша и зафиксируйте решение ревьювера."
        />
      )}
      {items.length > 0 && (
        <ol className={styles.list}>
          {items.map(item => (
            <li key={item.id} className={styles.comment}>
              <header className={styles.commentHeader}>
                <PushStatusBadge
                  tone={item.sentiment === 'LIKE' ? 'success' : 'danger'}
                  icon={item.sentiment === 'LIKE'
                    ? <ThumbsUp aria-hidden="true" />
                    : <ThumbsDown aria-hidden="true" />}
                >
                  {reviewerSentimentLabel(item.sentiment)}
                </PushStatusBadge>
                <span title={item.createdAt}>{formatDateTime(item.createdAt)}</span>
              </header>
              <blockquote className={styles.pushExample}>
                <strong>{item.pushTitle}</strong>
                <p>{item.pushDescription}</p>
              </blockquote>
              <p className={styles.reviewerComment}>
                {item.reviewerComment || 'Текстовый комментарий не указан.'}
              </p>
              {(item.proposedTitle || item.proposedDescription) && (
                <details className={styles.details}>
                  <summary>Предложенная редакция</summary>
                  {item.proposedTitle && <strong>{item.proposedTitle}</strong>}
                  {item.proposedDescription && <p>{item.proposedDescription}</p>}
                </details>
              )}
              <footer className={styles.metadata}>
                <span>{item.reviewerName}</span>
                {item.sourceName && (
                  <span>
                    {item.sourceName}
                    {item.sourceRowNumber ? ` · строка ${item.sourceRowNumber}` : ''}
                  </span>
                )}
                {item.evaluatorLinks.length > 1 && (
                  <span>Связано проверок: {item.evaluatorLinks.length}</span>
                )}
              </footer>
            </li>
          ))}
        </ol>
      )}
      {feedback.hasNextPage && (
        <div className={styles.loadMore}>
          <PushButton
            appearance="secondary"
            disabled={feedback.isFetchingNextPage}
            onClick={() => void feedback.fetchNextPage()}
          >
            {feedback.isFetchingNextPage ? 'Загружаем…' : 'Показать ещё'}
          </PushButton>
        </div>
      )}
    </section>
  );
};

export default PushEvaluatorReviewComments;
