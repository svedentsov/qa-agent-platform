import type { ReactNode } from 'react';

export const hasAccessibleContent = (value: ReactNode): boolean => (
  value !== undefined
  && value !== null
  && value !== false
  && value !== ''
);

export const mergeDescriptionIds = (...values: Array<string | undefined>): string | undefined => {
  const ids = values.flatMap((value) => value?.split(/\s+/).filter(Boolean) ?? []);
  return ids.length > 0 ? Array.from(new Set(ids)).join(' ') : undefined;
};

export const toDomId = (value: string): string => value.replace(/:/g, '');
