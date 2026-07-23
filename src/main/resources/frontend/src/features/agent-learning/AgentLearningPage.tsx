import React, { useEffect, useMemo, useRef, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import { Button, Field, Input, Select, Textarea } from '@fluentui/react-components';
import {
  CheckCircle2,
  GitCompare,
  HelpCircle,
  PlayCircle,
  RefreshCw,
  RotateCcw,
  ShieldAlert,
  Undo2,
  XCircle,
} from 'lucide-react';
import { api } from '../../api';
import { AppPageHeader } from '../../components/fluent';
import { useRouter } from '../../hooks/useRouter';
import { useUserStore, userAuditActor } from '../../state/useUserStore';
import type {
  AgentLearningCandidate,
  AgentLearningCandidateDetails,
  AgentLearningCandidateQuery,
  AgentLearningDiagnostics,
  AgentLearningDiagnosticsAlert,
  AgentLearningEvaluationRun,
  LearningCandidateType,
  LearningCandidateStatus,
  LearningGateVerdict,
  LearningPromotionMode,
} from './agentLearningApiTypes';
import styles from './AgentLearningPage.module.css';
import sectionStyles from '../agents/AgentSectionPage.module.css';

const QUERY_KEY = ['agent-learning'];

const statusOptions: Array<{ value: LearningCandidateStatus | ''; label: string }> = [
  { value: '', label: 'Все статусы' },
  { value: 'DRAFT', label: 'Черновик' },
  { value: 'PENDING_EVALUATION', label: 'Ожидает оценки' },
  { value: 'EVALUATING', label: 'Оценивается' },
  { value: 'EVALUATED', label: 'Оценен' },
  { value: 'CANARY', label: 'Канарейка' },
  { value: 'PROMOTED', label: 'Продвинут' },
  { value: 'REJECTED', label: 'Отклонен' },
  { value: 'BLOCKED', label: 'Заблокирован' },
  { value: 'ROLLED_BACK', label: 'Откатан' },
];

const candidateTypeOptions: Array<{ value: LearningCandidateType | ''; label: string }> = [
  { value: '', label: 'Все типы' },
  { value: 'MEMORY_ENTRY', label: 'Запись памяти' },
  { value: 'SKILL_PATCH', label: 'Патч навыка' },
  { value: 'PROMPT_PATCH', label: 'Патч промпта' },
  { value: 'TEST_MATRIX_UPDATE', label: 'Матрица тестов' },
  { value: 'MODE_POLICY_TUNING', label: 'Политика режима' },
];

const gateOptions: Array<{ value: LearningGateVerdict | ''; label: string }> = [
  { value: '', label: 'Все вердикты проверки' },
  { value: 'PASSED', label: 'Пройден' },
  { value: 'FAILED', label: 'Провален' },
  { value: 'NEEDS_REVIEW', label: 'Нужна проверка' },
  { value: 'BLOCKED', label: 'Заблокирован' },
];

const statusLabels: Record<LearningCandidateStatus, string> = {
  DRAFT: 'Черновик',
  PENDING_EVALUATION: 'Ожидает оценки',
  EVALUATING: 'Оценивается',
  EVALUATED: 'Оценен',
  CANARY: 'Канарейка',
  PROMOTED: 'Продвинут',
  REJECTED: 'Отклонен',
  ROLLED_BACK: 'Откатан',
  BLOCKED: 'Заблокирован',
};

const candidateTypeLabels: Record<LearningCandidateType, string> = {
  MEMORY_ENTRY: 'Запись памяти',
  SKILL_PATCH: 'Патч навыка',
  PROMPT_PATCH: 'Патч промпта',
  TEST_MATRIX_UPDATE: 'Матрица тестов',
  MODE_POLICY_TUNING: 'Политика режима',
};

const gateLabels: Record<LearningGateVerdict, string> = {
  PASSED: 'Пройден',
  FAILED: 'Провален',
  NEEDS_REVIEW: 'Нужна проверка',
  BLOCKED: 'Заблокирован',
};

const warningLabels: Record<string, string> = {
  missing_runtime_mode: 'Не указан режим выполнения. Проверьте область применения перед продвижением.',
  missing_runtime_mode_fingerprint: 'Нет отпечатка режима. Нужна проверка, что кандидат относится к правильной версии режима.',
  scope_expansion_requires_review: 'Есть расширение области действия. Перед продвижением требуется ручная проверка.',
};

const eventTypeLabels: Record<string, string> = {
  evaluation_completed: 'Оценка завершена',
  canary_started: 'Канарейка запущена',
  promoted: 'Кандидат продвинут',
  rollback_completed: 'Откат выполнен',
  candidate_rejected: 'Кандидат отклонен',
  candidate_rolled_back: 'Кандидат откатан',
};

const rolloutStageLabels: Record<string, string> = {
  DISABLED: 'Выключено',
  SHADOW_REVIEW: 'Теневая проверка',
  MANUAL_PROMOTION: 'Ручное продвижение',
  CANARY: 'Канарейка',
  AUTO_PROMOTION: 'Автопродвижение',
};

const severityLabels: Record<string, string> = {
  info: 'Инфо',
  warning: 'Внимание',
  critical: 'Критично',
};

const diagnosticAlertLabels: Record<string, string> = {
  auto_promotion_enabled: 'Автопродвижение включено. Для промышленного развертывания нужен отдельный ручной допуск.',
  blocked_candidates_present: 'Есть заблокированные кандидаты или вердикты проверки. Нужен разбор перед расширением развертывания.',
  rollback_events_present: 'Зафиксированы откаты. Проверьте заметки об инцидентах и регрессионное покрытие.',
  promotion_without_evaluation_signal: 'Есть продвинутые кандидаты без распределения вердиктов оценки.',
};

const noValue = 'нет данных';

type PendingLearningAction = {
  mode: LearningPromotionMode | 'ROLLBACK' | 'REJECT';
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

const scorePct = (value?: number | null) => `${Math.round((value ?? 0) * 100)}%`;
const deltaPts = (value?: number | null) => {
  const pts = Math.round((value ?? 0) * 1000) / 10;
  return `${pts >= 0 ? '+' : ''}${pts} п.п.`;
};

const statusLabel = (status?: LearningCandidateStatus | null) => (status ? statusLabels[status] ?? status : noValue);
const candidateTypeLabel = (type?: LearningCandidateType | null) => (type ? candidateTypeLabels[type] ?? type : noValue);
const gateLabel = (verdict?: LearningGateVerdict | null) => (verdict ? gateLabels[verdict] ?? verdict : 'Нет проверки');
const warningLabel = (warning: string) => warningLabels[warning] ?? warning;
const rolloutStageLabel = (stage?: string | null) => (stage ? rolloutStageLabels[stage] ?? stage : noValue);
const eventTypeLabel = (eventType: string) => eventTypeLabels[eventType] ?? eventTypeLabels[eventType.toLowerCase()] ?? eventType;
const severityLabel = (severity?: string | null) => (severity ? severityLabels[severity.toLowerCase()] ?? severity : noValue);
const diagnosticAlertLabel = (alert: AgentLearningDiagnosticsAlert) =>
  diagnosticAlertLabels[alert.code] ?? alert.message ?? alert.code;
const booleanLabel = (value?: boolean | null) => (value ? 'включено' : 'выключено');
const runStatusLabel = (status?: string | null) => {
  if (!status) return noValue;
  const labels: Record<string, string> = {
    PASSED: 'Пройден',
    FAILED: 'Провален',
    RUNNING: 'Выполняется',
    COMPLETED: 'Завершен',
    BLOCKED: 'Заблокирован',
  };
  return labels[status] ?? status;
};

const isEmptyRecord = (value?: Record<string, unknown> | null) => !value || Object.keys(value).length === 0;
const isObjectRecord = (value: unknown): value is Record<string, unknown> => (
  typeof value === 'object' && value !== null && !Array.isArray(value)
);
const asDiagnostics = (value: unknown): Partial<AgentLearningDiagnostics> | null => (
  isObjectRecord(value) ? value as Partial<AgentLearningDiagnostics> : null
);
const recordEntries = (value: unknown) => {
  if (!isObjectRecord(value)) return [];
  return Object.entries(value)
    .filter((entry): entry is [string, number] => typeof entry[1] === 'number' && Number.isFinite(entry[1]))
    .sort(([left], [right]) => left.localeCompare(right));
};
const stringList = (value: unknown) => Array.isArray(value)
  ? value.filter((item): item is string => typeof item === 'string' && item.trim().length > 0)
  : [];
const diagnosticsAlerts = (value: unknown): AgentLearningDiagnosticsAlert[] => Array.isArray(value)
  ? value.filter((item): item is AgentLearningDiagnosticsAlert => (
    isObjectRecord(item)
    && typeof item.code === 'string'
    && typeof item.severity === 'string'
    && typeof item.message === 'string'
  ))
  : [];
const prettyJson = (value?: Record<string, unknown> | null) => {
  if (isEmptyRecord(value)) return 'Нет данных для отображения';
  return JSON.stringify(value, null, 2);
};

const hasLearningEditPermission = (roles?: string[], permissions?: string[]) => {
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

const statusBadgeClass = (candidate?: AgentLearningCandidate | null, evaluation?: AgentLearningEvaluationRun | null) => {
  if (!candidate) return styles.badge;
  if (candidate.status === 'PROMOTED' || candidate.status === 'CANARY') return `${styles.badge} ${styles.badgeGreen}`;
  if (candidate.status === 'BLOCKED' || candidate.gateVerdict === 'BLOCKED' || candidate.gateVerdict === 'FAILED') return `${styles.badge} ${styles.badgeRed}`;
  if (candidate.gateVerdict === 'PASSED' || evaluation?.gateVerdict === 'PASSED') return `${styles.badge} ${styles.badgeGreen}`;
  if (candidate.status === 'EVALUATING' || candidate.gateVerdict === 'NEEDS_REVIEW') return `${styles.badge} ${styles.badgeAmber}`;
  return styles.badge;
};

const gateBadgeClass = (verdict?: LearningGateVerdict | null) => {
  if (verdict === 'PASSED') return `${styles.badge} ${styles.badgeGreen}`;
  if (verdict === 'FAILED' || verdict === 'BLOCKED') return `${styles.badge} ${styles.badgeRed}`;
  if (verdict === 'NEEDS_REVIEW') return `${styles.badge} ${styles.badgeAmber}`;
  return styles.badge;
};

const severityBadgeClass = (severity?: string | null) => {
  const normalized = (severity ?? '').toLowerCase();
  if (normalized === 'critical') return `${styles.badge} ${styles.badgeRed}`;
  if (normalized === 'warning') return `${styles.badge} ${styles.badgeAmber}`;
  return styles.badge;
};

const statusCountLabel = (status: string) => statusLabels[status as LearningCandidateStatus] ?? status;
const candidateTypeCountLabel = (type: string) => candidateTypeLabels[type as LearningCandidateType] ?? type;
const gateCountLabel = (verdict: string) => gateLabels[verdict as LearningGateVerdict] ?? verdict;

const canPromote = (candidate: AgentLearningCandidate | null) => {
  if (!candidate) return false;
  if (candidate.status !== 'EVALUATED' && candidate.status !== 'CANARY') return false;
  return candidate.gateVerdict !== 'FAILED' && candidate.gateVerdict !== 'BLOCKED';
};

const canEvaluate = (candidate: AgentLearningCandidate | null) => {
  if (!candidate) return false;
  return !['PROMOTED', 'ROLLED_BACK', 'BLOCKED'].includes(candidate.status);
};

const canRollback = (candidate: AgentLearningCandidate | null) => (
  candidate?.status === 'PROMOTED' || candidate?.status === 'CANARY'
);

const canReject = (candidate: AgentLearningCandidate | null) => {
  if (!candidate) return false;
  return !['PROMOTED', 'CANARY', 'ROLLED_BACK', 'REJECTED'].includes(candidate.status);
};

const evaluateUnavailableReason = (candidate: AgentLearningCandidate | null, canEdit: boolean) => {
  if (!canEdit) return 'Оценка недоступна: у текущего пользователя нет права изменять кандидатов обучения.';
  if (!candidate) return 'Оценка недоступна: сначала выберите кандидата.';
  if (['PROMOTED', 'ROLLED_BACK', 'BLOCKED'].includes(candidate.status)) {
    return 'Оценка недоступна: финальные или заблокированные кандидаты не оцениваются повторно.';
  }
  return null;
};

const promotionUnavailableReason = (candidate: AgentLearningCandidate | null, canEdit: boolean) => {
  if (!canEdit) return 'Продвижение недоступно: у текущего пользователя нет права изменять кандидатов обучения.';
  if (!candidate) return 'Продвижение недоступно: сначала выберите кандидата.';
  if (candidate.status !== 'EVALUATED' && candidate.status !== 'CANARY') {
    return 'Продвижение недоступно: перед продвижением кандидат должен пройти оценку.';
  }
  if (candidate.gateVerdict === 'FAILED' || candidate.gateVerdict === 'BLOCKED') {
    return `Продвижение недоступно: вердикт проверки "${gateLabel(candidate.gateVerdict)}" блокирует продвижение.`;
  }
  return null;
};

const rollbackUnavailableReason = (candidate: AgentLearningCandidate | null, canEdit: boolean) => {
  if (!canEdit) return 'Откат недоступен: у текущего пользователя нет права изменять кандидатов обучения.';
  if (!candidate) return 'Откат недоступен: сначала выберите кандидата.';
  if (candidate.status !== 'PROMOTED' && candidate.status !== 'CANARY') {
    return 'Откат недоступен: откатывать можно только продвинутых кандидатов или канарейку.';
  }
  return null;
};

const rejectUnavailableReason = (candidate: AgentLearningCandidate | null, canEdit: boolean) => {
  if (!canEdit) return 'Отклонение недоступно: у текущего пользователя нет права изменять кандидатов обучения.';
  if (!candidate) return 'Отклонение недоступно: сначала выберите кандидата.';
  if (['PROMOTED', 'CANARY', 'ROLLED_BACK'].includes(candidate.status)) {
    return 'Отклонение недоступно: продвинутые, канареечные и уже откатанные кандидаты закрываются через откат или аудит.';
  }
  if (candidate.status === 'REJECTED') {
    return 'Отклонение недоступно: кандидат уже отклонен.';
  }
  return null;
};

const CandidateStats = ({ candidates }: { candidates: AgentLearningCandidate[] }) => {
  const counts = candidates.reduce<Record<string, number>>((acc, item) => {
    acc[item.status] = (acc[item.status] ?? 0) + 1;
    acc[item.gateVerdict ?? 'NO_GATE'] = (acc[item.gateVerdict ?? 'NO_GATE'] ?? 0) + 1;
    return acc;
  }, {});
  return (
    <section className={styles.stats}>
      <div className={styles.stat}>
        <p className={styles.statLabel}>Черновики</p>
        <p className={styles.statValue}>{counts.DRAFT ?? 0}</p>
      </div>
      <div className={styles.stat}>
        <p className={styles.statLabel}>Оценены</p>
        <p className={styles.statValue}>{counts.EVALUATED ?? 0}</p>
      </div>
      <div className={styles.stat}>
        <p className={styles.statLabel}>Проверка пройдена</p>
        <p className={styles.statValue}>{counts.PASSED ?? 0}</p>
      </div>
      <div className={styles.stat}>
        <p className={styles.statLabel}>Продвинуты</p>
        <p className={styles.statValue}>{counts.PROMOTED ?? 0}</p>
      </div>
      <div className={styles.stat}>
        <p className={styles.statLabel}>Заблокированы</p>
        <p className={styles.statValue}>{counts.BLOCKED ?? 0}</p>
      </div>
    </section>
  );
};

const DiagnosticsCounterList = ({
  title,
  entries,
  label,
}: {
  title: string;
  entries: Array<[string, number]>;
  label: (key: string) => string;
}) => (
  <section className={styles.opsList}>
    <h3>{title}</h3>
    {entries.length > 0 ? (
      <ul>
        {entries.map(([key, count]) => (
          <li key={key}>
            <span>{label(key)}</span>
            <strong>{count}</strong>
          </li>
        ))}
      </ul>
    ) : (
      <p>Данных пока нет</p>
    )}
  </section>
);

const AgentLearningDiagnosticsPanel = ({
  data,
  isLoading,
  isError,
}: {
  data?: AgentLearningDiagnostics | null;
  isLoading: boolean;
  isError: boolean;
}) => {
  const diagnostics = asDiagnostics(data);
  if (isLoading && !diagnostics) {
    return <section className={styles.opsPanel}>Загружаем контур эксплуатации...</section>;
  }
  if (isError) {
    return (
      <section className={styles.opsPanel} aria-label="Контур эксплуатации">
        <div className={styles.opsHeader}>
          <div>
            <p className={styles.opsEyebrow}>Эксплуатация</p>
            <h2 className={styles.panelTitle}>Контур эксплуатации</h2>
          </div>
          <span className={`${styles.badge} ${styles.badgeRed}`}>Диагностика недоступна</span>
        </div>
      </section>
    );
  }
  if (!diagnostics) {
    return (
      <section className={styles.opsPanel} aria-label="Контур эксплуатации">
        <div className={styles.opsHeader}>
          <div>
            <p className={styles.opsEyebrow}>Эксплуатация</p>
            <h2 className={styles.panelTitle}>Контур эксплуатации</h2>
          </div>
          <span className={styles.badge}>Нет данных</span>
        </div>
      </section>
    );
  }

  const killSwitches = stringList(diagnostics.killSwitches);
  const alerts = diagnosticsAlerts(diagnostics.alerts);

  return (
    <section className={styles.opsPanel} aria-label="Контур эксплуатации">
      <div className={styles.opsHeader}>
        <div>
          <p className={styles.opsEyebrow}>Эксплуатация</p>
          <h2 className={styles.panelTitle}>Контур эксплуатации</h2>
        </div>
        <span
          className={diagnostics.rolloutStage === 'AUTO_PROMOTION'
            ? `${styles.badge} ${styles.badgeAmber}`
            : styles.badge}
          title="Текущий этап развертывания для контура обучения агента"
        >
          {rolloutStageLabel(diagnostics.rolloutStage)}
        </span>
      </div>

      <div className={styles.opsGrid}>
        <span title="Главный выключатель agent learning loop">
          <small>Контур обучения</small>
          <strong>{booleanLabel(diagnostics.enabled)}</strong>
        </span>
        <span title="Разрешена ли запись новых кандидатов в очередь проверки">
          <small>Кандидаты</small>
          <strong>{booleanLabel(diagnostics.candidatesEnabled)}</strong>
        </span>
        <span title="Обязательна ли повторная оценка перед продвижением">
          <small>Оценка перед продвижением</small>
          <strong>{booleanLabel(diagnostics.evaluationRequiredForPromotion)}</strong>
        </span>
        <span title="Канареечное применение кандидатов">
          <small>Канарейка</small>
          <strong>{booleanLabel(diagnostics.canaryEnabled)}</strong>
        </span>
        <span title="Автопродвижение должно оставаться выключенным без отдельного допуска">
          <small>Автопродвижение</small>
          <strong>{booleanLabel(diagnostics.autoPromotionEnabled)}</strong>
        </span>
      </div>

      <div className={styles.opsGrid}>
        <span title="Сколько траекторий может взять оценочный стенд">
          <small>Максимум траекторий</small>
          <strong>{diagnostics.maxEvaluationTrajectories ?? noValue}</strong>
        </span>
        <span title="Минимум доказательных траекторий для проверки">
          <small>Минимум доказательств</small>
          <strong>{diagnostics.minimumEvidenceTrajectories ?? noValue}</strong>
        </span>
        <span title="Минимальная дельта качества для успешной проверки">
          <small>Минимальная дельта</small>
          <strong>{diagnostics.minimumScoreDelta ?? noValue}</strong>
        </span>
        <span title="Когда сервер сформировал snapshot диагностики">
          <small>Обновлено</small>
          <strong>{compactDate(diagnostics.generatedAt)}</strong>
        </span>
      </div>

      <div className={styles.opsColumns}>
        <DiagnosticsCounterList
          title="Кандидаты по статусам"
          entries={recordEntries(diagnostics.candidatesByStatus)}
          label={statusCountLabel}
        />
        <DiagnosticsCounterList
          title="Типы изменений"
          entries={recordEntries(diagnostics.candidatesByType)}
          label={candidateTypeCountLabel}
        />
        <DiagnosticsCounterList
          title="Вердикты проверки"
          entries={recordEntries(diagnostics.gateVerdicts)}
          label={gateCountLabel}
        />
        <DiagnosticsCounterList
          title="События аудита"
          entries={recordEntries(diagnostics.eventsByType)}
          label={eventTypeLabel}
        />
      </div>

      <div className={styles.opsFooter}>
        <section className={styles.opsList} title="Активные выключатели, которые ограничивают развертывание">
          <h3>Защитные выключатели</h3>
          {killSwitches.length > 0 ? (
            <ul>
              {killSwitches.map((item) => (
                <li key={item}>
                  <code>{item}</code>
                </li>
              ))}
            </ul>
          ) : (
            <p>Ограничивающих выключателей нет</p>
          )}
        </section>
        <section className={styles.opsList} title="Алерты, которые требуют внимания оператора">
          <h3>Алерты</h3>
          {alerts.length > 0 ? (
            <ul>
              {alerts.map((alert) => (
                <li key={`${alert.code}-${alert.severity}`}>
                  <span>{diagnosticAlertLabel(alert)}</span>
                  <span className={severityBadgeClass(alert.severity)}>{severityLabel(alert.severity)}</span>
                </li>
              ))}
            </ul>
          ) : (
            <p>Критичных сигналов нет</p>
          )}
        </section>
      </div>
    </section>
  );
};

const EvaluationPanel = ({ evaluations }: { evaluations: AgentLearningEvaluationRun[] }) => {
  const latest = evaluations[0] ?? null;
  if (!latest) {
    return <div className={styles.empty}>Оценок пока нет</div>;
  }
  return (
    <div className={styles.sectionBox}>
      <div className={styles.meta}>
        <span className={gateBadgeClass(latest.gateVerdict)}>{gateLabel(latest.gateVerdict)}</span>
        <span className={styles.badge}>{runStatusLabel(latest.status)}</span>
        <span className={styles.badge}>{compactDate(latest.finishedAt || latest.createdAt)}</span>
      </div>
      <div className={styles.scoreGrid}>
        <div className={styles.scoreBox}>
          <span>Базовая версия</span>
          <strong>{scorePct(latest.scoreBefore)}</strong>
        </div>
        <div className={styles.scoreBox}>
          <span>Кандидат</span>
          <strong>{scorePct(latest.scoreAfter)}</strong>
        </div>
        <div className={styles.scoreBox}>
          <span>Дельта</span>
          <strong>{deltaPts(latest.scoreDelta)}</strong>
        </div>
      </div>
      <div className={styles.kvGrid}>
        <span className={styles.kvItem}>
          <strong>Набор траекторий</strong>
          <code>{latest.trajectorySetId}</code>
        </span>
        <span className={styles.kvItem}>
          <strong>Базовая ссылка</strong>
          <code>{latest.baselineVersionRef || noValue}</code>
        </span>
        <span className={styles.kvItem}>
          <strong>Ссылка кандидата</strong>
          <code>{latest.candidateVersionRef || noValue}</code>
        </span>
      </div>
      {latest.hardFailures.length > 0 && (
        <section className={styles.section}>
          <h3 className={styles.sectionTitle}><ShieldAlert size={16} /> Жесткие блокеры</h3>
          <ul className={styles.list}>
            {latest.hardFailures.map((item) => <li key={item}>{item}</li>)}
          </ul>
        </section>
      )}
      {latest.softFindings.length > 0 && (
        <section className={styles.section}>
          <h3 className={styles.sectionTitle}>Наблюдения</h3>
          <ul className={styles.list}>
            {latest.softFindings.map((item) => <li key={item}>{item}</li>)}
          </ul>
        </section>
      )}
    </div>
  );
};

const CandidateDetailsPanel = ({
  details,
  isLoading,
  isError,
}: {
  details?: AgentLearningCandidateDetails | null;
  isLoading: boolean;
  isError: boolean;
}) => {
  if (isLoading) {
    return <div className={styles.empty}>Загружаем безопасный предпросмотр...</div>;
  }
  if (isError) {
    return <div className={styles.empty}>Не удалось загрузить безопасный предпросмотр кандидата</div>;
  }
  if (!details) {
    return <div className={styles.empty}>Безопасный предпросмотр пока недоступен</div>;
  }

  return (
    <div className={styles.previewGrid}>
      <section className={styles.previewBox}>
        <h4 className={styles.previewTitle}>Ссылки на доказательства</h4>
        {details.evidenceRefs.length > 0 ? (
          <ul className={styles.compactList}>
            {details.evidenceRefs.map((ref) => <li key={ref}><code>{ref}</code></li>)}
          </ul>
        ) : (
          <p className={styles.mutedText}>Нет ссылок на доказательства</p>
        )}
      </section>
      <section className={styles.previewBox}>
        <h4 className={styles.previewTitle}>Предупреждения</h4>
        {details.warnings.length > 0 ? (
          <ul className={styles.compactList}>
            {details.warnings.map((warning) => <li key={warning}>{warningLabel(warning)}</li>)}
          </ul>
        ) : (
          <p className={styles.mutedText}>Критичных предупреждений нет</p>
        )}
      </section>
      <section className={styles.previewBox}>
        <h4 className={styles.previewTitle}>Предпросмотр изменения</h4>
        <pre className={styles.previewCode}>{prettyJson(details.patchPreview)}</pre>
      </section>
      <section className={styles.previewBox}>
        <h4 className={styles.previewTitle}>Риск</h4>
        <pre className={styles.previewCode}>{prettyJson(details.riskPreview)}</pre>
      </section>
      <section className={styles.previewBoxWide}>
        <h4 className={styles.previewTitle}>Итог оценки</h4>
        <pre className={styles.previewCode}>{prettyJson(details.evaluationSummary)}</pre>
      </section>
    </div>
  );
};

export const AgentLearningPage: React.FC = () => {
  const queryClient = useQueryClient();
  const { navigate, search } = useRouter();
  const canEdit = useUserStore((state) => hasLearningEditPermission(state.user?.roles, state.user?.permissions));
  const currentUser = useUserStore((state) => state.user);
  const auditActor = userAuditActor(currentUser);
  const requestedCandidateId = useMemo(() => new URLSearchParams(search).get('candidateId') || '', [search]);
  const [status, setStatus] = useState<LearningCandidateStatus | ''>('');
  const [candidateType, setCandidateType] = useState<LearningCandidateType | ''>('');
  const [gateVerdict, setGateVerdict] = useState<LearningGateVerdict | ''>('');
  const [runtimeModeId, setRuntimeModeId] = useState('');
  const [targetRef, setTargetRef] = useState('');
  const [selectedId, setSelectedId] = useState(requestedCandidateId);
  const [pendingAction, setPendingAction] = useState<PendingLearningAction | null>(null);
  const [actionReason, setActionReason] = useState('');
  const [actionReasonError, setActionReasonError] = useState('');
  const [evaluateFeedbackLocked, setEvaluateFeedbackLocked] = useState(false);
  const evaluateLockTimerRef = useRef<number | null>(null);

  const allCandidatesQuery = useQuery({
    queryKey: [...QUERY_KEY, 'candidates', 'all'],
    queryFn: () => api.listAgentLearningCandidates({ limit: 200 }),
  });

  const diagnosticsQuery = useQuery({
    queryKey: [...QUERY_KEY, 'diagnostics'],
    queryFn: api.getAgentLearningDiagnostics,
  });

  const candidateQueryParams = useMemo<AgentLearningCandidateQuery>(() => ({
    status,
    candidateType,
    gateVerdict,
    runtimeModeId,
    targetRef,
    limit: 100,
  }), [candidateType, gateVerdict, runtimeModeId, status, targetRef]);

  const candidatesQuery = useQuery({
    queryKey: [...QUERY_KEY, 'candidates', candidateQueryParams],
    queryFn: () => api.listAgentLearningCandidates(candidateQueryParams),
  });

  const candidates = candidatesQuery.data ?? [];
  const selectedCandidate = useMemo(
    () => candidates.find((candidate) => candidate.id === selectedId) || candidates[0] || null,
    [candidates, selectedId]
  );

  useEffect(() => {
    setPendingAction(null);
    setActionReason('');
    setActionReasonError('');
  }, [selectedCandidate?.id]);

  useEffect(() => () => {
    if (evaluateLockTimerRef.current) {
      window.clearTimeout(evaluateLockTimerRef.current);
    }
  }, []);

  const evaluationsQuery = useQuery({
    queryKey: [...QUERY_KEY, 'evaluations', selectedCandidate?.id],
    enabled: Boolean(selectedCandidate?.id),
    queryFn: () => api.listAgentLearningEvaluations(selectedCandidate!.id, 20),
  });

  const eventsQuery = useQuery({
    queryKey: [...QUERY_KEY, 'events', selectedCandidate?.id],
    enabled: Boolean(selectedCandidate?.id),
    queryFn: () => api.listAgentLearningEvents(selectedCandidate!.id, 20),
  });

  const detailsQuery = useQuery({
    queryKey: [...QUERY_KEY, 'details', selectedCandidate?.id],
    enabled: Boolean(selectedCandidate?.id),
    queryFn: () => api.getAgentLearningCandidateDetails(selectedCandidate!.id),
  });

  const invalidate = () => {
    void queryClient.invalidateQueries({ queryKey: QUERY_KEY });
  };

  const releaseEvaluateFeedbackLockSoon = () => {
    if (evaluateLockTimerRef.current) {
      window.clearTimeout(evaluateLockTimerRef.current);
    }
    evaluateLockTimerRef.current = window.setTimeout(() => {
      setEvaluateFeedbackLocked(false);
      evaluateLockTimerRef.current = null;
    }, 800);
  };

  const evaluateMutation = useMutation({
    mutationFn: (candidateId: string) => api.evaluateAgentLearningCandidate(candidateId, {
      blockOnSafetyFailure: true,
    }),
    onSuccess: () => {
      toast.success('Оценка завершена');
      invalidate();
    },
    onError: (error) => toast.error((error as Error).message || 'Оценка не выполнена'),
    onSettled: releaseEvaluateFeedbackLockSoon,
  });

  const promotionMutation = useMutation({
    mutationFn: ({ candidateId, promotionMode, reason }: { candidateId: string; promotionMode: LearningPromotionMode; reason: string }) =>
      api.promoteAgentLearningCandidate(candidateId, {
        actor: auditActor,
        reason,
        promotionMode,
      }),
    onSuccess: (_, variables) => {
      toast.success(variables.promotionMode === 'CANARY' ? 'Канарейка запущена' : 'Кандидат продвинут');
      setPendingAction(null);
      setActionReason('');
      setActionReasonError('');
      invalidate();
    },
    onError: (error) => toast.error((error as Error).message || 'Продвижение не выполнено'),
  });

  const rollbackMutation = useMutation({
    mutationFn: ({ candidateId, reason }: { candidateId: string; reason: string }) =>
      api.rollbackAgentLearningCandidate(candidateId, {
        actor: auditActor,
        reason,
      }),
    onSuccess: () => {
      toast.success('Откат выполнен');
      setPendingAction(null);
      setActionReason('');
      setActionReasonError('');
      invalidate();
    },
    onError: (error) => toast.error((error as Error).message || 'Откат не выполнен'),
  });

  const rejectMutation = useMutation({
    mutationFn: ({ candidateId, reason }: { candidateId: string; reason: string }) =>
      api.rejectAgentLearningCandidate(candidateId, {
        actor: auditActor,
        reason,
      }),
    onSuccess: () => {
      toast.success('Кандидат отклонен');
      setPendingAction(null);
      setActionReason('');
      setActionReasonError('');
      invalidate();
    },
    onError: (error) => toast.error((error as Error).message || 'Отклонение не выполнено'),
  });

  const busy = candidatesQuery.isFetching
    || allCandidatesQuery.isFetching
    || diagnosticsQuery.isFetching
    || evaluationsQuery.isFetching
    || eventsQuery.isFetching
    || detailsQuery.isFetching
    || evaluateFeedbackLocked
    || evaluateMutation.isPending
    || promotionMutation.isPending
    || rollbackMutation.isPending
    || rejectMutation.isPending;
  const latestEvaluation = evaluationsQuery.data?.[0] ?? null;
  const allCandidates = allCandidatesQuery.data ?? [];
  useEffect(() => {
    if (requestedCandidateId && requestedCandidateId !== selectedId) {
      setStatus('');
      setSelectedId(requestedCandidateId);
    }
  }, [requestedCandidateId, selectedId]);

  const actionHints = useMemo(() => {
    if (!selectedCandidate) return [];
    const hints = [
      evaluateUnavailableReason(selectedCandidate, canEdit),
      promotionUnavailableReason(selectedCandidate, canEdit),
      rollbackUnavailableReason(selectedCandidate, canEdit),
      rejectUnavailableReason(selectedCandidate, canEdit),
    ];
    return hints.filter((hint): hint is string => Boolean(hint));
  }, [canEdit, selectedCandidate]);

  const runEvaluation = () => {
    if (!selectedCandidate || evaluateFeedbackLocked || !canEvaluate(selectedCandidate) || busy || !canEdit) return;
    setEvaluateFeedbackLocked(true);
    evaluateMutation.mutate(selectedCandidate.id);
  };

  const runPromotion = (promotionMode: LearningPromotionMode) => {
    if (!selectedCandidate) return;
    setPendingAction({
      mode: promotionMode,
      title: promotionMode === 'CANARY' ? 'Причина запуска канарейки' : 'Причина продвижения',
      submitLabel: promotionMode === 'CANARY' ? 'Запустить канарейку' : 'Продвинуть кандидата',
    });
    setActionReason('');
    setActionReasonError('');
  };
  const runRollback = () => {
    if (!selectedCandidate) return;
    setPendingAction({
      mode: 'ROLLBACK',
      title: 'Причина отката',
      submitLabel: 'Откатить кандидата',
    });
    setActionReason('');
    setActionReasonError('');
  };
  const runReject = () => {
    if (!selectedCandidate) return;
    setPendingAction({
      mode: 'REJECT',
      title: 'Причина отклонения',
      submitLabel: 'Отклонить кандидата',
    });
    setActionReason('');
    setActionReasonError('');
  };
  const submitLearningAction = (event: React.FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (!selectedCandidate || !pendingAction) return;
    const reason = actionReason.trim();
    if (!reason) {
      setActionReasonError('Укажите причину действия');
      return;
    }
    if (pendingAction.mode === 'ROLLBACK') {
      rollbackMutation.mutate({ candidateId: selectedCandidate.id, reason });
      return;
    }
    if (pendingAction.mode === 'REJECT') {
      rejectMutation.mutate({ candidateId: selectedCandidate.id, reason });
      return;
    }
    promotionMutation.mutate({
      candidateId: selectedCandidate.id,
      promotionMode: pendingAction.mode,
      reason,
    });
  };
  const cancelLearningAction = () => {
    setPendingAction(null);
    setActionReason('');
    setActionReasonError('');
  };
  const resetFilters = () => {
    setStatus('');
    setCandidateType('');
    setGateVerdict('');
    setRuntimeModeId('');
    setTargetRef('');
  };
  const selectCandidate = (candidateId: string) => {
    setSelectedId(candidateId);
    navigate(`/agent-learning?candidateId=${encodeURIComponent(candidateId)}`);
  };

  return (
    <div className={`${styles.page} ${sectionStyles.page}`}>
      <AppPageHeader
        className={`${styles.header} ${sectionStyles.header}`}
        title="Контур оценки"
        description="Кандидаты, доказательства повторной оценки, вердикты проверки, состояние продвижения и аудит откатов в одном рабочем экране."
        actions={(
          <Button
            appearance="secondary"
            className={styles.button}
            onClick={invalidate}
            disabled={busy}
            title="Обновить список кандидатов, детали, оценки и события"
          >
            <RefreshCw size={16} /> Обновить
          </Button>
        )}
      />

      <CandidateStats candidates={allCandidates} />

      <AgentLearningDiagnosticsPanel
        data={diagnosticsQuery.data}
        isLoading={diagnosticsQuery.isFetching}
        isError={diagnosticsQuery.isError}
      />

      <div className={styles.layout}>
        <section className={styles.panel}>
          <div className={styles.panelHeader}>
            <h2 className={styles.panelTitle}>Кандидаты</h2>
            <div className={styles.filters}>
              <Field className={styles.filterField} label="Статус" title="Фильтр применяется на сервере и оставляет только кандидатов с выбранным статусом">
                <Select className={styles.select} value={status} onChange={(event) => setStatus(event.target.value as LearningCandidateStatus | '')}>
                  {statusOptions.map((option) => (
                    <option key={option.label} value={option.value}>{option.label}</option>
                  ))}
                </Select>
              </Field>
              <Field className={styles.filterField} label="Тип" title="Тип показывает, что именно предлагает кандидат: память, навык, промпт или политика режима">
                <Select className={styles.select} value={candidateType} onChange={(event) => setCandidateType(event.target.value as LearningCandidateType | '')}>
                  {candidateTypeOptions.map((option) => (
                    <option key={option.label} value={option.value}>{option.label}</option>
                  ))}
                </Select>
              </Field>
              <Field className={styles.filterField} label="Вердикт" title="Вердикт отражает результат проверок безопасности и качества перед продвижением">
                <Select className={styles.select} value={gateVerdict} onChange={(event) => setGateVerdict(event.target.value as LearningGateVerdict | '')}>
                  {gateOptions.map((option) => (
                    <option key={option.label} value={option.value}>{option.label}</option>
                  ))}
                </Select>
              </Field>
              <Field className={styles.filterField} label="Режим" title="Оставьте пустым, чтобы видеть все режимы выполнения">
                <Input
                  className={styles.input}
                  value={runtimeModeId}
                  onChange={(event) => setRuntimeModeId(event.target.value)}
                  placeholder="например TMS_WORKER"
                />
              </Field>
              <Field className={styles.filterField} label="Цель" title="Фильтр по цели изменения: идентификатор навыка, ключ памяти, промпт или ссылка политики">
                <Input
                  className={styles.input}
                  value={targetRef}
                  onChange={(event) => setTargetRef(event.target.value)}
                  placeholder="например skill-1"
                />
              </Field>
              <Button appearance="subtle" className={styles.iconButton} onClick={resetFilters} title="Сбросить все фильтры" aria-label="Сбросить все фильтры">
                <RotateCcw size={16} />
              </Button>
            </div>
          </div>
          <div className={styles.candidateList}>
            {candidates.length === 0 ? (
              <div className={styles.empty}>Кандидаты не найдены</div>
            ) : candidates.map((candidate) => (
              <Button
                appearance="subtle"
                key={candidate.id}
                aria-label={`Открыть кандидата ${candidate.summary}`}
                className={`${styles.candidateRow} ${selectedCandidate?.id === candidate.id ? styles.candidateRowActive : ''}`}
                onClick={() => selectCandidate(candidate.id)}
                onKeyDown={(event) => {
                  if (event.key === 'Enter' || event.key === ' ') {
                    event.preventDefault();
                    selectCandidate(candidate.id);
                  }
                }}
              >
                <span>
                  <span className={styles.candidateTitle}>{candidate.summary}</span>
                  <span className={styles.meta}>
                    <span className={statusBadgeClass(candidate)}>{statusLabel(candidate.status)}</span>
                    <span className={styles.badge}>{candidateTypeLabel(candidate.candidateType)}</span>
                    <span className={gateBadgeClass(candidate.gateVerdict)}>{gateLabel(candidate.gateVerdict)}</span>
                    <span className={styles.badge}>{compactDate(candidate.createdAt)}</span>
                  </span>
                </span>
                <span className={styles.scorePill}>{candidate.runtimeModeId || 'Без режима'}</span>
              </Button>
            ))}
          </div>
        </section>

        <section className={styles.panel}>
          <div className={styles.panelHeader}>
            <h2 className={styles.panelTitle}>Детали</h2>
            <span className={statusBadgeClass(selectedCandidate, latestEvaluation)}>{statusLabel(selectedCandidate?.status)}</span>
          </div>
          {!selectedCandidate ? (
            <div className={styles.empty}>Кандидат не выбран</div>
          ) : (
            <div className={styles.detail}>
              <div className={styles.detailHeader}>
                <div>
                  <h2 className={styles.detailTitle}>{selectedCandidate.summary}</h2>
                  {selectedCandidate.rationale && <p className={styles.detailSummary}>{selectedCandidate.rationale}</p>}
                  <div className={styles.meta}>
                    <span className={styles.badge}>{candidateTypeLabel(selectedCandidate.candidateType)}</span>
                    <span className={gateBadgeClass(selectedCandidate.gateVerdict)}>{gateLabel(selectedCandidate.gateVerdict)}</span>
                    <span className={styles.badge}>{selectedCandidate.targetRef}</span>
                  </div>
                </div>
                <span className={styles.scorePill}>{latestEvaluation ? deltaPts(latestEvaluation.scoreDelta) : 'нет оценки'}</span>
              </div>

              <div className={styles.actionBar}>
                <Button
                  appearance="primary"
                  className={`${styles.button} ${styles.buttonPrimary}`}
                  disabled={!canEdit || !canEvaluate(selectedCandidate) || busy}
                  onClick={runEvaluation}
                  title="Запустить повторную оценку кандидата с проверкой безопасности"
                >
                  <PlayCircle size={16} /> Оценить
                </Button>
                <Button
                  appearance="secondary"
                  className={styles.button}
                  disabled={!canEdit || !canPromote(selectedCandidate) || busy}
                  onClick={() => runPromotion('CANARY')}
                  title="Включить кандидата в канареечный режим после успешной оценки"
                >
                  <GitCompare size={16} /> Канарейка
                </Button>
                <Button
                  appearance="primary"
                  className={`${styles.button} ${styles.buttonPrimary}`}
                  disabled={!canEdit || !canPromote(selectedCandidate) || busy}
                  onClick={() => runPromotion('PROMOTE')}
                  title="Продвинуть кандидата в активное состояние после проверки доказательств и рисков"
                >
                  <CheckCircle2 size={16} /> Продвинуть
                </Button>
                <Button
                  appearance="secondary"
                  className={`${styles.button} ${styles.buttonDanger}`}
                  disabled={!canEdit || !canRollback(selectedCandidate) || busy}
                  onClick={runRollback}
                  title="Откатить уже продвинутого кандидата или канарейку с обязательной причиной"
                >
                  <Undo2 size={16} /> Откатить
                </Button>
                <Button
                  appearance="secondary"
                  className={`${styles.button} ${styles.buttonDanger}`}
                  disabled={!canEdit || !canReject(selectedCandidate) || busy}
                  onClick={runReject}
                  title="Отклонить кандидата без применения изменений. Причина попадет в audit-событие."
                >
                  <XCircle size={16} /> Отклонить
                </Button>
              </div>

              {actionHints.length > 0 && (
                <div className={styles.actionHints} aria-label="Доступность действий обучения">
                  <p className={styles.actionHintTitle}><HelpCircle size={14} /> Почему часть действий может быть недоступна</p>
                  {actionHints.map((hint) => (
                    <p className={styles.actionHint} key={hint}>{hint}</p>
                  ))}
                </div>
              )}

              {pendingAction && (
                <form className={styles.reasonForm} aria-label="Причина действия обучения" onSubmit={submitLearningAction}>
                  <div className={styles.actionScope} aria-label="Область действия">
                    <span>
                      <strong>Агент</strong>
                      <code>{selectedCandidate.sourceAgent || noValue}</code>
                    </span>
                    <span>
                      <strong>Проект</strong>
                      <code>{selectedCandidate.projectId || noValue}</code>
                    </span>
                    <span>
                      <strong>Режим</strong>
                      <code>{selectedCandidate.runtimeModeId || 'Без режима'}</code>
                    </span>
                    <span>
                      <strong>Цель</strong>
                      <code>{selectedCandidate.targetRef}</code>
                    </span>
                  </div>
                  <Field className={styles.reasonLabel} label={pendingAction.title}>
                    <Textarea
                      aria-required="true"
                      className={styles.reasonInput}
                      rows={3}
                      value={actionReason}
                      onChange={(event) => {
                        setActionReason(event.target.value);
                        if (actionReasonError) setActionReasonError('');
                      }}
                    />
                  </Field>
                  {actionReasonError && <p className={styles.reasonError}>{actionReasonError}</p>}
                  <div className={styles.reasonActions}>
                    <Button appearance="primary" className={`${styles.button} ${styles.buttonPrimary}`} type="submit" disabled={busy}>
                      {pendingAction.submitLabel}
                    </Button>
                    <Button appearance="secondary" className={styles.button} type="button" onClick={cancelLearningAction} disabled={busy}>
                      Отмена
                    </Button>
                  </div>
                </form>
              )}

              <div className={styles.kvGrid}>
                <span className={styles.kvItem}>
                  <strong>Кандидат</strong>
                  <code>{selectedCandidate.id}</code>
                </span>
                <span className={styles.kvItem}>
                  <strong>Предложение</strong>
                  {selectedCandidate.sourceProposalId ? (
                    <a className={styles.refLink} href={`/agent-history?proposalId=${encodeURIComponent(selectedCandidate.sourceProposalId)}`}>
                      {selectedCandidate.sourceProposalId}
                    </a>
                  ) : (
                    <code>{noValue}</code>
                  )}
                </span>
                <span className={styles.kvItem}>
                  <strong>Траектория</strong>
                  {selectedCandidate.sourceTrajectoryId ? (
                    <a className={styles.refLink} href={`/agent-history?trajectoryId=${encodeURIComponent(selectedCandidate.sourceTrajectoryId)}`}>
                      {selectedCandidate.sourceTrajectoryId}
                    </a>
                  ) : (
                    <code>{noValue}</code>
                  )}
                </span>
                <span className={styles.kvItem}>
                  <strong>Ссылка продвижения</strong>
                  <code>{selectedCandidate.promotedRef || noValue}</code>
                </span>
                <span className={styles.kvItem}>
                  <strong>Ссылка отката</strong>
                  <code>{selectedCandidate.rollbackRef || noValue}</code>
                </span>
                <span className={styles.kvItem}>
                  <strong>Обновлен</strong>
                  <code>{compactDate(selectedCandidate.updatedAt)}</code>
                </span>
                {selectedCandidate.decidedBy && (
                  <span className={styles.kvItem}>
                    <strong>Решение принял</strong>
                    <code>{selectedCandidate.decidedBy}</code>
                  </span>
                )}
                {selectedCandidate.decisionReason && (
                  <span className={styles.kvItem}>
                    <strong>Причина решения</strong>
                    <span>{selectedCandidate.decisionReason}</span>
                  </span>
                )}
              </div>

              <section className={styles.section}>
                <h3 className={styles.sectionTitle}><HelpCircle size={16} /> Безопасный предпросмотр</h3>
                <CandidateDetailsPanel
                  details={detailsQuery.data}
                  isLoading={detailsQuery.isFetching}
                  isError={detailsQuery.isError}
                />
              </section>

              <section className={styles.section}>
                <h3 className={styles.sectionTitle}><RotateCcw size={16} /> Последняя оценка</h3>
                <EvaluationPanel evaluations={evaluationsQuery.data ?? []} />
              </section>

              <div className={styles.grid}>
                <section className={styles.section}>
                  <h3 className={styles.sectionTitle}>История оценок</h3>
                  <div className={styles.eventList}>
                    {(evaluationsQuery.data ?? []).slice(0, 6).map((run) => (
                      <div className={styles.eventRow} key={run.id}>
                        <strong>{gateLabel(run.gateVerdict)}</strong>
                        <span className={styles.badge}>{deltaPts(run.scoreDelta)}</span>
                      </div>
                    ))}
                    {(evaluationsQuery.data ?? []).length === 0 && <div className={styles.empty}>Запусков нет</div>}
                  </div>
                </section>
                <section className={styles.section}>
                  <h3 className={styles.sectionTitle}>События аудита</h3>
                  <div className={styles.eventList}>
                    {(eventsQuery.data ?? []).slice(0, 6).map((event) => (
                      <div className={styles.eventRow} key={event.id}>
                        <strong>{eventTypeLabel(event.eventType)}</strong>
                        {event.actor && <code>{event.actor}</code>}
                        <span className={styles.badge}>{compactDate(event.createdAt)}</span>
                      </div>
                    ))}
                    {(eventsQuery.data ?? []).length === 0 && <div className={styles.empty}>Событий нет</div>}
                  </div>
                </section>
              </div>
            </div>
          )}
        </section>
      </div>
    </div>
  );
};

export default AgentLearningPage;
