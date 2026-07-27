import React from 'react';
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { IssueFormModal } from './IssueFormModal';

const storeMocks = vi.hoisted(() => ({
    createIssue: vi.fn(),
    updateIssue: vi.fn(),
    fetchIssueById: vi.fn(),
}));

vi.mock('../store/useIssuesStore', () => ({
    useIssuesStore: (selector: (state: Record<string, unknown>) => unknown) => selector({
        currentIssue: null,
        createIssue: storeMocks.createIssue,
        updateIssue: storeMocks.updateIssue,
        fetchIssueById: storeMocks.fetchIssueById,
    }),
}));

describe('IssueFormModal', () => {
    beforeEach(() => {
        storeMocks.createIssue.mockReset().mockResolvedValue({});
        storeMocks.updateIssue.mockReset().mockResolvedValue({});
        storeMocks.fetchIssueById.mockReset().mockResolvedValue(undefined);
    });

    afterEach(() => {
        cleanup();
    });

    it('persists a date selected through the native input event', async () => {
        const onClose = vi.fn();
        render(
            <IssueFormModal
                isOpen
                onClose={onClose}
                projectId="25f2ff16-4aa4-43e3-83fc-a9ed894becdc"
            />,
        );

        fireEvent.change(screen.getByPlaceholderText('Краткое описание задачи'), {
            target: { value: '[AE2E] Срок выполнения' },
        });
        fireEvent.input(screen.getByLabelText('Срок выполнения'), {
            target: { value: '2026-08-05' },
        });
        fireEvent.click(screen.getByRole('button', { name: 'Создать' }));

        await waitFor(() => expect(storeMocks.createIssue).toHaveBeenCalledWith(
            expect.objectContaining({
                projectId: '25f2ff16-4aa4-43e3-83fc-a9ed894becdc',
                title: '[AE2E] Срок выполнения',
                dueDate: '2026-08-05T00:00:00Z',
            }),
        ));
        expect(onClose).toHaveBeenCalledTimes(1);
    });
});
