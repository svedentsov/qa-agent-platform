import {render, screen, within} from '@testing-library/react';
import {createElement} from 'react';
import {describe, expect, it, vi} from 'vitest';
import {toPatchProjectRequest, validateProjectForm} from './ProjectFormModal';
import {ProjectFormModal} from './ProjectFormModal';
import type {Project, ProjectFormData} from '../projectTypes';

const initialForm: ProjectFormData = {
  name: 'Проект',
  description: 'Описание',
  confluenceUrl: '',
  jiraProjectKey: 'QA',
};

const project: Project = {
  id: 'project-conflict',
  name: initialForm.name,
  description: initialForm.description,
  confluenceUrl: null,
  jiraProjectKey: initialForm.jiraProjectKey,
  status: 'ACTIVE',
  createdBy: 'owner',
  createdAt: '2026-09-19T10:00:00Z',
  updatedAt: '2026-09-19T12:00:00Z',
  totalTestCases: 1,
  capabilities: {view: true, edit: true, archive: false, restore: false, delete: false},
};

describe('project patch request', () => {
  it('always carries the opening snapshot timestamp and only changed metadata', () => {
    expect(toPatchProjectRequest(initialForm, {...initialForm, name: 'Проект 2'}, '2026-09-19T12:00:00Z'))
      .toEqual({
        expectedUpdatedAt: '2026-09-19T12:00:00Z',
        name: 'Проект 2',
      });
  });

  it('does not silently turn an unchanged form into a last-write-wins update', () => {
    expect(toPatchProjectRequest(initialForm, initialForm, '2026-09-19T12:00:00Z'))
      .toEqual({expectedUpdatedAt: '2026-09-19T12:00:00Z'});
  });

  it('keeps the description limit aligned with the server contract', () => {
    expect(validateProjectForm({
      name: 'Проект',
      description: 'x'.repeat(10_001),
      confluenceUrl: '',
      jiraProjectKey: '',
    }).description).toBe('Описание не должно превышать 10000 символов');
  });

  it('announces an edit conflict inside the accessible dialog', () => {
    render(createElement(ProjectFormModal, {
      isOpen: true,
      mode: 'edit',
      project,
      isSubmitting: false,
      error: {
        code: 'PROJECT_VERSION_CONFLICT',
        message: 'Проект изменился. Обновите карточку и повторите действие',
        fieldErrors: {},
      },
      onClose: vi.fn(),
      onSubmit: vi.fn(),
    }));

    const dialog = screen.getByRole('dialog', {name: 'Редактировать проект'});
    const alert = within(dialog).getByRole('alert');
    expect(alert.textContent).toContain('Проект изменился. Обновите карточку и повторите действие');
  });
});
