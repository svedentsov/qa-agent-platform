import React from 'react';
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { IssueStatus } from '../types';
import { AssigneeChangeModal } from './AssigneeChangeModal';
import { StatusChangeModal } from './StatusChangeModal';

vi.mock('react-hot-toast', () => ({
  default: {
    success: vi.fn(),
    error: vi.fn(),
  },
}));

describe('bulk issue action modals', () => {
  afterEach(() => cleanup());

  it('reports status success only after the real submit promise resolves', async () => {
    let resolveSubmit: (() => void) | undefined;
    const onSubmit = vi.fn(() => new Promise<void>(resolve => {
      resolveSubmit = resolve;
    }));
    const onClose = vi.fn();

    render(
      <StatusChangeModal
        isOpen
        onClose={onClose}
        issueCount={2}
        currentStatus={IssueStatus.OPEN}
        onSubmit={onSubmit}
      />,
    );

    fireEvent.click(screen.getByRole('button', { name: 'На проверке' }));
    fireEvent.click(screen.getByRole('button', { name: 'Изменить статус' }));

    expect(onSubmit).toHaveBeenCalledWith(IssueStatus.IN_REVIEW);
    expect(onClose).not.toHaveBeenCalled();
    resolveSubmit?.();
    await waitFor(() => expect(onClose).toHaveBeenCalledTimes(1));
  });

  it('validates and submits the assignee UUID for the selected issues', async () => {
    const onSubmit = vi.fn().mockResolvedValue(undefined);
    const onClose = vi.fn();
    const assigneeId = '4f22aeaa-7535-4aaa-b4b7-2484659122c4';

    render(
      <AssigneeChangeModal
        isOpen
        onClose={onClose}
        issueCount={2}
        currentAssigneeId={null}
        onSubmit={onSubmit}
      />,
    );

    fireEvent.change(screen.getByLabelText('UUID исполнителя'), {
      target: { value: assigneeId },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Применить' }));

    await waitFor(() => expect(onSubmit).toHaveBeenCalledWith(assigneeId));
    expect(onClose).toHaveBeenCalledTimes(1);
  });
});
