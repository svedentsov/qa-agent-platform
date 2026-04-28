import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { cleanup, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { Message } from '../../../types';
import { ChatMessage } from './ChatMessage';

const navigate = vi.fn();

vi.mock('../../../hooks/useRouter', () => ({
    useRouter: () => ({
        pathname: '/chat',
        search: '',
        sessionId: 'session-1',
        navigate,
    }),
}));

const userMessage: Message = {
    id: 'message-1',
    type: 'user',
    text: '222',
    createdAt: '2026-04-25T10:00:00.000Z',
    promptUsages: [
        {
            promptId: 'prompt-1',
            promptName: '11111',
            renderedContentHash: 'abc123',
            insertMode: 'send',
        },
    ],
};

const actions = {
    onStartEdit: vi.fn(),
    onCancelEdit: vi.fn(),
    onRegenerate: vi.fn(),
    onUpdateContent: vi.fn(),
    onDelete: vi.fn(),
    onStop: vi.fn(),
    onSelectBranch: vi.fn(),
    onSendFeedback: vi.fn(),
};

describe('ChatMessage', () => {
    afterEach(() => {
        cleanup();
        vi.clearAllMocks();
    });

    it('does not render prompt usage details on sent user messages', () => {
        const queryClient = new QueryClient();

        render(
            <QueryClientProvider client={queryClient}>
                <ChatMessage
                    sessionId="session-1"
                    message={userMessage}
                    isLastInTurn={false}
                    isEditing={false}
                    highlightTerm=""
                    actions={actions}
                    isFeedbackSending={false}
                />
            </QueryClientProvider>
        );

        expect(screen.getByText('222')).toBeTruthy();
        expect(screen.queryByText('11111')).toBeNull();
        expect(screen.queryByRole('link', { name: 'Открыть промпт 11111' })).toBeNull();
        expect(navigate).not.toHaveBeenCalled();
    });
});
