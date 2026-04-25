import { describe, expect, it } from 'vitest';
import {
  buildQueryFromFiltersState,
  parseCompareMode,
  parseGranularity,
  parsePeriodPreset,
  parseStateFromSearch,
} from './useObservabilityFilters';

describe('useObservabilityFilters helpers', () => {
  it('parses valid query params', () => {
    const state = parseStateFromSearch(
      '?period=last30d&compare=none&granularity=week&projectId=p1&agentGroup=L4&model=gpt-4o&start=2026-04-01&end=2026-04-23'
    );
    expect(state.periodPreset).toBe('last30d');
    expect(state.customStartDate).toBe('2026-04-01');
    expect(state.customEndDate).toBe('2026-04-23');
    expect(state.compareMode).toBe('none');
    expect(state.granularity).toBe('week');
    expect(state.projectId).toBe('p1');
    expect(state.agentGroup).toBe('L4');
    expect(state.model).toBe('gpt-4o');
  });

  it('falls back to defaults for invalid params', () => {
    expect(parsePeriodPreset('bad')).toBe('last7d');
    expect(parsePeriodPreset('custom')).toBe('custom');
    expect(parseCompareMode('bad')).toBe('prevPeriod');
    expect(parseGranularity('bad')).toBe('day');
  });

  it('builds compare range for prevPeriod mode', () => {
    const query = buildQueryFromFiltersState({
      periodPreset: 'last7d',
      customStartDate: '',
      customEndDate: '',
      compareMode: 'prevPeriod',
      granularity: 'day',
      projectId: '',
      agentGroup: '',
      model: '',
    });

    expect(query.compareStart).toBeDefined();
    expect(query.compareEnd).toBeDefined();
    expect(query.granularity).toBe('day');
  });

  it('omits compare range for none mode', () => {
    const query = buildQueryFromFiltersState({
      periodPreset: 'last7d',
      customStartDate: '',
      customEndDate: '',
      compareMode: 'none',
      granularity: 'day',
      projectId: '',
      agentGroup: '',
      model: '',
    });

    expect(query.compareStart).toBeUndefined();
    expect(query.compareEnd).toBeUndefined();
  });

  it('adds advanced filters to query only when non-empty', () => {
    const query = buildQueryFromFiltersState({
      periodPreset: 'last7d',
      customStartDate: '',
      customEndDate: '',
      compareMode: 'none',
      granularity: 'day',
      projectId: ' 123e4567-e89b-42d3-a456-426614174000 ',
      agentGroup: 'L5',
      model: 'gpt-4.1',
    });

    expect(query.projectId).toBe('123e4567-e89b-42d3-a456-426614174000');
    expect(query.agentGroup).toBe('L5');
    expect(query.model).toBe('gpt-4.1');
  });

  it('omits invalid project UUID from the API query', () => {
    const query = buildQueryFromFiltersState({
      periodPreset: 'last7d',
      customStartDate: '',
      customEndDate: '',
      compareMode: 'none',
      granularity: 'day',
      projectId: 'abc',
      agentGroup: 'L5',
      model: '',
    });

    expect(query.projectId).toBeUndefined();
    expect(query.agentGroup).toBe('L5');
  });

  it('builds range from custom dates', () => {
    const query = buildQueryFromFiltersState({
      periodPreset: 'custom',
      customStartDate: '2026-04-01',
      customEndDate: '2026-04-23',
      compareMode: 'none',
      granularity: 'day',
      projectId: '',
      agentGroup: '',
      model: '',
    });

    const expectedStart = new Date(2026, 3, 1, 0, 0, 0, 0);
    const expectedEnd = new Date(2026, 3, 23, 23, 59, 59, 999);
    expect(new Date(query.start).getTime()).toBe(expectedStart.getTime());
    expect(new Date(query.end).getTime()).toBe(expectedEnd.getTime());
  });
});
