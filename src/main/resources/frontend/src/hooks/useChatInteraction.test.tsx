import React, { PropsWithChildren } from 'react';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { act, renderHook } from '@testing-library/react';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { Message, ChatSession } from '../types';
import { useChatInteraction } from './useChatInteraction';

const mocks = vi.hoisted(() => ({
    startStream: vi.fn(),
    stopStream: vi.fn(),
    uploadFilesAsync: vi.fn(),
    toggleSelection: vi.fn(),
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
});
