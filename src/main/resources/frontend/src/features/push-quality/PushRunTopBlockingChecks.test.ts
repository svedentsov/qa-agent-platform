import { describe, expect, it } from 'vitest';
import {
  selectTopBlockingChecks,
  type PushRunTopBlockingItem,
} from './PushRunTopBlockingChecks';

const item = (
  evaluatorCode: string,
  blockedRows: number | null,
): PushRunTopBlockingItem => ({
  evaluatorCode,
  blockedRows,
} as PushRunTopBlockingItem);

describe('selectTopBlockingChecks', () => {
  it('returns an empty ranking when no check blocks a row', () => {
    expect(selectTopBlockingChecks([
      item('CHECK-ZERO', 0),
      item('CHECK-UNKNOWN', null),
    ])).toEqual([]);
  });

  it('keeps all available checks when there are fewer than ten', () => {
    expect(selectTopBlockingChecks([
      item('CHECK-B', 1),
      item('CHECK-A', 3),
    ]).map(check => check.evaluatorCode)).toEqual([
      'CHECK-A',
      'CHECK-B',
    ]);
  });

  it('filters unknown and zero counts, sorts ties by evaluator code, and caps at ten', () => {
    const items = [
      item('CHECK-12', 1),
      item('CHECK-03', 4),
      item('CHECK-02', 4),
      item('CHECK-00', 0),
      item('CHECK-UNKNOWN', null),
      ...Array.from({ length: 9 }, (_, index) => item(`CHECK-${20 + index}`, 2)),
    ];

    const result = selectTopBlockingChecks(items);

    expect(result).toHaveLength(10);
    expect(result.map(check => check.evaluatorCode)).toEqual([
      'CHECK-02',
      'CHECK-03',
      'CHECK-20',
      'CHECK-21',
      'CHECK-22',
      'CHECK-23',
      'CHECK-24',
      'CHECK-25',
      'CHECK-26',
      'CHECK-27',
    ]);
  });

});
