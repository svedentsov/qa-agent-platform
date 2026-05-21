import React, { useMemo, useState } from 'react';
import toast from 'react-hot-toast';
import {
  Bell,
  Check,
  CheckCircle2,
  Clock3,
  Edit3,
  FileText,
  Lock,
  MoreVertical,
  Plus,
  Route,
  Save,
  Search,
  Settings,
  ShieldAlert,
  UserRound,
  X,
} from 'lucide-react';
import { SectionPanel } from '../components/molecules/SectionPanel';
import { StatusPill } from '../components/atoms/StatusPill';
import { AgentOpsGovernanceTemplate } from '../templates/AgentOpsGovernanceTemplate';
import {
  useAcknowledgeAlert,
  useAssignAlert,
  useAlertsEscalationsWorkspace,
  useCommentAlert,
  useCreateAlertsEscalationsRule,
  useCreateEscalationChain,
  useDryRunAlertsEscalationsRules,
  useResolveAlert,
  useSnoozeAlert,
  useUpdateAlertsEscalationsRule,
  useUpdateAlertsEscalationsRuleEnabled,
  useUpdateEscalationChain,
} from '../hooks/useAgentOpsGovernanceQueries';
import {
  AlertsEscalationsAlertActionPayload,
  AlertsEscalationsChainDto,
  AlertsEscalationsDryRunResponse,
  AlertsEscalationsRecentAlertDto,
  AlertsEscalationsRulePayload,
  AlertsEscalationsRuleRowDto,
  AlertsEscalationsWorkspaceQuery,
} from '../types';
import { getCurrentActor } from '../utils/currentActor';
import styles from '../styles/AgentOpsGovernance.module.css';

type RuleModalState = { mode: 'create' | 'edit'; rule?: AlertsEscalationsRuleRowDto } | null;
type ChainModalState = { mode: 'create' | 'edit'; chain: AlertsEscalationsChainDto } | null;
type AlertsTab = 'rules' | 'chains' | 'channels' | 'templates' | 'settings';
type AlertActionState = { type: 'assign' | 'snooze' | 'comment'; alert: AlertsEscalationsRecentAlertDto } | null;

interface RuleFormState {
  sourceCode: string;
  displayName: string;
  description: string;
  conditionLabel: string;
  severity: string;
  routingTarget: string;
  ownerTeam: string;
  escalationDelayMinutes: string;
  escalationChainId: string;
  notificationChannels: string;
  actionCodes: string;
  confirmationRequired: boolean;
  active: boolean;
}

const defaultRuleForm: RuleFormState = {
  sourceCode: '',
  displayName: '',
  description: '',
  conditionLabel: '',
  severity: 'warning',
  routingTarget: '',
  ownerTeam: '',
  escalationDelayMinutes: '30',
  escalationChainId: '',
  notificationChannels: '',
  actionCodes: '',
  confirmationRequired: false,
  active: true,
};

const sourceTypeLabel = (value?: string | null): string => {
  switch (value) {
    case 'metric_rule':
      return 'Метрика';
    case 'group_rule':
      return 'Группа';
    case 'signal_quality_rule':
      return 'Сигналы';
    case 'custom':
      return 'Пользовательское';
    default:
      return value || '-';
  }
};

const severityLabel = (value: string): string => {
  switch (value) {
    case 'critical':
      return 'Критический';
    case 'high':
      return 'Высокий';
    case 'warning':
      return 'Предупреждение';
    case 'info':
      return 'Информационный';
    default:
      return value;
  }
};

const actionLabel = (value: string): string => {
  switch (value) {
    case 'notify':
      return 'Уведомить';
    case 'document':
      return 'Зафиксировать';
    case 'assign_owner':
      return 'Назначить владельца';
    case 'block_release':
      return 'Заблокировать релиз';
    case 'create_incident':
      return 'Создать инцидент';
    case 'create_incident_and_block_release':
      return 'Создать инцидент и заблокировать релиз';
    default:
      return value;
  }
};

const actionIcon = (value: string): React.ReactNode => {
  if (value.includes('block') || value.includes('lock')) {
    return <Lock size={15} />;
  }
  if (value.includes('assign') || value.includes('owner')) {
    return <UserRound size={15} />;
  }
  if (value.includes('document') || value.includes('incident')) {
    return <FileText size={15} />;
  }
  return <Bell size={15} />;
};

const compactDate = (value?: string | null): string => {
  if (!value) {
    return '-';
  }
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) {
    return value;
  }
  return new Intl.DateTimeFormat('ru-RU', {
    day: '2-digit',
    month: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
  }).format(date);
};

const csvToList = (value: string): string[] =>
  value
    .split(',')
    .map((item) => item.trim())
    .filter(Boolean);

const listToCsv = (value?: string[] | null): string => (value ?? []).join(', ');

const nextSnoozeValue = (): string => {
  const date = new Date(Date.now() + 30 * 60 * 1000);
  date.setSeconds(0, 0);
  return date.toISOString().slice(0, 16);
};

const ruleFormFromChain = (chain?: AlertsEscalationsChainDto): RuleFormState => {
  const primaryChannel = chain?.primaryChannel?.trim() || '';
  return {
    ...defaultRuleForm,
    routingTarget: primaryChannel,
    notificationChannels: primaryChannel,
    escalationChainId: chain?.id || '',
  };
};

const ruleToForm = (
  rule?: AlertsEscalationsRuleRowDto,
  chain?: AlertsEscalationsChainDto
): RuleFormState => {
  if (!rule) {
    return ruleFormFromChain(chain);
  }
  return {
    displayName: rule.displayName || '',
    sourceCode: rule.sourceCode || '',
    description: rule.description || '',
    conditionLabel: rule.conditionLabel || '',
    severity: rule.severity || 'warning',
    routingTarget: rule.routingTarget || '',
    ownerTeam: rule.ownerTeam || '',
    escalationDelayMinutes: String(rule.escalationDelayMinutes ?? 30),
    escalationChainId: rule.escalationChainId || '',
    notificationChannels: listToCsv(rule.notificationChannels),
    actionCodes: listToCsv(rule.actionCodes),
    confirmationRequired: rule.confirmationRequired,
    active: rule.active,
  };
};

interface AlertsSummary {
  totalRules: number;
  activeRules: number;
  criticalRules: number;
  escalationChains: number;
  activeAlerts: number;
  pendingConfirmation: number;
}

const createEmptyChainDraft = (): AlertsEscalationsChainDto => ({
  id: '',
  code: '',
  name: '',
  description: '',
  projectId: null,
  modelVersionId: null,
  ownerTeam: '',
  primaryChannel: '',
  primary: true,
  active: true,
  steps: [],
});

export const AlertsEscalationsPage: React.FC = () => {
  const [query, setQuery] = useState('');
  const [sourceType, setSourceType] = useState('all');
  const [severity, setSeverity] = useState('all');
  const [status, setStatus] = useState('all');
  const [activeOnly, setActiveOnly] = useState(true);
  const [selectedModelVersionId, setSelectedModelVersionId] = useState<string>('');
  const [ruleModal, setRuleModal] = useState<RuleModalState>(null);
  const [chainModal, setChainModal] = useState<ChainModalState>(null);
  const [selectedAlert, setSelectedAlert] = useState<AlertsEscalationsRecentAlertDto | null>(null);
  const [activeTab, setActiveTab] = useState<AlertsTab>('rules');
  const [alertAction, setAlertAction] = useState<AlertActionState>(null);
  const [dryRunScorecardId, setDryRunScorecardId] = useState('');
  const [dryRunResult, setDryRunResult] = useState<AlertsEscalationsDryRunResponse | null>(null);

  const workspaceQuery = useMemo<AlertsEscalationsWorkspaceQuery>(() => ({
    query: query.trim() || undefined,
    sourceType: sourceType !== 'all' ? sourceType : undefined,
    ruleSeverity: severity !== 'all' ? severity : undefined,
    ruleStatus: status !== 'all' ? status : undefined,
    activeOnly,
    modelVersionId: selectedModelVersionId || undefined,
    limit: 25,
  }), [activeOnly, query, selectedModelVersionId, severity, sourceType, status]);

  const workspace = useAlertsEscalationsWorkspace(workspaceQuery);
  const createRule = useCreateAlertsEscalationsRule();
  const updateRule = useUpdateAlertsEscalationsRule();
  const toggleRule = useUpdateAlertsEscalationsRuleEnabled();
  const acknowledgeAlert = useAcknowledgeAlert();
  const resolveAlert = useResolveAlert();
  const assignAlert = useAssignAlert();
  const snoozeAlert = useSnoozeAlert();
  const commentAlert = useCommentAlert();
  const dryRunRules = useDryRunAlertsEscalationsRules();
  const createChain = useCreateEscalationChain();
  const updateChain = useUpdateEscalationChain();

  const data = workspace.data;
  const activeChain = data?.escalationChains.find((chain) => chain.primary) ?? data?.escalationChains[0];
  const selectedRuleSet = data?.ruleSets.find((ruleSet) => ruleSet.selected);
  const scopedModelVersionId = selectedModelVersionId || data?.selectedModelVersionId || selectedRuleSet?.modelVersionId || null;
  const isAlertActionPending = acknowledgeAlert.isPending
    || resolveAlert.isPending
    || assignAlert.isPending
    || snoozeAlert.isPending
    || commentAlert.isPending;

  const openCreateRule = () => setRuleModal({ mode: 'create' });
  const openEditRule = (rule: AlertsEscalationsRuleRowDto) => setRuleModal({ mode: 'edit', rule });
  const openCreateChain = () => setChainModal({
    mode: 'create',
    chain: {
      ...createEmptyChainDraft(),
      projectId: data?.projectId ?? null,
      modelVersionId: scopedModelVersionId,
    },
  });
  const openEditChain = (chain: AlertsEscalationsChainDto) => setChainModal({ mode: 'edit', chain });

  const saveRule = (form: RuleFormState) => {
    const actor = getCurrentActor();
    const basePayload: AlertsEscalationsRulePayload = {
      projectId: data?.projectId ?? undefined,
      sourceType: ruleModal?.rule?.sourceType ?? 'custom',
      sourceRuleId: ruleModal?.rule?.sourceRuleId || undefined,
      sourceCode: form.sourceCode.trim() || ruleModal?.rule?.sourceCode || undefined,
      displayName: form.displayName.trim(),
      description: form.description.trim() || undefined,
      conditionLabel: form.conditionLabel.trim() || undefined,
      severity: form.severity,
      routingTarget: form.routingTarget.trim() || undefined,
      ownerTeam: form.ownerTeam.trim() || undefined,
      escalationDelayMinutes: Number(form.escalationDelayMinutes || 30),
      escalationChainId: form.escalationChainId || undefined,
      notificationChannels: csvToList(form.notificationChannels),
      actionCodes: csvToList(form.actionCodes),
      confirmationRequired: form.confirmationRequired,
      active: form.active,
      actor,
    };
    const onSuccess = () => {
      toast.success('Правило сохранено');
      setRuleModal(null);
    };
    const onError = () => toast.error('Не удалось сохранить правило');

    if (ruleModal?.mode === 'edit' && ruleModal.rule?.metadataId) {
      updateRule.mutate({ ruleId: ruleModal.rule.metadataId, payload: basePayload }, { onSuccess, onError });
      return;
    }
    createRule.mutate(basePayload, { onSuccess, onError });
  };

  const toggleRuleActive = (rule: AlertsEscalationsRuleRowDto) => {
    toggleRule.mutate(
      {
        ruleId: rule.metadataId || rule.id,
        payload: {
          active: !rule.active,
          sourceType: rule.sourceType,
          sourceRuleId: rule.sourceRuleId || rule.id,
          sourceCode: rule.sourceCode || undefined,
          displayName: rule.displayName,
          actor: getCurrentActor(),
        },
      },
      {
        onSuccess: () => toast.success(rule.active ? 'Правило выключено' : 'Правило включено'),
        onError: () => toast.error('Не удалось изменить статус'),
      }
    );
  };

  const saveChain = (chain: AlertsEscalationsChainDto) => {
    const payload = {
      projectId: chain.projectId ?? data?.projectId ?? undefined,
      modelVersionId: chain.modelVersionId ?? scopedModelVersionId ?? undefined,
      code: chain.code.trim(),
      name: chain.name.trim(),
      description: chain.description?.trim() || undefined,
      ownerTeam: chain.ownerTeam?.trim() || undefined,
      primaryChannel: chain.primaryChannel?.trim() || undefined,
      primary: chain.primary,
      active: chain.active,
      steps: chain.steps.map((step) => ({
        ...step,
        id: step.id || undefined,
        title: step.title.trim(),
        targetType: step.targetType.trim(),
        target: step.target?.trim() || undefined,
        actionType: step.actionType.trim(),
      })),
      actor: getCurrentActor(),
    };
    const options = {
      onSuccess: () => {
        toast.success('Цепочка сохранена');
        setChainModal(null);
      },
      onError: () => toast.error('Не удалось сохранить цепочку'),
    };

    if (chain.id) {
      updateChain.mutate({ chainId: chain.id, payload }, options);
      return;
    }
    createChain.mutate(payload, options);
  };

  const acknowledge = (alert: AlertsEscalationsRecentAlertDto) => {
    acknowledgeAlert.mutate(
      { alertId: alert.id, payload: { actor: getCurrentActor(), projectId: alert.projectId ?? data?.projectId ?? undefined } },
      {
        onSuccess: (updated) => {
          setSelectedAlert((current) => current?.id === updated.id ? updated : current);
          toast.success('Алерт подтвержден');
        },
        onError: () => toast.error('Не удалось подтвердить алерт'),
      }
    );
  };

  const resolve = (alert: AlertsEscalationsRecentAlertDto) => {
    resolveAlert.mutate(
      { alertId: alert.id, payload: { actor: getCurrentActor(), projectId: alert.projectId ?? data?.projectId ?? undefined } },
      {
        onSuccess: (updated) => {
          setSelectedAlert((current) => current?.id === updated.id ? updated : current);
          toast.success('Алерт закрыт');
        },
        onError: () => toast.error('Не удалось закрыть алерт'),
      }
    );
  };

  const submitAlertAction = (payload: AlertsEscalationsAlertActionPayload) => {
    if (!alertAction) {
      return;
    }
    const enrichedPayload = {
      ...payload,
      actor: getCurrentActor(),
      projectId: alertAction.alert.projectId ?? data?.projectId ?? undefined,
    };
    const callbacks = {
      onSuccess: (updated: AlertsEscalationsRecentAlertDto) => {
        setSelectedAlert((current) => current?.id === updated.id ? updated : current);
        setAlertAction(null);
        toast.success('Действие сохранено');
      },
      onError: () => toast.error('Не удалось выполнить действие'),
    };
    if (alertAction.type === 'assign') {
      assignAlert.mutate({ alertId: alertAction.alert.id, payload: enrichedPayload }, callbacks);
      return;
    }
    if (alertAction.type === 'snooze') {
      snoozeAlert.mutate({ alertId: alertAction.alert.id, payload: enrichedPayload }, callbacks);
      return;
    }
    commentAlert.mutate({ alertId: alertAction.alert.id, payload: enrichedPayload }, callbacks);
  };

  const runDryRun = () => {
    const scorecardId = dryRunScorecardId.trim();
    if (!scorecardId) {
      toast.error('Укажите scorecardId');
      return;
    }
    dryRunRules.mutate(
      {
        projectId: data?.projectId ?? undefined,
        modelVersionId: scopedModelVersionId ?? undefined,
        scorecardId,
      },
      {
        onSuccess: (result) => {
          setDryRunResult(result);
          toast.success(`Dry-run: ${result.candidateCount} кандидатов`);
        },
        onError: () => toast.error('Не удалось выполнить dry-run'),
      }
    );
  };

  return (
    <AgentOpsGovernanceTemplate
      title="Алерты и эскалации"
      subtitle="Правила срабатывания, маршрутизация и действия при сбоях оценки агентов."
      meta={
        <>
          <span>{selectedRuleSet?.name ?? 'Набор правил не выбран'}</span>
          <span>{data?.summary.totalRules ?? 0} правил</span>
        </>
      }
      toolbar={
        <>
          <select
            className={styles.select}
            value={selectedModelVersionId || data?.selectedModelVersionId || ''}
            onChange={(event) => setSelectedModelVersionId(event.target.value)}
            aria-label="Набор правил"
          >
            {(data?.ruleSets.length ?? 0) === 0 ? <option value="">Нет доступных наборов правил</option> : null}
            {(data?.ruleSets ?? []).map((ruleSet) => (
              <option key={ruleSet.modelVersionId} value={ruleSet.modelVersionId}>
                {ruleSet.name}
              </option>
            ))}
          </select>
          <button type="button" className={styles.iconButton} title="Параметры">
            <MoreVertical size={18} />
          </button>
          <button type="button" className={styles.primaryButton} onClick={openCreateRule}>
            <Plus size={16} />
            Создать правило
          </button>
        </>
      }
    >
      <div className={styles.alertsEscalationsRoot}>
        <SummaryStrip summary={data?.summary} isLoading={workspace.isLoading} />

        <div className={styles.ruleSectionNav} role="tablist" aria-label="Разделы алертов">
          {([
            { id: 'rules', label: 'Правила' },
            { id: 'chains', label: 'Эскалационные цепочки' },
            { id: 'channels', label: 'Каналы уведомлений' },
            { id: 'templates', label: 'Шаблоны сообщений' },
            { id: 'settings', label: 'Параметры' },
          ] as Array<{ id: AlertsTab; label: string }>).map((tab) => (
            <button
              key={tab.id}
              type="button"
              className={`${styles.ruleSectionItem} ${activeTab === tab.id ? styles.ruleSectionItemActive : ''}`}
              onClick={() => setActiveTab(tab.id)}
              role="tab"
              aria-selected={activeTab === tab.id}
            >
              <span className={styles.tabButtonLabel}>{tab.label}</span>
            </button>
          ))}
        </div>

        {activeTab === 'rules' ? (
          <>
            <div className={styles.alertsFilters}>
              <label className={styles.filterControl}>
                Поиск
                <span className={styles.inputWithIcon}>
                  <Search size={16} />
                  <input
                    className={styles.input}
                    value={query}
                    onChange={(event) => setQuery(event.target.value)}
                    placeholder="Поиск по правилам"
                  />
                </span>
              </label>
              <label className={styles.filterControl}>
                Тип
                <select className={styles.select} value={sourceType} onChange={(event) => setSourceType(event.target.value)}>
                  <option value="all">Все типы</option>
                  <option value="metric_rule">Метрики</option>
                  <option value="group_rule">Группы</option>
                  <option value="signal_quality_rule">Сигналы</option>
                  <option value="custom">Пользовательские</option>
                </select>
              </label>
              <label className={styles.filterControl}>
                Уровень
                <select className={styles.select} value={severity} onChange={(event) => setSeverity(event.target.value)}>
                  <option value="all">Все уровни</option>
                  <option value="critical">Критический</option>
                  <option value="high">Высокий</option>
                  <option value="warning">Предупреждение</option>
                  <option value="info">Информационный</option>
                </select>
              </label>
              <label className={styles.filterControl}>
                Статус
                <select className={styles.select} value={status} onChange={(event) => setStatus(event.target.value)}>
                  <option value="all">Все статусы</option>
                  <option value="active">Активные</option>
                  <option value="paused">Пауза</option>
                </select>
              </label>
              <label className={styles.alertsToggle}>
                <input
                  type="checkbox"
                  checked={activeOnly}
                  onChange={(event) => setActiveOnly(event.target.checked)}
                />
                Только активные
              </label>
              <button type="button" className={styles.iconButton} title="Настройки фильтров">
                <Settings size={17} />
              </button>
            </div>

            <div className={styles.alertsWorkspaceGrid}>
              <main className={styles.mainColumn}>
                <SectionPanel title="Правила" subtitle={`${data?.pageMeta.total ?? 0} найдено`}>
                  <RulesTable
                    rules={data?.rules ?? []}
                    isLoading={workspace.isLoading}
                    isError={workspace.isError}
                    isTogglePending={toggleRule.isPending}
                    onEdit={openEditRule}
                    onToggle={toggleRuleActive}
                  />
                  <div className={styles.tablePagination}>
                    <span>
                      {data?.pageMeta.total ? `${data.pageMeta.offset + 1}-${data.pageMeta.offset + data.rules.length} из ${data.pageMeta.total}` : '0 из 0'}
                    </span>
                    <span>Строк на странице: {data?.pageMeta.limit ?? 25}</span>
                  </div>
                </SectionPanel>
                <div className={styles.alertsInfoBanner}>
                  <CheckCircle2 size={18} />
                  <span>Критические правила обрабатываются первыми. Эскалация идет по цепочке до подтверждения или конечного действия.</span>
                </div>
              </main>
              <aside className={styles.sideColumn}>
                <EscalationChainPanel chain={activeChain} onCreate={openCreateChain} onEdit={openEditChain} />
                <RecentAlertsPanel
                  alerts={data?.recentAlerts ?? []}
                  isLoading={workspace.isLoading}
                  onOpen={setSelectedAlert}
                  onAcknowledge={acknowledge}
                  onResolve={resolve}
                  isActionPending={isAlertActionPending}
                />
              </aside>
            </div>
          </>
        ) : null}

        {activeTab === 'chains' ? (
          <ChainsWorkspace
            chains={data?.escalationChains ?? []}
            isLoading={workspace.isLoading}
            onCreate={openCreateChain}
            onEdit={openEditChain}
          />
        ) : null}

        {activeTab === 'channels' ? (
          <ChannelsWorkspace
            rules={data?.rules ?? []}
            chains={data?.escalationChains ?? []}
            alerts={data?.recentAlerts ?? []}
            isLoading={workspace.isLoading}
          />
        ) : null}

        {activeTab === 'templates' ? (
          <TemplatesWorkspace rules={data?.rules ?? []} isLoading={workspace.isLoading} />
        ) : null}

        {activeTab === 'settings' ? (
          <SettingsWorkspace
            dataProjectId={data?.projectId}
            selectedModelVersionId={scopedModelVersionId}
            scorecardId={dryRunScorecardId}
            dryRunResult={dryRunResult}
            isDryRunPending={dryRunRules.isPending}
            onScorecardIdChange={setDryRunScorecardId}
            onRunDryRun={runDryRun}
          />
        ) : null}
      </div>

      {ruleModal ? (
        <RuleModal
          state={ruleModal}
          defaultChain={activeChain}
          chains={data?.escalationChains ?? []}
          onClose={() => setRuleModal(null)}
          onSave={saveRule}
          isSaving={createRule.isPending || updateRule.isPending}
        />
      ) : null}
      {chainModal ? (
        <ChainModal
          state={chainModal}
          onClose={() => setChainModal(null)}
          onSave={saveChain}
          isSaving={createChain.isPending || updateChain.isPending}
        />
      ) : null}
      {selectedAlert ? (
        <AlertDetailsModal
          alert={selectedAlert}
          onClose={() => setSelectedAlert(null)}
          onAcknowledge={acknowledge}
          onResolve={resolve}
          onAssign={(alert) => setAlertAction({ type: 'assign', alert })}
          onSnooze={(alert) => setAlertAction({ type: 'snooze', alert })}
          onComment={(alert) => setAlertAction({ type: 'comment', alert })}
          onDryRun={(alert) => {
            if (alert.scorecardId) {
              setDryRunScorecardId(alert.scorecardId);
              setActiveTab('settings');
              setSelectedAlert(null);
            }
          }}
          isActionPending={isAlertActionPending}
        />
      ) : null}
      {alertAction ? (
        <AlertActionModal
          state={alertAction}
          isSaving={isAlertActionPending}
          onClose={() => setAlertAction(null)}
          onSubmit={submitAlertAction}
        />
      ) : null}
    </AgentOpsGovernanceTemplate>
  );
};

const SummaryStrip: React.FC<{
  summary?: AlertsSummary;
  isLoading: boolean;
}> = ({ summary, isLoading }) => {
  const items = [
    { label: 'Активные правила', value: summary?.activeRules ?? 0, icon: <ShieldAlert size={18} /> },
    { label: 'Критические', value: summary?.criticalRules ?? 0, icon: <Bell size={18} /> },
    { label: 'Цепочки', value: summary?.escalationChains ?? 0, icon: <Route size={18} /> },
    { label: 'Активные алерты', value: summary?.activeAlerts ?? 0, icon: <Clock3 size={18} /> },
  ];
  return (
    <div className={styles.alertsSummaryGrid}>
      {items.map((item) => (
        <div key={item.label} className={styles.alertsSummaryCard}>
          <span>{item.icon}</span>
          <div>
            <strong>{isLoading ? '...' : item.value}</strong>
            <small>{item.label}</small>
          </div>
        </div>
      ))}
    </div>
  );
};

const RulesTable: React.FC<{
  rules: AlertsEscalationsRuleRowDto[];
  isLoading: boolean;
  isError: boolean;
  isTogglePending: boolean;
  onEdit: (rule: AlertsEscalationsRuleRowDto) => void;
  onToggle: (rule: AlertsEscalationsRuleRowDto) => void;
}> = ({ rules, isLoading, isError, isTogglePending, onEdit, onToggle }) => (
  <>
    {isLoading ? <div className={styles.loadingState}>Загрузка правил...</div> : null}
    {isError ? <div className={styles.errorState}>Не удалось загрузить правила</div> : null}
    {!isLoading && !isError && rules.length === 0 ? <div className={styles.emptyState}>Правила не найдены</div> : null}
    {!isLoading && !isError && rules.length > 0 ? (
      <div className={styles.tableWrap}>
        <table className={`${styles.dataTable} ${styles.alertsRulesTable}`}>
          <thead>
            <tr>
              <th>Правило</th>
              <th>Условие срабатывания</th>
              <th>Уровень</th>
              <th>Маршрутизация</th>
              <th>Подтверждение</th>
              <th>Эскалация</th>
              <th>Действия</th>
              <th>Статус</th>
              <th aria-label="Меню" />
            </tr>
          </thead>
          <tbody>
            {rules.map((rule) => (
              <tr key={`${rule.sourceType}-${rule.id}`}>
                <td>
                  <div className={styles.metricNameCell}>
                    <strong className={styles.metricName}>{rule.displayName}</strong>
                    <span className={styles.metricCode}>{rule.technicalName || rule.sourceCode || sourceTypeLabel(rule.sourceType)}</span>
                  </div>
                </td>
                <td>
                  <span className={styles.alertsCondition}>{rule.conditionLabel || '-'}</span>
                </td>
                <td>
                  <StatusPill value={rule.severity} />
                </td>
                <td>
                  <div className={styles.alertsRouteCell}>
                    <span>{rule.routingTarget || '-'}</span>
                    <small>{sourceTypeLabel(rule.sourceType)}</small>
                  </div>
                </td>
                <td>{rule.confirmationRequired ? 'Требуется' : 'Не требуется'}</td>
                <td>{rule.escalationDelayMinutes} мин</td>
                <td>
                  <div className={styles.alertsActionIcons}>
                    {rule.actionCodes.map((action) => (
                      <span key={action} title={actionLabel(action)}>
                        {actionIcon(action)}
                      </span>
                    ))}
                  </div>
                </td>
                <td>
                  <label className={styles.toggleLabel}>
                    <input
                      type="checkbox"
                      checked={rule.active}
                      disabled={isTogglePending}
                      onChange={() => onToggle(rule)}
                    />
                    <span className={styles.toggleText}>{rule.active ? 'Да' : 'Нет'}</span>
                  </label>
                </td>
                <td>
                  <button type="button" className={styles.iconButton} title="Редактировать" onClick={() => onEdit(rule)}>
                    <Edit3 size={16} />
                  </button>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    ) : null}
  </>
);

const EscalationChainPanel: React.FC<{
  chain?: AlertsEscalationsChainDto;
  onCreate: () => void;
  onEdit: (chain: AlertsEscalationsChainDto) => void;
}> = ({ chain, onCreate, onEdit }) => (
  <SectionPanel
    title="Активная эскалационная цепочка"
    subtitle={chain?.primaryChannel || chain?.ownerTeam || 'Цепочка не выбрана'}
    actions={chain ? (
      <button type="button" className={styles.iconButton} title="Редактировать цепочку" onClick={() => onEdit(chain)}>
        <Edit3 size={16} />
      </button>
    ) : (
      <button type="button" className={styles.secondaryButton} onClick={onCreate}>
        <Plus size={15} />
        Создать
      </button>
    )}
  >
    {!chain ? <div className={styles.emptyState}>Эскалационная цепочка не настроена</div> : null}
    {chain ? (
      <div className={styles.alertsChainTimeline}>
        {chain.steps.map((step) => (
          <div key={step.id} className={styles.alertsChainStep}>
            <span className={styles.alertsChainMarker}>{step.terminal ? <Check size={14} /> : step.stepNumber}</span>
            <div>
              <strong>{step.title}</strong>
              <small>{step.waitMinutes > 0 ? `Через ${step.waitMinutes} мин` : 'Сразу'} · {step.target || step.targetType}</small>
            </div>
          </div>
        ))}
      </div>
    ) : null}
  </SectionPanel>
);

const RecentAlertsPanel: React.FC<{
  alerts: AlertsEscalationsRecentAlertDto[];
  isLoading: boolean;
  isActionPending: boolean;
  onOpen: (alert: AlertsEscalationsRecentAlertDto) => void;
  onAcknowledge: (alert: AlertsEscalationsRecentAlertDto) => void;
  onResolve: (alert: AlertsEscalationsRecentAlertDto) => void;
}> = ({ alerts, isLoading, isActionPending, onOpen, onAcknowledge, onResolve }) => (
  <SectionPanel title="Сработавшие алерты">
    {isLoading ? <div className={styles.loadingState}>Загрузка алертов...</div> : null}
    {!isLoading && alerts.length === 0 ? <div className={styles.emptyState}>Сработавших алертов пока нет</div> : null}
    {!isLoading && alerts.length > 0 ? (
      <div className={styles.eventList}>
        {alerts.map((alert) => (
          <article key={alert.id} className={styles.alertsRecentAlert}>
            <div className={styles.eventHeader}>
              <StatusPill value={alert.severity} />
              <span className={styles.smallText}>{compactDate(alert.triggeredAt)}</span>
            </div>
            <strong>{alert.title}</strong>
            <p>{alert.agentName || alert.agentId || 'Агент'} · {alert.metricName || alert.alertType}</p>
            <div className={styles.alertsAlertActions}>
              <button type="button" className={styles.ghostButton} onClick={() => onOpen(alert)}>
                Подробнее
              </button>
              <button
                type="button"
                className={styles.secondaryButton}
                disabled={isActionPending || alert.status !== 'active'}
                onClick={() => onAcknowledge(alert)}
              >
                Подтвердить
              </button>
              <button
                type="button"
                className={styles.ghostButton}
                disabled={isActionPending || alert.status === 'resolved'}
                onClick={() => onResolve(alert)}
              >
                Закрыть
              </button>
            </div>
          </article>
        ))}
      </div>
    ) : null}
  </SectionPanel>
);

const ChainsWorkspace: React.FC<{
  chains: AlertsEscalationsChainDto[];
  isLoading: boolean;
  onCreate: () => void;
  onEdit: (chain: AlertsEscalationsChainDto) => void;
}> = ({ chains, isLoading, onCreate, onEdit }) => (
  <SectionPanel
    title="Эскалационные цепочки"
    subtitle={`${chains.length} активных цепочек в текущем scope`}
    actions={(
      <button type="button" className={styles.primaryButton} onClick={onCreate}>
        <Plus size={16} />
        Создать цепочку
      </button>
    )}
  >
    {isLoading ? <div className={styles.loadingState}>Загрузка цепочек...</div> : null}
    {!isLoading && chains.length === 0 ? <div className={styles.emptyState}>Цепочки не настроены</div> : null}
    {!isLoading && chains.length > 0 ? (
      <div className={styles.eventList}>
        {chains.map((chain) => (
          <article key={chain.id} className={styles.alertsRecentAlert}>
            <div className={styles.eventHeader}>
              <StatusPill value={chain.primary ? 'primary' : chain.active ? 'active' : 'paused'} />
              <button type="button" className={styles.iconButton} title="Редактировать" onClick={() => onEdit(chain)}>
                <Edit3 size={15} />
              </button>
            </div>
            <strong>{chain.name}</strong>
            <p>{chain.primaryChannel || chain.ownerTeam || chain.code}</p>
            <div className={styles.detailRow}>
              <span>Scope</span>
              <strong>{chain.modelVersionId ? 'Версия модели' : chain.projectId ? 'Проект' : 'Глобальная'}</strong>
            </div>
            <div className={styles.alertsChainTimeline}>
              {chain.steps.length === 0 ? <div className={styles.emptyState}>Шаги цепочки не заданы</div> : null}
              {chain.steps.map((step) => (
                <div key={step.id || `${chain.id}-${step.stepNumber}`} className={styles.alertsChainStep}>
                  <span className={styles.alertsChainMarker}>{step.terminal ? <Check size={14} /> : step.stepNumber}</span>
                  <div>
                    <strong>{step.title}</strong>
                    <small>{step.waitMinutes > 0 ? `Через ${step.waitMinutes} мин` : 'Сразу'} · {step.target || step.targetType}</small>
                  </div>
                </div>
              ))}
            </div>
          </article>
        ))}
      </div>
    ) : null}
  </SectionPanel>
);

const ChannelsWorkspace: React.FC<{
  rules: AlertsEscalationsRuleRowDto[];
  chains: AlertsEscalationsChainDto[];
  alerts: AlertsEscalationsRecentAlertDto[];
  isLoading: boolean;
}> = ({ rules, chains, alerts, isLoading }) => {
  const channels = useMemo(() => {
    const byChannel = new Map<string, { name: string; rules: number; chains: number; notifications: number; failed: number }>();
    const ensure = (name?: string | null) => {
      const key = name?.trim();
      if (!key) {
        return null;
      }
      if (!byChannel.has(key)) {
        byChannel.set(key, { name: key, rules: 0, chains: 0, notifications: 0, failed: 0 });
      }
      return byChannel.get(key) ?? null;
    };
    rules.forEach((rule) => rule.notificationChannels.forEach((channel) => {
      const item = ensure(channel);
      if (item) {
        item.rules += 1;
      }
    }));
    chains.forEach((chain) => {
      const item = ensure(chain.primaryChannel);
      if (item) {
        item.chains += 1;
      }
    });
    alerts.forEach((alert) => alert.notifications.forEach((notification) => {
      const item = ensure(notification.recipient || notification.channel);
      if (item) {
        item.notifications += 1;
        if (notification.status === 'failed') {
          item.failed += 1;
        }
      }
    }));
    return Array.from(byChannel.values()).sort((left, right) => left.name.localeCompare(right.name, 'ru'));
  }, [alerts, chains, rules]);

  return (
    <SectionPanel title="Каналы уведомлений" subtitle={`${channels.length} каналов из правил, цепочек и журнала уведомлений`}>
      {isLoading ? <div className={styles.loadingState}>Загрузка каналов...</div> : null}
      {!isLoading && channels.length === 0 ? <div className={styles.emptyState}>Каналы появятся после настройки правил или цепочек</div> : null}
      {!isLoading && channels.length > 0 ? (
        <div className={styles.tableWrap}>
          <table className={styles.dataTable}>
            <thead>
              <tr>
                <th>Канал</th>
                <th>Правила</th>
                <th>Цепочки</th>
                <th>Уведомления</th>
                <th>Ошибки доставки</th>
              </tr>
            </thead>
            <tbody>
              {channels.map((channel) => (
                <tr key={channel.name}>
                  <td><strong>{channel.name}</strong></td>
                  <td>{channel.rules}</td>
                  <td>{channel.chains}</td>
                  <td>{channel.notifications}</td>
                  <td>{channel.failed}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      ) : null}
    </SectionPanel>
  );
};

const TemplatesWorkspace: React.FC<{
  rules: AlertsEscalationsRuleRowDto[];
  isLoading: boolean;
}> = ({ rules, isLoading }) => (
  <SectionPanel title="Шаблоны сообщений" subtitle="Сообщения формируются из реальных правил и runtime-контекста алерта">
    {isLoading ? <div className={styles.loadingState}>Загрузка шаблонов...</div> : null}
    {!isLoading && rules.length === 0 ? <div className={styles.emptyState}>Нет правил для формирования шаблонов</div> : null}
    {!isLoading && rules.length > 0 ? (
      <div className={styles.eventList}>
        {rules.map((rule) => (
          <article key={`${rule.sourceType}-${rule.id}`} className={styles.eventCard}>
            <div className={styles.eventHeader}>
              <StatusPill value={rule.severity} />
              <span className={styles.smallText}>{sourceTypeLabel(rule.sourceType)}</span>
            </div>
            <strong>{rule.displayName}</strong>
            <p className={styles.insightDescription}>{rule.conditionLabel || rule.description || 'Условие задается правилом оценки'}</p>
            <div className={styles.detailRow}>
              <span>Получатель</span>
              <strong>{rule.routingTarget || rule.ownerTeam || rule.notificationChannels[0] || '-'}</strong>
            </div>
            <div className={styles.detailRow}>
              <span>Действия</span>
              <strong>{rule.actionCodes.map(actionLabel).join(', ') || '-'}</strong>
            </div>
          </article>
        ))}
      </div>
    ) : null}
  </SectionPanel>
);

const SettingsWorkspace: React.FC<{
  dataProjectId?: string | null;
  selectedModelVersionId?: string | null;
  scorecardId: string;
  dryRunResult: AlertsEscalationsDryRunResponse | null;
  isDryRunPending: boolean;
  onScorecardIdChange: (value: string) => void;
  onRunDryRun: () => void;
}> = ({
  dataProjectId,
  selectedModelVersionId,
  scorecardId,
  dryRunResult,
  isDryRunPending,
  onScorecardIdChange,
  onRunDryRun,
}) => (
  <div className={styles.stack}>
    <SectionPanel title="Параметры выполнения" subtitle="Текущий scope rule engine и проверка правил без создания алертов">
      <div className={styles.drawerThresholdGrid}>
        <div>
          <span>Проект</span>
          <strong>{dataProjectId || 'Глобальный'}</strong>
        </div>
        <div>
          <span>Версия модели</span>
          <strong>{selectedModelVersionId || '-'}</strong>
        </div>
        <div>
          <span>Режим уведомлений</span>
          <strong>In-app / webhook / failed для неподключенных</strong>
        </div>
        <div>
          <span>Дедупликация</span>
          <strong>Открытые алерты по dedupeKey</strong>
        </div>
      </div>
      <div className={styles.alertsFilters}>
        <label className={styles.filterControl}>
          Scorecard ID
          <input
            className={styles.input}
            value={scorecardId}
            onChange={(event) => onScorecardIdChange(event.target.value)}
            placeholder="UUID сохраненной scorecard"
          />
        </label>
        <button type="button" className={styles.primaryButton} disabled={isDryRunPending} onClick={onRunDryRun}>
          <ShieldAlert size={16} />
          Запустить dry-run
        </button>
      </div>
    </SectionPanel>
    <SectionPanel
      title="Результат dry-run"
      subtitle={dryRunResult ? `${dryRunResult.candidateCount} кандидатов без сохранения` : 'Dry-run еще не запускался'}
    >
      {!dryRunResult ? <div className={styles.emptyState}>Укажите scorecardId и запустите проверку правил</div> : null}
      {dryRunResult ? (
        <div className={styles.eventList}>
          {dryRunResult.candidates.map((candidate) => (
            <article key={candidate.dedupeKey} className={styles.alertsRecentAlert}>
              <div className={styles.eventHeader}>
                <StatusPill value={candidate.severity} />
                <span className={styles.smallText}>{candidate.sourceCode || candidate.sourceType}</span>
              </div>
              <strong>{candidate.title}</strong>
              <p>{candidate.message}</p>
              <div className={styles.detailRow}>
                <span>Метрика</span>
                <strong>{candidate.metricName || '-'}</strong>
              </div>
              <div className={styles.detailRow}>
                <span>Маршрут</span>
                <strong>{candidate.routingTarget || candidate.ownerTeam || candidate.notificationChannels[0] || '-'}</strong>
              </div>
            </article>
          ))}
        </div>
      ) : null}
    </SectionPanel>
  </div>
);

const RuleModal: React.FC<{
  state: RuleModalState;
  defaultChain?: AlertsEscalationsChainDto;
  chains: AlertsEscalationsChainDto[];
  isSaving: boolean;
  onClose: () => void;
  onSave: (form: RuleFormState) => void;
}> = ({ state, defaultChain, chains, isSaving, onClose, onSave }) => {
  const [form, setForm] = useState<RuleFormState>(() => ruleToForm(state?.rule, defaultChain));
  const [error, setError] = useState('');
  const setField = <K extends keyof RuleFormState>(key: K, value: RuleFormState[K]) => {
    setForm((current) => ({ ...current, [key]: value }));
  };
  const submit = () => {
    if (!form.displayName.trim()) {
      setError('Укажите название правила');
      return;
    }
    if (state?.mode === 'create' && !form.sourceCode.trim()) {
      setError('Укажите код правила');
      return;
    }
    if (Number.isNaN(Number(form.escalationDelayMinutes))) {
      setError('Время до эскалации должно быть числом');
      return;
    }
    setError('');
    onSave(form);
  };

  return (
    <div className={styles.modalBackdrop} role="presentation">
      <section className={styles.metricFormModal} role="dialog" aria-modal="true" aria-label="Правило алерта">
        <header className={styles.modalHeader}>
          <div>
            <h2>{state?.mode === 'create' ? 'Создать правило' : 'Редактировать правило'}</h2>
            <p>{state?.rule?.technicalName || 'Пользовательское правило алерта'}</p>
          </div>
          <button type="button" className={styles.iconButton} onClick={onClose} title="Закрыть">
            <X size={18} />
          </button>
        </header>
        <div className={styles.metricFormGrid}>
          <label>
            Название
            <input className={styles.input} value={form.displayName} onChange={(event) => setField('displayName', event.target.value)} />
          </label>
          <label>
            Код
            <input className={styles.input} value={form.sourceCode} onChange={(event) => setField('sourceCode', event.target.value)} />
          </label>
          <label>
            Уровень
            <select className={styles.select} value={form.severity} onChange={(event) => setField('severity', event.target.value)}>
              <option value="critical">Критический</option>
              <option value="high">Высокий</option>
              <option value="warning">Предупреждение</option>
              <option value="info">Информационный</option>
            </select>
          </label>
          <label className={styles.formWide}>
            Условие
            <textarea className={styles.input} value={form.conditionLabel} onChange={(event) => setField('conditionLabel', event.target.value)} />
          </label>
          <label className={styles.formWide}>
            Описание
            <textarea className={styles.input} value={form.description} onChange={(event) => setField('description', event.target.value)} />
          </label>
          <label>
            Маршрут
            <input className={styles.input} value={form.routingTarget} onChange={(event) => setField('routingTarget', event.target.value)} />
          </label>
          <label>
            Время до эскалации, мин
            <input className={styles.input} value={form.escalationDelayMinutes} onChange={(event) => setField('escalationDelayMinutes', event.target.value)} />
          </label>
          <label>
            Цепочка
            <select className={styles.select} value={form.escalationChainId} onChange={(event) => setField('escalationChainId', event.target.value)}>
              <option value="">Не выбрана</option>
              {chains.map((chain) => (
                <option key={chain.id} value={chain.id}>{chain.name}</option>
              ))}
            </select>
          </label>
          <label>
            Владелец
            <input className={styles.input} value={form.ownerTeam} onChange={(event) => setField('ownerTeam', event.target.value)} />
          </label>
          <label className={styles.formWide}>
            Каналы
            <input className={styles.input} value={form.notificationChannels} onChange={(event) => setField('notificationChannels', event.target.value)} />
          </label>
          <label className={styles.formWide}>
            Действия
            <input className={styles.input} value={form.actionCodes} onChange={(event) => setField('actionCodes', event.target.value)} />
          </label>
          <label className={styles.checkboxLine}>
            <input
              type="checkbox"
              checked={form.confirmationRequired}
              onChange={(event) => setField('confirmationRequired', event.target.checked)}
            />
            Требуется подтверждение
          </label>
          <label className={styles.checkboxLine}>
            <input type="checkbox" checked={form.active} onChange={(event) => setField('active', event.target.checked)} />
            Активно
          </label>
        </div>
        {error ? <div className={styles.fieldHintError} role="alert">{error}</div> : null}
        <footer className={styles.modalFooter}>
          <button type="button" className={styles.secondaryButton} onClick={onClose}>Отмена</button>
          <button type="button" className={styles.primaryButton} disabled={isSaving} onClick={submit}>
            <Save size={16} />
            Сохранить
          </button>
        </footer>
      </section>
    </div>
  );
};

const AlertDetailsModal: React.FC<{
  alert: AlertsEscalationsRecentAlertDto;
  isActionPending: boolean;
  onClose: () => void;
  onAcknowledge: (alert: AlertsEscalationsRecentAlertDto) => void;
  onResolve: (alert: AlertsEscalationsRecentAlertDto) => void;
  onAssign: (alert: AlertsEscalationsRecentAlertDto) => void;
  onSnooze: (alert: AlertsEscalationsRecentAlertDto) => void;
  onComment: (alert: AlertsEscalationsRecentAlertDto) => void;
  onDryRun: (alert: AlertsEscalationsRecentAlertDto) => void;
}> = ({ alert, isActionPending, onClose, onAcknowledge, onResolve, onAssign, onSnooze, onComment, onDryRun }) => (
  <div className={styles.modalBackdrop} role="presentation">
    <section className={styles.metricFormModal} role="dialog" aria-modal="true" aria-label="Детали алерта">
      <header className={styles.modalHeader}>
        <div>
          <h2>{alert.title}</h2>
          <p>{alert.agentName || alert.agentId || alert.alertType}</p>
        </div>
        <button type="button" className={styles.iconButton} onClick={onClose} title="Закрыть">
          <X size={18} />
        </button>
      </header>
      <div className={styles.drawerSection}>
        <div className={styles.drawerThresholdGrid}>
          <div>
            <span>Статус</span>
            <strong>{alert.status}</strong>
          </div>
          <div>
            <span>Уровень</span>
            <strong>{severityLabel(alert.severity)}</strong>
          </div>
          <div>
            <span>Метрика</span>
            <strong>{alert.metricName || '-'}</strong>
          </div>
          <div>
            <span>Значение</span>
            <strong>{alert.metricValue ?? '-'}</strong>
          </div>
          <div>
            <span>Порог</span>
            <strong>{alert.thresholdValue ?? '-'}</strong>
          </div>
          <div>
            <span>Следующая эскалация</span>
            <strong>{alert.escalationCompleted ? 'Завершена' : compactDate(alert.nextEscalationAt)}</strong>
          </div>
        </div>
        <p className={styles.insightDescription}>{alert.message}</p>
        <div className={styles.detailRow}>
          <span>Сработал</span>
          <strong>{compactDate(alert.triggeredAt)}</strong>
        </div>
        <div className={styles.detailRow}>
          <span>Маршрут</span>
          <strong>{alert.routingTarget || alert.ownerTeam || '-'}</strong>
        </div>
        <div className={styles.detailRow}>
          <span>Ответственный</span>
          <strong>{alert.assignedTo || '-'}</strong>
        </div>
        <div className={styles.detailRow}>
          <span>Scorecard</span>
          <strong>{alert.scorecardId || '-'}</strong>
        </div>
        <div className={styles.detailRow}>
          <span>Уведомления</span>
          <strong>{alert.notifications.length}</strong>
        </div>
        <div className={styles.eventList}>
          {alert.notifications.map((notification) => (
            <article key={notification.id} className={styles.eventCard}>
              <div className={styles.eventHeader}>
                <StatusPill value={notification.status} />
                <span className={styles.smallText}>{compactDate(notification.sentAt)}</span>
              </div>
              <strong>{notification.channel}</strong>
              <p className={styles.insightDescription}>{notification.recipient || '-'} {notification.errorMessage ? `· ${notification.errorMessage}` : ''}</p>
            </article>
          ))}
        </div>
        <div className={styles.eventList}>
          {alert.actions.map((action) => (
            <article key={action.id} className={styles.eventCard}>
              <div className={styles.eventHeader}>
                <StatusPill value={action.actionStatus} />
                <span className={styles.smallText}>{compactDate(action.createdAt)}</span>
              </div>
              <strong>{actionLabel(action.actionType)}</strong>
              <p className={styles.insightDescription}>{action.actor || 'исполнитель не указан'} {action.comment ? `· ${action.comment}` : ''}</p>
            </article>
          ))}
        </div>
      </div>
      <footer className={styles.modalFooter}>
        <button type="button" className={styles.ghostButton} disabled={!alert.scorecardId} onClick={() => onDryRun(alert)}>
          Dry-run
        </button>
        <button type="button" className={styles.secondaryButton} disabled={isActionPending || alert.status === 'resolved'} onClick={() => onAssign(alert)}>
          Назначить
        </button>
        <button type="button" className={styles.secondaryButton} disabled={isActionPending || alert.status === 'resolved'} onClick={() => onSnooze(alert)}>
          Отложить
        </button>
        <button type="button" className={styles.secondaryButton} disabled={isActionPending} onClick={() => onComment(alert)}>
          Комментарий
        </button>
        <button type="button" className={styles.secondaryButton} disabled={isActionPending || alert.status !== 'active'} onClick={() => onAcknowledge(alert)}>
          Подтвердить
        </button>
        <button type="button" className={styles.primaryButton} disabled={isActionPending || alert.status === 'resolved'} onClick={() => onResolve(alert)}>
          Закрыть
        </button>
      </footer>
    </section>
  </div>
);

const AlertActionModal: React.FC<{
  state: NonNullable<AlertActionState>;
  isSaving: boolean;
  onClose: () => void;
  onSubmit: (payload: AlertsEscalationsAlertActionPayload) => void;
}> = ({ state, isSaving, onClose, onSubmit }) => {
  const [assignee, setAssignee] = useState(state.alert.assignedTo || '');
  const [comment, setComment] = useState('');
  const [snoozeUntil, setSnoozeUntil] = useState(nextSnoozeValue);
  const [error, setError] = useState('');
  const title = state.type === 'assign'
    ? 'Назначить алерт'
    : state.type === 'snooze'
      ? 'Отложить эскалацию'
      : 'Добавить комментарий';
  const submit = () => {
    if (state.type === 'assign' && !assignee.trim()) {
      setError('Укажите ответственного');
      return;
    }
    if (state.type === 'comment' && !comment.trim()) {
      setError('Введите комментарий');
      return;
    }
    if (state.type === 'snooze' && !snoozeUntil) {
      setError('Укажите время');
      return;
    }
    setError('');
    onSubmit({
      assignee: state.type === 'assign' ? assignee.trim() : undefined,
      comment: comment.trim() || undefined,
      snoozeUntil: state.type === 'snooze' ? new Date(snoozeUntil).toISOString() : undefined,
    });
  };

  return (
    <div className={styles.modalBackdrop} role="presentation">
      <section className={styles.metricFormModal} role="dialog" aria-modal="true" aria-label={title}>
        <header className={styles.modalHeader}>
          <div>
            <h2>{title}</h2>
            <p>{state.alert.title}</p>
          </div>
          <button type="button" className={styles.iconButton} onClick={onClose} title="Закрыть">
            <X size={18} />
          </button>
        </header>
        <div className={styles.metricFormGrid}>
          {state.type === 'assign' ? (
            <label className={styles.formWide}>
              Ответственный
              <input className={styles.input} value={assignee} onChange={(event) => setAssignee(event.target.value)} />
            </label>
          ) : null}
          {state.type === 'snooze' ? (
            <label className={styles.formWide}>
              Отложить до
              <input
                className={styles.input}
                type="datetime-local"
                value={snoozeUntil}
                onChange={(event) => setSnoozeUntil(event.target.value)}
              />
            </label>
          ) : null}
          <label className={styles.formWide}>
            Комментарий
            <textarea className={styles.input} value={comment} onChange={(event) => setComment(event.target.value)} />
          </label>
        </div>
        {error ? <div className={styles.fieldHintError} role="alert">{error}</div> : null}
        <footer className={styles.modalFooter}>
          <button type="button" className={styles.secondaryButton} onClick={onClose}>Отмена</button>
          <button type="button" className={styles.primaryButton} disabled={isSaving} onClick={submit}>
            <Save size={16} />
            Сохранить
          </button>
        </footer>
      </section>
    </div>
  );
};

const ChainModal: React.FC<{
  state: ChainModalState;
  isSaving: boolean;
  onClose: () => void;
  onSave: (chain: AlertsEscalationsChainDto) => void;
}> = ({ state, isSaving, onClose, onSave }) => {
  const [draft, setDraft] = useState<AlertsEscalationsChainDto>(state?.chain ?? createEmptyChainDraft());
  const [error, setError] = useState('');
  const updateStep = (index: number, patch: Partial<AlertsEscalationsChainDto['steps'][number]>) => {
    setDraft((current) => ({
      ...current,
      steps: current.steps.map((step, stepIndex) => (stepIndex === index ? { ...step, ...patch } : step)),
    }));
  };
  const addStep = () => {
    setDraft((current) => {
      const nextNumber = current.steps.reduce((max, step) => Math.max(max, step.stepNumber), 0) + 1;
      return {
        ...current,
        steps: [
          ...current.steps,
          {
            id: '',
            stepNumber: nextNumber,
            title: '',
            targetType: 'channel',
            target: '',
            waitMinutes: 0,
            actionType: 'notify',
            terminal: false,
            sortOrder: nextNumber * 10,
          },
        ],
      };
    });
  };
  const removeStep = (index: number) => {
    setDraft((current) => ({
      ...current,
      steps: current.steps
        .filter((_, stepIndex) => stepIndex !== index)
        .map((step, stepIndex) => ({ ...step, stepNumber: stepIndex + 1, sortOrder: (stepIndex + 1) * 10 })),
    }));
  };
  const submit = () => {
    if (!draft.code.trim()) {
      setError('Укажите код цепочки');
      return;
    }
    if (!draft.name.trim()) {
      setError('Укажите название цепочки');
      return;
    }
    const invalidStep = draft.steps.find((step) => !step.title.trim() || !step.targetType.trim() || !step.actionType.trim());
    if (invalidStep) {
      setError('У каждого шага должны быть название, тип получателя и действие');
      return;
    }
    setError('');
    onSave(draft);
  };
  return (
    <div className={styles.modalBackdrop} role="presentation">
      <section className={styles.metricFormModal} role="dialog" aria-modal="true" aria-label="Эскалационная цепочка">
        <header className={styles.modalHeader}>
          <div>
            <h2>{state?.mode === 'create' ? 'Создать цепочку' : 'Редактировать цепочку'}</h2>
            <p>{draft.code || 'Новая эскалационная цепочка'}</p>
          </div>
          <button type="button" className={styles.iconButton} onClick={onClose} title="Закрыть">
            <X size={18} />
          </button>
        </header>
        <div className={styles.metricFormGrid}>
          <label>
            Код
            <input className={styles.input} value={draft.code} onChange={(event) => setDraft({ ...draft, code: event.target.value })} />
          </label>
          <label>
            Название
            <input className={styles.input} value={draft.name} onChange={(event) => setDraft({ ...draft, name: event.target.value })} />
          </label>
          <label>
            Канал
            <input className={styles.input} value={draft.primaryChannel || ''} onChange={(event) => setDraft({ ...draft, primaryChannel: event.target.value })} />
          </label>
          <label>
            Команда
            <input className={styles.input} value={draft.ownerTeam || ''} onChange={(event) => setDraft({ ...draft, ownerTeam: event.target.value })} />
          </label>
          <label className={styles.checkboxLine}>
            <input type="checkbox" checked={draft.active} onChange={(event) => setDraft({ ...draft, active: event.target.checked })} />
            Активна
          </label>
          <label className={styles.checkboxLine}>
            <input type="checkbox" checked={draft.primary} onChange={(event) => setDraft({ ...draft, primary: event.target.checked })} />
            Основная
          </label>
          <div className={styles.alertsStepEditor}>
            <div className={styles.alertsStepEditorHeader}>
              <strong>Шаги</strong>
              <button type="button" className={styles.secondaryButton} onClick={addStep}>
                <Plus size={15} />
                Добавить шаг
              </button>
            </div>
            {draft.steps.map((step, index) => (
              <div key={step.id || `new-step-${index}`} className={styles.alertsStepEditorRow}>
                <span>{step.stepNumber}</span>
                <input className={styles.input} value={step.title} onChange={(event) => updateStep(index, { title: event.target.value })} />
                <input className={styles.input} value={step.targetType} onChange={(event) => updateStep(index, { targetType: event.target.value })} />
                <input className={styles.input} value={step.target || ''} onChange={(event) => updateStep(index, { target: event.target.value })} />
                <input
                  className={styles.input}
                  value={step.waitMinutes}
                  onChange={(event) => updateStep(index, { waitMinutes: Number(event.target.value || 0) })}
                />
                <input className={styles.input} value={step.actionType} onChange={(event) => updateStep(index, { actionType: event.target.value })} />
                <label className={styles.checkboxLine}>
                  <input type="checkbox" checked={step.terminal} onChange={(event) => updateStep(index, { terminal: event.target.checked })} />
                  Финал
                </label>
                <button type="button" className={styles.iconButton} title="Удалить шаг" onClick={() => removeStep(index)}>
                  <X size={15} />
                </button>
              </div>
            ))}
          </div>
          {error ? <div className={styles.fieldHintError} role="alert">{error}</div> : null}
        </div>
        <footer className={styles.modalFooter}>
          <button type="button" className={styles.secondaryButton} onClick={onClose}>Отмена</button>
          <button type="button" className={styles.primaryButton} disabled={isSaving} onClick={submit}>
            <Save size={16} />
            Сохранить
          </button>
        </footer>
      </section>
    </div>
  );
};
