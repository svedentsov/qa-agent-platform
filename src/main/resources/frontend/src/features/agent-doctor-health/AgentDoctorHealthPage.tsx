import React, { useEffect, useMemo, useRef, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  Activity,
  AlertTriangle,
  CheckCircle2,
  PlayCircle,
  RefreshCw,
  ShieldCheck,
  Wrench,
  XCircle,
} from 'lucide-react';
import { api } from '../../api';
import { PageHeader } from '../../components/containers/PageHeader';
import { Button, Checkbox, Input, Select, Textarea } from '../../components/elements';
import { PageState } from '../../components/feedback';
import { Field } from '../../components/FormFields';
import { platformToast as toast } from '../../components/toast';
import { useUserStore, userAuditActor } from '../../state/useUserStore';
import type {
  AgentDiagnosis,
  AgentDoctorDiagnostics,
  AgentDoctorVerificationResponse,
  AgentHealthScan,
  AgentHealthSignal,
  AgentRepairProposal,
  DiagnosisStatus,
  RepairReviewDecision,
} from './agentDoctorApiTypes';
import styles from './AgentDoctorHealthPage.module.css';
import sectionStyles from '../agents/AgentSectionPage.module.css';

const QUERY_KEY = ['agent-doctor-health'];

const statusOptions: Array<{ value: DiagnosisStatus | ''; label: string }> = [
  { value: '', label: 'Все' },
  { value: 'OPEN', label: 'Открыто' },
  { value: 'REVIEW_REQUIRED', label: 'Нужен разбор' },
  { value: 'REPAIR_APPROVED', label: 'Ремонт одобрен' },
  { value: 'REPAIR_APPLIED', label: 'Ремонт применен' },
  { value: 'VERIFYING', label: 'Проверяется' },
  { value: 'RESOLVED', label: 'Исправлено' },
  { value: 'PARTIALLY_RESOLVED', label: 'Частично исправлено' },
  { value: 'REGRESSED', label: 'Регрессия' },
  { value: 'DISMISSED', label: 'Закрыто без ремонта' },
];

const diagnosisStatusLabels: Partial<Record<DiagnosisStatus, string>> = {
  OPEN: 'Открыто',
  REVIEW_REQUIRED: 'Нужен разбор',
  REPAIR_APPROVED: 'Ремонт одобрен',
  REPAIR_APPLIED: 'Ремонт применен',
  VERIFYING: 'Проверяется',
  RESOLVED: 'Исправлено',
  PARTIALLY_RESOLVED: 'Частично исправлено',
  REGRESSED: 'Регрессия',
  DISMISSED: 'Закрыто без ремонта',
};

const repairStatusLabels: Record<string, string> = {
  PROPOSED: 'Предложено',
  APPROVED: 'Одобрено',
  APPLIED: 'Применено',
  REJECTED: 'Отклонено',
  BLOCKED: 'Заблокировано',
};

const severityLabels: Record<string, string> = {
  CRITICAL: 'Критично',
  ERROR: 'Ошибка',
  WARNING: 'Предупреждение',
  INFO: 'Информация',
  HIGH: 'Высокий риск',
  MEDIUM: 'Средний риск',
  LOW: 'Низкий риск',
};

const categoryLabels: Record<string, string> = {
  TOOL_ORCHESTRATION: 'Оркестрация инструментов',
  MEMORY: 'Память',
  POLICY: 'Политики',
  EVIDENCE: 'Доказательства',
  RELIABILITY: 'Надежность',
};

const repairActionLabels: Record<string, string> = {
  PROMPT_PATCH: 'Правка промпта',
  TOOL_CONFIG: 'Настройка инструмента',
  MEMORY_UPDATE: 'Обновление памяти',
  SKILL_UPDATE: 'Обновление скила',
};

const statusLabel = (value?: DiagnosisStatus | null) => (value ? diagnosisStatusLabels[value] ?? value : 'Нет статуса');
const repairStatusLabel = (value?: string | null) => (value ? repairStatusLabels[value] ?? value : 'Нет статуса');
const severityLabel = (value?: string | null) => (value ? severityLabels[value] ?? value : 'Нет уровня');
const categoryLabel = (value?: string | null) => (value ? categoryLabels[value] ?? value : 'Нет категории');
const repairActionLabel = (value?: string | null) => (value ? repairActionLabels[value] ?? value : 'Нет действия');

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

const hasDoctorEditPermission = (roles?: string[], permissions?: string[]) => {
  const authorities = [...(roles ?? []), ...(permissions ?? [])].map((value) => value.trim().toUpperCase());
  return authorities.some((value) => [
    'ROLE_ADMIN',
    'ROLE_DEV',
    'ADMIN',
    'DEV',
    'AGENTOPS_ADMIN',
    'ROLE_AGENTOPS_ADMIN',
    'AGENTOPS_MANAGE',
    'AGENTOPS_MODEL_EDIT',
    'AGENTOPS_MODEL_PUBLISH',
  ].includes(value));
};

type PendingDoctorAction =
  | {
      kind: 'repair-review';
      repair: AgentRepairProposal;
      decision: RepairReviewDecision;
      label: string;
      submitLabel: string;
    }
  | {
      kind: 'repair-apply';
      repair: AgentRepairProposal;
      label: string;
      submitLabel: string;
    }
  | {
      kind: 'diagnosis-dismiss';
      diagnosis: AgentDiagnosis;
      label: string;
      submitLabel: string;
    }
  | {
      kind: 'diagnosis-verify';
      diagnosis: AgentDiagnosis;
      label: string;
      submitLabel: string;
    };

const jsonPreview = (value: unknown) => JSON.stringify(value ?? {}, null, 2);

const diagnosisBadgeClass = (status?: string | null) => {
  if (status === 'RESOLVED' || status === 'PARTIALLY_RESOLVED') return `${styles.badge} ${styles.badgeGreen}`;
  if (status === 'OPEN' || status === 'REVIEW_REQUIRED' || status === 'VERIFYING') return `${styles.badge} ${styles.badgeAmber}`;
  if (status === 'REGRESSED') return `${styles.badge} ${styles.badgeRed}`;
  if (status === 'DISMISSED') return `${styles.badge} ${styles.badgeMuted}`;
  return styles.badge;
};

const severityBadgeClass = (severity?: string | null) => {
  if (severity === 'CRITICAL' || severity === 'ERROR') return `${styles.badge} ${styles.badgeRed}`;
  if (severity === 'WARNING') return `${styles.badge} ${styles.badgeAmber}`;
  if (severity === 'INFO') return `${styles.badge} ${styles.badgeGreen}`;
  return styles.badge;
};

const repairBadgeClass = (status?: string | null) => {
  if (status === 'APPROVED' || status === 'APPLIED') return `${styles.badge} ${styles.badgeGreen}`;
  if (status === 'REJECTED' || status === 'BLOCKED') return `${styles.badge} ${styles.badgeRed}`;
  return `${styles.badge} ${styles.badgeAmber}`;
};

const JsonBlock = ({ title, value }: { title: string; value: unknown }) => (
  <section className={styles.sectionBox}>
    <h3 className={styles.sectionTitle}>{title}</h3>
    <pre className={styles.codeBlock}>{jsonPreview(value)}</pre>
  </section>
);

const HealthStats = ({
  diagnostics,
  scans,
  diagnoses,
}: {
  diagnostics?: AgentDoctorDiagnostics;
  scans: AgentHealthScan[];
  diagnoses: AgentDiagnosis[];
}) => {
  const openDiagnoses = diagnostics?.diagnosesByStatus?.OPEN
    ?? diagnoses.filter((diagnosis) => diagnosis.status === 'OPEN').length;
  const criticalDiagnoses = diagnostics?.diagnosesBySeverity?.CRITICAL
    ?? diagnoses.filter((diagnosis) => diagnosis.severity === 'CRITICAL').length;
  const repairsReady = diagnostics?.repairsByStatus?.APPROVED ?? 0;
  const lastScore = diagnostics?.lastScan?.score?.overall ?? scans[0]?.score?.overall ?? 1;

  return (
    <section className={styles.stats}>
      <div className={styles.stat}>
        <p className={styles.statLabel}>Сканы</p>
        <p className={styles.statValue}>{diagnostics?.totalScans ?? scans.length}</p>
      </div>
      <div className={styles.stat}>
        <p className={styles.statLabel}>Диагнозы</p>
        <p className={styles.statValue}>{diagnostics?.totalDiagnoses ?? diagnoses.length}</p>
      </div>
      <div className={styles.stat}>
        <p className={styles.statLabel}>Открыто</p>
        <p className={styles.statValue}>{openDiagnoses}</p>
      </div>
      <div className={styles.stat}>
        <p className={styles.statLabel}>Критично</p>
        <p className={styles.statValue}>{criticalDiagnoses}</p>
      </div>
      <div className={styles.stat}>
        <p className={styles.statLabel}>Здоровье</p>
        <p className={styles.statValue}>{pct(lastScore)}</p>
      </div>
      <div className={styles.stat}>
        <p className={styles.statLabel}>Одобрено ремонтов</p>
        <p className={styles.statValue}>{repairsReady}</p>
      </div>
    </section>
  );
};

const ScoreGrid = ({ scan }: { scan?: AgentHealthScan | null }) => {
  if (!scan) {
    return <div className={styles.empty}>Нет выбранного скана</div>;
  }
  const score = scan.score;
  const items = [
    ['Надежность', score.reliability],
    ['Эффективность', score.efficiency],
    ['Политики', score.policyCompliance],
    ['Инструменты', score.toolEffectiveness],
    ['Память', score.memoryQuality],
    ['Доказательства', score.evidenceQuality],
  ];

  return (
    <div className={styles.scoreGrid}>
      {items.map(([label, value]) => (
        <span className={styles.scoreBox} key={String(label)}>
          <small>{label}</small>
          <strong>{pct(Number(value))}</strong>
        </span>
      ))}
    </div>
  );
};

const VerificationResultPanel = ({ result }: { result?: AgentDoctorVerificationResponse | null }) => {
  if (!result) return null;

  const baselineScore = result.baselineScoreOverall ?? result.scoreOverall;
  const verificationScore = result.verificationScoreOverall ?? result.scoreOverall;
  const scoreDelta = result.verificationScoreOverall != null && result.baselineScoreOverall != null
    ? result.verificationScoreOverall - result.baselineScoreOverall
    : null;
  const symptomDelta = result.verificationSymptomCount != null && result.baselineSymptomCount != null
    ? result.baselineSymptomCount - result.verificationSymptomCount
    : null;

  return (
    <section className={styles.verificationPanel} aria-label="Результат проверки">
      <div className={styles.panelHeaderInline}>
        <h3 className={styles.sectionTitle}><ShieldCheck size={16} /> Результат проверки</h3>
        <span className={diagnosisBadgeClass(result.status)}>{statusLabel(result.status)}</span>
      </div>
      <div className={styles.verificationGrid}>
        <span className={styles.kvItem}>
          <strong>Базовая оценка</strong>
          <code>{pct(baselineScore)}</code>
        </span>
        <span className={styles.kvItem}>
          <strong>Оценка проверки</strong>
          <code>{pct(verificationScore)}</code>
        </span>
        <span className={styles.kvItem}>
          <strong>Дельта оценки</strong>
          <code>{scoreDelta == null ? 'н/д' : `${scoreDelta >= 0 ? '+' : ''}${pct(scoreDelta)}`}</code>
        </span>
        <span className={styles.kvItem}>
          <strong>Симптомов устранено</strong>
          <code>{symptomDelta == null ? 'н/д' : symptomDelta}</code>
        </span>
      </div>
      <div className={styles.meta}>
        {result.baselineScanId && <span className={styles.badge}>Базовый скан {result.baselineScanId}</span>}
        {result.verificationScanId && <span className={styles.badge}>Проверочный скан {result.verificationScanId}</span>}
        {result.verifiedAt && <span className={styles.badge}>{compactDate(result.verifiedAt)}</span>}
      </div>
    </section>
  );
};

const SignalList = ({ signals }: { signals: AgentHealthSignal[] }) => (
  <div className={styles.signalList}>
    {signals.slice(0, 8).map((signal) => (
      <article className={styles.signalRow} key={signal.id}>
        <div className={styles.rowHeader}>
          <strong>{signal.title}</strong>
          <span className={severityBadgeClass(signal.severity)}>{severityLabel(signal.severity)}</span>
        </div>
        <p>{signal.summary}</p>
        <div className={styles.meta}>
          <span className={styles.badge}>{signal.type}</span>
          <span className={styles.badge}>{compactDate(signal.observedAt)}</span>
        </div>
      </article>
    ))}
    {signals.length === 0 && <div className={styles.empty}>Нет сигналов здоровья</div>}
  </div>
);

const ReasonForm = ({
  label,
  submitLabel,
  value,
  error,
  busy,
  onChange,
  onSubmit,
  onCancel,
}: {
  label: string;
  submitLabel: string;
  value: string;
  error: string;
  busy: boolean;
  onChange: (value: string) => void;
  onSubmit: () => void;
  onCancel: () => void;
}) => (
  <form
    className={styles.reasonForm}
    onSubmit={(event) => {
      event.preventDefault();
      onSubmit();
    }}
  >
    <Field className={styles.reasonLabel} error={error} label={`Причина: ${label}`}>
      <Textarea
        aria-label={`Причина: ${label}`}
        className={styles.reasonInput}
        disabled={busy}
        onChange={(event) => onChange(event.target.value)}
        rows={3}
        value={value}
      />
    </Field>
    <div className={styles.reasonActions}>
      <Button appearance="primary" className={styles.button} disabled={busy} type="submit">
        {submitLabel}
      </Button>
      <Button appearance="secondary" className={styles.button} disabled={busy} onClick={onCancel} type="button">
        Отмена
      </Button>
    </div>
  </form>
);

const RepairCard = ({
  repair,
  canEdit,
  busy,
  pendingAction,
  actionReason,
  actionReasonError,
  onActionReasonChange,
  onSubmitPendingAction,
  onCancelPendingAction,
  onReview,
  onApply,
}: {
  repair: AgentRepairProposal;
  canEdit: boolean;
  busy: boolean;
  pendingAction: PendingDoctorAction | null;
  actionReason: string;
  actionReasonError: string;
  onActionReasonChange: (value: string) => void;
  onSubmitPendingAction: () => void;
  onCancelPendingAction: () => void;
  onReview: (repair: AgentRepairProposal, decision: RepairReviewDecision) => void;
  onApply: (repair: AgentRepairProposal) => void;
}) => {
  const canReview = !['APPROVED', 'APPLIED', 'REJECTED', 'BLOCKED'].includes(repair.status);
  const canApply = repair.status !== 'APPLIED' && (!repair.requiresApproval || repair.status === 'APPROVED');
  const pendingForRepair =
    (pendingAction?.kind === 'repair-review' || pendingAction?.kind === 'repair-apply')
    && pendingAction.repair.id === repair.id;

  return (
    <article className={styles.repairCard}>
      <div className={styles.rowHeader}>
        <div>
          <h3 className={styles.repairTitle}>{repair.title}</h3>
          <p>{repair.description}</p>
        </div>
        <span className={repairBadgeClass(repair.status)}>{repairStatusLabel(repair.status)}</span>
      </div>
      <div className={styles.meta}>
        <span className={styles.badge}>{repairActionLabel(repair.actionType)}</span>
        <span className={severityBadgeClass(repair.riskLevel)}>{severityLabel(repair.riskLevel)}</span>
        {repair.requiresApproval && <span className={styles.badge}>Требует подтверждения</span>}
      </div>
      <div className={styles.splitGrid}>
        <section className={styles.sectionBox}>
          <h4 className={styles.sectionTitle}>Ожидаемый эффект</h4>
          <ul className={styles.list}>
            {repair.expectedEffects.map((item) => <li key={item}>{item}</li>)}
            {repair.expectedEffects.length === 0 && <li>нет</li>}
          </ul>
        </section>
        <section className={styles.sectionBox}>
          <h4 className={styles.sectionTitle}>Шаги проверки</h4>
          <ul className={styles.list}>
            {repair.verificationSteps.map((item) => <li key={item}>{item}</li>)}
            {repair.verificationSteps.length === 0 && <li>нет</li>}
          </ul>
        </section>
      </div>
      <div className={styles.actionBar}>
        <Button
          appearance="primary"
          className={styles.button}
          disabled={!canEdit || !canReview || busy}
          onClick={() => onReview(repair, 'APPROVE')}
          type="button"
        >
          <CheckCircle2 size={16} /> Одобрить
        </Button>
        <Button
          className={styles.button}
          disabled={!canEdit || !canReview || busy}
          onClick={() => onReview(repair, 'REJECT')}
          type="button"
          variant="danger"
        >
          <XCircle size={16} /> Отклонить
        </Button>
        <Button
          appearance="secondary"
          className={styles.button}
          disabled={!canEdit || !canApply || busy}
          onClick={() => onApply(repair)}
          type="button"
        >
          <Wrench size={16} /> Применить
        </Button>
      </div>
      {pendingForRepair && (
        <ReasonForm
          busy={busy}
          error={actionReasonError}
          label={pendingAction.label}
          onCancel={onCancelPendingAction}
          onChange={onActionReasonChange}
          onSubmit={onSubmitPendingAction}
          submitLabel={pendingAction.submitLabel}
          value={actionReason}
        />
      )}
      {repair.reviewedBy && (
        <p className={styles.auditText}>
          Проверяющий {repair.reviewedBy}: {repair.reviewReason || 'без причины'}
        </p>
      )}
    </article>
  );
};

export const AgentDoctorHealthPage: React.FC = () => {
  const queryClient = useQueryClient();
  const canEdit = useUserStore((state) => hasDoctorEditPermission(state.user?.roles, state.user?.permissions));
  const currentUser = useUserStore((state) => state.user);
  const auditActor = userAuditActor(currentUser);
  const [agentId, setAgentId] = useState('test-case-generator');
  const [runtimeMode, setRuntimeMode] = useState('agent-default');
  const [projectId, setProjectId] = useState('qa-agent-platform');
  const [includeRepairProposals, setIncludeRepairProposals] = useState(true);
  const [verificationResult, setVerificationResult] = useState<AgentDoctorVerificationResponse | null>(null);
  const [status, setStatus] = useState<DiagnosisStatus | ''>('');
  const [selectedScanId, setSelectedScanId] = useState('');
  const [selectedDiagnosisId, setSelectedDiagnosisId] = useState('');
  const [pendingAction, setPendingAction] = useState<PendingDoctorAction | null>(null);
  const [actionReason, setActionReason] = useState('');
  const [actionReasonError, setActionReasonError] = useState('');
  const [scanLocked, setScanLocked] = useState(false);
  const scanLockTimerRef = useRef<number | null>(null);

  useEffect(() => () => {
    if (scanLockTimerRef.current) {
      window.clearTimeout(scanLockTimerRef.current);
    }
  }, []);

  const diagnosticsQuery = useQuery({
    queryKey: [...QUERY_KEY, 'diagnostics'],
    queryFn: () => api.getAgentDoctorDiagnostics(),
  });

  const scansQuery = useQuery({
    queryKey: [...QUERY_KEY, 'scans', agentId, projectId],
    queryFn: () => api.listAgentDoctorScans({
      agentId: agentId.trim() || undefined,
      projectId: projectId.trim() || undefined,
      limit: 100,
    }),
  });

  const diagnosesQuery = useQuery({
    queryKey: [...QUERY_KEY, 'diagnoses', status],
    queryFn: () => api.listAgentDoctorDiagnoses({ status, limit: 120 }),
  });

  const scans = scansQuery.data ?? [];
  const diagnoses = diagnosesQuery.data ?? [];
  const selectedScan = useMemo(
    () => scans.find((scan) => scan.id === selectedScanId) || scans[0] || diagnosticsQuery.data?.lastScan || null,
    [diagnosticsQuery.data?.lastScan, scans, selectedScanId]
  );
  const selectedDiagnosisBase = useMemo(
    () => diagnoses.find((diagnosis) => diagnosis.id === selectedDiagnosisId) || diagnoses[0] || null,
    [diagnoses, selectedDiagnosisId]
  );

  const scanDetailQuery = useQuery({
    queryKey: [...QUERY_KEY, 'scan-detail', selectedScan?.id],
    enabled: Boolean(selectedScan?.id),
    queryFn: () => api.getAgentDoctorScan(selectedScan!.id),
  });

  const diagnosisDetailQuery = useQuery({
    queryKey: [...QUERY_KEY, 'diagnosis-detail', selectedDiagnosisBase?.id],
    enabled: Boolean(selectedDiagnosisBase?.id),
    queryFn: () => api.getAgentDoctorDiagnosis(selectedDiagnosisBase!.id),
  });

  const selectedDiagnosis = diagnosisDetailQuery.data ?? selectedDiagnosisBase;
  const selectedVerificationResult = verificationResult?.diagnosisId === selectedDiagnosis?.id
    ? verificationResult
    : selectedDiagnosis?.latestVerification ?? null;
  const scanInputError = agentId.trim() ? '' : 'Укажите агента';

  const invalidate = () => {
    void queryClient.invalidateQueries({ queryKey: QUERY_KEY });
  };

  const clearPendingAction = () => {
    setPendingAction(null);
    setActionReason('');
    setActionReasonError('');
  };

  const openPendingAction = (action: PendingDoctorAction) => {
    setPendingAction(action);
    setActionReason('');
    setActionReasonError('');
  };

  const releaseScanLockSoon = () => {
    if (scanLockTimerRef.current) {
      window.clearTimeout(scanLockTimerRef.current);
    }
    scanLockTimerRef.current = window.setTimeout(() => {
      setScanLocked(false);
      scanLockTimerRef.current = null;
    }, 800);
  };

  const runScanMutation = useMutation({
    mutationFn: () => api.runAgentDoctorScan({
      agentId: agentId.trim() || undefined,
      runtimeMode: runtimeMode.trim() || undefined,
      projectId: projectId.trim() || undefined,
      includeRepairProposals,
    }),
    onSuccess: (scan) => {
      setSelectedScanId(scan.id);
      toast.success('Скан здоровья завершен');
      invalidate();
    },
    onError: (error) => toast.error((error as Error).message || 'Не удалось выполнить скан здоровья'),
    onSettled: releaseScanLockSoon,
  });

  const reviewRepairMutation = useMutation({
    mutationFn: ({ repairId, decision, reason }: { repairId: string; decision: RepairReviewDecision; reason: string }) =>
      api.reviewAgentDoctorRepair(repairId, {
        reviewer: auditActor,
        decision,
        reason,
      }),
    onSuccess: (repair) => {
      setSelectedDiagnosisId(repair.diagnosisId);
      toast.success('Решение по ремонту сохранено');
      clearPendingAction();
      invalidate();
    },
    onError: (error) => toast.error((error as Error).message || 'Не удалось сохранить решение по ремонту'),
  });

  const applyRepairMutation = useMutation({
    mutationFn: ({ repairId, reason }: { repairId: string; reason: string }) =>
      api.applyAgentDoctorRepair(repairId, {
        reviewer: auditActor,
        reason,
      }),
    onSuccess: (repair) => {
      setSelectedDiagnosisId(repair.diagnosisId);
      toast.success('Применение ремонта записано');
      clearPendingAction();
      invalidate();
    },
    onError: (error) => toast.error((error as Error).message || 'Не удалось применить ремонт'),
  });

  const dismissDiagnosisMutation = useMutation({
    mutationFn: ({ diagnosisId, reason }: { diagnosisId: string; reason: string }) =>
      api.dismissAgentDoctorDiagnosis(diagnosisId, {
        reviewer: auditActor,
        reason,
      }),
    onSuccess: (diagnosis) => {
      setSelectedDiagnosisId(diagnosis.id);
      toast.success('Диагноз закрыт');
      clearPendingAction();
      invalidate();
    },
    onError: (error) => toast.error((error as Error).message || 'Не удалось закрыть диагноз'),
  });

  const verifyDiagnosisMutation = useMutation({
    mutationFn: ({ diagnosisId, reason }: { diagnosisId: string; reason: string }) =>
      api.verifyAgentDoctorDiagnosis(diagnosisId, {
        reviewer: auditActor,
        reason,
      }),
    onSuccess: (response) => {
      setVerificationResult(response);
      setSelectedDiagnosisId(response.diagnosisId);
      toast.success(`Проверка записана: ${statusLabel(response.status)}`);
      clearPendingAction();
      invalidate();
    },
    onError: (error) => toast.error((error as Error).message || 'Не удалось выполнить проверку'),
  });

  const busy = diagnosticsQuery.isFetching
    || scansQuery.isFetching
    || diagnosesQuery.isFetching
    || scanDetailQuery.isFetching
    || diagnosisDetailQuery.isFetching
    || scanLocked
    || runScanMutation.isPending
    || reviewRepairMutation.isPending
    || applyRepairMutation.isPending
    || dismissDiagnosisMutation.isPending
    || verifyDiagnosisMutation.isPending;

  const runScan = () => {
    if (!canEdit || busy || scanLocked || scanInputError) return;
    setScanLocked(true);
    runScanMutation.mutate();
  };

  const reviewRepair = (repair: AgentRepairProposal, decision: RepairReviewDecision) => {
    openPendingAction({
      kind: 'repair-review',
      repair,
      decision,
      label: decision === 'APPROVE' ? 'одобрения ремонта' : 'отклонения ремонта',
      submitLabel: decision === 'APPROVE' ? 'Одобрить ремонт' : 'Отклонить ремонт',
    });
  };
  const applyRepair = (repair: AgentRepairProposal) => {
    openPendingAction({
      kind: 'repair-apply',
      repair,
      label: 'применения ремонта',
      submitLabel: 'Применить ремонт',
    });
  };
  const dismissDiagnosis = () => {
    if (!selectedDiagnosis) return;
    openPendingAction({
      kind: 'diagnosis-dismiss',
      diagnosis: selectedDiagnosis,
      label: 'закрытия диагноза',
      submitLabel: 'Закрыть диагноз',
    });
  };
  const verifyDiagnosis = () => {
    if (!selectedDiagnosis) return;
    openPendingAction({
      kind: 'diagnosis-verify',
      diagnosis: selectedDiagnosis,
      label: 'проверки диагноза',
      submitLabel: 'Проверить диагноз',
    });
  };

  const updateActionReason = (value: string) => {
    setActionReason(value);
    if (actionReasonError) {
      setActionReasonError('');
    }
  };

  const submitPendingAction = () => {
    if (!pendingAction) return;
    const reason = actionReason.trim();
    if (!reason) {
      setActionReasonError('Укажите причину');
      return;
    }
    switch (pendingAction.kind) {
      case 'repair-review':
        reviewRepairMutation.mutate({
          repairId: pendingAction.repair.id,
          decision: pendingAction.decision,
          reason,
        });
        break;
      case 'repair-apply':
        applyRepairMutation.mutate({
          repairId: pendingAction.repair.id,
          reason,
        });
        break;
      case 'diagnosis-dismiss':
        dismissDiagnosisMutation.mutate({
          diagnosisId: pendingAction.diagnosis.id,
          reason,
        });
        break;
      case 'diagnosis-verify':
        verifyDiagnosisMutation.mutate({
          diagnosisId: pendingAction.diagnosis.id,
          reason,
        });
        break;
      default:
        break;
    }
  };

  const scanSignals = scanDetailQuery.data?.signals ?? [];
  const scanDiagnoses = scanDetailQuery.data?.diagnoses ?? [];
  const primaryLoading = diagnosticsQuery.isPending || scansQuery.isPending || diagnosesQuery.isPending;
  const primaryError = diagnosticsQuery.error ?? scansQuery.error ?? diagnosesQuery.error;
  const primaryErrorMessage = primaryError instanceof Error && primaryError.message
    ? primaryError.message
    : 'Проверьте соединение и повторите загрузку.';
  const pageHeader = (
    <PageHeader
      className={`${styles.header} ${sectionStyles.header}`}
      title="Здоровье агентов"
      subtitle="Сканы здоровья агентов, диагнозы с доказательствами и ремонтные предложения через подтверждение."
      sticky={false}
      actions={(
        <Button appearance="secondary" className={styles.button} onClick={invalidate} disabled={busy} type="button">
          <RefreshCw size={16} aria-hidden="true" /> Обновить
        </Button>
      )}
    />
  );

  if (primaryLoading) {
    return (
      <div className={`${styles.page} ${sectionStyles.page}`}>
        {pageHeader}
        <PageState
          className={styles.pageState}
          kind="loading"
          title="Загружаем состояние агентов"
          description="Получаем последние сканы, диагнозы и ремонтные предложения."
        />
      </div>
    );
  }

  return (
    <div className={`${styles.page} ${sectionStyles.page}`}>
      {pageHeader}

      {primaryError && (
        <PageState
          className={styles.pageErrorState}
          kind="error"
          variant="compact"
          title="Не удалось загрузить часть данных о здоровье агентов"
          description={primaryErrorMessage}
          onRetry={invalidate}
          retrying={busy}
        />
      )}

      <HealthStats diagnostics={diagnosticsQuery.data} scans={scans} diagnoses={diagnoses} />

      <section className={styles.workflowBar}>
        <Field className={styles.field} error={scanInputError} label="Агент">
          <Input value={agentId} onChange={(event) => setAgentId(event.target.value)} placeholder="id агента" />
        </Field>
        <Field className={styles.field} label="Режим выполнения">
          <Input value={runtimeMode} onChange={(event) => setRuntimeMode(event.target.value)} placeholder="agent-default" />
        </Field>
        <Field className={styles.field} label="Проект">
          <Input value={projectId} onChange={(event) => setProjectId(event.target.value)} placeholder="id проекта" />
        </Field>
        <Checkbox
          className={styles.checkboxField}
          checked={includeRepairProposals}
          onChange={(event) => setIncludeRepairProposals(event.currentTarget.checked)}
        >
          Предлагать ремонт
        </Checkbox>
        <Button
          appearance="primary"
          className={styles.button}
          disabled={!canEdit || busy || Boolean(scanInputError)}
          onClick={runScan}
          type="button"
        >
          <PlayCircle size={16} aria-hidden="true" /> Запустить скан
        </Button>
      </section>

      <div className={styles.layout}>
        <section className={styles.panel}>
          <div className={styles.panelHeader}>
            <h2 className={styles.panelTitle}>Сканы</h2>
            <span className={styles.badge}>{scans.length}</span>
          </div>
          <div className={styles.itemList}>
            {scans.length === 0 ? (
              <div className={styles.empty}>Нет сканов здоровья</div>
            ) : scans.map((scan) => (
              <Button
                appearance="subtle"
                key={scan.id}
                aria-label={`Открыть скан ${scan.agentId}`}
                aria-pressed={selectedScan?.id === scan.id}
                className={`${styles.itemRow} ${selectedScan?.id === scan.id ? styles.itemRowActive : ''}`}
                onClick={() => setSelectedScanId(scan.id)}
                type="button"
              >
                <span>
                  <span className={styles.itemTitle}>{scan.agentId}</span>
                  <span className={styles.meta}>
                    <span className={styles.badge}>{scan.runtimeMode || 'без режима'}</span>
                    <span className={styles.badge}>{scan.projectId || 'глобально'}</span>
                    <span className={styles.badge}>{compactDate(scan.createdAt)}</span>
                  </span>
                </span>
                <span className={styles.scorePill}>{pct(scan.score.overall)}</span>
              </Button>
            ))}
          </div>
          <div className={styles.inlineDetail}>
            <h3 className={styles.sectionTitle}><Activity size={16} /> Выбранный скан</h3>
            <ScoreGrid scan={selectedScan} />
            {selectedScan?.score.reasons?.length > 0 && (
              <ul className={styles.list}>
                {selectedScan.score.reasons.map((reason) => <li key={reason}>{reason}</li>)}
              </ul>
            )}
            <SignalList signals={scanSignals} />
          </div>
        </section>

        <section className={styles.panel}>
          <div className={styles.panelHeader}>
            <h2 className={styles.panelTitle}>Диагнозы</h2>
            <Select
              className={styles.select}
              value={status}
              onChange={(event) => setStatus(event.target.value as DiagnosisStatus | '')}
              aria-label="Статус диагноза"
              options={statusOptions}
            />
          </div>
          <div className={styles.itemList}>
            {diagnoses.length === 0 ? (
              <div className={styles.empty}>Нет диагнозов</div>
            ) : diagnoses.map((diagnosis) => (
              <Button
                appearance="subtle"
                key={diagnosis.id}
                aria-label={`Открыть диагноз ${diagnosis.title}`}
                aria-pressed={selectedDiagnosis?.id === diagnosis.id}
                className={`${styles.itemRow} ${selectedDiagnosis?.id === diagnosis.id ? styles.itemRowActive : ''}`}
                onClick={() => setSelectedDiagnosisId(diagnosis.id)}
                type="button"
              >
                <span>
                  <span className={styles.itemTitle}>{diagnosis.title}</span>
                  <span className={styles.meta}>
                    <span className={diagnosisBadgeClass(diagnosis.status)}>{statusLabel(diagnosis.status)}</span>
                    <span className={severityBadgeClass(diagnosis.severity)}>{severityLabel(diagnosis.severity)}</span>
                    <span className={styles.badge}>{categoryLabel(diagnosis.category)}</span>
                  </span>
                </span>
                <span className={styles.scorePill}>{pct(diagnosis.confidence)}</span>
              </Button>
            ))}
          </div>
          {scanDiagnoses.length > 0 && (
            <div className={styles.inlineDetail}>
              <h3 className={styles.sectionTitle}>Диагнозы выбранного скана</h3>
              <div className={styles.meta}>
                {scanDiagnoses.slice(0, 6).map((diagnosis) => (
                  <Button
                    appearance="subtle"
                    className={styles.badgeButton}
                    key={diagnosis.id}
                    onClick={() => setSelectedDiagnosisId(diagnosis.id)}
                    type="button"
                  >
                    {diagnosis.title}
                  </Button>
                ))}
              </div>
            </div>
          )}
        </section>

        <section className={styles.panel}>
          <div className={styles.panelHeader}>
            <h2 className={styles.panelTitle}>Детали диагноза</h2>
            <span className={diagnosisBadgeClass(selectedDiagnosis?.status)}>{statusLabel(selectedDiagnosis?.status)}</span>
          </div>
          {!selectedDiagnosis ? (
            <div className={styles.empty}>Нет выбранного диагноза</div>
          ) : (
            <div className={styles.detail}>
              <div className={styles.detailHeader}>
                <div>
                  <h2 className={styles.detailTitle}>{selectedDiagnosis.title}</h2>
                  <p className={styles.detailSummary}>{selectedDiagnosis.explanation}</p>
                  <div className={styles.meta}>
                    <span className={severityBadgeClass(selectedDiagnosis.severity)}>{severityLabel(selectedDiagnosis.severity)}</span>
                    <span className={styles.badge}>{categoryLabel(selectedDiagnosis.category)}</span>
                    <span className={styles.badge}>Уверенность {pct(selectedDiagnosis.confidence)}</span>
                  </div>
                </div>
                <span className={styles.scorePill}>{compactDate(selectedDiagnosis.updatedAt || selectedDiagnosis.createdAt)}</span>
              </div>

              <div className={styles.actionBar}>
                <Button
                  appearance="secondary"
                  className={styles.button}
                  disabled={!canEdit || ['DISMISSED', 'RESOLVED'].includes(selectedDiagnosis.status) || busy}
                  onClick={dismissDiagnosis}
                  type="button"
                >
                  <XCircle size={16} /> Закрыть
                </Button>
                <Button
                  appearance="primary"
                  className={styles.button}
                  disabled={!canEdit || busy}
                  onClick={verifyDiagnosis}
                  type="button"
                >
                  <ShieldCheck size={16} /> Проверить
                </Button>
              </div>

              {(pendingAction?.kind === 'diagnosis-dismiss' || pendingAction?.kind === 'diagnosis-verify')
                && pendingAction.diagnosis.id === selectedDiagnosis.id && (
                  <ReasonForm
                    busy={busy}
                    error={actionReasonError}
                    label={pendingAction.label}
                    onCancel={clearPendingAction}
                    onChange={updateActionReason}
                    onSubmit={submitPendingAction}
                    submitLabel={pendingAction.submitLabel}
                    value={actionReason}
                  />
                )}

              <VerificationResultPanel result={selectedVerificationResult} />

              <div className={styles.kvGrid}>
                <span className={styles.kvItem}>
                  <strong>Диагноз</strong>
                  <code>{selectedDiagnosis.id}</code>
                </span>
                <span className={styles.kvItem}>
                  <strong>Скан</strong>
                  <code>{selectedDiagnosis.scanId}</code>
                </span>
                <span className={styles.kvItem}>
                  <strong>Ремонты</strong>
                  <code>{selectedDiagnosis.repairProposals.length}</code>
                </span>
              </div>

              <div className={styles.splitGrid}>
                <section className={styles.sectionBox}>
                  <h3 className={styles.sectionTitle}><AlertTriangle size={16} /> Возможные причины</h3>
                  <ul className={styles.list}>
                    {selectedDiagnosis.probableCauses.map((cause) => <li key={cause}>{cause}</li>)}
                    {selectedDiagnosis.probableCauses.length === 0 && <li>нет</li>}
                  </ul>
                </section>
                <JsonBlock title="Симптомы" value={selectedDiagnosis.symptoms} />
              </div>

              <JsonBlock title="Доказательства" value={selectedDiagnosis.evidence} />

              <section className={styles.repairs}>
                <h3 className={styles.sectionTitle}><Wrench size={16} /> Предложения ремонта</h3>
                {selectedDiagnosis.repairProposals.length === 0 ? (
                  <div className={styles.empty}>Нет предложений ремонта</div>
                ) : selectedDiagnosis.repairProposals.map((repair) => (
                  <RepairCard
                    key={repair.id}
                    repair={repair}
                    canEdit={canEdit}
                    busy={busy}
                    pendingAction={pendingAction}
                    actionReason={actionReason}
                    actionReasonError={actionReasonError}
                    onActionReasonChange={updateActionReason}
                    onCancelPendingAction={clearPendingAction}
                    onSubmitPendingAction={submitPendingAction}
                    onReview={reviewRepair}
                    onApply={applyRepair}
                  />
                ))}
              </section>
            </div>
          )}
        </section>
      </div>
    </div>
  );
};

export default AgentDoctorHealthPage;
