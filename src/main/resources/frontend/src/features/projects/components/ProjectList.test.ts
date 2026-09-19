import {fireEvent, render, within} from '@testing-library/react';
import {createElement} from 'react';
import {describe, expect, it, vi} from 'vitest';
import {ProjectList} from './ProjectList';
import type {Project, ProjectListResponse} from '../projectTypes';

const project: Project = {
  id: 'project-a',
  name: 'Проверяемый проект',
  description: 'Описание',
  confluenceUrl: null,
  jiraProjectKey: null,
  status: 'ACTIVE',
  createdBy: 'owner',
  createdAt: '2026-09-19T10:00:00Z',
  updatedAt: '2026-09-19T10:00:00Z',
  totalTestCases: 1,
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
  canCreate: true,
};

describe('project table row navigation', () => {
  it('uses a native button instead of making the table row focusable', () => {
    const onOpen = vi.fn();
    const {container} = render(createElement(ProjectList, {
      data,
      hasFilters: false,
      isLoading: false,
      isFetching: false,
      isError: false,
      onRetry: vi.fn(),
      onResetFilters: vi.fn(),
      onOpen,
      onEdit: vi.fn(),
      onArchive: vi.fn(),
      onRestore: vi.fn(),
      onDelete: vi.fn(),
    }));

    const row = container.querySelector('tr[data-project-row="true"]');
    expect(row).not.toBeNull();
    expect(row?.getAttribute('tabindex')).toBeNull();
    const open = within(row as HTMLTableRowElement).getByRole('button', {
      name: 'Открыть проект «Проверяемый проект»',
    });

    fireEvent.click(open);

    expect(onOpen).toHaveBeenCalledWith(project);
  });

  it('distinguishes an empty catalog from an empty filtered result', () => {
    const emptyData = {...data, items: [], totalItems: 0};
    const {rerender, getByRole, queryByRole} = render(createElement(ProjectList, {
      data: emptyData,
      hasFilters: false,
      isLoading: false,
      isFetching: false,
      isError: false,
      onRetry: vi.fn(),
      onResetFilters: vi.fn(),
      onOpen: vi.fn(),
      onEdit: vi.fn(),
      onArchive: vi.fn(),
      onRestore: vi.fn(),
      onDelete: vi.fn(),
    }));

    expect(getByRole('heading', {name: 'Проектов пока нет'})).toBeTruthy();
    expect(queryByRole('button', {name: 'Сбросить фильтры'})).toBeNull();

    rerender(createElement(ProjectList, {
      data: emptyData,
      hasFilters: true,
      isLoading: false,
      isFetching: false,
      isError: false,
      onRetry: vi.fn(),
      onResetFilters: vi.fn(),
      onOpen: vi.fn(),
      onEdit: vi.fn(),
      onArchive: vi.fn(),
      onRestore: vi.fn(),
      onDelete: vi.fn(),
    }));

    expect(getByRole('heading', {name: 'Проекты не найдены'})).toBeTruthy();
    expect(queryByRole('button', {name: 'Сбросить фильтры'})).toBeTruthy();
  });

  it('announces a loading error and exposes a retry action', () => {
    const onRetry = vi.fn();
    const {getByRole} = render(createElement(ProjectList, {
      data: undefined,
      hasFilters: false,
      isLoading: false,
      isFetching: false,
      isError: true,
      onRetry,
      onResetFilters: vi.fn(),
      onOpen: vi.fn(),
      onEdit: vi.fn(),
      onArchive: vi.fn(),
      onRestore: vi.fn(),
      onDelete: vi.fn(),
    }));

    expect(getByRole('heading', {name: 'Не удалось загрузить проекты'})).toBeTruthy();
    fireEvent.click(getByRole('button', {name: 'Повторить'}));

    expect(onRetry).toHaveBeenCalledTimes(1);
  });
});
