import React, { useEffect, useMemo, useRef, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  Archive,
  CheckCircle2,
  DatabaseZap,
  RefreshCw,
  RotateCcw,
  Search,
  ShieldAlert,
  ThumbsDown,
  ThumbsUp,
  XCircle,
} from 'lucide-react';
import { api } from '../../api';
import { Field } from '../../components/FormFields';
import { SearchInput } from '../../components/SearchInput';
import { PageHeader } from '../../components/containers/PageHeader';
import { Badge, Button, Checkbox, Input, Select, Textarea } from '../../components/elements';
import { PageState } from '../../components/feedback';
import { platformToast } from '../../components/toast';
import { useUserStore, userAuditActor } from '../../state/useUserStore';
import type {
  AgentExperienceAuditEvent,
  AgentExperienceMemoryDiagnostics,
  AgentExperienceRecord,
  AgentExperienceRetrieveResponse,
  ExperienceStatus,
} from './agentExperienceMemoryApiTypes';
import styles from './AgentExperienceMemoryPage.module.css';

const QUERY_KEY = ['agent-experience-memory'];

const statusOptions: Array<{ value: ExperienceStatus | ''; label: string }> = [
  { value: '', label: 'Все' },
  { value: 'DRAFT', label: 'Черновик' },
  { value: 'REVIEW_REQUIRED', label: 'На проверке' },
  { value: 'ACTIVE', label: 'Активно' },
  { value: 'STALE', label: 'Устарело' },
  { value: 'CONTRADICTED', label: 'Противоречит' },
  { value: 'ARCHIVED', label: 'В архиве' },
  { value: 'REJECTED', label: 'Отклонено' },
];

const statusLabels: Partial<Record<ExperienceStatus, string>> = {
  DRAFT: 'Черновик',
  REVIEW_REQUIRED: 'На проверке',
  ACTIVE: 'Активно',
  STALE: 'Устарело',
  CONTRADICTED: 'Противоречит',
  ARCHIVED: 'В архиве',
  REJECTED: 'Отклонено',
};

const typeLabels: Record<string, string> = {
  SUCCESS_PATTERN: 'Успешный паттерн',
  FAILURE_LESSON: 'Урок из ошибки',
  DEBUGGING_CLUE: 'Подсказка для отладки',
  PROJECT_FACT: 'Факт проекта',
  TESTING_HEURISTIC: 'Тестовая эвристика',
  DECISION_RATIONALE: 'Обоснование решения',
  RISK_OBSERVATION: 'Наблюдение риска',
  USER_PREFERENCE: 'Предпочтение пользователя',
};

const statusLabel = (value?: ExperienceStatus | null) => (value ? statusLabels[value] ?? value : 'Нет статуса');
const typeLabel = (value?: string | null) => (value ? typeLabels[value] ?? value : 'Нет типа');

type ReviewAction = 'activate' | 'reject' | 'archive' | 'stale';

type PendingReviewAction = {
  action: ReviewAction;
  title: string;
  submitLabel: string;
};

const compactDate = (value?: string | null) => {
  if (!value) return 'нет даты';
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return value;
  return date.toLocaleString('ru-RU', {
    month: 'short',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
  });
};

const pct = (value?: number | null) => `${Math.round((value ?? 0) * 100)}%`;

const hasMemoryEditPermission = (roles?: string[], permissions?: string[]) => {
  const authorities = [...(roles ?? []), ...(permissions ?? [])].map((value) => value.trim().toUpperCase());
  return authorities.some((value) => [
    'ROLE_ADMIN',
    'ROLE_DEV',
    'AGENTOPS_ADMIN',
    'ROLE_AGENTOPS_ADMIN',
    'AGENTOPS_MANAGE',
    'AGENTOPS_MODEL_EDIT',
    'AGENTOPS_MODEL_PUBLISH',
  ].includes(value));
};

const statusBadgeVariant = (status?: ExperienceStatus | null) => {
  if (status === 'ACTIVE') return 'success' as const;
  if (status === 'REVIEW_REQUIRED' || status === 'DRAFT') return 'warning' as const;
  if (status === 'REJECTED' || status === 'CONTRADICTED') return 'danger' as const;
  return 'neutral' as const;
};

const jsonPreview = (value: unknown) => JSON.stringify(value ?? {}, null, 2);

const JsonBlock = ({ title, value }: { title: string; value: unknown }) => (
  <section className={styles.sectionBox}>
    <h3 className={styles.sectionTitle}>{title}</h3>
    <pre className={styles.codeBlock}>{jsonPreview(value)}</pre>
  </section>
);

const MemoryStats = ({
  diagnostics,
  records,
}: {
  diagnostics?: AgentExperienceMemoryDiagnostics;
  records: AgentExperienceRecord[];
}) => {
  const fallbackCounts = records.reduce<Record<string, number>>((acc, item) => {
    acc[item.status] = (acc[item.status] ?? 0) + 1;
    return acc;
  }, {});
  const counts = diagnostics?.recordsByStatus ?? fallbackCounts;
  return (
    <section className={styles.stats}>
      <div className={styles.stat}>
        <p className={styles.statLabel}>Всего</p>
        <p className={styles.statValue}>{diagnostics?.totalRecords ?? records.length}</p>
      </div>
      <div className={styles.stat}>
        <p className={styles.statLabel}>Активно</p>
        <p className={styles.statValue}>{counts.ACTIVE ?? 0}</p>
      </div>
      <div className={styles.stat}>
        <p className={styles.statLabel}>На проверке</p>
        <p className={styles.statValue}>{counts.REVIEW_REQUIRED ?? 0}</p>
      </div>
      <div className={styles.stat}>
        <p className={styles.statLabel}>Устарело</p>
        <p className={styles.statValue}>{counts.STALE ?? 0}</p>
      </div>
      <div className={styles.stat}>
        <p className={styles.statLabel}>Поиск</p>
        <p className={styles.statValue}>{diagnostics?.retrievalEnabled ? 'Вкл' : 'Выкл'}</p>
      </div>
    </section>
  );
};

const EventList = ({ events }: { events: AgentExperienceAuditEvent[] }) => (
  <div className={styles.eventList}>
    {events.slice(0, 8).map((event) => (
      <div className={styles.eventRow} key={event.id}>
        <strong>{event.eventType}</strong>
        <Badge variant="neutral">{compactDate(event.createdAt)}</Badge>
        {event.actor && <code>{event.actor}</code>}
        {event.reason && <p>{event.reason}</p>}
      </div>
    ))}
    {events.length === 0 && <div className={styles.empty}>Нет событий</div>}
  </div>
);

const RetrievalResults = ({ result }: { result?: AgentExperienceRetrieveResponse }) => {
  if (!result) {
    return <div className={styles.empty}>Поиск еще не запускался</div>;
  }
  return (
    <div className={styles.retrieveResults}>
      <div className={styles.meta}>
        <Badge variant="neutral">Записей: {result.records.length}</Badge>
        <Badge variant="neutral">Токенов: {result.tokenEstimate}</Badge>
        <Badge variant="neutral">Пропущено: {result.omitted.length}</Badge>
      </div>
      {result.records.length === 0 ? (
        <div className={styles.empty}>Подходящая память не найдена</div>
      ) : result.records.map((record) => (
        <article className={styles.retrievedRecord} key={record.recordId}>
          <div className={styles.retrievedHeader}>
            <strong>{record.title}</strong>
            <span className={styles.scorePill}>Релевантность {pct(record.relevance)}</span>
          </div>
          <p>{record.lesson}</p>
          <div className={styles.meta}>
            <Badge variant="neutral">Уверенность {pct(record.confidence)}</Badge>
            {record.citations.map((item) => <Badge variant="neutral" key={item}>{item}</Badge>)}
          </div>
          {record.reasons.length > 0 && (
            <ul className={styles.list}>
              {record.reasons.map((reason) => <li key={reason}>{reason}</li>)}
            </ul>
          )}
        </article>
      ))}
    </div>
  );
};

export const AgentExperienceMemoryPage: React.FC = () => {
  const queryClient = useQueryClient();
  const canEdit = useUserStore((state) => hasMemoryEditPermission(state.user?.roles, state.user?.permissions));
  const currentUser = useUserStore((state) => state.user);
  const auditActor = userAuditActor(currentUser);
  const [status, setStatus] = useState<ExperienceStatus | ''>('');
  const [selectedId, setSelectedId] = useState('');
  const [trajectoryId, setTrajectoryId] = useState('');
  const [retrieveQuery, setRetrieveQuery] = useState('доказательства регрессии для повторных попыток checkout');
  const [retrieveProjectId, setRetrieveProjectId] = useState('qa-agent-platform');
  const [retrieveRuntimeMode, setRetrieveRuntimeMode] = useState('agent-default');
  const [includeDraft, setIncludeDraft] = useState(false);
  const [pendingReview, setPendingReview] = useState<PendingReviewAction | null>(null);
  const [reviewReason, setReviewReason] = useState('');
  const [reviewReasonError, setReviewReasonError] = useState('');
  const [curatorReport, setCuratorReport] = useState<Record<string, unknown> | null>(null);
  const [feedbackLocked, setFeedbackLocked] = useState(false);
  const feedbackLockTimerRef = useRef<number | null>(null);
  const reviewTriggerRef = useRef<HTMLButtonElement | null>(null);
  const previousRecordIdRef = useRef<string | undefined>(undefined);

  const diagnosticsQuery = useQuery({
    queryKey: [...QUERY_KEY, 'diagnostics'],
    queryFn: () => api.getAgentExperienceMemoryDiagnostics(),
  });

  const recordsQuery = useQuery({
    queryKey: [...QUERY_KEY, 'records', status],
    queryFn: () => api.listAgentExperienceRecords({ status, limit: 120 }),
  });

  const records = recordsQuery.data ?? [];
  const selectedRecord = useMemo(
    () => records.find((record) => record.id === selectedId) || records[0] || null,
    [records, selectedId]
  );

  useEffect(() => {
    const previousRecordId = previousRecordIdRef.current;
    previousRecordIdRef.current = selectedRecord?.id;
    if (previousRecordId === undefined || previousRecordId === selectedRecord?.id) return;
    setPendingReview(null);
    setReviewReason('');
    setReviewReasonError('');
  }, [selectedRecord?.id]);

  useEffect(() => () => {
    if (feedbackLockTimerRef.current) {
      window.clearTimeout(feedbackLockTimerRef.current);
    }
  }, []);

  const eventsQuery = useQuery({
    queryKey: [...QUERY_KEY, 'events', selectedRecord?.id],
    enabled: Boolean(selectedRecord?.id),
    queryFn: () => api.listAgentExperienceEvents(selectedRecord!.id, 40),
  });

  const invalidate = () => {
    void queryClient.invalidateQueries({ queryKey: QUERY_KEY });
  };

  const releaseFeedbackLockSoon = () => {
    if (feedbackLockTimerRef.current) {
      window.clearTimeout(feedbackLockTimerRef.current);
    }
    feedbackLockTimerRef.current = window.setTimeout(() => {
      setFeedbackLocked(false);
      feedbackLockTimerRef.current = null;
    }, 800);
  };

  const extractMutation = useMutation({
    mutationFn: (id: string) => api.extractAgentExperienceTrajectory(id),
    onSuccess: (record) => {
      setSelectedId(record.id);
      setTrajectoryId('');
      platformToast.success('Опыт извлечен');
      invalidate();
    },
    onError: (error) => platformToast.error((error as Error).message || 'Не удалось извлечь опыт'),
  });

  const reviewMutation = useMutation({
    mutationFn: ({ action, recordId, reason }: { action: ReviewAction; recordId: string; reason: string }) => {
      const body = { actor: auditActor, reason };
      if (action === 'activate') return api.activateAgentExperienceRecord(recordId, body);
      if (action === 'reject') return api.rejectAgentExperienceRecord(recordId, body);
      if (action === 'archive') return api.archiveAgentExperienceRecord(recordId, body);
      return api.markStaleAgentExperienceRecord(recordId, body);
    },
    onSuccess: (record) => {
      setSelectedId(record.id);
      setPendingReview(null);
      setReviewReason('');
      setReviewReasonError('');
      platformToast.success('Запись памяти обновлена');
      invalidate();
    },
    onError: (error) => platformToast.error((error as Error).message || 'Не удалось выполнить действие проверки'),
  });

  const retrieveMutation = useMutation({
    mutationFn: () => api.retrieveAgentExperienceMemory({
      query: retrieveQuery.trim(),
      projectId: retrieveProjectId.trim() || undefined,
      runtimeMode: retrieveRuntimeMode.trim() || undefined,
      limit: 5,
      minConfidence: 0.5,
      includeDraft,
    }),
    onError: (error) => platformToast.error((error as Error).message || 'Не удалось выполнить поиск памяти'),
  });

  const feedbackMutation = useMutation({
    mutationFn: ({ rating }: { rating: 'HELPFUL' | 'NOT_HELPFUL' }) => {
      if (!selectedRecord) throw new Error('Нет выбранной записи');
      return api.submitAgentExperienceFeedback(selectedRecord.id, {
        actor: auditActor,
        rating,
        comment: rating === 'HELPFUL' ? 'Полезно по оценке из UI' : 'Нужна очистка по оценке из UI',
      });
    },
    onSuccess: () => {
      platformToast.success('Оценка сохранена');
      invalidate();
    },
    onError: (error) => platformToast.error((error as Error).message || 'Не удалось сохранить оценку'),
    onSettled: releaseFeedbackLockSoon,
  });

  const curatorMutation = useMutation({
    mutationFn: () => api.runAgentExperienceCurator({ actor: auditActor, reason: 'Ручной запуск куратора из UI' }),
    onSuccess: (report) => {
      setCuratorReport(report);
      platformToast.success('Куратор завершил запуск');
      invalidate();
    },
    onError: (error) => platformToast.error((error as Error).message || 'Куратор завершился ошибкой'),
  });

  const busy = diagnosticsQuery.isFetching
    || recordsQuery.isFetching
    || extractMutation.isPending
    || reviewMutation.isPending
    || retrieveMutation.isPending
    || feedbackLocked
    || feedbackMutation.isPending
    || curatorMutation.isPending;

  const submitFeedback = (rating: 'HELPFUL' | 'NOT_HELPFUL') => {
    if (!selectedRecord || !canEdit || feedbackMutation.isPending || feedbackLocked) return;
    setFeedbackLocked(true);
    feedbackMutation.mutate({ rating });
  };

  const runReview = (action: ReviewAction, label: string, trigger: HTMLButtonElement) => {
    if (!selectedRecord) return;
    reviewTriggerRef.current = trigger;
    setPendingReview({
      action,
      title: `Причина: ${label}`,
      submitLabel: label,
    });
    setReviewReason('');
    setReviewReasonError('');
  };

  const submitReviewAction = (event: React.FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (!selectedRecord || !pendingReview) return;
    const reason = reviewReason.trim();
    if (!reason) {
      setReviewReasonError('Укажите причину решения');
      return;
    }
    reviewMutation.mutate({ action: pendingReview.action, recordId: selectedRecord.id, reason });
  };

  const cancelReviewAction = () => {
    setPendingReview(null);
    setReviewReason('');
    setReviewReasonError('');
    reviewTriggerRef.current?.focus();
  };

  return (
    <div className={styles.page}>
      <PageHeader
        className={styles.header}
        title="Память опыта"
        subtitle="Переиспользуемые уроки с доказательствами, поиском с учетом области и аудитом проверки."
        sticky={false}
        actions={(
          <>
            <Button
              variant="secondary"
              icon={<RefreshCw size={16} aria-hidden="true" />}
              onClick={invalidate}
              disabled={busy}
            >
              Обновить
            </Button>
            <Button
              variant="secondary"
              icon={<DatabaseZap size={16} aria-hidden="true" />}
              onClick={() => curatorMutation.mutate()}
              disabled={!canEdit || busy}
            >
              Куратор
            </Button>
          </>
        )}
      />

      <MemoryStats diagnostics={diagnosticsQuery.data} records={records} />

      {curatorReport && (
        <section className={styles.curatorReport} aria-label="Отчет куратора">
          <div>
            <h2>Отчет куратора</h2>
            {typeof curatorReport.checkedAt === 'string' && <p>{curatorReport.checkedAt}</p>}
          </div>
          <div className={styles.curatorStats}>
            <span><strong>{String(curatorReport.markedStale ?? 0)}</strong> устарело</span>
            <span><strong>{String(curatorReport.markedDuplicates ?? 0)}</strong> дубликаты</span>
            <span><strong>{String(curatorReport.markedContradicted ?? 0)}</strong> противоречия</span>
            <span><strong>{String(curatorReport.skillPromotionCandidates ?? 0)}</strong> кандидаты</span>
          </div>
        </section>
      )}

      <div className={styles.workflowBar}>
        <Field className={styles.field} label="Траектория">
          <Input
            value={trajectoryId}
            onChange={(event) => setTrajectoryId(event.target.value)}
            placeholder="UUID траектории среды выполнения"
          />
        </Field>
        <Button
          variant="primary"
          icon={<RotateCcw size={16} aria-hidden="true" />}
          disabled={!canEdit || !trajectoryId.trim() || busy}
          onClick={() => extractMutation.mutate(trajectoryId.trim())}
        >
          Извлечь
        </Button>
      </div>

      <div className={styles.layout}>
        <section className={styles.panel}>
          <div className={styles.panelHeader}>
            <h2 className={styles.panelTitle}>Записи</h2>
            <div className={styles.selectSlot}>
              <Select
                className={styles.select}
                options={statusOptions}
                value={status}
                onChange={(event) => setStatus(event.target.value as ExperienceStatus | '')}
                aria-label="Статус записи памяти"
              />
            </div>
          </div>
          <div className={styles.recordList}>
            {recordsQuery.isPending ? (
              <PageState
                kind="loading"
                variant="compact"
                title="Загружаем записи памяти…"
              />
            ) : recordsQuery.isError ? (
              <PageState
                kind="error"
                variant="compact"
                title="Не удалось загрузить записи памяти"
                description={(recordsQuery.error as Error).message || 'Повторите попытку.'}
                onRetry={() => void recordsQuery.refetch()}
                retrying={recordsQuery.isFetching}
              />
            ) : records.length === 0 ? (
              <PageState
                kind="empty"
                variant="compact"
                title="Нет записей памяти"
                description="Измените фильтр или извлеките опыт из траектории."
              />
            ) : records.map((record) => (
              <Button
                variant="ghost"
                key={record.id}
                aria-label={`Открыть память ${record.title}`}
                aria-pressed={selectedRecord?.id === record.id}
                className={`${styles.recordRow} ${selectedRecord?.id === record.id ? styles.recordRowActive : ''}`}
                onClick={() => setSelectedId(record.id)}
              >
                <span>
                  <span className={styles.recordTitle}>{record.title}</span>
                  <span className={styles.meta}>
                    <Badge variant={statusBadgeVariant(record.status)}>{statusLabel(record.status)}</Badge>
                    <Badge variant="neutral">{typeLabel(record.type)}</Badge>
                    <Badge variant="neutral">{record.projectId || 'глобально'}</Badge>
                  </span>
                </span>
                <span className={styles.scorePill}>{pct(record.confidenceOverall)}</span>
              </Button>
            ))}
          </div>
        </section>

        <section className={styles.panel}>
          <div className={styles.panelHeader}>
            <h2 className={styles.panelTitle}>Детали</h2>
            {selectedRecord && (
              <Badge variant={statusBadgeVariant(selectedRecord.status)}>{statusLabel(selectedRecord.status)}</Badge>
            )}
          </div>
          {!selectedRecord ? (
            <PageState
              kind="empty"
              variant="compact"
              title="Нет выбранной записи памяти"
              description="Выберите запись слева, чтобы изучить доказательства и аудит."
            />
          ) : (
            <div className={styles.detail}>
              <div className={styles.detailHeader}>
                <div>
                  <h2 className={styles.detailTitle}>{selectedRecord.title}</h2>
                  <p className={styles.detailSummary}>{selectedRecord.summary}</p>
                  <div className={styles.meta}>
                    <Badge variant="neutral">{typeLabel(selectedRecord.type)}</Badge>
                    <Badge variant="neutral">{selectedRecord.domain || 'без домена'}</Badge>
                    <Badge variant="neutral">{selectedRecord.repository || 'без репозитория'}</Badge>
                    {selectedRecord.globalScope && <Badge variant="warning">Глобальная область</Badge>}
                  </div>
                </div>
                <span className={styles.scorePill}>{pct(selectedRecord.confidenceOverall)}</span>
              </div>

              <div className={styles.actionBar}>
                <Button
                  variant="primary"
                  icon={<CheckCircle2 size={16} aria-hidden="true" />}
                  disabled={!canEdit || ['ACTIVE', 'ARCHIVED', 'REJECTED'].includes(selectedRecord.status) || reviewMutation.isPending}
                  onClick={(event) => runReview('activate', 'Активировать', event.currentTarget)}
                >
                  Активировать
                </Button>
                <Button
                  variant="danger"
                  icon={<XCircle size={16} aria-hidden="true" />}
                  disabled={!canEdit || ['ACTIVE', 'ARCHIVED', 'REJECTED'].includes(selectedRecord.status) || reviewMutation.isPending}
                  onClick={(event) => runReview('reject', 'Отклонить', event.currentTarget)}
                >
                  Отклонить
                </Button>
                <Button
                  variant="secondary"
                  icon={<ShieldAlert size={16} aria-hidden="true" />}
                  disabled={!canEdit || selectedRecord.status !== 'ACTIVE' || reviewMutation.isPending}
                  onClick={(event) => runReview('stale', 'Пометить устаревшей', event.currentTarget)}
                >
                  Устарело
                </Button>
                <Button
                  variant="secondary"
                  icon={<Archive size={16} aria-hidden="true" />}
                  disabled={!canEdit || selectedRecord.status === 'ARCHIVED' || reviewMutation.isPending}
                  onClick={(event) => runReview('archive', 'Архивировать', event.currentTarget)}
                >
                  Архивировать
                </Button>
                <Button
                  variant="secondary"
                  icon={<ThumbsUp size={16} aria-hidden="true" />}
                  disabled={!canEdit || feedbackLocked || feedbackMutation.isPending}
                  onClick={() => submitFeedback('HELPFUL')}
                >
                  Полезно
                </Button>
                <Button
                  variant="secondary"
                  icon={<ThumbsDown size={16} aria-hidden="true" />}
                  disabled={!canEdit || feedbackLocked || feedbackMutation.isPending}
                  onClick={() => submitFeedback('NOT_HELPFUL')}
                >
                  Не полезно
                </Button>
              </div>

              {pendingReview && (
                <form
                  className={styles.reasonForm}
                  aria-label="Причина проверки памяти"
                  onKeyDown={(event) => {
                    if (event.key === 'Escape' && !reviewMutation.isPending) {
                      event.preventDefault();
                      cancelReviewAction();
                    }
                  }}
                  onSubmit={submitReviewAction}
                >
                  <Field
                    label={pendingReview.title}
                    error={reviewReasonError || undefined}
                  >
                    <Textarea
                      autoFocus
                      aria-required="true"
                      className={styles.reasonInput}
                      rows={3}
                      value={reviewReason}
                      onChange={(event) => {
                        setReviewReason(event.target.value);
                        if (reviewReasonError) setReviewReasonError('');
                      }}
                    />
                  </Field>
                  <div className={styles.reasonActions}>
                    <Button variant="primary" type="submit" disabled={reviewMutation.isPending}>
                      {pendingReview.submitLabel}
                    </Button>
                    <Button variant="secondary" type="button" onClick={cancelReviewAction} disabled={reviewMutation.isPending}>
                      Отмена
                    </Button>
                  </div>
                </form>
              )}

              <section className={styles.lessonBox}>
                <h3 className={styles.sectionTitle}>Урок</h3>
                <p>{selectedRecord.lesson}</p>
              </section>

              <div className={styles.kvGrid}>
                <span className={styles.kvItem}>
                  <strong>Запись</strong>
                  <code>{selectedRecord.id}</code>
                </span>
                <span className={styles.kvItem}>
                  <strong>Тенант</strong>
                  <code>{selectedRecord.tenantId || 'нет'}</code>
                </span>
                <span className={styles.kvItem}>
                  <strong>Проект</strong>
                  <code>{selectedRecord.projectId || 'нет'}</code>
                </span>
                <span className={styles.kvItem}>
                  <strong>Обновлено</strong>
                  <code>{compactDate(selectedRecord.updatedAt)}</code>
                </span>
                <span className={styles.kvItem}>
                  <strong>Истекает</strong>
                  <code>{compactDate(selectedRecord.expiresAt)}</code>
                </span>
                <span className={styles.kvItem}>
                  <strong>Теги</strong>
                  <code>{selectedRecord.tags.join(', ') || 'нет'}</code>
                </span>
              </div>

              <div className={styles.splitGrid}>
                <section className={styles.sectionBox}>
                  <h3 className={styles.sectionTitle}>Применимость</h3>
                  <ul className={styles.list}>
                    {selectedRecord.applicability.map((item) => <li key={item}>{item}</li>)}
                    {selectedRecord.applicability.length === 0 && <li>нет</li>}
                  </ul>
                </section>
                <section className={styles.sectionBox}>
                  <h3 className={styles.sectionTitle}>Ограничения</h3>
                  <ul className={styles.list}>
                    {selectedRecord.constraints.map((item) => <li key={item}>{item}</li>)}
                    {selectedRecord.constraints.length === 0 && <li>нет</li>}
                  </ul>
                </section>
              </div>

              <div className={styles.splitGrid}>
                <JsonBlock title="Область" value={selectedRecord.scope} />
                <JsonBlock title="Доказательства" value={selectedRecord.evidence} />
                <JsonBlock title="Уверенность" value={selectedRecord.confidence} />
                <JsonBlock title="Метаданные" value={selectedRecord.metadata} />
                <section className={styles.sectionBox}>
                  <h3 className={styles.sectionTitle}>События аудита</h3>
                  {eventsQuery.isPending ? (
                    <PageState kind="loading" variant="compact" title="Загружаем события…" />
                  ) : eventsQuery.isError ? (
                    <PageState
                      kind="error"
                      variant="compact"
                      title="Не удалось загрузить события"
                      description={(eventsQuery.error as Error).message || 'Повторите попытку.'}
                      onRetry={() => void eventsQuery.refetch()}
                      retrying={eventsQuery.isFetching}
                    />
                  ) : (
                    <EventList events={eventsQuery.data ?? []} />
                  )}
                </section>
              </div>
            </div>
          )}
        </section>
      </div>

      <section className={styles.retrievePanel}>
        <div className={styles.panelHeader}>
          <h2 className={styles.panelTitle}>Предпросмотр поиска</h2>
          <Button
            variant="primary"
            icon={<Search size={16} aria-hidden="true" />}
            disabled={!retrieveQuery.trim() || retrieveMutation.isPending}
            loading={retrieveMutation.isPending}
            onClick={() => retrieveMutation.mutate()}
          >
            Найти
          </Button>
        </div>
        <div className={styles.retrieveForm}>
          <Field className={`${styles.field} ${styles.searchField}`} label="Запрос">
            <SearchInput
              wrapperClassName={styles.searchControl}
              value={retrieveQuery}
              onChange={setRetrieveQuery}
              aria-label="Запрос"
            />
          </Field>
          <Field className={styles.field} label="Проект">
            <Input value={retrieveProjectId} onChange={(event) => setRetrieveProjectId(event.target.value)} />
          </Field>
          <Field className={styles.field} label="Режим выполнения">
            <Input value={retrieveRuntimeMode} onChange={(event) => setRetrieveRuntimeMode(event.target.value)} />
          </Field>
          <Checkbox
            className={styles.checkboxField}
            checked={includeDraft}
            onChange={(event) => setIncludeDraft(event.target.checked)}
          >
            Включать черновики
          </Checkbox>
        </div>
        {retrieveMutation.isError ? (
          <PageState
            kind="error"
            variant="compact"
            title="Не удалось выполнить поиск памяти"
            description={(retrieveMutation.error as Error).message || 'Проверьте запрос и повторите попытку.'}
            onRetry={() => retrieveMutation.mutate()}
            retrying={retrieveMutation.isPending}
          />
        ) : (
          <RetrievalResults result={retrieveMutation.data} />
        )}
      </section>
    </div>
  );
};

export default AgentExperienceMemoryPage;
