import {ApiError, api} from '../../api';
import type {
  Project,
  ProjectCreateRequest,
  ProjectDeletionBlocker,
  ProjectDetail,
  ProjectFilters,
  ProjectListResponse,
  ProjectPatchRequest,
  ProjectUsageResponse,
} from './projectTypes';
import {formatProjectDeletionBlockers} from './projectLabels';

const BASE_URL = '/projects';

export const getProjects = async (filters: ProjectFilters): Promise<ProjectListResponse> => {
  const response = await api.get<ProjectListResponse>(BASE_URL, {
    params: {
      status: filters.status,
      q: filters.q || undefined,
      sort: filters.sort,
      direction: filters.direction,
      page: filters.page,
      limit: filters.limit,
    },
  });
  return response.data;
};

export const getProject = async (id: string): Promise<ProjectDetail> => {
  const response = await api.get<ProjectDetail>(`${BASE_URL}/${encodeURIComponent(id)}`);
  return response.data;
};

export const getProjectUsage = async (id: string): Promise<ProjectUsageResponse> => {
  const response = await api.get<ProjectUsageResponse>(`${BASE_URL}/${encodeURIComponent(id)}/usage`);
  return response.data;
};

export const createProject = async (data: ProjectCreateRequest): Promise<ProjectDetail> => {
  const response = await api.post<ProjectDetail>(BASE_URL, data);
  return response.data;
};

export const patchProject = async (id: string, data: ProjectPatchRequest): Promise<ProjectDetail> => {
  const response = await api.patch<ProjectDetail>(`${BASE_URL}/${encodeURIComponent(id)}`, data);
  return response.data;
};

export const archiveProject = async (id: string): Promise<void> => {
  await api.post<void>(`${BASE_URL}/${encodeURIComponent(id)}/archive`);
};

export const restoreProject = async (id: string): Promise<void> => {
  await api.post<void>(`${BASE_URL}/${encodeURIComponent(id)}/restore`);
};

export const deleteProject = async (id: string): Promise<void> => {
  await api.delete<void>(`${BASE_URL}/${encodeURIComponent(id)}`);
};

export interface ProjectApiErrorInfo {
  code?: string;
  message: string;
  fieldErrors: Record<string, string>;
}

const isRecord = (value: unknown): value is Record<string, unknown> => (
  typeof value === 'object' && value !== null
);

const readFieldErrors = (body: unknown): Record<string, string> => {
  if (!isRecord(body)) return {};
  const source = body.fields;
  if (!isRecord(source)) return {};

  return Object.fromEntries(
    Object.entries(source).flatMap(([key, value]) => {
      if (typeof value === 'string' && value.trim()) return [[key, value.trim()]];
      if (Array.isArray(value) && typeof value[0] === 'string') return [[key, value[0]]];
      return [];
    }),
  );
};

const readDeletionBlockers = (body: Record<string, unknown>): ProjectDeletionBlocker[] => {
  if (!Array.isArray(body.blockers)) return [];
  return body.blockers.flatMap((value) => {
    if (!isRecord(value) || typeof value.code !== 'string') return [];
    const count = value.count;
    return [{
      code: value.code,
      label: typeof value.label === 'string' ? value.label : null,
      count: typeof count === 'number' ? count : null,
    }];
  });
};

export const getProjectApiError = (error: unknown): ProjectApiErrorInfo => {
  if (!(error instanceof ApiError)) {
    return {
      message: error instanceof Error ? error.message : 'Не удалось выполнить операцию с проектом',
      fieldErrors: {},
    };
  }

  const body = isRecord(error.responseBody) ? error.responseBody : {};
  const code = typeof body.code === 'string' ? body.code : undefined;
  const deletionBlockers = readDeletionBlockers(body);
  const message = code === 'PROJECT_IN_USE'
    ? deletionBlockers.length > 0
      ? `Проект используется: ${formatProjectDeletionBlockers(deletionBlockers)}`
      : 'Проект используется и не может быть удалён'
    : code === 'PROJECT_NAME_CONFLICT'
      ? 'Проект с таким названием уже существует'
      : code === 'PROJECT_VERSION_CONFLICT'
      ? 'Проект изменился. Обновите карточку и повторите действие'
      : code === 'PROJECT_ACTION_FORBIDDEN'
          ? 'Действие недоступно для вашей роли'
          : code === 'PROJECT_VALIDATION_FAILED'
            ? 'Проверьте поля проекта'
          : error.message;

  return {code, message, fieldErrors: readFieldErrors(body)};
};

export const isProjectNotFoundError = (error: unknown): boolean => (
  error instanceof ApiError
  && error.status === 404
  && isRecord(error.responseBody)
  && error.responseBody.code === 'PROJECT_NOT_FOUND'
);
