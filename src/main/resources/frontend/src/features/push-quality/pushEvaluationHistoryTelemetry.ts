import {
  formatCompactTableNumber,
} from '../../utils/formatters';
import {
  formatPushClockDuration,
  formatPushDuration,
} from './pushQualityFormatting';
import type { PushEvaluationHistoryItem } from './types';

const HISTORY_TOKENS_PER_SECOND_FORMATTER = new Intl.NumberFormat('ru-RU', {
  minimumFractionDigits: 1,
  maximumFractionDigits: 1,
});
const HISTORY_SECONDS_FORMATTER = new Intl.NumberFormat('ru-RU', {
  minimumFractionDigits: 1,
  maximumFractionDigits: 1,
});
const HISTORY_CHECKS_PER_SECOND_FORMATTER = new Intl.NumberFormat('ru-RU', {
  minimumFractionDigits: 1,
  maximumFractionDigits: 2,
});
const HISTORY_ESTIMATE_SAMPLE_LIMIT = 20;
const HISTORY_ESTIMATE_STALE_AFTER_MILLIS = 2 * 60_000;

export type HistoryExecutionBaseline = {
  averageCheckDurationMillis: number;
  sampleCheckCount: number;
  sampleRunCount: number;
};

export type HistoryExecutionEstimate =
  | {
    state: 'available';
    baseline: HistoryExecutionBaseline;
    estimatedCompletionAtMillis: number;
    estimatedRemainingMillis: number;
    estimatedTotalMillis: number;
    stalledForMillis: number | null;
  }
  | {
    state: 'overdue';
    baseline: HistoryExecutionBaseline;
    estimatedCompletionAtMillis: number;
    estimatedOverrunMillis: number;
    estimatedTotalMillis: number;
    stalledForMillis: number | null;
  }
  | {
    state: 'waiting';
  };

export const formatHistoryDirectionalDuration = (
  durationMillis: number | null,
): string => {
  if (durationMillis == null) return '—';
  return durationMillis === 0
    ? '0 мс'
    : formatPushDuration(durationMillis);
};

export const formatHistoryTokensPerSecond = (
  tokensPerSecond: number | null,
): string => (
  tokensPerSecond == null
    ? '—'
    : `${Math.abs(tokensPerSecond) >= 1_000
      ? formatCompactTableNumber(tokensPerSecond)
      : HISTORY_TOKENS_PER_SECOND_FORMATTER.format(tokensPerSecond)} ток/с`
);

export const historyAverageCheckDurationMillis = (
  item: PushEvaluationHistoryItem,
): number | null => {
  if (item.completedChecks <= 0) return null;
  return Math.round(Math.max(0, item.durationMillis) / item.completedChecks);
};

export const historyCheckProgressPercent = (
  item: PushEvaluationHistoryItem,
): number => {
  const fraction = item.totalChecks > 0
    ? item.completedChecks / item.totalChecks
    : item.progress;
  return Math.min(100, Math.max(0, fraction * 100));
};

const historyExecutionBaseline = (
  items: readonly PushEvaluationHistoryItem[],
  target: PushEvaluationHistoryItem,
): HistoryExecutionBaseline | null => {
  const targetStartedAtMillis = target.startedAt
    ? Date.parse(target.startedAt)
    : Number.NaN;
  const samples = items
    .filter((candidate) => {
      if (
        candidate.runId === target.runId
        || candidate.status !== 'COMPLETED'
        || candidate.completedChecks <= 0
        || candidate.durationMillis <= 0
      ) return false;
      if (
        target.projectId
        && candidate.projectId
        && target.projectId !== candidate.projectId
      ) return false;
      if (!Number.isFinite(targetStartedAtMillis)) return true;
      const candidateCompletedAtMillis = Date.parse(
        candidate.completedAt ?? candidate.updatedAt,
      );
      return Number.isFinite(candidateCompletedAtMillis)
        && candidateCompletedAtMillis <= targetStartedAtMillis;
    })
    .sort((left, right) => Date.parse(right.completedAt ?? right.updatedAt)
      - Date.parse(left.completedAt ?? left.updatedAt))
    .slice(0, HISTORY_ESTIMATE_SAMPLE_LIMIT);
  const sampleCheckCount = samples.reduce(
    (total, sample) => total + sample.completedChecks,
    0,
  );
  const sampleDurationMillis = samples.reduce(
    (total, sample) => total + sample.durationMillis,
    0,
  );
  if (sampleCheckCount <= 0 || sampleDurationMillis <= 0) return null;
  return {
    averageCheckDurationMillis: sampleDurationMillis / sampleCheckCount,
    sampleCheckCount,
    sampleRunCount: samples.length,
  };
};

export const historyExecutionEstimate = (
  item: PushEvaluationHistoryItem,
  historyItems: readonly PushEvaluationHistoryItem[],
): HistoryExecutionEstimate | null => {
  if (item.status !== 'EVALUATING') {
    return null;
  }

  if (!item.startedAt || item.totalChecks <= 0) return { state: 'waiting' };
  const startedAtMillis = Date.parse(item.startedAt);
  const updatedAtMillis = Date.parse(item.updatedAt);
  if (!Number.isFinite(startedAtMillis)) {
    return { state: 'waiting' };
  }

  const baseline = historyExecutionBaseline(historyItems, item);
  if (!baseline) return { state: 'waiting' };
  const observedAtMillis = startedAtMillis + item.durationMillis;
  const stalledForMillis = Number.isFinite(updatedAtMillis)
    ? Math.max(
      0,
      observedAtMillis - Math.min(
        observedAtMillis,
        Math.max(startedAtMillis, updatedAtMillis),
      ),
    )
    : 0;
  const estimatedTotalMillis = Math.round(
    baseline.averageCheckDurationMillis * item.totalChecks,
  );
  if (!Number.isFinite(estimatedTotalMillis) || estimatedTotalMillis < 0) {
    return { state: 'waiting' };
  }

  const estimatedCompletionAtMillis = startedAtMillis + estimatedTotalMillis;
  const sharedEstimate = {
    baseline,
    estimatedCompletionAtMillis,
    estimatedTotalMillis,
    stalledForMillis: stalledForMillis > HISTORY_ESTIMATE_STALE_AFTER_MILLIS
      ? stalledForMillis
      : null,
  };
  if (observedAtMillis > estimatedCompletionAtMillis) {
    return {
      state: 'overdue',
      ...sharedEstimate,
      estimatedOverrunMillis: observedAtMillis - estimatedCompletionAtMillis,
    };
  }
  return {
    state: 'available',
    ...sharedEstimate,
    estimatedRemainingMillis: estimatedCompletionAtMillis - observedAtMillis,
  };
};

export const formatHistoryChecksPerSecond = (
  baseline: HistoryExecutionBaseline,
): string => HISTORY_CHECKS_PER_SECOND_FORMATTER.format(
  1_000 / baseline.averageCheckDurationMillis,
);

export const formatHistoryAverageCheckDuration = (
  durationMillis: number,
): string => {
  if (durationMillis < 1_000) {
    return `${durationMillis.toLocaleString('ru-RU')} мс`;
  }
  if (durationMillis < 60_000) {
    return `${HISTORY_SECONDS_FORMATTER.format(
      durationMillis / 1_000,
    )} сек`;
  }
  return formatPushClockDuration(durationMillis);
};
