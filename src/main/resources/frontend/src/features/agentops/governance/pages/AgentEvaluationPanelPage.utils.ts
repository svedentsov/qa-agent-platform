import { AgentEvaluationPanelResponse } from '../types';
import styles from '../styles/AgentOpsGovernance.module.css';

const statusLabels: Record<string, string> = {
  pass: 'Пройдено',
  passed: 'Пройдено',
  success: 'Успешно',
  successful: 'Успешно',
  good: 'Хорошо',
  warn: 'Требует внимания',
  warning: 'Требует внимания',
  attention: 'Требует внимания',
  fail: 'Провалено',
  failed: 'Провалено',
  blocked: 'Заблокировано',
  critical: 'Критично',
  no_data: 'Нет данных',
  unknown: 'Неизвестно',
  approvable: 'Можно утвердить',
  requires_attention: 'Требует внимания',
};

const groupLabels: Record<string, string> = {
  overall_score: 'Общий балл',
  functional_quality: 'Функц. качество',
  reliability: 'Надежность',
  security: 'Безопасность',
  compliance: 'Комплаенс',
  performance: 'Производительность',
  cost: 'Стоимость',
  reproducibility: 'Воспроизводимость',
  coverage: 'Покрытие',
  approval_rate: 'Доля одобрения',
  regression_risk: 'Риск регрессии',
};

export const tabLabels: Record<'input' | 'output' | 'signals' | 'metrics' | 'trace' | 'artifacts', string> = {
  input: 'Вход',
  output: 'Выход',
  signals: 'Сигналы',
  metrics: 'Метрики',
  trace: 'Трасса',
  artifacts: 'Артефакты',
};

export type PanelData = AgentEvaluationPanelResponse;
export type FailedAssertion = PanelData['failedAssertions'][number];
export type AgentCatalogItem = PanelData['agentCatalog'][number]['agents'][number];
export type KpiItem = PanelData['kpis'][number];

export const buildSearch = (params: Record<string, string | number | boolean | null | undefined>) => {
  const search = new URLSearchParams();
  Object.entries(params).forEach(([key, value]) => {
    if (value !== undefined && value !== null && value !== '') {
      search.set(key, String(value));
    }
  });
  const value = search.toString();
  return value ? `?${value}` : '';
};

export const normalize = (value?: string | null) => value?.toLowerCase().trim() ?? '';

export const toneClass = (value?: string | null) => {
  const normalized = normalize(value);
  if (normalized.includes('block') || normalized.includes('critical') || normalized.includes('fail') || normalized.includes('error')) {
    return styles.evaluationToneFail;
  }
  if (normalized.includes('warn') || normalized.includes('attention') || normalized.includes('medium') || normalized.includes('degrad')) {
    return styles.evaluationToneWarn;
  }
  if (normalized.includes('pass') || normalized.includes('success') || normalized.includes('good') || normalized.includes('approv')) {
    return styles.evaluationTonePass;
  }
  return styles.evaluationToneNeutral;
};

export const statusLabel = (status?: string | null) => statusLabels[normalize(status)] ?? status ?? 'Нет данных';

export const displayValue = (value?: string | null, empty = 'Не указано') => {
  const normalized = normalize(value);
  if (!normalized || normalized === 'unknown' || normalized === 'no_data') {
    return empty;
  }
  return value as string;
};

export const selectedCatalogAgent = (data: PanelData) =>
  data.agentCatalog.flatMap((group) => group.agents).find((agent) => agent.selected);

const stringFromInput = (data: PanelData, ...keys: string[]) => {
  const input = data.dataTabs?.input ?? {};
  for (const key of keys) {
    const value = input[key];
    if (typeof value === 'string' && value.trim()) {
      return value;
    }
  }
  return undefined;
};

export const resolvedAgentLevel = (data: PanelData) =>
  data.header.agentLevel ?? selectedCatalogAgent(data)?.level ?? null;

export const resolvedProjectId = (data: PanelData) =>
  data.header.projectId ?? stringFromInput(data, 'projectId', 'project_id') ?? null;

export const panelStatusValue = (data: PanelData) =>
  data.verdictRail.verdict ?? data.verdictRail.status ?? data.header.verdict ?? data.header.status;

export const headerSubtitle = (data: PanelData) =>
  `${displayValue(data.header.agentName, 'Агент не указан')} · ${displayValue(data.header.agentLevel, 'уровень не указан')}`;

export const compactNumber = (value?: number | null, fraction = 1) => {
  if (value === undefined || value === null || Number.isNaN(value)) {
    return '—';
  }
  return Intl.NumberFormat('ru-RU', { maximumFractionDigits: fraction }).format(value);
};

const parseFormattedNumber = (value?: string | null) => {
  const match = value?.replace(/\s+/g, '').replace(',', '.').match(/-?\d+(\.\d+)?/);
  return match ? Number(match[0]) : null;
};

const hasKpiValue = (kpi: KpiItem) =>
  typeof kpi.value === 'number' || Boolean(kpi.formattedValue?.trim());

export const numericKpiValue = (kpi?: KpiItem) => {
  if (!kpi) {
    return null;
  }
  if (typeof kpi.value === 'number') {
    return kpi.value;
  }
  return parseFormattedNumber(kpi.formattedValue);
};

export const displayMetricValue = (
  formattedValue?: string | null,
  value?: number | null,
  fraction = 1
) => {
  const trimmed = formattedValue?.trim();
  const numeric = typeof value === 'number' ? value : parseFormattedNumber(trimmed);
  if (!trimmed) {
    return compactNumber(value, fraction);
  }
  if (numeric === null || Number.isNaN(numeric)) {
    return trimmed;
  }
  if (/^-?\d+([.,]\d+)?\s*\/100$/i.test(trimmed)) {
    return `${compactNumber(numeric, fraction)} /100`;
  }
  if (/^-?\d+([.,]\d+)?%$/i.test(trimmed)) {
    return `${compactNumber(numeric, fraction)}%`;
  }
  if (/^\$-?\d+([.,]\d+)?$/i.test(trimmed)) {
    return `$${compactNumber(numeric, 2)}`;
  }
  if (/^-?\d+([.,]\d+)?\s*(сек|с)$/i.test(trimmed)) {
    return `${compactNumber(numeric, 2)} сек`;
  }
  if (/^-?\d+([.,]\d+)?s$/i.test(trimmed)) {
    return `${compactNumber(numeric, 2)}с`;
  }
  if (/^-?\d+([.,]\d+)?ms$/i.test(trimmed)) {
    return `${compactNumber(numeric, 0)}мс`;
  }
  if (/^-?\d+([.,]\d+)?$/i.test(trimmed)) {
    return compactNumber(numeric, fraction);
  }
  return trimmed;
};

export const kpiStatusValue = (kpi: KpiItem) => {
  const key = normalize(kpi.key);
  const value = numericKpiValue(kpi);
  if (!hasKpiValue(kpi)) {
    return 'no_data';
  }
  if (key === 'hard_gate_violations' && value !== null) {
    return value > 0 ? 'fail' : 'good';
  }
  return kpi.severity;
};

export const kpiStatusText = (kpi: KpiItem) => {
  const status = kpiStatusValue(kpi);
  if (normalize(status) === 'no_data') {
    return statusLabel('no_data');
  }
  if (normalize(kpi.key) === 'hard_gate_violations' && numericKpiValue(kpi) === 0) {
    return statusLabel('good');
  }
  return kpi.statusLabel ?? statusLabel(status);
};

export const kpiDisplayValue = (kpi: KpiItem) =>
  displayMetricValue(kpi.formattedValue, kpi.value, Number.isInteger(numericKpiValue(kpi) ?? 0) ? 0 : 1);

export const compactDate = (value?: string | null) => {
  if (!value) {
    return '—';
  }
  return new Intl.DateTimeFormat('ru-RU', {
    day: '2-digit',
    month: 'short',
    hour: '2-digit',
    minute: '2-digit',
  }).format(new Date(value));
};

export const compactDuration = (value?: number | null) => {
  if (value === undefined || value === null) {
    return '—';
  }
  if (value >= 1000) {
    return `${compactNumber(value / 1000, 2)}с`;
  }
  return `${Math.round(value)}мс`;
};

export const preview = (value: unknown) => {
  if (value === undefined || value === null || value === '') {
    return '—';
  }
  if (typeof value === 'string') {
    return value.length > 80 ? `${value.slice(0, 77)}...` : value;
  }
  try {
    const text = JSON.stringify(value);
    return text.length > 80 ? `${text.slice(0, 77)}...` : text;
  } catch {
    return String(value);
  }
};

export const metricLabel = (key?: string | null, fallback?: string | null) =>
  (key && groupLabels[key]) || fallback || key?.replaceAll('_', ' ') || 'Метрика';

export const overallScoreValue = (data: PanelData) => {
  const scoreKpi = data.kpis.find((kpi) => normalize(kpi.key) === 'overall_score')
    ?? data.kpis.find((kpi) => normalize(kpi.key).includes('score') || normalize(kpi.title).includes('балл'))
    ?? data.kpis[0];

  return data.header.totalScore
    ?? data.header.adjustedScore
    ?? data.verdictRail.score
    ?? numericKpiValue(scoreKpi);
};

const assertionNeedles = (assertion?: FailedAssertion | null) =>
  [assertion?.code, assertion?.metricCode, assertion?.signalCode, assertion?.scenarioCode, assertion?.source]
    .filter((value): value is string => Boolean(value))
    .map((value) => normalize(value));

export const matchesAssertion = (assertion: FailedAssertion | undefined, values: Array<string | null | undefined>) => {
  if (!assertion) {
    return false;
  }
  const needles = assertionNeedles(assertion);
  if (!needles.length) {
    return false;
  }
  const haystack = values.map((value) => normalize(value)).join(' ');
  return needles.some((needle) => needle && haystack.includes(needle));
};
