import React, { useEffect, useMemo, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import { Activity, AlertTriangle, ArrowDownUp, ExternalLink, Info, RefreshCw, RotateCcw, Search } from 'lucide-react';
import {
  Button,
  Field,
  Input,
  SearchBox,
  Select,
} from '@fluentui/react-components';
import {
  AppDataGrid,
  AppDetailsDrawer,
  AppDialog,
  AppFilterBar,
  AppFilterField,
  AppPageHeader,
  type AppDataGridColumn,
} from '../../components/fluent';
import { api } from '../../api';
import { useRouter } from '../../hooks/useRouter';
import type { AgentPostRunCandidateRef, AgentPostRunDiagnosticsSnapshot, AgentPostRunReview } from '../../types';
import { RunStatusBadge } from './components/RunStatusBadge';
import styles from './AgentPostRunReviewsPage.module.css';

const QUERY_KEY = ['agent-runtime', 'post-run-reviews'] as const;

const STATUS_OPTIONS = [
  { value: '', label: 'Все статусы' },
  { value: 'QUEUED', label: 'В очереди' },
  { value: 'RUNNING', label: 'Выполняется' },
  { value: 'COMPLETED', label: 'Завершено' },
  { value: 'SKIPPED', label: 'Пропущено' },
  { value: 'FAILED_RETRYABLE', label: 'Ошибка, можно повторить' },
  { value: 'FAILED_FINAL', label: 'Финальная ошибка' },
];

const OUTCOME_OPTIONS = [
  { value: '', label: 'Все итоги' },
  { value: 'NO_OP', label: 'Без изменений' },
  { value: 'CANDIDATES_CREATED', label: 'Кандидаты созданы' },
  { value: 'BLOCKED_BY_SAFETY', label: 'Заблокировано безопасностью' },
  { value: 'SKIPPED_BY_POLICY', label: 'Пропущено политикой' },
  { value: 'FAILED', label: 'Ошибка' },
];

const SOURCE_OPTIONS = [
  { value: '', label: 'Все источники' },
  { value: 'agent_runtime', label: 'Агентский runtime' },
  { value: 'agent_task_board', label: 'Доска задач' },
  { value: 'background_delegation', label: 'Фоновая делегация' },
  { value: 'scheduled_agent', label: 'Плановый агент' },
];

const SORT_OPTIONS = [
  { value: 'createdAt', label: 'По времени' },
  { value: 'status', label: 'По статусу' },
  { value: 'outcome', label: 'По итогу' },
  { value: 'source', label: 'По источнику' },
  { value: 'runtimeModeId', label: 'По режиму' },
] as const;

type SortField = typeof SORT_OPTIONS[number]['value'];

const DECISION_LABELS: Record<string, string> = {
  NO_OP: 'Ничего не делать',
  MEMORY_CANDIDATE: 'Кандидат в память',
  SKILL_PATCH_CANDIDATE: 'Изменение навыка',
  NEW_SKILL_CANDIDATE: 'Новый навык',
  MODE_POLICY_RECOMMENDATION: 'Рекомендация по режиму',
  TEST_GAP: 'Пробел в тестах',
  DOC_GAP: 'Пробел в документации',
  INCIDENT_PATTERN: 'Паттерн инцидента',
};

const CANDIDATE_STATUS_LABELS: Record<string, string> = {
  CREATED: 'Создан',
  DUPLICATE: 'Дубль',
  FAILED: 'Ошибка',
  SHADOW: 'Shadow mode',
  UNKNOWN: 'Неизвестно',
};

const POST_RUN_REVIEW_FIXTURE: AgentPostRunReview[] = [
  {
    id: 'fixture-review-created',
    trajectoryId: 'fixture-trajectory-created',
    sourceTaskId: 'fixture-task-1',
    tenantId: 'tenant-demo',
    projectId: 'project-demo',
    workspaceId: 'workspace-demo',
    sessionId: 'fixture-session',
    runtimeModeId: 'AGENT_DEFAULT',
    runtimeModeFingerprint: 'mode_fixture123456',
    reviewerVersion: 'post-run-reviewer-v1',
    source: 'agent_task_board',
    status: 'COMPLETED',
    outcome: 'CANDIDATES_CREATED',
    failureType: null,
    failureMessage: null,
    evidenceSummary: 'Найдены сигналы TASK_BLOCKED и TEST_GAP, создан кандидат на улучшение тестового покрытия.',
    candidateRefs: [
      {
        refType: 'agent_learning_candidate',
        refId: 'fixture-candidate-1',
        decisionType: 'TEST_GAP',
        targetRef: 'test-gap:agent-runtime',
        status: 'CREATED',
        message: 'Кандидат создан из synthetic UI fixture.',
      },
    ],
    retryCount: 0,
    nextRetryAt: null,
    createdAt: '2026-07-04T01:00:00Z',
    startedAt: '2026-07-04T01:00:01Z',
    completedAt: '2026-07-04T01:00:02Z',
    updatedAt: '2026-07-04T01:00:02Z',
    retryable: false,
  },
  {
    id: 'fixture-review-retryable',
    trajectoryId: 'fixture-trajectory-retryable',
    sourceTaskId: 'fixture-task-2',
    tenantId: 'tenant-demo',
    projectId: 'project-demo',
    workspaceId: 'workspace-demo',
    sessionId: 'fixture-session',
    runtimeModeId: 'TMS_WORKER',
    runtimeModeFingerprint: 'mode_fixture654321',
    reviewerVersion: 'post-run-reviewer-v1',
    source: 'agent_runtime',
    status: 'FAILED_RETRYABLE',
    outcome: 'FAILED',
    failureType: 'REVIEWER_TIMEOUT',
    failureMessage: 'Synthetic timeout for UI retry verification.',
    evidenceSummary: 'Ревью остановилось по timeout и доступно для безопасного повтора.',
    candidateRefs: [],
    retryCount: 1,
    nextRetryAt: '2026-07-04T01:05:00Z',
    createdAt: '2026-07-04T00:55:00Z',
    startedAt: '2026-07-04T00:55:01Z',
    completedAt: '2026-07-04T00:55:20Z',
    updatedAt: '2026-07-04T00:55:20Z',
    retryable: true,
  },
  {
    id: 'fixture-review-noop',
    trajectoryId: 'fixture-trajectory-noop',
    sourceTaskId: null,
    tenantId: 'tenant-demo',
    projectId: 'project-demo',
    workspaceId: 'workspace-demo',
    sessionId: 'fixture-session',
    runtimeModeId: 'AGENT_DEFAULT',
    runtimeModeFingerprint: 'mode_fixture123456',
    reviewerVersion: 'post-run-reviewer-v1',
    source: 'scheduled_agent',
    status: 'COMPLETED',
    outcome: 'NO_OP',
    failureType: null,
    failureMessage: null,
    evidenceSummary: 'Успешная boring trajectory без полезного сигнала на обучение.',
    candidateRefs: [],
    retryCount: 0,
    nextRetryAt: null,
    createdAt: '2026-07-04T00:45:00Z',
    startedAt: '2026-07-04T00:45:01Z',
    completedAt: '2026-07-04T00:45:02Z',
    updatedAt: '2026-07-04T00:45:02Z',
    retryable: false,
  },
];

const POST_RUN_DIAGNOSTICS_FIXTURE: AgentPostRunDiagnosticsSnapshot = {
  generatedAt: '2026-07-04T01:20:00Z',
  operationalState: {
    code: 'WARNING',
    label: 'Нужен контроль',
    summary: 'Synthetic fixture показывает retryable ошибку, но автоматическое применение отключено.',
  },
  queue: {
    total: 3,
    queued: 0,
    running: 0,
    completed: 2,
    skipped: 0,
    failedRetryable: 1,
    failedFinal: 0,
    overdueRetryable: 0,
    maxQueuedReviews: 500,
    maxFailedRetryableReviews: 100,
  },
  outcomes: {
    noOp: 1,
    candidatesCreated: 1,
    blockedBySafety: 0,
    skippedByPolicy: 0,
    failed: 1,
  },
  runtimePolicy: {
    enabled: false,
    asyncEnabled: true,
    shadowMode: false,
    createCandidatesInShadow: false,
    autoPromote: false,
    aiReviewerEnabled: false,
    retryLimit: 3,
    reviewerVersion: 'post-run-reviewer-v1',
  },
  qualityGates: {
    promotionPolicy: 'Кандидаты не применяются напрямую и проходят Learning Gate.',
    memoryActivation: 'Memory candidate остается draft до отдельной активации.',
    skillPromotion: 'Skill proposal требует approval, dry-run, canary и rollback-контур.',
    policyRecommendation: 'Policy recommendation требует отдельного admin approval.',
    duplicateSuppression: 'Повторный review переиспользует существующий candidate по trajectory/type/targetRef.',
    shadowMode: 'Shadow mode выключен.',
    autoApply: 'Auto-apply выключен по умолчанию.',
  },
  diagnostics: [
    {
      code: 'review_failures_present',
      label: 'Есть ошибки review',
      severity: 'warning',
      help: 'Откройте failed/retryable записи и проверьте failure type.',
    },
    {
      code: 'fixture_mode',
      label: 'Synthetic fixture активен',
      severity: 'info',
      help: 'Данные созданы для проверки UI через встроенный браузер без прямого доступа к БД.',
    },
  ],
  traceEvents: [
    'post_run_review_queued',
    'post_run_review_running',
    'post_run_review_completed',
    'post_run_review_failed',
  ],
  auditEvents: ['QUEUED', 'RUNNING', 'COMPLETED', 'FAILED', 'RETRY_QUEUED', 'REPLAY_QUEUED'],
  metricNames: [
    'agent_post_run_review_events_total',
    'agent_post_run_review_duration',
    'agent_post_run_review_queue_size',
  ],
};

const REVIEW_HELP = {
  noOp: 'NO_OP означает, что ревью сохранило проверяемый след, но не нашло полезного кандидата на улучшение.',
  blockedSafety: 'BLOCKED_BY_SAFETY означает, что предложение остановлено проверкой безопасности и не может быть применено автоматически.',
  candidateRefs: 'Кандидаты, созданные по результатам ревью. Ссылки ведут в Learning Gate, где работают evaluation и promotion gates.',
  fingerprint: 'Отпечаток режима выполнения показывает точную версию правил, по которой работал агент.',
  evidence: 'Краткое описание доказательств: статус, сигналы и финальное событие траектории без сырых секретов.',
  retry: 'Повтор доступен только для FAILED_RETRYABLE. Он заново запускает ревью и сохраняет новый результат.',
  shadow: 'Shadow mode означает наблюдение без создания кандидатов или с отдельным безопасным контуром, если он включен настройками.',
};

const compactDate = (value?: string | null) => {
  if (!value) return 'нет даты';
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return value;
  return date.toLocaleString('ru-RU', {
    day: '2-digit',
    month: '2-digit',
    year: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
  });
};

const shortId = (value?: string | null) => {
  if (!value) return 'нет';
  return value.length <= 12 ? value : `${value.slice(0, 8)}...${value.slice(-4)}`;
};

const statusLabel = (status?: string | null) => (
  STATUS_OPTIONS.find((option) => option.value === status)?.label || status || 'Нет статуса'
);

const outcomeLabel = (outcome?: string | null) => (
  OUTCOME_OPTIONS.find((option) => option.value === outcome)?.label || outcome || 'Нет итога'
);

const sourceLabel = (source?: string | null) => (
  SOURCE_OPTIONS.find((option) => option.value === source)?.label || source || 'Не указан'
);

const reviewStatusLabel = (review: AgentPostRunReview) => review.display?.statusLabel || statusLabel(review.status);

const reviewOutcomeLabel = (review: AgentPostRunReview) => review.display?.outcomeLabel || outcomeLabel(review.outcome);

const reviewSourceLabel = (review: AgentPostRunReview) => review.display?.sourceLabel || sourceLabel(review.source);

const reviewRuntimeModeLabel = (review: AgentPostRunReview) => (
  review.display?.runtimeModeLabel || review.runtimeModeId || 'AGENT'
);

const decisionLabel = (decisionType?: string | null) => (
  decisionType ? DECISION_LABELS[decisionType] || decisionType : 'Кандидат'
);

const candidateStatusLabel = (status?: string | null) => {
  const safeStatus = status || 'UNKNOWN';
  return CANDIDATE_STATUS_LABELS[safeStatus] || safeStatus;
};

const statusClassName = (status?: string | null, outcome?: string | null) => {
  if (status === 'COMPLETED' && outcome === 'CANDIDATES_CREATED') return `${styles.statusPill} ${styles.statusSuccess}`;
  if (status === 'COMPLETED' && outcome === 'NO_OP') return `${styles.statusPill} ${styles.statusNeutral}`;
  if (status === 'FAILED_RETRYABLE' || status === 'QUEUED' || status === 'RUNNING') return `${styles.statusPill} ${styles.statusWarning}`;
  if (status === 'FAILED_FINAL') return `${styles.statusPill} ${styles.statusDanger}`;
  return `${styles.statusPill} ${styles.statusMuted}`;
};

const candidateStatusClassName = (status?: string | null) => {
  if (status === 'CREATED' || status === 'DUPLICATE') return `${styles.statusPill} ${styles.statusSuccess}`;
  if (status === 'SHADOW') return `${styles.statusPill} ${styles.statusWarning}`;
  if (status === 'FAILED') return `${styles.statusPill} ${styles.statusDanger}`;
  return `${styles.statusPill} ${styles.statusMuted}`;
};

const diagnosticStateClassName = (code?: string | null) => {
  if (code === 'STOP') return `${styles.statusPill} ${styles.statusDanger}`;
  if (code === 'WARNING') return `${styles.statusPill} ${styles.statusWarning}`;
  if (code === 'OK') return `${styles.statusPill} ${styles.statusSuccess}`;
  return `${styles.statusPill} ${styles.statusMuted}`;
};

const diagnosticSeverityClassName = (severity?: string | null) => {
  if (severity === 'stop') return `${styles.statusPill} ${styles.statusDanger}`;
  if (severity === 'warning') return `${styles.statusPill} ${styles.statusWarning}`;
  return `${styles.statusPill} ${styles.statusNeutral}`;
};

const jsonBlock = (value: unknown) => JSON.stringify(value ?? null, null, 2);

const reviewMatchesId = (review: AgentPostRunReview, reviewId: string) => review.id === reviewId;

const searchableText = (review: AgentPostRunReview) => [
  review.id,
  review.trajectoryId,
  review.sourceTaskId,
  review.status,
  reviewStatusLabel(review),
  review.outcome,
  reviewOutcomeLabel(review),
  review.source,
  reviewSourceLabel(review),
  review.runtimeModeId,
  reviewRuntimeModeLabel(review),
  review.runtimeModeFingerprint,
  review.reviewerVersion,
  review.evidenceSummary,
  ...(review.candidateRefs ?? []).flatMap((ref) => [
    ref.refId,
    ref.refType,
    ref.decisionType,
    decisionLabel(ref.decisionType),
    ref.targetRef,
    ref.status,
    candidateStatusLabel(ref.status),
    ref.message,
  ]),
]
  .filter(Boolean)
  .join(' ')
  .toLowerCase();

const compareReviews = (
  left: AgentPostRunReview,
  right: AgentPostRunReview,
  field: SortField,
  direction: 'asc' | 'desc'
) => {
  const modifier = direction === 'asc' ? 1 : -1;
  const leftValue = sortableValue(left, field);
  const rightValue = sortableValue(right, field);
  if (leftValue < rightValue) return -1 * modifier;
  if (leftValue > rightValue) return 1 * modifier;
  return left.id.localeCompare(right.id) * modifier;
};

const sortableValue = (review: AgentPostRunReview, field: SortField) => {
  if (field === 'createdAt') {
    const time = new Date(review.createdAt || '').getTime();
    return Number.isNaN(time) ? 0 : time;
  }
  return String(review[field] || '').toLowerCase();
};

export const AgentPostRunReviewsPage: React.FC = () => {
  const { navigate, search } = useRouter();
  const queryClient = useQueryClient();
  const searchParams = useMemo(() => new URLSearchParams(search), [search]);
  const fixtureMode = searchParams.get('fixture') === 'post-run-review';
  const appliedStatus = searchParams.get('status') || '';
  const appliedOutcome = searchParams.get('outcome') || '';
  const appliedSource = searchParams.get('source') || '';
  const appliedRuntimeModeId = searchParams.get('runtimeModeId') || '';
  const appliedReviewId = searchParams.get('reviewId') || '';
  const requestedLimit = Number(searchParams.get('limit') || 100);
  const appliedLimit = Number.isFinite(requestedLimit)
    ? Math.min(200, Math.max(50, requestedLimit))
    : 100;

  const [status, setStatus] = useState(appliedStatus);
  const [outcome, setOutcome] = useState(appliedOutcome);
  const [source, setSource] = useState(appliedSource);
  const [runtimeModeId, setRuntimeModeId] = useState(appliedRuntimeModeId);
  const [limit, setLimit] = useState(appliedLimit);
  const [selectedReviewId, setSelectedReviewId] = useState(appliedReviewId);
  const [detailsOpen, setDetailsOpen] = useState(Boolean(appliedReviewId));
  const [retryDialogOpen, setRetryDialogOpen] = useState(false);
  const [searchTerm, setSearchTerm] = useState('');
  const [sortField, setSortField] = useState<SortField>('createdAt');
  const [sortDirection, setSortDirection] = useState<'asc' | 'desc'>('desc');
  const [page, setPage] = useState(1);
  const [pageSize, setPageSize] = useState(50);

  useEffect(() => {
    setStatus(appliedStatus);
    setOutcome(appliedOutcome);
    setSource(appliedSource);
    setRuntimeModeId(appliedRuntimeModeId);
    setLimit(appliedLimit);
    setSelectedReviewId(appliedReviewId);
    setDetailsOpen(Boolean(appliedReviewId));
  }, [appliedLimit, appliedOutcome, appliedReviewId, appliedRuntimeModeId, appliedSource, appliedStatus]);

  const listQueryKey = [...QUERY_KEY, appliedStatus, appliedOutcome, appliedSource, appliedRuntimeModeId, appliedLimit, fixtureMode] as const;
  const detailQueryKey = [...QUERY_KEY, 'detail', selectedReviewId, fixtureMode] as const;
  const diagnosticsQueryKey = [...QUERY_KEY, 'diagnostics', fixtureMode] as const;

  const reviewsQuery = useQuery({
    queryKey: listQueryKey,
    queryFn: () => fixtureMode ? Promise.resolve(POST_RUN_REVIEW_FIXTURE) : api.listAgentPostRunReviews({
      status: appliedStatus || undefined,
      outcome: appliedOutcome || undefined,
      source: appliedSource || undefined,
      runtimeModeId: appliedRuntimeModeId || undefined,
      limit: Number.isFinite(appliedLimit) ? appliedLimit : 100,
    }),
    placeholderData: (previousData) => previousData,
  });

  const detailQuery = useQuery({
    queryKey: detailQueryKey,
    queryFn: () => fixtureMode
      ? Promise.resolve(POST_RUN_REVIEW_FIXTURE.find((item) => item.id === selectedReviewId) || POST_RUN_REVIEW_FIXTURE[0])
      : api.getAgentPostRunReview(selectedReviewId),
    enabled: Boolean(selectedReviewId),
  });

  const diagnosticsQuery = useQuery({
    queryKey: diagnosticsQueryKey,
    queryFn: () => fixtureMode ? Promise.resolve(POST_RUN_DIAGNOSTICS_FIXTURE) : api.getAgentPostRunDiagnostics(),
  });

  const reviews = reviewsQuery.data ?? [];
  const visibleSearchTerm = searchTerm.trim().toLowerCase();
  const searchedReviews = useMemo(() => {
    if (!visibleSearchTerm) return reviews;
    return reviews.filter((review) => searchableText(review).includes(visibleSearchTerm));
  }, [reviews, visibleSearchTerm]);
  const sortedReviews = useMemo(() => {
    return [...searchedReviews].sort((left, right) => compareReviews(left, right, sortField, sortDirection));
  }, [searchedReviews, sortDirection, sortField]);
  const totalPages = Math.max(1, Math.ceil(sortedReviews.length / pageSize));
  const safePage = Math.min(page, totalPages);
  const pagedReviews = useMemo(() => {
    const start = (safePage - 1) * pageSize;
    return sortedReviews.slice(start, start + pageSize);
  }, [pageSize, safePage, sortedReviews]);

  useEffect(() => {
    if (page > totalPages) {
      setPage(totalPages);
    }
  }, [page, totalPages]);

  useEffect(() => {
    setPage(1);
  }, [appliedOutcome, appliedRuntimeModeId, appliedSource, appliedStatus, pageSize, searchTerm, sortDirection, sortField]);

  const selectedReview = useMemo(() => {
    if (detailQuery.data) return detailQuery.data;
    if (selectedReviewId) {
      return reviews.find((review) => reviewMatchesId(review, selectedReviewId)) || null;
    }
    return reviews[0] || null;
  }, [detailQuery.data, reviews, selectedReviewId]);

  useEffect(() => {
    if (!selectedReviewId && reviews[0]?.id) {
      setSelectedReviewId(reviews[0].id);
    }
  }, [reviews, selectedReviewId]);

  const retryMutation = useMutation({
    mutationFn: (reviewId: string) => {
      if (!fixtureMode) return api.retryAgentPostRunReview(reviewId);
      const currentReview = selectedReview || POST_RUN_REVIEW_FIXTURE.find((item) => item.id === reviewId);
      return Promise.resolve({
        ...(currentReview || POST_RUN_REVIEW_FIXTURE[0]),
        id: reviewId,
        status: 'COMPLETED',
        outcome: 'NO_OP',
        failureType: null,
        failureMessage: null,
        evidenceSummary: 'Synthetic retry completed: полезных новых кандидатов не найдено.',
        retryCount: (currentReview?.retryCount ?? 0) + 1,
        nextRetryAt: null,
        completedAt: new Date().toISOString(),
        updatedAt: new Date().toISOString(),
        retryable: false,
      } satisfies AgentPostRunReview);
    },
    onSuccess: (review) => {
      toast.success('Ревью повторено');
      setSelectedReviewId(review.id);
      if (fixtureMode) {
        queryClient.setQueryData<AgentPostRunReview[]>(listQueryKey, (current) => (
          (current ?? POST_RUN_REVIEW_FIXTURE).map((item) => (item.id === review.id ? review : item))
        ));
        queryClient.setQueryData(detailQueryKey, review);
        return;
      }
      void queryClient.invalidateQueries({ queryKey: QUERY_KEY });
    },
    onError: (error) => toast.error((error as Error).message || 'Не удалось повторить ревью'),
  });

  const applyFilters = (event: React.FormEvent) => {
    event.preventDefault();
    const params = new URLSearchParams();
    if (status) params.set('status', status);
    if (outcome) params.set('outcome', outcome);
    if (source) params.set('source', source);
    if (runtimeModeId.trim()) params.set('runtimeModeId', runtimeModeId.trim());
    params.set('limit', String(Math.max(1, Math.min(limit || 100, 200))));
    navigate(`/ai-agent-testing/post-run-reviews?${params.toString()}`);
  };

  const resetFilters = () => {
    setStatus('');
    setOutcome('');
    setSource('');
    setRuntimeModeId('');
    setLimit(100);
    navigate('/ai-agent-testing/post-run-reviews?limit=100');
  };

  const selectReview = (reviewId: string) => {
    setSelectedReviewId(reviewId);
    setDetailsOpen(true);
    const params = new URLSearchParams(searchParams);
    params.set('reviewId', reviewId);
    navigate(`/ai-agent-testing/post-run-reviews?${params.toString()}`);
  };

  const refresh = () => {
    void queryClient.invalidateQueries({ queryKey: QUERY_KEY });
  };
  const toggleSortDirection = () => {
    setSortDirection((current) => (current === 'desc' ? 'asc' : 'desc'));
  };

  const counts = useMemo(() => ({
    total: reviews.length,
    created: reviews.filter((review) => review.outcome === 'CANDIDATES_CREATED').length,
    retryable: reviews.filter((review) => review.retryable).length,
    noOp: reviews.filter((review) => review.outcome === 'NO_OP').length,
  }), [reviews]);

  const busy = reviewsQuery.isFetching || detailQuery.isFetching || diagnosticsQuery.isFetching || retryMutation.isPending;
  const candidateRefs = selectedReview?.candidateRefs ?? [];
  const diagnostics = diagnosticsQuery.data;
  const listErrorMessage = reviewsQuery.isError
    ? ((reviewsQuery.error as Error)?.message || 'Не удалось загрузить очередь ревью')
    : '';
  const detailErrorMessage = detailQuery.isError
    ? ((detailQuery.error as Error)?.message || 'Не удалось загрузить детали ревью')
    : '';
  const retrySelectedReview = () => {
    if (!selectedReview) return;
    setRetryDialogOpen(true);
  };
  const confirmRetry = () => {
    if (!selectedReview) return;
    setRetryDialogOpen(false);
    retryMutation.mutate(selectedReview.id);
  };

  const reviewColumns: AppDataGridColumn<AgentPostRunReview>[] = [
    {
      columnId: 'reviewId',
      label: 'ID ревью',
      minWidth: 140,
      compare: (left, right) => left.id.localeCompare(right.id),
      renderCell: (review) => (
        <Button appearance="transparent" size="small" onClick={() => selectReview(review.id)}>
          {shortId(review.id)}
        </Button>
      ),
    },
    {
      columnId: 'trajectoryId',
      label: 'ID траектории',
      minWidth: 150,
      compare: (left, right) => String(left.trajectoryId ?? '').localeCompare(String(right.trajectoryId ?? '')),
      renderCell: (review) => shortId(review.trajectoryId),
    },
    {
      columnId: 'status',
      label: 'Статус',
      minWidth: 170,
      compare: (left, right) => String(left.status).localeCompare(String(right.status)),
      renderCell: (review) => <RunStatusBadge status={review.status} label={reviewStatusLabel(review)} />,
    },
    {
      columnId: 'outcome',
      label: 'Итог',
      minWidth: 180,
      compare: (left, right) => String(left.outcome).localeCompare(String(right.outcome)),
      renderCell: (review) => reviewOutcomeLabel(review),
    },
    {
      columnId: 'source',
      label: 'Источник',
      minWidth: 150,
      compare: (left, right) => String(left.source).localeCompare(String(right.source)),
      renderCell: (review) => reviewSourceLabel(review),
    },
    {
      columnId: 'mode',
      label: 'Режим',
      minWidth: 150,
      renderCell: (review) => <span title={review.runtimeModeFingerprint || undefined}>{reviewRuntimeModeLabel(review)}</span>,
    },
    {
      columnId: 'createdAt',
      label: 'Время',
      minWidth: 150,
      compare: (left, right) => sortableValue(left, 'createdAt') < sortableValue(right, 'createdAt') ? -1 : 1,
      renderCell: (review) => compactDate(review.createdAt),
    },
  ];

  return (
    <div className={styles.page} data-agent-testing-page="true">
      <div className={styles.content}>
        <AppPageHeader
          title="Ревью после прогона"
          description="Проверяйте доказательства, кандидатов на улучшение и безопасно повторяйте неуспешные ревью."
          actions={(
            <>
              <Button appearance="secondary" onClick={() => navigate('/ai-agent-testing')}>К обзору</Button>
              <Button appearance="secondary" icon={<RefreshCw size={17} />} onClick={refresh} disabled={busy}>
                Обновить
              </Button>
            </>
          )}
        />

        <div className={styles.pageBody} data-agent-testing-body="true">
        <form data-agent-testing-filter="true" onSubmit={applyFilters}>
          <AppFilterBar
            label="Фильтры ревью после прогона"
            actions={(
              <>
                <Button appearance="primary" type="submit" icon={<Search size={16} />}>Найти</Button>
                <Button appearance="secondary" type="button" icon={<RotateCcw size={16} />} onClick={resetFilters}>Сброс</Button>
              </>
            )}
          >
            <Field label="Статус">
              <Select value={status} onChange={(_, data) => setStatus(data.value)} aria-label="Фильтр по статусу ревью">
                {STATUS_OPTIONS.map((option) => <option key={option.value} value={option.value}>{option.label}</option>)}
              </Select>
            </Field>
            <AppFilterField label="Итог" description={REVIEW_HELP.noOp}>
              <Select value={outcome} onChange={(_, data) => setOutcome(data.value)} aria-label="Фильтр по итогу ревью">
                {OUTCOME_OPTIONS.map((option) => <option key={option.value} value={option.value}>{option.label}</option>)}
              </Select>
            </AppFilterField>
            <Field label="Источник">
              <Select value={source} onChange={(_, data) => setSource(data.value)} aria-label="Фильтр по источнику ревью">
                {SOURCE_OPTIONS.map((option) => <option key={option.value} value={option.value}>{option.label}</option>)}
              </Select>
            </Field>
            <AppFilterField label="Режим выполнения" description={REVIEW_HELP.fingerprint}>
              <Input value={runtimeModeId} onChange={(_, data) => setRuntimeModeId(data.value)} placeholder="Например TMS_WORKER" />
            </AppFilterField>
            <Field label="Лимит">
              <Input
                type="number"
                min={50}
                max={200}
                value={String(limit)}
                onChange={(_, data) => setLimit(Math.min(200, Math.max(50, Number(data.value) || 50)))}
              />
            </Field>
          </AppFilterBar>
        </form>

        <section className={styles.metricsGrid} aria-label="Сводка ревью после прогона">
          <Metric title="Всего" value={counts.total} icon={<Activity size={17} />} help="Сколько записей ревью загружено с учетом серверных фильтров." />
          <Metric title="Создали кандидатов" value={counts.created} icon={<ExternalLink size={17} />} help="Сколько ревью завершились созданием кандидатов на улучшение." />
          <Metric title="Можно повторить" value={counts.retryable} icon={<RotateCcw size={17} />} help="Сколько ревью находятся в статусе, где разрешен безопасный повтор." />
          <Metric title="NO_OP" value={counts.noOp} icon={<Info size={17} />} help={REVIEW_HELP.noOp} />
        </section>

        <DiagnosticsSummary
          snapshot={diagnostics}
          loading={diagnosticsQuery.isFetching}
          error={diagnosticsQuery.isError ? ((diagnosticsQuery.error as Error)?.message || 'Не удалось загрузить диагностику post-run review') : ''}
          fixtureMode={fixtureMode}
        />

        <section className={styles.reviewListLayout}>
          <div className={styles.panel}>
            <div className={styles.panelHeader}>
              <h2>Записи ревью</h2>
            </div>
            <div data-agent-testing-filter="true">
            <AppFilterBar label="Поиск и сортировка очереди ревью">
              <Field label="Поиск">
                <SearchBox
                  value={searchTerm}
                  onChange={(_, data) => setSearchTerm(data.value)}
                  placeholder="ID, источник, режим, итог"
                  aria-label="Поиск по очереди ревью"
                />
              </Field>
              <Field label="Сортировка">
                <Select value={sortField} onChange={(_, data) => setSortField(data.value as SortField)} aria-label="Сортировка очереди ревью">
                  {SORT_OPTIONS.map((option) => <option key={option.value} value={option.value}>{option.label}</option>)}
                </Select>
              </Field>
              <Button
                appearance="secondary"
                icon={<ArrowDownUp size={16} />}
                onClick={toggleSortDirection}
                title={sortDirection === 'desc' ? 'Сначала новые или большие значения' : 'Сначала старые или меньшие значения'}
                aria-label="Переключить направление сортировки"
              >
                {sortDirection === 'desc' ? 'По убыванию' : 'По возрастанию'}
              </Button>
              <Field label="На странице">
                <Select value={String(pageSize)} onChange={(_, data) => setPageSize(Number(data.value))} aria-label="Количество строк на странице">
                  {[50, 100, 200].map((value) => <option key={value} value={value}>{value}</option>)}
                </Select>
              </Field>
            </AppFilterBar>
            </div>
            {listErrorMessage ? (
              <div className={styles.inlineError} role="alert">Не удалось загрузить очередь ревью. {listErrorMessage}</div>
            ) : (
              <div data-agent-testing-table="true">
                <AppDataGrid
                  items={sortedReviews}
                  columns={reviewColumns}
                  getRowId={(review) => review.id}
                  getRowLabel={(review) => `Ревью ${review.id}`}
                  onRowClick={(review) => selectReview(review.id)}
                  ariaLabel="Очередь ревью после прогона"
                  pageSize={pageSize}
                  pageResetKey={`${searchTerm}|${sortField}|${sortDirection}|${pageSize}`}
                  responsiveCards
                  emptyTitle="Записей ревью для выбранных фильтров нет"
                  emptyDescription="Измените поисковый запрос или сбросьте серверные фильтры."
                />
              </div>
            )}
          </div>

          <AppDetailsDrawer
            open={detailsOpen && Boolean(selectedReview)}
            onOpenChange={setDetailsOpen}
            title={selectedReview ? `Ревью ${shortId(selectedReview.id)}` : 'Детали ревью'}
            ariaLabel="Детали ревью после прогона"
            size="large"
          >
            {selectedReview ? <RunStatusBadge status={selectedReview.status} label={reviewStatusLabel(selectedReview)} /> : null}

            {detailErrorMessage ? (
              <div className={styles.inlineError} role="alert">
                Не удалось загрузить детали ревью. {detailErrorMessage}
              </div>
            ) : !selectedReview ? (
              <div className={styles.emptyState}>Выберите ревью в таблице</div>
            ) : (
              <>
                <div className={styles.detailGrid}>
                  <Detail label="ID ревью" value={selectedReview.id} />
                  <Detail label="Траектория" value={selectedReview.trajectoryId} link={trajectoryLink(selectedReview)} />
                  <Detail label="Источник" value={reviewSourceLabel(selectedReview)} />
                  <Detail label="Ревьюер" value={selectedReview.reviewerVersion || 'v1'} />
                  <Detail label="Режим выполнения" value={reviewRuntimeModeLabel(selectedReview)} help={REVIEW_HELP.fingerprint} />
                  <Detail label="Отпечаток" value={selectedReview.runtimeModeFingerprint || 'нет'} help={REVIEW_HELP.fingerprint} />
                  <Detail label="Повторы" value={`${selectedReview.retryCount ?? 0}`} help={REVIEW_HELP.retry} />
                  <Detail label="Следующая попытка" value={compactDate(selectedReview.nextRetryAt)} />
                </div>

                <div className={styles.evidencePanel} title={REVIEW_HELP.evidence}>
                  <span>Краткое описание доказательств</span>
                  <p>{selectedReview.evidenceSummary || 'Сводка доказательств пока не сохранена'}</p>
                </div>

                {selectedReview.failureType || selectedReview.failureMessage ? (
                  <div className={styles.failureBox} role="alert">
                    <AlertTriangle size={18} />
                    <div>
                      <strong>{selectedReview.display?.failureTypeLabel || selectedReview.failureType || 'Ошибка ревью'}</strong>
                      <p>{selectedReview.failureMessage || 'Сообщение об ошибке не указано'}</p>
                    </div>
                  </div>
                ) : null}

                <div className={styles.detailActions}>
                  <Button
                    appearance="primary"
                    className={styles.primaryButton}
                    disabled={!selectedReview.retryable || retryMutation.isPending}
                    onClick={retrySelectedReview}
                    title={selectedReview.retryable ? REVIEW_HELP.retry : 'Повтор недоступен для текущего статуса'}
                  >
                    <RotateCcw size={16} />
                    Повторить
                  </Button>
                  {trajectoryLink(selectedReview) ? (
                    <Button
                      appearance="secondary"
                      className={styles.secondaryButton}
                      onClick={() => navigate(trajectoryLink(selectedReview)!)}
                      title="Открыть связанную trajectory"
                    >
                      <ExternalLink size={16} />
                      Траектория
                    </Button>
                  ) : null}
                </div>

                <section className={styles.candidates}>
                  <div className={styles.panelHeader} title={REVIEW_HELP.candidateRefs}>
                    <h2>Кандидаты</h2>
                    <span>{candidateRefs.length}</span>
                  </div>
                  {candidateRefs.length ? (
                    <div className={styles.candidateList}>
                      {candidateRefs.map((ref, index) => (
                        <CandidateRefRow key={`${ref.refId || 'ref'}-${index}`} refItem={ref} onNavigate={navigate} />
                      ))}
                    </div>
                  ) : (
                    <div className={styles.emptyState}>Кандидаты не созданы</div>
                  )}
                </section>

                <pre className={styles.artifact}>{jsonBlock(selectedReview)}</pre>
              </>
            )}
          </AppDetailsDrawer>
        </section>
        <AppDialog
          open={retryDialogOpen}
          onOpenChange={setRetryDialogOpen}
          title="Повторить ревью?"
          modalType="alert"
          actions={(
            <>
              <Button appearance="secondary" onClick={() => setRetryDialogOpen(false)}>Отмена</Button>
              <Button appearance="primary" onClick={confirmRetry} disabled={retryMutation.isPending}>Повторить ревью</Button>
            </>
          )}
        >
          Система заново обработает эту траекторию. Уже созданные кандидаты не должны дублироваться.
        </AppDialog>
        </div>
      </div>
    </div>
  );
};

const DiagnosticsSummary: React.FC<{
  snapshot?: AgentPostRunDiagnosticsSnapshot;
  loading: boolean;
  error: string;
  fixtureMode: boolean;
}> = ({ snapshot, loading, error, fixtureMode }) => {
  if (error) {
    return (
      <section className={styles.diagnosticsPanel} aria-label="Диагностика post-run review">
        <div className={styles.inlineError} role="alert">Диагностика недоступна. {error}</div>
      </section>
    );
  }
  if (!snapshot) {
    return (
      <section className={styles.diagnosticsPanel} aria-label="Диагностика post-run review">
        <div className={styles.emptyState}>{loading ? 'Диагностика загружается...' : 'Диагностика пока не получена'}</div>
      </section>
    );
  }
  const policy = snapshot.runtimePolicy;
  const queue = snapshot.queue;
  const gates = snapshot.qualityGates;
  return (
    <section className={styles.diagnosticsPanel} aria-label="Диагностика post-run review">
      <div className={styles.diagnosticsHeader}>
        <div>
          <span className={diagnosticStateClassName(snapshot.operationalState.code)}>{snapshot.operationalState.label}</span>
          <h2>Контур качества и диагностика</h2>
          <p>{snapshot.operationalState.summary}</p>
        </div>
        <div className={styles.diagnosticsMeta}>
          {fixtureMode ? <span title="Synthetic fixture используется только для UI-проверок">Fixture mode</span> : null}
          <span title={REVIEW_HELP.shadow}>{policy.shadowMode ? 'Shadow mode включен' : 'Shadow mode выключен'}</span>
          <span title="Post-run review не должен применять изменения без approval и gates">{policy.autoPromote ? 'Auto-promote включен' : 'Auto-apply выключен'}</span>
        </div>
      </div>

      <div className={styles.diagnosticsStats}>
        <DiagnosticStat label="В очереди" value={queue.queued} help={`Лимит очереди: ${queue.maxQueuedReviews}`} />
        <DiagnosticStat label="В работе" value={queue.running} help="Сколько review сейчас выполняются." />
        <DiagnosticStat label="Retryable ошибки" value={queue.failedRetryable} help={`Лимит circuit breaker: ${queue.maxFailedRetryableReviews}`} />
        <DiagnosticStat label="Просроченные retry" value={queue.overdueRetryable} help="Записи, у которых nextRetryAt уже наступил." />
      </div>

      <div className={styles.gateGrid}>
        <GateItem title="Learning Gate" text={gates.promotionPolicy} />
        <GateItem title="Memory" text={gates.memoryActivation} />
        <GateItem title="Skill proposal" text={gates.skillPromotion} />
        <GateItem title="Дубликаты" text={gates.duplicateSuppression} />
      </div>

      <div className={styles.diagnosticFindings}>
        {snapshot.diagnostics.map((item) => (
          <div key={item.code} className={styles.finding} title={item.help}>
            <span className={diagnosticSeverityClassName(item.severity)}>{item.severity}</span>
            <strong>{item.label}</strong>
            <p>{item.help}</p>
          </div>
        ))}
      </div>

      <div className={styles.observabilityLine}>
        <span title={snapshot.traceEvents.join(', ')}>Trace events: {snapshot.traceEvents.length}</span>
        <span title={snapshot.auditEvents.join(', ')}>Audit events: {snapshot.auditEvents.length}</span>
        <span title={snapshot.metricNames.join(', ')}>Metrics: {snapshot.metricNames.length}</span>
        <span>Reviewer: {policy.reviewerVersion}</span>
      </div>
    </section>
  );
};

const DiagnosticStat: React.FC<{ label: string; value: number; help: string }> = ({ label, value, help }) => (
  <div title={help}>
    <span>{label}</span>
    <strong>{value}</strong>
  </div>
);

const GateItem: React.FC<{ title: string; text: string }> = ({ title, text }) => (
  <div title={text}>
    <span>{title}</span>
    <p>{text}</p>
  </div>
);

const Metric: React.FC<{ title: string; value: number; icon: React.ReactNode; help?: string }> = ({ title, value, icon, help }) => (
  <div className={styles.metric} title={help}>
    <span>{icon}{title}</span>
    <strong>{value}</strong>
  </div>
);

const Detail: React.FC<{ label: string; value: string; link?: string | null; help?: string }> = ({ label, value, link, help }) => (
  <div title={help}>
    <span>{label}</span>
    {link ? <a href={link}>{value}</a> : <strong>{value}</strong>}
  </div>
);

const CandidateRefRow: React.FC<{ refItem: AgentPostRunCandidateRef; onNavigate: (path: string) => void }> = ({ refItem, onNavigate }) => {
  const learningLink = refItem.refType === 'agent_learning_candidate' && refItem.refId
    ? `/agent-learning?candidateId=${encodeURIComponent(refItem.refId)}`
    : null;
  return (
    <div className={styles.candidateItem}>
      <span className={candidateStatusClassName(refItem.status)}>{candidateStatusLabel(refItem.status)}</span>
      <div>
        <strong title={refItem.decisionType || undefined}>{decisionLabel(refItem.decisionType)}</strong>
        <p>{refItem.targetRef || refItem.message || 'Без цели'}</p>
      </div>
      {learningLink ? (
        <Button appearance="subtle" className={styles.iconButton} onClick={() => onNavigate(learningLink)} title="Открыть кандидата на улучшение" aria-label="Открыть кандидата на улучшение">
          <ExternalLink size={16} />
        </Button>
      ) : null}
    </div>
  );
};

const trajectoryLink = (review: AgentPostRunReview) => {
  if (!review.sessionId) return null;
  const params = new URLSearchParams();
  params.set('sessionId', review.sessionId);
  params.set('limit', '50');
  return `/ai-agent-testing/trajectories?${params.toString()}`;
};

export default AgentPostRunReviewsPage;
