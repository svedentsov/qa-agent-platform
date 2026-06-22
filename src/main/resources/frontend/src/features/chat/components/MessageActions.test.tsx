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

const renderActions = (
    message: Message = userMessage,
    options: Partial<React.ComponentProps<typeof MessageActions>> = {},
) => {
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
                onSendFeedback={vi.fn()}
                {...options}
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

    it('keeps copy, edit, and delete as the first actions for user messages', () => {
        renderActions(userMessage, {
            isLastInTurn: true,
        });

        const actionNames = screen.getAllByRole('button')
            .map(button => button.getAttribute('aria-label'));

        expect(actionNames.slice(0, 3)).toEqual([
            'Скопировать',
            'Редактировать',
            'Удалить',
        ]);
        expect(actionNames).toEqual([
            'Скопировать',
            'Редактировать',
            'Удалить',
            'Создать промпт из сообщения',
            'Повторить генерацию или запрос',
        ]);
    });

    it('does not render in-message stop controls while streaming', () => {
        renderActions({
            id: 'message-2',
            type: 'assistant',
            text: 'Generating response',
            createdAt: '2026-04-25T10:00:00.000Z',
            isStreaming: true,
        });

        expect(screen.queryByText('Генерация...')).toBeNull();
        expect(screen.queryByRole('button', { name: 'Остановить генерацию' })).toBeNull();
    });

    it('keeps copy, edit, and delete as the first actions for assistant messages', () => {
        renderActions({
            id: 'message-3',
            type: 'assistant',
            text: 'Agent answer',
            createdAt: '2026-04-25T10:00:00.000Z',
            requestId: 'request-1',
        }, {
            isLastInTurn: true,
        });

        const actionNames = screen.getAllByRole('button')
            .map(button => button.getAttribute('aria-label'));

        expect(actionNames.slice(0, 3)).toEqual([
            'Скопировать',
            'Редактировать',
            'Удалить',
        ]);
        expect(actionNames).toEqual([
            'Скопировать',
            'Редактировать',
            'Удалить',
            'Хороший ответ',
            'Плохой ответ',
            'Повторить генерацию или запрос',
        ]);
    });
});
