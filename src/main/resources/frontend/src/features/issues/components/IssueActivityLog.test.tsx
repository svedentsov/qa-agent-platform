import React from 'react';
import { cleanup, render, screen } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { IssueActivityLog } from './IssueActivityLog';

const apiMocks = vi.hoisted(() => ({
    getIssueActivity: vi.fn(),
}));

vi.mock('../api/issuesApi', () => ({
    getIssueActivity: apiMocks.getIssueActivity,
}));

describe('IssueActivityLog', () => {
    beforeEach(() => {
        apiMocks.getIssueActivity.mockReset().mockResolvedValue([
            {
                id: '4d0f538e-70e9-45ea-93bc-acde4a58ec12',
                issueId: '8df3b9f6-5268-4e87-9593-e587cd452e33',
                version: 3,
                fieldName: 'status',
                oldValue: 'IN_PROGRESS',
                newValue: 'IN_REVIEW',
                changeType: 'STATUS_CHANGED',
                changedBy: '4f22aeaa-7535-4aaa-b4b7-2484659122c4',
                changedAt: new Date().toISOString(),
            },
        ]);
    });

    afterEach(() => {
        cleanup();
    });

    it('renders persisted actor and localized field transition', async () => {
        render(<IssueActivityLog issueId="8df3b9f6-5268-4e87-9593-e587cd452e33" />);

        expect(await screen.findByText('История изменений (1)')).toBeTruthy();
        expect(screen.getByText('4f22aeaa-7535-4aaa-b4b7-2484659122c4')).toBeTruthy();
        expect(screen.getByText('Статус: В работе → На проверке')).toBeTruthy();
        expect(screen.getByText('только что')).toBeTruthy();
        expect(apiMocks.getIssueActivity).toHaveBeenCalledWith('8df3b9f6-5268-4e87-9593-e587cd452e33');
    });
});
