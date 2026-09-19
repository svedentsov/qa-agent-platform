import {render, screen, waitFor} from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import {beforeEach, describe, expect, it, vi} from 'vitest';
import {DEFAULT_PROJECT_FILTERS} from '../projectTypes';
import {getProjectListPath} from '../projectNavigation';

const router = vi.hoisted(() => ({
  pathname: '/projects',
  search: '',
  navigate: vi.fn(),
  replace: vi.fn(),
}));

const listQuery = vi.hoisted(() => ({
  data: {
    items: [],
    page: 0,
    limit: 25,
    totalItems: 0,
    totalPages: 1,
    hasNext: false,
    hasPrevious: false,
    canCreate: false,
  },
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

describe('projects catalog search DOM contract', () => {
  beforeEach(() => {
    router.pathname = '/projects';
    router.search = '';
    router.navigate.mockReset();
    router.replace.mockReset();
    listQuery.refetch.mockReset();
  });

  it('exposes a named search field and writes a trimmed query to the catalog URL', async () => {
    const user = userEvent.setup();
    render(<ProjectsCatalogPage />);

    const search = screen.getByRole('searchbox', {name: 'Поиск проектов'});
    expect(search.getAttribute('placeholder')).toBe('Поиск по названию, описанию или Jira key');

    await user.type(search, '  Проект Alpha  ');

    await waitFor(() => expect(router.replace).toHaveBeenCalledWith(
      getProjectListPath({...DEFAULT_PROJECT_FILTERS, q: 'Проект Alpha'}),
    ));
    expect(screen.getByRole('button', {name: 'Очистить поиск'})).toBeTruthy();
  });
});
