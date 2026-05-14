import React, { useEffect, useMemo, useState } from 'react';
import toast from 'react-hot-toast';
import {
  BookOpen,
  CheckCircle2,
  CircleGauge,
  FlaskConical,
  Headphones,
  Landmark,
  Layers3,
  Pencil,
  Plus,
  RefreshCw,
  Search,
  ShieldCheck,
  SlidersHorizontal,
  Wrench,
  X,
} from 'lucide-react';
import {
  useCreateMetricDomain,
  useMetricCatalogSearch,
  useMetricDomainsOverview,
  useRunMetricDomainSimulation,
  useUpdateMetricDomain,
} from '../hooks/useAgentOpsGovernanceQueries';
import { AgentOpsGovernanceTemplate } from '../templates/AgentOpsGovernanceTemplate';
import {
  DomainManagementDomainRequest,
  MetricDomainGroupAssignmentDto,
  MetricDomainInspectorDto,
  MetricDomainOverviewQuery,
  MetricDomainRowDto,
  ScoringSimulationResponse,
} from '../types';
import { getCurrentActor } from '../utils/currentActor';
import {
  buildMetricDomainRows,
  buildMetricDomainOptions,
  canonicalDomainCode,
  displayDomainName,
  MetricDomainOption,
} from '../utils/metricDomains';
import { useRouter } from '../../../../hooks/useRouter';
import styles from '../styles/AgentOpsGovernance.module.css';

type InspectorTab = 'overview' | 'configuration' | 'inheritance' | 'history';

interface DomainEditorState {
  mode: 'create' | 'edit';
  domainCode?: string;
  code: string;
  name: string;
  description: string;
  parentCode: string;
  domainType: string;
  sortOrder: string;
  status: string;
  createProfile: boolean;
  profileCode: string;
  profileName: string;
  supportedAgentTypes: string;
}

const DOMAIN_TYPE_OPTIONS = [
  { value: '', label: 'Все типы' },
  { value: 'business', label: 'Бизнес' },
  { value: 'technical', label: 'Технический' },
  { value: 'internal', label: 'Внутренний' },
];

const EDIT_DOMAIN_TYPE_OPTIONS = DOMAIN_TYPE_OPTIONS.filter((option) => option.value);

const STATUS_OPTIONS = [
  { value: '', label: 'Все статусы' },
  { value: 'active', label: 'Активен' },
  { value: 'draft', label: 'Черновик' },
  { value: 'inactive', label: 'Неактивен' },
  { value: 'archived', label: 'В архиве' },
];

const TAB_LABELS: Record<InspectorTab, string> = {
  overview: 'Обзор',
  configuration: 'Конфигурация',
  inheritance: 'Наследование',
  history: 'История изменений',
};

const STATUS_LABELS: Record<string, string> = {
  active: 'Активен',
  draft: 'Черновик',
  inactive: 'Неактивен',
  archived: 'В архиве',
  published: 'Опубликован',
};

const VERDICT_LABELS: Record<string, string> = {
  excellent: 'Отлично',
  target: 'Цель',
  pass: 'Проход',
  warn: 'Внимание',
  fail: 'Провал',
  blocked: 'Блокировано',
  no_data: 'Нет данных',
};

const HARD_GATE_ACTION_LABELS: Record<string, string> = {
  block: 'блокировать',
  warn: 'предупредить',
  review: 'отправить на проверку',
};

const HARD_GATE_SEVERITY_LABELS: Record<string, string> = {
  critical: 'критичная',
  high: 'высокая',
  medium: 'средняя',
  low: 'низкая',
};

const formatNumber = (value?: number | null, digits = 1): string => {
  if (value === undefined || value === null || Number.isNaN(Number(value))) {
    return '—';
  }
  const formatted = Number(value).toFixed(digits);
  return formatted.replace(/0+$/, '').replace(/\.$/, '');
};

const formatPercent = (value?: number | null): string => `${formatNumber(value)}%`;

const formatDateTime = (value?: string | null): string => {
  if (!value) {
    return '—';
  }
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) {
    return '—';
  }
  return new Intl.DateTimeFormat('ru-RU', {
    day: '2-digit',
    month: 'short',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
  }).format(date);
};

const normalize = (value?: string | null): string => value?.trim().toLowerCase() ?? '';

const compactLabel = (value?: string | null): string => value?.trim() || '—';

const badgeTone = (status?: string | null): string => {
  const normalized = normalize(status);
  if (normalized === 'active' || normalized === 'published' || normalized === 'pass' || normalized === 'excellent') {
    return styles.metricDomainsPillSuccess;
  }
  if (normalized === 'draft' || normalized === 'warn' || normalized === 'target') {
    return styles.metricDomainsPillWarning;
  }
  if (normalized === 'inactive' || normalized === 'archived' || normalized === 'fail' || normalized === 'blocked') {
    return styles.metricDomainsPillDanger;
  }
  return styles.metricDomainsPillNeutral;
};

const domainIcon = (domain: MetricDomainRowDto) => {
  const code = normalize(domain.domainCode);
  if (code.includes('customer') || code.includes('support')) {
    return <Headphones size={18} />;
  }
  if (code.includes('security') || code.includes('compliance')) {
    return <ShieldCheck size={18} />;
  }
  if (code.includes('finance')) {
    return <Landmark size={18} />;
  }
  if (code.includes('workflow')) {
    return <SlidersHorizontal size={18} />;
  }
  if (code.includes('internal')) {
    return <Wrench size={18} />;
  }
  if (code.includes('research')) {
    return <BookOpen size={18} />;
  }
  if (domain.domainType === 'technical') {
    return <Layers3 size={18} />;
  }
  return <CircleGauge size={18} />;
};

const selectedParam = (params: URLSearchParams, key: string): string => params.get(key) ?? '';

const toQueryString = (entries: Record<string, string | undefined>): string => {
  const params = new URLSearchParams();
  Object.entries(entries).forEach(([key, value]) => {
    if (value?.trim()) {
      params.set(key, value.trim());
    }
  });
  const query = params.toString();
  return query ? `?${query}` : '';
};

const defaultEditorState = (domain?: MetricDomainRowDto | null): DomainEditorState => {
  if (domain) {
    const domainCode = canonicalDomainCode(domain.domainCode);
    return {
      mode: 'edit',
      domainCode,
      code: domainCode,
      name: displayDomainName(domainCode, domain.domainName),
      description: domain.description ?? '',
      parentCode: canonicalDomainCode(domain.parentDomainCode),
      domainType: domain.domainType || 'business',
      sortOrder: '',
      status: domain.status || 'active',
      createProfile: false,
      profileCode: '',
      profileName: '',
      supportedAgentTypes: '',
    };
  }
  return {
    mode: 'create',
    code: '',
    name: '',
    description: '',
    parentCode: '',
    domainType: 'business',
    sortOrder: '',
    status: 'active',
    createProfile: true,
    profileCode: '',
    profileName: '',
    supportedAgentTypes: '',
  };
};

const MetricGroupsList: React.FC<{ groups: MetricDomainGroupAssignmentDto[] }> = ({ groups }) => {
  if (!groups.length) {
    return <p className={styles.metricDomainsEmptyText}>Группы метрик пока не назначены.</p>;
  }
  return (
    <div className={styles.metricDomainsGroupList}>
      {groups.map((group) => (
        <div key={group.groupId ?? group.groupCode ?? group.groupName} className={styles.metricDomainsGroupRow}>
          <div className={styles.metricDomainsGroupHeader}>
            <span
              className={styles.metricDomainsGroupSwatch}
              style={{ background: group.groupColor ?? '#2563eb' }}
              aria-hidden="true"
            />
            <strong>{group.groupName || group.groupCode || 'Группа метрик'}</strong>
            <b>{formatPercent(group.weightPercent)}</b>
          </div>
          <div className={styles.metricDomainsBarTrack}>
            <span style={{ width: `${Math.max(2, Math.min(Number(group.weightPercent ?? 0), 100))}%` }} />
          </div>
          <small>{group.metricCount} метрик</small>
        </div>
      ))}
    </div>
  );
};

const InspectorOverview: React.FC<{
  inspector: MetricDomainInspectorDto;
  simulation?: ScoringSimulationResponse | null;
  simulationPending: boolean;
  onRunSimulation: () => void;
}> = ({ inspector, simulation, simulationPending, onRunSimulation }) => {
  const supportedAgents = inspector.supportedAgentTypes.filter((agent) => agent.supported);
  return (
    <div className={styles.metricDomainsInspectorBody}>
      <section className={styles.metricDomainsSection}>
        <div className={styles.metricDomainsSectionHeader}>
          <h3>Связанные профили оценки</h3>
          <span>{inspector.relatedProfiles.length}</span>
        </div>
        <div className={styles.metricDomainsProfileList}>
          {inspector.relatedProfiles.length ? inspector.relatedProfiles.map((profile) => (
            <div key={profile.id} className={styles.metricDomainsProfileRow}>
              <div>
                <strong>{profile.name}</strong>
                <small>{profile.profileCode || 'без кода'} · {STATUS_LABELS[normalize(profile.status)] ?? profile.status}</small>
              </div>
              <span className={`${styles.metricDomainsPill} ${profile.baseProfile ? styles.metricDomainsPillSuccess : styles.metricDomainsPillNeutral}`}>
                {profile.baseProfile ? 'Основной' : 'Профиль'}
              </span>
            </div>
          )) : <p className={styles.metricDomainsEmptyText}>Профили оценки не найдены.</p>}
        </div>
      </section>

      <section className={styles.metricDomainsSection}>
        <div className={styles.metricDomainsSectionHeader}>
          <h3>Поддерживаемые типы агентов</h3>
          <span>{supportedAgents.length}</span>
        </div>
        <div className={styles.metricDomainsChipList}>
          {supportedAgents.length ? supportedAgents.map((agent) => (
            <span key={agent.name} className={styles.metricDomainsChip}>
              {agent.name}
            </span>
          )) : <span className={styles.metricDomainsMuted}>Нет включенных типов агентов</span>}
        </div>
      </section>

      <section className={styles.metricDomainsSection}>
        <div className={styles.metricDomainsSectionHeader}>
          <h3>Назначенные группы метрик</h3>
          <span>{inspector.metricGroups.length}</span>
        </div>
        <MetricGroupsList groups={inspector.metricGroups} />
      </section>

      <section className={styles.metricDomainsSection}>
        <div className={styles.metricDomainsSectionHeader}>
          <h3>Симуляция итоговой модели</h3>
          <button
            type="button"
            className={styles.secondaryButton}
            onClick={onRunSimulation}
            disabled={simulationPending || !inspector.scoringModel?.modelVersionId}
          >
            <FlaskConical size={16} />
            {simulationPending ? 'Запускается…' : 'Запустить симуляцию'}
          </button>
        </div>
        {simulation ? (
          <div className={styles.metricDomainsSimulationResult}>
            <strong>{formatPercent(simulation.totalScore)}</strong>
            <span>{VERDICT_LABELS[normalize(simulation.verdict)] ?? simulation.verdict}</span>
            <small>Жесткие условия: {simulation.summary?.hardGatesPassed ?? 0}/{simulation.summary?.hardGatesTotal ?? 0}</small>
          </div>
        ) : (
          <p className={styles.metricDomainsEmptyText}>
            Будут использованы последние сохраненные значения scorecard или значения из выбранного запуска. Для расширенного сценария «что если» откройте{' '}
            <a className={styles.metricDomainsInlineLink} href="/agentops/formula-lab">Лабораторию формул</a>.
          </p>
        )}
      </section>

      <section className={styles.metricDomainsSection}>
        <div className={styles.metricDomainsThresholdLegend}>
          <span><i data-kind="pass" />≥ {formatNumber(inspector.domain.thresholds?.pass)}</span>
          <span><i data-kind="warn" />{formatNumber(inspector.domain.thresholds?.warn)} – {formatNumber(inspector.domain.thresholds?.pass)}</span>
          <span><i data-kind="fail" />&lt; {formatNumber(inspector.domain.thresholds?.warn)}</span>
        </div>
      </section>
    </div>
  );
};

const InspectorConfiguration: React.FC<{ inspector: MetricDomainInspectorDto }> = ({ inspector }) => (
  <div className={styles.metricDomainsInspectorBody}>
    <section className={styles.metricDomainsSection}>
      <div className={styles.metricDomainsSectionHeader}>
        <h3>Весовая модель</h3>
        <span>{formatPercent(inspector.scoringModel?.totalWeightPercent)}</span>
      </div>
      <div className={styles.metricDomainsFormulaBox}>
        <strong>{inspector.scoringModel?.version ? `Версия ${inspector.scoringModel.version}` : 'Версия не выбрана'}</strong>
        <p>{inspector.scoringModel?.formula || 'Итоговый балл = взвешенная сумма нормализованных метрик'}</p>
      </div>
      <MetricGroupsList groups={inspector.metricGroups} />
    </section>

    <section className={styles.metricDomainsSection}>
      <div className={styles.metricDomainsSectionHeader}>
        <h3>Жесткие условия</h3>
        <span>{inspector.hardGates.length}</span>
      </div>
      <div className={styles.metricDomainsEventList}>
        {inspector.hardGates.length ? inspector.hardGates.map((gate) => (
          <div key={`${gate.ruleKind}-${gate.ruleId}`} className={styles.metricDomainsEventRow}>
            <CheckCircle2 size={15} />
            <div>
              <strong>{gate.name || 'Правило'}</strong>
              <small>
                {gate.ruleKind} · {HARD_GATE_SEVERITY_LABELS[normalize(gate.severity)] ?? gate.severity ?? 'обычная'} · действие:{' '}
                {HARD_GATE_ACTION_LABELS[normalize(gate.action)] ?? gate.action ?? 'блокировать'}
              </small>
            </div>
          </div>
        )) : <p className={styles.metricDomainsEmptyText}>Жесткие правила не настроены.</p>}
      </div>
    </section>

    <section className={styles.metricDomainsSection}>
      <div className={styles.metricDomainsSectionHeader}>
        <h3>Конфликты</h3>
        <span>{inspector.conflicts.length}</span>
      </div>
      <div className={styles.metricDomainsEventList}>
        {inspector.conflicts.length ? inspector.conflicts.map((conflict) => (
          <div key={`${conflict.code}-${conflict.ruleId ?? conflict.affectedEntityName}`} className={styles.metricDomainsEventRow}>
            <ShieldCheck size={15} />
            <div>
              <strong>{conflict.title || conflict.code}</strong>
              <small>{conflict.message}</small>
            </div>
          </div>
        )) : <p className={styles.metricDomainsEmptyText}>Конфликтов нет.</p>}
      </div>
    </section>
  </div>
);

const InspectorInheritance: React.FC<{ inspector: MetricDomainInspectorDto }> = ({ inspector }) => (
  <div className={styles.metricDomainsInspectorBody}>
    <section className={styles.metricDomainsSection}>
      <div className={styles.metricDomainsSectionHeader}>
        <h3>Сводка наследования</h3>
        <span>{inspector.domain.inheritance?.enabled ? 'Включено' : 'Нет'}</span>
      </div>
      <div className={styles.metricDomainsStatGrid}>
        <div>
          <span>Наследовано</span>
          <strong>{inspector.domain.inheritance?.inheritedCount ?? 0}</strong>
        </div>
        <div>
          <span>Локально</span>
          <strong>{inspector.domain.inheritance?.localCount ?? 0}</strong>
        </div>
        <div>
          <span>Переопределено</span>
          <strong>{inspector.domain.inheritance?.overriddenCount ?? 0}</strong>
        </div>
        <div>
          <span>Доля</span>
          <strong>{formatPercent(inspector.domain.inheritance?.inheritedPercent)}</strong>
        </div>
      </div>
    </section>

    <section className={styles.metricDomainsSection}>
      <div className={styles.metricDomainsSectionHeader}>
        <h3>Переопределения окружений</h3>
        <span>{inspector.environmentOverrides.length}</span>
      </div>
      <div className={styles.metricDomainsEventList}>
        {inspector.environmentOverrides.length ? inspector.environmentOverrides.map((override) => (
          <div key={override.id} className={styles.metricDomainsEventRow}>
            <SlidersHorizontal size={15} />
            <div>
              <strong>{override.environment}</strong>
              <small>
                Вес {formatPercent(override.weightPercent)} · warn {formatNumber(override.warnThreshold)} · fail {formatNumber(override.failThreshold)}
              </small>
            </div>
          </div>
        )) : <p className={styles.metricDomainsEmptyText}>Переопределения окружений не заданы.</p>}
      </div>
    </section>
  </div>
);

const InspectorHistory: React.FC<{ inspector: MetricDomainInspectorDto }> = ({ inspector }) => (
  <div className={styles.metricDomainsInspectorBody}>
    <section className={styles.metricDomainsSection}>
      <div className={styles.metricDomainsSectionHeader}>
        <h3>История изменений</h3>
        <span>{inspector.history.length}</span>
      </div>
      <div className={styles.metricDomainsEventList}>
        {inspector.history.length ? inspector.history.map((event) => (
          <div key={event.id} className={styles.metricDomainsEventRow}>
            <RefreshCw size={15} />
            <div>
              <strong>{event.label || event.action || 'Изменение'}</strong>
              <small>{formatDateTime(event.createdAt)} · {event.actor || 'системный пользователь'}</small>
            </div>
          </div>
        )) : <p className={styles.metricDomainsEmptyText}>История пока пуста.</p>}
      </div>
    </section>
  </div>
);

export const MetricDomainsPage: React.FC = () => {
  const { search: routerSearch, navigate } = useRouter();
  const params = useMemo(() => new URLSearchParams(routerSearch), [routerSearch]);
  const [search, setSearch] = useState(() => selectedParam(params, 'query'));
  const [statusFilter, setStatusFilter] = useState(() => selectedParam(params, 'status'));
  const [typeFilter, setTypeFilter] = useState(() => selectedParam(params, 'type'));
  const [environment, setEnvironment] = useState(() => selectedParam(params, 'environment'));
  const [selectedDomainCode, setSelectedDomainCode] = useState(() => canonicalDomainCode(selectedParam(params, 'domainCode')));
  const [activeTab, setActiveTab] = useState<InspectorTab>(() => (selectedParam(params, 'tab') as InspectorTab) || 'overview');
  const [editor, setEditor] = useState<DomainEditorState | null>(null);
  const [simulation, setSimulation] = useState<ScoringSimulationResponse | null>(null);

  const projectId = selectedParam(params, 'projectId') || undefined;

  const query: MetricDomainOverviewQuery = useMemo(() => ({
    projectId,
    domainCode: selectedDomainCode || undefined,
    query: search || undefined,
    status: statusFilter || undefined,
    type: typeFilter || undefined,
    environment: environment || undefined,
    limit: 100,
  }), [environment, projectId, search, selectedDomainCode, statusFilter, typeFilter]);

  const directoryQuery: MetricDomainOverviewQuery = useMemo(() => ({
    projectId,
    limit: 250,
  }), [projectId]);

  const catalogDomainQuery = useMemo(() => ({
    status: 'active',
    offset: 0,
    limit: 1,
    sort: 'group',
  }), []);

  const overviewQuery = useMetricDomainsOverview(query);
  const allDomainsQuery = useMetricDomainsOverview(directoryQuery);
  const catalogDomainCountsQuery = useMetricCatalogSearch(catalogDomainQuery);
  const createDomain = useCreateMetricDomain();
  const updateDomain = useUpdateMetricDomain();
  const simulationMutation = useRunMetricDomainSimulation();
  const overview = overviewQuery.data;
  const inspector = overview?.inspector ?? null;
  const catalogDomainFacets = catalogDomainCountsQuery.data?.facets.domains ?? [];
  const mergedDomains = useMemo(
    () => buildMetricDomainRows(overview?.domains ?? [], catalogDomainFacets),
    [catalogDomainFacets, overview?.domains]
  );
  const directoryDomains = useMemo(
    () => buildMetricDomainRows(allDomainsQuery.data?.domains ?? overview?.domains ?? [], catalogDomainFacets),
    [allDomainsQuery.data?.domains, catalogDomainFacets, overview?.domains]
  );
  const domainOptions = useMemo<MetricDomainOption[]>(
    () => buildMetricDomainOptions(directoryDomains, catalogDomainFacets, { includeFacetOnly: false }),
    [catalogDomainFacets, directoryDomains]
  );
  const overviewDomainCodes = useMemo(
    () => new Set((overview?.domains ?? []).map((domain) => canonicalDomainCode(domain.domainCode))),
    [overview?.domains]
  );
  const visibleDomains = useMemo(
    () => mergedDomains.filter((domain) => {
      if (overviewDomainCodes.has(canonicalDomainCode(domain.domainCode))) {
        return true;
      }
      const queryText = normalize(search);
      const typeMatches = !typeFilter || normalize(domain.domainType) === normalize(typeFilter);
      const statusMatches = !statusFilter || normalize(domain.status) === normalize(statusFilter);
      const textMatches = !queryText
        || normalize(domain.domainCode).includes(queryText)
        || normalize(displayDomainName(domain.domainCode, domain.domainName)).includes(queryText)
        || normalize(domain.description).includes(queryText);
      return typeMatches && statusMatches && textMatches;
    }),
    [mergedDomains, overviewDomainCodes, search, statusFilter, typeFilter]
  );
  const displayedSummary = useMemo(() => ({
    totalDomains: (search || statusFilter || typeFilter)
      ? visibleDomains.length
      : domainOptions.length || overview?.summary.totalDomains || 0,
    totalActiveMetrics: catalogDomainCountsQuery.data?.pageMeta.total ?? overview?.summary.totalActiveMetrics ?? 0,
    totalConflicts: overview?.summary.totalConflicts ?? 0,
  }), [
    catalogDomainCountsQuery.data?.pageMeta.total,
    domainOptions.length,
    overview?.summary.totalActiveMetrics,
    overview?.summary.totalConflicts,
    overview?.summary.totalDomains,
    search,
    statusFilter,
    typeFilter,
    visibleDomains.length,
  ]);

  useEffect(() => {
    const next = `/agentops/metric-domains${toQueryString({
      projectId,
      domainCode: selectedDomainCode,
      query: search,
      status: statusFilter,
      type: typeFilter,
      environment,
      tab: activeTab === 'overview' ? undefined : activeTab,
    })}`;
    const current = `${window.location.pathname}${window.location.search}`;
    if (current !== next) {
      navigate(next);
    }
  }, [activeTab, environment, navigate, projectId, search, selectedDomainCode, statusFilter, typeFilter]);

  useEffect(() => {
    if (!selectedDomainCode && overview?.selectedDomainCode) {
      setSelectedDomainCode(canonicalDomainCode(overview.selectedDomainCode));
    }
  }, [overview?.selectedDomainCode, selectedDomainCode]);

  useEffect(() => {
    setSimulation(null);
  }, [selectedDomainCode]);

  const openCreateEditor = () => setEditor(defaultEditorState());
  const openEditEditor = () => setEditor(defaultEditorState(inspector?.domain ?? null));

  const saveEditor = async () => {
    if (!editor) {
      return;
    }
    if (!editor.name.trim()) {
      toast.error('Название домена обязательно.');
      return;
    }
    const supportedAgentTypes = editor.supportedAgentTypes
      .split(',')
      .map((value) => value.trim())
      .filter(Boolean);
    const payload: DomainManagementDomainRequest = {
      projectId,
      code: editor.mode === 'create' ? canonicalDomainCode(editor.code) || undefined : undefined,
      name: editor.name.trim(),
      description: editor.description.trim() || null,
      parentCode: canonicalDomainCode(editor.parentCode) || null,
      domainType: editor.domainType,
      sortOrder: editor.sortOrder.trim() ? Number(editor.sortOrder) : null,
      status: editor.status,
      createProfile: editor.mode === 'create' ? editor.createProfile : undefined,
      profileCode: editor.profileCode.trim() || undefined,
      profileName: editor.profileName.trim() || undefined,
      supportedAgentTypes: supportedAgentTypes.length ? supportedAgentTypes : undefined,
      updatedBy: getCurrentActor(),
    };
    try {
      if (editor.mode === 'edit' && editor.domainCode) {
        await updateDomain.mutateAsync({ domainCode: editor.domainCode, payload });
        toast.success('Домен обновлен.');
      } else {
        await createDomain.mutateAsync(payload);
        toast.success('Домен создан.');
      }
      setEditor(null);
    } catch {
      toast.error('Не удалось сохранить домен.');
    }
  };

  const runSimulation = async () => {
    if (!inspector?.scoringModel?.modelVersionId) {
      toast.error('У домена нет версии модели для симуляции.');
      return;
    }
    try {
      const result = await simulationMutation.mutateAsync({
        domainCode: inspector.domain.domainCode,
        payload: {
          projectId,
          collectMissingValues: true,
          includeDecisionSummary: true,
          includeFormulaExplanation: true,
          createdBy: getCurrentActor(),
        },
      });
      setSimulation(result);
      toast.success('Симуляция выполнена.');
    } catch {
      toast.error('Не удалось выполнить симуляцию.');
    }
  };

  const selectedDomain = inspector?.domain
    ?? visibleDomains.find((domain) => canonicalDomainCode(domain.domainCode) === selectedDomainCode);
  const isSaving = createDomain.isPending || updateDomain.isPending;
  const inspectorRefreshing = Boolean(selectedDomainCode && overviewQuery.isFetching && !overviewQuery.isLoading);

  return (
    <AgentOpsGovernanceTemplate
      title="Домены метрик"
      subtitle="Каталог доменов оценки, профилей, групп метрик, порогов и наследования."
      toolbar={(
        <button type="button" className={styles.primaryButton} onClick={openCreateEditor}>
          <Plus size={16} />
          Создать домен
        </button>
      )}
    >
      <div className={styles.metricDomainsShell}>
        <aside className={styles.metricDomainsRail}>
          <div className={styles.metricDomainsSummary}>
            <div><span>Домены</span><strong>{displayedSummary.totalDomains}</strong></div>
            <div><span>Метрики</span><strong>{displayedSummary.totalActiveMetrics}</strong></div>
            <div><span>Конфликты</span><strong>{displayedSummary.totalConflicts}</strong></div>
          </div>
          <div className={styles.metricDomainsDomainList}>
            {visibleDomains.map((domain) => (
              <button
                type="button"
                key={domain.domainCode}
                className={`${styles.metricDomainsDomainButton} ${selectedDomainCode === domain.domainCode ? styles.metricDomainsDomainButtonActive : ''}`}
                onClick={() => setSelectedDomainCode(canonicalDomainCode(domain.domainCode))}
              >
                {domainIcon(domain)}
                <span>
                  <strong>{displayDomainName(domain.domainCode, domain.domainName)}</strong>
                  <small>{domain.activeMetricCount} метрик · {domain.domainTypeLabel || domain.domainType}</small>
                </span>
              </button>
            ))}
          </div>
        </aside>

        <section className={styles.metricDomainsMain}>
          <div className={styles.metricDomainsToolbar}>
            <label className={styles.metricDomainsSearch}>
              <Search size={16} />
              <input
                value={search}
                onChange={(event) => setSearch(event.target.value)}
                placeholder="Поиск доменов и профилей..."
              />
            </label>
            <select className={styles.select} value={typeFilter} onChange={(event) => setTypeFilter(event.target.value)}>
              {DOMAIN_TYPE_OPTIONS.map((option) => <option key={option.value} value={option.value}>{option.label}</option>)}
            </select>
            <select className={styles.select} value={statusFilter} onChange={(event) => setStatusFilter(event.target.value)}>
              {STATUS_OPTIONS.map((option) => <option key={option.value} value={option.value}>{option.label}</option>)}
            </select>
            <button type="button" className={styles.iconButton} onClick={() => overviewQuery.refetch()} title="Обновить">
              <RefreshCw size={16} />
            </button>
          </div>

          <div className={styles.metricDomainsTableWrap}>
            <table className={styles.metricDomainsTable}>
              <thead>
                <tr>
                  <th>Домен</th>
                  <th>Тип</th>
                  <th>Родитель</th>
                  <th>Активные метрики</th>
                  <th>Весовая модель</th>
                  <th>Пороги</th>
                  <th>Политика вердикта</th>
                  <th>Наследование</th>
                  <th>Переопределения</th>
                  <th>Последнее изменение</th>
                  <th>Статус</th>
                </tr>
              </thead>
              <tbody>
                {overviewQuery.isLoading ? (
                  <tr><td colSpan={11}>Загрузка доменов...</td></tr>
                ) : overviewQuery.isError ? (
                  <tr><td colSpan={11}>Не удалось загрузить домены метрик.</td></tr>
                ) : visibleDomains.length ? visibleDomains.map((domain) => (
                  <tr
                    key={domain.domainCode}
                    className={selectedDomainCode === domain.domainCode ? styles.metricDomainsSelectedRow : undefined}
                    onClick={() => setSelectedDomainCode(canonicalDomainCode(domain.domainCode))}
                  >
                    <td>
                      <div className={styles.metricDomainsDomainCell}>
                        {domainIcon(domain)}
                        <span>
                          <strong>{displayDomainName(domain.domainCode, domain.domainName)}</strong>
                          <small>{domain.domainCode}</small>
                        </span>
                      </div>
                    </td>
                    <td>{domain.domainTypeLabel || domain.domainType}</td>
                    <td>{domain.parentDomainCode ? displayDomainName(domain.parentDomainCode, domain.parentDomainName) : '—'}</td>
                    <td><strong>{domain.activeMetricCount}</strong></td>
                    <td>{domain.scoringModelLabel || 'Нет профиля'}</td>
                    <td>
                      <div className={styles.metricDomainsThresholdDots}>
                        <i data-kind="pass" title={`Проход: ${formatNumber(domain.thresholds?.pass)}`} />
                        <i data-kind="warn" title={`Внимание: ${formatNumber(domain.thresholds?.warn)}`} />
                        <i data-kind="fail" title={`Провал: ${formatNumber(domain.thresholds?.fail)}`} />
                      </div>
                    </td>
                    <td>{domain.verdictPolicyLabel || 'Не настроена'}</td>
                    <td>{domain.inheritance?.enabled ? `${formatPercent(domain.inheritance.inheritedPercent)}` : 'Нет'}</td>
                    <td>{domain.overrideCount}</td>
                    <td>{formatDateTime(domain.lastChangedAt)}</td>
                    <td>
                      <span className={`${styles.metricDomainsPill} ${badgeTone(domain.status)}`}>
                        {STATUS_LABELS[normalize(domain.status)] ?? domain.status}
                      </span>
                    </td>
                  </tr>
                )) : (
                  <tr><td colSpan={11}>Домены не найдены.</td></tr>
                )}
              </tbody>
            </table>
          </div>
        </section>

        <aside className={styles.metricDomainsInspector}>
          {inspector && selectedDomain ? (
            <>
              <header className={styles.metricDomainsInspectorHeader}>
                <div className={styles.metricDomainsInspectorTitle}>
                  {domainIcon(selectedDomain)}
                  <div>
                    <h2>{displayDomainName(selectedDomain.domainCode, selectedDomain.domainName)}</h2>
                    <p>{selectedDomain.domainCode}</p>
                  </div>
                </div>
                <div className={styles.metricDomainsInspectorActions}>
                  <span className={`${styles.metricDomainsPill} ${badgeTone(selectedDomain.status)}`}>
                    {STATUS_LABELS[normalize(selectedDomain.status)] ?? selectedDomain.status}
                  </span>
                  <button type="button" className={styles.iconButton} onClick={openEditEditor} title="Редактировать домен">
                    <Pencil size={16} />
                  </button>
                </div>
              </header>

              <nav className={styles.tabs} aria-label="Разделы домена">
                {(Object.keys(TAB_LABELS) as InspectorTab[]).map((tab) => (
                  <button
                    type="button"
                    key={tab}
                    className={`${styles.tabButton} ${activeTab === tab ? styles.tabButtonActive : ''}`}
                    onClick={() => setActiveTab(tab)}
                  >
                    <span className={styles.tabButtonLabel}>{TAB_LABELS[tab]}</span>
                  </button>
                ))}
              </nav>

              {inspectorRefreshing ? (
                <div className={styles.metricDomainsInspectorLoading} aria-live="polite">
                  <span />
                  <span />
                  <span />
                  <strong>Обновление деталей домена...</strong>
                </div>
              ) : null}

              {activeTab === 'overview' ? (
                <InspectorOverview
                  inspector={inspector}
                  simulation={simulation}
                  simulationPending={simulationMutation.isPending}
                  onRunSimulation={runSimulation}
                />
              ) : null}
              {activeTab === 'configuration' ? <InspectorConfiguration inspector={inspector} /> : null}
              {activeTab === 'inheritance' ? <InspectorInheritance inspector={inspector} /> : null}
              {activeTab === 'history' ? <InspectorHistory inspector={inspector} /> : null}
            </>
          ) : (
            <div className={styles.metricDomainsEmptyInspector}>
              <CircleGauge size={24} />
              <strong>Выберите домен</strong>
              <span>Детали появятся в этой панели.</span>
            </div>
          )}
        </aside>
      </div>

      {editor ? (
        <div className={styles.metricDomainsModalBackdrop} role="presentation">
          <div className={styles.metricDomainsModal} role="dialog" aria-modal="true" aria-label="Редактор домена">
            <header>
              <div>
                <h2>{editor.mode === 'edit' ? 'Редактировать домен' : 'Создать домен'}</h2>
                <p>Заполните основные параметры домена метрик.</p>
              </div>
              <button type="button" className={styles.iconButton} onClick={() => setEditor(null)} title="Закрыть">
                <X size={16} />
              </button>
            </header>
            <div className={styles.metricDomainsFormGrid}>
              <label>
                <span>Код</span>
                <input
                  className={styles.input}
                  value={editor.code}
                  onChange={(event) => setEditor({ ...editor, code: event.target.value })}
                  disabled={editor.mode === 'edit'}
                  placeholder="customer-support"
                />
              </label>
              <label>
                <span>Название</span>
                <input
                  className={styles.input}
                  value={editor.name}
                  onChange={(event) => setEditor({ ...editor, name: event.target.value })}
                  placeholder="Поддержка клиентов"
                />
              </label>
              <label>
                <span>Тип домена</span>
                <select
                  className={styles.select}
                  value={editor.domainType}
                  onChange={(event) => setEditor({ ...editor, domainType: event.target.value })}
                >
                  {EDIT_DOMAIN_TYPE_OPTIONS.map((option) => <option key={option.value} value={option.value}>{option.label}</option>)}
                </select>
              </label>
              <label>
                <span>Статус</span>
                <select
                  className={styles.select}
                  value={editor.status}
                  onChange={(event) => setEditor({ ...editor, status: event.target.value })}
                >
                  {STATUS_OPTIONS.filter((option) => option.value).map((option) => (
                    <option key={option.value} value={option.value}>{option.label}</option>
                  ))}
                </select>
              </label>
              <label>
                <span>Родительский домен</span>
                <select
                  className={styles.select}
                  value={editor.parentCode}
                  onChange={(event) => setEditor({ ...editor, parentCode: event.target.value })}
                >
                  <option value="">Без родителя</option>
                  {domainOptions
                    .filter((option) => option.value !== canonicalDomainCode(editor.code))
                    .map((option) => (
                      <option key={option.value} value={option.value}>{option.label}</option>
                    ))}
                </select>
              </label>
              <label>
                <span>Порядок</span>
                <input
                  className={styles.input}
                  type="number"
                  value={editor.sortOrder}
                  onChange={(event) => setEditor({ ...editor, sortOrder: event.target.value })}
                  placeholder="0"
                />
              </label>
              <label className={styles.metricDomainsFormWide}>
                <span>Описание</span>
                <textarea
                  value={editor.description}
                  onChange={(event) => setEditor({ ...editor, description: event.target.value })}
                  rows={3}
                  placeholder="Краткое описание назначения домена"
                />
              </label>
              {editor.mode === 'create' ? (
                <>
                  <label className={styles.metricDomainsCheckLine}>
                    <input
                      type="checkbox"
                      checked={editor.createProfile}
                      onChange={(event) => setEditor({ ...editor, createProfile: event.target.checked })}
                    />
                    Создать базовый профиль оценки
                  </label>
                  {editor.createProfile ? (
                    <>
                      <label>
                        <span>Код профиля</span>
                        <input
                          className={styles.input}
                          value={editor.profileCode}
                          onChange={(event) => setEditor({ ...editor, profileCode: event.target.value })}
                          placeholder="customer-support-default"
                        />
                      </label>
                      <label>
                        <span>Название профиля</span>
                        <input
                          className={styles.input}
                          value={editor.profileName}
                          onChange={(event) => setEditor({ ...editor, profileName: event.target.value })}
                          placeholder="Качество поддержки клиентов"
                        />
                      </label>
                      <label className={styles.metricDomainsFormWide}>
                        <span>Типы агентов через запятую</span>
                        <input
                          className={styles.input}
                          value={editor.supportedAgentTypes}
                          onChange={(event) => setEditor({ ...editor, supportedAgentTypes: event.target.value })}
                          placeholder="chat-agent, ticket-triage-agent"
                        />
                      </label>
                    </>
                  ) : null}
                </>
              ) : null}
            </div>
            <footer>
              <button type="button" className={styles.secondaryButton} onClick={() => setEditor(null)}>Отмена</button>
              <button type="button" className={styles.primaryButton} onClick={saveEditor} disabled={isSaving}>
                {isSaving ? 'Сохранение…' : 'Сохранить'}
              </button>
            </footer>
          </div>
        </div>
      ) : null}
    </AgentOpsGovernanceTemplate>
  );
};
