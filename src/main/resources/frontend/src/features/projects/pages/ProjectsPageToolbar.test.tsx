import {render, screen, waitFor} from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import {beforeEach, describe, expect, it, vi} from 'vitest';
import type {Project, ProjectListResponse} from '../projectTypes';
import {getProjectListPath} from '../projectNavigation';

const router = vi.hoisted(() => ({
  pathname: '/projects',
  search: '?status=ARCHIVED&q=Alpha&sort=name&direction=asc&page=2',
  navigate: vi.fn(),
  replace: vi.fn(),
}));

const listQuery = vi.hoisted(() => ({
  data: undefined as ProjectListResponse | undefined,
  isLoading: false,
  isFetching: false,
  isError: false,
  refetch: vi.fn(),
}));

const commands = vi.hoisted(() => ({
  create: {isPending: false, mutate: vi.fn()},
  patch: {isPending: false, mutate: vi.fn()},
  archive: {isPending: false, mutate: vi.fn()},
  restore: {isPending: false, mutate: vi.fn()},
  remove: {isPending: false, mutate: vi.fn()},
}));

vi.mock('../../../hooks/useRouter', () => ({
  useRouter: () => router,
}));

vi.mock('../hooks/useProjectResources', () => ({
  useProjectList: () => listQuery,
}));

vi.mock('../hooks/useProjectCommands', () => ({
  useProjectCommands: () => commands,
}));

import {ProjectsCatalogPage} from './ProjectsPage';

const project: Project = {
  id: 'project-toolbar',
  name: 'Проект Alpha',
  description: 'Описание проекта',
  confluenceUrl: null,
  jiraProjectKey: 'ALPHA',
  status: 'ARCHIVED',
  createdBy: 'owner',
  createdAt: '2026-09-01T10:00:00Z',
  updatedAt: '2026-09-19T10:00:00Z',
  totalTestCases: 4,
  capabilities: {view: true, edit: false, archive: false, restore: false, delete: false},
};

const data: ProjectListResponse = {
  items: [project],
  page: 2,
  limit: 25,
  totalItems: 3,
  totalPages: 4,
  hasNext: true,
  hasPrevious: true,
  canCreate: false,
};

describe('панель списка проектов', () => {
  beforeEach(() => {
    router.pathname = '/projects';
    router.search = '?status=ARCHIVED&q=Alpha&sort=name&direction=asc&page=2';
    router.navigate.mockReset();
    router.replace.mockReset();
    listQuery.data = data;
    listQuery.isLoading = false;
    listQuery.isFetching = false;
    listQuery.isError = false;
    listQuery.refetch.mockReset();
  });

  it('читает и изменяет поиск, статус, сортировку, направление и номер страницы, показывая счётчик', async () => {
    const user = userEvent.setup();
    const initialFilters = {
      status: 'ARCHIVED' as const,
      q: 'Alpha',
      sort: 'name' as const,
      direction: 'asc' as const,
      page: 2,
      limit: 25,
    };

    render(<ProjectsCatalogPage />);

    expect((screen.getByRole('searchbox', {name: 'Поиск проектов'}) as HTMLInputElement).value).toBe('Alpha');
    expect((screen.getByRole('combobox', {name: 'Фильтр статуса проектов'}) as HTMLSelectElement).value).toBe('ARCHIVED');
    expect((screen.getByRole('combobox', {name: 'Сортировка проектов'}) as HTMLSelectElement).value).toBe('name');
    expect((screen.getByRole('combobox', {name: 'Направление сортировки'}) as HTMLSelectElement).value).toBe('asc');
    expect(screen.getByText('3 проектов')).toBeTruthy();
    expect(screen.getByText('Страница 3 из 4')).toBeTruthy();

    await user.selectOptions(
      screen.getByRole('combobox', {name: 'Фильтр статуса проектов'}),
      'ALL',
    );
    expect(router.replace).toHaveBeenLastCalledWith(
      getProjectListPath({...initialFilters, status: 'ALL', page: 0}),
    );

    await user.selectOptions(
      screen.getByRole('combobox', {name: 'Сортировка проектов'}),
      'createdAt',
    );
    expect(router.replace).toHaveBeenLastCalledWith(
      getProjectListPath({...initialFilters, sort: 'createdAt', page: 0}),
    );

    await user.selectOptions(
      screen.getByRole('combobox', {name: 'Направление сортировки'}),
      'desc',
    );
    expect(router.replace).toHaveBeenLastCalledWith(
      getProjectListPath({...initialFilters, direction: 'desc', page: 0}),
    );

    await user.click(screen.getByRole('button', {name: 'Далее'}));
    expect(router.replace).toHaveBeenLastCalledWith(
      getProjectListPath({...initialFilters, page: 3}),
    );

    const search = screen.getByRole('searchbox', {name: 'Поиск проектов'});
    await user.clear(search);
    await user.type(search, 'Beta');
    await waitFor(() => expect(router.replace).toHaveBeenLastCalledWith(
      getProjectListPath({...initialFilters, q: 'Beta', page: 0}),
    ));
  });
});
