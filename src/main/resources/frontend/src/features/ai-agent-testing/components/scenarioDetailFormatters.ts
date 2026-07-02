import styles from '../AIAgentTestingScenarioDetailPage.module.css';

export const scenarioDetailTabs = ['Сценарий', 'Оценка', 'Прогоны', 'Покрытие', 'Аудит'];

export const statusClass = (value?: string | null): string => {
  const normalized = (value || '').toUpperCase();
  if (normalized === 'ACTIVE' || normalized === 'PASS' || normalized === 'COMPLETED') return styles.statusSuccess;
  if (normalized === 'DRAFT' || normalized === 'WARN' || normalized === 'WARNING' || normalized === 'QUEUED' || normalized === 'RUNNING') return styles.statusWarning;
  if (normalized === 'FAIL' || normalized === 'FAILED') return styles.statusDanger;
  return styles.statusMuted;
};

export const formatScore = (value?: number | null): string => value == null ? '-' : value.toFixed(2);

export const formatPercentScore = (value?: number | null): string => {
  if (value == null || Number.isNaN(value)) return '-';
  return value <= 1 ? `${Math.round(value * 100)}%` : `${Math.round(value)}%`;
};

export const statusLabel = (value?: string | null): string => {
  const normalized = (value || '').toUpperCase();
  if (normalized === 'PASSED' || normalized === 'PASS') return 'Пройдено';
  if (normalized === 'COMPLETED') return 'Завершено';
  if (normalized === 'RUNNING' || normalized === 'IN_PROGRESS') return 'Выполняется';
  if (normalized === 'QUEUED' || normalized === 'PENDING') return 'В очереди';
  if (normalized === 'WARNING' || normalized === 'WARN') return 'Предупреждение';
  if (normalized === 'FAILED' || normalized === 'FAIL' || normalized === 'ERROR') return 'Ошибка';
  return value || '-';
};

export const readinessLabel = (value?: string | null): string => {
  const normalized = (value || '').toLowerCase();
  if (normalized === 'ready') return 'Готово к утверждению';
  if (normalized === 'review') return 'Нужен разбор';
  if (normalized === 'blocked') return 'Есть блокеры';
  return value || 'Не рассчитано';
};

export const changeLabel = (value?: string | null): string => {
  const normalized = (value || '').toLowerCase();
  if (normalized === 'added') return 'добавлено';
  if (normalized === 'removed') return 'удалено';
  if (normalized === 'changed') return 'изменено';
  if (normalized === 'created') return 'создано';
  return 'без изменений';
};

export const formatDateTime = (value?: string | null): string => {
  if (!value) return '-';
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return value;
  return new Intl.DateTimeFormat('ru-RU', {
    day: '2-digit',
    month: 'short',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
  }).format(date);
};

const knownRussianLabels: Record<string, string> = {
  'Quality Engineering': 'Инженерия качества',
  'Test Case Draft Generator': 'Генератор черновиков тест-кейсов',
  'TestCase Draft Agent': 'Агент черновиков тест-кейсов',
  'JSON Schema Draft-07': 'JSON-схема Draft-07',
  'Baseline v1.2': 'Эталон v1.2',
  'Scorecard': 'Оценочная карта',
  'Scorecard прогона': 'Оценочная карта прогона',
  'Расчет scorecard': 'Расчет оценочной карты',
  'Изменение влияет на baseline': 'Изменение влияет на эталон',
  'Baseline доступен': 'Эталон доступен',
  'Назначьте baseline': 'Назначьте эталон',
  'Staging': 'Тестовая среда',
  'Medium': 'Средний',
  'High': 'Высокий',
  'Low': 'Низкий',
  'quality-report': 'Отчет о качестве',
  'dataset': 'Набор данных',
  'knowledge': 'Источник знаний',
  'prompt': 'Промпт',
  'agent': 'Агент',
  'baseline': 'Эталон',
  'authentication': 'авторизация',
  'draft': 'черновик',
};

export const toRussianLabel = (value?: string | null): string => {
  if (!value) return '-';
  const trimmed = value.trim();
  return knownRussianLabels[trimmed] || trimmed;
};

export const formatDuration = (value?: number | null): string => {
  if (value == null) return '-';
  if (value < 1000) return `${value} мс`;
  return `${(value / 1000).toFixed(2)} с`;
};

export const toJson = (value: unknown): string => JSON.stringify(value ?? {}, null, 2);
