import type { JobStatus, JobTriggerType } from '../types/schedule.types';

export const scheduleStatusLabels: Record<JobStatus, string> = {
    PENDING: 'Ожидание',
    RUNNING: 'Выполняется',
    COMPLETED: 'Завершено',
    WARNING: 'Предупреждение',
    FAILED: 'Ошибка',
    CANCELLED: 'Отменено',
};

export const scheduleTriggerLabels: Record<JobTriggerType, string> = {
    CRON: 'Расписание',
    INTERVAL: 'Интервал',
    ONE_TIME: 'Однократно',
    EVENT: 'Событие',
};

export const scheduleWindowOptions = [
    { value: '6h', label: '6 часов' },
    { value: '12h', label: '12 часов' },
    { value: '24h', label: '24 часа' },
    { value: '7d', label: '7 дней' },
    { value: '30d', label: '30 дней' },
];

export const formatScheduleNumber = (value: number) => new Intl.NumberFormat('ru-RU', {
    maximumFractionDigits: Math.abs(value) >= 100 ? 0 : 2,
}).format(value);

export const formatSchedulePercent = (value: number | null) => value === null ? '—' : `${formatScheduleNumber(value)}%`;

export const formatScheduleMoney = (value: number | null) => value === null
    ? '—'
    : `$${new Intl.NumberFormat('ru-RU', {
        minimumFractionDigits: 2,
        maximumFractionDigits: 2,
    }).format(value)}`;

export const formatScheduleDuration = (valueMs: number | null) => {
    if (valueMs === null) return '—';
    if (Math.abs(valueMs) < 60_000) return `${formatScheduleNumber(valueMs / 1000)} сек`;
    return `${formatScheduleNumber(valueMs / 60_000)} мин`;
};

export const formatScheduleDateTime = (value: string) => new Date(value).toLocaleString('ru-RU', {
    day: '2-digit',
    month: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
});

export const formatScheduleRelativeTime = (value: string) => {
    const diffMs = new Date(value).getTime() - Date.now();
    const absMs = Math.abs(diffMs);
    const suffix = diffMs >= 0 ? '' : ' назад';
    const prefix = diffMs >= 0 ? 'через ' : '';

    if (absMs < 60_000) return diffMs >= 0 ? 'меньше минуты' : 'только что';
    if (absMs < 3_600_000) return `${prefix}${Math.round(absMs / 60_000)} мин${suffix}`;
    if (absMs < 86_400_000) return `${prefix}${Math.round(absMs / 3_600_000)} ч${suffix}`;
    return `${prefix}${Math.round(absMs / 86_400_000)} дн${suffix}`;
};

export const formatScheduleBucket = (value: string) => new Date(value).toLocaleTimeString('ru-RU', {
    hour: '2-digit',
    minute: '2-digit',
});

export const shortScheduleClassName = (className?: string | null) => {
    if (!className) return '—';
    const parts = className.split('.');
    return parts[parts.length - 1] || className;
};
