import type {
  PushQualityCalendarDay,
  PushQualityCalendarMetricDefinition,
  PushQualityCalendarMetricValue,
} from './pushQualityApiContract.generated';

const DAY_MS = 24 * 60 * 60 * 1000;

export const PUSH_CALENDAR_WEEKDAYS = [
  { id: 'MONDAY', short: 'Пн', long: 'понедельник' },
  { id: 'TUESDAY', short: 'Вт', long: 'вторник' },
  { id: 'WEDNESDAY', short: 'Ср', long: 'среда' },
  { id: 'THURSDAY', short: 'Чт', long: 'четверг' },
  { id: 'FRIDAY', short: 'Пт', long: 'пятница' },
  { id: 'SATURDAY', short: 'Сб', long: 'суббота' },
  { id: 'SUNDAY', short: 'Вс', long: 'воскресенье' },
] as const;

export type PushCalendarWeek = {
  start: string;
  end: string;
  days: Array<PushQualityCalendarDay | null>;
  monthKey: string;
  monthLabel: string;
};

export type PushCalendarMonthBand = {
  key: string;
  label: string;
  weekCount: number;
};

const parseIsoDay = (value: string): Date => new Date(`${value}T00:00:00.000Z`);

const isoDay = (value: Date): string => value.toISOString().slice(0, 10);

const addDays = (value: string, amount: number): string => {
  const date = parseIsoDay(value);
  date.setUTCDate(date.getUTCDate() + amount);
  return isoDay(date);
};

const mondayIndex = (value: string): number => {
  const day = parseIsoDay(value).getUTCDay();
  return day === 0 ? 6 : day - 1;
};

const monthIdentity = (weekStart: string) => {
  const anchor = parseIsoDay(addDays(weekStart, 3));
  return {
    key: `${anchor.getUTCFullYear()}-${String(anchor.getUTCMonth() + 1).padStart(2, '0')}`,
    label: new Intl.DateTimeFormat('ru-RU', {
      month: 'long',
      year: 'numeric',
      timeZone: 'UTC',
    }).format(anchor),
  };
};

export const buildPushCalendarWeeks = (
  days: readonly PushQualityCalendarDay[],
): PushCalendarWeek[] => {
  if (days.length === 0) return [];
  const ordered = [...days].sort((left, right) => left.date.localeCompare(right.date));
  const byDate = new Map(ordered.map(day => [day.date, day] as const));
  const first = ordered[0]!.date;
  const last = ordered.at(-1)!.date;
  const gridStart = addDays(first, -mondayIndex(first));
  const weeks: PushCalendarWeek[] = [];

  for (let weekStart = gridStart; weekStart <= last; weekStart = addDays(weekStart, 7)) {
    const month = monthIdentity(weekStart);
    weeks.push({
      start: weekStart,
      end: addDays(weekStart, 6),
      days: Array.from({ length: 7 }, (_, index) => byDate.get(addDays(weekStart, index)) ?? null),
      monthKey: month.key,
      monthLabel: month.label,
    });
  }
  return weeks;
};

export const buildPushCalendarMonthBands = (
  weeks: readonly PushCalendarWeek[],
): PushCalendarMonthBand[] => weeks.reduce<PushCalendarMonthBand[]>((bands, week) => {
  const previous = bands.at(-1);
  if (previous?.key === week.monthKey) {
    previous.weekCount += 1;
  } else {
    bands.push({
      key: week.monthKey,
      label: week.monthLabel,
      weekCount: 1,
    });
  }
  return bands;
}, []);

export const formatPushCalendarDate = (
  value: string,
  options: Intl.DateTimeFormatOptions = {
    day: 'numeric',
    month: 'long',
    year: 'numeric',
  },
): string => new Intl.DateTimeFormat('ru-RU', {
  ...options,
  timeZone: 'UTC',
}).format(parseIsoDay(value));

export const formatPushCalendarWeek = (start: string, end: string): string => {
  const startDate = parseIsoDay(start);
  const endDate = parseIsoDay(end);
  const sameMonth = startDate.getUTCMonth() === endDate.getUTCMonth();
  const startLabel = new Intl.DateTimeFormat('ru-RU', sameMonth ? {
    day: '2-digit',
    timeZone: 'UTC',
  } : {
    day: '2-digit',
    month: '2-digit',
    timeZone: 'UTC',
  }).format(startDate);
  const endLabel = new Intl.DateTimeFormat('ru-RU', {
    day: '2-digit',
    month: '2-digit',
    timeZone: 'UTC',
  }).format(endDate);
  return `${startLabel}–${endLabel}`;
};

export const formatPushCalendarMetric = (
  metric: PushQualityCalendarMetricValue,
  definition: PushQualityCalendarMetricDefinition,
): string => {
  if (metric.status === 'N/A') return 'N/A';
  if (metric.status === 'EMPTY') return 'нет данных';
  if (metric.value == null || !Number.isFinite(metric.value)) return '—';
  const formatted = new Intl.NumberFormat('ru-RU', {
    minimumFractionDigits: definition.precision,
    maximumFractionDigits: definition.precision,
  }).format(metric.value);
  return definition.unit === 'PERCENT' ? `${formatted}%` : formatted;
};

export const formatPushCalendarDelta = (value: number | null): string => {
  if (value == null || !Number.isFinite(value)) return 'нет baseline';
  if (Math.abs(value) < 0.005) return '0,00';
  const formatted = new Intl.NumberFormat('ru-RU', {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  }).format(Math.abs(value));
  return `${value > 0 ? '+' : '−'}${formatted}`;
};

export const pushCalendarDaySeverity = (
  day: PushQualityCalendarDay,
): 'danger' | 'warning' | 'informative' | 'none' => {
  if (day.signals.some(signal => signal.severity === 'danger')) return 'danger';
  if (day.signals.some(signal => signal.severity === 'warning')) return 'warning';
  if (day.signals.some(signal => signal.severity === 'informative')) return 'informative';
  return 'none';
};

export const pushCalendarDayAccessibleLabel = (
  day: PushQualityCalendarDay,
  definition: PushQualityCalendarMetricDefinition,
): string => {
  const weekday = PUSH_CALENDAR_WEEKDAYS[mondayIndex(day.date)].long;
  const date = formatPushCalendarDate(day.date);
  const metric = day.runCount === 0
    ? 'запусков нет'
    : `${definition.label}: ${formatPushCalendarMetric(day.metric, definition)}, значение последнего подходящего завершённого запуска`;
  const modulo100 = day.runCount % 100;
  const modulo10 = day.runCount % 10;
  const runNoun = modulo100 >= 11 && modulo100 <= 14
    ? 'запусков'
    : modulo10 === 1
      ? 'запуск'
      : modulo10 >= 2 && modulo10 <= 4
        ? 'запуска'
        : 'запусков';
  const runs = `${day.runCount} ${runNoun}`;
  const signals = day.signals.length > 0
    ? `Сигналы: ${day.signals.map(signal => `${signal.label}: ${signal.count}`).join(', ')}`
    : 'Отклонений нет';
  return `${weekday}, ${date} ${metric}. ${runs}. ${signals}.`;
};

export const nearestPushCalendarAnomalyDate = (
  currentDate: string,
  anomalyDates: readonly string[],
): string | null => {
  if (anomalyDates.length === 0) return null;
  const current = parseIsoDay(currentDate).getTime();
  return [...anomalyDates].sort((left, right) => {
    const distance = Math.abs(parseIsoDay(left).getTime() - current);
    const nextDistance = Math.abs(parseIsoDay(right).getTime() - current);
    return distance - nextDistance || right.localeCompare(left);
  })[0] ?? null;
};

export const pushCalendarDayDistance = (left: string, right: string): number => (
  Math.round((parseIsoDay(right).getTime() - parseIsoDay(left).getTime()) / DAY_MS)
);
