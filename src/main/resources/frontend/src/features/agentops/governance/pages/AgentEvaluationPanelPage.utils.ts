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

export const headerSubtitle = (data: PanelData) =>
  `${displayValue(data.header.agentName, 'Агент не указан')} · ${displayValue(data.header.agentLevel, 'уровень не указан')}`;

export const compactNumber = (value?: number | null, fraction = 1) => {
  if (value === undefined || value === null || Number.isNaN(value)) {
    return '—';
  }
  return Intl.NumberFormat('ru-RU', { maximumFractionDigits: fraction }).format(value);
};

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
