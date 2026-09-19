import type {
  ProjectFilters,
  ProjectSort,
  ProjectSortDirection,
  ProjectStatusFilter,
} from './projectTypes';
import {DEFAULT_PROJECT_FILTERS} from './projectTypes';

const PROJECT_ID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const PROJECT_ROUTE_PATTERN = /^\/projects\/([^/]+)$/;
const PROJECT_RETURN_QUERY_KEYS = new Set(['status', 'q', 'sort', 'direction', 'page', 'limit']);

export const isProjectId = (value: string): boolean => PROJECT_ID_PATTERN.test(value);

export const parseProjectId = (pathname: string): string | null => {
  const match = pathname.match(PROJECT_ROUTE_PATTERN);
  if (!match) return null;
  try {
    const candidate = decodeURIComponent(match[1]);
    return isProjectId(candidate) ? candidate : null;
  } catch {
    return null;
  }
};

export const isProjectDetailPath = (pathname: string): boolean => pathname.startsWith('/projects/');

export const getProjectPath = (projectId: string, returnTo?: string): string => {
  const safeReturnTo = sanitizeProjectReturnTo(returnTo);
  const encodedReturnTo = safeReturnTo !== '/projects'
    ? `?returnTo=${encodeURIComponent(safeReturnTo)}`
    : '';
  return `/projects/${encodeURIComponent(projectId)}${encodedReturnTo}`;
};

export const sanitizeProjectReturnTo = (value: string | null | undefined): string => {
  if (!value) return '/projects';

  try {
    const url = new URL(value, 'https://projects.local');
    if (url.origin !== 'https://projects.local' || url.pathname !== '/projects' || url.hash) {
      return '/projects';
    }
    for (const key of url.searchParams.keys()) {
      if (!PROJECT_RETURN_QUERY_KEYS.has(key)) return '/projects';
    }

    const filters = parseProjectFilters(url.search);
    return `/projects${serializeProjectFilters(filters)}`;
  } catch {
    return '/projects';
  }
};

const enumValue = <T extends string>(value: string | null, allowed: readonly T[], fallback: T): T => (
  value && allowed.includes(value as T) ? value as T : fallback
);

export const parseProjectFilters = (search: string): ProjectFilters => {
  const params = new URLSearchParams(search);
  const rawPage = Number.parseInt(params.get('page') ?? '', 10);
  const rawLimit = Number.parseInt(params.get('limit') ?? '', 10);
  const limit = [10, 25, 50].includes(rawLimit) ? rawLimit : DEFAULT_PROJECT_FILTERS.limit;

  return {
    status: enumValue<ProjectStatusFilter>(params.get('status'), ['ACTIVE', 'ARCHIVED', 'ALL'], DEFAULT_PROJECT_FILTERS.status),
    q: params.get('q')?.trim() ?? DEFAULT_PROJECT_FILTERS.q,
    sort: enumValue<ProjectSort>(params.get('sort'), ['name', 'updatedAt', 'createdAt'], DEFAULT_PROJECT_FILTERS.sort),
    direction: enumValue<ProjectSortDirection>(params.get('direction'), ['asc', 'desc'], DEFAULT_PROJECT_FILTERS.direction),
    page: Number.isFinite(rawPage) && rawPage >= 0 ? rawPage : DEFAULT_PROJECT_FILTERS.page,
    limit,
  };
};

export const serializeProjectFilters = (filters: ProjectFilters): string => {
  const params = new URLSearchParams();
  if (filters.status !== DEFAULT_PROJECT_FILTERS.status) params.set('status', filters.status);
  if (filters.q) params.set('q', filters.q);
  if (filters.sort !== DEFAULT_PROJECT_FILTERS.sort) params.set('sort', filters.sort);
  if (filters.direction !== DEFAULT_PROJECT_FILTERS.direction) params.set('direction', filters.direction);
  if (filters.page !== DEFAULT_PROJECT_FILTERS.page) params.set('page', String(filters.page));
  if (filters.limit !== DEFAULT_PROJECT_FILTERS.limit) params.set('limit', String(filters.limit));
  const query = params.toString();
  return query ? `?${query}` : '';
};

export const getProjectListPath = (filters: ProjectFilters): string => `/projects${serializeProjectFilters(filters)}`;
