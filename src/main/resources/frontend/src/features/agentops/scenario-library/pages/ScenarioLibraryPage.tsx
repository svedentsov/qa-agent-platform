import React, { useEffect, useMemo, useState } from 'react';
import toast from 'react-hot-toast';
import {
  Activity,
  AlertTriangle,
  ArrowDown,
  ArrowUp,
  Bell,
  CheckSquare,
  CheckCircle2,
  ChevronLeft,
  ChevronRight,
  ChevronsUpDown,
  Clock,
  Copy,
  ExternalLink,
  Gauge,
  GitCompare,
  LayoutGrid,
  Layers,
  Play,
  RefreshCw,
  Save,
  Search,
  Send,
  Settings,
  ShieldCheck,
  SlidersHorizontal,
  Square,
  Trash2,
  XCircle,
} from 'lucide-react';
import {
  Cell,
  Line,
  LineChart,
  Pie,
  PieChart,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from 'recharts';
import { useRouter } from '../../../../hooks/useRouter';
import {
  useApproveScenarioPackage,
  useDeleteScenarioLibraryView,
  useCopyScenarioPackage,
  useRequestScenarioPackageApproval,
  useRunScenarioPackage,
  useSaveScenarioLibraryView,
  useScenarioLibrary,
  useScenarioPackageBulkAction,
  useUpdateScenarioPackageQualityPolicy,
  useUpdateScenarioPackageStatus,
} from '../hooks/useScenarioLibraryQueries';
import type {
  FilterOptionDto,
  PackageDetailDto,
  PackageRowDto,
  QualityPolicyDto,
  QualityProfileDto,
  ScenarioLibraryQuery,
  ScenarioLibraryResponse,
  SavedViewDto,
} from '../types';
import styles from '../styles/ScenarioLibraryPage.module.css';

type DetailTab = 'overview' | 'scenarios' | 'datasets' | 'baseline' | 'history' | 'metrics';
type SortKey = 'name' | 'scenarioCount' | 'coverage' | 'score' | 'latestRunAt' | 'status';
type SortDirection = 'asc' | 'desc';

interface ScenarioLibraryUrlState {
  projectId: string;
  modelVersionId: string;
  environment: string;
  queryText: string;
  agentLevel: string;
  agentType: string;
  domain: string;
  checkType: string;
  status: string;
  owner: string;
  attentionRequired: boolean;
  selectedPackageId?: string;
  sort: SortKey;
  direction: SortDirection;
  page: number;
}

const DEFAULT_SORT: SortKey = 'latestRunAt';
const DEFAULT_DIRECTION: SortDirection = 'desc';
const PAGE_SIZE = 20;

const SORT_DEFAULT_DIRECTIONS: Record<SortKey, SortDirection> = {
  name: 'asc',
  scenarioCount: 'desc',
  coverage: 'desc',
  score: 'desc',
  latestRunAt: 'desc',
  status: 'asc',
};

const SORT_KEYS = new Set<string>(['name', 'scenarioCount', 'coverage', 'score', 'latestRunAt', 'status']);

const STATUS_LABELS: Record<string, string> = {
  approved: 'Утвержден',
  qa_review: 'Ревью QA',
  review: 'Ревью QA',
  draft: 'Черновик',
  deprecated: 'Устарел',
  running: 'Выполняется',
  completed: 'Завершен',
  failed: 'Ошибка',
  pass: 'Пройден',
  warn: 'Предупреждение',
  fail: 'Провален',
  no_data: 'Нет данных',
  critical: 'Критично',
  healthy: 'Норма',
  not_run: 'Не запускался',
  passed: 'Пройден',
  warning: 'Предупреждение',
  qa_approved: 'QA утверждено',
  qa_review_requested: 'QA-ревью запрошено',
  bulk_request_approval: 'Массовый запрос ревью',
  bulk_draft: 'Массовый перевод в черновик',
  bulk_deprecated: 'Массово помечен устаревшим',
  bulk_approve: 'Массовое утверждение',
  bulk_approved: 'Массовое утверждение',
};

const CHECK_TYPE_LABELS: Record<string, string> = {
  functional: 'Функциональная',
  regulatory: 'Регуляторная',
  rag: 'RAG',
  non_functional: 'Нефункциональная',
};

const normalizePackageRow = (row: PackageRowDto): PackageRowDto => ({
  ...row,
  agentLevels: row.agentLevels ?? [],
  tags: row.tags ?? [],
  stale: row.stale ?? false,
  attentionReasonCount: row.attentionReasonCount ?? 0,
});

const normalizeQualityPolicy = (
  policy: QualityPolicyDto | null | undefined,
  profiles: QualityProfileDto[]
): QualityPolicyDto => {
  if (policy) {
    return policy;
  }
  const profile = profiles[0];
  return {
    profileCode: profile?.code ?? '',
    scoreMin: profile?.scoreMin ?? 0,
    scoreCriticalMin: profile?.scoreCriticalMin ?? 0,
    coverageMin: profile?.coverageMin ?? 0,
    maxFailed30d: profile?.maxFailed30d ?? 0,
    failedWarningMin: profile?.failedWarningMin ?? 0,
    failedCriticalMin: profile?.failedCriticalMin ?? 0,
    requireApproval: profile?.requireApproval ?? false,
    staleAfterDays: 0,
    reviewSlaHours: 0,
  };
};

const normalizePackageDetail = (detail: PackageDetailDto, qualityProfiles: QualityProfileDto[]): PackageDetailDto => ({
  ...detail,
  agentLevels: detail.agentLevels ?? [],
  stale: detail.stale ?? false,
  summary: {
    scenarioCount: detail.summary?.scenarioCount ?? detail.scenarios?.length ?? 0,
    coverage: detail.summary?.coverage,
    averageScore: detail.summary?.averageScore,
    lastScore: detail.summary?.lastScore,
    lastVerdict: detail.summary?.lastVerdict,
    lastRunAt: detail.summary?.lastRunAt,
    runs30d: detail.summary?.runs30d ?? 0,
    passed30d: detail.summary?.passed30d ?? 0,
    failed30d: detail.summary?.failed30d ?? 0,
  },
  trend: detail.trend ?? [],
  scoreDistribution: detail.scoreDistribution ?? { total: 0, buckets: [] },
  scenarios: (detail.scenarios ?? []).map((scenario) => ({
    ...scenario,
    riskTags: scenario.riskTags ?? [],
    runCount30d: scenario.runCount30d ?? 0,
    failedCount30d: scenario.failedCount30d ?? 0,
    flaky: scenario.flaky ?? false,
  })),
  datasets: detail.datasets ?? [],
  baseline: detail.baseline ?? { configured: false },
  qualityGates: detail.qualityGates ?? [],
  qualityPolicy: normalizeQualityPolicy(detail.qualityPolicy, qualityProfiles),
  attentionReasons: detail.attentionReasons ?? [],
  analytics: {
    flakyScenarioCount: 0,
    recommendedScenarioCount: 0,
    baselineOutdated: false,
    stale: detail.stale ?? false,
    staleReason: detail.staleReason,
    qualityGateProposal: 'Текущие пороги качества применяются без предложений',
    ...(detail.analytics ?? {}),
  },
  comparisons: detail.comparisons ?? [],
  versions: detail.versions ?? [],
  approval: {
    status: detail.approval?.status ?? detail.approvalStatus,
    lifecycleStatus: detail.approval?.lifecycleStatus ?? detail.lifecycleStatus,
    reasonCode: detail.approval?.reasonCode,
    requestedBy: detail.approval?.requestedBy,
    requestedAt: detail.approval?.requestedAt,
    approvedBy: detail.approval?.approvedBy,
    approvedAt: detail.approval?.approvedAt,
    slaDueAt: detail.approval?.slaDueAt,
    overdue: detail.approval?.overdue ?? false,
    events: detail.approval?.events ?? [],
  },
  recentFailures: detail.recentFailures ?? [],
  recommendations: detail.recommendations ?? [],
  quickActions: detail.quickActions ?? {
    canRun: true,
    canCopy: true,
    canRequestApproval: detail.approvalStatus !== 'approved',
    canApprove: detail.approvalStatus !== 'approved',
    canCompareBaseline: false,
  },
  tabs: detail.tabs ?? [],
});

const normalizeLibraryResponse = (response?: ScenarioLibraryResponse): ScenarioLibraryResponse | undefined => {
  if (!response) {
    return undefined;
  }
  const qualityProfiles = response.qualityProfiles ?? [];
  return {
    ...response,
    savedViews: response.savedViews ?? [],
    qualityProfiles,
    packages: (response.packages ?? []).map(normalizePackageRow),
    selectedPackage: response.selectedPackage ? normalizePackageDetail(response.selectedPackage, qualityProfiles) : null,
  };
};

const number = (value?: number | null, digits = 0) =>
  value === null || value === undefined || Number.isNaN(value) ? '-' : value.toFixed(digits);

const percent = (value?: number | null, digits = 0) =>
  value === null || value === undefined || Number.isNaN(value) ? '-' : `${value.toFixed(digits)}%`;

const label = (value?: string | null) => {
  if (!value) {
    return '-';
  }
  const normalized = value.toLowerCase().replaceAll('-', '_');
  return STATUS_LABELS[normalized] ?? CHECK_TYPE_LABELS[normalized] ?? value;
};

const dateTime = (value?: string | null) => {
  if (!value) {
    return '-';
  }
  return new Intl.DateTimeFormat('ru-RU', {
    day: '2-digit',
    month: '2-digit',
    year: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
  }).format(new Date(value));
};

const shortDate = (value?: string | null) => {
  if (!value) {
    return '';
  }
  return new Intl.DateTimeFormat('ru-RU', { day: '2-digit', month: '2-digit' }).format(new Date(value));
};

const scoreClass = (score?: number | null) => {
  if (score === null || score === undefined) {
    return styles.scoreMuted;
  }
  if (score >= 80) {
    return styles.scoreGood;
  }
  if (score >= 65) {
    return styles.scoreWarn;
  }
  return styles.scoreBad;
};

const statusTone = (status?: string | null) => {
  const normalized = status?.toLowerCase().replaceAll('-', '_');
  if (!normalized) {
    return styles.toneMuted;
  }
  if (['approved', 'completed', 'pass', 'passed', 'healthy'].includes(normalized)) {
    return styles.toneGood;
  }
  if (['qa_review', 'review', 'warn', 'warning', 'running'].includes(normalized)) {
    return styles.toneWarn;
  }
  if (['failed', 'fail', 'critical'].includes(normalized)) {
    return styles.toneBad;
  }
  return styles.toneNeutral;
};

const optionLabel = (option: FilterOptionDto) => `${option.label} (${option.count})`;

const emptyToUndefined = (value: string) => (value.trim() ? value.trim() : undefined);

const filterString = (filters: Record<string, unknown>, key: string) => {
  const value = filters[key];
  return typeof value === 'string' ? value : '';
};

const filterBoolean = (filters: Record<string, unknown>, key: string) => filters[key] === true || filters[key] === 'true';

const filterNumber = (filters: Record<string, unknown>, key: string, fallback: number) => {
  const value = Number(filters[key]);
  return Number.isFinite(value) && value > 0 ? Math.floor(value) : fallback;
};

const paramValue = (params: URLSearchParams, key: string) => params.get(key) ?? '';

const parsePage = (value: string | null) => {
  const page = Number(value);
  return Number.isFinite(page) && page > 0 ? Math.floor(page) : 1;
};

const parseSort = (value: string | null): SortKey =>
  value && SORT_KEYS.has(value) ? (value as SortKey) : DEFAULT_SORT;

const parseDirection = (value: string | null): SortDirection =>
  value === 'asc' ? 'asc' : DEFAULT_DIRECTION;

const parseScenarioLibrarySearch = (search: string): ScenarioLibraryUrlState => {
  const params = new URLSearchParams(search.startsWith('?') ? search.slice(1) : search);
  return {
    projectId: paramValue(params, 'projectId'),
    modelVersionId: paramValue(params, 'modelVersionId'),
    environment: paramValue(params, 'environment'),
    queryText: paramValue(params, 'query'),
    agentLevel: paramValue(params, 'agentLevel'),
    agentType: paramValue(params, 'agentType'),
    domain: paramValue(params, 'domain'),
    checkType: paramValue(params, 'checkType'),
    status: paramValue(params, 'status'),
    owner: paramValue(params, 'owner'),
    attentionRequired: params.get('attentionRequired') === 'true',
    selectedPackageId: params.get('selectedPackageId') ?? undefined,
    sort: parseSort(params.get('sort')),
    direction: parseDirection(params.get('direction')),
    page: parsePage(params.get('page')),
  };
};

const appendParam = (params: URLSearchParams, key: string, value?: string) => {
  if (value?.trim()) {
    params.set(key, value.trim());
  }
};

const buildScenarioLibrarySearch = (state: ScenarioLibraryUrlState) => {
  const params = new URLSearchParams();
  appendParam(params, 'projectId', state.projectId);
  appendParam(params, 'modelVersionId', state.modelVersionId);
  appendParam(params, 'environment', state.environment);
  appendParam(params, 'query', state.queryText);
  appendParam(params, 'agentLevel', state.agentLevel);
  appendParam(params, 'agentType', state.agentType);
  appendParam(params, 'domain', state.domain);
  appendParam(params, 'checkType', state.checkType);
  appendParam(params, 'status', state.status);
  appendParam(params, 'owner', state.owner);
  appendParam(params, 'selectedPackageId', state.selectedPackageId);
  if (state.attentionRequired) {
    params.set('attentionRequired', 'true');
  }
  if (state.sort !== DEFAULT_SORT) {
    params.set('sort', state.sort);
  }
  if (state.direction !== DEFAULT_DIRECTION || state.sort !== DEFAULT_SORT) {
    params.set('direction', state.direction);
  }
  if (state.page > 1) {
    params.set('page', String(state.page));
  }
  return params.toString();
};

const useDebouncedValue = <T,>(value: T, delayMs: number) => {
  const [debouncedValue, setDebouncedValue] = useState(value);

  useEffect(() => {
    const timeoutId = window.setTimeout(() => setDebouncedValue(value), delayMs);
    return () => window.clearTimeout(timeoutId);
  }, [delayMs, value]);

  return debouncedValue;
};

const KpiTile = ({
  label,
  value,
  delta,
  tone = 'neutral',
}: {
  label: string;
  value: string;
  delta?: React.ReactNode;
  tone?: 'neutral' | 'good' | 'warn' | 'bad';
}) => (
  <section className={styles.kpiTile}>
    <span>{label}</span>
    <strong className={styles[`kpi${tone}`]}>{value}</strong>
    {delta && <small>{delta}</small>}
  </section>
);

const formatSigned = (value?: number | null, suffix = '') => {
  if (value === null || value === undefined || Number.isNaN(value)) {
    return null;
  }
  const prefix = value > 0 ? '+' : '';
  return `${prefix}${number(value, 1)}${suffix}`;
};

const KpiDelta = ({
  value,
  suffix,
  positiveIsGood = true,
}: {
  value?: number | null;
  suffix?: string;
  positiveIsGood?: boolean;
}) => {
  const formatted = formatSigned(value, suffix);
  if (!formatted) {
    return null;
  }
  const isGood = value === 0 || (positiveIsGood ? (value ?? 0) > 0 : (value ?? 0) < 0);
  return <span className={isGood ? styles.deltaGood : styles.deltaBad}>{formatted}</span>;
};

const StatusBadge = ({ value }: { value?: string | null }) => (
  <span className={`${styles.statusBadge} ${statusTone(value)}`}>{label(value)}</span>
);

const HealthBadge = ({ value, attention }: { value?: string | null; attention?: boolean }) => (
  <span className={`${styles.healthBadge} ${statusTone(value)}`}>
    {attention && <AlertTriangle size={12} />}
    {label(value)}
  </span>
);

const ScoreBar = ({ value }: { value?: number | null }) => {
  const width = Math.max(0, Math.min(value ?? 0, 100));
  return (
    <span className={styles.scoreBar} aria-hidden="true">
      <span style={{ width: `${width}%` }} />
    </span>
  );
};

const SortableHeader = ({
  label: title,
  sortKey,
  activeSort,
  direction,
  onSort,
}: {
  label: string;
  sortKey: SortKey;
  activeSort: SortKey;
  direction: SortDirection;
  onSort: (sortKey: SortKey) => void;
}) => {
  const active = activeSort === sortKey;
  const Icon = active ? (direction === 'asc' ? ArrowUp : ArrowDown) : ChevronsUpDown;

  return (
    <button
      type="button"
      className={`${styles.sortButton} ${active ? styles.sortButtonActive : ''}`}
      onClick={() => onSort(sortKey)}
      aria-label={`Сортировать по: ${title}`}
    >
      <span>{title}</span>
      <Icon size={13} />
    </button>
  );
};

export const ScenarioLibraryPage: React.FC = () => {
  const { navigate, pathname, search } = useRouter();
  const initialUrlState = useMemo(() => parseScenarioLibrarySearch(search), []);
  const [projectId, setProjectId] = useState(initialUrlState.projectId);
  const [modelVersionId, setModelVersionId] = useState(initialUrlState.modelVersionId);
  const [environment, setEnvironment] = useState(initialUrlState.environment);
  const [queryText, setQueryText] = useState(initialUrlState.queryText);
  const [agentLevel, setAgentLevel] = useState(initialUrlState.agentLevel);
  const [agentType, setAgentType] = useState(initialUrlState.agentType);
  const [domain, setDomain] = useState(initialUrlState.domain);
  const [checkType, setCheckType] = useState(initialUrlState.checkType);
  const [status, setStatus] = useState(initialUrlState.status);
  const [owner, setOwner] = useState(initialUrlState.owner);
  const [attentionRequired, setAttentionRequired] = useState(initialUrlState.attentionRequired);
  const [selectedPackageId, setSelectedPackageId] = useState<string | undefined>(initialUrlState.selectedPackageId);
  const [persistSelectedPackageId, setPersistSelectedPackageId] = useState(Boolean(initialUrlState.selectedPackageId));
  const [sort, setSort] = useState<SortKey>(initialUrlState.sort);
  const [direction, setDirection] = useState<SortDirection>(initialUrlState.direction);
  const [page, setPage] = useState(initialUrlState.page);
  const [activeTab, setActiveTab] = useState<DetailTab>('overview');
  const [runAgentName, setRunAgentName] = useState('');
  const [runModelName, setRunModelName] = useState('llama3.1');
  const [runEnvironment, setRunEnvironment] = useState(initialUrlState.environment || 'prod');
  const [runAgentLevel, setRunAgentLevel] = useState('L3');
  const [selectedPackageIds, setSelectedPackageIds] = useState<Set<string>>(new Set());
  const debouncedQueryText = useDebouncedValue(queryText, 250);

  const libraryQuery = useMemo<ScenarioLibraryQuery>(
    () => ({
      projectId: emptyToUndefined(projectId),
      modelVersionId: emptyToUndefined(modelVersionId),
      environment: emptyToUndefined(environment),
      query: emptyToUndefined(debouncedQueryText),
      agentLevel: emptyToUndefined(agentLevel),
      agentType: emptyToUndefined(agentType),
      domain: emptyToUndefined(domain),
      checkType: emptyToUndefined(checkType),
      status: emptyToUndefined(status),
      owner: emptyToUndefined(owner),
      attentionRequired: attentionRequired || undefined,
      selectedPackageId,
      sort,
      direction,
      page,
      pageSize: PAGE_SIZE,
    }),
    [
      agentLevel,
      agentType,
      attentionRequired,
      checkType,
      debouncedQueryText,
      direction,
      domain,
      environment,
      modelVersionId,
      owner,
      page,
      projectId,
      selectedPackageId,
      sort,
      status,
    ]
  );

  const libraryQueryResult = useScenarioLibrary(libraryQuery);
  const data = useMemo(() => normalizeLibraryResponse(libraryQueryResult.data), [libraryQueryResult.data]);
  const selectedPackage = data?.selectedPackage ?? null;

  const runMutation = useRunScenarioPackage();
  const copyMutation = useCopyScenarioPackage();
  const updateStatusMutation = useUpdateScenarioPackageStatus();
  const requestApprovalMutation = useRequestScenarioPackageApproval();
  const approveMutation = useApproveScenarioPackage();
  const updateQualityPolicyMutation = useUpdateScenarioPackageQualityPolicy();
  const saveViewMutation = useSaveScenarioLibraryView();
  const deleteViewMutation = useDeleteScenarioLibraryView();
  const bulkActionMutation = useScenarioPackageBulkAction();

  useEffect(() => {
    const next = parseScenarioLibrarySearch(search);
    setProjectId(next.projectId);
    setModelVersionId(next.modelVersionId);
    setEnvironment(next.environment);
    setQueryText(next.queryText);
    setAgentLevel(next.agentLevel);
    setAgentType(next.agentType);
    setDomain(next.domain);
    setCheckType(next.checkType);
    setStatus(next.status);
    setOwner(next.owner);
    setAttentionRequired(next.attentionRequired);
    setSelectedPackageId(next.selectedPackageId);
    setPersistSelectedPackageId(Boolean(next.selectedPackageId));
    setSort(next.sort);
    setDirection(next.direction);
    setPage(next.page);
  }, [search]);

  useEffect(() => {
    const nextSearch = buildScenarioLibrarySearch({
      projectId,
      modelVersionId,
      environment,
      queryText,
      agentLevel,
      agentType,
      domain,
      checkType,
      status,
      owner,
      attentionRequired,
      selectedPackageId: persistSelectedPackageId ? selectedPackageId : undefined,
      sort,
      direction,
      page,
    });
    const currentSearch = search.startsWith('?') ? search.slice(1) : search;
    if (nextSearch !== currentSearch) {
      navigate(nextSearch ? `${pathname}?${nextSearch}` : pathname);
    }
  }, [
    agentLevel,
    agentType,
    attentionRequired,
    checkType,
    direction,
    domain,
    environment,
    modelVersionId,
    navigate,
    owner,
    page,
    persistSelectedPackageId,
    pathname,
    projectId,
    queryText,
    search,
    selectedPackageId,
    sort,
    status,
  ]);

  useEffect(() => {
    const nextId = data?.selectedPackage?.id ?? data?.packages?.[0]?.id;
    if (nextId && selectedPackageId !== nextId) {
      setSelectedPackageId(nextId);
    }
  }, [data?.packages, data?.selectedPackage?.id, selectedPackageId]);

  useEffect(() => {
    if (selectedPackage?.agentType && !runAgentName) {
      setRunAgentName(selectedPackage.agentType);
    }
    if (selectedPackage?.summary?.lastRunAt && data?.header.environment) {
      setRunEnvironment(data.header.environment);
    }
  }, [data?.header.environment, runAgentName, selectedPackage]);

  const onFilterChange = (setter: (value: string) => void) => (event: React.ChangeEvent<HTMLInputElement | HTMLSelectElement>) => {
    setter(event.target.value);
    setPage(1);
  };

  const currentFilters = useMemo<Record<string, unknown>>(
    () => ({
      projectId: emptyToUndefined(projectId),
      modelVersionId: emptyToUndefined(modelVersionId),
      environment: emptyToUndefined(environment),
      query: emptyToUndefined(queryText),
      agentLevel: emptyToUndefined(agentLevel),
      agentType: emptyToUndefined(agentType),
      domain: emptyToUndefined(domain),
      checkType: emptyToUndefined(checkType),
      status: emptyToUndefined(status),
      owner: emptyToUndefined(owner),
      attentionRequired: attentionRequired || undefined,
      sort,
      direction,
      page,
    }),
    [
      agentLevel,
      agentType,
      attentionRequired,
      checkType,
      direction,
      domain,
      environment,
      modelVersionId,
      owner,
      page,
      projectId,
      queryText,
      sort,
      status,
    ]
  );

  const applySavedView = (view: SavedViewDto) => {
    const filters = view.filters ?? {};
    setProjectId(filterString(filters, 'projectId'));
    setModelVersionId(filterString(filters, 'modelVersionId'));
    setEnvironment(filterString(filters, 'environment'));
    setQueryText(filterString(filters, 'query'));
    setAgentLevel(filterString(filters, 'agentLevel'));
    setAgentType(filterString(filters, 'agentType'));
    setDomain(filterString(filters, 'domain'));
    setCheckType(filterString(filters, 'checkType'));
    setStatus(filterString(filters, 'status'));
    setOwner(filterString(filters, 'owner'));
    setAttentionRequired(filterBoolean(filters, 'attentionRequired'));
    setSort(parseSort(filterString(filters, 'sort')));
    setDirection(parseDirection(filterString(filters, 'direction')));
    setPage(filterNumber(filters, 'page', 1));
    setPersistSelectedPackageId(false);
    setSelectedPackageIds(new Set());
  };

  const handleSaveView = () => {
    const name = window.prompt('Название представления', 'Мое представление');
    if (!name?.trim()) {
      return;
    }
    saveViewMutation.mutate(
      { name: name.trim(), filters: currentFilters },
      { onSuccess: () => toast.success('Представление сохранено'), onError: () => toast.error('Не удалось сохранить представление') }
    );
  };

  const handleDeleteView = (viewId: string) => {
    deleteViewMutation.mutate(viewId, {
      onSuccess: () => toast.success('Представление удалено'),
      onError: () => toast.error('Не удалось удалить представление'),
    });
  };

  const togglePackageSelection = (packageId: string) => {
    setSelectedPackageIds((current) => {
      const next = new Set(current);
      if (next.has(packageId)) {
        next.delete(packageId);
      } else {
        next.add(packageId);
      }
      return next;
    });
  };

  const toggleVisiblePackages = () => {
    setSelectedPackageIds((current) => {
      const visibleIds = packages.map((item) => item.id);
      const allSelected = visibleIds.length > 0 && visibleIds.every((id) => current.has(id));
      const next = new Set(current);
      visibleIds.forEach((id) => {
        if (allSelected) {
          next.delete(id);
        } else {
          next.add(id);
        }
      });
      return next;
    });
  };

  const handleBulkAction = (action: string) => {
    const packageIds = Array.from(selectedPackageIds);
    if (packageIds.length === 0) {
      toast.error('Выберите пакеты');
      return;
    }
    const owner = action === 'change_owner' ? window.prompt('Новый владелец') : undefined;
    if (action === 'change_owner' && !owner?.trim()) {
      return;
    }
    bulkActionMutation.mutate(
      {
        packageIds,
        action,
        owner: owner?.trim(),
        reasonCode: `bulk_${action}`,
        comment: `Массовое действие: ${action}`,
      },
      {
        onSuccess: (response) => {
          toast.success(`Обновлено пакетов: ${response.updated}`);
          setSelectedPackageIds(new Set());
        },
        onError: () => toast.error('Не удалось выполнить массовое действие'),
      }
    );
  };

  const handleSort = (nextSort: SortKey) => {
    const nextDirection = sort === nextSort
      ? direction === 'asc' ? 'desc' : 'asc'
      : SORT_DEFAULT_DIRECTIONS[nextSort];
    setSort(nextSort);
    setDirection(nextDirection);
    setPage(1);
  };

  const handleRunPackage = () => {
    if (!selectedPackage) {
      return;
    }
    if (!runAgentName.trim() || !runModelName.trim()) {
      toast.error('Укажите агента и модель для запуска');
      return;
    }
    runMutation.mutate(
      {
        packageId: selectedPackage.id,
        payload: {
          agentName: runAgentName.trim(),
          modelName: runModelName.trim(),
          environment: runEnvironment.trim() || 'prod',
          agentLevel: runAgentLevel.trim() || undefined,
          language: 'ru-RU',
          parallelism: 2,
          runMode: 'scenario-library',
        },
      },
      {
        onSuccess: (response) => {
          toast.success('Прогон запущен');
          if (response.runId) {
            navigate(`/agentops/runs/${response.runId}/monitoring`);
          }
        },
        onError: () => toast.error('Не удалось запустить прогон'),
      }
    );
  };

  const handleCopyPackage = () => {
    if (!selectedPackage) {
      return;
    }
    const name = window.prompt('Название копии', `${selectedPackage.name} копия`);
    if (name === null) {
      return;
    }
    const code = window.prompt('Код копии', `${selectedPackage.code}-copy`);
    if (code === null) {
      return;
    }
    copyMutation.mutate(
      { packageId: selectedPackage.id, payload: { name, code, owner: selectedPackage.owner } },
      {
        onSuccess: (detail) => {
          toast.success('Копия создана');
          setSelectedPackageId(detail.id);
          setPersistSelectedPackageId(true);
        },
        onError: () => toast.error('Не удалось создать копию'),
      }
    );
  };

  const handleRequestApproval = () => {
    if (!selectedPackage) {
      return;
    }
    const comment = window.prompt('Комментарий для ревью QA', 'Готово к повторному утверждению');
    if (comment === null) {
      return;
    }
    requestApprovalMutation.mutate(
      { packageId: selectedPackage.id, payload: { reasonCode: 'qa_review_requested', comment } },
      { onSuccess: () => toast.success('Запрос отправлен'), onError: () => toast.error('Не удалось отправить запрос') }
    );
  };

  const handleApprove = () => {
    if (!selectedPackage) {
      return;
    }
    approveMutation.mutate(
      { packageId: selectedPackage.id, payload: { reasonCode: 'qa_approved', comment: 'Утверждено из библиотеки сценариев' } },
      { onSuccess: () => toast.success('Пакет утвержден'), onError: () => toast.error('Не удалось утвердить пакет') }
    );
  };

  const handleArchive = () => {
    if (!selectedPackage) {
      return;
    }
    updateStatusMutation.mutate(
      {
        packageId: selectedPackage.id,
        payload: {
          lifecycleStatus: selectedPackage.lifecycleStatus === 'deprecated' ? 'approved' : 'deprecated',
          comment: 'Статус жизненного цикла обновлен из библиотеки сценариев',
          reasonCode: selectedPackage.lifecycleStatus === 'deprecated' ? 'returned_to_work' : 'deprecated',
        },
      },
      { onSuccess: () => toast.success('Статус обновлен'), onError: () => toast.error('Не удалось обновить статус') }
    );
  };

  const packages = data?.packages ?? [];
  const pageInfo = data?.page;
  const allVisibleSelected = packages.length > 0 && packages.every((item) => selectedPackageIds.has(item.id));
  const kpiTiles: Array<{
    label: string;
    value: string;
    delta?: React.ReactNode;
    tone?: 'neutral' | 'good' | 'warn' | 'bad';
  }> = [
    {
      label: 'Всего пакетов',
      value: String(data?.kpis.totalPackages ?? 0),
      delta: <KpiDelta value={data?.kpis.totalPackagesDeltaPercent} suffix="%" />,
      tone: 'neutral',
    },
    {
      label: 'Всего сценариев',
      value: String(data?.kpis.totalScenarios ?? 0),
      delta: <KpiDelta value={data?.kpis.totalScenariosDeltaPercent} suffix="%" />,
      tone: 'neutral',
    },
    {
      label: 'Покрытие',
      value: percent(data?.kpis.averageCoverage),
      delta: <KpiDelta value={data?.kpis.averageCoverageDelta} suffix=" п.п." />,
      tone: 'good',
    },
    {
      label: 'Средняя оценка',
      value: number(data?.kpis.averageScore, 1),
      delta: <KpiDelta value={data?.kpis.averageScoreDelta} />,
      tone: 'good',
    },
    {
      label: 'Прогонов за 30 дней',
      value: String(data?.kpis.runs30d ?? 0),
      delta: <KpiDelta value={data?.kpis.runs30dDeltaPercent} suffix="%" />,
      tone: 'neutral',
    },
    {
      label: 'Падений за 30 дней',
      value: String(data?.kpis.failed30d ?? 0),
      delta: <KpiDelta value={data?.kpis.failed30dDeltaPercent} suffix="%" positiveIsGood={false} />,
      tone: (data?.kpis.failed30d ?? 0) > 0 ? 'bad' : 'good',
    },
  ];

  return (
    <div className={styles.page}>
      <header className={styles.header}>
        <div>
          <div className={styles.breadcrumb}>Тестирование ИИ-агентов / Библиотека сценариев</div>
          <h1>{data?.header.title ?? 'Пакеты сценариев'}</h1>
          <p>{data?.header.subtitle ?? 'Каталог пакетов проверок ИИ-агентов с уровнями L2-L6'}</p>
        </div>
        <div className={styles.headerActions}>
          <button type="button" className={styles.secondaryButton} onClick={() => libraryQueryResult.refetch()}>
            <RefreshCw size={16} />
            Обновить
          </button>
          <button type="button" className={styles.secondaryButton} onClick={handleSaveView} disabled={saveViewMutation.isPending}>
            <Save size={16} />
            Сохранить вид
          </button>
          <button
            type="button"
            className={styles.primaryButton}
            disabled
            title="Будет доступно после формы создания пакета"
          >
            <LayoutGrid size={16} />
            Создать пакет
          </button>
        </div>
      </header>

      <section className={styles.filters}>
        <label className={styles.searchBox}>
          <Search size={16} />
          <input value={queryText} onChange={onFilterChange(setQueryText)} placeholder="Поиск по пакетам, сценариям, доменам..." />
        </label>
        <FilterSelect value={agentLevel} onChange={onFilterChange(setAgentLevel)} options={data?.levelOptions ?? []} placeholder="Уровень агента" />
        <FilterSelect value={agentType} onChange={onFilterChange(setAgentType)} options={data?.agentTypeOptions ?? []} placeholder="Тип агента" />
        <FilterSelect value={domain} onChange={onFilterChange(setDomain)} options={data?.domainOptions ?? []} placeholder="Домен" />
        <FilterSelect value={checkType} onChange={onFilterChange(setCheckType)} options={data?.checkTypeOptions ?? []} placeholder="Тип проверки" />
        <FilterSelect value={status} onChange={onFilterChange(setStatus)} options={data?.statusOptions ?? []} placeholder="Статус" />
        <FilterSelect value={owner} onChange={onFilterChange(setOwner)} options={data?.ownerOptions ?? []} placeholder="Владелец" />
        <button
          type="button"
          className={`${styles.attentionFilter} ${attentionRequired ? styles.attentionFilterActive : ''}`}
          onClick={() => {
            setAttentionRequired((value) => !value);
            setPage(1);
          }}
        >
          <AlertTriangle size={15} />
          Требуют внимания
        </button>
      </section>

      {(data?.savedViews?.length ?? 0) > 0 && (
        <section className={styles.savedViews}>
          <span>Представления</span>
          {data?.savedViews.map((view) => (
            <button key={view.id} type="button" onClick={() => applySavedView(view)}>
              <Layers size={14} />
              {view.name}
              <Trash2
                size={13}
                onClick={(event) => {
                  event.stopPropagation();
                  handleDeleteView(view.id);
                }}
              />
            </button>
          ))}
        </section>
      )}

      <section className={styles.kpiStrip}>
        {kpiTiles.map((tile) => (
          <KpiTile
            key={tile.label}
            label={tile.label}
            value={tile.value}
            delta={tile.delta}
            tone={tile.tone}
          />
        ))}
      </section>

      <main className={styles.workspace}>
        <section className={styles.tablePanel}>
          <div className={styles.panelToolbar}>
            <div>
              <strong>Всего: {pageInfo?.totalItems ?? packages.length} пакетов</strong>
              <span>{libraryQueryResult.isFetching ? 'Обновление...' : 'Актуальные агрегаты за 30 дней'}</span>
            </div>
            <button type="button" className={styles.iconButton} title="Настроить столбцы">
              <SlidersHorizontal size={16} />
            </button>
          </div>

          {selectedPackageIds.size > 0 && (
            <div className={styles.bulkBar}>
              <strong>Выбрано: {selectedPackageIds.size}</strong>
              <button type="button" onClick={() => handleBulkAction('request_approval')} disabled={bulkActionMutation.isPending}>Запросить утверждение</button>
              <button type="button" onClick={() => handleBulkAction('draft')} disabled={bulkActionMutation.isPending}>В черновик</button>
              <button type="button" onClick={() => handleBulkAction('deprecated')} disabled={bulkActionMutation.isPending}>Устаревшие</button>
              <button type="button" onClick={() => handleBulkAction('change_owner')} disabled={bulkActionMutation.isPending}>Сменить владельца</button>
            </div>
          )}

          {libraryQueryResult.isLoading && <div className={styles.emptyState}>Загрузка каталога...</div>}
          {libraryQueryResult.isError && <div className={styles.emptyState}>Не удалось загрузить библиотеку сценариев</div>}
          {!libraryQueryResult.isLoading && !libraryQueryResult.isError && packages.length === 0 && (
            <div className={styles.emptyState}>Пакеты по текущим фильтрам не найдены</div>
          )}

          {packages.length > 0 && (
            <div className={styles.tableViewport}>
              <table className={styles.packageTable}>
                <thead>
                  <tr>
                    <th>
                      <button type="button" className={styles.rowSelectButton} onClick={toggleVisiblePackages} aria-label="Выбрать пакеты на странице">
                        {allVisibleSelected ? <CheckSquare size={15} /> : <Square size={15} />}
                      </button>
                    </th>
                    <th><SortableHeader label="Пакет" sortKey="name" activeSort={sort} direction={direction} onSort={handleSort} /></th>
                    <th>Тип проверки</th>
                    <th>Агенты</th>
                    <th>L2-L6</th>
                    <th><SortableHeader label="Сценариев" sortKey="scenarioCount" activeSort={sort} direction={direction} onSort={handleSort} /></th>
                    <th><SortableHeader label="Покрытие" sortKey="coverage" activeSort={sort} direction={direction} onSort={handleSort} /></th>
                    <th><SortableHeader label="Оценка" sortKey="score" activeSort={sort} direction={direction} onSort={handleSort} /></th>
                    <th><SortableHeader label="Последний прогон" sortKey="latestRunAt" activeSort={sort} direction={direction} onSort={handleSort} /></th>
                    <th><SortableHeader label="Статус" sortKey="status" activeSort={sort} direction={direction} onSort={handleSort} /></th>
                    <th>Версия</th>
                    <th>Владелец</th>
                    <th>Прогон</th>
                    <th>Здоровье</th>
                  </tr>
                </thead>
                <tbody>
                  {packages.map((item) => (
                    <tr
                      key={item.id}
                      className={item.id === selectedPackage?.id ? styles.selectedRow : undefined}
                      onClick={() => {
                        setSelectedPackageId(item.id);
                        setPersistSelectedPackageId(true);
                        setActiveTab('overview');
                      }}
                    >
                      <td>
                        <button
                          type="button"
                          className={styles.rowSelectButton}
                          onClick={(event) => {
                            event.stopPropagation();
                            togglePackageSelection(item.id);
                          }}
                          aria-label={`Выбрать ${item.name}`}
                        >
                          {selectedPackageIds.has(item.id) ? <CheckSquare size={15} /> : <Square size={15} />}
                        </button>
                      </td>
                      <td>
                        <div className={styles.packageCell}>
                          <span className={styles.packageIcon} style={{ borderColor: item.color ?? undefined }}>
                            {item.code.slice(0, 2).toUpperCase()}
                          </span>
                          <div>
                            <strong>{item.name}</strong>
                            <small>{item.description}</small>
                          </div>
                        </div>
                      </td>
                      <td><StatusBadge value={item.checkType} /></td>
                      <td>{item.agentType ?? '-'}</td>
                      <td>
                        <div className={styles.levelStack}>
                          {item.agentLevels.map((level) => <span key={level}>{level}</span>)}
                        </div>
                      </td>
                      <td>{item.scenarioCount}</td>
                      <td>
                        <div className={styles.metricCell}>
                          <span>{percent(item.coverage)}</span>
                          <ScoreBar value={item.coverage} />
                        </div>
                      </td>
                      <td>
                        <strong className={`${styles.scoreValue} ${scoreClass(item.averageScore ?? item.lastScore)}`}>
                          {number(item.averageScore ?? item.lastScore, 1)}
                        </strong>
                      </td>
                      <td>
                        <div className={styles.runCell}>
                          <span>{dateTime(item.lastRunAt)}</span>
                          <small>{label(item.lastRunStatus)}</small>
                        </div>
                      </td>
                      <td><StatusBadge value={item.approvalStatus || item.lifecycleStatus} /></td>
                      <td>{item.version}</td>
                      <td>{item.owner}</td>
                      <td><StatusBadge value={item.runStatus ?? item.lastRunStatus} /></td>
                      <td>
                        <HealthBadge value={item.healthStatus} attention={item.attentionRequired} />
                        {item.stale && <small className={styles.staleHint}>{item.staleReason}</small>}
                        {(item.attentionReasonCount ?? 0) > 0 && <small className={styles.staleHint}>{item.attentionReasonCount} причин</small>}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}

          <footer className={styles.pagination}>
            <span>Страница {pageInfo?.page ?? page} из {pageInfo?.totalPages ?? 1}</span>
            <div>
              <button type="button" className={styles.iconButton} disabled={page <= 1} onClick={() => setPage((value) => Math.max(1, value - 1))}>
                <ChevronLeft size={16} />
              </button>
              <button
                type="button"
                className={styles.iconButton}
                disabled={page >= (pageInfo?.totalPages ?? 1)}
                onClick={() => setPage((value) => value + 1)}
              >
                <ChevronRight size={16} />
              </button>
            </div>
          </footer>
        </section>

        <DetailPanel
          detail={selectedPackage}
          activeTab={activeTab}
          setActiveTab={setActiveTab}
          runAgentName={runAgentName}
          setRunAgentName={setRunAgentName}
          runModelName={runModelName}
          setRunModelName={setRunModelName}
          runEnvironment={runEnvironment}
          setRunEnvironment={setRunEnvironment}
          runAgentLevel={runAgentLevel}
          setRunAgentLevel={setRunAgentLevel}
          onRun={handleRunPackage}
          onCopy={handleCopyPackage}
          onRequestApproval={handleRequestApproval}
          onApprove={handleApprove}
          onArchive={handleArchive}
          onUpdateQualityPolicy={(payload) => {
            if (!selectedPackage) {
              return;
            }
            updateQualityPolicyMutation.mutate(
              { packageId: selectedPackage.id, payload },
              { onSuccess: () => toast.success('Пороги качества обновлены'), onError: () => toast.error('Не удалось обновить пороги') }
            );
          }}
          onNavigate={navigate}
          qualityProfiles={data?.qualityProfiles ?? []}
          busy={
            runMutation.isPending ||
            copyMutation.isPending ||
            requestApprovalMutation.isPending ||
            approveMutation.isPending ||
            updateStatusMutation.isPending ||
            updateQualityPolicyMutation.isPending
          }
        />
      </main>
    </div>
  );
};

const FilterSelect = ({
  value,
  onChange,
  options,
  placeholder,
}: {
  value: string;
  onChange: (event: React.ChangeEvent<HTMLSelectElement>) => void;
  options: FilterOptionDto[];
  placeholder: string;
}) => (
  <label className={styles.filterSelect}>
    <select value={value} onChange={onChange}>
      <option value="">{placeholder}</option>
      {options.map((option) => (
        <option key={option.value} value={option.value}>
          {optionLabel(option)}
        </option>
      ))}
    </select>
  </label>
);

const DetailPanel = ({
  detail,
  activeTab,
  setActiveTab,
  runAgentName,
  setRunAgentName,
  runModelName,
  setRunModelName,
  runEnvironment,
  setRunEnvironment,
  runAgentLevel,
  setRunAgentLevel,
  onRun,
  onCopy,
  onRequestApproval,
  onApprove,
  onArchive,
  onUpdateQualityPolicy,
  onNavigate,
  qualityProfiles,
  busy,
}: {
  detail: PackageDetailDto | null;
  activeTab: DetailTab;
  setActiveTab: (tab: DetailTab) => void;
  runAgentName: string;
  setRunAgentName: (value: string) => void;
  runModelName: string;
  setRunModelName: (value: string) => void;
  runEnvironment: string;
  setRunEnvironment: (value: string) => void;
  runAgentLevel: string;
  setRunAgentLevel: (value: string) => void;
  onRun: () => void;
  onCopy: () => void;
  onRequestApproval: () => void;
  onApprove: () => void;
  onArchive: () => void;
  onUpdateQualityPolicy: (payload: Partial<QualityPolicyDto> & { profileCode?: string; comment?: string }) => void;
  onNavigate: (path: string) => void;
  qualityProfiles: QualityProfileDto[];
  busy: boolean;
}) => {
  if (!detail) {
    return <aside className={styles.detailPanel}><div className={styles.emptyState}>Выберите пакет сценариев</div></aside>;
  }

  const chartData = detail.trend.map((point) => ({
    date: shortDate(point.date),
    score: point.averageScore ?? 0,
    passRate: point.passRate ?? 0,
  }));
  const scoreDistributionData = detail.scoreDistribution.buckets.map((bucket) => ({
    name: bucket.label,
    value: bucket.count,
    ...bucket,
  }));

  return (
    <aside className={styles.detailPanel}>
      <div className={styles.detailHeader}>
        <div>
          <h2>{detail.name}</h2>
          <span>{detail.version} · {detail.owner}</span>
        </div>
        <div className={styles.detailBadges}>
          <StatusBadge value={detail.approvalStatus} />
          <StatusBadge value={detail.lifecycleStatus} />
          <StatusBadge value={detail.runStatus} />
          <HealthBadge value={detail.healthStatus} attention={detail.attentionRequired} />
        </div>
      </div>

      <nav className={styles.tabs}>
        {detail.tabs.map((tab) => (
          <button
            key={tab.code}
            type="button"
            className={activeTab === tab.code ? styles.activeTab : undefined}
            onClick={() => setActiveTab(tab.code as DetailTab)}
          >
            {tab.label}
            {tab.count > 0 && <span>{tab.count}</span>}
          </button>
        ))}
      </nav>

      <div className={styles.detailScroll}>
        {activeTab === 'overview' && (
          <>
            <section className={styles.summaryGrid}>
              <MetricBox label="Сценариев" value={String(detail.summary.scenarioCount)} />
              <MetricBox label="Покрытие" value={percent(detail.summary.coverage)} />
              <MetricBox label="Средняя оценка" value={number(detail.summary.averageScore, 1)} />
              <MetricBox label="Падений" value={String(detail.summary.failed30d)} />
            </section>

            {(detail.attentionReasons.length > 0 || detail.analytics.stale) && (
              <section className={styles.reasonBand}>
                <div className={styles.sectionTitle}>
                  <strong>Почему требует внимания</strong>
                  <span>{detail.attentionReasons.length} причин</span>
                </div>
                {detail.attentionReasons.map((reason) => (
                  <article key={reason.code}>
                    <AlertTriangle size={15} />
                    <div>
                      <strong>{reason.label}</strong>
                      <span>{reason.actual} / {reason.threshold}</span>
                      {reason.recommendation && <small>{reason.recommendation}</small>}
                    </div>
                  </article>
                ))}
              </section>
            )}

            <section className={styles.chartBand}>
              <div className={styles.sectionTitle}>
                <strong>Динамика за 30 дней</strong>
                <span>{detail.summary.runs30d} прогонов</span>
              </div>
              <div className={styles.lineChart}>
                <ResponsiveContainer width="100%" height="100%" minWidth={1} minHeight={1}>
                  <LineChart data={chartData} margin={{ top: 8, right: 10, left: -18, bottom: 0 }}>
                    <XAxis dataKey="date" tickLine={false} axisLine={false} tick={{ fontSize: 11 }} />
                    <YAxis tickLine={false} axisLine={false} tick={{ fontSize: 11 }} domain={[0, 100]} />
                    <Tooltip />
                    <Line type="monotone" dataKey="score" stroke="#2563eb" strokeWidth={2} dot={false} />
                    <Line type="monotone" dataKey="passRate" stroke="#16a34a" strokeWidth={2} dot={false} />
                  </LineChart>
                </ResponsiveContainer>
              </div>
            </section>

            <section className={styles.splitBand}>
              <div>
                <div className={styles.sectionTitle}>
                  <strong>Распределение оценок</strong>
                  <span>{detail.scoreDistribution.total}</span>
                </div>
                <div className={styles.donutWrap}>
                  <ResponsiveContainer width="100%" height={158} minWidth={1} minHeight={1}>
                    <PieChart>
                      <Pie data={scoreDistributionData} dataKey="value" nameKey="name" innerRadius={42} outerRadius={66} paddingAngle={2}>
                        {detail.scoreDistribution.buckets.map((bucket) => <Cell key={bucket.code} fill={bucket.color} />)}
                      </Pie>
                      <Tooltip />
                    </PieChart>
                  </ResponsiveContainer>
                </div>
                <div className={styles.bucketList}>
                  {detail.scoreDistribution.buckets.map((bucket) => (
                    <span key={bucket.code}><i style={{ background: bucket.color }} />{bucket.label}: {percent(bucket.percent)}</span>
                  ))}
                </div>
              </div>
              <div>
                <div className={styles.sectionTitle}>
                  <strong>Пороги качества</strong>
                  <span>{detail.qualityGates.filter((gate) => gate.status === 'passed').length}/{detail.qualityGates.length}</span>
                </div>
                <div className={styles.gateList}>
                  {detail.qualityGates.map((gate) => (
                    <div key={gate.code} className={styles.gateRow}>
                      {gate.status === 'passed' ? <CheckCircle2 size={16} /> : gate.status === 'failed' ? <XCircle size={16} /> : <Activity size={16} />}
                      <span>{gate.label}</span>
                      <strong>{label(gate.actual)}</strong>
                    </div>
                  ))}
                </div>
              </div>
            </section>

            <section className={styles.analyticsBand}>
              <MetricBox label="Нестабильных сценариев" value={String(detail.analytics.flakyScenarioCount)} />
              <MetricBox label="Рекомендовано добавить" value={String(detail.analytics.recommendedScenarioCount)} />
              <MetricBox label="Эталон" value={detail.analytics.baselineOutdated ? 'Устарел' : 'Актуален'} />
              <MetricBox label="Данные" value={detail.analytics.stale ? 'Устарели' : 'Свежие'} />
              <div className={styles.proposalBox}>
                <GitCompare size={16} />
                <span>{detail.analytics.qualityGateProposal}</span>
              </div>
            </section>

            <GovernanceSignalPanel detail={detail} />

            <QualityPolicyPanel
              detail={detail}
              profiles={qualityProfiles}
              busy={busy}
              onSubmit={onUpdateQualityPolicy}
            />

            <section className={styles.runBox}>
              <div className={styles.sectionTitle}>
                <strong>Запуск пакета</strong>
                <span>{detail.code}</span>
              </div>
              <div className={styles.runForm}>
                <input value={runAgentName} onChange={(event) => setRunAgentName(event.target.value)} placeholder="Агент" />
                <input value={runModelName} onChange={(event) => setRunModelName(event.target.value)} placeholder="Модель" />
                <input value={runEnvironment} onChange={(event) => setRunEnvironment(event.target.value)} placeholder="Среда" />
                <input value={runAgentLevel} onChange={(event) => setRunAgentLevel(event.target.value)} placeholder="Уровень" />
              </div>
              <button type="button" className={styles.primaryButton} disabled={busy} onClick={onRun}>
                <Play size={16} />
                Запустить прогон сейчас
              </button>
            </section>

            <section className={styles.actionGrid}>
              <ActionButton icon={<Copy size={16} />} label="Создать копию пакета" onClick={onCopy} disabled={busy || !detail.quickActions.canCopy} />
              <ActionButton icon={<Send size={16} />} label="Запросить новое утверждение" onClick={onRequestApproval} disabled={busy} />
              <ActionButton
                icon={<ShieldCheck size={16} />}
                label="Согласование публикации"
                onClick={() => onNavigate(`/ai-agent-testing/scenario-library/${encodeURIComponent(detail.id)}/release-approval`)}
                disabled={busy}
              />
              <ActionButton icon={<ShieldCheck size={16} />} label="Утвердить пакет" onClick={onApprove} disabled={busy || !detail.quickActions.canApprove} />
              <ActionButton icon={<Settings size={16} />} label={detail.lifecycleStatus === 'deprecated' ? 'Вернуть в работу' : 'Пометить устаревшим'} onClick={onArchive} disabled={busy} />
              {detail.quickActions.monitoringUrl && <ActionButton icon={<Activity size={16} />} label="Открыть мониторинг" onClick={() => onNavigate(detail.quickActions.monitoringUrl as string)} />}
              {detail.quickActions.inspectorUrl && <ActionButton icon={<Gauge size={16} />} label="Открыть инспектор" onClick={() => onNavigate(detail.quickActions.inspectorUrl as string)} />}
              {detail.quickActions.failureDiagnosticsUrl && <ActionButton icon={<Bell size={16} />} label="Диагностика падений" onClick={() => onNavigate(detail.quickActions.failureDiagnosticsUrl as string)} />}
              {detail.quickActions.baselineUrl && <ActionButton icon={<ExternalLink size={16} />} label="Сравнить с эталоном" onClick={() => onNavigate(detail.quickActions.baselineUrl as string)} />}
            </section>
          </>
        )}

        {activeTab === 'scenarios' && <ScenarioList detail={detail} />}
        {activeTab === 'datasets' && <DatasetList detail={detail} />}
        {activeTab === 'baseline' && <BaselinePanel detail={detail} />}
        {activeTab === 'history' && <HistoryPanel detail={detail} />}
        {activeTab === 'metrics' && <MetricsPanel detail={detail} />}
      </div>
    </aside>
  );
};

const MetricBox = ({ label: title, value }: { label: string; value: string }) => (
  <div className={styles.metricBox}>
    <span>{title}</span>
    <strong>{value}</strong>
  </div>
);

const GovernanceSignalPanel = ({ detail }: { detail: PackageDetailDto }) => {
  const signals = [
    {
      code: 'fresh-runs',
      label: 'Свежесть прогонов',
      value: detail.analytics.stale ? detail.analytics.staleReason || 'Устарели' : 'Свежие',
      tone: detail.analytics.stale ? 'warning' : 'success',
      hint: 'Контролирует отсутствие свежих прогонов и срок давности данных',
    },
    {
      code: 'baseline',
      label: 'Эталон',
      value: detail.analytics.baselineOutdated ? 'Устарел' : detail.baseline.configured ? 'Актуален' : 'Не задан',
      tone: detail.analytics.baselineOutdated || !detail.baseline.configured ? 'warning' : 'success',
      hint: 'Показывает, можно ли корректно сравнивать новые прогоны с эталоном',
    },
    {
      code: 'flaky',
      label: 'Нестабильность',
      value: detail.analytics.flakyScenarioCount > 0 ? `${detail.analytics.flakyScenarioCount} нестабильных` : 'Не выявлена',
      tone: detail.analytics.flakyScenarioCount > 0 ? 'warning' : 'success',
      hint: 'Считает сценарии с частичными падениями за последние 30 дней',
    },
    {
      code: 'coverage',
      label: 'Покрытие',
      value: percent(detail.summary.coverage),
      tone: detail.summary.coverage < detail.qualityPolicy.coverageMin ? 'warning' : 'success',
      hint: `Минимальный порог: ${percent(detail.qualityPolicy.coverageMin)}`,
    },
    {
      code: 'reapproval',
      label: 'Переутверждение',
      value: detail.approval.status === 'approved' && !detail.approval.overdue ? 'Не требуется' : 'Нужно ревью',
      tone: detail.approval.status === 'approved' && !detail.approval.overdue ? 'success' : 'warning',
      hint: detail.approval.overdue ? 'SLA ревью просрочен' : 'Учитывает статус approval и SLA',
    },
  ];

  return (
    <section className={styles.governancePanel}>
      <div className={styles.sectionTitle}>
        <strong>Governance-сигналы</strong>
        <span>{signals.filter((signal) => signal.tone === 'warning').length} требуют внимания</span>
      </div>
      <div className={styles.governanceGrid}>
        {signals.map((signal) => (
          <article key={signal.code} className={`${styles.governanceSignal} ${signal.tone === 'warning' ? styles.governanceWarning : styles.governanceSuccess}`}>
            <strong>{signal.label}</strong>
            <span>{signal.value}</span>
            <small>{signal.hint}</small>
          </article>
        ))}
      </div>
    </section>
  );
};

const ActionButton = ({
  icon,
  label: title,
  onClick,
  disabled,
}: {
  icon: React.ReactNode;
  label: string;
  onClick: () => void;
  disabled?: boolean;
}) => (
  <button type="button" className={styles.actionButton} onClick={onClick} disabled={disabled}>
    {icon}
    <span>{title}</span>
  </button>
);

const QualityPolicyPanel = ({
  detail,
  profiles,
  busy,
  onSubmit,
}: {
  detail: PackageDetailDto;
  profiles: QualityProfileDto[];
  busy: boolean;
  onSubmit: (payload: Partial<QualityPolicyDto> & { profileCode?: string; comment?: string }) => void;
}) => {
  const [draft, setDraft] = useState<QualityPolicyDto>(detail.qualityPolicy);

  useEffect(() => {
    setDraft(detail.qualityPolicy);
  }, [detail.id, detail.qualityPolicy]);

  const patch = (patchValue: Partial<QualityPolicyDto>) => setDraft((current) => ({ ...current, ...patchValue }));
  const numberChange = (key: keyof QualityPolicyDto) => (event: React.ChangeEvent<HTMLInputElement>) => {
    const value = Number(event.target.value);
    if (Number.isFinite(value)) {
      patch({ [key]: value } as Partial<QualityPolicyDto>);
    }
  };

  return (
    <section className={styles.qualityEditor}>
      <div className={styles.sectionTitle}>
        <strong>Профиль качества</strong>
        <span>{detail.qualityPolicy.profileCode}</span>
      </div>
      <div className={styles.qualityGrid}>
        <label>
          <span>Профиль</span>
          <select value={draft.profileCode} onChange={(event) => patch({ profileCode: event.target.value })}>
            {profiles.map((profile) => (
              <option key={profile.code} value={profile.code}>{profile.label}</option>
            ))}
          </select>
        </label>
        <label>
          <span>Мин. оценка</span>
          <input type="number" value={draft.scoreMin} onChange={numberChange('scoreMin')} />
        </label>
        <label>
          <span>Мин. покрытие</span>
          <input type="number" value={draft.coverageMin} onChange={numberChange('coverageMin')} />
        </label>
        <label>
          <span>Макс. падений</span>
          <input type="number" value={draft.maxFailed30d} onChange={numberChange('maxFailed30d')} />
        </label>
        <label>
          <span>Дней свежести</span>
          <input type="number" value={draft.staleAfterDays} onChange={numberChange('staleAfterDays')} />
        </label>
        <label>
          <span>SLA, часов</span>
          <input type="number" value={draft.reviewSlaHours} onChange={numberChange('reviewSlaHours')} />
        </label>
        <label className={styles.checkboxLine}>
          <input type="checkbox" checked={draft.requireApproval} onChange={(event) => patch({ requireApproval: event.target.checked })} />
          <span>Требовать утверждение</span>
        </label>
      </div>
      <button
        type="button"
        className={styles.secondaryButton}
        disabled={busy}
        onClick={() => onSubmit({ ...draft, comment: 'Пороги качества обновлены из UI' })}
      >
        <ShieldCheck size={16} />
        Сохранить пороги
      </button>
    </section>
  );
};

const ScenarioList = ({ detail }: { detail: PackageDetailDto }) => (
  <section className={styles.listSection}>
    {detail.scenarios.map((scenario) => (
      <article key={scenario.id} className={styles.scenarioItem}>
        <div>
          <strong>{scenario.name}</strong>
          <span>{scenario.description}</span>
          <small>
            {scenario.riskTags.join(' · ') || scenario.locale}
            {scenario.flaky && ' · нестабильный'}
            {scenario.runCount30d > 0 && ` · ${scenario.failedCount30d}/${scenario.runCount30d} падений`}
          </small>
        </div>
        <div className={styles.scenarioScore}>
          <strong className={scoreClass(scenario.lastScore)}>{number(scenario.lastScore, 1)}</strong>
          <StatusBadge value={scenario.lastVerdict ?? scenario.lastStatus} />
          <div className={styles.inlineActions}>
            {scenario.inspectorUrl && <a href={scenario.inspectorUrl}>Инспектор</a>}
            {scenario.failureDiagnosticsUrl && <a href={scenario.failureDiagnosticsUrl}>Диагностика</a>}
          </div>
        </div>
      </article>
    ))}
  </section>
);

const DatasetList = ({ detail }: { detail: PackageDetailDto }) => (
  <section className={styles.listSection}>
    {detail.datasets.map((dataset) => (
      <article key={`${dataset.code}-${dataset.role}`} className={styles.datasetItem}>
        <div>
          <strong>{dataset.name ?? dataset.code}</strong>
          <span>{dataset.code} · {dataset.kind} · {dataset.source ?? 'metadata'}</span>
          {dataset.updatedAt && <small>{dateTime(dataset.updatedAt)}</small>}
        </div>
        <StatusBadge value={dataset.status} />
        <span>{dataset.records ?? 0}</span>
      </article>
    ))}
  </section>
);

const BaselinePanel = ({ detail }: { detail: PackageDetailDto }) => (
  <section className={styles.baselinePanel}>
    <div className={styles.baselineHero}>
      <span>{detail.baseline.configured ? 'Эталон настроен' : 'Последний прогон'}</span>
      <strong className={scoreClass(detail.baseline.score)}>{number(detail.baseline.score, 1)}</strong>
      <StatusBadge value={detail.baseline.verdict} />
    </div>
    <dl>
      <dt>Версия</dt>
      <dd>{detail.baseline.version ?? '-'}</dd>
      <dt>ID прогона</dt>
      <dd>{detail.baseline.runId ?? '-'}</dd>
      <dt>ID карты оценки</dt>
      <dd>{detail.baseline.scorecardId ?? '-'}</dd>
      <dt>Дата</dt>
      <dd>{dateTime(detail.baseline.createdAt)}</dd>
    </dl>
  </section>
);

const MetricsPanel = ({ detail }: { detail: PackageDetailDto }) => (
  <section className={styles.metricsPanel}>
    <MetricBox label="Прогонов за 30 дней" value={String(detail.summary.runs30d)} />
    <MetricBox label="Пройдено" value={String(detail.summary.passed30d)} />
    <MetricBox label="Падений" value={String(detail.summary.failed30d)} />
    <MetricBox label="Последняя оценка" value={number(detail.summary.lastScore, 1)} />
    <MetricBox label="Статус прогона" value={label(detail.runStatus)} />
    <MetricBox label="Здоровье пакета" value={label(detail.healthStatus)} />
    <MetricBox label="Нестабильных" value={String(detail.analytics.flakyScenarioCount)} />
    <MetricBox label="Нужно добавить" value={String(detail.analytics.recommendedScenarioCount)} />
  </section>
);

const HistoryPanel = ({ detail }: { detail: PackageDetailDto }) => (
  <section className={styles.timeline}>
    <div className={styles.approvalSummary}>
      <Clock size={16} />
      <span>
        SLA ревью: {dateTime(detail.approval.slaDueAt)}
        {detail.approval.overdue && ' · просрочено'}
        {detail.approval.reasonCode && ` · ${label(detail.approval.reasonCode)}`}
      </span>
    </div>
    {detail.approval.events.length === 0 && <div className={styles.emptyState}>История утверждений пока пуста</div>}
    {detail.approval.events.map((event) => (
      <article key={event.id}>
        <i />
        <div>
          <strong>{label(event.fromStatus)} → {label(event.toStatus)}</strong>
          <span>{event.actor ?? 'система'} · {dateTime(event.createdAt)} · {event.reasonCode ? label(event.reasonCode) : 'без reason code'}</span>
          {event.comment && <p>{event.comment}</p>}
        </div>
      </article>
    ))}
    {detail.versions.length > 0 && (
      <div className={styles.failureBlock}>
        <strong>Версии пакета</strong>
        {detail.versions.map((version) => (
          <span key={version.id}>{version.version}: {version.summary} · {dateTime(version.createdAt)}</span>
        ))}
      </div>
    )}
    {detail.comparisons.length > 0 && (
      <div className={styles.failureBlock}>
        <strong>Похожие пакеты домена</strong>
        {detail.comparisons.map((item) => (
          <span key={item.packageId}>{item.packageName}: score {number(item.averageScore, 1)}, coverage {percent(item.coverage)}, {label(item.healthStatus)}</span>
        ))}
      </div>
    )}
    {detail.recentFailures.length > 0 && (
      <div className={styles.failureBlock}>
        <strong>Последние сбои</strong>
        {detail.recentFailures.map((failure) => (
          <span key={failure.runScenarioId}>{failure.scenarioName}: {failure.message}</span>
        ))}
      </div>
    )}
  </section>
);
