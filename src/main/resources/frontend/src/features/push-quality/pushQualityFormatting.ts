export const formatPushDateTime = (
  value: string | null,
  timeStyle: 'short' | 'medium' = 'medium',
): string => {
  if (!value) return '—';
  const date = new Date(value);
  return Number.isNaN(date.getTime())
    ? value
    : new Intl.DateTimeFormat('ru-RU', {
      dateStyle: 'short',
      timeStyle,
    }).format(date);
};

export const formatPushDuration = (durationMillis: number): string => {
  if (durationMillis <= 0) return '—';
  if (durationMillis < 1_000) return `${durationMillis} мс`;
  if (durationMillis < 60_000) {
    return `${(durationMillis / 1_000).toFixed(1)} сек`;
  }
  const totalSeconds = Math.round(durationMillis / 1_000);
  const hours = Math.floor(totalSeconds / 3_600);
  const minutes = Math.floor((totalSeconds % 3_600) / 60);
  const seconds = totalSeconds % 60;
  if (hours > 0) return `${hours} ч ${minutes} мин`;
  return `${minutes} мин ${seconds} сек`;
};

export const formatPushClockDuration = (durationMillis: number): string => {
  const totalSeconds = Math.max(0, Math.round(durationMillis / 1_000));
  const hours = Math.floor(totalSeconds / 3_600);
  const minutes = Math.floor((totalSeconds % 3_600) / 60);
  const seconds = totalSeconds % 60;

  return [hours, minutes, seconds]
    .map(part => String(part).padStart(2, '0'))
    .join(':');
};

export const formatPushReliability = (value: number | null): string => (
  value == null ? 'число недоступно' : `${(value * 100).toFixed(1)}%`
);
