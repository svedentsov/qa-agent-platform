import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { cleanup, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { Message } from '../../../types';
import * as promptApi from '../../prompts/api/promptApi';
import { MessageActions } from './MessageActions';

vi.mock('../../prompts/api/promptApi', () => ({
    createPrompt: vi.fn(),
}));

vi.mock('react-hot-toast', () => ({
    default: {
        success: vi.fn(),
        error: vi.fn(),
    },
}));

const userMessage: Message = {
    id: 'message-1',
    type: 'user',
    text: 'Create a regression checklist',
    createdAt: '2026-04-25T10:00:00.000Z',
};

const renderActions = (message: Message = userMessage) => {
    const queryClient = new QueryClient();
    return render(
        <QueryClientProvider client={queryClient}>
            <MessageActions
                message={message}
                isLastInTurn={false}
                isFeedbackSending={false}
                onRegenerate={vi.fn()}
                onStartEdit={vi.fn()}
                onDelete={vi.fn()}
                onStop={vi.fn()}
                onSendFeedback={vi.fn()}
            />
        </QueryClientProvider>
    );
};

describe('MessageActions', () => {
    afterEach(() => {
        cleanup();
        vi.clearAllMocks();
    });

    it('creates a prompt from a user message', async () => {
        const user = userEvent.setup();
        vi.mocked(promptApi.createPrompt).mockResolvedValue({
            id: 'prompt-1',
            userId: 'user-1',
            name: 'Create a regression checklist',
            content: userMessage.text,
            usageCount: 0,
            createdAt: '2026-04-25T10:00:00.000Z',
            updatedAt: '2026-04-25T10:00:00.000Z',
        });

        renderActions();

        await user.click(screen.getByRole('button', { name: 'Создать промпт из сообщения' }));

        expect(promptApi.createPrompt).toHaveBeenCalledWith({
            name: 'Create a regression checklist',
            content: userMessage.text,
            description: 'Создано из сообщения чата',
        });
    });
});
