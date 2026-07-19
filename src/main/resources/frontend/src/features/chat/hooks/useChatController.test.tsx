import { cleanup, renderHook, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { useChatController } from './useChatController';

const mocks = vi.hoisted(() => ({
    useChatSessions: vi.fn(),
    useChatMessages: vi.fn(),
    useChatInteraction: vi.fn(),
    useFeedback: vi.fn(),
    useFileSelectionStore: vi.fn(),
    useScrollManager: vi.fn(),
    useScrollPositionStore: vi.fn(),
    useVisibleMessages: vi.fn(),
    useChatDragAndDrop: vi.fn(),
    useRouter: vi.fn(),
    getSelectedIds: vi.fn(),
    clearSelection: vi.fn(),
    setScrollPosition: vi.fn(),
    getScrollPosition: vi.fn(),
    scrollToBottom: vi.fn(),
    navigate: vi.fn(),
    containerRef: { current: null as HTMLDivElement | null },
    messagesEndRef: { current: null as HTMLDivElement | null },
}));

vi.mock('../../../hooks/useChatMessages', () => ({
    useChatMessages: mocks.useChatMessages,
}));

vi.mock('../../../hooks/useChatSessions', () => ({
    useChatSessions: mocks.useChatSessions,
}));

vi.mock('../../../hooks/useChatInteraction', () => ({
    useChatInteraction: mocks.useChatInteraction,
}));

vi.mock('../../../state/useFileSelectionStore', () => ({
    useFileSelectionStore: mocks.useFileSelectionStore,
}));

vi.mock('../../../hooks/useFeedback', () => ({
    useFeedback: mocks.useFeedback,
}));

vi.mock('../../../hooks/useScrollManager', () => ({
    useScrollManager: mocks.useScrollManager,
}));

vi.mock('../../../state/useScrollPositionStore', () => ({
    useScrollPositionStore: mocks.useScrollPositionStore,
}));

vi.mock('../../../hooks/useVisibleMessages', () => ({
    useVisibleMessages: mocks.useVisibleMessages,
}));

vi.mock('./useChatDragAndDrop', () => ({
    useChatDragAndDrop: mocks.useChatDragAndDrop,
}));

vi.mock('../../../hooks/useRouter', () => ({
    useRouter: mocks.useRouter,
}));

const message = {
    id: 'message-1',
    type: 'assistant',
    text: 'Answer',
    createdAt: '2026-04-25T10:00:00.000Z',
};

describe('useChatController', () => {
    beforeEach(() => {
        const container = document.createElement('div');
        container.scrollTop = 240;
        mocks.containerRef.current = container;
        mocks.messagesEndRef.current = document.createElement('div');

        mocks.useChatSessions.mockReturnValue({
            sessions: [{ sessionId: 'session-1', activeBranches: {} }],
            isLoading: false,
            isFetching: false,
            setActiveBranch: vi.fn(),
        });
        mocks.useChatMessages.mockReturnValue({
            messages: [message],
            isLoading: false,
            error: null,
            updateMessage: vi.fn(),
            deleteMessage: vi.fn(),
        });
        mocks.useChatInteraction.mockReturnValue({
            isStreaming: false,
            isUploading: false,
            handleSendMessage: vi.fn(),
            handleStopGenerating: vi.fn(),
            handleUploadAndAttach: vi.fn(),
            handleRegenerate: vi.fn(),
            stopStream: vi.fn(),
        });
        mocks.useFeedback.mockReturnValue({
            mutate: vi.fn(),
            isPending: false,
        });
        mocks.useFileSelectionStore.mockImplementation((selector) => {
            const state = {
                selections: new Map([['session-1', new Set(['file-1'])]]),
                clearSelection: mocks.clearSelection,
            };
            return selector ? selector(state) : state;
        });
        mocks.useScrollPositionStore.mockImplementation((selector) => selector({
            setScrollPosition: mocks.setScrollPosition,
            getScrollPosition: mocks.getScrollPosition,
        }));
        mocks.useScrollManager.mockImplementation(() => ({
            containerRef: mocks.containerRef,
            messagesEndRef: mocks.messagesEndRef,
            scrollToBottom: mocks.scrollToBottom,
        }));
        mocks.useVisibleMessages.mockReturnValue({
            visibleMessages: [message],
            messageBranchInfo: new Map(),
        });
        mocks.useChatDragAndDrop.mockReturnValue({
            isDragging: false,
            handleDragEnter: vi.fn(),
            handleDragOver: vi.fn(),
            handleDragLeave: vi.fn(),
            handleDrop: vi.fn(),
        });
        mocks.useRouter.mockReturnValue({
            navigate: mocks.navigate,
        });
        mocks.getScrollPosition.mockReturnValue(undefined);
    });

    afterEach(() => {
        cleanup();
        vi.clearAllMocks();
    });

    it('does not force-scroll to bottom on a same-session rerender', () => {
        const { rerender } = renderHook(
            ({ sessionId }) => useChatController({ sessionId }),
            { initialProps: { sessionId: 'session-1' } },
        );

        expect(mocks.scrollToBottom).toHaveBeenCalledTimes(1);
        expect(mocks.scrollToBottom).toHaveBeenCalledWith('auto');

        rerender({ sessionId: 'session-1' });

        expect(mocks.scrollToBottom).toHaveBeenCalledTimes(1);
    });

    it('subscribes to selected file ids for the current session', () => {
        const { result } = renderHook(() => useChatController({ sessionId: 'session-1' }));

        expect(Array.from(result.current.state.selectedFileIds)).toEqual(['file-1']);
    });

    it('keeps the current deep-linked session when message history returns 404 but the session exists', () => {
        const notFoundError = Object.assign(new Error('Not found'), { status: 404 });
        mocks.useChatMessages.mockReturnValue({
            messages: [],
            isLoading: false,
            error: notFoundError,
            updateMessage: vi.fn(),
            deleteMessage: vi.fn(),
        });

        const { result } = renderHook(() => useChatController({ sessionId: 'session-1' }));

        expect(mocks.navigate).not.toHaveBeenCalled();
        expect(result.current.state.error).toBeNull();
    });

    it('waits for session refresh before redirecting a 404 history response', () => {
        const notFoundError = Object.assign(new Error('Not found'), { status: 404 });
        mocks.useChatSessions.mockReturnValue({
            sessions: [{ sessionId: 'session-2', activeBranches: {} }],
            isLoading: false,
            isFetching: true,
            setActiveBranch: vi.fn(),
        });
        mocks.useChatMessages.mockReturnValue({
            messages: [],
            isLoading: false,
            error: notFoundError,
            updateMessage: vi.fn(),
            deleteMessage: vi.fn(),
        });

        const { result } = renderHook(() => useChatController({ sessionId: 'session-1' }));

        expect(mocks.navigate).not.toHaveBeenCalled();
        expect(result.current.state.error).toBeNull();
    });

    it('does not leave a confirmed active session when refreshed projections briefly omit it', () => {
        const notFoundError = Object.assign(new Error('Not found'), { status: 404 });
        const { result, rerender } = renderHook(() => useChatController({ sessionId: 'session-1' }));

        mocks.useChatSessions.mockReturnValue({
            sessions: [{ sessionId: 'session-2', activeBranches: {} }],
            isLoading: false,
            isFetching: false,
            setActiveBranch: vi.fn(),
        });
        mocks.useChatMessages.mockReturnValue({
            messages: [],
            isLoading: false,
            error: notFoundError,
            updateMessage: vi.fn(),
            deleteMessage: vi.fn(),
        });

        rerender();

        expect(mocks.navigate).not.toHaveBeenCalled();
        expect(result.current.state.error).toBeNull();
    });

    it('keeps a newly persisted cancelled session through list and history refetch races', () => {
        const notFoundError = Object.assign(new Error('Not found'), { status: 404 });
        mocks.useChatSessions.mockReturnValue({
            sessions: [{ sessionId: 'session-2', activeBranches: {} }],
            isLoading: false,
            isFetching: false,
            setActiveBranch: vi.fn(),
        });
        mocks.useChatMessages.mockReturnValue({
            messages: [{ ...message, text: 'Agent scenario cancelled', runtimeStatus: 'CANCELLED' }],
            isLoading: false,
            error: notFoundError,
            updateMessage: vi.fn(),
            deleteMessage: vi.fn(),
        });

        const { result, rerender } = renderHook(() => useChatController({ sessionId: 'session-1' }));

        expect(mocks.navigate).not.toHaveBeenCalled();
        expect(result.current.state.error).toBeNull();

        mocks.useChatMessages.mockReturnValue({
            messages: [],
            isLoading: false,
            error: notFoundError,
            updateMessage: vi.fn(),
            deleteMessage: vi.fn(),
        });
        rerender();

        expect(mocks.navigate).not.toHaveBeenCalled();
        expect(result.current.state.error).toBeNull();
    });

    it('redirects to chat root when a 404 history response belongs to an unknown loaded session', async () => {
        const notFoundError = Object.assign(new Error('Not found'), { status: 404 });
        mocks.useChatSessions.mockReturnValue({
            sessions: [{ sessionId: 'session-2', activeBranches: {} }],
            isLoading: false,
            isFetching: false,
            setActiveBranch: vi.fn(),
        });
        mocks.useChatMessages.mockReturnValue({
            messages: [],
            isLoading: false,
            error: notFoundError,
            updateMessage: vi.fn(),
            deleteMessage: vi.fn(),
        });

        renderHook(() => useChatController({ sessionId: 'session-1' }));

        await waitFor(() => {
            expect(mocks.navigate).toHaveBeenCalledWith('/chat');
        });
    });
});
