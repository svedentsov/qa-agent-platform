import { cspClassName } from '../../../../security/cspDynamicStyles';
import React, { useEffect, useMemo, useState } from 'react';
import toast from 'react-hot-toast';
import {
  Button,
  Checkbox,
  Field,
  Input,
  Menu,
  MenuItem,
  MenuList,
  MenuPopover,
  MenuTrigger,
  Select,
  Textarea,
} from '../components/GovernanceControls';
import {
  Activity,
  AlertTriangle,
  BellRing,
  CheckCircle2,
  Clock,
  Filter,
  GitBranch,
  Info,
  MessageSquare,
  PlusCircle,
  RefreshCw,
  Save,
  ShieldAlert,
  ShieldCheck,
  TrendingUp,
  UserCheck,
  UserPlus,
  X,
} from 'lucide-react';
import {
  Bar,
  BarChart,
  CartesianGrid,
  Cell,
  Pie,
  PieChart,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from 'recharts';
import { AgentOpsGovernanceTemplate } from '../templates/AgentOpsGovernanceTemplate';
import { SectionPanel } from '../components/molecules/SectionPanel';
import { StatusPill } from '../components/atoms/StatusPill';
import {
  useAcknowledgeAlert,
  useAssignAlert,
  useCommentAlert,
  useCreateEvaluationAlertIncident,
  useEvaluationAlertsDashboard,
  useResolveAlert,
  useSnoozeAlert,
} from '../hooks/useAgentOpsGovernanceQueries';
import {
  AlertsEscalationsAlertActionPayload,
  EvaluationAlertsActiveAlertDto,
  EvaluationAlertsDashboardQuery,
  EvaluationAlertsFacetDto,
  EvaluationAlertsKpiDto,
} from '../types';
import { getCurrentActor } from '../utils/currentActor';
import styles from '../styles/AgentOpsGovernance.module.css';
import { GovernanceDialog } from '../components/GovernanceSurfaces';
import { GovernanceDetailsDrawer } from '../components/GovernanceSurfaces';
import { GovernanceDataGrid, type GovernanceDataGridColumn } from '../components/GovernanceSurfaces';

const PERIODS = [
  { value: '15m', label: 'Последние 15 минут' },
  { value: '1h', label: 'Последний час' },
  { value: '24h', label: 'Последние 24 часа' },
  { value: '7d', label: 'Последние 7 дней' },
];
const DOMAIN_CHART_COLORS = [
  'hsl(var(--primary))',
  'hsl(var(--success))',
  'hsl(var(--warning))',
  'hsl(var(--chart-5))',
  'hsl(var(--chart-6))',
];

const SAVED_VIEWS_STORAGE_KEY = 'agentops:evaluation-alerts:saved-views';
const DEFAULT_DASHBOARD_QUERY: EvaluationAlertsDashboardQuery = {
  period: '15m',
  limit: 25,
};
const QUERY_STRING_FIELDS: Array<keyof EvaluationAlertsDashboardQuery> = [
  'projectId',
  'modelVersionId',
  'period',
  'severity',
  'domain',
  'agentName',
  'environment',
  'scenarioPackageCode',
  'escalationStage',
  'status',
  'responsible',
];
const QUERY_NUMBER_FIELDS: Array<keyof EvaluationAlertsDashboardQuery> = ['offset', 'limit'];

const kpiIcons: Record<string, React.ReactNode> = {
  info: <Info size={20} />,
  warning: <AlertTriangle size={20} />,
  critical: <ShieldAlert size={20} />,
  hardGate: <ShieldCheck size={20} />,
  unconfirmed: <UserCheck size={20} />,
  escalating: <TrendingUp size={20} />,
};

const formatDateTime = (value?: string | null): string => {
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

const formatAge = (seconds?: number | null): string => {
  const safeSeconds = Math.max(0, seconds ?? 0);
  if (safeSeconds < 60) {
    return `${safeSeconds} сек`;
  }
  const minutes = Math.floor(safeSeconds / 60);
  if (minutes < 60) {
    return `${minutes} мин`;
  }
  const hours = Math.floor(minutes / 60);
  if (hours < 24) {
    return `${hours} ч ${minutes % 60} мин`;
  }
  return `${Math.floor(hours / 24)} д ${hours % 24} ч`;
};

const formatDurationOrDash = (seconds?: number | null): string => (
  seconds === null || seconds === undefined ? '-' : formatAge(seconds)
);

const formatNumber = (value?: number | null): string => {
  if (value === null || value === undefined) {
    return '-';
  }
  return new Intl.NumberFormat('ru-RU', { maximumFractionDigits: 3 }).format(value);
};

const formatPercentValue = (value?: number | null): string => (
  value === null || value === undefined ? '-' : `${new Intl.NumberFormat('ru-RU', { maximumFractionDigits: 1 }).format(value)}%`
);

const readLabel = (value?: string | null, fallback = '-'): string => {
  const text = value?.trim();
  return text ? text : fallback;
};

const KNOWN_LABELS: Record<string, string> = {
  acknowledged: 'Подтверждено',
  active: 'Активно',
  critical: 'Критичные',
  hardgate: 'Жесткий гейт',
  hard_gate: 'Жесткий гейт',
  info: 'Информационные',
  open: 'Открыто',
  prod: 'Продакшен',
  resolved: 'Закрыто',
  staging: 'Стенд',
  warning: 'Предупреждения',
};

const knownLabel = (value?: string | null): string => {
  const text = readLabel(value);
  return KNOWN_LABELS[text.toLowerCase()] ?? text;
};

const CONTEXT_KEY_LABELS: Record<string, string> = {
  environment: 'Среда',
  scenarioPackageCode: 'Пак сценариев',
  domainCode: 'Домен',
};

const CONTEXT_SOURCE_LABELS: Record<string, string> = {
  agent_execution_history: 'История выполнения агента',
  scorecard_context: 'Контекст scorecard',
  derived_context: 'Производный контекст',
  missing: 'Не найдено',
};

const optionLabel = (facet: EvaluationAlertsFacetDto): string => `${knownLabel(facet.label)} (${facet.count})`;

const detailsRecord = (details: Record<string, unknown> | undefined, key: string): Record<string, unknown> => {
  const value = details?.[key];
  return value && typeof value === 'object' && !Array.isArray(value) ? value as Record<string, unknown> : {};
};

const detailsList = (details: Record<string, unknown> | undefined, key: string): string[] => {
  const value = details?.[key];
  return Array.isArray(value) ? value.map(String) : [];
};

const missingContextKeys = (alert: EvaluationAlertsActiveAlertDto): string[] => detailsList(alert.details, 'missingContextKeys');

const contextSources = (alert: EvaluationAlertsActiveAlertDto): Record<string, unknown> => detailsRecord(alert.details, 'contextSources');

const isContextKeyMissing = (alert: EvaluationAlertsActiveAlertDto, key: string): boolean => (
  missingContextKeys(alert).includes(key)
);

const contextSourceLabel = (source?: unknown): string => {
  const text = typeof source === 'string' ? source : '';
  return CONTEXT_SOURCE_LABELS[text] ?? readLabel(text);
};

const contextDisplayValue = (
  alert: EvaluationAlertsActiveAlertDto,
  key: string,
  value?: string | null,
  fallback = 'Не указано'
): string => {
  if (isContextKeyMissing(alert, key)) {
    return fallback;
  }
  const text = readLabel(value, '');
  if (!text || text.toLowerCase() === 'unknown') {
    return fallback;
  }
  return key === 'environment' ? knownLabel(text) : text;
};

type AlertActionType = 'assign' | 'snooze' | 'comment' | 'resolve' | 'incident';
type AlertActionState = { type: AlertActionType; alert: EvaluationAlertsActiveAlertDto } | null;
type SavedAlertView = { id: string; name: string; query: EvaluationAlertsDashboardQuery };

export const EvaluationAlertsDashboardPage: React.FC = () => {
  const [query, setQuery] = useState<EvaluationAlertsDashboardQuery>(() => readDashboardQueryFromLocation());
  const [linkedAlertId] = useState(readLinkedAlertIdFromLocation);
  const dashboardQuery = useEvaluationAlertsDashboard(query);
  const acknowledgeAlert = useAcknowledgeAlert();
  const resolveAlert = useResolveAlert();
  const assignAlert = useAssignAlert();
  const snoozeAlert = useSnoozeAlert();
  const commentAlert = useCommentAlert();
  const createIncident = useCreateEvaluationAlertIncident();
  const data = dashboardQuery.data;
  const [alertAction, setAlertAction] = useState<AlertActionState>(null);
  const [selectedAlert, setSelectedAlert] = useState<EvaluationAlertsActiveAlertDto | null>(null);
  const [selectedAlertIds, setSelectedAlertIds] = useState<string[]>([]);
  const [viewName, setViewName] = useState('');
  const [savedViews, setSavedViews] = useState<SavedAlertView[]>(() => loadSavedAlertViews());

  const actor = useMemo(() => getCurrentActor(), []);
  useEffect(() => {
    syncDashboardQueryToLocation(query);
  }, [query]);
  const actionPending = acknowledgeAlert.isPending
    || resolveAlert.isPending
    || assignAlert.isPending
    || snoozeAlert.isPending
    || commentAlert.isPending
    || createIncident.isPending;
  const activeAlerts = data?.activeAlerts ?? [];
  useEffect(() => {
    if (!linkedAlertId || selectedAlert?.id === linkedAlertId) {
      return;
    }
    const linkedAlert = activeAlerts.find((alert) => alert.id === linkedAlertId);
    if (linkedAlert) {
      setSelectedAlert(linkedAlert);
    }
  }, [activeAlerts, linkedAlertId, selectedAlert?.id]);
  const operatorCounters = useMemo(() => buildOperatorCounters(activeAlerts), [activeAlerts]);
  const safeBulkAlerts = useMemo(() => activeAlerts.filter(isSafeBulkAlert), [activeAlerts]);
  const trendData = data?.trend ?? [];
  const domainDistribution = data?.domainDistribution ?? [];
  const domainDistributionData = domainDistribution.map((domain) => ({
    name: domain.domainName,
    value: domain.count,
    ...domain,
  }));
  const hasTrendData = trendData.some((bucket) => bucket.total > 0);
  const hasDomainDistribution = domainDistribution.some((domain) => domain.count > 0);
  const trendSummary = trendData.reduce(
    (summary, bucket) => ({
      total: summary.total + bucket.total,
      critical: summary.critical + bucket.critical,
      warning: summary.warning + bucket.warning,
      info: summary.info + bucket.info,
      hardGate: summary.hardGate + bucket.hardGate,
    }),
    { total: 0, critical: 0, warning: 0, info: 0, hardGate: 0 },
  );
  const domainSummary = domainDistribution.length
    ? domainDistribution.map((domain) => `${domain.domainName}: ${domain.percent}%`).join('; ')
    : 'нет данных';
  const selectedBulkAlerts = useMemo(
    () => safeBulkAlerts.filter((alert) => selectedAlertIds.includes(alert.id)),
    [safeBulkAlerts, selectedAlertIds]
  );
  const allSafeSelected = safeBulkAlerts.length > 0 && selectedBulkAlerts.length === safeBulkAlerts.length;

  const updateQuery = (field: keyof EvaluationAlertsDashboardQuery, value: string) => {
    setQuery((current) => ({
      ...current,
      [field]: value || undefined,
      offset: 0,
    }));
  };

  const clearFilters = () => {
    setQuery({
      ...DEFAULT_DASHBOARD_QUERY,
      projectId: query.projectId,
      modelVersionId: query.modelVersionId,
      period: query.period ?? DEFAULT_DASHBOARD_QUERY.period,
      offset: 0,
    });
  };

  const saveCurrentView = () => {
    const name = viewName.trim() || `View ${savedViews.length + 1}`;
    const nextView: SavedAlertView = {
      id: `${Date.now()}`,
      name,
      query: { ...query, offset: 0 },
    };
    const nextViews = [nextView, ...savedViews.filter((view) => view.name !== name)].slice(0, 8);
    setSavedViews(nextViews);
    persistSavedAlertViews(nextViews);
    setViewName('');
    toast.success('Представление сохранено');
  };

  const applySavedView = (viewId: string) => {
    const view = savedViews.find((item) => item.id === viewId);
    if (!view) {
      return;
    }
    setQuery({ ...view.query, offset: 0 });
    toast.success(`Открыто: ${view.name}`);
  };

  const deleteSavedView = (viewId: string) => {
    const nextViews = savedViews.filter((view) => view.id !== viewId);
    setSavedViews(nextViews);
    persistSavedAlertViews(nextViews);
  };

  const toggleAlertSelection = (alert: EvaluationAlertsActiveAlertDto) => {
    if (!isSafeBulkAlert(alert)) {
      return;
    }
    setSelectedAlertIds((current) =>
      current.includes(alert.id)
        ? current.filter((id) => id !== alert.id)
        : [...current, alert.id]
    );
  };

  const toggleAllSafeAlerts = () => {
    setSelectedAlertIds(allSafeSelected ? [] : safeBulkAlerts.map((alert) => alert.id));
  };

  const handleBulkAcknowledge = async () => {
    await Promise.all(selectedBulkAlerts.map((alert) => acknowledgeAlert.mutateAsync({
      alertId: alert.id,
      payload: { actor, comment: 'Массовое подтверждение с операционного экрана' },
    })));
    setSelectedAlertIds([]);
    toast.success(`Подтверждено: ${selectedBulkAlerts.length}`);
  };

  const handleBulkSnooze = async () => {
    const snoozeUntil = new Date(Date.now() + 30 * 60 * 1000).toISOString();
    await Promise.all(selectedBulkAlerts.map((alert) => snoozeAlert.mutateAsync({
      alertId: alert.id,
      payload: { actor, snoozeUntil, comment: 'Массовая отсрочка на 30 минут' },
    })));
    setSelectedAlertIds([]);
    toast.success(`Отложено: ${selectedBulkAlerts.length}`);
  };

  const handleAcknowledge = async (alert: EvaluationAlertsActiveAlertDto) => {
    await acknowledgeAlert.mutateAsync({
      alertId: alert.id,
      payload: { actor, comment: 'Подтверждено с операционного экрана' },
    });
    toast.success('Оповещение подтверждено');
  };

  const openAlertAction = (type: NonNullable<AlertActionState>['type'], alert: EvaluationAlertsActiveAlertDto) => {
    setSelectedAlert(null);
    window.setTimeout(() => setAlertAction({ type, alert }), 0);
  };

  const handleResolve = async (alert: EvaluationAlertsActiveAlertDto) => {
    if (alert.hardGate || alert.severity === 'critical') {
      openAlertAction('resolve', alert);
      return;
    }
    await resolveAlert.mutateAsync({
      alertId: alert.id,
      payload: { actor, comment: 'Закрыто с операционного экрана' },
    });
    toast.success('Оповещение закрыто');
  };

  const submitAlertAction = (payload: AlertsEscalationsAlertActionPayload) => {
    if (!alertAction) {
      return;
    }
    const enrichedPayload = { ...payload, actor };
    const callbacks = {
      onSuccess: () => {
        setAlertAction(null);
        toast.success(actionSuccessLabel(alertAction.type));
      },
      onError: () => toast.error('Не удалось выполнить действие'),
    };
    switch (alertAction.type) {
      case 'assign':
        assignAlert.mutate({ alertId: alertAction.alert.id, payload: enrichedPayload }, callbacks);
        break;
      case 'snooze':
        snoozeAlert.mutate({ alertId: alertAction.alert.id, payload: enrichedPayload }, callbacks);
        break;
      case 'comment':
        commentAlert.mutate({ alertId: alertAction.alert.id, payload: enrichedPayload }, callbacks);
        break;
      case 'incident':
        createIncident.mutate({ alertId: alertAction.alert.id, payload: enrichedPayload }, callbacks);
        break;
      case 'resolve':
        resolveAlert.mutate({ alertId: alertAction.alert.id, payload: enrichedPayload }, callbacks);
        break;
      default:
        break;
    }
  };

  const pageMeta = data?.pageMeta;
  const hasActiveFilters = Boolean(
    query.severity ||
      query.domain ||
      query.agentName ||
      query.environment ||
      query.scenarioPackageCode ||
      query.escalationStage ||
      query.status ||
      query.responsible
  );
  const alertColumns: GovernanceDataGridColumn<EvaluationAlertsActiveAlertDto>[] = [
    {
      columnId: 'selection',
      label: 'Выбор',
      minWidth: 72,
      renderCell: (alert) => (
        <Checkbox
          checked={selectedAlertIds.includes(alert.id)}
          disabled={!isSafeBulkAlert(alert)}
          aria-label={`Выбрать оповещение ${readLabel(alert.metricName ?? alert.metricCode)}`}
          onChange={() => toggleAlertSelection(alert)}
        />
      ),
    },
    {
      columnId: 'alert',
      label: 'Оповещение',
      minWidth: 210,
      compare: (a, b) => readLabel(a.metricName ?? a.metricCode).localeCompare(readLabel(b.metricName ?? b.metricCode), 'ru'),
      renderCell: (alert) => (
        <div className={styles.alertsRouteCell}>
          <StatusPill value={alert.hardGate ? 'critical' : alert.severity} />
          <strong>{readLabel(alert.metricName ?? alert.metricCode)}</strong>
          <small>{readLabel(alert.title, alert.metricCode ?? '-')}</small>
        </div>
      ),
    },
    {
      columnId: 'value',
      label: 'Порог и значение',
      minWidth: 160,
      renderCell: (alert) => (
        <div className={styles.alertsRouteCell}>
          <span>{formatNumber(alert.observedValue)}</span>
          <small>{readLabel(alert.thresholdLabel)}: {formatNumber(alert.thresholdValue)}</small>
        </div>
      ),
    },
    {
      columnId: 'context',
      label: 'Контекст',
      minWidth: 240,
      renderCell: (alert) => (
        <div className={styles.alertsRouteCell}>
          <strong>{contextDisplayValue(alert, 'domainCode', alert.domainName ?? alert.domainCode)}</strong>
          <span>{readLabel(alert.agentName)} · {contextDisplayValue(alert, 'environment', alert.environment)}</span>
          <small>{contextDisplayValue(alert, 'scenarioPackageCode', alert.scenarioPackageName ?? alert.scenarioPackageCode)}</small>
        </div>
      ),
    },
    {
      columnId: 'route',
      label: 'Маршрут',
      minWidth: 180,
      renderCell: (alert) => (
        <div className={styles.alertsRouteCell}>
          <strong>{alert.escalationStage}</strong>
          <span>{readLabel(alert.responsible)}</span>
          <small>{readLabel(alert.escalationStepTitle, 'Ожидает маршрута')}</small>
        </div>
      ),
    },
    {
      columnId: 'timing',
      label: 'Время и SLA',
      minWidth: 160,
      compare: (a, b) => a.ageSeconds - b.ageSeconds,
      renderCell: (alert) => (
        <div className={styles.alertsRouteCell}>
          <strong>{formatAge(alert.ageSeconds)}</strong>
          <span>{slaRiskLabel(alert.slaRisk)}</span>
          <small>Повторов: {alert.repeatCount ?? 1}</small>
        </div>
      ),
    },
    {
      columnId: 'actions',
      label: 'Действия',
      minWidth: 210,
      renderCell: (alert) => (
        <div className={styles.alertsAlertActions}>
          <Button appearance="secondary" icon={<Info size={14} />} onClick={() => setSelectedAlert(alert)}>
            Открыть
          </Button>
          <Menu>
            <MenuTrigger disableButtonEnhancement>
              <Button appearance="subtle" aria-label={`Действия для ${readLabel(alert.metricName ?? alert.metricCode)}`}>
                Действия
              </Button>
            </MenuTrigger>
            <MenuPopover>
              <MenuList>
                <MenuItem disabled={actionPending || alert.status === 'resolved'} onClick={() => openAlertAction('assign', alert)}>Назначить</MenuItem>
                <MenuItem disabled={actionPending || alert.status === 'resolved'} onClick={() => openAlertAction('snooze', alert)}>Отложить</MenuItem>
                <MenuItem disabled={actionPending} onClick={() => openAlertAction('comment', alert)}>Добавить комментарий</MenuItem>
                <MenuItem disabled={actionPending} onClick={() => openAlertAction('incident', alert)}>Создать инцидент</MenuItem>
                <MenuItem disabled={actionPending || alert.status === 'acknowledged'} onClick={() => void handleAcknowledge(alert)}>Подтвердить</MenuItem>
                <MenuItem disabled={actionPending} onClick={() => void handleResolve(alert)}>Закрыть</MenuItem>
              </MenuList>
            </MenuPopover>
          </Menu>
        </div>
      ),
    },
  ];

  return (
    <AgentOpsGovernanceTemplate
      title="Оповещения об оценках"
      subtitle="Операционный экран с KPI, активными нарушениями, маршрутом эскалации и контекстом последних подтверждений."
      meta={
        <>
          <span className={styles.evaluationAlertsLive}>АКТИВНО</span>
          <span>Данные обновляются каждые {data?.refreshIntervalSeconds ?? 15} секунд</span>
          <span>Обновлено: {formatDateTime(data?.generatedAt)}</span>
        </>
      }
      toolbar={
        <>
          <Field label="Период" className={styles.filterControl}>
            <Select
              value={query.period ?? '15m'}
              onChange={(_, selectData) => updateQuery('period', selectData.value)}
            >
              {PERIODS.map((period) => (
                <option key={period.value} value={period.value}>
                  {period.label}
                </option>
              ))}
            </Select>
          </Field>
          <Button
            appearance="secondary"
            icon={<RefreshCw size={15} />}
            onClick={() => void dashboardQuery.refetch()}
            disabled={dashboardQuery.isFetching}
          >
            {dashboardQuery.isFetching ? 'Обновляем…' : 'Обновить'}
          </Button>
        </>
      }
    >
      <div className={styles.evaluationAlertsRoot}>
        <section className={styles.evaluationAlertsKpiGrid}>
          {(data?.kpis ?? []).map((kpi) => (
            <KpiCard key={kpi.key} kpi={kpi} />
          ))}
          {dashboardQuery.isLoading && Array.from({ length: 6 }).map((_, index) => (
            <div key={index} className={styles.evaluationAlertsKpiSkeleton} />
          ))}
        </section>

        <section className={styles.alertsFilters}>
          <Filter size={16} />
          <FacetSelect
            label="Критичность"
            value={query.severity}
            facets={data?.filters.severities ?? []}
            onChange={(value) => updateQuery('severity', value)}
          />
          <FacetSelect
            label="Домен"
            value={query.domain}
            facets={data?.filters.domains ?? []}
            onChange={(value) => updateQuery('domain', value)}
          />
          <Field label="Агент" className={styles.filterControl}>
            <Input
              value={query.agentName ?? ''}
              onChange={(_, inputData) => updateQuery('agentName', inputData.value)}
              placeholder="Название агента"
            />
          </Field>
          <FacetSelect
            label="Среда"
            value={query.environment}
            facets={data?.filters.environments ?? []}
            onChange={(value) => updateQuery('environment', value)}
          />
          <FacetSelect
            label="Пак сценариев"
            value={query.scenarioPackageCode}
            facets={data?.filters.scenarioPackages ?? []}
            onChange={(value) => updateQuery('scenarioPackageCode', value)}
          />
          <FacetSelect
            label="Этап"
            value={query.escalationStage}
            facets={data?.filters.escalationStages ?? []}
            onChange={(value) => updateQuery('escalationStage', value)}
          />
          <FacetSelect
            label="Статус"
            value={query.status}
            facets={data?.filters.statuses ?? []}
            onChange={(value) => updateQuery('status', value)}
          />
          {hasActiveFilters ? (
            <Button appearance="subtle" onClick={clearFilters}>
              Сбросить
            </Button>
          ) : null}
          <Field label="Сохранить вид" className={styles.filterControl}>
            <Input
              value={viewName}
              onChange={(_, inputData) => setViewName(inputData.value)}
              placeholder="Название"
            />
          </Field>
          <Button appearance="secondary" icon={<Save size={14} />} onClick={saveCurrentView}>
            Сохранить
          </Button>
          {savedViews.length ? (
            <Field label="Сохраненные виды" className={styles.filterControl}>
              <Select value="" onChange={(_, selectData) => applySavedView(selectData.value)}>
                <option value="">Выбрать</option>
                {savedViews.map((view) => (
                  <option key={view.id} value={view.id}>
                    {view.name}
                  </option>
                ))}
              </Select>
            </Field>
          ) : null}
          {savedViews.length ? (
            <Button
              appearance="subtle"
              icon={<X size={14} />}
              aria-label="Удалить последний сохраненный вид"
              onClick={() => deleteSavedView(savedViews[0].id)}
            />
          ) : null}
        </section>

        {dashboardQuery.isError ? (
          <div className={styles.alertsInfoBanner}>
            <ShieldAlert size={18} />
            Не удалось загрузить экран оповещений. Проверьте доступность API бэкенда.
          </div>
        ) : null}

        <div className={styles.evaluationAlertsWorkspaceGrid}>
          <div className={styles.mainColumn}>
            <SectionPanel
              title={`Активные оповещения (${pageMeta?.total ?? 0})`}
              subtitle="Метрика, порог, наблюдаемое значение, домен, агент, среда, сценарный пакет и текущая ответственность."
            >
              <div className={styles.alertsSummaryGrid}>
                {operatorCounters.map((counter) => (
                  <div key={counter.label} className={styles.alertsSummaryCard}>
                    <span>{counter.icon}</span>
                    <div>
                      <strong>{counter.value}</strong>
                      <small>{counter.label}</small>
                    </div>
                  </div>
                ))}
              </div>

              <div className={styles.evaluationAlertsBulkBar}>
                <Checkbox
                  checked={allSafeSelected}
                  disabled={!safeBulkAlerts.length}
                  onChange={toggleAllSafeAlerts}
                  label={`Безопасные warning/info: ${safeBulkAlerts.length}`}
                />
                <span>Выбрано: {selectedBulkAlerts.length}</span>
                <Button
                  appearance="secondary"
                  icon={<CheckCircle2 size={14} />}
                  disabled={actionPending || selectedBulkAlerts.length === 0}
                  onClick={() => void handleBulkAcknowledge()}
                >
                  Подтвердить
                </Button>
                <Button
                  appearance="subtle"
                  icon={<Clock size={14} />}
                  disabled={actionPending || selectedBulkAlerts.length === 0}
                  onClick={() => void handleBulkSnooze()}
                >
                  Отложить на 30 мин
                </Button>
              </div>

              <GovernanceDataGrid
                items={activeAlerts}
                columns={alertColumns}
                getRowId={(alert) => alert.id}
                getRowLabel={(alert) => `${readLabel(alert.metricName ?? alert.metricCode)}, ${alert.severity}, ${alert.status}`}
                ariaLabel="Активные оповещения об оценках"
                getRowProps={(alert) => ({ 'data-event-id': alert.id })}
                loading={dashboardQuery.isLoading}
                emptyTitle="Активных оповещений нет"
                emptyDescription={hasActiveFilters ? 'По выбранным фильтрам ничего не найдено. Сбросьте часть условий.' : 'Нарушений, требующих действий, сейчас нет.'}
                pageSize={25}
                pageResetKey={JSON.stringify(query)}
                responsiveCards
              />
            </SectionPanel>

            <div className={styles.evaluationAlertsChartsGrid}>
              <SectionPanel title="Динамика оповещений" subtitle="Распределение срабатываний по критичности внутри выбранного периода.">
                <div
                  className={styles.evaluationAlertsChart}
                  role="img"
                  aria-label={`Динамика оповещений: всего ${trendSummary.total}, критичных ${trendSummary.critical}, предупреждений ${trendSummary.warning}, информационных ${trendSummary.info}, жестких гейтов ${trendSummary.hardGate}.`}
                >
                  {hasTrendData ? (
                    <div aria-hidden="true" className={cspClassName({ width: '100%', height: '100%' })}>
                      <ResponsiveContainer width="100%" height="100%" minWidth={1} minHeight={1}>
                      <BarChart data={trendData} barCategoryGap={3}>
                        <CartesianGrid stroke={'hsl(var(--border-subtle))'} vertical={false} />
                        <XAxis dataKey="label" tick={{ fill: 'hsl(var(--muted-foreground))', fontSize: 12 }} axisLine={false} tickLine={false} />
                        <YAxis tick={{ fill: 'hsl(var(--muted-foreground))', fontSize: 12 }} axisLine={false} tickLine={false} width={34} />
                        <Tooltip />
                        <Bar dataKey="info" name="Информационные" stackId="alerts" fill={'hsl(var(--primary))'} radius={[3, 3, 0, 0]} isAnimationActive={false} />
                        <Bar dataKey="warning" name="Предупреждения" stackId="alerts" fill={'hsl(var(--warning))'} radius={[3, 3, 0, 0]} isAnimationActive={false} />
                        <Bar dataKey="critical" name="Критичные" stackId="alerts" fill={'hsl(var(--destructive))'} radius={[3, 3, 0, 0]} isAnimationActive={false} />
                        <Bar dataKey="hardGate" name="Жесткие гейты" stackId="hardGate" fill={'hsl(var(--chart-5))'} radius={[3, 3, 0, 0]} isAnimationActive={false} />
                      </BarChart>
                      </ResponsiveContainer>
                    </div>
                  ) : (
                    <p className={styles.emptyInline}>{'Нет данных за выбранный период.'}</p>
                  )}
                </div>
                <p className={styles.smallText}>
                  Всего {trendSummary.total}; критичных {trendSummary.critical}; предупреждений {trendSummary.warning}; информационных {trendSummary.info}.
                </p>
                <table className={styles.visuallyHidden}>
                  <caption>Динамика оповещений по периодам</caption>
                  <thead><tr><th>Период</th><th>Информационные</th><th>Предупреждения</th><th>Критичные</th><th>Жесткие гейты</th></tr></thead>
                  <tbody>{trendData.map((bucket) => <tr key={bucket.bucketStart}><th>{bucket.label}</th><td>{bucket.info}</td><td>{bucket.warning}</td><td>{bucket.critical}</td><td>{bucket.hardGate}</td></tr>)}</tbody>
                </table>
              </SectionPanel>

              <SectionPanel title="Оповещения по доменам" subtitle="Доля доменов в текущем окне наблюдения.">
                <div className={styles.evaluationAlertsDomainPanel} role="img" aria-label={`Оповещения по доменам: ${domainSummary}.`}>
                  {hasDomainDistribution ? (
                    <div aria-hidden="true">
                      <ResponsiveContainer width="100%" height={190} minWidth={1} minHeight={1}>
                      <PieChart>
                        <Pie
                          data={domainDistributionData}
                          dataKey="value"
                          nameKey="name"
                          innerRadius={52}
                          outerRadius={80}
                          paddingAngle={2}
                          isAnimationActive={false}
                        >
                          {domainDistribution.map((domain, index) => (
                            <Cell key={domain.domainCode} fill={DOMAIN_CHART_COLORS[index % DOMAIN_CHART_COLORS.length]} />
                          ))}
                        </Pie>
                        <Tooltip />
                      </PieChart>
                      </ResponsiveContainer>
                    </div>
                  ) : (
                    <p className={styles.emptyInline}>{'Нет данных по доменам.'}</p>
                  )}
                  <div className={styles.evaluationAlertsDomainLegend}>
                    {domainDistribution.map((domain, index) => (
                      <div key={domain.domainCode}>
                        <span className={cspClassName({ backgroundColor: DOMAIN_CHART_COLORS[index % DOMAIN_CHART_COLORS.length] })} />
                        <strong>{domain.domainName}</strong>
                        <small>{domain.percent}% ({domain.count})</small>
                      </div>
                    ))}
                  </div>
                </div>
                <p className={styles.smallText}>{domainSummary}.</p>
                <table className={styles.visuallyHidden}>
                  <caption>Распределение оповещений по доменам</caption>
                  <thead><tr><th>Домен</th><th>Количество</th><th>Доля</th></tr></thead>
                  <tbody>{domainDistribution.map((domain) => <tr key={domain.domainCode}><th>{domain.domainName}</th><td>{domain.count}</td><td>{domain.percent}%</td></tr>)}</tbody>
                </table>
              </SectionPanel>
            </div>
          </div>

          <aside className={styles.sideColumn}>
            <SectionPanel title="Текущий маршрут эскалации" subtitle={readLabel(data?.escalationRoute.chainName)}>
              <div className={styles.alertsChainTimeline}>
                {(data?.escalationRoute.steps ?? []).map((step) => (
                  <div key={step.stage} className={styles.alertsChainStep}>
                    <span className={styles.alertsChainMarker}>{step.level}</span>
                    <div>
                      <strong>{step.stage} - {step.title}</strong>
                      <small>
                        SLA: {step.waitMinutes}м · {step.queuedAlerts > 0 ? `на очереди: ${step.queuedAlerts}` : routeStateLabel(step.state)}
                      </small>
                    </div>
                  </div>
                ))}
              </div>
            </SectionPanel>

            <SectionPanel title="Операционные метрики">
              <dl className={styles.evaluationAlertsDefinitionList}>
                <div>
                  <dt>MTTA</dt>
                  <dd>{formatDurationOrDash(data?.operationalMetrics?.mttaSeconds)}</dd>
                </div>
                <div>
                  <dt>MTTR</dt>
                  <dd>{formatDurationOrDash(data?.operationalMetrics?.mttrSeconds)}</dd>
                </div>
                <div>
                  <dt>Repeat rate</dt>
                  <dd>{formatPercentValue(data?.operationalMetrics?.repeatRatePercent)}</dd>
                </div>
                <div>
                  <dt>Auto/manual</dt>
                  <dd>{formatPercentValue(data?.operationalMetrics?.autoCloseRatioPercent)}</dd>
                </div>
              </dl>
              <div className={styles.evaluationAlertsNoisyList}>
                <strong>Top noisy agents</strong>
                {(data?.operationalMetrics?.topNoisyAgents ?? []).map((item) => (
                  <span key={item.code ?? item.label}>{item.label}: {item.count} ({item.percent}%)</span>
                ))}
                {!data?.operationalMetrics?.topNoisyAgents?.length ? <span>-</span> : null}
              </div>
              <div className={styles.evaluationAlertsNoisyList}>
                <strong>Top noisy metrics</strong>
                {(data?.operationalMetrics?.topNoisyMetrics ?? []).map((item) => (
                  <span key={item.code ?? item.label}>{item.label}: {item.count} ({item.percent}%)</span>
                ))}
                {!data?.operationalMetrics?.topNoisyMetrics?.length ? <span>-</span> : null}
              </div>
              <div className={styles.evaluationAlertsNoisyList}>
                <strong>Top noisy domains</strong>
                {(data?.operationalMetrics?.topNoisyDomains ?? []).map((item) => (
                  <span key={item.code ?? item.label}>{item.label}: {item.count} ({item.percent}%)</span>
                ))}
                {!data?.operationalMetrics?.topNoisyDomains?.length ? <span>-</span> : null}
              </div>
            </SectionPanel>

            <SectionPanel title="Последние инциденты">
              <div className={styles.stack}>
                {(data?.recentIncidents ?? []).map((incident) => (
                  <article key={incident.code} className={styles.alertsRecentAlert}>
                    <div className={styles.evaluationAlertsIncidentHeader}>
                      <strong>{incident.code}</strong>
                      <StatusPill value={incident.severity} />
                    </div>
                    <p>{incident.title}</p>
                    <small>{readLabel(incident.agentName)} · {formatAge(incident.ageSeconds)}</small>
                  </article>
                ))}
                {!data?.recentIncidents.length ? <p className={styles.emptyInline}>Критичных инцидентов нет.</p> : null}
              </div>
            </SectionPanel>

            <SectionPanel title="Правила автозакрытия">
              <div className={styles.stack}>
                {(data?.autoCloseRules ?? []).map((rule) => (
                  <div key={rule.code} className={styles.evaluationAlertsRuleRow}>
                    <CheckCircle2 size={15} />
                    <div>
                      <strong>{rule.title}</strong>
                      <small>{rule.description}</small>
                    </div>
                  </div>
                ))}
              </div>
            </SectionPanel>

            <SectionPanel title="Логика дедупликации">
              <dl className={styles.evaluationAlertsDefinitionList}>
                <div>
                  <dt>Ключ дедупликации</dt>
                  <dd>{data?.deduplication.keyPattern ?? '-'}</dd>
                </div>
                <div>
                  <dt>Окно</dt>
                  <dd>{data?.deduplication.window ?? '-'}</dd>
                </div>
                <div>
                  <dt>Порог сходства</dt>
                  <dd>{data?.deduplication.similarityThresholdPercent ?? 0}%</dd>
                </div>
                <div>
                  <dt>Действие</dt>
                  <dd>{data?.deduplication.action ?? '-'}</dd>
                </div>
              </dl>
            </SectionPanel>

            <SectionPanel title="Недавние подтверждения">
              <div className={styles.stack}>
                {(data?.recentAcknowledgements ?? []).map((acknowledgement) => (
                  <article key={`${acknowledgement.alertId}-${acknowledgement.acknowledgedAt}`} className={styles.evaluationAlertsAckRow}>
                    <UserCheck size={15} />
                    <div>
                      <strong>{readLabel(acknowledgement.actor)}</strong>
                      <small>{readLabel(acknowledgement.metricName)} - {readLabel(acknowledgement.agentName)}</small>
                    </div>
                    <span>{formatAge(acknowledgement.ageSeconds)}</span>
                  </article>
                ))}
                {!data?.recentAcknowledgements.length ? <p className={styles.emptyInline}>Подтверждений пока нет.</p> : null}
              </div>
            </SectionPanel>
          </aside>
        </div>
      </div>
      {alertAction ? (
        <EvaluationAlertActionModal
          state={alertAction}
          isSaving={actionPending}
          onClose={() => setAlertAction(null)}
          onSubmit={submitAlertAction}
        />
      ) : null}
      {selectedAlert ? (
        <EvaluationAlertDetailsModal
          alert={selectedAlert}
          onClose={() => setSelectedAlert(null)}
          onAssign={(alert) => openAlertAction('assign', alert)}
          onSnooze={(alert) => openAlertAction('snooze', alert)}
          onComment={(alert) => openAlertAction('comment', alert)}
          onIncident={(alert) => openAlertAction('incident', alert)}
        />
      ) : null}
    </AgentOpsGovernanceTemplate>
  );
};

const KpiCard: React.FC<{ kpi: EvaluationAlertsKpiDto }> = ({ kpi }) => (
  <article className={`${styles.evaluationAlertsKpiCard} ${styles[`evaluationAlertsKpi${kpi.tone}`] ?? ''}`}>
    <span>{kpiIcons[kpi.key] ?? <BellRing size={20} />}</span>
    <div>
      <small>{kpi.label}</small>
      <strong>{kpi.value}</strong>
      <em data-direction={kpi.deltaDirection}>{kpi.deltaLabel}</em>
    </div>
  </article>
);

const EvaluationAlertActionModal: React.FC<{
  state: NonNullable<AlertActionState>;
  isSaving: boolean;
  onClose: () => void;
  onSubmit: (payload: AlertsEscalationsAlertActionPayload) => void;
}> = ({ state, isSaving, onClose, onSubmit }) => {
  const [assignee, setAssignee] = useState(state.alert.responsible === 'Не назначен' ? '' : state.alert.responsible ?? '');
  const [comment, setComment] = useState('');
  const [snoozeUntil, setSnoozeUntil] = useState(defaultSnoozeValue());
  const [error, setError] = useState('');
  const title = actionTitle(state.type);

  const submit = () => {
    if (state.type === 'assign' && !assignee.trim()) {
      setError('Укажите ответственного');
      return;
    }
    if ((state.type === 'comment' || state.type === 'resolve') && !comment.trim()) {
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
    <GovernanceDialog
      open
      onOpenChange={(open) => !open && onClose()}
      title={title}
      actions={(
        <>
          <Button appearance="secondary" onClick={onClose} disabled={isSaving}>Отмена</Button>
          <Button appearance="primary" icon={<Save size={16} />} disabled={isSaving} onClick={submit}>
            {isSaving ? 'Сохраняем…' : 'Сохранить'}
          </Button>
        </>
      )}
    >
        <p>{readLabel(state.alert.title, state.alert.metricName ?? state.alert.metricCode ?? 'Оповещение')}</p>
        <div className={styles.metricFormGrid}>
          {state.type === 'assign' ? (
            <Field label="Ответственный" className={styles.formWide} required>
              <Input value={assignee} onChange={(_, inputData) => setAssignee(inputData.value)} />
            </Field>
          ) : null}
          {state.type === 'snooze' ? (
            <Field label="Отложить до" className={styles.formWide} required>
              <Input
                type="datetime-local"
                value={snoozeUntil}
                onChange={(_, inputData) => setSnoozeUntil(inputData.value)}
              />
            </Field>
          ) : null}
          <Field label="Комментарий" className={styles.formWide} required={state.type === 'comment' || state.type === 'resolve'}>
            <Textarea
              resize="vertical"
              value={comment}
              onChange={(_, textareaData) => setComment(textareaData.value)}
              placeholder={state.type === 'incident' ? 'Контекст инцидента' : 'Что произошло и что делаем'}
            />
          </Field>
        </div>
        {error ? <div className={styles.fieldHintError} role="alert">{error}</div> : null}
    </GovernanceDialog>
  );
};

const EvaluationAlertDetailsModal: React.FC<{
  alert: EvaluationAlertsActiveAlertDto;
  onClose: () => void;
  onAssign: (alert: EvaluationAlertsActiveAlertDto) => void;
  onSnooze: (alert: EvaluationAlertsActiveAlertDto) => void;
  onComment: (alert: EvaluationAlertsActiveAlertDto) => void;
  onIncident: (alert: EvaluationAlertsActiveAlertDto) => void;
}> = ({ alert, onClose, onAssign, onSnooze, onComment, onIncident }) => {
  const sources = contextSources(alert);
  const missing = missingContextKeys(alert);
  const contextComplete = alert.details?.contextComplete === true || missing.length === 0;
  const contextRows = [
    { key: 'environment', value: contextDisplayValue(alert, 'environment', alert.environment) },
    { key: 'scenarioPackageCode', value: contextDisplayValue(alert, 'scenarioPackageCode', alert.scenarioPackageName ?? alert.scenarioPackageCode) },
    { key: 'domainCode', value: contextDisplayValue(alert, 'domainCode', alert.domainName ?? alert.domainCode) },
  ];

  return (
  <GovernanceDetailsDrawer
    open
    onOpenChange={(open) => !open && onClose()}
    title={readLabel(alert.metricName ?? alert.metricCode, 'Оповещение')}
    ariaLabel={`Детали оповещения ${readLabel(alert.metricName ?? alert.metricCode, 'Оповещение')}`}
    size="large"
  >
      <p>{readLabel(alert.message ?? alert.title, 'Нет описания')}</p>
      <dl className={styles.evaluationAlertsDefinitionList}>
        <div>
          <dt>SLA</dt>
          <dd>{slaRiskLabel(alert.slaRisk)}</dd>
        </div>
        <div>
          <dt>Повторы</dt>
          <dd>{alert.repeatCount ?? 1}</dd>
        </div>
        <div>
          <dt>Ключ дедупликации</dt>
          <dd>{readLabel(alert.dedupeKey)}</dd>
        </div>
        <div>
          <dt>Источник</dt>
          <dd>{readLabel(alert.sourceCode ?? alert.alertType)}</dd>
        </div>
        <div>
          <dt>Порог</dt>
          <dd>{readLabel(alert.thresholdLabel)} / {formatNumber(alert.thresholdValue)}</dd>
        </div>
        <div>
          <dt>Факт</dt>
          <dd>{formatNumber(alert.observedValue)}</dd>
        </div>
        <div>
          <dt>Последнее наблюдение</dt>
          <dd>{formatDateTime(alert.lastObservedAt ?? alert.triggeredAt)}</dd>
        </div>
      </dl>
      <div className={styles.alertContextPanel}>
        <div className={styles.alertContextHeader}>
          <strong>{'Контекст запуска'}</strong>
          <span className={`${styles.statusPill} ${contextComplete ? styles.statusSuccess : styles.statusWarning}`}>
            {contextComplete ? 'Полный' : 'Неполный'}
          </span>
        </div>
        <dl className={styles.alertContextGrid}>
          {contextRows.map((row) => (
            <div key={row.key}>
              <dt>{CONTEXT_KEY_LABELS[row.key]}</dt>
              <dd>
                <span>{row.value}</span>
                <small>{contextSourceLabel(sources[row.key])}</small>
              </dd>
            </div>
          ))}
        </dl>
        {missing.length ? (
          <p className={styles.alertContextWarning}>
            {'Не найдено в runtime payload'}: {missing.map((key) => CONTEXT_KEY_LABELS[key] ?? key).join(', ')}
          </p>
        ) : null}
      </div>
      <div className={styles.alertsAlertActions}>
        {alert.inspectorPath ? (
          <a className={styles.secondaryButton} href={alert.inspectorPath}>
            <Activity size={14} />
            Инспектор
          </a>
        ) : null}
        {alert.lineagePath ? (
          <a className={styles.secondaryButton} href={alert.lineagePath}>
            <GitBranch size={14} />
            Трасса
          </a>
        ) : null}
        <Button appearance="secondary" onClick={() => onAssign(alert)}>Назначить</Button>
        <Button appearance="secondary" onClick={() => onSnooze(alert)}>Отложить</Button>
        <Button appearance="subtle" onClick={() => onComment(alert)}>Комментарий</Button>
        <Button appearance="primary" onClick={() => onIncident(alert)}>Создать инцидент</Button>
      </div>
  </GovernanceDetailsDrawer>
  );
};

const FacetSelect: React.FC<{
  label: string;
  value?: string | null;
  facets: EvaluationAlertsFacetDto[];
  onChange: (value: string) => void;
}> = ({ label, value, facets, onChange }) => (
  <Field label={label} className={styles.filterControl}>
    <Select value={value ?? ''} onChange={(_, selectData) => onChange(selectData.value)}>
      <option value="">Все</option>
      {facets.map((facet) => (
        <option key={facet.value} value={facet.value}>
          {optionLabel(facet)}
        </option>
      ))}
    </Select>
  </Field>
);

const readDashboardQueryFromLocation = (): EvaluationAlertsDashboardQuery => {
  if (typeof window === 'undefined') {
    return { ...DEFAULT_DASHBOARD_QUERY };
  }
  const params = new URLSearchParams(window.location.search);
  const query: EvaluationAlertsDashboardQuery = { ...DEFAULT_DASHBOARD_QUERY };
  QUERY_STRING_FIELDS.forEach((field) => {
    const value = params.get(field);
    if (value && value.trim()) {
      (query as Record<string, unknown>)[field] = value.trim();
    }
  });
  QUERY_NUMBER_FIELDS.forEach((field) => {
    const value = params.get(field);
    if (!value) {
      return;
    }
    const parsed = Number.parseInt(value, 10);
    if (Number.isFinite(parsed) && parsed >= 0) {
      (query as Record<string, unknown>)[field] = parsed;
    }
  });
  return query;
};

const readLinkedAlertIdFromLocation = (): string => {
  if (typeof window === 'undefined') {
    return '';
  }
  return new URLSearchParams(window.location.search)
    .get('alertId')
    ?.trim() ?? '';
};

const syncDashboardQueryToLocation = (query: EvaluationAlertsDashboardQuery) => {
  if (typeof window === 'undefined') {
    return;
  }
  const url = new URL(window.location.href);
  const params = new URLSearchParams(url.search);
  [...QUERY_STRING_FIELDS, ...QUERY_NUMBER_FIELDS].forEach((field) => params.delete(field));
  QUERY_STRING_FIELDS.forEach((field) => {
    const value = query[field];
    if (typeof value !== 'string' || !value.trim()) {
      return;
    }
    if (field === 'period' && value === DEFAULT_DASHBOARD_QUERY.period) {
      return;
    }
    params.set(field, value.trim());
  });
  QUERY_NUMBER_FIELDS.forEach((field) => {
    const value = query[field];
    if (typeof value !== 'number' || !Number.isFinite(value)) {
      return;
    }
    if (field === 'limit' && value === DEFAULT_DASHBOARD_QUERY.limit) {
      return;
    }
    if (field === 'offset' && value === 0) {
      return;
    }
    params.set(field, String(value));
  });

  const nextSearch = params.toString();
  const nextPath = `${url.pathname}${nextSearch ? `?${nextSearch}` : ''}`;
  const currentPath = `${window.location.pathname}${window.location.search}`;
  if (nextPath !== currentPath) {
    window.history.replaceState(window.history.state, '', nextPath);
  }
};

const loadSavedAlertViews = (): SavedAlertView[] => {
  if (typeof window === 'undefined') {
    return [];
  }
  try {
    const raw = window.localStorage.getItem(SAVED_VIEWS_STORAGE_KEY);
    const parsed = raw ? JSON.parse(raw) : [];
    return Array.isArray(parsed) ? parsed.slice(0, 8) : [];
  } catch {
    return [];
  }
};

const persistSavedAlertViews = (views: SavedAlertView[]) => {
  if (typeof window === 'undefined') {
    return;
  }
  window.localStorage.setItem(SAVED_VIEWS_STORAGE_KEY, JSON.stringify(views.slice(0, 8)));
};

const isSafeBulkAlert = (alert: EvaluationAlertsActiveAlertDto): boolean => (
  !alert.hardGate
  && (alert.severity === 'warning' || alert.severity === 'info')
  && alert.status !== 'resolved'
  && alert.slaRisk !== 'breached'
);

const buildOperatorCounters = (alerts: EvaluationAlertsActiveAlertDto[]) => [
  {
    label: 'Не назначены',
    value: alerts.filter((alert) => !alert.responsible || alert.responsible === 'Не назначен').length,
    icon: <UserPlus size={18} />,
  },
  {
    label: 'SLA нарушен',
    value: alerts.filter((alert) => alert.slaRisk === 'breached').length,
    icon: <Clock size={18} />,
  },
  {
    label: 'Hard gates',
    value: alerts.filter((alert) => alert.hardGate).length,
    icon: <ShieldAlert size={18} />,
  },
  {
    label: 'Отложены',
    value: alerts.filter((alert) => alert.status === 'snoozed').length,
    icon: <BellRing size={18} />,
  },
];

const routeStateLabel = (state: string): string => {
  switch (state) {
    case 'active':
      return 'активный';
    case 'assigned':
      return 'назначенный';
    default:
      return 'ожидает';
  }
};

const actionTitle = (type: AlertActionType): string => {
  switch (type) {
    case 'assign':
      return 'Назначить оповещение';
    case 'snooze':
      return 'Отложить эскалацию';
    case 'comment':
      return 'Добавить комментарий';
    case 'incident':
      return 'Создать инцидент';
    case 'resolve':
      return 'Закрыть критичное оповещение';
    default:
      return 'Действие с оповещением';
  }
};

const actionSuccessLabel = (type: AlertActionType): string => {
  switch (type) {
    case 'assign':
      return 'Оповещение назначено';
    case 'snooze':
      return 'Оповещение отложено';
    case 'comment':
      return 'Комментарий добавлен';
    case 'incident':
      return 'Инцидент создан';
    case 'resolve':
      return 'Оповещение закрыто';
    default:
      return 'Действие выполнено';
  }
};

const defaultSnoozeValue = (): string => {
  const date = new Date(Date.now() + 30 * 60 * 1000);
  date.setSeconds(0, 0);
  return date.toISOString().slice(0, 16);
};

const slaRiskLabel = (risk?: string | null): string => {
  switch (risk) {
    case 'breached':
      return 'SLA нарушен';
    case 'warning':
      return 'SLA близок к нарушению';
    default:
      return 'SLA в норме';
  }
};
