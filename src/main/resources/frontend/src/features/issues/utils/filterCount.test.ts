import { describe, expect, it } from 'vitest';
import { AssigneeType, IssuePriority, IssueSeverity, IssueStatus, IssueType } from '../types';
import { getActiveIssueFilterCount } from './filterCount';

describe('getActiveIssueFilterCount', () => {
  it('ignores default and service search parameters', () => {
    expect(getActiveIssueFilterCount({})).toBe(0);
    expect(getActiveIssueFilterCount({
      projectId: 'project-1',
      page: 3,
      size: 50,
      sort: 'updatedAt',
      sortDir: 'DESC'
    })).toBe(0);
  });

  it('counts configured filter controls', () => {
    expect(getActiveIssueFilterCount({
      status: [IssueStatus.OPEN],
      priority: [IssuePriority.HIGH],
      type: [IssueType.BUG],
      severity: [IssueSeverity.BLOCKER]
    })).toBe(4);
  });

  it('counts assignee filter as one control', () => {
    expect(getActiveIssueFilterCount({
      assigneeId: 'user-1',
      assigneeType: AssigneeType.UNASSIGNED
    })).toBe(1);
  });

  it('counts sorting only when it differs from the default', () => {
    expect(getActiveIssueFilterCount({ sort: 'priority' })).toBe(1);
    expect(getActiveIssueFilterCount({ sortDir: 'ASC' })).toBe(1);
  });
});
