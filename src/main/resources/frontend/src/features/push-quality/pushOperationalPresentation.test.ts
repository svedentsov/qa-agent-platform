import { describe, expect, it } from 'vitest';
import type {
  PushOperationalDashboardResponse,
  PushOperationalGroup,
  PushOperationalObservation,
} from './types';
import {
  buildPushOperationalSummary,
  formatOperationalDate,
  formatOperationalDateTime,
  operationalObservationCount,
  summarizePushOperationalTrend,
} from './pushOperationalPresentation';

const observation = (
  overrides: Partial<PushOperationalObservation> = {},
): PushOperationalObservation => ({
  groupKey: 'THROUGHPUT',
  metricKey: 'runs_per_day',
  label: 'Runs per day',
  kind: 'TIME_SERIES',
  status: 'AVAILABLE',
  unit: 'runs',
  value: 1,
  numerator: null,
  denominator: null,
  bucketStart: '2026-08-01T00:00:00Z',
  category: null,
  reasonCode: null,
  ...overrides,
});

const group = (
  overrides: Partial<PushOperationalGroup> = {},
): PushOperationalGroup => ({
  groupKey: 'THROUGHPUT',
  label: 'Throughput',
  status: 'AVAILABLE',
  observations: [observation()],
  ...overrides,
});

const dashboard = (
  groups: PushOperationalGroup[],
): PushOperationalDashboardResponse => ({
  schemaVersion: 'schema-v1',
  operationalCatalogVersion: 'catalog-v1',
  rollupVersion: 'rollup-v1',
  readModelVersion: 'read-v1',
  projectId: 'project-1',
  from: '2026-08-01T00:00:00Z',
  to: '2026-08-08T00:00:00Z',
  asOf: '2026-08-08T00:00:00Z',
  generatedAt: '2026-08-08T00:00:00Z',
  registeredGroupCount: groups.length,
  presentedGroupCount: groups.length,
  groups,
});

describe('pushOperationalPresentation', () => {
  it('orders confirmed data exceptions before available groups', () => {
    const model = buildPushOperationalSummary(dashboard([
      group(),
      group({
        groupKey: 'QUEUE',
        label: 'Queue',
        status: 'PARTIAL',
        observations: [observation({
          groupKey: 'QUEUE',
          metricKey: 'queue_depth_history',
          status: 'NOT_AVAILABLE',
          value: null,
          reasonCode: 'QUEUE_HISTORY_NOT_PERSISTED',
        })],
      }),
      group({
        groupKey: 'FAILURES',
        label: 'Failures',
        status: 'NOT_AVAILABLE',
      }),
    ]));

    expect(model.tone).toBe('attention');
    expect(model.exceptions.map(item => item.groupKey)).toEqual([
      'FAILURES',
      'QUEUE',
    ]);
    expect(model.orderedGroups.map(item => item.groupKey)).toEqual([
      'FAILURES',
      'QUEUE',
      'THROUGHPUT',
    ]);
    expect(model.exceptions[1]?.reason).toBe(
      'История глубины очереди пока не сохраняется',
    );
  });

  it('does not create an alarm from numeric values without a server status', () => {
    const model = buildPushOperationalSummary(dashboard([
      group({
        groupKey: 'LLM',
        label: 'LLM',
        observations: [observation({
          groupKey: 'LLM',
          metricKey: 'llm_failure_rate',
          kind: 'KPI',
          unit: 'ratio',
          value: 0.25,
        })],
      }),
    ]));

    expect(model.tone).toBe('ready');
    expect(model.exceptions).toEqual([]);
  });

  it('explains an empty operational catalog instead of claiming readiness', () => {
    const model = buildPushOperationalSummary(dashboard([]));

    expect(model.tone).toBe('empty');
    expect(model.title).toBe('Метрики для проекта не настроены');
    expect(model.orderedGroups).toEqual([]);
  });

  it('summarizes an available time series in chronological order', () => {
    const summary = summarizePushOperationalTrend([
      observation({ value: 9, bucketStart: '2026-08-03T00:00:00Z' }),
      observation({ value: 3, bucketStart: '2026-08-01T00:00:00Z' }),
      observation({ value: 6, bucketStart: '2026-08-02T00:00:00Z' }),
      observation({ value: null, status: 'NOT_AVAILABLE' }),
    ]);

    expect(summary?.first.value).toBe(3);
    expect(summary?.last.value).toBe(9);
    expect(summary?.delta).toBe(6);
    expect(summary?.direction).toBe('up');
  });

  it('does not present a single sample as a trend', () => {
    expect(summarizePushOperationalTrend([observation()])).toBeNull();
  });

  it('ignores invalid dates and non-finite values in trends', () => {
    const summary = summarizePushOperationalTrend([
      observation({ value: Number.NaN }),
      observation({ value: 4, bucketStart: 'not-a-date' }),
      observation({ value: 2, bucketStart: '2026-08-01T00:00:00Z' }),
      observation({ value: 5, bucketStart: '2026-08-02T00:00:00Z' }),
    ]);

    expect(summary?.delta).toBe(3);
  });

  it('formats invalid dates with a stable fallback', () => {
    expect(formatOperationalDate('not-a-date')).toBe('Неизвестно');
    expect(formatOperationalDateTime(null)).toBe('Неизвестно');
  });

  it('uses correct Russian value forms', () => {
    expect(operationalObservationCount(1)).toBe('1 значение');
    expect(operationalObservationCount(2)).toBe('2 значения');
    expect(operationalObservationCount(5)).toBe('5 значений');
    expect(operationalObservationCount(11)).toBe('11 значений');
    expect(operationalObservationCount(21)).toBe('21 значение');
  });
});
