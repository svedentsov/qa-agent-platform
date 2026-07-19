import React, { useMemo, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { AlertTriangle, Bot, CheckCircle2, GitBranch, GitCompare, Network, Play, RotateCcw, Trash2, Wrench } from 'lucide-react';
import toast from 'react-hot-toast';
import { api } from '../../api';
import { Tooltip } from '../../components/Tooltip';
import type {
  AgentTaskWorkspace,
  AgentTaskWorkspaceCheck,
  AgentTaskWorkspaceDefect,
  AgentTaskWorkspaceDetail,
  AgentTaskWorkspaceMergeGate,
  AgentTaskWorkspaceRoute,
  AgentTaskWorkspaceRouteStep,
  AgentTaskWorkspaceStatus,
  CreateAgentTaskWorkspaceRequest,
  RecordAgentTaskWorkspaceCheckRequest,
  RecordAgentTaskWorkspaceDefectRequest,
} from '../chat/types/agentRuntimeTypes';
import styles from './AgentTaskWorkspacesPage.module.css';

const WORKSPACES_QUERY = ['agent-runtime', 'task-workspaces'] as const;

const STATUS_OPTIONS: Array<{ value: '' | AgentTaskWorkspaceStatus; label: string }> = [
  { value: '', label: 'Все статусы' },
  { value: 'READY', label: 'Готово' },
  { value: 'RUNNING', label: 'Выполняется' },
  { value: 'CHECKING', label: 'Проверяется' },
  { value: 'DEFECT_FOUND', label: 'Есть дефект' },
  { value: 'READY_FOR_REVIEW', label: 'Готово к ревью' },
  { value: 'MERGE_BLOCKED', label: 'Объединение заблокировано' },
  { value: 'ABANDONED', label: 'Закрыто без объединения' },
  { value: 'CLEANED', label: 'Очищено' },
  { value: 'FAILED', label: 'Ошибка' },
];

const RUNTIME_MODES = [
  { value: 'ARCHITECT_PLAN', label: 'ARCHITECT_PLAN' },
  { value: 'AGENT_DEFAULT', label: 'AGENT_DEFAULT' },
  { value: 'TMS_WORKER', label: 'TMS_WORKER' },
  { value: 'SECURITY_REVIEW', label: 'SECURITY_REVIEW' },
  { value: 'CI_CD_SAFE', label: 'CI_CD_SAFE' },
];

type ModalKind = 'create' | 'check' | 'defect' | 'run' | 'merge' | 'abandon' | 'cleanup' | 'retest' | null;

const statusLabels: Record<string, string> = {
  REQUESTED: 'Запрошено',
  PREPARING: 'Готовится',
  READY: 'Готово',
  RUNNING: 'Выполняется',
  CHECKING: 'Проверяется',
  DEFECT_FOUND: 'Есть дефект',
  READY_FOR_REVIEW: 'Готово к ревью',
  MERGE_BLOCKED: 'Объединение заблокировано',
  MERGING: 'Объединение выполняется',
  MERGED: 'Изменения объединены',
  ABANDONED: 'Закрыто без объединения',
  CLEANED: 'Очищено',
  FAILED: 'Ошибка',
};

const help = {
  worktree: 'Отдельная рабочая директория Git для этой задачи. Изменения не попадают в основную директорию до merge.',
  profile: 'Снимок режима выполнения на момент старта задачи. Нужен, чтобы политика не менялась незаметно.',
  fingerprint: 'Короткий отпечаток политики режима. Если политика изменилась, merge требует повторной проверки.',
  mergeGate: 'Проверка готовности: выполненные шаги, доказательства, дефекты, состояние исходного кода и проверки интерфейса.',
  cleanup: 'Удаляет только управляемый worktree после merge или отказа. История и evidence остаются.',
  uiEvidence: 'Результат реального сценария через встроенный браузер Codex.',
  route: 'Система сама строит короткий маршрут из подходящих агентов. Пользователь формулирует задачу, а не выбирает агента из каталога.',
  ownership: 'Worker ownership gate: шаг может записывать checks, defects и artifacts только в свой workspace/run/routeStepId/agentId.',
  lifecycle: 'Agent workspace lifecycle: base ref verification, локальный ignore для managed root, include-list, lock/liveness и safe cleanup policy.',
};

const roleLabels: Record<string, string> = {
  ORCHESTRATOR: 'Оркестратор',
  WORKER: 'Воркер',
  REVIEWER: 'Ревьюер',
  GATE: 'Gate',
};

const routeStatusLabels: Record<string, string> = {
  RECOMMENDED: 'Рекомендован',
  PLANNING_ONLY: 'Только планирование',
  FROZEN: 'Зафиксирован',
  RUNNING: 'Выполняется',
  COMPLETED: 'Завершён',
  BLOCKED: 'Заблокирован',
  FAILED: 'Ошибка',
};

const asRoute = (value: unknown): AgentTaskWorkspaceRoute | null => {
  if (!value || typeof value !== 'object') return null;
  const route = value as Partial<AgentTaskWorkspaceRoute>;
  return typeof route.routeId === 'string' && Array.isArray(route.steps)
    ? route as AgentTaskWorkspaceRoute
    : null;
};

const formatDate = (value?: string | null) => {
  if (!value) return 'нет';
  return new Intl.DateTimeFormat('ru-RU', {
    dateStyle: 'short',
    timeStyle: 'medium',
  }).format(new Date(value));
};

const compact = (value?: string | null, max = 42) => {
  if (!value) return 'нет';
  return value.length > max ? `${value.slice(0, max - 1)}…` : value;
};

const isOpenDefect = (defect: AgentTaskWorkspaceDefect) => (
  defect.status === 'OPEN' || defect.status === 'RETEST_FAILED' || defect.retestStatus === 'PENDING'
);

const apiError = (error: unknown) => (
  error instanceof Error ? error.message : 'Операция завершилась ошибкой'
);

const Stat = ({ label, value }: { label: string; value: number }) => (
  <div className={styles.stat}>
    <span>{label}</span>
    <strong>{value}</strong>
  </div>
);

const HelpLabel = ({ children, content }: { children: React.ReactNode; content: string }) => (
  <Tooltip content={content} position="top">
    <span className={styles.helpLabel}>{children}</span>
  </Tooltip>
);

export const AgentTaskWorkspacesPage: React.FC = () => {
  const queryClient = useQueryClient();
  const [status, setStatus] = useState('');
  const [runtimeModeId, setRuntimeModeId] = useState('');
  const [search, setSearch] = useState('');
  const [onlyOpenDefects, setOnlyOpenDefects] = useState(false);
  const [cleanupRequired, setCleanupRequired] = useState(false);
  const [selectedId, setSelectedId] = useState('');
  const [modal, setModal] = useState<ModalKind>(null);
  const [mergeGate, setMergeGate] = useState<AgentTaskWorkspaceMergeGate | null>(null);

  const workspacesQuery = useQuery({
    queryKey: [...WORKSPACES_QUERY, status, runtimeModeId, search, onlyOpenDefects, cleanupRequired],
    queryFn: () => api.listAgentTaskWorkspaces({
      status: status || undefined,
      runtimeModeId: runtimeModeId || undefined,
      q: search || undefined,
      hasOpenDefects: onlyOpenDefects || undefined,
      cleanupRequired: cleanupRequired || undefined,
      limit: 100,
    }),
  });

  const workspaces = workspacesQuery.data ?? [];
  const effectiveSelectedId = selectedId || workspaces[0]?.id || '';

  const detailQuery = useQuery({
    queryKey: [...WORKSPACES_QUERY, 'detail', effectiveSelectedId],
    queryFn: () => api.getAgentTaskWorkspaceDetail(effectiveSelectedId),
    enabled: Boolean(effectiveSelectedId),
  });

  const diffQuery = useQuery({
    queryKey: [...WORKSPACES_QUERY, 'diff', effectiveSelectedId],
    queryFn: () => api.getAgentTaskWorkspaceDiff(effectiveSelectedId),
    enabled: Boolean(effectiveSelectedId),
  });

  const detail = detailQuery.data;
  const selected = detail?.workspace ?? workspaces.find((item) => item.id === effectiveSelectedId) ?? null;
  const openDefect = detail?.defects.find(isOpenDefect) ?? null;

  const counts = useMemo(() => ({
    active: workspaces.filter((item) => ['READY', 'RUNNING', 'CHECKING', 'DEFECT_FOUND', 'READY_FOR_REVIEW', 'MERGE_BLOCKED'].includes(item.status)).length,
    failed: workspaces.filter((item) => item.status === 'FAILED').length,
    review: workspaces.filter((item) => item.status === 'READY_FOR_REVIEW').length,
    cleanup: workspaces.filter((item) => item.cleanupRequired).length,
  }), [workspaces]);

  const invalidate = async () => {
    await queryClient.invalidateQueries({ queryKey: WORKSPACES_QUERY });
  };

  const createMutation = useMutation({
    mutationFn: (request: CreateAgentTaskWorkspaceRequest) => api.createAgentTaskWorkspace(request),
    onSuccess: async (workspace) => {
      setSelectedId(workspace.id);
      setModal(null);
      toast.success('Окружение создано');
      await invalidate();
    },
    onError: (error) => toast.error(apiError(error)),
  });

  const commandMutation = useMutation({
    mutationFn: async ({ kind, workspaceId, reason }: { kind: Exclude<ModalKind, 'create' | 'check' | 'defect' | 'retest' | null>; workspaceId: string; reason: string }) => {
      const command = { actor: 'Codex', reason, evidence: { source: 'ui', page: '/agent-runtime/task-workspaces' } };
      if (kind === 'run') return api.startAgentTaskWorkspaceRun(workspaceId, command);
      if (kind === 'merge') {
        const result = await api.runAgentTaskWorkspaceMergeGate(workspaceId, command);
        setMergeGate(result);
        return selected as AgentTaskWorkspace;
      }
      if (kind === 'abandon') return api.abandonAgentTaskWorkspace(workspaceId, command);
      if (kind === 'cleanup') return api.cleanupAgentTaskWorkspace(workspaceId, command);
      return selected as AgentTaskWorkspace;
    },
    onSuccess: async () => {
      if (modal !== 'merge') {
        setModal(null);
      }
      await invalidate();
      toast.success('Действие выполнено');
    },
    onError: (error) => toast.error(apiError(error)),
  });

  const checkMutation = useMutation({
    mutationFn: (request: RecordAgentTaskWorkspaceCheckRequest) => api.recordAgentTaskWorkspaceCheck(effectiveSelectedId, request),
    onSuccess: async () => {
      setModal(null);
      toast.success('Проверка зафиксирована');
      await invalidate();
    },
    onError: (error) => toast.error(apiError(error)),
  });

  const defectMutation = useMutation({
    mutationFn: (request: RecordAgentTaskWorkspaceDefectRequest) => api.recordAgentTaskWorkspaceDefect(effectiveSelectedId, request),
    onSuccess: async () => {
      setModal(null);
      toast.success('Дефект зафиксирован');
      await invalidate();
    },
    onError: (error) => toast.error(apiError(error)),
  });

  const retestMutation = useMutation({
    mutationFn: (request: { defectId: string; fixSummary: string; runId: string; executionReceiptId: string }) => api.retestAgentTaskWorkspaceDefect(effectiveSelectedId, request.defectId, {
      fixSummary: request.fixSummary,
      summary: 'Результат повторного прогона получен из проверяемой квитанции',
      runId: request.runId,
      executionReceiptId: request.executionReceiptId,
      evidence: { source: 'ui' },
    }),
    onSuccess: async () => {
      setModal(null);
      toast.success('Результат повторного прогона обработан');
      await invalidate();
    },
    onError: (error) => toast.error(apiError(error)),
  });

  return (
    <div className={styles.page}>
      <div className={styles.content}>
        <header className={styles.header}>
          <div>
            <div className={styles.breadcrumbs}>Агенты / Агентский режим</div>
            <h1>Рабочие окружения задач</h1>
            <p>Изолированные Git worktree для агентских задач с frozen runtime profile, проверками и evidence.</p>
          </div>
          <button type="button" className={styles.primaryButton} onClick={() => setModal('create')}>
            <GitBranch size={16} /> Создать окружение
          </button>
        </header>

        <section className={styles.stats} aria-label="Сводка рабочих окружений">
          <Stat label="Активные" value={counts.active} />
          <Stat label="С ошибками" value={counts.failed} />
          <Stat label="Ждут проверки" value={counts.review} />
          <Stat label="Требуют очистки" value={counts.cleanup} />
        </section>

        <section className={styles.toolbar} aria-label="Фильтры рабочих окружений">
          <label>
            <span>Статус</span>
            <select value={status} onChange={(event) => setStatus(event.target.value)}>
              {STATUS_OPTIONS.map((option) => <option key={option.value} value={option.value}>{option.label}</option>)}
            </select>
          </label>
          <label>
            <span>Режим</span>
            <select value={runtimeModeId} onChange={(event) => setRuntimeModeId(event.target.value)}>
              <option value="">Все режимы</option>
              {RUNTIME_MODES.map((option) => <option key={option.value} value={option.value}>{option.label}</option>)}
            </select>
          </label>
          <label>
            <span>Поиск</span>
            <input value={search} onChange={(event) => setSearch(event.target.value)} placeholder="Задача, ветка, путь" />
          </label>
          <label className={styles.checkbox}>
            <input type="checkbox" checked={onlyOpenDefects} onChange={(event) => setOnlyOpenDefects(event.target.checked)} />
            <span>Только открытые дефекты</span>
          </label>
          <label className={styles.checkbox}>
            <input type="checkbox" checked={cleanupRequired} onChange={(event) => setCleanupRequired(event.target.checked)} />
            <span>Нужна очистка</span>
          </label>
        </section>

        <main className={styles.workspaceGrid}>
          <section className={styles.listPanel} aria-label="Список окружений">
            {workspacesQuery.isLoading && <div className={styles.empty}>Загружаем окружения...</div>}
            {!workspacesQuery.isLoading && workspaces.length === 0 && (
              <div className={styles.empty}>Окружения задач пока не созданы. Создайте окружение из task board или этой страницы.</div>
            )}
            {workspaces.map((workspace) => (
              <button
                type="button"
                key={workspace.id}
                className={`${styles.workspaceRow} ${workspace.id === effectiveSelectedId ? styles.workspaceRowActive : ''}`}
                onClick={() => setSelectedId(workspace.id)}
              >
                <span>
                  <strong>{workspace.taskTitle || 'Без названия'}</strong>
                  <small>{workspace.branchName || 'ветка не создана'}</small>
                </span>
                <span className={`${styles.status} ${styles[`status${workspace.status}`] || ''}`}>{statusLabels[workspace.status] || workspace.status}</span>
                <span className={styles.rowMeta}>{workspace.runtimeModeId}</span>
                <span className={styles.rowMeta}>{formatDate(workspace.updatedAt)}</span>
              </button>
            ))}
          </section>

          <section className={styles.detailPanel} aria-label="Детали окружения">
            {!selected && <div className={styles.empty}>Выберите окружение, чтобы увидеть детали.</div>}
            {selected && (
              <WorkspaceDetail
                detail={detail}
                workspace={selected}
                diffSummary={diffQuery.data?.summary || ''}
                diffWarnings={diffQuery.data?.warnings || []}
                changedFiles={diffQuery.data?.changedFiles || []}
                unifiedDiff={diffQuery.data?.unifiedDiff || ''}
                openDefect={openDefect}
                onAction={(kind) => {
                  setMergeGate(null);
                  setModal(kind);
                }}
              />
            )}
          </section>
        </main>
      </div>

      {modal === 'create' && (
        <CreateWorkspaceModal
          isPending={createMutation.isPending}
          onClose={() => setModal(null)}
          onSubmit={(request) => createMutation.mutate(request)}
        />
      )}
      {modal === 'check' && selected && (
        <CheckModal
          isPending={checkMutation.isPending}
          onClose={() => setModal(null)}
          onSubmit={(request) => checkMutation.mutate(request)}
        />
      )}
      {modal === 'defect' && selected && (
        <DefectModal
          isPending={defectMutation.isPending}
          onClose={() => setModal(null)}
          onSubmit={(request) => defectMutation.mutate(request)}
        />
      )}
      {modal === 'retest' && selected && openDefect && (
        <RetestModal
          defect={openDefect}
          isPending={retestMutation.isPending}
          onClose={() => setModal(null)}
          onSubmit={(request) => retestMutation.mutate({ defectId: openDefect.id, ...request })}
        />
      )}
      {modal && ['run', 'merge', 'abandon', 'cleanup'].includes(modal) && selected && (
        <CommandModal
          kind={modal as 'run' | 'merge' | 'abandon' | 'cleanup'}
          workspace={selected}
          mergeGate={mergeGate}
          isPending={commandMutation.isPending}
          onClose={() => setModal(null)}
          onSubmit={(reason) => commandMutation.mutate({ kind: modal as 'run' | 'merge' | 'abandon' | 'cleanup', workspaceId: selected.id, reason })}
        />
      )}
    </div>
  );
};

const WorkspaceDetail = ({
  workspace,
  detail,
  diffSummary,
  diffWarnings,
  changedFiles,
  unifiedDiff,
  openDefect,
  onAction,
}: {
  workspace: AgentTaskWorkspace;
  detail?: AgentTaskWorkspaceDetail;
  diffSummary: string;
  diffWarnings: string[];
  changedFiles: string[];
  unifiedDiff: string;
  openDefect: AgentTaskWorkspaceDefect | null;
  onAction: (kind: Exclude<ModalKind, 'create' | null>) => void;
}) => {
  const route = asRoute(workspace.agentRoute);
  return (
  <>
    <div className={styles.detailHeader}>
      <div>
        <h2>{workspace.taskTitle || 'Рабочее окружение'}</h2>
        <div className={styles.detailMeta}>
          <span>{statusLabels[workspace.status] || workspace.status}</span>
          <span>{workspace.runtimeModeId}</span>
          <span>{compact(workspace.id, 18)}</span>
        </div>
      </div>
      <div className={styles.actions}>
        <button type="button" className={styles.secondaryButton} onClick={() => onAction('run')} title="Создаёт настоящий долговечный запуск и задачи его шагов"><Play size={15} /> Запустить</button>
        <button type="button" className={styles.secondaryButton} onClick={() => onAction('check')}><CheckCircle2 size={15} /> Проверка</button>
        <button type="button" className={styles.secondaryButton} onClick={() => onAction('defect')}><AlertTriangle size={15} /> Дефект</button>
        <button type="button" className={styles.secondaryButton} disabled={!openDefect} onClick={() => onAction('retest')} title="Нужны отдельный запуск и его проверяемая квитанция"><RotateCcw size={15} /> Повторный прогон</button>
        <button type="button" className={styles.secondaryButton} onClick={() => onAction('merge')}><GitCompare size={15} /> Готовность</button>
        <button type="button" className={styles.secondaryButton} onClick={() => onAction('abandon')}><Wrench size={15} /> Отказ</button>
        <button type="button" className={styles.secondaryButton} onClick={() => onAction('cleanup')}><Trash2 size={15} /> Очистка</button>
      </div>
    </div>

    <div className={styles.infoGrid}>
      <Info label="Worktree" value={workspace.worktreePath || 'не создан'} help={help.worktree} />
      <Info label="Ветка" value={workspace.branchName || 'не создана'} />
      <Info label="Base ref" value={workspace.baseRef || 'HEAD'} />
      <Info label="Обновлено" value={formatDate(workspace.updatedAt)} />
      <Info label="Frozen profile" value={workspace.runtimeProfileStatus} help={help.profile} />
      <Info label="Fingerprint" value={workspace.runtimeModeFingerprint} help={help.fingerprint} />
      <Info label="Route" value={workspace.routeStatus ? routeStatusLabels[workspace.routeStatus] || workspace.routeStatus : 'не построен'} help={help.route} />
    </div>

    {workspace.failureMessage && <div className={styles.errorBox}>Git операция не выполнена. {workspace.failureMessage}</div>}
    {diffWarnings.length > 0 && (
      <div className={styles.warningBox}>
        {diffWarnings.map((warning) => <span key={warning}>{warning}</span>)}
      </div>
    )}

    <RoutePanel
      route={route}
      lifecycle={workspace.worktreeLifecycle ?? {}}
    />

    <div className={styles.columns}>
      <Panel title="Безопасный diff" helpText="Diff очищается от секретов и больших raw payloads.">
        {changedFiles.length > 0 && (
          <ul className={styles.fileList}>
            {changedFiles.map((file) => <li key={file}>{file}</li>)}
          </ul>
        )}
        <pre className={styles.diff}>{unifiedDiff || diffSummary || 'Изменений в worktree пока нет.'}</pre>
      </Panel>

      <Panel title="Проверки" helpText={help.uiEvidence}>
        <ItemList
          items={detail?.checks ?? []}
          empty="Проверки пока не зафиксированы."
          render={(check: AgentTaskWorkspaceCheck) => (
            <div className={styles.item}>
              <strong>{check.checkType}</strong>
              <span>{check.status} · {check.summary || 'без описания'}</span>
              {check.routeStepId && <small>Route step: {check.routeStepId} · {check.assignedAgentId || 'agent не указан'}</small>}
              <code>{check.command || 'команда не указана'}</code>
            </div>
          )}
        />
      </Panel>
    </div>

    <div className={styles.columns}>
      <Panel title="Дефекты и ретест">
        <ItemList
          items={detail?.defects ?? []}
          empty="Дефекты не зафиксированы."
          render={(defect: AgentTaskWorkspaceDefect) => (
            <div className={styles.item}>
              <strong>{defect.scenarioId || 'DEF-WT'} · {defect.status}</strong>
              <span>{defect.observed || 'нет observed'}</span>
              {defect.routeStepId && <small>Route step: {defect.routeStepId} · {defect.assignedAgentId || 'agent не указан'}</small>}
              <small>Ретест: {defect.retestStatus || 'нет'}</small>
            </div>
          )}
        />
      </Panel>

      <Panel title="Журнал событий">
        <ItemList
          items={detail?.events ?? []}
          empty="Событий пока нет."
          render={(event) => (
            <div className={styles.item}>
              <strong>{event.eventType}</strong>
              <span>{event.statusBefore || 'none'} → {event.statusAfter || 'none'}</span>
              <small>{formatDate(event.createdAt)} · {event.actor || 'system'}</small>
            </div>
          )}
        />
      </Panel>
    </div>
  </>
  );
};

const RoutePanel = ({
  route,
  lifecycle,
}: {
  route: AgentTaskWorkspaceRoute | null;
  lifecycle: Record<string, unknown>;
}) => {
  const baseSync = lifecycle?.baseSync && typeof lifecycle.baseSync === 'object'
    ? lifecycle.baseSync as Record<string, unknown>
    : {};
  const lock = lifecycle?.lock && typeof lifecycle.lock === 'object'
    ? lifecycle.lock as Record<string, unknown>
    : {};
  const includeList = Array.isArray(lifecycle?.includeList) ? lifecycle.includeList as string[] : [];

  return (
    <section className={styles.routePanel} aria-label="Рекомендованный маршрут агентов">
      <div className={styles.routeHeader}>
        <div>
          <h3><Network size={16} /> <HelpLabel content={help.route}>Рекомендованный маршрут</HelpLabel></h3>
          <p>{route?.summary || 'Маршрут появится после создания окружения.'}</p>
        </div>
        <div className={styles.routeActions}>
          <span className={styles.routeStatus}>{route ? routeStatusLabels[route.status] || route.status : 'нет маршрута'}</span>
        </div>
      </div>

      {route && (
        <>
          <div className={styles.routeMeta}>
            <span><Bot size={14} /> {route.primaryAgentId || 'agent не выбран'}</span>
            <span>{Math.round((route.confidence ?? 0) * 100)}%</span>
            <span>{route.recommendationReason || 'Причина не указана'}</span>
          </div>
          <RouteOutcome route={route} />
          <div className={styles.routeSteps}>
            {route.steps.map((step) => <RouteStepCard key={step.stepId} step={step} />)}
          </div>
          <div className={styles.lifecycleGrid}>
            <Info label="Base sync" value={`${String(baseSync.baseRef ?? 'HEAD')} · ${String(baseSync.verified ?? false)}`} help={help.lifecycle} />
            <Info label="Lock" value={String(lock.status ?? 'нет')} help={help.lifecycle} />
            <Info label="Include-list" value={includeList.length > 0 ? includeList.join(', ') : 'нет'} help={help.lifecycle} />
          </div>
        </>
      )}
    </section>
  );
};

const RouteOutcome = ({ route }: { route: AgentTaskWorkspaceRoute }) => {
  const outcome = route.outcome;
  const resultItems = Array.isArray(outcome?.resultItems) ? outcome.resultItems : [];
  const evidenceItems = Array.isArray(outcome?.evidenceRequirements) ? outcome.evidenceRequirements : [];
  const safetyNotice = typeof outcome?.safetyNotice === 'string' ? outcome.safetyNotice : '';

  if (resultItems.length === 0 && evidenceItems.length === 0 && !safetyNotice) {
    return null;
  }

  return (
    <div className={styles.routeOutcome}>
      {resultItems.length > 0 ? (
        <div>
          <strong>Что будет получено</strong>
          <ul>
            {resultItems.map((item) => <li key={item}>{item}</li>)}
          </ul>
        </div>
      ) : null}
      {evidenceItems.length > 0 ? (
        <div>
          <strong>Evidence</strong>
          <ul>
            {evidenceItems.map((item) => <li key={item}>{item}</li>)}
          </ul>
        </div>
      ) : null}
      {safetyNotice ? <p>{safetyNotice}</p> : null}
    </div>
  );
};

const RouteStepCard = ({ step }: { step: AgentTaskWorkspaceRouteStep }) => (
  <div className={styles.routeStep}>
    <div className={styles.routeStepTop}>
      <span className={styles.rolePill}>{roleLabels[step.role] || step.role}</span>
      <strong>{step.displayName || step.stepId}</strong>
      <small>{step.status}</small>
    </div>
    <code>{step.agentId}</code>
    <p>{step.reason || 'Причина не указана'}</p>
    <div className={styles.routeStepMeta}>
      <span>{step.runtimeModeId || 'runtime mode не указан'}</span>
      <span>{compact(step.runtimeModeFingerprint, 24)}</span>
      <span><HelpLabel content={help.ownership}>scope</HelpLabel>: {step.stepId}</span>
    </div>
    <div className={styles.artifactList}>
      {step.expectedArtifacts.map((artifact) => <span key={artifact}>{artifact}</span>)}
    </div>
  </div>
);

const Info = ({ label, value, help: helpText }: { label: string; value: string; help?: string }) => (
  <div className={styles.info}>
    {helpText ? <HelpLabel content={helpText}>{label}</HelpLabel> : <span>{label}</span>}
    <strong title={value}>{value}</strong>
  </div>
);

const Panel = ({ title, helpText, children }: { title: string; helpText?: string; children: React.ReactNode }) => (
  <section className={styles.panel}>
    <h3>{helpText ? <HelpLabel content={helpText}>{title}</HelpLabel> : title}</h3>
    {children}
  </section>
);

const ItemList = <T,>({ items, empty, render }: { items: T[]; empty: string; render: (item: T) => React.ReactNode }) => (
  <div className={styles.itemList}>
    {items.length === 0 ? <div className={styles.emptySmall}>{empty}</div> : items.map((item, index) => (
      <React.Fragment key={index}>{render(item)}</React.Fragment>
    ))}
  </div>
);

const Dialog = ({ title, children, onClose }: { title: string; children: React.ReactNode; onClose: () => void }) => (
  <div className={styles.modalBackdrop}>
    <div className={styles.modal} role="dialog" aria-modal="true" aria-labelledby="task-workspace-modal-title">
      <div className={styles.modalHeader}>
        <h2 id="task-workspace-modal-title">{title}</h2>
        <button type="button" aria-label="Закрыть окно" onClick={onClose}>×</button>
      </div>
      {children}
    </div>
  </div>
);

const CreateWorkspaceModal = ({ isPending, onClose, onSubmit }: {
  isPending: boolean;
  onClose: () => void;
  onSubmit: (request: CreateAgentTaskWorkspaceRequest) => void;
}) => {
  const [taskTitle, setTaskTitle] = useState('WT UI smoke');
  const [baseRef, setBaseRef] = useState('HEAD');
  const [runtimeModeId, setRuntimeModeId] = useState('ARCHITECT_PLAN');
  const [reason, setReason] = useState('Изолировать реализацию задачи в отдельном worktree');
  const [error, setError] = useState('');

  const submit = () => {
    if (!taskTitle.trim()) return setError('Укажите задачу');
    if (!baseRef.trim()) return setError('Укажите базовую ветку');
    if (!reason.trim()) return setError('Укажите причину создания окружения');
    setError('');
    onSubmit({ taskTitle, baseRef, runtimeModeId, actor: 'Codex', reason });
  };

  return (
    <Dialog title="Создать окружение" onClose={onClose}>
      <div className={styles.formGrid}>
        <label><span>Задача</span><input value={taskTitle} onChange={(event) => setTaskTitle(event.target.value)} /></label>
        <label><span>Base ref</span><input value={baseRef} onChange={(event) => setBaseRef(event.target.value)} /></label>
        <label>
          <span>Runtime mode</span>
          <select value={runtimeModeId} onChange={(event) => setRuntimeModeId(event.target.value)}>
            {RUNTIME_MODES.map((option) => <option key={option.value} value={option.value}>{option.label}</option>)}
          </select>
        </label>
        <label className={styles.fullWidth}><span>Причина</span><textarea value={reason} onChange={(event) => setReason(event.target.value)} /></label>
      </div>
      {error && <div className={styles.validation}>{error}</div>}
      <ModalActions onClose={onClose} onSubmit={submit} submitLabel="Создать" isPending={isPending} />
    </Dialog>
  );
};

const CheckModal = ({ isPending, onClose, onSubmit }: {
  isPending: boolean;
  onClose: () => void;
  onSubmit: (request: RecordAgentTaskWorkspaceCheckRequest) => void;
}) => {
  const [checkType, setCheckType] = useState('UI_CODEX_BROWSER');
  const [command, setCommand] = useState('Ручное наблюдение тестировщика');
  const [summary, setSummary] = useState('');
  const [error, setError] = useState('');
  const submit = () => {
    if (!summary.trim()) return setError('Укажите результат проверки');
    setError('');
    onSubmit({
      checkType,
      command,
      status: 'UNKNOWN',
      summary,
      evidence: { source: 'ui', manualObservation: true },
    });
  };
  return (
    <Dialog title="Добавить ручное наблюдение" onClose={onClose}>
      <div className={styles.referenceBox}>
        Ручная запись сохраняется со статусом «не подтверждено». Успех появляется только из квитанции настоящего запуска.
      </div>
      <div className={styles.formGrid}>
        <label><span>Тип</span><select value={checkType} onChange={(event) => setCheckType(event.target.value)}><option value="UI_CODEX_BROWSER">UI_CODEX_BROWSER</option><option value="BACKEND_TEST">BACKEND_TEST</option><option value="FRONTEND_TEST">FRONTEND_TEST</option><option value="BUILD">BUILD</option></select></label>
        <label><span>Статус</span><input value="UNKNOWN — не подтверждено" readOnly /></label>
        <label className={styles.fullWidth}><span>Источник наблюдения</span><input value={command} onChange={(event) => setCommand(event.target.value)} /></label>
        <label className={styles.fullWidth}><span>Итог</span><textarea value={summary} onChange={(event) => setSummary(event.target.value)} /></label>
      </div>
      {error && <div className={styles.validation}>{error}</div>}
      <ModalActions onClose={onClose} onSubmit={submit} submitLabel="Сохранить наблюдение" isPending={isPending} />
    </Dialog>
  );
};

const DefectModal = ({ isPending, onClose, onSubmit }: {
  isPending: boolean;
  onClose: () => void;
  onSubmit: (request: RecordAgentTaskWorkspaceDefectRequest) => void;
}) => {
  const [scenarioId, setScenarioId] = useState('UI-WT-001');
  const [severity, setSeverity] = useState('S2');
  const [confirmedFindingId, setConfirmedFindingId] = useState('');
  const [observed, setObserved] = useState('');
  const [expected, setExpected] = useState('');
  const [error, setError] = useState('');
  const submit = () => {
    if (!observed.trim()) return setError('Укажите фактическое поведение');
    if (!expected.trim()) return setError('Укажите ожидаемое поведение');
    if (!/^[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i.test(confirmedFindingId.trim())) {
      return setError('Укажите UUID подтверждённой находки');
    }
    setError('');
    onSubmit({ scenarioId, severity, observed, expected, evidence: { source: 'ui', confirmedFindingId: confirmedFindingId.trim() } });
  };
  return (
    <Dialog title="Зафиксировать дефект" onClose={onClose}>
      <div className={styles.referenceBox}>Дефект создаётся только из находки, подтверждённой проверяемой квитанцией.</div>
      <div className={styles.formGrid}>
        <label><span>Сценарий</span><input value={scenarioId} onChange={(event) => setScenarioId(event.target.value)} /></label>
        <label><span>Severity</span><select value={severity} onChange={(event) => setSeverity(event.target.value)}><option>S1</option><option>S2</option><option>S3</option></select></label>
        <label className={styles.fullWidth}><span>UUID подтверждённой находки</span><input value={confirmedFindingId} onChange={(event) => setConfirmedFindingId(event.target.value)} /></label>
        <label className={styles.fullWidth}><span>Фактически</span><textarea value={observed} onChange={(event) => setObserved(event.target.value)} /></label>
        <label className={styles.fullWidth}><span>Ожидалось</span><textarea value={expected} onChange={(event) => setExpected(event.target.value)} /></label>
      </div>
      {error && <div className={styles.validation}>{error}</div>}
      <ModalActions onClose={onClose} onSubmit={submit} submitLabel="Сохранить дефект" isPending={isPending} />
    </Dialog>
  );
};

const RetestModal = ({ defect, isPending, onClose, onSubmit }: {
  defect: AgentTaskWorkspaceDefect;
  isPending: boolean;
  onClose: () => void;
  onSubmit: (request: { fixSummary: string; runId: string; executionReceiptId: string }) => void;
}) => {
  const [fixSummary, setFixSummary] = useState('');
  const [runId, setRunId] = useState('');
  const [executionReceiptId, setExecutionReceiptId] = useState('');
  const [error, setError] = useState('');
  const submit = () => {
    if (!fixSummary.trim()) return setError('Укажите что было исправлено');
    const uuid = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;
    if (!uuid.test(runId.trim())) return setError('Укажите UUID отдельного повторного запуска');
    if (!uuid.test(executionReceiptId.trim())) return setError('Укажите UUID квитанции повторного запуска');
    setError('');
    onSubmit({ fixSummary: fixSummary.trim(), runId: runId.trim(), executionReceiptId: executionReceiptId.trim() });
  };
  return (
    <Dialog title="Обработать повторный прогон" onClose={onClose}>
      <div className={styles.referenceBox}>Дефект: {defect.scenarioId} · {defect.observed}</div>
      <label className={styles.singleField}><span>Исправление</span><textarea value={fixSummary} onChange={(event) => setFixSummary(event.target.value)} /></label>
      <label className={styles.singleField}><span>UUID отдельного запуска</span><input value={runId} onChange={(event) => setRunId(event.target.value)} /></label>
      <label className={styles.singleField}><span>UUID квитанции запуска</span><input value={executionReceiptId} onChange={(event) => setExecutionReceiptId(event.target.value)} /></label>
      {error && <div className={styles.validation}>{error}</div>}
      <ModalActions onClose={onClose} onSubmit={submit} submitLabel="Проверить квитанцию" isPending={isPending} />
    </Dialog>
  );
};

const CommandModal = ({ kind, workspace, mergeGate, isPending, onClose, onSubmit }: {
  kind: 'run' | 'merge' | 'abandon' | 'cleanup';
  workspace: AgentTaskWorkspace;
  mergeGate: AgentTaskWorkspaceMergeGate | null;
  isPending: boolean;
  onClose: () => void;
  onSubmit: (reason: string) => void;
}) => {
  const labels = {
    run: ['Запустить задачу', 'Укажите причину запуска'],
    merge: ['Проверить готовность', 'Укажите причину проверки готовности'],
    abandon: ['Закрыть без объединения', 'Укажите причину отказа от окружения'],
    cleanup: ['Очистить окружение', 'Укажите причину очистки'],
  } as const;
  const [reason, setReason] = useState<string>(labels[kind][1]);
  const [error, setError] = useState('');
  const submit = () => {
    if (!reason.trim()) return setError(kind === 'cleanup' ? 'Укажите причину очистки' : 'Укажите причину действия');
    setError('');
    onSubmit(reason);
  };
  return (
    <Dialog title={labels[kind][0]} onClose={onClose}>
      <div className={styles.referenceBox}>
        {workspace.taskTitle} · {workspace.branchName || workspace.id}
        {kind === 'cleanup' && <div><HelpLabel content={help.cleanup}>Cleanup</HelpLabel>: {workspace.worktreePath}</div>}
        {kind === 'merge' && <div><HelpLabel content={help.mergeGate}>Готовность</HelpLabel>: шаги, доказательства, дефекты и состояние исходного кода</div>}
      </div>
      <label className={styles.singleField}><span>Причина</span><textarea value={reason} onChange={(event) => setReason(event.target.value)} /></label>
      {mergeGate && (
        <div className={mergeGate.allowed ? styles.successBox : styles.warningBox}>
          <strong>{mergeGate.allowed ? 'Готово к ручному объединению' : 'Объединение заблокировано'}</strong>
          {mergeGate.blockedReasons.map((item) => <span key={item}>{item}</span>)}
          {mergeGate.passed.map((item) => <span key={item}>{item}</span>)}
        </div>
      )}
      {error && <div className={styles.validation}>{error}</div>}
      <ModalActions onClose={onClose} onSubmit={submit} submitLabel={kind === 'merge' ? 'Проверить' : 'Выполнить'} isPending={isPending} />
    </Dialog>
  );
};

const ModalActions = ({ onClose, onSubmit, submitLabel, isPending }: {
  onClose: () => void;
  onSubmit: () => void;
  submitLabel: string;
  isPending: boolean;
}) => (
  <div className={styles.modalActions}>
    <button type="button" className={styles.secondaryButton} onClick={onClose}>Отмена</button>
    <button type="button" className={styles.primaryButton} onClick={onSubmit} disabled={isPending}>{isPending ? 'Выполняется...' : submitLabel}</button>
  </div>
);

export default AgentTaskWorkspacesPage;
