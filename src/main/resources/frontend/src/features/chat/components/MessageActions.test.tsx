import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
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

const rect = (top: number, left: number, width: number, height: number): DOMRect => ({
    x: left,
    y: top,
    top,
    left,
    width,
    height,
    right: left + width,
    bottom: top + height,
    toJSON: () => ({}),
} as DOMRect);

describe('MessageActions', () => {
    afterEach(() => {
        cleanup();
        document.getElementById('tooltip-root')?.remove();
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

    it('renders message action tooltips below their buttons', async () => {
        const tooltipRoot = document.createElement('div');
        tooltipRoot.id = 'tooltip-root';
        document.body.appendChild(tooltipRoot);
        const getBoundingClientRect = vi.spyOn(HTMLElement.prototype, 'getBoundingClientRect')
            .mockImplementation(function (this: HTMLElement) {
                if (this.getAttribute('role') === 'tooltip') {
                    return rect(0, 0, 96, 24);
                }
                if (this.querySelector('button[aria-label="Скопировать"]')) {
                    return rect(100, 50, 32, 24);
                }
                return rect(0, 0, 0, 0);
            });

        renderActions(userMessage, {
            isLastInTurn: true,
        });

        const tooltipPositions = Array.from(tooltipRoot.querySelectorAll('[role="tooltip"]'))
            .map(tooltip => tooltip.getAttribute('data-position'));

        expect(tooltipPositions).toHaveLength(5);
        expect(tooltipPositions).toEqual(['bottom', 'bottom', 'bottom', 'bottom', 'bottom']);

        const copyButton = screen.getByRole('button', { name: 'Скопировать' });
        fireEvent.mouseEnter(copyButton.parentElement!);
        const copyTooltip = Array.from(tooltipRoot.querySelectorAll('[role="tooltip"]'))
            .find(tooltip => tooltip.textContent === 'Скопировать') as HTMLElement;

        await waitFor(() => {
            expect(copyTooltip.className).toContain('visible');
            expect(getComputedStyle(copyTooltip).top).toBe('132px');
            expect(getComputedStyle(copyTooltip).left).toBe('18px');
        });

        getBoundingClientRect.mockRestore();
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

    it('does not offer in-place editing for immutable assistant messages', () => {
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
            'Удалить',
            'Хороший ответ',
        ]);
        expect(actionNames).not.toContain('Редактировать');
        expect(actionNames).toEqual([
            'Скопировать',
            'Удалить',
            'Хороший ответ',
            'Плохой ответ',
            'Повторить генерацию или запрос',
        ]);
    });
});
