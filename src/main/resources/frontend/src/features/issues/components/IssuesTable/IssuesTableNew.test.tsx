import { fireEvent, render, screen } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import {
  AssigneeType,
  IssuePriority,
  IssueResolution,
  IssueSeverity,
  IssueStatus,
  IssueType,
  type IssueResponse,
} from '../../types';
import { ISSUE_DEFAULT_COLUMNS, IssuesTableNew } from './IssuesTableNew';

const issue: IssueResponse = {
  id: 'issue-1',
  key: 'ISS-1',
  projectId: 'project-1',
  title: 'Проверить интерфейс',
  summary: 'Проверить интерфейс',
  description: '',
  type: IssueType.ISSUE,
  priority: IssuePriority.MEDIUM,
  severity: IssueSeverity.MINOR,
  status: IssueStatus.OPEN,
  resolution: IssueResolution.FIXED,
  assigneeType: AssigneeType.UNASSIGNED,
  assigneeId: null,
  reporterId: null,
  dueDate: null,
  estimatedHours: null,
  actualHours: null,
  workflowStateId: null,
  createdBy: 'qa-platform-owner',
  createdAt: '2026-07-25T10:00:00Z',
  updatedBy: 'qa-platform-owner',
  updatedAt: '2026-07-25T11:00:00Z',
  resolvedAt: null,
  commentCount: 0,
};

describe('IssuesTableNew actions', () => {
  it('uses the row context menu without rendering an actions column', () => {
    const getAdditionalContextMenuItems = vi.fn((_currentIssue, actionIssues: IssueResponse[]) => [
      {
        key: 'change-status',
        label: 'Изменить статус',
        onClick: vi.fn(),
      },
    ]);

    render(
      <IssuesTableNew
        issues={[issue]}
        onEdit={vi.fn()}
        onClone={vi.fn()}
        onDelete={vi.fn()}
        getAdditionalContextMenuItems={getAdditionalContextMenuItems}
        allColumns={ISSUE_DEFAULT_COLUMNS}
        areColumnSettingsLoaded
      />,
    );

    expect(ISSUE_DEFAULT_COLUMNS.some(column => column.key === 'actions')).toBe(false);
    expect(screen.queryByRole('button', { name: 'Действия' })).toBeNull();

    fireEvent.contextMenu(screen.getByRole('link', { name: 'ISS-1' }), {
      clientX: 120,
      clientY: 120,
    });

    expect(screen.getByRole('menuitem', { name: 'Редактировать' })).toBeTruthy();
    expect(screen.getByRole('menuitem', { name: 'Клонировать' })).toBeTruthy();
    expect(screen.getByRole('menuitem', { name: 'Удалить' })).toBeTruthy();
    expect(screen.getByRole('menuitem', { name: 'Изменить статус' })).toBeTruthy();
    expect(getAdditionalContextMenuItems).toHaveBeenCalledWith(issue, [issue]);
  });
});
