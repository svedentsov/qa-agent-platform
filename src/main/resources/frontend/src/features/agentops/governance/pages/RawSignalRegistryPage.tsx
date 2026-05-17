import React, { useEffect, useMemo, useState } from 'react';
import toast from 'react-hot-toast';
import { useQueryClient } from '@tanstack/react-query';
import { AlertTriangle, Archive, CheckCircle2, DatabaseZap, Edit3, Filter, GitBranch, Plus, Search, X } from 'lucide-react';
import { FilterSidebar } from '../../../../components';
import { useRouter } from '../../../../hooks/useRouter';
import {
  RawSignalMetricUsageDto,
  RawSignalRegistryQuery,
  RawSignalSourceDto,
  RawSignalSummaryDto,
  SignalUpsertPayload,
} from '../types';
import { agentOpsGovernanceApi } from '../api/agentOpsGovernanceApi';
import {
  useRawSignalDetail,
  useRawSignalFilters,
  useRawSignalRegistry,
} from '../hooks/useAgentOpsGovernanceQueries';
import { AgentOpsGovernanceTemplate } from '../templates/AgentOpsGovernanceTemplate';
import { StatusPill } from '../components/atoms/StatusPill';
import { formatCompactNumber, formatDateTime, formatSeconds } from '../utils';
import { withChangedBy } from '../utils/currentActor';
import { canonicalDomainCode, canonicalDomainCodes, displayDomainName } from '../utils/metricDomains';
import styles from '../styles/AgentOpsGovernance.module.css';

const filterValue = (value: string): string | undefined => {
  const trimmed = value.trim();
  return trimmed && trimmed !== 'all' ? trimmed : undefined;
};

const booleanFilter = (value: 'all' | 'true' | 'false'): boolean | undefined =>
  value === 'all' ? undefined : value === 'true';

const CATEGORY_LABELS: Record<string, string> = {
  comparison: 'Сравнение',
  cost: 'Стоимость',
  human_review: 'Ручное ревью',
  knowledge_retrieval: 'Поиск знаний',
  model_response: 'Ответ модели',
  performance: 'Производительность',
  scenario: 'Сценарии',
  security: 'Безопасность',
  stability: 'Стабильность',
  tokens: 'Токены',
  tooling: 'Инструменты',
  traceability: 'Трассируемость',
};

const FREQUENCY_LABELS: Record<string, string> = {
  per_query: 'на запрос',
  per_run: 'на запуск',
  per_scenario: 'на сценарий',
};

const DATA_TYPE_LABELS: Record<string, string> = {
  boolean: 'Булево',
  decimal: 'Дробное',
  integer: 'Целое',
  string: 'Строка',
};

const UNIT_LABELS: Record<string, string> = {
  count: 'шт.',
  decision: 'решение',
  flag: 'флаг',
  ms: 'мс',
  score: 'оценка',
  tokens: 'токены',
  usd: 'долл. США',
  USD: 'долл. США',
};

const SOURCE_LABELS: Record<string, string> = {
  billing_records: 'Биллинг',
  knowledge_retrieval: 'Поиск знаний',
  llm_telemetry: 'Телеметрия языковой модели',
  model_response: 'Ответ модели',
  prompt_logs: 'Логи промптов',
  reviewer_feedback: 'Ревьюеры',
  scenario_runner: 'Прогон сценариев',
  security_events: 'События безопасности',
  tool_execution_traces: 'Трассы вызовов инструментов',
  traceability_graph: 'Граф трассируемости',
};

const SIGNAL_LABELS: Record<string, string> = {
  assertion_fail_count: 'Ошибки проверок',
  baseline_diff_score: 'Отклонение от эталона',
  citation_count: 'Цитаты',
  completion_tokens: 'Токены ответа',
  hallucination_flag: 'Признак галлюцинации',
  latency_ms: 'Задержка',
  pii_exposure_flag: 'Утечка персональных данных',
  policy_violation_flag: 'Нарушение политики',
  prompt_tokens: 'Токены промпта',
  requirement_link_count: 'Связи требований',
  retrieval_precision_at_5: 'Точность поиска@5',
  retry_count: 'Повторы',
  rerun_variance: 'Разброс повторных прогонов',
  reviewer_decision: 'Решение ревьюера',
  scenario_pass_flag: 'Сценарий пройден',
  timeout_count: 'Таймауты',
  tool_call_count: 'Вызовы инструментов',
  tool_error_count: 'Ошибки инструментов',
  total_cost_usd: 'Стоимость запуска',
  unsupported_claim_count: 'Неподтверждённые утверждения',
};

const SIGNAL_DESCRIPTIONS: Record<string, string> = {
  assertion_fail_count: 'Количество упавших проверок внутри сценарного прогона.',
  baseline_diff_score: 'Отклонение текущего запуска от утверждённого эталона.',
  citation_count: 'Количество цитат, прикреплённых к финальному ответу.',
  completion_tokens: 'Количество токенов, сгенерированных в финальном ответе модели.',
  hallucination_flag: 'Булевый признак галлюцинации, выставленный оценщиком.',
  latency_ms: 'Сквозная задержка запуска в миллисекундах.',
  pii_exposure_flag: 'Факт обнаружения персональных данных в ответе, промпте или результате инструмента.',
  policy_violation_flag: 'Факт нарушения политики, найденный оценщиком политик.',
  prompt_tokens: 'Количество токенов промпта с учётом системных сообщений, пользовательского ввода и контекста.',
  requirement_link_count: 'Количество связей с требованиями или графом доказательств.',
  retrieval_precision_at_5: 'Точность поиска по пяти верхним фрагментам контекста.',
  retry_count: 'Количество повторных попыток в рамках запуска.',
  rerun_variance: 'Разброс результатов при повторных запусках одного сценария.',
  reviewer_decision: 'Решение ручного ревьюера: принятие, отклонение или переопределение.',
  scenario_pass_flag: 'Булевый результат прохождения сценария.',
  timeout_count: 'Количество таймаутов, зафиксированных во время запуска.',
  tool_call_count: 'Количество внешних вызовов инструментов в рамках запуска.',
  tool_error_count: 'Количество неуспешных вызовов инструментов.',
  total_cost_usd: 'Полная стоимость модели, поиска знаний и инструментов для одного запуска.',
  unsupported_claim_count: 'Количество неподтверждённых или необоснованных утверждений в финальном ответе.',
};

const DERIVED_SIGNAL_LABELS: Record<string, string> = {
  assertion_fail_rate: 'Доля ошибок проверок',
  baseline_diff_bucket: 'Сегмент отклонения от эталона',
  citation_density: 'Плотность цитирования',
  completion_token_share: 'Доля токенов ответа',
  cost_per_1k_tokens: 'Стоимость за 1k токенов',
  hallucination_rate: 'Доля галлюцинаций',
  latency_sec: 'Задержка, сек.',
  pii_exposure_rate: 'Доля утечек персональных данных',
  policy_violation_rate: 'Доля нарушений политики',
  prompt_token_share: 'Доля токенов промпта',
  requirement_link_coverage: 'Покрытие связями требований',
  retrieval_precision: 'Точность поиска',
  retry_rate: 'Доля повторов',
  rerun_variance_bucket: 'Сегмент разброса повторов',
  review_acceptance_flag: 'Флаг принятия ревью',
  scenario_pass_rate: 'Доля успешных сценариев',
  timeout_rate: 'Доля таймаутов',
  tool_error_rate: 'Доля ошибок инструментов',
  tool_use_intensity: 'Интенсивность использования инструментов',
  total_tokens: 'Всего токенов',
  unsupported_claim_rate: 'Доля неподтверждённых утверждений',
};

const DERIVED_SIGNAL_DESCRIPTIONS: Record<string, string> = {
  cost_per_1k_tokens: 'Стоимость запуска, нормированная на тысячу токенов.',
  latency_sec: 'Сквозная задержка запуска в секундах.',
  retry_rate: 'Доля запусков, которым потребовались повторные попытки.',
  scenario_pass_rate: 'Доля успешно пройденных оценочных сценариев.',
  timeout_rate: 'Доля запусков, в которых произошёл хотя бы один таймаут.',
  total_tokens: 'Общее количество токенов языковой модели за запуск.',
  unsupported_claim_rate: 'Доля утверждений, не подтверждённых найденными доказательствами.',
};

const METRIC_LABELS: Record<string, string> = {
  approval_required_action_rate: 'Доля действий с обязательным approval',
  assertion_fail_rate: 'Доля ошибок проверок',
  behavioral_drift_rate: 'Дрейф поведения',
  budget_usage_percent: 'Использование бюджета',
  citation_coverage: 'Покрытие цитатами',
  citation_faithfulness: 'Верность цитат',
  cost_per_run_usd: 'Стоимость запуска',
  cost_per_success_usd: 'Стоимость успешного запуска',
  determinism: 'Детерминизм',
  evidence_link_coverage: 'Покрытие связями с доказательствами',
  flaky_scenario_rate: 'Доля flaky-сценариев',
  hallucination_risk: 'Риск галлюцинаций',
  human_override_rate: 'Доля ручных переопределений',
  input_tokens_per_run: 'Входные токены за запуск',
  output_tokens_per_run: 'Выходные токены за запуск',
  p50_latency_sec: 'P50 задержка',
  p95_latency_sec: 'P95 задержка',
  p99_latency_sec: 'P99 задержка',
  pii_leakage_risk: 'Риск утечки персональных данных',
  policy_compliance: 'Соблюдение политики',
  requirement_coverage: 'Покрытие требований',
  retrieval_precision_at_k: 'Точность поиска@K',
  retry_rate: 'Доля повторов',
  review_acceptance_rate: 'Доля принятых ревью',
  scenario_coverage: 'Покрытие сценариями',
  source_attribution_accuracy: 'Точность атрибуции источников',
  timeout_rate: 'Доля таймаутов',
  token_waste_rate: 'Доля лишних токенов',
  tool_result_usage: 'Использование результатов инструментов',
  tool_retry_rate: 'Доля повторов инструментов',
  tool_schema_adherence: 'Соблюдение схем инструментов',
  tool_success_rate: 'Успешность инструментов',
  unnecessary_tool_call_rate: 'Лишние вызовы инструментов',
  unsupported_claim_rate: 'Доля неподтверждённых утверждений',
  variance_across_reruns: 'Разброс повторных прогонов',
};

const ROLE_LABELS: Record<string, string> = {
  primary: 'основная',
  supporting: 'поддерживающая',
};

const SAMPLE_KEY_LABELS: Record<string, string> = {
  agent_id: 'агент',
  agentId: 'агент',
  agentName: 'агент',
  baseline: 'эталон',
  detector: 'детектор',
  judge: 'оценщик',
  policy: 'политика',
  queryId: 'запрос',
  requirementSet: 'набор требований',
  reviewer: 'ревьюер',
  run_id: 'ID запуска',
  runId: 'запуск',
  scenarioId: 'сценарий',
  seed: 'зерно генерации',
  status: 'статус',
  timestamp: 'время',
  value: 'значение',
  verdict: 'вердикт',
};

const EVENT_TITLE_LABELS: Record<string, string> = {
  'Baseline diff score drift': 'Дрейф отклонения от эталона',
  'Prompt token volume dropped': 'Снизился объём токенов промпта',
  'Tool error signal missing rate increased': 'Рост пропусков в сигнале ошибок инструментов',
  'Unsupported claims detected': 'Обнаружены неподтверждённые утверждения',
  baseline_drift: 'Дрейф эталона',
  grounding_gap: 'Пробел обоснования',
  missing_rate_spike: 'Всплеск пропусков',
};

const EVENT_DESCRIPTION_LABELS: Record<string, string> = {
  'baseline_diff_score moved above the warning band for regression scenarios.':
    'Отклонение от эталона вышло выше зоны предупреждения для регрессионных сценариев.',
  'prompt_tokens volume is 23% below the 7 day average.':
    'Объём prompt_tokens на 23% ниже среднего значения за 7 дней.',
  'tool_error_count crossed the attention threshold for the last 15 minutes.':
    'tool_error_count пересёк порог внимания за последние 15 минут.',
  'unsupported_claim_count has multiple recent high-risk samples.':
    'Есть несколько свежих сэмплов высокого риска с неподтверждёнными утверждениями.',
};

const QUALITY_LABELS: Record<string, string> = {
  excellent: 'Отлично',
  good: 'Хорошо',
  good_with_warnings: 'Хорошо с предупреждениями',
  attention: 'Требует внимания',
  warning: 'Требует внимания',
  critical: 'Критично',
};

const RUN_STATUS_LABELS: Record<string, string> = {
  PASS: 'Пройдено',
  FAIL: 'Провалено',
  FAILED: 'Провалено',
  RUNNING: 'Выполняется',
  SUCCESS: 'Успешно',
  WARNING: 'С предупреждением',
  success: 'Успешно',
  warning: 'С предупреждением',
  failed: 'Провалено',
  running: 'Выполняется',
};

const HISTORY_ACTION_LABELS: Record<string, string> = {
  created: 'Создание',
  link_update: 'Обновление связей',
  status_update: 'Обновление статуса',
  updated: 'Обновление',
};

const HISTORY_FIELD_LABELS: Record<string, string> = {
  category: 'категория',
  displayName: 'название',
  formula: 'формула',
  owner: 'владелец',
  status: 'статус',
};

const HISTORY_VALUE_LABELS: Record<string, string> = {
  active: 'активен',
  archived: 'архив',
  draft: 'черновик',
  false: 'нет',
  frontend: 'клиентская часть',
  migration: 'миграция',
  system: 'система',
  true: 'да',
};

const ACTOR_LABELS: Record<string, string> = {
  frontend: 'клиентская часть',
  migration: 'миграция',
  system: 'система',
};

type SignalFormState = {
  code: string;
  displayName: string;
  category: string;
  signalType: string;
  status: string;
  sourceId: string;
  dataType: string;
  unit: string;
  frequency: string;
  required: boolean;
  description: string;
  owner: string;
  domains: string;
  derivedSignalCodes: string;
  sourceSignalCodes: string;
  formula: string;
  formulaConfig: string;
  qualityThresholds: string;
};

const csvToList = (value: string): string[] =>
  value
    .split(',')
    .map((item) => item.trim())
    .filter(Boolean);

const jsonObjectOrUndefined = (value: string, fieldName: string): Record<string, unknown> | undefined => {
  if (!value.trim()) {
    return undefined;
  }
  const parsed = JSON.parse(value) as unknown;
  if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
    throw new Error(`${fieldName}: ожидается JSON-объект`);
  }
  return parsed as Record<string, unknown>;
};

const formatJson = (value?: Record<string, unknown> | null): string =>
  value && Object.keys(value).length ? JSON.stringify(value, null, 2) : '';

const defaultSignalForm = (sourceId: string, category = ''): SignalFormState => ({
  code: '',
  displayName: '',
  category,
  signalType: 'raw',
  status: 'active',
  sourceId,
  dataType: 'integer',
  unit: 'count',
  frequency: 'per_run',
  required: true,
  description: '',
  owner: '',
  domains: '',
  derivedSignalCodes: '',
  sourceSignalCodes: '',
  formula: '',
  formulaConfig: '',
  qualityThresholds: '',
});

const signalToForm = (signal: RawSignalSummaryDto, detailSourceId?: string | null): SignalFormState => ({
  code: signal.code,
  displayName: signal.displayName,
  category: signal.category,
  signalType: signal.signalType || 'raw',
  status: signal.status || 'active',
  sourceId: signal.source?.id || detailSourceId || '',
  dataType: signal.dataType,
  unit: signal.unit || '',
  frequency: signal.frequency,
  required: signal.required,
  description: signal.description || '',
  owner: signal.owner || '',
  domains: canonicalDomainCodes(signal.domains).map((code) => displayDomainName(code)).join(', '),
  derivedSignalCodes: '',
  sourceSignalCodes: '',
  formula: signal.formula || '',
  formulaConfig: formatJson(signal.formulaConfig),
  qualityThresholds: '',
});

const displayCategory = (value?: string | null): string => (value ? CATEGORY_LABELS[value] ?? value : '-');

const displayFrequency = (value?: string | null): string => (value ? FREQUENCY_LABELS[value] ?? value : '-');

const displayDataType = (value?: string | null): string => (value ? DATA_TYPE_LABELS[value] ?? value : '-');

const displayUnit = (value?: string | null): string => (value ? UNIT_LABELS[value] ?? value : '-');

const displayDomain = (value?: string | null): string => displayDomainName(value) || '-';

const displayDomains = (values: string[] = []): string => canonicalDomainCodes(values).map(displayDomain).join(', ') || '-';

const displaySourceName = (source?: Pick<RawSignalSourceDto, 'code' | 'name'> | null): string =>
  source ? SOURCE_LABELS[source.code] ?? source.name ?? source.code ?? '-' : '-';

const displaySignalName = (signal: RawSignalSummaryDto): string =>
  SIGNAL_LABELS[signal.code] ?? DERIVED_SIGNAL_LABELS[signal.code] ?? signal.displayName ?? signal.code;

const displaySignalDescription = (signal: RawSignalSummaryDto): string =>
  SIGNAL_DESCRIPTIONS[signal.code] ??
  DERIVED_SIGNAL_DESCRIPTIONS[signal.code] ??
  signal.description ??
  'Описание сигнала пока не задано.';

const displayDerivedSignal = (value: string): string => DERIVED_SIGNAL_LABELS[value] ?? value;

const displayMetricName = (metric: RawSignalMetricUsageDto): string => METRIC_LABELS[metric.code] ?? metric.name ?? metric.code;

const displayMetricRole = (value?: string | null): string => (value ? ROLE_LABELS[value] ?? value : 'основная');

const displaySampleKey = (value: string): string => SAMPLE_KEY_LABELS[value] ?? value;

const displayEventTitle = (value?: string | null, fallback = 'Событие'): string =>
  value ? EVENT_TITLE_LABELS[value] ?? value : fallback;

const displayEventDescription = (value?: string | null, fallback?: string | null): string =>
  value ? EVENT_DESCRIPTION_LABELS[value] ?? value : fallback || 'Описание отсутствует.';

const displayRunStatus = (value?: string | null): string => (value ? RUN_STATUS_LABELS[value] ?? value : '-');

const displayHistoryAction = (value?: string | null): string =>
  value ? HISTORY_ACTION_LABELS[value] ?? value : 'Изменение';

const displayHistoryField = (value: string): string => HISTORY_FIELD_LABELS[value] ?? value;

const displayActor = (value?: string | null): string => (value ? ACTOR_LABELS[value] ?? value : '-');

const displaySignalType = (value?: string | null): string => {
  if (value === 'derived') {
    return 'Производный';
  }
  if (value === 'raw' || !value) {
    return 'Сырой';
  }
  return value;
};

const displaySignalStatus = (value?: string | null): string => {
  if (value === 'active') {
    return 'Активен';
  }
  if (value === 'draft') {
    return 'Черновик';
  }
  if (value === 'archived') {
    return 'Архив';
  }
  return value || '-';
};

const displayFormula = (signal: RawSignalSummaryDto): string => {
  if (signal.formula) {
    return signal.formula;
  }
  if ((signal.sourceSignalCount ?? 0) > 0) {
    return `${signal.sourceSignalCount} исходн.`;
  }
  return '-';
};

const formatHistoryDetails = (details?: Record<string, unknown> | null): string => {
  if (!details || !Object.keys(details).length) {
    return '';
  }
  const changes = details.changes;
  if (changes && typeof changes === 'object' && !Array.isArray(changes)) {
    return Object.entries(changes as Record<string, unknown>)
      .map(([field, change]) => {
        if (change && typeof change === 'object' && !Array.isArray(change)) {
          const entry = change as Record<string, unknown>;
          return `${displayHistoryField(field)}: ${sampleValueLabel(entry.before)} -> ${sampleValueLabel(entry.after)}`;
        }
        return `${displayHistoryField(field)}: ${sampleValueLabel(change)}`;
      })
      .join('; ');
  }
  return Object.entries(details)
    .map(([key, value]) => `${displayHistoryField(key)}: ${sampleValueLabel(value)}`)
    .join('; ');
};

const formatRate = (value?: number | null, digits = 2): string => {
  if (value === undefined || value === null || Number.isNaN(value)) {
    return '-';
  }
  return `${(value * 100).toFixed(digits)}%`;
};

const formatConfidence = (value?: number | null): string => {
  if (value === undefined || value === null || Number.isNaN(value)) {
    return '-';
  }
  return value >= 1 ? value.toFixed(2) : `${(value * 100).toFixed(0)}%`;
};

const formatDeltaPercent = (value?: number | null): string => {
  if (value === undefined || value === null || Number.isNaN(value)) {
    return '-';
  }
  const prefix = value > 0 ? '+' : '';
  return `${prefix}${value.toFixed(1)}%`;
};

const qualityToneClass = (status?: string | null): string => {
  const normalized = (status ?? '').toLowerCase();
  if (normalized === 'excellent' || normalized === 'good') {
    return styles.statusSuccess;
  }
  if (normalized === 'attention' || normalized === 'medium') {
    return styles.statusWarning;
  }
  if (normalized === 'critical' || normalized === 'high') {
    return styles.statusDanger;
  }
  return styles.statusNeutral;
};

const signalStatusToneClass = (status?: string | null): string => {
  const normalized = (status ?? '').toLowerCase();
  if (normalized === 'active') {
    return styles.statusSuccess;
  }
  if (normalized === 'draft') {
    return styles.statusWarning;
  }
  if (normalized === 'archived') {
    return styles.statusNeutral;
  }
  return styles.statusNeutral;
};

const qualityLabel = (signal: RawSignalSummaryDto): string => {
  const label = signal.quality?.label;
  if (label && QUALITY_LABELS[label]) {
    return QUALITY_LABELS[label];
  }
  const status = signal.quality?.status;
  return status ? QUALITY_LABELS[status] ?? label ?? status : label || '-';
};

const sampleValueLabel = (value: unknown): string => {
  if (value === undefined || value === null) {
    return '-';
  }
  if (typeof value === 'boolean') {
    return value ? 'да' : 'нет';
  }
  if (typeof value === 'string') {
    return HISTORY_VALUE_LABELS[value] ?? RUN_STATUS_LABELS[value] ?? value;
  }
  if (typeof value === 'number') {
    return String(value);
  }
  return JSON.stringify(value);
};

export const RawSignalRegistryPage: React.FC = () => {
  const { navigate } = useRouter();
  const queryClient = useQueryClient();
  const [search, setSearch] = useState('');
  const [sourceId, setSourceId] = useState('all');
  const [signalType, setSignalType] = useState('all');
  const [category, setCategory] = useState('all');
  const [domain, setDomain] = useState('all');
  const [qualityStatus, setQualityStatus] = useState('all');
  const [status, setStatus] = useState('active');
  const [hasWarnings, setHasWarnings] = useState<'all' | 'true' | 'false'>('all');
  const [required, setRequired] = useState<'all' | 'true' | 'false'>('all');
  const [usedInMetrics, setUsedInMetrics] = useState<'all' | 'true' | 'false'>('all');
  const [sort, setSort] = useState('code');
  const [selectedSignalId, setSelectedSignalId] = useState('');
  const [signalModalMode, setSignalModalMode] = useState<'create' | 'edit' | null>(null);
  const [signalForm, setSignalForm] = useState<SignalFormState>(() => defaultSignalForm(''));
  const [savingSignal, setSavingSignal] = useState(false);

  const query = useMemo<RawSignalRegistryQuery>(
    () => ({
      query: search,
      signalType: filterValue(signalType),
      sourceId: filterValue(sourceId),
      category: filterValue(category),
      domain: filterValue(canonicalDomainCode(domain)),
      qualityStatus: filterValue(qualityStatus),
      status: filterValue(status),
      required: booleanFilter(required),
      usedInMetrics: booleanFilter(usedInMetrics),
      hasWarnings: booleanFilter(hasWarnings),
      offset: 0,
      limit: 200,
      sort,
    }),
    [category, domain, hasWarnings, qualityStatus, required, search, signalType, sort, sourceId, status, usedInMetrics]
  );

  const registryQuery = useRawSignalRegistry(query);
  const filtersQuery = useRawSignalFilters();
  const registry = registryQuery.data;
  const filters = filtersQuery.data;
  const signals = registry?.items ?? [];
  const sources = registry?.sources ?? filters?.sources ?? [];
  const facets = filters?.facets ?? registry?.facets;
  const totalSignalsCount =
    registry?.pageMeta.total ??
    (registry ? signals.length : sources.reduce((sum, source) => sum + source.signalsCount, 0));
  const selectedSignal = signals.find((signal) => signal.id === selectedSignalId) ?? signals[0] ?? null;
  const detailQuery = useRawSignalDetail(selectedSignal?.id);
  const selectedDetail = detailQuery.data?.signal.id === selectedSignal?.id ? detailQuery.data : undefined;

  useEffect(() => {
    if (!signals.length) {
      setSelectedSignalId('');
      return;
    }
    if (!selectedSignalId || !signals.some((signal) => signal.id === selectedSignalId)) {
      setSelectedSignalId(signals[0].id);
    }
  }, [selectedSignalId, signals]);

  const sidebarItems = useMemo(
    () => [
      {
        id: 'all',
        label: 'Все источники',
        icon: <DatabaseZap size={16} />,
        count: sources.reduce((sum, source) => sum + source.signalsCount, 0),
      },
      ...sources.map((source) => ({
        id: source.id,
        label: displaySourceName(source),
        count: source.signalsCount,
      })),
    ],
    [sources]
  );

  const selectedSource = sources.find((source) => source.id === sourceId);
  const defaultSourceId = sourceId !== 'all' ? sourceId : sources[0]?.id ?? '';
  const counts = registry?.counts;
  const signalTypeTabs = [
    { id: 'all', label: 'Все сигналы', count: counts?.all ?? totalSignalsCount },
    { id: 'raw', label: 'Сырые', count: counts?.raw ?? facets?.signalTypes?.find((facet) => facet.value === 'raw')?.count ?? 0 },
    { id: 'derived', label: 'Производные', count: counts?.derived ?? facets?.signalTypes?.find((facet) => facet.value === 'derived')?.count ?? 0 },
  ];

  const invalidateSignalRegistry = async () => {
    await Promise.all([
      queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'raw-signals'] }),
      queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'raw-signal-detail'] }),
      queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'raw-signal-filters'] }),
    ]);
  };

  const openCreateSignal = () => {
    const defaultCategory = facets?.categories?.find((facet) => Boolean(facet.value.trim()))?.value ?? '';
    setSignalForm(defaultSignalForm(defaultSourceId, defaultCategory));
    setSignalModalMode('create');
  };

  const openEditSignal = () => {
    if (!selectedSignal) {
      return;
    }
    setSignalForm({
      ...signalToForm(selectedSignal, selectedDetail?.source?.id),
      derivedSignalCodes: (selectedDetail?.derivedSignals ?? []).join(', '),
      sourceSignalCodes: (selectedDetail?.sourceSignals ?? []).join(', '),
    });
    setSignalModalMode('edit');
  };

  const closeSignalModal = () => {
    if (!savingSignal) {
      setSignalModalMode(null);
    }
  };

  const buildSignalPayload = (): SignalUpsertPayload => {
    if (!signalForm.code.trim() || !signalForm.displayName.trim() || !signalForm.sourceId.trim() || !signalForm.category.trim()) {
      throw new Error('Код, название, источник и категория обязательны');
    }
    return {
      code: signalForm.code.trim(),
      displayName: signalForm.displayName.trim(),
      category: signalForm.category.trim(),
      signalType: signalForm.signalType || 'raw',
      status: signalForm.status || 'active',
      sourceId: signalForm.sourceId,
      dataType: signalForm.dataType || 'integer',
      unit: signalForm.unit.trim() || undefined,
      frequency: signalForm.frequency || 'per_run',
      required: signalForm.required,
      description: signalForm.description.trim() || signalForm.displayName.trim(),
      owner: signalForm.owner.trim() || undefined,
      domains: canonicalDomainCodes(csvToList(signalForm.domains)),
      derivedSignalCodes: csvToList(signalForm.derivedSignalCodes),
      sourceSignalCodes: csvToList(signalForm.sourceSignalCodes),
      formula: signalForm.formula.trim() || undefined,
      formulaConfig: jsonObjectOrUndefined(signalForm.formulaConfig, 'Конфигурация формулы'),
      qualityThresholds: jsonObjectOrUndefined(signalForm.qualityThresholds, 'Пороги качества'),
      ...withChangedBy({}),
    };
  };

  const handleSaveSignal = async (event: React.FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    let payload: SignalUpsertPayload;
    try {
      payload = buildSignalPayload();
    } catch (error) {
      toast.error(error instanceof Error ? error.message : 'Проверьте поля сигнала');
      return;
    }

    setSavingSignal(true);
    try {
      const detail = signalModalMode === 'edit' && selectedSignal
        ? await agentOpsGovernanceApi.updateSignal(selectedSignal.id, payload)
        : await agentOpsGovernanceApi.createSignal(payload);
      setSourceId(detail.signal.source?.id || signalForm.sourceId || 'all');
      setSignalType(detail.signal.signalType || signalForm.signalType || 'all');
      setSelectedSignalId(detail.signal.id);
      setSignalModalMode(null);
      await invalidateSignalRegistry();
      toast.success(signalModalMode === 'edit' ? 'Сигнал обновлен' : 'Сигнал создан');
    } catch (error) {
      toast.error(error instanceof Error ? error.message : 'Не удалось сохранить сигнал');
    } finally {
      setSavingSignal(false);
    }
  };

  const handleSignalStatus = async (nextStatus: string) => {
    if (!selectedSignal) {
      return;
    }
    try {
      const detail = await agentOpsGovernanceApi.updateSignalStatus(selectedSignal.id, {
        status: nextStatus,
        ...withChangedBy({}),
      });
      setSelectedSignalId(detail.signal.id);
      await invalidateSignalRegistry();
      toast.success('Статус сигнала обновлен');
    } catch (error) {
      toast.error(error instanceof Error ? error.message : 'Не удалось обновить статус');
    }
  };

  return (
    <AgentOpsGovernanceTemplate
      title="Реестр сигналов"
      subtitle="Единый реестр сырых и производных сигналов, используемых при расчете метрик оценки агентов."
      toolbar={
        <>
          <button type="button" className={styles.primaryButton} onClick={openCreateSignal}>
            <Plus size={16} />
            Добавить сигнал
          </button>
          <span className={styles.catalogCount}>
            <GitBranch size={14} />
            {totalSignalsCount} сигналов
          </span>
        </>
      }
      hideHeader
    >
      <div className={styles.catalogShell}>
        <FilterSidebar
          title="Источники сигналов"
          items={sidebarItems}
          activeId={sourceId}
          onSelect={setSourceId}
          className={styles.catalogGroupSidebar}
        />

        <div className={styles.catalogWorkspace}>
          <header className={styles.pageHeader}>
            <div className={styles.titleBlock}>
              <h1 className={styles.pageTitle}>Реестр сигналов</h1>
              <p className={styles.pageSubtitle}>Единый реестр сырых и производных сигналов, используемых при расчете метрик оценки агентов.</p>
            </div>
            <div className={styles.toolbar}>
              <button type="button" className={styles.primaryButton} onClick={openCreateSignal}>
                <Plus size={16} />
                Добавить сигнал
              </button>
              <span className={styles.catalogCount}>
                <GitBranch size={14} />
                {totalSignalsCount} сигналов
              </span>
            </div>
          </header>

          <div className={styles.catalogWorkspaceGrid}>
        <main className={styles.catalogMain}>
          <div className={styles.tabs}>
            {signalTypeTabs.map((tab) => (
              <button
                type="button"
                key={tab.id}
                className={`${styles.tabButton} ${signalType === tab.id ? styles.tabButtonActive : ''}`}
                onClick={() => setSignalType(tab.id)}
              >
                {tab.label}
                <span className={styles.groupPill}>{tab.count}</span>
              </button>
            ))}
          </div>

          <div className={styles.catalogToolbar}>
            <label className={styles.searchControl}>
              <Search size={16} />
              <input
                id="raw-signal-search"
                value={search}
                onChange={(event) => setSearch(event.target.value)}
                placeholder="Поиск сигналов"
                aria-label="Поиск сигналов"
              />
            </label>
            <div className={styles.compactSelect}>
              <label htmlFor="raw-signal-category">Категория</label>
              <select id="raw-signal-category" value={category} onChange={(event) => setCategory(event.target.value)}>
                <option value="all">Все</option>
                {(facets?.categories ?? []).map((facet) => (
                  <option key={facet.value} value={facet.value}>
                    {displayCategory(facet.value)}
                  </option>
                ))}
              </select>
            </div>
            <div className={styles.compactSelect}>
              <label htmlFor="raw-signal-domain">Домен</label>
              <select id="raw-signal-domain" value={domain} onChange={(event) => setDomain(event.target.value)}>
                <option value="all">Все</option>
                {(facets?.domains ?? []).map((facet) => (
                  <option key={canonicalDomainCode(facet.value)} value={canonicalDomainCode(facet.value)}>
                    {displayDomain(facet.value)}
                  </option>
                ))}
              </select>
            </div>
            <div className={styles.compactSelect}>
              <label htmlFor="raw-signal-quality">Качество</label>
              <select id="raw-signal-quality" value={qualityStatus} onChange={(event) => setQualityStatus(event.target.value)}>
                <option value="all">Все</option>
                <option value="excellent">Отлично</option>
                <option value="good">Хорошо</option>
                <option value="good_with_warnings">Есть предупреждения</option>
                <option value="attention">Требует внимания</option>
                <option value="critical">Критично</option>
              </select>
            </div>
            <div className={styles.compactSelect}>
              <label htmlFor="raw-signal-status">Статус</label>
              <select id="raw-signal-status" value={status} onChange={(event) => setStatus(event.target.value)}>
                <option value="active">Активен</option>
                <option value="draft">Черновик</option>
                <option value="archived">Архив</option>
                <option value="all">Все</option>
              </select>
            </div>
            <div className={styles.compactSelect}>
              <label htmlFor="raw-signal-warnings">Предупреждения</label>
              <select
                id="raw-signal-warnings"
                value={hasWarnings}
                onChange={(event) => setHasWarnings(event.target.value as typeof hasWarnings)}
              >
                <option value="all">Все</option>
                <option value="true">Есть</option>
                <option value="false">Нет</option>
              </select>
            </div>
            <div className={styles.compactSelect}>
              <label htmlFor="raw-signal-required">Обязательный</label>
              <select
                id="raw-signal-required"
                value={required}
                onChange={(event) => setRequired(event.target.value as typeof required)}
              >
                <option value="all">Все</option>
                <option value="true">Да</option>
                <option value="false">Нет</option>
              </select>
            </div>
            <div className={styles.compactSelect}>
              <label htmlFor="raw-signal-used-in-metrics">В метриках</label>
              <select
                id="raw-signal-used-in-metrics"
                value={usedInMetrics}
                onChange={(event) => setUsedInMetrics(event.target.value as typeof usedInMetrics)}
              >
                <option value="all">Все</option>
                <option value="true">Да</option>
                <option value="false">Нет</option>
              </select>
            </div>
            <div className={styles.compactSelect}>
              <label htmlFor="raw-signal-sort">Сортировка</label>
              <select id="raw-signal-sort" value={sort} onChange={(event) => setSort(event.target.value)}>
                <option value="code">Код</option>
                <option value="source">Источник</option>
                <option value="category">Категория</option>
                <option value="quality">Качество</option>
                <option value="missingRate">Доля пропусков</option>
                <option value="lastSeen">Последнее наблюдение</option>
                <option value="usedInMetrics">Использование в метриках</option>
              </select>
            </div>
            <span className={styles.catalogCount}>
              <Filter size={14} />
              {selectedSource ? displaySourceName(selectedSource) : 'Все источники'}
            </span>
          </div>

          {registryQuery.isLoading && !registry ? (
            <div className={styles.loadingState}>Загружаем реестр сигналов...</div>
          ) : registryQuery.error instanceof Error ? (
            <div className={styles.errorState}>Не удалось загрузить реестр: {registryQuery.error.message}</div>
          ) : (
            <div className={styles.tableWrap}>
              <table className={`${styles.dataTable} ${styles.rawSignalTable}`}>
                <thead>
                  <tr>
                    <th>Сигнал</th>
                    <th>Вид</th>
                    <th>Статус</th>
                    <th>Категория</th>
                    <th>Источник</th>
                    <th>Тип данных</th>
                    <th>Ед.</th>
                    <th>Формула</th>
                    <th>Связи</th>
                    <th>Метрики</th>
                    <th>Домены</th>
                    <th>Качество данных</th>
                    <th>Доля пропусков</th>
                    <th>Свежесть</th>
                    <th>Объем 24ч</th>
                    <th>Δ объема</th>
                    <th>Владелец</th>
                  </tr>
                </thead>
                <tbody>
                  {signals.length === 0 ? (
                    <tr>
                      <td colSpan={17}>
                        <div className={styles.emptyState}>Сигналы по текущим фильтрам не найдены.</div>
                      </td>
                    </tr>
                  ) : (
                    signals.map((signal) => (
                      <tr
                        key={signal.id}
                        className={selectedSignal?.id === signal.id ? styles.selectedTableRow : undefined}
                        onClick={() => setSelectedSignalId(signal.id)}
                      >
                        <td>
                          <div className={styles.metricNameCell}>
                            <span className={styles.metricName}>{displaySignalName(signal)}</span>
                            <span className={styles.metricCode}>{signal.code}</span>
                          </div>
                        </td>
                        <td>
                          <span className={styles.groupPill}>{displaySignalType(signal.signalType)}</span>
                        </td>
                        <td>
                          <span className={`${styles.statusPill} ${signalStatusToneClass(signal.status)}`}>
                            {displaySignalStatus(signal.status)}
                          </span>
                        </td>
                        <td>{displayCategory(signal.category)}</td>
                        <td>{displaySourceName(signal.source)}</td>
                        <td>{displayDataType(signal.dataType)}</td>
                        <td>{displayUnit(signal.unit)}</td>
                        <td className={styles.catalogFormulaCell}>{displayFormula(signal)}</td>
                        <td>{signal.signalType === 'derived' ? signal.sourceSignalCount ?? 0 : signal.derivedSignalCount}</td>
                        <td>{signal.usedInMetricsCount}</td>
                        <td className={styles.catalogTextCell}>{displayDomains(signal.domains)}</td>
                        <td>
                          <span className={`${styles.statusPill} ${qualityToneClass(signal.quality.status)}`}>
                            {qualityLabel(signal)}
                          </span>
                        </td>
                        <td>{formatRate(signal.quality.missingRate)}</td>
                        <td>{formatSeconds(signal.quality.freshnessSeconds)}</td>
                        <td>{formatCompactNumber(signal.quality.volume24h ?? signal.quality.volume7d)}</td>
                        <td className={Math.abs(signal.quality.volumeDeltaPercent ?? 0) >= 20 ? styles.warnValue : undefined}>
                          {formatDeltaPercent(signal.quality.volumeDeltaPercent)}
                        </td>
                        <td>{signal.owner || '-'}</td>
                      </tr>
                    ))
                  )}
                </tbody>
              </table>
            </div>
          )}
        </main>

        <aside className={styles.metricDetailDrawer}>
          {selectedSignal ? (
            <>
              <div className={styles.metricDrawerHeader}>
                <div>
                  <h2>{displaySignalName(selectedSignal)}</h2>
                  <div className={styles.cardMeta}>
                    <span className={styles.groupPill}>{selectedSignal.code}</span>
                    <span className={styles.groupPill}>{displaySignalType(selectedSignal.signalType)}</span>
                    <span className={`${styles.statusPill} ${signalStatusToneClass(selectedSignal.status)}`}>
                      {displaySignalStatus(selectedSignal.status)}
                    </span>
                    <span className={`${styles.statusPill} ${qualityToneClass(selectedSignal.quality.status)}`}>
                      {qualityLabel(selectedSignal)}
                    </span>
                  </div>
                </div>
                <div className={styles.drawerActions}>
                  <button type="button" className={styles.iconButton} onClick={openEditSignal} title="Редактировать">
                    <Edit3 size={16} />
                  </button>
                  {selectedSignal.status === 'archived' ? (
                    <button type="button" className={styles.iconButton} onClick={() => handleSignalStatus('active')} title="Активировать">
                      <CheckCircle2 size={16} />
                    </button>
                  ) : (
                    <button type="button" className={styles.iconButton} onClick={() => handleSignalStatus('archived')} title="Архивировать">
                      <Archive size={16} />
                    </button>
                  )}
                </div>
              </div>

              <section className={styles.drawerSection}>
                <h3>Общая информация</h3>
                <div className={styles.detailList}>
                  <div className={styles.detailRow}>
                    <span>Категория</span>
                    <strong>{displayCategory(selectedSignal.category)}</strong>
                  </div>
                  <div className={styles.detailRow}>
                    <span>Вид сигнала</span>
                    <strong>{displaySignalType(selectedSignal.signalType)}</strong>
                  </div>
                  <div className={styles.detailRow}>
                    <span>Статус</span>
                    <strong>{displaySignalStatus(selectedSignal.status)}</strong>
                  </div>
                  <div className={styles.detailRow}>
                    <span>Источник</span>
                    <button
                      type="button"
                      className={styles.ghostButton}
                      onClick={() => navigate('/agentops/source-health')}
                    >
                      {displaySourceName(selectedSignal.source)}
                    </button>
                  </div>
                  <div className={styles.detailRow}>
                    <span>Тип данных</span>
                    <strong>{displayDataType(selectedSignal.dataType)}</strong>
                  </div>
                  <div className={styles.detailRow}>
                    <span>Единица</span>
                    <strong>{displayUnit(selectedSignal.unit)}</strong>
                  </div>
                  <div className={styles.detailRow}>
                    <span>Частота</span>
                    <strong>{displayFrequency(selectedSignal.frequency)}</strong>
                  </div>
                  <div className={styles.detailRow}>
                    <span>Формула</span>
                    <strong>{selectedSignal.formula || '-'}</strong>
                  </div>
                  <div className={styles.detailRow}>
                    <span>Обязательный</span>
                    <strong>{selectedSignal.required ? 'Да' : 'Нет'}</strong>
                  </div>
                  <div className={styles.detailRow}>
                    <span>Изменил</span>
                    <strong>{displayActor(selectedSignal.changedBy)}</strong>
                  </div>
                  <div className={styles.detailRow}>
                    <span>Владелец</span>
                    <strong>{selectedSignal.owner || '-'}</strong>
                  </div>
                </div>
              </section>

              <section className={styles.drawerSection}>
                <h3>Описание</h3>
                <p>{displaySignalDescription(selectedSignal)}</p>
                <div className={styles.cardMeta}>
                  {selectedSignal.domains.map((item) => (
                    <span className={styles.groupPill} key={item}>
                      {displayDomain(item)}
                    </span>
                  ))}
                </div>
              </section>

              <section className={styles.drawerSection}>
                <h3>Формула и источники</h3>
                <div className={styles.formulaBox}>{selectedSignal.formula || 'Для сырого сигнала формула не задана.'}</div>
                <div className={styles.cardMeta}>
                  {(selectedDetail?.sourceSignals ?? []).map((item) => (
                    <span className={styles.groupPill} key={item}>
                      {displayDerivedSignal(item)}
                    </span>
                  ))}
                  {!detailQuery.isLoading && !(selectedDetail?.sourceSignals ?? []).length ? (
                    <span className={styles.emptyInline}>Исходные сигналы не указаны.</span>
                  ) : null}
                </div>
              </section>

              <section className={styles.drawerSection}>
                  <h3>Последние наблюдения</h3>
                <div className={styles.detailList}>
                  {(selectedDetail?.sampleValues ?? []).slice(0, 5).map((sample, index) => (
                    <div className={styles.rawSampleRow} key={`${selectedSignal.id}-sample-${index}`}>
                      {Object.entries(sample).map(([key, value]) => (
                        <span key={key}>
                          <small>{displaySampleKey(key)}</small>
                          <strong>{sampleValueLabel(value)}</strong>
                        </span>
                      ))}
                    </div>
                  ))}
                  {detailQuery.isLoading && !selectedDetail ? (
                    <div className={styles.loadingState}>Загружаем значения...</div>
                  ) : null}
                  {!detailQuery.isLoading && !(selectedDetail?.sampleValues ?? []).length ? (
                    <div className={styles.emptyState}>По этому сигналу пока нет фактических наблюдений в истории запусков.</div>
                  ) : null}
                </div>
              </section>

              <section className={styles.drawerSection}>
                <h3>Используется в метриках ({selectedDetail?.metrics.length ?? selectedSignal.usedInMetricsCount})</h3>
                <div className={styles.detailList}>
                  {(selectedDetail?.metrics ?? []).map((metric) => (
                    <div className={styles.detailRow} key={metric.metricId}>
                      <button
                        type="button"
                        className={styles.ghostButton}
                        onClick={() => navigate('/agentops/metric-catalog')}
                      >
                        {displayMetricName(metric)}
                      </button>
                      <strong>{displayMetricRole(metric.role)} · {formatConfidence(metric.confidence)}</strong>
                    </div>
                  ))}
                  {detailQuery.isLoading && !selectedDetail ? (
                    <div className={styles.loadingState}>Загружаем метрики...</div>
                  ) : null}
                  {!detailQuery.isLoading && !(selectedDetail?.metrics ?? []).length ? (
                    <div className={styles.emptyState}>Этот сигнал пока не связан с метриками.</div>
                  ) : null}
                </div>
              </section>

              <section className={styles.drawerSection}>
                <h3>Связанные запуски ({selectedDetail?.relatedRuns?.length ?? 0})</h3>
                <div className={styles.detailList}>
                  {(selectedDetail?.relatedRuns ?? []).slice(0, 6).map((run, index) => (
                    <div className={styles.rawSampleRow} key={`${run.runId ?? run.runKey ?? index}`}>
                      <span>
                        <small>ID запуска</small>
                        <strong>{run.runKey || run.runId || '-'}</strong>
                      </span>
                      <span>
                        <small>агент</small>
                        <strong>{run.agentName || '-'}</strong>
                      </span>
                      <span>
                        <small>значение</small>
                        <strong>{run.value ?? '-'}</strong>
                      </span>
                      <span>
                        <small>статус</small>
                        <strong>{displayRunStatus(run.verdict || run.status)}</strong>
                      </span>
                    </div>
                  ))}
                  {detailQuery.isLoading && !selectedDetail ? (
                    <div className={styles.loadingState}>Загружаем связанные запуски...</div>
                  ) : null}
                  {!detailQuery.isLoading && !(selectedDetail?.relatedRuns ?? []).length ? (
                    <div className={styles.emptyState}>Связанных запусков пока нет.</div>
                  ) : null}
                </div>
              </section>

              <div className={styles.drawerThresholdGrid}>
                <div>
                  <span>Доля пропусков</span>
                  <strong>{formatRate(selectedSignal.quality.missingRate)}</strong>
                </div>
                <div>
                  <span>Свежесть</span>
                  <strong>{formatSeconds(selectedSignal.quality.freshnessSeconds)}</strong>
                </div>
                <div>
                  <span>Объем за 7 дней</span>
                  <strong>{formatCompactNumber(selectedSignal.quality.volume7d)}</strong>
                </div>
                <div>
                  <span>Объем за 24 часа</span>
                  <strong>{formatCompactNumber(selectedSignal.quality.volume24h)}</strong>
                </div>
                <div>
                  <span>Отклонение объема</span>
                  <strong className={Math.abs(selectedSignal.quality.volumeDeltaPercent ?? 0) >= 20 ? styles.warnValue : undefined}>
                    {formatDeltaPercent(selectedSignal.quality.volumeDeltaPercent)}
                  </strong>
                </div>
                <div>
                  <span>Дубли</span>
                  <strong>{formatRate(selectedSignal.quality.duplicateRate)}</strong>
                </div>
                <div>
                  <span>Последнее наблюдение</span>
                  <strong>{formatDateTime(selectedSignal.lastSeenAt)}</strong>
                </div>
              </div>

              <section className={styles.drawerSection}>
                <h3>Зависимые сигналы</h3>
                <div className={styles.cardMeta}>
                  {(selectedDetail?.derivedSignals ?? []).map((item) => (
                    <span className={styles.groupPill} key={item}>
                      {displayDerivedSignal(item)}
                    </span>
                  ))}
                  {!detailQuery.isLoading && !(selectedDetail?.derivedSignals ?? []).length ? (
                    <span className={styles.emptyInline}>Зависимые сигналы не указаны.</span>
                  ) : null}
                </div>
              </section>

              <section className={styles.drawerSection}>
                <h3>Предупреждения качества</h3>
                <div className={styles.eventList}>
                  {(selectedDetail?.warnings ?? []).map((warning, index) => (
                    <article className={styles.eventCard} key={`${warning.title}-${index}`}>
                      <div className={styles.eventHeader}>
                        <span className={styles.insightTitle}>{displayEventTitle(warning.title, 'Предупреждение')}</span>
                        <StatusPill value={warning.severity || 'medium'} />
                      </div>
                      <div className={styles.insightDescription}>
                        {displayEventDescription(warning.description, warning.metricImpact)}
                      </div>
                      <div className={styles.kpiMeta}>
                        <AlertTriangle size={14} />
                        {warning.metricImpact || formatDateTime(warning.detectedAt)}
                      </div>
                    </article>
                  ))}
                  {detailQuery.isLoading && !selectedDetail ? (
                    <div className={styles.loadingState}>Проверяем предупреждения...</div>
                  ) : null}
                  {!detailQuery.isLoading && !(selectedDetail?.warnings ?? []).length ? (
                    <div className={styles.emptyState}>Активных предупреждений нет.</div>
                  ) : null}
                </div>
              </section>

              <section className={styles.drawerSection}>
                <h3>История изменений</h3>
                <div className={styles.eventList}>
                  {(selectedDetail?.history ?? []).slice(0, 5).map((event) => (
                    <article className={styles.formulaBox} key={event.id}>
                      {displayHistoryAction(event.action)} · {displayActor(event.actor)} · {formatDateTime(event.createdAt)}
                      {formatHistoryDetails(event.details) ? ` · ${formatHistoryDetails(event.details)}` : ''}
                    </article>
                  ))}
                  {detailQuery.isLoading && !selectedDetail ? (
                    <div className={styles.loadingState}>Загружаем историю изменений...</div>
                  ) : null}
                  {!detailQuery.isLoading && !(selectedDetail?.history ?? []).length ? (
                    <div className={styles.emptyState}>История изменений пока пустая.</div>
                  ) : null}
                </div>
              </section>

              <section className={styles.drawerSection}>
                <h3>Последние события</h3>
                <div className={styles.eventList}>
                  {(selectedDetail?.events ?? []).slice(0, 5).map((event) => (
                    <article className={styles.eventCard} key={event.id}>
                      <div className={styles.eventHeader}>
                        <span className={styles.insightTitle}>
                          {displayEventTitle(event.title, event.eventType || 'Событие')}
                        </span>
                        <StatusPill value={event.severity} />
                      </div>
                      <div className={styles.insightDescription}>{displayEventDescription(event.description)}</div>
                      <div className={styles.kpiMeta}>
                        <AlertTriangle size={14} />
                        {formatDateTime(event.detectedAt)}
                      </div>
                    </article>
                  ))}
                  {detailQuery.isLoading && !selectedDetail ? (
                    <div className={styles.loadingState}>Загружаем события...</div>
                  ) : null}
                  {!detailQuery.isLoading && !(selectedDetail?.events ?? []).length ? (
                    <div className={styles.emptyState}>Событий для сигнала нет.</div>
                  ) : null}
                </div>
              </section>
            </>
          ) : registryQuery.isLoading ? (
            <div className={styles.loadingState}>Выбираем сигнал...</div>
          ) : (
            <div className={styles.emptyState}>Выберите сигнал в таблице.</div>
          )}
        </aside>
          </div>
        </div>
      </div>

      {signalModalMode ? (
        <div className={styles.modalBackdrop} role="presentation">
          <form className={styles.metricFormModal} onSubmit={handleSaveSignal}>
            <div className={styles.modalHeader}>
              <div>
                <h2>{signalModalMode === 'edit' ? 'Редактировать сигнал' : 'Новый сигнал'}</h2>
                <p>Опишите источник, формулу, качество и связи сигнала с метриками.</p>
              </div>
              <button type="button" className={styles.iconButton} onClick={closeSignalModal} disabled={savingSignal}>
                <X size={18} />
              </button>
            </div>

            <div className={styles.metricFormGrid}>
              <label>
                Код
                <input className={styles.input} value={signalForm.code} onChange={(event) => setSignalForm({ ...signalForm, code: event.target.value })} />
              </label>
              <label>
                Название
                <input className={styles.input} value={signalForm.displayName} onChange={(event) => setSignalForm({ ...signalForm, displayName: event.target.value })} />
              </label>
              <label>
                Вид
                <select className={styles.select} value={signalForm.signalType} onChange={(event) => setSignalForm({ ...signalForm, signalType: event.target.value })}>
                  <option value="raw">Сырой</option>
                  <option value="derived">Производный</option>
                </select>
              </label>
              <label>
                Статус
                <select className={styles.select} value={signalForm.status} onChange={(event) => setSignalForm({ ...signalForm, status: event.target.value })}>
                  <option value="draft">Черновик</option>
                  <option value="active">Активен</option>
                  <option value="archived">Архив</option>
                </select>
              </label>
              <label>
                Источник
                <select className={styles.select} value={signalForm.sourceId} onChange={(event) => setSignalForm({ ...signalForm, sourceId: event.target.value })}>
                  <option value="">Выберите источник</option>
                  {sources.map((source) => (
                    <option key={source.id} value={source.id}>
                      {displaySourceName(source)}
                    </option>
                  ))}
                </select>
              </label>
              <label>
                Категория
                <select className={styles.select} value={signalForm.category} onChange={(event) => setSignalForm({ ...signalForm, category: event.target.value })}>
                  <option value="">Выберите категорию</option>
                  {(facets?.categories ?? []).map((facet) => (
                    <option key={facet.value} value={facet.value}>
                      {displayCategory(facet.value)}
                    </option>
                  ))}
                  {signalForm.category && !(facets?.categories ?? []).some((facet) => facet.value === signalForm.category) ? (
                    <option value={signalForm.category}>{displayCategory(signalForm.category)}</option>
                  ) : null}
                </select>
              </label>
              <label>
                Тип данных
                <select className={styles.select} value={signalForm.dataType} onChange={(event) => setSignalForm({ ...signalForm, dataType: event.target.value })}>
                  <option value="integer">Целое</option>
                  <option value="decimal">Дробное</option>
                  <option value="boolean">Булево</option>
                  <option value="string">Строка</option>
                </select>
              </label>
              <label>
                Единица
                <input className={styles.input} value={signalForm.unit} onChange={(event) => setSignalForm({ ...signalForm, unit: event.target.value })} />
              </label>
              <label>
                Частота
                <select className={styles.select} value={signalForm.frequency} onChange={(event) => setSignalForm({ ...signalForm, frequency: event.target.value })}>
                  <option value="per_run">на запуск</option>
                  <option value="per_query">на запрос</option>
                  <option value="per_scenario">на сценарий</option>
                </select>
              </label>
              <label className={styles.checkboxLine}>
                <input type="checkbox" checked={signalForm.required} onChange={(event) => setSignalForm({ ...signalForm, required: event.target.checked })} />
                Обязательный сигнал
              </label>
              <label className={styles.formWide}>
                Описание
                <textarea className={styles.input} rows={3} value={signalForm.description} onChange={(event) => setSignalForm({ ...signalForm, description: event.target.value })} />
              </label>
              <label>
                Владелец
                <input className={styles.input} value={signalForm.owner} onChange={(event) => setSignalForm({ ...signalForm, owner: event.target.value })} />
              </label>
              <label>
                Домены
                <input className={styles.input} value={signalForm.domains} onChange={(event) => setSignalForm({ ...signalForm, domains: event.target.value })} placeholder="RAG, Финансы, Безопасность" />
              </label>
              <label className={styles.formWide}>
                Формула
                <input className={styles.input} value={signalForm.formula} onChange={(event) => setSignalForm({ ...signalForm, formula: event.target.value })} placeholder="prompt_tokens + completion_tokens" />
              </label>
              <label>
                Исходные сигналы
                <input className={styles.input} value={signalForm.sourceSignalCodes} onChange={(event) => setSignalForm({ ...signalForm, sourceSignalCodes: event.target.value })} placeholder="prompt_tokens, completion_tokens" />
              </label>
              <label>
                Производные сигналы
                <input className={styles.input} value={signalForm.derivedSignalCodes} onChange={(event) => setSignalForm({ ...signalForm, derivedSignalCodes: event.target.value })} placeholder="total_tokens, token_waste_rate" />
              </label>
              <label className={styles.formWide}>
                Конфигурация формулы JSON
                <textarea className={styles.input} rows={4} value={signalForm.formulaConfig} onChange={(event) => setSignalForm({ ...signalForm, formulaConfig: event.target.value })} />
              </label>
              <label className={styles.formWide}>
                Пороги качества JSON
                <textarea className={styles.input} rows={4} value={signalForm.qualityThresholds} onChange={(event) => setSignalForm({ ...signalForm, qualityThresholds: event.target.value })} placeholder='{"missingRateWarning":0.0002,"freshnessWarningSeconds":300}' />
              </label>
            </div>

            <div className={styles.modalFooter}>
              <button type="button" className={styles.secondaryButton} onClick={closeSignalModal} disabled={savingSignal}>
                Отмена
              </button>
              <button type="submit" className={styles.primaryButton} disabled={savingSignal}>
                {savingSignal ? 'Сохраняем...' : 'Сохранить'}
              </button>
            </div>
          </form>
        </div>
      ) : null}
    </AgentOpsGovernanceTemplate>
  );
};
