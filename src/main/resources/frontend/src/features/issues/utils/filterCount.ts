import { IssueSearchRequest } from '../types';

const DEFAULT_SORT = 'updatedAt';
const DEFAULT_SORT_DIR: IssueSearchRequest['sortDir'] = 'DESC';

const hasValues = <T>(values?: T[]) => Array.isArray(values) && values.length > 0;
const hasText = (value?: string | null) => Boolean(value?.trim());

export const getActiveIssueFilterCount = (filters: Partial<IssueSearchRequest>): number => {
  const hasCustomSort =
    (filters.sort ?? DEFAULT_SORT) !== DEFAULT_SORT ||
    (filters.sortDir ?? DEFAULT_SORT_DIR) !== DEFAULT_SORT_DIR;

  return [
    hasValues(filters.status),
    hasValues(filters.priority),
    hasValues(filters.type),
    hasValues(filters.severity),
    hasText(filters.assigneeId) || Boolean(filters.assigneeType),
    hasText(filters.reporterId),
    hasCustomSort
  ].filter(Boolean).length;
};
