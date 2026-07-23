import React, { useEffect, useMemo, useRef, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import { Button, Field, Input, Select, Textarea } from '@fluentui/react-components';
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
import { AppPageHeader } from '../../components/fluent';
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

const pct = (value?: number | null) => `${Math.round((value ?? 0) * 100)}%`;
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
      return (
        <div key={row.key} className={styles.scoreRow}>
          <span>{row.label}</span>
          <span className={styles.barTrack} aria-hidden="true">
            <span className={styles.barFill} style={{ width: pct(value) }} />
          </span>
          <strong>{pct(value)}</strong>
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

  if (!proposal) {
    return <div className={styles.empty}>Нет выбранного предложения</div>;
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
  };
  const submitReview = (event: React.FormEvent) => {
    event.preventDefault();
    if (!activeReviewAction) return;
    const reason = reviewReason.trim();
    if (!reason) {
      toast.error('Укажите причину решения');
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
        <Button appearance="primary" className={`${styles.button} ${styles.buttonPrimary}`} disabled={!canEdit || !canApprove || busy} onClick={() => openReview('approve', 'Одобрить')}>
          <CheckCircle2 size={16} /> Одобрить
        </Button>
        <Button appearance="secondary" className={styles.button} disabled={!canEdit || !canReview || busy} onClick={() => openReview('changes', 'Запросить правки')}>
          <RotateCcw size={16} /> Правки
        </Button>
        <Button appearance="secondary" className={`${styles.button} ${styles.buttonDanger}`} disabled={!canEdit || !canReview || busy} onClick={() => openReview('reject', 'Отклонить')}>
          <XCircle size={16} /> Отклонить
        </Button>
        <Button appearance="secondary" className={styles.button} disabled={!canEdit || !canApply || busy} onClick={() => onDryRun(proposal.proposalId)}>
          <PlayCircle size={16} /> Пробный запуск
        </Button>
        <Button appearance="primary" className={`${styles.button} ${styles.buttonPrimary}`} disabled={!canEdit || !canApply || !writerEnabled || busy} onClick={() => onApply(proposal.proposalId)}>
          <GitMerge size={16} /> Применить
        </Button>
      </div>

      {unsafeProposal ? (
        <div className={styles.safetyBlock}>Небезопасное предложение нельзя одобрить или применить.</div>
      ) : null}

      {activeReviewAction ? (
        <form className={styles.reviewForm} onSubmit={submitReview}>
          <Field label="Причина решения">
          <Textarea
            className={styles.reviewTextarea}
            value={reviewReason}
            onChange={(event) => setReviewReason(event.target.value)}
            placeholder={`${activeReviewAction.label}: причина`}
            aria-required="true"
            rows={3}
          />
          </Field>
          <div className={styles.reviewActions}>
            <Button appearance="secondary" className={styles.button} type="button" onClick={() => {
              setReviewAction(null);
              setReviewReason('');
            }}>
              Отмена
            </Button>
            <Button appearance="primary" className={`${styles.button} ${styles.buttonPrimary}`} type="submit" disabled={busy}>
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
        <pre className={styles.code}>{proposal.diff}</pre>
      </section>

      <section className={styles.section}>
        <h3 className={styles.sectionTitle}>SKILL.md</h3>
        <pre className={styles.code}>{proposal.proposedSkillMd}</pre>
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
      toast.success('Решение сохранено');
      invalidate();
    },
    onError: (error) => toast.error((error as Error).message || 'Не удалось сохранить решение'),
  });

  const applyMutation = useMutation({
    mutationFn: ({ proposalId, dryRun }: { proposalId: string; dryRun: boolean }) =>
      api.applyAgentSkillProposal(proposalId, { dryRun, actor: auditActor }),
    onSuccess: (updated, variables) => {
      setStatus(updated.status);
      setSelectedId(updated.proposalId);
      toast.success(variables.dryRun ? 'Пробный запуск выполнен' : 'Предложение применено');
      invalidate();
    },
    onError: (error) => toast.error((error as Error).message || 'Не удалось применить предложение'),
  });

  const extractMutation = useMutation({
    mutationFn: (id: string) => api.extractSkillCandidateFromTrajectory(id),
    onSuccess: (result) => {
      toast.success(result.proposal ? 'Предложение создано' : 'Кандидат сохранен');
      setTrajectoryId('');
      setStatus(result.proposal?.status ?? '');
      invalidate();
    },
    onError: (error) => toast.error((error as Error).message || 'Не удалось извлечь кандидата'),
  });

  const backgroundMutation = useMutation({
    mutationFn: () => api.runAgentSkillCuratorBackground(),
    onSuccess: (report) => {
      setLastRunReport(report);
      toast.success(`Сканирование: предложений создано ${report.proposalsCreated}`);
      invalidate();
    },
    onError: (error) => toast.error((error as Error).message || 'Фоновое сканирование не выполнено'),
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
    if (trajectoryId.trim()) {
      extractMutation.mutate(trajectoryId.trim());
    }
  };

  const startBackgroundScan = () => {
    if (busy || !canEdit || !diagnostics?.backgroundEnabled) return;
    setScanFeedbackLocked(true);
    backgroundMutation.mutate();
  };

  return (
    <div className={`${styles.page} ${sectionStyles.page}`}>
      <AppPageHeader
        className={`${styles.header} ${sectionStyles.header}`}
        title="Входящие предложения"
        description="Кандидаты, проверки безопасности, поиск дублей, согласование и контролируемая запись в SKILL.md."
        actions={(
          <>
            <Button appearance="secondary" className={styles.button} onClick={invalidate} disabled={busy}>
              <RefreshCw size={16} /> Обновить
            </Button>
            <Button appearance="secondary" className={styles.button} onClick={startBackgroundScan} disabled={!canEdit || busy || !diagnostics?.backgroundEnabled}>
              <PlayCircle size={16} /> Сканировать
            </Button>
          </>
        )}
      >
          <form className={styles.inputRow} onSubmit={submitExtract}>
            <Input
              className={styles.input}
              value={trajectoryId}
              onChange={(event) => setTrajectoryId(event.target.value)}
              placeholder="UUID траектории"
              aria-label="UUID траектории"
            />
            <Button appearance="secondary" className={styles.button} type="submit" disabled={!canEdit || !trajectoryId.trim() || busy}>
              <Sparkles size={16} /> Извлечь
            </Button>
          </form>
      </AppPageHeader>

      <section className={styles.stats}>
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
            <p className={styles.runReportTime}>{compactDate(lastRunReport.startedAt)} - {compactDate(lastRunReport.finishedAt)}</p>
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
              <Select className={styles.select} value={status} onChange={(event) => setStatus(event.target.value as ProposalStatus | '')} aria-label="Статус предложения">
                {statusOptions.map((option) => (
                  <option key={option.label} value={option.value}>{option.label}</option>
                ))}
              </Select>
            </div>
          </div>
          <div className={styles.proposalList}>
            {proposals.length === 0 ? (
              <div className={styles.empty}>Нет предложений для выбранного фильтра</div>
            ) : proposals.map((proposal) => (
              <Button
                appearance="subtle"
                key={proposal.proposalId}
                className={`${styles.proposalRow} ${selectedProposal?.proposalId === proposal.proposalId ? styles.proposalRowActive : ''}`}
                onClick={() => setSelectedId(proposal.proposalId)}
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
            <span className={styles.badge}>{diagnostics?.autoProposalEnabled ? 'Автопредложение' : 'Ручное предложение'}</span>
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
    </div>
  );
};

export default AgentSkillCuratorPage;
