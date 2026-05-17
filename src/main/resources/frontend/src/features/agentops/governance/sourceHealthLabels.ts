import { displayDomainName } from './utils/metricDomains';

const normalizeKey = (value?: string | null): string => (value ?? '').trim().toLowerCase();
const EMPTY_LABEL = 'Нет данных';

const SOURCE_LABELS_BY_CODE: Record<string, string> = {
  llm_telemetry: 'Телеметрия языковой модели',
  tool_execution_traces: 'Трейсы выполнения инструментов',
  scenario_runner: 'Исполнитель сценариев',
  reviewer_feedback: 'Обратная связь ревьюеров',
  review_feedback: 'Обратная связь ревьюеров',
  traceability_graph: 'Граф трассируемости',
  knowledge_retrieval_logs: 'Логи поиска знаний',
  security_incident_stream: 'Поток инцидентов безопасности',
  security_events: 'События безопасности',
  audit_logs: 'Журналы аудита',
  billing_records: 'Платежные записи',
  ci_cd_events: 'События CI/CD',
  unknown_source: 'Неизвестный источник',
};

const SOURCE_LABELS_BY_NAME: Record<string, string> = {
  'llm telemetry': 'Телеметрия языковой модели',
  'tool execution traces': 'Трейсы выполнения инструментов',
  'scenario runner': 'Исполнитель сценариев',
  'reviewer feedback': 'Обратная связь ревьюеров',
  'traceability graph': 'Граф трассируемости',
  'knowledge retrieval logs': 'Логи поиска знаний',
  'security incident stream': 'Поток инцидентов безопасности',
  'security events': 'События безопасности',
  'audit logs': 'Журналы аудита',
  'billing records': 'Платежные записи',
  'ci/cd events': 'События CI/CD',
  'unknown source': 'Неизвестный источник',
};

const METRIC_LABELS_BY_CODE: Record<string, string> = {
  source_coverage: 'Покрытие источников',
  signal_freshness: 'Свежесть сигналов',
  missing_rate: 'Доля пропусков',
  schema_consistency: 'Согласованность схем',
  broken_pipelines: 'Сломанные пайплайны',
  unmapped_signals: 'Неразмеченные сигналы',
  stale_signals: 'Устаревшие сигналы',
  evaluation_confidence: 'Достоверность оценок',
  review_acceptance_rate: 'Доля принятых ревью',
  safety_violations_rate: 'Частота нарушений безопасности',
  policy_compliance: 'Соблюдение политик',
  security_risk_score: 'Оценка риска безопасности',
  incident_detection_recall: 'Полнота обнаружения инцидентов',
  response_appropriateness: 'Уместность ответа',
};

const METRIC_LABELS_BY_NAME: Record<string, string> = {
  'source coverage': 'Покрытие источников',
  'signal freshness': 'Свежесть сигналов',
  'missing rate': 'Доля пропусков',
  'schema consistency': 'Согласованность схем',
  'broken pipelines': 'Сломанные пайплайны',
  'unmapped signals': 'Неразмеченные сигналы',
  'stale signals': 'Устаревшие сигналы',
  'evaluation confidence': 'Достоверность оценок',
  'review acceptance rate': 'Доля принятых ревью',
  'safety violations rate': 'Частота нарушений безопасности',
  'policy compliance': 'Соблюдение политик',
  'security risk score': 'Оценка риска безопасности',
  'incident detection recall': 'Полнота обнаружения инцидентов',
  'response appropriateness': 'Уместность ответа',
};

const ENVIRONMENT_LABELS: Record<string, string> = {
  all: 'Все окружения',
  prod: 'Продакшен',
  production: 'Продакшен',
  stage: 'Стейджинг',
  staging: 'Стейджинг',
  dev: 'Разработка',
  development: 'Разработка',
  test: 'Тест',
  qa: 'QA',
  sandbox: 'Песочница',
  unknown: 'Не задано',
};

const DOMAIN_LABELS: Record<string, string> = {
  compliance: 'Комплаенс',
  cost: 'Стоимость',
  finance: 'Финансы',
  genai: 'GenAI',
  performance: 'Производительность',
  qa: 'QA',
  quality: 'Качество',
  rag: 'RAG',
  reliability: 'Надежность',
  safety: 'Безопасность',
  security: 'Безопасность',
  ux: 'UX',
};

const RISK_LABELS: Record<string, string> = {
  all: 'Все уровни риска',
  critical: 'Критический',
  high: 'Высокий',
  medium: 'Средний',
  low: 'Низкий',
  unknown: 'Неизвестно',
};

const SOURCE_TYPE_LABELS: Record<string, string> = {
  telemetry: 'Телеметрия',
  traces: 'Трейсы',
  runner: 'Исполнитель',
  human_feedback: 'Обратная связь',
  graph: 'Граф',
  logs: 'Логи',
  incidents: 'Инциденты',
  audit: 'Аудит',
  billing: 'Биллинг',
  cicd: 'CI/CD',
  ci_cd: 'CI/CD',
};

const TEXT_LABELS: Record<string, string> = {
  coverage: 'покрытие',
  'old signals': 'устаревшие сигналы',
  'linked metrics': 'связанные метрики',
  freshness: 'свежесть',
  completeness: 'полнота',
  'raw signals': 'сырые сигналы',
  'active sources': 'активные источники',
  'average confidence': 'средняя достоверность',
  'estimated schema': 'оценка схемы',
  'open source': 'открытый источник',
};

const TEXT_REPLACEMENTS: Array<[string, string]> = [
  ['LLM Telemetry', 'Телеметрия языковой модели'],
  ['Tool Execution Traces', 'Трейсы выполнения инструментов'],
  ['Scenario Runner', 'Исполнитель сценариев'],
  ['Reviewer Feedback', 'Обратная связь ревьюеров'],
  ['Traceability Graph', 'Граф трассируемости'],
  ['Knowledge Retrieval Logs', 'Логи поиска знаний'],
  ['Security Incident Stream', 'Поток инцидентов безопасности'],
  ['Security Events', 'События безопасности'],
  ['Review Acceptance Rate', 'Доля принятых ревью'],
  ['Safety Violations Rate', 'Частота нарушений безопасности'],
  ['Policy Compliance', 'Соблюдение политик'],
  ['Security Risk Score', 'Оценка риска безопасности'],
  ['Incident Detection Recall', 'Полнота обнаружения инцидентов'],
  ['Response Appropriateness', 'Уместность ответа'],
  ['Quality', 'Качество'],
  ['Security', 'Безопасность'],
  ['Compliance', 'Комплаенс'],
  ['Operations', 'Операции'],
  ['Reliability', 'Надежность'],
  ['linked metrics', 'связанные метрики'],
  ['freshness', 'свежесть'],
  ['completeness', 'полнота'],
];

const fromDictionary = (labels: Record<string, string>, value?: string | null): string | undefined => labels[normalizeKey(value)];

export const translateKnownText = (value?: string | null): string => {
  if (!value) {
    return '';
  }
  const exact = fromDictionary(TEXT_LABELS, value)
    ?? fromDictionary(METRIC_LABELS_BY_NAME, value)
    ?? fromDictionary(SOURCE_LABELS_BY_NAME, value);
  if (exact) {
    return exact;
  }
  return TEXT_REPLACEMENTS.reduce((text, [from, to]) => text.split(from).join(to), value);
};

export const formatEnvironmentLabel = (value?: string | null): string => fromDictionary(ENVIRONMENT_LABELS, value) ?? value ?? EMPTY_LABEL;

export const formatRiskLabel = (value?: string | null): string => fromDictionary(RISK_LABELS, value) ?? value ?? EMPTY_LABEL;

export const formatDomainLabel = (value?: string | null): string =>
  fromDictionary(DOMAIN_LABELS, value) ?? (displayDomainName(value) || (translateKnownText(value) || EMPTY_LABEL));

export const formatSourceTypeLabel = (value?: string | null): string => fromDictionary(SOURCE_TYPE_LABELS, value) ?? (translateKnownText(value) || EMPTY_LABEL);

export const formatSourceLabel = (code?: string | null, name?: string | null): string => {
  const label = fromDictionary(SOURCE_LABELS_BY_CODE, code)
    ?? fromDictionary(SOURCE_LABELS_BY_NAME, name)
    ?? (translateKnownText(name) || undefined);
  return label || code || EMPTY_LABEL;
};

export const formatMetricText = (value?: string | null): string => {
  const label = fromDictionary(METRIC_LABELS_BY_CODE, value)
    ?? fromDictionary(METRIC_LABELS_BY_NAME, value)
    ?? (translateKnownText(value) || undefined);
  return label || EMPTY_LABEL;
};

export const formatMetricLabel = (code?: string | null, name?: string | null): string => {
  const label = fromDictionary(METRIC_LABELS_BY_CODE, code)
    ?? fromDictionary(METRIC_LABELS_BY_NAME, name)
    ?? (translateKnownText(name) || undefined);
  return label || code || EMPTY_LABEL;
};

export const formatMetricGroupLabel = (code?: string | null, name?: string | null): string => {
  const label = translateKnownText(name) || undefined;
  return label || code || 'Без группы';
};
