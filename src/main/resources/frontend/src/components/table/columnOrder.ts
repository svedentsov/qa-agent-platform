import type { ColumnDef } from './types';

export const isStructuralTableColumn = (key: string): boolean => (
  key === 'checkbox' || key === 'actions'
);

export const getOrderedDataColumnKeys = <T,>(
  columns: ColumnDef<T>[],
): string[] => (
  [...columns]
    .filter(column => !isStructuralTableColumn(column.key))
    .sort((left, right) => left.order - right.order)
    .map(column => column.key)
);

export const reorderColumnKeys = (
  keys: string[],
  activeKey: string,
  overKey: string,
): string[] => {
  const activeIndex = keys.indexOf(activeKey);
  const overIndex = keys.indexOf(overKey);
  if (activeIndex === -1 || overIndex === -1 || activeIndex === overIndex) {
    return keys;
  }

  const next = [...keys];
  const [active] = next.splice(activeIndex, 1);
  next.splice(overIndex, 0, active);
  return next;
};
