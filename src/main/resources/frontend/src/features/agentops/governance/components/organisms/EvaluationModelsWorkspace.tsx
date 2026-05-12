import React, { useEffect, useMemo, useState } from 'react';
import {
  ArrowDown,
  ArrowUp,
  CheckCircle2,
  ChevronRight,
  FlaskConical,
  GitCompareArrows,
  Plus,
  RefreshCw,
  RotateCcw,
  Rocket,
  Save,
  Search,
  ShieldCheck,
  SlidersHorizontal,
  Trash2,
} from 'lucide-react';
import {
  EvaluationModelConfigurationResponse,
  EvaluationModelSummaryResponse,
  EvaluationModelHistoryResponse,
  EvaluationModelValidationResponse,
  EvaluationModelVersionCompareResponse,
  EvaluationModelVersionParametersDraft,
  EvaluationModelVersionResponse,
  MetricDefinitionResponse,
  MetricGroupRuleRequest,
  MetricRuleRequest,
  PolicyPreviewResponse,
  RawSignalSummaryDto,
  ScoringSimulationResponse,
  WhatIfSimulationResponse,
} from '../../types';
import { formatDateTime, formatPercent, formatScore } from '../../utils';
import { ScoreBadge } from '../atoms/ScoreBadge';
import { StatusPill } from '../atoms/StatusPill';
import styles from '../../styles/AgentOpsGovernance.module.css';

interface EvaluationModelsWorkspaceProps {
  models: EvaluationModelSummaryResponse[];
  versions: EvaluationModelVersionResponse[];
  metrics: MetricDefinitionResponse[];
  groupRules?: MetricGroupRuleRequest[];
  rules: MetricRuleRequest[];
  configuration?: EvaluationModelConfigurationResponse | null;
  selectedModel?: EvaluationModelSummaryResponse | null;
  selectedVersion?: EvaluationModelVersionResponse | null;
  validation?: EvaluationModelValidationResponse | null;
  policyPreview?: PolicyPreviewResponse | null;
  versionCompare?: EvaluationModelVersionCompareResponse | null;
  isPolicyPreviewLoading?: boolean;
  simulation?: ScoringSimulationResponse | null;
  whatIfSimulation?: WhatIfSimulationResponse | null;
  whatIfSignalCatalog?: RawSignalSummaryDto[];
  isWhatIfSignalCatalogLoading?: boolean;
  history?: EvaluationModelHistoryResponse | null;
  isLoading?: boolean;
  errorMessage?: string | null;
  isMutating?: boolean;
  onSelectModel: (modelId: string) => void;
  onToggleModelStarred?: (model: EvaluationModelSummaryResponse) => void;
  onSelectVersion: (versionId: string) => void;
  onRuleChange: (index: number, patch: Partial<MetricRuleRequest>) => void;
  onGroupRuleChange?: (index: number, patch: Partial<MetricGroupRuleRequest>) => void;
  onCreateModel: () => void;
  onCreateVersion: () => void;
  onAddGroup?: (groupId: string) => void;
  onRemoveGroupRule?: (index: number) => void;
  onMoveGroupRule?: (index: number, direction: -1 | 1) => void;
  onReorderGroupRule?: (sourceIndex: number, targetIndex: number) => void;
  onAddRule?: (metricId: string) => void;
  onRemoveRule?: (index: number) => void;
  onMoveRule?: (index: number, direction: -1 | 1) => void;
  onReorderRule?: (sourceIndex: number, targetIndex: number) => void;
  versionParameters?: EvaluationModelVersionParametersDraft;
  versionParameterErrors?: string[];
  onVersionParameterChange?: (patch: Partial<EvaluationModelVersionParametersDraft>) => void;
  onSaveVersionParameters?: () => void;
  onSaveRules: () => void;
  onValidate: () => void;
  onPublish: () => void;
  onRebalanceWeights?: () => void;
  onCompareVersions?: () => void;
  onRevertDraft?: () => void;
  onRefreshPolicyPreview?: () => void;
  onSimulate: () => void;
  onRunWhatIf?: () => void;
  onBulkRuleUpdate?: (
    metricIds: string[],
    patch: {
      included?: boolean;
      hardGate?: boolean;
      aggregation?: string;
      impactMode?: string;
      normalizationEnabled?: boolean;
    }
  ) => void;
  onBulkGroupRuleUpdate?: (
    groupIds: string[],
    patch: {
      included?: boolean;
      hardGate?: boolean;
      aggregation?: string;
      impactMode?: string;
      normalizationEnabled?: boolean;
    }
  ) => void;
  simulationInputs?: Record<string, string>;
  onSimulationValueChange?: (metricCode: string, value: string) => void;
  simulationRunId?: string;
  onSimulationRunIdChange?: (value: string) => void;
  collectMissingSimulationValues?: boolean;
  onCollectMissingSimulationValuesChange?: (value: boolean) => void;
  whatIfSignalInputs?: Record<string, string>;
  onWhatIfSignalValueChange?: (signalCode: string, value: string) => void;
  onResetWhatIfChanges?: () => void;
  whatIfScenarioName?: string;
  onWhatIfScenarioNameChange?: (value: string) => void;
  saveWhatIfScenario?: boolean;
  onSaveWhatIfScenarioChange?: (value: boolean) => void;
  whatIfSensitivityPercent?: string;
  onWhatIfSensitivityPercentChange?: (value: string) => void;
  canSimulate?: boolean;
  canRunWhatIf?: boolean;
}

type ModelTab = 'metrics' | 'hardGates' | 'normalization' | 'parameters' | 'history';

const MODEL_TABS: Array<{ id: ModelTab; label: string }> = [
  { id: 'metrics', label: 'Метрики' },
  { id: 'hardGates', label: 'Жесткие правила' },
  { id: 'normalization', label: 'Нормализация' },
  { id: 'parameters', label: 'Параметры модели' },
  { id: 'history', label: 'История изменений' },
];

const AGGREGATION_OPTIONS = ['average', 'min', 'max', 'sum', 'p50', 'p95', 'p99'];
const AGGREGATION_LABELS: Record<string, string> = {
  average: 'Среднее',
  min: 'Минимум',
  max: 'Максимум',
  sum: 'Сумма',
  p50: 'p50',
  p95: 'p95',
  p99: 'p99',
};
const IMPACT_MODE_OPTIONS = [
  { value: 'FULL', label: 'Полное' },
  { value: 'PARTIAL', label: 'Частичное' },
  { value: 'OBSERVABILITY_ONLY', label: 'Только наблюдение' },
];
const HARD_GATE_ACTION_OPTIONS = [
  { value: 'block', label: 'Блокировать' },
  { value: 'review', label: 'Ручная проверка' },
  { value: 'fail', label: 'Провалить' },
  { value: 'escalate', label: 'Эскалировать' },
];
const SEVERITY_OPTIONS = [
  { value: 'critical', label: 'Критическая' },
  { value: 'high', label: 'Высокая' },
  { value: 'medium', label: 'Средняя' },
  { value: 'low', label: 'Низкая' },
];
const MISSING_DATA_POLICY_LABELS: Record<string, string> = {
  zero_score: 'Нет данных = 0',
  exclude_and_reweight: 'Исключить и перераспределить веса',
  fail_metric: 'Считать метрику проваленной',
  block_if_hard_gate: 'Блокировать жесткое правило',
};
const BULK_ACTIONS = [
  { value: 'include', label: 'Включить видимые' },
  { value: 'exclude', label: 'Выключить видимые' },
  { value: 'hardGateOn', label: 'Жесткое правило: вкл.' },
  { value: 'hardGateOff', label: 'Жесткое правило: выкл.' },
  { value: 'impactFull', label: 'Влияние: полное' },
  { value: 'impactPartial', label: 'Влияние: частичное' },
  { value: 'impactObserve', label: 'Влияние: наблюдение' },
  { value: 'normalizationOn', label: 'Норм.: вкл.' },
  { value: 'normalizationOff', label: 'Норм.: выкл.' },
];
const STATUS_LABELS: Record<string, string> = {
  draft: 'Черновик',
  published: 'Опубликовано',
  active: 'Активно',
  valid: 'Валидно',
  invalid: 'Невалидно',
  pass: 'Пройдено',
  conditional_pass: 'Условно пройдено',
  warn: 'Предупреждение',
  fail: 'Провалено',
  blocked: 'Заблокировано',
  no_data: 'Нет данных',
};
const FORECAST_LABELS: Record<string, string> = {
  excellent: 'Отлично',
  good: 'Хорошо',
  review: 'Требует внимания',
  risk: 'Риск',
  no_data: 'Нет данных',
};
const POLICY_GAUGE_DANGER_BAND_PERCENT = 20;
const AUDIT_ACTION_LABELS: Record<string, string> = {
  create: 'Создание модели',
  create_version: 'Создание версии',
  update_parameters: 'Обновление параметров',
  update_rules: 'Обновление правил',
  bulk_update_rules: 'Массовое обновление правил',
  publish: 'Публикация',
};
const RUN_TYPE_LABELS: Record<string, string> = {
  validation: 'Валидация',
  simulation: 'Симуляция',
  scorecard: 'Карточка оценки',
};

const WHAT_IF_SIGNAL_LABELS: Record<string, string> = {
  total_tokens: 'Всего токенов',
  error_rate: 'Доля ошибок',
  claim_support_rate: 'Поддержка утверждений',
  grounding_rate: 'Обоснованность',
  requirements_coverage: 'Покрытие требований',
  latency_score: 'Оценка задержки',
  stability_score: 'Стабильность',
  similarity_penalty: 'Штраф за отличие от базового ответа',
  policy_penalty: 'Штраф за нарушение политики',
};
const WHAT_IF_UNIT_LABELS: Record<string, string> = {
  tokens: 'токены',
  token: 'токен',
  count: 'шт.',
  ratio: 'доля',
  ms: 'мс',
  milliseconds: 'мс',
  percent: '%',
};
const WHAT_IF_BASELINE_STATUS_LABELS: Record<string, string> = {
  found: 'найдена',
  available: 'найдена',
  available_without_signals: 'оценка без сигналов',
  signals_only: 'только сигналы',
  no_data: 'нет данных',
  missing: 'нет данных',
  unavailable: 'недоступна',
};
const MODEL_NAME_LABELS: Record<string, string> = {
  'Prod · Customer Support': 'Прод · Поддержка клиентов',
  'Prod · Customer Support v2': 'Прод · Поддержка клиентов v2',
  'Corporate standard v2.3': 'Корпоративный стандарт v2.3',
  'Financial consulting v1.8': 'Финансовый консалтинг v1.8',
  'Support template v1.0': 'Шаблон поддержки v1.0',
  'Corporate policy': 'Корпоративная политика',
};
const PRIORITY_LABELS: Record<string, string> = {
  critical: 'Критично',
  high: 'Высокий',
  medium: 'Средний',
  low: 'Низкий',
  none: 'Нет',
};
const HARD_GATE_REASON_LABELS: Record<string, string> = {
  'Hard gate passed': 'Жесткий порог пройден',
  'Hard gate threshold failed': 'Жесткий порог не выполнен',
  'No data for hard gate metric': 'Нет данных для метрики жесткого порога',
};

const byMetricId = (metrics: MetricDefinitionResponse[]): Record<string, MetricDefinitionResponse> =>
  Object.fromEntries(metrics.map((metric) => [metric.id, metric]));

const totalWeight = (rules: MetricRuleRequest[]): number =>
  rules.filter((rule) => rule.included).reduce((sum, rule) => sum + Number(rule.weightPercent || 0), 0);

const totalGroupWeight = (rules: MetricGroupRuleRequest[]): number =>
  rules.filter((rule) => rule.included).reduce((sum, rule) => sum + Number(rule.weightPercent || 0), 0);

const directionLabel = (direction?: string | null): string => {
  const normalized = direction?.toLowerCase();
  if (normalized === 'higher_is_better') return 'выше лучше';
  if (normalized === 'lower_is_better') return 'ниже лучше';
  if (normalized === 'target_range') return 'целевой диапазон';
  if (normalized === 'boolean_pass') return 'пройдено/провалено';
  return direction ?? '-';
};

const numberValue = (value?: number | null): number | '' => (value === undefined || value === null ? '' : value);
const localizedValue = (value?: string | null, labels: Record<string, string> = STATUS_LABELS): string =>
  value ? labels[value.toLowerCase()] ?? value : '-';
const localizedModelName = (name?: string | null): string => (name ? MODEL_NAME_LABELS[name] ?? name : '-');
const localizedPriority = (priority?: string | null): string => (priority ? PRIORITY_LABELS[priority.toLowerCase()] ?? priority : '-');
const localizedHardGateReason = (reason?: string | null): string | null => (reason ? HARD_GATE_REASON_LABELS[reason] ?? reason : null);
const localizedWhatIfSignal = (code?: string | null, fallback?: string | null): string => {
  if (!code && !fallback) {
    return '-';
  }
  const normalizedCode = code ?? '';
  const normalizedFallback = fallback ?? '';
  return WHAT_IF_SIGNAL_LABELS[normalizedCode] ?? WHAT_IF_SIGNAL_LABELS[normalizedFallback] ?? (normalizedFallback || normalizedCode);
};
const localizedWhatIfUnit = (unit?: string | null): string | null =>
  unit ? WHAT_IF_UNIT_LABELS[unit.toLowerCase()] ?? unit : null;
const localizedBaselineStatus = (status?: string | null): string =>
  status ? WHAT_IF_BASELINE_STATUS_LABELS[status.toLowerCase()] ?? status : '-';

export const EvaluationModelsWorkspace: React.FC<EvaluationModelsWorkspaceProps> = ({
  models,
  versions,
  metrics,
  groupRules = [],
  rules,
  configuration,
  selectedModel,
  selectedVersion,
  validation,
  policyPreview,
  versionCompare,
  isPolicyPreviewLoading = false,
  simulation,
  whatIfSimulation,
  whatIfSignalCatalog = [],
  isWhatIfSignalCatalogLoading = false,
  history,
  isLoading = false,
  errorMessage,
  isMutating = false,
  onSelectModel,
  onToggleModelStarred = () => undefined,
  onSelectVersion,
  onRuleChange,
  onGroupRuleChange = () => undefined,
  onCreateModel,
  onCreateVersion,
  onAddGroup = () => undefined,
  onRemoveGroupRule = () => undefined,
  onMoveGroupRule = () => undefined,
  onReorderGroupRule = () => undefined,
  onAddRule = () => undefined,
  onRemoveRule = () => undefined,
  onMoveRule = () => undefined,
  onReorderRule = () => undefined,
  versionParameters,
  versionParameterErrors = [],
  onVersionParameterChange = () => undefined,
  onSaveVersionParameters = () => undefined,
  onSaveRules,
  onValidate,
  onPublish,
  onRebalanceWeights = () => undefined,
  onCompareVersions = () => undefined,
  onRevertDraft = () => undefined,
  onRefreshPolicyPreview = () => undefined,
  onSimulate,
  onRunWhatIf = () => undefined,
  onBulkRuleUpdate = () => undefined,
  onBulkGroupRuleUpdate = () => undefined,
  simulationInputs = {},
  onSimulationValueChange = () => undefined,
  simulationRunId = '',
  onSimulationRunIdChange = () => undefined,
  collectMissingSimulationValues = false,
  onCollectMissingSimulationValuesChange = () => undefined,
  whatIfSignalInputs = {},
  onWhatIfSignalValueChange = () => undefined,
  onResetWhatIfChanges = () => undefined,
  whatIfScenarioName = '',
  onWhatIfScenarioNameChange = () => undefined,
  saveWhatIfScenario = false,
  onSaveWhatIfScenarioChange = () => undefined,
  whatIfSensitivityPercent = '10',
  onWhatIfSensitivityPercentChange = () => undefined,
  canSimulate = false,
  canRunWhatIf = false,
}) => {
  const [activeTab, setActiveTab] = useState<ModelTab>('metrics');
  const [policySearch, setPolicySearch] = useState('');
  const [profileFilter, setProfileFilter] = useState<'profile' | 'template'>('profile');
  const [metricSearch, setMetricSearch] = useState('');
  const [groupFilter, setGroupFilter] = useState('');
  const [groupToAddId, setGroupToAddId] = useState('');
  const [metricToAddId, setMetricToAddId] = useState('');
  const [bulkGroupAction, setBulkGroupAction] = useState('');
  const [bulkAction, setBulkAction] = useState('');
  const [expandedGroupIds, setExpandedGroupIds] = useState<Set<string>>(() => new Set());
  const [draggedRuleIndex, setDraggedRuleIndex] = useState<number | null>(null);
  const [dragOverRuleIndex, setDragOverRuleIndex] = useState<number | null>(null);

  const modelForPreview = configuration?.model ?? selectedModel ?? null;
  const versionForPreview = configuration?.version ?? selectedVersion ?? null;
  const validationForPreview = validation ?? configuration?.validation ?? null;
  const historyForPreview = history ?? configuration?.historySummary ?? null;
  const latestSimulation = configuration?.latestSimulation ?? null;
  const metricLookup = useMemo(() => byMetricId(metrics), [metrics]);
  const enrichedRuleLookup = useMemo(
    () => new Map((configuration?.rules ?? []).map((rule) => [rule.metricId, rule])),
    [configuration?.rules]
  );
  const enrichedGroupRuleLookup = useMemo(
    () => new Map((configuration?.groupRules ?? []).map((rule) => [rule.groupId, rule])),
    [configuration?.groupRules]
  );
  const groupMetricLookup = useMemo(() => {
    const lookup = new Map<string, MetricDefinitionResponse>();
    metrics.forEach((metric) => {
      if (!lookup.has(metric.groupId)) {
        lookup.set(metric.groupId, metric);
      }
    });
    return lookup;
  }, [metrics]);
  const weight = totalWeight(rules);
  const groupWeight = totalGroupWeight(groupRules);

  const readRuleMeta = (rule: MetricRuleRequest) => {
    const enriched = enrichedRuleLookup.get(rule.metricId);
    const metric = metricLookup[rule.metricId];
    return {
      code: enriched?.metricCode ?? metric?.code ?? rule.metricId,
      name: enriched?.metricName ?? metric?.name ?? rule.metricId,
      description: enriched?.metricDescription ?? metric?.description ?? '',
      unit: enriched?.metricUnit ?? metric?.unit ?? '',
      direction: enriched?.metricDirection ?? metric?.direction,
      groupName: enriched?.groupName ?? metric?.groupName ?? '-',
      groupCode: enriched?.groupCode ?? metric?.groupCode ?? '',
      groupColor: enriched?.groupColor ?? undefined,
      sourceType: enriched?.sourceType ?? metric?.sourceType ?? '',
      normalization: rule.normalizationOverride ?? enriched?.normalization ?? metric?.normalization ?? '-',
      defaultAggregation: enriched?.defaultAggregation ?? metric?.defaultAggregation ?? rule.aggregation,
    };
  };

  const readGroupMeta = (rule: MetricGroupRuleRequest) => {
    const enriched = enrichedGroupRuleLookup.get(rule.groupId);
    const metric = groupMetricLookup.get(rule.groupId);
    const groupCode = enriched?.groupCode ?? metric?.groupCode ?? rule.groupId;
    const groupName = enriched?.groupName ?? metric?.groupName ?? groupCode;
    return {
      code: groupCode,
      name: groupName,
      description: enriched?.groupDescription ?? metric?.description ?? '',
      color: enriched?.groupColor ?? undefined,
      icon: enriched?.groupIcon ?? undefined,
      defaultAggregation: metric?.defaultAggregation ?? rule.aggregation,
    };
  };

  const normalizedSearch = metricSearch.trim().toLowerCase();
  const groupOptions = useMemo(() => {
    const groups = new Map<string, string>();
    metrics.forEach((metric) => {
      const key = metric.groupCode || metric.groupId;
      if (key) {
        groups.set(key, metric.groupName || key);
      }
    });
    return Array.from(groups, ([value, label]) => ({ value, label }))
      .sort((left, right) => left.label.localeCompare(right.label, 'ru'));
  }, [metrics]);
  const availableMetrics = useMemo(() => {
    const existingMetricIds = new Set(rules.map((rule) => rule.metricId));
    return metrics
      .filter((metric) => metric.active && !existingMetricIds.has(metric.id))
      .sort((left, right) => left.name.localeCompare(right.name, 'ru'));
  }, [metrics, rules]);
  const availableGroups = useMemo(() => {
    const existingGroupIds = new Set(groupRules.map((rule) => rule.groupId));
    const groups = new Map<string, MetricDefinitionResponse>();
    metrics
      .filter((metric) => metric.active && !existingGroupIds.has(metric.groupId))
      .forEach((metric) => {
        if (!groups.has(metric.groupId)) {
          groups.set(metric.groupId, metric);
        }
      });
    return Array.from(groups.values()).sort((left, right) => left.groupName.localeCompare(right.groupName, 'ru'));
  }, [groupRules, metrics]);
  const selectedGroupToAddId = groupToAddId || availableGroups[0]?.groupId || '';
  const selectedMetricToAddId = metricToAddId || availableMetrics[0]?.id || '';
  const versionIsImmutable = versionForPreview?.status?.toLowerCase() === 'published';
  const canEditRules = Boolean(versionForPreview) && !versionIsImmutable && !isMutating;
  const canDragRules = canEditRules && rules.length > 1;

  const clearRuleDragState = () => {
    setDraggedRuleIndex(null);
    setDragOverRuleIndex(null);
  };

  useEffect(() => {
    if (draggedRuleIndex === null) {
      return undefined;
    }
    window.addEventListener('mouseup', clearRuleDragState);
    return () => window.removeEventListener('mouseup', clearRuleDragState);
  }, [draggedRuleIndex]);

  const handleRuleMouseDown = (event: React.MouseEvent<HTMLElement>, index: number, enabled = canDragRules) => {
    if (!enabled || event.button !== 0) {
      return;
    }
    const target = event.target as HTMLElement;
    if (target.closest('button, input, select, textarea, label, a')) {
      return;
    }
    event.preventDefault();
    setDraggedRuleIndex(index);
    setDragOverRuleIndex(index);
  };

  const handleRuleMouseEnter = (index: number) => {
    if (draggedRuleIndex !== null) {
      setDragOverRuleIndex(index);
    }
  };

  const handleRuleMouseUp = (event: React.MouseEvent<HTMLElement>, targetIndex: number) => {
    if (draggedRuleIndex === null) {
      return;
    }
    event.preventDefault();
    const sourceIndex = draggedRuleIndex;
    clearRuleDragState();
    if (sourceIndex === null || sourceIndex === targetIndex || sourceIndex < 0 || sourceIndex >= rules.length) {
      return;
    }
    onReorderRule(sourceIndex, targetIndex);
  };

  const visibleRules = rules
    .map((rule, index) => ({ rule, index }))
    .filter(({ rule }) => (activeTab === 'hardGates' ? rule.hardGate : true))
    .filter(({ rule }) => {
      if (!groupFilter) {
        return true;
      }
      const meta = readRuleMeta(rule);
      return meta.groupCode === groupFilter || rule.groupId === groupFilter;
    })
    .filter(({ rule }) => {
      if (!normalizedSearch) {
        return true;
      }
      const meta = readRuleMeta(rule);
      return [meta.name, meta.code, meta.description, meta.groupName, meta.normalization, rule.aggregation]
        .filter(Boolean)
        .some((value) => String(value).toLowerCase().includes(normalizedSearch));
    });

  const visibleGroupRules = groupRules
    .map((rule, index) => ({ rule, index }))
    .filter(({ rule }) => (activeTab === 'hardGates' ? rule.hardGate : true))
    .filter(({ rule }) => {
      if (!groupFilter) {
        return true;
      }
      const meta = readGroupMeta(rule);
      return meta.code === groupFilter || rule.groupId === groupFilter;
    })
    .filter(({ rule }) => {
      if (!normalizedSearch) {
        return true;
      }
      const meta = readGroupMeta(rule);
      return [meta.name, meta.code, meta.description, rule.aggregation]
        .filter(Boolean)
        .some((value) => String(value).toLowerCase().includes(normalizedSearch));
    });

  const normalizedPolicySearch = policySearch.trim().toLowerCase();
  const filteredPolicyModels = models
    .filter((model) => (profileFilter === 'template' ? model.profileKind === 'template' : model.profileKind !== 'template'))
    .filter((model) => {
      if (!normalizedPolicySearch) {
        return true;
      }
      return [model.name, model.description, model.status, model.applicabilityScope, model.responseLanguage]
        .filter(Boolean)
        .some((value) => String(value).toLowerCase().includes(normalizedPolicySearch));
    });
  const activePolicyModels = filteredPolicyModels.filter((model) => !model.archivedAt);
  const archivedPolicyModels = filteredPolicyModels.filter((model) => model.archivedAt);

  const handleGroupRowClick = (event: React.MouseEvent<HTMLTableRowElement>, groupId: string) => {
    const target = event.target as HTMLElement;
    if (target.closest('button, input, select, textarea, label, a')) {
      return;
    }
    toggleGroupExpanded(groupId);
  };

  const visibleMetricIds = visibleRules.map(({ rule }) => rule.metricId);
  const visibleGroupIds = visibleGroupRules.map(({ rule }) => rule.groupId);
  const applyBulkAction = () => {
    if (!bulkAction || !visibleMetricIds.length) {
      return;
    }
    const patchByAction: Record<string, Parameters<NonNullable<EvaluationModelsWorkspaceProps['onBulkRuleUpdate']>>[1]> = {
      include: { included: true },
      exclude: { included: false },
      hardGateOn: { hardGate: true },
      hardGateOff: { hardGate: false },
      impactFull: { impactMode: 'FULL' },
      impactPartial: { impactMode: 'PARTIAL' },
      impactObserve: { impactMode: 'OBSERVABILITY_ONLY' },
      normalizationOn: { normalizationEnabled: true },
      normalizationOff: { normalizationEnabled: false },
    };
    onBulkRuleUpdate(visibleMetricIds, patchByAction[bulkAction] ?? {});
  };

  const applyGroupBulkAction = () => {
    if (!bulkGroupAction || !visibleGroupIds.length) {
      return;
    }
    const patchByAction: Record<string, Parameters<NonNullable<EvaluationModelsWorkspaceProps['onBulkGroupRuleUpdate']>>[1]> = {
      include: { included: true },
      exclude: { included: false },
      hardGateOn: { hardGate: true },
      hardGateOff: { hardGate: false },
      impactFull: { impactMode: 'FULL' },
      impactPartial: { impactMode: 'PARTIAL' },
      impactObserve: { impactMode: 'OBSERVABILITY_ONLY' },
      normalizationOn: { normalizationEnabled: true },
      normalizationOff: { normalizationEnabled: false },
    };
    onBulkGroupRuleUpdate(visibleGroupIds, patchByAction[bulkGroupAction] ?? {});
  };

  const toggleGroupExpanded = (groupId: string) => {
    setExpandedGroupIds((current) => {
      const next = new Set(current);
      if (next.has(groupId)) {
        next.delete(groupId);
      } else {
        next.add(groupId);
      }
      return next;
    });
  };

  const groupValidationMessages = (rule: MetricGroupRuleRequest, meta: ReturnType<typeof readGroupMeta>) => {
    const markers = [rule.groupId, meta.code, meta.name].filter(Boolean).map((value) => String(value));
    const includesMarker = (message: string) => markers.some((marker) => marker && message.includes(marker));
    return {
      errors: (validationForPreview?.errors ?? []).filter(includesMarker),
      warnings: (validationForPreview?.warnings ?? []).filter(includesMarker),
    };
  };

  const configuredFormula = configuration?.formulaPreview?.expression ?? versionForPreview?.formula;
  const formulaExpression =
    configuredFormula && configuredFormula.trim().toLowerCase() !== 'weighted_sum'
      ? configuredFormula
      : 'Итоговый балл = Σ(весᵢ × баллᵢ)';

  const metricWeightGroups = Array.from(
    rules
      .filter((rule) => rule.included)
      .reduce((groups, rule) => {
        const meta = readRuleMeta(rule);
        const groupKey = meta.groupCode || rule.groupId || 'ungrouped';
        const current = groups.get(groupKey) ?? {
          groupId: rule.groupId,
          groupCode: meta.groupCode,
          groupName: meta.groupName,
          groupColor: meta.groupColor,
          groupIcon: null,
          weightPercent: 0,
          metrics: [] as Array<{
            metricId: string;
            metricCode?: string | null;
            metricName?: string | null;
            weightPercent: number;
            hardGate: boolean;
            included: boolean;
          }>,
        };
        current.weightPercent += Number(rule.weightPercent || 0);
        current.metrics.push({
          metricId: rule.metricId,
          metricCode: meta.code,
          metricName: meta.name,
          weightPercent: Number(rule.weightPercent || 0),
          hardGate: rule.hardGate,
          included: rule.included,
        });
        groups.set(groupKey, current);
        return groups;
      }, new Map<string, {
        groupId?: string | null;
        groupCode?: string | null;
        groupName?: string | null;
        groupColor?: string | null;
        groupIcon?: string | null;
        weightPercent: number;
        metrics: Array<{
          metricId: string;
          metricCode?: string | null;
          metricName?: string | null;
          weightPercent: number;
          hardGate: boolean;
          included: boolean;
        }>;
      }>())
      .values()
  );
  const localWeightGroups = groupRules.length
    ? groupRules
        .filter((groupRule) => groupRule.included)
        .map((groupRule) => {
          const meta = readGroupMeta(groupRule);
          return {
            groupId: groupRule.groupId,
            groupCode: meta.code,
            groupName: meta.name,
            groupColor: meta.color,
            groupIcon: meta.icon,
            weightPercent: Number(groupRule.weightPercent || 0),
            metrics: rules
              .filter((rule) => rule.groupId === groupRule.groupId)
              .map((rule) => {
                const metricMeta = readRuleMeta(rule);
                return {
                  metricId: rule.metricId,
                  metricCode: metricMeta.code,
                  metricName: metricMeta.name,
                  weightPercent: Number(rule.weightPercent || 0),
                  hardGate: rule.hardGate,
                  included: rule.included,
                };
              }),
          };
        })
    : metricWeightGroups;
  const usesConfigurationWeightTree = Boolean(configuration?.weightTree?.groups?.length && !groupRules.length);
  const previewWeightGroups = usesConfigurationWeightTree ? configuration?.weightTree?.groups ?? [] : localWeightGroups;
  const previewWeight = usesConfigurationWeightTree
    ? configuration?.weightTree?.totalWeightPercent ?? 0
    : groupRules.length
      ? groupWeight
      : weight;
  const formulaDescription = usesConfigurationWeightTree
    ? configuration?.formulaPreview?.description
    : groupRules.length
      ? `Двухуровневый расчет по ${groupRules.filter((rule) => rule.included).length} включенным группам и ${rules.filter((rule) => rule.included).length} метрикам внутри групп. Серверная часть возвращает балл 0..100, интерфейс показывает долю от 100.`
      : `Взвешенная сумма по ${rules.filter((rule) => rule.included).length} включенным метрикам. Серверная часть возвращает балл 0..100, интерфейс показывает долю от 100.`;
  const simulationScore = simulation?.totalScoreRatio ?? (simulation?.totalScore == null ? latestSimulation?.totalScoreRatio : simulation.totalScore / 100);
  const simulationVerdict = simulation?.verdict ?? latestSimulation?.verdict ?? latestSimulation?.status ?? null;
  const forecastScore = policyPreview?.forecastScore ?? null;
  const forecastPercent = forecastScore == null ? 0 : Math.max(0, Math.min(100, forecastScore));
  const policyGaugeDangerPercent = Math.min(forecastPercent, POLICY_GAUGE_DANGER_BAND_PERCENT);
  const forecastTone = policyPreview?.forecastLabel ?? 'no_data';
  const forecastLabel = FORECAST_LABELS[forecastTone] ?? forecastTone ?? 'Нет данных';
  const forecastToneClass = forecastTone === 'excellent' || forecastTone === 'good'
    ? styles.policyForecastMetaPositive
    : forecastTone === 'review'
      ? styles.policyForecastMetaWarning
      : forecastTone === 'risk'
        ? styles.policyForecastMetaDanger
        : styles.policyForecastMetaNeutral;
  const scoreRangeText = policyPreview?.scoreRange?.min != null && policyPreview.scoreRange.max != null
    ? `${formatScore(policyPreview.scoreRange.min, 0)} - ${formatScore(policyPreview.scoreRange.max, 0)}`
    : '-';
  const impactRows = [
    { label: 'Общий балл', value: policyPreview?.impact?.scoreDelta, suffix: '' },
    { label: 'Проходной порог', value: policyPreview?.impact?.passThresholdDelta, suffix: '' },
    { label: 'Доля проходов', value: policyPreview?.impact?.passRateDelta, suffix: '%' },
  ];
  const histogramMax = Math.max(1, ...(policyPreview?.histogram ?? []).map((bucket) => bucket.count));
  const whatIfEditableSignals = whatIfSimulation?.signals?.filter((signal) => signal.editable) ?? [];
  const whatIfCatalogRows = [...whatIfSignalCatalog]
    .filter((signal) => signal.code && (signal.signalType ?? 'raw').toLowerCase() === 'raw')
    .filter((signal) => (signal.status ?? 'active').toLowerCase() !== 'archived')
    .sort((left, right) => {
      const requiredRank = Number(right.required) - Number(left.required);
      if (requiredRank !== 0) {
        return requiredRank;
      }
      const usageRank = (right.usedInMetricsCount ?? 0) - (left.usedInMetricsCount ?? 0);
      if (usageRank !== 0) {
        return usageRank;
      }
      return (left.displayName ?? left.code).localeCompare(right.displayName ?? right.code, 'ru');
    })
    .slice(0, 20)
    .map((signal) => ({
      code: signal.code,
      label: localizedWhatIfSignal(signal.code, signal.displayName),
      unit: localizedWhatIfUnit(signal.unit) ?? '',
      minValue: 0,
      maxValue: signal.code.includes('latency') ? 20000 : signal.code.includes('token') ? 10000 : signal.code.includes('count') ? 20 : 1,
      step: signal.code.endsWith('_flag') ? 1 : signal.code.includes('count') || signal.code.includes('token') ? 1 : 0.01,
      precision: signal.code.includes('count') || signal.code.includes('token') || signal.code.endsWith('_flag') ? 0 : 2,
      inputType: signal.code.endsWith('_flag') ? 'segmented' : 'slider',
      options: signal.code.endsWith('_flag') ? [{ value: '0', label: 'Нет' }, { value: '1', label: 'Да' }] : [],
      description: signal.description ?? null,
      currentValue: null,
      simulatedValue: null,
    }));
  const whatIfSignalRows = whatIfEditableSignals.length
    ? whatIfEditableSignals.map((signal) => ({
        code: signal.signalCode,
        label: localizedWhatIfSignal(signal.signalCode, signal.displayName),
        unit: localizedWhatIfUnit(signal.unit) ?? '',
        minValue: signal.minValue ?? 0,
        maxValue: signal.maxValue ?? undefined,
        step: signal.step ?? undefined,
        precision: signal.precision ?? undefined,
        inputType: signal.inputType ?? 'slider',
        options: signal.options ?? [],
        description: signal.description ?? null,
        currentValue: signal.currentValue ?? null,
        simulatedValue: signal.simulatedValue ?? null,
      }))
    : whatIfCatalogRows;
  const whatIfScore = whatIfSimulation?.totalScore ?? null;
  const whatIfScoreDelta = whatIfSimulation?.scoreDelta ?? null;
  const whatIfDecisionMessage =
    whatIfSimulation?.decisionSummary?.message ??
    whatIfSimulation?.decisionSummary?.blockingReason ??
    (whatIfSimulation?.baselineStatus ? `Базовая линия: ${localizedBaselineStatus(whatIfSimulation.baselineStatus)}` : null) ??
    null;
  const formatWhatIfValue = (value?: number | null, unit?: string | null) => {
    if (value === undefined || value === null || Number.isNaN(value)) {
      return '-';
    }
    const suffix = unit ? ` ${localizedWhatIfUnit(unit) ?? unit}` : '';
    return `${Math.abs(value) >= 100 ? formatScore(value, 0) : formatScore(value, 3)}${suffix}`;
  };
  const formatWhatIfDelta = (value?: number | null) => {
    if (value === undefined || value === null || Number.isNaN(value)) {
      return '-';
    }
    return `${value > 0 ? '+' : ''}${formatScore(value, 2)}`;
  };
  const parametersDraft = versionParameters ?? {
    formula: versionForPreview?.formula ?? 'weighted_sum',
    verdictPassThreshold: String(configuration?.version?.verdictPassThreshold ?? selectedVersion?.verdictPassThreshold ?? 80),
    verdictWarnThreshold: String(configuration?.version?.verdictWarnThreshold ?? selectedVersion?.verdictWarnThreshold ?? 60),
    verdictFailThreshold: String(configuration?.version?.verdictFailThreshold ?? selectedVersion?.verdictFailThreshold ?? 40),
    normalizationEnabled: configuration?.scoringSettings?.normalizationEnabled ?? selectedVersion?.scoringSettings?.normalizationEnabled ?? true,
    weightingEnabled: configuration?.scoringSettings?.weightingEnabled ?? selectedVersion?.scoringSettings?.weightingEnabled ?? true,
    missingDataPolicy: configuration?.scoringSettings?.missingDataPolicy ?? selectedVersion?.scoringSettings?.missingDataPolicy ?? 'zero_score',
    roundingScale: String(configuration?.scoringSettings?.roundingScale ?? selectedVersion?.scoringSettings?.roundingScale ?? 2),
    partialImpactFactor: String(configuration?.scoringSettings?.partialImpactFactor ?? selectedVersion?.scoringSettings?.partialImpactFactor ?? 0.5),
    updatedBy: '',
  };
  const canEditParameters = canEditRules;

  if (isLoading && models.length === 0) {
    return <div className={styles.loadingState}>Загружаем политики...</div>;
  }

  if (errorMessage) {
    return <div className={styles.errorState}>Не удалось загрузить политики: {errorMessage}</div>;
  }

  return (
    <div className={styles.modelConfigWorkspace}>
      <section className={styles.modelConfigHeader}>
        <div className={styles.modelConfigTitleBlock}>
          <div className={styles.breadcrumbs} aria-label="Навигация">
            <span>Оценка и качество</span>
            <ChevronRight size={14} />
            <span>Политики</span>
            {modelForPreview ? (
              <>
                <ChevronRight size={14} />
                <strong>{localizedModelName(modelForPreview.name)}</strong>
              </>
            ) : null}
          </div>
          <div className={styles.modelConfigTitleRow}>
            <h2 className={styles.modelConfigTitle}>Политика: {localizedModelName(modelForPreview?.name) || 'не выбрана'}</h2>
            {versionForPreview ? <StatusPill value={versionForPreview.status} /> : null}
          </div>
          <p className={styles.pageSubtitle}>
          Настройка весов, порогов, нормализации и жестких правил для итоговой оценки ИИ-агента.
          </p>
        </div>

        <div className={styles.modelConfigActions}>
          <span className={styles.saveState}>
            <CheckCircle2 size={15} />
            {versionForPreview?.updatedAt ? `Сохранено ${formatDateTime(versionForPreview.updatedAt)}` : 'Ожидает выбора версии'}
          </span>
          <button type="button" className={styles.secondaryButton} onClick={onValidate} disabled={!versionForPreview || isMutating}>
            <ShieldCheck size={16} />
            Валидация
          </button>
          <button type="button" className={styles.secondaryButton} onClick={onCompareVersions} disabled={!versionForPreview || isMutating}>
            <GitCompareArrows size={16} />
            Сравнить версии
          </button>
          <button type="button" className={styles.secondaryButton} onClick={onRevertDraft} disabled={!canEditParameters || !versionForPreview?.sourceVersionId}>
            <RotateCcw size={16} />
            Отменить изменения
          </button>
          <button type="button" className={styles.secondaryButton} onClick={onSaveRules} disabled={!canEditParameters}>
            <Save size={16} />
            Сохранить
          </button>
          <button type="button" className={styles.primaryButton} onClick={onPublish} disabled={!canEditParameters}>
            <Rocket size={16} />
            Сохранить и опубликовать
          </button>
        </div>
      </section>

      <section className={styles.modelSelectorBar}>
        <label className={styles.compactSelect}>
          Политика
          <select value={selectedModel?.id ?? ''} onChange={(event) => onSelectModel(event.target.value)}>
            {models.map((model) => (
              <option key={model.id} value={model.id}>
                {localizedModelName(model.name)}
              </option>
            ))}
          </select>
        </label>
        <label className={styles.compactSelect}>
          Версия
          <select
            value={selectedVersion?.id ?? ''}
            onChange={(event) => onSelectVersion(event.target.value)}
            disabled={!selectedModel}
          >
            <option value="">Выберите версию</option>
            {versions.map((version) => (
              <option key={version.id} value={version.id}>
                {version.version} / {localizedValue(version.status)}
              </option>
            ))}
          </select>
        </label>
        <div className={styles.modelSelectorActions}>
          <button type="button" className={styles.secondaryButton} onClick={onCreateModel} disabled={isMutating}>
            <Plus size={16} />
            Новая политика
          </button>
          <button type="button" className={styles.secondaryButton} onClick={onCreateVersion} disabled={!selectedModel || isMutating}>
            <Plus size={16} />
            Черновая версия
          </button>
        </div>
      </section>

      <nav className={styles.modelTabs} aria-label="Разделы конфигурации модели">
        {MODEL_TABS.map((tab) => (
          <button
            type="button"
            key={tab.id}
            className={`${styles.tabButton} ${activeTab === tab.id ? styles.tabButtonActive : ''}`}
            onClick={() => setActiveTab(tab.id)}
          >
            {tab.label}
          </button>
        ))}
      </nav>

      <div className={styles.modelConfigLayout}>
        <aside className={styles.policyProfilesRail}>
          <div className={styles.policyRailHeader}>
            <h3>Профили и шаблоны</h3>
            <button type="button" className={styles.iconButton} onClick={onCreateModel} disabled={isMutating} title="Добавить политику" aria-label="Добавить политику">
              <Plus size={16} />
            </button>
          </div>
          <label className={styles.policySearchBox}>
            <Search size={15} />
            <input
              type="search"
              value={policySearch}
              placeholder="Поиск профилей..."
              onChange={(event) => setPolicySearch(event.target.value)}
            />
          </label>
          <div className={styles.policySegmented} role="tablist" aria-label="Тип профилей">
            <button
              type="button"
              className={profileFilter === 'profile' ? styles.policySegmentedActive : ''}
              onClick={() => setProfileFilter('profile')}
            >
              Профили
            </button>
            <button
              type="button"
              className={profileFilter === 'template' ? styles.policySegmentedActive : ''}
              onClick={() => setProfileFilter('template')}
            >
              Шаблоны
            </button>
          </div>
          <div className={styles.policyRailList}>
            {activePolicyModels.map((model) => (
              <div
                key={model.id}
                className={`${styles.policyRailItem} ${model.id === selectedModel?.id ? styles.policyRailItemActive : ''}`}
              >
                <button type="button" className={styles.policyRailSelect} onClick={() => onSelectModel(model.id)}>
                  <span>
                    <strong>{localizedModelName(model.name)}</strong>
                    <small>
                      <i className={styles.statusDot} />
                      {localizedValue(model.status)}{model.responseLanguage ? ` · ${model.responseLanguage}` : ''}
                    </small>
                  </span>
                </button>
                <button
                  type="button"
                  className={styles.policyStarButton}
                  aria-label={model.starred ? 'Убрать из избранного' : 'Добавить в избранное'}
                  aria-pressed={Boolean(model.starred)}
                  title={model.starred ? 'Убрать из избранного' : 'Добавить в избранное'}
                  disabled={isMutating}
                  onClick={() => onToggleModelStarred(model)}
                >
                  {model.starred ? '★' : '☆'}
                </button>
              </div>
            ))}
            {archivedPolicyModels.length ? <div className={styles.policyRailDivider}>Устаревшие</div> : null}
            {archivedPolicyModels.map((model) => (
              <button
                type="button"
                key={model.id}
                className={styles.policyRailItem}
                onClick={() => onSelectModel(model.id)}
              >
                <span>
                  <strong>{localizedModelName(model.name)}</strong>
                  <small>Архив</small>
                </span>
              </button>
            ))}
            {!filteredPolicyModels.length ? <div className={styles.emptyInline}>Политики не найдены.</div> : null}
          </div>
        </aside>

        <main className={`${styles.modelRulesSurface} ${activeTab === 'metrics' ? styles.modelRulesSurfaceCompact : ''}`}>
          {activeTab === 'parameters' ? (
            <form
              className={styles.parameterForm}
              onSubmit={(event) => {
                event.preventDefault();
                onSaveVersionParameters();
              }}
            >
              <div className={styles.parameterGrid}>
                <label className={styles.parameterTile}>
                  <span>Формула</span>
                  <select
                    className={styles.tableSelect}
                    value={parametersDraft.formula}
                    onChange={(event) => onVersionParameterChange({ formula: event.target.value })}
                    disabled={!canEditParameters}
                  >
                    <option value="weighted_sum">Взвешенная сумма</option>
                  </select>
                </label>
                <div className={styles.parameterTile}>
                  <span>Сумма весов</span>
                  <strong>{formatPercent(weight, 0)}</strong>
                </div>
                <div className={styles.parameterTile}>
                  <span>Статус версии</span>
                  <strong>{localizedValue(versionForPreview?.status)}</strong>
                </div>
                <div className={styles.parameterTile}>
                  <span>Обновлена</span>
                  <strong>{formatDateTime(versionForPreview?.updatedAt)}</strong>
                </div>
                <label className={styles.parameterTile}>
                  <span>Порог прохождения</span>
                  <input
                    className={styles.numericInput}
                    type="number"
                    min="0"
                    max="100"
                    step="0.01"
                    value={parametersDraft.verdictPassThreshold}
                    onChange={(event) => onVersionParameterChange({ verdictPassThreshold: event.target.value })}
                    disabled={!canEditParameters}
                  />
                </label>
                <label className={styles.parameterTile}>
                  <span>Порог предупреждения</span>
                  <input
                    className={styles.numericInput}
                    type="number"
                    min="0"
                    max="100"
                    step="0.01"
                    value={parametersDraft.verdictWarnThreshold}
                    onChange={(event) => onVersionParameterChange({ verdictWarnThreshold: event.target.value })}
                    disabled={!canEditParameters}
                  />
                </label>
                <label className={styles.parameterTile}>
                  <span>Критический порог</span>
                  <input
                    className={styles.numericInput}
                    type="number"
                    min="0"
                    max="100"
                    step="0.01"
                    value={parametersDraft.verdictFailThreshold}
                    onChange={(event) => onVersionParameterChange({ verdictFailThreshold: event.target.value })}
                    disabled={!canEditParameters}
                  />
                </label>
                <label className={styles.parameterTile}>
                  <span>Пропуски данных</span>
                  <select
                    className={styles.tableSelect}
                    value={parametersDraft.missingDataPolicy}
                    onChange={(event) => onVersionParameterChange({ missingDataPolicy: event.target.value })}
                    disabled={!canEditParameters}
                  >
                    {Object.entries(MISSING_DATA_POLICY_LABELS).map(([value, label]) => (
                      <option key={value} value={value}>
                        {label}
                      </option>
                    ))}
                  </select>
                </label>
                <label className={styles.parameterTile}>
                  <span>Знаков округления</span>
                  <input
                    className={styles.numericInput}
                    type="number"
                    min="0"
                    max="6"
                    step="1"
                    value={parametersDraft.roundingScale}
                    onChange={(event) => onVersionParameterChange({ roundingScale: event.target.value })}
                    disabled={!canEditParameters}
                  />
                </label>
                <label className={styles.parameterTile}>
                  <span>Коэффициент частичного влияния</span>
                  <input
                    className={styles.numericInput}
                    type="number"
                    min="0"
                    max="1"
                    step="0.05"
                    value={parametersDraft.partialImpactFactor}
                    onChange={(event) => onVersionParameterChange({ partialImpactFactor: event.target.value })}
                    disabled={!canEditParameters}
                  />
                </label>
                <label className={styles.parameterTile}>
                  <span>Нормализация</span>
                  <input
                    type="checkbox"
                    checked={parametersDraft.normalizationEnabled}
                    onChange={(event) => onVersionParameterChange({ normalizationEnabled: event.target.checked })}
                    disabled={!canEditParameters}
                  />
                </label>
                <label className={styles.parameterTile}>
                  <span>Учет весов</span>
                  <input
                    type="checkbox"
                    checked={parametersDraft.weightingEnabled}
                    onChange={(event) => onVersionParameterChange({ weightingEnabled: event.target.checked })}
                    disabled={!canEditParameters}
                  />
                </label>
                <label className={styles.parameterTile}>
                  <span>Автор изменений</span>
                  <input
                    className={styles.numericInput}
                    type="text"
                    value={parametersDraft.updatedBy}
                    onChange={(event) => onVersionParameterChange({ updatedBy: event.target.value })}
                    disabled={!canEditParameters}
                  />
                </label>
              </div>
              {versionParameterErrors.length ? (
                <div className={styles.parameterValidation}>
                  {versionParameterErrors.map((error) => (
                    <span key={error}>{error}</span>
                  ))}
                </div>
              ) : null}
              <div className={styles.parameterActions}>
                <button type="button" className={styles.secondaryButton} onClick={onValidate} disabled={!versionForPreview || isMutating}>
                  <ShieldCheck size={16} />
                  Валидация
                </button>
                <button type="submit" className={styles.primaryButton} disabled={!canEditParameters || versionParameterErrors.length > 0}>
                  <Save size={16} />
                  Сохранить параметры
                </button>
              </div>
            </form>
          ) : activeTab === 'history' ? (
            <div className={styles.eventList}>
              {(historyForPreview?.auditEvents ?? []).map((event) => (
                <article className={styles.eventCard} key={event.id}>
                  <div className={styles.eventHeader}>
                    <span className={styles.insightTitle}>{localizedValue(event.action, AUDIT_ACTION_LABELS)}</span>
                    <StatusPill value={event.actor} />
                  </div>
                  <div className={styles.insightDescription}>{formatDateTime(event.createdAt)}</div>
                </article>
              ))}
              {(historyForPreview?.runs ?? []).map((run) => (
                <article className={styles.formulaBox} key={run.id}>
                  {localizedValue(run.runType, RUN_TYPE_LABELS)}: {localizedValue(run.status)} · {run.totalScore ? formatScore(run.totalScore, 1) : formatPercent(run.totalWeightPercent, 0)}
                </article>
              ))}
              {!historyForPreview?.auditEvents?.length && !historyForPreview?.runs?.length ? (
                <div className={styles.emptyState}>История появится после валидации, симуляции, публикации или применения.</div>
              ) : null}
            </div>
          ) : (
            <>
              <div className={styles.rulesToolbar}>
                <div>
                  <div className={styles.rulesToolbarTitle}>
                    <SlidersHorizontal size={16} />
                    {activeTab === 'hardGates' ? 'Жесткие правила' : activeTab === 'normalization' ? 'Нормализация и агрегация' : 'Метрики модели'}
                  </div>
                  <span className={styles.rulesCount}>
                    {groupRules.length
                      ? `${visibleGroupRules.length} групп · ${visibleRules.length} метрик · ${formatPercent(groupWeight, 0)} веса включено`
                      : `${visibleRules.length} правил · ${formatPercent(weight, 0)} веса включено`}
                  </span>
                </div>
                <div className={styles.modelRuleActions}>
                  <button type="button" className={styles.secondaryButton} onClick={onSimulate} disabled={!versionForPreview || !canSimulate || isMutating}>
                    <FlaskConical size={16} />
                    Симуляция
                  </button>
                </div>
              </div>

              <div className={styles.ruleControlBar}>
                <label className={styles.searchControl}>
                  <Search size={15} />
                  <input
                    type="search"
                    value={metricSearch}
                    placeholder="Поиск метрик..."
                    onChange={(event) => setMetricSearch(event.target.value)}
                  />
                </label>
                <label className={styles.compactSelect}>
                  Группа
                  <select value={groupFilter} onChange={(event) => setGroupFilter(event.target.value)}>
                    <option value="">Все группы</option>
                    {groupOptions.map((group) => (
                      <option key={group.value} value={group.value}>
                        {group.label}
                      </option>
                    ))}
                  </select>
                </label>
                <label className={styles.compactSelect}>
                  Добавить
                  <select
                    value={selectedMetricToAddId}
                    onChange={(event) => setMetricToAddId(event.target.value)}
                    disabled={!availableMetrics.length || !canEditRules}
                  >
                    {!availableMetrics.length ? <option value="">Все метрики добавлены</option> : null}
                    {availableMetrics.map((metric) => (
                      <option key={metric.id} value={metric.id}>
                        {metric.name}
                      </option>
                    ))}
                  </select>
                </label>
                <label className={styles.compactSelect}>
                  Массово
                  <select value={bulkAction} onChange={(event) => setBulkAction(event.target.value)} disabled={!canEditRules}>
                    <option value="">Выберите действие</option>
                    {BULK_ACTIONS.map((action) => (
                      <option key={action.value} value={action.value}>
                        {action.label}
                      </option>
                    ))}
                  </select>
                </label>
                <button
                  type="button"
                  className={styles.secondaryButton}
                  onClick={applyBulkAction}
                  disabled={!bulkAction || !visibleMetricIds.length || !canEditRules}
                >
                  <SlidersHorizontal size={16} />
                  Применить
                </button>
                <button
                  type="button"
                  className={styles.secondaryButton}
                  onClick={() => {
                    if (selectedMetricToAddId) {
                      onAddRule(selectedMetricToAddId);
                      setMetricToAddId('');
                    }
                  }}
                  disabled={!selectedMetricToAddId || !canEditRules}
                >
                  <Plus size={16} />
                  Добавить метрику
                </button>
              </div>

              <section className={styles.groupRulesPanel}>
                <div className={styles.groupRulesHeader}>
                  <div>
                    <div className={styles.rulesToolbarTitle}>
                      <SlidersHorizontal size={16} />
                      Группы метрик
                    </div>
                    <span className={styles.rulesCount}>
                      {visibleGroupRules.length} групп · {formatPercent(groupWeight, 0)} веса включено
                    </span>
                  </div>
                  <div className={styles.modelRuleActions}>
                    <label className={styles.compactSelect}>
                      Добавить группу
                      <select
                        value={selectedGroupToAddId}
                        onChange={(event) => setGroupToAddId(event.target.value)}
                        disabled={!availableGroups.length || !canEditRules}
                      >
                        {!availableGroups.length ? <option value="">Все группы добавлены</option> : null}
                        {availableGroups.map((metric) => (
                          <option key={metric.groupId} value={metric.groupId}>
                            {metric.groupName}
                          </option>
                        ))}
                      </select>
                    </label>
                    <button
                      type="button"
                      className={styles.secondaryButton}
                      onClick={() => {
                        if (selectedGroupToAddId) {
                          onAddGroup(selectedGroupToAddId);
                          setGroupToAddId('');
                          setExpandedGroupIds((current) => new Set(current).add(selectedGroupToAddId));
                        }
                      }}
                      disabled={!selectedGroupToAddId || !canEditRules}
                    >
                      <Plus size={16} />
                      Добавить группу метрик
                    </button>
                    <label className={styles.compactSelect}>
                      Массово по группам
                      <select value={bulkGroupAction} onChange={(event) => setBulkGroupAction(event.target.value)} disabled={!canEditRules}>
                        <option value="">Выберите действие</option>
                        {BULK_ACTIONS.map((action) => (
                          <option key={action.value} value={action.value}>
                            {action.label}
                          </option>
                        ))}
                      </select>
                    </label>
                    <button
                      type="button"
                      className={styles.secondaryButton}
                      onClick={applyGroupBulkAction}
                      disabled={!bulkGroupAction || !visibleGroupIds.length || !canEditRules}
                    >
                      <SlidersHorizontal size={16} />
                      Применить к группам
                    </button>
                  </div>
                </div>

                <div className={styles.tableWrap}>
                  <table className={`${styles.dataTable} ${styles.groupRuleTable}`}>
                    <thead>
                      <tr>
                        <th>Группа метрик</th>
                        <th>Включено</th>
                        <th>Вес (%)</th>
                        <th>Мин.</th>
                        <th>Цель</th>
                        <th>Предупр.</th>
                        <th>Крит.</th>
                        <th>Агрегация</th>
                        <th>Типы сценариев</th>
                        <th>Влияние</th>
                        <th>Норм.</th>
                        <th>Нормализация</th>
                        <th>Жесткое правило</th>
                        <th>Действия</th>
                      </tr>
                    </thead>
                    <tbody>
                      {visibleGroupRules.map(({ rule, index }) => {
                        const meta = readGroupMeta(rule);
                        const childRules = visibleRules.filter(
                          ({ rule: childRule }) => childRule.groupId === rule.groupId && childRule.included
                        );
                        const messages = groupValidationMessages(rule, meta);
                        const expanded = expandedGroupIds.has(rule.groupId);
                        const rowClasses = [
                          expanded ? styles.groupRowExpanded : '',
                          !rule.included ? styles.groupRowInactive : '',
                        ]
                          .filter(Boolean)
                          .join(' ');
                        return (
                          <React.Fragment key={`${rule.groupId}-${index}`}>
                            <tr
                              className={rowClasses}
                              onClick={(event) => handleGroupRowClick(event, rule.groupId)}
                            >
                              <td>
                                <div className={styles.metricNameCell}>
                                  <span className={styles.metricName}>{meta.name}</span>
                                  <span className={styles.metricCode}>
                                    {meta.code} · {childRules.length} метрик
                                  </span>
                                  {meta.description ? <span className={styles.ruleDescription}>{meta.description}</span> : null}
                                  {messages.errors.map((message) => (
                                    <span className={styles.validationInline} key={message}>
                                      {message}
                                    </span>
                                  ))}
                                  {messages.warnings.map((message) => (
                                    <span className={styles.validationWarningInline} key={message}>
                                      {message}
                                    </span>
                                  ))}
                                </div>
                              </td>
                              <td>
                                <label className={styles.toggleLabel}>
                                  <input
                                    type="checkbox"
                                    checked={rule.included}
                                    onChange={(event) => onGroupRuleChange(index, { included: event.target.checked })}
                                    disabled={!canEditRules}
                                  />
                                  <span className={styles.toggleText}>{rule.included ? 'Да' : 'Нет'}</span>
                                </label>
                              </td>
                              <td>
                                <input
                                  className={styles.numericInput}
                                  type="number"
                                  min="0"
                                  max="100"
                                  step="0.001"
                                  value={numberValue(rule.weightPercent)}
                                  onChange={(event) => onGroupRuleChange(index, { weightPercent: Number(event.target.value || 0) })}
                                  disabled={!canEditRules}
                                />
                              </td>
                              <td>
                                <input
                                  className={styles.numericInput}
                                  type="number"
                                  step="0.001"
                                  value={numberValue(rule.minValue)}
                                  onChange={(event) => onGroupRuleChange(index, { minValue: Number(event.target.value || 0) })}
                                  disabled={!canEditRules}
                                />
                              </td>
                              <td>
                                <input
                                  className={styles.numericInput}
                                  type="number"
                                  step="0.001"
                                  value={numberValue(rule.targetValue)}
                                  onChange={(event) => onGroupRuleChange(index, { targetValue: Number(event.target.value || 0) })}
                                  disabled={!canEditRules}
                                />
                              </td>
                              <td>
                                <input
                                  className={styles.numericInput}
                                  type="number"
                                  step="0.001"
                                  value={numberValue(rule.warnThreshold)}
                                  onChange={(event) => onGroupRuleChange(index, { warnThreshold: Number(event.target.value || 0) })}
                                  disabled={!canEditRules}
                                />
                              </td>
                              <td>
                                <input
                                  className={styles.numericInput}
                                  type="number"
                                  step="0.001"
                                  value={numberValue(rule.failThreshold)}
                                  onChange={(event) => onGroupRuleChange(index, { failThreshold: Number(event.target.value || 0) })}
                                  disabled={!canEditRules}
                                />
                              </td>
                              <td>
                                <select
                                  className={styles.tableSelect}
                                  value={rule.aggregation || meta.defaultAggregation || 'average'}
                                  onChange={(event) => onGroupRuleChange(index, { aggregation: event.target.value })}
                                  disabled={!canEditRules}
                                >
                                  {AGGREGATION_OPTIONS.map((aggregation) => (
                                    <option key={aggregation} value={aggregation}>
                                      {AGGREGATION_LABELS[aggregation] ?? aggregation}
                                    </option>
                                  ))}
                                </select>
                              </td>
                              <td>
                                <input
                                  className={styles.input}
                                  type="text"
                                  value={(rule.scenarioTypes ?? []).join(', ')}
                                  disabled={!canEditRules}
                                  onChange={(event) =>
                                    onGroupRuleChange(index, {
                                      scenarioTypes: event.target.value
                                        .split(',')
                                        .map((value) => value.trim())
                                        .filter(Boolean),
                                    })
                                  }
                                />
                              </td>
                              <td>
                                <select
                                  className={styles.tableSelect}
                                  value={rule.impactMode ?? 'FULL'}
                                  onChange={(event) => onGroupRuleChange(index, { impactMode: event.target.value })}
                                  disabled={!canEditRules}
                                >
                                  {IMPACT_MODE_OPTIONS.map((impactMode) => (
                                    <option key={impactMode.value} value={impactMode.value}>
                                      {impactMode.label}
                                    </option>
                                  ))}
                                </select>
                                {rule.impactMode === 'PARTIAL' ? (
                                  <input
                                    className={styles.numericInput}
                                    type="number"
                                    min="0"
                                    max="1"
                                    step="0.05"
                                    value={numberValue(rule.impactWeightFactor ?? 0.5)}
                                    onChange={(event) => onGroupRuleChange(index, { impactWeightFactor: Number(event.target.value || 0) })}
                                    disabled={!canEditRules}
                                  />
                                ) : null}
                              </td>
                              <td>
                                <label className={styles.toggleLabel}>
                                  <input
                                    type="checkbox"
                                    checked={rule.normalizationEnabled ?? true}
                                    onChange={(event) => onGroupRuleChange(index, { normalizationEnabled: event.target.checked })}
                                    disabled={!canEditRules}
                                  />
                                  <span className={styles.toggleText}>{(rule.normalizationEnabled ?? true) ? 'Да' : 'Нет'}</span>
                                </label>
                              </td>
                              <td>
                                <input
                                  className={styles.input}
                                  type="text"
                                  value={rule.normalizationOverride ?? ''}
                                  placeholder="min_max"
                                  onChange={(event) => onGroupRuleChange(index, { normalizationOverride: event.target.value || null })}
                                  disabled={!canEditRules}
                                />
                              </td>
                              <td>
                                <div className={styles.hardGateControls}>
                                  <label className={styles.toggleLabel}>
                                    <input
                                      type="checkbox"
                                      checked={rule.hardGate}
                                      onChange={(event) => onGroupRuleChange(index, { hardGate: event.target.checked })}
                                      disabled={!canEditRules}
                                    />
                                    <span className={styles.toggleText}>{rule.hardGate ? 'Да' : 'Нет'}</span>
                                  </label>
                                  <select
                                    className={styles.tableSelect}
                                    value={rule.hardGateAction ?? 'block'}
                                    onChange={(event) => onGroupRuleChange(index, { hardGateAction: event.target.value })}
                                    disabled={!canEditRules || !rule.hardGate}
                                  >
                                    {HARD_GATE_ACTION_OPTIONS.map((action) => (
                                      <option key={action.value} value={action.value}>
                                        {action.label}
                                      </option>
                                    ))}
                                  </select>
                                  <select
                                    className={styles.tableSelect}
                                    value={rule.severity ?? (rule.hardGate ? 'critical' : 'medium')}
                                    onChange={(event) => onGroupRuleChange(index, { severity: event.target.value })}
                                    disabled={!canEditRules}
                                  >
                                    {SEVERITY_OPTIONS.map((severity) => (
                                      <option key={severity.value} value={severity.value}>
                                        {severity.label}
                                      </option>
                                    ))}
                                  </select>
                                </div>
                              </td>
                              <td>
                                <div className={styles.rowActionGroup}>
                                  <button
                                    type="button"
                                    className={styles.iconButton}
                                    title="Переместить группу выше"
                                    aria-label={`Переместить группу ${meta.name} выше`}
                                    onClick={() => onMoveGroupRule(index, -1)}
                                    disabled={index === 0 || !canEditRules}
                                  >
                                    <ArrowUp size={15} />
                                  </button>
                                  <button
                                    type="button"
                                    className={styles.iconButton}
                                    title="Переместить группу ниже"
                                    aria-label={`Переместить группу ${meta.name} ниже`}
                                    onClick={() => onMoveGroupRule(index, 1)}
                                    disabled={index >= groupRules.length - 1 || !canEditRules}
                                  >
                                    <ArrowDown size={15} />
                                  </button>
                                  <button
                                    type="button"
                                    className={styles.iconButton}
                                    title="Удалить группу из модели"
                                    aria-label={`Удалить группу ${meta.name}`}
                                    onClick={() => onRemoveGroupRule(index)}
                                    disabled={!canEditRules}
                                  >
                                    <Trash2 size={15} />
                                  </button>
                                </div>
                              </td>
                            </tr>
                            {expanded ? (
                              <tr className={styles.groupChildRow}>
                                <td colSpan={14}>
                                  <div className={styles.groupChildList} role="list" aria-label={`Включенные метрики группы ${meta.name}`}>
                                    <div className={styles.groupChildTableWrap}>
                                      <table className={styles.groupChildTable}>
                                        <thead>
                                          <tr>
                                            <th>Метрика</th>
                                            <th>Описание</th>
                                            <th>Вес внутри (%)</th>
                                            <th>Мин.</th>
                                            <th>Цель</th>
                                            <th>Предупр.</th>
                                            <th>Крит.</th>
                                            <th>Агрегация</th>
                                            <th>Типы сценариев</th>
                                            <th>Влияние</th>
                                            <th>Норм.</th>
                                            <th>Нормализация</th>
                                            <th>Жесткое правило</th>
                                            <th>Включено</th>
                                          </tr>
                                        </thead>
                                        <tbody>
                                          {childRules.map(({ rule: childRule, index: childIndex }) => {
                                            const childMeta = readRuleMeta(childRule);
                                            const childRowClasses = [
                                              draggedRuleIndex === childIndex ? styles.draggingRuleRow : '',
                                              dragOverRuleIndex === childIndex && draggedRuleIndex !== childIndex ? styles.dragOverRuleRow : '',
                                            ]
                                              .filter(Boolean)
                                              .join(' ');
                                            return (
                                              <tr
                                                className={childRowClasses}
                                                key={`${childRule.metricId}-${childIndex}`}
                                                role="listitem"
                                                aria-label={`${childMeta.name} в группе ${meta.name}`}
                                                onMouseDown={(event) => handleRuleMouseDown(event, childIndex, canEditRules && childRules.length >= 2)}
                                                onMouseEnter={() => handleRuleMouseEnter(childIndex)}
                                                onMouseUp={(event) => handleRuleMouseUp(event, childIndex)}
                                              >
                                                <td>
                                                  <div className={styles.metricNameCell}>
                                                    <span className={styles.metricName}>{childMeta.name}</span>
                                                    <span className={styles.metricCode}>
                                                      {childMeta.code} · {directionLabel(childMeta.direction)}
                                                    </span>
                                                  </div>
                                                </td>
                                                <td className={styles.ruleDescription}>
                                                  {childMeta.description || `${childMeta.sourceType || 'метрика'} · ${childMeta.unit || 'значение'}`}
                                                </td>
                                                <td>
                                                  <input
                                                    className={styles.numericInput}
                                                    type="number"
                                                    min="0"
                                                    max="100"
                                                    step="0.001"
                                                    value={numberValue(childRule.weightPercent)}
                                                    onChange={(event) => onRuleChange(childIndex, { weightPercent: Number(event.target.value || 0) })}
                                                    disabled={!canEditRules}
                                                  />
                                                </td>
                                                <td>
                                                  <input
                                                    className={styles.numericInput}
                                                    type="number"
                                                    step="0.001"
                                                    value={numberValue(childRule.minValue)}
                                                    onChange={(event) => onRuleChange(childIndex, { minValue: Number(event.target.value || 0) })}
                                                    disabled={!canEditRules}
                                                  />
                                                </td>
                                                <td>
                                                  <input
                                                    className={styles.numericInput}
                                                    type="number"
                                                    step="0.001"
                                                    value={numberValue(childRule.targetValue)}
                                                    onChange={(event) => onRuleChange(childIndex, { targetValue: Number(event.target.value || 0) })}
                                                    disabled={!canEditRules}
                                                  />
                                                </td>
                                                <td>
                                                  <input
                                                    className={styles.numericInput}
                                                    type="number"
                                                    step="0.001"
                                                    value={numberValue(childRule.warnThreshold)}
                                                    onChange={(event) => onRuleChange(childIndex, { warnThreshold: Number(event.target.value || 0) })}
                                                    disabled={!canEditRules}
                                                  />
                                                </td>
                                                <td>
                                                  <input
                                                    className={styles.numericInput}
                                                    type="number"
                                                    step="0.001"
                                                    value={numberValue(childRule.failThreshold)}
                                                    onChange={(event) => onRuleChange(childIndex, { failThreshold: Number(event.target.value || 0) })}
                                                    disabled={!canEditRules}
                                                  />
                                                </td>
                                                <td>
                                                  <select
                                                    className={styles.tableSelect}
                                                    value={childRule.aggregation || childMeta.defaultAggregation || 'average'}
                                                    onChange={(event) => onRuleChange(childIndex, { aggregation: event.target.value })}
                                                    disabled={!canEditRules}
                                                  >
                                                    {AGGREGATION_OPTIONS.map((aggregation) => (
                                                      <option key={aggregation} value={aggregation}>
                                                        {AGGREGATION_LABELS[aggregation] ?? aggregation}
                                                      </option>
                                                    ))}
                                                  </select>
                                                </td>
                                                <td>
                                                  <input
                                                    className={styles.input}
                                                    type="text"
                                                    value={(childRule.scenarioTypes ?? []).join(', ')}
                                                    disabled={!canEditRules}
                                                    onChange={(event) =>
                                                      onRuleChange(childIndex, {
                                                        scenarioTypes: event.target.value
                                                          .split(',')
                                                          .map((value) => value.trim())
                                                          .filter(Boolean),
                                                      })
                                                    }
                                                  />
                                                </td>
                                                <td>
                                                  <select
                                                    className={styles.tableSelect}
                                                    value={childRule.impactMode ?? 'FULL'}
                                                    onChange={(event) => onRuleChange(childIndex, { impactMode: event.target.value })}
                                                    disabled={!canEditRules}
                                                  >
                                                    {IMPACT_MODE_OPTIONS.map((impactMode) => (
                                                      <option key={impactMode.value} value={impactMode.value}>
                                                        {impactMode.label}
                                                      </option>
                                                    ))}
                                                  </select>
                                                  {childRule.impactMode === 'PARTIAL' ? (
                                                    <input
                                                      className={styles.numericInput}
                                                      type="number"
                                                      min="0"
                                                      max="1"
                                                      step="0.05"
                                                      value={numberValue(childRule.impactWeightFactor ?? 0.5)}
                                                      onChange={(event) => onRuleChange(childIndex, { impactWeightFactor: Number(event.target.value || 0) })}
                                                      disabled={!canEditRules}
                                                    />
                                                  ) : null}
                                                </td>
                                                <td>
                                                  <label className={styles.toggleLabel}>
                                                    <input
                                                      type="checkbox"
                                                      checked={childRule.normalizationEnabled ?? true}
                                                      onChange={(event) => onRuleChange(childIndex, { normalizationEnabled: event.target.checked })}
                                                      disabled={!canEditRules}
                                                    />
                                                    <span className={styles.toggleText}>{(childRule.normalizationEnabled ?? true) ? 'Да' : 'Нет'}</span>
                                                  </label>
                                                </td>
                                                <td>
                                                  <input
                                                    className={styles.input}
                                                    type="text"
                                                    value={childRule.normalizationOverride ?? ''}
                                                    placeholder={childMeta.normalization}
                                                    onChange={(event) => onRuleChange(childIndex, { normalizationOverride: event.target.value || null })}
                                                    disabled={!canEditRules}
                                                  />
                                                </td>
                                                <td>
                                                  <label className={styles.toggleLabel}>
                                                    <input
                                                      type="checkbox"
                                                      checked={childRule.hardGate}
                                                      onChange={(event) => onRuleChange(childIndex, { hardGate: event.target.checked })}
                                                      disabled={!canEditRules}
                                                    />
                                                    <span className={styles.toggleText}>{childRule.hardGate ? 'Да' : 'Нет'}</span>
                                                  </label>
                                                </td>
                                                <td>
                                                  <label className={styles.toggleLabel}>
                                                    <input
                                                      type="checkbox"
                                                      checked={childRule.included}
                                                      onChange={(event) => onRuleChange(childIndex, { included: event.target.checked })}
                                                      disabled={!canEditRules}
                                                    />
                                                    <span className={styles.toggleText}>{childRule.included ? 'Да' : 'Нет'}</span>
                                                  </label>
                                                </td>
                                              </tr>
                                            );
                                          })}
                                        </tbody>
                                      </table>
                                    </div>
                                    {!childRules.length ? (
                                      <div className={styles.emptyInline}>В этой группе нет включенных метрик по текущему фильтру.</div>
                                    ) : null}
                                  </div>
                                </td>
                              </tr>
                            ) : null}
                          </React.Fragment>
                        );
                      })}
                      {!visibleGroupRules.length ? (
                        <tr>
                          <td colSpan={14}>
                            <div className={styles.emptyInline}>По текущему фильтру групп нет.</div>
                          </td>
                        </tr>
                      ) : null}
                    </tbody>
                  </table>
                </div>
              </section>

              <div className={`${styles.tableWrap} ${activeTab === 'metrics' && groupRules.length ? styles.referenceRuleTableHidden : ''}`}>
                <table className={`${styles.dataTable} ${styles.referenceRuleTable}`}>
                  <thead>
                    <tr>
                      <th>Метрика</th>
                      <th>Группа</th>
                      <th>Описание</th>
                      <th>Вес (%)</th>
                      <th>Мин.</th>
                      <th>Цель</th>
                      <th>Предупр.</th>
                      <th>Крит.</th>
                      <th>Агрегация</th>
                      <th>Типы сценариев</th>
                      <th>Влияние</th>
                      <th>Норм.</th>
                      <th>Нормализация</th>
                      <th>Жесткое правило</th>
                      <th>Включено</th>
                      <th>Действия</th>
                    </tr>
                  </thead>
                  <tbody>
                    {visibleRules.map(({ rule, index }) => {
                      const meta = readRuleMeta(rule);
                      const rowClasses = [
                        draggedRuleIndex === index ? styles.draggingRuleRow : '',
                        dragOverRuleIndex === index && draggedRuleIndex !== index ? styles.dragOverRuleRow : '',
                      ]
                        .filter(Boolean)
                        .join(' ');
                      return (
                        <tr
                          key={`${rule.metricId}-${index}`}
                          className={rowClasses}
                          onMouseDown={(event) => handleRuleMouseDown(event, index)}
                          onMouseEnter={() => handleRuleMouseEnter(index)}
                          onMouseUp={(event) => handleRuleMouseUp(event, index)}
                        >
                          <td>
                            <div className={styles.metricNameCell}>
                              <span className={styles.metricName}>{meta.name}</span>
                              <span className={styles.metricCode}>
                                {meta.code} · {directionLabel(meta.direction)}
                              </span>
                            </div>
                          </td>
                          <td>
                            <span className={styles.metricGroupBadge} style={{ borderColor: meta.groupColor }}>
                              {meta.groupName}
                            </span>
                          </td>
                          <td className={styles.ruleDescription}>
                            {meta.description || `${meta.sourceType || 'метрика'} · ${meta.unit || 'значение'}`}
                          </td>
                          <td>
                            <input
                              className={styles.numericInput}
                              type="number"
                              value={numberValue(rule.weightPercent)}
                              onChange={(event) => onRuleChange(index, { weightPercent: Number(event.target.value || 0) })}
                              disabled={!canEditRules}
                            />
                          </td>
                          <td>
                            <input
                              className={styles.numericInput}
                              type="number"
                              value={numberValue(rule.minValue)}
                              onChange={(event) => onRuleChange(index, { minValue: Number(event.target.value || 0) })}
                              disabled={!canEditRules}
                            />
                          </td>
                          <td>
                            <input
                              className={styles.numericInput}
                              type="number"
                              value={numberValue(rule.targetValue)}
                              onChange={(event) => onRuleChange(index, { targetValue: Number(event.target.value || 0) })}
                              disabled={!canEditRules}
                            />
                          </td>
                          <td>
                            <input
                              className={styles.numericInput}
                              type="number"
                              value={numberValue(rule.warnThreshold)}
                              onChange={(event) => onRuleChange(index, { warnThreshold: Number(event.target.value || 0) })}
                              disabled={!canEditRules}
                            />
                          </td>
                          <td>
                            <input
                              className={styles.numericInput}
                              type="number"
                              value={numberValue(rule.failThreshold)}
                              onChange={(event) => onRuleChange(index, { failThreshold: Number(event.target.value || 0) })}
                              disabled={!canEditRules}
                            />
                          </td>
                          <td>
                            <select
                              className={styles.tableSelect}
                              value={rule.aggregation || meta.defaultAggregation || 'average'}
                              onChange={(event) => onRuleChange(index, { aggregation: event.target.value })}
                              disabled={!canEditRules}
                            >
                              {AGGREGATION_OPTIONS.map((aggregation) => (
                                <option key={aggregation} value={aggregation}>
                                  {AGGREGATION_LABELS[aggregation] ?? aggregation}
                                </option>
                              ))}
                            </select>
                          </td>
                          <td>
                            <input
                              className={styles.input}
                              type="text"
                              value={(rule.scenarioTypes ?? []).join(', ')}
                              disabled={!canEditRules}
                              onChange={(event) =>
                                onRuleChange(index, {
                                  scenarioTypes: event.target.value
                                    .split(',')
                                    .map((value) => value.trim())
                                    .filter(Boolean),
                                })
                              }
                            />
                          </td>
                          <td>
                            <select
                              className={styles.tableSelect}
                              value={rule.impactMode ?? 'FULL'}
                              onChange={(event) => onRuleChange(index, { impactMode: event.target.value })}
                              disabled={!canEditRules}
                            >
                              {IMPACT_MODE_OPTIONS.map((impactMode) => (
                                <option key={impactMode.value} value={impactMode.value}>
                                  {impactMode.label}
                                </option>
                              ))}
                            </select>
                            {rule.impactMode === 'PARTIAL' ? (
                              <input
                                className={styles.numericInput}
                                type="number"
                                min="0"
                                max="1"
                                step="0.05"
                                value={numberValue(rule.impactWeightFactor ?? 0.5)}
                                onChange={(event) => onRuleChange(index, { impactWeightFactor: Number(event.target.value || 0) })}
                                disabled={!canEditRules}
                              />
                            ) : null}
                          </td>
                          <td>
                            <label className={styles.toggleLabel}>
                              <input
                                type="checkbox"
                                checked={rule.normalizationEnabled ?? true}
                                onChange={(event) => onRuleChange(index, { normalizationEnabled: event.target.checked })}
                                disabled={!canEditRules}
                              />
                              <span className={styles.toggleText}>{(rule.normalizationEnabled ?? true) ? 'Да' : 'Нет'}</span>
                            </label>
                          </td>
                          <td>
                            <input
                              className={styles.input}
                              type="text"
                              value={rule.normalizationOverride ?? ''}
                              placeholder={meta.normalization}
                              onChange={(event) => onRuleChange(index, { normalizationOverride: event.target.value || null })}
                              disabled={!canEditRules}
                            />
                          </td>
                          <td>
                            <div className={styles.hardGateControls}>
                              <label className={styles.toggleLabel}>
                                <input
                                  type="checkbox"
                                  checked={rule.hardGate}
                                  onChange={(event) => onRuleChange(index, { hardGate: event.target.checked })}
                                  disabled={!canEditRules}
                                />
                                <span className={styles.toggleText}>{rule.hardGate ? 'Да' : 'Нет'}</span>
                              </label>
                              <select
                                className={styles.tableSelect}
                                value={rule.hardGateAction ?? 'block'}
                                onChange={(event) => onRuleChange(index, { hardGateAction: event.target.value })}
                                disabled={!canEditRules || !rule.hardGate}
                              >
                                {HARD_GATE_ACTION_OPTIONS.map((action) => (
                                  <option key={action.value} value={action.value}>
                                    {action.label}
                                  </option>
                                ))}
                              </select>
                              <select
                                className={styles.tableSelect}
                                value={rule.severity ?? (rule.hardGate ? 'critical' : 'medium')}
                                onChange={(event) => onRuleChange(index, { severity: event.target.value })}
                                disabled={!canEditRules}
                              >
                                {SEVERITY_OPTIONS.map((severity) => (
                                  <option key={severity.value} value={severity.value}>
                                    {severity.label}
                                  </option>
                                ))}
                              </select>
                            </div>
                          </td>
                          <td>
                            <label className={styles.toggleLabel}>
                              <input
                                type="checkbox"
                                checked={rule.included}
                                onChange={(event) => onRuleChange(index, { included: event.target.checked })}
                                disabled={!canEditRules}
                              />
                              <span className={styles.toggleText}>{rule.included ? 'Да' : 'Нет'}</span>
                            </label>
                          </td>
                          <td>
                            <div className={styles.rowActionGroup}>
                              <button
                                type="button"
                                className={styles.iconButton}
                                title="Переместить выше"
                                aria-label={`Переместить ${meta.name} выше`}
                                onClick={() => onMoveRule(index, -1)}
                                disabled={index === 0 || !canEditRules}
                              >
                                <ArrowUp size={15} />
                              </button>
                              <button
                                type="button"
                                className={styles.iconButton}
                                title="Переместить ниже"
                                aria-label={`Переместить ${meta.name} ниже`}
                                onClick={() => onMoveRule(index, 1)}
                                disabled={index >= rules.length - 1 || !canEditRules}
                              >
                                <ArrowDown size={15} />
                              </button>
                              <button
                                type="button"
                                className={styles.iconButton}
                                title="Удалить правило"
                                aria-label={`Удалить ${meta.name}`}
                                onClick={() => onRemoveRule(index)}
                                disabled={!canEditRules}
                              >
                                <Trash2 size={15} />
                              </button>
                            </div>
                          </td>
                        </tr>
                      );
                    })}
                    {!visibleRules.length ? (
                      <tr>
                        <td colSpan={16}>
                          <div className={styles.emptyInline}>По текущему фильтру правил нет.</div>
                        </td>
                      </tr>
                    ) : null}
                  </tbody>
                </table>
              </div>
            </>
          )}
        </main>

        <aside className={styles.modelPreviewPanel}>
          <section className={styles.previewBlock}>
            <div className={styles.previewTitleRow}>
              <h3>Прогноз по текущей конфигурации</h3>
              <button
                type="button"
                className={styles.iconButton}
                onClick={onRefreshPolicyPreview}
                disabled={!versionForPreview || isPolicyPreviewLoading}
                title="Обновить прогноз"
                aria-label="Обновить прогноз"
              >
                <RefreshCw size={15} />
              </button>
            </div>
            <div className={styles.policyGauge}>
              <svg className={styles.policyGaugeSvg} viewBox="0 0 220 112" aria-hidden="true" focusable="false">
                <path className={styles.policyGaugeTrack} d="M 28 92 A 82 82 0 0 1 192 92" pathLength={100} />
                {forecastScore != null && forecastPercent > 0 ? (
                  <>
                    <path
                      className={styles.policyGaugeProgress}
                      d="M 28 92 A 82 82 0 0 1 192 92"
                      pathLength={100}
                      style={{ strokeDasharray: `${forecastPercent} 100` }}
                    />
                    <path
                      className={styles.policyGaugeDangerBand}
                      d="M 28 92 A 82 82 0 0 1 192 92"
                      pathLength={100}
                      style={{ strokeDasharray: `${policyGaugeDangerPercent} 100` }}
                    />
                  </>
                ) : null}
              </svg>
              <div className={styles.policyGaugeValue}>
                <strong>{forecastScore == null ? '-' : formatScore(forecastScore, 0)}</strong>
                <span>/ 100</span>
              </div>
            </div>
            <div className={`${styles.policyForecastMeta} ${forecastToneClass}`}>
              <strong>{isPolicyPreviewLoading ? 'Обновляем...' : forecastLabel}</strong>
              <span>Диапазон: {scoreRangeText} · запусков: {policyPreview?.sampleSize ?? 0}</span>
            </div>
            {policyPreview?.warnings?.length ? (
              <div className={styles.previewWarning}>{policyPreview.warnings[0]}</div>
            ) : null}
          </section>

          <section className={styles.previewBlock}>
            <div className={styles.previewTitleRow}>
              <h3>Влияние изменений</h3>
              <button type="button" className={styles.ghostButton} onClick={onCompareVersions} disabled={!versionForPreview || isMutating}>
                <GitCompareArrows size={15} />
                Сравнить
              </button>
            </div>
            <div className={styles.policyImpactList}>
              {impactRows.map((row) => {
                const tone = row.value == null || row.value === 0 ? styles.deltaNeutral : row.value > 0 ? styles.deltaPositive : styles.deltaNegative;
                return (
                  <div className={styles.policyImpactRow} key={row.label}>
                    <span>{row.label}</span>
                    <strong className={tone}>{row.value == null ? '-' : `${row.value > 0 ? '+' : ''}${formatScore(row.value, 1)}${row.suffix}`}</strong>
                  </div>
                );
              })}
            </div>
            {versionCompare ? (
              <div className={styles.compareSummary}>
                <span>Изменений: {versionCompare.summary.changed}</span>
                <span>Добавлено: {versionCompare.summary.added}</span>
                <span>Удалено: {versionCompare.summary.removed}</span>
                {versionCompare.diffs.slice(0, 3).map((diff) => (
                  <small key={`${diff.scope}-${diff.entityId}-${diff.field}`}>
                    {diff.entityName ?? diff.entityCode ?? diff.scope}: {diff.field}
                  </small>
                ))}
              </div>
            ) : null}
          </section>

          <section className={styles.previewBlock}>
            <div className={styles.previewTitleRow}>
              <h3>Симуляция вердиктов</h3>
            </div>
            <div className={styles.verdictBars}>
              {(policyPreview?.verdictDistribution ?? []).map((item) => (
                <div className={styles.verdictBarRow} key={item.verdict}>
                  <span>{localizedValue(item.verdict, { pass: 'Проход', review: 'Ручная проверка', fail: 'Провал', blocked: 'Заблокировано' })}</span>
                  <div className={styles.verdictBarTrack}>
                    <i
                      className={`${styles.verdictBarFill} ${styles[`verdictTone_${item.verdict}`] ?? ''}`}
                      style={{ width: `${Math.max(0, Math.min(100, item.percent))}%` }}
                    />
                  </div>
                  <strong>{formatPercent(item.percent, 1)}</strong>
                </div>
              ))}
              {!policyPreview?.verdictDistribution?.length ? <div className={styles.emptyInline}>Недостаточно запусков для прогноза.</div> : null}
            </div>
          </section>

          <section className={styles.previewBlock}>
            <div className={styles.previewTitleRow}>
              <h3>Распределение баллов</h3>
            </div>
            <div className={styles.policyHistogram}>
              {(policyPreview?.histogram ?? []).map((bucket) => (
                <span
                  key={`${bucket.bucketStart}-${bucket.bucketEnd}`}
                  style={{ height: `${Math.max(4, (bucket.count / histogramMax) * 100)}%` }}
                  title={`${bucket.bucketStart}-${bucket.bucketEnd}: ${bucket.count}`}
                />
              ))}
            </div>
            <div className={styles.previewFooterRow}>
              <span>Обновлено: {formatDateTime(policyPreview?.generatedAt)}</span>
              <button type="button" className={styles.ghostButton} onClick={onRebalanceWeights} disabled={!canEditRules}>
                Сбалансировать
              </button>
              <button type="button" className={styles.ghostButton} onClick={onRevertDraft} disabled={!canEditRules || !versionForPreview?.sourceVersionId}>
                Отменить
              </button>
            </div>
          </section>

          <section className={styles.previewBlock}>
            <div className={styles.previewTitleRow}>
              <h3>Формула итогового балла</h3>
              {validationForPreview ? <ScoreBadge value={validationForPreview.status} /> : null}
            </div>
            <div className={styles.formulaCode}>{formulaExpression}</div>
            {configuration?.scoringSettings ? (
              <div className={styles.simulationStats}>
                <span>Нормализация: {configuration.scoringSettings.normalizationEnabled ? 'вкл.' : 'выкл.'}</span>
                <span>Веса: {configuration.scoringSettings.weightingEnabled ? 'вкл.' : 'выкл.'}</span>
                <span>Пропуски: {MISSING_DATA_POLICY_LABELS[configuration.scoringSettings.missingDataPolicy] ?? configuration.scoringSettings.missingDataPolicy}</span>
                <span>Округление: {configuration.scoringSettings.roundingScale}</span>
              </div>
            ) : null}
            <p className={styles.smallText}>{formulaDescription ?? 'Расчет выполняется по включенным метрикам и весам версии модели.'}</p>
          </section>

          <section className={styles.previewBlock}>
            <div className={styles.previewTitleRow}>
              <h3>Структура взвешивания</h3>
              <span className={styles.groupPill}>{formatPercent(previewWeight, 0)}</span>
            </div>
            <div className={styles.weightTree}>
              {previewWeightGroups.map((group) => (
                <div className={styles.weightGroup} key={group.groupId ?? group.groupCode ?? group.groupName}>
                  <div className={styles.weightGroupHeader}>
                    <span>{group.groupName ?? group.groupCode ?? 'Группа'}</span>
                    <strong>{formatPercent(group.weightPercent, 0)}</strong>
                  </div>
                  <div className={styles.progressTrack}>
                    <span className={styles.progressFill} style={{ width: `${Math.min(100, Math.max(0, group.weightPercent))}%` }} />
                  </div>
                  <div className={styles.weightMetrics}>
                    {group.metrics.map((metric) => (
                      <div className={styles.weightMetricRow} key={metric.metricId}>
                        <span>{metric.metricName ?? metric.metricCode ?? metric.metricId}</span>
                        <strong>{formatPercent(metric.weightPercent, 0)}</strong>
                      </div>
                    ))}
                  </div>
                </div>
              ))}
              {!previewWeightGroups.length ? (
                <div className={styles.emptyInline}>Дерево появится после загрузки конфигурации версии.</div>
              ) : null}
            </div>
          </section>

          <section className={styles.previewBlock}>
            <div className={styles.previewTitleRow}>
              <h3>Диапазоны результата</h3>
            </div>
            {(configuration?.verdictRanges ?? []).map((range) => (
              <div className={styles.verdictRangeRow} key={range.verdict}>
                <ScoreBadge value={range.verdict} />
                <span>{range.rule}</span>
              </div>
            ))}
            {!configuration?.verdictRanges?.length ? <div className={styles.emptyInline}>Диапазоны появятся после настройки порогов версии.</div> : null}
          </section>

          <section className={styles.previewBlock}>
            <div className={styles.previewTitleRow}>
              <h3>Симуляция запуска</h3>
              <button type="button" className={styles.ghostButton} onClick={onSimulate} disabled={!versionForPreview || !canSimulate || isMutating}>
                <FlaskConical size={15} />
                Обновить
              </button>
            </div>
            <div className={styles.simulationInputsGrid}>
              <label className={styles.compactMetricInput}>
                <span>Идентификатор запуска</span>
                <input
                  className={styles.input}
                  type="text"
                  value={simulationRunId}
                  onChange={(event) => onSimulationRunIdChange(event.target.value)}
                />
              </label>
              <label className={styles.compactMetricInput}>
                <span>Собрать пропуски</span>
                <input
                  type="checkbox"
                  checked={collectMissingSimulationValues}
                  onChange={(event) => onCollectMissingSimulationValuesChange(event.target.checked)}
                />
              </label>
            </div>
            <div className={styles.simulationInputsGrid}>
              {rules.slice(0, 6).map((rule) => {
                const meta = readRuleMeta(rule);
                return (
                  <label className={styles.compactMetricInput} key={rule.metricId}>
                    <span>{meta.name}</span>
                    <input
                      className={styles.input}
                      type="number"
                      step="any"
                      inputMode="decimal"
                      value={simulationInputs[meta.code] ?? ''}
                      onChange={(event) => onSimulationValueChange(meta.code, event.target.value)}
                    />
                  </label>
                );
              })}
            </div>
            <div className={styles.simulationCard}>
              <span className={styles.smallText}>{latestSimulation?.runId ? `Запуск: ${latestSimulation.runId}` : 'Запуск: текущий ввод'}</span>
              <div className={styles.scoreHero}>
                <span className={styles.scoreNumber}>{simulationScore == null ? '-' : formatScore(simulationScore, 2)}</span>
                {simulationVerdict ? <ScoreBadge value={simulationVerdict} /> : null}
              </div>
              {simulation?.summary ? (
                <div className={styles.simulationStats}>
                  <span>Жесткие правила {simulation.summary.hardGatesPassed} / {simulation.summary.hardGatesTotal}</span>
                  <span>Предупр. {simulation.summary.metricsBelowWarn}</span>
                  <span>Крит. {simulation.summary.metricsBelowFail}</span>
                  <span>Наблюдение {simulation.summary.observabilityOnlyMetrics ?? 0}</span>
                  <span>Частичное {simulation.summary.partialImpactMetrics ?? 0}</span>
                </div>
              ) : null}
            </div>
            {simulation?.groupScores?.length ? (
              <div className={styles.contributorList}>
                <span className={styles.insightTitle}>Вклад групп</span>
                {simulation.groupScores.slice(0, 5).map((group) => (
                  <div className={styles.contributorRow} key={group.groupId}>
                    <span>{group.groupName ?? group.groupCode ?? group.groupId}</span>
                    <strong>{formatScore(group.contribution ?? 0, 2)}</strong>
                  </div>
                ))}
              </div>
            ) : null}
            {simulation?.hardGateResults?.length ? (
              <div className={styles.contributorList}>
                <span className={styles.insightTitle}>Жесткие правила</span>
                {simulation.hardGateResults.slice(0, 5).map((gate) => (
                  <div className={styles.contributorRow} key={`${gate.scope ?? 'metric'}-${gate.groupId ?? gate.metricId ?? gate.reason}`}>
                    <span>{gate.groupName ?? gate.metricName ?? localizedHardGateReason(gate.reason) ?? 'Правило'}</span>
                    <strong>{gate.passed ? 'Пройдено' : 'Провалено'}</strong>
                  </div>
                ))}
              </div>
            ) : null}
            {simulation?.metricScores?.length ? (
              <div className={styles.contributorList}>
                {simulation.metricScores.slice(0, 4).map((metric) => (
                  <div className={styles.contributorRow} key={metric.metricCode}>
                    <span>{metric.metricName}</span>
                    <strong>{formatScore(metric.contribution, 2)}</strong>
                  </div>
                ))}
              </div>
            ) : null}
          </section>

          <section className={styles.previewBlock}>
            <div className={styles.previewTitleRow}>
              <h3>Что-если анализ сигналов</h3>
              <div className={styles.inlineActions}>
                <button type="button" className={styles.iconButton} onClick={onResetWhatIfChanges} disabled={isMutating} title="Сбросить изменения" aria-label="Сбросить изменения">
                  <RotateCcw size={15} />
                </button>
                <button type="button" className={styles.ghostButton} onClick={onRunWhatIf} disabled={!versionForPreview || !canRunWhatIf || isMutating}>
                  <FlaskConical size={15} />
                  Пересчитать
                </button>
              </div>
            </div>

            <div className={styles.simulationInputsGrid}>
              <label className={styles.compactMetricInput}>
                <span>Название сценария</span>
                <input
                  className={styles.input}
                  type="text"
                  value={whatIfScenarioName}
                  onChange={(event) => onWhatIfScenarioNameChange(event.target.value)}
                />
              </label>
              <label className={styles.compactMetricInput}>
                <span>Чувствительность, %</span>
                <input
                  className={styles.input}
                  type="number"
                  min={1}
                  max={50}
                  step="1"
                  value={whatIfSensitivityPercent}
                  onChange={(event) => onWhatIfSensitivityPercentChange(event.target.value)}
                />
              </label>
              <label className={styles.compactMetricInput}>
                <span>Сохранить сценарий</span>
                <input
                  type="checkbox"
                  checked={saveWhatIfScenario}
                  onChange={(event) => onSaveWhatIfScenarioChange(event.target.checked)}
                />
              </label>
              </div>

              <div className={styles.simulationInputsGrid}>
                {whatIfSignalRows.length ? whatIfSignalRows.map((signal) => {
                  const value = whatIfSignalInputs[signal.code] ?? (
                    signal.simulatedValue !== undefined && signal.simulatedValue !== null ? String(signal.simulatedValue) : ''
                  );
                  const rangeValue = value || String(signal.currentValue ?? signal.minValue ?? 0);
                  return (
                    <label className={styles.compactMetricInput} key={signal.code}>
                      <span title={signal.description ?? signal.label}>{signal.label}</span>
                      {signal.inputType === 'segmented' && signal.options?.length ? (
                        <select
                          className={styles.input}
                          value={value || '0'}
                          onChange={(event) => onWhatIfSignalValueChange(signal.code, event.target.value)}
                        >
                          {signal.options.map((option) => (
                            <option key={`${signal.code}-${option.value}`} value={option.value}>{option.label}</option>
                          ))}
                        </select>
                      ) : (
                        <>
                          {signal.inputType === 'slider' && signal.maxValue !== undefined && signal.maxValue !== null ? (
                            <input
                              className={styles.rangeInput}
                              type="range"
                              min={signal.minValue ?? 0}
                              max={signal.maxValue}
                              step={signal.step ?? 'any'}
                              value={rangeValue}
                              onChange={(event) => onWhatIfSignalValueChange(signal.code, event.target.value)}
                            />
                          ) : null}
                          <input
                            className={styles.input}
                            type="number"
                            min={signal.minValue ?? undefined}
                            max={signal.maxValue ?? undefined}
                            step={signal.step ?? 'any'}
                            inputMode="decimal"
                            value={value}
                            placeholder={signal.unit}
                            onChange={(event) => onWhatIfSignalValueChange(signal.code, event.target.value)}
                          />
                        </>
                      )}
                      {signal.currentValue !== undefined && signal.currentValue !== null ? (
                        <small>Было: {formatWhatIfValue(signal.currentValue, signal.unit)}</small>
                      ) : null}
                    </label>
                  );
                }) : (
                  <p className={styles.smallText}>
                    {isWhatIfSignalCatalogLoading ? 'Сигналы загружаются из реестра.' : 'В реестре нет активных исходных сигналов для сценария.'}
                  </p>
                )}
              </div>

            <div className={styles.simulationCard}>
              <span className={styles.smallText}>
                {whatIfSimulation?.savedScenarioId ? `Сценарий: ${whatIfSimulation.savedScenarioId}` : 'Сценарий не влияет на рабочую карточку оценки'}
              </span>
              <div className={styles.scoreHero}>
                <span className={styles.scoreNumber}>{whatIfScore == null ? '-' : formatScore(whatIfScore, 1)}</span>
                {whatIfSimulation?.verdict ? <ScoreBadge value={whatIfSimulation.verdict} /> : null}
              </div>
              {whatIfSimulation ? (
                <div className={styles.simulationStats}>
                  <span>Было: {formatScore(whatIfSimulation.baselineTotalScore, 1)}</span>
                  <span>Δ: {formatWhatIfDelta(whatIfScoreDelta)}</span>
                  <span>Базовая линия: {localizedBaselineStatus(whatIfSimulation.baselineStatus)}</span>
                </div>
              ) : null}
              {whatIfDecisionMessage ? <p className={styles.smallText}>{whatIfDecisionMessage}</p> : null}
            </div>

            {whatIfSimulation?.derivedSignals?.length ? (
              <div className={styles.contributorList}>
                <span className={styles.insightTitle}>Производные сигналы</span>
                {whatIfSimulation.derivedSignals.slice(0, 5).map((signal) => (
                  <div className={styles.contributorRow} key={signal.signalCode}>
                    <span title={signal.formula ?? undefined}>{localizedWhatIfSignal(signal.signalCode, signal.displayName)}</span>
                    <strong>{formatWhatIfValue(signal.value, signal.unit)}</strong>
                  </div>
                ))}
              </div>
            ) : null}

            {whatIfSimulation?.metricMappings?.length ? (
              <div className={styles.contributorList}>
                <span className={styles.insightTitle}>Сигналы → метрики</span>
                {whatIfSimulation.metricMappings.slice(0, 5).map((mapping) => (
                  <div className={styles.contributorRow} key={`${mapping.signalCode ?? 'metric'}-${mapping.metricCode}`}>
                    <span title={mapping.formulaDescription ?? mapping.formula ?? undefined}>
                      {(mapping.sourceSignalCodes?.length ? mapping.sourceSignalCodes.map((code) => localizedWhatIfSignal(code)).join(', ') : localizedWhatIfSignal(mapping.signalCode))} → {mapping.metricName ?? mapping.metricCode}
                    </span>
                    <strong>{formatWhatIfValue(mapping.metricValue)}</strong>
                  </div>
                ))}
              </div>
            ) : null}

            {whatIfSimulation?.hardGateResults?.length ? (
              <div className={styles.contributorList}>
                <span className={styles.insightTitle}>Жесткие пороги</span>
                {whatIfSimulation.hardGateResults.slice(0, 5).map((gate) => (
                  <div className={styles.contributorRow} key={`${gate.scope ?? 'gate'}-${gate.groupId ?? gate.metricId ?? gate.reason}`}>
                    <span title={gate.thresholdLabel ?? localizedHardGateReason(gate.reason) ?? undefined}>
                      {gate.groupName ?? gate.metricName ?? localizedHardGateReason(gate.reason) ?? 'Правило'}
                    </span>
                    <strong>{gate.statusLabel ?? (gate.passed ? 'Пройдено' : 'Не пройдено')}</strong>
                  </div>
                ))}
              </div>
            ) : null}

            {whatIfSimulation?.sensitivity?.length ? (
              <div className={styles.contributorList}>
                <span className={styles.insightTitle}>Анализ чувствительности</span>
                {whatIfSimulation.sensitivity.slice(0, 5).map((impact) => (
                  <div className={styles.contributorRow} key={impact.signalCode}>
                    <span>{localizedWhatIfSignal(impact.signalCode, impact.displayName)}</span>
                    <strong>{formatWhatIfDelta(impact.maxAbsImpact)}</strong>
                  </div>
                ))}
              </div>
            ) : null}

            {whatIfSimulation?.recommendations?.length ? (
              <div className={styles.contributorList}>
                <span className={styles.insightTitle}>Рекомендации</span>
                {whatIfSimulation.recommendations.slice(0, 3).map((recommendation, index) => (
                  <div className={styles.contributorRow} key={`${recommendation.signalCode ?? recommendation.metricCode ?? 'rec'}-${index}`}>
                    <span>{recommendation.message ?? recommendation.reason ?? 'Рекомендация'}</span>
                    <strong>{localizedPriority(recommendation.priority)}</strong>
                  </div>
                ))}
              </div>
            ) : null}
          </section>
        </aside>
      </div>
    </div>
  );
};
