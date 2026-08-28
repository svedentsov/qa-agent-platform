import { describe, expect, it } from 'vitest';
import {
  buildPushCalendarMonthBands,
  buildPushCalendarWeeks,
  formatPushCalendarDelta,
  formatPushCalendarMetric,
  nearestPushCalendarAnomalyDate,
  pushCalendarDayAccessibleLabel,
  pushCalendarDaySeverity,
} from './pushQualityCalendarModel';
import type {
  PushQualityCalendarDay,
  PushQualityCalendarMetricDefinition,
} from './pushQualityApiContract.generated';

const definition: PushQualityCalendarMetricDefinition = {
  id: 'overall-score',
  label: 'Итоговая оценка',
  unit: 'SCORE',
  direction: 'HIGHER_IS_BETTER',
  precision: 2,
  denominatorLabel: 'строки',
  regressionThreshold: 1,
  bands: [
    { id: 'risk', fromInclusive: null, toExclusive: 96, label: 'Риск' },
    { id: 'watch', fromInclusive: 96, toExclusive: 98, label: 'Наблюдать' },
    { id: 'good', fromInclusive: 98, toExclusive: 99, label: 'В норме' },
    { id: 'excellent', fromInclusive: 99, toExclusive: null, label: 'Отлично' },
  ],
};

const day = (
  date: string,
  overrides: Partial<PushQualityCalendarDay> = {},
): PushQualityCalendarDay => ({
  date,
  cadenceState: 'OBSERVED',
  runCount: 1,
  completedRunCount: 1,
  activeRunCount: 0,
  failedRunCount: 0,
  segmentCount: 1,
  primaryRunId: `run-${date}`,
  metric: {
    status: 'AVAILABLE',
    value: 98.4,
    numerator: null,
    denominator: null,
    band: 'good',
    reasonCode: null,
  },
  signals: [],
  runs: [],
  ...overrides,
});

describe('push quality calendar model', () => {
  it('keeps partial weeks in a Monday-first seven-row geometry', () => {
    const weeks = buildPushCalendarWeeks([
      day('2026-08-26'),
      day('2026-08-27'),
      day('2026-08-31'),
      day('2026-09-01'),
    ]);

    expect(weeks).toHaveLength(2);
    expect(weeks[0]).toMatchObject({ start: '2026-08-24', end: '2026-08-30' });
    expect(weeks[0]?.days.slice(0, 2)).toEqual([null, null]);
    expect(weeks[0]?.days[2]?.date).toBe('2026-08-26');
    expect(weeks[1]?.days[0]?.date).toBe('2026-08-31');
    expect(weeks[1]?.days[1]?.date).toBe('2026-09-01');
  });

  it('groups adjacent week columns into server-window month bands', () => {
    const days = Array.from({ length: 28 }, (_, index) => {
      const date = new Date(Date.UTC(2026, 7, 10 + index));
      return day(date.toISOString().slice(0, 10));
    });
    const weeks = buildPushCalendarWeeks(days);
    const bands = buildPushCalendarMonthBands(weeks);

    expect(bands.reduce((total, band) => total + band.weekCount, 0)).toBe(weeks.length);
    expect(bands.map(band => band.key)).toEqual(['2026-08', '2026-09']);
  });

  it('formats server metric semantics without turning missing data into zero', () => {
    expect(formatPushCalendarMetric(day('2026-08-26').metric, definition)).toBe('98,40');
    expect(formatPushCalendarMetric({
      status: 'N/A',
      value: null,
      numerator: null,
      denominator: null,
      band: 'missing',
      reasonCode: 'NO_ELIGIBLE_RUN',
    }, definition)).toBe('N/A');
    expect(formatPushCalendarDelta(null)).toBe('нет baseline');
    expect(formatPushCalendarDelta(-1.2)).toBe('−1,20');
  });

  it('keeps numeric magnitude and semantic severity independent', () => {
    const risky = day('2026-08-26', {
      metric: { ...day('2026-08-26').metric, value: 99.5, band: 'excellent' },
      signals: [{ code: 'SYSTEM_BLOCK', severity: 'danger', label: 'BLOCK', count: 1 }],
    });

    expect(pushCalendarDaySeverity(risky)).toBe('danger');
    expect(pushCalendarDayAccessibleLabel(risky, definition)).toContain('BLOCK: 1');
    expect(pushCalendarDayAccessibleLabel(risky, definition)).toContain('99,50');
  });

  it('selects the nearest anomaly deterministically when normal days are hidden', () => {
    expect(nearestPushCalendarAnomalyDate(
      '2026-08-20',
      ['2026-08-18', '2026-08-22', '2026-08-29'],
    )).toBe('2026-08-22');
    expect(nearestPushCalendarAnomalyDate('2026-08-20', [])).toBeNull();
  });
});
