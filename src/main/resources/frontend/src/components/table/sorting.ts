import { naturalSortCompare } from '../../utils/formatters';
import type {
  DataTableGroupingOptions,
  SortState,
} from './types';

export type TableSortableValue = string | number | null | undefined;

const MISSING_TEXT_VALUES = new Set(['', 'N/A', '—']);
const ISO_DATE_SORT_VALUE = /^\d{4}-\d{2}-\d{2}(?:[T\s].*)?$/;

const parseTableDateSortValue = (value: string): number => (
  ISO_DATE_SORT_VALUE.test(value.trim()) ? Date.parse(value) : Number.NaN
);

export const isMissingTableSortValue = (
  value: TableSortableValue,
): boolean => (
  value == null
  || (typeof value === 'number' && Number.isNaN(value))
  || (typeof value === 'string'
    && MISSING_TEXT_VALUES.has(value.trim().toLocaleUpperCase('en-US')))
);

/**
 * Shared table ordering policy: unavailable values are the smallest values.
 * Therefore they appear first in ascending order and last in descending order.
 */
export const compareTableSortValues = (
  valueA: TableSortableValue,
  valueB: TableSortableValue,
  desc = false,
  missingLast = false,
): number => {
  const valueAMissing = isMissingTableSortValue(valueA);
  const valueBMissing = isMissingTableSortValue(valueB);

  if (valueAMissing && valueBMissing) return 0;
  if (valueAMissing) return missingLast || desc ? 1 : -1;
  if (valueBMissing) return missingLast || desc ? -1 : 1;

  let comparison: number;
  if (typeof valueA === 'number' && typeof valueB === 'number') {
    comparison = valueA - valueB;
  } else if (typeof valueA === 'string' && typeof valueB === 'string') {
    const dateA = parseTableDateSortValue(valueA);
    const dateB = parseTableDateSortValue(valueB);
    comparison = !Number.isNaN(dateA) && !Number.isNaN(dateB)
      ? dateA - dateB
      : naturalSortCompare(valueA, valueB);
  } else {
    comparison = naturalSortCompare(String(valueA), String(valueB));
  }

  return desc ? -comparison : comparison;
};

type OrderTableDataOptions<T> = {
  data: readonly T[];
  sortStates: readonly SortState[];
  getSortValue: (item: T, field: string) => TableSortableValue;
  sortMissingLastFields?: ReadonlySet<string>;
  grouping?: DataTableGroupingOptions<T>;
};

/**
 * Orders the complete table data set before a consumer applies pagination.
 * Grouped tables are ordered in two stages: groups first, then rows inside
 * every group. DataTable and externally paginated tables share this function
 * so changing the page size cannot change the effective sort domain.
 */
export const orderTableData = <T>({
  data,
  sortStates,
  getSortValue,
  sortMissingLastFields,
  grouping,
}: OrderTableDataOptions<T>): T[] => {
  const compareItems = (itemA: T, itemB: T): number => {
    for (const state of sortStates) {
      const comparison = compareTableSortValues(
        getSortValue(itemA, state.field),
        getSortValue(itemB, state.field),
        state.desc,
        sortMissingLastFields?.has(state.field),
      );
      if (comparison !== 0) return comparison;
    }
    return 0;
  };

  if (!grouping?.enabled) {
    return sortStates.length > 0 ? [...data].sort(compareItems) : [...data];
  }

  const groups = new Map<string, T[]>();
  data.forEach((item) => {
    const groupKey = grouping.getGroupKey(item);
    groups.set(groupKey, [...(groups.get(groupKey) ?? []), item]);
  });
  const orderedGroups = [...groups.entries()].map(([key, items]) => ({
    key,
    items: sortStates.length > 0 ? [...items].sort(compareItems) : items,
  }));

  if (sortStates.length > 0) {
    orderedGroups.sort((groupA, groupB) => {
      for (const state of sortStates) {
        if (grouping.getGroupSortValue) {
          const groupAValue = grouping.getGroupSortValue(
            groupA.key,
            groupA.items,
            state.field,
          );
          const groupBValue = grouping.getGroupSortValue(
            groupB.key,
            groupB.items,
            state.field,
          );
          if (groupAValue === undefined && groupBValue === undefined) {
            continue;
          }
          const comparison = compareTableSortValues(
            groupAValue,
            groupBValue,
            state.desc,
            sortMissingLastFields?.has(state.field),
          );
          if (comparison !== 0) return comparison;
          continue;
        }
        const comparison = compareTableSortValues(
          getSortValue(groupA.items[0], state.field),
          getSortValue(groupB.items[0], state.field),
          state.desc,
          sortMissingLastFields?.has(state.field),
        );
        if (comparison !== 0) return comparison;
      }
      return 0;
    });
  }

  return orderedGroups.flatMap(group => group.items);
};
