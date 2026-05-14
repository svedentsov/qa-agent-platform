import React, { useMemo, useState } from 'react';
import toast from 'react-hot-toast';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { AlertTriangle, CheckCircle2, Edit3, Play, Plus, Search, ShieldAlert, X } from 'lucide-react';
import { FilterBar } from '../components/molecules/FilterBar';
import { SectionPanel } from '../components/molecules/SectionPanel';
import { StatusPill } from '../components/atoms/StatusPill';
import { agentOpsGovernanceApi } from '../api/agentOpsGovernanceApi';
import {
  SignalQualityCheckResponse,
  SignalQualityHistoryResponse,
  SignalQualityProfileDto,
  SignalQualityRuleGroupDto,
  SignalQualityRulePayload,
  SignalQualityRuleQuery,
  SignalQualityRuleResponse,
  SignalQualityViolationResponse,
} from '../types';
import {
  useMetricDomainsOverview,
  useSignalQualityHistory,
  useSignalQualityReferences,
  useSignalQualityRules,
} from '../hooks/useAgentOpsGovernanceQueries';
import { AgentOpsGovernanceTemplate } from '../templates/AgentOpsGovernanceTemplate';
import { withChangedBy, withCreatedBy } from '../utils/currentActor';
import {
  buildMetricDomainOptions,
  canonicalDomainCode,
  displayDomainName,
  type MetricDomainOption,
} from '../utils/metricDomains';
import styles from '../styles/AgentOpsGovernance.module.css';

type RulesTab = 'rules' | 'groups' | 'profiles' | 'history';
type RuleModalMode = 'create' | 'edit' | null;

interface RuleSaveMutationInput {
  payload: SignalQualityRulePayload;
  mode: Exclude<RuleModalMode, null>;
  ruleId?: string;
}

interface RuleFormState {
  code: string;
  name: string;
  description: string;
  signalCode: string;
  conditionType: string;
  conditionConfig: string;
  severity: string;
  action: string;
  domain: string;
  groupId: string;
  metricCodes: string;
  enabled: boolean;
}

const defaultFormState: RuleFormState = {
  code: '',
  name: '',
  description: '',
  signalCode: '',
  conditionType: 'must_be_present',
  conditionConfig: '{}',
  severity: 'critical',
  action: 'block_metric_calculation',
  domain: 'qa',
  groupId: '',
  metricCodes: '',
  enabled: true,
};

const filterValue = (value: string): string | undefined => {
  const trimmed = value.trim();
  return trimmed && trimmed !== 'all' ? trimmed : undefined;
};

const enabledFilter = (value: string): boolean | '' => {
  if (value === 'enabled') {
    return true;
  }
  if (value === 'disabled') {
    return false;
  }
  return '';
};

const severityLabel = (value?: string | null): string => {
  switch (value) {
    case 'critical':
      return 'Критический';
    case 'medium':
      return 'Средний';
    case 'low':
      return 'Низкий';
    default:
      return value || '-';
  }
};

const actionLabel = (value?: string | null): string => {
  switch (value) {
    case 'block_metric_calculation':
      return 'Блокировать расчет';
    case 'reduce_confidence':
      return 'Снизить уверенность';
    default:
      return value || '-';
  }
};

const conditionLabel = (value?: string | null): string => {
  switch (value) {
    case 'must_be_present':
      return 'должен присутствовать';
    case 'gte':
      return '>= порога';
    case 'lte_signal':
      return '<= другого сигнала';
    case 'matches_model_pricing':
      return 'соответствует тарифам';
    case 'conditional_present':
      return 'обязателен по условию';
    default:
      return value || '-';
  }
};

const checkStatusLabel = (value?: string | null): string => {
  switch (value) {
    case 'allowed':
      return 'Расчет разрешен';
    case 'blocked':
      return 'Расчет заблокирован';
    case 'confidence_reduced':
      return 'Уверенность снижена';
    default:
      return value || '-';
  }
};

const formatDateTime = (value?: string | null): string => {
  if (!value) {
    return '-';
  }
  return new Intl.DateTimeFormat('ru-RU', {
    day: '2-digit',
    month: '2-digit',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
  }).format(new Date(value));
};

const formatValue = (value: unknown): string => {
  if (value === undefined || value === null || value === '') {
    return '-';
  }
  if (typeof value === 'object') {
    return JSON.stringify(value);
  }
  return String(value);
};

const formFromRule = (rule: SignalQualityRuleResponse): RuleFormState => ({
  code: rule.code,
  name: rule.name,
  description: rule.description ?? '',
  signalCode: rule.signalCode,
  conditionType: rule.conditionType,
  conditionConfig: JSON.stringify(rule.conditionConfig ?? {}, null, 2),
  severity: rule.severity,
  action: rule.action,
  domain: canonicalDomainCode(rule.domain),
  groupId: rule.groupId ?? '',
  metricCodes: rule.metricCodes.join(', '),
  enabled: rule.enabled,
});

const buildPayload = (form: RuleFormState): SignalQualityRulePayload => {
  let conditionConfig: Record<string, unknown>;
  try {
    conditionConfig = JSON.parse(form.conditionConfig || '{}') as Record<string, unknown>;
  } catch {
    throw new Error('Конфигурация условия должна быть валидным JSON');
  }
  return {
    code: form.code.trim(),
    name: form.name.trim(),
    description: form.description.trim() || null,
    signalCode: form.signalCode.trim(),
    conditionType: form.conditionType,
    conditionConfig,
    severity: form.severity,
    action: form.action,
    domain: canonicalDomainCode(form.domain),
    groupId: form.groupId || null,
    metricCodes: form.metricCodes
      .split(',')
      .map((item) => item.trim())
      .filter(Boolean),
    enabled: form.enabled,
    ...withChangedBy({}),
  };
};

export const SignalQualityRulesPage: React.FC = () => {
  const queryClient = useQueryClient();
  const [activeTab, setActiveTab] = useState<RulesTab>('rules');
  const [query, setQuery] = useState('');
  const [domain, setDomain] = useState('all');
  const [severity, setSeverity] = useState('all');
  const [action, setAction] = useState('all');
  const [enabled, setEnabled] = useState('all');
  const [runId, setRunId] = useState('');
  const [profileCode, setProfileCode] = useState('');
  const [latestCheck, setLatestCheck] = useState<SignalQualityCheckResponse | null>(null);
  const [modalMode, setModalMode] = useState<RuleModalMode>(null);
  const [editingRule, setEditingRule] = useState<SignalQualityRuleResponse | null>(null);
  const [form, setForm] = useState<RuleFormState>(defaultFormState);
  const [formError, setFormError] = useState<string | null>(null);

  const ruleQuery: SignalQualityRuleQuery = useMemo(
    () => ({
      query: filterValue(query),
      domain: filterValue(canonicalDomainCode(domain)),
      severity: filterValue(severity),
      action: filterValue(action),
      enabled: enabledFilter(enabled),
      offset: 0,
      limit: 200,
    }),
    [action, domain, enabled, query, severity]
  );

  const rulesQuery = useSignalQualityRules(ruleQuery);
  const referencesQuery = useSignalQualityReferences();
  const historyQuery = useSignalQualityHistory(60);
  const metricDomainsQuery = useMetricDomainsOverview({ limit: 250 });
  const rules = rulesQuery.data?.items ?? [];
  const groups = referencesQuery.data?.groups ?? [];
  const profiles = referencesQuery.data?.profiles ?? [];
  const history = historyQuery.data ?? [];

  const facets = rulesQuery.data?.facets;
  const domainLabelByCode = useMemo(() => {
    const labels = new Map<string, string>();
    (metricDomainsQuery.data?.domains ?? []).forEach((item) => {
      const code = canonicalDomainCode(item.domainCode);
      if (code) {
        labels.set(code, displayDomainName(code, item.domainName));
      }
    });
    return labels;
  }, [metricDomainsQuery.data?.domains]);
  const domainLabel = (value?: string | null): string => {
    const code = canonicalDomainCode(value);
    return domainLabelByCode.get(code) ?? displayDomainName(code);
  };
  const domainFacetCounts = useMemo(() => {
    const counts = new Map<string, number>();
    (facets?.domains ?? []).forEach((facet) => {
      const code = canonicalDomainCode(facet.value);
      if (code) {
        counts.set(code, (counts.get(code) ?? 0) + facet.count);
      }
    });
    return counts;
  }, [facets?.domains]);
  const domainOptions = useMemo<MetricDomainOption[]>(() => {
    return buildMetricDomainOptions(metricDomainsQuery.data?.domains ?? [], [], { includeFacetOnly: false })
      .map((option) => ({
        ...option,
        count: domainFacetCounts.get(option.value),
      }))
      .sort((left, right) => left.label.localeCompare(right.label, 'ru'));
  }, [domainFacetCounts, metricDomainsQuery.data?.domains]);
  const modalDomainOptions = useMemo<MetricDomainOption[]>(() => {
    const byValue = new Map(domainOptions.map((option) => [option.value, option]));
    const formDomain = canonicalDomainCode(form.domain);
    if (formDomain && !byValue.has(formDomain)) {
      byValue.set(formDomain, {
        value: formDomain,
        label: domainLabel(formDomain),
      });
    }
    return Array.from(byValue.values()).sort((left, right) => left.label.localeCompare(right.label, 'ru'));
  }, [domainLabelByCode, domainOptions, form.domain]);
  const totalRules = rulesQuery.data?.pageMeta.total ?? 0;
  const activeRules = rules.filter((rule) => rule.enabled).length;
  const criticalRules = rules.filter((rule) => rule.severity === 'critical').length;

  const saveRuleMutation = useMutation({
    mutationFn: async ({ payload, mode, ruleId }: RuleSaveMutationInput) => {
      return mode === 'edit' && ruleId
        ? agentOpsGovernanceApi.updateSignalQualityRule(ruleId, payload)
        : agentOpsGovernanceApi.createSignalQualityRule(payload);
    },
    onSuccess: () => {
      toast.success('Правило сохранено');
      setFormError(null);
      setModalMode(null);
      setEditingRule(null);
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'signal-quality-rules'] });
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'signal-quality-history'] });
    },
    onError: (error) => {
      const message = error instanceof Error ? error.message : 'Не удалось сохранить правило';
      setFormError(message);
      toast.error(message);
    },
  });

  const toggleMutation = useMutation({
    mutationFn: (payload: { rule: SignalQualityRuleResponse; enabled: boolean }) =>
      agentOpsGovernanceApi.updateSignalQualityRuleEnabled(payload.rule.id, {
        enabled: payload.enabled,
        ...withChangedBy({}),
      }),
    onSuccess: () => {
      toast.success('Статус правила обновлен');
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'signal-quality-rules'] });
    },
    onError: (error) => toast.error(error instanceof Error ? error.message : 'Не удалось обновить статус'),
  });

  const runCheckMutation = useMutation({
    mutationFn: () =>
      agentOpsGovernanceApi.runSignalQualityCheck(runId.trim(), withCreatedBy({
        profileCode: filterValue(profileCode),
      })),
    onSuccess: (response) => {
      setLatestCheck(response);
      toast.success('Проверка завершена');
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'signal-quality-history'] });
    },
    onError: (error) => toast.error(error instanceof Error ? error.message : 'Проверка не запущена'),
  });

  const openCreateModal = () => {
    setEditingRule(null);
    setForm(defaultFormState);
    setFormError(null);
    setModalMode('create');
  };

  const openEditModal = (rule: SignalQualityRuleResponse) => {
    setEditingRule(rule);
    setForm(formFromRule(rule));
    setFormError(null);
    setModalMode('edit');
  };

  const updateForm = <K extends keyof RuleFormState>(key: K, value: RuleFormState[K]) => {
    setFormError(null);
    setForm((current) => ({ ...current, [key]: value }));
  };

  const handleSaveRule = () => {
    if (!modalMode) {
      return;
    }
    let payload: SignalQualityRulePayload;
    try {
      payload = buildPayload(form);
    } catch (error) {
      const message = error instanceof Error ? error.message : 'Форма правила невалидна';
      setFormError(message);
      toast.error(message);
      return;
    }
    saveRuleMutation.mutate({ payload, mode: modalMode, ruleId: editingRule?.id });
  };

  const handleToggle = (rule: SignalQualityRuleResponse, nextEnabled: boolean) => {
    if (!nextEnabled && rule.enabled && rule.severity === 'critical') {
      const confirmed = window.confirm('Критическое правило будет выключено. Продолжить?');
      if (!confirmed) {
        return;
      }
    }
    toggleMutation.mutate({ rule, enabled: nextEnabled });
  };

  return (
    <AgentOpsGovernanceTemplate
      title="Правила качества сигналов"
      subtitle="Проверка полноты и корректности runtime-сигналов перед расчетом метрик."
      toolbar={(
        <button type="button" className={styles.primaryButton} onClick={openCreateModal}>
          <Plus size={16} />
          Создать правило
        </button>
      )}
    >
      <div className={styles.ruleSectionNav} role="tablist" aria-label="Разделы правил качества сигналов">
        {([
          ['rules', 'Правила'],
          ['groups', 'Группы правил'],
          ['profiles', 'Профили качества'],
          ['history', 'История проверок'],
        ] as Array<[RulesTab, string]>).map(([tab, label]) => (
          <div
            key={tab}
            role="tab"
            tabIndex={0}
            aria-selected={activeTab === tab}
            className={`${styles.ruleSectionItem} ${activeTab === tab ? styles.ruleSectionItemActive : ''}`}
            style={{
              minWidth: 'fit-content',
              height: 38,
              minHeight: 38,
              padding: '0 12px',
              color: activeTab === tab ? '#1d4ed8' : '#334155',
              backgroundColor: activeTab === tab ? '#eff6ff' : '#ffffff',
              border: `1px solid ${activeTab === tab ? '#2563eb' : '#dbe3f5'}`,
            }}
            onClick={() => setActiveTab(tab)}
            onKeyDown={(event) => {
              if (event.key === 'Enter' || event.key === ' ') {
                event.preventDefault();
                setActiveTab(tab);
              }
            }}
          >
            <span
              className={styles.tabButtonLabel}
              style={{
                display: 'inline-flex',
                alignItems: 'center',
                color: 'inherit',
                fontSize: 13,
                fontWeight: 600,
                lineHeight: '16px',
                whiteSpace: 'nowrap',
              }}
            >
              {label}
            </span>
          </div>
        ))}
      </div>

      <FilterBar isRefreshing={rulesQuery.isFetching} onRefresh={() => void rulesQuery.refetch()}>
        <label className={styles.filterControl}>
          Поиск
          <span className={styles.inputWithIcon}>
            <Search size={15} />
            <input
              className={styles.input}
              value={query}
              onChange={(event) => setQuery(event.target.value)}
              placeholder="Правило, сигнал, домен"
            />
          </span>
        </label>
        <label className={styles.filterControl}>
          Домен
          <select className={styles.select} value={domain} onChange={(event) => setDomain(event.target.value)}>
            <option value="all">Все домены</option>
            {domainOptions.map((option) => (
              <option key={option.value} value={option.value}>
                {option.label}{option.count === undefined ? '' : ` (${option.count})`}
              </option>
            ))}
          </select>
        </label>
        <label className={styles.filterControl}>
          Severity
          <select className={styles.select} value={severity} onChange={(event) => setSeverity(event.target.value)}>
            <option value="all">Все уровни</option>
            <option value="critical">Критический</option>
            <option value="medium">Средний</option>
            <option value="low">Низкий</option>
          </select>
        </label>
        <label className={styles.filterControl}>
          Действие
          <select className={styles.select} value={action} onChange={(event) => setAction(event.target.value)}>
            <option value="all">Все действия</option>
            <option value="block_metric_calculation">Блокировать расчет</option>
            <option value="reduce_confidence">Снизить уверенность</option>
          </select>
        </label>
        <label className={styles.filterControl}>
          Статус
          <select className={styles.select} value={enabled} onChange={(event) => setEnabled(event.target.value)}>
            <option value="all">Все</option>
            <option value="enabled">Включены</option>
            <option value="disabled">Выключены</option>
          </select>
        </label>
      </FilterBar>

      <div className={styles.layout}>
        <main className={styles.mainColumn}>
          {activeTab === 'rules' ? (
            <RulesTable
              rules={rules}
              total={totalRules}
              isLoading={rulesQuery.isLoading}
              isError={rulesQuery.isError}
              domainLabel={domainLabel}
              onEdit={openEditModal}
              onToggle={handleToggle}
              togglePending={toggleMutation.isPending}
            />
          ) : null}
          {activeTab === 'groups' ? <GroupsPanel groups={groups} isLoading={referencesQuery.isLoading} /> : null}
          {activeTab === 'profiles' ? <ProfilesPanel profiles={profiles} isLoading={referencesQuery.isLoading} /> : null}
          {activeTab === 'history' ? <HistoryPanel history={history} isLoading={historyQuery.isLoading} /> : null}
        </main>

        <aside className={styles.sideColumn}>
          <SectionPanel title="Проверка качества сигнала" subtitle="Запуск проверки для конкретного run">
            <div className={styles.stack}>
              <label className={styles.filterControl}>
                ID запуска
                <input
                  className={styles.input}
                  value={runId}
                  onChange={(event) => setRunId(event.target.value)}
                  placeholder="UUID run"
                />
              </label>
              <label className={styles.filterControl}>
                Профиль
                <select
                  className={styles.select}
                  value={profileCode}
                  onChange={(event) => setProfileCode(event.target.value)}
                >
                  <option value="">Default</option>
                  {profiles.map((profile) => (
                    <option key={profile.id} value={profile.code}>
                      {profile.name}
                    </option>
                  ))}
                </select>
              </label>
              <button
                type="button"
                className={styles.primaryButton}
                disabled={!runId.trim() || runCheckMutation.isPending}
                onClick={() => runCheckMutation.mutate()}
              >
                <Play size={16} />
                Запустить проверку
              </button>
            </div>
          </SectionPanel>

          <SummaryPanel activeRules={activeRules} criticalRules={criticalRules} totalRules={totalRules} />
          <CheckResultPanel check={latestCheck} domainLabel={domainLabel} />
        </aside>
      </div>

      {modalMode ? (
        <RuleModal
          mode={modalMode}
          form={form}
          groups={groups}
          domainOptions={modalDomainOptions}
          isSaving={saveRuleMutation.isPending}
          error={formError}
          onChange={updateForm}
          onClose={() => setModalMode(null)}
          onSave={handleSaveRule}
        />
      ) : null}
    </AgentOpsGovernanceTemplate>
  );
};

interface RulesTableProps {
  rules: SignalQualityRuleResponse[];
  total: number;
  isLoading: boolean;
  isError: boolean;
  togglePending: boolean;
  domainLabel: (value?: string | null) => string;
  onEdit: (rule: SignalQualityRuleResponse) => void;
  onToggle: (rule: SignalQualityRuleResponse, nextEnabled: boolean) => void;
}

const RulesTable: React.FC<RulesTableProps> = ({
  rules,
  total,
  isLoading,
  isError,
  togglePending,
  domainLabel,
  onEdit,
  onToggle,
}) => (
  <SectionPanel title="Правила" subtitle={`Показано ${rules.length} из ${total}`}>
    {isLoading ? <div className={styles.loadingState}>Загрузка правил...</div> : null}
    {isError ? <div className={styles.errorState}>Не удалось загрузить правила</div> : null}
    {!isLoading && !isError && rules.length === 0 ? <div className={styles.emptyState}>Правила не найдены</div> : null}
    {!isLoading && !isError && rules.length > 0 ? (
      <div className={styles.tableWrap}>
        <table className={styles.dataTable}>
          <thead>
            <tr>
              <th>Правило</th>
              <th>Сигнал</th>
              <th>Условие</th>
              <th>Severity</th>
              <th>Действие</th>
              <th>Домен</th>
              <th>Метрики</th>
              <th>Включено</th>
              <th>Последнее срабатывание</th>
              <th />
            </tr>
          </thead>
          <tbody>
            {rules.map((rule) => (
              <tr key={rule.id}>
                <td>
                  <div className={styles.metricNameCell}>
                    <strong className={styles.metricName}>{rule.name}</strong>
                    <span className={styles.metricCode}>{rule.code}</span>
                  </div>
                </td>
                <td>{rule.signalCode}</td>
                <td>{conditionLabel(rule.conditionType)}</td>
                <td><StatusPill value={rule.severity} /></td>
                <td>{actionLabel(rule.action)}</td>
                <td>{domainLabel(rule.domain)}</td>
                <td>{rule.metricCodes.length ? rule.metricCodes.join(', ') : 'Все метрики'}</td>
                <td>
                  <label className={styles.toggleLabel}>
                    <input
                      type="checkbox"
                      checked={rule.enabled}
                      disabled={togglePending}
                      onChange={(event) => onToggle(rule, event.target.checked)}
                    />
                    <span className={styles.toggleText}>{rule.enabled ? 'Да' : 'Нет'}</span>
                  </label>
                </td>
                <td>{formatDateTime(rule.lastTriggeredAt)}</td>
                <td>
                  <button type="button" className={styles.iconButton} title="Редактировать" onClick={() => onEdit(rule)}>
                    <Edit3 size={15} />
                  </button>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    ) : null}
  </SectionPanel>
);

const GroupsPanel: React.FC<{ groups: SignalQualityRuleGroupDto[]; isLoading: boolean }> = ({ groups, isLoading }) => (
  <SectionPanel title="Группы правил">
    {isLoading ? <div className={styles.loadingState}>Загрузка групп...</div> : null}
    {!isLoading && groups.length === 0 ? <div className={styles.emptyState}>Группы не настроены</div> : null}
    {!isLoading && groups.length > 0 ? (
      <div className={styles.tableWrap}>
        <table className={styles.dataTable}>
          <thead>
            <tr>
              <th>Код</th>
              <th>Название</th>
              <th>Описание</th>
              <th>Порядок</th>
              <th>Статус</th>
            </tr>
          </thead>
          <tbody>
            {groups.map((group) => (
              <tr key={group.id}>
                <td>{group.code}</td>
                <td>{group.name}</td>
                <td>{group.description ?? '-'}</td>
                <td>{group.sortOrder}</td>
                <td><StatusPill value={group.enabled ? 'active' : 'disabled'} /></td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    ) : null}
  </SectionPanel>
);

const ProfilesPanel: React.FC<{ profiles: SignalQualityProfileDto[]; isLoading: boolean }> = ({ profiles, isLoading }) => (
  <SectionPanel title="Профили качества">
    {isLoading ? <div className={styles.loadingState}>Загрузка профилей...</div> : null}
    {!isLoading && profiles.length === 0 ? <div className={styles.emptyState}>Профили не настроены</div> : null}
    {!isLoading && profiles.length > 0 ? (
      <div className={styles.tableWrap}>
        <table className={styles.dataTable}>
          <thead>
            <tr>
              <th>Код</th>
              <th>Название</th>
              <th>Правила</th>
              <th>Статус</th>
              <th>Обновлен</th>
            </tr>
          </thead>
          <tbody>
            {profiles.map((profile) => (
              <tr key={profile.id}>
                <td>{profile.code}</td>
                <td>{profile.name}</td>
                <td>{profile.ruleCodes.join(', ')}</td>
                <td><StatusPill value={profile.enabled ? 'active' : 'disabled'} /></td>
                <td>{formatDateTime(profile.updatedAt)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    ) : null}
  </SectionPanel>
);

const HistoryPanel: React.FC<{ history: SignalQualityHistoryResponse[]; isLoading: boolean }> = ({ history, isLoading }) => (
  <SectionPanel title="История проверок">
    {isLoading ? <div className={styles.loadingState}>Загрузка истории...</div> : null}
    {!isLoading && history.length === 0 ? <div className={styles.emptyState}>Проверок пока нет</div> : null}
    {!isLoading && history.length > 0 ? (
      <div className={styles.tableWrap}>
        <table className={styles.dataTable}>
          <thead>
            <tr>
              <th>Run</th>
              <th>Профиль</th>
              <th>Итог</th>
              <th>Critical</th>
              <th>Medium</th>
              <th>Low</th>
              <th>Завершена</th>
            </tr>
          </thead>
          <tbody>
            {history.map((item) => (
              <tr key={item.checkId}>
                <td>{item.runId}</td>
                <td>{item.profileCode ?? '-'}</td>
                <td><StatusPill value={item.metricCalculationStatus} /></td>
                <td>{item.critical}</td>
                <td>{item.medium}</td>
                <td>{item.low}</td>
                <td>{formatDateTime(item.completedAt)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    ) : null}
  </SectionPanel>
);

const SummaryPanel: React.FC<{ activeRules: number; criticalRules: number; totalRules: number }> = ({
  activeRules,
  criticalRules,
  totalRules,
}) => (
  <SectionPanel title="Сводка правил">
    <div className={styles.drawerThresholdGrid}>
      <div>
        <span>Всего</span>
        <strong>{totalRules}</strong>
      </div>
      <div>
        <span>Включено</span>
        <strong>{activeRules}</strong>
      </div>
      <div>
        <span>Критичных</span>
        <strong>{criticalRules}</strong>
      </div>
    </div>
  </SectionPanel>
);

const CheckResultPanel: React.FC<{
  check: SignalQualityCheckResponse | null;
  domainLabel: (value?: string | null) => string;
}> = ({ check, domainLabel }) => {
  if (!check) {
    return (
      <SectionPanel title="Итог проверки">
        <div className={styles.emptyState}>Запустите проверку, чтобы увидеть результат</div>
      </SectionPanel>
    );
  }

  const blocked = check.metricCalculationStatus === 'blocked';

  return (
    <SectionPanel title="Итог проверки" subtitle={check.runId ?? undefined}>
      <div className={styles.stack}>
        <div className={styles.scoreHero}>
          {blocked ? <ShieldAlert size={32} color="#dc2626" /> : <CheckCircle2 size={32} color="#16a34a" />}
          <div>
            <StatusPill value={check.metricCalculationStatus} />
            <p className={styles.panelSubtitle}>{checkStatusLabel(check.metricCalculationStatus)}</p>
          </div>
        </div>
        <div className={styles.drawerThresholdGrid}>
          <div>
            <span>Critical</span>
            <strong>{check.severityCounts.critical}</strong>
          </div>
          <div>
            <span>Medium</span>
            <strong>{check.severityCounts.medium}</strong>
          </div>
          <div>
            <span>Low</span>
            <strong>{check.severityCounts.low}</strong>
          </div>
        </div>
        <div className={styles.detailRow}>
          <span>Агент</span>
          <strong>{check.agentName ?? '-'}</strong>
        </div>
        <div className={styles.detailRow}>
          <span>Сценарий</span>
          <strong>{check.scenario ?? '-'}</strong>
        </div>
        <div className={styles.detailRow}>
          <span>Домен</span>
          <strong>{domainLabel(check.domain) || '-'}</strong>
        </div>
        <ViolationList violations={check.violations} />
      </div>
    </SectionPanel>
  );
};

const ViolationList: React.FC<{ violations: SignalQualityViolationResponse[] }> = ({ violations }) => (
  <div className={styles.eventList}>
    {violations.length === 0 ? <div className={styles.emptyState}>Нарушений нет</div> : null}
    {violations.map((violation) => (
      <article key={violation.id} className={styles.eventCard}>
        <div className={styles.eventHeader}>
          <StatusPill value={violation.severity} />
          <span className={styles.smallText}>{violation.signalCode}</span>
        </div>
        <div className={styles.metricNameCell}>
          <strong className={styles.metricName}>{violation.ruleName}</strong>
          <span className={styles.metricCode}>{violation.ruleCode}</span>
        </div>
        <p className={styles.insightDescription}>{violation.message}</p>
        <div className={styles.detailRow}>
          <span>Фактически</span>
          <strong>{formatValue(violation.actualValue)}</strong>
        </div>
        <div className={styles.detailRow}>
          <span>Ожидалось</span>
          <strong>{formatValue(violation.expectedValue)}</strong>
        </div>
      </article>
    ))}
  </div>
);

interface RuleModalProps {
  mode: Exclude<RuleModalMode, null>;
  form: RuleFormState;
  groups: SignalQualityRuleGroupDto[];
  domainOptions: MetricDomainOption[];
  isSaving: boolean;
  error: string | null;
  onChange: <K extends keyof RuleFormState>(key: K, value: RuleFormState[K]) => void;
  onClose: () => void;
  onSave: () => void;
}

const RuleModal: React.FC<RuleModalProps> = ({
  mode,
  form,
  groups,
  domainOptions,
  isSaving,
  error,
  onChange,
  onClose,
  onSave,
}) => (
  <div className={styles.modalBackdrop} role="presentation">
    <section className={styles.metricFormModal} role="dialog" aria-modal="true" aria-label="Правило качества сигнала">
      <header className={styles.modalHeader}>
        <div>
          <h2>{mode === 'create' ? 'Создать правило' : 'Редактировать правило'}</h2>
          <p>Условия применяются перед расчетом метрик.</p>
        </div>
        <button type="button" className={styles.iconButton} onClick={onClose} title="Закрыть">
          <X size={16} />
        </button>
      </header>

      <div className={styles.metricFormGrid}>
        <label>
          Код
          <input className={styles.input} value={form.code} onChange={(event) => onChange('code', event.target.value)} />
        </label>
        <label>
          Название
          <input className={styles.input} value={form.name} onChange={(event) => onChange('name', event.target.value)} />
        </label>
        <label>
          Сигнал
          <input
            className={styles.input}
            value={form.signalCode}
            onChange={(event) => onChange('signalCode', event.target.value)}
            placeholder="latency_ms"
          />
        </label>
        <label>
          Условие
          <select className={styles.select} value={form.conditionType} onChange={(event) => onChange('conditionType', event.target.value)}>
            <option value="must_be_present">must_be_present</option>
            <option value="gte">gte</option>
            <option value="lte_signal">lte_signal</option>
            <option value="matches_model_pricing">matches_model_pricing</option>
            <option value="conditional_present">conditional_present</option>
          </select>
        </label>
        <label>
          Severity
          <select className={styles.select} value={form.severity} onChange={(event) => onChange('severity', event.target.value)}>
            <option value="critical">Критический</option>
            <option value="medium">Средний</option>
            <option value="low">Низкий</option>
          </select>
        </label>
        <label>
          Действие
          <select className={styles.select} value={form.action} onChange={(event) => onChange('action', event.target.value)}>
            <option value="block_metric_calculation">Блокировать расчет</option>
            <option value="reduce_confidence">Снизить уверенность</option>
          </select>
        </label>
        <label>
          Домен
          <select
            className={styles.select}
            value={canonicalDomainCode(form.domain)}
            onChange={(event) => onChange('domain', event.target.value)}
          >
            {domainOptions.map((option) => (
              <option key={option.value} value={option.value}>
                {option.label}
              </option>
            ))}
          </select>
        </label>
        <label>
          Группа
          <select className={styles.select} value={form.groupId} onChange={(event) => onChange('groupId', event.target.value)}>
            <option value="">Без группы</option>
            {groups.map((group) => (
              <option key={group.id} value={group.id}>
                {group.name}
              </option>
            ))}
          </select>
        </label>
        <label className={styles.formWide}>
          Метрики
          <input
            className={styles.input}
            value={form.metricCodes}
            onChange={(event) => onChange('metricCodes', event.target.value)}
            placeholder="accuracy, cost_per_run"
          />
        </label>
        <label className={styles.formWide}>
          Описание
          <textarea
            className={styles.input}
            rows={3}
            value={form.description}
            onChange={(event) => onChange('description', event.target.value)}
          />
        </label>
        <label className={styles.formWide}>
          JSON конфигурации условия
          <textarea
            className={styles.input}
            rows={5}
            value={form.conditionConfig}
            onChange={(event) => onChange('conditionConfig', event.target.value)}
          />
        </label>
        <label className={styles.checkboxLine}>
          <input type="checkbox" checked={form.enabled} onChange={(event) => onChange('enabled', event.target.checked)} />
          <span>Правило включено</span>
        </label>
      </div>

      {error ? <div className={styles.fieldHintError} role="alert">{error}</div> : null}

      <footer className={styles.modalFooter}>
        <button type="button" className={styles.secondaryButton} onClick={onClose}>
          Отмена
        </button>
        <button type="button" className={styles.primaryButton} disabled={isSaving} onClick={onSave}>
          {isSaving ? <AlertTriangle size={16} /> : <CheckCircle2 size={16} />}
          Сохранить
        </button>
      </footer>
    </section>
  </div>
);
