import {render, screen, within} from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import {describe, expect, it, vi} from 'vitest';
import {ProjectList} from './ProjectList';
import type {ProjectListProps} from './ProjectList';
import type {Project, ProjectListResponse} from '../projectTypes';

const project: Project = {
  id: 'project-state',
  name: 'Проект для проверки состояний',
  description: 'Описание проекта',
  confluenceUrl: null,
  jiraProjectKey: null,
  status: 'ACTIVE',
  createdBy: 'owner',
  createdAt: '2026-09-19T10:00:00Z',
  updatedAt: '2026-09-19T10:00:00Z',
  totalTestCases: 2,
  capabilities: {view: true, edit: false, archive: false, restore: false, delete: false},
};

const data: ProjectListResponse = {
  items: [project],
  page: 0,
  limit: 25,
  totalItems: 1,
  totalPages: 1,
  hasNext: false,
  hasPrevious: false,
  canCreate: false,
};

const renderList = (overrides: Partial<ProjectListProps> = {}) => render(
  <ProjectList
    data={data}
    hasFilters={false}
    isLoading={false}
    isFetching={false}
    isError={false}
    onRetry={vi.fn()}
    onResetFilters={vi.fn()}
    onOpen={vi.fn()}
    onEdit={vi.fn()}
    onArchive={vi.fn()}
    onRestore={vi.fn()}
    onDelete={vi.fn()}
    {...overrides}
  />,
);

describe('состояния списка проектов', () => {
  it('показывает загрузку со скелетоном и статусом для вспомогательных технологий', () => {
    renderList({isLoading: true, data: undefined});

    const status = screen.getByRole('status');
    expect(within(status).getByText('Загружаем проекты...')).not.toBeNull();
    expect(status.querySelector('[aria-hidden="true"]')).not.toBeNull();
    expect(screen.queryByRole('table')).toBeNull();
  });

  it('показывает пустой результат с действием сброса фильтров', async () => {
    const onResetFilters = vi.fn();
    const user = userEvent.setup();

    renderList({
      data: {...data, items: [], totalItems: 0},
      hasFilters: true,
      onResetFilters,
    });

    expect(screen.getByRole('heading', {name: 'Проекты не найдены'})).not.toBeNull();
    await user.click(screen.getByRole('button', {name: 'Сбросить фильтры'}));

    expect(onResetFilters).toHaveBeenCalledTimes(1);
  });

  it('показывает ошибку загрузки и позволяет повторить запрос', async () => {
    const onRetry = vi.fn();
    const user = userEvent.setup();

    renderList({data: undefined, isError: true, onRetry});

    expect(screen.getByRole('heading', {name: 'Не удалось загрузить проекты'})).not.toBeNull();
    await user.click(screen.getByRole('button', {name: 'Повторить'}));

    expect(onRetry).toHaveBeenCalledTimes(1);
  });

  it('сохраняет табличную семантику и открывает проект с клавиатуры', async () => {
    const onOpen = vi.fn();
    const user = userEvent.setup();

    renderList({onOpen});

    const table = screen.getByRole('table', {name: 'Каталог проектов'});
    expect(within(table).getAllByRole('columnheader')).toHaveLength(7);
    expect(within(table).getByRole('rowheader', {name: /Проект для проверки состояний/})).not.toBeNull();

    const openButton = within(table).getByRole('button', {
      name: 'Открыть проект «Проект для проверки состояний»',
    });
    await user.tab();
    expect(document.activeElement).toBe(openButton);
    await user.keyboard('{Enter}');

    expect(onOpen).toHaveBeenCalledWith(project);
  });
});
