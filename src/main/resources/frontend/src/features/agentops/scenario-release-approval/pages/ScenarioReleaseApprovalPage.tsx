import React, { useMemo, useState } from 'react';
import { Button as FluentButton } from '@fluentui/react-components';
import toast from 'react-hot-toast';
import {
  AlertTriangle,
  Bell,
  CalendarClock,
  CheckCircle2,
  ChevronRight,
  CircleAlert,
  Clock,
  Download,
  ExternalLink,
  FileCheck2,
  GitBranch,
  History,
  Info,
  Lock,
  MessageSquare,
  MoreHorizontal,
  Play,
  RefreshCw,
  Save,
  Send,
  ShieldCheck,
  X,
  XCircle,
} from 'lucide-react';
import { useRouter } from '../../../../hooks/useRouter';
import { AppPageHeader } from '../../../../components/fluent/AppPageHeader';
import {
  useAddReleaseComment,
  useDecideReleaseReviewer,
  usePublishScenarioPackage,
  useRunReleaseChecks,
  useRunRollbackTest,
  useScenarioReleaseApproval,
  useScheduleScenarioPackagePublication,
  useSendApprovalReminders,
} from '../hooks/useScenarioReleaseApprovalQueries';
import type {
  AuditEventDto,
  ChangeSummaryDto,
  CommentDto,
  PackageArtifactDto,
  ReleaseCheckDto,
  ReviewerDto,
  ScenarioPackageReleaseReadinessResponse,
} from '../types';
import { AppDialog } from '../../../../components/fluent/AppDialog';
import styles from '../styles/ScenarioReleaseApprovalPage.module.css';

const statusLabel = (value?: string | null) => {
  const normalized = value?.toLowerCase().replaceAll('-', '_') ?? '';
  const labels: Record<string, string> = {
    approved: 'Одобрено',
    pending: 'Ожидает',
    rejected: 'Отклонено',
    changes_requested: 'Запрошены изменения',
    warning: 'Требует внимания',
    failed: 'Ошибка',
    passed: 'Пройдено',
    info: 'Информация',
    question: 'Вопрос',
    recommendation: 'Рекомендация',
    blocker: 'Блокер',
    published: 'Опубликован',
    review: 'На ревью',
    qa_review: 'QA-ревью',
    draft: 'Черновик',
    not_run: 'Не запускался',
    scheduled: 'Запланировано',
    added: 'Добавлен',
    removed: 'Удален',
    changed: 'Изменен',
    current: 'Текущий',
    actual: 'Актуально',
    stale: 'Устарело',
  };
  return labels[normalized] ?? value ?? '-';
};

const toneClass = (value?: string | null) => {
  const normalized = value?.toLowerCase().replaceAll('-', '_') ?? '';
  if (['approved', 'passed', 'published', 'healthy', 'added'].includes(normalized)) {
    return styles.toneGood;
  }
  if (['warning', 'pending', 'qa_review', 'review', 'changes_requested', 'info', 'not_run', 'scheduled', 'changed', 'current'].includes(normalized)) {
    return styles.toneWarn;
  }
  if (['failed', 'rejected', 'critical', 'removed'].includes(normalized)) {
    return styles.toneBad;
  }
  return styles.toneNeutral;
};

const number = (value?: number | null, digits = 0) =>
  value === null || value === undefined || Number.isNaN(value) ? '-' : value.toLocaleString('ru-RU', { maximumFractionDigits: digits, minimumFractionDigits: digits });

const percent = (value?: number | null, digits = 0) =>
  value === null || value === undefined || Number.isNaN(value) ? '-' : `${number(value, digits)}%`;

const money = (value?: number | null) => {
  if (value === null || value === undefined || Number.isNaN(value)) {
    return '-';
  }
  const prefix = value > 0 ? '+' : '';
  return `${prefix}$${Math.abs(value).toFixed(1)} / день`;
};

const environmentLabel = (value?: string | null) => {
  const normalized = value?.toLowerCase().replaceAll('-', '_') ?? '';
  const labels: Record<string, string> = {
    production: 'Продакшен',
    prod: 'Продакшен',
    staging: 'Стейджинг',
    stage: 'Стейджинг',
    sandbox: 'Песочница',
    test: 'Тестовая среда',
    development: 'Разработка',
    dev: 'Разработка',
  };
  return labels[normalized] ?? value ?? '-';
};

const strategyLabel = (value?: string | null) => {
  const normalized = value?.toLowerCase().replaceAll('-', '_') ?? '';
  const labels: Record<string, string> = {
    gradual: 'Постепенный релиз',
    canary: 'Канареечный релиз',
    full: 'Полный релиз',
    standard: 'Стандартный релиз',
    blue_green: 'Сине-зеленый релиз',
  };
  return labels[normalized] ?? value ?? '-';
};

type CheckFilter = 'all' | 'blocking' | 'attention' | 'failed';

const dateTime = (value?: string | null) => {
  if (!value) {
    return '-';
  }
  return new Intl.DateTimeFormat('ru-RU', {
    day: '2-digit',
    month: 'short',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
  }).format(new Date(value));
};

const packageIdFromPath = (pathname: string) => {
  const match = pathname.match(/^\/ai-agent-testing\/scenario-library\/([^/]+)\/release-approval/);
  return match ? decodeURIComponent(match[1]) : undefined;
};

const initials = (name?: string | null) => {
  if (!name) {
    return 'ИИ';
  }
  return name
    .split(/\s+/)
    .filter(Boolean)
    .slice(0, 2)
    .map((part) => part[0]?.toUpperCase())
    .join('') || 'ИИ';
};

export const ScenarioReleaseApprovalPage: React.FC = () => {
  const { pathname, search, navigate } = useRouter();
  const packageId = packageIdFromPath(pathname);
  const searchParams = useMemo(() => new URLSearchParams(search), [search]);
  const projectId = searchParams.get('projectId') ?? undefined;
  const targetEnvironment = searchParams.get('targetEnvironment') ?? 'production';
  const queryParams = useMemo(() => ({ projectId, targetEnvironment }), [projectId, targetEnvironment]);
  const approvalQuery = useScenarioReleaseApproval(packageId, queryParams);
  const runChecks = useRunReleaseChecks(packageId, queryParams);
  const addComment = useAddReleaseComment(packageId, queryParams);
  const decideReviewer = useDecideReleaseReviewer(packageId, queryParams);
  const publish = usePublishScenarioPackage(packageId, { projectId });
  const schedule = useScheduleScenarioPackagePublication(packageId, { projectId });
  const rollback = useRunRollbackTest(packageId, queryParams);
  const reminders = useSendApprovalReminders(packageId, queryParams);
  const [comment, setComment] = useState('');
  const [checkFilter, setCheckFilter] = useState<CheckFilter>('all');
  const [expandedChecks, setExpandedChecks] = useState<Set<string>>(() => new Set());
  const [compactMode, setCompactMode] = useState(false);
  const [publishRiskDialogOpen, setPublishRiskDialogOpen] = useState(false);

  const data = approvalQuery.data;
  const visibleChecks = useMemo(() => {
    const checks = data?.checks ?? [];
    if (checkFilter === 'blocking') {
      return checks.filter((check) => check.blocking && check.status !== 'passed');
    }
    if (checkFilter === 'attention') {
      return checks.filter((check) => check.status !== 'passed');
    }
    if (checkFilter === 'failed') {
      return checks.filter((check) => ['failed', 'rejected'].includes(check.status));
    }
    return checks;
  }, [checkFilter, data?.checks]);
  const busy = runChecks.isPending
    || addComment.isPending
    || decideReviewer.isPending
    || publish.isPending
    || schedule.isPending
    || rollback.isPending
    || reminders.isPending;

  const runMutation = async (label: string, action: () => Promise<unknown>) => {
    try {
      await action();
      toast.success(label);
      return true;
    } catch (error) {
      toast.error(error instanceof Error ? error.message : 'Действие не выполнено');
      return false;
    }
  };

  if (!packageId) {
    return (
      <div className={styles.page} data-agent-testing-page="scenario-release-approval">
        <AppPageHeader
          title="Согласование пакета сценариев"
          description="Пакет сценариев не выбран."
          actions={(
            <button type="button" className={styles.iconButton} onClick={() => navigate('/ai-agent-testing/scenario-library')} aria-label="Закрыть">
              <X size={18} />
            </button>
          )}
        />
        <div className={styles.emptyState}>Выберите пакет в библиотеке сценариев.</div>
      </div>
    );
  }

  if (approvalQuery.isLoading) {
    return (
      <div className={styles.page} data-agent-testing-page="scenario-release-approval">
        <AppPageHeader
          title="Согласование пакета сценариев"
          description={`Загружаем пакет ${packageId}`}
          actions={(
            <button type="button" className={styles.iconButton} onClick={() => navigate('/ai-agent-testing/scenario-library')} aria-label="Закрыть">
              <X size={18} />
            </button>
          )}
        />
        <div className={styles.emptyState}>Загружаем согласование публикации...</div>
      </div>
    );
  }

  if (approvalQuery.isError || !data) {
    return (
      <div className={styles.page} data-agent-testing-page="scenario-release-approval">
        <AppPageHeader
          title="Согласование пакета сценариев"
          description={`Пакет ${packageId}`}
          actions={(
            <button type="button" className={styles.iconButton} onClick={() => navigate('/ai-agent-testing/scenario-library')} aria-label="Закрыть">
              <X size={18} />
            </button>
          )}
        />
        <div className={styles.emptyState}>
          <strong>Не удалось открыть согласование</strong>
          <button type="button" onClick={() => approvalQuery.refetch()}>
            <RefreshCw size={16} />
            Повторить
          </button>
        </div>
      </div>
    );
  }

  const submitComment = () => {
    const body = comment.trim();
    if (!body) {
      return;
    }
    void runMutation('Комментарий добавлен', async () => {
      await addComment.mutateAsync({ body, commentType: 'info' });
      setComment('');
    });
  };

  const performPublish = async () => {
    const succeeded = await runMutation('Пакет опубликован', () => publish.mutateAsync({
      targetEnvironment: data.publicationOptions.targetEnvironment,
      strategy: data.publicationOptions.strategy,
      comment: 'Публикация из экрана согласования',
      expectedVersion: data.header.version,
      idempotencyKey: data.actions.idempotencyKey ?? data.header.versionFingerprint ?? undefined,
    }));
    if (succeeded) {
      setPublishRiskDialogOpen(false);
    }
  };

  const publishPackage = () => {
    if (!data.actions.canPublish) {
      toast.error(data.actions.disabledReasons[0] ?? 'Публикация пока недоступна');
      return;
    }
    if (data.readiness.criticalRiskCount > 0) {
      setPublishRiskDialogOpen(true);
      return;
    }
    void performPublish();
  };

  const schedulePublication = () => {
    const start = new Date(Date.now() + 60 * 60 * 1000).toISOString();
    const end = new Date(Date.now() + 2 * 60 * 60 * 1000).toISOString();
    void runMutation('Публикация запланирована', () => schedule.mutateAsync({
      targetEnvironment: data.publicationOptions.targetEnvironment,
      strategy: data.publicationOptions.strategy,
      windowStart: start,
      windowEnd: end,
      notificationsEnabled: true,
      expectedVersion: data.header.version,
      idempotencyKey: `schedule:${data.actions.idempotencyKey ?? data.header.versionFingerprint ?? data.header.version}`,
    }));
  };

  const handleCheckAction = (check: ReleaseCheckDto) => {
    if (check.action?.actionCode === 'run-checks') {
      void runMutation('Проверки запущены', () => runChecks.mutateAsync());
      return;
    }
    if (check.action?.actionCode === 'run-rollback-test') {
      void runMutation('Тест отката выполнен', () => rollback.mutateAsync());
      return;
    }
    if (check.action?.href) {
      navigate(check.action.href);
    }
  };

  const toggleCheck = (code: string) => {
    setExpandedChecks((current) => {
      const next = new Set(current);
      if (next.has(code)) {
        next.delete(code);
      } else {
        next.add(code);
      }
      return next;
    });
  };

  return (
    <div className={styles.page} data-agent-testing-page="scenario-release-approval">
      <PackageHeader data={data} busy={busy} compactMode={compactMode} onCompactToggle={() => setCompactMode((value) => !value)} onBack={() => navigate('/ai-agent-testing/scenario-library')} />
      <div className={styles.contentGrid}>
        <div className={styles.mainColumn}>
          <MetaStrip data={data} />
          <Tabs data={data} />
          <ChangeSummary changes={data.changes} />
          <ScenarioDiffPanel data={data} />
          <section className={`${styles.workGrid} ${compactMode ? styles.workGridCompact : ''}`}>
            <ApprovalPanel
              data={data}
              busy={busy}
              onRemind={() => void runMutation('Напоминания отправлены', () => reminders.mutateAsync())}
              onApprove={(reviewer) => void runMutation('Решение сохранено', () => decideReviewer.mutateAsync({
                roleCode: reviewer.roleCode,
                payload: { status: 'approved', comment: 'Одобрено из экрана согласования', expectedVersion: data.header.version },
              }))}
            />
            <ChecksTable
              checks={visibleChecks}
              totalChecks={data.checks.length}
              filter={checkFilter}
              expandedChecks={expandedChecks}
              onFilterChange={setCheckFilter}
              onToggleCheck={toggleCheck}
              onAction={handleCheckAction}
            />
            <AuditColumn
              data={data}
              comment={comment}
              busy={busy}
              onCommentChange={setComment}
              onSubmitComment={submitComment}
              onRollback={() => void runMutation('Тест отката выполнен', () => rollback.mutateAsync())}
            />
          </section>
        </div>
        <ReadinessRail
          data={data}
          busy={busy}
          onPublish={publishPackage}
          onSchedule={schedulePublication}
          onRunChecks={() => void runMutation('Проверки запущены', () => runChecks.mutateAsync())}
          onNavigate={navigate}
        />
      </div>
      {publishRiskDialogOpen && (
        <AppDialog
          open
          modalType="alert"
          title="Опубликовать пакет с критическими рисками?"
          onOpenChange={setPublishRiskDialogOpen}
          actions={(
            <>
              <FluentButton
                appearance="secondary"
                disabled={publish.isPending}
                onClick={() => setPublishRiskDialogOpen(false)}
              >
                Отмена
              </FluentButton>
              <FluentButton
                appearance="primary"
                disabled={publish.isPending}
                onClick={() => void performPublish()}
              >
                {publish.isPending ? 'Публикуем…' : 'Опубликовать несмотря на риски'}
              </FluentButton>
            </>
          )}
        >
          <p>
            В пакете осталось критических рисков: <strong>{data.readiness.criticalRiskCount}</strong>.
            Пакет будет опубликован в окружение «{data.publicationOptions.targetEnvironment}».
          </p>
          <p>Это может привести к сбоям в пользовательских сценариях. Действие будет записано в аудит.</p>
        </AppDialog>
      )}
    </div>
  );
};

const PackageHeader = ({
  data,
  busy,
  compactMode,
  onCompactToggle,
  onBack,
}: {
  data: ScenarioPackageReleaseReadinessResponse;
  busy: boolean;
  compactMode: boolean;
  onCompactToggle: () => void;
  onBack: () => void;
}) => (
  <>
    <AppPageHeader
      title={`Пакет сценариев: ${data.header.name}`}
      description={`ID пакета: ${data.header.code} · ${data.header.description ?? 'Описание не задано'}`}
      actions={(
        <button type="button" className={styles.iconButton} onClick={onBack} aria-label="Закрыть">
          <X size={18} />
        </button>
      )}
    />
    <div className={styles.headerToolbar} data-agent-testing-toolbar="true">
      <div className={styles.releaseMeta}>
        <span className={styles.versionBadge}>{data.header.version}</span>
        <StatusBadge value={data.header.approvalStatus} />
      </div>
      <div className={styles.headerActions}>
      <button type="button" className={styles.secondaryButton} disabled={busy}>
        <MoreHorizontal size={16} />
        Еще действия
      </button>
      <button type="button" className={styles.secondaryButton} disabled={busy} onClick={onCompactToggle}>
        {compactMode ? 'Полный вид' : 'Компактно'}
      </button>
      <button type="button" className={styles.primaryButton} disabled={busy}>
        <Save size={16} />
        Сохранить черновик
      </button>
      </div>
    </div>
  </>
);

const MetaStrip = ({ data }: { data: ScenarioPackageReleaseReadinessResponse }) => {
  const agents = data.meta.affectedAgents.map((agent) => agent.name || agent.level).filter(Boolean).join(', ');
  const visibleTags = data.meta.tags.slice(0, 3);
  return (
    <section className={styles.metaStrip}>
      <MetaCell icon={<ShieldCheck />} label="Затронутые ИИ-агенты" value={String(data.meta.affectedAgentCount)} detail={agents || 'Нет данных'} />
      <MetaCell icon={<Play />} label="Ожидаемые запуски в день" value={data.meta.expectedRunsPerDay ? `~${number(data.meta.expectedRunsPerDay)}` : '-'} detail={`${percent(data.meta.expectedRunsDeltaPercent, 1)} к текущему`} />
      <MetaCell icon={<Clock />} label="Создано" value={dateTime(data.meta.createdAt)} detail={data.meta.createdBy ?? '-'} />
      <MetaCell icon={<History />} label="Последнее обновление" value={dateTime(data.meta.updatedAt)} detail={data.meta.updatedBy ?? '-'} />
      <MetaCell icon={<GitBranch />} label="Среда назначения" value={environmentLabel(data.meta.targetEnvironment)} detail={data.meta.targetRegion ?? '-'} />
      <div className={styles.metaCell}>
        <span className={styles.metaIcon}><FileCheck2 size={16} /></span>
        <div>
          <small>Теги</small>
          <div className={styles.tags}>
            {visibleTags.length === 0 && <span className={styles.tag}>без тегов</span>}
            {visibleTags.map((tag) => <span key={tag} className={styles.tag}>{tag}</span>)}
            {data.meta.tags.length > visibleTags.length && <span className={styles.tag}>+{data.meta.tags.length - visibleTags.length}</span>}
          </div>
        </div>
      </div>
    </section>
  );
};

const MetaCell = ({ icon, label, value, detail }: { icon: React.ReactElement; label: string; value: string; detail: string }) => (
  <div className={styles.metaCell}>
    <span className={styles.metaIcon}>{React.cloneElement(icon, { size: 16 })}</span>
    <div>
      <small>{label}</small>
      <strong>{value}</strong>
      <span>{detail}</span>
    </div>
  </div>
);

const Tabs = ({ data }: { data: ScenarioPackageReleaseReadinessResponse }) => (
  <nav className={styles.tabs}>
    {data.tabs.map((tab, index) => (
      <button key={tab.code} type="button" className={index === 0 ? styles.activeTab : undefined}>
        {tab.label}
        {tab.count > 0 && <span>{tab.count}</span>}
      </button>
    ))}
  </nav>
);

const ChangeSummary = ({ changes }: { changes: ChangeSummaryDto }) => (
  <section className={styles.summaryPanel}>
    <h2>Сводка изменений</h2>
    <div className={styles.changeGrid}>
      <ChangeTile tone="good" label="Добавлено сценариев" value={`+${changes.addedScenarios}`} detail="Из последней версии" icon={<CheckCircle2 />} />
      <ChangeTile tone="bad" label="Удалено сценариев" value={`-${changes.removedScenarios}`} detail="Из последней версии" icon={<XCircle />} />
      <ChangeTile tone="warn" label="Изменения порогов" value={`+${changes.thresholdChanges}`} detail="По порогу качества" icon={<RefreshCw />} />
      <ChangeTile tone="warn" label="Влияние на риск" value={changes.riskImpact} detail={`${changes.highRiskCount} высоких, ${changes.mediumRiskCount} средних`} icon={<ShieldCheck />} />
      <ChangeTile tone="accent" label="Влияние на стоимость" value={percent(changes.costDeltaPercent, 1)} detail={money(changes.costDeltaDailyUsd)} icon={<Info />} />
      <ChangeTile tone="good" label="Изменение покрытия" value={percent(changes.coverageDelta, 1)} detail={`с ${percent(changes.coverageFrom, 0)} до ${percent(changes.coverageTo, 0)}`} icon={<FileCheck2 />} />
    </div>
  </section>
);

const ChangeTile = ({
  tone,
  label,
  value,
  detail,
  icon,
}: {
  tone: 'good' | 'bad' | 'warn' | 'accent';
  label: string;
  value: string;
  detail: string;
  icon: React.ReactElement;
}) => (
  <article className={styles.changeTile}>
    <div>
      <span>{label}</span>
      <strong className={styles[`change${tone}`]}>{value}</strong>
      <small>{detail}</small>
    </div>
    <i className={styles[`icon${tone}`]}>{React.cloneElement(icon, { size: 16 })}</i>
  </article>
);

const ScenarioDiffPanel = ({ data }: { data: ScenarioPackageReleaseReadinessResponse }) => {
  const changes = data.scenarioDiff.slice(0, 8);
  if (changes.length === 0) {
    return null;
  }
  return (
    <section className={styles.diffPanel}>
      <div className={styles.sectionTitle}>
        <h2>Изменения сценариев</h2>
        <span>{data.scenarioDiff.length}</span>
      </div>
      <div className={styles.diffList}>
        {changes.map((item, index) => (
          <article key={`${item.changeType}-${item.scenarioCode ?? index}`}>
            <StatusBadge value={item.changeType} />
            <div>
              <strong>{item.scenarioName ?? item.scenarioCode ?? 'Сценарий'}</strong>
              <span>{item.scenarioCode ?? 'без кода'} · {item.reason ?? 'Изменение пакета'}</span>
            </div>
            {item.impact && <small>{item.impact}</small>}
          </article>
        ))}
      </div>
    </section>
  );
};

const ApprovalPanel = ({
  data,
  busy,
  onRemind,
  onApprove,
}: {
  data: ScenarioPackageReleaseReadinessResponse;
  busy: boolean;
  onRemind: () => void;
  onApprove: (reviewer: ReviewerDto) => void;
}) => (
  <section className={styles.approvalPanel}>
    <div className={styles.sectionTitle}>
      <div>
        <h2>Процесс согласования</h2>
        <span>{data.approval.approvedCount} из {data.approval.requiredCount} требуется</span>
      </div>
      {data.approval.overdue && <AlertTriangle size={18} />}
    </div>
    <div className={styles.reviewers}>
      {data.approval.reviewers.map((reviewer) => (
        <article key={reviewer.id} className={`${styles.reviewerCard} ${toneClass(reviewer.status)}`}>
          <div className={styles.avatar}>{initials(reviewer.reviewerName ?? reviewer.roleLabel)}</div>
          <div className={styles.reviewerText}>
            <strong>{reviewer.reviewerName || reviewer.roleLabel}</strong>
            <span>{reviewer.roleLabel}</span>
            {reviewer.comment && <small>{reviewer.comment}</small>}
          </div>
          <div className={styles.reviewerActions}>
            <StatusBadge value={reviewer.status} />
            {reviewer.status !== 'approved' && (
              <button type="button" onClick={() => onApprove(reviewer)} disabled={busy}>
                Одобрить
              </button>
            )}
          </div>
        </article>
      ))}
    </div>
    <button type="button" className={styles.secondaryButton} disabled={busy} onClick={onRemind}>
      <Bell size={16} />
      Напомнить всем
    </button>
  </section>
);

const ChecksTable = ({
  checks,
  totalChecks,
  filter,
  expandedChecks,
  onFilterChange,
  onToggleCheck,
  onAction,
}: {
  checks: ReleaseCheckDto[];
  totalChecks: number;
  filter: CheckFilter;
  expandedChecks: Set<string>;
  onFilterChange: (value: CheckFilter) => void;
  onToggleCheck: (code: string) => void;
  onAction: (check: ReleaseCheckDto) => void;
}) => (
  <section className={styles.checksPanel}>
    <div className={styles.sectionTitle}>
      <h2>Проверки и требования</h2>
      <span>{checks.filter((check) => check.status === 'passed').length}/{totalChecks}</span>
    </div>
    <div className={styles.checkFilters}>
      {([
        ['all', 'Все'],
        ['blocking', 'Блокеры'],
        ['attention', 'Требуют действий'],
        ['failed', 'Ошибки'],
      ] as Array<[CheckFilter, string]>).map(([code, label]) => (
        <button key={code} type="button" className={filter === code ? styles.activeFilter : undefined} onClick={() => onFilterChange(code)}>
          {label}
        </button>
      ))}
    </div>
    <div className={styles.checkTable}>
      <div className={styles.checkHeader}>
        <span>Проверка / Требование</span>
        <span>Статус</span>
        <span>Детали</span>
        <span>Артефакты</span>
        <span />
      </div>
      {checks.map((check) => {
        const expanded = expandedChecks.has(check.code);
        return (
          <div key={check.code} className={styles.checkRowWrap}>
            <div className={styles.checkRow}>
              <button type="button" className={styles.checkName} onClick={() => onToggleCheck(check.code)} aria-expanded={expanded}>
                {check.status === 'passed' ? <CheckCircle2 size={16} /> : check.blocking ? <Lock size={16} /> : check.status === 'failed' ? <XCircle size={16} /> : <CircleAlert size={16} />}
                <span>{check.label}</span>
              </button>
              <StatusBadge value={check.status} />
              <span className={styles.checkDetails}>{check.details}</span>
              <div className={styles.artifactRefs}>
                {check.artifactRefs.slice(0, 2).map((artifact) => <span key={artifact.id ?? artifact.name}>{artifact.name}</span>)}
              </div>
              <button type="button" className={styles.rowAction} disabled={!check.action} onClick={() => onAction(check)} aria-label="Открыть действие">
                <ChevronRight size={16} />
              </button>
            </div>
            {expanded && (
              <div className={styles.checkExpansion}>
                <dl>
                  <dt>Правило</dt>
                  <dd>{check.policyRuleCode ?? check.code}</dd>
                  <dt>Доказательство</dt>
                  <dd>{check.evidenceSummary ?? check.details ?? '-'}</dd>
                  <dt>Действие</dt>
                  <dd>{check.remediation ?? check.action?.label ?? 'Не требуется'}</dd>
                  <dt>Актуальность</dt>
                  <dd>{statusLabel(check.dataFreshnessStatus ?? 'actual')}</dd>
                </dl>
              </div>
            )}
          </div>
        );
      })}
      {checks.length === 0 && <div className={styles.noChecks}>По фильтру ничего не найдено</div>}
    </div>
  </section>
);

const AuditColumn = ({
  data,
  comment,
  busy,
  onCommentChange,
  onSubmitComment,
  onRollback,
}: {
  data: ScenarioPackageReleaseReadinessResponse;
  comment: string;
  busy: boolean;
  onCommentChange: (value: string) => void;
  onSubmitComment: () => void;
  onRollback: () => void;
}) => (
  <aside className={styles.auditColumn}>
    <AuditJournal events={data.audit.events} />
    <CommentsPanel comments={data.comments.items} total={data.comments.total} value={comment} busy={busy} onChange={onCommentChange} onSubmit={onSubmitComment} />
    <section className={styles.rollbackPanel}>
      <div className={styles.sectionTitle}>
        <h2>План отката</h2>
        <StatusBadge value={data.rollbackPlan.testStatus} />
      </div>
      <dl>
        <dt>Версия для отката</dt>
        <dd>{data.rollbackPlan.targetVersion ?? '-'}</dd>
        <dt>Резервная копия данных</dt>
        <dd>{data.rollbackPlan.backupMode}</dd>
        <dt>Процедура отката</dt>
        <dd>{data.rollbackPlan.procedure}</dd>
      </dl>
      <button type="button" className={styles.secondaryButton} disabled={busy} onClick={onRollback}>
        <Play size={16} />
        Запустить тест
      </button>
    </section>
  </aside>
);

const AuditJournal = ({ events }: { events: AuditEventDto[] }) => (
  <section className={styles.auditPanel}>
    <div className={styles.sectionTitle}>
      <h2>Журнал аудита</h2>
      <span>Смотреть все</span>
    </div>
    <div className={styles.timeline}>
      {events.length === 0 && <span className={styles.mutedLine}>Событий пока нет</span>}
      {events.map((event) => (
        <article key={event.id}>
          <i />
          <div>
            <span>{dateTime(event.createdAt)}</span>
            <strong>{event.actor ?? 'система'}</strong>
            <p>{event.summary ?? event.action}</p>
          </div>
        </article>
      ))}
    </div>
  </section>
);

const CommentsPanel = ({
  comments,
  total,
  value,
  busy,
  onChange,
  onSubmit,
}: {
  comments: CommentDto[];
  total: number;
  value: string;
  busy: boolean;
  onChange: (value: string) => void;
  onSubmit: () => void;
}) => (
  <section className={styles.commentsPanel}>
    <div className={styles.sectionTitle}>
      <h2>Комментарии</h2>
      <span>{total}</span>
    </div>
    <div className={styles.commentsList}>
      {comments.length === 0 && <span className={styles.mutedLine}>Комментариев пока нет</span>}
      {comments.slice(0, 3).map((item) => (
        <article key={item.id}>
          <div className={styles.avatar}>{initials(item.authorName)}</div>
          <div>
            <strong>{item.authorName ?? 'Пользователь'}</strong>
            <span>{dateTime(item.createdAt)} · {statusLabel(item.commentType)}</span>
            <p>{item.body}</p>
            {item.replies.length > 0 && (
              <div className={styles.commentReplies}>
                {item.replies.map((reply) => (
                  <p key={reply.id}><strong>{reply.authorName ?? 'Пользователь'}:</strong> {reply.body}</p>
                ))}
              </div>
            )}
          </div>
        </article>
      ))}
    </div>
    <div className={styles.commentInput}>
      <input value={value} onChange={(event) => onChange(event.target.value)} placeholder="Добавить комментарий..." />
      <button type="button" disabled={busy || !value.trim()} onClick={onSubmit} aria-label="Отправить комментарий">
        <Send size={16} />
      </button>
    </div>
  </section>
);

const ReadinessRail = ({
  data,
  busy,
  onPublish,
  onSchedule,
  onRunChecks,
  onNavigate,
}: {
  data: ScenarioPackageReleaseReadinessResponse;
  busy: boolean;
  onPublish: () => void;
  onSchedule: () => void;
  onRunChecks: () => void;
  onNavigate: (path: string) => void;
}) => (
  <aside className={styles.rail}>
    <section className={styles.readinessPanel}>
      <h2>Готовность к публикации</h2>
      <div className={styles.progressWrap} style={{ '--score': data.readiness.score } as React.CSSProperties}>
        <div className={styles.progressCircle}>
          <strong>{data.readiness.score}%</strong>
          <span>готово</span>
        </div>
      </div>
      <ul className={styles.readinessStats}>
        <li><CheckCircle2 size={14} /> Блокирующих проблем <strong>{data.readiness.blockingIssueCount}</strong></li>
        <li><AlertTriangle size={14} /> Критических рисков <strong>{data.readiness.criticalRiskCount}</strong></li>
        <li><CircleAlert size={14} /> Требуется действий <strong>{data.readiness.requiredActionCount}</strong></li>
      </ul>
      {data.actions.disabledActionItems.length > 0 && (
        <div className={styles.actionList}>
          {data.actions.disabledActionItems.slice(0, 4).map((item, index) => (
            <p key={`${item.actionCode ?? 'action'}-${index}`}>{item.reason}</p>
          ))}
        </div>
      )}
      {data.actions.disabledReasons.length > 0 && <p className={styles.disabledReason}>{data.actions.disabledReasons[0]}</p>}
      <button type="button" className={styles.primaryButton} disabled={busy || !data.actions.canPublish} onClick={onPublish}>
        {data.actions.published ? <CheckCircle2 size={16} /> : <Lock size={16} />}
        {data.actions.primaryActionLabel ?? 'Опубликовать пакет'}
      </button>
      <button type="button" className={styles.secondaryButton} disabled={busy || !data.actions.canSchedulePublication} onClick={onSchedule}>
        <CalendarClock size={16} />
        Запланировать публикацию
      </button>
      <button type="button" className={styles.textButton} disabled={busy} onClick={onRunChecks}>
        <RefreshCw size={15} />
        Запустить все проверки
      </button>
      <div className={styles.checkRunStatus}>
        <span>{statusLabel(data.checkRun.status)}</span>
        <strong>{data.checkRun.progressPercent}%</strong>
        {data.checkRun.message && <p>{data.checkRun.message}</p>}
      </div>
    </section>
    <section className={styles.previewPanel}>
      <h2>Предпросмотр публикации</h2>
      <p>{data.publicationPreview.summary}</p>
      <ul>
        {data.publicationPreview.effects.slice(0, 3).map((item) => <li key={item}>{item}</li>)}
      </ul>
    </section>
    <section className={styles.optionsPanel}>
      <h2>Опции публикации</h2>
      <dl>
        <dt>Среда назначения</dt>
        <dd>{environmentLabel(data.publicationOptions.targetEnvironment)}</dd>
        <dt>Стратегия</dt>
        <dd>{strategyLabel(data.publicationOptions.strategy)}</dd>
        <dt>Политика</dt>
        <dd>{data.environmentPolicy.rollbackRequired ? 'Откат обязателен' : 'Откат не блокирует'}</dd>
        <dt>Окно развертывания</dt>
        <dd>{dateTime(data.publicationOptions.windowStart)} - {dateTime(data.publicationOptions.windowEnd)}</dd>
        <dt>Уведомления</dt>
        <dd>{data.publicationOptions.notificationsEnabled ? 'Включены' : 'Выключены'}</dd>
      </dl>
    </section>
    <ArtifactsPanel artifacts={data.artifacts} />
    <section className={styles.relatedPanel}>
      <div className={styles.sectionTitle}>
        <h2>Связанные элементы</h2>
        <span>Смотреть все</span>
      </div>
      {data.relatedItems.map((item) => (
        <button key={item.code} type="button" onClick={() => item.href && onNavigate(item.href)} disabled={!item.href}>
          <GitBranch size={15} />
          <span>{item.label}</span>
          <strong>{item.count}</strong>
        </button>
      ))}
    </section>
  </aside>
);

const ArtifactsPanel = ({ artifacts }: { artifacts: PackageArtifactDto[] }) => (
  <section className={styles.artifactsPanel}>
    <h2>Артефакты пакета</h2>
    {artifacts.length === 0 && <span className={styles.mutedLine}>Артефактов пока нет</span>}
    {artifacts.slice(0, 4).map((artifact) => (
      <a key={artifact.id ?? artifact.name} href={artifact.uri ?? undefined} className={!artifact.uri ? styles.disabledArtifact : undefined}>
        <FileCheck2 size={16} />
        <span>
          <strong>{artifact.name}</strong>
          <small>{artifact.type ?? 'артефакт'} · {artifact.sizeLabel ?? dateTime(artifact.createdAt)}</small>
        </span>
        {artifact.uri ? <Download size={15} /> : <ExternalLink size={15} />}
      </a>
    ))}
  </section>
);

const StatusBadge = ({ value }: { value?: string | null }) => (
  <span className={`${styles.statusBadge} ${toneClass(value)}`}>{statusLabel(value)}</span>
);
