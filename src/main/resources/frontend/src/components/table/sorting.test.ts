import { describe, expect, it } from 'vitest';
import {
  compareTableSortValues,
  isMissingTableSortValue,
  orderTableData,
  type TableSortableValue,
} from './sorting';

describe('shared table sorting', () => {
  it.each([
    null,
    undefined,
    Number.NaN,
    '',
    '   ',
    'N/A',
    'n/a',
    '—',
  ])('recognizes %s as an unavailable value', (value) => {
    expect(isMissingTableSortValue(value)).toBe(true);
  });

  it('places unavailable values first when sorting ascending', () => {
    const values: TableSortableValue[] = [30, 'N/A', null, '—', 10];

    expect([...values].sort((left, right) => (
      compareTableSortValues(left, right, false)
    ))).toEqual(['N/A', null, '—', 10, 30]);
  });

  it('places unavailable values last when sorting descending', () => {
    const values: TableSortableValue[] = [30, 'N/A', null, '—', 10];

    expect([...values].sort((left, right) => (
      compareTableSortValues(left, right, true)
    ))).toEqual([30, 10, 'N/A', null, '—']);
  });

  it('keeps unavailable scores after numbers in both directions before pagination', () => {
    const rows = [
      { score: null, id: 'missing-a' },
      ...Array.from({ length: 11 }, (_, index) => ({
        score: index + 1,
        id: `score-${index + 1}`,
      })),
      { score: null, id: 'missing-b' },
    ];
    for (const desc of [false, true]) {
      const sorted = orderTableData({
        data: rows,
        sortStates: [{ field: 'score', desc }],
        getSortValue: row => row.score,
        sortMissingLastFields: new Set(['score']),
      });
      expect(sorted.slice(0, 10).every(row => row.score !== null)).toBe(true);
      expect(sorted.slice(-2).map(row => row.id))
        .toEqual(['missing-a', 'missing-b']);
      expect(sorted[0].score).toBe(desc ? 11 : 1);
    }
  });

  it('does not interpret ordinary titles ending in numbers as dates', () => {
    expect(compareTableSortValues(
      'Запись 049',
      'Явный край полного списка 2',
      true,
    )).toBeGreaterThan(0);
  });

  it('orders the complete data set before a consumer takes a page', () => {
    const rows = Array.from({ length: 20 }, (_, index) => ({
      id: String(index),
      title: index === 19 ? 'Актуальный конец полного списка' : `Запись ${index}`,
    }));

    const firstPage = orderTableData({
      data: rows,
      sortStates: [{ field: 'title', desc: false }],
      getSortValue: (row, field) => field === 'title' ? row.title : null,
    }).slice(0, 10);

    expect(firstPage[0].id).toBe('19');
    expect(firstPage).toHaveLength(10);
  });

  it('sorts groups first and rows inside every group second', () => {
    const rows = [
      { id: 'a-low', group: 'A', score: 10 },
      { id: 'b-low', group: 'B', score: 60 },
      { id: 'a-high', group: 'A', score: 30 },
      { id: 'b-high', group: 'B', score: 80 },
    ];

    const ordered = orderTableData({
      data: rows,
      sortStates: [{ field: 'score', desc: true }],
      getSortValue: (row, field) => field === 'score' ? row.score : null,
      grouping: {
        enabled: true,
        getGroupKey: row => row.group,
        getGroupSortValue: (_group, items) => (
          items.reduce((sum, item) => sum + item.score, 0) / items.length
        ),
      },
    });

    expect(ordered.map(row => row.id)).toEqual([
      'b-high',
      'b-low',
      'a-high',
      'a-low',
    ]);
  });
});
