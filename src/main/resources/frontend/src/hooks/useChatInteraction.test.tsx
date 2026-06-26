import React, { PropsWithChildren } from 'react';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { act, renderHook, waitFor } from '@testing-library/react';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { Message, ChatSession } from '../types';
import { useChatInteraction } from './useChatInteraction';

const mocks = vi.hoisted(() => ({
    startStream: vi.fn(),
    stopStream: vi.fn(),
    uploadFilesAsync: vi.fn(),
    toggleSelection: vi.fn(),
    getSelectedIds: vi.fn(),
    uuidCounter: 0,
}));

vi.mock('uuid', () => ({
    v4: () => {
        mocks.uuidCounter += 1;
        return `generated-id-${mocks.uuidCounter}`;
    },
}));

vi.mock('./useStreamManager', () => ({
    useStreamManager: () => ({
        startStream: mocks.startStream,
        stopStream: mocks.stopStream,
    }),
}));

vi.mock('../features/knowledge/hooks/useFileUpload', () => ({
    useFileUpload: () => ({
        uploadFilesAsync: mocks.uploadFilesAsync,
        isUploading: false,
    }),
}));

vi.mock('../state/useFileSelectionStore', () => ({
    useFileSelectionStore: () => ({
        toggleSelection: mocks.toggleSelection,
        getSelectedIds: mocks.getSelectedIds,
    }),
}));

vi.mock('react-hot-toast', () => ({
    default: {
        error: vi.fn(),
        promise: vi.fn(),
    },
}));

const userMessage: Message = {
    id: 'user-1',
    type: 'user',
    text: 'Напиши длинный текст',
    createdAt: '2026-04-25T10:00:00.000Z',
};

const oldAssistantMessage: Message = {
    id: 'assistant-old',
    type: 'assistant',
    text: 'Старый ответ',
    parentId: userMessage.id,
    createdAt: '2026-04-25T10:00:01.000Z',
};

const renderInteraction = (queryClient: QueryClient, messages: Message[]) => {
    const wrapper = ({ children }: PropsWithChildren) => (
        <QueryClientProvider client={queryClient}>{children}</QueryClientProvider>
    );

    return renderHook(() => useChatInteraction('session-1', messages), { wrapper });
};

describe('useChatInteraction', () => {
    beforeEach(() => {
        mocks.uuidCounter = 0;
        vi.clearAllMocks();
        mocks.getSelectedIds.mockReturnValue(new Set());
    });

    it('activates the new streaming branch when regenerating an assistant answer', () => {
        const queryClient = new QueryClient();
        const messages = [userMessage, oldAssistantMessage];
        const sessions: ChatSession[] = [{
            sessionId: 'session-1',
            chatName: 'Новый чат',
            activeBranches: {
                [userMessage.id]: oldAssistantMessage.id,
            },
        }];

        queryClient.setQueryData(['messages', 'session-1'], messages);
        queryClient.setQueryData(['chatSessions'], sessions);

        const { result } = renderInteraction(queryClient, messages);

        act(() => {
            result.current.handleRegenerate(oldAssistantMessage);
        });

        const updatedMessages = queryClient.getQueryData<Message[]>(['messages', 'session-1']) ?? [];
        const regeneratedMessage = updatedMessages.find(message => message.id === 'generated-id-1');
        const updatedSessions = queryClient.getQueryData<ChatSession[]>(['chatSessions']) ?? [];

        expect(regeneratedMessage).toMatchObject({
            id: 'generated-id-1',
            type: 'assistant',
            text: '',
            parentId: userMessage.id,
            isStreaming: true,
        });
        expect(updatedSessions[0].activeBranches?.[userMessage.id]).toBe('generated-id-1');
        expect(mocks.startStream).toHaveBeenCalledWith(
            'session-1',
            userMessage.text,
            'generated-id-1',
            [userMessage],
            undefined,
            undefined,
            userMessage.id,
            undefined,
            undefined,
            undefined,
            undefined,
        );
    });

    it('keeps agent mode when regenerating an agent answer', () => {
        const queryClient = new QueryClient();
        const agentUserMessage: Message = {
            ...userMessage,
            interactionMode: 'AGENT',
        };
        const agentAssistantMessage: Message = {
            ...oldAssistantMessage,
            parentId: agentUserMessage.id,
        };
        const messages = [agentUserMessage, agentAssistantMessage];
        const sessions: ChatSession[] = [{
            sessionId: 'session-1',
            chatName: 'РќРѕРІС‹Р№ С‡Р°С‚',
            activeBranches: {
                [agentUserMessage.id]: agentAssistantMessage.id,
            },
        }];

        queryClient.setQueryData(['messages', 'session-1'], messages);
        queryClient.setQueryData(['chatSessions'], sessions);

        const { result } = renderInteraction(queryClient, messages);

        act(() => {
            result.current.handleRegenerate(agentAssistantMessage);
        });

        expect(mocks.startStream).toHaveBeenCalledWith(
            'session-1',
            agentUserMessage.text,
            'generated-id-1',
            [agentUserMessage],
            undefined,
            undefined,
            agentUserMessage.id,
            undefined,
            undefined,
            'AGENT',
            undefined,
        );
    });

    it('inherits the last agent source context for a follow-up without new selected sources', () => {
        const queryClient = new QueryClient();
        const agentUserMessage: Message = {
            ...userMessage,
            id: 'agent-user-source',
            interactionMode: 'AGENT',
            fileIds: ['file-1'],
            knowledgePageIds: ['page-1'],
        };
        const agentAssistantMessage: Message = {
            ...oldAssistantMessage,
            id: 'agent-assistant-source',
            parentId: agentUserMessage.id,
        };
        const messages = [agentUserMessage, agentAssistantMessage];

        queryClient.setQueryData(['messages', 'session-1'], messages);

        const { result } = renderInteraction(queryClient, messages);

        act(() => {
            result.current.handleSendMessage('Who owns the same policy?', undefined, undefined, undefined, undefined, 'AGENT');
        });

        const updatedMessages = queryClient.getQueryData<Message[]>(['messages', 'session-1']) ?? [];
        expect(updatedMessages.find(message => message.id === 'generated-id-1')).toMatchObject({
            fileIds: ['file-1'],
            knowledgePageIds: ['page-1'],
            interactionMode: 'AGENT',
        });
        expect(mocks.startStream).toHaveBeenCalledWith(
            'session-1',
            'Who owns the same policy?',
            'generated-id-2',
            [
                agentUserMessage,
                agentAssistantMessage,
                expect.objectContaining({
                    id: 'generated-id-1',
                    fileIds: ['file-1'],
                    knowledgePageIds: ['page-1'],
                }),
            ],
            ['file-1'],
            ['page-1'],
            undefined,
            undefined,
            undefined,
            'AGENT',
            undefined,
        );
    });

    it('uses newly selected sources instead of inherited agent context', () => {
        const queryClient = new QueryClient();
        const agentUserMessage: Message = {
            ...userMessage,
            id: 'agent-user-source',
            interactionMode: 'AGENT',
            fileIds: ['file-1'],
            knowledgePageIds: ['page-1'],
        };
        const agentAssistantMessage: Message = {
            ...oldAssistantMessage,
            id: 'agent-assistant-source',
            parentId: agentUserMessage.id,
        };
        const messages = [agentUserMessage, agentAssistantMessage];

        queryClient.setQueryData(['messages', 'session-1'], messages);

        const { result } = renderInteraction(queryClient, messages);

        act(() => {
            result.current.handleSendMessage('Use the new file.', ['file-2'], [], undefined, undefined, 'AGENT');
        });

        expect(mocks.startStream).toHaveBeenCalledWith(
            'session-1',
            'Use the new file.',
            'generated-id-2',
            expect.any(Array),
            ['file-2'],
            [],
            undefined,
            undefined,
            undefined,
            'AGENT',
            undefined,
        );
    });

    it('inherits agent source context from persisted attachments after history refetch', () => {
        const queryClient = new QueryClient();
        const persistedAgentUserMessage: Message = {
            ...userMessage,
            id: 'agent-user-persisted-source',
            attachments: [{ id: 'file-from-attachment', name: 'source.txt', type: 'FILE' }],
        };
        const agentAssistantMessage: Message = {
            ...oldAssistantMessage,
            id: 'agent-assistant-source',
            parentId: persistedAgentUserMessage.id,
        };
        const messages = [persistedAgentUserMessage, agentAssistantMessage];

        queryClient.setQueryData(['messages', 'session-1'], messages);

        const { result } = renderInteraction(queryClient, messages);

        act(() => {
            result.current.handleSendMessage('Ask the same source again.', undefined, undefined, undefined, undefined, 'AGENT');
        });

        expect(mocks.startStream).toHaveBeenCalledWith(
            'session-1',
            'Ask the same source again.',
            'generated-id-2',
            expect.any(Array),
            ['file-from-attachment'],
            undefined,
            undefined,
            undefined,
            undefined,
            'AGENT',
            undefined,
        );
    });

    it('does not inherit agent source context when UI passes explicit empty selections', () => {
        const queryClient = new QueryClient();
        const persistedAgentUserMessage: Message = {
            ...userMessage,
            id: 'agent-user-persisted-source',
            attachments: [{ id: 'file-from-attachment', name: 'source.txt', type: 'FILE' }],
        };
        const agentAssistantMessage: Message = {
            ...oldAssistantMessage,
            id: 'agent-assistant-source',
            parentId: persistedAgentUserMessage.id,
        };
        const messages = [persistedAgentUserMessage, agentAssistantMessage];

        queryClient.setQueryData(['messages', 'session-1'], messages);

        const { result } = renderInteraction(queryClient, messages);

        act(() => {
            result.current.handleSendMessage('Ask without source.', [], [], undefined, undefined, 'AGENT');
        });

        expect(mocks.startStream).toHaveBeenCalledWith(
            'session-1',
            'Ask without source.',
            'generated-id-2',
            expect.any(Array),
            [],
            [],
            undefined,
            undefined,
            undefined,
            'AGENT',
            undefined,
        );
    });

    it('attaches a newly uploaded file when it is not selected yet', async () => {
        const queryClient = new QueryClient();
        mocks.uploadFilesAsync.mockResolvedValue({
            successful: [{ id: 'file-new' }],
        });
        mocks.getSelectedIds.mockReturnValue(new Set());

        const { result } = renderInteraction(queryClient, []);

        act(() => {
            result.current.handleUploadAndAttach(new File(['content'], 'source.txt', { type: 'text/plain' }));
        });

        await waitFor(() => {
            expect(mocks.toggleSelection).toHaveBeenCalledWith('session-1', 'file-new');
        });
    });

    it('keeps an already selected uploaded file attached', async () => {
        const queryClient = new QueryClient();
        mocks.uploadFilesAsync.mockResolvedValue({
            successful: [{ id: 'file-selected' }],
        });
        mocks.getSelectedIds.mockReturnValue(new Set(['file-selected']));

        const { result } = renderInteraction(queryClient, []);

        act(() => {
            result.current.handleUploadAndAttach(new File(['content'], 'source.txt', { type: 'text/plain' }));
        });

        await waitFor(() => {
            expect(mocks.uploadFilesAsync).toHaveBeenCalled();
        });
        expect(mocks.toggleSelection).not.toHaveBeenCalled();
    });
});
