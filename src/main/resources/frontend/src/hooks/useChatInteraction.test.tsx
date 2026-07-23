import React, { PropsWithChildren } from 'react';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { act, renderHook, waitFor } from '@testing-library/react';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { Message, ChatSession } from '../types';
import { useChatInteraction } from './useChatInteraction';
import { useStreamingStore } from '../state/streamingStore';

const mocks = vi.hoisted(() => ({
    startStream: vi.fn(),
    stopStream: vi.fn(),
    requestStreamStatus: vi.fn(),
    requestStreamSteer: vi.fn(),
    requestStreamControl: vi.fn(),
    resumePersistedStream: vi.fn(),
    uploadFilesAsync: vi.fn(),
    dismissUpload: vi.fn(),
    uploads: [] as Array<{ id: string; file: File; status: string; progress: number; error?: string }>,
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
        requestStreamStatus: mocks.requestStreamStatus,
        requestStreamSteer: mocks.requestStreamSteer,
        requestStreamControl: mocks.requestStreamControl,
        resumePersistedStream: mocks.resumePersistedStream,
    }),
}));

vi.mock('../features/knowledge/hooks/useFileUpload', () => ({
    useFileUpload: () => ({
        uploads: mocks.uploads,
        uploadFilesAsync: mocks.uploadFilesAsync,
        dismissUpload: mocks.dismissUpload,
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
        mocks.uploads = [];
        vi.clearAllMocks();
        mocks.getSelectedIds.mockReturnValue(new Set());
        useStreamingStore.setState({
            activeStreams: new Map(),
            abortControllers: new Map(),
            streamDescriptors: new Map(),
        });
        window.sessionStorage.clear();
    });

    it('rehydrates a non-terminal descriptor after remount without creating a new client turn', async () => {
        const queryClient = new QueryClient();
        queryClient.setQueryData(['messages', 'session-1'], []);
        useStreamingStore.setState({
            streamDescriptors: new Map([['assistant-reload', {
                version: 1 as const,
                assistantMessageId: 'assistant-reload',
                sessionId: 'session-1',
                command: {
                    query: 'continue after reload',
                    clientTurnId: 'client-turn-stable',
                    history: [],
                    interactionMode: 'AGENT' as const,
                },
                lastAppliedEventId: 'dddddddd-dddd-4ddd-8ddd-000000000001',
                lastAppliedSequence: 0,
                expectedCorrelationId: 'client-turn-stable',
                terminal: false,
                assistantDraft: {
                    id: 'assistant-reload',
                    type: 'assistant' as const,
                    text: 'already applied',
                    createdAt: '2026-07-11T10:00:00.000Z',
                    isStreaming: true,
                },
                updatedAt: '2026-07-11T10:00:01.000Z',
            }]]),
        });

        renderInteraction(queryClient, []);

        await waitFor(() => {
            expect(mocks.resumePersistedStream).toHaveBeenCalledOnce();
        });
        expect(mocks.resumePersistedStream).toHaveBeenCalledWith('assistant-reload');
        expect(useStreamingStore.getState().streamDescriptors.get('assistant-reload')?.command.clientTurnId)
            .toBe('client-turn-stable');
        expect(queryClient.getQueryData<Message[]>(['messages', 'session-1'])).toContainEqual(
            expect.objectContaining({
                id: 'assistant-reload',
                text: 'already applied',
                isStreaming: true,
            }),
        );
    });

    it('defaults new messages to agent mode when no interaction mode is passed', () => {
        const queryClient = new QueryClient();
        queryClient.setQueryData(['messages', 'session-1'], []);
        queryClient.setQueryData(['chatSessions'], []);
        const { result } = renderInteraction(queryClient, []);

        act(() => {
            result.current.handleSendMessage('Use the default agent mode');
        });

        const updatedMessages = queryClient.getQueryData<Message[]>(['messages', 'session-1']) ?? [];
        expect(updatedMessages).toHaveLength(2);
        expect(updatedMessages[0]).toMatchObject({
            type: 'user',
            text: 'Use the default agent mode',
            interactionMode: 'AGENT',
        });
        expect(updatedMessages[1]).toMatchObject({
            type: 'assistant',
            interactionMode: 'AGENT',
        });
        expect(mocks.startStream).toHaveBeenCalledWith(
            'session-1',
            'Use the default agent mode',
            'generated-id-2',
            'generated-id-1',
            [updatedMessages[0]],
            undefined,
            undefined,
            undefined,
            undefined,
            undefined,
            'AGENT',
            undefined,
        );
    });

    it('uses the optimistic user id as clientTurnId and allocates a new id for each send', () => {
        const queryClient = new QueryClient();
        queryClient.setQueryData(['messages', 'session-1'], []);
        queryClient.setQueryData(['chatSessions'], []);
        const { result } = renderInteraction(queryClient, []);

        act(() => {
            result.current.handleSendMessage('first turn');
            result.current.handleSendMessage('second turn');
        });

        expect(mocks.startStream).toHaveBeenCalledTimes(2);
        expect(mocks.startStream.mock.calls[0][3]).toBe('generated-id-1');
        expect(mocks.startStream.mock.calls[1][3]).toBe('generated-id-3');
        expect(mocks.startStream.mock.calls[0][3]).not.toBe(mocks.startStream.mock.calls[1][3]);
    });

    it('leaves branch authority unchanged in cache while regeneration is accepted by the server', () => {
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
        expect(updatedMessages.map(message => message.id)).toEqual([
            userMessage.id,
            'generated-id-1',
        ]);
        expect(updatedSessions[0].activeBranches?.[userMessage.id]).toBe(oldAssistantMessage.id);
        expect(mocks.startStream).toHaveBeenCalledWith(
            'session-1',
            userMessage.text,
            'generated-id-1',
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

    it('does not replay an internal fast-route label as an explicit model override', () => {
        const queryClient = new QueryClient();
        const fastAssistantMessage: Message = {
            ...oldAssistantMessage,
            generationStats: {
                model: 'fast-extractive',
                totalTokens: 0,
                durationMs: 4,
                tokensPerSecond: 0,
                tokenMetricsApplicable: false,
            },
        };
        const messages = [userMessage, fastAssistantMessage];
        queryClient.setQueryData(['messages', 'session-1'], messages);

        const { result } = renderInteraction(queryClient, messages);

        act(() => result.current.handleRegenerate(fastAssistantMessage));

        expect(mocks.startStream).toHaveBeenCalledWith(
            'session-1',
            userMessage.text,
            'generated-id-1',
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

    it('edits a user prompt as a new forked user turn and replaces an explicit source URL', () => {
        const queryClient = new QueryClient();
        const sourceA = '5804639c-4e2c-4d57-b03e-b73ed2950337';
        const sourceB = 'a731c1a0-7e5f-4a6b-9a2a-073000000002';
        const original: Message = {
            ...userMessage,
            text: `read http://localhost:8080/knowledge/${sourceA}`,
            attachments: [{ id: sourceA, name: 'source-a.txt', type: 'KNOWLEDGE' }],
            interactionMode: 'AGENT',
        };
        const messages = [original, { ...oldAssistantMessage, parentId: original.id }];
        queryClient.setQueryData(['messages', 'session-1'], messages);
        const { result } = renderInteraction(queryClient, messages);

        act(() => {
            result.current.handleEditMessage(
                original,
                `read http://localhost:8080/knowledge/${sourceB}`,
            );
        });

        const updated = queryClient.getQueryData<Message[]>(['messages', 'session-1']) ?? [];
        expect(updated).toHaveLength(2);
        expect(updated[0]).toMatchObject({
            id: 'generated-id-1',
            type: 'user',
            knowledgePageIds: [sourceB],
            interactionMode: 'AGENT',
        });
        expect(updated[1]).toMatchObject({
            id: 'generated-id-2',
            type: 'assistant',
            parentId: 'generated-id-1',
            isStreaming: true,
        });
        expect(mocks.startStream).toHaveBeenCalledWith(
            'session-1',
            `read http://localhost:8080/knowledge/${sourceB}`,
            'generated-id-2',
            'generated-id-1',
            [updated[0]],
            undefined,
            [sourceB],
            original.id,
            undefined,
            undefined,
            'AGENT',
            undefined,
        );
    });

    it('does not promote an external knowledge-like URL or inherit the old source while editing', () => {
        const queryClient = new QueryClient();
        const sourceA = '5804639c-4e2c-4d57-b03e-b73ed2950337';
        const externalSource = 'a731c1a0-7e5f-4a6b-9a2a-073000000002';
        const original: Message = {
            ...userMessage,
            text: `read http://localhost:8080/knowledge/${sourceA}`,
            attachments: [{ id: sourceA, name: 'source-a.txt', type: 'KNOWLEDGE' }],
            interactionMode: 'AGENT',
        };
        const messages = [original, { ...oldAssistantMessage, parentId: original.id }];
        queryClient.setQueryData(['messages', 'session-1'], messages);
        const { result } = renderInteraction(queryClient, messages);

        act(() => {
            result.current.handleEditMessage(
                original,
                `read https://attacker.invalid/knowledge/${externalSource}`,
            );
        });

        const updated = queryClient.getQueryData<Message[]>(['messages', 'session-1']) ?? [];
        expect(updated[0]).toMatchObject({
            id: 'generated-id-1',
            type: 'user',
            interactionMode: 'AGENT',
        });
        expect(updated[0].knowledgePageIds).toBeUndefined();
        expect(mocks.startStream).toHaveBeenCalledWith(
            'session-1',
            `read https://attacker.invalid/knowledge/${externalSource}`,
            'generated-id-2',
            'generated-id-1',
            [updated[0]],
            undefined,
            undefined,
            original.id,
            undefined,
            undefined,
            'AGENT',
            undefined,
        );
    });

    it('does not resume a disconnected descriptor after retry supersedes the same user turn', async () => {
        const queryClient = new QueryClient();
        const messages = [userMessage, oldAssistantMessage];
        queryClient.setQueryData(['messages', 'session-1'], messages);
        useStreamingStore.setState({
            streamDescriptors: new Map([['assistant-disconnected', {
                version: 1 as const,
                assistantMessageId: 'assistant-disconnected',
                sessionId: 'session-1',
                command: {
                    query: userMessage.text,
                    clientTurnId: userMessage.id,
                    history: [userMessage],
                    parentMessageId: userMessage.id,
                    interactionMode: 'AGENT' as const,
                },
                lastAppliedEventId: null,
                lastAppliedSequence: null,
                expectedCorrelationId: userMessage.id,
                terminal: false,
                updatedAt: '2026-07-18T22:41:45.000Z',
            }]]),
        });

        const { result } = renderInteraction(queryClient, messages);
        await waitFor(() => expect(mocks.resumePersistedStream.mock.calls.length).toBeGreaterThan(0));
        mocks.resumePersistedStream.mockClear();

        act(() => result.current.handleRegenerate(oldAssistantMessage));

        await waitFor(() => {
            expect(useStreamingStore.getState().streamDescriptors.has('assistant-disconnected'))
                .toBe(false);
        });
        expect(mocks.resumePersistedStream).not.toHaveBeenCalled();
        expect(mocks.startStream).toHaveBeenCalledOnce();
    });

    it('keeps the current session busy when an active stream is absent from refetched messages', () => {
        const queryClient = new QueryClient();
        useStreamingStore.setState({
            activeStreams: new Map([['assistant-retry', {
                taskId: 'task-retry',
                sessionId: 'session-1',
                statusText: null,
                thinkingSteps: [],
                startTime: Date.now(),
                text: '',
                workflowTrace: [],
            }]]),
        });

        const { result } = renderInteraction(queryClient, []);

        expect(result.current.isStreaming).toBe(true);
        act(() => result.current.handleStopGenerating());
        expect(mocks.stopStream).toHaveBeenCalledWith('assistant-retry');
    });

    it('ignores active streams owned by another chat session', () => {
        const queryClient = new QueryClient();
        useStreamingStore.setState({
            activeStreams: new Map([['assistant-other-session', {
                taskId: 'task-other',
                sessionId: 'session-2',
                statusText: null,
                thinkingSteps: [],
                startTime: Date.now(),
                text: '',
                workflowTrace: [],
            }]]),
        });

        const { result } = renderInteraction(queryClient, []);

        expect(result.current.isStreaming).toBe(false);
        act(() => result.current.handleStopGenerating());
        expect(mocks.stopStream).not.toHaveBeenCalled();
    });

    it('keeps agent mode when regenerating an agent answer', () => {
        const queryClient = new QueryClient();
        const agentUserMessage: Message = {
            ...userMessage,
            interactionMode: 'AGENT',
            fileIds: ['file-on-parent'],
            knowledgePageIds: ['page-on-parent'],
        };
        const agentAssistantMessage: Message = {
            ...oldAssistantMessage,
            parentId: agentUserMessage.id,
        };
        const messages = [agentUserMessage, agentAssistantMessage];
        const sessions: ChatSession[] = [{
            sessionId: 'session-1',
            chatName: 'Новый чат',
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
            'generated-id-1',
            [agentUserMessage],
            ['file-on-parent'],
            ['page-on-parent'],
            agentUserMessage.id,
            undefined,
            undefined,
            'AGENT',
            undefined,
        );
    });

    it('restores persisted attachment ids when regenerating the same accepted turn', () => {
        const queryClient = new QueryClient();
        const persistedUserMessage: Message = {
            ...userMessage,
            interactionMode: 'AGENT',
            attachments: [
                { id: 'persisted-file', name: 'source.txt', type: 'FILE' },
                { id: 'persisted-page', name: 'Requirement', type: 'KNOWLEDGE' },
            ],
        };
        const persistedAssistantMessage: Message = {
            ...oldAssistantMessage,
            parentId: persistedUserMessage.id,
        };
        const messages = [persistedUserMessage, persistedAssistantMessage];
        queryClient.setQueryData(['messages', 'session-1'], messages);

        const { result } = renderInteraction(queryClient, messages);
        act(() => result.current.handleRegenerate(persistedAssistantMessage));

        expect(mocks.startStream).toHaveBeenCalledWith(
            'session-1',
            persistedUserMessage.text,
            'generated-id-1',
            'generated-id-1',
            [persistedUserMessage],
            ['persisted-file'],
            ['persisted-page'],
            persistedUserMessage.id,
            undefined,
            undefined,
            'AGENT',
            undefined,
        );
    });

    it('requests runtime status for the active streaming assistant message', () => {
        const queryClient = new QueryClient();
        const streamingMessage: Message = {
            id: 'assistant-streaming',
            type: 'assistant',
            text: '',
            createdAt: '2026-04-25T10:00:02.000Z',
            isStreaming: true,
        };
        useStreamingStore.setState({
            activeStreams: new Map([
                ['assistant-streaming', {
                    taskId: 'task-status-1',
                    sessionId: 'session-1',
                    statusText: null,
                    thinkingSteps: [],
                    startTime: Date.now(),
                    text: '',
                    workflowTrace: [],
                }],
            ]),
            abortControllers: new Map(),
        });

        const { result } = renderInteraction(queryClient, [streamingMessage]);

        act(() => {
            result.current.handleRequestRuntimeStatus();
        });

        expect(mocks.requestStreamStatus).toHaveBeenCalledWith('assistant-streaming');
    });

    it('sends runtime steering to the active streaming assistant message', async () => {
        const queryClient = new QueryClient();
        const streamingMessage: Message = {
            id: 'assistant-streaming',
            type: 'assistant',
            text: '',
            createdAt: '2026-04-25T10:00:02.000Z',
            isStreaming: true,
        };
        mocks.requestStreamSteer.mockResolvedValue(true);
        useStreamingStore.setState({
            activeStreams: new Map([
                ['assistant-streaming', {
                    taskId: 'task-steer-1',
                    sessionId: 'session-1',
                    statusText: null,
                    thinkingSteps: [],
                    startTime: Date.now(),
                    text: '',
                    workflowTrace: [],
                }],
            ]),
            abortControllers: new Map(),
        });

        const { result } = renderInteraction(queryClient, [streamingMessage]);

        let accepted = false;
        await act(async () => {
            accepted = await result.current.handleSteerRuntime('prefer the short path');
        });

        expect(accepted).toBe(true);
        expect(mocks.requestStreamSteer).toHaveBeenCalledWith('assistant-streaming', 'prefer the short path');
    });

    it('sends runtime approval controls to the active streaming assistant message', async () => {
        const queryClient = new QueryClient();
        const streamingMessage: Message = {
            id: 'assistant-streaming',
            type: 'assistant',
            text: '',
            createdAt: '2026-04-25T10:00:02.000Z',
            isStreaming: true,
        };
        mocks.requestStreamControl.mockResolvedValue(true);
        useStreamingStore.setState({
            activeStreams: new Map([
                ['assistant-streaming', {
                    taskId: 'task-approve-1',
                    sessionId: 'session-1',
                    statusText: null,
                    thinkingSteps: [],
                    startTime: Date.now(),
                    text: '',
                    workflowTrace: [],
                }],
            ]),
            abortControllers: new Map(),
        });

        const { result } = renderInteraction(queryClient, [streamingMessage]);

        let accepted = false;
        await act(async () => {
            accepted = await result.current.handleApproveRuntime();
        });

        expect(accepted).toBe(true);
        expect(mocks.requestStreamControl).toHaveBeenCalledWith('assistant-streaming', 'APPROVE');

        await act(async () => {
            accepted = await result.current.handleCancelRuntime();
        });

        expect(accepted).toBe(true);
        expect(mocks.requestStreamControl).toHaveBeenCalledWith('assistant-streaming', 'CANCEL');
    });

    it('does not resend cached source ids for a follow-up without an explicit picker selection', () => {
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
            fileIds: undefined,
            knowledgePageIds: undefined,
            interactionMode: 'AGENT',
        });
        expect(mocks.startStream).toHaveBeenCalledWith(
            'session-1',
            'Who owns the same policy?',
            'generated-id-2',
            'generated-id-1',
            [
                agentUserMessage,
                agentAssistantMessage,
                expect.objectContaining({
                    id: 'generated-id-1',
                    fileIds: undefined,
                    knowledgePageIds: undefined,
                }),
            ],
            undefined,
            undefined,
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
            'generated-id-1',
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

    it('does not reconstruct source ids from persisted attachment display metadata', () => {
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
            'generated-id-1',
            expect.any(Array),
            undefined,
            undefined,
            undefined,
            undefined,
            undefined,
            'AGENT',
            undefined,
        );
    });

    it('does not inherit a stale agent source context when the follow-up names a different file', () => {
        const queryClient = new QueryClient();
        const persistedAgentUserMessage: Message = {
            ...userMessage,
            id: 'agent-user-source-text',
            interactionMode: 'AGENT',
            fileIds: ['source-text-file-id'],
            attachments: [{ id: 'source-text-file-id', name: 'source_text_1.txt', type: 'FILE' }],
        };
        const agentAssistantMessage: Message = {
            ...oldAssistantMessage,
            id: 'agent-assistant-source',
            parentId: persistedAgentUserMessage.id,
        };
        const messages = [persistedAgentUserMessage, agentAssistantMessage];
        const query = 'Выведи содержимое qa-agent-file-context-AGENT_FILE_CONTEXT_OK_1782908067788.txt';

        queryClient.setQueryData(['messages', 'session-1'], messages);

        const { result } = renderInteraction(queryClient, messages);

        act(() => {
            result.current.handleSendMessage(query, undefined, undefined, undefined, undefined, 'AGENT');
        });

        const updatedMessages = queryClient.getQueryData<Message[]>(['messages', 'session-1']) ?? [];
        expect(updatedMessages.find(message => message.id === 'generated-id-1')).toMatchObject({
            fileIds: undefined,
            knowledgePageIds: undefined,
            interactionMode: 'AGENT',
        });
        expect(mocks.startStream).toHaveBeenCalledWith(
            'session-1',
            query,
            'generated-id-2',
            'generated-id-1',
            [
                persistedAgentUserMessage,
                agentAssistantMessage,
                expect.objectContaining({
                    id: 'generated-id-1',
                    fileIds: undefined,
                    knowledgePageIds: undefined,
                }),
            ],
            undefined,
            undefined,
            undefined,
            undefined,
            undefined,
            'AGENT',
            undefined,
        );
    });

    it('still relies on server inheritance when a follow-up names the same attached file', () => {
        const queryClient = new QueryClient();
        const persistedAgentUserMessage: Message = {
            ...userMessage,
            id: 'agent-user-source-text',
            interactionMode: 'AGENT',
            fileIds: ['source-text-file-id'],
            attachments: [{ id: 'source-text-file-id', name: 'source_text_1.txt', type: 'FILE' }],
        };
        const agentAssistantMessage: Message = {
            ...oldAssistantMessage,
            id: 'agent-assistant-source',
            parentId: persistedAgentUserMessage.id,
        };
        const messages = [persistedAgentUserMessage, agentAssistantMessage];
        const query = 'Выведи содержимое source_text_1.txt';

        queryClient.setQueryData(['messages', 'session-1'], messages);

        const { result } = renderInteraction(queryClient, messages);

        act(() => {
            result.current.handleSendMessage(query, undefined, undefined, undefined, undefined, 'AGENT');
        });

        expect(mocks.startStream).toHaveBeenCalledWith(
            'session-1',
            query,
            'generated-id-2',
            'generated-id-1',
            expect.any(Array),
            undefined,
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
            'generated-id-1',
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

    it('exposes persistent upload failures and retries the original file', async () => {
        const queryClient = new QueryClient();
        const failedFile = new File(['binary'], 'unsupported.exe', { type: 'application/octet-stream' });
        mocks.uploads = [{
            id: 'failed-upload',
            file: failedFile,
            status: 'error',
            progress: 0,
            error: 'Тип файла не поддерживается',
        }];
        mocks.uploadFilesAsync.mockResolvedValue({
            successful: [{ id: 'file-after-retry' }],
            failed: [],
        });

        const { result } = renderInteraction(queryClient, []);

        expect(result.current.uploadFailures).toEqual([{
            id: 'failed-upload',
            fileName: 'unsupported.exe',
            error: 'Тип файла не поддерживается',
        }]);

        act(() => {
            result.current.handleRetryUpload('failed-upload');
        });

        expect(mocks.dismissUpload).toHaveBeenCalledWith('failed-upload');
        await waitFor(() => {
            expect(mocks.uploadFilesAsync).toHaveBeenCalledWith([failedFile]);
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
