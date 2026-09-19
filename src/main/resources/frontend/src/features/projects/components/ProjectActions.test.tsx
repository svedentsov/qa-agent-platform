import {fireEvent, render, screen} from '@testing-library/react';
import {describe, expect, it, vi} from 'vitest';
import {ProjectActions} from './ProjectActions';
import type {Project} from '../projectTypes';

const project: Project = {
  id: 'project-actions',
  name: 'Проект для прав',
  description: null,
  confluenceUrl: null,
  jiraProjectKey: null,
  status: 'ACTIVE',
  createdBy: 'owner',
  createdAt: '2026-09-19T10:00:00Z',
  updatedAt: '2026-09-19T10:00:00Z',
  totalTestCases: 0,
  capabilities: {view: true, edit: true, archive: false, restore: false, delete: false},
};

describe('project action accessibility contract', () => {
  it('shows only allowed status actions and explains a forbidden delete', () => {
    const onEdit = vi.fn();
    const onArchive = vi.fn();
    const onDelete = vi.fn();

    render(
      <ProjectActions
        project={project}
        onEdit={onEdit}
        onArchive={onArchive}
        onDelete={onDelete}
      />,
    );

    const edit = screen.getByRole('button', {name: 'Редактировать проект «Проект для прав»'});
    expect(edit).toBeTruthy();
    expect(screen.queryByRole('button', {name: 'Архивировать проект «Проект для прав»'})).toBeNull();

    const deleteButton = screen.getByRole('button', {name: 'Удалить проект «Проект для прав»'}) as HTMLButtonElement;
    expect(deleteButton.disabled).toBe(true);
    expect(deleteButton.getAttribute('title')).toBe('Удаление недоступно: проект используется');

    fireEvent.click(edit);
    expect(onEdit).toHaveBeenCalledTimes(1);
    expect(onArchive).not.toHaveBeenCalled();
    expect(onDelete).not.toHaveBeenCalled();
  });

  it('names the restore action for an archived project and exposes its busy state', () => {
    render(
      <ProjectActions
        project={{...project, status: 'ARCHIVED', capabilities: {...project.capabilities, edit: false, restore: true, delete: true}}}
        onRestore={vi.fn()}
        onDelete={vi.fn()}
        pending="restore"
      />,
    );

    const restore = screen.getByRole('button', {name: 'Восстановить проект «Проект для прав»'}) as HTMLButtonElement;
    expect(restore.disabled).toBe(true);
    expect(restore.getAttribute('aria-busy')).toBe('true');
    expect(screen.queryByRole('button', {name: 'Архивировать проект «Проект для прав»'})).toBeNull();
  });
});
