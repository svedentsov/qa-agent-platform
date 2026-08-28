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

export const formatPushScore = (
  value: number | null,
  fallback = '—',
): string => (
  typeof value === 'number' && Number.isFinite(value)
    ? value.toLocaleString('ru-RU', {
      minimumFractionDigits: 1,
      maximumFractionDigits: 1,
    })
    : fallback
);

export type PushScoreTone =
  | 'excellent'
  | 'good'
  | 'average'
  | 'fair'
  | 'poor'
  | 'empty';

/** Format a score as the fixed-width value used in score badges. */
export const formatPushScoreBadge = (
  value: number | null | undefined,
  fallback = 'N/A',
): string => {
  if (typeof value !== 'number' || !Number.isFinite(value)) return fallback;
  if (value === 100) return '100.0';
  const formatted = value.toFixed(2);
  return value >= 0 && value < 10
    ? formatted.padStart(5, '0')
    : formatted;
};

export const pushScoreTone = (
  value: number | null | undefined,
): PushScoreTone => {
  if (typeof value !== 'number' || !Number.isFinite(value)) return 'empty';
  if (value >= 90) return 'excellent';
  if (value >= 80) return 'good';
  if (value >= 70) return 'average';
  if (value >= 60) return 'fair';
  return 'poor';
};

const russianSymbols = (count: number): string => {
  const remainder100 = Math.abs(count) % 100;
  const remainder10 = remainder100 % 10;
  const noun = remainder100 >= 11 && remainder100 <= 14
    ? 'символов'
    : remainder10 === 1
      ? 'символ'
      : remainder10 >= 2 && remainder10 <= 4
        ? 'символа'
        : 'символов';
  return `${count} ${noun}`;
};

const LEGACY_DESCRIPTION_LENGTH_REASON = /^Длина описания (\d+) кодовых точек Юникода; оценка ([0-9]+(?:\.[0-9]+)?) по линейной шкале от (\d+) до (\d+)\.$/;

export const humanizePushEvaluatorReason = (
  reason: string | null | undefined,
): string | null => {
  if (!reason) return null;
  const match = reason.match(LEGACY_DESCRIPTION_LENGTH_REASON);
  if (!match) return reason;

  const length = Number(match[1]);
  const score = Number(match[2]);
  const fullScoreMax = Number(match[3]);
  const zeroScoreMin = Number(match[4]);
  if (![length, score, fullScoreMax, zeroScoreMin].every(Number.isFinite)) {
    return reason;
  }
  if (length <= fullScoreMax) {
    return `Описание содержит ${russianSymbols(length)} и укладывается `
      + `в рекомендуемый предел — до ${russianSymbols(fullScoreMax)}.`;
  }

  const prefix = `Описание содержит ${russianSymbols(length)} — на `
    + `${russianSymbols(length - fullScoreMax)} больше рекомендуемого `
    + `предела ${russianSymbols(fullScoreMax)}. `;
  if (length >= zeroScoreMin) {
    return prefix + `При длине ${russianSymbols(zeroScoreMin)} и более `
      + 'оценка равна 0.';
  }
  return prefix + `Оценка плавно снижается до 0 при длине `
    + `${russianSymbols(zeroScoreMin)}; результат — `
    + `${formatPushScore(score * 100)} из 100.`;
};
