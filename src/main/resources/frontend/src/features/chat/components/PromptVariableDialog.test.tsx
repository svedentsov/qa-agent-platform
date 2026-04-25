import { cleanup, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { PromptVariableDialog } from './PromptVariableDialog';
import { UserPrompt } from '../../prompts/types';

const prompt: UserPrompt = {
    id: 'prompt-1',
    userId: 'user-1',
    name: 'Bug report helper',
    description: 'Formats a bug report',
    content: 'Create a bug report for {{feature}} with severity {{severity}}.',
    variables: [
        { name: 'feature', type: 'STRING', required: true },
        { name: 'severity', type: 'STRING', required: true, defaultValue: 'High' },
    ],
    usageCount: 0,
    createdAt: '2026-04-24T10:00:00.000Z',
    updatedAt: '2026-04-24T10:00:00.000Z',
};

describe('PromptVariableDialog', () => {
    afterEach(cleanup);

    it('renders preview with default and entered variable values', async () => {
        const user = userEvent.setup();
        const onApply = vi.fn().mockResolvedValue(undefined);

        render(
            <PromptVariableDialog
                prompt={prompt}
                variables={prompt.variables ?? []}
                onClose={vi.fn()}
                onApply={onApply}
            />
        );

        expect(screen.getByText('Bug report helper')).toBeTruthy();
        expect(screen.getByText(/severity High/)).toBeTruthy();

        await user.type(screen.getByPlaceholderText('Введите значение'), 'Login');

        expect(screen.getByText(/for Login with severity High/)).toBeTruthy();
    });

    it('blocks apply until required variables are filled', async () => {
        const user = userEvent.setup();
        const onApply = vi.fn().mockResolvedValue(undefined);

        render(
            <PromptVariableDialog
                prompt={prompt}
                variables={prompt.variables ?? []}
                onClose={vi.fn()}
                onApply={onApply}
            />
        );

        const applyButton = screen.getByRole('button', { name: /Вставить/ }) as HTMLButtonElement;
        expect(applyButton.disabled).toBe(true);

        await user.type(screen.getByPlaceholderText('Введите значение'), 'Login');
        expect(applyButton.disabled).toBe(false);

        await user.click(applyButton);
        expect(onApply).toHaveBeenCalledWith({ feature: 'Login', severity: 'High' });
    });
});
