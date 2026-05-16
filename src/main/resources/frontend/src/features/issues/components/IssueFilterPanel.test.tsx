import React from 'react';
import { cleanup, fireEvent, render } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { IssueFilterPanel } from './IssueFilterPanel';
import { IssueStatus, IssuePriority, IssueType, IssueSeverity } from '../types';

describe('IssueFilterPanel', () => {
    afterEach(() => {
        cleanup();
    });

    it('renders filter values with Russian labels while keeping enum values', () => {
        const { container } = render(<IssueFilterPanel filters={{}} onFiltersChange={vi.fn()} />);
        const selects = container.querySelectorAll('select');

        const openOption = Array.from(selects[0].options).find(option => option.textContent === 'Открыто');
        const criticalPriorityOption = Array.from(selects[1].options).find(option => option.textContent === 'Критический');
        const bugOption = Array.from(selects[2].options).find(option => option.textContent === 'Ошибка');
        const blockerOption = Array.from(selects[3].options).find(option => option.textContent === 'Блокирующий');

        expect(openOption?.value).toBe(IssueStatus.OPEN);
        expect(criticalPriorityOption?.value).toBe(IssuePriority.CRITICAL);
        expect(bugOption?.value).toBe(IssueType.BUG);
        expect(blockerOption?.value).toBe(IssueSeverity.BLOCKER);
    });

    it('emits API enum values when a localized option is selected', () => {
        const onFiltersChange = vi.fn();
        const { container } = render(
            <IssueFilterPanel filters={{}} onFiltersChange={onFiltersChange} />
        );

        const statusSelect = container.querySelectorAll('select')[0];
        fireEvent.change(statusSelect, { target: { value: IssueStatus.CLOSED } });

        expect(onFiltersChange).toHaveBeenCalledWith({ status: [IssueStatus.CLOSED] });
    });
});
