import React, { useEffect, useId, useMemo, useRef, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  CheckCircle2,
  GitMerge,
  PlayCircle,
  RefreshCw,
  RotateCcw,
  ShieldAlert,
  Sparkles,
  XCircle,
} from 'lucide-react';
import { api } from '../../api';
import {
  Button,
  FeedbackBanner,
  Field,
  Input,
  PageState,
  platformToast,
  Select,
  Textarea,
} from '../../components';
import { PageHeader } from '../../components/containers';
import { useUserStore, userAuditActor } from '../../state/useUserStore';
import type { AgentSkillCuratorRunReport, AgentSkillProposal, ProposalStatus, SkillQualityScore } from './skillCuratorApiTypes';
import styles from './AgentSkillCuratorPage.module.css';
import sectionStyles from '../agents/AgentSectionPage.module.css';

const QUERY_KEY = ['agent-skill-curator'];

const statusOptions: Array<{ value: ProposalStatus | ''; label: string }> = [
  { value: 'READY_FOR_REVIEW', label: 'На проверке' },
  { value: 'APPROVED', label: 'Одобрено' },
  { value: 'APPLIED', label: 'Применено' },
  { value: 'CHANGES_REQUESTED', label: 'Нужны правки' },
  { value: 'REJECTED', label: 'Отклонено' },
  { value: '', label: 'Все' },
];

const scoreRows: Array<{ key: keyof SkillQualityScore; label: string }> = [
  { key: 'overall', label: 'Итог' },
  { key: 'usefulness', label: 'Польза' },
  { key: 'safety', label: 'Безопасность' },
  { key: 'evidenceStrength', label: 'Доказательства' },
  { key: 'duplicateRisk', label: 'Риск дубля' },
  { key: 'reusePotential', label: 'Переиспользование' },
];

const proposalStatusLabels: Partial<Record<ProposalStatus, string>> = {
  DRAFT: 'Черновик',
  READY_FOR_REVIEW: 'На проверке',
  CHANGES_REQUESTED: 'Нужны правки',
  APPROVED: 'Одобрено',
  APPLIED: 'Применено',
  REJECTED: 'Отклонено',
  SUPERSEDED: 'Заменено',
};

const proposalActionLabels: Record<string, string> = {
  CREATE: 'Создание',
  UPDATE: 'Обновление',
  MERGE: 'Слияние',
  DEPRECATE: 'Вывод из работы',
  REJECT: 'Отклонение',
};

const duplicateLevelLabels: Record<string, string> = {
  NONE: 'Дублей нет',
  THEMATIC: 'Похожая тема',
  NEAR: 'Близкий дубль',
  EXACT: 'Точный дубль',
};

const duplicateRecommendationLabels: Record<string, string> = {
  create_allowed: 'Можно создать',
  merge_with_existing_skill: 'Объединить с существующим скилом',
  update_existing_skill: 'Обновить существующий скил',
  reject_duplicate: 'Отклонить как дубль',
};

const safetyVerdictLabels: Record<string, string> = {
  SAFE_TO_PROPOSE: 'Безопасно для предложения',
  BLOCKED_BY_SAFETY: 'Заблокировано безопасностью',
};

const statusLabel = (value?: ProposalStatus | null) => (value ? proposalStatusLabels[value] ?? value : 'Нет статуса');
const actionLabel = (value?: string | null) => (value ? proposalActionLabels[value] ?? value : 'Нет действия');
const duplicateLevelLabel = (value?: string | null) => (value ? duplicateLevelLabels[value] ?? value : duplicateLevelLabels.NONE);
const duplicateRecommendationLabel = (value?: string | null) => (
  value ? duplicateRecommendationLabels[value] ?? value : duplicateRecommendationLabels.create_allowed
);
const safetyVerdictLabel = (value?: string | null) => (value ? safetyVerdictLabels[value] ?? value : 'Оценка не проводилась');

type ReviewActionKind = 'approve' | 'changes' | 'reject';

const percentValue = (value?: number | null) => Math.max(0, Math.min(100, Math.round((value ?? 0) * 100)));
const pct = (value?: number | null) => `${percentValue(value)}%`;
const hasCuratorEditPermission = (roles?: string[], permissions?: string[]) => {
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

const badgeClass = (proposal: AgentSkillProposal) => {
  if (proposal.status === 'APPLIED' || proposal.status === 'APPROVED') return `${styles.badge} ${styles.badgeGreen}`;
  if (proposal.status === 'REJECTED' || proposal.safety?.safeToPropose === false) return `${styles.badge} ${styles.badgeRed}`;
  if (proposal.duplicates?.level && proposal.duplicates.level !== 'NONE') return `${styles.badge} ${styles.badgeAmber}`;
  return styles.badge;
};

const ScorePanel = ({ score }: { score?: SkillQualityScore | null }) => (
  <div className={styles.scoreRows}>
    {scoreRows.map((row) => {
      const value = Number(score?.[row.key] ?? 0);
      const percent = percentValue(value);
      return (
        <div key={row.key} className={styles.scoreRow}>
          <span>{row.label}</span>
          <progress
            className={styles.scoreProgress}
            value={percent}
            max={100}
            aria-label={`${row.label}: ${percent}%`}
          />
          <strong>{percent}%</strong>
        </div>
      );
    })}
  </div>
);

const ProposalDetail = ({
  proposal,
  busy,
  writerEnabled,
  canEdit,
  onApprove,
  onReject,
  onRequestChanges,
  onDryRun,
  onApply,
}: {
  proposal: AgentSkillProposal | null;
  busy: boolean;
  writerEnabled: boolean;
  canEdit: boolean;
  onApprove: (proposalId: string, reason: string) => void;
  onReject: (proposalId: string, reason: string) => void;
  onRequestChanges: (proposalId: string, reason: string) => void;
  onDryRun: (proposalId: string) => void;
  onApply: (proposalId: string) => void;
}) => {
  const [reviewAction, setReviewAction] = useState<{ kind: ReviewActionKind; proposalId: string; label: string } | null>(null);
  const [reviewReason, setReviewReason] = useState('');
  const [reviewReasonError, setReviewReasonError] = useState('');
  const reviewFormId = useId();

  if (!proposal) {
    return (
      <PageState
        kind="empty"
        variant="compact"
        title="Нет выбранного предложения"
        description="Выберите предложение слева, чтобы открыть доказательства и действия проверки."
      />
    );
  }
  const canReview = proposal.status === 'READY_FOR_REVIEW' || proposal.status === 'CHANGES_REQUESTED';
  const unsafeProposal = proposal.safety?.safeToPropose === false;
  const canApprove = canReview && !unsafeProposal;
  const canApply = proposal.status === 'APPROVED' && !unsafeProposal;
  const activeReviewAction = reviewAction?.proposalId === proposal.proposalId ? reviewAction : null;
  const hasReviewDecision = Boolean(
    proposal.review?.actor
    || proposal.review?.reason
    || (proposal.review?.decisionStatus && proposal.review.decisionStatus !== 'DRAFT' && proposal.review.decidedAt !== '1970-01-01T00:00:00Z')
  );
  const openReview = (kind: ReviewActionKind, label: string) => {
    setReviewAction({ kind, proposalId: proposal.proposalId, label });
    setReviewReason('');
    setReviewReasonError('');
  };
  const submitReview = (event: React.FormEvent) => {
    event.preventDefault();
    if (!activeReviewAction) return;
    const reason = reviewReason.trim();
    if (!reason) {
      setReviewReasonError('Укажите причину решения');
      platformToast.error('Укажите причину решения');
      return;
    }
    if (activeReviewAction.kind === 'approve') {
      onApprove(activeReviewAction.proposalId, reason);
    } else if (activeReviewAction.kind === 'reject') {
      onReject(activeReviewAction.proposalId, reason);
    } else {
      onRequestChanges(activeReviewAction.proposalId, reason);
    }
    setReviewAction(null);
    setReviewReason('');
    setReviewReasonError('');
  };
  return (
    <div className={styles.detail}>
      <div className={styles.detailHeader}>
        <div>
          <h2 className={styles.detailTitle}>{proposal.title}</h2>
          <p className={styles.detailSummary}>{proposal.summary}</p>
          <div className={styles.proposalMeta}>
            <span className={badgeClass(proposal)}>{statusLabel(proposal.status)}</span>
            <span className={styles.badge}>{actionLabel(proposal.action)}</span>
            <span className={styles.badge}>{proposal.provenance?.runtimeModeId || 'AGENT'}</span>
            {proposal.targetSkillSlug && <span className={styles.badge}>{proposal.targetSkillSlug}</span>}
          </div>
        </div>
        <span className={styles.scorePill}>{pct(proposal.score?.overall)}</span>
      </div>

      <div className={styles.actionBar}>
        <Button
          type="button"
          variant="primary"
          className={styles.button}
          icon={<CheckCircle2 size={16} />}
          disabled={!canEdit || !canApprove || busy}
          aria-controls={reviewFormId}
          aria-expanded={activeReviewAction?.kind === 'approve'}
          onClick={() => openReview('approve', 'Одобрить')}
        >
          Одобрить
        </Button>
        <Button
          type="button"
          variant="secondary"
          className={styles.button}
          icon={<RotateCcw size={16} />}
          disabled={!canEdit || !canReview || busy}
          aria-controls={reviewFormId}
          aria-expanded={activeReviewAction?.kind === 'changes'}
          onClick={() => openReview('changes', 'Запросить правки')}
        >
          Правки
        </Button>
        <Button
          type="button"
          variant="danger"
          className={styles.button}
          icon={<XCircle size={16} />}
          disabled={!canEdit || !canReview || busy}
          aria-controls={reviewFormId}
          aria-expanded={activeReviewAction?.kind === 'reject'}
          onClick={() => openReview('reject', 'Отклонить')}
        >
          Отклонить
        </Button>
        <Button
          type="button"
          variant="secondary"
          className={styles.button}
          icon={<PlayCircle size={16} />}
          disabled={!canEdit || !canApply || busy}
          onClick={() => onDryRun(proposal.proposalId)}
        >
          Пробный запуск
        </Button>
        <Button
          type="button"
          variant="primary"
          className={styles.button}
          icon={<GitMerge size={16} />}
          disabled={!canEdit || !canApply || !writerEnabled || busy}
          onClick={() => onApply(proposal.proposalId)}
        >
          Применить
        </Button>
      </div>

      {unsafeProposal ? (
        <FeedbackBanner
          className={styles.safetyBlock}
          tone="error"
          title="Действия заблокированы"
          body="Небезопасное предложение нельзя одобрить или применить."
        />
      ) : null}

      {activeReviewAction ? (
        <form id={reviewFormId} className={styles.reviewForm} onSubmit={submitReview} noValidate>
          <Field
            label="Причина решения"
            required
            error={reviewReasonError}
            hint="Кратко зафиксируйте основание решения для журнала аудита."
          >
            <Textarea
              className={styles.reviewTextarea}
              value={reviewReason}
              onChange={(event) => {
                setReviewReason(event.target.value);
                if (reviewReasonError) setReviewReasonError('');
              }}
              placeholder={`${activeReviewAction.label}: причина`}
              rows={3}
            />
          </Field>
          <div className={styles.reviewActions}>
            <Button
              variant="secondary"
              className={styles.button}
              type="button"
              onClick={() => {
                setReviewAction(null);
                setReviewReason('');
                setReviewReasonError('');
              }}
            >
              Отмена
            </Button>
            <Button variant="primary" className={styles.button} type="submit" disabled={busy}>
              Сохранить решение
            </Button>
          </div>
        </form>
      ) : null}

      <div className={styles.grid}>
        <section className={styles.section}>
          <h3 className={styles.sectionTitle}><Sparkles size={16} /> Оценка</h3>
          <ScorePanel score={proposal.score} />
        </section>
        <section className={styles.section}>
          <h3 className={styles.sectionTitle}><ShieldAlert size={16} /> Безопасность</h3>
          <ul className={styles.list}>
            <li>{safetyVerdictLabel(proposal.safety?.verdict)}</li>
            {(proposal.safety?.warnings ?? []).map((warning) => <li key={warning}>{warning}</li>)}
            {(proposal.safety?.blockers ?? []).map((blocker) => <li key={blocker}>{blocker}</li>)}
          </ul>
        </section>
      </div>

      <section className={styles.section}>
        <h3 className={styles.sectionTitle}>Доказательства</h3>
        <div className={styles.evidenceGrid}>
          <span>
            <strong>Трасса</strong>
            <code>{proposal.provenance?.sourceTraceId || 'нет'}</code>
          </span>
          <span>
            <strong>Задача</strong>
            <code>{proposal.provenance?.sourceTaskId || 'нет'}</code>
          </span>
          <span>
            <strong>Создано</strong>
            <code>{compactDate(proposal.createdAt)}</code>
          </span>
          <span>
            <strong>Агент-источник</strong>
            <code>{proposal.provenance?.createdByAgent || proposal.provenance?.createdBy || 'нет'}</code>
          </span>
          <span>
            <strong>Режим выполнения</strong>
            <code>{proposal.provenance?.runtimeModeId || 'нет'}</code>
          </span>
          <span>
            <strong>Отпечаток</strong>
            <code>{proposal.provenance?.runtimeModeFingerprint || 'нет'}</code>
          </span>
        </div>
        {proposal.provenance?.evidenceArtifactIds?.length ? (
          <ul className={styles.list}>
            {proposal.provenance.evidenceArtifactIds.map((item) => <li key={item}>{item}</li>)}
          </ul>
        ) : null}
      </section>

      {hasReviewDecision ? (
        <section className={styles.section}>
          <h3 className={styles.sectionTitle}>Решение проверки</h3>
          <div className={styles.reviewGrid}>
            <span>
              <strong>Статус</strong>
              <code>{statusLabel(proposal.review?.decisionStatus || proposal.status)}</code>
            </span>
            <span>
              <strong>Проверяющий</strong>
              <code>{proposal.review?.actor || 'нет'}</code>
            </span>
            <span>
              <strong>Решено</strong>
              <code>{compactDate(proposal.review?.decidedAt)}</code>
            </span>
            <span className={styles.reviewReason}>
              <strong>Причина</strong>
              <code>{proposal.review?.reason || 'нет'}</code>
            </span>
          </div>
        </section>
      ) : null}

      <section className={styles.section}>
        <h3 className={styles.sectionTitle}><GitMerge size={16} /> Проверка дублей</h3>
        <div className={styles.proposalMeta}>
          <span className={styles.badge}>{duplicateLevelLabel(proposal.duplicates?.level)}</span>
          <span className={styles.badge}>{pct(proposal.duplicates?.similarity)}</span>
          <span className={styles.badge}>{duplicateRecommendationLabel(proposal.duplicates?.recommendation)}</span>
        </div>
        {proposal.duplicates?.evidence?.length ? (
          <ul className={styles.list}>
            {proposal.duplicates.evidence.map((item) => <li key={item}>{item}</li>)}
          </ul>
        ) : null}
      </section>

      <section className={styles.section}>
        <h3 className={styles.sectionTitle}>Изменения</h3>
        <pre className={styles.code} tabIndex={0} aria-label="Предлагаемые изменения">{proposal.diff}</pre>
      </section>

      <section className={styles.section}>
        <h3 className={styles.sectionTitle}>SKILL.md</h3>
        <pre className={styles.code} tabIndex={0} aria-label="Предлагаемый файл SKILL.md">{proposal.proposedSkillMd}</pre>
      </section>
    </div>
  );
};

export const AgentSkillCuratorPage: React.FC = () => {
  const queryClient = useQueryClient();
  const canEdit = useUserStore((state) => hasCuratorEditPermission(state.user?.roles, state.user?.permissions));
  const currentUser = useUserStore((state) => state.user);
  const auditActor = userAuditActor(currentUser);
  const [status, setStatus] = useState<ProposalStatus | ''>('READY_FOR_REVIEW');
  const [selectedId, setSelectedId] = useState('');
  const [trajectoryId, setTrajectoryId] = useState('');
  const [trajectoryError, setTrajectoryError] = useState('');
  const [lastRunReport, setLastRunReport] = useState<AgentSkillCuratorRunReport | null>(null);
  const [scanFeedbackLocked, setScanFeedbackLocked] = useState(false);
  const scanLockTimerRef = useRef<number | null>(null);

  useEffect(() => () => {
    if (scanLockTimerRef.current !== null) {
      window.clearTimeout(scanLockTimerRef.current);
    }
  }, []);

  const diagnosticsQuery = useQuery({
    queryKey: [...QUERY_KEY, 'diagnostics'],
    queryFn: () => api.getAgentSkillCuratorDiagnostics(),
  });

  const proposalsQuery = useQuery({
    queryKey: [...QUERY_KEY, 'proposals', status],
    queryFn: () => api.listAgentSkillProposals({ status, limit: 100 }),
  });

  const proposals = proposalsQuery.data ?? [];
  const selectedProposal = useMemo(
    () => proposals.find((proposal) => proposal.proposalId === selectedId) || proposals[0] || null,
    [proposals, selectedId]
  );

  const invalidate = () => {
    void queryClient.invalidateQueries({ queryKey: QUERY_KEY });
  };

  const releaseScanFeedbackLockSoon = () => {
    if (scanLockTimerRef.current !== null) {
      window.clearTimeout(scanLockTimerRef.current);
    }
    scanLockTimerRef.current = window.setTimeout(() => {
      setScanFeedbackLocked(false);
      scanLockTimerRef.current = null;
    }, 900);
  };

  const reviewMutation = useMutation({
    mutationFn: ({ proposalId, action, reason }: { proposalId: string; action: 'approve' | 'reject' | 'changes'; reason?: string }) => {
      if (action === 'approve') return api.approveAgentSkillProposal(proposalId, { actor: auditActor, reason });
      if (action === 'reject') return api.rejectAgentSkillProposal(proposalId, { actor: auditActor, reason });
      return api.requestAgentSkillProposalChanges(proposalId, { actor: auditActor, reason });
    },
    onSuccess: (updated) => {
      setStatus(updated.status);
      setSelectedId(updated.proposalId);
      platformToast.success('Решение сохранено');
      invalidate();
    },
    onError: (error) => platformToast.error((error as Error).message || 'Не удалось сохранить решение'),
  });

  const applyMutation = useMutation({
    mutationFn: ({ proposalId, dryRun }: { proposalId: string; dryRun: boolean }) =>
      api.applyAgentSkillProposal(proposalId, { dryRun, actor: auditActor }),
    onSuccess: (updated, variables) => {
      setStatus(updated.status);
      setSelectedId(updated.proposalId);
      platformToast.success(variables.dryRun ? 'Пробный запуск выполнен' : 'Предложение применено');
      invalidate();
    },
    onError: (error) => platformToast.error((error as Error).message || 'Не удалось применить предложение'),
  });

  const extractMutation = useMutation({
    mutationFn: (id: string) => api.extractSkillCandidateFromTrajectory(id),
    onSuccess: (result) => {
      platformToast.success(result.proposal ? 'Предложение создано' : 'Кандидат сохранен');
      setTrajectoryId('');
      setStatus(result.proposal?.status ?? '');
      invalidate();
    },
    onError: (error) => platformToast.error((error as Error).message || 'Не удалось извлечь кандидата'),
  });

  const backgroundMutation = useMutation({
    mutationFn: () => api.runAgentSkillCuratorBackground(),
    onSuccess: (report) => {
      setLastRunReport(report);
      platformToast.success(`Сканирование: предложений создано ${report.proposalsCreated}`);
      invalidate();
    },
    onError: (error) => platformToast.error((error as Error).message || 'Фоновое сканирование не выполнено'),
    onSettled: releaseScanFeedbackLockSoon,
  });

  const busy = proposalsQuery.isFetching
    || reviewMutation.isPending
    || applyMutation.isPending
    || extractMutation.isPending
    || backgroundMutation.isPending
    || scanFeedbackLocked;
  const diagnostics = diagnosticsQuery.data;
  const proposalCounts = diagnostics?.proposalsByStatus ?? {};
  const candidateCounts = diagnostics?.candidatesByStatus ?? {};

  const submitExtract = (event: React.FormEvent) => {
    event.preventDefault();
    const normalizedTrajectoryId = trajectoryId.trim();
    if (!normalizedTrajectoryId) {
      setTrajectoryError('Укажите UUID траектории');
      return;
    }
    setTrajectoryError('');
    extractMutation.mutate(normalizedTrajectoryId);
  };

  const startBackgroundScan = () => {
    if (busy || !canEdit || !diagnostics?.backgroundEnabled) return;
    setScanFeedbackLocked(true);
    backgroundMutation.mutate();
  };

  const retryPageQueries = () => {
    void Promise.all([
      diagnosticsQuery.refetch(),
      proposalsQuery.refetch(),
    ]);
  };

  const initialLoading = diagnosticsQuery.isPending || proposalsQuery.isPending;
  const pageLoadError = diagnosticsQuery.error ?? proposalsQuery.error;

  return (
    <div className={`${styles.page} ${sectionStyles.page}`}>
      <PageHeader
        className={`${styles.header} ${sectionStyles.header}`}
        title="Входящие предложения"
        subtitle="Кандидаты, проверки безопасности, поиск дублей, согласование и контролируемая запись в SKILL.md."
        actions={(
          <>
            <Button
              type="button"
              variant="secondary"
              className={styles.button}
              icon={<RefreshCw size={16} />}
              onClick={invalidate}
              disabled={busy}
            >
              Обновить
            </Button>
            <Button
              type="button"
              variant="secondary"
              className={styles.button}
              icon={<PlayCircle size={16} />}
              onClick={startBackgroundScan}
              disabled={!canEdit || busy || !diagnostics?.backgroundEnabled}
            >
              Сканировать
            </Button>
          </>
        )}
      />

      {initialLoading ? (
        <PageState
          kind="loading"
          title="Загружаем предложения"
          description="Получаем диагностику куратора и очередь проверки."
        />
      ) : pageLoadError ? (
        <PageState
          kind="error"
          title="Не удалось загрузить предложения"
          description={(pageLoadError as Error).message || 'Сервис куратора навыков временно недоступен.'}
          onRetry={retryPageQueries}
          retryLabel="Повторить загрузку"
          retrying={diagnosticsQuery.isFetching || proposalsQuery.isFetching}
        />
      ) : (
        <>
          <form
            className={styles.inputRow}
            onSubmit={submitExtract}
            aria-label="Извлечение предложения из траектории"
            noValidate
          >
            <Field
              className={styles.inputField}
              label="UUID траектории"
              required
              error={trajectoryError}
            >
              <Input
                className={styles.input}
                value={trajectoryId}
                onChange={(event) => {
                  setTrajectoryId(event.target.value);
                  if (trajectoryError) setTrajectoryError('');
                }}
                placeholder="Например, 7b5d…"
                autoComplete="off"
              />
            </Field>
            <Button
              variant="secondary"
              className={styles.extractButton}
              icon={<Sparkles size={16} />}
              type="submit"
              disabled={!canEdit || !trajectoryId.trim() || busy}
            >
              Извлечь
            </Button>
          </form>

          <section className={styles.stats} aria-label="Сводка куратора навыков">
            <div className={styles.stat}>
              <p className={styles.statLabel}>На проверке</p>
              <p className={styles.statValue}>{proposalCounts.READY_FOR_REVIEW ?? 0}</p>
            </div>
            <div className={styles.stat}>
              <p className={styles.statLabel}>Одобрено</p>
              <p className={styles.statValue}>{proposalCounts.APPROVED ?? 0}</p>
            </div>
            <div className={styles.stat}>
              <p className={styles.statLabel}>Применено</p>
              <p className={styles.statValue}>{proposalCounts.APPLIED ?? 0}</p>
            </div>
            <div className={styles.stat}>
              <p className={styles.statLabel}>Заблокировано</p>
              <p className={styles.statValue}>{candidateCounts.BLOCKED_BY_SAFETY ?? 0}</p>
            </div>
            <div className={styles.stat}>
              <p className={styles.statLabel}>Запись</p>
              <p className={styles.statValue}>{diagnostics?.writerEnabled ? 'Вкл' : 'Выкл'}</p>
            </div>
          </section>

          {lastRunReport ? (
            <section className={styles.runReport} aria-label="Отчет фонового запуска">
              <div>
                <h2 className={styles.panelTitle}>Фоновый запуск</h2>
                <p className={styles.runReportTime}>
                  {compactDate(lastRunReport.startedAt)} - {compactDate(lastRunReport.finishedAt)}
                </p>
              </div>
              <div className={styles.runReportStats}>
                <span>
                  <strong>{lastRunReport.scanned}</strong>
                  Просканировано
                </span>
                <span>
                  <strong>{lastRunReport.candidatesCreated}</strong>
                  Кандидаты
                </span>
                <span>
                  <strong>{lastRunReport.proposalsCreated}</strong>
                  Предложения
                </span>
              </div>
              {lastRunReport.notes.length ? (
                <ul className={styles.runReportNotes}>
                  {lastRunReport.notes.map((note) => <li key={note}>{note}</li>)}
                </ul>
              ) : null}
            </section>
          ) : null}

          <div className={styles.layout}>
            <section className={styles.panel}>
              <div className={styles.panelHeader}>
                <h2 className={styles.panelTitle}>Предложения</h2>
                <div className={styles.filters}>
                  <Select
                    className={styles.select}
                    value={status}
                    options={statusOptions}
                    onChange={(event) => setStatus(event.target.value as ProposalStatus | '')}
                    aria-label="Статус предложения"
                  />
                </div>
              </div>
              <div className={styles.proposalList} role="group" aria-label="Предложения навыков">
                {proposals.length === 0 ? (
                  <PageState
                    className={styles.empty}
                    kind="empty"
                    variant="compact"
                    title="Нет предложений"
                    description="Для выбранного статуса очередь пуста. Измените фильтр или запустите сканирование."
                  />
                ) : proposals.map((proposal) => (
                  <Button
                    variant="ghost"
                    key={proposal.proposalId}
                    className={`${styles.proposalRow} ${selectedProposal?.proposalId === proposal.proposalId ? styles.proposalRowActive : ''}`}
                    onClick={() => setSelectedId(proposal.proposalId)}
                    aria-pressed={selectedProposal?.proposalId === proposal.proposalId}
                  >
                    <span>
                      <span className={styles.proposalTitle}>{proposal.title}</span>
                      <span className={styles.proposalMeta}>
                        <span className={badgeClass(proposal)}>{statusLabel(proposal.status)}</span>
                        <span className={styles.badge}>{actionLabel(proposal.action)}</span>
                        <span className={styles.badge}>{duplicateLevelLabel(proposal.duplicates?.level)}</span>
                        <span className={styles.badge}>{compactDate(proposal.createdAt)}</span>
                      </span>
                    </span>
                    <span className={styles.scorePill}>{pct(proposal.score?.overall)}</span>
                  </Button>
                ))}
              </div>
            </section>

            <section className={styles.panel}>
              <div className={styles.panelHeader}>
                <h2 className={styles.panelTitle}>Детали</h2>
                <span className={styles.badge}>
                  {diagnostics?.autoProposalEnabled ? 'Автопредложение' : 'Ручное предложение'}
                </span>
              </div>
              <ProposalDetail
                proposal={selectedProposal}
                busy={busy}
                writerEnabled={Boolean(diagnostics?.writerEnabled)}
                canEdit={canEdit}
                onApprove={(proposalId, reason) => reviewMutation.mutate({ proposalId, action: 'approve', reason })}
                onReject={(proposalId, reason) => reviewMutation.mutate({ proposalId, action: 'reject', reason })}
                onRequestChanges={(proposalId, reason) => reviewMutation.mutate({ proposalId, action: 'changes', reason })}
                onDryRun={(proposalId) => applyMutation.mutate({ proposalId, dryRun: true })}
                onApply={(proposalId) => applyMutation.mutate({ proposalId, dryRun: false })}
              />
            </section>
          </div>
        </>
      )}
    </div>
  );
};

export default AgentSkillCuratorPage;
