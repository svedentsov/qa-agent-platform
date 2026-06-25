import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { act, cleanup, fireEvent, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { Message } from '../../../types';
import { useChatPreferencesStore } from '../../../state/useChatPreferencesStore';
import { useStreamingStore } from '../../../state/streamingStore';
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
    onSelectBranch: vi.fn(),
    onSendFeedback: vi.fn(),
};

describe('ChatMessage', () => {
    afterEach(() => {
        cleanup();
        useChatPreferencesStore.setState({
            contentLayout: 'full',
            showGenerationMetrics: true,
        });
        useStreamingStore.setState({
            activeStreams: new Map(),
            abortControllers: new Map(),
        });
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

    it('renders streamed content as Markdown without showing the SSE badge', () => {
        const queryClient = new QueryClient();
        const assistantMessage: Message = {
            id: 'assistant-stream',
            type: 'assistant',
            text: '',
            createdAt: '2026-04-25T10:00:01.000Z',
            isStreaming: true,
        };

        act(() => {
            useStreamingStore.getState().startStream(assistantMessage.id, 'session-1');
            useStreamingStore.getState().updateStreamState(assistantMessage.id, {
                statusText: null,
                text: '**Partial** streamed answer',
            });
        });

        render(
            <QueryClientProvider client={queryClient}>
                <ChatMessage
                    sessionId="session-1"
                    message={assistantMessage}
                    isLastInTurn={true}
                    isEditing={false}
                    highlightTerm=""
                    actions={actions}
                    isFeedbackSending={false}
                />
            </QueryClientProvider>
        );

        expect(screen.queryByText('SSE')).toBeNull();
        expect(screen.queryByText('**Partial** streamed answer')).toBeNull();
        expect(screen.getByText('Partial').tagName).toBe('STRONG');
        expect(screen.getByText('streamed answer')).toBeTruthy();
    });

    it('hides generation metrics when chat preference is disabled', () => {
        const queryClient = new QueryClient();
        const assistantMessage: Message = {
            id: 'assistant-metrics',
            type: 'assistant',
            text: 'Готово',
            createdAt: '2026-04-25T10:00:02.000Z',
            generationStats: {
                model: 'llama3.2',
                totalTokens: 128,
                durationMs: 2000,
                tokensPerSecond: 64,
            },
        };

        useChatPreferencesStore.setState({ showGenerationMetrics: false });

        render(
            <QueryClientProvider client={queryClient}>
                <ChatMessage
                    sessionId="session-1"
                    message={assistantMessage}
                    isLastInTurn={true}
                    isEditing={false}
                    highlightTerm=""
                    actions={actions}
                    isFeedbackSending={false}
                />
            </QueryClientProvider>
        );

        expect(screen.getByText('Готово')).toBeTruthy();
        expect(screen.queryByLabelText('Метрики генерации')).toBeNull();
        expect(screen.queryByText('llama3.2')).toBeNull();
    });

    it('renders knowledge-aware agent workflow trace and source citation', () => {
        const queryClient = new QueryClient();
        const assistantMessage: Message = {
            id: 'assistant-agent-trace',
            type: 'assistant',
            text: 'Generated regression checklist from selected knowledge.',
            createdAt: '2026-04-25T10:00:03.000Z',
            sources: [
                {
                    sourceName: 'Checkout KB',
                    textSnippet: 'Use retry coverage for temporary PSP failures.',
                    chunkId: 'kb-checkout-1',
                    metadata: {
                        event: 'workflow_context_retrieved',
                        policy: 'UNTRUSTED_REFERENCE_ONLY',
                    },
                },
            ],
            workflowTrace: [
                {
                    event: 'workflow_completed',
                    message: 'Agent workflow trace',
                    details: {
                        status: 'COMPLETED',
                        plan: [
                            {
                                stepId: 'step-1',
                                agentName: 'test-case-generator',
                                dependencies: [],
                            },
                        ],
                        steps: [
                            {
                                agentName: 'test-case-generator',
                                status: 'SUCCESS',
                                summary: 'Generated regression checklist',
                            },
                        ],
                    },
                },
            ],
        };

        render(
            <QueryClientProvider client={queryClient}>
                <ChatMessage
                    sessionId="session-1"
                    message={assistantMessage}
                    isLastInTurn={true}
                    isEditing={false}
                    highlightTerm=""
                    actions={actions}
                    isFeedbackSending={false}
                />
            </QueryClientProvider>
        );

        expect(screen.getByText('Агентская трассировка')).toBeTruthy();
        expect(screen.getByText('Завершено')).toBeTruthy();
        expect(screen.getByText('1 шагов')).toBeTruthy();
        expect(screen.getByText('Источники:')).toBeTruthy();
        expect(screen.getByText('Checkout KB')).toBeTruthy();
        expect(screen.getByText('Use retry coverage for temporary PSP failures.')).toBeTruthy();
        expect(screen.getByText('Процесс выполнения агентского сценария')).toBeTruthy();
        expect(screen.getByText('SSE события')).toBeTruthy();
        expect(screen.getByText('Сценарий завершен')).toBeTruthy();
        expect(screen.getByText('Выполнено агентами')).toBeTruthy();

        fireEvent.click(screen.getByText('Агентская трассировка'));

        expect(screen.getAllByText('План').length).toBeGreaterThan(0);
        expect(screen.getAllByText('test-case-generator').length).toBeGreaterThan(0);
        expect(screen.getByText('Шаги')).toBeTruthy();
        expect(screen.getAllByText('Generated regression checklist').length).toBeGreaterThan(0);
    });
});
